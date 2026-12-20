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
}
