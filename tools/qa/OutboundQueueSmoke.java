import java.util.concurrent.atomic.AtomicLong;

import dev.akashic.voicechat.common.agent.OutboundQueue;
import dev.akashic.voicechat.common.crypto.ReplayWindow;

/** The agent link under a busy room, and the replay window under many voices. */
public final class OutboundQueueSmoke {
    private static final long MILLI = 1_000_000L;

    public static void main(String[] args) throws Exception {
        burstOfOneFrameForEveryListenerSurvives();
        staleAudioIsDroppedAndResetsAreNot();
        controlGoesFirstAndABusyRouteUpFits();
        closeWakesTheWriter();
        replayWindowToleratesReordering();
        System.out.println("OUTBOUND_QUEUE_OK");
    }

    private static void burstOfOneFrameForEveryListenerSurvives() {
        AtomicLong dropped = new AtomicLong();
        OutboundQueue<Integer> queue = new OutboundQueue<>(dropped);
        for (int i = 0; i < 1_000; i++) check(queue.offerMedia(i, true, 0L), "media refused");
        for (int i = 0; i < 1_000; i++) check(queue.poll(MILLI) == i, "voice out of order at " + i);
        check(dropped.get() == 0L && queue.poll(MILLI) == null, "a burst lost voice");
    }

    private static void staleAudioIsDroppedAndResetsAreNot() {
        AtomicLong dropped = new AtomicLong();
        OutboundQueue<String> queue = new OutboundQueue<>(dropped);
        queue.offerMedia("reset", false, 0L);
        queue.offerMedia("old", true, 0L);
        queue.offerMedia("new", true, 400L * MILLI);
        check("reset".equals(queue.poll(600L * MILLI)), "reset lost");
        check("new".equals(queue.poll(600L * MILLI)), "stale audio was sent");
        check(dropped.get() == 1L, "stale audio not counted");

        queue.offerMedia("reset", false, 0L);
        for (int i = 0; i < OutboundQueue.MAX_MEDIA + 10; i++) queue.offerMedia("voice", true, 0L);
        check(queue.mediaSize() == OutboundQueue.MAX_MEDIA, "queue is not bounded");
        check("reset".equals(queue.poll(0L)), "a full queue dropped a reset");
    }

    private static void controlGoesFirstAndABusyRouteUpFits() {
        OutboundQueue<Integer> queue = new OutboundQueue<>(new AtomicLong());
        queue.offerMedia(-1, true, 0L);
        for (int i = 0; i < 1_000; i++) check(queue.offerControl(i), "control refused at " + i);
        check(queue.poll(0L) == 0, "voice went before control");
        for (int i = queue.controlSize(); i < OutboundQueue.MAX_CONTROL; i++) queue.offerControl(i);
        check(!queue.offerControl(0), "control is not bounded");
    }

    private static void closeWakesTheWriter() throws Exception {
        OutboundQueue<Integer> queue = new OutboundQueue<>(new AtomicLong());
        Thread writer = Thread.ofVirtual().start(() -> {
            try {
                check(queue.take() == null, "closed queue returned a message");
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        Thread.sleep(20L);
        queue.close();
        check(writer.join(java.time.Duration.ofSeconds(3)), "writer still waits");
        check(!queue.offerControl(1) && !queue.offerMedia(1, true, 0L), "closed queue accepts messages");
    }

    private static void replayWindowToleratesReordering() {
        ReplayWindow window = new ReplayWindow();
        check(window.accept(5_000L), "first counter refused");
        long oldest = 5_000L - ReplayWindow.WINDOW_BITS + 1L;
        check(window.accept(oldest) && window.accept(4_900L), "a late packet was refused");
        check(!window.accept(oldest) && !window.accept(4_900L) && !window.accept(5_000L), "replay accepted");
        check(!window.accept(oldest - 1L), "accepted outside the window");
        check(window.accept(5_100L) && !window.accept(4_900L), "moving the window forgot a counter");
        check(window.accept(5_050L), "skipped counter refused after the window moved");
        // The same bits of the ring, one turn later.
        check(window.accept(5_100L + ReplayWindow.WINDOW_BITS - 1L), "jump refused");
        check(window.accept(5_101L), "a bit of the last turn was kept");
        check(!window.accept(5_100L), "replay accepted after a turn");
        check(window.accept(1_000_000L) && !window.accept(5_101L), "far jump");
        check(!window.accept(-1L), "negative counter accepted");
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
