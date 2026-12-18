package io.github.alexpitcher.railwaylink.core.map;

import static org.junit.jupiter.api.Assertions.*;

import io.github.alexpitcher.railwaylink.core.map.NetworkGeometry.Area;
import io.github.alexpitcher.railwaylink.core.map.NetworkGeometry.Line;
import java.util.List;
import org.junit.jupiter.api.Test;

class MapDataTest {
    final NetworkGeometry g = new NetworkGeometry(
            List.of(new Area(1, -65, -10, -15, 10), new Area(2, 5000, 0, 5050, 20)),
            List.of(new Area(10, -70, -5, -60, 5), new Area(11, 9000, 0, 9010, 5)),
            List.of(new Line(0x2255CC, new int[] {-65, 0, -15, 0}), new Line(0xE5484D, new int[] {7000, 0, 7100, 0})));

    @Test void onlyWhatIsNearTheTableIsEncoded() {
        var s = MapData.summarize(MapData.encode(-40, 0, g, id -> 0x112233));
        assertEquals(1, s.depots());
        assertEquals(1, s.stations());
        assertEquals(1, s.lines());
        assertEquals(List.of(0x2255CC), s.lineColours());
    }

    @Test void depotColourComesFromTheCallerAndIsMaskedToRgb() {
        var s = MapData.summarize(MapData.encode(-40, 0, g, id -> id == 1 ? 0xFF123456 : 0));
        assertEquals(List.of(0x123456), s.depotColours());
    }

    @Test void emptyNetworkGivesEmptyData() {
        assertEquals(0, MapData.encode(0, 0, NetworkGeometry.EMPTY, id -> 0).length);
    }

    @Test void depotsStraddlingTheEdgeAreClippedNotDropped() {
        var wide = new NetworkGeometry(List.of(new Area(3, -1000, -1000, 1000, 1000)), List.of(), List.of());
        int[] d = MapData.encode(0, 0, wide, id -> 0);
        assertEquals(-MapData.RADIUS - 1, d[1]);
        assertEquals(MapData.RADIUS + 1, d[3]);
    }

    @Test void operatorColoursAreStableAndDistinct() {
        assertEquals(OperatorColours.rgb("alpha"), OperatorColours.rgb("alpha"));
        assertNotEquals(OperatorColours.rgb("alpha"), OperatorColours.rgb("beta"));
        assertEquals(0, OperatorColours.rgb("alpha") >>> 24);
    }

    @Test void corruptDataIsRejectedNotMisread() {
        assertThrows(IllegalArgumentException.class, () -> MapData.summarize(new int[] {9, 1, 2}));
    }
}
