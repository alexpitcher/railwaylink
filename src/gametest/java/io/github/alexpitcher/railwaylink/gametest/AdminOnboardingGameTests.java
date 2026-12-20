package io.github.alexpitcher.railwaylink.gametest;

import io.github.alexpitcher.railwaylink.compat.BorderLinkCountries;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.core.operator.Role;
import io.github.alexpitcher.railwaylink.dashboard.AdminActions;
import io.github.alexpitcher.railwaylink.dashboard.DashboardService;
import io.github.alexpitcher.railwaylink.dashboard.DashboardService.Viewer;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** The first-run path: the world owner builds the railway company from the administration block alone, and nobody else can. */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class AdminOnboardingGameTests {
    private static JsonObject act(Viewer v, String json) { return DashboardService.act(v, JsonParser.parseString(json).getAsJsonObject()); }

    private static void fail(GameTestHelper h, String why) { BorderLinkCountries.reset(); h.fail(why); }
    private static final BorderLinkCountries.Directory NO_BORDERLINK = new BorderLinkCountries.Directory() {
        public boolean available() { return false; }
        public java.util.List<BorderLinkCountries.Country> all(net.minecraft.server.MinecraftServer s) { return java.util.List.of(); }
        public java.util.Set<String> administeredBy(net.minecraft.server.level.ServerPlayer p) { return java.util.Set.of(); }
    };

    /** Founding without BorderLink is the case under test, so it must not depend on whether a real BorderLink happens to be installed. */
    @GameTest(template = "empty", batch = "onboarding", timeoutTicks = 800_000)
    public static void theOwnerCreatesAndManagesACompanyWithoutCommands(GameTestHelper h) {
        BorderLinkCountries.directory(NO_BORDERLINK);
        TwoOperatorFixture.build(h, f -> {
            var reg = ServerState.operators();
            String dim = f.sim.dimension, id = "ob" + f.suffixDigits();
            UUID owner = new UUID(5, 5), guest = new UUID(5, 6), sam = new UUID(5, 7);
            AdminActions.players(new AdminActions.Players() {
                public Optional<UUID> uuidOf(String n) { return n.equals("sam") ? Optional.of(sam) : Optional.empty(); }
                public String nameOf(UUID u) { return u.equals(owner) ? "owner" : u.equals(sam) ? "sam" : "guest"; }
            });
            var ownerV = new Viewer(owner, "owner", true, dim);
            var guestV = new Viewer(guest, "guest", false, dim);
            var snap = DashboardService.snapshot(ownerV);
            if (!snap.get("canAdminister").getAsBoolean()) { fail(h, "an administrator in a fresh world may administer"); return; }
            if (DashboardService.snapshot(guestV).get("canAdminister").getAsBoolean()) { fail(h, "a guest must not be offered administration"); return; }
            if (!act(guestV, "{\"type\":\"operator_create\",\"id\":\"" + id + "g\",\"name\":\"Guest Line\"}").get("ok").getAsBoolean()) { fail(h, "anyone may found their own company in unclaimed space"); return; }
            reg.delete("test", id + "g", 0);
            var made = act(ownerV, "{\"type\":\"operator_create\",\"id\":\"" + id + "\",\"name\":\"Blue Line\",\"colour\":" + 0x4FA3FF + "}");
            if (!made.get("ok").getAsBoolean()) { fail(h, "owner creates a company: " + made); return; }
            var op = reg.get(id).orElseThrow();
            if (op.colour() != 0x4FA3FF || op.members().get(owner) != Role.ADMIN) { fail(h, "colour kept and the creator runs the company"); return; }
            if (act(ownerV, "{\"type\":\"operator_create\",\"id\":\"" + id + "\",\"name\":\"Dup\"}").get("ok").getAsBoolean()) { fail(h, "duplicate id refused"); return; }
            if (!act(ownerV, "{\"type\":\"member_set\",\"operator\":\"" + id + "\",\"player\":\"sam\",\"role\":\"dispatcher\"}").get("ok").getAsBoolean()) { fail(h, "add staff by name"); return; }
            if (act(ownerV, "{\"type\":\"member_set\",\"operator\":\"" + id + "\",\"player\":\"nobody\",\"role\":\"dispatcher\"}").get("ok").getAsBoolean()) { fail(h, "unknown player refused"); return; }
            if (act(new Viewer(sam, "sam", false, dim), "{\"type\":\"member_remove\",\"operator\":\"" + id + "\",\"player\":\"sam\"}").get("ok").getAsBoolean()) { fail(h, "a dispatcher must not manage staff"); return; }
            // assets: depot is unassigned in the snapshot, then assignable, then no longer unassigned
            var depot = f.sim.depots.stream().filter(d -> d.getName().equals(f.alphaDepot)).findFirst().orElseThrow();
            h.runAfterDelay(5, () -> {
                var before = DashboardService.snapshot(ownerV).getAsJsonObject("unassigned").getAsJsonArray("depots").toString();
                if (!before.contains(depot.getHexId())) { fail(h, "the unowned depot is listed as unassigned: " + before); return; }
                String assign = "{\"type\":\"asset_assign\",\"operator\":\"" + id + "\",\"kind\":\"depot\",\"hex\":\"" + depot.getHexId() + "\"}";
                if (act(new Viewer(sam, "sam", false, dim), assign).get("ok").getAsBoolean()) { fail(h, "staff must not take assets"); return; }
                if (!act(ownerV, assign).get("ok").getAsBoolean()) { fail(h, "owner assigns the depot"); return; }
                var after = DashboardService.snapshot(ownerV);
                if (after.getAsJsonObject("unassigned").getAsJsonArray("depots").toString().contains(depot.getHexId())) { fail(h, "assigned depot is no longer unassigned"); return; }
                var routes = after.getAsJsonObject("unassigned").getAsJsonArray("routes");
                if (routes.size() == 0) { fail(h, "unowned routes are listed so they can be assigned"); return; }
                String rhex = routes.get(0).getAsJsonObject().get("hex").getAsString();
                if (!act(ownerV, "{\"type\":\"asset_assign\",\"operator\":\"" + id + "\",\"kind\":\"route\",\"hex\":\"" + rhex + "\"}").get("ok").getAsBoolean()) { fail(h, "owner assigns a route"); return; }
                if (!DashboardService.snapshot(ownerV).getAsJsonArray("operators").toString().contains(rhex)) { fail(h, "the route now shows under its company"); return; }
                if (DashboardService.snapshot(guestV).toString().contains(id)) { fail(h, "a guest must see nothing of the company"); return; }
                if (!act(ownerV, "{\"type\":\"operator_delete\",\"operator\":\"" + id + "\"}").get("ok").getAsBoolean() || reg.get(id).isPresent()) { fail(h, "owner deletes it"); return; }
                BorderLinkCountries.reset(); h.succeed();
            });
        });
    }
}
