package dev.akashic.voicechat.client.playback;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.UUID;
import java.util.stream.Stream;

/** The volume and mute chosen for a player come back in the next session, whatever happened to the file. */
public final class SpeakerPreferencesSmoke {

    private static final UUID LOUD = new UUID(1, 1), RUDE = new UUID(2, 2), FRIEND = new UUID(3, 3);

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("speaker-preferences-");
        try {
            choicesSurvive(dir.resolve("config/players.txt"));
            changesAreWrittenSoonAndOnce(dir.resolve("soon.txt"));
            damageCostsOnlyItsLine(dir.resolve("damaged.txt"));
            anUnreadableFileIsLeftAlone(Files.createDirectory(dir.resolve("unreadable.txt")));
            theFileStaysSmall(dir.resolve("many.txt"));
        } finally {
            try (Stream<Path> files = Files.walk(dir)) {
                for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(file);
            }
        }
        System.out.println("SPEAKER_PREFERENCES_OK");
    }

    private static void choicesSurvive(Path file) throws Exception {
        SpeakerPreferences first = SpeakerPreferences.open(file);
        SpeakerControls session = new SpeakerControls(first);
        session.observe(FRIEND);
        check(session.update(LOUD, 40, false) && session.update(RUDE, 100, true), "change refused");
        first.flush();
        check(!Files.readString(file).contains(FRIEND.toString()), "kept someone who was only heard");

        SpeakerPreferences second = SpeakerPreferences.open(file);
        SpeakerControls next = new SpeakerControls(second);
        check(next.snapshot().speakers().isEmpty(), "lists players who are not here");
        check(next.observe(LOUD).percent() == 40 && next.state(LOUD).audible(), "volume lost");
        check(next.observe(RUDE).muted() && !next.state(RUDE).audible(), "mute lost");
        check(next.observe(FRIEND).percent() == 100 && next.state(FRIEND).audible(), "changed someone else");
        next.update(LOUD, 100, false);
        check(next.retireDefault(LOUD), "a reset entry is not reclaimed");
        second.flush();
        check(SpeakerPreferences.open(file).get(LOUD) == null, "a reset was not saved");
        check(SpeakerPreferences.open(file).get(RUDE).muted(), "a reset removed another entry");
        check(new SpeakerControls().observe(RUDE).audible(), "a plain session reads the file");
    }

    private static void changesAreWrittenSoonAndOnce(Path file) throws Exception {
        SpeakerPreferences preferences = SpeakerPreferences.open(file);
        for (int percent = 100; percent >= 30; percent--) preferences.put(LOUD, percent, false);
        long deadline = System.nanoTime() + 10_000_000_000L;
        while (!Files.exists(file)) {
            check(System.nanoTime() < deadline, "never written");
            Thread.sleep(20);
        }
        check(SpeakerPreferences.open(file).get(LOUD).percent() == 30, "an old value was written");
    }

    private static void damageCostsOnlyItsLine(Path file) throws Exception {
        Files.write(file, ("nonsense\n" + LOUD + "\n" + LOUD + " many\n\u0000\u0001\n" + RUDE + " 100 muted\r\n" + FRIEND
            + " 900\n").getBytes("ISO-8859-1"));
        SpeakerPreferences read = SpeakerPreferences.open(file);
        check(read.get(LOUD) == null && read.get(RUDE).muted() && read.get(FRIEND).percent() == 100, "good lines lost");
    }

    private static void anUnreadableFileIsLeftAlone(Path directory) {
        SpeakerPreferences preferences = SpeakerPreferences.open(directory);
        preferences.put(LOUD, 50, false);
        preferences.flush();
        check(Files.isDirectory(directory), "overwrote what it could not read");
        check(preferences.get(LOUD).percent() == 50, "the choice does not count in this session");
    }

    private static void theFileStaysSmall(Path file) {
        SpeakerPreferences preferences = SpeakerPreferences.open(file);
        for (int i = 0; i <= SpeakerPreferences.MAX_CHOICES; i++) preferences.put(new UUID(9, i), 50, false);
        check(preferences.get(new UUID(9, 0)) == null, "the oldest choice is still there");
        check(preferences.get(new UUID(9, SpeakerPreferences.MAX_CHOICES)) != null, "the newest choice is missing");
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
