package dev.turboism.plugin.acp;

import dev.turboism.plugin.ioutils.PluginAtomicFiles;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Shares one project access preference across all ACP sessions and their live bridges. */
record AcpProjectAccess(Path directory) {
    private static final String FILE = "project-access";
    private static final String WRITE = "write";
    private static final String READ = "read";

    Path file() {
        return directory.resolve(FILE).toAbsolutePath().normalize();
    }

    boolean writable() {
        try {
            return WRITE.equals(Files.readString(file()));
        } catch (IOException | SecurityException unavailable) {
            return false;
        }
    }

    void save(final boolean writable) throws IOException {
        PluginAtomicFiles.writeString(file(), writable ? WRITE : READ);
    }
}
