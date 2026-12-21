package io.github.alexpitcher.railwaylink.gametest;

import com.mojang.authlib.GameProfile;
import io.github.alexpitcher.railwaylink.Content;
import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.bind.BindService;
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

/** The first-bind setup path (the same service the screen uses): who may bind, what they may bind to, and that standing away refuses. */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class BindSetupGameTests {

    private static ServerPlayer player(GameTestHelper h, String name) {
        return FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.nameUUIDFromBytes(name.getBytes()), name));
    }

    private static void standNextTo(ServerPlayer p, BlockPos block) {
        p.moveTo(block.getX() + 0.5, block.getY() + 1, block.getZ() + 1.5, 0f, 0f);
    }

    @GameTest(template = "empty", timeoutTicks = 800_000)
    public static void workstationSetupFollowsOperatorAuthority(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var level = h.getLevel();
            var reg = ServerState.operators();
            String op = "bsx" + f.suffixDigits();
            var admin = player(h, "bs-admin");
            var member = player(h, "bs-member");
            var stranger = player(h, "bs-stranger");
            reg.create("t", op, "Setup Rail", 0);
            reg.setMember("t", op, admin.getUUID(), Role.ADMIN, 0);
            reg.setMember("t", op, member.getUUID(), Role.DISPATCHER, 0);

            var wsRel = new BlockPos(1, 2, 1);
            h.setBlock(wsRel, Content.RAILWAY_WORKSTATION.get());
            var wsAbs = h.absolutePos(wsRel);
            var ws = (WorkstationBlockEntity) level.getBlockEntity(wsAbs);

            standNextTo(member, wsAbs);
            var refused = BindService.bindWorkstation(member, ws, op);
            if (refused.ok() || ws.operator() != null) { h.fail("a member who is not an administrator must not bind a workstation: " + refused.message()); return; }

            standNextTo(admin, wsAbs);
            if (!BindService.operatorChoices(admin).stream().anyMatch(o -> o.id().equals(op))) { h.fail("the administrator's first-bind list must include their operator"); return; }
            var done = BindService.bindWorkstation(admin, ws, op);
            if (!done.ok() || !op.equals(ws.operator())) { h.fail("an administrator binds the workstation through the setup path: " + done.message()); return; }

            standNextTo(stranger, wsAbs);
            var far = player(h, "bs-far");
            far.moveTo(wsAbs.getX() + 40.5, wsAbs.getY(), wsAbs.getZ() + 0.5, 0f, 0f);
            if (BindService.bindWorkstation(far, ws, null).ok() || !op.equals(ws.operator())) { h.fail("standing 40 blocks away must not unbind it"); return; }
            h.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 800_000)
    public static void boardSetupBindsOnlyWhatItsStationAdministratorAllows(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var level = h.getLevel();
            var reg = ServerState.operators();
            String dim = f.sim.dimension, op = "bsb" + f.suffixDigits();
            var admin = player(h, "bsb-admin");
            var stranger = player(h, "bsb-stranger");
            reg.create("t", op, "Board Rail", 0);
            reg.setMember("t", op, admin.getUUID(), Role.ADMIN, 0);
            var stA = f.sim.stations.stream().filter(s -> s.getName().equals(f.stationA)).findFirst().orElseThrow();
            reg.assign("t", op, new AssetRef(AssetRef.Kind.STATION, dim, stA.getId()), 0);

            var bdRel = new BlockPos(5, 2, 1);
            h.setBlock(bdRel, Content.STATION_BOARD.get());
            var bdAbs = h.absolutePos(bdRel);
            var board = (StationBoardBlockEntity) level.getBlockEntity(bdAbs);

            standNextTo(stranger, bdAbs);
            var expected = BindService.stationFor(stranger, bdAbs);
            var outsider = BindService.bindBoard(stranger, board, true, null);
            if (outsider.ok() || board.bound()) { h.fail("a stranger must not put a board on a station: " + outsider.message()); return; }

            standNextTo(admin, bdAbs);
            var out = BindService.bindBoard(admin, board, true, null);
            if (expected.isEmpty()) {
                if (out.ok() || board.bound()) { h.fail("no station within reach means no binding: " + out.message()); return; }
            } else if (!out.ok() || board.stationId() != expected.get().ref().mtrId()) {
                h.fail("the board binds to the station it stands in when its administrator sets it up: " + out.message()); return;
            }
            h.succeed();
        });
    }
}
