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
        if (triesLeft <= 0) { h.fail("MTR gave the board no predictions for a station its routes serve; formatted=" + Board.lines(io.github.alexpitcher.railwaylink.mtr.MtrNetwork.arrivals(level.dimension().location().toString().replace(":", "/"), board.stationId(), 12)) + " dimId=" + io.github.alexpitcher.railwaylink.mtr.MtrNetwork.dimensionId(level.dimension().location().toString()) + " vs " + level.dimension().location().toString().replace(":", "/") + " stationId=" + board.stationId()); return; }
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
            // MTR ids are random longs and half of them are negative: a negative id must count as bound and survive a save.
            board.bind(-5L, "Negative");
            var negative = new StationBoardBlockEntity(abs, level.getBlockState(abs));
            negative.load(board.saveWithFullMetadata());
            if (!board.bound() || !negative.bound() || negative.stationId() != -5L) { h.fail("a negative station id must be a valid binding"); return; }
            board.bind(station.getId(), station.getName());
            awaitLines(h, board, abs, 20, () -> {
                if (board.lines().size() > Board.LINES) { h.fail("board lines: " + board.lines()); return; }
                var client = new StationBoardBlockEntity(abs, level.getBlockState(abs));
                client.handleUpdateTag(board.getUpdateTag());
                if (!client.lines().equals(board.lines()) || !client.stationName().equals(station.getName())) { h.fail("clients must receive exactly the board's text: " + client.lines()); return; }
                var reloaded = new StationBoardBlockEntity(abs, level.getBlockState(abs));
                reloaded.load(board.saveWithFullMetadata());
                if (!reloaded.bound() || reloaded.stationId() != station.getId()) { h.fail("the binding must persist"); return; }
                board.unbind();
                board.refresh(level, abs, level.getBlockState(abs));
                if (!board.lines().isEmpty()) { h.fail("after unbinding it shows nothing"); return; }
                h.succeed();
            });
        });
    }

    /** Held and cancelled departures are removed from MTR's predictions, so the board must say so rather than look like normal service. */
    @GameTest(template = "empty", batch = "board-disruption", timeoutTicks = 800_000)
    public static void boardSaysWhenServiceIsHeldOrCancelledAndClearsWhenRestored(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var level = h.getLevel();
            var station = f.sim.stations.stream().filter(s -> s.getName().equals(f.stationA)).findFirst().orElseThrow();
            var rel = new net.minecraft.core.BlockPos(1, 2, 1);
            h.setBlock(rel, Content.STATION_BOARD.get());
            var abs = h.absolutePos(rel);
            var board = (StationBoardBlockEntity) level.getBlockEntity(abs);
            board.bind(station.getId(), station.getName());
            awaitLines(h, board, abs, 20, () -> {
                if (board.lines().stream().anyMatch(l -> l.startsWith("!"))) { h.fail("no notice while nothing is held or cancelled: " + board.lines()); return; }
                var key = new io.github.alexpitcher.railwaylink.core.cancel.CancellationBook.Key(f.sim.dimension, f.alphaSiding.getId(), 0);
                io.github.alexpitcher.railwaylink.mtr.Cancellations.book().cancel(key);
                board.refresh(level, abs, level.getBlockState(abs));
                if (board.lines().isEmpty() || !board.lines().get(0).equals("! Cancellations")) { h.fail("a cancelled service must be announced: " + board.lines()); return; }
                if (board.lines().size() > Board.LINES) { h.fail("still bounded: " + board.lines()); return; }
                io.github.alexpitcher.railwaylink.mtr.Cancellations.book().reinstate(key);
                var before = io.github.alexpitcher.railwaylink.mtr.Holds.book().snapshot();
                var withHeld = new java.util.HashMap<>(before);
                withHeld.put(key, io.github.alexpitcher.railwaylink.core.cancel.HoldBook.State.HELD);
                io.github.alexpitcher.railwaylink.mtr.Holds.book().restore(withHeld);
                board.refresh(level, abs, level.getBlockState(abs));
                boolean heldShown = !board.lines().isEmpty() && board.lines().get(0).equals("! Trains held");
                io.github.alexpitcher.railwaylink.mtr.Holds.book().restore(before);
                if (!heldShown) { h.fail("a held vehicle must be announced: " + board.lines()); return; }
                board.refresh(level, abs, level.getBlockState(abs));
                if (board.lines().stream().anyMatch(l -> l.startsWith("!"))) { h.fail("the notice must clear once service is restored: " + board.lines()); return; }
                h.succeed();
            });
        });
    }
}
