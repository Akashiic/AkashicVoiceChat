package dev.akashic.voicechat.client.audio.capture;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/** Automatic microphone search against scripted devices. No audio hardware is opened. */
public final class MicAutoDetectSmoke {

    private static final long SECOND = 1_000_000_000L;
    private static final String RUSSIAN_STEREO_MIX = "\u0421\u0442\u0435\u0440\u0435\u043e \u043c\u0438\u043a\u0448\u0435\u0440";
    private static int checks;

    public static void main(String[] args) throws Exception {
        names();
        selectionOrder();
        returnsToThePlayersChoice();
        retriesOnlyTheSelection();
        neverRecordsTheComputer();
        rationsTheSoundLockFallback();
        skipsSilentDevices();
        fingerprint();
        phones();
        System.out.println("mic-auto-detect-smoke-ok checks=" + checks);
    }

    private static void names() {
        kind("Microfone (Realtek(R) Audio)", MicrophoneNames.Kind.MICROPHONE);
        kind("Micr\u00f3fono (USB Audio Device)", MicrophoneNames.Kind.MICROPHONE);
        kind("Mikrofon (HD Webcam)", MicrophoneNames.Kind.MICROPHONE);
        kind("Microphone Array (Intel)", MicrophoneNames.Kind.MICROPHONE);
        kind("\u041c\u0438\u043a\u0440\u043e\u0444\u043e\u043d (USB)", MicrophoneNames.Kind.MICROPHONE);
        kind("Microsoft Sound Mapper", MicrophoneNames.Kind.OTHER);
        kind("Semiconductor Input", MicrophoneNames.Kind.OTHER);
        kind("Line (USB Mixer)", MicrophoneNames.Kind.OTHER);
        kind("Microfone (WO Mic Device)", MicrophoneNames.Kind.COMPANION);
        kind("CABLE Output (VB-Audio Virtual Cable)", MicrophoneNames.Kind.CABLE);
        kind("VoiceMeeter Output (VB-Audio VoiceMeeter VAIO)", MicrophoneNames.Kind.CABLE);
        kind("BlackHole 2ch", MicrophoneNames.Kind.CABLE);
        kind("Headset (HyperX Virtual Surround Sound)", MicrophoneNames.Kind.MICROPHONE);
        kind("\u7dda (USB)", MicrophoneNames.Kind.UNREADABLE);
        kind("\u00d1\u00f2\u00e5\u00f0\u00e5\u00ee \u00ec\u00e8\u00ea\u00f8\u00e5\u00f0 (Realtek)", MicrophoneNames.Kind.UNREADABLE);
        kind("Stereo Mix (Realtek)", MicrophoneNames.Kind.LOOPBACK);
        kind("Mixagem est\u00e9reo (Realtek)", MicrophoneNames.Kind.LOOPBACK);
        kind("Monitor of Built-in Audio", MicrophoneNames.Kind.LOOPBACK);
        kind("Rec. Playback (IDT High Definition Audio CODEC)", MicrophoneNames.Kind.LOOPBACK);
        for (String stereoMix : new String[] { RUSSIAN_STEREO_MIX, "\u30b9\u30c6\u30ec\u30aa \u30df\u30ad\u30b5\u30fc",
            "\u7acb\u4f53\u58f0\u6df7\u97f3", "\u7acb\u9ad4\u8072\u6df7\u97f3", "\uc2a4\ud14c\ub808\uc624 \ubbf9\uc2a4",
            "Miks stereo", "Mistura est\u00e9reo", "Stereo Kar\u0131\u015f\u0131m\u0131" }) {
            kind(stereoMix + " (Realtek)", MicrophoneNames.Kind.LOOPBACK);
        }

        found("Microfone (USB Audio Device)", "Microfone (2- USB Audio Device)", "Microfone (2- USB Audio Device)");
        found("Microfone (Dispositivo de \u00e1udio)", "Microfone (Dispositivo de \u00c3\u00a1udio)",
            "Microfone (Dispositivo de \u00c3\u00a1udio)");
        found("Microfone (WO Mic Device)", null, "Microfone (Realtek)", "Headset (HyperX)");
        found("Microfone (USB)", null, "Microfone (2- USB)", "Microfone (3- USB)");
        found("Microfone (USB)", "Microfone (USB)", "Microfone (2- USB)", "Microfone (USB)");
        found("\u30de\u30a4\u30af", null, "\u7dda");
        String russian = "\u041c\u0438\u043a\u0440\u043e\u0444\u043e\u043d";
        found(russian + " (Realtek Audio)", null, RUSSIAN_STEREO_MIX + " (Realtek Audio)", "\u7dda (Realtek Audio)");
        found(russian + " (USB Audio)", russian + " (2- USB Audio)", russian + " (2- USB Audio)");
        found("Microphone (Realtek)", null, "Stereo Mix (Realtek)");
        found("Mix (Realtek)", null, "Stereo Mix (Realtek)");
    }

    private static void selectionOrder() throws Exception {
        Rig rig = new Rig("Port", "Microfone (WO Mic Device)", "Line (Mixer)", "Microfone (Realtek)");
        rig.open("javasound:Line (Mixer)");
        rig.tried("Line (Mixer)");

        rig.open("");
        rig.tried("");

        // The case from the field: a modpack shipped another computer's microphone.
        rig = new Rig("Microfone (Realtek)");
        AudioCaptureDevice device = rig.open("javasound:Microfone (WO Mic Device)");
        rig.tried("");
        check(!device.isPlayerChoice(), "a substitute is not the player's choice");
        check(rig.openAlOpens == 0, "a working microphone must keep OpenAL closed");

        rig = new Rig("Port", "Microfone (WO Mic Device)", "Line (Mixer)", "Microfone (Realtek)");
        rig.broken.add("");
        rig.open("");
        rig.tried("", "openal:");
        rig.broken.addAll(Arrays.asList("openal:", "Port", "Microfone (WO Mic Device)", "Line (Mixer)"));
        rig.open("");
        rig.tried("", "openal:", "Microfone (Realtek)");
        rig.broken.add("Microfone (Realtek)");
        rig.auto.forgetFailures();
        rig.fails("");
        rig.tried("", "openal:", "Microfone (Realtek)", "Port", "Line (Mixer)", "Microfone (WO Mic Device)");

        rig = new Rig("Microfone (Realtek)");
        check(rig.open("openal:").isPlayerChoice(), "OpenAL as the player's choice");
        rig.tried("openal:");
        rig.ready = false;
        check(!rig.open("openal:").isPlayerChoice(), "a substitute while the sound engine restarts");
        rig.tried("");
    }

    private static void returnsToThePlayersChoice() throws Exception {
        Rig rig = new Rig("Microfone (Realtek)");
        String choice = "javasound:Headset (HyperX)";
        check(!rig.open(choice).isPlayerChoice(), "substitute");
        rig.devices.add("Headset (2- HyperX)");
        check(rig.open(choice).isPlayerChoice(), "the headset came back on another port");
        rig.tried("Headset (2- HyperX)");
    }

    /** The selection was busy, so a substitute runs. Only the selection may be opened to get back to it. */
    private static void retriesOnlyTheSelection() throws Exception {
        Rig rig = new Rig("Microfone (Realtek)", "Headset (HyperX)");
        String choice = "javasound:Headset (HyperX)";
        rig.broken.add("Headset (HyperX)");
        check(!rig.open(choice).isPlayerChoice(), "busy");
        rig.failsSelected(choice);
        rig.tried("Headset (HyperX)");
        rig.failsSelected("javasound:Unplugged (USB)");
        rig.tried();
        rig.broken.clear();
        check(rig.openSelected(choice).isPlayerChoice(), "free again");

        rig.silent.add("Headset (HyperX)");
        AudioCaptureDevice dead = rig.open(choice);
        rig.clock.addAndGet(6L * SECOND);
        dead.close();
        check(!rig.open(choice).isPlayerChoice(), "a silent selection is not first any more");
        rig.failsSelected(choice);
        rig.tried();
        rig.clock.addAndGet(600L * SECOND);
        rig.openSelected(choice);
        rig.tried("Headset (HyperX)");
    }

    private static void neverRecordsTheComputer() throws Exception {
        // Windows makes Stereo Mix the default when the last microphone is unplugged.
        for (String device : new String[] { "Stereo Mix (Realtek)", "CABLE Output (VB-Audio Virtual Cable)",
            "Monitor of Built-in Audio" }) {
            Rig rig = new Rig("Primary Sound Capture Driver", device);
            AudioCaptureException failure = rig.fails("javasound:Microfone (Realtek)");
            rig.tried();
            check(failure.getMessage().contains("No audio capture backend"), "message names the problem");
            check(failure.getMessage().contains("records the computer"), "and the reason");
            check(failure.getSuppressed().length == 2, "every reason is reported");
            check(rig.open("javasound:" + device).isPlayerChoice(), "the player may choose it");
        }

        Rig rig = new Rig("Stereo Mix (Realtek)", "Line In (Realtek)");
        rig.broken.add("");
        rig.openAlName = "Stereo Mix (Realtek)";
        rig.open("");
        rig.tried("", "openal:", "Line In (Realtek)");
        check(rig.closed == 1, "a refused device is closed");
        check(rig.open("openal:") != null, "still paused, so a substitute");
        rig.auto.forgetFailures("openal:");
        rig.open("openal:");
        rig.tried("openal:", "", "Line In (Realtek)");

        // Names without a card, as on macOS. A real device among them keeps the system default in use.
        for (String device : new String[] { "Scarlett 2i2 USB", "USB PnP Audio Device" }) {
            rig = new Rig("Default Audio Device", "BlackHole 2ch", device);
            rig.open("");
            rig.tried("");
        }
    }

    private static void rationsTheSoundLockFallback() throws Exception {
        Rig rig = new Rig();
        rig.broken.add("");
        rig.broken.add("openal:");
        rig.ready = false;
        rig.fails("");
        check(rig.openAlOpens == 0, "an absent sound engine is not an attempt");
        rig.ready = true;
        // One hour without a microphone, asking as often as the released client does.
        for (int second = 0; second < 3600; second += 3) {
            rig.clock.set(second * SECOND);
            rig.fails("");
        }
        check(rig.openAlOpens <= 9, "OpenAL opened " + rig.openAlOpens + " times in an hour");
        check(rig.openAlOpens >= 5, "OpenAL must still be tried now and then");

        int before = rig.openAlOpens;
        rig.auto.forgetFailures();
        rig.broken.remove("openal:");
        AudioCaptureDevice device = rig.open("");
        check(rig.openAlOpens == before + 1, "a player action tries OpenAL at once");
        check("openal:".equals(device.description()), "OpenAL device returned");

        AutoCaptureBackend javaSoundOnly = new AutoCaptureBackend("JavaSound", rig.new Primary(), null, rig.clock::get);
        try {
            javaSoundOnly.open("openal:");
            throw new AssertionError("nothing can open");
        } catch (AudioCaptureException expected) {
            check(rig.openAlOpens == before + 1, "captureBackend=javasound never touches OpenAL");
        }
    }

    private static void phones() throws Exception {
        for (String fromTheModpack : new String[] { "auto", "javasound", "openal" }) {
            check(AudioCaptureBackends.select(fromTheModpack, true) == AutoCaptureBackend.INSTANCE,
                fromTheModpack + " keeps a phone from its only microphone");
        }
        check(AudioCaptureBackends.select("javasound", false) == AutoCaptureBackend.JAVA_SOUND_ONLY, "a computer obeys");
        check(AudioCaptureBackends.select("openal", false) == OpenALCaptureBackend.INSTANCE, "a computer obeys");

        // No javax.sound device at all, and the computer's microphone still selected in the modpack's configuration.
        Rig phone = new Rig();
        phone.broken.add("");
        check(!phone.open("javasound:Headset (HyperX)").isPlayerChoice(), "a substitute");
        phone.tried("", "openal:");
    }

    private static void skipsSilentDevices() throws Exception {
        Rig rig = new Rig("Microfone (Realtek)");
        rig.silent.add("");
        AudioCaptureDevice first = rig.open("");
        check(first.read(new byte[4], 0, 4) == 0, "silent driver");
        rig.clock.addAndGet(6L * SECOND);
        first.close();
        AudioCaptureDevice second = rig.open("");
        rig.tried("openal:");
        check(second.read(new byte[4], 0, 4) == 4, "the substitute delivers");
        rig.clock.addAndGet(60L * SECOND);
        second.read(new byte[4], 0, 4);
        second.close();
        rig.open("");
        rig.tried("openal:");
        rig.auto.forgetFailures("");
        rig.open("");
        rig.tried("openal:");
        rig.auto.forgetFailures();
        rig.open("").close();
        rig.tried("");
        rig.open("");
        rig.tried("");

        // A device that worked and then went silent leaves the front too, but only for a minute.
        rig = new Rig("Microfone (Realtek)", "Headset (HyperX)");
        String choice = "javasound:Headset (HyperX)";
        AudioCaptureDevice headset = rig.open(choice);
        headset.read(new byte[4], 0, 4);
        rig.clock.addAndGet(SECOND);
        headset.close();
        headset = rig.open(choice);
        rig.tried("Headset (HyperX)");
        headset.read(new byte[4], 0, 4);
        rig.clock.addAndGet(5L * SECOND);
        headset.close();
        rig.open(choice);
        rig.tried("");
        rig.clock.addAndGet(60L * SECOND);
        rig.open(choice);
        rig.tried("Headset (HyperX)");

        // OpenAL ends its own read after two seconds, so it is judged sooner.
        rig = new Rig("Microfone (Realtek)");
        rig.broken.add("");
        rig.silent.add("openal:");
        AudioCaptureDevice openAl = rig.open("");
        rig.clock.addAndGet(2L * SECOND);
        openAl.close();
        rig.open("");
        rig.tried("", "Microfone (Realtek)");
    }

    private static void fingerprint() {
        Rig rig = new Rig("Microfone (Realtek)");
        String before = rig.auto.deviceFingerprint();
        check(before.equals(rig.auto.deviceFingerprint()), "stable list");
        rig.devices.add("Headset (HyperX)");
        check(!before.equals(rig.auto.deviceFingerprint()), "new device");
        check(rig.openAlLists == 0, "checking for devices must not touch the sound lock");
    }

    private static void kind(String name, MicrophoneNames.Kind expected) {
        check(MicrophoneNames.kind(name) == expected, name + " is " + MicrophoneNames.kind(name));
    }

    private static void found(String wanted, String expected, String... present) {
        List<AudioCaptureDeviceInfo> devices = new ArrayList<>();
        for (String name : present) devices.add(new AudioCaptureDeviceInfo("javasound:" + name, name));
        AudioCaptureDeviceInfo match = MicrophoneNames.find(wanted, devices);
        String name = match == null ? null : match.displayName();
        check(expected == null ? name == null : expected.equals(name), wanted + " matched " + name);
    }

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    private static final class Rig {

        final List<String> devices = new ArrayList<>();
        final Set<String> broken = new HashSet<>();
        final Set<String> silent = new HashSet<>();
        final List<String> attempts = new ArrayList<>();
        final AtomicLong clock = new AtomicLong();
        final AutoCaptureBackend auto = new AutoCaptureBackend("Auto", new Primary(), new Fallback(), clock::get);
        boolean ready = true;
        String openAlName = "openal:";
        int closed;
        int openAlOpens;
        int openAlLists;

        Rig(String... names) {
            devices.addAll(Arrays.asList(names));
        }

        AudioCaptureDevice open(String id) throws AudioCaptureException {
            attempts.clear();
            return auto.open(id);
        }

        AudioCaptureException fails(String id) {
            try {
                open(id);
            } catch (AudioCaptureException expected) {
                return expected;
            }
            throw new AssertionError("expected no microphone");
        }

        AudioCaptureDevice openSelected(String id) throws AudioCaptureException {
            attempts.clear();
            return auto.openSelected(id);
        }

        void failsSelected(String id) {
            try {
                openSelected(id);
            } catch (AudioCaptureException expected) {
                return;
            }
            throw new AssertionError("expected no selected microphone");
        }

        void tried(String... expected) {
            check(Arrays.asList(expected).equals(attempts), "tried " + attempts);
        }

        private AudioCaptureDevice device(final String name) throws AudioCaptureException {
            attempts.add(name);
            if (broken.contains(name)) throw new AudioCaptureException(name + " unavailable");
            return new AudioCaptureDevice() {

                @Override
                public int read(byte[] buffer, int offset, int length) {
                    return silent.contains(name) ? 0 : length;
                }

                @Override
                public String backendName() {
                    return "Fake";
                }

                @Override
                public String description() {
                    return name.equals("openal:") ? openAlName : name;
                }

                @Override
                public void close() {
                    closed++;
                }
            };
        }

        final class Primary implements AudioCaptureBackend {

            @Override
            public AudioCaptureDevice open(String id) throws AudioCaptureException {
                return device(JavaSoundCaptureBackend.mixerName(id));
            }

            @Override
            public List<AudioCaptureDeviceInfo> listDevices() {
                List<AudioCaptureDeviceInfo> result = new ArrayList<>();
                for (String name : devices) result.add(new AudioCaptureDeviceInfo("javasound:" + name, name));
                return result;
            }

            @Override
            public String name() {
                return "Primary";
            }
        }

        final class Fallback implements AudioCaptureBackend {

            @Override
            public AudioCaptureDevice open(String id) throws AudioCaptureException {
                openAlOpens++;
                return device("openal:");
            }

            @Override
            public List<AudioCaptureDeviceInfo> listDevices() {
                openAlLists++;
                return new ArrayList<>();
            }

            @Override
            public String name() {
                return "Fallback";
            }

            @Override
            public boolean isReady() {
                return ready;
            }
        }
    }
}
