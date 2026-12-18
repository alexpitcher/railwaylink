package io.github.alexpitcher.railwaylink.api;

import io.github.alexpitcher.railwaylink.core.event.ServiceEvent;
import io.github.alexpitcher.railwaylink.mtr.Events;
import java.util.List;

/** The narrow, versioned surface other mods may use. Version 1: read recent service events; subscribe via {@link RailwayServiceEvent}. */
public final class RailwayLinkApi {
    public static final int VERSION = 1;

    private RailwayLinkApi() {}

    /** Most recent events, oldest first. Includes REQUESTED and CONFIRMED; show passengers only CONFIRMED. */
    public static List<ServiceEvent> recentEvents(int limit) { return Events.log().recent(limit); }
}
