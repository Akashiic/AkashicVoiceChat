package dev.akashic.voicechat.config;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

import dev.akashic.voicechat.AkashicVoiceChat;

/**
 * Brings over what a player set up while the mod was named AkashicVoice. It only fills in what is missing, and leaves
 * the old files and lines as they are.
 */
public final class LegacySettings {

    static final String LEGACY_CONFIG = "akashicvoice.cfg";
    private static final String LEGACY_KEY = "key_key.akashicvoice.";
    private static final String KEY = "key_key.akashicvoicechat.";

    private LegacySettings() {}

    static void importConfig(File config) {
        Path target = config.toPath()
            .toAbsolutePath();
        Path legacy = target.resolveSibling(LEGACY_CONFIG);
        if (Files.exists(target) || !Files.isRegularFile(legacy)) return;
        try {
            Files.copy(legacy, target);
            AkashicVoiceChat.LOG.info("Imported the settings in {}", LEGACY_CONFIG);
        } catch (IOException failure) {
            AkashicVoiceChat.LOG.warn("Could not import the settings in " + LEGACY_CONFIG, failure);
        }
    }

    /** Has to run before the game loads the keys of the mods, which it does after they all started. */
    public static void importKeys(File options) {
        Path file = options.toPath();
        if (!Files.isRegularFile(file)) return;
        try {
            // The game writes options.txt in the encoding of the system, and Latin-1 can read any byte.
            Charset anyBytes = StandardCharsets.ISO_8859_1;
            String text = Files.readString(file, anyBytes);
            List<String> lines = text.lines()
                .toList();
            List<String> imported = new ArrayList<>();
            for (String line : lines) {
                if (!line.startsWith(LEGACY_KEY)) continue;
                String renamed = KEY + line.substring(LEGACY_KEY.length());
                String name = renamed.substring(0, renamed.indexOf(':') + 1);
                if (!name.isEmpty() && lines.stream()
                    .noneMatch(existing -> existing.startsWith(name))) imported.add(renamed);
            }
            if (imported.isEmpty()) return;
            String separator = text.endsWith("\n") ? "" : System.lineSeparator();
            Files.writeString(
                file,
                separator + String.join(System.lineSeparator(), imported) + System.lineSeparator(),
                anyBytes,
                StandardOpenOption.APPEND);
            AkashicVoiceChat.LOG.info("Imported {} voice keys", imported.size());
        } catch (IOException failure) {
            AkashicVoiceChat.LOG.warn("Could not import the voice keys", failure);
        }
    }
}
