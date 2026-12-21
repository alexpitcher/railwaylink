package io.github.alexpitcher.railwaylink.gametest;

import com.mojang.authlib.GameProfile;
import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.console.RailwayConsole;
import io.github.alexpitcher.railwaylink.core.operator.Role;
import io.github.alexpitcher.railwaylink.mtr.MtrNetwork;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import static io.github.alexpitcher.railwaylink.gametest.CommandGameTests.run;

/**
 * The control desk is for acting, not watching (#9): a live train picked on the map is the one shown and withdrawn on the right, a departure picked on the left is
 * held in MTR, and a stranger at the same desk can do nothing. Runs the real session handling (selection, pinned occurrence, authority) against real MTR data.
 */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class ControlDeskGameTests {
    @GameTest(template = "empty", batch = "control-desk", timeoutTicks = 800_000)
    public static void aLiveTrainPickedOnTheMapIsTheOneActedOn(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var level = h.getLevel();
            var admin = level.getServer().createCommandSourceStack();
            var alice = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("desk-alice".getBytes()), "desk_alice"));
            var mallory = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("desk-mallory".getBytes()), "desk_mallory"));
            String dim = f.sim.dimension, opa = "dka" + f.suffixDigits(), depot = "\"" + f.alphaDepot + "\"", station = "\"" + f.stationA + "\"";
            for (String cmd : new String[] {"railwaylink operator create " + opa + " Desk Rail", "railwaylink operator assign " + opa + " depot " + depot, "railwaylink operator assign " + opa + " station " + station}) {
                if (!run(h, admin, cmd).ok()) { h.fail("setup failed: " + cmd); return; }
            }
            ServerState.operators().setMember("test", opa, alice.getUUID(), Role.DISPATCHER, 0);
            long did = -1;
            for (var d : f.sim.depots) if (d.getName().equals(f.alphaDepot)) did = d.getId();
            final long depotId = did;
            if (!run(h, admin, "railwaylink depot deploy " + depot).ok()) { h.fail("deploy refused"); return; }
            var desk = RailwayConsole.standalone("045", opa);
            var stranger = RailwayConsole.standalone("045", opa);
            String[] trainKey = {""};
            h.succeedWhen(() -> {
                CompoundTag v = desk.view(alice);
                var map = v.getCompound("map");
                if (map.getList("pins", 10).isEmpty()) throw new GameTestAssertException("the company's depot and station are pinned on the map");
                var live = map.getList("trains", 10);
                if (live.isEmpty()) throw new GameTestAssertException("no live train position yet");
                String key = live.getCompound(0).getString("key");
                if (!key.startsWith("t:")) throw new GameTestAssertException("a train key names a train: " + key);
                // pick the train on the map: it is the selection shown on the right, and the right offers its withdrawal
                desk.handle(alice, "select", key);
                var sel = desk.view(alice).getCompound("sel");
                if (!sel.getString("kind").equals("t") || sel.getBoolean("gone")) throw new GameTestAssertException("the picked train is the selection: " + sel);
                // a stranger (not in the company, not an admin) cannot drive the same desk
                stranger.handle(mallory, "wdask", key.substring(2));
                stranger.handle(mallory, "withdraw", key.substring(2));
                if (MtrNetwork.trains(dim, depotId).stream().noneMatch(t -> t.onRoute())) throw new GameTestAssertException("a stranger's withdraw must change nothing");
                // withdrawal takes two presses on the same train, and the second removes exactly that vehicle from MTR
                String bare = key.substring(2);
                String[] p = bare.split(":");
                long vid = Long.parseUnsignedLong(p[2], 16);
                desk.handle(alice, "withdraw", bare);   // without the first press: refused
                if (MtrNetwork.trains(dim, depotId).stream().noneMatch(t -> t.vehicleId() == vid)) throw new GameTestAssertException("one press must not withdraw");
                desk.handle(alice, "wdask", bare);
                desk.handle(alice, "withdraw", bare);
                trainKey[0] = bare;
                if (MtrNetwork.trains(dim, depotId).stream().anyMatch(t -> t.vehicleId() == vid && t.onRoute())) throw new GameTestAssertException("the confirmed withdraw should remove that train");
                var after = desk.view(alice);
                if (!after.getCompound("sel").getBoolean("gone")) throw new GameTestAssertException("a withdrawn train is gone from the selection too: " + after.getCompound("sel"));
            });
        });
    }

    @GameTest(template = "empty", batch = "control-desk", timeoutTicks = 800_000)
    public static void aDepartureSelectedOnTheLeftStaysThatOccurrenceWhenHeld(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var level = h.getLevel();
            var admin = level.getServer().createCommandSourceStack();
            var alice = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("desk-bob".getBytes()), "desk_bob"));
            String opa = "dkb" + f.suffixDigits(), depot = "\"" + f.alphaDepot + "\"";
            for (String cmd : new String[] {"railwaylink operator create " + opa + " Desk Rail", "railwaylink operator assign " + opa + " depot " + depot}) {
                if (!run(h, admin, cmd).ok()) { h.fail("setup failed: " + cmd); return; }
            }
            ServerState.operators().setMember("test", opa, alice.getUUID(), Role.DISPATCHER, 0);
            var desk = RailwayConsole.standalone("045", opa);
            h.succeedWhen(() -> {
                var deps = desk.view(alice).getList("deps", 10);
                if (deps.isEmpty()) throw new GameTestAssertException("no upcoming departure yet");
                String key = deps.getCompound(0).getString("key");
                desk.handle(alice, "select", "d:" + key);
                var sel = desk.view(alice).getCompound("sel");
                if (!sel.getString("kind").equals("d") || sel.getBoolean("stale")) throw new GameTestAssertException("the clicked departure is the selection: " + sel);
                desk.handle(alice, "hold", "");
                var row = desk.view(alice).getList("deps", 10).stream().map(t -> (CompoundTag) t).filter(t -> t.getString("key").equals(key)).findFirst().orElse(null);
                var heldSel = desk.view(alice).getCompound("sel");
                if (heldSel.getBoolean("gone") || !heldSel.getString("state").startsWith("hold")) throw new GameTestAssertException("a held departure stays selected, as held, even if it leaves the upcoming list: " + heldSel + " row=" + row);
                desk.handle(alice, "release", "");
                var after = desk.view(alice).getCompound("sel");
                if (after.getBoolean("gone") || after.getString("state").equals("hold-held")) throw new GameTestAssertException("the selected held departure can be released from the desk: " + after);
            });
        });
    }

    @GameTest(template = "empty", batch = "control-desk", timeoutTicks = 800_000)
    public static void theMapZoomsAndPansWithoutLosingTheSelection(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var level = h.getLevel();
            var admin = level.getServer().createCommandSourceStack();
            var alice = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("desk-carol".getBytes()), "desk_carol"));
            String opa = "dkc" + f.suffixDigits(), depot = "\"" + f.alphaDepot + "\"";
            for (String cmd : new String[] {"railwaylink operator create " + opa + " Desk Rail", "railwaylink operator assign " + opa + " depot " + depot}) {
                if (!run(h, admin, cmd).ok()) { h.fail("setup failed: " + cmd); return; }
            }
            ServerState.operators().setMember("test", opa, alice.getUUID(), Role.DISPATCHER, 0);
            var desk = RailwayConsole.standalone("045", opa);
            var pins = desk.view(alice).getCompound("map").getList("pins", 10);
            if (pins.isEmpty()) { h.fail("the company's depot is pinned"); return; }
            String key = pins.getCompound(0).getString("key");
            desk.handle(alice, "select", key);
            desk.handle(alice, "mzoom+", "");
            var zoomed = desk.view(alice);
            if (zoomed.getCompound("map").getInt("zoom") != 1) { h.fail("zoom in is one step: " + zoomed.getCompound("map")); return; }
            if (!zoomed.getString("selected").equals(key)) { h.fail("zooming keeps the selection"); return; }
            desk.handle(alice, "mpan", "r");
            if (!desk.view(alice).getString("selected").equals(key)) { h.fail("panning keeps the selection"); return; }
            desk.handle(alice, "mfit", "");
            if (desk.view(alice).getCompound("map").getInt("zoom") != 0) { h.fail("fit resets the zoom"); return; }
            desk.handle(alice, "mpan", "r");   // panning at full fit does nothing
            if (desk.view(alice).getCompound("map").getList("pins", 10).size() != pins.size()) { h.fail("a fitted map still shows every pin"); return; }
            h.succeed();
        });
    }
    @GameTest(template = "empty", batch = "control-desk", timeoutTicks = 800_000)
    public static void aStationPickedOnTheMapShowsItsOwnDetail(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var level = h.getLevel();
            var admin = level.getServer().createCommandSourceStack();
            var alice = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("desk-dora".getBytes()), "desk_dora"));
            String opa = "dkd" + f.suffixDigits();
            for (String cmd : new String[] {"railwaylink operator create " + opa + " Desk Rail", "railwaylink operator assign " + opa + " station \"" + f.stationA + "\""}) {
                if (!run(h, admin, cmd).ok()) { h.fail("setup failed: " + cmd); return; }
            }
            ServerState.operators().setMember("test", opa, alice.getUUID(), Role.DISPATCHER, 0);
            var desk = RailwayConsole.standalone("045", opa);
            var pins = desk.view(alice).getCompound("map").getList("pins", 10);
            String key = "";
            for (int i = 0; i < pins.size(); i++) if (pins.getCompound(i).getString("key").startsWith("s:")) key = pins.getCompound(i).getString("key");
            if (key.isEmpty()) { h.fail("the company's station is a pin on the map: " + pins); return; }
            desk.handle(alice, "select", key);
            var sel = desk.view(alice).getCompound("sel");
            if (!sel.getString("kind").equals("s") || sel.getBoolean("gone")) { h.fail("a picked station is the selection: " + sel); return; }
            if (!sel.getString("title").equals(f.stationA)) { h.fail("the selection names the station picked: " + sel); return; }
            if (!sel.contains("here") || !sel.contains("bound")) { h.fail("the station detail carries its trains and departures: " + sel); return; }
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "control-desk", timeoutTicks = 800_000)
    public static void deskAuthorityFollowsMembershipAndTwoCompaniesDoNotLeak(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var level = h.getLevel();
            var admin = level.getServer().createCommandSourceStack();
            var alice = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("desk-erin".getBytes()), "desk_erin"));
            var bob = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("desk-finn".getBytes()), "desk_finn"));
            String opa = "dke" + f.suffixDigits(), opb = "dkf" + f.suffixDigits();
            for (String cmd : new String[] {"railwaylink operator create " + opa + " Alpha Rail", "railwaylink operator assign " + opa + " depot \"" + f.alphaDepot + "\"",
                    "railwaylink operator create " + opb + " Beta Rail", "railwaylink operator assign " + opb + " depot \"" + f.betaDepot + "\""}) {
                if (!run(h, admin, cmd).ok()) { h.fail("setup failed: " + cmd); return; }
            }
            var reg = ServerState.operators();
            reg.setMember("test", opa, alice.getUUID(), Role.DISPATCHER, 0);
            reg.setMember("test", opb, bob.getUUID(), Role.DISPATCHER, 0);
            String uidA = reg.get(opa).get().uid();
            if (!RailwayConsole.mayUse(alice.getUUID(), false, opa, uidA)) { h.fail("a member may use their company's desk"); return; }
            if (RailwayConsole.mayUse(bob.getUUID(), false, opa, uidA)) { h.fail("a member of another company may not"); return; }
            if (!RailwayConsole.mayUse(bob.getUUID(), true, opa, uidA)) { h.fail("a server admin may"); return; }
            if (RailwayConsole.mayUse(alice.getUUID(), false, opa, "some-other-company-uid")) { h.fail("a desk bound to a company that was deleted and recreated is dead"); return; }
            var deskA = RailwayConsole.standalone("045", opa);
            var deskB = RailwayConsole.standalone("045", opb);
            var pinsA = deskA.view(alice).getCompound("map").getList("pins", 10);
            var pinsB = deskB.view(bob).getCompound("map").getList("pins", 10);
            if (pinsA.isEmpty() || pinsB.isEmpty()) { h.fail("each company sees its own depot"); return; }
            String keyA = pinsA.getCompound(0).getString("key"), keyB = pinsB.getCompound(0).getString("key");
            if (keyA.equals(keyB)) { h.fail("two companies' depots are different pins"); return; }
            for (int i = 0; i < pinsB.size(); i++) if (pinsB.getCompound(i).getString("key").equals(keyA)) { h.fail("company B must not see company A's depot"); return; }
            deskB.handle(bob, "select", keyA);   // B aims at A's depot: it must not become B's selection or show A's data
            var leaked = deskB.view(bob).getCompound("sel");
            if (!leaked.getBoolean("gone") && !leaked.getString("title").isEmpty()) { h.fail("a desk must not describe another company's depot: " + leaked); return; }
            deskA.handle(alice, "select", keyA);
            if (!deskB.view(bob).getString("selected").isEmpty() && deskB.view(bob).getString("selected").equals(keyA) && !deskB.view(bob).getCompound("sel").getBoolean("gone")) { h.fail("A's selection must not move B's desk"); return; }
            // a removed member loses the desk at once
            reg.removeMember("test", opa, alice.getUUID(), 0);
            if (RailwayConsole.mayUse(alice.getUUID(), false, opa, uidA)) { h.fail("a removed member may no longer use the desk"); return; }
            deskA.handle(alice, "mzoom+", "");
            if (deskA.view(alice).getCompound("map").getInt("zoom") != 0) { h.fail("a removed member's clicks change nothing"); return; }
            h.succeed();
        });
    }
}
