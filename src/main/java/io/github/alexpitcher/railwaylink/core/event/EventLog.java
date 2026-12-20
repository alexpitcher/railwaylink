package io.github.alexpitcher.railwaylink.core.event;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Bounded, thread-safe journal of {@link ServiceEvent}s. Events arrive from MTR's simulator thread and from the server thread;
 * consumers read a snapshot or drain what has not been delivered yet (so listeners can be called on a safe thread).
 */
public final class EventLog {
    public static final int CAPACITY = 256;

    private final ArrayDeque<ServiceEvent> recent = new ArrayDeque<>();
    private final ArrayDeque<ServiceEvent> undelivered = new ArrayDeque<>();
    private long sequence;

    public synchronized ServiceEvent publish(ServiceEvent e, long now) {
        ServiceEvent n = new ServiceEvent(++sequence, now, e.type(), e.status(), e.dimension(), e.subject(), e.sidingId(), e.departureIndex(), e.operator(), e.actor(), e.detail(), e.delayMillis());
        recent.addLast(n);
        while (recent.size() > CAPACITY) recent.removeFirst();
        undelivered.addLast(n);
        while (undelivered.size() > CAPACITY) undelivered.removeFirst();
        return n;
    }

    /** Newest last. */
    public synchronized List<ServiceEvent> recent(int limit) {
        List<ServiceEvent> all = new ArrayList<>(recent);
        return all.subList(Math.max(0, all.size() - Math.max(0, limit)), all.size());
    }

    /** The newest {@code limit} events that pass {@code visible}: filtered first, so events a viewer may not see never push theirs out. Newest last. */
    public synchronized List<ServiceEvent> recent(int limit, java.util.function.Predicate<ServiceEvent> visible) {
        List<ServiceEvent> all = new ArrayList<>();
        for (ServiceEvent e : recent) if (visible.test(e)) all.add(e);
        return all.subList(Math.max(0, all.size() - Math.max(0, limit)), all.size());
    }

    /** Events published since the previous drain, oldest first. */
    public synchronized List<ServiceEvent> drain() {
        List<ServiceEvent> out = new ArrayList<>(undelivered);
        undelivered.clear();
        return out;
    }

    public synchronized long lastSequence() { return sequence; }

    /** A new server starts with an empty journal. */
    public synchronized void clear() { recent.clear(); undelivered.clear(); sequence = 0; }
}
