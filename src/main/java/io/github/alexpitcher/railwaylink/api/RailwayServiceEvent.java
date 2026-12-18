package io.github.alexpitcher.railwaylink.api;

import io.github.alexpitcher.railwaylink.core.event.ServiceEvent;
import net.minecraftforge.eventbus.api.Event;

/**
 * Posted on {@code MinecraftForge.EVENT_BUS}, on the server thread, once per {@link ServiceEvent}. Other mods (station PA,
 * PIDS adapters, passenger simulation, BorderLink) subscribe to this instead of reading MTR themselves. Not cancellable.
 */
public final class RailwayServiceEvent extends Event {
    private final ServiceEvent event;

    public RailwayServiceEvent(ServiceEvent event) { this.event = event; }

    public ServiceEvent event() { return event; }
}
