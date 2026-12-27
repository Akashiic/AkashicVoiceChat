package dev.akashic.voicechat.client;

/**
 * Minecraft inside an Android launcher (PojavLauncher and its successors). Java says "Linux" there and has no working
 * javax.sound, so the only way to the microphone is the launcher's OpenAL, and only with Android's permission.
 */
public final class AndroidRuntime {

    private static final boolean PRESENT = detect(System.getProperty("os.version"), System.getenv("ANDROID_ROOT"));

    private AndroidRuntime() {}

    public static boolean isPresent() {
        return PRESENT;
    }

    /** The launchers report "Android-14" as the version, and Android sets ANDROID_ROOT to /system for every process. */
    static boolean detect(String osVersion, String androidRoot) {
        return osVersion != null && osVersion.startsWith("Android") || "/system".equals(androidRoot);
    }
}
