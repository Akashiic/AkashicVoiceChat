package dev.akashic.voicechat.client;

/** Run twice, with and without AkashicMixer API v1 on the classpath. */
public final class MixerIntegrationSmoke {
    public static void main(String[] args) throws Exception {
        MixerBridge.install();
        if (args.length == 0) {
            check(MixerBridge.gain() == 1F && !MixerBridge.handles("DISCONNECTED"));
            System.out.println("STANDALONE_OK");
            return;
        }
        Class<?> api = Class.forName("com.akashiic.mixer.api.AkashicMixerApi");
        Object channel = api.getMethod("channel", String.class).invoke(null, "voice");
        Object master = api.getMethod("master").invoke(null);
        channel.getClass().getMethod("setVolumePercent", int.class).invoke(channel, 50);
        master.getClass().getMethod("setVolumePercent", int.class).invoke(master, 50);
        api.getMethod("setRecoversSoundEngine", boolean.class).invoke(null, true);
        MixerBridge.refresh();
        check(MixerBridge.gain() == 0.25F && MixerBridge.handles("DISCONNECTED")
            && !MixerBridge.handles("DEFAULT_CHANGED"));
        check(MixerBridge.acceptsLevels());
        MixerBridge.report(0.25F);
        check((Float) api.getMethod("loudestAudible").invoke(null) == 0.25F);
        channel.getClass().getMethod("setMuted", boolean.class).invoke(channel, true);
        api.getMethod("setFollowsDefaultDevice", boolean.class).invoke(null, true);
        MixerBridge.refresh();
        check(MixerBridge.gain() == 0 && MixerBridge.handles("DEFAULT_CHANGED"));
        channel.getClass().getMethod("setMuted", boolean.class).invoke(channel, false);
        master.getClass().getMethod("setMuted", boolean.class).invoke(master, true);
        MixerBridge.refresh();
        check(MixerBridge.gain() == 0);
        System.out.println("MIXER_V1_OK");
    }
    private static void check(boolean ok) { if (!ok) throw new AssertionError(); }
}
