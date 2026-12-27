package dev.akashic.voicechat.client.acoustics;

import java.util.Map;
import java.util.UUID;

/** Immutable result of one acoustics tick, handed from the client thread to the audio thread. */
public record AcousticScene(VoiceReverb reverb, VoicePath ambient, Map<UUID, VoicePath> paths) {

    public static final AcousticScene CLEAN = new AcousticScene(VoiceReverb.DRY, VoicePath.CLEAR, Map.of());

    /** The ambient path covers the first moment of a new voice, before its own path is measured. */
    public VoicePath path(UUID speaker) {
        return paths.getOrDefault(speaker, ambient);
    }
}
