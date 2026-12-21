package io.github.alexpitcher.railwaylink.core.notice;

import static org.junit.jupiter.api.Assertions.*;

import io.github.alexpitcher.railwaylink.core.event.ServiceEvent;
import io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry;
import io.github.alexpitcher.railwaylink.core.operator.Role;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class NoticesTest {
    final OperatorRegistry reg = new OperatorRegistry();
    final UUID staff = UUID.randomUUID(), passenger = UUID.randomUUID(), otherStaff = UUID.randomUUID();

    NoticesTest() {
        reg.create("c", "gb", "Great Western", 0);
        reg.create("c", "fr", "SNCF", 0);
        reg.setMember("c", "gb", staff, Role.DISPATCHER, 0);
        reg.setMember("c", "fr", otherStaff, Role.DISPATCHER, 0);
    }

    static ServiceEvent ev(ServiceEvent.Type t, ServiceEvent.Status s) { return ServiceEvent.of(t, s, "d", "depot:1", 5, 3, "gb", null, "no track access over fr"); }

    @Test void unconfirmedRequestsAreNeverAnnounced() {
        var e = ev(ServiceEvent.Type.DEPARTURE_CANCELLED, ServiceEvent.Status.REQUESTED);
        assertTrue(Notices.recipients(reg, e, "Alpha", List.of(staff, passenger), true).isEmpty());
    }

    @Test void staffGetOperationalWordingAndPassengersPlainWordingOnlyWhenPublic() {
        var e = ev(ServiceEvent.Type.DEPARTURE_BLOCKED, ServiceEvent.Status.CONFIRMED);
        var off = Notices.recipients(reg, e, "Alpha", List.of(staff, passenger, otherStaff), false);
        assertEquals(1, off.size());
        assertEquals("[Great Western] Alpha departure #3 did not run: no track access over fr", off.get(staff));
        var on = Notices.recipients(reg, e, "Alpha", List.of(staff, passenger, otherStaff), true);
        assertEquals(3, on.size());
        assertEquals("A Alpha service has been cancelled", on.get(passenger));
        assertEquals("A Alpha service has been cancelled", on.get(otherStaff), "another operator's staff are passengers here");
    }

    @Test void passengerNoticesReachOnlyTheStationAudience() {
        var e = ev(ServiceEvent.Type.DEPARTURE_BLOCKED, ServiceEvent.Status.CONFIRMED);
        var far = UUID.randomUUID();
        var everyone = List.of(staff, passenger, otherStaff, far);
        // Only the passenger is near a board for a station the service calls at.
        var items = Notices.recipientItems(reg, e, "Alpha", everyone, List.of(passenger), true);
        assertEquals("A Alpha service has been cancelled", items.get(passenger).text());
        assertFalse(items.containsKey(far), "a player elsewhere in the dimension hears nothing");
        assertFalse(items.containsKey(otherStaff), "another operator's staff outside the audience hear nothing");
        assertEquals("[Great Western] Alpha departure #3 did not run: no track access over fr", items.get(staff).text(),
                "staff still get operational notices wherever they are");
    }

    @Test void onlyServiceEventsProduceNotices() {
        assertTrue(Notices.recipients(reg, ev(ServiceEvent.Type.DEPOT_GENERATED, ServiceEvent.Status.CONFIRMED), "A", List.of(staff), true).isEmpty());
        assertNotNull(Notices.passengerText(ev(ServiceEvent.Type.DEPARTURE_RELEASED, ServiceEvent.Status.CONFIRMED), "A"));
    }
}
