package io.github.alexpitcher.railwaylink.mtr;

import io.github.alexpitcher.railwaylink.api.RailwayServiceEvent;
import io.github.alexpitcher.railwaylink.core.event.EventLog;
import io.github.alexpitcher.railwaylink.core.event.ServiceEvent;
import net.minecraftforge.common.MinecraftForge;

/** The process-wide journal, plus delivery to the Forge bus from the server thread. */
public final class Events {
    private static final EventLog LOG = new EventLog();

    private Events() {}

    public static EventLog log() { return LOG; }

    /** Safe from any thread (MTR's simulator included). */
    public static void publish(ServiceEvent e) { LOG.publish(e, System.currentTimeMillis()); }

    /** Server thread, once per tick: hand new events to subscribers. */
    public static void deliver() {
        for (ServiceEvent e : LOG.drain()) MinecraftForge.EVENT_BUS.post(new RailwayServiceEvent(e));
    }

    public static String ownerOf(io.github.alexpitcher.railwaylink.core.operator.AssetRef asset) {
        return io.github.alexpitcher.railwaylink.ServerState.operators().ownerOf(asset).map(io.github.alexpitcher.railwaylink.core.operator.Operator::id).orElse(null);
    }
}
