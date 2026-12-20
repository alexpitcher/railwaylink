package io.github.alexpitcher.railwaylink.client;

/** MTR keeps several languages in one name ("Central|中環"; routes add a "||" part such as "Line|線||Circular"). Screens show the first language, as MTR's own signs do. */
final class MtrNames {
    private MtrNames() {}

    static String first(String raw) {
        if (raw == null) return "";
        int cut = raw.indexOf("||");
        String t = cut >= 0 ? raw.substring(0, cut) : raw;
        int bar = t.indexOf('|');
        if (bar >= 0) t = t.substring(0, bar);
        return t.isBlank() ? raw : t.trim();
    }
}
