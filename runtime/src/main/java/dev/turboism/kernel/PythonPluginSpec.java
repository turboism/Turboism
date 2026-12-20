package dev.turboism.kernel;

import java.nio.file.Path;

/** Resolved filesystem location and optional entrypoint symbol of a full-lifecycle Python plugin. */
public record PythonPluginSpec(Path pluginDir, Path entryFile, String entrySymbol) {}
