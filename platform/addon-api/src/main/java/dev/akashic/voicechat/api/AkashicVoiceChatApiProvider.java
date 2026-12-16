package dev.akashic.voicechat.api;

/** Implemented by a host plugin that exposes an AkashicVoiceChat addon API instance. */
public interface AkashicVoiceChatApiProvider {
    AkashicVoiceChatApi akashicVoiceChatApi();
}
