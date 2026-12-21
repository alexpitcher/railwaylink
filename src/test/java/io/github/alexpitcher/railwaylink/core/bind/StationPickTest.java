package io.github.alexpitcher.railwaylink.core.bind;

import static org.junit.jupiter.api.Assertions.*;

import io.github.alexpitcher.railwaylink.core.bind.StationPick.Area;
import java.util.List;
import org.junit.jupiter.api.Test;

class StationPickTest {
    final Area central = new Area(1, "Central", 0, 0, 20, 10);
    final Area cedar = new Area(2, "Cedar", 60, 0, 80, 10);

    @Test void theStationTheBlockIsInWins() {
        assertEquals(1, StationPick.nearest(List.of(central, cedar), 10, 5, 32).orElseThrow().id());
    }

    @Test void aBlockOutsideEveryAreaPicksTheNearestWithinReach() {
        assertEquals(1, StationPick.nearest(List.of(central, cedar), 25, 5, 32).orElseThrow().id());
        assertEquals(2, StationPick.nearest(List.of(central, cedar), 55, 5, 32).orElseThrow().id());
    }

    @Test void nothingWithinReachMeansNoStation() {
        assertTrue(StationPick.nearest(List.of(central, cedar), 40, 5, 10).isEmpty());
    }

    @Test void aTieGoesToTheLowerId() {
        Area a = new Area(7, "A", 0, 0, 0, 0);
        Area b = new Area(3, "B", 2, 0, 2, 0);
        assertEquals(3, StationPick.nearest(List.of(a, b), 1, 0, 32).orElseThrow().id());
    }

    @Test void noStationsAtAll() {
        assertTrue(StationPick.nearest(List.of(), 0, 0, 32).isEmpty());
    }
}
