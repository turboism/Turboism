package dev.turboism.pluginmanagement.lifecycle;

import dev.turboism.internal.core.CorePluginManagement.PluginInfo;
import java.util.Locale;
import java.util.Optional;

/**
 * Cached parsed archive summary keyed by file modification timestamp, byte size, and locale.
 *
 * @param lastModifiedMillis file last-modified timestamp in milliseconds
 * @param sizeBytes file size in bytes
 * @param locale display locale used when reading metadata
 * @param info parsed plugin summary, or empty when archive did not produce a third-party descriptor
 */
public record CachedInstalledSummary(
        long lastModifiedMillis, long sizeBytes, Locale locale, Optional<PluginInfo> info) {}
