package io.github.alexpitcher.railwaylink.core.border;

import io.github.alexpitcher.railwaylink.core.announce.Lang;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A border advisory as BorderLink reports it (a crossing closed or out of service) placed at a position. Pure Java: BorderLink's own API is read by the
 * adapter; this is what the rest of RailwayLink sees, and what the announcements and boards are written from. Nothing here is estimated.
 */
public record BorderAdvisory(String id, Kind kind, String controlPointId, String dimension, int x, int z, String origin, String destination) {
    public enum Kind { CLOSED, MAINTENANCE }

    /** A short board line: "! Border closed". */
    public String boardNotice() { return kind == Kind.CLOSED ? "! Border closed" : "! Border works"; }

    public String announcement(Lang lang) { return kind == Kind.CLOSED ? lang.borderClosed(origin, destination) : lang.borderMaintenance(origin, destination); }

    public String reopenedAnnouncement(Lang lang) { return lang.borderReopened(origin, destination); }

    /** What changed between two readings of BorderLink's current advisories. */
    public record Changes(List<BorderAdvisory> started, List<BorderAdvisory> reopened) {}

    /**
     * Compares the advisories seen last time with those now. An advisory that replaced another on the same crossing (closed becoming maintenance) is a start only:
     * the crossing did not reopen, so no "reopened" is announced. A crossing with no advisory left is reopened.
     */
    public static Changes diff(Map<String, BorderAdvisory> before, List<BorderAdvisory> now) {
        Map<String, BorderAdvisory> current = new LinkedHashMap<>();
        for (BorderAdvisory a : now) current.put(a.id(), a);
        List<BorderAdvisory> started = new ArrayList<>(), reopened = new ArrayList<>();
        for (BorderAdvisory a : now) if (!before.containsKey(a.id())) started.add(a);
        for (BorderAdvisory a : before.values()) {
            if (current.containsKey(a.id())) continue;
            boolean stillAdvised = now.stream().anyMatch(n -> n.controlPointId().equals(a.controlPointId()));
            if (!stillAdvised) reopened.add(a);
        }
        return new Changes(started, reopened);
    }
}
