package dev.akashic.voicechat.client.audio.capture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.locks.LockSupport;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.TargetDataLine;

import dev.akashic.voicechat.common.codec.AudioFormatSpec;

public final class JavaSoundCaptureBackend implements AudioCaptureBackend {

    public static final JavaSoundCaptureBackend INSTANCE = new JavaSoundCaptureBackend();
    public static final String ID_PREFIX = "javasound:";
    static final String SYSTEM_DEFAULT = "<system default>";
    /** 240 ms. It is read as it fills, so it adds no delay. It only lets the voice survive a longer pause. */
    private static final int BUFFER_FRAMES = 12;
    private static final long POLL_NANOS = 1_500_000L;
    private static final long POLL_LIMIT_NANOS = 200_000_000L;
    private static final int SAMPLE_BYTES = 2;

    private JavaSoundCaptureBackend() {}

    @Override
    public AudioCaptureDevice open(String deviceId) throws AudioCaptureException {
        try {
            return openLine(deviceId);
        } catch (LinkageError failure) {
            // An Android launcher's Java can lack javax.sound. The search has to go on to OpenAL.
            throw new AudioCaptureException("this Java has no JavaSound", failure);
        }
    }

    private static AudioCaptureDevice openLine(String deviceId) throws AudioCaptureException {
        AudioFormat format = captureFormat();
        DataLine.Info lineInfo = new DataLine.Info(TargetDataLine.class, format);
        String mixerName = mixerName(deviceId);
        Mixer.Info mixerInfo = findMixer(mixerName, lineInfo);
        if (!mixerName.isEmpty() && mixerInfo == null) {
            throw new AudioCaptureException("Selected JavaSound microphone was not found: " + mixerName);
        }
        try {
            TargetDataLine line;
            if (mixerInfo != null) {
                Mixer mixer = AudioSystem.getMixer(mixerInfo);
                if (!mixer.isLineSupported(lineInfo)) {
                    throw new AudioCaptureException("Selected mixer does not support 48 kHz mono PCM: " + mixerName);
                }
                line = (TargetDataLine) mixer.getLine(lineInfo);
            } else {
                if (!AudioSystem.isLineSupported(lineInfo)) {
                    throw new AudioCaptureException("No JavaSound microphone supports 48 kHz mono PCM");
                }
                line = (TargetDataLine) AudioSystem.getLine(lineInfo);
            }
            try {
                line.open(format, AudioFormatSpec.FRAME_BYTES_PCM_S16 * BUFFER_FRAMES);
                line.start();
            } catch (LineUnavailableException | RuntimeException failure) {
                line.close();
                throw failure;
            }
            return new Device(line, mixerInfo != null ? mixerInfo.getName() : SYSTEM_DEFAULT);
        } catch (AudioCaptureException e) {
            throw e;
        } catch (LineUnavailableException e) {
            throw new AudioCaptureException("JavaSound microphone line unavailable", e);
        } catch (IllegalArgumentException e) {
            throw new AudioCaptureException("JavaSound microphone device unavailable", e);
        } catch (Throwable failure) {
            rethrowFatal(failure);
            throw new AudioCaptureException("JavaSound capture unavailable", failure);
        }
    }

    @Override
    public List<AudioCaptureDeviceInfo> listDevices() {
        List<AudioCaptureDeviceInfo> result = new ArrayList<>();
        DataLine.Info lineInfo;
        Mixer.Info[] mixerInfos;
        try {
            lineInfo = new DataLine.Info(TargetDataLine.class, captureFormat());
            mixerInfos = AudioSystem.getMixerInfo();
        } catch (Throwable failure) {
            rethrowFatal(failure);
            return Collections.emptyList();
        }
        for (Mixer.Info info : mixerInfos) {
            try {
                Mixer mixer = AudioSystem.getMixer(info);
                if (mixer.isLineSupported(lineInfo)) {
                    result.add(new AudioCaptureDeviceInfo(ID_PREFIX + info.getName(), info.getName()));
                }
            } catch (Throwable failure) {
                rethrowFatal(failure);
                // Unsupported/broken mixers are omitted from the selectable list.
            }
        }
        return Collections.unmodifiableList(result);
    }

    @Override
    public String name() {
        return "JavaSound";
    }

    private static void rethrowFatal(Throwable failure) {
        if (failure instanceof VirtualMachineError fatal) throw fatal;
    }

    private static AudioFormat captureFormat() {
        return new AudioFormat(AudioFormatSpec.SAMPLE_RATE, 16, AudioFormatSpec.CHANNELS, true, false);
    }

    static String mixerName(String deviceId) {
        if (deviceId == null || deviceId.isEmpty()) return "";
        if (deviceId.startsWith(ID_PREFIX)) return deviceId.substring(ID_PREFIX.length());
        // Compatibility with alpha configs that persisted the raw JavaSound mixer name.
        return deviceId;
    }

    private static Mixer.Info findMixer(String name, DataLine.Info lineInfo) throws AudioCaptureException {
        if (name == null || name.isEmpty()) return null;
        try {
            Mixer.Info sameName = null;
            for (Mixer.Info info : AudioSystem.getMixerInfo()) {
                if (!name.equals(info.getName())) continue;
                // An output can share the name of the microphone it belongs to.
                if (AudioSystem.getMixer(info)
                    .isLineSupported(lineInfo)) return info;
                if (sameName == null) sameName = info;
            }
            return sameName;
        } catch (Throwable failure) {
            rethrowFatal(failure);
            throw new AudioCaptureException("JavaSound device enumeration unavailable", failure);
        }
    }

    static final class Device implements AudioCaptureDevice {

        private final TargetDataLine line;
        private final String description;

        Device(TargetDataLine line, String description) {
            this.line = line;
            this.description = description;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) {
            // A blocking read looks at the line four times per buffer, so frames would leave tens of milliseconds
            // late and in pairs. Looking more often sends each one as soon as it is complete.
            long since = System.nanoTime();
            int available;
            while ((available = line.available() / SAMPLE_BYTES * SAMPLE_BYTES) <= 0) {
                if (!line.isOpen()) return -1;
                if (Thread.currentThread()
                    .isInterrupted()) return 0;
                // A driver that does not report what is available still gets the blocking read.
                if (System.nanoTime() - since >= POLL_LIMIT_NANOS) return line.read(buffer, offset, length);
                LockSupport.parkNanos(POLL_NANOS);
            }
            return line.read(buffer, offset, Math.min(length, available));
        }

        @Override
        public String backendName() {
            return "JavaSound";
        }

        @Override
        public String description() {
            return description;
        }

        @Override
        public void close() {
            try {
                line.stop();
            } finally {
                line.close();
            }
        }
    }
}
