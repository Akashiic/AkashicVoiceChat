package dev.akashic.voicechat.platform.agent;

import dev.akashic.voicechat.platform.bridge.AkashicVoiceChatSpeakerFrame;
import dev.akashic.voicechat.platform.bridge.BridgeDelivery;
import dev.akashic.voicechat.platform.bridge.BridgeStreamReset;
import dev.akashic.voicechat.platform.bridge.ManagedPlayer;

import java.util.Objects;
import java.util.UUID;

public sealed interface AgentMessage {
    record Ready() implements AgentMessage {}
    record Attach(ManagedPlayer player) implements AgentMessage {
        public Attach { Objects.requireNonNull(player, "player"); }
    }
    record Detach(UUID playerId) implements AgentMessage {
        public Detach { Objects.requireNonNull(playerId, "playerId"); }
    }
    record SpeakerFrame(AkashicVoiceChatSpeakerFrame frame) implements AgentMessage {
        public SpeakerFrame { Objects.requireNonNull(frame, "frame"); }
    }
    record SpeakerReset(UUID speakerId) implements AgentMessage {
        public SpeakerReset { Objects.requireNonNull(speakerId, "speakerId"); }
    }
    record SvcDelivery(BridgeDelivery delivery) implements AgentMessage {
        public SvcDelivery { Objects.requireNonNull(delivery, "delivery"); }
    }
    record SvcReset(BridgeStreamReset reset) implements AgentMessage {
        public SvcReset { Objects.requireNonNull(reset, "reset"); }
    }
    record Ping(long timestamp) implements AgentMessage {}
    record Pong(long timestamp) implements AgentMessage {}
}
