package io.github.alexpitcher.railwaylink.core.geo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ClaimGeometryTest {
    private static final RouteCountries.Rect FOREIGN = new RouteCountries.Rect("north", 0, 0, 99, 99);
    private static List<int[]> at(int... xz) { List<int[]> l = new ArrayList<>(); for (int i = 0; i < xz.length; i += 2) l.add(new int[] {xz[i], xz[i + 1]}); return l; }

    @Test void unreadableTerritoryRefusesInsteadOfCallingItUnclaimed() {
        assertNotNull(ClaimGeometry.refusal(at(500, 500), false, false, List.of(), Set.of()));
    }

    @Test void missingOrEmptyGeometryRefuses() {
        assertNotNull(ClaimGeometry.refusal(null, true, true, List.of(), Set.of()));
        assertNotNull(ClaimGeometry.refusal(List.of(), true, true, List.of(), Set.of()));
    }

    @Test void genuinelyUnclaimedSpaceIsOpen() {
        assertNull(ClaimGeometry.refusal(at(500, 500), false, true, List.of(FOREIGN), Set.of()));
        assertNull(ClaimGeometry.refusal(at(500, 500, 900, 900), true, true, List.of(FOREIGN), Set.of()));
    }

    @Test void foreignAndOwnTerritory() {
        assertTrue(ClaimGeometry.refusal(at(10, 10), false, true, List.of(FOREIGN), Set.of("south")).contains("north"));
        assertNull(ClaimGeometry.refusal(at(10, 10), false, true, List.of(FOREIGN), Set.of("north")));
    }

    @Test void aRouteThatEntersForeignTerritoryBetweenItsStopsIsRefused() {
        // both stops are in open ground; the straight line between them crosses the foreign rectangle
        var wall = new RouteCountries.Rect("north", 400, -10_000, 410, 10_000);
        assertNotNull(ClaimGeometry.refusal(at(0, 0, 800, 0), true, true, List.of(wall), Set.of("south")));
    }

    @Test void aRegionBeyondTheOldFiveHundredAndTwelveCapStillCounts() {
        List<RouteCountries.Rect> many = new ArrayList<>();
        for (int i = 0; i < 600; i++) many.add(new RouteCountries.Rect("c" + i, 10_000 + i * 10, 0, 10_005 + i * 10, 5));
        assertTrue(ClaimGeometry.refusal(at(10_000 + 599 * 10 + 1, 1), false, true, many, Set.of()).contains("c599"));
    }

    @Test void aNarrowRegionBetweenStopsCannotBeSteppedOver() {
        assertNotNull(ClaimGeometry.refusal(at(0, 0, 800, 0), true, true, List.of(new RouteCountries.Rect("thin", 401, -5, 402, 5)), Set.of()));
    }

    @Test void aLongRouteIsCheckedInFullNotTruncated() {
        var late = new RouteCountries.Rect("far", 150_000, -5, 150_010, 5);
        assertTrue(ClaimGeometry.refusal(at(0, 0, 150_005, 0), true, true, List.of(late), Set.of()).contains("far"));
    }


    @Test void overlappingTerritoriesAllCount() {
        var a = new RouteCountries.Rect("a", 0, 0, 10, 10); var b = new RouteCountries.Rect("b", 5, 5, 20, 20);
        assertEquals("That lies in b, which you do not administer in BorderLink.", ClaimGeometry.refusal(at(7, 7), false, true, List.of(a, b), Set.of("a")));
    }

    // ---- whole footprint (owner's review of #124): areas and rails are tested as areas and paths, not by corners, centre and endpoints ----

    private static ClaimGeometry.Geometry area(int minX, int minZ, int maxX, int maxZ) { return new ClaimGeometry.Geometry(List.of(new int[] {minX, minZ, maxX, maxZ}), List.of()); }
    private static ClaimGeometry.Geometry path(double... xz) {
        List<double[]> l = new ArrayList<>();
        for (int i = 0; i + 3 < xz.length; i += 2) l.add(new double[] {xz[i], xz[i + 1], xz[i + 2], xz[i + 3]});
        return new ClaimGeometry.Geometry(List.of(), l);
    }

    @Test void aForeignRegionWhollyInsideAStationIsRefused() {
        // the review's fixture: station (0,0)..(100,100), foreign rectangle (20,20)..(30,30) touching neither the corners nor the centre
        var inside = new RouteCountries.Rect("north", 20, 20, 30, 30);
        assertTrue(ClaimGeometry.refusal(area(0, 0, 100, 100), true, List.of(inside), Set.of("south")).contains("north"));
    }

    @Test void anAreaThatOnlySharesAnEdgeWithForeignLandIsStillRefusedBecauseTheEdgeIsInclusive() {
        var next = new RouteCountries.Rect("north", 100, 0, 200, 100);
        assertNotNull(ClaimGeometry.refusal(area(0, 0, 100, 100), true, List.of(next), Set.of()));
        var apart = new RouteCountries.Rect("north", 101, 0, 200, 100);
        assertNull(ClaimGeometry.refusal(area(0, 0, 100, 100), true, List.of(apart), Set.of()));
    }

    @Test void anAreaInsideItsOwnCountryIsOpenToItsAdministrator() {
        var own = new RouteCountries.Rect("north", -50, -50, 500, 500);
        assertNull(ClaimGeometry.refusal(area(0, 0, 100, 100), true, List.of(own), Set.of("north")));
    }

    @Test void aRailCrossingForeignLandBetweenItsEndsIsRefused() {
        // the review's second fixture: a rail from (0,0) to (100,0) crossing x=40..60
        var strip = new RouteCountries.Rect("north", 40, -5, 60, 5);
        assertTrue(ClaimGeometry.refusal(path(0, 0, 100, 0), true, List.of(strip), Set.of("south")).contains("north"));
    }

    @Test void aCurvedRailIsFollowedPieceByPiece() {
        // an arc from (0,0) bulging up to z=50 and back to (100,0): the straight chord misses a region sitting on the bulge, the pieces do not
        var bulge = new RouteCountries.Rect("north", 45, 45, 55, 55);
        var pieces = path(0, 0, 25, 40, 25, 40, 50, 50, 50, 50, 75, 40, 75, 40, 100, 0);
        assertNull(ClaimGeometry.refusal(path(0, 0, 100, 0), true, List.of(bulge), Set.of()));
        assertNotNull(ClaimGeometry.refusal(pieces, true, List.of(bulge), Set.of()));
    }

    @Test void anEmptyOrUnknownFootprintStillRefuses() {
        assertNotNull(ClaimGeometry.refusal((ClaimGeometry.Geometry) null, true, List.of(), Set.of()));
        assertNotNull(ClaimGeometry.refusal(new ClaimGeometry.Geometry(List.of(), List.of()), true, List.of(), Set.of()));
        assertNotNull(ClaimGeometry.refusal(area(0, 0, 10, 10), false, List.of(), Set.of()));
    }

    @Test void aViewerCanBeJudgedInTheAssetsDimensionNotTheOneItIsIn() {
        var v = new io.github.alexpitcher.railwaylink.dashboard.DashboardService.Viewer(java.util.UUID.randomUUID(), "p", false, "overworld", null, Set.of("north"), false).inDimension("the_nether");
        assertEquals("the_nether", v.dimension());
        assertEquals(Set.of("north"), v.countries());
    }
}
