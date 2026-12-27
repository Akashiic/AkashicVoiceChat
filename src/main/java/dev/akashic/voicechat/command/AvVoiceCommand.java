package dev.akashic.voicechat.command;

import java.util.List;
import java.util.UUID;

import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ChatComponentTranslation;

import com.mojang.authlib.GameProfile;

import dev.akashic.voicechat.AkashicVoiceChat;
import dev.akashic.voicechat.server.moderation.VoiceMutes;

/** The Gateway's voice moderation, with the same name and words, for a server that runs the voice by itself. */
public class AvVoiceCommand extends CommandBase {

    private static final String KEY = "akashicvoicechat.moderation.";

    @Override
    public String getCommandName() {
        return "avvoice";
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "/avvoice [status | mute <player|uuid> | unmute <player|uuid> | check <player|uuid>]";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 3;
    }

    @Override
    public List<String> addTabCompletionOptions(ICommandSender sender, String[] args) {
        if (args.length == 1) return matching(args, "status", "mute", "unmute", "check");
        if (args.length == 2) return matching(
            args,
            MinecraftServer.getServer()
                .getAllUsernames());
        return null;
    }

    @SuppressWarnings("unchecked")
    private static List<String> matching(String[] args, String... words) {
        return getListOfStringsMatchingLastWord(args, words);
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        VoiceMutes mutes = VoiceMutes.get();
        if (mutes == null) {
            tell(sender, "unavailable");
            return;
        }
        String action = args.length == 0 ? "status" : args[0];
        if (args.length <= 1 && "status".equals(action)) {
            tell(sender, "status", mutes.count());
            return;
        }
        if (args.length != 2) throw new WrongUsageException(getCommandUsage(sender));
        UUID target = resolve(args[1]);
        if (target == null) {
            tell(sender, "unknown", args[1]);
            return;
        }
        switch (action) {
            case "mute" -> change(sender, mutes, target, args[1], true);
            case "unmute" -> change(sender, mutes, target, args[1], false);
            case "check" -> tell(sender, mutes.isMuted(target) ? "isMuted" : "isNotMuted", args[1]);
            default -> throw new WrongUsageException(getCommandUsage(sender));
        }
    }

    private static void change(ICommandSender sender, VoiceMutes mutes, UUID target, String name, boolean mute) {
        if (!mutes.set(target, mute)) {
            tell(sender, mutes.isMuted(target) == mute ? mute ? "isMuted" : "isNotMuted" : "full", name);
            return;
        }
        AkashicVoiceChat.LOG
            .info("{} {} the voice of {}", sender.getCommandSenderName(), mute ? "muted" : "unmuted", target);
        tell(sender, mute ? "muted" : "unmuted", name);
        EntityPlayerMP player = online(target);
        if (player != null) tell(player, mute ? "youAreMuted" : "youAreUnmuted");
    }

    private static UUID resolve(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException name) {
            // Reads the online players only. Asking Mojang here would stop the server while it waits.
            for (GameProfile profile : MinecraftServer.getServer()
                .getConfigurationManager()
                .func_152600_g()) {
                if (profile.getName()
                    .equalsIgnoreCase(value)) return profile.getId();
            }
            return null;
        }
    }

    private static EntityPlayerMP online(UUID id) {
        for (Object player : MinecraftServer.getServer()
            .getConfigurationManager().playerEntityList) {
            if (((EntityPlayerMP) player).getUniqueID()
                .equals(id)) return (EntityPlayerMP) player;
        }
        return null;
    }

    private static void tell(ICommandSender target, String message, Object... values) {
        target.addChatMessage(new ChatComponentTranslation(KEY + message, values));
    }
}
