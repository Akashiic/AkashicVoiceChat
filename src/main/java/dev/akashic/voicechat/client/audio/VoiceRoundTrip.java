package dev.akashic.voicechat.client.audio;

import dev.akashic.voicechat.AkashicVoiceChat;
import dev.akashic.voicechat.common.codec.AudioFormatSpec;
import dev.akashic.voicechat.common.codec.OpusCodecFactory;
import dev.akashic.voicechat.common.codec.OpusDecoder;
import dev.akashic.voicechat.common.codec.OpusEncoder;

/**
 * Encodes and decodes a voice at the configured quality, for hearing what it does. Passes it on untouched on failure.
 */
final class VoiceRoundTrip implements AutoCloseable {

    private final byte[] packet = new byte[AudioFormatSpec.MAX_OPUS_PAYLOAD];
    private OpusEncoder encoder;
    private OpusDecoder decoder;

    VoiceRoundTrip() {
        try {
            encoder = OpusCodecFactory.createEncoder();
            decoder = OpusCodecFactory.createDecoder();
        } catch (RuntimeException | LinkageError failure) {
            giveUp(failure);
        }
    }

    void pass(short[] pcm) {
        if (decoder == null) return;
        try {
            int length = encoder.encode(pcm, packet);
            decoder.decode(packet, length, pcm);
        } catch (RuntimeException failure) {
            giveUp(failure);
        }
    }

    private void giveUp(Throwable failure) {
        AkashicVoiceChat.LOG.debug("The microphone test plays the voice without the codec", failure);
        close();
    }

    @Override
    public void close() {
        if (encoder != null) encoder.close();
        if (decoder != null) decoder.close();
        encoder = null;
        decoder = null;
    }
}
