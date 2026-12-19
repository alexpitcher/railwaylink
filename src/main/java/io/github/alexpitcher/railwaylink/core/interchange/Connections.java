package io.github.alexpitcher.railwaylink.core.interchange;

import io.github.alexpitcher.railwaylink.core.board.Board.Arrival;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Which onward service a passenger arriving on a given train can actually catch, given the walking time of an interchange.
 * Pure Java over MTR's predictions: nothing here invents a time.
 */
public final class Connections {
    /** @param change the onward service caught; @param waitSeconds how long the passenger waits for it after walking; @param viaStation the station changed to */
    public record Connection(Arrival from, String viaStation, int walkSeconds, Arrival change, long waitSeconds) {}

    private Connections() {}

    /**
     * @param arrivals trains arriving at the station (soonest first or not), {@code secondsAway} being when they get in
     * @param departuresThere what leaves the linked station, {@code secondsAway} being the departure
     * @param sameStation true for a platform change within one station: the train the passenger is on is not a "connection"
     * @return for each arrival, the earliest departure reachable after walking, or none if it cannot be caught
     */
    public static List<Connection> plan(List<Arrival> arrivals, String viaStation, int walkSeconds, List<Arrival> departuresThere, boolean sameStation) {
        List<Arrival> deps = new ArrayList<>(departuresThere);
        deps.sort(Comparator.comparingLong(Arrival::secondsAway));
        List<Connection> out = new ArrayList<>();
        for (Arrival a : arrivals) {
            long ready = a.secondsAway() + walkSeconds;
            for (Arrival d : deps) {
                if (d.secondsAway() < ready) continue;
                if (sameStation && d.routeName() != null && d.routeName().equals(a.routeName()) && java.util.Objects.equals(d.platform(), a.platform())) continue; // stay on the train
                out.add(new Connection(a, viaStation, walkSeconds, d, d.secondsAway() - ready));
                break;
            }
        }
        return out;
    }
}
