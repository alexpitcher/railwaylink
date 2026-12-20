package io.github.alexpitcher.railwaylink.gametest;

import static io.github.alexpitcher.railwaylink.gametest.CommandGameTests.run;

import com.mojang.authlib.GameProfile;
import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.core.event.ServiceEvent;
import io.github.alexpitcher.railwaylink.core.operator.Role;
import io.github.alexpitcher.railwaylink.mtr.Events;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** The permission matrix of docs/permissions.md, through real command dispatch with sources that are not operators (permission level 0). */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class PermissionGameTests {
    private static ServerPlayer player(GameTestHelper h, String name) {
        var p = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.nameUUIDFromBytes(name.getBytes()), name));
        return p;
    }

    @GameTest(template = "empty", timeoutTicks = 800_000)
    public static void operatorAdministratorsManageOnlyTheirOwnStaffWithoutVanillaOp(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var reg = ServerState.operators();
            String x = "pmx" + f.suffixDigits(), y = "pmy" + f.suffixDigits();
            var xa = player(h, "pm_xa"); var xd = player(h, "pm_xd"); var ya = player(h, "pm_ya"); var stranger = player(h, "pm_none"); var xa2 = player(h, "pm_xa2"); var newbie = player(h, "pm_new"); var xa2S = xa2.createCommandSourceStack();
            reg.create("t", x, "X Rail", 0); reg.create("t", y, "Y Rail", 0);
            reg.setMember("t", x, xa.getUUID(), Role.ADMIN, 0);
            reg.setMember("t", x, xd.getUUID(), Role.DISPATCHER, 0);
            reg.setMember("t", y, ya.getUUID(), Role.ADMIN, 0);
            var xaS = xa.createCommandSourceStack(); var xdS = xd.createCommandSourceStack(); var yaS = ya.createCommandSourceStack(); var noneS = stranger.createCommandSourceStack();

            if (!installProfileCache(h, xa, xd, ya, stranger, xa2, newbie)) return;
            reg.setMember("t", x, xa2.getUUID(), Role.ADMIN, 0);
            // Every refusal below must come from the handler's authorisation (it runs before names resolve), not from a parse error.
            var d1 = run(h, xdS, "railwaylink operator member " + x + " add pm_none admin");
            if (d1.ok() || !String.join("|", d1.lines()).contains("Only an administrator") || reg.get(x).orElseThrow().members().containsKey(stranger.getUUID())) { h.fail("a dispatcher must not add staff: " + d1); return; }
            var d2 = run(h, noneS, "railwaylink operator member " + x + " add pm_none admin");
            if (d2.ok() || !String.join("|", d2.lines()).contains("Only an administrator") || reg.get(x).orElseThrow().members().containsKey(stranger.getUUID())) { h.fail("a stranger must not make themself an admin: " + d2); return; }
            var d3 = run(h, yaS, "railwaylink operator member " + x + " add pm_none dispatcher");
            if (d3.ok() || !String.join("|", d3.lines()).contains("Only an administrator") || reg.get(x).orElseThrow().members().containsKey(stranger.getUUID())) { h.fail("another operator's admin must not add staff: " + d3); return; }
            var d4 = run(h, yaS, "railwaylink operator member " + x + " remove pm_xd");
            if (d4.ok() || !reg.get(x).orElseThrow().members().containsKey(xd.getUUID())) { h.fail("another operator's admin must not remove staff: " + d4); return; }
            var a1 = run(h, xaS, "railwaylink operator member " + x + " add pm_new dispatcher");
            if (!a1.ok() || reg.get(x).orElseThrow().members().get(newbie.getUUID()) != Role.DISPATCHER) { h.fail("a company admin adds staff to its own operator without OP: " + a1); return; }
            var a2 = run(h, xaS, "railwaylink operator member " + x + " remove pm_new");
            if (!a2.ok() || reg.get(x).orElseThrow().members().containsKey(newbie.getUUID())) { h.fail("a company admin removes its own staff: " + a2); return; }
            var a3 = run(h, xa2S, "railwaylink operator member " + x + " add pm_xa2 dispatcher");
            if (!a3.ok() || reg.get(x).orElseThrow().members().get(xa2.getUUID()) != Role.DISPATCHER) { h.fail("an admin may demote themself while another admin remains: " + a3); return; }
            if (run(h, xa2S, "railwaylink operator member " + x + " add pm_xa2 admin").ok()) { h.fail("having demoted themself they may not promote themself again"); return; }
            var a4 = run(h, xaS, "railwaylink operator member " + x + " remove pm_xa");
            if (a4.ok() || reg.get(x).orElseThrow().members().get(xa.getUUID()) != Role.ADMIN) { h.fail("the last administrator cannot be removed: " + a4); return; }
            if (!reg.audit().stream().anyMatch(e -> e.action().equals("denied") && e.detail().contains("manage members of " + x))) { h.fail("refusals are audited"); return; }

            // global operations stay with server admins
            if (run(h, xaS, "railwaylink operator create pmz" + f.suffixDigits() + " Z").ok()) { h.fail("a company admin must not create operators"); return; }
            if (run(h, xaS, "railwaylink operator delete " + y).ok() || reg.get(y).isEmpty()) { h.fail("an administrator of another company must not delete this one"); return; }
            if (run(h, xaS, "railwaylink operator assign " + x + " depot \"" + f.alphaDepot + "\"").ok()) { h.fail("a company admin must not assign assets by itself"); return; }

            // visibility of the operator tree
            var mine = run(h, xaS, "railwaylink operator list");
            if (!mine.ok() || mine.lines().stream().noneMatch(l -> l.startsWith(x + ":")) || mine.lines().stream().anyMatch(l -> l.startsWith(y + ":"))) { h.fail("list shows only your own operators: " + mine); return; }
            if (run(h, xaS, "railwaylink operator info " + y).ok()) { h.fail("info of someone else's operator must be refused"); return; }
            if (!run(h, xaS, "railwaylink operator info " + x).ok()) { h.fail("info of your own operator works"); return; }

            // deleting your own company: its dispatcher cannot, its administrator can; someone else's stays refused (checked above)
            if (run(h, xa2S, "railwaylink operator delete " + x).ok() || reg.get(x).isEmpty()) { h.fail("a dispatcher must not delete the company"); return; }
            var del = run(h, xaS, "railwaylink operator delete " + x);
            if (!del.ok() || reg.get(x).isPresent()) { h.fail("a company's own administrator deletes it by command: " + del); return; }
            h.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 800_000)
    public static void eventsAndAgreementsAreStaffOnlyAndScoped(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var reg = ServerState.operators();
            String x = "pex" + f.suffixDigits(), y = "pey" + f.suffixDigits();
            var xs = player(h, "pe_x"); var ys = player(h, "pe_y"); reg.create("t", "pez" + f.suffixDigits(), "Z", 0); var none = player(h, "pe_none"); var both = player(h, "pe_both");
            reg.create("t", x, "X", 0); reg.create("t", y, "Y", 0);
            reg.setMember("t", x, xs.getUUID(), Role.DISPATCHER, 0);
            reg.setMember("t", y, ys.getUUID(), Role.DISPATCHER, 0);
            reg.setMember("t", x, both.getUUID(), Role.DISPATCHER, 0);
            reg.setMember("t", y, both.getUUID(), Role.DISPATCHER, 0);
            String dim = f.sim.dimension;
            String tagX = "ev-x-" + f.suffixDigits(), tagY = "ev-y-" + f.suffixDigits(), tagOther = "ev-dim-" + f.suffixDigits(), tagNone = "ev-unowned-" + f.suffixDigits();
            Events.publish(ServiceEvent.of(ServiceEvent.Type.DEPARTURE_CANCELLED, ServiceEvent.Status.REQUESTED, dim, "depot:1", 1, 1, x, "secret-actor-x", tagX));
            Events.publish(ServiceEvent.of(ServiceEvent.Type.DEPARTURE_CANCELLED, ServiceEvent.Status.REQUESTED, dim, "depot:2", 1, 1, y, "secret-actor-y", tagY));
            Events.publish(ServiceEvent.of(ServiceEvent.Type.DEPARTURE_CANCELLED, ServiceEvent.Status.REQUESTED, "minecraft/the_nether", "depot:3", 1, 1, x, "a", tagOther));
            Events.publish(ServiceEvent.of(ServiceEvent.Type.DEPARTURE_CANCELLED, ServiceEvent.Status.REQUESTED, dim, "depot:4", 1, 1, null, "a", tagNone));
            // 120 more of operator Y's: the limit must apply after filtering, so X's staff still see theirs.
            for (int i = 0; i < 120; i++) Events.publish(ServiceEvent.of(ServiceEvent.Type.DEPARTURE_HELD, ServiceEvent.Status.REQUESTED, dim, "depot:2", 1, i, "pez" + f.suffixDigits(), "noise", "noise"));

            Events.publish(ServiceEvent.of(ServiceEvent.Type.DEPARTURE_CANCELLED, ServiceEvent.Status.REQUESTED, "minecraft/the_nether", "depot:3", 1, 1, x, "a", tagOther));
            Events.publish(ServiceEvent.of(ServiceEvent.Type.DEPARTURE_CANCELLED, ServiceEvent.Status.REQUESTED, dim, "depot:4", 1, 1, null, "a", tagNone));
            String xSees = String.join("|", run(h, xs.createCommandSourceStack(), "railwaylink events 50").lines());
            if (!xSees.contains(tagX)) { h.fail("staff still see their own events after a flood of others': " + xSees); return; }
            if (xSees.contains(tagY) || xSees.contains("noise") || xSees.contains(tagNone) || xSees.contains(tagOther)) { h.fail("staff must not see other operators', unowned or other-dimension events: " + xSees); return; }
            String noneSees = String.join("|", run(h, none.createCommandSourceStack(), "railwaylink events 100").lines());
            if (noneSees.contains(tagX) || noneSees.contains(tagY) || noneSees.contains("noise") || noneSees.contains(tagNone)) { h.fail("a player with no operator sees no operational events: " + noneSees); return; }
            String bothSees = String.join("|", run(h, both.createCommandSourceStack(), "railwaylink events 100").lines());
            if (!bothSees.contains(tagX) || !bothSees.contains(tagY)) { h.fail("dual member sees both operators' events: " + bothSees); return; }
            var admin = h.getLevel().getServer().createCommandSourceStack();
            String adminSees = String.join("|", run(h, admin, "railwaylink events 100").lines());
            if (!adminSees.contains(tagNone) || !adminSees.contains(tagOther)) { h.fail("a server admin sees everything: " + adminSees); return; }

            // the dashboard applies the same rule, and a scoped admin sees only the workstation's operator
            var js = io.github.alexpitcher.railwaylink.dashboard.DashboardService.snapshot(new io.github.alexpitcher.railwaylink.dashboard.DashboardService.Viewer(xs.getUUID(), "x", false, dim)).toString();
            if (!js.contains(tagX) || js.contains(tagY) || js.contains(tagNone) || js.contains(tagOther) || js.contains("secret-actor-y")) { h.fail("dashboard events are scoped to the viewer's operator and dimension: " + js); return; }
            var nonejs = io.github.alexpitcher.railwaylink.dashboard.DashboardService.snapshot(new io.github.alexpitcher.railwaylink.dashboard.DashboardService.Viewer(none.getUUID(), "n", false, dim)).toString();
            if (nonejs.contains(tagX) || nonejs.contains(tagY) || nonejs.contains("secret-actor")) { h.fail("a stranger's dashboard has no operational events"); return; }
            var scoped = io.github.alexpitcher.railwaylink.dashboard.DashboardService.snapshot(new io.github.alexpitcher.railwaylink.dashboard.DashboardService.Viewer(new UUID(0, 1), "adm", true, dim, y)).toString();
            if (!scoped.contains(tagY) || scoped.contains(tagX) || scoped.contains(tagNone)) { h.fail("an admin through a workstation bound to Y sees only Y: " + scoped); return; }
            h.succeed();
        });
    }

    /** The GameTest server has no profile cache, and /operator member resolves names through it; give it one that knows these players. */
    private static boolean installProfileCache(GameTestHelper h, ServerPlayer... players) {
        try {
            var server = h.getLevel().getServer();
            if (server.getProfileCache() == null) {
                var repo = (com.mojang.authlib.GameProfileRepository) (names, agent, callback) -> { };
                var cache = new net.minecraft.server.players.GameProfileCache(repo, java.nio.file.Files.createTempFile("rl-profiles", ".json").toFile());
                // The cache lives in the server's final "services" record; swap in one that has it.
                var field = net.minecraft.server.MinecraftServer.class.getDeclaredField("services");
                field.setAccessible(true);
                Object old = field.get(server);
                var comps = old.getClass().getRecordComponents();
                var types = new Class<?>[comps.length];
                var args = new Object[comps.length];
                for (int i = 0; i < comps.length; i++) {
                    types[i] = comps[i].getType();
                    args[i] = types[i] == net.minecraft.server.players.GameProfileCache.class ? cache : comps[i].getAccessor().invoke(old);
                }
                field.set(server, old.getClass().getDeclaredConstructor(types).newInstance(args));
            }
            for (var p : players) server.getProfileCache().add(p.getGameProfile());
            return true;
        } catch (ReflectiveOperationException | java.io.IOException | RuntimeException e) {
            h.fail("could not give the test server a profile cache: " + e);
            return false;
        }
    }
}
