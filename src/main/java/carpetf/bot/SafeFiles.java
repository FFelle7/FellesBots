package carpetf.bot;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** Small saved files that must never be lost: swapped in as a whole, and set aside instead of overwritten if damaged. */
final class SafeFiles {
    private static final Logger LOGGER = LoggerFactory.getLogger("F-Bots");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private SafeFiles() {
    }

    /**
     * Replaces the file in one step: after a crash there is either the old text or the new one, never half of it.
     *
     * @param flush also wait until it is really on the disk (slow; for things that exist nowhere else)
     */
    static void write(Path file, String text, boolean flush) throws IOException {
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), file.getFileName() + ".", ".tmp");
        try {
            try (FileChannel out = FileChannel.open(temp, StandardOpenOption.WRITE)) {
                ByteBuffer bytes = ByteBuffer.wrap(text.getBytes(StandardCharsets.UTF_8));
                while (bytes.hasRemaining()) out.write(bytes);
                if (flush) out.force(true);
            }
            try {
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /**
     * Moves a file that can't be read out of the way, so the next save doesn't wipe what is still in it.
     *
     * @return where it went, or null if it couldn't be moved (then don't write to {@code file})
     */
    static @Nullable Path setAside(Path file) {
        String name = file.getFileName() + ".damaged-" + LocalDateTime.now().format(STAMP);
        Path aside = file.resolveSibling(name);
        for (int i = 2; Files.exists(aside); i++) aside = file.resolveSibling(name + "-" + i);
        try {
            Files.move(file, aside);
            LOGGER.error("Kept the damaged {} as {}", file, aside.getFileName());
            return aside;
        } catch (IOException e) {
            LOGGER.error("Could not set the damaged {} aside, so it won't be written to", file, e);
            return null;
        }
    }
}
