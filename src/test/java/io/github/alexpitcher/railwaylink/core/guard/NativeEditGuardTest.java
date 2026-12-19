package io.github.alexpitcher.railwaylink.core.guard;

import static org.junit.jupiter.api.Assertions.*;

import io.github.alexpitcher.railwaylink.core.guard.NativeEditGuard.Touched;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry;
import io.github.alexpitcher.railwaylink.core.operator.Role;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class NativeEditGuardTest {
    static final String DIM = "minecraft/overworld";
    final UUID alice = UUID.randomUUID(), bob = UUID.randomUUID();
    final OperatorRegistry reg = new OperatorRegistry();

    NativeEditGuardTest() {
        reg.create("c", "alpha", "Alpha", 0);
        reg.create("c", "beta", "Beta", 0);
        reg.setMember("c", "alpha", alice, Role.DISPATCHER, 0);
        reg.setMember("c", "beta", bob, Role.DISPATCHER, 0);
        reg.assign("c", "alpha", new AssetRef(AssetRef.Kind.DEPOT, DIM, 100), 0);
        reg.assign("c", "alpha", new AssetRef(AssetRef.Kind.ROUTE, DIM, 200), 0);
    }

    // Shapes captured from MTR 4.0.5's own serialisation of UpdateDataRequest / DeleteDataRequest / DepotOperationByIds.
    static final String UPDATE_DEPOT = "{\"stations\":[],\"platforms\":[],\"sidings\":[],\"routes\":[],\"depots\":[{\"id\":100,\"name\":\"D\",\"routeIds\":[200]}],\"lifts\":[],\"rails\":[],\"signalModifications\":[]}";
    static final String DELETE = "{\"stationIds\":[8],\"platformIds\":[9],\"sidingIds\":[7],\"routeIds\":[200],\"depotIds\":[100],\"liftFloorPositions\":[],\"railIds\":[\"x\"],\"railNodePositions\":[]}";
    static final String DEPOT_OP = "{\"depotIds\":[100]}";

    @Test void parsesTheThreeNativeRequestShapes() {
        var u = NativeEditGuard.parse(UPDATE_DEPOT);
        assertEquals(Set.of(100L), u.depots());
        assertEquals(Set.of(200L), u.routes(), "a depot's routeIds are routes it would run");
        var d = NativeEditGuard.parse(DELETE);
        assertEquals(Set.of(100L), d.depots());
        assertEquals(Set.of(200L), d.routes());
        assertEquals(Set.of(7L), d.sidings());
        assertEquals(Set.of(100L), NativeEditGuard.parse(DEPOT_OP).depots());
    }

    @Test void garbageNamesNothingAndIsLeftForMtrToReject() {
        assertTrue(NativeEditGuard.parse("not json").isEmpty());
        assertTrue(NativeEditGuard.parse("[1,2]").isEmpty());
        assertTrue(NativeEditGuard.parse("{\"depots\":[{\"id\":\"x\"}]}").isEmpty());
    }

    private boolean allowed(UUID who, boolean admin, String json) {
        return NativeEditGuard.decide(reg, who, admin, DIM, NativeEditGuard.parse(json), s -> s == 7 ? 100L : null).allowed();
    }

    @Test void ownerMayEditOwnAssetsButAnotherOperatorMayNot() {
        assertTrue(allowed(alice, false, UPDATE_DEPOT));
        assertTrue(allowed(alice, false, DELETE));
        assertFalse(allowed(bob, false, UPDATE_DEPOT));
        assertFalse(allowed(bob, false, DELETE));
        assertFalse(allowed(bob, false, DEPOT_OP));
    }

    @Test void aSidingBelongsToItsDepot() {
        String sidingOnly = "{\"sidingIds\":[7]}";
        assertTrue(allowed(alice, false, sidingOnly));
        assertFalse(allowed(bob, false, sidingOnly));
        assertTrue(allowed(bob, false, "{\"sidingIds\":[999]}"), "a siding with no depot is not owned by anyone");
    }

    @Test void serverAdminsOverrideEverything() {
        assertTrue(allowed(bob, true, UPDATE_DEPOT));
        assertTrue(allowed(UUID.randomUUID(), true, DELETE));
    }

    @Test void unassignedLegacyAssetsStayEditableByAnyone() {
        assertTrue(allowed(bob, false, "{\"depotIds\":[555],\"routeIds\":[556]}"));
        assertTrue(allowed(bob, false, "{\"depots\":[{\"id\":557,\"routeIds\":[558]}]}"));
    }

    @Test void stationsPlatformsAndRailsAreNeverRefused() {
        assertTrue(allowed(bob, false, "{\"stationIds\":[1],\"platformIds\":[2],\"railIds\":[\"r\"]}"));
    }

    @Test void aDepotCannotBeSplicedOntoAnotherOperatorsRoute() {
        String attach = "{\"depots\":[{\"id\":555,\"routeIds\":[200]}]}";
        assertFalse(allowed(bob, false, attach), "bob's new depot may not run alice's route");
        assertTrue(allowed(alice, false, attach));
    }

    @Test void theVerdictNamesWhoOwnsWhatWasRefused() {
        var v = NativeEditGuard.decide(reg, bob, false, DIM, NativeEditGuard.parse(DELETE), s -> 100L);
        assertFalse(v.allowed());
        assertEquals(java.util.List.of("alpha"), v.owners());
        assertEquals(2, v.blocked().size());
    }

    @Test void sameIdInAnotherDimensionIsADifferentAsset() {
        assertTrue(NativeEditGuard.decide(reg, bob, false, "minecraft/the_nether", NativeEditGuard.parse(UPDATE_DEPOT), s -> null).allowed());
    }

    @Test void stationsBelongToTheirStationOperator() {
        reg.create("c", "stn", "Station Co", 0);
        UUID carol = UUID.randomUUID();
        reg.setMember("c", "stn", carol, Role.DISPATCHER, 0);
        reg.assign("c", "stn", new AssetRef(AssetRef.Kind.STATION, DIM, 300), 0);
        String edit = "{\"stations\":[{\"id\":300,\"name\":\"X\"}]}", del = "{\"stationIds\":[300]}";
        for (String json : new String[] {edit, del, "{\"platforms\":[{\"id\":301}]}", "{\"platformIds\":[301]}"}) {
            var t = NativeEditGuard.parse(json);
            assertFalse(NativeEditGuard.decide(reg, alice, false, DIM, t, s -> null, p -> 300L, 0).allowed(), "another operator may not edit " + json);
            assertTrue(NativeEditGuard.decide(reg, carol, false, DIM, t, s -> null, p -> 300L, 0).allowed(), "the station operator may edit " + json);
            assertTrue(NativeEditGuard.decide(reg, alice, true, DIM, t, s -> null, p -> 300L, 0).allowed(), "server admin override " + json);
        }
    }

    @Test void aPlatformOutsideAnyStationOrAnUnownedStationStaysOpen() {
        var t = NativeEditGuard.parse("{\"platformIds\":[999],\"stationIds\":[998]}");
        assertTrue(NativeEditGuard.decide(reg, alice, false, DIM, t, s -> null, p -> null, 0).allowed());
        assertTrue(NativeEditGuard.decide(reg, alice, false, DIM, t, s -> null, p -> 998L, 0).allowed(), "unowned station: legacy stays editable");
    }

    @Test void parsesRailsFromUpdatesDeletesAndNodes() {
        var u = NativeEditGuard.parse("{\"rails\":[{\"position1\":{\"x\":1,\"y\":2,\"z\":3},\"position2\":{\"x\":4,\"y\":5,\"z\":6}}]}");
        assertEquals(1, u.railPairs().size());
        assertArrayEquals(new long[] {1, 2, 3, 4, 5, 6}, u.railPairs().get(0));
        var d = NativeEditGuard.parse("{\"railIds\":[\"ab12\"],\"railNodePositions\":[{\"x\":7,\"y\":8,\"z\":9}]}");
        assertEquals(Set.of("ab12"), d.railHex());
        assertArrayEquals(new long[] {7, 8, 9}, d.nodes().get(0));
        assertFalse(d.isEmpty());
    }

    @Test void railsOwnedByAnotherOperatorAreRefusedAndOwnTrackIsAllowed() {
        reg.assign("c", "alpha", new AssetRef(AssetRef.Kind.RAIL, DIM, 555), 0);
        var t = NativeEditGuard.parse("{\"railIds\":[\"22b\"]}").withRails(Set.of(555L, 777L));
        assertTrue(NativeEditGuard.decide(reg, alice, false, DIM, t, s -> null).allowed(), "alpha's member edits alpha's rail; 777 is unowned");
        var v = NativeEditGuard.decide(reg, bob, false, DIM, t, s -> null);
        assertFalse(v.allowed());
        assertEquals(java.util.List.of(new AssetRef(AssetRef.Kind.RAIL, DIM, 555)), v.blocked(), "only the owned rail blocks; the unowned one stays open");
        assertTrue(NativeEditGuard.decide(reg, bob, true, DIM, t, s -> null).allowed(), "server admin overrides");
    }

    /** Platform access belongs to the route's operator, not to every company the editing player happens to work for. */
    @Test void platformAccessFollowsTheRoutesOwnerNotTheEditorsMemberships() {
        var station = new AssetRef(AssetRef.Kind.STATION, DIM, 300);
        reg.create("c", "gamma", "Gamma Stations", 0);
        reg.assign("c", "gamma", station, 0);
        var carol = UUID.randomUUID();
        reg.setMember("c", "alpha", carol, Role.DISPATCHER, 0);
        reg.setMember("c", "gamma", carol, Role.DISPATCHER, 0); // dual member: Alpha's dispatcher and Gamma's
        // Alpha's existing route 200 is edited to stop at Gamma's platform 301
        var edit = new Touched(Set.of(), Set.of(200L), Set.of(), Set.of(), Set.of(),
                java.util.List.of(new NativeEditGuard.RouteUse(200, Set.of(301L))));
        java.util.function.LongFunction<Long> stationOf = p -> p == 301 ? 300L : null;
        assertFalse(NativeEditGuard.decide(reg, carol, false, DIM, edit, s -> null, stationOf, 10).allowed(), "Alpha has no access to Gamma's station, whatever else carol is");
        reg.grantPlatformAccess("c", "gamma", "alpha", station, 0, 5);
        assertTrue(NativeEditGuard.decide(reg, carol, false, DIM, edit, s -> null, stationOf, 10).allowed(), "with Alpha's agreement it is allowed");
        // the same route 201 owned by Beta: carol (Alpha+Gamma) editing it uses Beta's access, which it does not have
        reg.assign("c", "beta", new AssetRef(AssetRef.Kind.ROUTE, DIM, 201), 0);
        var other = new Touched(Set.of(), Set.of(201L), Set.of(), Set.of(), Set.of(), java.util.List.of(new NativeEditGuard.RouteUse(201, Set.of(301L))));
        assertFalse(NativeEditGuard.decide(reg, carol, false, DIM, other, s -> null, stationOf, 10).allowed());
    }

    @Test void aNewRouteIsJudgedAsTheOperatorThatWouldOwnItAndAmbiguityIsNobody() {
        var station = new AssetRef(AssetRef.Kind.STATION, DIM, 300);
        reg.create("c", "gamma", "Gamma Stations", 0);
        reg.assign("c", "gamma", station, 0);
        var dual = UUID.randomUUID();
        reg.setMember("c", "alpha", dual, Role.DISPATCHER, 0);
        reg.setMember("c", "beta", dual, Role.DISPATCHER, 0);
        reg.grantPlatformAccess("c", "gamma", "alpha", station, 0, 5);
        var fresh = new Touched(Set.of(), Set.of(999L), Set.of(), Set.of(), Set.of(), java.util.List.of(new NativeEditGuard.RouteUse(999, Set.of(301L))));
        java.util.function.LongFunction<Long> stationOf = p -> p == 301 ? 300L : null;
        assertFalse(NativeEditGuard.decide(reg, dual, false, DIM, fresh, s -> null, stationOf, 10).allowed(), "two operators: the route would stay unassigned, so no agreement applies");
        assertTrue(NativeEditGuard.decide(reg, alice, false, DIM, fresh, s -> null, stationOf, 10).allowed(), "alice's only operator is Alpha, which has access");
        assertFalse(NativeEditGuard.decide(reg, bob, false, DIM, fresh, s -> null, stationOf, 10).allowed(), "bob's only operator is Beta, which has none");
    }
}
