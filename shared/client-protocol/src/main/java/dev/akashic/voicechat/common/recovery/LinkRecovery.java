package dev.akashic.voicechat.common.recovery;

import dev.akashic.voicechat.common.crypto.SessionCrypto;

/** Loss recovery on one encrypted link, once both ends have agreed to it. Each direction is measured by its receiver. */
public final class LinkRecovery {

    private final SessionCrypto crypto;
    private final LossMonitor incoming = new LossMonitor();
    private final FrameRepeater outgoing = new FrameRepeater();
    private final SequenceWindow micFrames = new SequenceWindow();

    public LinkRecovery(SessionCrypto crypto) {
        this.crypto = crypto;
    }

    /** Call about once per second. @return how many frames to ask the other side to repeat; 0 needs no request */
    public int framesToRequest() {
        SessionCrypto.Received received = crypto.received();
        return incoming.update(received.sent(), received.accepted());
    }

    public LossMonitor incoming() {
        return incoming;
    }

    public FrameRepeater outgoing() {
        return outgoing;
    }

    /** Frames from the player's microphone that a server has already passed on. */
    public SequenceWindow micFrames() {
        return micFrames;
    }
}
