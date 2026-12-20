package io.github.alexpitcher.railwaylink.gametest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.compat.BorderLinkCountries;
import io.github.alexpitcher.railwaylink.dashboard.DashboardService;
import io.github.alexpitcher.railwaylink.dashboard.DashboardService.Viewer;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Optional BorderLink integration: companies can belong to a BorderLink country, and that country's administrators may create them. BorderLink itself is stood in for by a fake directory. */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class BorderLinkCountryGameTests {
    private static JsonObject act(Viewer v, String json) { return DashboardService.act(v, JsonParser.parseString(json).getAsJsonObject()); }

    private static BorderLinkCountries.Directory fake(boolean present) {
        return new BorderLinkCountries.Directory() {
            public boolean available() { return present; }
            public List<BorderLinkCountries.Country> all(MinecraftServer s) { return present ? List.of(new BorderLinkCountries.Country("uk", "United Kingdom", 0x2255AA), new BorderLinkCountries.Country("fr", "France", 0xAA2255)) : List.of(); }
            public Set<String> administeredBy(ServerPlayer p) { return Set.of(); }
            @Override public List<BorderLinkCountries.Border> borders(MinecraftServer s, String dim, int limit) { return present && dim.equals("minecraft:overworld") ? List.of(new BorderLinkCountries.Border("uk", 0, 0, 9, 9)) : List.of(); }
        };
    }

    @GameTest(template = "empty")
    public static void aCountryAdministratorCreatesCompaniesInTheirOwnCountryOnly(GameTestHelper h) {
        var server = h.getLevel().getServer();
        io.github.alexpitcher.railwaylink.dashboard.AdminActions.SERVER.set(() -> server);
        try {
            BorderLinkCountries.directory(fake(true));
            String dim = "minecraft/overworld", a = "bl" + (h.getLevel().getGameTime() % 100000), b = a + "b", c = a + "c";
            var ukAdmin = new Viewer(new UUID(9, 1), "ukadmin", false, dim, null, Set.of("uk"));
            var guest = new Viewer(new UUID(9, 2), "guest", false, dim);
            var owner = new Viewer(new UUID(9, 3), "owner", true, dim);
            var bj = DashboardService.snapshot(owner).getAsJsonObject("borderlink").getAsJsonArray("borders");
            if (bj.size() != 1 || !bj.get(0).getAsJsonObject().get("name").getAsString().equals("United Kingdom")) { h.fail("borders come from BorderLink for this dimension: " + bj); return; }
            if (!DashboardService.snapshot(ukAdmin).get("canCreate").getAsBoolean()) { h.fail("a country administrator is offered company creation"); return; }
            if (DashboardService.snapshot(guest).get("canCreate").getAsBoolean()) { h.fail("a guest is not"); return; }
            var offered = DashboardService.snapshot(ukAdmin).getAsJsonObject("borderlink").getAsJsonArray("countries");
            if (offered.size() != 1 || !offered.get(0).getAsJsonObject().get("id").getAsString().equals("uk")) { h.fail("the form offers only their own country: " + offered); return; }
            if (!act(ukAdmin, "{\"type\":\"operator_create\",\"id\":\"" + a + "\",\"name\":\"UK Rail\",\"country\":\"uk\"}").get("ok").getAsBoolean()) { h.fail("creates in own country"); return; }
            if (!ServerState.operators().get(a).orElseThrow().country().equals("uk")) { h.fail("country stored"); return; }
            if (act(ukAdmin, "{\"type\":\"operator_create\",\"id\":\"" + b + "\",\"name\":\"FR Rail\",\"country\":\"fr\"}").get("ok").getAsBoolean()) { h.fail("must not create in another country"); return; }
            if (act(ukAdmin, "{\"type\":\"operator_create\",\"id\":\"" + b + "\",\"name\":\"No Country\"}").get("ok").getAsBoolean()) { h.fail("must not create without a country"); return; }
            if (act(guest, "{\"type\":\"operator_create\",\"id\":\"" + b + "\",\"name\":\"G\",\"country\":\"uk\"}").get("ok").getAsBoolean()) { h.fail("a guest must not create"); return; }
            if (act(ukAdmin, "{\"type\":\"operator_create\",\"id\":\"" + b + "\",\"name\":\"Ghost\",\"country\":\"nowhere\"}").get("ok").getAsBoolean()) { h.fail("unknown country refused"); return; }
            if (act(ukAdmin, "{\"type\":\"operator_edit\",\"operator\":\"" + a + "\",\"name\":\"UK Rail\",\"country\":\"fr\"}").get("ok").getAsBoolean()) { h.fail("must not move a company to another country"); return; }
            if (act(guest, "{\"type\":\"operator_delete\",\"operator\":\"" + a + "\"}").get("ok").getAsBoolean()) { h.fail("someone outside the company cannot delete it"); return; }
            if (!ServerState.operators().get(a).isPresent()) { h.fail("the refused delete left the company in place"); return; }
            String own = a + "d";
            if (!act(ukAdmin, "{\"type\":\"operator_create\",\"id\":\"" + own + "\",\"name\":\"Mine\",\"country\":\"uk\"}").get("ok").getAsBoolean()) { h.fail("creates a company to delete"); return; }
            if (!act(ukAdmin, "{\"type\":\"operator_delete\",\"operator\":\"" + own + "\"}").get("ok").getAsBoolean() || ServerState.operators().get(own).isPresent()) { h.fail("a company's own administrator can delete it"); return; }
            if (!act(owner, "{\"type\":\"operator_create\",\"id\":\"" + c + "\",\"name\":\"Any\",\"country\":\"fr\"}").get("ok").getAsBoolean()) { h.fail("the server administrator may use any country"); return; }
            var listed = DashboardService.snapshot(owner).getAsJsonArray("operators");
            boolean named = false;
            for (var e : listed) if (e.getAsJsonObject().get("id").getAsString().equals(c) && e.getAsJsonObject().get("countryName").getAsString().equals("France")) named = true;
            if (!named) { h.fail("snapshot names the country"); return; }
            for (String id : List.of(a, c)) ServerState.operators().delete("test", id, 0);
            BorderLinkCountries.directory(fake(false));
            if (act(owner, "{\"type\":\"operator_create\",\"id\":\"" + b + "\",\"name\":\"X\",\"country\":\"uk\"}").get("ok").getAsBoolean()) { h.fail("without BorderLink a country is refused"); return; }
            if (DashboardService.snapshot(owner).getAsJsonObject("borderlink").get("available").getAsBoolean()) { h.fail("reports BorderLink absent"); return; }
            h.succeed();
        } finally {
            BorderLinkCountries.reset();
            io.github.alexpitcher.railwaylink.dashboard.AdminActions.SERVER.set(net.minecraftforge.server.ServerLifecycleHooks::getCurrentServer);
        }
    }
}
