package dev.akashic.voicechat.config;

import java.io.File;
import java.util.Arrays;
import java.util.Locale;

import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.common.config.Property;

import dev.akashic.voicechat.AkashicVoiceChat;
import dev.akashic.voicechat.client.acoustics.AcousticEngine;
import dev.akashic.voicechat.client.acoustics.AcousticIntensity;

public final class AkashicVoiceChatConfig {

    public static final int DEFAULT_VOICE_PORT = 24454;
    public static final String DEFAULT_SERVER_MODE = "direct";
    public static final String DEFAULT_AGENT_BACKEND_ID = "legacy";
    public static final String DEFAULT_AGENT_GATEWAY_HOST = "127.0.0.1";
    public static final int DEFAULT_AGENT_GATEWAY_PORT = 24456;
    public static final String DEFAULT_AGENT_PSK_BASE64 = "";
    public static final int DEFAULT_VOICE_RADIUS = 48;
    public static final int DEFAULT_OPUS_BITRATE = 48_000;
    public static final String DEFAULT_OPUS_BACKEND = "auto";
    public static final String DEFAULT_CAPTURE_BACKEND = "auto";
    public static final String DEFAULT_ACTIVATION_MODE = "ptt";
    public static final double DEFAULT_THRESHOLD_DB = -50.0;
    public static final boolean DEFAULT_DEBUG_SELF_ECHO = false;
    public static final boolean DEFAULT_LOSS_RECOVERY = true;
    public static final double DEFAULT_PLAYBACK_VOLUME = 1.0; // shown as 100% - applied to voice sources only
    public static final double DEFAULT_MIC_AMPLIFICATION = 1.0;
    public static final int DEFAULT_VOICE_TAIL_MS = 400;
    public static final int DEFAULT_VOICE_PRE_ROLL_MS = 40;
    public static final int DEFAULT_PTT_TAIL_MS = 100;
    public static final boolean DEFAULT_NOISE_SUPPRESSION = false;
    public static final boolean DEFAULT_NOISE_REDUCTION = true;
    public static final boolean DEFAULT_AUTOMATIC_GAIN = true;
    public static final String DEFAULT_AUDIO_3D_MODE = "normal";
    public static final double DEFAULT_REFERENCE_DISTANCE = 4.0;
    public static final String DEFAULT_DISTANCE_CURVE = "natural";
    public static final String DEFAULT_SELECTED_MIC_MIXER = "";
    public static final String DEFAULT_SELECTED_SPEAKER_MIXER = "";
    public static final boolean DEFAULT_FIRST_RUN_COMPLETE = false;
    public static final boolean DEFAULT_SHOW_SPEAKER_INDICATORS = true;
    public static final boolean DEFAULT_ENVIRONMENTAL_ACOUSTICS = true;
    public static final String DEFAULT_ACOUSTIC_INTENSITY = AcousticIntensity.NATURAL.key();
    public static final boolean DEFAULT_VOICE_OCCLUSION = true;

    private static final double MIN_THRESHOLD_DB = -80.0;
    private static final double MAX_GAIN = 3.0;

    private static Configuration cfg;

    private static volatile int voicePort = DEFAULT_VOICE_PORT;
    private static volatile String serverMode = DEFAULT_SERVER_MODE;
    private static volatile String agentBackendId = DEFAULT_AGENT_BACKEND_ID;
    private static volatile String agentGatewayHost = DEFAULT_AGENT_GATEWAY_HOST;
    private static volatile int agentGatewayPort = DEFAULT_AGENT_GATEWAY_PORT;
    private static volatile String agentPskBase64 = DEFAULT_AGENT_PSK_BASE64;
    private static volatile int voiceRadius = DEFAULT_VOICE_RADIUS;
    private static volatile int opusBitrate = DEFAULT_OPUS_BITRATE;
    private static volatile String opusBackend = DEFAULT_OPUS_BACKEND;
    private static volatile String captureBackend = DEFAULT_CAPTURE_BACKEND;
    private static volatile String activationMode = DEFAULT_ACTIVATION_MODE;
    private static volatile double thresholdDb = DEFAULT_THRESHOLD_DB;
    private static volatile boolean debugSelfEcho = DEFAULT_DEBUG_SELF_ECHO;
    private static volatile boolean lossRecovery = DEFAULT_LOSS_RECOVERY;
    private static volatile double playbackVolume = DEFAULT_PLAYBACK_VOLUME;
    private static volatile double micAmplification = DEFAULT_MIC_AMPLIFICATION;
    private static volatile int voiceTailMillis = DEFAULT_VOICE_TAIL_MS;
    private static volatile int voicePreRollMillis = DEFAULT_VOICE_PRE_ROLL_MS;
    private static volatile int pttTailMillis = DEFAULT_PTT_TAIL_MS;
    private static volatile boolean noiseSuppression = DEFAULT_NOISE_SUPPRESSION;
    private static volatile boolean noiseReduction = DEFAULT_NOISE_REDUCTION;
    private static volatile boolean automaticGain = DEFAULT_AUTOMATIC_GAIN;
    private static volatile boolean geloIcons;
    private static volatile String audio3dMode = DEFAULT_AUDIO_3D_MODE;
    private static volatile double referenceDistance = DEFAULT_REFERENCE_DISTANCE;
    private static volatile String distanceCurve = DEFAULT_DISTANCE_CURVE;
    private static volatile String selectedMicMixer = DEFAULT_SELECTED_MIC_MIXER;
    private static volatile String selectedSpeakerMixer = DEFAULT_SELECTED_SPEAKER_MIXER;
    private static volatile boolean firstRunComplete = DEFAULT_FIRST_RUN_COMPLETE;
    private static volatile boolean showSpeakerIndicators = DEFAULT_SHOW_SPEAKER_INDICATORS;
    private static volatile boolean environmentalAcoustics = DEFAULT_ENVIRONMENTAL_ACOUSTICS;
    private static volatile AcousticEngine.Settings acousticSettings = new AcousticEngine.Settings(
        AcousticIntensity.NATURAL,
        DEFAULT_VOICE_OCCLUSION);

    private AkashicVoiceChatConfig() {}

    public static synchronized void load(File configFile) {
        LegacySettings.importConfig(configFile);
        cfg = new Configuration(configFile);
        cfg.load();

        voicePort = cfg.getInt(
            "voicePort",
            "voice",
            DEFAULT_VOICE_PORT,
            1024,
            65535,
            "UDP port used only when serverMode=direct.");
        serverMode = choice(
            "voice",
            "serverMode",
            DEFAULT_SERVER_MODE,
            "Server transport: direct opens local voice UDP; agent routes voice only through the Gateway.",
            "direct",
            "agent");
        agentBackendId = cfg.getString(
            "backendId",
            "agent",
            DEFAULT_AGENT_BACKEND_ID,
            "Logical backend ID configured in the Gateway (for example forbidden-1).");
        agentGatewayHost = cfg.getString(
            "gatewayHost",
            "agent",
            DEFAULT_AGENT_GATEWAY_HOST,
            "Gateway Agent TCP host. Prefer loopback/private networking; no public inbound port is required here.");
        agentGatewayPort = cfg.getInt(
            "gatewayPort",
            "agent",
            DEFAULT_AGENT_GATEWAY_PORT,
            1,
            65535,
            "Gateway Agent TCP port (the Gateway's agent-port).");
        agentPskBase64 = cfg.getString(
            "pskBase64",
            "agent",
            DEFAULT_AGENT_PSK_BASE64,
            "32 random PSK bytes encoded as Base64. Must match agent-psk.<backend>.base64 on Velocity.");
        voiceRadius = cfg.getInt(
            "voiceRadius",
            "voice",
            DEFAULT_VOICE_RADIUS,
            1,
            512,
            "Maximum distance in blocks at which players can hear each other.");
        opusBitrate = cfg.getInt(
            "opusBitrate",
            "voice",
            DEFAULT_OPUS_BITRATE,
            6_000,
            128_000,
            "Opus encoder bitrate in bits per second.");
        opusBackend = choice(
            "client",
            "opusBackend",
            DEFAULT_OPUS_BACKEND,
            "Opus implementation: auto (native when available, Java fallback) | native (required) | java.",
            "auto",
            "native",
            "java");
        captureBackend = choice(
            "client",
            "captureBackend",
            DEFAULT_CAPTURE_BACKEND,
            "Microphone capture: auto (JavaSound devices and the OpenAL default) | javasound | openal.",
            "auto",
            "javasound",
            "openal");
        debugSelfEcho = cfg.getBoolean(
            "debugSelfEcho",
            "voice",
            DEFAULT_DEBUG_SELF_ECHO,
            "If true, the server echoes mic frames back to the sender. Solo-testing only — turn off in production.");
        lossRecovery = cfg.getBoolean(
            "lossRecovery",
            "voice",
            DEFAULT_LOSS_RECOVERY,
            "Repeat voice frames while a connection is losing packets, so that lost ones are not heard. Uses more bandwidth only on that connection. Works when client and server both allow it.");

        activationMode = choice(
            "client",
            "activationMode",
            DEFAULT_ACTIVATION_MODE,
            "Microphone gating mode: ptt | voice | always.",
            "ptt",
            "voice",
            "always");
        thresholdDb = number(
            "client",
            "voiceActivationThresholdDb",
            DEFAULT_THRESHOLD_DB,
            "Voice activation threshold in dBFS. Frames louder than this trigger transmission in 'voice' mode. -50 is typical for normal speech.",
            MIN_THRESHOLD_DB,
            0.0);
        playbackVolume = number(
            "client",
            "playbackVolume",
            DEFAULT_PLAYBACK_VOLUME,
            "Voice-only gain (1.0 = 100%, maximum 3.0). Preserves the game master volume; legacy drivers may clip boosted peaks.",
            0.0,
            MAX_GAIN);
        micAmplification = number(
            "client",
            "microphoneAmplification",
            DEFAULT_MIC_AMPLIFICATION,
            "Pre-encode gain applied to your mic PCM. 1.0 = unchanged, 2.0 = +6 dB.",
            0.0,
            MAX_GAIN);
        voiceTailMillis = cfg.getInt(
            "voiceActivationTailMs",
            "client",
            DEFAULT_VOICE_TAIL_MS,
            0,
            2000,
            "Voice activation: how long the microphone stays open after the voice drops below the threshold, so word endings and short pauses are not cut.");
        voicePreRollMillis = cfg.getInt(
            "voiceActivationPreRollMs",
            "client",
            DEFAULT_VOICE_PRE_ROLL_MS,
            0,
            200,
            "Voice activation: audio from just before the threshold was crossed that is sent too, so word beginnings are not cut. Adds that much delay.");
        pttTailMillis = cfg.getInt(
            "pttReleaseTailMs",
            "client",
            DEFAULT_PTT_TAIL_MS,
            0,
            1000,
            "Push to talk: how long the microphone stays open after the key is released. Mute always closes it at once.");
        noiseSuppression = cfg.getBoolean(
            "noiseSuppression",
            "client",
            DEFAULT_NOISE_SUPPRESSION,
            "Legacy key retained. Enables only a one-pole high-pass filter for DC/low-frequency rumble; not noise gating or RNNoise. See noiseReduction.");
        noiseReduction = cfg.getBoolean(
            "noiseReduction",
            "client",
            DEFAULT_NOISE_REDUCTION,
            "Remove fans, keyboards and hiss from your microphone with the RNNoise network. Adds 20 ms of delay. A clean microphone keeps its own sound.");
        automaticGain = cfg.getBoolean(
            "automaticGain",
            "client",
            // Whoever chose a gain of their own keeps it until they ask for the automatic one.
            micAmplification == DEFAULT_MIC_AMPLIFICATION,
            "Bring your voice to the same loudness as everyone else's. While it is on, microphoneAmplification only counts for voice activation.");
        geloIcons = "gelo".equals(
            choice(
                "client",
                "iconTheme",
                "brisa",
                "Jade menu and HUD icons: brisa (outline) or gelo (solid).",
                "brisa",
                "gelo"));
        audio3dMode = choice(
            "client",
            "audio3dMode",
            DEFAULT_AUDIO_3D_MODE,
            "How incoming voices are rendered: normal (3D positional) | off (centered, flat).",
            "normal",
            "off");
        referenceDistance = number(
            "client",
            "referenceDistance",
            DEFAULT_REFERENCE_DISTANCE,
            "Distance in blocks within which a voice plays at full volume before attenuation begins.",
            1.0,
            64.0);
        distanceCurve = choice(
            "client",
            "distanceCurve",
            DEFAULT_DISTANCE_CURVE,
            "How voices get quieter beyond referenceDistance: natural (6 dB per doubling) | clear (4 dB per doubling, distant speech stays louder).",
            "natural",
            "clear");

        selectedMicMixer = cfg.getString(
            "selectedMicMixer",
            "client",
            DEFAULT_SELECTED_MIC_MIXER,
            "Capture device ID. Empty = automatic: the system default, then any other working microphone. A selected device that is not connected also falls back to automatic until it returns. Keep it empty in modpacks.");
        if (!selectedMicMixer.isEmpty() && !selectedMicMixer.startsWith("javasound:")
            && !selectedMicMixer.startsWith("openal:")) {
            selectedMicMixer = "javasound:" + selectedMicMixer;
        }
        selectedSpeakerMixer = cfg.getString(
            "selectedSpeakerMixer",
            "client",
            DEFAULT_SELECTED_SPEAKER_MIXER,
            "Legacy compatibility key. Voice output follows the current system-default OpenAL device and recovers when that default changes.");

        firstRunComplete = cfg.getBoolean(
            "firstRunComplete",
            "client",
            DEFAULT_FIRST_RUN_COMPLETE,
            "Set automatically once the user finishes the first-run setup wizard. Reset to false to re-show the wizard.");
        showSpeakerIndicators = cfg.getBoolean(
            "showSpeakerIndicators",
            "client",
            DEFAULT_SHOW_SPEAKER_INDICATORS,
            "Show a microphone icon beside speaking players' nametags.");
        environmentalAcoustics = cfg.getBoolean(
            "environmentalAcoustics",
            "client",
            DEFAULT_ENVIRONMENTAL_ACOUSTICS,
            "Let the surroundings shape nearby voices: reverb in large closed spaces, muffling under water and behind walls. Needs OpenAL EFX.");
        acousticSettings = new AcousticEngine.Settings(
            AcousticIntensity.parse(
                cfg.getString(
                    "acousticIntensity",
                    "client",
                    DEFAULT_ACOUSTIC_INTENSITY,
                    "How strong the reverb of large closed spaces is: subtle, natural or cinematic. Small rooms and open air always stay dry.")),
            cfg.getBoolean(
                "voiceOcclusion",
                "client",
                DEFAULT_VOICE_OCCLUSION,
                "Soften voices that come through walls. They always stay understandable."));

        if (cfg.hasChanged()) {
            cfg.save();
        }
    }

    /** Forge only documents the limits of a number in the file. An edited file can still hold anything. */
    private static double number(String category, String key, double fallback, String comment, double min, double max) {
        double value = cfg.get(category, key, fallback, comment, min, max)
            .getDouble();
        return clamp(value, fallback, min, max);
    }

    private static double clamp(double value, double fallback, double min, double max) {
        return Double.isNaN(value) ? fallback : Math.clamp(value, min, max);
    }

    /** Accepts any case and spaces around the word, and says so when it does not know the word. */
    private static String choice(String category, String key, String fallback, String comment, String... allowed) {
        String text = cfg.getString(key, category, fallback, comment, allowed);
        String value = text.trim()
            .toLowerCase(Locale.ROOT);
        if (Arrays.asList(allowed)
            .contains(value)) return value;
        AkashicVoiceChat.LOG.warn("Unknown value \"{}\" for {}.{}; using \"{}\"", text, category, key, fallback);
        return fallback;
    }

    /** The entry that load() created. Asking for it with a default instead would erase its comment from the file. */
    private static Property stored(String category, String key) {
        return cfg.getCategory(category)
            .get(key);
    }

    public static synchronized void save() {
        if (cfg == null) return;
        stored("voice", "voicePort").set(voicePort);
        stored("voice", "serverMode").set(serverMode);
        stored("agent", "backendId").set(agentBackendId);
        stored("agent", "gatewayHost").set(agentGatewayHost);
        stored("agent", "gatewayPort").set(agentGatewayPort);
        stored("agent", "pskBase64").set(agentPskBase64);
        stored("voice", "voiceRadius").set(voiceRadius);
        stored("voice", "opusBitrate").set(opusBitrate);
        stored("client", "opusBackend").set(opusBackend);
        stored("client", "captureBackend").set(captureBackend);
        stored("voice", "debugSelfEcho").set(debugSelfEcho);

        stored("client", "activationMode").set(activationMode);
        stored("client", "voiceActivationThresholdDb").set(thresholdDb);
        stored("client", "playbackVolume").set(playbackVolume);
        stored("client", "microphoneAmplification").set(micAmplification);
        stored("client", "noiseSuppression").set(noiseSuppression);
        stored("client", "noiseReduction").set(noiseReduction);
        stored("client", "automaticGain").set(automaticGain);
        stored("client", "iconTheme").set(geloIcons ? "gelo" : "brisa");
        stored("client", "audio3dMode").set(audio3dMode);
        stored("client", "referenceDistance").set(referenceDistance);
        stored("client", "distanceCurve").set(distanceCurve);
        stored("client", "selectedMicMixer").set(selectedMicMixer);
        stored("client", "selectedSpeakerMixer").set(selectedSpeakerMixer);
        stored("client", "firstRunComplete").set(firstRunComplete);
        stored("client", "showSpeakerIndicators").set(showSpeakerIndicators);
        stored("client", "environmentalAcoustics").set(environmentalAcoustics);
        stored("client", "acousticIntensity").set(
            acousticSettings.intensity()
                .key());
        stored("client", "voiceOcclusion").set(acousticSettings.occlusion());
        cfg.save();
    }

    public static int voicePort() {
        return voicePort;
    }

    public static boolean agentMode() {
        return "agent".equals(serverMode);
    }

    public static String serverMode() {
        return serverMode;
    }

    public static String agentBackendId() {
        return agentBackendId;
    }

    public static String agentGatewayHost() {
        return agentGatewayHost;
    }

    public static int agentGatewayPort() {
        return agentGatewayPort;
    }

    public static String agentPskBase64() {
        return agentPskBase64;
    }

    public static int voiceRadius() {
        return voiceRadius;
    }

    public static int opusBitrate() {
        return opusBitrate;
    }

    public static synchronized void setOpusBitrate(int bitrate) {
        opusBitrate = VoiceQualityPreset.requireValidBitrate(bitrate);
    }

    public static void setVoiceQuality(VoiceQualityPreset preset) {
        if (preset == null) throw new IllegalArgumentException("Missing quality preset");
        setOpusBitrate(preset.bitrate());
    }

    public static VoiceQualityPreset voiceQuality() {
        return VoiceQualityPreset.fromBitrate(opusBitrate);
    }

    public static String opusBackend() {
        return opusBackend;
    }

    public static void setOpusBackend(String backend) {
        if (backend == null) return;
        if (!"auto".equals(backend) && !"native".equals(backend) && !"java".equals(backend)) return;
        opusBackend = backend;
    }

    public static String captureBackend() {
        return captureBackend;
    }

    public static void setCaptureBackend(String backend) {
        if (backend == null) return;
        if (!"auto".equals(backend) && !"javasound".equals(backend) && !"openal".equals(backend)) return;
        captureBackend = backend;
    }

    public static String activationMode() {
        return activationMode;
    }

    public static void setActivationMode(String mode) {
        activationMode = mode;
    }

    public static double thresholdDb() {
        return thresholdDb;
    }

    public static void setThresholdDb(double db) {
        thresholdDb = clamp(db, DEFAULT_THRESHOLD_DB, MIN_THRESHOLD_DB, 0.0);
    }

    public static boolean debugSelfEcho() {
        return debugSelfEcho;
    }

    public static boolean lossRecovery() {
        return lossRecovery;
    }

    public static double playbackVolume() {
        return playbackVolume;
    }

    public static void setPlaybackVolume(double v) {
        playbackVolume = clamp(v, DEFAULT_PLAYBACK_VOLUME, 0.0, MAX_GAIN);
    }

    public static double micAmplification() {
        return micAmplification;
    }

    public static void setMicAmplification(double v) {
        micAmplification = clamp(v, DEFAULT_MIC_AMPLIFICATION, 0.0, MAX_GAIN);
    }

    public static int voiceTailMillis() {
        return voiceTailMillis;
    }

    public static int voicePreRollMillis() {
        return voicePreRollMillis;
    }

    public static int pttTailMillis() {
        return pttTailMillis;
    }

    public static void setPttTailMillis(int millis) {
        pttTailMillis = Math.max(0, Math.min(1000, millis));
    }

    public static boolean noiseSuppression() {
        return noiseSuppression;
    }

    public static void setNoiseSuppression(boolean v) {
        noiseSuppression = v;
    }

    public static boolean noiseReduction() {
        return noiseReduction;
    }

    public static void setNoiseReduction(boolean value) {
        noiseReduction = value;
    }

    public static boolean automaticGain() {
        return automaticGain;
    }

    public static void setAutomaticGain(boolean value) {
        automaticGain = value;
    }

    public static boolean useGeloIcons() {
        return geloIcons;
    }

    public static void setGeloIcons(boolean value) {
        geloIcons = value;
    }

    public static String audio3dMode() {
        return audio3dMode;
    }

    public static void setAudio3dMode(String s) {
        audio3dMode = s;
    }

    public static double referenceDistance() {
        return referenceDistance;
    }

    public static String distanceCurve() {
        return distanceCurve;
    }

    public static String selectedMicMixer() {
        return selectedMicMixer;
    }

    public static String selectedMicDevice() {
        return selectedMicMixer;
    }

    public static void setSelectedMicMixer(String name) {
        selectedMicMixer = name == null ? "" : name;
    }

    public static void setSelectedMicDevice(String id) {
        selectedMicMixer = id == null ? "" : id;
    }

    public static String selectedSpeakerMixer() {
        return selectedSpeakerMixer;
    }

    public static void setSelectedSpeakerMixer(String name) {
        selectedSpeakerMixer = name == null ? "" : name;
    }

    public static boolean firstRunComplete() {
        return firstRunComplete;
    }

    public static void setFirstRunComplete(boolean v) {
        firstRunComplete = v;
    }

    public static boolean showSpeakerIndicators() {
        return showSpeakerIndicators;
    }

    public static void setShowSpeakerIndicators(boolean v) {
        showSpeakerIndicators = v;
    }

    public static boolean environmentalAcoustics() {
        return environmentalAcoustics;
    }

    public static void setEnvironmentalAcoustics(boolean value) {
        environmentalAcoustics = value;
    }

    public static AcousticEngine.Settings acousticSettings() {
        return acousticSettings;
    }

    public static void setAcousticIntensity(AcousticIntensity value) {
        acousticSettings = new AcousticEngine.Settings(value, acousticSettings.occlusion());
    }

    public static double thresholdRms() {
        return Math.pow(10.0, thresholdDb / 20.0);
    }

    public static double rmsToDb(double rms) {
        if (rms <= 0.0) return -120.0;
        return 20.0 * Math.log10(rms);
    }
}
