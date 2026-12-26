package dev.turboism.script.host;

import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

/**
 * Resolved filesystem location, optional entrypoint symbol, and optional Python environment
 * metadata of a full-lifecycle Python plugin.
 */
public record PythonPluginSpec(
        Path pluginDir, Path entryFile, String entrySymbol, Optional<String> requiresPython, Optional<Path> vendorDir) {

    /**
     * Creates a resolved Python plugin specification with normalized optional metadata.
     *
     * @param pluginDir root directory containing the plugin manifest and source files
     * @param entryFile resolved Python entrypoint script inside {@code pluginDir}
     * @param entrySymbol optional callable or class symbol exported by {@code entryFile}
     * @param requiresPython optional Python version requirement declared in {@code plugin.json}
     * @param vendorDir optional confined directory containing vendored pure-Python dependencies
     */
    public PythonPluginSpec {
        Objects.requireNonNull(pluginDir, "pluginDir");
        Objects.requireNonNull(entryFile, "entryFile");
        entrySymbol = entrySymbol != null ? entrySymbol : "";
        requiresPython = requiresPython != null ? requiresPython : Optional.empty();
        vendorDir = vendorDir != null ? vendorDir : Optional.empty();
    }

    /**
     * Creates a resolved Python plugin specification without optional Python environment metadata.
     *
     * @param pluginDir root directory containing the plugin manifest and source files
     * @param entryFile resolved Python entrypoint script inside {@code pluginDir}
     * @param entrySymbol optional callable or class symbol exported by {@code entryFile}
     */
    public PythonPluginSpec(final Path pluginDir, final Path entryFile, final String entrySymbol) {
        this(pluginDir, entryFile, entrySymbol, Optional.empty(), Optional.empty());
    }
}
