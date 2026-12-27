package dev.akashic.voicechat.client.playback;

import org.lwjgl.openal.AL;
import org.lwjgl.openal.AL10;

import dev.akashic.voicechat.client.acoustics.VoicePath;
import dev.akashic.voicechat.client.acoustics.VoiceReverb;

/** Opens an isolated OpenAL context; never starts Minecraft or microphone capture. */
public final class OpenAlEfxSmoke {
    public static void main(String[] args) throws Exception {
        boolean created = false;
        VoiceEnvironmentEffects effects = null;
        PlaybackChannel channel = null;
        try {
            if (!AL.isCreated()) {
                AL.create();
                created = true;
            }
            effects = VoiceEnvironmentEffects.create();
            System.out.println("EFX_SUPPORTED=" + effects.supported());
            if (effects.supported()) {
                channel = new PlaybackChannel(4f);
                channel.setSpatial(true);
                channel.setPosition(2f, 1f, -3f);
                VoicePath[] paths = { VoicePath.CLEAR, new VoicePath(0.6f, 0.3f, 0.2f), new VoicePath(0.85f, 0.25f, 0f),
                    null };
                for (float decay = 0.6f; decay <= 2.6f; decay += 0.2f) {
                    VoiceReverb reverb = new VoiceReverb(0.15f, decay, 0.7f);
                    if (!effects.apply(reverb)) throw new AssertionError("Reverb not applied: " + reverb);
                    for (VoicePath path : paths) channel.setAcoustics(effects, path);
                }
                if (!effects.apply(VoiceReverb.DRY)) throw new AssertionError("Could not return to dry");
                channel.setAcoustics(effects, VoicePath.CLEAR);
                int error = AL10.alGetError();
                if (error != AL10.AL_NO_ERROR) throw new AssertionError("OpenAL error " + error);
                channel.close();
                channel = null;
            }
            System.out.println("OPENAL_EFX_SMOKE_OK");
        } finally {
            if (channel != null) try { channel.close(); } catch (Throwable ignored) { }
            if (effects != null) effects.close();
            if (created && AL.isCreated()) AL.destroy();
        }
    }
}
