package io.github.alexpitcher.railwaylink.core.cancel;

import static org.junit.jupiter.api.Assertions.*;

import io.github.alexpitcher.railwaylink.core.cancel.CancellationBook.Key;
import io.github.alexpitcher.railwaylink.core.cancel.CancellationBook.Outcome;
import io.github.alexpitcher.railwaylink.core.cancel.CancellationBook.State;
import org.junit.jupiter.api.Test;

class CancellationBookTest {
    private static final String DIM = "minecraft:overworld";
    private final Key beta5 = new Key(DIM, 2L, 5);

    @Test
    void cancelIsIdempotent() {
        var b = new CancellationBook();
        assertEquals(Outcome.ACCEPTED, b.cancel(beta5));
        assertEquals(Outcome.ALREADY_PENDING, b.cancel(beta5));
        assertEquals(1, b.activeCount());
    }

    @Test
    void onlyTheCancelledIndexIsSuppressed() {
        var b = new CancellationBook();
        b.cancel(beta5);
        assertFalse(b.onDue(DIM, 2L, 4), "adjacent departure must run");
        assertTrue(b.onDue(DIM, 2L, 5), "the cancelled departure is suppressed");
        assertFalse(b.onDue(DIM, 9L, 5), "same index on another siding is a different service");
    }

    @Test
    void suppressedForTheWholeDueWindowThenConsumedOnce() {
        var b = new CancellationBook();
        b.cancel(beta5);
        assertTrue(b.onDue(DIM, 2L, 5));
        assertEquals(State.IN_PROGRESS, b.stateOf(beta5));
        assertTrue(b.onDue(DIM, 2L, 5), "still due on the next tick, still suppressed");
        assertFalse(b.onDue(DIM, 2L, -1), "window over");
        assertNull(b.stateOf(beta5));
        assertEquals(1, b.applied().size());
        // The same index runs normally the next day unless cancelled again.
        assertFalse(b.onDue(DIM, 2L, 5));
    }

    @Test
    void dueIndexChangingEndsTheWindow() {
        var b = new CancellationBook();
        b.cancel(beta5);
        assertTrue(b.onDue(DIM, 2L, 5));
        assertFalse(b.onDue(DIM, 2L, 6));
        assertEquals(1, b.applied().size());
    }

    @Test
    void reinstateOnlyWhilePending() {
        var b = new CancellationBook();
        assertEquals(Outcome.NOT_CANCELLED, b.reinstate(beta5));
        b.cancel(beta5);
        assertEquals(Outcome.REINSTATED, b.reinstate(beta5));
        assertFalse(b.onDue(DIM, 2L, 5), "reinstated departure runs");
        b.cancel(beta5);
        assertTrue(b.onDue(DIM, 2L, 5));
        assertEquals(Outcome.REJECTED_IN_PROGRESS, b.reinstate(beta5));
        assertEquals(Outcome.REJECTED_IN_PROGRESS, b.cancel(beta5));
    }

    @Test
    void predictionsHideOnlyCancelledNotYetConsumed() {
        var b = new CancellationBook();
        assertFalse(b.hidesFromPredictions(DIM, 2L, 5));
        b.cancel(beta5);
        assertTrue(b.hidesFromPredictions(DIM, 2L, 5));
        assertFalse(b.hidesFromPredictions(DIM, 2L, 6));
        b.onDue(DIM, 2L, 5);
        b.onDue(DIM, 2L, -1);
        assertFalse(b.hidesFromPredictions(DIM, 2L, 5));
    }
}
