package dev.akashic.voicechat.api;

import java.util.Objects;

public record VoiceSessionEvent(VoicePlayer player, VoiceSessionAction action) {
    public VoiceSessionEvent {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(action, "action");
    }
}
