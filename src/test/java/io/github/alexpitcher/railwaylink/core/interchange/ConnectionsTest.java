package io.github.alexpitcher.railwaylink.core.interchange;

import static org.junit.jupiter.api.Assertions.*;

import io.github.alexpitcher.railwaylink.core.board.Board.Arrival;
import java.util.List;
import org.junit.jupiter.api.Test;

class ConnectionsTest {
    /** A call with a distinct identity: arrives {@code arr} seconds from now and leaves {@code dep}. */
    static Arrival call(String route, long routeId, long platformId, long index, long arr, long dep, boolean terminating) {
        return new Arrival("", route, "Dest", "P" + platformId, dep, true, terminating, arr, routeId, platformId, index);
    }

    static Arrival in(String route, long arr, long dep) { return call(route, route.hashCode(), 1, 0, arr, dep, false); }

    static Arrival out(String route, long dep) { return call(route, route.hashCode(), 3, 0, dep - 20, dep, false); }

    @Test void usesTheInboundArrivalNotItsDepartureAndCatchesTheFirstReachableService() {
        // arrives at 100, dwells until 160. Walking 50 s: ready at 150 (arrival basis), a 155 s departure is catchable.
        var c = Connections.plan(List.of(in("Red", 100, 160)), "Harbour", 50, List.of(out("Blue", 120), out("Green", 155), out("Gold", 900)));
        assertEquals(1, c.size());
        assertEquals("Green", c.get(0).change().routeName(), "120 s leaves before they have walked; with the departure time as basis (210) 155 would wrongly be missed");
        assertEquals(5, c.get(0).waitSeconds());
    }

    @Test void aDepartureExactlyWhenReadyIsCatchableAndNothingMeansNoConnection() {
        assertEquals(0, Connections.plan(List.of(in("Red", 0, 10)), "X", 60, List.of(out("B", 60))).get(0).waitSeconds());
        assertTrue(Connections.plan(List.of(in("Red", 100, 110)), "X", 60, List.of(out("B", 159))).isEmpty());
    }

    @Test void neverOffersATrainThatTerminatesThereButAcceptsATerminatingInboundTrain() {
        var terminatingOut = call("Blue", 7, 3, 0, 180, 200, true);
        var good = out("Green", 400);
        var c = Connections.plan(List.of(call("Red", 1, 1, 0, 100, 100, true)), "X", 30, List.of(terminatingOut, good));
        assertEquals(1, c.size());
        assertEquals("Green", c.get(0).change().routeName(), "the terminating call cannot be boarded");
    }

    @Test void aTrainThatHasAlreadyArrivedIsNotAnInboundOffer() {
        assertTrue(Connections.plan(List.of(in("Red", -30, -10)), "X", 30, List.of(out("B", 500))).isEmpty());
    }

    @Test void thePassengersOwnTrainIsNotItsOwnConnectionButTheNextOfTheSameRouteIs() {
        // a platform change at one station: the outbound list contains the passenger's own call and the next train of the same route and platform
        var mine = call("Red", 1, 5, 4, 100, 130, false);
        var next = call("Red", 1, 5, 5, 700, 730, false);
        var c = Connections.plan(List.of(mine), "Here", 20, List.of(mine, next));
        assertEquals(1, c.size());
        assertEquals(5, c.get(0).change().departureIndex(), "the later train of the same route and platform is a valid change; the one they are on is not");
        assertTrue(c.get(0).change().sameCallAs(mine) == false);
    }
}
