package dev.akashic.voicechat.server.groups;

/** Group names come from clients, are saved with the world and are drawn on the screens of other players. */
public final class GroupNames {

    public static final int MAX_LENGTH = 48;

    private GroupNames() {}

    /** Drops control characters and formatting codes, limits the length, and never returns an empty name. */
    public static String clean(String requested, String ownerName) {
        String fallback = ownerName + "'s group";
        if (requested == null) return fallback;
        StringBuilder name = new StringBuilder(Math.min(requested.length(), MAX_LENGTH));
        for (int i = 0; i < requested.length() && name.length() < MAX_LENGTH;) {
            int character = requested.codePointAt(i);
            i += Character.charCount(character);
            if (character == '\u00a7') {
                i++; // the code that follows the section sign
            } else if (!Character.isISOControl(character) && Character.getType(character) != Character.FORMAT
                && Character.getType(character) != Character.SURROGATE) {
                    if (name.length() + Character.charCount(character) > MAX_LENGTH) break;
                    name.appendCodePoint(character);
                }
        }
        String clean = name.toString()
            .strip();
        return clean.isEmpty() ? fallback : clean;
    }
}
