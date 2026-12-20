package io.github.alexpitcher.railwaylink.core.operator;

import static org.junit.jupiter.api.Assertions.*;

import io.github.alexpitcher.railwaylink.core.event.ServiceEvent;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class VisibilityTest {
    final OperatorRegistry reg = new OperatorRegistry();
    final UUID alice = UUID.randomUUID(), both = UUID.randomUUID(), nobody = UUID.randomUUID();
    static final String DIM = "minecraft/overworld";

    VisibilityTest() {
        reg.create("c", "a", "A", 0);
        reg.create("c", "b", "B", 0);
        reg.setMember("c", "a", alice, Role.DISPATCHER, 0);
        reg.setMember("c", "a", both, Role.DISPATCHER, 0);
        reg.setMember("c", "b", both, Role.DISPATCHER, 0);
    }

    ServiceEvent ev(String op, String dim, String subject) {
        return ServiceEvent.of(ServiceEvent.Type.DEPARTURE_CANCELLED, ServiceEvent.Status.REQUESTED, dim, subject, 1, 1, op, "x", "d");
    }

    @Test void whoSeesWhichOperators() {
        assertEquals(Set.of("a"), Visibility.operatorsOf(reg, alice, false, null));
        assertEquals(Set.of("a", "b"), Visibility.operatorsOf(reg, both, false, null));
        assertEquals(Set.of(), Visibility.operatorsOf(reg, nobody, false, null));
        assertNull(Visibility.operatorsOf(reg, nobody, true, null), "a server admin sees all");
        assertEquals(Set.of("b"), Visibility.operatorsOf(reg, nobody, true, "b"), "a workstation scopes even an admin");
        assertEquals(Set.of(), Visibility.operatorsOf(reg, alice, false, "b"), "scope cannot be used to peek at another operator");
        assertEquals(Set.of("a"), Visibility.operatorsOf(reg, both, false, "a"));
    }

    @Test void eventsAreFilteredByOperatorAndDimension() {
        var mine = Set.of("a");
        assertTrue(Visibility.event(reg, ev("a", DIM, "depot:1"), mine, DIM));
        assertFalse(Visibility.event(reg, ev("b", DIM, "depot:1"), mine, DIM));
        assertFalse(Visibility.event(reg, ev(null, DIM, "depot:1"), mine, DIM), "unowned is staff-of-nobody");
        assertFalse(Visibility.event(reg, ev("a", "minecraft/the_nether", "depot:1"), mine, DIM));
        assertTrue(Visibility.event(reg, ev(null, "minecraft/the_nether", "x"), null, null), "an unrestricted admin sees all");
        assertFalse(Visibility.event(reg, ev("a", DIM, "x"), Set.of(), DIM));
    }

    @Test void anAgreementNoticeReachesBothParties() {
        var st = new AssetRef(AssetRef.Kind.STATION, DIM, 5);
        reg.assign("c", "a", st, 0);
        var granted = reg.grantPlatformAccess("c", "a", "b", st, 0, 0);
        String id = reg.agreements().get(0).id();
        var notice = ev("a", DIM, "agreement:" + id); // names the grantor only
        assertTrue(Visibility.event(reg, notice, Set.of("b"), DIM), "the grantee is a party too");
        assertFalse(Visibility.event(reg, notice, Set.of("zz"), DIM));
    }

    @Test void agreementsAreFilteredByPartyAndDimension() {
        var st = new AssetRef(AssetRef.Kind.STATION, DIM, 6);
        reg.assign("c", "a", st, 0);
        reg.grantPlatformAccess("c", "a", "b", st, 0, 0);
        var a = reg.agreements().get(0);
        assertTrue(Visibility.agreement(a, Set.of("b"), DIM));
        assertFalse(Visibility.agreement(a, Set.of("c"), DIM));
        assertFalse(Visibility.agreement(a, Set.of("a"), "minecraft/the_nether"));
        assertTrue(Visibility.agreement(a, null, null));
    }
}
