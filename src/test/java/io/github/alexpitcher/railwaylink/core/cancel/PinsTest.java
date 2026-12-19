package io.github.alexpitcher.railwaylink.core.cancel;

import static org.junit.jupiter.api.Assertions.*;

import io.github.alexpitcher.railwaylink.core.cancel.Pins.Pin;
import io.github.alexpitcher.railwaylink.core.cancel.Pins.Validity;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PinsTest {
    final Pin pin = new Pin(10_000, 500);

    @Test void theOccurrenceItWasSetForIsValidUntilItIsPastAndNotPickedUp() {
        assertEquals(Validity.VALID, Pins.check(pin, 9_000, 500, 100));
        assertEquals(Validity.VALID, Pins.check(pin, 10_050, 500, 100), "within the grace the scheduler may still be about to consume it");
        assertEquals(Validity.OCCURRENCE_PASSED, Pins.check(pin, 10_101, 500, 100));
    }

    @Test void aChangedTimetableInvalidatesIt() {
        assertEquals(Validity.TIMETABLE_CHANGED, Pins.check(pin, 9_000, 501, 100), "same index, different time: another journey");
        assertEquals(Validity.TIMETABLE_CHANGED, Pins.check(pin, 9_000, -1, 100), "the index no longer exists");
    }

    @Test void pinsSurviveARestart(@TempDir Path dir) throws Exception {
        var pins = new Pins();
        var k = new CancellationBook.Key("minecraft/overworld", -7, 3);
        pins.put(k, pin);
        PinStore.save(dir.resolve("p.json"), pins);
        var back = new Pins();
        back.restore(PinStore.load(dir.resolve("p.json")));
        assertEquals(pin, back.get(k));
        assertFalse(back.takeDirty(), "loading is not a change");
        assertTrue(PinStore.load(dir.resolve("missing.json")).isEmpty());
    }

    @Test void booksResetCompletelyForAnotherServer() {
        var cancels = new CancellationBook();
        var holds = new HoldBook();
        var k = new CancellationBook.Key("d", 1, 1);
        cancels.cancel(k);
        holds.hold(new CancellationBook.Key("d", 1, 2));
        cancels.reset();
        holds.reset();
        assertEquals(0, cancels.activeCount());
        assertEquals(0, holds.activeCount());
        assertTrue(cancels.pending().isEmpty());
        assertTrue(cancels.allKeys().isEmpty());
    }
}
