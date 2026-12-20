package io.github.alexpitcher.railwaylink.gametest;

import com.google.gson.JsonArray;
import io.github.alexpitcher.railwaylink.mtr.MtrNetwork;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.core.operator.Role;
import io.github.alexpitcher.railwaylink.dashboard.DashboardService;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * The Railway Administration dashboard's server side on real MTR data, viewed and operated as three different people: a train
 * operator, the station operator that holds an agreement over a visiting service, and a server admin.
 */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class DashboardGameTests {

    private static JsonObject req(String json) { return JsonParser.parseString(json).getAsJsonObject(); }

    private static JsonObject operatorOf(JsonObject snap, String id) {
        for (var e : snap.getAsJsonArray("operators")) if (e.getAsJsonObject().get("id").getAsString().equals(id)) return e.getAsJsonObject();
        return null;
    }

    @GameTest(template = "empty", timeoutTicks = 800_000)
    public static void dashboardShowsOnlyWhatTheViewerMaySeeAndActsWithTheSameChecks(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var reg = ServerState.operators();
            String dim = f.sim.dimension, opa = "dba" + f.suffixDigits(), opb = "dbb" + f.suffixDigits();
            UUID alice = UUID.nameUUIDFromBytes("db-alice".getBytes()), bob = UUID.nameUUIDFromBytes("db-bob".getBytes());
            var alpha = f.sim.depots.stream().filter(d -> d.getName().equals(f.alphaDepot)).findFirst().orElseThrow();
            var station = f.sim.stations.stream().filter(s -> s.getName().equals(f.stationA)).findFirst().orElseThrow();
            reg.create("t", opa, "Alpha Rail", 0); reg.create("t", opb, "Station Co", 0);
            reg.setMember("t", opa, alice, Role.ADMIN, 0);
            reg.setMember("t", opb, bob, Role.DISPATCHER, 0);
            reg.assign("t", opa, new AssetRef(AssetRef.Kind.DEPOT, dim, alpha.getId()), 0);
            reg.assign("t", opb, new AssetRef(AssetRef.Kind.STATION, dim, station.getId()), 0);
            var ag = reg.grantHold("t", opa, opb, new AssetRef(AssetRef.Kind.STATION, dim, station.getId()), 0, 0);
            var va = new DashboardService.Viewer(alice, alice.toString(), false, dim);
            var vb = new DashboardService.Viewer(bob, bob.toString(), false, dim);
            // 0e. the control-room console shows only its company's real data and only staff may sit at it
            {
                var view = io.github.alexpitcher.railwaylink.console.RailwayConsole.preview(new DashboardService.Viewer(alice, "c", false, dim, opa), "013");
                if (!view.getString("authority").equals("Alpha Rail") || view.getList("deps", 10).isEmpty() || view.getList("depots", 10).size() != 1) { h.fail("console should show Alpha's depot and departures: " + view); return; }
                if (view.getCompound("map").getList("pins", 10).isEmpty()) { h.fail("console map should pin the company assets: " + view); return; }
                if (view.toString().contains("Station Co")) { h.fail("console leaked another company: " + view); return; }
                if (!io.github.alexpitcher.railwaylink.console.RailwayConsole.mayUse(alice, false, opa, "") || io.github.alexpitcher.railwaylink.console.RailwayConsole.mayUse(bob, false, opa, "")
                        || !io.github.alexpitcher.railwaylink.console.RailwayConsole.mayUse(bob, true, opa, "") || io.github.alexpitcher.railwaylink.console.RailwayConsole.mayUse(alice, false, opa, "wrong-uid")) { h.fail("console access: staff and server admins only, uid must match"); return; }
            }
            var vadmin = new DashboardService.Viewer(new UUID(0, 0), "console", true, dim);
            // 0d. one decision takes a route with the depots and stations it needs; assign-all takes the rest; both are administrator-only
            {
                var aa = new JsonObject();
                aa.addProperty("type", "asset_adopt_all"); aa.addProperty("operator", opb);
                if (DashboardService.act(va, aa).get("ok").getAsBoolean()) { h.fail("a non-admin must not adopt everything"); return; }
                var rel = MtrNetwork.relatedToRoute(dim, f.alphaRoute.getId());
                if (rel.stream().noneMatch(r -> r.kind() == AssetRef.Kind.DEPOT) || rel.stream().noneMatch(r -> r.kind() == AssetRef.Kind.STATION)) { h.fail("a route should be related to its depot and stations: " + rel); return; }
            }
            // 0c. withdraw names the actual vehicle and stable siding id: a stale or invented identity is refused, never retargeted
            {
                var dj = operatorOf(DashboardService.snapshot(va), opa).getAsJsonArray("depots").get(0).getAsJsonObject();
                JsonObject tr = dj.getAsJsonArray("trains").get(0).getAsJsonObject();
                var bad = new JsonObject();
                bad.addProperty("type", "withdraw"); bad.addProperty("depot", dj.get("hex").getAsString()); bad.addProperty("sid", tr.get("sid").getAsString()); bad.addProperty("vid", "deadbeefdeadbeef");
                if (DashboardService.act(va, bad).get("ok").getAsBoolean()) { h.fail("an unknown vehicle id must not be withdrawn"); return; }
                var wrongSiding = bad.deepCopy(); wrongSiding.addProperty("sid", "1"); wrongSiding.addProperty("vid", tr.get("vid").getAsString());
                if (DashboardService.act(va, wrongSiding).get("ok").getAsBoolean()) { h.fail("a vehicle id on the wrong siding must not be withdrawn"); return; }
                if (!tr.get("state").getAsString().equals("parked")) {
                    var good = bad.deepCopy(); good.addProperty("vid", tr.get("vid").getAsString());
                    if (!DashboardService.act(va, good).get("ok").getAsBoolean()) { h.fail("the named running vehicle should be withdrawn"); return; }
                }
            }
            // 0b. the partner directory lets Alice (no membership in Station Co) pick it, with its station but nothing private
            {
                var dir = DashboardService.snapshot(va).getAsJsonArray("directory");
                JsonObject bobCo = null;
                for (var e : dir) if (e.getAsJsonObject().get("id").getAsString().equals(opb)) bobCo = e.getAsJsonObject();
                if (bobCo == null || bobCo.getAsJsonArray("stations").size() != 1 || bobCo.has("staff") || bobCo.has("depots")) { h.fail("directory must list the other company with its station and nothing private: " + dir); return; }
                if (DashboardService.snapshot(new DashboardService.Viewer(alice, "c", false, dim, opa)).has("directory")) { h.fail("a bound console gets no directory"); return; }
            }
            // 0. a console bound to one company must not leak another company's identity or offer management, even to a server admin
            {
                var bound = new DashboardService.Viewer(new UUID(0, 0), "console", true, dim, opb);
                var sbd = DashboardService.snapshot(bound);
                for (var e : sbd.getAsJsonObject("map").getAsJsonArray("assets")) {
                    var aj = e.getAsJsonObject();
                    if (aj.has("owner") && !aj.get("owner").getAsString().equals(opb)) { h.fail("bound console leaks another company's ownership: " + aj); return; }
                }
                for (var e : sbd.getAsJsonArray("operators")) if (e.getAsJsonObject().get("canManage").getAsBoolean()) { h.fail("bound console must not offer company management"); return; }
            }

            // 1. the train operator sees its own depot, with real services and vehicles, and nothing of the other company
            var sa = DashboardService.snapshot(va);
            if (sa.getAsJsonArray("operators").size() != 1 || operatorOf(sa, opa) == null) { h.fail("Alice must see exactly her operator: " + sa.getAsJsonArray("operators")); return; }
            var depots = operatorOf(sa, opa).getAsJsonArray("depots");
            if (depots.size() != 1) { h.fail("Alice's operator should list its one depot here: " + depots); return; }
            var d = depots.get(0).getAsJsonObject();
            if (d.get("vehicles").getAsInt() <= 0 || d.getAsJsonArray("services").size() == 0 || d.getAsJsonArray("trains").size() == 0) { h.fail("the depot must show live vehicles, services and trains: " + d); return; }
            if (sa.getAsJsonArray("visiting").size() != 0) { h.fail("Alice has no visiting services"); return; }

            // 2. the station operator sees its station and the visiting service it may hold; not the train operator's own panel
            var sb = DashboardService.snapshot(vb);
            if (operatorOf(sb, opa) != null || operatorOf(sb, opb) == null) { h.fail("Bob must see only his operator"); return; }
            { var pl = operatorOf(sb, opb).getAsJsonArray("stations").get(0).getAsJsonObject().getAsJsonArray("platforms"); if (pl == null || pl.size() != 1 || pl.get(0).getAsJsonObject().getAsJsonArray("routes").size() < 1) { h.fail("station should list its one platform with the routes that stop there: " + pl); return; } }
            if (operatorOf(sb, opb).getAsJsonArray("stations").size() != 1) { h.fail("Bob's operator should list its station"); return; }
            var visiting = sb.getAsJsonArray("visiting");
            if (visiting.size() != 1 || !visiting.get(0).getAsJsonObject().get("via").getAsString().equals(ag.id())) { h.fail("Bob must see Alpha's service under his agreement: " + visiting); return; }
            if (sb.getAsJsonArray("agreements").size() != 1) { h.fail("Bob sees the agreement he is party to"); return; }

            // 3. a server admin sees every operator
            if (DashboardService.snapshot(vadmin).getAsJsonArray("operators").size() < 2) { h.fail("admin must see both operators"); return; }

            // 4. actions: the same checks as the commands
            var first = d.getAsJsonArray("services").get(0).getAsJsonObject();
            int siding = first.get("siding").getAsInt(), index = first.get("index").getAsInt();
            String hex = d.get("hex").getAsString();
            String svc = "{\"type\":\"service\",\"depot\":\"" + hex + "\",\"siding\":" + siding + ",\"index\":%d,\"action\":\"%s\"}";
            java.util.function.BiFunction<Integer, String, String> svcf = (i, a) -> StaleIds.stamped(String.format(svc, i, a), dim, f.alphaSiding.getId(), i);
            if (DashboardService.act(vb, req(svcf.apply(index + 3, "hold").replace("\"due\":", "\"due\":9"))).get("ok").getAsBoolean()) { h.fail("a hold pinned to a different occurrence must be refused as stale"); return; }
            if (!DashboardService.act(vb, req(svcf.apply(index, "hold"))).get("ok").getAsBoolean()) { h.fail("Bob should hold under the agreement"); return; }
            if (DashboardService.act(vb, req(svcf.apply(index + 1, "cancel"))).get("ok").getAsBoolean()) { h.fail("cancel is not delegated to the station operator"); return; }
            if (!DashboardService.act(va, req(svcf.apply(index + 2, "cancel"))).get("ok").getAsBoolean()) { h.fail("Alice should cancel her own service"); return; }
            var after = operatorOf(DashboardService.snapshot(va), opa).getAsJsonArray("depots").get(0).getAsJsonObject().getAsJsonArray("services");
            int named = 0;
            for (var sv : after) { var so = sv.getAsJsonObject(); if (!so.has("route")) continue; named++;
                if (f.sim.routes.stream().noneMatch(r -> r.getName().equals(so.get("route").getAsString()))) { h.fail("a departure's route must be a real MTR route's name: " + so); return; } }
            if (named == 0 && f.sim.depots.stream().anyMatch(dd -> dd.routes.size() == 1 && dd.getName().equals(operatorOf(DashboardService.snapshot(va), opa).getAsJsonArray("depots").get(0).getAsJsonObject().get("name").getAsString()))) { h.fail("a depot with a single route names it on its departures"); return; }
            java.util.Map<Integer, String> states = new java.util.HashMap<>();
            for (var s : after) states.put(s.getAsJsonObject().get("index").getAsInt(), s.getAsJsonObject().get("state").getAsString());
            if (!"hold-pending".equals(states.get(index)) && !"hold-held".equals(states.get(index))) { h.fail("snapshot must show the hold: " + states); return; }
            if (!"cancelled".equals(states.get(index + 2)) && states.containsKey(index + 2)) { h.fail("snapshot must show the cancellation: " + states); return; }
            for (var s : after) { var sj = s.getAsJsonObject(); if (sj.get("index").getAsInt() == index + 2 && "cancelled".equals(sj.get("state").getAsString()) && !sj.has("confirmed")) { h.fail("a cancelled service says whether MTR has applied the cancellation yet or it is only requested: " + sj); return; } }
            if (!DashboardService.act(vb, req(svcf.apply(index, "release"))).get("ok").getAsBoolean()) { h.fail("Bob should release what he held"); return; }

            String withdrawReq = "{\"type\":\"withdraw\",\"depot\":\"" + hex + "\",\"siding\":1,\"index\":%d}";
            java.util.function.Function<Integer, String> wd = i -> StaleIds.stamped(String.format(withdrawReq, i), dim, f.alphaSiding.getId(), i);
            if (DashboardService.act(vb, req(wd.apply(0))).get("ok").getAsBoolean()) { h.fail("the station operator may not withdraw trains of the visiting depot"); return; }
            if (DashboardService.act(va, req(wd.apply(987654))).get("ok").getAsBoolean()) { h.fail("withdrawing a train that does not exist must be refused"); return; }
            String clear = "{\"type\":\"depot\",\"op\":\"clear\",\"depot\":\"" + hex + "\"}";
            if (DashboardService.act(vb, req(clear)).get("ok").getAsBoolean()) { h.fail("the station operator may not clear the visiting depot"); return; }
            String dwellReq = "{\"type\":\"dwell\",\"station\":\"" + station.getHexId() + "\",\"seconds\":%d}";
            if (DashboardService.act(va, req(String.format(dwellReq, 33))).get("ok").getAsBoolean()) { h.fail("a train operator may not set a station's dwell"); return; }
            if (DashboardService.act(vb, req(String.format(dwellReq, 0))).get("ok").getAsBoolean()) { h.fail("dwell outside 1-600 s must be refused"); return; }
            var dwellRes = DashboardService.act(vb, req(String.format(dwellReq, 33)));
            if (!dwellRes.get("ok").getAsBoolean()) { h.fail("the station operator sets dwell: " + dwellRes); return; }
            if (DashboardService.act(va, req("{\"type\":\"nonsense\"}")).get("ok").getAsBoolean() || DashboardService.act(va, req("{}")).get("ok").getAsBoolean()) { h.fail("unknown or malformed requests must be refused"); return; }
            h.runAfterDelay(40, () -> {
                var dw = operatorOf(DashboardService.snapshot(vb), opb).getAsJsonArray("stations").get(0).getAsJsonObject().get("dwellSeconds").getAsLong();
                if (dw != 33) { h.fail("the snapshot should show the new dwell time 33, was " + dw); return; }
                if (!DashboardService.act(va, req(clear)).get("ok").getAsBoolean()) { h.fail("Alice should clear her own depot"); return; }
                long refused = reg.audit().stream().filter(e -> e.action().equals("denied") && e.actor().equals(bob.toString())).count();
                if (refused < 2) { h.fail("Bob's refused attempts must be audited, found " + refused); return; }
                h.succeed();
            });
        });
    }

    /** The packet handler's reply: only a player standing at a placed block gets a snapshot, and requests are acted on as that player. */
    @GameTest(template = "empty", timeoutTicks = 400)
    public static void dashboardRepliesOnlyToPlayersAtTheBlock(GameTestHelper h) {
        var level = h.getLevel();
        var rel = new net.minecraft.core.BlockPos(1, 2, 1);
        h.setBlock(rel, io.github.alexpitcher.railwaylink.Content.RAILWAY_ADMIN.get());
        var abs = h.absolutePos(rel);
        var player = net.minecraftforge.common.util.FakePlayerFactory.get(level, new com.mojang.authlib.GameProfile(UUID.nameUUIDFromBytes("db-net".getBytes()), "db_net"));
        player.setPos(abs.getX() + 0.5, abs.getY() + 1, abs.getZ() + 0.5);
        var ok = io.github.alexpitcher.railwaylink.network.DashboardNet.reply(player, abs, "{\"type\":\"refresh\"}", true);
        if (!ok.has("snapshot") || !ok.get("open").getAsBoolean() || ok.has("result")) { h.fail("a player at the block gets a snapshot and no action result: " + ok); return; }
        var bad = io.github.alexpitcher.railwaylink.network.DashboardNet.reply(player, abs, "{\"type\":\"service\"", false);
        if (!bad.has("result") || bad.getAsJsonObject("result").get("ok").getAsBoolean()) { h.fail("malformed JSON must be refused, not crash: " + bad); return; }
        var denied = io.github.alexpitcher.railwaylink.network.DashboardNet.reply(player, abs, "{\"type\":\"depot\",\"op\":\"clear\",\"depot\":\"1\"}", false);
        if (denied.getAsJsonObject("result").get("ok").getAsBoolean()) { h.fail("an unaffiliated player must not operate a depot"); return; }
        player.setPos(abs.getX() + 40, abs.getY() + 1, abs.getZ() + 0.5);
        var far = io.github.alexpitcher.railwaylink.network.DashboardNet.reply(player, abs, "{\"type\":\"refresh\"}", true);
        if (!far.has("error") || far.has("snapshot")) { h.fail("a player out of reach gets nothing: " + far); return; }
        h.succeed();
    }

    /** A workstation shows and acts for its one operator only, even for a player who is staff of two operators; outsiders and unbound ones get nothing. */
    @GameTest(template = "empty", timeoutTicks = 800_000)
    public static void workstationIsScopedToItsOperator(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var level = h.getLevel();
            var reg = ServerState.operators();
            String dim = f.sim.dimension, opa = "wsa" + f.suffixDigits(), opb = "wsb" + f.suffixDigits();
            var both = net.minecraftforge.common.util.FakePlayerFactory.get(level, new com.mojang.authlib.GameProfile(UUID.nameUUIDFromBytes("ws-both".getBytes()), "ws_both"));
            var outsider = net.minecraftforge.common.util.FakePlayerFactory.get(level, new com.mojang.authlib.GameProfile(UUID.nameUUIDFromBytes("ws-out".getBytes()), "ws_out"));
            var alpha = f.sim.depots.stream().filter(d -> d.getName().equals(f.alphaDepot)).findFirst().orElseThrow();
            var beta = f.sim.depots.stream().filter(d -> d.getName().equals(f.betaDepot)).findFirst().orElseThrow();
            reg.create("t", opa, "Alpha Rail", 0); reg.create("t", opb, "Beta Rail", 0);
            reg.setMember("t", opa, both.getUUID(), Role.DISPATCHER, 0);
            reg.setMember("t", opb, both.getUUID(), Role.DISPATCHER, 0);
            reg.assign("t", opa, new AssetRef(AssetRef.Kind.DEPOT, dim, alpha.getId()), 0);
            reg.assign("t", opb, new AssetRef(AssetRef.Kind.DEPOT, dim, beta.getId()), 0);
            var rel = new net.minecraft.core.BlockPos(1, 2, 1);
            h.setBlock(rel, io.github.alexpitcher.railwaylink.Content.RAILWAY_WORKSTATION.get());
            var abs = h.absolutePos(rel);
            for (var p : new net.minecraft.server.level.ServerPlayer[] {both, outsider}) p.setPos(abs.getX() + 0.5, abs.getY() + 1, abs.getZ() + 0.5);
            var net = io.github.alexpitcher.railwaylink.network.DashboardNet.class;
            var refresh = "{\"type\":\"refresh\"}";
            var unbound = io.github.alexpitcher.railwaylink.network.DashboardNet.reply(both, abs, refresh, true);
            if (!unbound.has("error") || unbound.has("snapshot")) { h.fail("an unbound workstation must show nothing: " + unbound); return; }
            var be = (io.github.alexpitcher.railwaylink.block.WorkstationBlockEntity) level.getBlockEntity(abs);
            be.bind(opa);
            var shown = io.github.alexpitcher.railwaylink.network.DashboardNet.reply(both, abs, refresh, true);
            if (!shown.has("snapshot") || shown.getAsJsonObject("snapshot").getAsJsonArray("operators").size() != 1
                    || !shown.getAsJsonObject("snapshot").getAsJsonArray("operators").get(0).getAsJsonObject().get("id").getAsString().equals(opa)) { h.fail("a bound workstation shows only its operator: " + shown); return; }
            var out = io.github.alexpitcher.railwaylink.network.DashboardNet.reply(outsider, abs, refresh, true);
            if (!out.has("error") || out.has("snapshot")) { h.fail("a non-member must be refused: " + out); return; }
            String clearBeta = "{\"type\":\"depot\",\"op\":\"clear\",\"depot\":\"" + beta.getHexId() + "\"}";
            var cross = io.github.alexpitcher.railwaylink.network.DashboardNet.reply(both, abs, clearBeta, false);
            if (cross.getAsJsonObject("result").get("ok").getAsBoolean()) { h.fail("a workstation of Alpha must not act on Beta's depot, even for staff of both: " + cross); return; }
            if (!DashboardService.act(new DashboardService.Viewer(both.getUUID(), both.getUUID().toString(), false, dim), req(clearBeta)).get("ok").getAsBoolean()) { h.fail("the same player may clear Beta from an unscoped console"); return; }
            var tag = be.saveWithFullMetadata();
            if (!opa.equals(tag.getString("operator"))) { h.fail("the binding must be saved with the block"); return; }
            be.load(new net.minecraft.nbt.CompoundTag());
            if (be.operator() != null) { h.fail("a block entity with no saved binding is unbound"); return; }
            be.load(tag);
            if (!opa.equals(be.operator())) { h.fail("the binding must load back"); return; }
            h.succeed();
        });
    }

    /** One rule for what a hold agreement covers, shared by the snapshot and the action: right dimension, current owners, services that really call. */
    @GameTest(template = "empty", timeoutTicks = 800_000)
    public static void holdAgreementsAreRecheckedAgainstCurrentOwnershipAndDimension(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var reg = ServerState.operators();
            String dim = f.sim.dimension, opa = "hca" + f.suffixDigits(), opb = "hcb" + f.suffixDigits();
            UUID bob = UUID.nameUUIDFromBytes("hc-bob".getBytes());
            var alpha = f.sim.depots.stream().filter(d -> d.getName().equals(f.alphaDepot)).findFirst().orElseThrow();
            var station = f.sim.stations.stream().filter(s -> s.getName().equals(f.stationA)).findFirst().orElseThrow();
            var depotRef = new AssetRef(AssetRef.Kind.DEPOT, dim, alpha.getId());
            var stationRef = new AssetRef(AssetRef.Kind.STATION, dim, station.getId());
            reg.create("t", opa, "Alpha Rail", 0); reg.create("t", opb, "Station Co", 0);
            reg.setMember("t", opb, bob, Role.DISPATCHER, 0);
            reg.assign("t", opa, depotRef, 0);
            reg.assign("t", opb, stationRef, 0);
            var gid = reg.grantHold("t", opa, opb, stationRef, 0, 0).id();
            var ag = reg.agreements().stream().filter(x -> x.id().equals(gid)).findFirst().orElseThrow();
            long now = System.currentTimeMillis();
            var bobActor = new io.github.alexpitcher.railwaylink.mtr.ServiceActions.Actor(bob, bob.toString(), false);
            var act = io.github.alexpitcher.railwaylink.mtr.ServiceActions.Action.HOLD;
            if (!io.github.alexpitcher.railwaylink.mtr.ServiceActions.covers(ag, depotRef, dim, now)) { h.fail("a live agreement over a depot whose services call at the station covers it"); return; }
            if (!io.github.alexpitcher.railwaylink.mtr.ServiceActions.permitted(act, bobActor, depotRef, dim)) { h.fail("the station operator may hold"); return; }
            if (io.github.alexpitcher.railwaylink.mtr.ServiceActions.covers(ag, depotRef, "minecraft/the_nether", now)) { h.fail("the same numeric ids in another dimension are not covered"); return; }
            if (io.github.alexpitcher.railwaylink.mtr.ServiceActions.permitted(act, bobActor, new AssetRef(AssetRef.Kind.DEPOT, "minecraft/the_nether", alpha.getId()), "minecraft/the_nether")) { h.fail("a depot in another dimension is not authorised by an overworld agreement"); return; }
            reg.unassign("t", opb, stationRef, 0);
            if (io.github.alexpitcher.railwaylink.mtr.ServiceActions.covers(ag, depotRef, dim, now) || io.github.alexpitcher.railwaylink.mtr.ServiceActions.permitted(act, bobActor, depotRef, dim)) { h.fail("a station the grantee no longer owns must not authorise"); return; }
            var snap = DashboardService.snapshot(new DashboardService.Viewer(bob, bob.toString(), false, dim));
            if (snap.getAsJsonArray("visiting").size() != 0) { h.fail("the snapshot must use the same rule: " + snap.getAsJsonArray("visiting")); return; }
            h.succeed();
        });
    }
}
