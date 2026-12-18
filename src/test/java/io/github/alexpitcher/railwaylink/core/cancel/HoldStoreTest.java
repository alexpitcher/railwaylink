package io.github.alexpitcher.railwaylink.core.cancel;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HoldStoreTest {
    static final String DIM = "minecraft/overworld";

    @Test void holdsInEveryStateSurviveARestartAndKeepWorking(@TempDir Path dir) throws Exception {
        var before = new HoldBook();
        var pending = new CancellationBook.Key(DIM, 1, 5);
        var held = new CancellationBook.Key(DIM, 1, 6);
        var released = new CancellationBook.Key(DIM, 2, 7);
        before.hold(pending); before.hold(held); before.hold(released);
        before.onDue(DIM, 1, 6);          // held becomes HELD
        before.onDue(DIM, 2, 7);          // released one becomes HELD ...
        before.release(released);         // ... then RELEASED
        assertTrue(before.takeDirty());
        Path file = dir.resolve("holds.json");
        HoldStore.save(file, before);

        var after = new HoldBook();
        after.restore(HoldStore.load(file));
        assertFalse(after.takeDirty(), "a freshly loaded book has nothing to save");
        assertEquals(HoldBook.State.PENDING, after.stateOf(pending));
        assertEquals(HoldBook.State.HELD, after.stateOf(held));
        assertEquals(HoldBook.State.RELEASED, after.stateOf(released));
        assertEquals(-1, after.onDue(DIM, 1, 6), "a held departure is still kept parked after the restart");
        assertEquals(7, after.onDue(DIM, 2, -1), "a released departure still starts late");
        assertEquals(HoldBook.Outcome.RELEASING, after.release(held));
        assertEquals(6, after.onDue(DIM, 1, -1));
        assertTrue(after.takeDirty(), "changes after a restart are saved again");
    }

    @Test void missingOrDamagedFilesGiveNoHolds(@TempDir Path dir) throws Exception {
        assertTrue(HoldStore.load(dir.resolve("none.json")).isEmpty());
        Path bad = dir.resolve("bad.json");
        Files.writeString(bad, "not json");
        assertTrue(HoldStore.load(bad).isEmpty());
    }

    @Test void everyChangeMarksTheBookDirty() {
        var b = new HoldBook();
        var k = new CancellationBook.Key(DIM, 1, 1);
        assertFalse(b.takeDirty());
        b.hold(k); assertTrue(b.takeDirty());
        b.onDue(DIM, 1, 1); assertTrue(b.takeDirty());
        b.release(k); assertTrue(b.takeDirty());
        b.onDue(DIM, 1, -1); assertTrue(b.takeDirty());
        assertEquals(0, b.activeCount());
    }
}
