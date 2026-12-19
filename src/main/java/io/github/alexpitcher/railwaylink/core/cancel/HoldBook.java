package io.github.alexpitcher.railwaylink.core.cancel;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Holds: delay one scheduled departure until an operator releases it. Pure Java, like {@link CancellationBook}.
 *
 * <p><b>Why this is not just "cancel, then undo".</b> MTR starts a parked vehicle only in the one scheduler tick whose
 * time window contains the departure's time ({@code Siding.matchDeparture}); suppressing that tick (what a cancellation
 * does) means the departure is simply over. A hold must therefore also be able to <em>start the departure late</em>:
 * once released, the next scheduler call with nothing else due answers with the held index, so the same parked vehicle
 * leaves, behind schedule, under its original departure index.
 *
 * <p>States: {@code PENDING} (requested, departure not yet due), {@code HELD} (due time reached, vehicle kept parked),
 * {@code RELEASED} (will start at the next opportunity). A hold requested for a future departure that is released before
 * it falls due is simply withdrawn. Identity is the same (dimension, siding id, departure index) as a cancellation.
 *
 * <p>Known limits (documented in the PR): arrival predictions keep showing the original time while a departure is held;
 * holds are saved ({@link HoldStore}) and restored on start; there is no automatic release.
 */
public final class HoldBook {

    public enum State { PENDING, HELD, RELEASED }

    public enum Outcome { ACCEPTED, ALREADY_HELD, RELEASING, WITHDRAWN, ALREADY_RELEASING, NOT_HELD }

    public record Released(CancellationBook.Key key, long sequence) {}

    private final Map<CancellationBook.Key, State> active = new HashMap<>();
    private final List<Released> history = new ArrayList<>();
    private long sequence;
    private boolean dirty;

    public synchronized Outcome hold(CancellationBook.Key key) {
        State s = active.get(key);
        dirty = true;
        if (s == State.RELEASED) { active.put(key, State.HELD); return Outcome.ACCEPTED; } // still parked: holding it again keeps this occurrence
        if (s != null) return Outcome.ALREADY_HELD;
        active.put(key, State.PENDING);
        return Outcome.ACCEPTED;
    }

    /** HELD becomes RELEASED (the vehicle will start); PENDING is withdrawn (nothing was delayed yet). */
    public synchronized Outcome release(CancellationBook.Key key) {
        State s = active.get(key);
        if (s == null) return Outcome.NOT_HELD;
        if (s == State.RELEASED) return Outcome.ALREADY_RELEASING;
        dirty = true;
        if (s == State.PENDING) { active.remove(key); return Outcome.WITHDRAWN; }
        active.put(key, State.RELEASED);
        return Outcome.RELEASING;
    }

    /**
     * MTR's scheduler (after any cancellation) says departure {@code due} (or -1) is due for this siding's parked vehicle.
     * Returns the index MTR must be told instead: -1 to keep the vehicle parked, a released index to start it late, or
     * {@code due} unchanged.
     */
    public synchronized int onDue(String dimension, long sidingId, int due) { return onDue(dimension, sidingId, due, i -> true); }

    /**
     * As above, but a released departure only starts if {@code mayStart} says it still may (not cancelled meanwhile, track access still
     * held). If not, the release is kept, not consumed, and nothing starts.
     */
    public synchronized int onDue(String dimension, long sidingId, int due, java.util.function.IntPredicate mayStart) {
        if (active.isEmpty()) return due;
        int result = due;
        if (due >= 0) {
            var key = new CancellationBook.Key(dimension, sidingId, due);
            State s = active.get(key);
            if (s == State.PENDING) { active.put(key, State.HELD); dirty = true; result = -1; }
            else if (s == State.HELD) result = -1;
            else if (s == State.RELEASED) { if (!mayStart.test(due)) return -1; finish(key); return due; }
        }
        if (result < 0) {
            for (var e : active.entrySet()) {
                var k = e.getKey();
                if (e.getValue() == State.RELEASED && k.sidingId() == sidingId && k.dimension().equals(dimension) && mayStart.test(k.departureIndex())) {
                    finish(k);
                    return k.departureIndex();
                }
            }
        }
        return result;
    }

    /** Drops any hold on this occurrence (it was cancelled). Returns what state it was in, or null. */
    public synchronized State discard(CancellationBook.Key key) {
        State s = active.remove(key);
        if (s != null) dirty = true;
        return s;
    }

    /** True while this departure is parked or about to start late, so its scheduled time must not be shown to passengers. */
    public synchronized boolean hidesFromPredictions(String dimension, long sidingId, int departureIndex) {
        State s = active.get(new CancellationBook.Key(dimension, sidingId, departureIndex));
        return s == State.HELD || s == State.RELEASED;
    }

    public synchronized boolean hasAnyFor(String dimension, long sidingId) {
        for (var k : active.keySet()) if (k.sidingId() == sidingId && k.dimension().equals(dimension)) return true;
        return false;
    }

    private void finish(CancellationBook.Key key) {
        dirty = true;
        active.remove(key);
        history.add(new Released(key, ++sequence));
        if (history.size() > 64) history.remove(0);
    }


    /** Everything that must survive a restart. A held vehicle stays held and a released one still starts late. */
    public synchronized Map<CancellationBook.Key, State> snapshot() { return new HashMap<>(active); }

    public synchronized void restore(Map<CancellationBook.Key, State> saved) { active.clear(); active.putAll(saved); dirty = false; }

    public synchronized boolean takeDirty() { boolean d = dirty; dirty = false; return d; }

    /** Forget everything: a new server (world) must not inherit the previous one's holds. */
    public synchronized void reset() { active.clear(); history.clear(); sequence = 0; dirty = false; }

    public synchronized void markDirty() { dirty = true; }
    public synchronized State stateOf(CancellationBook.Key key) { return active.get(key); }

    public synchronized List<Released> started() { return new ArrayList<>(history); }

    public synchronized int activeCount() { return active.size(); }
}
