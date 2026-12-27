package dev.akashic.voicechat.client;

import java.util.Objects;
import java.util.function.LongSupplier;

import dev.akashic.voicechat.api.AkashicVoiceChatClientHooks;
import dev.akashic.voicechat.common.codec.AudioFormatSpec;
import dev.akashic.voicechat.config.AkashicVoiceChatConfig;

public final class MicGate {

    public enum Mode {
        PTT,
        VOICE,
        ALWAYS
    }

    /** Immutable capture authorization, replaced on a meaningful transmission-control change. */
    public static final class TransmissionState {

        private final Mode mode;
        private final boolean pressed;
        private final boolean muted;
        private final TouchPttLease touch;

        private TransmissionState(Mode mode, boolean pressed, boolean muted, TouchPttLease touch) {
            this.mode = mode;
            this.pressed = pressed;
            this.muted = muted;
            this.touch = touch;
        }
    }

    private static volatile TransmissionState transmission = new TransmissionState(Mode.PTT, false, false, null);
    private static volatile boolean pttPressed;
    private static volatile boolean releasing;
    private static volatile long releaseDeadlineNanos;
    private static TouchPttLease touchPress;
    private static volatile boolean deafened;
    private static volatile long lastTransmitMillis;

    private MicGate() {}

    public static synchronized void setMode(Mode mode) {
        Objects.requireNonNull(mode, "mode");
        TransmissionState current = transmission;
        if (current.mode != mode) {
            cancelTouchLocked();
            transmission = new TransmissionState(mode, pttPressed, current.muted, null);
        }
    }

    public static Mode mode() {
        return transmission.mode;
    }

    public static synchronized void setPttPressed(boolean pressed) {
        if (pttPressed == pressed) return;
        TransmissionState current = transmission;
        long tailNanos = AkashicVoiceChatConfig.pttTailMillis() * 1_000_000L;
        boolean resumes = pressed && current.pressed && inReleaseTail();
        releaseDeadlineNanos = System.nanoTime() + tailNanos;
        releasing = !pressed && tailNanos > 0;
        pttPressed = pressed;
        // Releasing keeps the authorization until the tail ends, and pressing again inside it keeps talking.
        if (current.mode == Mode.PTT && !resumes && !(releasing && current.pressed))
            transmission = new TransmissionState(current.mode, pressed, current.muted, touchPress);
    }

    private static boolean inReleaseTail() {
        return releasing && System.nanoTime() - releaseDeadlineNanos < 0;
    }

    static synchronized TouchPttLease beginTouchPtt(LongSupplier clock) {
        TransmissionState current = transmission;
        if (current.mode != Mode.PTT || current.muted) return null;
        if (touchPress != null && touchPress.isLive()) return null;
        cancelTouchLocked();
        touchPress = new TouchPttLease(clock);
        transmission = new TransmissionState(current.mode, pttPressed, current.muted, touchPress);
        return touchPress;
    }

    static synchronized boolean renewTouchPtt(TouchPttLease expected) {
        if (expected == null || expected != touchPress) return false;
        if (transmission.mode == Mode.PTT && !transmission.muted && expected.renew()) return true;
        endTouchPtt(expected);
        return false;
    }

    static synchronized boolean isTouchPttHeld(TouchPttLease expected) {
        return expected != null && expected == touchPress && expected.isLive();
    }

    static synchronized void endTouchPtt(TouchPttLease expected) {
        if (expected != null && expected == touchPress) cancelTouchPtt();
    }

    /** Invalidate transient screen input on stop, mute, mode change or transport replacement. */
    public static synchronized void cancelTouchPtt() {
        if (touchPress == null) return;
        cancelTouchLocked();
        TransmissionState current = transmission;
        transmission = new TransmissionState(current.mode, pttPressed, current.muted, null);
    }

    private static void cancelTouchLocked() {
        if (touchPress != null) touchPress.cancel();
        touchPress = null;
    }

    public static boolean isPttPressed() {
        return pttPressed;
    }

    /** Immediate UI state for physical or touch PTT; independent of first encoded frame. */
    public static boolean isPttEngaged() {
        TransmissionState current = transmission;
        return current.mode == Mode.PTT && !current.muted
            && (pttPressed || (current.touch != null && current.touch.isLive()));
    }

    public static synchronized void toggleMute() {
        setMuted(!transmission.muted);
    }

    public static synchronized void setMuted(boolean muted) {
        TransmissionState current = transmission;
        if (current.muted != muted) {
            if (muted) cancelTouchLocked();
            transmission = new TransmissionState(current.mode, pttPressed, muted, touchPress);
        }
    }

    public static boolean isMuted() {
        return transmission.muted;
    }

    public static synchronized void toggleDeafened() {
        deafened = !deafened;
    }

    public static void setDeafened(boolean value) {
        deafened = value;
    }

    public static boolean isDeafened() {
        return deafened;
    }

    public static void markTransmitted() {
        lastTransmitMillis = System.currentTimeMillis();
    }

    public static long lastTransmitMillis() {
        return lastTransmitMillis;
    }

    public static TransmissionState transmissionState() {
        return transmission;
    }

    /** No allocation and no lock: capture/codec work never holds a UI control monitor. */
    public static boolean permitsTransmission(TransmissionState expected) {
        return expected != null && expected == transmission
            && !expected.muted
            && (expected.mode != Mode.PTT || (expected.pressed && (pttPressed || inReleaseTail()))
                || (expected.touch != null && expected.touch.isLive()));
    }

    /** Whether captured audio may be sent at all, before any loudness rule. */
    static boolean permitsCapture(TransmissionState expected) {
        return permitsTransmission(expected) && AkashicVoiceChatClientHooks.isTransmissionAllowed();
    }

    public static boolean shouldTransmit(short[] pcm) {
        return shouldTransmit(pcm, transmission);
    }

    public static boolean shouldTransmit(short[] pcm, TransmissionState expected) {
        if (!permitsCapture(expected)) return false;
        return expected.mode != Mode.VOICE || computeRms(pcm) >= AkashicVoiceChatConfig.thresholdRms();
    }

    public static double computeRms(short[] pcm) {
        if (pcm.length == 0) return 0.0;
        double sum = 0.0;
        int n = Math.min(AudioFormatSpec.FRAME_SAMPLES, pcm.length);
        for (int i = 0; i < n; i++) {
            double sample = pcm[i] / 32768.0;
            sum += sample * sample;
        }
        return Math.sqrt(sum / n);
    }
}
