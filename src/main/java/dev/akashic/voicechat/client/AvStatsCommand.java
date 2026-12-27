package dev.akashic.voicechat.client;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import net.minecraft.client.Minecraft;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;

import dev.akashic.voicechat.BuildIdentity;
import dev.akashic.voicechat.client.jitter.PlayoutStats;
import dev.akashic.voicechat.client.playback.AudioPlayback;
import dev.akashic.voicechat.client.playback.OutputStats;

/** Client command {@code /avstats}: how incoming voice has been playing on this machine. */
public final class AvStatsCommand extends CommandBase {

    @Override
    public String getCommandName() {
        return "avstats";
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "/avstats";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 0;
    }

    @Override
    public boolean canCommandSenderUseCommand(ICommandSender sender) {
        return true;
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        sender.addChatMessage(new ChatComponentText("AkashicVoiceChat " + BuildIdentity.describe()));
        VoiceClient client = VoiceClientHolder.get();
        if (client == null) {
            sender.addChatMessage(new ChatComponentTranslation("akashicvoicechat.stats.offline"));
            return;
        }
        PlayoutStats total = client.totalStats();
        sender.addChatMessage(
            new ChatComponentTranslation(
                "akashicvoicechat.stats.total",
                total.played(),
                total.concealed(),
                total.recovered(),
                total.late(),
                total.interruptions()));
        sender.addChatMessage(
            new ChatComponentTranslation(
                "akashicvoicechat.stats.other",
                total.skipped(),
                total.duplicate(),
                total.resync()));
        LinkStats link = client.linkStats();
        if (link != null) {
            sender.addChatMessage(
                new ChatComponentTranslation(
                    "akashicvoicechat.stats.link",
                    String.format(Locale.ROOT, "%.1f%%", 100.0 * link.incomingLoss()),
                    link.repeatedToUs(),
                    link.repeatedByUs()));
        }
        AudioPlayback playback = AudioPlayback.get();
        if (playback != null) {
            OutputStats output = playback.outputStats();
            sender.addChatMessage(
                new ChatComponentTranslation(
                    "akashicvoicechat.stats.output",
                    output.lostFrames(),
                    output.stalls(),
                    output.longestStallMillis(),
                    output.recoveries()));
        }
        for (Map.Entry<UUID, PlayoutStats> talker : client.talkerStats()
            .entrySet()) {
            PlayoutStats stats = talker.getValue();
            sender.addChatMessage(
                new ChatComponentTranslation(
                    "akashicvoicechat.stats.talker",
                    name(talker.getKey()),
                    stats.played(),
                    stats.concealed(),
                    stats.recovered(),
                    stats.late(),
                    stats.interruptions(),
                    stats.prebufferMillis(),
                    stats.jitterMillis()));
        }
    }

    private static String name(UUID playerId) {
        EntityPlayer player = Minecraft.getMinecraft().theWorld != null
            ? Minecraft.getMinecraft().theWorld.func_152378_a(playerId)
            : null;
        return player != null ? player.getCommandSenderName()
            : playerId.toString()
                .substring(0, 8);
    }
}
