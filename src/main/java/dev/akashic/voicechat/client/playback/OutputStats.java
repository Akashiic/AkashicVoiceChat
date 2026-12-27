package dev.akashic.voicechat.client.playback;

/**
 * What the sound output lost since the game started, after the network and the jitter buffer did their part.
 *
 * @param lostFrames         decoded 20 ms frames that never reached the speakers
 * @param stalls             times the output fell behind long enough to be heard
 * @param longestStallMillis the longest of them
 * @param recoveries         times voice had to wait for the game's sound engine to come back
 */
public record OutputStats(long lostFrames, long stalls, long longestStallMillis, long recoveries) {}
