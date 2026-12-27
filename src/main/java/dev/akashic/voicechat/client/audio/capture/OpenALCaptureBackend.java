package dev.akashic.voicechat.client.audio.capture;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.locks.LockSupport;

import org.lwjgl.BufferUtils;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.ALC11;
import org.lwjgl.openal.ALCcontext;
import org.lwjgl.openal.ALCdevice;

import dev.akashic.voicechat.client.AndroidRuntime;
import dev.akashic.voicechat.client.audio.OpenAlAccess;
import dev.akashic.voicechat.common.codec.AudioFormatSpec;

public final class OpenALCaptureBackend implements AudioCaptureBackend {

    public static final OpenALCaptureBackend INSTANCE = new OpenALCaptureBackend();
    public static final String ID_PREFIX = "openal:";

    private static final Set<Device> ACTIVE = new HashSet<>();
    private static final int CAPTURE_BUFFER_SAMPLES = AudioFormatSpec.FRAME_SAMPLES * 8;
    private static final long EMPTY_POLL_NANOS = 1_000_000L;

    private OpenALCaptureBackend() {}

    @Override
    public AudioCaptureDevice open(String deviceId) throws AudioCaptureException {
        synchronized (OpenAlAccess.LOCK) {
            return openLocked(deviceId);
        }
    }

    private AudioCaptureDevice openLocked(String deviceId) throws AudioCaptureException {
        ALCcontext owner = OpenAlAccess.context();
        if (OpenAlAccess.paused() || owner == null) {
            throw new AudioCaptureException("OpenAL is not initialized or unavailable");
        }
        String deviceName = deviceName(deviceId);
        // Listing is cheap. A failing open is not, and the game waits on this lock.
        // The list of an Android launcher proves nothing, and there is no other way to its microphone.
        if (deviceName.isEmpty() && !AndroidRuntime.isPresent() && noCaptureDevice()) {
            throw new AudioCaptureException("OpenAL lists no capture device");
        }
        ALCdevice device = null;
        try {
            device = ALC11.alcCaptureOpenDevice(
                deviceName.isEmpty() ? null : deviceName,
                AudioFormatSpec.SAMPLE_RATE,
                AL10.AL_FORMAT_MONO16,
                CAPTURE_BUFFER_SAMPLES);
            if (device == null) {
                throw new AudioCaptureException("OpenAL capture device could not be opened");
            }
            ALC11.alcCaptureStart(device);
            int error = ALC10.alcGetError(device);
            if (error != ALC10.ALC_NO_ERROR) {
                throw new AudioCaptureException("OpenAL capture start failed with ALC error " + error);
            }
            String description = deviceName.isEmpty() ? defaultDeviceName() : deviceName;
            Device opened = new Device(device, description, owner);
            ACTIVE.add(opened);
            return opened;
        } catch (AudioCaptureException e) {
            safeClose(device);
            throw e;
        } catch (Throwable t) {
            rethrowFatal(t);
            safeClose(device);
            throw new AudioCaptureException("OpenAL capture unavailable", t);
        }
    }

    @Override
    public boolean isReady() {
        synchronized (OpenAlAccess.LOCK) {
            return !OpenAlAccess.paused() && OpenAlAccess.context() != null;
        }
    }

    @Override
    public List<AudioCaptureDeviceInfo> listDevices() {
        String name = "OpenAL default microphone";
        synchronized (OpenAlAccess.LOCK) {
            if (!OpenAlAccess.paused() && OpenAlAccess.context() != null) {
                try {
                    String detected = defaultDeviceName();
                    if (!detected.isEmpty()) name = "OpenAL: " + detected;
                } catch (Throwable failure) {
                    rethrowFatal(failure);
                    // Keep the synthetic default. Enumeration must never break the GUI.
                }
            }
        }
        return Collections.singletonList(new AudioCaptureDeviceInfo(ID_PREFIX, name));
    }

    @Override
    public String name() {
        return "OpenAL Capture";
    }

    private static String deviceName(String deviceId) throws AudioCaptureException {
        if (deviceId == null || deviceId.isEmpty() || ID_PREFIX.equals(deviceId)) return "";
        if (!deviceId.startsWith(ID_PREFIX)) {
            throw new AudioCaptureException("Selected microphone does not belong to the OpenAL backend: " + deviceId);
        }
        return deviceId.substring(ID_PREFIX.length());
    }

    /** True only when OpenAL answers that the list is empty. Any doubt leaves the decision to the real open. */
    private static boolean noCaptureDevice() {
        try {
            ALC10.alcGetError(null);
            String devices = ALC10.alcGetString(null, ALC11.ALC_CAPTURE_DEVICE_SPECIFIER);
            // LWJGL 2 answers null for an empty list, and so does a missing extension, which also sets an error.
            if (ALC10.alcGetError(null) != ALC10.ALC_NO_ERROR) return false;
            return devices == null || devices.isEmpty();
        } catch (Throwable failure) {
            rethrowFatal(failure);
            return false;
        }
    }

    private static String defaultDeviceName() {
        String name = ALC10.alcGetString(null, ALC11.ALC_CAPTURE_DEFAULT_DEVICE_SPECIFIER);
        return name != null ? name : "";
    }

    private static void rethrowFatal(Throwable failure) {
        if (failure instanceof VirtualMachineError fatal) throw fatal;
    }

    /** Release both the meter and live capture before our own restart unloads their driver. */
    public static void beforeSoundRestart() {
        // On LWJGL 3 nothing is unloaded, and the microphone goes on through the restart.
        if (OpenAlAccess.libraryStaysLoaded()) return;
        synchronized (OpenAlAccess.LOCK) {
            for (Device capture : ACTIVE.toArray(new Device[0])) capture.close();
        }
    }

    private static void safeClose(ALCdevice device) {
        if (device == null) return;
        try {
            ALC11.alcCaptureStop(device);
        } catch (Throwable ignored) {
            // best effort
        }
        try {
            ALC11.alcCaptureCloseDevice(device);
        } catch (Throwable ignored) {
            // best effort
        }
    }

    private static final class Device implements AudioCaptureDevice {

        private final ALCcontext owner;
        private final ALCdevice device;
        private final String description;
        private final IntBuffer availableScratch = BufferUtils.createIntBuffer(1);
        private final ByteBuffer captureScratch = BufferUtils.createByteBuffer(AudioFormatSpec.FRAME_BYTES_PCM_S16);
        private volatile boolean closed;

        private Device(ALCdevice device, String description, ALCcontext owner) {
            this.owner = owner;
            this.device = device;
            this.description = description == null || description.isEmpty() ? "<OpenAL default>" : description;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) {
            if (buffer == null) throw new IllegalArgumentException("buffer");
            if (offset < 0 || length < 0 || offset > buffer.length - length) {
                throw new IndexOutOfBoundsException();
            }
            if (length < 2) return 0;

            long since = System.nanoTime();
            // A capture device does not belong to the game's context. Only LWJGL 2 ties them together, by unloading the
            // library; on LWJGL 3 the microphone waits for nobody, or a long tick would overrun its 160 ms buffer.
            boolean independent = OpenAlAccess.libraryStaysLoaded();
            while (!closed) {
                synchronized (independent ? this : OpenAlAccess.LOCK) {
                    if (independent || !OpenAlAccess.paused()) {
                        if (!independent && owner != OpenAlAccess.context()) return -1;
                        try {
                            if (closed) return -1;
                            int available = availableSamples();
                            if (available < 0) return -1;
                            if (available > 0) {
                                int samples = Math.min(available, Math.min(length / 2, AudioFormatSpec.FRAME_SAMPLES));
                                int bytes = samples * 2;
                                captureScratch.clear();
                                captureScratch.limit(bytes);
                                ALC11.alcCaptureSamples(device, captureScratch, samples);
                                if (ALC10.alcGetError(device) != ALC10.ALC_NO_ERROR) return -1;
                                captureScratch.position(0);
                                captureScratch.limit(bytes);
                                captureScratch.get(buffer, offset, bytes);
                                return bytes;
                            }
                        } catch (RuntimeException | LinkageError lostDevice) {
                            return -1;
                        }
                    }
                }
                // A disconnected capture device may report zero forever, even with a healthy output.
                if (System.nanoTime() - since >= 2_000_000_000L) return -1;
                if (Thread.currentThread()
                    .isInterrupted()) return 0;
                LockSupport.parkNanos(EMPTY_POLL_NANOS);
            }
            return -1;
        }

        private int availableSamples() {
            availableScratch.clear();
            availableScratch.put(0, 0);
            ALC10.alcGetInteger(device, ALC11.ALC_CAPTURE_SAMPLES, availableScratch);
            if (ALC10.alcGetError(device) != ALC10.ALC_NO_ERROR) return -1;
            return availableScratch.get(0);
        }

        @Override
        public String backendName() {
            return "OpenAL Capture";
        }

        @Override
        public String description() {
            return description;
        }

        @Override
        public void close() {
            synchronized (OpenAlAccess.LOCK) {
                if (closed) return;
                ACTIVE.remove(this);
                if (OpenAlAccess.libraryStaysLoaded()) {
                    // The device outlives the engine it was opened with. Leaving it open would keep the microphone
                    // busy.
                    synchronized (this) {
                        closed = true;
                        safeClose(device);
                    }
                    return;
                }
                closed = true;
                OpenAlAccess.cleanup(() -> { if (owner == OpenAlAccess.context()) safeClose(device); });
            }
        }
    }
}
