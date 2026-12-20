package io.github.alexpitcher.railwaylink.core.announce;

import io.github.alexpitcher.railwaylink.core.board.Board.Arrival;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * "The service to X is arriving at platform 2": announced once per call, shortly before MTR's own prediction says it arrives. Only what MTR reports is
 * said (route name, destination, platform, whether the call terminates); nothing is estimated, and a call MTR no longer predicts is never announced.
 */
public final class ArrivalAnnouncements {
    /** A call is announced when it is this close to arriving (seconds). */
    public static final long WINDOW_SECONDS = 20;

    private ArrivalAnnouncements() {}

    /**
     * @param announced the keys already announced at this station; updated here. Keys of calls MTR no longer predicts are dropped, so a call that
     *                  comes round again (the next day's cycle) is announced again, but one still on the board is not repeated.
     * @return the announcements to make now, soonest first
     */
    public static List<String> due(List<Arrival> arrivals, Set<String> announced) {
        Set<String> present = new HashSet<>();
        for (Arrival a : arrivals) present.add(key(a));
        announced.retainAll(present);
        List<Arrival> soon = new ArrayList<>();
        for (Arrival a : arrivals) if (a.arrivalSeconds() >= 0 && a.arrivalSeconds() <= WINDOW_SECONDS && !announced.contains(key(a))) soon.add(a);
        soon.sort(java.util.Comparator.comparingLong(Arrival::arrivalSeconds));
        List<String> out = new ArrayList<>();
        for (Arrival a : soon) { announced.add(key(a)); out.add(text(a)); }
        return out;
    }

    /** MTR gives one call a route, platform and departure index that no other call shares. */
    static String key(Arrival a) { return a.routeId() + ":" + a.platformId() + ":" + a.departureIndex(); }

    static String text(Arrival a) {
        String route = a.routeName() == null || a.routeName().isBlank() ? "" : a.routeName() + " ";
        String platform = a.platform() == null || a.platform().isBlank() ? "" : " at platform " + a.platform();
        if (a.terminating()) return "The " + route + "service is arriving" + platform + ". This train terminates here.";
        String to = a.destination() == null || a.destination().isBlank() ? "" : " to " + a.destination();
        return "The " + route + "service" + to + " is arriving" + platform + ".";
    }
}
