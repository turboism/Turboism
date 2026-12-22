package dev.turboism.kernel;

import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

/**
 * Resolved filesystem location, optional entrypoint symbol, and optional Python environment
 * metadata of a full-lifecycle Python plugin.
 */
public record PythonPluginSpec(
        Path pluginDir, Path entryFile, String entrySymbol, Optional<String> requiresPython, Optional<Path> vendorDir) {

    public PythonPluginSpec {
        Objects.requireNonNull(pluginDir, "pluginDir");
        Objects.requireNonNull(entryFile, "entryFile");
        entrySymbol = entrySymbol != null ? entrySymbol : "";
        requiresPython = requiresPython != null ? requiresPython : Optional.empty();
        vendorDir = vendorDir != null ? vendorDir : Optional.empty();
    }

    public PythonPluginSpec(final Path pluginDir, final Path entryFile, final String entrySymbol) {
        this(pluginDir, entryFile, entrySymbol, Optional.empty(), Optional.empty());
    }
}
