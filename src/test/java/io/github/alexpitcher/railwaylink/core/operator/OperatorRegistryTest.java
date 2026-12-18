package io.github.alexpitcher.railwaylink.core.operator;

import static org.junit.jupiter.api.Assertions.*;

import io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry.Result;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OperatorRegistryTest {
    static final String OVERWORLD = "minecraft/overworld";
    static final String NETHER = "minecraft/the_nether";
    final UUID alice = UUID.randomUUID(), bob = UUID.randomUUID(), eve = UUID.randomUUID();
    final AssetRef depot = new AssetRef(AssetRef.Kind.DEPOT, OVERWORLD, 42);

    OperatorRegistry two() {
        var r = new OperatorRegistry();
        assertEquals(Result.OK, r.create("console", "alpha", "Alpha Rail", 1));
        assertEquals(Result.OK, r.create("console", "beta", "Beta Metro", 2));
        r.setMember("console", "alpha", alice, Role.ADMIN, 3);
        r.setMember("console", "beta", bob, Role.DISPATCHER, 4);
        return r;
    }

    @Test void idsAreValidatedAndUnique() {
        var r = two();
        assertEquals(Result.ALREADY_EXISTS, r.create("console", "alpha", "x", 5));
        assertEquals(Result.INVALID_ID, r.create("console", "Bad Id!", "x", 5));
        assertEquals(Result.INVALID_ID, r.create("console", "ok", " ", 5));
    }

    @Test void anAssetBelongsToOneOperatorOnly() {
        var r = two();
        assertEquals(Result.OK, r.assign("console", "alpha", depot, 5));
        assertEquals(Result.OK, r.assign("console", "alpha", depot, 6), "re-assigning to the same owner is idempotent");
        assertEquals(Result.ASSET_OWNED_BY_OTHER, r.assign("console", "beta", depot, 7));
        assertEquals("alpha", r.ownerOf(depot).orElseThrow().id());
    }

    @Test void sameMtrIdInAnotherDimensionIsADifferentAsset() {
        var r = two();
        r.assign("console", "alpha", depot, 5);
        assertEquals(Result.OK, r.assign("console", "beta", new AssetRef(AssetRef.Kind.DEPOT, NETHER, 42), 6));
    }

    @Test void onlyMembersOfTheOwnerMayControl() {
        var r = two();
        r.assign("console", "alpha", depot, 5);
        assertTrue(r.canControl(alice, false, depot));
        assertFalse(r.canControl(bob, false, depot), "member of another operator");
        assertFalse(r.canControl(eve, false, depot), "stranger");
        assertTrue(r.canControl(eve, true, depot), "server admin bypass");
    }

    @Test void unownedAssetsAreServerAdminOnly() {
        var r = two();
        assertFalse(r.canControl(alice, false, depot));
        assertTrue(r.canControl(alice, true, depot));
    }

    @Test void dispatchersControlButCannotManage() {
        var r = two();
        assertFalse(r.canManage(bob, false, "beta"));
        assertTrue(r.canManage(alice, false, "alpha"));
        assertFalse(r.canManage(alice, false, "beta"));
        assertTrue(r.canManage(eve, true, "beta"));
    }

    @Test void theLastAdminCannotBeRemovedOrDemoted() {
        var r = two();
        assertEquals(Result.LAST_ADMIN, r.removeMember("console", "alpha", alice, 5));
        assertEquals(Result.LAST_ADMIN, r.setMember("console", "alpha", alice, Role.DISPATCHER, 5));
        r.setMember("console", "alpha", bob, Role.ADMIN, 6);
        assertEquals(Result.OK, r.removeMember("console", "alpha", alice, 7));
    }

    @Test void auditIsBoundedAndRecordsActors() {
        var r = new OperatorRegistry();
        r.create("console", "alpha", "A", 1);
        for (int i = 0; i < OperatorRegistry.AUDIT_LIMIT + 50; i++) r.assign(alice.toString(), "alpha", new AssetRef(AssetRef.Kind.ROUTE, OVERWORLD, i), i);
        assertEquals(OperatorRegistry.AUDIT_LIMIT, r.audit().size());
        assertEquals(alice.toString(), r.audit().get(0).actor());
    }

    @Test void survivesARestart(@TempDir Path dir) throws Exception {
        var r = two();
        r.assign("console", "alpha", depot, 5);
        r.assign("console", "beta", new AssetRef(AssetRef.Kind.ROUTE, NETHER, 7), 6);
        Path f = dir.resolve("operators.json");
        OperatorStore.save(f, r);

        var back = OperatorStore.load(f);
        assertEquals(2, back.all().size());
        assertEquals("alpha", back.ownerOf(depot).orElseThrow().id());
        assertEquals(Role.ADMIN, back.get("alpha").orElseThrow().members().get(alice));
        assertTrue(back.canControl(bob, false, new AssetRef(AssetRef.Kind.ROUTE, NETHER, 7)));
        assertFalse(back.canControl(bob, false, depot));
        assertEquals(r.audit(), back.audit());
    }

    @Test void aCorruptFileFallsBackToTheLastGoodOne(@TempDir Path dir) throws Exception {
        var r = two();
        Path f = dir.resolve("operators.json");
        OperatorStore.save(f, r);
        r.assign("console", "alpha", depot, 5);
        OperatorStore.save(f, r); // previous good version becomes .bak
        Files.writeString(f, "{ truncated"); // simulate a crash that damaged the live file

        var back = OperatorStore.load(f);
        assertEquals(2, back.all().size(), "backup is used, not an empty registry");
        assertTrue(back.ownerOf(depot).isEmpty(), "the backup predates the assignment");
    }

    @Test void missingFileGivesAnEmptyRegistry(@TempDir Path dir) {
        assertTrue(OperatorStore.load(dir.resolve("nope.json")).all().isEmpty());
    }
}
