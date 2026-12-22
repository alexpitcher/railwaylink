package io.github.alexpitcher.railwaylink.client.studio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.alexpitcher.railwaylink.client.studio.StudioNames.Role;
import java.util.Map;
import org.junit.jupiter.api.Test;

class StudioNamesTest {
    @Test
    void carsOfOneTrainShareAFamily() {
        var front = StudioNames.parse("British Rail Class 378 Capitalstar (Black Livery) Cab (Forwards)");
        var trailer = StudioNames.parse("British Rail Class 378 Capitalstar (Black Livery) (Trailer)");
        assertEquals(front.family(), trailer.family());
        assertEquals("British Rail Class 378 Capitalstar", front.title());
        assertEquals("Black Livery", front.variant());
        assertEquals(Role.FRONT, front.role());
        assertEquals(Role.TRAILER, trailer.role());
    }

    @Test
    void roleWordsInsideBracketsAreDroppedButSizesAndLiveriesStay() {
        assertEquals("C-Train (Mini)", StudioNames.parse("C-Train Cab (Backwards, Mini)").family());
        assertEquals("C-Train (Mini)", StudioNames.parse("C-Train Trailer (Mini)").family());
        assertEquals("Class 377 (Southern)", StudioNames.parse("Class 377 Cab (Southern, Backwards)").family());
        assertEquals("Class 350/1 (Central Trains)", StudioNames.parse("Class 350/1 (Central Trains) (Trailer, with pantograph)").family());
        assertEquals("Airport Express CAF Train", StudioNames.parse("Airport Express CAF Train").family());
    }

    @Test
    void cabsWithAFinerNameBorrowTheFamilysTrailers() {
        var trailer = StudioNames.parse("Class 350/1 (Central Trains) (Trailer, without pantograph))");
        var cab = StudioNames.parse("Class 350/1 (Central Trains) Cab (Forwards, yellow gangway doors)");
        assertEquals("Class 350/1 (Central Trains)", trailer.family());

        var shared = StudioNames.shareTrailers(java.util.List.of(
                new StudioNames.Group<>(trailer.family(), trailer.title(), trailer.variant(), new java.util.HashMap<>(Map.of(Role.TRAILER, "t"))),
                new StudioNames.Group<>(cab.family(), cab.title(), cab.variant(), new java.util.HashMap<>(Map.of(Role.FRONT, "f")))));

        assertEquals(1, shared.size());
        assertEquals(cab.family(), shared.get(0).family());
        assertEquals("t", shared.get(0).cars().get(Role.TRAILER));
    }

    @Test
    void searchNeedsEveryWordAndPrefersTheStartOfTheName() {
        assertEquals(0, StudioNames.match("Class 378 (Black Livery)", "class black"));
        assertEquals(1, StudioNames.match("British Rail Class 378", "378"));
        assertEquals(-1, StudioNames.match("Class 350/1 (LNWR)", "350 black"));
        assertEquals(0, StudioNames.match("Class 350/1 (LNWR)", "  "));
    }

    @Test
    void anArticleAboutASisterClassIsNotShown() {
        String about = "The British Rail Class 377 Electrostar is a train.";
        assertFalse(StudioNames.describesSameClass("British Rail Class 378 Capitalstar", about));
        assertTrue(StudioNames.describesSameClass("Class 377 (Southern)", about));
        assertTrue(StudioNames.describesSameClass("London Underground 1996 Stock", about));
    }

    @Test
    void formationPutsCabsAtTheEndsAndFallsBackWhenTheFamilyLacksARole() {
        Map<Role, String> full = Map.of(Role.FRONT, "f", Role.TRAILER, "t", Role.REAR, "r");
        assertEquals("f", StudioNames.pick(full, 0, 3));
        assertEquals("t", StudioNames.pick(full, 1, 3));
        assertEquals("r", StudioNames.pick(full, 2, 3));
        assertEquals("t", StudioNames.pick(Map.of(Role.TRAILER, "t"), 0, 3));
    }
}
