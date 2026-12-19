package io.github.alexpitcher.railwaylink.core.interchange;

import static org.junit.jupiter.api.Assertions.*;

import io.github.alexpitcher.railwaylink.core.board.Board.Arrival;
import java.util.List;
import org.junit.jupiter.api.Test;

class ConnectionsTest {
    static Arrival a(String route, String plat, long s) { return new Arrival("", route, "Dest", plat, s, true, false); }

    @Test void catchesTheFirstDepartureReachableAfterWalking() {
        var in = List.of(a("Red", "1", 100));
        var out = List.of(a("Blue", "3", 120), a("Green", "3", 260), a("Gold", "3", 900));
        var c = Connections.plan(in, "Harbour", 150, out, false);
        assertEquals(1, c.size());
        assertEquals("Green", c.get(0).change().routeName(), "the 120 s departure leaves before the passenger has walked 150 s from a 100 s arrival");
        assertEquals(10, c.get(0).waitSeconds());
    }

    @Test void aDepartureExactlyWhenReadyIsCatchableAndNothingMeansNoConnection() {
        var c = Connections.plan(List.of(a("Red", "1", 0)), "X", 60, List.of(a("B", "2", 60)), false);
        assertEquals(0, c.get(0).waitSeconds());
        assertTrue(Connections.plan(List.of(a("Red", "1", 100)), "X", 60, List.of(a("B", "2", 120)), false).isEmpty());
    }

    @Test void changingPlatformsDoesNotOfferTheTrainYoureOn() {
        var in = List.of(a("Red", "1", 10));
        var out = List.of(a("Red", "1", 200), a("Blue", "2", 240));
        var c = Connections.plan(in, "Here", 30, out, true);
        assertEquals("Blue", c.get(0).change().routeName());
        assertEquals("Red", Connections.plan(in, "Elsewhere", 30, out, false).get(0).change().routeName(), "at another station the same route is a real onward service");
    }
}
