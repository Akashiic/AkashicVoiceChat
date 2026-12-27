package dev.akashic.voicechat;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/** Which source this jar was built from. See docs/VERSIONING_AND_PROVENANCE.md. */
public final class BuildIdentity {

    static final String RESOURCE = "/akashicvoicechat-build.properties";
    private static final int SHORT_HASH = 12;
    private static final Properties VALUES = load();

    private BuildIdentity() {}

    private static Properties load() {
        Properties values = new Properties();
        try (InputStream in = BuildIdentity.class.getResourceAsStream(RESOURCE)) {
            if (in != null) values.load(in);
        } catch (IOException | IllegalArgumentException unreadable) {
            // The version alone still says more than a failed start.
        }
        return values;
    }

    /** One line for logs and commands: the version, then the hash of the exact source and the date of its commit. */
    public static String describe() {
        return describe(Tags.VERSION, VALUES);
    }

    static String describe(String version, Properties values) {
        String tree = values.getProperty("tree", "");
        if (tree.isEmpty()) return version + ", source unknown";
        return version + ", source "
            + tree.substring(0, Math.min(SHORT_HASH, tree.length()))
            + ("true".equals(values.getProperty("dirty")) ? " with uncommitted changes" : "")
            + ", commit of "
            + values.getProperty("date", "unknown date");
    }
}
