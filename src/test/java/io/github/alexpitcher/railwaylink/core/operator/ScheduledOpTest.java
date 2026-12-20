package io.github.alexpitcher.railwaylink.core.operator;

import static org.junit.jupiter.api.Assertions.*;

import io.github.alexpitcher.railwaylink.core.control.OperationControls.DepotOp;
import io.github.alexpitcher.railwaylink.core.operator.ScheduledOp.Status;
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

    @Test void dueOperationsAreAttemptedOnceAndLateOnesAreMissedAndAudited() {
        String id = reg.schedule("alice", alice, depot, DepotOp.DEPLOY, 1000, 0);
        assertTrue(reg.takeDue(999, 500).isEmpty());
        var due = reg.takeDue(1200, 500);
        assertEquals(1, due.size());
        assertEquals(id, due.get(0).id());
        assertEquals(Status.ATTEMPTED, due.get(0).status(), "marked before MTR is asked, so it can be saved first");
        assertTrue(reg.takeDue(1300, 500).isEmpty(), "taken once");
        String late = reg.schedule("alice", alice, depot, DepotOp.CLEAR, 1000, 0);
        assertTrue(reg.takeDue(5000, 500).isEmpty(), "too late: the server was down");
        assertTrue(reg.scheduledHistory().stream().anyMatch(s -> s.id().equals(late) && s.status() == Status.MISSED));
        assertTrue(reg.audit().stream().anyMatch(e -> e.action().equals("missed")));
    }

    @Test void resultsAreRecordedAndTheOutcomeIsAppliedOrFailed() {
        String id = reg.schedule("alice", alice, depot, DepotOp.CLEAR, 10, 0);
        reg.takeDue(10, 500);
        reg.finishScheduled(id, Status.FAILED, "the depot no longer exists", 11);
        var s = reg.scheduledHistory().get(0);
        assertEquals(Status.FAILED, s.status());
        assertEquals("the depot no longer exists", s.result());
        assertTrue(reg.scheduled().isEmpty(), "no longer pending");
    }

    @Test void anAttemptedOperationIsNeverReplayedAfterACrash(@TempDir Path dir) throws Exception {
        String id = reg.schedule("alice", alice, depot, DepotOp.CLEAR, 10, 0);
        reg.takeDue(10, 500);
        OperatorStore.save(dir.resolve("o.json"), reg); // saved after the mark, before MTR was asked; then the process dies
        var back = OperatorStore.load(dir.resolve("o.json"));
        assertEquals(Status.UNKNOWN, back.scheduledHistory().get(0).status(), "it may or may not have happened; it is reported, not repeated");
        assertTrue(back.takeDue(100_000, 10_000_000).isEmpty());
        assertEquals(id, back.scheduledHistory().get(0).id());
    }

    @Test void onlyTheOwnersStaffOrAServerAdminCancelAPendingOperation() {
        String id = reg.schedule("alice", alice, depot, DepotOp.GENERATE, 1000, 0);
        assertFalse(reg.cancelScheduled("bob", bob, false, id, 1));
        assertEquals(1, reg.scheduled().size());
        assertTrue(reg.cancelScheduled("alice", alice, false, id, 2));
        assertTrue(reg.scheduled().isEmpty());
        assertEquals(Status.CANCELLED, reg.scheduledHistory().get(0).status());
    }

    @Test void aDepotThatChangedHandsIsNotOperatedOnByTheOldSchedule() {
        reg.schedule("alice", alice, depot, DepotOp.CLEAR, 1000, 0);
        var s = reg.takeDue(1000, 500).get(0);
        assertNull(reg.refusalFor(s));
        reg.unassign("c", "a", depot, 1);
        reg.assign("c", "b", depot, 2);
        assertNotNull(reg.refusalFor(s));
    }

    @Test void aDeletedAndRecreatedOperatorInheritsNeitherQueuedWorkNorAgreements() {
        reg.schedule("alice", alice, depot, DepotOp.CLEAR, 1000, 0);
        var bStation = new AssetRef(AssetRef.Kind.STATION, DIM, 9);
        reg.assign("c", "b", bStation, 0);
        reg.grantPlatformAccess("c", "b", "a", bStation, 0, 0);
        assertEquals(1, reg.agreements().size());
        reg.delete("admin", "a", 5);
        assertTrue(reg.scheduled().isEmpty(), "queued destructive work dies with its operator");
        assertTrue(reg.agreements().isEmpty(), "and so do the agreements naming it");
        reg.create("c", "a", "A again", 6);
        reg.assign("c", "a", depot, 6);
        assertFalse(reg.mayUsePlatformsAt("a", bStation, 7), "a new operator with the same id has no platform access");
        assertTrue(reg.takeDue(2000, 5000).isEmpty());
        assertTrue(reg.audit().stream().anyMatch(e -> e.action().equals("cleanup")));
    }

    @Test void operatorsHaveNeverReusedIdentities() {
        String first = reg.get("a").orElseThrow().uid();
        reg.delete("x", "a", 1);
        reg.create("c", "a", "A", 2);
        assertNotEquals(first, reg.get("a").orElseThrow().uid());
    }

    @Test void aQueuedOperationOfSomeoneRemovedFromTheCompanyDoesNotRun() {
        reg.schedule("alice", alice, depot, DepotOp.CLEAR, 1000, 0);
        reg.schedule("srv", null, depot, DepotOp.DEPLOY, 1000, 0); // a server admin's: not tied to staffing
        var due = reg.takeDue(1000, 500);
        reg.setMember("c", "a", UUID.randomUUID(), Role.ADMIN, 1);
        reg.removeMember("c", "a", alice, 2);
        assertEquals("its creator is no longer staff of a", reg.refusalFor(due.get(0)));
        assertNull(reg.refusalFor(due.get(1)));
    }

    @Test void schedulesAndIdentitiesSurviveARestart(@TempDir Path dir) throws Exception {
        String id = reg.schedule("alice", alice, depot, DepotOp.DEPLOY, 777, 0);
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
        assertEquals(reg.get("a").orElseThrow().uid(), s.operatorUid());
        assertEquals(alice, s.creator());
        assertTrue(s.creatorWasStaff());
        assertNotEquals(id, back.schedule("alice", alice, depot, DepotOp.CLEAR, 5, 0), "ids keep counting");
    }
}
