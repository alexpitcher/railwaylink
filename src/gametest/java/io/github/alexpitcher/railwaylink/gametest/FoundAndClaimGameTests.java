package io.github.alexpitcher.railwaylink.gametest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.compat.BorderLinkCountries;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.dashboard.DashboardService;
import io.github.alexpitcher.railwaylink.dashboard.DashboardService.Viewer;
import io.github.alexpitcher.railwaylink.mtr.MtrNetwork;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Founding and claiming a railway: anyone may found a company in unclaimed space when BorderLink is absent, a country's administrator may found and claim
 * within their country when it is present, players may belong to several companies, and a server admin sees only their own companies until they ask for all.
 */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class FoundAndClaimGameTests {
    private static JsonObject act(Viewer v, String json) { return DashboardService.act(v, JsonParser.parseString(json).getAsJsonObject()); }
    private static boolean ok(JsonObject r) { return r.get("ok").getAsBoolean(); }

    private static BorderLinkCountries.Directory directory(List<BorderLinkCountries.Border> borders) {
        return new BorderLinkCountries.Directory() {
            public boolean available() { return borders != null; }
            public List<BorderLinkCountries.Country> all(MinecraftServer s) { return borders == null ? List.of() : List.of(new BorderLinkCountries.Country("uk", "United Kingdom", 0x2255AA), new BorderLinkCountries.Country("fr", "France", 0xAA3344)); }
            public Set<String> administeredBy(ServerPlayer p) { return Set.of(); }
            @Override public List<BorderLinkCountries.Border> borders(MinecraftServer s, String dim, int limit) { return borders == null ? List.of() : borders.stream().limit(limit).toList(); }
        };
    }

    private static String hexOf(String dim, String nameContains) {
        return MtrNetwork.routes(dim).stream().filter(r -> r.name().equals(nameContains)).findFirst().orElseThrow().hexId();
    }

    @GameTest(template = "empty", batch = "foundclaim1", timeoutTicks = 800_000)
    public static void withoutBorderLinkAnyoneFoundsAndClaimsUnclaimedSpace(GameTestHelper h) {
        var server = h.getLevel().getServer();
        io.github.alexpitcher.railwaylink.dashboard.AdminActions.SERVER.set(() -> server);
        TwoOperatorFixture.build(h, f -> {
            try {
                BorderLinkCountries.directory(directory(null));
                var reg = ServerState.operators();
                String dim = f.sim.dimension, n = f.suffixDigits(), c1 = "fc1" + n, c2 = "fc2" + n, c3 = "fc3" + n;
                var p = new Viewer(UUID.nameUUIDFromBytes(("fc-p" + n).getBytes()), "p", false, dim);
                var q = new Viewer(UUID.nameUUIDFromBytes(("fc-q" + n).getBytes()), "q", false, dim);
                var snap = DashboardService.snapshot(p);
                if (!snap.get("canCreate").getAsBoolean()) { h.fail("anyone may found a company without BorderLink"); return; }
                if (snap.get("canClaim").getAsBoolean()) { h.fail("claiming needs a company first"); return; }
                String alpha = hexOf(dim, f.alphaRoute_), beta = hexOf(dim, f.betaRoute_);
                if (!ok(act(p, "{\"type\":\"operator_create\",\"id\":\"" + c1 + "\",\"name\":\"Pee Rail\"}"))) { h.fail("a guest founds a company"); return; }
                snap = DashboardService.snapshot(p);
                if (!snap.get("canClaim").getAsBoolean() || !snap.has("unassigned")) { h.fail("a founder may claim and sees what is unclaimed: " + snap); return; }
                if (!ok(act(p, "{\"type\":\"asset_adopt\",\"operator\":\"" + c1 + "\",\"hex\":\"" + alpha + "\"}"))) { h.fail("claim a route"); return; }
                var depot = f.sim.depots.stream().filter(d -> d.getName().equals(f.alphaDepot)).findFirst().orElseThrow();
                if (reg.ownerOf(new AssetRef(AssetRef.Kind.DEPOT, dim, depot.getId())).isEmpty()) { h.fail("claiming a route brings its depot"); return; }
                if (!ok(act(q, "{\"type\":\"operator_create\",\"id\":\"" + c2 + "\",\"name\":\"Cue Rail\"}"))) { h.fail("a second player founds a company"); return; }
                if (ok(act(q, "{\"type\":\"asset_adopt\",\"operator\":\"" + c2 + "\",\"hex\":\"" + alpha + "\"}"))) { h.fail("a claimed route cannot be claimed again"); return; }
                if (ok(act(q, "{\"type\":\"asset_assign\",\"operator\":\"" + c1 + "\",\"kind\":\"route\",\"hex\":\"" + beta + "\"}"))) { h.fail("nobody claims for a company they do not administer"); return; }
                // several companies: p founds a second one and the snapshot lists both, claims go to the chosen one
                if (!ok(act(p, "{\"type\":\"operator_create\",\"id\":\"" + c3 + "\",\"name\":\"Pee Freight\"}"))) { h.fail("founding a second company"); return; }
                int mine = 0;
                for (var e : DashboardService.snapshot(p).getAsJsonArray("operators")) { String id = e.getAsJsonObject().get("id").getAsString(); if (id.equals(c1) || id.equals(c3)) mine++; if (id.equals(c2)) { h.fail("p must not see q's company"); return; } }
                if (mine != 2) { h.fail("p sees both of their companies"); return; }
                if (!ok(act(p, "{\"type\":\"asset_assign\",\"operator\":\"" + c3 + "\",\"kind\":\"route\",\"hex\":\"" + beta + "\"}"))) { h.fail("claim for the second company"); return; }
                if (reg.ownerOf(new AssetRef(AssetRef.Kind.ROUTE, dim, MtrNetwork.routes(dim).stream().filter(r -> r.hexId().equals(beta)).findFirst().orElseThrow().ref().mtrId())).map(o -> !o.id().equals(c3)).orElse(true)) { h.fail("the route went to the company chosen"); return; }
                for (String id : List.of(c1, c2, c3)) reg.delete("test", id, 0);
                h.succeed();
            } finally {
                BorderLinkCountries.reset();
            }
        });
    }

    @GameTest(template = "empty", batch = "foundclaim2", timeoutTicks = 800_000)
    public static void withBorderLinkACountryAdministratorClaimsOnlyInTheirCountry(GameTestHelper h) {
        var server = h.getLevel().getServer();
        io.github.alexpitcher.railwaylink.dashboard.AdminActions.SERVER.set(() -> server);
        TwoOperatorFixture.build(h, f -> {
            try {
                var reg = ServerState.operators();
                String dim = f.sim.dimension, n = f.suffixDigits(), c1 = "fu" + n, c2 = "ff" + n;
                String alpha = hexOf(dim, f.alphaRoute_);
                long alphaId = MtrNetwork.routes(dim).stream().filter(r -> r.hexId().equals(alpha)).findFirst().orElseThrow().ref().mtrId();
                var stops = MtrNetwork.routeStops(dim, alphaId, 64);
                if (stops.isEmpty()) { h.fail("the route has stops in live MTR data"); return; }
                int x = stops.get(0)[0], z = stops.get(0)[1];
                var uk = new BorderLinkCountries.Border("uk", x - 100000, z - 100000, x + 100000, z + 100000);
                BorderLinkCountries.directory(directory(List.of(uk)));
                var ukAdmin = new Viewer(UUID.nameUUIDFromBytes(("fu-a" + n).getBytes()), "ukadmin", false, dim, null, Set.of("uk"));
                var frAdmin = new Viewer(UUID.nameUUIDFromBytes(("fu-b" + n).getBytes()), "fradmin", false, dim, null, Set.of("fr"));
                var guest = new Viewer(UUID.nameUUIDFromBytes(("fu-c" + n).getBytes()), "guest", false, dim);
                if (DashboardService.snapshot(guest).get("canCreate").getAsBoolean()) { h.fail("a guest cannot found when BorderLink is present"); return; }
                if (!ok(act(ukAdmin, "{\"type\":\"operator_create\",\"id\":\"" + c1 + "\",\"name\":\"UK Rail\",\"country\":\"uk\"}"))) { h.fail("a country admin founds in their country"); return; }
                if (!ok(act(frAdmin, "{\"type\":\"operator_create\",\"id\":\"" + c2 + "\",\"name\":\"FR Rail\",\"country\":\"fr\"}"))) { h.fail("a French admin founds in France"); return; }
                var frSnap = DashboardService.snapshot(frAdmin);
                if (frSnap.getAsJsonObject("unassigned").getAsJsonArray("routes").size() != 0) { h.fail("the French admin is not offered routes lying in the UK: " + frSnap.getAsJsonObject("unassigned")); return; }
                if (ok(act(frAdmin, "{\"type\":\"asset_adopt\",\"operator\":\"" + c2 + "\",\"hex\":\"" + alpha + "\"}"))) { h.fail("claiming a route in another country is refused"); return; }
                if (!ok(act(ukAdmin, "{\"type\":\"asset_adopt\",\"operator\":\"" + c1 + "\",\"hex\":\"" + alpha + "\"}"))) { h.fail("the UK admin claims a route in the UK"); return; }
                // unclaimed space: territory that covers nothing here leaves the assets open to anyone who may found
                var elsewhere = new BorderLinkCountries.Border("fr", x + 500000, z + 500000, x + 600000, z + 600000);
                BorderLinkCountries.directory(directory(List.of(elsewhere)));
                String beta = hexOf(dim, f.betaRoute_);
                if (!ok(act(frAdmin, "{\"type\":\"asset_adopt\",\"operator\":\"" + c2 + "\",\"hex\":\"" + beta + "\"}"))) { h.fail("space outside every territory is open to claim"); return; }
                // fail closed (#124): BorderLink present but its territory cannot be read -> unknown is refused, not treated as open land
                String gamma = beta;
                BorderLinkCountries.directory(directory(List.of(elsewhere)));
                if (!ok(act(frAdmin, "{\"type\":\"asset_unassign\",\"operator\":\"" + c2 + "\",\"kind\":\"route\",\"hex\":\"" + gamma + "\"}"))) { h.fail("release the route again to claim it under the new territory"); return; }
                BorderLinkCountries.directory(new BorderLinkCountries.Directory() {
                    public boolean available() { return true; }
                    public List<BorderLinkCountries.Country> all(MinecraftServer s) { return List.of(); }
                    public Set<String> administeredBy(ServerPlayer p) { return Set.of(); }
                    @Override public BorderLinkCountries.Territory territory(MinecraftServer s, String d) { return new BorderLinkCountries.Territory(false, List.of()); }
                });
                var unread = act(frAdmin, "{\"type\":\"asset_assign\",\"operator\":\"" + c2 + "\",\"kind\":\"route\",\"hex\":\"" + gamma + "\"}");
                if (ok(unread) || !unread.get("message").getAsString().contains("could not be read")) { h.fail("unreadable territory refuses with a clear message: " + unread); return; }
                // more than 512 regions: the one that covers the route is the 600th, which the capped drawing list never sees but authorization does
                List<BorderLinkCountries.Border> many = new java.util.ArrayList<>();
                for (int i = 0; i < 599; i++) many.add(new BorderLinkCountries.Border("fr", x + 1_000_000 + i * 10, z, x + 1_000_005 + i * 10, z + 5));
                many.add(new BorderLinkCountries.Border("uk", x - 100000, z - 100000, x + 100000, z + 100000));
                BorderLinkCountries.directory(directory(many));
                var capped = act(frAdmin, "{\"type\":\"asset_assign\",\"operator\":\"" + c2 + "\",\"kind\":\"route\",\"hex\":\"" + gamma + "\"}");
                if (ok(capped)) { h.fail("a route inside the 600th region (beyond the old 512 cap) is not claimable by a French admin"); return; }
                for (String id : List.of(c1, c2)) reg.delete("test", id, 0);
                h.succeed();
            } finally {
                BorderLinkCountries.reset();
            }
        });
    }

    @GameTest(template = "empty", batch = "foundclaim3", timeoutTicks = 800_000)
    public static void aServerAdminSeesOnlyTheirOwnCompaniesUntilTheyAskForAll(GameTestHelper h) {
        var server = h.getLevel().getServer();
        io.github.alexpitcher.railwaylink.dashboard.AdminActions.SERVER.set(() -> server);
        TwoOperatorFixture.build(h, f -> {
            try {
                BorderLinkCountries.directory(directory(null));
                var reg = ServerState.operators();
                String dim = f.sim.dimension, n = f.suffixDigits(), mineId = "so" + n, theirs = "st" + n;
                UUID opId = UUID.nameUUIDFromBytes(("so-op" + n).getBytes()), other = UUID.nameUUIDFromBytes(("so-o" + n).getBytes());
                var op = new Viewer(opId, "op", true, dim, null, Set.of(), false);
                var opAll = new Viewer(opId, "op", true, dim, null, Set.of(), true);
                var player = new Viewer(other, "player", false, dim);
                if (!ok(act(op, "{\"type\":\"operator_create\",\"id\":\"" + mineId + "\",\"name\":\"Op Line\"}"))) { h.fail("an op founds their own line like anyone else"); return; }
                if (!ok(act(player, "{\"type\":\"operator_create\",\"id\":\"" + theirs + "\",\"name\":\"Their Line\"}"))) { h.fail("a player founds a line"); return; }
                String beta = hexOf(dim, f.betaRoute_);
                if (!ok(act(player, "{\"type\":\"asset_adopt\",\"operator\":\"" + theirs + "\",\"hex\":\"" + beta + "\"}"))) { h.fail("player claims"); return; }
                if (DashboardService.snapshot(op).getAsJsonArray("operators").size() != 1) { h.fail("an op sees only their own company by default"); return; }
                if (DashboardService.snapshot(op).get("canAdminister").getAsBoolean()) { h.fail("not in admin view: no blanket admin"); return; }
                if (ok(act(op, "{\"type\":\"asset_unassign\",\"operator\":\"" + theirs + "\",\"kind\":\"route\",\"hex\":\"" + beta + "\"}"))) { h.fail("an op outside admin view cannot touch someone else's company"); return; }
                // #125: with Admin view off an op has no global dispatch and sees nothing of other companies' operations, in raw payloads and in the snapshot
                String betaDepotHex = MtrNetwork.depots(dim).stream().filter(d -> d.name().equals(f.betaDepot)).findFirst().orElseThrow().hexId();
                if (!ok(act(player, "{\"type\":\"depot\",\"op\":\"generate\",\"depot\":\"" + betaDepotHex + "\"}"))) { h.fail("the depot's own company may operate it"); return; }
                if (ok(act(op, "{\"type\":\"depot\",\"op\":\"clear\",\"depot\":\"" + betaDepotHex + "\"}"))) { h.fail("an op outside admin view cannot operate another company's depot"); return; }
                var seenOff = DashboardService.snapshot(op).getAsJsonArray("events");
                for (var e : seenOff) if (e.getAsJsonObject().has("operator") && e.getAsJsonObject().get("operator").getAsString().equals(theirs)) { h.fail("outside admin view another company's events are not delivered: " + e); return; }
                boolean seenOn = false;
                for (var e : DashboardService.snapshot(opAll).getAsJsonArray("events")) if (e.getAsJsonObject().has("operator") && e.getAsJsonObject().get("operator").getAsString().equals(theirs)) seenOn = true;
                if (!seenOn) { h.fail("in admin view every company's events are visible"); return; }
                if (DashboardService.snapshot(opAll).getAsJsonArray("operators").size() < 2) { h.fail("admin view lists every company"); return; }
                if (!ok(act(opAll, "{\"type\":\"asset_unassign\",\"operator\":\"" + theirs + "\",\"kind\":\"route\",\"hex\":\"" + beta + "\"}"))) { h.fail("in admin view the op may act on any company"); return; }
                boolean labelled = reg.audit().stream().anyMatch(a -> a.actor().contains("(as server admin)"));
                if (!labelled) { h.fail("the action is labelled as server admin in the audit log"); return; }
                for (String id : List.of(mineId, theirs)) reg.delete("test", id, 0);
                h.succeed();
            } finally {
                BorderLinkCountries.reset();
            }
        });
    }

    @GameTest(template = "empty", batch = "foundclaim3", timeoutTicks = 800_000)
    public static void claimsFailClosedWhenBorderLinkTerritoryIsUnknownOrBeyondThePresentationCap(GameTestHelper h) {
        var server = h.getLevel().getServer();
        io.github.alexpitcher.railwaylink.dashboard.AdminActions.SERVER.set(() -> server);
        TwoOperatorFixture.build(h, f -> {
            try {
                var reg = ServerState.operators();
                String dim = f.sim.dimension, n = f.suffixDigits(), c2 = "ffc" + n;
                String alpha = hexOf(dim, f.alphaRoute_);
                long alphaId = MtrNetwork.routes(dim).stream().filter(r -> r.hexId().equals(alpha)).findFirst().orElseThrow().ref().mtrId();
                var stops = MtrNetwork.routeStops(dim, alphaId, 64);
                if (stops.isEmpty()) { h.fail("the route has stops in live MTR data"); return; }
                int x = stops.get(0)[0], z = stops.get(0)[1];
                var frAdmin = new Viewer(UUID.nameUUIDFromBytes(("ffc-b" + n).getBytes()), "fradmin", false, dim, null, Set.of("fr"));
                // 1. BorderLink is present but its territory cannot be read: unknown is refused, not treated as open land
                BorderLinkCountries.directory(new BorderLinkCountries.Directory() {
                    public boolean available() { return true; }
                    public List<BorderLinkCountries.Country> all(MinecraftServer s) { return List.of(new BorderLinkCountries.Country("fr", "France", 0x2255AA)); }
                    public Set<String> administeredBy(ServerPlayer p) { return Set.of(); }
                    @Override public BorderLinkCountries.Territory territory(MinecraftServer s, String d) { return new BorderLinkCountries.Territory(false, List.of()); }
                });
                if (!ok(act(frAdmin, "{\"type\":\"operator_create\",\"id\":\"" + c2 + "\",\"name\":\"FR Rail\",\"country\":\"fr\"}"))) { h.fail("a French admin founds in France"); return; }
                var r1 = act(frAdmin, "{\"type\":\"asset_adopt\",\"operator\":\"" + c2 + "\",\"hex\":\"" + alpha + "\"}");
                if (ok(r1) || !r1.get("message").getAsString().contains("could not be read")) { h.fail("unreadable territory refuses with a clear message: " + r1); return; }
                if (DashboardService.snapshot(frAdmin).getAsJsonObject("unassigned").getAsJsonArray("routes").size() != 0) { h.fail("nothing is offered for claiming while territory is unknown"); return; }
                // 2. more than 512 regions: the one that covers the route is the 600th; the capped drawing list never sees it, the authorization does
                List<BorderLinkCountries.Border> many = new java.util.ArrayList<>();
                for (int i = 0; i < 599; i++) many.add(new BorderLinkCountries.Border("fr", x + 1_000_000 + i * 10, z, x + 1_000_005 + i * 10, z + 5));
                many.add(new BorderLinkCountries.Border("uk", x - 100000, z - 100000, x + 100000, z + 100000));
                BorderLinkCountries.directory(directory(many));
                var r2 = act(frAdmin, "{\"type\":\"asset_adopt\",\"operator\":\"" + c2 + "\",\"hex\":\"" + alpha + "\"}");
                if (ok(r2)) { h.fail("a route inside the 600th region (beyond the old 512 cap) is not claimable by a French admin"); return; }
                reg.delete("test", c2, 0);
                h.succeed();
            } finally {
                BorderLinkCountries.reset();
            }
        });
    }

    /** The owner's review of #124: a foreign region lying wholly inside a station, touching neither its corners nor its centre, still refuses the claim. */
    @GameTest(template = "empty", batch = "foundclaim3", timeoutTicks = 800_000)
    public static void aForeignRegionInsideAStationRefusesItsClaimAndOneBesideItDoesNot(GameTestHelper h) {
        var server = h.getLevel().getServer();
        io.github.alexpitcher.railwaylink.dashboard.AdminActions.SERVER.set(() -> server);
        TwoOperatorFixture.build(h, f -> {
            try {
                var reg = ServerState.operators();
                String dim = f.sim.dimension, n = f.suffixDigits(), c2 = "ffd" + n;
                var station = MtrNetwork.stations(dim).stream().filter(st -> st.name().equals(f.stationA)).findFirst().orElseThrow();
                var geo = MtrNetwork.claimGeometry(station.ref().kind(), dim, station.ref().mtrId()).orElse(null);
                if (geo == null || geo.boxes().size() != 1) { h.fail("MTR knows the station's rectangle"); return; }
                int[] box = geo.boxes().get(0);
                if (box[2] - box[0] < 6 || box[3] - box[1] < 6) { h.fail("the fixture station is large enough to hold a region away from its corners and centre: " + java.util.Arrays.toString(box)); return; }
                var frAdmin = new Viewer(UUID.nameUUIDFromBytes(("ffd-b" + n).getBytes()), "fradmin", false, dim, null, Set.of("fr"));
                BorderLinkCountries.directory(directory(List.of(new BorderLinkCountries.Border("uk", box[0] + 2, box[1] + 2, box[0] + 3, box[1] + 3))));
                if (!ok(act(frAdmin, "{\"type\":\"operator_create\",\"id\":\"" + c2 + "\",\"name\":\"FR Rail\",\"country\":\"fr\"}"))) { h.fail("a French admin founds in France"); return; }
                var inside = act(frAdmin, "{\"type\":\"asset_assign\",\"operator\":\"" + c2 + "\",\"kind\":\"station\",\"hex\":\"" + station.hexId() + "\"}");
                if (ok(inside) || !inside.get("message").getAsString().contains("uk")) { h.fail("a UK region wholly inside the station refuses a French claim, naming it: " + inside); return; }
                BorderLinkCountries.directory(directory(List.of(new BorderLinkCountries.Border("uk", box[2] + 5, box[1], box[2] + 10, box[3]))));
                var beside = act(frAdmin, "{\"type\":\"asset_assign\",\"operator\":\"" + c2 + "\",\"kind\":\"station\",\"hex\":\"" + station.hexId() + "\"}");
                if (!ok(beside)) { h.fail("a UK region five blocks beside the station does not stop a French claim: " + beside); return; }
                reg.delete("test", c2, 0);
                h.succeed();
            } finally {
                BorderLinkCountries.reset();
            }
        });
    }
}
