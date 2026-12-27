package dev.akashic.voicechat.client.playback;

import org.lwjgl.openal.AL10;
import org.lwjgl.openal.AL11;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.ALCcontext;
import org.lwjgl.openal.ALCdevice;
import org.lwjgl.openal.EFX10;

import dev.akashic.voicechat.AkashicVoiceChat;
import dev.akashic.voicechat.client.acoustics.VoicePath;
import dev.akashic.voicechat.client.acoustics.VoiceReverb;

/** Owns the OpenAL EFX objects used only by AkashicVoiceChat. Audio-thread confined. */
final class VoiceEnvironmentEffects {

    private static final float REVERB_GAIN_HIGH = 0.7f;
    private static final float LATE_GAIN = 4f;
    /**
     * Slot gain at which the tail carries as much energy as the voice, measured on OpenAL Soft 1.25.2, the version of
     * TEOF 7.9. Older versions play short tails more quietly, so there the reverb only gets softer, never louder.
     */
    private static final float TAIL_GAIN = 0.40f;

    private final boolean supported;
    private final int effectId;
    private final int slotId;
    private final int filterId;
    private VoiceReverb applied;
    private float shapedDecay;
    private float shapedHighRatio;
    private boolean failureLogged;

    private VoiceEnvironmentEffects(boolean supported, int effectId, int slotId, int filterId) {
        this.supported = supported;
        this.effectId = effectId;
        this.slotId = slotId;
        this.filterId = filterId;
    }

    static VoiceEnvironmentEffects create() {
        try {
            ALCcontext context = ALC10.alcGetCurrentContext();
            ALCdevice device = context == null ? null : ALC10.alcGetContextsDevice(context);
            if (device == null || !ALC10.alcIsExtensionPresent(device, EFX10.ALC_EXT_EFX_NAME)) {
                AkashicVoiceChat.LOG.info("OpenAL EFX unavailable; environmental voice acoustics disabled");
                return new VoiceEnvironmentEffects(false, 0, 0, 0);
            }
            int effect = 0, slot = 0, filter = 0;
            try {
                effect = EFX10.alGenEffects();
                slot = EFX10.alGenAuxiliaryEffectSlots();
                filter = EFX10.alGenFilters();
                if (effect == 0 || slot == 0 || filter == 0) throw new IllegalStateException("No free EFX resources");
                EFX10.alEffecti(effect, EFX10.AL_EFFECT_TYPE, EFX10.AL_EFFECT_REVERB);
                EFX10.alFilteri(filter, EFX10.AL_FILTER_TYPE, EFX10.AL_FILTER_LOWPASS);
                shapeConstants(effect);
                // The level comes from us, never from OpenAL's distance guess, which can bury a far voice in echo.
                EFX10.alAuxiliaryEffectSloti(slot, EFX10.AL_EFFECTSLOT_AUXILIARY_SEND_AUTO, AL10.AL_FALSE);
                VoiceEnvironmentEffects effects = new VoiceEnvironmentEffects(true, effect, slot, filter);
                effects.apply(VoiceReverb.DRY);
                AkashicVoiceChat.LOG.info("OpenAL EFX enabled for environmental voice acoustics");
                return effects;
            } catch (RuntimeException | LinkageError | OutOfMemoryError failure) {
                try {
                    if (filter != 0) EFX10.alDeleteFilters(filter);
                } catch (Throwable ignored) {}
                try {
                    if (slot != 0) EFX10.alDeleteAuxiliaryEffectSlots(slot);
                } catch (Throwable ignored) {}
                try {
                    if (effect != 0) EFX10.alDeleteEffects(effect);
                } catch (Throwable ignored) {}
                throw failure;
            }
        } catch (OutOfMemoryError failure) {
            OpenAlOutputHealth.checkStackFailure(failure);
            return new VoiceEnvironmentEffects(false, 0, 0, 0);
        } catch (RuntimeException | LinkageError failure) {
            AkashicVoiceChat.LOG.warn("OpenAL EFX probe failed; environmental voice acoustics disabled", failure);
            return new VoiceEnvironmentEffects(false, 0, 0, 0);
        }
    }

    boolean supported() {
        return supported;
    }

    private static void shapeConstants(int effect) {
        // Full density and diffusion give a smooth tail. Lower values are what sounds like separate, metallic echoes.
        EFX10.alEffectf(effect, EFX10.AL_REVERB_DENSITY, 1f);
        EFX10.alEffectf(effect, EFX10.AL_REVERB_DIFFUSION, 1f);
        EFX10.alEffectf(effect, EFX10.AL_REVERB_GAIN, 1f);
        EFX10.alEffectf(effect, EFX10.AL_REVERB_GAINHF, REVERB_GAIN_HIGH);
        EFX10.alEffectf(effect, EFX10.AL_REVERB_REFLECTIONS_GAIN, 0f);
        EFX10.alEffectf(effect, EFX10.AL_REVERB_REFLECTIONS_DELAY, VoiceReverb.PRE_DELAY);
        EFX10.alEffectf(effect, EFX10.AL_REVERB_LATE_REVERB_GAIN, LATE_GAIN);
        EFX10.alEffectf(effect, EFX10.AL_REVERB_LATE_REVERB_DELAY, 0f);
        EFX10.alEffecti(effect, EFX10.AL_REVERB_DECAY_HFLIMIT, AL10.AL_TRUE);
    }

    /** Sets the shared reverb. Returns false if the driver refused it and the previous reverb is still active. */
    boolean apply(VoiceReverb reverb) {
        if (!supported || reverb.equals(applied)) return supported;
        try {
            // Rebuilding the tail is only worth it when the difference can be heard.
            if (Math.abs(reverb.decay() - shapedDecay) > 0.05f * shapedDecay
                || Math.abs(reverb.highRatio() - shapedHighRatio) > 0.05f) {
                EFX10.alEffectf(effectId, EFX10.AL_REVERB_DECAY_TIME, reverb.decay());
                EFX10.alEffectf(effectId, EFX10.AL_REVERB_DECAY_HFRATIO, reverb.highRatio());
                EFX10.alAuxiliaryEffectSloti(slotId, EFX10.AL_EFFECTSLOT_EFFECT, effectId);
                shapedDecay = reverb.decay();
                shapedHighRatio = reverb.highRatio();
            }
            EFX10.alAuxiliaryEffectSlotf(slotId, EFX10.AL_EFFECTSLOT_GAIN, slotGain(reverb));
            applied = reverb;
            failureLogged = false;
            return true;
        } catch (RuntimeException | LinkageError failure) {
            // The audio worker retries on every cycle, so say it once.
            if (!failureLogged) AkashicVoiceChat.LOG
                .warn("Voice reverb update failed; retrying with the previous one active", failure);
            failureLogged = true;
            return false;
        }
    }

    /** Scales OpenAL's tail to the energy asked for. OpenAlReverbClaritySmoke guards the measured constant. */
    static float slotGain(VoiceReverb reverb) {
        return reverb.dry() ? 0f : (float) Math.min(1, Math.sqrt(reverb.level()) * TAIL_GAIN);
    }

    /** Applies muffling and the reverb send to one source. OpenAL copies filter values, so one filter serves them all. */
    void route(int sourceId, VoicePath path) {
        if (!supported) return;
        AL10.alSourcei(sourceId, EFX10.AL_DIRECT_FILTER, filter(path.gain(), path.gainHigh()));
        boolean wet = path.send() > 0f && applied != null && !applied.dry();
        // The room follows the source's own distance model, so voice and reverb fade together.
        AL10.alSourcef(sourceId, EFX10.AL_ROOM_ROLLOFF_FACTOR, AL10.alGetSourcef(sourceId, AL10.AL_ROLLOFF_FACTOR));
        AL10.alSourcei(sourceId, EFX10.AL_AUXILIARY_SEND_FILTER_GAIN_AUTO, AL10.AL_FALSE);
        AL11.alSource3i(
            sourceId,
            EFX10.AL_AUXILIARY_SEND_FILTER,
            wet ? slotId : EFX10.AL_EFFECTSLOT_NULL,
            0,
            wet ? filter(path.send(), path.gainHigh()) : EFX10.AL_FILTER_NULL);
    }

    static void unroute(int sourceId) {
        AL10.alSourcei(sourceId, EFX10.AL_DIRECT_FILTER, EFX10.AL_FILTER_NULL);
        AL11.alSource3i(
            sourceId,
            EFX10.AL_AUXILIARY_SEND_FILTER,
            EFX10.AL_EFFECTSLOT_NULL,
            0,
            EFX10.AL_FILTER_NULL);
    }

    private int filter(float gain, float gainHigh) {
        if (gain >= 0.999f && gainHigh >= 0.999f) return EFX10.AL_FILTER_NULL;
        EFX10.alFilterf(filterId, EFX10.AL_LOWPASS_GAIN, gain);
        EFX10.alFilterf(filterId, EFX10.AL_LOWPASS_GAINHF, gainHigh);
        return filterId;
    }

    void close() {
        if (!supported) return;
        try {
            EFX10.alAuxiliaryEffectSloti(slotId, EFX10.AL_EFFECTSLOT_EFFECT, EFX10.AL_EFFECTSLOT_NULL);
        } catch (Throwable ignored) {}
        try {
            EFX10.alDeleteFilters(filterId);
        } catch (Throwable ignored) {}
        try {
            EFX10.alDeleteAuxiliaryEffectSlots(slotId);
        } catch (Throwable ignored) {}
        try {
            EFX10.alDeleteEffects(effectId);
        } catch (Throwable ignored) {}
    }
}
