package io.github.alexpitcher.railwaylink.gametest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.core.operator.Role;
import io.github.alexpitcher.railwaylink.dashboard.DashboardService;
import io.github.alexpitcher.railwaylink.dashboard.DashboardService.Viewer;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Access works the way railways do: the operator asks, the owner approves or declines, and the result is a time-limited agreement. */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class AccessRequestGameTests {
    private static JsonObject act(Viewer v, String json) { return DashboardService.act(v, JsonParser.parseString(json).getAsJsonObject()); }
    private static boolean ok(JsonObject r) { return r.get("ok").getAsBoolean(); }

    private static JsonObject operatorOf(JsonObject snap, String id) {
        for (var e : snap.getAsJsonArray("operators")) if (e.getAsJsonObject().get("id").getAsString().equals(id)) return e.getAsJsonObject();
        return null;
    }

    /** #176: one player runs both companies. Managing both grants neither access to the other's station; the request is made, approved and then in force. */
    @GameTest(template = "empty", batch = "accessreq", timeoutTicks = 800_000)
    public static void aPlayerWhoManagesBothCompaniesRequestsAndApprovesAccessBetweenThem(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var reg = ServerState.operators();
            String dim = f.sim.dimension, n = f.suffixDigits(), blue = "abl" + n, red = "arr" + n;
            UUID both = UUID.nameUUIDFromBytes(("ar-both" + n).getBytes());
            var station = f.sim.stations.stream().filter(s -> s.getName().equals(f.stationB)).findFirst().orElseThrow();
            var ref = new AssetRef(AssetRef.Kind.STATION, dim, station.getId());
            reg.create("t", blue, "Blue Co", 0); reg.create("t", red, "Red Co", 0);
            reg.setMember("t", blue, both, Role.ADMIN, 0); reg.setMember("t", red, both, Role.ADMIN, 0);
            reg.assign("t", red, ref, 0);
            var v = new Viewer(both, "both", false, dim);
            if (reg.mayUsePlatformsAt(blue, ref, System.currentTimeMillis())) { h.fail("managing both companies must not give Blue the station"); return; }
            if (!ok(act(v, "{\"type\":\"access_request\",\"kind\":\"platform\",\"requester\":\"" + blue + "\",\"station\":\"" + station.getHexId() + "\",\"hours\":168}"))) { h.fail("Blue asks Red for the station"); return; }
            if (reg.mayUsePlatformsAt(blue, ref, System.currentTimeMillis())) { h.fail("asking is not having"); return; }
            var redSnap = operatorOf(DashboardService.snapshot(v), red);
            if (redSnap.getAsJsonArray("requestsIn").size() != 1) { h.fail("Red sees the request waiting for its answer"); return; }
            String id = redSnap.getAsJsonArray("requestsIn").get(0).getAsJsonObject().get("id").getAsString();
            if (!ok(act(v, "{\"type\":\"access_approve\",\"id\":\"" + id + "\"}"))) { h.fail("the same player approves as Red's administrator"); return; }
            if (!reg.mayUsePlatformsAt(blue, ref, System.currentTimeMillis())) { h.fail("after approval Blue may use the station"); return; }
            boolean listed = false;
            for (var e : DashboardService.snapshot(v).getAsJsonArray("agreements")) { var a = e.getAsJsonObject(); listed |= a.get("grantee").getAsString().equals(blue) && a.has("stationHex") && a.get("stationHex").getAsString().equals(station.getHexId()) && a.get("state").getAsString().equals("active"); }
            if (!listed) { h.fail("the dashboard lists the active agreement against the station"); return; }
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "accessreq", timeoutTicks = 800_000)
    public static void anOperatorRequestsAccessAndTheOwnerDecides(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var reg = ServerState.operators();
            String dim = f.sim.dimension, n = f.suffixDigits(), toc = "art" + n, stn = "ars" + n;
            UUID tocAdmin = UUID.nameUUIDFromBytes(("ar-a" + n).getBytes()), tocDisp = UUID.nameUUIDFromBytes(("ar-d" + n).getBytes()), stnAdmin = UUID.nameUUIDFromBytes(("ar-s" + n).getBytes()), stranger = UUID.nameUUIDFromBytes(("ar-x" + n).getBytes());
            var station = f.sim.stations.stream().filter(s -> s.getName().equals(f.stationA)).findFirst().orElseThrow();
            var ref = new AssetRef(AssetRef.Kind.STATION, dim, station.getId());
            reg.create("t", toc, "Train Co", 0); reg.create("t", stn, "Station Co", 0);
            reg.setMember("t", toc, tocAdmin, Role.ADMIN, 0); reg.setMember("t", toc, tocDisp, Role.DISPATCHER, 0); reg.setMember("t", stn, stnAdmin, Role.ADMIN, 0);
            reg.assign("t", stn, ref, 0);
            var vToc = new Viewer(tocAdmin, "a", false, dim); var vDisp = new Viewer(tocDisp, "d", false, dim); var vStn = new Viewer(stnAdmin, "s", false, dim); var vStranger = new Viewer(stranger, "x", false, dim);
            String req = "{\"type\":\"access_request\",\"kind\":\"platform\",\"requester\":\"" + toc + "\",\"station\":\"" + station.getHexId() + "\",\"hours\":24}";
            if (ok(act(vDisp, req))) { h.fail("a dispatcher cannot ask for the company"); return; }
            if (ok(act(vStranger, req))) { h.fail("a stranger cannot ask for the company"); return; }
            if (!ok(act(vToc, req))) { h.fail("the train company's admin asks"); return; }
            if (ok(act(vToc, req))) { h.fail("asking twice is refused"); return; }
            if (reg.mayUsePlatformsAt(toc, ref, System.currentTimeMillis())) { h.fail("asking is not having"); return; }
            var snapStn = operatorOf(DashboardService.snapshot(vStn), stn);
            if (snapStn.getAsJsonArray("requestsIn").size() != 1 || !snapStn.getAsJsonArray("requestsIn").get(0).getAsJsonObject().get("who").getAsString().equals("Train Co")) { h.fail("the owner sees who is asking: " + snapStn); return; }
            if (operatorOf(DashboardService.snapshot(vToc), toc).getAsJsonArray("requestsOut").size() != 1) { h.fail("the asker sees their pending request"); return; }
            String id = snapStn.getAsJsonArray("requestsIn").get(0).getAsJsonObject().get("id").getAsString();
            if (ok(act(vToc, "{\"type\":\"access_approve\",\"id\":\"" + id + "\"}"))) { h.fail("the asker cannot approve their own request"); return; }
            if (ok(act(vStranger, "{\"type\":\"access_approve\",\"id\":\"" + id + "\"}"))) { h.fail("a stranger cannot approve"); return; }
            if (!ok(act(vStn, "{\"type\":\"access_approve\",\"id\":\"" + id + "\"}"))) { h.fail("the owner approves"); return; }
            if (!reg.mayUsePlatformsAt(toc, ref, System.currentTimeMillis())) { h.fail("approval gives access"); return; }
            if (!reg.requests().isEmpty()) { h.fail("the request is closed"); return; }
            if (ok(act(vToc, req))) { h.fail("already has access: nothing to ask"); return; }
            // decline and withdraw leave nothing behind
            reg.agreements().forEach(a -> reg.revokeAgreement("t", a.id(), 0));
            if (!ok(act(vToc, req))) { h.fail("ask again after revocation"); return; }
            String id2 = reg.requests().get(0).id();
            if (!ok(act(vStn, "{\"type\":\"access_decline\",\"id\":\"" + id2 + "\"}"))) { h.fail("the owner declines"); return; }
            if (reg.mayUsePlatformsAt(toc, ref, System.currentTimeMillis())) { h.fail("declined means no access"); return; }
            if (!ok(act(vToc, req))) { h.fail("ask once more"); return; }
            if (!ok(act(vToc, "{\"type\":\"access_withdraw\",\"id\":\"" + reg.requests().get(0).id() + "\"}"))) { h.fail("the asker withdraws"); return; }
            // an unowned station is open to everyone: nothing to ask
            var other = f.sim.stations.stream().filter(s -> s.getName().equals(f.stationB)).findFirst().orElseThrow();
            if (ok(act(vToc, "{\"type\":\"access_request\",\"kind\":\"platform\",\"requester\":\"" + toc + "\",\"station\":\"" + other.getHexId() + "\"}"))) { h.fail("an unowned station needs no request"); return; }
            // #127: a request made in another dimension is neither shown nor answerable from this one, even for a station of the same name
            String nether = "minecraft:the_nether";
            var netherRef = new AssetRef(AssetRef.Kind.STATION, nether, station.getId());   // same id and name as the overworld station
            reg.assign("t", stn, netherRef, 0);
            var there = reg.requestAccess("t", toc, stn, io.github.alexpitcher.railwaylink.core.operator.Agreement.Kind.PLATFORM_ACCESS, netherRef, nether, 24, 0);
            if (there.result() != io.github.alexpitcher.railwaylink.core.operator.OperatorRegistry.RequestResult.OK) { h.fail("set up a request in the nether: " + there.result()); return; }
            String thereId = reg.requests().get(0).id();
            if (operatorOf(DashboardService.snapshot(vStn), stn).getAsJsonArray("requestsIn").size() != 0) { h.fail("a nether request is not listed in the overworld"); return; }
            if (operatorOf(DashboardService.snapshot(vToc), toc).getAsJsonArray("requestsOut").size() != 0) { h.fail("nor for the asker"); return; }
            if (ok(act(vStn, "{\"type\":\"access_approve\",\"id\":\"" + thereId + "\"}")) || ok(act(vStn, "{\"type\":\"access_decline\",\"id\":\"" + thereId + "\"}")) || ok(act(vToc, "{\"type\":\"access_withdraw\",\"id\":\"" + thereId + "\"}"))) { h.fail("a request cannot be answered from another dimension"); return; }
            if (reg.requests().size() != 1) { h.fail("the nether request is untouched"); return; }
            var inNether = new Viewer(stnAdmin, "s", false, nether);
            if (operatorOf(DashboardService.snapshot(inNether), stn).getAsJsonArray("requestsIn").size() != 1) { h.fail("it is listed where it was asked"); return; }
            if (!ok(act(inNether, "{\"type\":\"access_decline\",\"id\":\"" + thereId + "\"}"))) { h.fail("and can be answered there"); return; }
            for (String o : java.util.List.of(toc, stn)) reg.delete("test", o, 0);
            h.succeed();
        });
    }
}
