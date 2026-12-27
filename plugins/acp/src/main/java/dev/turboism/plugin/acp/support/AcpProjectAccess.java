package dev.turboism.plugin.acp.support;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Shares one project access preference across all ACP sessions and their live bridges. */
public record AcpProjectAccess(Path directory) {
    private static final String FILE = "project-access";
    private static final String TEMP_SUFFIX = ".tmp";
    private static final String WRITE = "write";
    private static final String READ = "read";

    /**
     * Handles file.
     *
     * @return the result
     */
    public Path file() {
        return directory.resolve(FILE).toAbsolutePath().normalize();
    }

    /**
     * Handles writable.
     *
     * @return the result
     */
    public boolean writable() {
        try {
            return WRITE.equals(Files.readString(file()));
        } catch (IOException | SecurityException unavailable) {
            return false;
        }
    }

    /**
     * Handles save.
     *
     * @param writable the writable
     * @throws IOException if persisting the project access file fails
     */
    public void save(final boolean writable) throws IOException {
        Files.createDirectories(directory);
        final Path temporary = Files.createTempFile(directory, FILE, TEMP_SUFFIX);
        try {
            Files.writeString(temporary, writable ? WRITE : READ);
            Files.move(temporary, file(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
