package io.github.alexpitcher.railwaylink.gametest;

import io.github.alexpitcher.railwaylink.RailwayLink;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** Proves the shared fixture itself (issue #1): real MTR network, two depots, real scheduled departures that sit next to each other. */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class MtrFixtureGameTests {
    private static final Logger LOG = LogManager.getLogger("RailwayLinkFixture");

    @GameTest(template = "empty", timeoutTicks = 1500)
    public static void twoOperatorFixtureHasAdjacentDeparturesFromDifferentDepots(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            var a = f.departuresOf(f.alphaSiding);
            var b = f.departuresOf(f.betaSiding);
            LOG.info("fixture: alpha departures={} first={}", a.size(), a.subList(0, 4));
            LOG.info("fixture: beta departures={} first={}", b.size(), b.subList(0, 4));
            if (f.platformA.getId() == f.platformB.getId()) { h.fail("platforms must differ"); return; }
            if (f.alphaRoute == null || f.betaRoute == null) { h.fail("both routes must exist"); return; }
            if (a.equals(b)) { h.fail("the two depots scheduled identical departures; they would not be independent services"); return; }
            // "Adjacent": a departure of one depot is scheduled close to (but not at the same instant as) one of the other.
            long min = Long.MAX_VALUE;
            for (long x : a) for (long y : b) if (x != y) min = Math.min(min, Math.abs(x - y));
            LOG.info("fixture: closest non-identical alpha/beta departure gap = {} ms", min);
            if (min > 120_000) { h.fail("no adjacent departures from the two depots; closest gap " + min + " ms"); return; }
            h.succeed();
        });
    }
}
