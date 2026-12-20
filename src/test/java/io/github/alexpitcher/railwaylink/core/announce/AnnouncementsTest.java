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

    @Test void aReleaseSaysHowLateOnlyWhenTheDelayWasMeasured() {
        var unknown = ServiceEvent.of(Type.DEPARTURE_RELEASED, Status.CONFIRMED, "d", "depot:1", 1, 1, "a", null, "x");
        assertEquals("A delayed service calling at Central is now departing.", Announcements.text(unknown, "Central"));
        long min = 60_000;
        for (var c : new long[][] {{30_000, 0}, {min, 1}, {3 * min + 20_000, 3}, {7 * min, 7}}) {
            var e = ServiceEvent.late(Type.DEPARTURE_RELEASED, Status.CONFIRMED, "d", "depot:1", 1, 1, "a", null, "x", c[0]);
            String text = Announcements.text(e, "Central");
            if (c[1] == 0) assertTrue(text.endsWith("less than a minute late."), text);
            else assertTrue(text.endsWith("about " + c[1] + (c[1] == 1 ? " minute" : " minutes") + " late."), text);
        }
        var requested = ServiceEvent.late(Type.DEPARTURE_RELEASED, Status.REQUESTED, "d", "depot:1", 1, 1, "a", null, "x", 5 * min);
        assertNull(Announcements.text(requested, "Central"), "a delay on an unconfirmed event is still not announced");
    }

    @Test void anOwnedStationSignsItsAnnouncementAndAnUnownedOneDoesNot() {
        var e = ev(Type.DEPARTURE_CANCELLED, Status.CONFIRMED);
        String plain = Announcements.text(e, "Central");
        assertEquals(plain, Announcements.text(e, "Central", null));
        assertEquals(plain + " Blue Line Rail.", Announcements.text(e, "Central", "Blue Line Rail"));
        assertNull(Announcements.text(ev(Type.DEPARTURE_CANCELLED, Status.REQUESTED), "Central", "Blue Line Rail"), "an unconfirmed event is still not announced");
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
