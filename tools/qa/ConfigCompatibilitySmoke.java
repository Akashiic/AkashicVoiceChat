package dev.akashic.voicechat.config;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import cpw.mods.fml.relauncher.QualityTestEnvironment;

/** Settings that already work for a player must survive the update, and an edited file must not break the voice. */
public final class ConfigCompatibilitySmoke {
    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("config-compat-");
        try (QualityTestEnvironment environment = new QualityTestEnvironment(dir.toFile())) {
            playerSettingsAreReadAsTheyWere(dir.resolve("same.cfg"));
            chosenGainStaysInCharge(dir.resolve("gain.cfg"));
            brokenValuesFallBack(dir.resolve("broken.cfg"));
            settersKeepTheLimits();
            commentsSurviveSaving(dir.resolve("comments.cfg"));
            oldConfigIsImportedOnce(Files.createDirectory(dir.resolve("import")));
            oldKeysAreImported(dir.resolve("options.txt"));
        } finally {
            try (Stream<Path> files = Files.walk(dir)) {
                for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(file);
            }
        }
        System.out.println("CONFIG_COMPATIBILITY_OK");
    }

    private static void playerSettingsAreReadAsTheyWere(Path file) throws Exception {
        Files.writeString(file, """
            client {
                S:activationMode=voice
                S:captureBackend=javasound
                D:microphoneAmplification=3.0
                D:playbackVolume=2.0
                D:voiceActivationThresholdDb=-33.8
                S:selectedMicMixer=javasound:Headset (USB)
                B:firstRunComplete=true
            }
            voice {
                S:serverMode=direct
                I:voiceRadius=64
            }
            """);
        AkashicVoiceChatConfig.load(file.toFile());
        check("voice".equals(AkashicVoiceChatConfig.activationMode()), "activation mode");
        check("javasound".equals(AkashicVoiceChatConfig.captureBackend()), "capture backend");
        check(AkashicVoiceChatConfig.micAmplification() == 3.0, "microphone gain");
        check(AkashicVoiceChatConfig.playbackVolume() == 2.0, "volume");
        check(AkashicVoiceChatConfig.thresholdDb() == -33.8, "threshold");
        check(AkashicVoiceChatConfig.selectedMicMixer().contains("Headset (USB)"), "microphone");
        check(AkashicVoiceChatConfig.firstRunComplete(), "first run");
        check(AkashicVoiceChatConfig.voiceRadius() == 64, "radius");
    }

    private static void chosenGainStaysInCharge(Path file) throws Exception {
        check(!AkashicVoiceChatConfig.automaticGain(), "automatic gain took over a gain of 3.0");
        Files.writeString(file, """
            client {
                D:microphoneAmplification=1.0
                B:noiseSuppression=true
            }
            """);
        AkashicVoiceChatConfig.load(file.toFile());
        check(AkashicVoiceChatConfig.automaticGain(), "automatic gain is off without a chosen gain");
        check(AkashicVoiceChatConfig.noiseSuppression() && AkashicVoiceChatConfig.noiseReduction(), "noise settings");
        AkashicVoiceChatConfig.setNoiseReduction(false);
        AkashicVoiceChatConfig.setMicAmplification(2.0);
        AkashicVoiceChatConfig.save();
        AkashicVoiceChatConfig.load(file.toFile());
        check(!AkashicVoiceChatConfig.noiseReduction(), "noise reduction came back on");
        check(AkashicVoiceChatConfig.automaticGain(), "a saved choice was lost");
        AkashicVoiceChatConfig.setNoiseReduction(true);
    }

    private static void brokenValuesFallBack(Path file) throws Exception {
        Files.writeString(file, """
            client {
                S:activationMode= PTT\s
                S:opusBackend=rust
                D:microphoneAmplification=900.0
                D:playbackVolume=-4.0
                D:voiceActivationThresholdDb=NaN
            }
            voice {
                S:serverMode=Agent
            }
            """);
        AkashicVoiceChatConfig.load(file.toFile());
        check("ptt".equals(AkashicVoiceChatConfig.activationMode()), "case and spaces");
        check("auto".equals(AkashicVoiceChatConfig.opusBackend()), "unknown word");
        check(AkashicVoiceChatConfig.agentMode(), "Agent with a capital letter opened the direct server");
        check(AkashicVoiceChatConfig.micAmplification() == 3.0, "gain is not limited");
        check(AkashicVoiceChatConfig.playbackVolume() == 0.0, "volume is not limited");
        check(AkashicVoiceChatConfig.thresholdDb() == AkashicVoiceChatConfig.DEFAULT_THRESHOLD_DB, "NaN threshold");
    }

    private static void settersKeepTheLimits() {
        AkashicVoiceChatConfig.setMicAmplification(50.0);
        check(AkashicVoiceChatConfig.micAmplification() == 3.0, "gain setter");
        double before = AkashicVoiceChatConfig.playbackVolume();
        AkashicVoiceChatConfig.setPlaybackVolume(Double.NaN);
        check(!Double.isNaN(AkashicVoiceChatConfig.playbackVolume()), "volume became NaN, it was " + before);
    }

    private static void commentsSurviveSaving(Path file) throws Exception {
        AkashicVoiceChatConfig.load(file.toFile());
        List<String> created = comments(file);
        check(created.size() > 10, "the file has no comments");
        AkashicVoiceChatConfig.setPlaybackVolume(1.5);
        AkashicVoiceChatConfig.save();
        check(created.equals(comments(file)), "saving erased comments");
        AkashicVoiceChatConfig.load(file.toFile());
        check(AkashicVoiceChatConfig.playbackVolume() == 1.5, "volume was not saved");
    }

    private static void oldConfigIsImportedOnce(Path dir) throws Exception {
        Path old = dir.resolve(LegacySettings.LEGACY_CONFIG), current = dir.resolve("akashicvoicechat.cfg");
        Files.writeString(old, "client {\n    D:playbackVolume=0.5\n}\n");
        AkashicVoiceChatConfig.load(current.toFile());
        check(AkashicVoiceChatConfig.playbackVolume() == 0.5, "old settings were not imported");
        AkashicVoiceChatConfig.setPlaybackVolume(0.75);
        AkashicVoiceChatConfig.save();
        AkashicVoiceChatConfig.load(current.toFile());
        check(AkashicVoiceChatConfig.playbackVolume() == 0.75, "old settings replaced the current ones");
        check(Files.readString(old).contains("0.5"), "the old file was changed");
    }

    private static void oldKeysAreImported(Path options) throws Exception {
        LegacySettings.importKeys(options.toFile());
        check(Files.notExists(options), "options.txt was created");
        Files.writeString(options, "fov:0.5\nkey_key.akashicvoice.ptt:47\nkey_key.akashicvoice.mute:50\n"
            + "key_key.akashicvoicechat.mute:33");
        LegacySettings.importKeys(options.toFile());
        List<String> lines = Files.readAllLines(options);
        check(lines.contains("key_key.akashicvoicechat.ptt:47"), "push-to-talk key lost");
        check(lines.contains("key_key.akashicvoicechat.mute:33"), "line without a line break was damaged");
        check(!lines.contains("key_key.akashicvoicechat.mute:50"), "a current key was replaced");
        LegacySettings.importKeys(options.toFile());
        check(lines.equals(Files.readAllLines(options)), "keys were imported twice");
    }

    private static List<String> comments(Path file) throws Exception {
        return Files.readAllLines(file).stream().map(String::strip).filter(line -> line.startsWith("#")).toList();
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
