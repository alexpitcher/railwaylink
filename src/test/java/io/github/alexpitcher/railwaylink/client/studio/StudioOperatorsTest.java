package io.github.alexpitcher.railwaylink.client.studio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

class StudioOperatorsTest {
    private static String operator(String train) {
        return StudioOperators.of(train).map(StudioOperators.Operator::name).orElse("");
    }

    @Test
    void theOperatorComesFromTheTrainName() {
        assertEquals("London Northwestern Railway", operator("Class 350/1 (LNWR)"));
        assertEquals("London Overground", operator("British Rail Class 378 Capitalstar"));
        assertEquals("Southern", operator("Class 377 (Southern)"));
        assertEquals("Great Western Railway", operator("Class 802 (GWR, Mini)"));
        assertEquals("SNCF", operator("TGV IRIS320"));
        assertEquals("SNCF", operator("BB 26000 (Fret)"));
        assertEquals("East Midlands Railway", operator("Class 170 East Midlands Railway (Ex-Southern)"));
        assertEquals("Southeastern", operator("Class 376"));
        assertEquals("", operator("Wooden Test Wagon"));
    }

    @Test
    void aLogoSignMustNameTheOperatorAsAWholeWord() {
        var db = StudioOperators.of("DB ICE 3").orElseThrow();
        assertTrue(StudioOperators.isLogoSign(db, "db_signs_db_logo_small"));
        assertFalse(StudioOperators.isLogoSign(db, "dbx_logo"));
        assertFalse(StudioOperators.isLogoSign(db, "db_exit_sign"));
    }
}
