package dev.akashic.voicechat.client;

import java.lang.reflect.Method;

import dev.akashic.voicechat.AkashicVoiceChat;

/** Optional AkashicMixer v1. All reflective calls stay on the client thread. */
final class MixerBridge {

    private static Object channel;
    private static Method level, recover, follow;
    private static volatile Method report;
    private static volatile boolean recoversEngine, followsDefault;
    private static volatile float gain = 1F;

    private MixerBridge() {}

    static void install() {
        try {
            Class<?> api = Class.forName("com.akashiic.mixer.api.AkashicMixerApi");
            if (api.getField("API_VERSION")
                .getInt(null) != 1) return;
            report = optional(api, "reportAudible", String.class, float.class);
            recover = optional(api, "recoversSoundEngine");
            follow = optional(api, "followsDefaultDevice");
            channel = api.getMethod("register", String.class, int.class)
                .invoke(null, "voice", 60);
            level = channel.getClass()
                .getMethod("level");
            refresh();
        } catch (ClassNotFoundException absent) {
            // Standalone Forge client.
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            disable(failure);
        }
    }

    private static Method optional(Class<?> api, String name, Class<?>... parameters) {
        try {
            return api.getMethod(name, parameters);
        } catch (NoSuchMethodException olderApi) {
            return null;
        }
    }

    static void refresh() {
        if (channel == null) return;
        try {
            recoversEngine = recover != null && Boolean.TRUE.equals(recover.invoke(null));
            followsDefault = follow != null && Boolean.TRUE.equals(follow.invoke(null));
            float value = (Float) level.invoke(channel);
            gain = Float.isFinite(value) ? Math.max(0F, Math.min(1F, value)) : 0F;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            disable(failure);
        }
    }

    private static void disable(Throwable failure) {
        channel = null;
        report = null;
        recoversEngine = followsDefault = false;
        AkashicVoiceChat.LOG.warn("AkashicMixer API unavailable. Keeping last voice level", failure);
    }

    static boolean acceptsLevels() {
        return report != null;
    }

    static void report(float value) {
        try {
            report.invoke(null, "akashicvoicechat", value);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            report = null;
            AkashicVoiceChat.LOG.warn("Mixer music ducking unavailable", failure);
        }
    }

    static float gain() {
        return gain;
    }

    static boolean handles(String reason) {
        return "DEFAULT_CHANGED".equals(reason) ? followsDefault : recoversEngine;
    }
}
