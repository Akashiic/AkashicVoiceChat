package dev.akashic.voicechat.api;

import java.util.Optional;

public final class AkashicVoiceChatApiDiscovery {
    public static final String GATEWAY_PLUGIN_ID = "akashicvoicechatgateway";

    private AkashicVoiceChatApiDiscovery() {}

    public static Optional<AkashicVoiceChatApi> fromPluginInstance(Object pluginInstance) {
        if (!(pluginInstance instanceof AkashicVoiceChatApiProvider provider)) return Optional.empty();
        return Optional.ofNullable(provider.akashicVoiceChatApi());
    }

    public static AkashicVoiceChatApi requireFromPluginInstance(Object pluginInstance) {
        return fromPluginInstance(pluginInstance)
            .orElseThrow(() -> new IllegalStateException("AkashicVoiceChat addon API is unavailable"));
    }
}
