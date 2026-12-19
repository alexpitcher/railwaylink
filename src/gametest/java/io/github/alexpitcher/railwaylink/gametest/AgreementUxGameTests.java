package io.github.alexpitcher.railwaylink.gametest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.core.operator.Role;
import io.github.alexpitcher.railwaylink.dashboard.DashboardService;
import io.github.alexpitcher.railwaylink.dashboard.DashboardService.Viewer;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Agreements from the administration block: grant with an expiry, see time left, revoke; only the granting company's administrators may. */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class AgreementUxGameTests {
    private static JsonObject act(Viewer v, String json) { return DashboardService.act(v, JsonParser.parseString(json).getAsJsonObject()); }

    @GameTest(template = "empty", timeoutTicks = 800_000)
    public static void agreementsAreGrantedShownAndRevokedFromTheDashboard(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var reg = ServerState.operators();
            String dim = f.sim.dimension, x = "agx" + f.suffixDigits(), y = "agy" + f.suffixDigits();
            UUID xa = new UUID(11, 1), ya = new UUID(11, 2), guest = new UUID(11, 3);
            var owner = new Viewer(new UUID(11, 0), "owner", true, dim);
            var xAdmin = new Viewer(xa, "xa", false, dim);
            var yAdmin = new Viewer(ya, "ya", false, dim);
            var guestV = new Viewer(guest, "guest", false, dim);
            for (String id : new String[]{x, y}) if (!act(owner, "{\"type\":\"operator_create\",\"id\":\"" + id + "\",\"name\":\"" + id + "\"}").get("ok").getAsBoolean()) { h.fail("create " + id); return; }
            reg.setMember("t", x, xa, Role.ADMIN, 0); reg.setMember("t", y, ya, Role.ADMIN, 0);
            String hexA = f.sim.stations.stream().filter(s -> s.getName().equals(f.stationA)).findFirst().orElseThrow().getHexId();
            String hexB = f.sim.stations.stream().filter(s -> s.getName().equals(f.stationB)).findFirst().orElseThrow().getHexId();
            act(owner, "{\"type\":\"asset_assign\",\"operator\":\"" + x + "\",\"kind\":\"station\",\"hex\":\"" + hexA + "\"}");
            act(owner, "{\"type\":\"asset_assign\",\"operator\":\"" + y + "\",\"kind\":\"station\",\"hex\":\"" + hexB + "\"}");
            String platform = "{\"type\":\"agreement_grant\",\"kind\":\"platform\",\"grantor\":\"" + x + "\",\"grantee\":\"" + y + "\",\"station\":\"" + hexA + "\",\"hours\":24}";
            if (act(guestV, platform).get("ok").getAsBoolean()) { h.fail("a guest must not grant"); return; }
            if (act(yAdmin, platform).get("ok").getAsBoolean()) { h.fail("the other company must not grant on x's behalf"); return; }
            if (act(xAdmin, platform.replace(hexA, hexB)).get("ok").getAsBoolean()) { h.fail("x cannot give platform access at a station it does not own"); return; }
            if (act(xAdmin, platform.replace("\"grantee\":\"" + y + "\"", "\"grantee\":\"" + x + "\"")).get("ok").getAsBoolean()) { h.fail("an agreement needs two companies"); return; }
            if (act(xAdmin, platform.replace("\"hours\":24", "\"hours\":-5")).get("ok").getAsBoolean()) { h.fail("negative duration refused"); return; }
            var made = act(xAdmin, platform);
            if (!made.get("ok").getAsBoolean()) { h.fail("x grants platform access: " + made); return; }
            var hold = act(xAdmin, "{\"type\":\"agreement_grant\",\"kind\":\"hold\",\"grantor\":\"" + x + "\",\"grantee\":\"" + y + "\",\"station\":\"" + hexB + "\",\"hours\":0}");
            if (!hold.get("ok").getAsBoolean()) { h.fail("x lets y's staff hold its services at y's station: " + hold); return; }
            var seen = DashboardService.snapshot(xAdmin).getAsJsonArray("agreements");
            JsonObject timed = null, open = null;
            for (var e : seen) { var a = e.getAsJsonObject(); if (a.get("kind").getAsString().equals("PLATFORM_ACCESS")) timed = a; else if (a.get("kind").getAsString().equals("HOLD")) open = a; }
            if (timed == null || open == null) { h.fail("both agreements visible to the grantor: " + seen); return; }
            long left = timed.get("leftMillis").getAsLong();
            if (left <= 23 * 3_600_000L || left > 24 * 3_600_000L) { h.fail("time left is reported by the server: " + left); return; }
            if (open.get("leftMillis").getAsLong() != -1) { h.fail("open-ended agreements report no end"); return; }
            if (!timed.get("canRevoke").getAsBoolean()) { h.fail("grantor may revoke"); return; }
            for (var e : DashboardService.snapshot(yAdmin).getAsJsonArray("agreements")) if (e.getAsJsonObject().get("canRevoke").getAsBoolean()) { h.fail("the grantee is shown no revoke button"); return; }
            String id = timed.get("id").getAsString(), revoke = "{\"type\":\"agreement_revoke\",\"id\":\"" + id + "\"}";
            if (act(yAdmin, revoke).get("ok").getAsBoolean()) { h.fail("the grantee must not revoke"); return; }
            if (!reg.mayUsePlatformsAt("" + y, reg.agreements().stream().filter(a -> a.id().equals(id)).findFirst().orElseThrow().station(), System.currentTimeMillis())) { h.fail("platform access works while active"); return; }
            if (!act(xAdmin, revoke).get("ok").getAsBoolean()) { h.fail("grantor revokes"); return; }
            if (reg.mayUsePlatformsAt(y, reg.agreements().stream().filter(a -> a.id().equals(id)).findFirst().orElseThrow().station(), System.currentTimeMillis())) { h.fail("revoked access stops working"); return; }
            for (var a : reg.agreements()) if (a.grantor().equals(x)) reg.revokeAgreement("t", a.id(), 0);
            reg.delete("t", x, 0); reg.delete("t", y, 0);
            h.succeed();
        });
    }
}
