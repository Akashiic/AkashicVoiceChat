package dev.akashic.voicechat.client.audio;

import java.util.concurrent.locks.LockSupport;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.SourceDataLine;

import dev.akashic.voicechat.AkashicVoiceChat;
import dev.akashic.voicechat.client.MicGate;
import dev.akashic.voicechat.client.audio.capture.AudioCaptureBackends;
import dev.akashic.voicechat.client.audio.capture.AudioCaptureDevice;
import dev.akashic.voicechat.client.audio.capture.AudioCaptureException;
import dev.akashic.voicechat.client.audio.enhance.MicEnhancer;
import dev.akashic.voicechat.client.audio.enhance.MicVerdict;
import dev.akashic.voicechat.common.codec.AudioFormatSpec;
import dev.akashic.voicechat.config.AkashicVoiceChatConfig;

/**
 * Test-only capture meter using the same capture backend SPI as live voice. With loopback, the player hears what the
 * others would: the voice after everything the settings do to it, and after the codec.
 */
public final class MicLevelMonitor {

    private static final long STALL_NANOS = 5_000_000_000L;
    private static final long REOPEN_MILLIS = 1_000L;

    private final String deviceId;
    private final boolean loopback;

    private volatile AudioCaptureDevice capture;
    private SourceDataLine outLine;
    private Thread thread;
    private volatile boolean running;
    private volatile double latestRms;
    private volatile String error;
    private volatile String deviceName;
    private volatile long lastSampleNanos;
    private volatile MicEnhancer enhancer;
    private volatile boolean howled;

    public MicLevelMonitor(String deviceId) {
        this(deviceId, false);
    }

    public MicLevelMonitor(String deviceId, boolean loopback) {
        this.deviceId = deviceId != null ? deviceId : "";
        this.loopback = loopback;
    }

    /** Returns at once. Opening a device can take long and callers draw the game. */
    public synchronized void start() {
        if (running) return;
        error = null;
        deviceName = null;
        enhancer = null;
        howled = false;
        running = true;
        AudioCaptureBackends.forgetFailures(deviceId);
        run(this::openAndMonitor);
    }

    private void run(Runnable work) {
        thread = new Thread(work, "AkashicVoiceChat-MicTest");
        thread.setDaemon(true);
        thread.start();
    }

    /** Closing a device that sent nothing makes the automatic search try the others first, as live voice does. */
    private synchronized void reopen(AudioCaptureDevice dead) {
        if (!running || capture != dead) return;
        capture = null;
        deviceName = null;
        latestRms = 0.0;
        closeLoopback();
        run(() -> {
            closeQuietly(dead);
            try {
                Thread.sleep(REOPEN_MILLIS);
            } catch (InterruptedException stopped) {
                return;
            }
            openAndMonitor();
        });
    }

    private void openAndMonitor() {
        AudioCaptureDevice opened;
        try {
            opened = AudioCaptureBackends.get()
                .open(deviceId);
        } catch (AudioCaptureException e) {
            fail(e.getMessage());
            AkashicVoiceChat.LOG.debug("Mic level monitor capture unavailable: {}", e.getMessage());
            return;
        } catch (Throwable t) {
            rethrowFatal(t);
            fail(
                t.getMessage() != null ? t.getMessage()
                    : t.getClass()
                        .getSimpleName());
            AkashicVoiceChat.LOG.warn("Mic level monitor failed", t);
            return;
        }
        // Opened before the monitor is taken, because the game thread needs it to close the screen.
        SourceDataLine output = loopback ? openLoopback() : null;
        boolean current;
        synchronized (this) {
            current = running && thread == Thread.currentThread();
            if (current) {
                lastSampleNanos = System.nanoTime();
                capture = opened;
                deviceName = opened.description();
                outLine = output;
            }
        }
        if (current) {
            monitor(opened);
        } else {
            closeQuietly(opened);
            closeLine(output);
        }
    }

    private synchronized void fail(String message) {
        if (thread != Thread.currentThread()) return;
        error = message;
        running = false;
        thread = null;
    }

    private static SourceDataLine openLoopback() {
        SourceDataLine line = null;
        try {
            AudioFormat format = new AudioFormat(
                AudioFormatSpec.SAMPLE_RATE,
                16,
                AudioFormatSpec.CHANNELS,
                true,
                false);
            DataLine.Info outInfo = new DataLine.Info(SourceDataLine.class, format);
            line = (SourceDataLine) AudioSystem.getLine(outInfo);
            line.open(format, AudioFormatSpec.FRAME_BYTES_PCM_S16 * 8);
            line.start();
            return line;
        } catch (Throwable t) {
            rethrowFatal(t);
            AkashicVoiceChat.LOG.debug("Mic test loopback unavailable: {}", t.getMessage());
            closeLine(line);
            return null;
        }
    }

    public synchronized void stop() {
        running = false;
        if (thread != null && thread != Thread.currentThread()) thread.interrupt();
        thread = null;
        closeCapture();
        closeLoopback();
        latestRms = 0.0;
        deviceName = null;
    }

    /** Screens ask for this while they draw, so it also notices a device that went quiet at the driver level. */
    public double latestRms() {
        AudioCaptureDevice current = capture;
        if (current != null && System.nanoTime() - lastSampleNanos >= STALL_NANOS) reopen(current);
        return latestRms;
    }

    /** What the test found out about this microphone, or null while it knows nothing. */
    public MicVerdict verdict() {
        MicEnhancer current = enhancer;
        if (current == null) return null;
        return MicVerdict.of(
            current.report(),
            MicEnhancer.Settings.configured(true),
            MicGate.mode() == MicGate.Mode.VOICE,
            AkashicVoiceChatConfig.thresholdDb());
    }

    /** Null while nothing is being tested. */
    public MicEnhancer.Report report() {
        MicEnhancer current = enhancer;
        return current != null ? current.report() : null;
    }

    /** The speakers fed the microphone, so the player's own voice is not played any more. */
    public boolean howled() {
        return howled;
    }

    public String error() {
        return error;
    }

    /** The device that really opened, or null while none did. */
    public String deviceName() {
        return deviceName;
    }

    private void monitor(AudioCaptureDevice session) {
        try {
            loop(session);
            reopen(session);
        } catch (RuntimeException | LinkageError failure) {
            synchronized (this) {
                if (capture == session) error = failure.getMessage();
            }
        } finally {
            synchronized (this) {
                if (capture == session) stop();
            }
        }
    }

    private void loop(AudioCaptureDevice session) {
        if (!loopback) {
            loop(session, null, null);
            return;
        }
        MicEnhancer processing = new MicEnhancer(session.description());
        enhancer = processing;
        try (VoiceRoundTrip codec = new VoiceRoundTrip()) {
            loop(session, processing, codec);
        }
    }

    private void loop(AudioCaptureDevice session, MicEnhancer processing, VoiceRoundTrip codec) {
        HowlGuard guard = new HowlGuard();
        byte[] pcmBytes = new byte[AudioFormatSpec.FRAME_BYTES_PCM_S16];
        short[] pcm = new short[AudioFormatSpec.FRAME_SAMPLES];
        while (running) {
            int read = 0;
            while (read < pcmBytes.length && running) {
                if (capture != session) return;
                int n = session.read(pcmBytes, read, pcmBytes.length - read);
                if (n < 0 || capture != session) return;
                if (n == 0) {
                    LockSupport.parkNanos(2_000_000L);
                    continue;
                }
                read += n;
                lastSampleNanos = System.nanoTime();
            }
            if (!running) return;
            decodePcm(pcmBytes, pcm);
            if (processing == null) {
                latestRms = MicGate.computeRms(pcm);
                continue;
            }
            latestRms = processing.process(pcm, true, session, MicEnhancer.Settings.configured(true));
            codec.pass(pcm);
            if (guard.hear(MicGate.computeRms(pcm))) {
                howled = true;
                continue;
            }
            encodePcm(pcm, pcmBytes);
            writeLoopback(pcmBytes);
        }
    }

    private static void decodePcm(byte[] bytes, short[] pcm) {
        for (int i = 0; i < AudioFormatSpec.FRAME_SAMPLES; i++) {
            int lo = bytes[i * 2] & 0xFF;
            int hi = bytes[i * 2 + 1];
            pcm[i] = (short) ((hi << 8) | lo);
        }
    }

    private static void encodePcm(short[] pcm, byte[] bytes) {
        for (int i = 0; i < AudioFormatSpec.FRAME_SAMPLES; i++) {
            bytes[i * 2] = (byte) pcm[i];
            bytes[i * 2 + 1] = (byte) (pcm[i] >> 8);
        }
    }

    private void writeLoopback(byte[] pcmBytes) {
        SourceDataLine output = outLine;
        if (output == null) return;
        try {
            output.write(pcmBytes, 0, pcmBytes.length);
        } catch (Throwable t) {
            rethrowFatal(t);
            AkashicVoiceChat.LOG.debug("Loopback write failed", t);
        }
    }

    private void closeCapture() {
        AudioCaptureDevice current = capture;
        capture = null;
        if (current != null) closeQuietly(current);
    }

    private static void closeQuietly(AudioCaptureDevice device) {
        try {
            device.close();
        } catch (RuntimeException ignored) {
            // best effort test cleanup
        }
    }

    private void closeLoopback() {
        SourceDataLine output = outLine;
        outLine = null;
        closeLine(output);
    }

    private static void closeLine(SourceDataLine output) {
        if (output == null) return;
        try {
            output.stop();
        } catch (RuntimeException ignored) {
            // best effort
        }
        try {
            output.close();
        } catch (RuntimeException ignored) {
            // best effort
        }
    }

    private static void rethrowFatal(Throwable failure) {
        if (failure instanceof VirtualMachineError fatal) throw fatal;
    }
}
