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
 * holds are in memory only, so a restart drops them and the services run as scheduled; there is no automatic release.
 */
public final class HoldBook {

    public enum State { PENDING, HELD, RELEASED }

    public enum Outcome { ACCEPTED, ALREADY_HELD, RELEASING, WITHDRAWN, ALREADY_RELEASING, NOT_HELD }

    public record Released(CancellationBook.Key key, long sequence) {}

    private final Map<CancellationBook.Key, State> active = new HashMap<>();
    private final List<Released> history = new ArrayList<>();
    private long sequence;

    public synchronized Outcome hold(CancellationBook.Key key) {
        State s = active.get(key);
        if (s == State.RELEASED) { active.put(key, State.PENDING); return Outcome.ACCEPTED; }
        if (s != null) return Outcome.ALREADY_HELD;
        active.put(key, State.PENDING);
        return Outcome.ACCEPTED;
    }

    /** HELD becomes RELEASED (the vehicle will start); PENDING is withdrawn (nothing was delayed yet). */
    public synchronized Outcome release(CancellationBook.Key key) {
        State s = active.get(key);
        if (s == null) return Outcome.NOT_HELD;
        if (s == State.RELEASED) return Outcome.ALREADY_RELEASING;
        if (s == State.PENDING) { active.remove(key); return Outcome.WITHDRAWN; }
        active.put(key, State.RELEASED);
        return Outcome.RELEASING;
    }

    /**
     * MTR's scheduler (after any cancellation) says departure {@code due} (or -1) is due for this siding's parked vehicle.
     * Returns the index MTR must be told instead: -1 to keep the vehicle parked, a released index to start it late, or
     * {@code due} unchanged.
     */
    public synchronized int onDue(String dimension, long sidingId, int due) {
        if (active.isEmpty()) return due;
        int result = due;
        if (due >= 0) {
            var key = new CancellationBook.Key(dimension, sidingId, due);
            State s = active.get(key);
            if (s == State.PENDING) { active.put(key, State.HELD); result = -1; }
            else if (s == State.HELD) result = -1;
            else if (s == State.RELEASED) { finish(key); return due; }
        }
        if (result < 0) {
            for (var e : active.entrySet()) {
                var k = e.getKey();
                if (e.getValue() == State.RELEASED && k.sidingId() == sidingId && k.dimension().equals(dimension)) {
                    finish(k);
                    return k.departureIndex();
                }
            }
        }
        return result;
    }

    private void finish(CancellationBook.Key key) {
        active.remove(key);
        history.add(new Released(key, ++sequence));
        if (history.size() > 64) history.remove(0);
    }

    public synchronized State stateOf(CancellationBook.Key key) { return active.get(key); }

    public synchronized List<Released> started() { return new ArrayList<>(history); }

    public synchronized int activeCount() { return active.size(); }
}
