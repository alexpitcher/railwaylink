package io.github.alexpitcher.railwaylink.core.guard;

import static org.junit.jupiter.api.Assertions.*;

import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry;
import io.github.alexpitcher.railwaylink.core.operator.Role;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AssetClaimsTest {
    static final String DIM = "minecraft/overworld";
    final OperatorRegistry reg = new OperatorRegistry();
    final UUID solo = UUID.randomUUID(), both = UUID.randomUUID(), none = UUID.randomUUID();

    AssetClaimsTest() {
        reg.create("c", "a", "A", 0); reg.create("c", "b", "B", 0);
        reg.setMember("c", "a", solo, Role.DISPATCHER, 0);
        reg.setMember("c", "a", both, Role.DISPATCHER, 0);
        reg.setMember("c", "b", both, Role.DISPATCHER, 0);
    }

    private static final String UPDATE = "{\"depots\":[{\"id\":10,\"routeIds\":[20]}],\"routes\":[{\"id\":20}],\"stations\":[{\"id\":30}],\"platforms\":[{\"id\":40}]}";

    @Test void carriedListsOnlyTheRequestsOwnDepotsRoutesAndStations() {
        var c = AssetClaims.carried(UPDATE, DIM);
        assertEquals(List.of(new AssetRef(AssetRef.Kind.DEPOT, DIM, 10), new AssetRef(AssetRef.Kind.ROUTE, DIM, 20), new AssetRef(AssetRef.Kind.STATION, DIM, 30)), c);
        assertTrue(AssetClaims.carried("{\"depotIds\":[1]}", DIM).isEmpty(), "a delete carries nothing");
        assertTrue(AssetClaims.carried("garbage", DIM).isEmpty());
    }

    @Test void aMemberOfExactlyOneOperatorClaimsWhatIsNew() {
        var claimed = AssetClaims.claimNew(reg, solo, "s", AssetClaims.carried(UPDATE, DIM), a -> false, 1);
        assertEquals(3, claimed.size());
        for (var a : claimed) assertEquals("a", reg.ownerOf(a).orElseThrow().id());
    }

    @Test void existingOrAlreadyOwnedAssetsAreNotTakenOver() {
        var owned = new AssetRef(AssetRef.Kind.DEPOT, DIM, 10);
        reg.assign("c", "b", owned, 0);
        var claimed = AssetClaims.claimNew(reg, solo, "s", AssetClaims.carried(UPDATE, DIM), a -> a.mtrId() == 20, 1);
        assertEquals(List.of(new AssetRef(AssetRef.Kind.STATION, DIM, 30)), claimed, "depot owned by B and route that exists are left alone");
        assertEquals("b", reg.ownerOf(owned).orElseThrow().id());
    }

    @Test void ambiguousOrOperatorlessCreatorsLeaveAssetsUnassigned() {
        assertTrue(AssetClaims.claimNew(reg, both, "s", AssetClaims.carried(UPDATE, DIM), a -> false, 1).isEmpty());
        assertTrue(AssetClaims.claimNew(reg, none, "s", AssetClaims.carried(UPDATE, DIM), a -> false, 1).isEmpty());
        assertTrue(reg.ownerOf(new AssetRef(AssetRef.Kind.DEPOT, DIM, 10)).isEmpty());
    }
}
