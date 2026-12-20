package io.github.alexpitcher.railwaylink.core.operator;

import static org.junit.jupiter.api.Assertions.*;

import io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry.GrantResult;
import io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry.RequestResult;
import org.junit.jupiter.api.Test;

/** How access works in reality: the operator asks, the owner decides, the result is a time-limited agreement; own assets never need one. */
class AccessRequestTest {
    static final String DIM = "minecraft/overworld";
    final AssetRef station = new AssetRef(AssetRef.Kind.STATION, DIM, 3);
    final OperatorRegistry reg = new OperatorRegistry();

    AccessRequestTest() {
        reg.create("c", "toc", "Train Co", 0);
        reg.create("c", "stn", "Station Co", 0);
        reg.assign("c", "stn", station, 0);
    }

    @Test void approvalCreatesTheAgreementAndClosesTheRequest() {
        var r = reg.requestAccess("a", "toc", "stn", Agreement.Kind.PLATFORM_ACCESS, station, DIM, 24, 1000);
        assertEquals(RequestResult.OK, r.result());
        assertFalse(reg.mayUsePlatformsAt("toc", station, 1000), "asking is not having");
        assertEquals(GrantResult.OK, reg.approveRequest("b", r.id(), -1, 1000).result());
        assertTrue(reg.mayUsePlatformsAt("toc", station, 1000));
        assertFalse(reg.mayUsePlatformsAt("toc", station, 1000 + 25 * 3_600_000L), "it lapses after the requested hours");
        assertTrue(reg.requests().isEmpty());
    }

    @Test void declineAndWithdrawGrantNothing() {
        var r = reg.requestAccess("a", "toc", "stn", Agreement.Kind.PLATFORM_ACCESS, station, DIM, 0, 0);
        assertEquals(RequestResult.OK, reg.closeRequest("b", r.id(), true, 0));
        assertFalse(reg.mayUsePlatformsAt("toc", station, 0));
        assertEquals(RequestResult.UNKNOWN_REQUEST, reg.closeRequest("b", r.id(), true, 0));
    }

    /** A world saved by a version that let companies own track still loads: the rails and track agreements are dropped, everything else is kept. */
    @Test void aWorldSavedWithTrackOwnershipStillLoadsWithoutIt(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        var path = dir.resolve("legacy.json");
        reg.requestAccess("a", "toc", "stn", Agreement.Kind.PLATFORM_ACCESS, station, DIM, 0, 0);
        OperatorStore.save(path, reg);
        var root = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(path)).getAsJsonObject();
        var rail = new com.google.gson.JsonObject(); rail.addProperty("kind", "RAIL"); rail.addProperty("dimension", DIM); rail.addProperty("mtrId", 77L);
        for (var o : root.getAsJsonArray("operators")) if (o.getAsJsonObject().get("id").getAsString().equals("stn")) o.getAsJsonObject().getAsJsonArray("assets").add(rail);
        var ag = new com.google.gson.JsonObject();
        ag.addProperty("id", "ag9"); ag.addProperty("agreementKind", "TRACK_ACCESS"); ag.addProperty("grantor", "stn"); ag.addProperty("grantee", "toc");
        ag.addProperty("kind", "RAIL"); ag.addProperty("dimension", DIM); ag.addProperty("mtrId", 0L); ag.addProperty("expires", 0L); ag.addProperty("revoked", false); ag.addProperty("created", 0L);
        if (!root.has("agreements")) root.add("agreements", new com.google.gson.JsonArray());
        root.getAsJsonArray("agreements").add(ag);
        var rq = new com.google.gson.JsonObject();
        rq.addProperty("id", "rq9"); rq.addProperty("agreementKind", "TRACK_ACCESS"); rq.addProperty("requester", "toc"); rq.addProperty("owner", "stn");
        rq.addProperty("kind", "RAIL"); rq.addProperty("dimension", DIM); rq.addProperty("mtrId", 0L); rq.addProperty("hours", 0); rq.addProperty("created", 0L);
        root.getAsJsonArray("requests").add(rq);
        java.nio.file.Files.writeString(path, root.toString());
        var back = OperatorStore.load(path);
        assertEquals(1, back.get("stn").orElseThrow().assets().size(), "only the station is left; the rail is dropped");
        assertTrue(back.agreements().stream().noneMatch(x -> x.id().equals("ag9")), "the track agreement is dropped");
        assertEquals(1, back.requests().size(), "the platform request survives and the track request is dropped");
    }

    @Test void refusesNonsense() {
        assertEquals(RequestResult.SAME_OPERATOR, reg.requestAccess("a", "stn", "stn", Agreement.Kind.PLATFORM_ACCESS, station, DIM, 0, 0).result());
        assertEquals(RequestResult.UNKNOWN_OPERATOR, reg.requestAccess("a", "nobody", "stn", Agreement.Kind.PLATFORM_ACCESS, station, DIM, 0, 0).result());
        reg.create("c", "other", "Other", 0);
        assertEquals(RequestResult.NOT_OWNED_BY_OWNER, reg.requestAccess("a", "toc", "other", Agreement.Kind.PLATFORM_ACCESS, station, DIM, 0, 0).result());
        assertEquals(RequestResult.BAD_KIND, reg.requestAccess("a", "toc", "stn", Agreement.Kind.HOLD, station, DIM, 0, 0).result());
    }

    @Test void aSecondIdenticalRequestIsNotQueuedAndActiveAccessIsNotRequestedAgain() {
        var first = reg.requestAccess("a", "toc", "stn", Agreement.Kind.PLATFORM_ACCESS, station, DIM, 0, 0);
        var second = reg.requestAccess("a", "toc", "stn", Agreement.Kind.PLATFORM_ACCESS, station, DIM, 0, 0);
        assertEquals(RequestResult.ALREADY_PENDING, second.result());
        assertEquals(first.id(), second.id());
        reg.approveRequest("b", first.id(), 0, 0);
        assertEquals(RequestResult.ALREADY_ACTIVE, reg.requestAccess("a", "toc", "stn", Agreement.Kind.PLATFORM_ACCESS, station, DIM, 0, 1).result());
    }

    @Test void deletingEitherCompanyDropsItsRequests() {
        reg.requestAccess("a", "toc", "stn", Agreement.Kind.PLATFORM_ACCESS, station, DIM, 0, 0);
        reg.delete("a", "toc", 0);
        assertTrue(reg.requests().isEmpty(), "a new company reusing the id must not inherit it");
    }

    @org.junit.jupiter.api.Test void pendingRequestsSurviveARestart(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        var r = reg.requestAccess("a", "toc", "stn", Agreement.Kind.PLATFORM_ACCESS, station, DIM, 48, 5);
        OperatorStore.save(dir.resolve("o.json"), reg);
        var back = OperatorStore.load(dir.resolve("o.json"));
        assertEquals(1, back.requests().size());
        assertEquals(r.id(), back.requests().get(0).id());
        assertEquals(48, back.requests().get(0).hours());
        var other = new AssetRef(AssetRef.Kind.STATION, DIM, 4);
        back.assign("c", "stn", other, 0);
        assertEquals("rq2", back.requestAccess("a", "toc", "stn", Agreement.Kind.PLATFORM_ACCESS, other, DIM, 0, 6).id(), "the counter continues");
    }
}
