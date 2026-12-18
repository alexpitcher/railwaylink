package io.github.alexpitcher.railwaylink.core.cancel;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.alexpitcher.railwaylink.core.cancel.CancellationBook.Key;
import org.junit.jupiter.api.Test;

class HoldBookTest {
    private static final Key K = new Key("minecraft/overworld", 7L, 3);

    @Test void nothingHeldLeavesMtrAlone() {
        var b = new HoldBook();
        assertEquals(3, b.onDue("minecraft/overworld", 7L, 3));
        assertEquals(-1, b.onDue("minecraft/overworld", 7L, -1));
    }

    @Test void heldDepartureIsSuppressedEveryTickThenStartsLateOnceReleased() {
        var b = new HoldBook();
        b.hold(K);
        assertEquals(-1, b.onDue("minecraft/overworld", 7L, 3));
        assertEquals(HoldBook.State.HELD, b.stateOf(K));
        assertEquals(-1, b.onDue("minecraft/overworld", 7L, 3));
        assertEquals(-1, b.onDue("minecraft/overworld", 7L, -1));
        assertEquals(HoldBook.Outcome.RELEASING, b.release(K));
        assertEquals(3, b.onDue("minecraft/overworld", 7L, -1));
        assertEquals(-1, b.onDue("minecraft/overworld", 7L, -1));
        assertEquals(1, b.started().size());
        assertEquals(null, b.stateOf(K));
    }

    @Test void neighboursAndOtherSidingsAreUntouched() {
        var b = new HoldBook();
        b.hold(K);
        assertEquals(4, b.onDue("minecraft/overworld", 7L, 4));
        assertEquals(3, b.onDue("minecraft/overworld", 8L, 3));
        assertEquals(3, b.onDue("minecraft/the_nether", 7L, 3));
    }

    @Test void releasedDepartureWaitsForTheSidingToBeIdle() {
        var b = new HoldBook();
        b.hold(K);
        b.onDue("minecraft/overworld", 7L, 3);
        b.release(K);
        assertEquals(5, b.onDue("minecraft/overworld", 7L, 5));
        assertEquals(3, b.onDue("minecraft/overworld", 7L, -1));
    }

    @Test void releasingBeforeItFallsDueWithdrawsTheHold() {
        var b = new HoldBook();
        b.hold(K);
        assertEquals(HoldBook.Outcome.WITHDRAWN, b.release(K));
        assertEquals(3, b.onDue("minecraft/overworld", 7L, 3));
        assertEquals(HoldBook.Outcome.NOT_HELD, b.release(K));
    }

    @Test void holdAndReleaseAreIdempotent() {
        var b = new HoldBook();
        assertEquals(HoldBook.Outcome.ACCEPTED, b.hold(K));
        assertEquals(HoldBook.Outcome.ALREADY_HELD, b.hold(K));
        b.onDue("minecraft/overworld", 7L, 3);
        assertEquals(HoldBook.Outcome.RELEASING, b.release(K));
        assertEquals(HoldBook.Outcome.ALREADY_RELEASING, b.release(K));
    }
}
