package io.github.alexpitcher.railwaylink.gametest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.compat.BorderLinkApprovals;
import io.github.alexpitcher.railwaylink.compat.BorderLinkCountries;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.core.operator.Role;
import io.github.alexpitcher.railwaylink.dashboard.AdminActions;
import io.github.alexpitcher.railwaylink.dashboard.DashboardService;
import io.github.alexpitcher.railwaylink.dashboard.DashboardService.Viewer;
import io.github.alexpitcher.railwaylink.mtr.MtrNetwork;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** BorderLink ADR 0016: an international route's country approvals are asked for and shown through the dashboard; RailwayLink never answers them. */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class CountryApprovalGameTests {
    /** Stands in for BorderLink: records what was asked, and lets the test play the country administrators. */
    static final class FakeApprovals implements BorderLinkApprovals.Source {
        final Map<String, String> state = new HashMap<>();   // serviceId|country -> state
        final List<String> asked = new ArrayList<>();
        public boolean available() { return true; }
        public List<BorderLinkApprovals.Approval> approvals(MinecraftServer s, String id) {
            List<BorderLinkApprovals.Approval> out = new ArrayList<>();
            state.forEach((k, v) -> { if (k.startsWith(id + "|")) out.add(new BorderLinkApprovals.Approval(k.substring(id.length() + 1), v, "")); });
            return out;
        }
        public BorderLinkApprovals.Asked request(MinecraftServer s, String id, Collection<String> countries, String by) {
            asked.add(id + " " + countries + " by " + by);
            for (String c : countries) state.putIfAbsent(id + "|" + c, "REQUESTED");
            return new BorderLinkApprovals.Asked(countries.size(), List.of(), List.of());
        }
        public boolean cleared(MinecraftServer s, String id, Collection<String> required) { return !required.isEmpty() && required.stream().allMatch(c -> "APPROVED".equals(state.get(id + "|" + c))); }
    }

    private static JsonObject act(Viewer v, String json) { return DashboardService.act(v, JsonParser.parseString(json).getAsJsonObject()); }

    private static JsonObject routeOf(JsonObject snap, String company, String name) {
        for (var oe : snap.getAsJsonArray("operators")) {
            var o = oe.getAsJsonObject();
            if (!o.get("id").getAsString().equals(company)) continue;
            for (var re : o.getAsJsonArray("routes")) if (re.getAsJsonObject().get("name").getAsString().equals(name)) return re.getAsJsonObject();
        }
        return null;
    }

    @GameTest(template = "empty", batch = "country-approvals", timeoutTicks = 800_000)
    public static void anInternationalRoutesCountryApprovalsAreAskedForAndShown(GameTestHelper h) {
        var server = h.getLevel().getServer();
        AdminActions.SERVER.set(() -> server);
        TwoOperatorFixture.build(h, f -> {
            var fake = new FakeApprovals();
            try {
                String dim = f.sim.dimension, n = f.suffixDigits(), mine = "apm" + n, other = "apo" + n;
                var stops = MtrNetwork.routeStops(dim, f.alphaRoute.getId(), 64);
                int[] first = stops.get(0), last = stops.get(stops.size() - 1);
                BorderLinkCountries.directory(new BorderLinkCountries.Directory() {
                    public boolean available() { return true; }
                    public List<BorderLinkCountries.Country> all(MinecraftServer s) { return List.of(new BorderLinkCountries.Country("uk", "United Kingdom", 1), new BorderLinkCountries.Country("fr", "France", 2)); }
                    public Set<String> administeredBy(ServerPlayer p) { return Set.of(); }
                    @Override public List<BorderLinkCountries.Border> borders(MinecraftServer s, String d, int limit) {
                        // the whole line is inside a country (a part outside every country would make the route "partly unknown" and nothing could be asked)
                        int mx = (first[0] + last[0]) / 2, mz = (first[1] + last[1]) / 2;
                        return List.of(new BorderLinkCountries.Border("uk", Math.min(first[0], mx) - 4, Math.min(first[1], mz) - 4, Math.max(first[0], mx) + 4, Math.max(first[1], mz) + 4),
                                new BorderLinkCountries.Border("fr", Math.min(last[0], mx) - 4, Math.min(last[1], mz) - 4, Math.max(last[0], mx) + 4, Math.max(last[1], mz) + 4));
                    }
                });
                BorderLinkApprovals.source(fake);
                var reg = ServerState.operators();
                UUID boss = new UUID(91, 1), stranger = new UUID(91, 2);
                reg.create("t", mine, "Mine", 0); reg.create("t", other, "Other", 0);
                reg.setMember("t", mine, boss, Role.ADMIN, 0);
                reg.setMember("t", other, stranger, Role.ADMIN, 0);
                reg.assign("t", mine, new AssetRef(AssetRef.Kind.ROUTE, dim, f.alphaRoute.getId()), 0);
                var vBoss = new Viewer(boss, "boss", false, dim);
                var vStranger = new Viewer(stranger, "stranger", false, dim);
                var r = routeOf(DashboardService.snapshot(vBoss), mine, f.alphaRoute.getName());
                if (r == null || !r.has("approvals") || r.getAsJsonArray("approvals").size() != 2) { h.fail("an international route lists each country's approval: " + r); return; }
                for (var e : r.getAsJsonArray("approvals")) if (!e.getAsJsonObject().get("state").getAsString().equals("NOT_ASKED")) { h.fail("nothing is asked until someone asks: " + r); return; }
                if (r.get("cleared").getAsBoolean() || !r.get("canRequestApproval").getAsBoolean()) { h.fail("not cleared, and its company may ask: " + r); return; }
                String req = "{\"type\":\"route_request_approval\",\"a\":\"" + f.alphaRoute.getHexId() + "\"}";
                if (act(vStranger, req).get("ok").getAsBoolean() || !fake.asked.isEmpty()) { h.fail("another company cannot ask for this route's approvals"); return; }
                var asked = act(vBoss, req);
                if (!asked.get("ok").getAsBoolean() || fake.asked.size() != 1 || !fake.asked.get(0).contains("[uk, fr]")) { h.fail("the company asks every country on the route, in order: " + asked + " " + fake.asked); return; }
                r = routeOf(DashboardService.snapshot(vBoss), mine, f.alphaRoute.getName());
                for (var e : r.getAsJsonArray("approvals")) if (!e.getAsJsonObject().get("state").getAsString().equals("REQUESTED")) { h.fail("asked countries show as waiting: " + r); return; }
                if (r.get("cleared").getAsBoolean()) { h.fail("asked is not approved"); return; }
                String service = "railwaylink:" + dim + ":route:" + f.alphaRoute.getId();
                fake.state.put(service + "|uk", "APPROVED");
                if (routeOf(DashboardService.snapshot(vBoss), mine, f.alphaRoute.getName()).get("cleared").getAsBoolean()) { h.fail("one of two countries approved is not cleared"); return; }
                fake.state.put(service + "|fr", "APPROVED");
                if (!routeOf(DashboardService.snapshot(vBoss), mine, f.alphaRoute.getName()).get("cleared").getAsBoolean()) { h.fail("every country approved is cleared"); return; }
                // enforcement (on by default): the depot runs only this route, so its departures wait for every country
                fake.state.put(service + "|fr", "REQUESTED");
                if (!io.github.alexpitcher.railwaylink.mtr.NoticeDelivery.ENFORCE_APPROVALS.get()) { h.fail("enforcement is on by default"); return; }
                io.github.alexpitcher.railwaylink.mtr.BorderEnforcement.refresh(server);
                if (!io.github.alexpitcher.railwaylink.mtr.BorderEnforcement.blocked(dim, f.alphaSiding.getId()) || !io.github.alexpitcher.railwaylink.mtr.BorderEnforcement.routeBlocked(dim, f.alphaRoute.getId())) { h.fail("an uncleared international route's depot is blocked"); return; }
                if (io.github.alexpitcher.railwaylink.mtr.SidingHooks.filterDue(f.alphaSiding, 0) != -1) { h.fail("a blocked siding's due departure is not run"); return; }
                if (!io.github.alexpitcher.railwaylink.mtr.BorderEnforcement.blocked(dim, f.betaSiding.getId())) { h.fail("the other route here also crosses the border and has no approval, so it is blocked too"); return; }
                var blockedView = routeOf(DashboardService.snapshot(vBoss), mine, f.alphaRoute.getName());
                if (!blockedView.get("blocked").getAsBoolean()) { h.fail("the dashboard says its departures are held back: " + blockedView); return; }
                io.github.alexpitcher.railwaylink.mtr.NoticeDelivery.ENFORCE_APPROVALS.set(false);
                try {
                    io.github.alexpitcher.railwaylink.mtr.BorderEnforcement.refresh(server);
                    if (io.github.alexpitcher.railwaylink.mtr.BorderEnforcement.blocked(dim, f.alphaSiding.getId()) || io.github.alexpitcher.railwaylink.mtr.SidingHooks.filterDue(f.alphaSiding, 0) != 0) { h.fail("with enforcement off nothing is stopped"); return; }
                } finally { io.github.alexpitcher.railwaylink.mtr.NoticeDelivery.ENFORCE_APPROVALS.set(true); }
                fake.state.put(service + "|fr", "APPROVED");
                io.github.alexpitcher.railwaylink.mtr.BorderEnforcement.refresh(server);
                if (io.github.alexpitcher.railwaylink.mtr.BorderEnforcement.blocked(dim, f.alphaSiding.getId()) || io.github.alexpitcher.railwaylink.mtr.SidingHooks.filterDue(f.alphaSiding, 0) != 0) { h.fail("once every country has approved, departures run"); return; }
                var seen = routeOf(DashboardService.snapshot(vStranger), mine, f.alphaRoute.getName());
                if (seen != null && seen.has("canRequestApproval") && seen.get("canRequestApproval").getAsBoolean()) { h.fail("a stranger is not offered the button"); return; }
                h.succeed();
            } finally {
                io.github.alexpitcher.railwaylink.mtr.BorderEnforcement.reset();
                BorderLinkApprovals.reset();
                BorderLinkCountries.reset();
                AdminActions.SERVER.set(net.minecraftforge.server.ServerLifecycleHooks::getCurrentServer);
            }
        });
    }

    @GameTest(template = "empty", batch = "country-approvals-halt", timeoutTicks = 800_000)
    public static void aRunningServiceIsStoppedOnlyAtAPlatformWhenItsApprovalIsMissing(GameTestHelper h) {
        var server = h.getLevel().getServer();
        AdminActions.SERVER.set(() -> server);
        TwoOperatorFixture.build(h, f -> {
            var fake = new FakeApprovals();
            String dim = f.sim.dimension;
            var stops = MtrNetwork.routeStops(dim, f.alphaRoute.getId(), 64);
            int[] first = stops.get(0), last = stops.get(stops.size() - 1);
            int mx = (first[0] + last[0]) / 2, mz = (first[1] + last[1]) / 2;
            BorderLinkCountries.directory(new BorderLinkCountries.Directory() {
                public boolean available() { return true; }
                public List<BorderLinkCountries.Country> all(MinecraftServer s) { return List.of(new BorderLinkCountries.Country("uk", "United Kingdom", 1), new BorderLinkCountries.Country("fr", "France", 2)); }
                public Set<String> administeredBy(ServerPlayer p) { return Set.of(); }
                @Override public List<BorderLinkCountries.Border> borders(MinecraftServer s, String d, int limit) {
                    return List.of(new BorderLinkCountries.Border("uk", Math.min(first[0], mx) - 4, Math.min(first[1], mz) - 4, Math.max(first[0], mx) + 4, Math.max(first[1], mz) + 4),
                            new BorderLinkCountries.Border("fr", Math.min(last[0], mx) - 4, Math.min(last[1], mz) - 4, Math.max(last[0], mx) + 4, Math.max(last[1], mz) + 4));
                }
            });
            BorderLinkApprovals.source(fake);
            // nothing approved: deploy puts trains on the line; one is removed only once it stands at a platform with its doors open
            long did = -1;
            for (var d : f.sim.depots) if (d.getName().equals(f.alphaDepot)) did = d.getId();
            var admin = server.createCommandSourceStack();
            try { server.getCommands().getDispatcher().execute("railwaylink depot deploy \"" + f.alphaDepot + "\"", admin); }
            catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) { h.fail("deploy refused: " + e.getMessage()); return; }
            final long depotId = did;
            io.github.alexpitcher.railwaylink.mtr.BorderEnforcement.refresh(server);
            h.succeedWhen(() -> {
                io.github.alexpitcher.railwaylink.mtr.BorderEnforcement.refresh(server);
                int before = (int) MtrNetwork.runningVehicles(dim).stream().filter(v -> v.depotId() == depotId).count();
                int atPlatform = (int) MtrNetwork.runningVehicles(dim).stream().filter(v -> v.depotId() == depotId && v.atPlatformDoorsOpen()).count();
                int removed = io.github.alexpitcher.railwaylink.mtr.BorderEnforcement.haltAtStations(server);
                if (before == 0) throw new net.minecraft.gametest.framework.GameTestAssertException("no running vehicle yet");
                if (atPlatform == 0 && removed == 0) throw new net.minecraft.gametest.framework.GameTestAssertException("no vehicle is standing at a platform yet");
                if (removed == 0) throw new net.minecraft.gametest.framework.GameTestAssertException("a vehicle at a platform has not been removed yet");
            });
        });
    }
}
