package dev.akashic.voicechat.client.playback;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;

import org.lwjgl.openal.ALCcontext;

import dev.akashic.voicechat.AkashicVoiceChat;
import dev.akashic.voicechat.client.MicGate;
import dev.akashic.voicechat.client.acoustics.AcousticScene;
import dev.akashic.voicechat.client.acoustics.HeardVoice;
import dev.akashic.voicechat.client.acoustics.VoicePath;
import dev.akashic.voicechat.client.audio.OpenAlAccess;
import dev.akashic.voicechat.client.spatial.DistanceCurve;
import dev.akashic.voicechat.client.spatial.SpatialScene;
import dev.akashic.voicechat.client.spatial.VoicePlacement;
import dev.akashic.voicechat.common.StreamEpochTracker;

public final class AudioPlayback {

    interface Channel {

        void setSpatial(boolean value);

        void setPosition(float x, float y, float z);

        /** Loudness left after distance, 0..1, applied on top of the voice gain. */
        default void setDistanceGain(float value) {}

        // Legacy internal test sinks can ignore unity gain; real channels override this.
        default void setGain(float value) {
            if (value != 1f) throw new IllegalStateException("Channel lacks voice gain support");
        }

        /** A null path means the voice has no place in the world (group, radio) and stays untouched. */
        default void setAcoustics(VoiceEnvironmentEffects effects, VoicePath path) {}

        void enqueue(short[] pcm);

        /** Frames that enqueue had to drop since the last call. */
        default int takeLostFrames() {
            return 0;
        }

        void close();
    }

    interface ChannelFactory {

        Channel create();
    }

    private final ChannelFactory channelFactory;
    private final Map<UUID, Long> channelEpochs = new HashMap<>();
    private final Map<UUID, Object> channelSpeakerTokens = new HashMap<>();
    private final SpeakerControls speakerControls;
    private SpeakerControls.Snapshot appliedSpeakers;

    private static final long SUCCESSOR_PAUSE_NANOS = 500_000_000L;
    private static final int MAX_PENDING_TASKS = 64;
    private static final int FRAME_POOL_SIZE = 128;
    private static final long OUTPUT_HEALTH_POLL_NANOS = 500_000_000L;
    private static final int OUTPUT_UNAVAILABLE_CONFIRMATIONS = 3;
    private static final long PLACEMENT_INTERVAL_NANOS = 8_000_000L;
    /** Longer than what the source has queued, so a frame that waited this long was preceded by a gap. */
    private static final long STALL_NANOS = 60_000_000L;
    private static final long FRAME_FAILURE_LOG_NANOS = 30_000_000_000L;

    private static volatile AudioPlayback instance;

    private final BlockingQueue<Runnable> tasks = new ArrayBlockingQueue<>(MAX_PENDING_TASKS);
    private final BlockingQueue<PlaybackFrame> pendingFrames = new ArrayBlockingQueue<>(FRAME_POOL_SIZE);
    private final BlockingQueue<PlaybackFrame> freeFrames = new ArrayBlockingQueue<>(FRAME_POOL_SIZE);
    private final Map<UUID, Channel> channels = new HashMap<>();
    // Written by the audio worker. Concurrent so that the client thread can read where voices are.
    private final Map<UUID, VoicePlacement> placements = new ConcurrentHashMap<>();
    private final AtomicLong droppedTasks = new AtomicLong();
    private final AtomicLong droppedFrames = new AtomicLong();
    private final AtomicLong outputRecoveries = new AtomicLong();
    private final AtomicLong lostFrames = new AtomicLong();
    private volatile long stalls;
    private volatile long longestStallNanos;
    private boolean stalled;
    private long nextFrameFailureLog;
    private int unloggedFrameFailures;
    private final OutputRecoveryController outputRecovery = new OutputRecoveryController();
    private final StreamEpochTracker streamEpochs = new StreamEpochTracker();
    private final Object listeningStateLock = new Object();
    private volatile ListeningState listeningState = new ListeningState(false);
    // Audio-thread state. Identity tokens prevent stale PCM after a rapid off/on toggle.
    private ListeningState appliedListeningState = listeningState;

    private static final class ListeningState {

        final boolean deafened;

        ListeningState(boolean deafened) {
            this.deafened = deafened;
        }
    }

    private volatile Thread thread;
    private volatile boolean running;
    private volatile float maxDistance = 48f;
    private volatile float referenceDistance = 4f;
    private volatile float listenerGain = 1f;
    private volatile boolean spatial = true;
    private static final long HEARD_WINDOW_NANOS = 1_000_000_000L;
    private final Map<UUID, Long> lastHeardNanos = new ConcurrentHashMap<>();
    private volatile AcousticScene acousticScene = AcousticScene.CLEAN;
    private AcousticScene appliedAcousticScene = AcousticScene.CLEAN;
    private VoiceEnvironmentEffects environmentEffects;
    private OpenAlOutputHealth outputHealth;
    private long nextOutputHealthPollNanos;
    private int outputUnavailablePolls;
    private final Object levelLock = new Object();
    private volatile boolean measureLevels;
    private float audibleLevel;
    // Audio worker only: the bound OpenAL survives a teardown by another thread, so no lock or tick can hold voice up.
    private boolean independentOutput;
    private volatile boolean mixerFollowsDefault;
    private volatile ALCcontext boundContext;
    private ALCcontext settlingContext;
    private OpenAlOutputHealth settlingHealth;
    private long nextProbe;
    private volatile boolean outputQuiesced;
    private volatile String outputRecoveryReason = "";
    private volatile String outputDeviceName = "";

    // Latest-value mailbox: the client thread publishes, only the audio worker places sources.
    private volatile SpatialScene scene;
    private volatile DistanceCurve distanceCurve = DistanceCurve.NATURAL;
    private long lastPlacementNanos;
    private float appliedListenerGain = 1f;
    private boolean appliedSpatial = true;
    private boolean gainFailureLogged;
    private boolean spatialFailureLogged;
    private boolean placementFailureLogged;

    private AudioPlayback() {
        this(PlaybackChannel::new, new SpeakerControls(SpeakerPreferences.shared()));
    }

    AudioPlayback(ChannelFactory channelFactory) {
        this(channelFactory, new SpeakerControls());
    }

    private AudioPlayback(ChannelFactory channelFactory, SpeakerControls speakerControls) {
        this.speakerControls = speakerControls;
        this.appliedSpeakers = speakerControls.snapshot();
        this.channelFactory = java.util.Objects.requireNonNull(channelFactory, "channelFactory");
        for (int i = 0; i < FRAME_POOL_SIZE; i++) {
            freeFrames.add(new PlaybackFrame());
        }
    }

    public static synchronized AudioPlayback start() {
        if (instance != null) return instance;
        AudioPlayback p = new AudioPlayback();
        p.startInternal();
        instance = p;
        return p;
    }

    public static synchronized void stop() {
        if (instance == null) return;
        instance.stopInternal();
        instance = null;
    }

    public static AudioPlayback get() {
        return instance;
    }

    public void setMaxDistance(float maxDistance) {
        this.maxDistance = maxDistance;
    }

    public void setReferenceDistance(float referenceDistance) {
        this.referenceDistance = referenceDistance;
    }

    public void setDistanceCurve(DistanceCurve curve) {
        if (curve != null) this.distanceCurve = curve;
    }

    public void setListenerGain(float gain) {
        // Reject invalid values without discarding the last valid requested setting.
        // Preserve the existing above-unity gain policy; do not silently clamp to 1.
        if (!VoiceGain.valid(gain)) return;
        this.listenerGain = gain;
    }

    /** Publishes desired voice-listening state; does not enqueue a lossy task or call OpenAL. */
    public void setDeafened(boolean deafened) {
        synchronized (listeningStateLock) {
            if (listeningState.deafened != deafened) {
                listeningState = new ListeningState(deafened);
            }
        }
    }

    public void setSpatial(boolean spatial) {
        this.spatial = spatial;
    }

    public void setAcousticScene(AcousticScene scene) {
        this.acousticScene = java.util.Objects.requireNonNull(scene, "scene");
    }

    /** Positional voices that played within the last second, at the speaker's mouth. */
    public List<HeardVoice> heardVoices() {
        long now = System.nanoTime();
        lastHeardNanos.values()
            .removeIf(last -> now - last > HEARD_WINDOW_NANOS);
        List<HeardVoice> recent = new ArrayList<>();
        spatialSpeakers().forEach(
            (speaker, mouth) -> {
                if (lastHeardNanos.containsKey(speaker))
                    recent.add(new HeardVoice(speaker, mouth.x(), mouth.y(), mouth.z()));
            });
        return recent;
    }

    /** Client tick consumes only an aggregate amplitude. No PCM or speaker identity leaves voice. */
    public float takeAudibleLevel() {
        synchronized (levelLock) {
            measureLevels = true;
            float level = audibleLevel;
            audibleLevel = 0F;
            return level;
        }
    }

    public void setMixerFollowsDefault(boolean value) {
        mixerFollowsDefault = value;
    }

    public boolean claimSharedOutputReload() {
        return outputQuiesced && outputRecovery.claimSharedReload();
    }

    public boolean contextReplaced() {
        ALCcontext current = OpenAlAccess.context();
        return current != null && current != boundContext;
    }

    public void sharedOutputReloadIssued() {
        outputRecovery.sharedReloadIssued(System.nanoTime());
    }

    public void sharedOutputReloadFailed() {
        outputRecovery.sharedReloadFailed(System.nanoTime());
    }

    public boolean isOutputRecovering() {
        return outputRecovery.recovering();
    }

    public long outputRecoveryCount() {
        return outputRecoveries.get();
    }

    public OutputStats outputStats() {
        return new OutputStats(lostFrames.get(), stalls, longestStallNanos / 1_000_000L, outputRecoveries.get());
    }

    public String outputRecoveryReason() {
        return outputRecoveryReason;
    }

    public String outputDeviceName() {
        return outputDeviceName;
    }

    public PlaybackFrame acquireFrame() {
        ListeningState state = listeningState;
        if (!running || state.deafened) return null;
        PlaybackFrame frame = outputRecovery.recovering() ? null : freeFrames.poll();
        if (frame == null) {
            lostFrames.incrementAndGet();
        } else {
            frame.listeningStateToken = state;
            frame.controlledSender = null;
            frame.speakerStateToken = null;
        }
        return frame;
    }

    /** Internal decoder stamp, not a wire/session credential. */
    public Object listeningIdentity() {
        return listeningState;
    }

    public SpeakerControls speakerControls() {
        return speakerControls;
    }

    /** Stable per-speaker listening identity; observing here avoids a false first-frame boundary. */
    public Object speakerListeningIdentity(UUID senderId) {
        return speakerControls.observe(senderId)
            .listeningIdentity();
    }

    /** Captures individual listening identity before decoding begins. */
    public PlaybackFrame acquireFrame(UUID sender) {
        SpeakerControls.State state = speakerControls.observe(sender);
        if (!state.audible()) return null;
        PlaybackFrame frame = acquireFrame();
        if (frame != null) {
            frame.controlledSender = sender;
            frame.speakerStateToken = state.token;
        }
        return frame;
    }

    private boolean acceptSpeakerState(PlaybackFrame frame) {
        SpeakerControls.State state = speakerControls.state(frame.senderId);
        return state.audible() && frame.senderId.equals(frame.controlledSender)
            && frame.speakerStateToken == state.token;
    }

    /** Audio worker only: a mute/unmute cycle retires just that speaker's native queue. */
    private void reconcileSpeakerChannels() {
        SpeakerControls.Snapshot current = speakerControls.snapshot();
        java.util.Iterator<Map.Entry<UUID, Channel>> iterator = channels.entrySet()
            .iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, Channel> entry = iterator.next();
            UUID sender = entry.getKey();
            SpeakerControls.State state = current.state(sender);
            if (state.audible() && channelSpeakerTokens.get(sender) == state.token) continue;
            try {
                releaseChannel(entry.getValue());
            } finally {
                iterator.remove();
                channelEpochs.remove(sender);
                channelSpeakerTokens.remove(sender);
                placements.remove(sender);
            }
        }
    }

    public boolean submitFrame(PlaybackFrame frame, UUID senderId, boolean sourceIsSpatial, float x, float y, float z) {
        return submitFrame(frame, senderId, sourceIsSpatial, x, y, z, Float.NaN, false);
    }

    public boolean submitFrame(PlaybackFrame frame, UUID senderId, boolean sourceIsSpatial, float x, float y, float z,
        float sourceMaxDistance, boolean whispering) {
        return submitFrame(frame, senderId, sourceIsSpatial, x, y, z, sourceMaxDistance, whispering, 0L);
    }

    public boolean submitFrame(PlaybackFrame frame, UUID senderId, boolean sourceIsSpatial, float x, float y, float z,
        float sourceMaxDistance, boolean whispering, long streamEpoch) {
        if (frame == null) return false;
        if (!running) {
            releaseFrame(frame);
            return false;
        }
        if (!acceptListeningState(frame)) {
            droppedFrames.incrementAndGet();
            releaseFrame(frame);
            return false;
        }
        if (senderId == null || (frame.controlledSender != null && !senderId.equals(frame.controlledSender))) {
            droppedFrames.incrementAndGet();
            releaseFrame(frame);
            return false;
        }
        if (frame.controlledSender == null) {
            frame.controlledSender = senderId;
            frame.speakerStateToken = speakerControls.observe(senderId).token;
        }
        frame.prepare(senderId, sourceIsSpatial, x, y, z, sourceMaxDistance, whispering);
        frame.streamEpoch = streamEpoch;
        frame.submittedNanos = System.nanoTime();
        synchronized (streamEpochs) {
            if (!running || outputRecovery.recovering()) {
                if (running) lostFrames.incrementAndGet();
                releaseFrame(frame);
                return false;
            }
            if (!acceptListeningState(frame) || !acceptSpeakerState(frame)) {
                droppedFrames.incrementAndGet();
                releaseFrame(frame);
                return false;
            }
            boolean valid = streamEpoch == 0L ? !streamEpochs.hasEpoch(senderId)
                : streamEpochs.frame(senderId, streamEpoch) != StreamEpochTracker.Decision.REJECT;
            if (valid && pendingFrames.offer(frame)) return true;
        }
        droppedFrames.incrementAndGet();
        releaseFrame(frame);
        return false;
    }

    public void releaseFrame(PlaybackFrame frame) {
        if (frame != null) freeFrames.offer(frame);
    }

    /** Client thread, once per rendered frame. The audio worker always uses the newest scene. */
    public void updateScene(SpatialScene next) {
        if (running && next != null) scene = next;
    }

    /** World positions of the voices being heard in 3D, for client-side effects. Any thread. */
    public Map<UUID, SpatialScene.Point> spatialSpeakers() {
        Map<UUID, SpatialScene.Point> result = new HashMap<>();
        for (Map.Entry<UUID, VoicePlacement> entry : placements.entrySet()) {
            SpatialScene.Point position = entry.getValue()
                .position();
            if (position != null) result.put(entry.getKey(), position);
        }
        return result;
    }

    /** Called on every audio cycle, even when no new PCM arrives. */
    private void reconcileOutputControls() {
        if (!running) return;
        reconcileSpeakerChannels();
        SpeakerControls.Snapshot requestedSpeakers = speakerControls.snapshot();
        float requestedGain = listenerGain;
        // Partial per-source failures remain dirty even if the user reverts to the old value.
        if (requestedGain != appliedListenerGain || requestedSpeakers != appliedSpeakers || gainFailureLogged) {
            boolean complete = true;
            for (Map.Entry<UUID, Channel> entry : channels.entrySet()) {
                try {
                    entry.getValue()
                        .setGain(
                            requestedGain * requestedSpeakers.state(entry.getKey())
                                .scale());
                } catch (RuntimeException | LinkageError failure) {
                    complete = false;
                    if (!gainFailureLogged) {
                        gainFailureLogged = true;
                        AkashicVoiceChat.LOG.warn("Voice source gain update failed; retrying", failure);
                    }
                }
            }
            if (complete) {
                appliedListenerGain = requestedGain;
                appliedSpeakers = requestedSpeakers;
                gainFailureLogged = false;
            }
        }

        AcousticScene requestedScene = acousticScene;
        boolean requestedSpatial = spatial;
        boolean sceneChanged = requestedScene != appliedAcousticScene;
        if (requestedSpatial != appliedSpatial || sceneChanged || spatialFailureLogged) {
            try {
                boolean sceneReady = environmentEffects == null || !environmentEffects.supported()
                    || environmentEffects.apply(requestedScene.reverb());
                for (Map.Entry<UUID, Channel> entry : channels.entrySet()) {
                    VoicePlacement placement = placements.get(entry.getKey());
                    boolean sourceIsSpatial = placement != null && placement.spatial();
                    boolean effectiveSpatial = requestedSpatial && sourceIsSpatial;
                    entry.getValue()
                        .setSpatial(effectiveSpatial);
                    applyAcoustics(entry.getValue(), entry.getKey(), effectiveSpatial, requestedScene);
                }
                appliedSpatial = requestedSpatial;
                if (sceneReady) appliedAcousticScene = requestedScene;
                spatialFailureLogged = false;
            } catch (RuntimeException | LinkageError failure) {
                if (!spatialFailureLogged) {
                    spatialFailureLogged = true;
                    AkashicVoiceChat.LOG
                        .warn("Voice spatial/acoustic routing update failed; retrying on a later audio cycle", failure);
                }
            }
        }

        placeChannels(System.nanoTime());
    }

    /** Keeps every voice in place between its 20 ms frames, so turning the head is heard at once. */
    private void placeChannels(long now) {
        if (now - lastPlacementNanos < PLACEMENT_INTERVAL_NANOS) return;
        lastPlacementNanos = now;
        boolean complete = true;
        for (Map.Entry<UUID, Channel> entry : channels.entrySet()) {
            try {
                place(entry.getKey(), entry.getValue(), now);
            } catch (RuntimeException | LinkageError failure) {
                complete = false;
                if (!placementFailureLogged) {
                    placementFailureLogged = true;
                    AkashicVoiceChat.LOG.warn("Voice position update failed; retrying on a later audio cycle", failure);
                }
            }
        }
        if (complete) placementFailureLogged = false;
    }

    private void place(UUID sender, Channel channel, long now) {
        VoicePlacement placement = placements.get(sender);
        if (placement == null || !placement.spatial()) return;
        if (!placement.update(sender, scene, distanceCurve, referenceDistance, maxDistance, now)) {
            // No pose yet: a voice from an unknown place must not play at full volume.
            channel.setDistanceGain(0F);
            return;
        }
        channel.setPosition(placement.x(), placement.y(), placement.z());
        channel.setDistanceGain(placement.gain());
    }

    public void dropChannel(UUID senderId) {
        if (!running) return;
        speakerControls.retireDefault(senderId);
        offerTask(() -> {
            Channel ch = channels.remove(senderId);
            channelEpochs.remove(senderId);
            channelSpeakerTokens.remove(senderId);
            placements.remove(senderId);
            releaseChannel(ch);
        });
    }

    public void retireStream(UUID senderId, long epoch) {
        if (!running || epoch <= 0) return;
        // Retirement must survive a saturated (lossy) general control queue.
        streamEpochs.reset(senderId, epoch);
        speakerControls.retireDefault(senderId);
    }

    private void closeChannel(UUID senderId) {
        Channel channel = channels.remove(senderId);
        channelEpochs.remove(senderId);
        channelSpeakerTokens.remove(senderId);
        placements.remove(senderId);
        releaseChannel(channel);
    }

    private void releaseChannel(Channel channel) {
        if (channel == null) return;
        try {
            channel.close();
        } catch (RuntimeException | LinkageError failure) {
            // Retire once; one failed native sink must not stop unrelated speakers.
            AkashicVoiceChat.LOG.warn("Voice channel cleanup failed; channel retired", failure);
        }
    }

    private boolean acceptFrameEpoch(PlaybackFrame frame) {
        if (frame.streamEpoch == 0L) return !streamEpochs.hasEpoch(frame.senderId);
        if (!streamEpochs.isActive(frame.senderId, frame.streamEpoch)) return false;
        Long rendered = channelEpochs.get(frame.senderId);
        if (rendered != null && rendered.longValue() != frame.streamEpoch) closeChannel(frame.senderId);
        return true;
    }

    private boolean acceptListeningState(PlaybackFrame frame) {
        ListeningState state = listeningState;
        return !state.deafened && frame.listeningStateToken == state;
    }

    /** Runs only on the audio worker, including when no new PCM arrives. */
    private void reconcileListeningState() {
        ListeningState state = listeningState;
        if (state == appliedListeningState) return;
        // Stop only voice-owned sources, including their already-queued native PCM.
        // Preserve wire-epoch tombstones: deafening must not resurrect a retired sender.
        for (Channel channel : channels.values()) {
            releaseChannel(channel);
        }
        channels.clear();
        channelEpochs.clear();
        channelSpeakerTokens.clear();
        placements.clear();
        appliedListeningState = state;
    }

    private void reconcileRetiredChannels() {
        java.util.Iterator<Map.Entry<UUID, Channel>> iterator = channels.entrySet()
            .iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, Channel> entry = iterator.next();
            UUID sender = entry.getKey();
            Long epoch = channelEpochs.get(sender);
            boolean active = epoch != null && (epoch.longValue() == 0L ? !streamEpochs.hasEpoch(sender)
                : streamEpochs.isActive(sender, epoch.longValue()));
            if (active) continue;
            try {
                releaseChannel(entry.getValue());
            } finally {
                iterator.remove();
                channelEpochs.remove(sender);
                channelSpeakerTokens.remove(sender);
                placements.remove(sender);
            }
        }
    }

    public long droppedTaskCount() {
        return droppedTasks.get();
    }

    public long droppedFrameCount() {
        return droppedFrames.get();
    }

    private void offerTask(Runnable task) {
        if (!tasks.offer(task)) droppedTasks.incrementAndGet();
    }

    private void startInternal() {
        running = true;
        thread = new Thread(this::loop, "AkashicVoiceChat-Audio");
        thread.setDaemon(true);
        thread.start();
    }

    private synchronized void stopInternal() {
        running = false;
        if (thread != null) thread.interrupt();
    }

    private void loop() {
        boolean handedOver = false;
        try {
            while (running) {
                PlaybackFrame frame = pendingFrames.poll(10, TimeUnit.MILLISECONDS);
                try {
                    while (running) {
                        if (independentOutput) {
                            runCycle(frame);
                            break;
                        }
                        synchronized (OpenAlAccess.LOCK) {
                            if (!OpenAlAccess.paused()) {
                                runCycle(frame);
                                break;
                            }
                        }
                        Thread.sleep(1L);
                    }
                } finally {
                    if (frame != null) releaseFrame(frame);
                }
            }
        } catch (InterruptedException ignored) {
            Thread.currentThread()
                .interrupt();
        } catch (OutOfMemoryError exhausted) {
            handedOver = continueOnNewThread(exhausted);
        } finally {
            if (!handedOver) OpenAlAccess.cleanup(this::shutdownOpenAl);
        }
    }

    /**
     * LWJGL 3 reports the full native stack of a thread as an OutOfMemoryError. It never empties again, so without a
     * new
     * thread, and its new stack, there would be no voice until the game restarts.
     */
    private synchronized boolean continueOnNewThread(OutOfMemoryError exhausted) {
        if (!running) return false;
        AkashicVoiceChat.LOG.warn("The voice output thread ran out of memory; another one takes over", exhausted);
        Thread successor = new Thread(() -> {
            // When the whole game is short of memory, this keeps threads from replacing each other in a rush.
            LockSupport.parkNanos(SUCCESSOR_PAUSE_NANOS);
            loop();
        }, "AkashicVoiceChat-Audio");
        successor.setDaemon(true);
        thread = successor;
        successor.start();
        return true;
    }

    private void runCycle(PlaybackFrame frame) {
        boolean ready = false;
        try {
            ready = audioCycle(frame);
        } catch (RuntimeException | LinkageError failure) {
            if (!outputRecovery.recovering()) {
                AkashicVoiceChat.LOG.warn("Voice output interrupted, waiting for OpenAL", failure);
                beginOutputRecovery("UNAVAILABLE", System.nanoTime());
            }
        }
        if (!ready && frame != null) lostFrames.incrementAndGet();
    }

    /** False when there is no usable output, so the frame could not be played. */
    private boolean audioCycle(PlaybackFrame frame) {
        if (serviceOutputRecovery()) return false;
        ALCcontext current = OpenAlAccess.context();
        if (current == null) {
            long now = System.nanoTime();
            if (nextOutputHealthPollNanos != 0 && now - nextOutputHealthPollNanos < 0) return false;
            nextOutputHealthPollNanos = now + OUTPUT_HEALTH_POLL_NANOS;
            if (++outputUnavailablePolls >= OUTPUT_UNAVAILABLE_CONFIRMATIONS) beginOutputRecovery("UNAVAILABLE", now);
            return false;
        }
        if (boundContext != null && current != boundContext) {
            beginOutputRecovery("CONTEXT_CHANGED", System.nanoTime());
            return false;
        }
        if (outputHealth == null) bindOutput(current, OpenAlOutputHealth.capture());
        pollOutputHealth();
        if (outputRecovery.recovering() || outputUnavailablePolls > 0) return false;
        reconcileListeningState();
        Runnable task;
        int taskBudget = MAX_PENDING_TASKS;
        while (taskBudget-- > 0 && (task = tasks.poll()) != null) runTask(task);
        reconcileListeningState();
        reconcileOutputControls();
        reconcileRetiredChannels();
        if (frame != null) {
            try {
                processFrame(frame);
            } catch (RuntimeException failure) {
                closeChannel(frame.senderId);
                lostFrames.incrementAndGet();
                logFrameFailure(failure);
            }
        }
        return true;
    }

    /** Without a free OpenAL source every frame fails, 50 times per second and speaker. */
    private void logFrameFailure(RuntimeException failure) {
        long now = System.nanoTime();
        if (nextFrameFailureLog != 0 && now - nextFrameFailureLog < 0) {
            unloggedFrameFailures++;
            return;
        }
        nextFrameFailureLog = now + FRAME_FAILURE_LOG_NANOS;
        AkashicVoiceChat.LOG.warn("Audio frame failed ({} more since the last report)", unloggedFrameFailures, failure);
        unloggedFrameFailures = 0;
    }

    /** One stall delays a whole run of frames, so it counts once, until a frame arrives on time again. */
    private void measureStall(PlaybackFrame frame) {
        long waited = System.nanoTime() - frame.submittedNanos;
        if (waited < STALL_NANOS) {
            stalled = false;
            return;
        }
        if (!stalled) stalls++;
        stalled = true;
        if (waited > longestStallNanos) longestStallNanos = waited;
    }

    private void pollOutputHealth() {
        long now = System.nanoTime();
        if (now - nextOutputHealthPollNanos < 0) return;
        nextOutputHealthPollNanos = now + OUTPUT_HEALTH_POLL_NANOS;
        OpenAlOutputHealth health = outputHealth;
        if (health == null) return;
        OpenAlOutputHealth.Status status = health.poll(!mixerFollowsDefault);
        if (status == OpenAlOutputHealth.Status.HEALTHY) {
            outputUnavailablePolls = 0;
            outputDeviceName = safeDeviceName(health.outputName());
            return;
        }
        if (status == OpenAlOutputHealth.Status.UNAVAILABLE
            && ++outputUnavailablePolls < OUTPUT_UNAVAILABLE_CONFIRMATIONS) return;
        outputUnavailablePolls = 0;
        beginOutputRecovery(status.name(), now);
    }

    private void beginOutputRecovery(String reason, long now) {
        if (!outputRecovery.request(now)) return;
        // Until the engine is back and bound again, voice coordinates with its owner on every OpenAL.
        independentOutput = false;
        outputRecoveryReason = reason;
        outputRecoveries.incrementAndGet();
        synchronized (streamEpochs) {
            synchronized (listeningStateLock) {
                listeningState = new ListeningState(listeningState.deafened);
            }
            quiesceVoiceOutput();
        }
        outputQuiesced = true;
        settlingContext = null;
        settlingHealth = null;
        nextProbe = now;
        AkashicVoiceChat.LOG.warn("Voice output recovery requested: {}", reason);
    }

    private boolean serviceOutputRecovery() {
        if (!outputRecovery.recovering()) return false;
        long now = System.nanoTime();
        if (outputRecovery.shouldProbeContext(now) && now - nextProbe >= 0) {
            nextProbe = now + OUTPUT_HEALTH_POLL_NANOS;
            ALCcontext current = OpenAlAccess.context();
            if (current != settlingContext) {
                settlingContext = current;
                settlingHealth = null;
                return true;
            }
            if (current != null) {
                if (settlingHealth == null) settlingHealth = OpenAlOutputHealth.capture();
                if (settlingHealth.poll(false) == OpenAlOutputHealth.Status.HEALTHY) {
                    try {
                        bindOutput(current, settlingHealth);
                        settlingHealth = null;
                        settlingContext = null;
                        outputQuiesced = false;
                        outputRecovery.complete();
                        AkashicVoiceChat.LOG.info("Voice rebound to Minecraft OpenAL context");
                        return true;
                    } catch (RuntimeException | LinkageError failure) {
                        AkashicVoiceChat.LOG.warn("OpenAL rebind failed, backing off", failure);
                        nextProbe = now + OutputRecoveryController.SHARED_RETRY_NANOS;
                    }
                }
            }
        }
        outputRecovery.retrySharedIfDue(now);
        return true;
    }

    private void discardStaleHandles() {
        // Integer IDs are reusable. Deleting them in the replacement context could silence Minecraft.
        if (boundContext != null && boundContext != OpenAlAccess.context()) {
            channels.clear();
            environmentEffects = null;
        }
    }

    private void quiesceVoiceOutput() {
        synchronized (levelLock) {
            audibleLevel = 0F;
        }
        discardStaleHandles();
        for (Channel channel : channels.values()) releaseChannel(channel);
        channels.clear();
        channelEpochs.clear();
        channelSpeakerTokens.clear();
        placements.clear();
        PlaybackFrame pending;
        while ((pending = pendingFrames.poll()) != null) {
            lostFrames.incrementAndGet();
            freeFrames.offer(pending);
        }
        if (environmentEffects != null) {
            environmentEffects.close();
            environmentEffects = null;
        }
        appliedListenerGain = Float.NaN;
        appliedSpatial = !spatial;
        appliedAcousticScene = null;
    }

    private void runTask(Runnable task) {
        try {
            task.run();
        } catch (Throwable t) {
            AkashicVoiceChat.LOG.warn("Audio task failed", t);
        }
    }

    private void applyAcoustics(Channel channel, UUID sender, boolean positional, AcousticScene scene) {
        VoiceEnvironmentEffects effects = environmentEffects;
        if (effects == null || !effects.supported()) return;
        channel.setAcoustics(effects, positional ? scene.path(sender) : null);
    }

    private void processFrame(PlaybackFrame frame) {
        measureStall(frame);
        reconcileListeningState();
        reconcileSpeakerChannels();
        if (!acceptListeningState(frame) || !acceptSpeakerState(frame) || !acceptFrameEpoch(frame)) {
            droppedFrames.incrementAndGet();
            return;
        }
        Channel ch = channels.get(frame.senderId);
        if (ch == null) {
            ch = channelFactory.create();
            try {
                ch.setGain(
                    listenerGain * speakerControls.state(frame.senderId)
                        .scale());
            } catch (RuntimeException | LinkageError failure) {
                releaseChannel(ch);
                throw failure;
            }
            channels.put(frame.senderId, ch);
            channelEpochs.put(frame.senderId, frame.streamEpoch);
            channelSpeakerTokens.put(frame.senderId, frame.speakerStateToken);
        }
        VoicePlacement placement = placements.computeIfAbsent(frame.senderId, ignored -> new VoicePlacement());
        placement.setSpatial(frame.sourceSpatial);
        boolean effectiveSpatial = spatial && frame.sourceSpatial;
        // Place the source before it can start, also while global 3D playback is disabled.
        if (frame.sourceSpatial) {
            placement.receive(frame.x, frame.y, frame.z, frame.maxDistance);
            place(frame.senderId, ch, System.nanoTime());
        }
        ch.setSpatial(effectiveSpatial);
        applyAcoustics(ch, frame.senderId, effectiveSpatial, acousticScene);
        if (effectiveSpatial) lastHeardNanos.put(frame.senderId, System.nanoTime());
        if (!acceptSpeakerState(frame)) {
            closeChannel(frame.senderId);
            droppedFrames.incrementAndGet();
            return;
        }
        ch.enqueue(frame.pcm());
        lostFrames.addAndGet(ch.takeLostFrames());
        if (measureLevels) {
            float gain = listenerGain * speakerControls.state(frame.senderId)
                .scale();
            if (effectiveSpatial) gain *= placement.gain();
            float amplitude = (float) MicGate.computeRms(frame.pcm()) * gain;
            synchronized (levelLock) {
                audibleLevel = Math.max(audibleLevel, Math.min(1F, amplitude));
            }
        }
    }

    private void bindOutput(ALCcontext context, OpenAlOutputHealth health) {
        boundContext = context;
        initOpenAlBindings();
        outputHealth = health;
        outputDeviceName = safeDeviceName(health.outputName());
        outputUnavailablePolls = 0;
        nextOutputHealthPollNanos = System.nanoTime() + OUTPUT_HEALTH_POLL_NANOS;
        independentOutput = OpenAlAccess.toleratesTeardown();
    }

    private static String safeDeviceName(String value) {
        return value == null || value.trim()
            .isEmpty() ? "System default" : value.trim();
    }

    private void initOpenAlBindings() {
        if (environmentEffects != null) environmentEffects.close();
        environmentEffects = VoiceEnvironmentEffects.create();
        // Reconcile applies the current scene on the next cycle.
        appliedAcousticScene = null;
        appliedListenerGain = listenerGain;
        appliedSpatial = spatial;
        gainFailureLogged = false;
        spatialFailureLogged = false;
        placementFailureLogged = false;
    }

    private void shutdownOpenAl() {
        discardStaleHandles();
        synchronized (streamEpochs) {
            // Serialize shutdown with submitFrame: no PCM may arrive after draining.
            running = false;
        }
        for (Channel ch : channels.values()) {
            releaseChannel(ch);
        }
        channels.clear();
        channelEpochs.clear();
        channelSpeakerTokens.clear();
        placements.clear();
        streamEpochs.clear();
        tasks.clear();
        PlaybackFrame pending;
        while ((pending = pendingFrames.poll()) != null) {
            freeFrames.offer(pending);
        }

        if (environmentEffects != null) {
            environmentEffects.close();
            environmentEffects = null;
        }
    }
}
