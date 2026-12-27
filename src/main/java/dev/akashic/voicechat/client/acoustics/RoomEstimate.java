package dev.akashic.voicechat.client.acoustics;

/**
 * What the traced paths say about the space around the listener.
 *
 * @param openness       share of path segments that reached the open air, from 0 (sealed) to 1 (nothing around)
 * @param meanFreePath   average distance between reflections in blocks; equals 4V/S in a closed room
 * @param absorption     average energy lost per reflection at 1 kHz
 * @param absorptionHigh average energy lost per reflection at 4 kHz
 */
public record RoomEstimate(double openness, double meanFreePath, double absorption, double absorptionHigh) {

    public static final RoomEstimate OPEN_AIR = new RoomEstimate(1, 0, 1, 1);

    /** Loss that furniture, uneven walls and players add on top of the bare blocks. */
    private static final double SCATTER_LOSS = 0.05;

    /** Eyring reverberation time in seconds. Air openings count as surfaces that absorb everything. */
    public double reverberationTime() {
        return eyring(absorption);
    }

    public double reverberationTimeHigh() {
        return eyring(absorptionHigh);
    }

    private double eyring(double surfaceLoss) {
        double kept = (1 - Math.min(1, surfaceLoss + SCATTER_LOSS)) * (1 - openness);
        if (kept <= 1e-6 || meanFreePath <= 0) return 0;
        return 0.161 * meanFreePath / 4 / -Math.log(kept);
    }
}
