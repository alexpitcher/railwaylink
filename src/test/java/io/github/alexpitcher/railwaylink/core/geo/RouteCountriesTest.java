package io.github.alexpitcher.railwaylink.core.geo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.alexpitcher.railwaylink.core.geo.RouteCountries.Kind;
import io.github.alexpitcher.railwaylink.core.geo.RouteCountries.Rect;
import java.util.List;
import org.junit.jupiter.api.Test;

class RouteCountriesTest {
    private static final List<Rect> MAP = List.of(new Rect("uk", 0, -500, 999, 500), new Rect("be", 1000, -500, 1999, 500), new Rect("fr", 2000, -500, 3000, 500));

    @Test void aRouteInsideOneCountryIsDomestic() {
        var r = RouteCountries.classify(List.of(new int[] {10, 0}, new int[] {900, 0}), MAP);
        assertEquals(Kind.DOMESTIC, r.kind());
        assertEquals(List.of("uk"), r.countries());
    }

    @Test void aTransitCountryBetweenTheEndpointsIsFound() {
        var r = RouteCountries.classify(List.of(new int[] {10, 0}, new int[] {2900, 0}), MAP);
        assertEquals(Kind.INTERNATIONAL, r.kind());
        assertEquals(List.of("uk", "be", "fr"), r.countries());
    }

    @Test void aStopOutsideEveryTerritoryIsUnknownNotTheNearestCountry() {
        var r = RouteCountries.classify(List.of(new int[] {10, 0}, new int[] {500, 5000}), MAP);
        assertEquals(Kind.UNKNOWN, r.kind());
        assertTrue(r.partlyUnknown());
    }

    @Test void noTerritoryDataIsUnknown() {
        assertEquals(Kind.UNKNOWN, RouteCountries.classify(List.of(new int[] {0, 0}, new int[] {100, 0}), List.of()).kind());
    }

    @Test void theSamplingIsBounded() {
        var stops = new java.util.ArrayList<int[]>();
        for (int i = 0; i < 100; i++) stops.add(new int[] {i * 1000, 0});
        assertTrue(RouteCountries.classify(stops, MAP).countries().size() <= RouteCountries.MAX_SAMPLES);
    }
}
