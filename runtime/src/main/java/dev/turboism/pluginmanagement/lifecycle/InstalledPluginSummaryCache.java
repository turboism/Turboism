package dev.turboism.pluginmanagement.lifecycle;

import dev.turboism.internal.core.CorePluginManagement.PluginInfo;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Caches parsed plugin archive summaries keyed by path, last-modified time, byte size, and locale
 * so repeated startup and UI queries avoid reopening unchanged plugin JARs and directories.
 */
public final class InstalledPluginSummaryCache {
    private final Path pluginsDirectory;
    private final Supplier<Locale> localeSupplier;
    private final Predicate<Path> pythonPluginDirPredicate;
    private final BiFunction<Path, Locale, Optional<PluginInfo>> summaryReader;
    private final Map<Path, CachedInstalledSummary> cache = new ConcurrentHashMap<>();

    /**
     * Creates a cache backed by the given plugins directory and archive summary reader.
     *
     * @param pluginsDirectory directory containing installed plugin JARs and Python plugin directories
     * @param localeSupplier supplier of the active metadata locale
     * @param pythonPluginDirPredicate predicate identifying unpacked Python plugin directories
     * @param summaryReader callback parsing a plugin archive/directory summary for a locale
     */
    public InstalledPluginSummaryCache(
            final Path pluginsDirectory,
            final Supplier<Locale> localeSupplier,
            final Predicate<Path> pythonPluginDirPredicate,
            final BiFunction<Path, Locale, Optional<PluginInfo>> summaryReader) {
        this.pluginsDirectory = Objects.requireNonNull(pluginsDirectory, "pluginsDirectory");
        this.localeSupplier = Objects.requireNonNull(localeSupplier, "localeSupplier");
        this.pythonPluginDirPredicate = Objects.requireNonNull(pythonPluginDirPredicate, "pythonPluginDirPredicate");
        this.summaryReader = Objects.requireNonNull(summaryReader, "summaryReader");
    }

    /** Clears all cached plugin summaries. */
    public void clear() {
        cache.clear();
    }

    /**
     * Removes a single path entry from the cache.
     *
     * @param path plugin archive path to evict
     */
    public void remove(final Path path) {
        cache.remove(path);
    }

    /**
     * Lists all installed third-party plugin summaries currently present on disk.
     *
     * @return installed plugin summaries
     */
    public List<PluginInfo> installed() {
        if (!Files.isDirectory(pluginsDirectory, LinkOption.NOFOLLOW_LINKS)) {
            cache.clear();
            return List.of();
        }
        final List<PluginInfo> result = new ArrayList<>();
        final Locale locale = localeSupplier.get();
        final List<Path> entries = listInstalledCandidates();
        cache.keySet().retainAll(Set.copyOf(entries));
        for (final Path path : entries) {
            readCached(path, locale).ifPresent(result::add);
        }
        return result;
    }

    /**
     * Finds the first installed archive or directory matching {@code pluginId}.
     *
     * @param pluginId plugin identifier
     * @return matching installed path if present
     */
    public Optional<Path> installedArchive(final String pluginId) {
        return installedPaths(pluginId).stream().findFirst();
    }

    /**
     * Finds all installed archives or directories matching {@code pluginId}.
     *
     * @param pluginId plugin identifier
     * @return matching installed paths
     */
    public List<Path> installedPaths(final String pluginId) {
        if (!Files.isDirectory(pluginsDirectory, LinkOption.NOFOLLOW_LINKS)) {
            cache.clear();
            return List.of();
        }
        final Locale locale = localeSupplier.get();
        final List<Path> entries = listInstalledCandidates();
        final List<Path> matches = new ArrayList<>();
        for (final Path candidate : entries) {
            final Optional<PluginInfo> summary = readCached(candidate, locale);
            if (summary.isPresent() && pluginId.equals(summary.get().id())) {
                matches.add(candidate);
            }
        }
        return matches;
    }

    private List<Path> listInstalledCandidates() {
        try (var files = Files.list(pluginsDirectory)) {
            return files.filter(candidate -> (Files.isRegularFile(candidate, LinkOption.NOFOLLOW_LINKS)
                                    && candidate.getFileName().toString().endsWith(".jar"))
                            || pythonPluginDirPredicate.test(candidate))
                    .sorted()
                    .toList();
        } catch (Exception ignored) {
            return List.of();
        }
    }

    private Optional<PluginInfo> readCached(final Path path, final Locale locale) {
        final BasicFileAttributes attributes;
        try {
            attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (IOException unreadable) {
            cache.remove(path);
            return Optional.empty();
        }
        final long mtime = attributes.lastModifiedTime().toMillis();
        final long size = attributes.size();
        final CachedInstalledSummary cached = cache.get(path);
        if (cached != null
                && cached.lastModifiedMillis() == mtime
                && cached.sizeBytes() == size
                && Objects.equals(cached.locale(), locale)) {
            return cached.info();
        }
        final Optional<PluginInfo> parsed = summaryReader.apply(path, locale);
        cache.put(path, new CachedInstalledSummary(mtime, size, locale, parsed));
        return parsed;
    }
}
