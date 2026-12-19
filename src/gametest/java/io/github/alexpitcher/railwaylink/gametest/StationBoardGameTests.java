package io.github.alexpitcher.railwaylink.gametest;

import io.github.alexpitcher.railwaylink.Content;
import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.block.StationBoardBlockEntity;
import io.github.alexpitcher.railwaylink.core.board.Board;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** The station board shows MTR's own predictions for its station, and nothing for an unbound one. */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class StationBoardGameTests {

    /** MTR produces predictions on its simulator thread; wait (bounded) until the board has some. */
    private static void awaitLines(GameTestHelper h, StationBoardBlockEntity board, net.minecraft.core.BlockPos abs, int triesLeft, Runnable then) {
        var level = h.getLevel();
        board.refresh(level, abs, level.getBlockState(abs));
        if (!board.lines().isEmpty()) { then.run(); return; }
        if (triesLeft <= 0) { h.fail("MTR gave the board no predictions for a station its routes serve"); return; }
        h.runAfterDelay(20, () -> awaitLines(h, board, abs, triesLeft - 1, then));
    }

    @GameTest(template = "empty", timeoutTicks = 800_000)
    public static void boardShowsMtrsPredictionsForItsStation(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var level = h.getLevel();
            var station = f.sim.stations.stream().filter(s -> s.getName().equals(f.stationA)).findFirst().orElseThrow();
            var rel = new net.minecraft.core.BlockPos(1, 2, 1);
            h.setBlock(rel, Content.STATION_BOARD.get());
            var abs = h.absolutePos(rel);
            var board = (StationBoardBlockEntity) level.getBlockEntity(abs);
            board.refresh(level, abs, level.getBlockState(abs));
            if (!board.lines().isEmpty()) { h.fail("an unbound board shows nothing"); return; }
            board.bind(station.getId(), station.getName());
            awaitLines(h, board, abs, 20, () -> {
                if (board.lines().size() > Board.LINES) { h.fail("board lines: " + board.lines()); return; }
                var client = new StationBoardBlockEntity(abs, level.getBlockState(abs));
                client.handleUpdateTag(board.getUpdateTag());
                if (!client.lines().equals(board.lines()) || !client.stationName().equals(station.getName())) { h.fail("clients must receive exactly the board's text: " + client.lines()); return; }
                var reloaded = new StationBoardBlockEntity(abs, level.getBlockState(abs));
                reloaded.load(board.saveWithFullMetadata());
                if (reloaded.stationId() != station.getId()) { h.fail("the binding must persist"); return; }
                board.bind(-1, "");
                board.refresh(level, abs, level.getBlockState(abs));
                if (!board.lines().isEmpty()) { h.fail("after unbinding it shows nothing"); return; }
                h.succeed();
            });
        });
    }
}
