package io.github.alexpitcher.railwaylink.gametest;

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

/** #183: the server-wide audit trail reaches the dashboard of a server administrator only. */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class AuditLogVisibilityGameTests {
    @GameTest(template = "empty", batch = "auditui", timeoutTicks = 800_000)
    public static void onlyAServerAdministratorReceivesTheAuditLog(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var reg = ServerState.operators();
            String dim = f.sim.dimension, id = "au" + f.suffixDigits();
            UUID boss = new UUID(31, 1), admin = new UUID(31, 2);
            reg.create("test", id, "Audit Co", 0);
            reg.setMember("test", id, boss, Role.ADMIN, 0);
            var adminSnap = DashboardService.snapshot(new Viewer(admin, "admin", true, dim));
            var bossSnap = DashboardService.snapshot(new Viewer(boss, "boss", false, dim));
            if (!adminSnap.has("audit") || adminSnap.getAsJsonArray("audit").size() == 0) { h.fail("a server administrator receives the audit trail"); return; }
            if (bossSnap.has("audit")) { h.fail("a company administrator must not receive the server-wide audit trail"); return; }
            var first = adminSnap.getAsJsonArray("audit").get(0).getAsJsonObject();
            if (!first.has("t") || !first.has("actor") || !first.has("action")) { h.fail("each entry carries time, actor and action"); return; }
            h.succeed();
        });
    }
}
