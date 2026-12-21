package io.github.alexpitcher.railwaylink.gametest;

import static io.github.alexpitcher.railwaylink.gametest.CommandGameTests.run;

import com.mojang.authlib.GameProfile;
import io.github.alexpitcher.railwaylink.Content;
import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.block.StationBoardBlockEntity;
import io.github.alexpitcher.railwaylink.block.WorkstationBlockEntity;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.core.operator.Role;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Two real operators: only the current owner (or a server admin) may take a bound workstation or board away from it. */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class RebindGameTests {

    private static ServerPlayer player(GameTestHelper h, String name) {
        return FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.nameUUIDFromBytes(name.getBytes()), name));
    }

    /** What the command would have seen: the hit, the block there, and where both players stand (two players aimed at one block can push each other off a thin outline). */
    private static String describePick(ServerPlayer p, ServerPlayer other) {
        var hit = p.pick(6.0, 0f, false);
        String at = hit instanceof net.minecraft.world.phys.BlockHitResult bh
                ? bh.getType() + " " + bh.getBlockPos() + " " + bh.getDirection() + " " + p.level().getBlockState(bh.getBlockPos()).getBlock()
                : String.valueOf(hit.getType());
        return at + "; player=" + p.position() + " rot=" + p.getXRot() + "/" + p.getYRot() + "; other=" + other.position();
    }

    private static void lookDownAt(ServerPlayer p, BlockPos block) {
        p.moveTo(block.getX() + 0.5, block.getY() + 3, block.getZ() + 0.5, 0f, 90f);
    }

    @GameTest(template = "empty", timeoutTicks = 800_000)
    public static void workstationsAndBoardsCannotBeHijacked(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var level = h.getLevel();
            var reg = ServerState.operators();
            var admin = level.getServer().createCommandSourceStack();
            String dim = f.sim.dimension, x = "rbx" + f.suffixDigits(), y = "rby" + f.suffixDigits();
            var xa = player(h, "rb-xa"); var ya = player(h, "rb-ya");
            reg.create("t", x, "X Rail", 0); reg.create("t", y, "Y Rail", 0);
            reg.setMember("t", x, xa.getUUID(), Role.ADMIN, 0);
            reg.setMember("t", y, ya.getUUID(), Role.ADMIN, 0);
            var stA = f.sim.stations.stream().filter(s -> s.getName().equals(f.stationA)).findFirst().orElseThrow();
            var stB = f.sim.stations.stream().filter(s -> s.getName().equals(f.stationB)).findFirst().orElseThrow();
            reg.assign("t", x, new AssetRef(AssetRef.Kind.STATION, dim, stA.getId()), 0);
            reg.assign("t", y, new AssetRef(AssetRef.Kind.STATION, dim, stB.getId()), 0);

            var wsRel = new BlockPos(1, 2, 1); var bdRel = new BlockPos(5, 2, 1);
            h.setBlock(wsRel, Content.RAILWAY_WORKSTATION.get()); h.setBlock(bdRel, Content.STATION_BOARD.get());
            // a look from above must reach the workstation, not a block the world put on top of it (the terrain here depends on the fixture's position)
            for (var top : new BlockPos[] {wsRel, bdRel}) for (int up = 1; up <= 3; up++) h.setBlock(top.above(up), net.minecraft.world.level.block.Blocks.AIR);
            var wsAbs = h.absolutePos(wsRel); var bdAbs = h.absolutePos(bdRel);
            var ws = (WorkstationBlockEntity) level.getBlockEntity(wsAbs);
            var board = (StationBoardBlockEntity) level.getBlockEntity(bdAbs);

            // workstation: X's administrator claims it; Y's administrator cannot take it, X's can release it, then Y may claim it.
            lookDownAt(xa, wsAbs); lookDownAt(ya, wsAbs);
            var bindWs = run(h, xa.createCommandSourceStack(), "railwaylink workstation bind " + x);
            if (!bindWs.ok()) { h.fail("owner binds an unbound workstation: " + bindWs.text() + " [ws=" + wsAbs + " hit=" + describePick(xa, ya) + "]"); return; }
            if (run(h, ya.createCommandSourceStack(), "railwaylink workstation bind " + y).ok() || !x.equals(ws.operator())) { h.fail("another operator's admin must not rebind a bound workstation"); return; }
            if (run(h, ya.createCommandSourceStack(), "railwaylink workstation unbind").ok() || !x.equals(ws.operator())) { h.fail("another operator's admin must not unbind it"); return; }
            if (!run(h, xa.createCommandSourceStack(), "railwaylink workstation unbind").ok() || ws.operator() != null) { h.fail("the owner unbinds"); return; }
            if (!run(h, ya.createCommandSourceStack(), "railwaylink workstation bind " + y).ok() || !y.equals(ws.operator())) { h.fail("unbound equipment stays configurable"); return; }

            // board: bound to X's station A.
            lookDownAt(xa, bdAbs); lookDownAt(ya, bdAbs);
            var bindBd = run(h, xa.createCommandSourceStack(), "railwaylink board bind \"" + f.stationA + "\"");
            if (!bindBd.ok() || !board.bound()) { h.fail("owner binds the board to its station: " + bindBd.text() + " [board=" + bdAbs + " hit=" + describePick(xa, ya) + "]"); return; }
            if (run(h, ya.createCommandSourceStack(), "railwaylink board unbind").ok() || !board.bound()) { h.fail("a stranger must not unbind a bound board"); return; }
            if (run(h, ya.createCommandSourceStack(), "railwaylink board bind \"" + f.stationB + "\"").ok() || board.stationId() != stA.getId()) { h.fail("another station's admin must not repoint the board"); return; }
            var nobody = player(h, "rb-nobody"); lookDownAt(nobody, bdAbs);
            if (run(h, nobody.createCommandSourceStack(), "railwaylink board unbind").ok() || !board.bound()) { h.fail("a player with no operator must not unbind it"); return; }
            if (!run(h, xa.createCommandSourceStack(), "railwaylink board unbind").ok() || board.bound()) { h.fail("the owner unbinds"); return; }
            if (!run(h, ya.createCommandSourceStack(), "railwaylink board bind \"" + f.stationB + "\"").ok() || board.stationId() != stB.getId()) { h.fail("unbound board is configurable by an authorised admin"); return; }
            h.succeed();
        });
    }
}
