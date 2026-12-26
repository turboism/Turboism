package dev.turboism.update;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;

/** Test-only bridge for instantiating {@link FrameworkUpdateCoordinator} and {@link RuntimeFrameworkUpdates}. */
public final class FrameworkUpdateTestSupport {

    private FrameworkUpdateTestSupport() {}

    /**
     * Creates a minimal {@link FrameworkUpdateCoordinator} rooted inside {@code rootDir}.
     *
     * @param rootDir temporary root directory for test isolation
     * @param io executor used for coordinator I/O
     * @return new coordinator instance
     * @throws IOException if temporary directories cannot be prepared
     */
    public static FrameworkUpdateCoordinator newCoordinator(final Path rootDir, final ExecutorService io)
            throws IOException {
        final Path installDir = rootDir.resolve("install");
        final Path stagesDir = rootDir.resolve("stages");
        final Path workDir = rootDir.resolve("work");
        final Path helperJar = rootDir.resolve("helper.jar");
        Files.createDirectories(installDir);
        Files.createDirectories(stagesDir);
        Files.createDirectories(workDir);
        Files.writeString(helperJar, "test-helper");
        return new FrameworkUpdateCoordinator(
                installDir,
                stagesDir,
                workDir,
                helperJar,
                Path.of(System.getProperty("java.home"), "bin", "java"),
                io,
                command -> {
                    throw new IOException("helper launch disabled in unit test");
                },
                () -> 1L);
    }

    /**
     * Creates a {@link RuntimeFrameworkUpdates} facade wrapping {@code coordinator}.
     *
     * @param coordinator backing update coordinator
     * @param io executor used for update operations
     * @return new framework updates facade
     */
    public static RuntimeFrameworkUpdates newFrameworkUpdates(
            final FrameworkUpdateCoordinator coordinator, final ExecutorService io) {
        return new RuntimeFrameworkUpdates(coordinator, io, version -> () -> {
            throw new IllegalStateException("download disabled in unit test");
        });
    }
}
