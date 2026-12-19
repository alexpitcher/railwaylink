package io.github.alexpitcher.railwaylink.core.operator;

import static org.junit.jupiter.api.Assertions.*;

import io.github.alexpitcher.railwaylink.core.control.OperationControls.DepotOp;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ScheduledOpTest {
    static final String DIM = "minecraft/overworld";
    final OperatorRegistry reg = new OperatorRegistry();
    final UUID alice = UUID.randomUUID(), bob = UUID.randomUUID();
    final AssetRef depot = new AssetRef(AssetRef.Kind.DEPOT, DIM, -42);

    ScheduledOpTest() {
        reg.create("c", "a", "A", 0);
        reg.create("c", "b", "B", 0);
        reg.setMember("c", "a", alice, Role.DISPATCHER, 0);
        reg.setMember("c", "b", bob, Role.DISPATCHER, 0);
        reg.assign("c", "a", depot, 0);
    }

    @Test void dueOperationsComeOutOnceAndLateOnesAreDroppedAndAudited() {
        String id = reg.schedule("alice", depot, DepotOp.DEPLOY, 1000, 0);
        assertTrue(reg.takeDue(999, 500).isEmpty());
        var due = reg.takeDue(1200, 500);
        assertEquals(1, due.size());
        assertEquals(id, due.get(0).id());
        assertTrue(reg.takeDue(1300, 500).isEmpty(), "taken once");
        reg.schedule("alice", depot, DepotOp.CLEAR, 1000, 0);
        assertTrue(reg.takeDue(5000, 500).isEmpty(), "too late: the server was down");
        assertTrue(reg.audit().stream().anyMatch(e -> e.action().equals("missed")));
    }

    @Test void onlyTheOwnersStaffOrAServerAdminCancel() {
        String id = reg.schedule("alice", depot, DepotOp.GENERATE, 1000, 0);
        assertFalse(reg.cancelScheduled("bob", bob, false, id, 1));
        assertEquals(1, reg.scheduled().size());
        assertTrue(reg.cancelScheduled("alice", alice, false, id, 2));
        assertTrue(reg.scheduled().isEmpty());
    }

    @Test void aDepotThatChangedHandsIsNotOperatedOnByTheOldSchedule() {
        reg.schedule("alice", depot, DepotOp.CLEAR, 1000, 0);
        var s = reg.takeDue(1000, 500).get(0);
        assertTrue(reg.stillOwnedByScheduler(s));
        reg.unassign("c", "a", depot, 1);
        reg.assign("c", "b", depot, 2);
        assertFalse(reg.stillOwnedByScheduler(s));
    }

    @Test void schedulesSurviveARestart(@TempDir Path dir) throws Exception {
        String id = reg.schedule("alice", depot, DepotOp.DEPLOY, 777, 0);
        Path file = dir.resolve("o.json");
        OperatorStore.save(file, reg);
        var back = OperatorStore.load(file);
        assertEquals(1, back.scheduled().size());
        var s = back.scheduled().get(0);
        assertEquals(id, s.id());
        assertEquals(depot, s.depot());
        assertEquals(DepotOp.DEPLOY, s.op());
        assertEquals(777, s.runAtMillis());
        assertEquals("a", s.operator());
        assertNotEquals(id, back.schedule("alice", depot, DepotOp.CLEAR, 5, 0), "ids keep counting");
    }
}
