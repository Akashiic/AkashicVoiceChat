package dev.akashic.voicechat.client.audio.capture;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Name rules that let the mod recognise and rank capture devices. No audio call happens here. */
final class MicrophoneNames {

    enum Kind {

        /** The name says microphone, headset or webcam. */
        MICROPHONE(true),
        /** Line inputs and names that say nothing. */
        OTHER(true),
        /** Phones and voice changers. They open fine and stay silent while their companion app is closed. */
        COMPANION(true),
        /** A script these rules cannot read, or garbled text. It may be a loopback. */
        UNREADABLE(false),
        /** An audio cable. It carries whatever the computer plays into it. */
        CABLE(false),
        /** Records what the computer is playing. */
        LOOPBACK(false);

        /** False when opening the device without the player choosing it could transmit the computer's own sound. */
        final boolean automatic;

        Kind(boolean automatic) {
            this.automatic = automatic;
        }
    }

    // Stereo Mix as Windows names it: Latin languages, Russian, Japanese, Chinese (both), Korean.
    private static final Pattern LOOPBACK = Pattern.compile(
        "stereo[ -]?mix|miks stereo|stereo kar|mixagem est|mistura est|mezcla est|mixage st|missaggio st"
            + "|\u0441\u0442\u0435\u0440\u0435\u043e ?\u043c\u0438\u043a\u0448"
            + "|\u30b9\u30c6\u30ec\u30aa ?\u30df\u30ad\u30b5"
            + "|\u7acb\u4f53\u58f0\u6df7\u97f3|\u7acb\u9ad4\u8072\u6df7\u97f3"
            + "|\uc2a4\ud14c\ub808\uc624 ?\ubbf9\uc2a4"
            + "|what u hear|wave out mix|rec\\.? playback|loopback|\\bmonitor (of|source)");
    private static final Pattern CABLE = Pattern
        .compile("vb-audio|cable output|voicemeeter|virtual (audio )?cable|soundflower|blackhole|steam streaming");
    private static final Pattern COMPANION = Pattern
        .compile("\\bwo mic\\b|droidcam|iriun|epoccam|\\bobs\\b|voicemod|virtual (audio )?(device|mic)|\\bnull\\b");
    private static final Pattern MICROPHONE = Pattern.compile(
        "\\bmic\\b|mi[ck]r.{1,2}(ph|f)|\u043c\u0438\u043a\u0440\u043e\u0444\u043e\u043d|\u30de\u30a4\u30af"
            + "|\u9ea6\u514b\u98ce|\u9ea5\u514b\u98a8|\ub9c8\uc774\ud06c"
            + "|headset|headphone|\\bfones?\\b|webcam|c.{1,2}mera");
    // Windows adds "2- " when the same USB device moves to another port.
    private static final Pattern PORT_COPY = Pattern.compile("\\(\\s*\\d+\\s*-\\s*");
    private static final Pattern NOT_ASCII_ALNUM = Pattern.compile("[^a-z0-9]");
    private static final int MIN_KEY_LENGTH = 6;

    private MicrophoneNames() {}

    static Kind kind(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (LOOPBACK.matcher(lower)
            .find()) return Kind.LOOPBACK;
        if (CABLE.matcher(lower)
            .find()) return Kind.CABLE;
        if (COMPANION.matcher(lower)
            .find()) return Kind.COMPANION;
        if (MICROPHONE.matcher(lower)
            .find()) return Kind.MICROPHONE;
        return asciiKey(role(lower)).isEmpty() ? Kind.UNREADABLE : Kind.OTHER;
    }

    /**
     * The present device the player meant: the same name, or the only one that differs just by USB port number or by
     * how the Java runtime decoded accents.
     */
    static AudioCaptureDeviceInfo find(String wantedName, List<AudioCaptureDeviceInfo> present) {
        for (AudioCaptureDeviceInfo device : present) {
            if (device.displayName()
                .equals(wantedName)) return device;
        }
        AudioCaptureDeviceInfo match = null;
        for (AudioCaptureDeviceInfo device : present) {
            if (!sameDevice(wantedName, device.displayName())) continue;
            if (match != null) return null;
            match = device;
        }
        return match;
    }

    private static boolean sameDevice(String wanted, String present) {
        String left = withoutPort(wanted);
        String right = withoutPort(present);
        if (left.equals(right)) return true;
        // Accents may be garbled in either name, so only ASCII counts. The part before the card name must still agree,
        // or "Microphone (Realtek)" and "Stereo Mix (Realtek)" would be equal in a script without ASCII letters.
        String role = asciiKey(role(left));
        String key = asciiKey(left);
        return !role.isEmpty() && key.length() >= MIN_KEY_LENGTH
            && role.equals(asciiKey(role(right)))
            && key.equals(asciiKey(right))
            && kind(present).automatic;
    }

    /** Devices worth trying without asking, likely microphones first and otherwise in system order. */
    static List<AudioCaptureDeviceInfo> automaticOrder(List<AudioCaptureDeviceInfo> present) {
        List<AudioCaptureDeviceInfo> ordered = new ArrayList<>(present.size());
        for (Kind wanted : Kind.values()) {
            if (!wanted.automatic) continue;
            for (AudioCaptureDeviceInfo device : present) {
                if (kind(device.displayName()) == wanted) ordered.add(device);
            }
        }
        return ordered;
    }

    /**
     * True when every real device records the computer. The system then makes one of them its default, so the default
     * must not be opened either.
     */
    static boolean onlyRecordsTheComputer(List<AudioCaptureDeviceInfo> present) {
        boolean found = false;
        for (int i = 0; i < present.size(); i++) {
            String name = present.get(i)
                .displayName();
            Kind kind = kind(name);
            if (kind == Kind.LOOPBACK || kind == Kind.CABLE) found = true;
            else if (!isDefaultAlias(name, kind, i == 0)) return false;
        }
        return found;
    }

    /**
     * The extra entry that stands for the default device. Windows lists it first, as "Primary Sound Capture Driver" in
     * its own language, and names no card in it.
     */
    private static boolean isDefaultAlias(String name, Kind kind, boolean first) {
        if (kind != Kind.OTHER && kind != Kind.UNREADABLE) return false;
        return name.toLowerCase(Locale.ROOT)
            .contains("default") || first && name.indexOf('(') < 0 && name.indexOf('[') < 0;
    }

    private static String withoutPort(String name) {
        return PORT_COPY.matcher(name.toLowerCase(Locale.ROOT))
            .replaceAll("(");
    }

    /** What Windows writes before the card name: "Microphone" in "Microphone (Realtek)". */
    private static String role(String name) {
        int card = name.indexOf('(');
        return card < 0 ? name : name.substring(0, card);
    }

    private static String asciiKey(String name) {
        return NOT_ASCII_ALNUM.matcher(name)
            .replaceAll("");
    }
}
