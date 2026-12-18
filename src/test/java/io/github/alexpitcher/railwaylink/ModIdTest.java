package io.github.alexpitcher.railwaylink;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ModIdTest {
    @Test
    void modIdMatchesMetadata() {
        assertEquals("railwaylink", RailwayLink.MOD_ID);
    }
}
