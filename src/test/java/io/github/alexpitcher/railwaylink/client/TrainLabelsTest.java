package io.github.alexpitcher.railwaylink.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

class TrainLabelsTest {
    @Test void aParkedTrainNeverShowsTheMinusOneSentinel() {
        assertEquals("Parked train (siding 2)", TrainLabels.parked(2, 1, 1));
        assertFalse(TrainLabels.parked(2, 1, 1).contains("-1"));
        assertEquals("Parked train", TrainLabels.parked(0, 1, 1));
    }

    @Test void severalParkedTrainsInOneSidingStayDistinguishable() {
        assertEquals("Parked train 1 (siding 1)", TrainLabels.parked(1, 1, 3));
        assertEquals("Parked train 2 (siding 1)", TrainLabels.parked(1, 2, 3));
        assertEquals("Parked train 3 (siding 1)", TrainLabels.parked(1, 3, 3));
    }

    @Test void aRunningTrainIsNamedByItsDepartureOnlyWhenItHasOne() {
        assertEquals("Train 4", TrainLabels.running(1, 4));
        assertEquals("Train 0", TrainLabels.running(1, 0));
        assertEquals("Train (siding 3)", TrainLabels.running(3, -1));
        assertEquals("Train", TrainLabels.running(0, -1));
        assertFalse(TrainLabels.running(3, -1).contains("-1"));
    }
}
