package io.github.alexpitcher.railwaylink.core.cancel;

import static org.junit.jupiter.api.Assertions.*;

import io.github.alexpitcher.railwaylink.core.cancel.CancellationBook.Key;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CancellationStoreTest {
    static final String DIM = "minecraft/overworld";

    @Test void pendingCancellationsSurviveARestart(@TempDir Path dir) throws Exception {
        var before = new CancellationBook();
        before.cancel(new Key(DIM, 7, 3));
        before.cancel(new Key(DIM, 7, 9));
        Path f = dir.resolve("cancellations.json");
        CancellationStore.save(f, before);

        var after = new CancellationBook();
        after.restorePending(CancellationStore.load(f));
        assertEquals(CancellationBook.State.PENDING, after.stateOf(new Key(DIM, 7, 3)));
        assertEquals(CancellationBook.State.PENDING, after.stateOf(new Key(DIM, 7, 9)));
        assertFalse(after.takeDirty(), "loading is not a change");
        assertTrue(after.hidesFromPredictions(DIM, 7, 3));
    }

    @Test void anInProgressCancellationIsNotCarriedOver(@TempDir Path dir) throws Exception {
        var b = new CancellationBook();
        b.cancel(new Key(DIM, 7, 3));
        b.onDue(DIM, 7, 3); // now in progress: its vehicle was being held back
        Path f = dir.resolve("c.json");
        CancellationStore.save(f, b);
        assertTrue(CancellationStore.load(f).isEmpty(), "after a restart that occurrence is over; the next cycle must run");
    }

    @Test void changesMarkTheBookDirtyOnce() {
        var b = new CancellationBook();
        assertFalse(b.takeDirty());
        b.cancel(new Key(DIM, 1, 1));
        assertTrue(b.takeDirty());
        assertFalse(b.takeDirty());
        b.reinstate(new Key(DIM, 1, 1));
        assertTrue(b.takeDirty());
    }

    @Test void damagedFileFallsBackToBackup(@TempDir Path dir) throws Exception {
        var b = new CancellationBook();
        b.cancel(new Key(DIM, 1, 1));
        Path f = dir.resolve("c.json");
        CancellationStore.save(f, b);
        b.cancel(new Key(DIM, 1, 2));
        CancellationStore.save(f, b);
        Files.writeString(f, "garbage");
        assertEquals(1, CancellationStore.load(f).size());
    }

    @Test void missingFileIsEmpty(@TempDir Path dir) {
        assertTrue(CancellationStore.load(dir.resolve("none.json")).isEmpty());
    }
}
