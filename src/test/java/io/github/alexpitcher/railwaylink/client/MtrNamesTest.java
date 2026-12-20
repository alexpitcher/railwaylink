package io.github.alexpitcher.railwaylink.client;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class MtrNamesTest {
    @Test void showsTheFirstLanguageOnly() {
        assertEquals("Central", MtrNames.first("Central|中環"));
        assertEquals("Line", MtrNames.first("Line|線||Circular"));
        assertEquals("Plain", MtrNames.first("Plain"));
        assertEquals("Alpha Depot #0", MtrNames.first("Alpha Depot #0"));
    }

    @Test void neverReturnsNothingForARealName() {
        assertEquals("|中環", MtrNames.first("|中環"), "an empty first language falls back to the whole name");
        assertEquals("", MtrNames.first(null));
    }
}
