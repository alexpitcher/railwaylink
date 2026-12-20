package io.github.alexpitcher.railwaylink.mtr;

import io.github.alexpitcher.railwaylink.core.cancel.HoldBook;
import java.util.Set;

/**
 * Whether something RailwayLink is doing makes a station's predictions incomplete. Held, cancelled and track-blocked departures are removed
 * from MTR's predictions rather than shown with an invented time, so the board says plainly that service is disrupted instead of looking normal.
 */
public final class Disruption {
    private Disruption() {}

    /** A short board notice, or null if nothing at this station is being held or cancelled. */
    public static String at(String dim, long stationId) {
        var sidings = Set.copyOf(MtrNetwork.sidingsCallingAt(dim, stationId));
        if (sidings.isEmpty()) return BorderAdvisories.noticeAt(dim, stationId);
        boolean held = false, cancelled = false;
        for (var e : Holds.book().snapshot().entrySet()) {
            var k = e.getKey();
            if (k.dimension().equals(dim) && sidings.contains(k.sidingId()) && e.getValue() != HoldBook.State.PENDING) held = true;
        }
        for (var k : Cancellations.book().allKeys()) if (k.dimension().equals(dim) && sidings.contains(k.sidingId())) cancelled = true;
        if (held) return "! Trains held";
        if (cancelled) return "! Cancellations";
        return BorderAdvisories.noticeAt(dim, stationId);   // BorderLink says a crossing at this station is closed or out of service
    }
}
