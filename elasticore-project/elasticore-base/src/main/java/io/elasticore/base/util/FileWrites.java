package io.elasticore.base.util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * Writes a file only when its bytes change.
 *
 * A file written again with the bytes it already had still gets a new
 * modification time, and that is what file watchers go by. Generation wrote
 * the guides, their index, schema.yml and the Ossie semantic model into
 * src/main/resources/blueprint on every run, so a continuous build ran one
 * more build after each one, with nothing to do, and an IDE re-read the files
 * (issue 450). The new bytes are compared with the file on disk: these files
 * are copied or rendered the same way on every run, so the same content is
 * the same bytes.
 */
public final class FileWrites {

    private FileWrites() {}

    /** Writes the bytes to the file, unless it already holds exactly them. */
    public static void writeIfChanged(Path file, byte[] bytes) throws IOException {
        if (Files.isRegularFile(file) && Arrays.equals(Files.readAllBytes(file), bytes)) return;
        Files.write(file, bytes);
    }
}
