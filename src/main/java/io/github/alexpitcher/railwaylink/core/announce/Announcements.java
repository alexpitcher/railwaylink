package io.github.alexpitcher.railwaylink.core.announce;

import io.github.alexpitcher.railwaylink.core.event.ServiceEvent;
import java.util.HashMap;
import java.util.Map;

/**
 * Station public-address wording, only from service events MTR has confirmed. Nothing here invents a delay length, a platform or a time:
 * it says that a service is held, cancelled, released or unable to leave, and that is all the data supports.
 */
public final class Announcements {
    private Announcements() {}

    /** The announcement for this event at this station, or null if the event is not one passengers should be told about (or not confirmed). */
    public static String text(ServiceEvent e, String station) { return text(e, station, null); }

    /** As above, signed by the company that owns the station when there is one ("Blue Line Rail"): the owner is a recorded fact, never guessed. */
    public static String text(ServiceEvent e, String station, String stationOperator) { return text(e, station, stationOperator, Lang.EN); }

    /** As above, in the language the station's owner has chosen for its announcements. */
    public static String text(ServiceEvent e, String station, String stationOperator, Lang lang) {
        String t = plain(e, station, lang);
        return t == null || stationOperator == null || stationOperator.isBlank() ? t : t + " " + stationOperator + ".";
    }

    private static String plain(ServiceEvent e, String station, Lang lang) {
        if (e.status() != ServiceEvent.Status.CONFIRMED) return null;
        return switch (e.type()) {
            case DEPARTURE_HELD -> lang.held(station);
            case DEPARTURE_RELEASED -> lang.released(station, lateBy(e, lang));
            case DEPARTURE_CANCELLED -> lang.cancelled(station);
            case DEPARTURE_BLOCKED -> lang.blocked(station);
            default -> null;
        };
    }

    static String lateBy(ServiceEvent e) { return lateBy(e, Lang.EN); }

    /** ", about 3 minutes late" from the measured delay; nothing at all when the delay is not known (no length is ever guessed). */
    static String lateBy(ServiceEvent e, Lang lang) {
        long ms = e.delayMillis();
        if (ms < 0) return "";
        if (ms < 60_000) return lang.underAMinute();
        return lang.minutesLate(Math.round(ms / 60_000.0));
    }

    /** Stops the same announcement being repeated at one station when several departures change at once. */
    public static final class Throttle {
        private final long windowMillis;
        private final Map<String, Long> last = new HashMap<>();

        public Throttle(long windowMillis) { this.windowMillis = windowMillis; }

        public synchronized boolean allow(String key, long now) {
            Long prev = last.get(key);
            if (prev != null && now - prev < windowMillis) return false;
            last.put(key, now);
            return true;
        }

        public synchronized void clear() { last.clear(); }
    }
}
