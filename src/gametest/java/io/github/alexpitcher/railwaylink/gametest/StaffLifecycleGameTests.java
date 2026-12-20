package io.github.alexpitcher.railwaylink.gametest;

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

/** #174: a company's administrators change roles directly by member id, a member can leave, and the last administrator cannot walk away. */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class StaffLifecycleGameTests {
    private static JsonObject act(Viewer v, String json) { return DashboardService.act(v, JsonParser.parseString(json).getAsJsonObject()); }

    @GameTest(template = "empty", batch = "staff", timeoutTicks = 800_000)
    public static void aStaffMemberCanBePromotedAndLeave(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var reg = ServerState.operators();
            String dim = f.sim.dimension, id = "sl" + f.suffixDigits(), other = id + "x";
            UUID boss = new UUID(11, 1), dispatcher = new UUID(11, 2), stranger = new UUID(11, 3), rival = new UUID(11, 4);
            AdminActions.players(new AdminActions.Players() {
                public Optional<UUID> uuidOf(String n) { return Optional.empty(); }
                public String nameOf(UUID u) { return "p" + u.getLeastSignificantBits(); }
            });
            reg.create("test", id, "Staff Co", 0);
            reg.create("test", other, "Other Co", 0);
            reg.setMember("test", id, boss, Role.ADMIN, 0);
            reg.setMember("test", id, dispatcher, Role.DISPATCHER, 0);
            reg.setMember("test", other, rival, Role.ADMIN, 0);
            var bossV = new Viewer(boss, "boss", false, dim);
            var dispV = new Viewer(dispatcher, "disp", false, dim);
            var strangerV = new Viewer(stranger, "stranger", false, dim);
            // the dashboard sends each staff row's id, not just a name
            boolean hasUid = false;
            for (var e : DashboardService.snapshot(bossV).getAsJsonArray("operators")) if (e.getAsJsonObject().get("id").getAsString().equals(id)) for (var m : e.getAsJsonObject().getAsJsonArray("staff")) hasUid |= m.getAsJsonObject().has("uid");
            if (!hasUid) { h.fail("each staff row carries the member's id"); return; }
            String uid = dispatcher.toString();
            // a dispatcher cannot promote themselves; an administrator of another company cannot touch this company's staff
            if (act(dispV, "{\"type\":\"member_set\",\"operator\":\"" + id + "\",\"uid\":\"" + uid + "\",\"role\":\"admin\"}").get("ok").getAsBoolean()) { h.fail("a dispatcher must not promote themselves"); return; }
            var rivalV = new Viewer(rival, "rival", false, dim);
            if (act(rivalV, "{\"type\":\"member_set\",\"operator\":\"" + id + "\",\"uid\":\"" + uid + "\",\"role\":\"admin\"}").get("ok").getAsBoolean()) { h.fail("another company's administrator must not change this staff"); return; }
            // the administrator changes the role of an existing member by id; an id that is not on the staff is refused
            if (!act(bossV, "{\"type\":\"member_set\",\"operator\":\"" + id + "\",\"uid\":\"" + uid + "\",\"role\":\"admin\"}").get("ok").getAsBoolean() || reg.get(id).orElseThrow().members().get(dispatcher) != Role.ADMIN) { h.fail("the administrator promotes a dispatcher directly"); return; }
            if (act(bossV, "{\"type\":\"member_set\",\"operator\":\"" + id + "\",\"uid\":\"" + stranger + "\",\"role\":\"admin\"}").get("ok").getAsBoolean()) { h.fail("a role action on someone who is not on the staff is refused"); return; }
            // a member who is not on the staff cannot leave; the owner promoted a colleague, so the owner can leave
            if (act(strangerV, "{\"type\":\"member_leave\",\"operator\":\"" + id + "\"}").get("ok").getAsBoolean()) { h.fail("a non-member cannot leave a company"); return; }
            var bossLeaves = act(bossV, "{\"type\":\"member_leave\",\"operator\":\"" + id + "\"}");
            if (!bossLeaves.get("ok").getAsBoolean() || reg.get(id).orElseThrow().members().containsKey(boss)) { h.fail("an administrator may leave once another administrator exists: " + bossLeaves + " members=" + reg.get(id).orElseThrow().members()); return; }
            // now the promoted member is the only administrator and may not walk away, nor demote themselves
            var left = act(dispV, "{\"type\":\"member_leave\",\"operator\":\"" + id + "\"}");
            if (left.get("ok").getAsBoolean() || !left.get("message").getAsString().contains("last administrator") || !reg.get(id).orElseThrow().members().containsKey(dispatcher)) { h.fail("the last administrator cannot leave: " + left); return; }
            if (act(dispV, "{\"type\":\"member_set\",\"operator\":\"" + id + "\",\"uid\":\"" + uid + "\",\"role\":\"dispatcher\"}").get("ok").getAsBoolean()) { h.fail("the last administrator cannot demote themselves"); return; }
            // a plain dispatcher leaves only themselves
            reg.setMember("test", id, boss, Role.DISPATCHER, 1);
            if (!act(bossV, "{\"type\":\"member_leave\",\"operator\":\"" + id + "\"}").get("ok").getAsBoolean() || reg.get(id).orElseThrow().members().containsKey(boss)) { h.fail("a dispatcher leaves the company"); return; }
            if (!reg.get(id).orElseThrow().members().containsKey(dispatcher)) { h.fail("leaving removes only the person who left"); return; }
            reg.delete("test", id, 2); reg.delete("test", other, 2);
            h.succeed();
        });
    }
}
