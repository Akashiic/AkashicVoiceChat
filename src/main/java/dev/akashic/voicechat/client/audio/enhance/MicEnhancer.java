package dev.akashic.voicechat.client.audio.enhance;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;

import dev.akashic.voicechat.AkashicVoiceChat;
import dev.akashic.voicechat.client.MicGate;
import dev.akashic.voicechat.client.audio.MicGain;
import dev.akashic.voicechat.common.codec.AudioFormatSpec;
import dev.akashic.voicechat.config.AkashicVoiceChatConfig;

/**
 * Everything that happens to the microphone between the device and the encoder, for live voice and for the microphone
 * test: rumble filter, noise reduction, automatic or fixed gain, limiter. With noise reduction and automatic gain off,
 * the sound is the same as before they existed, to the sample, and without delay. One instance per capture, confined to
 * its thread; only {@link #report} may be read from another.
 */
public final class MicEnhancer {

    /**
     * @param measure listen to the voice for the {@link Report} even if nothing here needs it
     */
    public record Settings(boolean rumbleFilter, boolean noiseReduction, boolean autoGain, double gain,
        boolean measure) {

        public static Settings configured(boolean measure) {
            return new Settings(
                AkashicVoiceChatConfig.noiseSuppression(),
                AkashicVoiceChatConfig.noiseReduction(),
                AkashicVoiceChatConfig.automaticGain(),
                AkashicVoiceChatConfig.micAmplification(),
                measure);
        }

        private boolean listens() {
            return noiseReduction || autoGain || measure;
        }
    }

    /**
     * What is known about the voice so far, in dB of full scale as it reaches the microphone.
     *
     * @param listening false while the network loads, or when it cannot be used
     * @param voiceDb   NaN until somebody spoke for half a second
     * @param noiseDb   NaN until there was a pause
     * @param gainDb    what is being added now
     */
    public record Report(boolean listening, double voiceDb, double noiseDb, double gainDb, boolean clipped) {}

    private record Known(String device, AutoGain.Learned voice) {}

    private static final int HOPS = AudioFormatSpec.FRAME_SAMPLES / NoiseSuppressor.FRAME;
    /** A microphone with less noise than this needs no help while its owner speaks. */
    private static final double CLEAN_DB = -68.0;
    private static final double NOISY_DB = -58.0;
    /** Noise that is being reduced may be turned up 15 dB more together with the voice. */
    private static final double REDUCED_NOISE = Math.pow(10.0, -15.0 / 20.0);
    /** Work for 20 ms of voice that takes longer than this on average would end in gaps. */
    private static final double TOO_SLOW_NANOS = 14_000_000.0;
    private static final int SLOW_FRAMES = 100;
    /** So the loudness of a voice does not have to be learned again after every reconnection. */
    private static final AtomicReference<Known> LAST = new AtomicReference<>();

    private final String device;
    private final LongSupplier clock;
    private final MicGain limiter = new MicGain();
    private final double[] rumbleState = new double[2];
    private final float[] samples = new float[AudioFormatSpec.FRAME_SAMPLES];
    private final NoiseFloor noise = new NoiseFloor();
    private NoiseSuppressor suppressor;
    private AutoGain autoGain;
    private Object lastToken;
    private boolean audioFlows;
    private boolean reduced;
    private double speaking;
    private double averageNanos;
    private int timedFrames;
    private boolean tooSlow;
    private int clippedRun;
    private boolean clipped;
    private volatile Report report = new Report(false, Double.NaN, Double.NaN, 0.0, false);

    /** @param device the name of the microphone, because another one has another loudness */
    public MicEnhancer(String device) {
        this(device, System::nanoTime);
    }

    MicEnhancer(String device, LongSupplier clock) {
        this.device = device;
        this.clock = clock;
    }

    /**
     * Changes 20 ms of sound in place.
     *
     * @param wanted whether it may be sent. While it may not, the costly part rests.
     * @param token  the permission it was recorded under. What was recorded under another one never comes out.
     * @return the loudness that decides on voice activation. Automatic gain has no part in it, or it would open the
     *         microphone for noise.
     */
    public double process(short[] pcm, boolean wanted, Object token, Settings settings) {
        noticeClipping(pcm);
        // Rumble goes first, so that it does not use up the room the gain needs.
        if (settings.rumbleFilter) removeRumble(pcm);
        boolean listens = settings.listens() && wanted && !tooSlow && ready();
        if (!listens || token != lastToken) forgetAudio();
        lastToken = token;
        if (listens) {
            long start = clock.getAsLong();
            enhance(pcm, settings);
            watchSpeed(clock.getAsLong() - start);
        }
        double manual = settings.gain;
        if (!settings.autoGain || autoGain == null || manual <= 0.0) {
            limiter.apply(pcm, manual);
            publish(listens, AutoGain.decibels(manual));
            return MicGate.computeRms(pcm);
        }
        double level = MicGate.computeRms(pcm) * manual;
        limiter.apply(pcm, autoGain.gain());
        publish(listens, autoGain.gainDb());
        return level;
    }

    public Report report() {
        return report;
    }

    /** The model is there and this computer keeps up with it. */
    private boolean ready() {
        if (suppressor != null) return true;
        RnnModel model = ModelLoader.poll();
        if (model == null) return false;
        suppressor = new NoiseSuppressor(model);
        return true;
    }

    private void enhance(short[] pcm, Settings settings) {
        if (autoGain == null) {
            Known known = LAST.get();
            autoGain = known != null && known.device.equals(device) ? new AutoGain(known.voice)
                : new AutoGain(AutoGain.decibels(Math.max(1e-3, settings.gain)));
        }
        if (reduced != settings.noiseReduction) {
            forgetAudio();
            reduced = settings.noiseReduction;
        }
        audioFlows = true;
        for (int i = 0; i < samples.length; i++) samples[i] = pcm[i];
        for (int hop = 0; hop < HOPS; hop++) {
            int offset = hop * NoiseSuppressor.FRAME;
            float speech = suppressor.analyze(samples, offset);
            double level = suppressor.level() / 32768.0;
            noise.hear(level, speech);
            autoGain.hear(level, speech, reduced ? noise.level() * REDUCED_NOISE : noise.level());
            if (reduced) suppressor.render(samples, offset, strength(speech));
        }
        LAST.set(new Known(device, autoGain.learned()));
        if (!reduced) return;
        for (int i = 0; i < samples.length; i++) {
            pcm[i] = (short) Math.clamp(Math.round(samples[i]), Short.MIN_VALUE, Short.MAX_VALUE);
        }
    }

    /**
     * Full strength in pauses. During words, a clean microphone keeps its own sound, because even a good network takes
     * a little from the voice.
     */
    private float strength(float speech) {
        speaking = Math.max(Math.clamp((speech - 0.2) / 0.4, 0.0, 1.0), speaking * 0.9);
        double clean = noise.isKnown()
            ? Math.clamp((NOISY_DB - AutoGain.decibels(noise.level())) / (NOISY_DB - CLEAN_DB), 0.0, 1.0)
            : 0.0;
        return (float) (1.0 - clean * speaking);
    }

    private void forgetAudio() {
        if (!audioFlows) return;
        audioFlows = false;
        speaking = 0.0;
        suppressor.forgetAudio();
    }

    private void watchSpeed(long nanos) {
        averageNanos += (nanos - averageNanos) / Math.min(++timedFrames, SLOW_FRAMES);
        if (timedFrames < SLOW_FRAMES || averageNanos < TOO_SLOW_NANOS) return;
        tooSlow = true;
        AkashicVoiceChat.LOG.warn(
            "This computer needs {} ms to clean 20 ms of voice. Noise reduction and automatic gain rest until the microphone is opened again",
            Math.round(averageNanos / 1e6));
    }

    private void publish(boolean listening, double gainDb) {
        double voice = autoGain != null && autoGain.knowsVoice() ? autoGain.levelDb() : Double.NaN;
        double floor = noise.isKnown() ? AutoGain.decibels(noise.level()) : Double.NaN;
        report = new Report(listening, voice, floor, gainDb, clipped);
    }

    /**
     * Several samples in a row at the very top: the microphone itself is set too loud, and nothing here can mend it.
     */
    private void noticeClipping(short[] pcm) {
        for (short sample : pcm) {
            clippedRun = sample >= 32_760 || sample <= -32_760 ? clippedRun + 1 : 0;
            if (clippedRun >= 4) clipped = true;
        }
    }

    /** Single-pole high-pass at about 120 Hz, the filter behind the old "noiseSuppression" setting. */
    private void removeRumble(short[] pcm) {
        for (int i = 0; i < pcm.length; i++) {
            double x = pcm[i];
            double y = 0.985 * (rumbleState[1] + x - rumbleState[0]);
            rumbleState[0] = x;
            rumbleState[1] = y;
            pcm[i] = (short) Math.clamp(Math.round(y), Short.MIN_VALUE, Short.MAX_VALUE);
        }
    }
}
