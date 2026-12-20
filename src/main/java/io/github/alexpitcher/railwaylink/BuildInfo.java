package io.github.alexpitcher.railwaylink;

import java.io.InputStream;
import java.util.Properties;

/** Which exact build this is: the version plus the commit it was built from (recorded at build time, so crash reports can be traced to source). */
public final class BuildInfo {
    private BuildInfo() {}

    public static String commit() { return load().getProperty("commit", "unknown"); }

    public static String describe() { Properties p = load(); return p.getProperty("version", "?") + " (commit " + p.getProperty("commit", "unknown") + ")"; }

    private static Properties load() {
        Properties p = new Properties();
        try (InputStream in = BuildInfo.class.getResourceAsStream("/railwaylink-build.properties")) { if (in != null) p.load(in); } catch (Exception ignored) { /* unknown stays unknown */ }
        return p;
    }
}
