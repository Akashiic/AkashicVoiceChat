package dev.akashic.voicechat;

import java.util.Properties;

/** Issue #2: two builds from different sources never describe themselves the same way. */
public final class BuildIdentitySmoke {

    public static void main(String[] args) {
        String first = BuildIdentity.describe("1.0-dirty", source("a".repeat(40), "true"));
        String second = BuildIdentity.describe("1.0-dirty", source("b".repeat(40), "true"));
        check(!first.equals(second), "two changed trees look alike");
        check(first.contains("aaaaaaaaaaaa") && first.contains("uncommitted"), first);
        check(!BuildIdentity.describe("1.0", source("a".repeat(40), "false")).contains("uncommitted"), "clean tree");
        check("1.0, source unknown".equals(BuildIdentity.describe("1.0", new Properties())), "build without git");

        String built = BuildIdentity.describe();
        check(built.startsWith(Tags.VERSION) && !built.contains("unknown"), "this build does not know itself: " + built);
        System.out.println("BUILD_IDENTITY_OK " + built);
    }

    private static Properties source(String tree, String dirty) {
        Properties values = new Properties();
        values.setProperty("tree", tree);
        values.setProperty("dirty", dirty);
        values.setProperty("date", "2026-12-27T00:00:00Z");
        return values;
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
