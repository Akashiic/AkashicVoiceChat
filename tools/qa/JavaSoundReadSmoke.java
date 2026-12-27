package dev.akashic.voicechat.client.audio.capture;

import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicInteger;

import javax.sound.sampled.TargetDataLine;

/** How the microphone is read, with a line whose fill level the test decides. */
public final class JavaSoundReadSmoke {
    private static final AtomicInteger available = new AtomicInteger();
    private static final AtomicInteger blockingReads = new AtomicInteger();
    private static volatile boolean open = true;

    public static void main(String[] args) throws Exception {
        TargetDataLine line = (TargetDataLine) Proxy.newProxyInstance(
            JavaSoundReadSmoke.class.getClassLoader(), new Class<?>[] {TargetDataLine.class},
            (proxy, method, values) -> switch (method.getName()) {
                case "available" -> available.get();
                case "isOpen" -> open;
                case "read" -> {
                    int length = (Integer) values[2];
                    if (available.get() < length) blockingReads.incrementAndGet();
                    yield length;
                }
                default -> null;
            });
        var device = new JavaSoundCaptureBackend.Device(line, "test");
        byte[] buffer = new byte[1_920];

        available.set(481);
        check(device.read(buffer, 0, buffer.length) == 480, "read half a sample or waited for a full frame");
        available.set(10_000);
        check(device.read(buffer, 0, buffer.length) == buffer.length, "read more than asked");
        check(blockingReads.get() == 0, "blocked although sound was there");

        available.set(0);
        Thread.ofVirtual().start(() -> {
            sleep(30L);
            available.set(960);
        });
        check(device.read(buffer, 0, buffer.length) == 960 && blockingReads.get() == 0, "did not wait for sound");

        available.set(0);
        check(device.read(buffer, 0, buffer.length) == buffer.length && blockingReads.get() == 1,
            "a driver that reports nothing has to be read the old way");

        Thread.currentThread().interrupt();
        check(device.read(buffer, 0, buffer.length) == 0 && Thread.interrupted(), "interrupt ignored or swallowed");
        open = false;
        check(device.read(buffer, 0, buffer.length) == -1, "a closed line looks like silence");
        System.out.println("JAVASOUND_READ_OK");
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
