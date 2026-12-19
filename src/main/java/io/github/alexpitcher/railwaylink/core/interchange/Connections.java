package io.github.alexpitcher.railwaylink.core.interchange;

import io.github.alexpitcher.railwaylink.core.board.Board.Arrival;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Which onward service a passenger arriving on a given train can actually catch, given the walking time of an interchange.
 * Pure Java over MTR's predictions: nothing here invents a time. All times are seconds from the same MTR "now".
 */
public final class Connections {
    /** @param change the onward service caught; @param waitSeconds how long the passenger waits for it after walking; @param viaStation the station changed to */
    public record Connection(Arrival from, String viaStation, int walkSeconds, Arrival change, long waitSeconds) {}

    private Connections() {}

    /**
     * @param inbound trains arriving at the station; the passenger is on the one that arrives at {@code arrivalSeconds} (a terminating
     *                inbound call is fine, it is where they get off). A call that has already arrived is not offered.
     * @param outbound calls at the linked station (which may be the same station, for a platform change); {@code secondsAway} is the
     *                 departure. A call that terminates there cannot be boarded and is never offered.
     * @return for each inbound call, the earliest outbound departure reachable after walking; nothing if it cannot be caught. The
     *         passenger's own train is never its own connection: it is recognised by MTR's identity of the call (route, platform,
     *         departure index, arrival time), not by name, so a later train of the same route is a valid connection.
     */
    public static List<Connection> plan(List<Arrival> inbound, String viaStation, int walkSeconds, List<Arrival> outbound) {
        List<Arrival> deps = new ArrayList<>(outbound);
        deps.sort(Comparator.comparingLong(Arrival::secondsAway));
        List<Connection> out = new ArrayList<>();
        for (Arrival a : inbound) {
            if (a.arrivalSeconds() < 0) continue;
            long ready = a.arrivalSeconds() + walkSeconds;
            for (Arrival d : deps) {
                if (d.terminating() || d.secondsAway() < ready || d.sameCallAs(a)) continue;
                out.add(new Connection(a, viaStation, walkSeconds, d, d.secondsAway() - ready));
                break;
            }
        }
        return out;
    }
}
