package dev.akashic.voicechat.client.acoustics;

import java.util.UUID;

/** Someone speaking nearby, with the world position of their mouth. */
public record HeardVoice(UUID speaker, double x, double y, double z) {}
