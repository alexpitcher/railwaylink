package io.github.alexpitcher.railwaylink.core.operator;

import static org.junit.jupiter.api.Assertions.*;

import io.github.alexpitcher.railwaylink.core.cancel.CancellationBook;
import io.github.alexpitcher.railwaylink.core.cancel.HoldBook;
import io.github.alexpitcher.railwaylink.core.control.ServiceControls;
import io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry.GrantResult;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The Phase 3 scenario in miniature: SNCF-style visitor runs into a station owned by someone else. */
class AgreementTest {
    static final String DIM = "minecraft/overworld";
    final AssetRef visitorDepot = new AssetRef(AssetRef.Kind.DEPOT, DIM, 1);
    final AssetRef visitorRoute = new AssetRef(AssetRef.Kind.ROUTE, DIM, 2);
    final AssetRef station = new AssetRef(AssetRef.Kind.STATION, DIM, 3);
    final UUID ollie = UUID.randomUUID(), alex = UUID.randomUUID(), stranger = UUID.randomUUID();
    final OperatorRegistry reg = new OperatorRegistry();

    AgreementTest() {
        reg.create("c", "sncf", "SNCF", 0);
        reg.create("c", "gb", "GB Stations", 0);
        reg.setMember("c", "sncf", ollie, Role.ADMIN, 0);
        reg.setMember("c", "gb", alex, Role.DISPATCHER, 0);
        reg.assign("c", "sncf", visitorDepot, 0);
        reg.assign("c", "gb", station, 0);
    }

    @Test void stationOperatorMayHoldVisitorServiceOnlyThroughAnAgreement() {
        assertTrue(reg.holdAuthority(alex, visitorDepot, 10, s -> true).isEmpty(), "no agreement, no authority");
        var g = reg.grantHold("c", "sncf", "gb", station, 0, 10);
        assertEquals(GrantResult.OK, g.result());
        var via = reg.holdAuthority(alex, visitorDepot, 20, s -> true);
        assertTrue(via.isPresent());
        assertTrue(reg.holdAuthority(stranger, visitorDepot, 20, s -> true).isEmpty(), "only the station operator's staff");
        assertFalse(reg.canControl(alex, false, visitorDepot), "the agreement does not make the grantee the owner");
    }

    @Test void theServiceMustReallyCallAtTheStation() {
        reg.grantHold("c", "sncf", "gb", station, 0, 10);
        assertTrue(reg.holdAuthority(alex, visitorDepot, 20, s -> false).isEmpty());
    }

    @Test void holdAndReleaseAreTheOnlyThingsHanded() {
        var via = reg.grantHold("c", "sncf", "gb", station, 0, 10);
        var a = reg.holdAuthority(alex, visitorDepot, 20, s -> true).orElseThrow();
        var cancels = new CancellationBook();
        var holds = new HoldBook();
        assertEquals(ServiceControls.Result.HOLD_PENDING, ServiceControls.hold(reg, cancels, holds, "alex", alex, false, visitorDepot, DIM, 5, 2, 30, a));
        assertEquals(ServiceControls.Result.DENIED, ServiceControls.cancel(reg, cancels, "alex", alex, false, visitorDepot, DIM, 5, 3, 31), "cancel is not delegated");
        assertEquals(ServiceControls.Result.HOLD_WITHDRAWN, ServiceControls.release(reg, holds, "alex", alex, false, visitorDepot, DIM, 5, 2, 32, a));
        assertTrue(reg.audit().stream().anyMatch(e -> e.action().equals("hold") && e.detail().contains("agreement " + via.id())), "audited with the agreement that authorised it");
    }

    @Test void expiryAndRevocationEndAuthority() {
        reg.grantHold("c", "sncf", "gb", station, 1000, 10);
        assertTrue(reg.holdAuthority(alex, visitorDepot, 999, s -> true).isPresent());
        assertTrue(reg.holdAuthority(alex, visitorDepot, 1000, s -> true).isEmpty(), "expired");
        var g2 = reg.grantHold("c", "sncf", "gb", station, 0, 10);
        assertTrue(reg.holdAuthority(alex, visitorDepot, 50, s -> true).isPresent());
        assertEquals(GrantResult.OK, reg.revokeAgreement("c", g2.id(), 60));
        assertTrue(reg.holdAuthority(alex, visitorDepot, 1500, s -> true).isEmpty(), "first expired, second revoked");
        assertEquals(GrantResult.ALREADY_REVOKED, reg.revokeAgreement("c", g2.id(), 70));
        assertEquals(GrantResult.UNKNOWN_AGREEMENT, reg.revokeAgreement("c", "nope", 70));
    }

    @Test void aStationOperatorCannotBeGrantedAStationItDoesNotOwn() {
        assertEquals(GrantResult.STATION_NOT_OWNED_BY_GRANTEE, reg.grantHold("c", "gb", "sncf", station, 0, 10).result());
        assertEquals(GrantResult.SAME_OPERATOR, reg.grantHold("c", "gb", "gb", station, 0, 10).result());
        assertEquals(GrantResult.NOT_A_STATION, reg.grantHold("c", "sncf", "gb", visitorRoute, 0, 10).result());
        assertEquals(GrantResult.UNKNOWN_OPERATOR, reg.grantHold("c", "sncf", "zz", station, 0, 10).result());
    }

    @Test void losingTheStationEndsTheAuthority() {
        reg.grantHold("c", "sncf", "gb", station, 0, 10);
        reg.unassign("c", "gb", station, 20);
        assertTrue(reg.holdAuthority(alex, visitorDepot, 30, s -> true).isEmpty());
    }

    @Test void agreementsSurviveARestart(@TempDir Path dir) throws Exception {
        var g = reg.grantHold("c", "sncf", "gb", station, 5000, 10);
        var g2 = reg.grantHold("c", "sncf", "gb", station, 0, 11);
        reg.revokeAgreement("c", g2.id(), 12);
        Path file = dir.resolve("operators.json");
        OperatorStore.save(file, reg);
        var back = OperatorStore.load(file);
        assertEquals(2, back.agreements().size());
        assertTrue(back.agreements().get(1).revoked());
        assertEquals(5000, back.agreements().get(0).expiresMillis());
        assertTrue(back.holdAuthority(alex, visitorDepot, 100, s -> true).isPresent());
        var next = back.grantHold("c", "sncf", "gb", station, 0, 200);
        assertNotEquals(g.id(), next.id());
        assertNotEquals(g2.id(), next.id(), "ids are never reused after a restart");
    }

    @Test void oldSaveFilesWithoutAgreementsStillLoad(@TempDir Path dir) throws Exception {
        var plain = new OperatorRegistry();
        plain.create("c", "x", "X", 0);
        Path file = dir.resolve("o.json");
        OperatorStore.save(file, plain);
        String json = java.nio.file.Files.readString(file).replaceAll("(?s),\\s*\"agreements\".*?\\],\\s*\"agreementCounter\":\\s*\\d+", "");
        java.nio.file.Files.writeString(file, json);
        assertFalse(json.contains("agreements"));
        assertEquals(0, OperatorStore.load(file).agreements().size());
    }

    @Test void platformAccessIsGrantedByTheStationOperatorToATrainOperatorAndNotConfusedWithHold() {
        assertFalse(reg.mayUsePlatformsAt("sncf", station, 10), "owned by gb, no agreement");
        assertTrue(reg.mayUsePlatformsAt("gb", station, 10), "the owner may always");
        assertEquals(GrantResult.STATION_NOT_OWNED_BY_GRANTOR, reg.grantPlatformAccess("c", "sncf", "gb", station, 0, 10).result());
        var g = reg.grantPlatformAccess("c", "gb", "sncf", station, 1000, 10);
        assertEquals(GrantResult.OK, g.result());
        assertTrue(reg.mayUsePlatformsAt("sncf", station, 999));
        assertFalse(reg.mayUsePlatformsAt("sncf", station, 1000), "expired");
        assertTrue(reg.holdAuthority(alex, visitorDepot, 20, s -> true).isEmpty(), "platform access does not let the station operator hold trains");
        reg.grantHold("c", "sncf", "gb", station, 0, 11);
        assertFalse(reg.mayUsePlatformsAt("other", station, 20), "a hold agreement does not open the platforms either");
        assertEquals(GrantResult.OK, reg.revokeAgreement("c", g.id(), 30));
        assertFalse(reg.mayUsePlatformsAt("sncf", station, 40));
        assertTrue(reg.mayUsePlatformsAt("anyone", new AssetRef(AssetRef.Kind.STATION, DIM, 77), 40), "unowned stations stay open");
    }

    @Test void agreementKindsSurviveARestart(@TempDir Path dir) throws Exception {
        reg.grantPlatformAccess("c", "gb", "sncf", station, 0, 10);
        reg.grantHold("c", "sncf", "gb", station, 0, 11);
        Path file = dir.resolve("o.json");
        OperatorStore.save(file, reg);
        var back = OperatorStore.load(file);
        assertEquals(Agreement.Kind.PLATFORM_ACCESS, back.agreements().get(0).kind());
        assertEquals(Agreement.Kind.HOLD, back.agreements().get(1).kind());
        assertTrue(back.mayUsePlatformsAt("sncf", station, 20));
    }

    @Test void anAgreementAtOneStationNeverCoversADepotInAnotherDimension() {
        reg.grantHold("c", "sncf", "gb", station, 0, 10);
        var nether = new AssetRef(AssetRef.Kind.DEPOT, "minecraft/the_nether", 1); // same numeric id as the overworld depot
        reg.assign("c", "sncf", nether, 0);
        assertTrue(reg.holdAuthority(alex, nether, 20, s -> true).isEmpty(), "ids are only unique within a dimension");
        assertTrue(reg.holdAuthority(alex, visitorDepot, 20, s -> true).isPresent(), "the overworld depot is still covered");
    }
}
