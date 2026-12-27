package dev.akashic.voicechat.client;

import java.lang.reflect.Field;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.net.UnknownHostException;
import java.util.Arrays;

import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.SoundHandler;
import net.minecraft.client.audio.SoundManager;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.NetworkManager;
import net.minecraft.util.ChatComponentTranslation;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import dev.akashic.voicechat.AkashicVoiceChat;
import dev.akashic.voicechat.client.acoustics.AcousticEngine;
import dev.akashic.voicechat.client.acoustics.AcousticScene;
import dev.akashic.voicechat.client.acoustics.MinecraftVoxels;
import dev.akashic.voicechat.client.audio.OpenAlAccess;
import dev.akashic.voicechat.client.audio.OutputDeviceSwitch;
import dev.akashic.voicechat.client.audio.capture.OpenALCaptureBackend;
import dev.akashic.voicechat.client.groups.ClientGroupCache;
import dev.akashic.voicechat.client.groups.ClientPlayerRoster;
import dev.akashic.voicechat.client.groups.PendingInviteQueue;
import dev.akashic.voicechat.client.gui.GuiGroupInviteBanner;
import dev.akashic.voicechat.client.gui.GuiSetupWizard;
import dev.akashic.voicechat.client.gui.GuiVoiceChatHub;
import dev.akashic.voicechat.client.keybinds.AkashicVoiceChatKeybinds;
import dev.akashic.voicechat.client.keybinds.PttInputBridge;
import dev.akashic.voicechat.client.playback.AudioPlayback;
import dev.akashic.voicechat.client.spatial.DistanceCurve;
import dev.akashic.voicechat.client.spatial.SpatialSceneSampler;
import dev.akashic.voicechat.config.AkashicVoiceChatConfig;
import dev.akashic.voicechat.network.AkashicVoiceChatChannel;
import dev.akashic.voicechat.network.packets.AkashicVoiceChatPacketInviteNotify;
import dev.akashic.voicechat.network.packets.AkashicVoiceChatPacketRequestSecret;

public final class ClientVoiceBootstrap {

    private static final long BOOTSTRAP_RESPONSE_TIMEOUT_NANOS = 10_000_000_000L;
    private static final long MAX_BOOTSTRAP_RESPONSE_TIMEOUT_NANOS = 60_000_000_000L;
    private static final long CONNECT_RETRY_NANOS = 3_000_000_000L;
    private static final long VOICE_AUTH_RECOVERY_NANOS = 20_000_000_000L;

    private volatile boolean secretRequested = false;
    private volatile boolean wizardShown = false;
    private boolean androidHintShown;
    private volatile long lastBootstrapRequestNanos;
    // Grows while nobody answers, as on a server without this mod.
    private long bootstrapTimeoutNanos = BOOTSTRAP_RESPONSE_TIMEOUT_NANOS;
    private long lastConnectFailureNanos = System.nanoTime() - CONNECT_RETRY_NANOS;
    private volatile long unauthenticatedSinceNanos;
    private final ServerJoinDetector joins = new ServerJoinDetector();
    private final AcousticEngine acoustics = new AcousticEngine();
    private final MinecraftVoxels voxels = new MinecraftVoxels();
    private static volatile boolean rebootstrapRequested;

    private ClientVoiceBootstrap() {}

    public static void requestRebootstrap() {
        rebootstrapRequested = true;
    }

    public static void install() {
        MixerBridge.install();
        applyConfigToGate();
        FMLCommonHandler.instance()
            .bus()
            .register(new ClientVoiceBootstrap());
    }

    private static void applyConfigToGate() {
        String mode = AkashicVoiceChatConfig.activationMode();
        if ("voice".equalsIgnoreCase(mode)) {
            MicGate.setMode(MicGate.Mode.VOICE);
        } else if ("always".equalsIgnoreCase(mode)) {
            MicGate.setMode(MicGate.Mode.ALWAYS);
        } else {
            MicGate.setMode(MicGate.Mode.PTT);
        }
    }

    private static InetAddress resolveServerHost(Minecraft mc) {
        try {
            NetHandlerPlayClient handler = mc.getNetHandler();
            if (handler != null) {
                NetworkManager nm = handler.getNetworkManager();
                if (nm != null) {
                    SocketAddress addr = nm.getSocketAddress();
                    if (addr instanceof InetSocketAddress) {
                        return ((InetSocketAddress) addr).getAddress();
                    }
                }
            }
            return InetAddress.getByName("127.0.0.1");
        } catch (UnknownHostException e) {
            return null;
        }
    }

    // AkashicMixer can tear down the native library inside its NORMAL priority END handler.
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void beforeSoundWatchdog(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            OpenAlAccess.pause();
            MixerBridge.refresh();
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void afterSoundWatchdog(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END) OpenAlAccess.resume();
    }

    private static void restartEngine(SoundHandler handler) throws ReflectiveOperationException {
        // Find by type so the private field works under MCP and SRG names.
        for (Field field : SoundHandler.class.getDeclaredFields()) {
            if (field.getType() == SoundManager.class) {
                field.setAccessible(true);
                SoundManager manager = (SoundManager) field.get(handler);
                OpenALCaptureBackend.beforeSoundRestart();
                manager.reloadSoundSystem();
                return;
            }
        }
        throw new NoSuchFieldException("Minecraft SoundManager");
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null) return;
        EntityPlayer player = mc.thePlayer;

        if (player == null) {
            // Left world (or not in one yet). Reset so next join re-requests.
            if (secretRequested) {
                secretRequested = false;
                wizardShown = false;
                ClientSecretCache.clear();
                ClientGroupCache.clear();
                ClientPlayerRoster.clear();
                PendingInviteQueue.clear();
                VoiceClientHolder.stop();
            }
            rebootstrapRequested = false;
            bootstrapTimeoutNanos = BOOTSTRAP_RESPONSE_TIMEOUT_NANOS;
            lastBootstrapRequestNanos = 0L;
            unauthenticatedSinceNanos = 0L;
            joins.reset();
            acoustics.reset();
            return;
        }

        if (joins.movedTo(mc.theWorld, mc.playerController)) {
            // The old voice server no longer answers. Waiting for its timeout would cost up to 14 seconds of voice.
            // The groups and the roster stay: the new server sent its own right after the join, maybe before this tick.
            AkashicVoiceChat.LOG.info("Joined another server; reconnecting the voice");
            forgetVoiceRoute();
        }
        if (rebootstrapRequested) {
            rebootstrapRequested = false;
            ClientGroupCache.clear();
            ClientPlayerRoster.clear();
            AkashicVoiceChat.LOG.info("Voice route changed; requesting a fresh bootstrap");
            forgetVoiceRoute();
        }

        // Pending group invites: pop one and show the banner if no other GUI is up.
        if (mc.currentScreen == null && !PendingInviteQueue.isEmpty()) {
            AkashicVoiceChatPacketInviteNotify n = PendingInviteQueue.pop();
            if (n != null) {
                mc.displayGuiScreen(new GuiGroupInviteBanner(n));
                return;
            }
        }

        // First-run setup wizard: show once after first world join, only if no other GUI is up.
        if (!AkashicVoiceChatConfig.firstRunComplete() && !wizardShown && mc.currentScreen == null) {
            wizardShown = true;
            mc.displayGuiScreen(new GuiSetupWizard());
            return;
        }

        // Settings hotkey: edge-triggered, only when no GUI is up.
        while (AkashicVoiceChatKeybinds.OPEN_SETTINGS.isPressed()) {
            if (mc.currentScreen == null) {
                mc.displayGuiScreen(new GuiVoiceChatHub());
                return;
            }
        }

        long nowNanos = System.nanoTime();
        VoiceClient activeVoice = VoiceClientHolder.get();
        if (activeVoice != null && activeVoice.needsFreshBootstrap()) {
            AkashicVoiceChat.LOG.warn("Voice transport requested a fresh bootstrap");
            VoiceClientHolder.stop();
            ClientSecretCache.clear();
            secretRequested = false;
            lastBootstrapRequestNanos = 0L;
            unauthenticatedSinceNanos = 0L;
            activeVoice = null;
        }
        if (activeVoice == null) {
            unauthenticatedSinceNanos = 0L;
            if (secretRequested && !ClientSecretCache.hasSecret()
                && lastBootstrapRequestNanos != 0L
                && nowNanos - lastBootstrapRequestNanos >= bootstrapTimeoutNanos) {
                bootstrapTimeoutNanos = Math.min(2L * bootstrapTimeoutNanos, MAX_BOOTSTRAP_RESPONSE_TIMEOUT_NANOS);
                secretRequested = false;
                lastBootstrapRequestNanos = 0L;
                // Without an answer there is no voice server here, and these may still be the last server's.
                ClientGroupCache.clear();
                ClientPlayerRoster.clear();
                AkashicVoiceChat.LOG.debug("Voice bootstrap timed out; retrying");
            }
        } else if (activeVoice.isAuthenticated()) {
            unauthenticatedSinceNanos = 0L;
        } else if (unauthenticatedSinceNanos == 0L) {
            unauthenticatedSinceNanos = nowNanos;
        } else if (nowNanos - unauthenticatedSinceNanos >= VOICE_AUTH_RECOVERY_NANOS) {
            AkashicVoiceChat.LOG.warn("Voice authentication did not recover; requesting a fresh bootstrap");
            VoiceClientHolder.stop();
            ClientSecretCache.clear();
            secretRequested = false;
            lastBootstrapRequestNanos = 0L;
            unauthenticatedSinceNanos = 0L;
        }

        // Once per game: on a phone nothing else shows why nobody hears the player.
        if (activeVoice != null && activeVoice.takeMicrophoneBlocked() && !androidHintShown) {
            androidHintShown = true;
            player.addChatMessage(new ChatComponentTranslation("akashicvoicechat.mic.android"));
        }

        // In a world. Step 1: request the secret if we haven't yet.
        if (!secretRequested) {
            ClientSecretCache.clear();
            VoiceClientHolder.stop();
            if (bootstrapTimeoutNanos == BOOTSTRAP_RESPONSE_TIMEOUT_NANOS) {
                AkashicVoiceChat.LOG.info("Requesting voice bootstrap from server");
            }
            AkashicVoiceChatChannel.get()
                .sendToServer(new AkashicVoiceChatPacketRequestSecret());
            secretRequested = true;
            lastBootstrapRequestNanos = System.nanoTime();
        }

        // Two requests can cross a change of route, and then only the last secret is valid.
        activeVoice = VoiceClientHolder.get();
        if (activeVoice != null && !activeVoice.isAuthenticated()
            && ClientSecretCache.hasSecret()
            && !activeVoice.isSession(ClientSecretCache.getSessionId())) {
            VoiceClientHolder.stop();
        }

        // Step 2: once the secret arrives, open the UDP voice connection.
        if (ClientSecretCache.hasSecret() && VoiceClientHolder.get() == null
            && nowNanos - lastConnectFailureNanos >= CONNECT_RETRY_NANOS) {
            InetAddress host = resolveServerHost(mc);
            if (host != null) {
                byte[] secret = ClientSecretCache.getMasterSecret();
                if (secret != null) {
                    try {
                        if (VoiceClientHolder.connect(
                            ClientSecretCache.getPlayerId(),
                            secret,
                            host,
                            ClientSecretCache.getUdpPort(),
                            ClientSecretCache.getSessionId())) {
                            ClientSecretCache.clear();
                            bootstrapTimeoutNanos = BOOTSTRAP_RESPONSE_TIMEOUT_NANOS;
                            lastBootstrapRequestNanos = 0L;
                            unauthenticatedSinceNanos = 0L;
                        } else {
                            lastConnectFailureNanos = nowNanos;
                        }
                    } finally {
                        Arrays.fill(secret, (byte) 0);
                    }
                }
            }
        }

        // Mute toggle (edge-triggered). State change is shown by the HUD icon, no chat spam.
        while (AkashicVoiceChatKeybinds.MUTE_TOGGLE.isPressed()) {
            MicGate.toggleMute();
        }

        // PTT tick reconciliation remains as a fallback for missed raw input events.
        PttInputBridge.syncNow();

        // Audio config update. Positions follow the rendered frames, in onRenderTick.
        AudioPlayback p = AudioPlayback.get();
        if (p == null) return;
        p.setMixerFollowsDefault(MixerBridge.handles("DEFAULT_CHANGED"));
        if (MixerBridge.acceptsLevels()) {
            float audible = p.takeAudibleLevel();
            MixerBridge
                .report(MicGate.isDeafened() || MixerBridge.gain() == 0F || p.isOutputRecovering() ? 0F : audible);
        }
        if (p.claimSharedOutputReload()) {
            try {
                if (!MixerBridge.handles(p.outputRecoveryReason()) && !p.contextReplaced()) {
                    String reason = p.outputRecoveryReason();
                    boolean deviceOnly = "DISCONNECTED".equals(reason) || "DEFAULT_CHANGED".equals(reason);
                    if (!deviceOnly || !OutputDeviceSwitch.toDefault()) restartEngine(mc.getSoundHandler());
                }
                p.sharedOutputReloadIssued();
            } catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
                p.sharedOutputReloadFailed();
                AkashicVoiceChat.LOG.warn("Minecraft sound system reload failed during voice output recovery", failure);
            }
        }
        p.setMaxDistance(AkashicVoiceChatConfig.voiceRadius());
        p.setReferenceDistance((float) AkashicVoiceChatConfig.referenceDistance());
        p.setDistanceCurve(DistanceCurve.fromConfig(AkashicVoiceChatConfig.distanceCurve()));
        p.setDeafened(MicGate.isDeafened() || MixerBridge.gain() == 0F);
        p.setListenerGain((float) AkashicVoiceChatConfig.playbackVolume() * MixerBridge.gain());
        boolean spatial = "normal".equals(AkashicVoiceChatConfig.audio3dMode());
        p.setSpatial(spatial);
        if (!spatial || !AkashicVoiceChatConfig.environmentalAcoustics()) {
            acoustics.reset();
            p.setAcousticScene(AcousticScene.CLEAN);
        } else {
            p.setAcousticScene(
                acoustics.tick(
                    voxels.in(player.worldObj),
                    player.posX,
                    player.posY + player.getEyeHeight(),
                    player.posZ,
                    p.heardVoices(),
                    AkashicVoiceChatConfig.acousticSettings()));
        }
    }

    private void forgetVoiceRoute() {
        bootstrapTimeoutNanos = BOOTSTRAP_RESPONSE_TIMEOUT_NANOS;
        secretRequested = false;
        ClientSecretCache.clear();
        PendingInviteQueue.clear();
        VoiceClientHolder.stop();
        lastBootstrapRequestNanos = 0L;
        // A failure to reach the last server says nothing about this one.
        lastConnectFailureNanos = System.nanoTime() - CONNECT_RETRY_NANOS;
        unauthenticatedSinceNanos = 0L;
        acoustics.reset();
    }

    /** Every rendered frame, not every tick: 20 updates per second are audible as steps while turning. */
    @SubscribeEvent
    public void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        AudioPlayback playback = AudioPlayback.get();
        if (playback != null)
            playback.updateScene(SpatialSceneSampler.sample(Minecraft.getMinecraft(), event.renderTickTime));
    }
}
