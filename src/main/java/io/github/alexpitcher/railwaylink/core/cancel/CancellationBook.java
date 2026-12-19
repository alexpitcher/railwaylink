package io.github.alexpitcher.railwaylink.core.cancel;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.ArrayList;

/**
 * Which scheduled departures have been cancelled, and what happened to them. Pure Java (no Minecraft/MTR types) so the
 * state machine is unit-tested; the MTR hook (see {@code mtr.SidingHooks}) feeds it what MTR's own scheduler decided.
 *
 * <p><b>Identity.</b> MTR repeats one departure list every game day, and starts a parked vehicle for list index {@code i}
 * when index {@code i}'s time of day arrives. So one journey occurrence is (dimension, siding id, departure index) for the
 * <em>next</em> time that index comes due. A request therefore cancels exactly one occurrence: it is consumed when that
 * occurrence has passed, and the same index runs normally the next day unless cancelled again. A journey is not identified
 * by platform and arrival time (adjacent services may share those).
 *
 * <p><b>States.</b> {@code PENDING} (accepted, the departure has not come due), {@code IN_PROGRESS} (the departure is due and
 * MTR is being told not to start it), then it moves to the history as {@code APPLIED}. A cancellation can be withdrawn only
 * while {@code PENDING}. This slice keeps the book in memory only: pending cancellations are lost on a server restart (the
 * services run as scheduled). Persistence and reconciliation belong to the registry/controls work (#3, #5).
 *
 * <p>Thread-safety: all methods are synchronized; the hook runs on MTR's simulator thread and requests arrive from the
 * server thread.
 */
public final class CancellationBook {

    public record Key(String dimension, long sidingId, int departureIndex) {}

    public enum State { PENDING, IN_PROGRESS }

    /** Outcome of a cancel or reinstate request. Never "unknown": this book either changed or did not. */
    public enum Outcome { ACCEPTED, ALREADY_PENDING, REINSTATED, NOT_CANCELLED, REJECTED_IN_PROGRESS }

    public record Applied(Key key, long sequence) {}

    private static final int HISTORY_LIMIT = 64;

    private final Map<Key, State> active = new HashMap<>();
    private final Map<String, Key> inProgressBySiding = new HashMap<>();
    private final Deque<Applied> history = new ArrayDeque<>();
    private long sequence;
    private boolean dirty;

    private static String sidingKey(String dimension, long sidingId) { return dimension + "#" + sidingId; }

    /** Idempotent: cancelling an already pending departure reports {@code ALREADY_PENDING} and changes nothing. */
    public synchronized Outcome cancel(Key key) {
        State s = active.get(key);
        if (s == State.IN_PROGRESS) return Outcome.REJECTED_IN_PROGRESS;
        if (s == State.PENDING) return Outcome.ALREADY_PENDING;
        active.put(key, State.PENDING);
        dirty = true;
        return Outcome.ACCEPTED;
    }

    public synchronized Outcome reinstate(Key key) {
        State s = active.get(key);
        if (s == null) return Outcome.NOT_CANCELLED;
        if (s == State.IN_PROGRESS) return Outcome.REJECTED_IN_PROGRESS;
        active.remove(key);
        dirty = true;
        return Outcome.REINSTATED;
    }

    /**
     * Called every time MTR's scheduler decides which departure index (or -1) is due for a parked vehicle of this siding.
     * Returns true when MTR must be told "nothing is due" so the vehicle stays in the siding.
     */
    public synchronized boolean onDue(String dimension, long sidingId, int dueIndex) {
        String sk = sidingKey(dimension, sidingId);
        Key running = inProgressBySiding.get(sk);
        if (running != null && running.departureIndex() != dueIndex) {
            inProgressBySiding.remove(sk);
            active.remove(running);
            dirty = true;
            history.addLast(new Applied(running, ++sequence));
            while (history.size() > HISTORY_LIMIT) history.removeFirst();
        }
        if (dueIndex < 0) return false;
        Key key = new Key(dimension, sidingId, dueIndex);
        State s = active.get(key);
        if (s == null) return false;
        if (s == State.PENDING) {
            active.put(key, State.IN_PROGRESS);
            dirty = true;
            inProgressBySiding.put(sk, key);
        }
        return true;
    }

    /** True while this index must not appear in arrival predictions (cancelled and not yet over). */
    public synchronized boolean hidesFromPredictions(String dimension, long sidingId, int departureIndex) {
        return !active.isEmpty() && active.containsKey(new Key(dimension, sidingId, departureIndex));
    }

    public synchronized boolean hasAnyFor(String dimension, long sidingId) {
        if (active.isEmpty()) return false;
        for (Key k : active.keySet()) if (k.sidingId() == sidingId && k.dimension().equals(dimension)) return true;
        return false;
    }

    public synchronized State stateOf(Key key) { return active.get(key); }

    public synchronized List<Applied> applied() { return new ArrayList<>(history); }

    public synchronized int activeCount() { return active.size(); }

    /**
     * Cancellations still waiting for their departure. An in-progress one is deliberately not included: after a restart
     * its vehicle is gone, so that occurrence is over and the next cycle's occurrence must run normally.
     */
    public synchronized List<Key> pending() {
        List<Key> out = new ArrayList<>();
        active.forEach((k, st) -> { if (st == State.PENDING) out.add(k); });
        return out;
    }

    /** Load pending cancellations at start-up. Does not mark the book dirty. */
    public synchronized void restorePending(java.util.Collection<Key> keys) {
        for (Key k : keys) active.putIfAbsent(k, State.PENDING);
    }

    public synchronized boolean takeDirty() { boolean d = dirty; dirty = false; return d; }

    /** Forget everything: a new server (world) must not inherit the previous one's controls. */
    public synchronized void reset() { active.clear(); inProgressBySiding.clear(); history.clear(); sequence = 0; dirty = false; }

    /** Every key with any state, so a UI can list controls regardless of where they fall in the timetable. */
    public synchronized java.util.Set<Key> allKeys() { return new java.util.HashSet<>(active.keySet()); }

    public synchronized void markDirty() { dirty = true; }
}
