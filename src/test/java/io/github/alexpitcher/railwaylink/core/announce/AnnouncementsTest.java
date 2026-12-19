package io.github.alexpitcher.railwaylink.core.announce;

import static org.junit.jupiter.api.Assertions.*;

import io.github.alexpitcher.railwaylink.core.event.ServiceEvent;
import io.github.alexpitcher.railwaylink.core.event.ServiceEvent.Status;
import io.github.alexpitcher.railwaylink.core.event.ServiceEvent.Type;
import org.junit.jupiter.api.Test;

class AnnouncementsTest {
    static ServiceEvent ev(Type t, Status s) { return ServiceEvent.of(t, s, "d", "depot:1", 1, 1, "a", null, "x"); }

    @Test void onlyConfirmedEventsAreAnnouncedAndNothingIsInvented() {
        for (Type t : new Type[] {Type.DEPARTURE_HELD, Type.DEPARTURE_RELEASED, Type.DEPARTURE_CANCELLED, Type.DEPARTURE_BLOCKED}) {
            assertNull(Announcements.text(ev(t, Status.REQUESTED), "Central"), t + " requested is not announced");
            String text = Announcements.text(ev(t, Status.CONFIRMED), "Central");
            assertNotNull(text, t.name());
            assertTrue(text.contains("Central"));
            assertFalse(text.matches(".*\\d.*"), "no invented times, lengths or platforms: " + text);
        }
        for (Type t : new Type[] {Type.DEPOT_CLEARED, Type.AGREEMENT_EXPIRED, Type.STATION_DWELL_CHANGED, Type.DEPARTURE_REINSTATED})
            assertNull(Announcements.text(ev(t, Status.CONFIRMED), "Central"), t + " is operational, not for passengers");
    }

    @Test void throttleSuppressesRepeatsWithinTheWindowOnly() {
        var t = new Announcements.Throttle(1000);
        assertTrue(t.allow("a", 0));
        assertFalse(t.allow("a", 500));
        assertTrue(t.allow("b", 500), "other keys independent");
        assertTrue(t.allow("a", 1000));
        t.clear();
        assertTrue(t.allow("a", 1001));
    }
}
