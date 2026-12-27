package dev.turboism.plugin.acp.support;

import dev.turboism.plugin.ioutils.PluginAtomicFiles;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Shares one project access preference across all ACP sessions and their live bridges. */
public record AcpProjectAccess(Path directory) {
    private static final String FILE = "project-access";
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
        PluginAtomicFiles.writeString(file(), writable ? WRITE : READ);
    }
}
