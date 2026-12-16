package dev.akashic.voicechat.client.groups;

import java.util.Deque;
import java.util.concurrent.ConcurrentLinkedDeque;

import dev.akashic.voicechat.network.packets.AkashicVoiceChatPacketInviteNotify;

public final class PendingInviteQueue {

    private static final Deque<AkashicVoiceChatPacketInviteNotify> queue = new ConcurrentLinkedDeque<>();

    private PendingInviteQueue() {}

    public static void enqueue(AkashicVoiceChatPacketInviteNotify n) {
        queue.add(n);
    }

    public static AkashicVoiceChatPacketInviteNotify peek() {
        return queue.peek();
    }

    public static AkashicVoiceChatPacketInviteNotify pop() {
        return queue.poll();
    }

    public static boolean isEmpty() {
        return queue.isEmpty();
    }

    public static void clear() {
        queue.clear();
    }
}
