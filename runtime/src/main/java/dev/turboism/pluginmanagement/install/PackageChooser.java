package dev.turboism.pluginmanagement.install;

import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Consumer;

/** Asynchronous file chooser abstraction for interactive local plugin installation. */
public interface PackageChooser extends AutoCloseable {
    /**
     * Prompts the user to choose a plugin package asynchronously and delivers the result to {@code completion}.
     *
     * @param completion callback receiving the chosen path or {@link Optional#empty()} when cancelled
     */
    void choose(Consumer<Optional<Path>> completion);

    @Override
    default void close() {}
}
