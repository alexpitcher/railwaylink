package io.github.alexpitcher.railwaylink.core.interchange;

import static org.junit.jupiter.api.Assertions.*;

import io.github.alexpitcher.railwaylink.core.operator.*;
import io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry.InterchangeResult;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class InterchangeRegistryTest {
    static final String DIM = "minecraft/overworld";
    final OperatorRegistry reg = new OperatorRegistry();
    final UUID alice = UUID.randomUUID(), bob = UUID.randomUUID(), nobody = UUID.randomUUID();
    final AssetRef s1 = new AssetRef(AssetRef.Kind.STATION, DIM, -1), s2 = new AssetRef(AssetRef.Kind.STATION, DIM, 2), s3 = new AssetRef(AssetRef.Kind.STATION, "minecraft/the_nether", 3);

    InterchangeRegistryTest() {
        reg.create("c", "a", "A", 0);
        reg.create("c", "b", "B", 0);
        reg.setMember("c", "a", alice, Role.ADMIN, 0);
        reg.setMember("c", "b", bob, Role.DISPATCHER, 0);
        reg.assign("c", "a", s1, 0);
        reg.assign("c", "b", s2, 0);
    }

    @Test void anAdministratorOfEitherEndMayLinkAndOthersMayNot() {
        assertEquals(InterchangeResult.DENIED, reg.addInterchange("bob", bob, false, s1, s2, 60, 1), "a dispatcher is not an administrator");
        assertEquals(InterchangeResult.DENIED, reg.addInterchange("x", nobody, false, s1, s2, 60, 1));
        assertEquals(InterchangeResult.OK, reg.addInterchange("alice", alice, false, s1, s2, 60, 1));
        assertEquals(InterchangeResult.DUPLICATE, reg.addInterchange("alice", alice, false, s2, s1, 90, 2), "direction does not matter");
        assertEquals(InterchangeResult.DENIED, reg.removeInterchange("bob", bob, false, s1, s2, 3));
        assertEquals(InterchangeResult.OK, reg.removeInterchange("alice", alice, false, s2, s1, 4));
        assertTrue(reg.interchanges().isEmpty());
    }

    @Test void validatesStationsDimensionsAndWalkTime() {
        assertEquals(InterchangeResult.NOT_A_STATION, reg.addInterchange("srv", null, true, s1, s3, 60, 1), "different dimensions");
        assertEquals(InterchangeResult.NOT_A_STATION, reg.addInterchange("srv", null, true, s1, new AssetRef(AssetRef.Kind.DEPOT, DIM, 9), 60, 1));
        assertEquals(InterchangeResult.BAD_WALK_TIME, reg.addInterchange("srv", null, true, s1, s2, 1, 1));
        assertEquals(InterchangeResult.OK, reg.addInterchange("srv", null, true, s1, s2, OperatorRegistry.MIN_WALK_SECONDS, 1), "a server admin may link anything");
    }

    @Test void interchangesSurviveARestartWithNegativeIds(@TempDir Path dir) throws Exception {
        reg.addInterchange("alice", alice, false, s1, s2, 75, 1);
        OperatorStore.save(dir.resolve("o.json"), reg);
        var back = OperatorStore.load(dir.resolve("o.json"));
        assertEquals(1, back.interchanges().size());
        var i = back.interchanges().get(0);
        assertTrue(i.connects(s1, s2));
        assertEquals(75, i.walkSeconds());
        assertEquals(1, back.interchangesOf(s2).size());
        assertEquals(1, back.interchangeCounter());
        assertEquals(InterchangeResult.OK, back.addInterchange("srv", null, true, s1, new AssetRef(AssetRef.Kind.STATION, DIM, 7), 60, 2));
        assertEquals("ic2", back.interchanges().get(1).id(), "ids keep counting after a restart");
    }
}
