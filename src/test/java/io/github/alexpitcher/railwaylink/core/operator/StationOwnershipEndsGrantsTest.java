package io.github.alexpitcher.railwaylink.core.operator;

import static org.junit.jupiter.api.Assertions.*;

import io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry.RequestResult;
import org.junit.jupiter.api.Test;

/** #173: permission given about a station does not outlive the station's owner; a new owner, or the same one again, needs a fresh agreement. */
class StationOwnershipEndsGrantsTest {
    static final String DIM = "minecraft/overworld";
    final OperatorRegistry reg = new OperatorRegistry();
    final AssetRef st = new AssetRef(AssetRef.Kind.STATION, DIM, 1), other = new AssetRef(AssetRef.Kind.STATION, DIM, 2);

    StationOwnershipEndsGrantsTest() {
        for (String id : new String[] {"a", "b", "c"}) reg.create("t", id, id.toUpperCase(), 0);
        reg.assign("t", "a", st, 0);
        reg.assign("t", "a", other, 0);
    }

    @Test void unassigningAStationEndsItsGrantsAndRequestsAndNobodyRegainsThemByReclaiming() {
        reg.grantPlatformAccess("t", "a", "b", st, 0, 0);
        reg.grantPlatformAccess("t", "a", "b", other, 0, 0);
        assertEquals(RequestResult.OK, reg.requestAccess("t", "c", "a", Agreement.Kind.PLATFORM_ACCESS, st, DIM, 24, 0).result());
        assertTrue(reg.mayUsePlatformsAt("b", st, 1));

        reg.unassign("t", "a", st, 2);
        assertTrue(reg.requests().isEmpty(), "the pending request for the station is cancelled");
        var gone = reg.agreements().stream().filter(x -> x.station().equals(st)).findFirst().orElseThrow();
        assertTrue(gone.revoked(), "the grant stays in the list as history, revoked");
        assertTrue(reg.agreements().stream().anyMatch(x -> x.station().equals(other) && !x.revoked()), "agreements about other stations are untouched");
        assertEquals(1, reg.drainEnded().size());
        assertTrue(reg.drainEnded().isEmpty(), "each ended agreement is reported once");
        assertTrue(reg.audit().stream().anyMatch(e -> e.action().equals("revoke") && e.detail().contains(gone.id())), "the audit trail records it");
        assertTrue(reg.audit().stream().anyMatch(e -> e.action().equals("cancel-request")));

        reg.assign("t", "c", st, 3);
        reg.unassign("t", "c", st, 4);
        reg.assign("t", "a", st, 5);
        assertFalse(reg.mayUsePlatformsAt("b", st, 6), "the old grant does not come back when the same company reclaims the station");
        assertTrue(reg.mayUsePlatformsAt("b", other, 6));
        assertEquals(OperatorRegistry.GrantResult.OK, reg.grantPlatformAccess("t", "a", "b", st, 0, 7).result(), "a fresh agreement works");
        assertTrue(reg.mayUsePlatformsAt("b", st, 8));
    }

    @Test void aStationMtrNoLongerHasAlsoEndsItsGrants() {
        reg.grantPlatformAccess("t", "a", "b", st, 0, 0);
        reg.forget("mtr", st, 1);
        assertTrue(reg.agreements().get(0).revoked());
        assertEquals(1, reg.drainEnded().size());
    }

    @Test void holdAgreementsAboutAStationEndToo() {
        reg.create("t", "d", "D", 0);
        reg.assign("t", "d", new AssetRef(AssetRef.Kind.STATION, DIM, 9), 0);
        var hold = reg.grantHold("t", "a", "d", new AssetRef(AssetRef.Kind.STATION, DIM, 9), 0, 0);
        assertEquals(OperatorRegistry.GrantResult.OK, hold.result());
        reg.unassign("t", "d", new AssetRef(AssetRef.Kind.STATION, DIM, 9), 1);
        assertTrue(reg.agreements().stream().allMatch(Agreement::revoked));
    }
}
