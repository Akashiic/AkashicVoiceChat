package dev.akashic.voicechat.client;

import dev.akashic.voicechat.AkashicVoiceChat;
import dev.akashic.voicechat.api.AkashicVoiceChatClientHooks;
import dev.akashic.voicechat.client.audio.capture.AudioCaptureBackends;
import dev.akashic.voicechat.client.audio.capture.AudioCaptureDevice;
import dev.akashic.voicechat.client.audio.capture.AudioCaptureException;
import dev.akashic.voicechat.client.audio.capture.MicCaptureSession;
import dev.akashic.voicechat.common.codec.AudioFormatSpec;
import dev.akashic.voicechat.common.codec.OpusCodecFactory;
import dev.akashic.voicechat.common.codec.OpusEncoder;
import dev.akashic.voicechat.config.AkashicVoiceChatConfig;

public final class MicCapture {

    public interface FrameSink {

        void onFrame(int sequence, byte[] opusPayload, int payloadLength);

        default boolean sendAuthorizedFrame(int sequence, byte[] opusPayload, int payloadLength,
            MicGate.TransmissionState authorization) {
            if (!MicGate.permitsTransmission(authorization)) return false;
            onFrame(sequence, opusPayload, payloadLength);
            return true;
        }
    }

    private static final long STALL_NANOS = 5_000_000_000L;

    private final FrameSink sink;
    private final String deviceId;
    private volatile MicCaptureSession session;
    private Thread thread;
    private volatile boolean playerChoice = true;
    private volatile long startedNanos;
    private volatile long lastSampleNanos;

    public MicCapture(FrameSink sink) {
        this(sink, "");
    }

    public MicCapture(FrameSink sink, String deviceId) {
        this.sink = sink;
        this.deviceId = deviceId != null ? deviceId : "";
    }

    public synchronized void start() throws AudioCaptureException {
        if (isRunning()) return;
        start(
            AudioCaptureBackends.get()
                .open(deviceId));
    }

    /** Takes over a device that is already open, and closes it if capture cannot start. */
    synchronized void start(AudioCaptureDevice opened) {
        final OpusEncoder created;
        try {
            created = OpusCodecFactory.createEncoder();
        } catch (RuntimeException failure) {
            try {
                opened.close();
            } catch (RuntimeException closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
        playerChoice = opened.isPlayerChoice();
        startedNanos = System.nanoTime();
        lastSampleNanos = startedNanos;
        final MicCaptureSession started = new MicCaptureSession(opened, created);
        Thread worker = new Thread(() -> loop(started), "AkashicVoiceChat-Mic");
        worker.setDaemon(true);
        session = started;
        thread = worker;
        try {
            worker.start();
        } catch (RuntimeException | Error failure) {
            session = null;
            thread = null;
            try {
                started.finish();
            } catch (RuntimeException closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
        AkashicVoiceChat.LOG.info(
            "Microphone capture started ({} Hz, {}-sample frames, backend={}, device={})",
            AudioFormatSpec.SAMPLE_RATE,
            AudioFormatSpec.FRAME_SAMPLES,
            opened.backendName(),
            opened.description());
    }

    public boolean isRunning() {
        MicCaptureSession current = session;
        return current != null && current.isRunning();
    }

    /** The device is open but has gone quiet at the driver level. Even a muted microphone keeps sending samples. */
    boolean isStalled(long nowNanos) {
        return isRunning() && nowNanos - lastSampleNanos >= STALL_NANOS;
    }

    long runNanos(long nowNanos) {
        return nowNanos - startedNanos;
    }

    boolean isPlayerChoice() {
        return playerChoice;
    }

    public synchronized void stop() {
        MicCaptureSession current = session;
        session = null;
        Thread worker = thread;
        thread = null;
        if (current == null) return;
        if (worker != null && worker != Thread.currentThread()) worker.interrupt();
        try {
            current.requestStop();
        } catch (RuntimeException failure) {
            AkashicVoiceChat.LOG.debug("Microphone backend close failed", failure);
        }
        AkashicVoiceChat.LOG.info("Microphone capture stopped");
    }

    private void loop(MicCaptureSession current) {
        try {
            byte[] pcmBytes = new byte[AudioFormatSpec.FRAME_BYTES_PCM_S16];
            short[] pcm = new short[AudioFormatSpec.FRAME_SAMPLES];
            byte[] opusOut = new byte[AudioFormatSpec.MAX_OPUS_PAYLOAD];
            double[] highPassState = new double[2];
            int sequence = 0;
            SpeechGate speech = new SpeechGate(
                frames(AkashicVoiceChatConfig.voicePreRollMillis()),
                frames(AkashicVoiceChatConfig.voiceTailMillis()),
                AudioFormatSpec.FRAME_SAMPLES);
            while (current.isRunning()) {
                MicGate.TransmissionState authorization = MicGate.transmissionState();
                int read = 0;
                while (read < pcmBytes.length && current.isRunning()) {
                    int remaining = pcmBytes.length - read;
                    int n = current.read(pcmBytes, read, remaining);
                    if (n < 0) return;
                    if (n > remaining) throw new IllegalStateException("Invalid microphone read length");
                    if (n == 0) {
                        Thread.sleep(2L);
                        continue;
                    }
                    read += n;
                    lastSampleNanos = System.nanoTime();
                }
                if (!current.isRunning()) return;
                for (int i = 0; i < AudioFormatSpec.FRAME_SAMPLES; i++) {
                    int lo = pcmBytes[i * 2] & 0xFF;
                    int hi = pcmBytes[i * 2 + 1];
                    pcm[i] = (short) ((hi << 8) | lo);
                }
                applyAmplification(pcm, AkashicVoiceChatConfig.micAmplification());
                if (AkashicVoiceChatConfig.noiseSuppression()) applyHighPass(pcm, highPassState);
                int count = framesToSend(speech, pcm, authorization);
                AkashicVoiceChatClientHooks.dispatchMicFrame(pcm, AudioFormatSpec.SAMPLE_RATE, count > 0);
                // More than one frame only when voice activation opens: the pre-roll goes out first, in order.
                for (int i = 0; i < count; i++) {
                    int length = current.encode(speech.frame(i, count, pcm), opusOut);
                    if (!current.isRunning()) return;
                    if (sink.sendAuthorizedFrame(sequence, opusOut, length, authorization)) {
                        sequence++;
                        MicGate.markTransmitted();
                    }
                }
                if (count > 1) speech.sent();
            }
        } catch (InterruptedException expected) {
            Thread.currentThread()
                .interrupt();
        } catch (RuntimeException failure) {
            if (current.isRunning()) {
                AkashicVoiceChat.LOG.warn("Microphone capture/encode failed; recovery will reopen it", failure);
            }
        } finally {
            try {
                current.finish();
            } catch (RuntimeException failure) {
                AkashicVoiceChat.LOG.debug("Microphone resource cleanup failed", failure);
            }
        }
    }

    private static int framesToSend(SpeechGate speech, short[] pcm, MicGate.TransmissionState authorization) {
        if (MicGate.mode() != MicGate.Mode.VOICE) return MicGate.shouldTransmit(pcm, authorization) ? 1 : 0;
        if (!MicGate.permitsCapture(authorization)) {
            speech.reset();
            return 0;
        }
        return speech.offer(pcm, MicGate.computeRms(pcm), AkashicVoiceChatConfig.thresholdRms(), authorization);
    }

    private static int frames(int millis) {
        return (millis + AudioFormatSpec.FRAME_DURATION_MS - 1) / AudioFormatSpec.FRAME_DURATION_MS;
    }

    private static void applyAmplification(short[] pcm, double gain) {
        if (Math.abs(gain - 1.0) < 1e-4) return;
        for (int i = 0; i < pcm.length; i++) {
            int v = (int) Math.round(pcm[i] * gain);
            if (v > Short.MAX_VALUE) v = Short.MAX_VALUE;
            else if (v < Short.MIN_VALUE) v = Short.MIN_VALUE;
            pcm[i] = (short) v;
        }
    }

    /**
     * Single-pole high-pass at ~120 Hz. Removes DC bias and low-frequency rumble — the
     * cheap-but-noticeable kind of "noise suppression". Not RNNoise.
     */
    private static void applyHighPass(short[] pcm, double[] state) {
        final double a = 0.985;
        for (int i = 0; i < pcm.length; i++) {
            double x = pcm[i];
            double y = a * (state[1] + x - state[0]);
            state[0] = x;
            state[1] = y;
            int iy = (int) Math.round(y);
            if (iy > Short.MAX_VALUE) iy = Short.MAX_VALUE;
            else if (iy < Short.MIN_VALUE) iy = Short.MIN_VALUE;
            pcm[i] = (short) iy;
        }
    }
}
