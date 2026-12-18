package io.github.alexpitcher.railwaylink.core.track;

import static org.junit.jupiter.api.Assertions.*;

import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry;
import io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry.GrantResult;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TrackAccessTest {
    static final String DIM = "minecraft/overworld";
    final OperatorRegistry reg = new OperatorRegistry();

    TrackAccessTest() {
        reg.create("c", "trains", "Trains", 0);
        reg.create("c", "network", "Network", 0);
        reg.create("c", "third", "Third", 0);
        reg.assign("c", "network", new AssetRef(AssetRef.Kind.RAIL, DIM, 1), 0);
        reg.assign("c", "network", new AssetRef(AssetRef.Kind.RAIL, DIM, 2), 0);
        reg.assign("c", "trains", new AssetRef(AssetRef.Kind.RAIL, DIM, 3), 0);
    }

    @Test void ownTrackUnownedTrackAndOthersTrack() {
        assertTrue(TrackAccess.violations(reg, "trains", DIM, List.of(3L, 99L), 10).isEmpty(), "own and unowned are fine");
        assertEquals(Set.of("network"), TrackAccess.violations(reg, "trains", DIM, List.of(1L, 2L, 3L), 10));
        assertTrue(TrackAccess.violations(reg, null, DIM, List.of(1L), 10).isEmpty(), "an unowned depot is not restricted");
    }

    @Test void trackAccessAgreementOpensItAndRevocationOrExpiryClosesIt() {
        var g = reg.grantTrackAccess("c", "network", "trains", DIM, 1000, 5);
        assertEquals(GrantResult.OK, g.result());
        assertTrue(TrackAccess.violations(reg, "trains", DIM, List.of(1L), 999).isEmpty());
        assertEquals(Set.of("network"), TrackAccess.violations(reg, "trains", DIM, List.of(1L), 1000), "expired");
        assertEquals(Set.of("network"), TrackAccess.violations(reg, "third", DIM, List.of(1L), 10), "it is only for the grantee");
        reg.assign("c", "network", new AssetRef(AssetRef.Kind.RAIL, "minecraft/the_nether", 1), 0);
        assertEquals(Set.of("network"), TrackAccess.violations(reg, "trains", "minecraft/the_nether", List.of(1L), 10), "the agreement covers only its dimension");
        reg.revokeAgreement("c", g.id(), 20);
        assertEquals(Set.of("network"), TrackAccess.violations(reg, "trains", DIM, List.of(1L), 30));
        assertEquals(GrantResult.SAME_OPERATOR, reg.grantTrackAccess("c", "trains", "trains", DIM, 0, 40).result());
    }

    @Test void anyTrackOwnedOnlyOnceRailsAreAssigned() {
        assertTrue(reg.anyTrackOwned());
        assertFalse(new OperatorRegistry().anyTrackOwned());
    }
}
