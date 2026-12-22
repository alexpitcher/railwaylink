package io.github.alexpitcher.railwaylink;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * Which source a running jar was built from (#136). The semantic mod version only changes on a release; this adds the immutable commit so a crash report
 * or log can be traced to exact source. Written into the jar by the build as {@code railwaylink-build.properties}; a dev run has none and says so.
 * Pure, no Minecraft classes.
 */
public record BuildInfo(String version, String commit, boolean dirty, String run) {
    static final String RESOURCE = "railwaylink-build.properties";
    private static BuildInfo current;

    public static BuildInfo parse(Properties p) {
        String commit = p.getProperty("commit", "").trim();
        return new BuildInfo(p.getProperty("version", "unknown").trim(), commit.isEmpty() ? "unknown" : commit,
                Boolean.parseBoolean(p.getProperty("dirty", "false").trim()), p.getProperty("run", "local").trim());
    }

    public static BuildInfo unknown() { return new BuildInfo("unknown", "unknown", false, "none"); }

    public static synchronized BuildInfo current() {
        if (current == null) {
            try (InputStream in = BuildInfo.class.getClassLoader().getResourceAsStream(RESOURCE)) {
                if (in == null) current = unknown();
                else { var p = new Properties(); p.load(in); current = parse(p); }
            } catch (IOException e) { current = unknown(); }
        }
        return current;
    }

    /** The first 12 characters of the commit, or the whole text when it is shorter or not a commit. */
    public String shortCommit() { return commit.length() > 12 ? commit.substring(0, 12) : commit; }

    /** One line for the startup log and the crash report. The full commit is included so it can be pasted into {@code git show}. */
    public String describe() {
        return "RailwayLink " + version + " commit " + commit + (dirty ? " (built from a working tree with uncommitted changes)" : "") + ", CI run " + run;
    }
}
