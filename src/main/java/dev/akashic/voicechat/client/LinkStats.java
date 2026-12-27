package dev.akashic.voicechat.client;

/**
 * Loss on the connection between this client and the voice server.
 *
 * @param incomingLoss smoothed share of packets from the server that do not arrive, 0 to 1
 * @param repeatedToUs earlier frames this client asks the server to repeat in each voice packet
 * @param repeatedByUs earlier frames the server asks this client to repeat
 */
public record LinkStats(double incomingLoss, int repeatedToUs, int repeatedByUs) {}
