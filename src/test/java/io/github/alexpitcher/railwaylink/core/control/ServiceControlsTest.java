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

    @Test void everyAttemptIsAudited() {
        ServiceControls.cancel(reg, book, "o", owner, false, depot, DIM, 9, 3, 1);
        ServiceControls.cancel(reg, book, "s", stranger, false, depot, DIM, 9, 4, 2);
        var actions = reg.audit().stream().map(e -> e.action()).toList();
        assertTrue(actions.contains("cancel") && actions.contains("denied"));
    }
}
