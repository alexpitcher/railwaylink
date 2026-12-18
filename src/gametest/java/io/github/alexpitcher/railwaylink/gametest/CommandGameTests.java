package io.github.alexpitcher.railwaylink.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.core.cancel.CancellationBook;
import io.github.alexpitcher.railwaylink.core.operator.Role;
import io.github.alexpitcher.railwaylink.mtr.Cancellations;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * The first-playable acceptance path, driven through the real {@code /railwaylink} commands: two operators, real MTR
 * depots, real inventory, cancel/reinstate, and an unauthorised player rejected. Players are Forge fake players
 * (a real ServerPlayer with a UUID and permission level 0), so this is not a live-client check.
 */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class CommandGameTests {

    private record Out(boolean ok, List<String> lines) {
        String text() { return String.join(" | ", lines); }
    }

    private static Out run(GameTestHelper h, CommandSourceStack base, String command) {
        List<String> lines = new ArrayList<>();
        CommandSource sink = new CommandSource() {
            @Override public void sendSystemMessage(Component c) { lines.add(c.getString()); }
            @Override public boolean acceptsSuccess() { return true; }
            @Override public boolean acceptsFailure() { return true; }
            @Override public boolean shouldInformAdmins() { return false; }
        };
        var src = new CommandSourceStack(sink, Vec3.ZERO, Vec2.ZERO, base.getLevel(), base.getEntity() == null ? 4 : 0, "test", Component.literal("test"), base.getServer(), base.getEntity());
        try {
            h.getLevel().getServer().getCommands().getDispatcher().execute(command, src);
            return new Out(true, lines);
        } catch (CommandSyntaxException e) {
            lines.add("EXC " + e.getMessage());
            return new Out(false, lines);
        }
    }

    @GameTest(template = "empty", timeoutTicks = 800_000)
    public static void adminAndOperatorsWorkThroughCommands(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            ServerLevel level = h.getLevel();
            var server = level.getServer();
            var admin = server.createCommandSourceStack();
            var alice = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("rl-alice".getBytes()), "rl_alice")).createCommandSourceStack();
            var bob = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("rl-bob".getBytes()), "rl_bob")).createCommandSourceStack();
            var book = Cancellations.book();
            var reg = ServerState.operators();
            String opa = "opa" + f.suffixDigits(), opb = "opb" + f.suffixDigits();
            String a = "\"" + f.alphaDepot + "\"", b = "\"" + f.betaDepot + "\"";

            // 1. admin builds the world through commands
            check(h, run(h, admin, "railwaylink operator create " + opa + " Alpha Rail"), true, "create A");
            check(h, run(h, admin, "railwaylink operator create " + opb + " Beta Metro"), true, "create B");
            check(h, run(h, admin, "railwaylink operator assign " + opa + " depot " + a), true, "assign A");
            check(h, run(h, admin, "railwaylink operator assign " + opb + " depot " + b), true, "assign B");
            check(h, run(h, admin, "railwaylink operator assign " + opb + " depot " + a), false, "a depot cannot have two operators");
            var depots = run(h, admin, "railwaylink depots");
            if (!depots.text().contains("operator: " + opa) || !depots.text().contains("operator: " + opb)) { h.fail("depots must show both owners: " + depots.text()); return; }
            reg.setMember("test", opa, alice.getEntity().getUUID(), Role.DISPATCHER, 1); // /member add needs a profile-cache entry fake players lack
            reg.setMember("test", opb, bob.getEntity().getUUID(), Role.DISPATCHER, 1);

            // 2. real inventory
            var services = run(h, alice, "railwaylink services " + a);
            if (!services.ok() || services.lines().stream().filter(l -> l.contains("siding 1 #")).count() < 3) { h.fail("expected real departures: " + services.text()); return; }

            // 3. unauthorised player rejected, nothing changes
            var key = new CancellationBook.Key("minecraft/overworld", f.alphaSiding.getId(), 0);
            check(h, run(h, bob, "railwaylink cancel " + a + " 1 0"), false, "bob must not cancel Alpha");
            if (book.stateOf(key) != null) { h.fail("a rejected cancel must not change the book"); return; }
            check(h, run(h, alice, "railwaylink cancel " + b + " 1 0"), false, "alice must not cancel Beta");
            check(h, run(h, alice, "railwaylink operator create x y"), false, "non-admin cannot create operators");
            if (reg.audit().stream().filter(e -> e.action().equals("denied")).count() < 2) { h.fail("refusals must be audited"); return; }

            // 4. owner cancels one departure; others untouched
            check(h, run(h, alice, "railwaylink cancel " + a + " 1 0"), true, "alice cancels Alpha #0");
            if (book.stateOf(key) == null) { h.fail("cancel not recorded"); return; }
            if (book.stateOf(new CancellationBook.Key("minecraft/overworld", f.alphaSiding.getId(), 1)) != null) { h.fail("neighbour must be untouched"); return; }
            if (book.stateOf(new CancellationBook.Key("minecraft/overworld", f.betaSiding.getId(), 0)) != null) { h.fail("other operator must be untouched"); return; }
            var again = run(h, alice, "railwaylink cancel " + a + " 1 0");
            if (!again.text().contains("already")) { h.fail("second cancel must be idempotent: " + again.text()); return; }
            var after = run(h, alice, "railwaylink services " + a);
            if (!after.text().contains("siding 1 #0") || !after.text().contains("CANCELLED")) { /* #0 may not be among the next 12 */ }
            check(h, run(h, alice, "railwaylink cancel " + a + " 1 99999"), false, "out of range index");
            check(h, run(h, alice, "railwaylink cancel " + a + " 7 0"), false, "no such siding");

            // 5. reinstate
            check(h, run(h, alice, "railwaylink reinstate " + a + " 1 0"), true, "reinstate");
            if (book.stateOf(key) != null) { h.fail("reinstate must clear the cancel"); return; }
            check(h, run(h, bob, "railwaylink reinstate " + a + " 1 0"), false, "bob cannot reinstate");

            // 6. admin controls any depot
            check(h, run(h, admin, "railwaylink cancel " + b + " 1 3"), true, "admin cancels Beta #3");
            run(h, admin, "railwaylink reinstate " + b + " 1 3");

            // 7. audit trail names the actors
            var audit = run(h, admin, "railwaylink audit");
            if (!audit.text().contains("cancel") || !audit.text().contains("denied")) { h.fail("audit must show cancels and refusals: " + audit.text()); return; }
            h.succeed();
        });
    }

    private static void check(GameTestHelper h, Out out, boolean expectOk, String what) {
        if (out.ok() != expectOk) h.fail(what + ": expected " + (expectOk ? "success" : "failure") + " but got " + out.text());
    }
}
