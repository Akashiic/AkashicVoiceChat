package dev.akashic.voicechat.client.audio.enhance;

import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;

import dev.akashic.voicechat.client.audio.MicGain;

/** What the microphone chain does to synthetic voices and noise. No microphone, game or sound card. */
public final class MicEnhancerSmoke {

    private static final int FRAME = 960;
    private static final MicEnhancer.Settings EVERYTHING = new MicEnhancer.Settings(false, true, true, 1.0, true);
    private static final MicEnhancer.Settings ONLY_REDUCTION = new MicEnhancer.Settings(false, true, false, 1.0, true);
    private static final MicEnhancer.Settings ONLY_GAIN = new MicEnhancer.Settings(false, false, true, 1.0, true);

    public static void main(String[] args) throws Exception {
        check(ModelLoader.await() != null, "the network did not load");
        switchedOffIsTheOldSound();
        noiseGoesAndVoiceStays();
        voicesReachTheSameLoudness();
        noiseDoesNotTurnTheMicrophoneUp();
        automaticGainDoesNotOpenTheMicrophone();
        nothingFromBeforeTheMuteComesOut();
        anotherCaptureRemembersTheVoice();
        aSlowComputerFallsBack();
        strangeSoundsAreSurvived();
        theTestSaysWhatIsWrong();
        System.out.println("MIC_ENHANCER_OK");
    }

    private static void switchedOffIsTheOldSound() {
        for (boolean rumble : new boolean[] { false, true }) {
            for (double gain : new double[] { 1.0, 0.0, 3.0 }) {
                short[] sound = mix(voice(2.0, -14), noise(2.0, -40));
                MicEnhancer enhancer = new MicEnhancer("off");
                MicGain oldGain = new MicGain();
                double[] state = new double[2];
                for (int at = 0; at < sound.length; at += FRAME) {
                    short[] now = Arrays.copyOfRange(sound, at, at + FRAME), before = now.clone();
                    if (rumble) oldHighPass(before, state);
                    oldGain.apply(before, gain);
                    double level = enhancer.process(now, true, "t", new MicEnhancer.Settings(rumble, false, false, gain, false));
                    check(Arrays.equals(now, before), "changed the sound with everything off");
                    check(Math.abs(level - rms(before)) < 1e-9, "changed the voice activation level");
                }
            }
        }
    }

    private static void noiseGoesAndVoiceStays() {
        short[] hiss = run(new MicEnhancer("hiss"), noise(4.0, -40), ONLY_REDUCTION);
        check(db(hiss, 2.0, 4.0) < -75, "hiss stayed: " + db(hiss, 2.0, 4.0));

        short[] clean = voice(6.0, -20);
        double before = db(clean, 2.0, 6.0), after = db(run(new MicEnhancer("clean"), clean, ONLY_REDUCTION), 2.0, 6.0);
        check(Math.abs(before - after) < 1.0, "a clean voice changed from " + before + " to " + after);

        short[] noisy = run(new MicEnhancer("noisy"), mix(voice(6.0, -20), noise(6.0, -45)), ONLY_REDUCTION);
        check(Math.abs(before - db(noisy, 2.0, 6.0)) < 1.5, "a noisy voice changed to " + db(noisy, 2.0, 6.0));
    }

    private static void voicesReachTheSameLoudness() {
        for (MicEnhancer.Settings settings : new MicEnhancer.Settings[] { EVERYTHING, ONLY_GAIN }) {
            for (int level : new int[] { -34, -26, -20, -11 }) {
                MicEnhancer enhancer = new MicEnhancer("level" + level + settings);
                short[] out = run(enhancer, voice(12.0, level), settings);
                double wanted = AutoGain.TARGET_DB - level;
                check(Math.abs(enhancer.report().gainDb() - wanted) < 3.0, level + " dB got " + enhancer.report());
                for (short sample : out) check(Math.abs(sample) < 32_767, "clipped");
            }
        }
    }

    private static void noiseDoesNotTurnTheMicrophoneUp() {
        for (MicEnhancer.Settings settings : new MicEnhancer.Settings[] { EVERYTHING, ONLY_GAIN }) {
            MicEnhancer enhancer = new MicEnhancer("fan" + settings);
            run(enhancer, noise(8.0, -55), settings);
            check(enhancer.report().gainDb() == 0.0, "noise changed the gain to " + enhancer.report().gainDb());
            check(Double.isNaN(enhancer.report().voiceDb()), "noise passed as a voice");
        }
    }

    private static void automaticGainDoesNotOpenTheMicrophone() {
        MicEnhancer enhancer = new MicEnhancer("gate");
        run(enhancer, voice(10.0, -34), ONLY_GAIN);
        check(enhancer.report().gainDb() > 8.0, "the gain did not rise");
        short[] pause = noise(0.02, -52);
        double before = rms(pause), level = enhancer.process(pause, true, "t", ONLY_GAIN);
        check(Math.abs(level - before) < 1e-6, "the gain lifted noise towards the threshold");
        // The gain of the settings still counts there, so a threshold that worked keeps working.
        pause = noise(0.02, -52);
        level = enhancer.process(pause, true, "t", new MicEnhancer.Settings(false, false, true, 2.0, true));
        check(Math.abs(level - 2 * before) < 1e-6, "the chosen gain does not count for voice activation");
    }

    private static void nothingFromBeforeTheMuteComesOut() {
        MicEnhancer enhancer = new MicEnhancer("mute");
        run(enhancer, voice(2.0, -14), EVERYTHING);
        short[] silence = new short[FRAME];
        enhancer.process(silence, true, "another permission", EVERYTHING);
        check(peak(silence) == 0, "sound from before the mute came out");

        run(enhancer, voice(2.0, -14), EVERYTHING);
        enhancer.process(new short[FRAME], false, "t", EVERYTHING);
        enhancer.process(silence = new short[FRAME], true, "t", EVERYTHING);
        check(peak(silence) == 0, "sound from before the pause came out");
    }

    private static void anotherCaptureRemembersTheVoice() {
        run(new MicEnhancer("headset"), voice(8.0, -32), EVERYTHING);
        MicEnhancer again = new MicEnhancer("headset");
        run(again, noise(0.1, -80), EVERYTHING);
        check(again.report().gainDb() > 8.0, "started over after a reconnection");
        MicEnhancer other = new MicEnhancer("webcam");
        run(other, noise(0.1, -80), EVERYTHING);
        check(other.report().gainDb() == 0.0, "used the gain of another microphone");
    }

    private static void aSlowComputerFallsBack() {
        AtomicLong time = new AtomicLong();
        MicEnhancer slow = new MicEnhancer("slow", () -> time.addAndGet(20_000_000L));
        run(slow, noise(3.0, -40), ONLY_REDUCTION);
        short[] now = noise(0.02, -40), before = now.clone();
        slow.process(now, true, "t", ONLY_REDUCTION);
        check(Arrays.equals(now, before), "went on with work that takes longer than the voice");
        check(!slow.report().listening(), "claims to listen");
    }

    private static void strangeSoundsAreSurvived() {
        MicEnhancer enhancer = new MicEnhancer("strange");
        short[] square = new short[48_000 / FRAME * FRAME], offset = new short[square.length];
        for (int i = 0; i < square.length; i++) square[i] = i / 50 % 2 == 0 ? Short.MAX_VALUE : Short.MIN_VALUE;
        Arrays.fill(offset, (short) 12_000);
        for (short[] sound : new short[][] { new short[square.length], square, new short[square.length], offset }) {
            run(enhancer, sound, EVERYTHING);
        }
        check(Double.isFinite(enhancer.report().gainDb()), "the gain is lost");
        short[] after = run(enhancer, voice(6.0, -20), ONLY_REDUCTION);
        check(Math.abs(db(after, 3.0, 6.0) - -20) < 2.0, "never recovered: " + db(after, 3.0, 6.0));
    }

    private static void theTestSaysWhatIsWrong() {
        verdict(MicVerdict.GOOD, new MicEnhancer.Report(true, -24, -70, 4, false), EVERYTHING, false);
        verdict(MicVerdict.WAITING, new MicEnhancer.Report(true, Double.NaN, -70, 0, false), EVERYTHING, false);
        verdict(null, new MicEnhancer.Report(false, Double.NaN, Double.NaN, 0, false), EVERYTHING, false);
        verdict(MicVerdict.CLIPPING, new MicEnhancer.Report(true, -8, -70, -10, true), EVERYTHING, false);
        verdict(MicVerdict.TOO_QUIET, new MicEnhancer.Report(true, -55, -80, 18, false), EVERYTHING, false);
        verdict(MicVerdict.TOO_QUIET, new MicEnhancer.Report(true, -40, -80, 0, false), ONLY_REDUCTION, false);
        verdict(MicVerdict.BELOW_THRESHOLD, new MicEnhancer.Report(true, -45, -80, 18, false), EVERYTHING, true);
        verdict(MicVerdict.NOISY, new MicEnhancer.Report(true, -24, -42, 4, false), ONLY_GAIN, false);
        verdict(MicVerdict.GOOD, new MicEnhancer.Report(true, -24, -42, 4, false), EVERYTHING, false);
        verdict(MicVerdict.GOOD, new MicEnhancer.Report(true, -24, Double.NaN, 4, false), ONLY_GAIN, false);
    }

    private static void verdict(MicVerdict wanted, MicEnhancer.Report report, MicEnhancer.Settings settings, boolean voice) {
        MicVerdict said = MicVerdict.of(report, settings, voice, -40.0);
        check(said == wanted, "said " + said + " instead of " + wanted);
    }

    private static short[] run(MicEnhancer enhancer, short[] sound, MicEnhancer.Settings settings) {
        short[] out = new short[sound.length];
        for (int at = 0; at + FRAME <= sound.length; at += FRAME) {
            short[] frame = Arrays.copyOfRange(sound, at, at + FRAME);
            enhancer.process(frame, true, "t", settings);
            System.arraycopy(frame, 0, out, at, FRAME);
        }
        return out;
    }

    /** A sung vowel that changes: pulses of a moving pitch through three resonances that move too. */
    private static short[] voice(double seconds, double level) {
        double[] wave = new double[(int) (seconds * 50) * FRAME];
        double[][] state = new double[3][2];
        double phase = 0.0;
        for (int i = 0; i < wave.length; i++) {
            double t = i / 48_000.0;
            phase += (125 + 22 * Math.sin(2 * Math.PI * 0.9 * t) + 6 * Math.sin(2 * Math.PI * 4.7 * t)) / 48_000.0;
            double pulse = 0.0;
            if (phase >= 1.0) {
                phase -= 1.0;
                pulse = 1.0;
            }
            double open = 0.5 + 0.5 * Math.sin(2 * Math.PI * 1.7 * t);
            double[] center = { 320 + 420 * open, 1_900 - 750 * open, 2_600 }, width = { 80, 110, 170 };
            double sum = 0.0;
            for (int f = 0; f < 3; f++) {
                double r = Math.exp(-Math.PI * width[f] / 48_000.0);
                double y = pulse + 2 * r * Math.cos(2 * Math.PI * center[f] / 48_000.0) * state[f][0] - r * r * state[f][1];
                state[f][1] = state[f][0];
                state[f][0] = y;
                sum += y * (f == 0 ? 1.0 : 0.5);
            }
            wave[i] = sum;
        }
        return scaled(wave, level);
    }

    private static short[] noise(double seconds, double level) {
        Random random = new Random(7);
        double[] wave = new double[(int) Math.round(seconds * 50) * FRAME];
        for (int i = 0; i < wave.length; i++) wave[i] = random.nextGaussian();
        return scaled(wave, level);
    }

    private static short[] scaled(double[] wave, double level) {
        double sum = 0.0;
        for (double value : wave) sum += value * value;
        double scale = 32_768 * Math.pow(10, level / 20) / Math.sqrt(sum / wave.length);
        short[] out = new short[wave.length];
        for (int i = 0; i < out.length; i++) out[i] = (short) Math.clamp(Math.round(wave[i] * scale), -32_768, 32_767);
        return out;
    }

    private static short[] mix(short[] a, short[] b) {
        short[] out = new short[a.length];
        for (int i = 0; i < out.length; i++) out[i] = (short) Math.clamp(a[i] + b[i], -32_768, 32_767);
        return out;
    }

    private static void oldHighPass(short[] pcm, double[] state) {
        for (int i = 0; i < pcm.length; i++) {
            double x = pcm[i], y = 0.985 * (state[1] + x - state[0]);
            state[0] = x;
            state[1] = y;
            pcm[i] = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, (int) Math.round(y)));
        }
    }

    private static double db(short[] sound, double from, double to) {
        return 20 * Math.log10(1e-9 + rms(Arrays.copyOfRange(sound, (int) (from * 48_000), (int) (to * 48_000))));
    }

    private static double rms(short[] sound) {
        double sum = 0.0;
        for (short sample : sound) sum += sample / 32_768.0 * (sample / 32_768.0);
        return Math.sqrt(sum / sound.length);
    }

    private static int peak(short[] sound) {
        int peak = 0;
        for (short sample : sound) peak = Math.max(peak, Math.abs(sample));
        return peak;
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
