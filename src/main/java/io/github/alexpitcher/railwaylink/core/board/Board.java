package io.github.alexpitcher.railwaylink.core.board;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** What a station board shows, from MTR's own arrival predictions. Pure Java. */
public final class Board {
    public static final int LINES = 6;
    public static final int MAX_TEXT = 24;

    /** One predicted call, as MTR reports it. {@code secondsAway} is relative to MTR's current time. */
    public record Arrival(String routeNumber, String routeName, String destination, String platform, long secondsAway, boolean realtime, boolean terminating,
                          long arrivalSeconds, long routeId, long platformId, long departureIndex) {
        /** For callers with no separate arrival time or service identity (arrival is taken as the departure time). */
        public Arrival(String routeNumber, String routeName, String destination, String platform, long secondsAway, boolean realtime, boolean terminating) {
            this(routeNumber, routeName, destination, platform, secondsAway, realtime, terminating, secondsAway, 0, 0, 0);
        }

        /** The same call: MTR gives one call a route, platform, departure index and arrival time that no other call shares. */
        public boolean sameCallAs(Arrival o) { return routeId == o.routeId && platformId == o.platformId && departureIndex == o.departureIndex && arrivalSeconds == o.arrivalSeconds; }
    }

    private Board() {}

    /** The next calls, soonest first, each as a short display line. Calls already past are dropped. */
    public static List<String> lines(List<Arrival> arrivals) { return lines(arrivals, null); }

    /** As {@link #lines(List)}, with a disruption notice (if any) as the first line, so predictions that omit held or blocked services are not mistaken for normal service. */
    public static List<String> lines(List<Arrival> arrivals, String notice) {
        List<Arrival> sorted = new ArrayList<>(arrivals.stream().filter(a -> a.secondsAway() > -20).toList());
        sorted.sort(Comparator.comparingLong(Arrival::secondsAway));
        List<String> out = new ArrayList<>();
        if (notice != null) out.add(clip(notice, MAX_TEXT));
        for (Arrival a : sorted) {
            if (out.size() >= LINES) break;
            String name = a.routeNumber() == null || a.routeNumber().isBlank() ? a.routeName() : a.routeNumber();
            String dest = a.terminating() ? "terminates" : a.destination();
            out.add(clip(name == null ? "" : name, 6) + " " + clip(dest == null ? "" : dest, 12) + (a.platform() == null || a.platform().isBlank() ? "" : " P" + clip(a.platform(), 3)) + " " + when(a));
        }
        return out;
    }

    static String when(Arrival a) {
        long s = a.secondsAway();
        String t = s < 30 ? "Due" : s < 90 ? "1 min" : (s + 30) / 60 + " min";
        return a.realtime() ? t : "~" + t;
    }

    static String clip(String s, int max) { return s.length() <= max ? s : s.substring(0, max); }

    /** Lines joined for transport (they contain no newline). */
    public static String encode(List<String> lines) { return String.join("\n", lines); }

    public static List<String> decode(String text) { return text == null || text.isEmpty() ? List.of() : List.of(text.split("\n")); }
}
