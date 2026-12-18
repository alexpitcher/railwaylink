package io.github.alexpitcher.railwaylink.platform;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Crash-safe file replacement: write {@code tmp -> fsync -> keep previous as .bak -> atomic rename}, and fall back to
 * the backup on read, so a crash or full disk mid-write cannot leave a truncated file that later loads as "no data".
 * Adapted from BorderLink's copy (same owner) until a shared library exists.
 */
public final class SafeFileIo {

    private SafeFileIo() {}

    public static Path backupOf(Path target) {
        return target.resolveSibling(target.getFileName() + ".bak");
    }

    private static Path tmpOf(Path target) {
        return target.resolveSibling(target.getFileName() + ".tmp");
    }

    public static void writeAtomic(Path target, byte[] data) throws IOException {
        writeAtomic(target, data, b -> true);
    }

    /**
     * @param validExisting decides whether the current file is worth keeping as the backup. A damaged current file
     *                      must never replace a good backup, otherwise one bad write would destroy both copies.
     */
    public static void writeAtomic(Path target, byte[] data, Predicate<byte[]> validExisting) throws IOException {
        Files.createDirectories(target.toAbsolutePath().getParent());
        Path tmp = tmpOf(target);
        try (FileChannel ch = FileChannel.open(tmp, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING)) {
            ch.write(java.nio.ByteBuffer.wrap(data));
            ch.force(true);
        }
        if (Files.exists(target) && tryRead(target, validExisting).isPresent()) {
            // Keep the last complete version. Copy (not move) so a crash right here still leaves `target` intact.
            Files.copy(target, backupOf(target), StandardCopyOption.REPLACE_EXISTING);
        }
        try {
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /**
     * Read the first of {@code target}, then its backup, whose bytes satisfy {@code valid}.
     *
     * @return the bytes plus whether the backup had to be used
     */
    public static Optional<Read> readValid(Path target, Predicate<byte[]> valid) {
        Optional<byte[]> main = tryRead(target, valid);
        if (main.isPresent()) return Optional.of(new Read(main.get(), false));
        return tryRead(backupOf(target), valid).map(b -> new Read(b, true));
    }

    public record Read(byte[] data, boolean fromBackup) {}

    private static Optional<byte[]> tryRead(Path p, Predicate<byte[]> valid) {
        try {
            if (!Files.isRegularFile(p)) return Optional.empty();
            byte[] b = Files.readAllBytes(p);
            return valid.test(b) ? Optional.of(b) : Optional.empty();
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    /** Move a damaged file aside (never delete user data) so it can be inspected later. */
    public static Path quarantine(Path p, long epochMillis) throws IOException {
        Path q = p.resolveSibling(p.getFileName() + ".corrupt-" + epochMillis);
        Files.move(p, q, StandardCopyOption.REPLACE_EXISTING);
        return q;
    }
}
