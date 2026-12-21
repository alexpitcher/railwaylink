package io.github.alexpitcher.railwaylink.client.studio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class StudioLayoutTest {
    @Test
    void formationIsCentredOnTheOrigin() {
        assertEquals(-10.0, StudioLayout.carZ(0, 3, 10.0));
        assertEquals(0.0, StudioLayout.carZ(1, 3, 10.0));
        assertEquals(10.0, StudioLayout.carZ(2, 3, 10.0));
        assertEquals(0.0, StudioLayout.carZ(0, 1, 10.0));
    }

    @Test
    void longerFormationsStandFurtherBack() {
        double fov = Math.toRadians(40);
        double one = StudioLayout.cameraDistance(25, fov);
        double twelve = StudioLayout.cameraDistance(25 * 12, fov);
        assertTrue(twelve > one * 5, "a 12-car train must not fit at the distance of one car");
        assertTrue(StudioLayout.cameraDistance(0, fov) > 0, "an empty or tiny span still has a usable distance");
    }
}
