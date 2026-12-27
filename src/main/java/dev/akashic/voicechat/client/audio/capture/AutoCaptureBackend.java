package dev.akashic.voicechat.client.audio.capture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Finds a working microphone on its own: the player's choice, then the system default, then every other real capture
 * device. The system default is tried through JavaSound and then through OpenAL, because one may open it when the other
 * cannot.
 *
 * OpenAL attempts are rationed because opening it holds Minecraft's sound lock. While a failing open runs, the game
 * thread waits in its next sound call.
 */
public final class AutoCaptureBackend implements AudioCaptureBackend {

    public static final AutoCaptureBackend INSTANCE = new AutoCaptureBackend(
        "Auto",
        JavaSoundCaptureBackend.INSTANCE,
        OpenALCaptureBackend.INSTANCE,
        System::nanoTime);
    /** The same search without the OpenAL fallback, for captureBackend=javasound. */
    static final AutoCaptureBackend JAVA_SOUND_ONLY = new AutoCaptureBackend(
        "JavaSound",
        JavaSoundCaptureBackend.INSTANCE,
        null,
        System::nanoTime);

    private static final long SECOND = 1_000_000_000L;
    private static final long[] FALLBACK_PAUSE_NANOS = { 120L * SECOND, 300L * SECOND, 600L * SECOND };
    /** A device that was silent this long before it closed is not worth trying first again. */
    private static final long SILENT_OPEN_NANOS = 4L * SECOND;
    /** OpenAL gives up by itself after two seconds without a sample. */
    private static final long SILENT_FALLBACK_NANOS = 3L * SECOND / 2L;
    private static final long NEVER_SENT_NANOS = 600L * SECOND;
    private static final long STOPPED_SENDING_NANOS = 60L * SECOND;
    private static final String SYSTEM_DEFAULT = "";
    private static final String FALLBACK_DEFAULT = OpenALCaptureBackend.ID_PREFIX;

    private final String name;
    private final AudioCaptureBackend primary;
    private final AudioCaptureBackend fallback;
    private final LongSupplier clock;
    /** Until when each device that sent nothing is tried after all others. */
    private final Map<String, Long> stalled = new HashMap<>();
    private int fallbackFailures;
    private long fallbackFailedNanos;

    AutoCaptureBackend(String name, AudioCaptureBackend primary, AudioCaptureBackend fallback, LongSupplier clock) {
        this.name = name;
        this.primary = primary;
        this.fallback = fallback;
        this.clock = clock;
    }

    @Override
    public AudioCaptureDevice open(String deviceId) throws AudioCaptureException {
        List<AudioCaptureException> failures = new ArrayList<>();
        List<AudioCaptureDeviceInfo> present = primary.listDevices();
        String chosen = chosenId(deviceId, present, failures);
        for (String id : candidates(chosen, present, failures)) {
            AudioCaptureDevice device = tryOpen(id, id.equals(chosen), failures);
            if (device != null) return device;
        }
        throw noMicrophone(failures);
    }

    @Override
    public AudioCaptureDevice openSelected(String deviceId) throws AudioCaptureException {
        List<AudioCaptureException> failures = new ArrayList<>();
        String chosen = chosenId(deviceId, primary.listDevices(), failures);
        if (chosen != null && !isStalled(chosen)) {
            AudioCaptureDevice device = tryOpen(chosen, true, failures);
            if (device != null) return device;
        }
        throw noMicrophone(failures);
    }

    /** The id to open for the player's selection, or null when nothing is selected or it is not connected. */
    private String chosenId(String deviceId, List<AudioCaptureDeviceInfo> present,
        List<AudioCaptureException> failures) {
        if (deviceId == null || deviceId.isEmpty()) return null;
        if (isFallback(deviceId)) return fallback != null ? deviceId : null;
        AudioCaptureDeviceInfo device = MicrophoneNames.find(JavaSoundCaptureBackend.mixerName(deviceId), present);
        if (device != null) return device.id();
        failures.add(new AudioCaptureException("the selected microphone is not connected"));
        return null;
    }

    private List<String> candidates(String chosen, List<AudioCaptureDeviceInfo> present,
        List<AudioCaptureException> failures) {
        List<String> ordered = new ArrayList<>();
        if (chosen != null) ordered.add(chosen);
        if (MicrophoneNames.onlyRecordsTheComputer(present)) {
            failures.add(new AudioCaptureException("every other capture device records the computer itself"));
            return ordered;
        }
        ordered.add(SYSTEM_DEFAULT);
        if (fallback != null && (chosen == null || !isFallback(chosen))) ordered.add(FALLBACK_DEFAULT);
        for (AudioCaptureDeviceInfo device : MicrophoneNames.automaticOrder(present)) {
            if (!ordered.contains(device.id())) ordered.add(device.id());
        }
        List<String> last = new ArrayList<>();
        for (String id : ordered) if (isStalled(id)) last.add(id);
        ordered.removeAll(last);
        ordered.addAll(last);
        return ordered;
    }

    private AudioCaptureDevice tryOpen(String id, boolean chosen, List<AudioCaptureException> failures) {
        if (isFallback(id)) return openFallback(id, chosen, failures);
        try {
            return new Found(primary.open(id), id, chosen);
        } catch (AudioCaptureException failure) {
            String device = id.isEmpty() ? "system default" : JavaSoundCaptureBackend.mixerName(id);
            failures.add(new AudioCaptureException(device + ": " + failure.getMessage(), failure));
            return null;
        }
    }

    private AudioCaptureDevice openFallback(String id, boolean chosen, List<AudioCaptureException> failures) {
        // Without a sound engine the attempt is free and proves nothing, so it does not count.
        if (!fallback.isReady()) {
            failures.add(new AudioCaptureException(fallback.name() + " is not initialized or unavailable"));
            return null;
        }
        synchronized (this) {
            if (fallbackFailures > 0) {
                long pause = FALLBACK_PAUSE_NANOS[Math.min(fallbackFailures, FALLBACK_PAUSE_NANOS.length) - 1];
                if (clock.getAsLong() - fallbackFailedNanos < pause) {
                    failures.add(new AudioCaptureException(fallback.name() + " failed recently and is paused"));
                    return null;
                }
            }
        }
        try {
            AudioCaptureDevice device = fallback.open(id);
            // "openal:" alone means the system default, whatever that is by now.
            if (FALLBACK_DEFAULT.equals(id)
                && MicrophoneNames.kind(device.description()) == MicrophoneNames.Kind.LOOPBACK) {
                device.close();
                throw new AudioCaptureException(
                    "the system default records the computer itself: " + device.description());
            }
            synchronized (this) {
                fallbackFailures = 0;
            }
            return new Found(device, id, chosen);
        } catch (AudioCaptureException failure) {
            synchronized (this) {
                fallbackFailures++;
                fallbackFailedNanos = clock.getAsLong();
            }
            failures.add(failure);
            return null;
        }
    }

    private static boolean isFallback(String id) {
        return id.startsWith(OpenALCaptureBackend.ID_PREFIX);
    }

    private synchronized boolean isStalled(String id) {
        Long until = stalled.get(id);
        if (until == null) return false;
        if (clock.getAsLong() - until < 0L) return true;
        stalled.remove(id);
        return false;
    }

    private static AudioCaptureException noMicrophone(List<AudioCaptureException> failures) {
        StringBuilder message = new StringBuilder("No audio capture backend could open a microphone");
        for (int i = 0; i < failures.size(); i++) {
            message.append(i == 0 ? " (" : "; ")
                .append(
                    failures.get(i)
                        .getMessage());
        }
        if (!failures.isEmpty()) message.append(')');
        AudioCaptureException combined = new AudioCaptureException(message.toString());
        for (AudioCaptureException failure : failures) combined.addSuppressed(failure);
        return combined;
    }

    /** The device list changed: every device deserves a fresh try. */
    synchronized void forgetFailures() {
        fallbackFailures = 0;
        stalled.clear();
    }

    /** The player asked for this device. What is known about the others still helps the automatic search. */
    synchronized void forgetFailures(String deviceId) {
        fallbackFailures = 0;
        if (!deviceId.isEmpty()) stalled.remove(deviceId);
    }

    @Override
    public String deviceFingerprint() {
        StringBuilder ids = new StringBuilder();
        for (AudioCaptureDeviceInfo device : primary.listDevices()) ids.append(device.id())
            .append('\n');
        return ids.toString();
    }

    @Override
    public List<AudioCaptureDeviceInfo> listDevices() {
        List<AudioCaptureDeviceInfo> result = new ArrayList<>(primary.listDevices());
        if (fallback != null) result.addAll(fallback.listDevices());
        return Collections.unmodifiableList(result);
    }

    @Override
    public String name() {
        return name;
    }

    private final class Found implements AudioCaptureDevice {

        private final AudioCaptureDevice device;
        private final String id;
        private final boolean chosen;
        private volatile long lastSampleNanos = clock.getAsLong();
        private volatile boolean delivered;

        private Found(AudioCaptureDevice device, String id, boolean chosen) {
            this.device = device;
            this.id = id;
            this.chosen = chosen;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) {
            int read = device.read(buffer, offset, length);
            if (read > 0) {
                delivered = true;
                lastSampleNanos = clock.getAsLong();
            }
            return read;
        }

        @Override
        public String backendName() {
            return device.backendName();
        }

        @Override
        public String description() {
            return device.description();
        }

        @Override
        public boolean isPlayerChoice() {
            return chosen;
        }

        @Override
        public void close() {
            long now = clock.getAsLong();
            long limit = isFallback(id) ? SILENT_FALLBACK_NANOS : SILENT_OPEN_NANOS;
            if (now - lastSampleNanos >= limit) {
                synchronized (AutoCaptureBackend.this) {
                    stalled.put(id, now + (delivered ? STOPPED_SENDING_NANOS : NEVER_SENT_NANOS));
                }
            }
            device.close();
        }
    }
}
