package io.github.alexpitcher.railwaylink.core.control;

import static org.junit.jupiter.api.Assertions.*;

import io.github.alexpitcher.railwaylink.core.cancel.CancellationBook;
import io.github.alexpitcher.railwaylink.core.control.ServiceControls.Result;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry;
import io.github.alexpitcher.railwaylink.core.operator.Role;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ServiceControlsTest {
    static final String DIM = "minecraft/overworld";
    final UUID owner = UUID.randomUUID(), stranger = UUID.randomUUID();
    final AssetRef depot = new AssetRef(AssetRef.Kind.DEPOT, DIM, 5);
    final CancellationBook book = new CancellationBook();
    final OperatorRegistry reg = new OperatorRegistry();

    ServiceControlsTest() {
        reg.create("c", "alpha", "Alpha", 0);
        reg.setMember("c", "alpha", owner, Role.DISPATCHER, 0);
        reg.assign("c", "alpha", depot, 0);
    }

    @Test void strangerIsRejectedAndNothingChanges() {
        assertEquals(Result.DENIED, ServiceControls.cancel(reg, book, stranger.toString(), stranger, false, depot, DIM, 9, 3, 1));
        assertEquals(0, book.activeCount());
        assertEquals("denied", reg.audit().get(reg.audit().size() - 1).action());
    }

    @Test void ownerCancelsAndReinstatesIdempotently() {
        assertEquals(Result.PENDING, ServiceControls.cancel(reg, book, "o", owner, false, depot, DIM, 9, 3, 1));
        assertEquals(Result.ALREADY_PENDING, ServiceControls.cancel(reg, book, "o", owner, false, depot, DIM, 9, 3, 2));
        assertEquals(Result.REINSTATED, ServiceControls.reinstate(reg, book, "o", owner, false, depot, DIM, 9, 3, 3));
        assertEquals(Result.NOT_CANCELLED, ServiceControls.reinstate(reg, book, "o", owner, false, depot, DIM, 9, 3, 4));
    }

    @Test void serverAdminControlsAnyDepotEvenUnassigned() {
        var other = new AssetRef(AssetRef.Kind.DEPOT, DIM, 77);
        assertEquals(Result.PENDING, ServiceControls.cancel(reg, book, "console", new UUID(0, 0), true, other, DIM, 1, 0, 1));
    }

    final io.github.alexpitcher.railwaylink.core.cancel.HoldBook holds = new io.github.alexpitcher.railwaylink.core.cancel.HoldBook();

    @Test void strangerCannotHoldOrReleaseAndNothingChanges() {
        assertEquals(Result.DENIED, ServiceControls.hold(reg, book, holds, "s", stranger, false, depot, DIM, 9, 3, 1));
        assertEquals(0, holds.activeCount());
        ServiceControls.hold(reg, book, holds, "o", owner, false, depot, DIM, 9, 3, 2);
        assertEquals(Result.DENIED, ServiceControls.release(reg, holds, "s", stranger, false, depot, DIM, 9, 3, 3));
        assertEquals(1, holds.activeCount());
    }

    @Test void ownerHoldsAndReleasesAndCannotHoldACancelledDeparture() {
        assertEquals(Result.HOLD_PENDING, ServiceControls.hold(reg, book, holds, "o", owner, false, depot, DIM, 9, 3, 1));
        assertEquals(Result.ALREADY_HELD, ServiceControls.hold(reg, book, holds, "o", owner, false, depot, DIM, 9, 3, 2));
        assertEquals(Result.HOLD_WITHDRAWN, ServiceControls.release(reg, holds, "o", owner, false, depot, DIM, 9, 3, 3));
        assertEquals(Result.NOT_HELD, ServiceControls.release(reg, holds, "o", owner, false, depot, DIM, 9, 3, 4));
        ServiceControls.cancel(reg, book, "o", owner, false, depot, DIM, 9, 4, 5);
        assertEquals(Result.IS_CANCELLED, ServiceControls.hold(reg, book, holds, "o", owner, false, depot, DIM, 9, 4, 6));
    }

    @Test void everyAttemptIsAudited() {
        ServiceControls.cancel(reg, book, "o", owner, false, depot, DIM, 9, 3, 1);
        ServiceControls.cancel(reg, book, "s", stranger, false, depot, DIM, 9, 4, 2);
        var actions = reg.audit().stream().map(e -> e.action()).toList();
        assertTrue(actions.contains("cancel") && actions.contains("denied"));
    }

    @Test void cancellationWinsOverAHold() {
        var holds = new io.github.alexpitcher.railwaylink.core.cancel.HoldBook();
        var key = new CancellationBook.Key(DIM, 9, 3);
        // a hold that has not fallen due is dropped and the cancellation goes ahead
        assertEquals(Result.HOLD_PENDING, ServiceControls.hold(reg, book, holds, "o", owner, false, depot, DIM, 9, 3, 1));
        assertEquals(Result.PENDING, ServiceControls.cancel(reg, book, holds, "o", owner, false, depot, DIM, 9, 3, 2));
        assertNull(holds.stateOf(key));
        assertEquals(CancellationBook.State.PENDING, book.stateOf(key));
        ServiceControls.reinstate(reg, book, "o", owner, false, depot, DIM, 9, 3, 3);
        // a departure already held is over: the hold goes and nothing is queued against tomorrow's occurrence
        ServiceControls.hold(reg, book, holds, "o", owner, false, depot, DIM, 9, 3, 4);
        holds.onDue(DIM, 9, 3);
        assertEquals(Result.CANCELLED_WHILE_HELD, ServiceControls.cancel(reg, book, holds, "o", owner, false, depot, DIM, 9, 3, 5));
        assertNull(holds.stateOf(key));
        assertNull(book.stateOf(key), "the next occurrence is not cancelled");
        assertEquals(-1, holds.onDue(DIM, 9, -1), "and the cancelled departure is never released later");
        // a stranger cannot use cancel to undo someone else's hold
        ServiceControls.hold(reg, book, holds, "o", owner, false, depot, DIM, 9, 4, 6);
        assertEquals(Result.DENIED, ServiceControls.cancel(reg, book, holds, "s", stranger, false, depot, DIM, 9, 4, 7));
        assertEquals(io.github.alexpitcher.railwaylink.core.cancel.HoldBook.State.PENDING, holds.stateOf(new CancellationBook.Key(DIM, 9, 4)));
    }
}
