package io.github.alexpitcher.railwaylink.core.control;

import static io.github.alexpitcher.railwaylink.core.control.OperationControls.DepotOp;
import static io.github.alexpitcher.railwaylink.core.control.OperationControls.Result.*;
import static org.junit.jupiter.api.Assertions.*;

import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry;
import io.github.alexpitcher.railwaylink.core.operator.Role;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class OperationControlsTest {
    static final String DIM = "minecraft/overworld";
    final AssetRef depot = new AssetRef(AssetRef.Kind.DEPOT, DIM, 1);
    final AssetRef route = new AssetRef(AssetRef.Kind.ROUTE, DIM, 2);
    final AssetRef station = new AssetRef(AssetRef.Kind.STATION, DIM, 3);
    final UUID rail = UUID.randomUUID(), stationStaff = UUID.randomUUID(), nobody = UUID.randomUUID();
    final OperatorRegistry reg = new OperatorRegistry();

    OperationControlsTest() {
        reg.create("t", "rail", "Rail Co", 0);
        reg.create("t", "stn", "Station Co", 0);
        reg.setMember("t", "rail", rail, Role.DISPATCHER, 0);
        reg.setMember("t", "stn", stationStaff, Role.DISPATCHER, 0);
        reg.assign("t", "rail", depot, 0);
        reg.assign("t", "stn", station, 0);
    }

    @Test void onlyTheDepotsOperatorMayGenerateClearOrDeploy() {
        for (DepotOp op : DepotOp.values()) {
            assertEquals(ACCEPTED, OperationControls.depot(reg, "a", rail, false, depot, op, 1), op.name());
            assertEquals(DENIED, OperationControls.depot(reg, "b", stationStaff, false, depot, op, 1), "a station operator may not " + op);
            assertEquals(DENIED, OperationControls.depot(reg, "c", nobody, false, depot, op, 1));
            assertEquals(ACCEPTED, OperationControls.depot(reg, "admin", nobody, true, depot, op, 1), "server admin override");
        }
    }

    @Test void dwellTimeBelongsToTheStationOperatorNotTheTrainOperator() {
        assertEquals(ACCEPTED, OperationControls.dwell(reg, "s", stationStaff, false, station, 45, 1));
        assertEquals(DENIED, OperationControls.dwell(reg, "r", rail, false, station, 45, 1), "a train operator does not control the platform");
        assertEquals(ACCEPTED, OperationControls.dwell(reg, "admin", nobody, true, station, 20, 1));
    }

    @Test void unownedAssetsAreServerAdminOnly() {
        var loose = new AssetRef(AssetRef.Kind.STATION, DIM, 99);
        assertEquals(DENIED, OperationControls.dwell(reg, "s", stationStaff, false, loose, 30, 1));
        assertEquals(ACCEPTED, OperationControls.dwell(reg, "admin", nobody, true, loose, 30, 1));
    }

    @Test void wrongKindsAndOutOfRangeDwellAreInvalidNotJustDenied() {
        assertEquals(INVALID, OperationControls.depot(reg, "a", rail, true, route, DepotOp.CLEAR, 1));
        assertEquals(INVALID, OperationControls.depot(reg, "a", rail, true, station, DepotOp.CLEAR, 1));
        assertEquals(INVALID, OperationControls.dwell(reg, "s", stationStaff, true, depot, 30, 1));
        assertEquals(INVALID, OperationControls.dwell(reg, "s", stationStaff, true, station, 0, 1));
        assertEquals(INVALID, OperationControls.dwell(reg, "s", stationStaff, true, station, 601, 1));
    }

    @Test void everyAttemptIsAuditedAcceptedOrRefused() {
        int before = reg.audit().size();
        OperationControls.depot(reg, "a", rail, false, depot, DepotOp.CLEAR, 5);
        OperationControls.depot(reg, "b", nobody, false, depot, DepotOp.CLEAR, 6);
        var tail = reg.audit().subList(before, reg.audit().size());
        assertEquals("clear", tail.get(0).action());
        assertEquals("denied", tail.get(1).action());
    }
}
