package dev.akashic.voicechat.client;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import dev.akashic.voicechat.client.audio.MicLevelMonitor;
import dev.akashic.voicechat.client.audio.capture.AudioCaptureBackend;
import dev.akashic.voicechat.client.audio.capture.AudioCaptureBackends;
import dev.akashic.voicechat.client.audio.capture.AudioCaptureDevice;
import dev.akashic.voicechat.client.audio.capture.AudioCaptureDeviceInfo;
import dev.akashic.voicechat.client.audio.capture.AudioCaptureException;
import dev.akashic.voicechat.config.AkashicVoiceChatConfig;

/** The live microphone thread of a real VoiceClient, driven by a scripted backend. No audio hardware is opened. */
public final class MicSupervisionSmoke {

    private static final long SECOND = 1_000_000_000L;

    public static void main(String[] args) throws Exception {
        missingMicrophoneGetsCheaper();
        try {
            startCreatesTheMicrophoneThread();
            slowOpenNeverBlocksTheGame();
            pluggedMicrophoneIsPickedUp();
            deadDriverIsReplaced();
            busySelectionIsRetried();
            newSelectionBeatsALateOpen();
            meterLeavesSilentDevice();
        } finally {
            AudioCaptureBackends.clearOverride();
        }
        System.out.println("mic-supervision-smoke-ok: 8 scenarios");
    }

    private static void missingMicrophoneGetsCheaper() {
        MicRetryPolicy policy = new MicRetryPolicy();
        long start = Long.MAX_VALUE - 5L * SECOND; // System.nanoTime may be negative or wrap.
        int attempts = 0;
        for (int second = 0; second < 3000; second++) {
            long now = start + second * SECOND;
            if (!policy.isDue(now)) continue;
            attempts++;
            policy.failed(now);
        }
        // The released client made 1000 attempts in the same 50 minutes.
        require(attempts > 40 && attempts < 60, attempts + " attempts in 50 minutes");
        policy.retryNow();
        require(policy.isDue(start), "a retry request is immediate");
        policy.lost(start, 60L * SECOND);
        require(!policy.isDue(start) && policy.isDue(start + SECOND), "a healthy capture is replaced quickly");
        policy.lost(start, SECOND);
        policy.lost(start, SECOND);
        require(!policy.isDue(start + 5L * SECOND), "a capture that keeps dying backs off");
    }

    private static void startCreatesTheMicrophoneThread() throws Exception {
        Backend backend = new Backend();
        AudioCaptureBackends.install(backend);
        try (MicSequenceRecoverySmoke.Fixture fixture = new MicSequenceRecoverySmoke.Fixture()) {
            MicGate.setMuted(true);
            fixture.set("authenticated", false);
            fixture.client.start();
            Thread.sleep(200L);
            require(backend.opening.get() == 0, "no microphone before the session is authenticated");
            fixture.set("lastServerPacketNanos", System.nanoTime());
            fixture.set("authenticated", true);
            await(() -> backend.opened.get() == 1, "the started client opens a microphone");
            fixture.client.stop();
            await(() -> backend.closed.get() == 1, "and closes it");
        }
    }

    private static void slowOpenNeverBlocksTheGame() throws Exception {
        Backend backend = new Backend();
        backend.gate = new CountDownLatch(1);
        AudioCaptureBackends.install(backend);
        try (MicSequenceRecoverySmoke.Fixture fixture = supervised()) {
            await(() -> backend.opening.get() == 1, "first open");
            // These run on the game thread. The device opens only after both returned.
            fixture.client.restartMicCapture();
            fixture.client.stop();
            require(backend.opened.get() == 0, "the open is still running");
            backend.gate.countDown();
            await(() -> backend.closed.get() == 1, "a late device must be closed after stop");
            require(!backend.interrupted, "an interrupt while opening breaks native Opus on Java 8");
        }
    }

    private static void pluggedMicrophoneIsPickedUp() throws Exception {
        Backend backend = new Backend();
        backend.present = false;
        AudioCaptureBackends.install(backend);
        try (MicSequenceRecoverySmoke.Fixture fixture = supervised()) {
            await(() -> backend.opening.get() == 2, "second attempt after the first wait");
            backend.present = true;
            backend.fingerprint = "headset";
            await(() -> backend.opened.get() == 1, "a new device ends the wait");
            Thread.sleep(300L);
            backend.fingerprint = "headset and webcam";
            await(() -> backend.opened.get() == 2 && backend.closed.get() == 1, "automatic mode follows the list");
            backend.playerChoice = true;
            backend.fingerprint = "headset";
            await(() -> backend.opened.get() == 3, "the player's choice returned");
            backend.fingerprint = "headset and webcam";
            Thread.sleep(3_600L);
            require(backend.opened.get() == 3, "the player's choice must not be reopened");
            fixture.client.stop();
        }
    }

    private static void deadDriverIsReplaced() throws Exception {
        Backend backend = new Backend();
        backend.silent = true;
        AudioCaptureBackends.install(backend);
        try (MicSequenceRecoverySmoke.Fixture fixture = supervised()) {
            await(() -> backend.opened.get() == 1, "open");
            backend.silent = false;
            await(() -> backend.closed.get() == 1, "a device without samples is closed");
            await(() -> backend.opened.get() == 2, "and replaced");
            fixture.client.stop();
        }
    }

    private static void busySelectionIsRetried() throws Exception {
        Backend backend = new Backend();
        backend.playerChoice = false;
        AudioCaptureBackends.install(backend);
        String saved = AkashicVoiceChatConfig.selectedMicDevice();
        AkashicVoiceChatConfig.setSelectedMicDevice("javasound:Headset (HyperX)");
        try (MicSequenceRecoverySmoke.Fixture fixture = supervised()) {
            await(() -> backend.opened.get() == 1, "a substitute");
            Thread.sleep(300L);
            require(backend.selectedTries.get() == 0, "the selection is not retried at once");
            fixture.set("micChoiceWaitNanos", 1L);
            await(() -> backend.selectedTries.get() >= 2, "retried while it is busy");
            require(backend.closed.get() == 0, "the substitute keeps running meanwhile");
            backend.selectionFree = true;
            await(() -> backend.opened.get() == 2 && backend.closed.get() == 1, "swapped");
            int tries = backend.selectedTries.get();
            fixture.set("micChoiceWaitNanos", 1L);
            Thread.sleep(300L);
            require(backend.selectedTries.get() == tries, "nothing to retry on the player's choice");
            fixture.client.stop();
        } finally {
            AkashicVoiceChatConfig.setSelectedMicDevice(saved);
        }
    }

    /** The player picks another microphone, or starts to speak, while the old selection is still opening. */
    private static void newSelectionBeatsALateOpen() throws Exception {
        for (boolean speaks : new boolean[] { false, true }) {
            Backend backend = new Backend();
            backend.selectionFree = true;
            AudioCaptureBackends.install(backend);
            String saved = AkashicVoiceChatConfig.selectedMicDevice();
            AkashicVoiceChatConfig.setSelectedMicDevice("javasound:Headset (HyperX)");
            try (MicSequenceRecoverySmoke.Fixture fixture = supervised()) {
                await(() -> backend.opened.get() == 1, "a substitute");
                Thread.sleep(300L);
                backend.gate = new CountDownLatch(1);
                fixture.set("micChoiceWaitNanos", 1L);
                await(() -> backend.selectedTries.get() == 1, "the old selection is opening");
                if (speaks) {
                    MicGate.setMode(MicGate.Mode.PTT);
                    MicGate.markTransmitted();
                    fixture.set("micChoiceWaitNanos", 60L * SECOND);
                } else {
                    backend.playerChoice = true;
                    AkashicVoiceChatConfig.setSelectedMicDevice("javasound:Webcam");
                    fixture.client.restartMicCapture();
                }
                backend.gate.countDown();
                await(() -> backend.lateClosed, "the late device is closed");
                Thread.sleep(300L);
                require(backend.opened.get() == (speaks ? 2 : 3), "opened " + backend.opened.get());
                require(backend.closed.get() == (speaks ? 1 : 2), "closed " + backend.closed.get());
                fixture.client.stop();
            } finally {
                AkashicVoiceChatConfig.setSelectedMicDevice(saved);
            }
        }
    }

    private static void meterLeavesSilentDevice() throws Exception {
        Backend backend = new Backend();
        backend.silent = true;
        AudioCaptureBackends.install(backend);
        MicLevelMonitor monitor = new MicLevelMonitor("");
        monitor.start();
        try {
            await(() -> "fake".equals(monitor.deviceName()), "test device");
            backend.silent = false;
            await(() -> monitor.latestRms() == 0.0 && backend.opened.get() == 2, "the test moves on");
            require(backend.closed.get() == 1, "and closes the silent device");
            await(() -> monitor.deviceName() != null, "shows the new device");
        } finally {
            monitor.stop();
        }
        require(monitor.deviceName() == null, "nothing is in use after the test");
        await(() -> backend.closed.get() == 2, "closed");
    }

    private static MicSequenceRecoverySmoke.Fixture supervised() throws Exception {
        MicSequenceRecoverySmoke.Fixture fixture = new MicSequenceRecoverySmoke.Fixture();
        MicGate.setMuted(true);
        fixture.set("running", true);
        Method loop = VoiceClient.class.getDeclaredMethod("superviseMicrophone");
        loop.setAccessible(true);
        Thread thread = new Thread(() -> {
            try {
                loop.invoke(fixture.client);
            } catch (ReflectiveOperationException failure) {
                failure.printStackTrace();
            }
        }, "mic-supervision-smoke");
        thread.setDaemon(true);
        thread.start();
        return fixture;
    }

    private static void await(BooleanSupplier condition, String message) throws InterruptedException {
        long deadline = System.nanoTime() + 9L * SECOND;
        while (!condition.getAsBoolean()) {
            require(System.nanoTime() < deadline, "timed out: " + message);
            Thread.sleep(10L);
        }
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static final class Backend implements AudioCaptureBackend {

        final AtomicInteger opening = new AtomicInteger();
        final AtomicInteger opened = new AtomicInteger();
        final AtomicInteger closed = new AtomicInteger();
        final AtomicInteger selectedTries = new AtomicInteger();
        volatile CountDownLatch gate;
        volatile boolean interrupted;
        volatile AudioCaptureDevice late;
        volatile boolean lateClosed;
        volatile boolean selectionFree;
        volatile boolean present = true;
        volatile boolean silent;
        volatile boolean playerChoice;
        volatile String fingerprint = "";

        @Override
        public AudioCaptureDevice open(String deviceId) throws AudioCaptureException {
            opening.incrementAndGet();
            if (Thread.holdsLock(dev.akashic.voicechat.client.audio.OpenAlAccess.LOCK)) {
                throw new AssertionError("opened under the sound lock");
            }
            CountDownLatch wait = gate;
            try {
                if (wait != null) wait.await();
            } catch (InterruptedException stopped) {
                interrupted = true;
            }
            interrupted |= Thread.currentThread()
                .isInterrupted();
            if (!present) throw new AudioCaptureException("unplugged");
            return device(playerChoice);
        }

        @Override
        public AudioCaptureDevice openSelected(String deviceId) throws AudioCaptureException {
            require("javasound:Headset (HyperX)".equals(deviceId), "opens the selection");
            selectedTries.incrementAndGet();
            if (!selectionFree) throw new AudioCaptureException("busy");
            CountDownLatch wait = gate;
            try {
                if (wait != null) wait.await();
            } catch (InterruptedException stopped) {
                interrupted = true;
            }
            AudioCaptureDevice device = device(true);
            late = wait != null ? device : null;
            return device;
        }

        private AudioCaptureDevice device(final boolean choice) {
            opened.incrementAndGet();
            final boolean dead = silent;
            return new AudioCaptureDevice() {

                private volatile boolean open = true;

                @Override
                public int read(byte[] buffer, int offset, int length) {
                    if (!open) return -1;
                    try {
                        Thread.sleep(5L);
                    } catch (InterruptedException stopped) {
                        Thread.currentThread()
                            .interrupt();
                    }
                    return dead ? 0 : length;
                }

                @Override
                public String backendName() {
                    return "Fake";
                }

                @Override
                public String description() {
                    return "fake";
                }

                @Override
                public boolean isPlayerChoice() {
                    return choice;
                }

                @Override
                public void close() {
                    open = false;
                    closed.incrementAndGet();
                    if (this == late) lateClosed = true;
                }
            };
        }

        @Override
        public List<AudioCaptureDeviceInfo> listDevices() {
            return new ArrayList<>();
        }

        @Override
        public String deviceFingerprint() {
            return fingerprint;
        }

        @Override
        public String name() {
            return "Fake";
        }
    }
}
