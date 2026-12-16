package dev.akashic.voicechat.api;

@FunctionalInterface
public interface VoiceListenerRegistration extends AutoCloseable {
    @Override
    void close();
}
