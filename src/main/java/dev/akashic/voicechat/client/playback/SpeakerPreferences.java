package dev.akashic.voicechat.client.playback;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

import dev.akashic.voicechat.AkashicVoiceChat;

/**
 * The volume and the mute the player chose for others, kept in a text file next to the configuration. Only choices are
 * kept, never who was merely heard. Reading happens once, writing on a thread of its own, so neither the game nor the
 * audio waits for the disk.
 */
public final class SpeakerPreferences {

    public record Choice(int percent, boolean muted) {

        private static final Choice DEFAULT = new Choice(100, false);
    }

    static final int MAX_CHOICES = 4096;
    /** Dragging a slider makes a change per frame. They become one write. */
    private static final long WRITE_DELAY_MILLIS = 500L;
    private static final String HEADER = "# AkashicVoiceChat: the volume you chose for other players. player-uuid percent [muted]";

    private static volatile SpeakerPreferences shared;

    private final Path file;
    private final LinkedHashMap<UUID, Choice> choices = new LinkedHashMap<>();
    private final ReentrantLock writing = new ReentrantLock();
    private boolean writable = true;
    private boolean unsaved;
    private boolean writeScheduled;

    private SpeakerPreferences(Path file) {
        this.file = file;
    }

    /** Opens the file that every session of this game uses. */
    public static void share(Path file) {
        SpeakerPreferences opened = open(file);
        shared = opened;
        Runtime.getRuntime()
            .addShutdownHook(new Thread(opened::flush, "AkashicVoiceChat-SpeakerPreferences"));
    }

    /** Null before {@link #share}. */
    static SpeakerPreferences shared() {
        return shared;
    }

    static SpeakerPreferences open(Path file) {
        SpeakerPreferences opened = new SpeakerPreferences(file);
        opened.read();
        return opened;
    }

    /** What was chosen for this player, or null. */
    synchronized Choice get(UUID player) {
        return choices.get(player);
    }

    synchronized void put(UUID player, int percent, boolean muted) {
        Choice choice = new Choice(percent, muted);
        // Removing first makes this the newest one.
        Choice previous = choices.remove(player);
        if (!choice.equals(Choice.DEFAULT)) choices.put(player, choice);
        if (choice.equals(previous) || (previous == null && choice.equals(Choice.DEFAULT))) return;
        if (choices.size() > MAX_CHOICES) choices.pollFirstEntry();
        unsaved = true;
        if (writeScheduled || !writable) return;
        writeScheduled = true;
        Thread.ofVirtual()
            .name("AkashicVoiceChat-SpeakerPreferences")
            .start(this::writeSoon);
    }

    private void writeSoon() {
        try {
            Thread.sleep(WRITE_DELAY_MILLIS);
        } catch (InterruptedException stopped) {
            Thread.currentThread()
                .interrupt();
        }
        flush();
    }

    /** Writes now what is not on the disk yet. The choices stay readable meanwhile. */
    void flush() {
        writing.lock();
        try {
            String text = unsavedText();
            if (text != null) write(text);
        } catch (IOException | RuntimeException failure) {
            // Stays unsaved, so the next change tries again.
            synchronized (this) {
                unsaved = true;
            }
            AkashicVoiceChat.LOG.warn("Could not save the volume chosen for other players", failure);
        } finally {
            writing.unlock();
        }
    }

    private synchronized String unsavedText() {
        writeScheduled = false;
        if (!unsaved || !writable) return null;
        unsaved = false;
        StringBuilder text = new StringBuilder(HEADER).append('\n');
        choices.forEach(
            (player, choice) -> text.append(player)
                .append(' ')
                .append(choice.percent)
                .append(choice.muted ? " muted\n" : "\n"));
        return text.toString();
    }

    private void write(String text) throws IOException {
        if (file.getParent() != null) Files.createDirectories(file.getParent());
        Path fresh = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(fresh, text);
        try {
            Files.move(fresh, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException plainMove) {
            Files.move(fresh, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private synchronized void read() {
        String text;
        try {
            // Decoding by hand never fails, so one damaged byte costs one line and not the file.
            text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        } catch (NoSuchFileException first) {
            return;
        } catch (IOException | RuntimeException failure) {
            // Whatever is in there is worth more than what this session could write over it.
            writable = false;
            AkashicVoiceChat.LOG.warn("Could not read the volume chosen for other players", failure);
            return;
        }
        text.lines()
            .map(String::strip)
            .filter(line -> !line.isEmpty() && !line.startsWith("#"))
            .forEach(this::readLine);
    }

    private void readLine(String line) {
        String[] parts = line.split("\\s+");
        try {
            if (parts.length < 2 || choices.size() >= MAX_CHOICES) return;
            int percent = Math.clamp(Integer.parseInt(parts[1]), 0, 100);
            choices.put(UUID.fromString(parts[0]), new Choice(percent, parts.length > 2 && parts[2].equals("muted")));
        } catch (IllegalArgumentException damaged) {
            AkashicVoiceChat.LOG.warn("Skipped a damaged line in {}", file.getFileName());
        }
    }
}
