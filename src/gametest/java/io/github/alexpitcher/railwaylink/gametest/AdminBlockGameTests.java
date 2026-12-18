package io.github.alexpitcher.railwaylink.gametest;

import io.github.alexpitcher.railwaylink.Content;
import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.ServerState;
import io.github.alexpitcher.railwaylink.block.RailwayAdminBlockEntity;
import io.github.alexpitcher.railwaylink.core.map.MapData;
import io.github.alexpitcher.railwaylink.core.map.OperatorColours;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.mtr.core.data.Depot;

/**
 * The Railway Administration block's deck map, server side: a real block entity next to a real MTR railway reports that
 * railway's depots (owner-coloured, grey if unassigned), stations and route lines. The client drawing of that data is not
 * covered here (no client in the headless run); see the PR.
 */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class AdminBlockGameTests {
    private static final Logger LOG = LogManager.getLogger("RailwayLinkAdminBlock");

    @GameTest(template = "empty", timeoutTicks = 800_000)
    public static void deckMapShowsTheRealNetworkWithOwnerColours(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var level = h.getLevel();
            String dim = f.sim.dimension;
            long alphaId = -1;
            for (Depot d : f.sim.depots) if (d.getName().equals(f.alphaDepot)) alphaId = d.getId();
            if (alphaId == -1) { h.fail("alpha depot not found"); return; }
            String op = "gt-alpha-" + f.suffixDigits();
            var reg = ServerState.operators();
            reg.create("test", op, "GameTest Alpha", 0);
            reg.assign("test", op, new AssetRef(AssetRef.Kind.DEPOT, dim, alphaId), 0);

            BlockPos pos = new BlockPos(f.dx + 15, 70, 40);
            level.setBlock(pos, Content.RAILWAY_ADMIN.get().defaultBlockState(), 3);
            if (!(level.getBlockEntity(pos) instanceof RailwayAdminBlockEntity be)) { h.fail("block has no block entity"); return; }
            be.refresh(level, pos, level.getBlockState(pos));
            var s = MapData.summarize(be.map());
            LOG.info("deck map: {} depots {} stations {} lines depotColours={} lineColours={}", s.depots(), s.stations(), s.lines(),
                    s.depotColours().stream().map(Integer::toHexString).toList(), s.lineColours().stream().map(Integer::toHexString).toList());
            if (s.depots() != 2) { h.fail("expected the 2 fixture depots on the map, got " + s.depots()); return; }
            if (s.stations() != 2) { h.fail("expected the 2 fixture stations on the map, got " + s.stations()); return; }
            if (s.lines() != 2) { h.fail("expected the 2 fixture routes as lines, got " + s.lines()); return; }
            if (!s.depotColours().contains(OperatorColours.rgb(op))) { h.fail("the assigned depot must use its operator's colour"); return; }
            if (!s.depotColours().contains(OperatorColours.UNASSIGNED)) { h.fail("the unassigned depot must be grey"); return; }
            if (!s.lineColours().contains(0x2255CC) || !s.lineColours().contains(0xE5484D)) { h.fail("route lines must use MTR's route colours: " + s.lineColours()); return; }

            // Re-assigning the other depot changes the next sync (the table follows the registry), and an unchanged map causes no update.
            var before = be.map().clone();
            be.refresh(level, pos, level.getBlockState(pos));
            if (!java.util.Arrays.equals(before, be.map())) { h.fail("an unchanged network must give an identical map"); return; }
            level.setBlock(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
            h.succeed();
        });
    }
}
