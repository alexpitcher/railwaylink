package io.github.alexpitcher.railwaylink.gametest;

import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.core.border.BorderAdvisory;
import io.github.alexpitcher.railwaylink.mtr.BorderAdvisories;
import io.github.alexpitcher.railwaylink.mtr.Disruption;
import io.github.alexpitcher.railwaylink.mtr.MtrNetwork;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** #7: a BorderLink advisory for a crossing at a station puts a line on that station's boards, and only that station's, until it ends. */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class BorderAdvisoryGameTests {
    @GameTest(template = "empty", batch = "border-advisory", timeoutTicks = 800_000)
    public static void aCrossingAdvisoryShowsOnTheBoardsOfTheStationItIsAt(GameTestHelper h) {
        TwoOperatorFixture.build(h, f -> {
            try {
                String dim = f.sim.dimension;
                var sa = f.sim.stations.stream().filter(s -> s.getName().equals(f.stationA)).findFirst().orElseThrow();
                var sb = f.sim.stations.stream().filter(s -> s.getName().equals(f.stationB)).findFirst().orElseThrow();
                int x = (int) sa.getCenter().getX(), z = (int) sa.getCenter().getZ();
                if (MtrNetwork.stationsNear(dim, x, z, BorderAdvisories.MARGIN).contains(sb.getId())) { h.fail("the fixture stations are too close to tell apart"); return; }
                BorderAdvisories.reset();
                BorderAdvisories.apply(List.of());   // the baseline
                var closed = new BorderAdvisory("cp1:CROSSING_CLOSED", BorderAdvisory.Kind.CLOSED, "cp1", "minecraft:overworld", x, z, "Freedonia", "Sylvania");
                BorderAdvisories.apply(List.of(closed));
                String at = BorderAdvisories.noticeAt(dim, sa.getId());
                if (!"! Border closed".equals(at)) { h.fail("the station with the crossing shows the border notice, got: " + at); return; }
                if (BorderAdvisories.noticeAt(dim, sb.getId()) != null) { h.fail("a station without the crossing shows nothing"); return; }
                if (!"! Border closed".equals(Disruption.at(dim, sa.getId())) && Disruption.at(dim, sa.getId()) == null) { h.fail("the board's notice includes the border advisory"); return; }
                BorderAdvisories.apply(List.of(new BorderAdvisory("cp1:CROSSING_MAINTENANCE", BorderAdvisory.Kind.MAINTENANCE, "cp1", "minecraft:overworld", x, z, "Freedonia", "Sylvania")));
                if (!"! Border works".equals(BorderAdvisories.noticeAt(dim, sa.getId()))) { h.fail("closed becoming maintenance changes the line"); return; }
                BorderAdvisories.apply(List.of());
                if (BorderAdvisories.noticeAt(dim, sa.getId()) != null) { h.fail("the notice goes when the advisory ends"); return; }
                h.succeed();
            } finally { BorderAdvisories.reset(); }
        });
    }
}
