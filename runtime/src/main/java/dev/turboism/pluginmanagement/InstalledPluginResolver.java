package dev.turboism.pluginmanagement;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Shared symlink-rejecting resolver that locates installed JAR archives and Python plugin
 * directories under {@code <turboism.home>/plugins/} by matching their declared {@code plugin.json}
 * identifier rather than assuming canonical folder names.
 */
final class InstalledPluginResolver {

    private static final String JAR_SUFFIX = ".jar";

    private InstalledPluginResolver() {}

    /**
     * Finds all installed plugin artifacts (regular JAR files and Python plugin directories) under
     * {@code pluginsDirectory} whose manifest declares {@code pluginId}.
     *
     * @param files confined filesystem guard rooted at Turboism home
     * @param pluginsDirectory {@code plugins/} directory under Turboism home
     * @param pluginId plugin identifier to match
     * @return sorted list of matching artifact paths
     * @throws IOException when {@code pluginsDirectory} traverses a symbolic link or cannot be listed
     */
    static List<Path> findByPluginId(
            final ConfinedPluginFiles files, final Path pluginsDirectory, final String pluginId) throws IOException {
        return resolve(files, pluginsDirectory, pluginId).allMatches();
    }

    /**
     * Resolves all installed JAR archives and Python plugin directories under {@code pluginsDirectory}
     * whose manifest declares {@code pluginId}, rejecting symbolic links.
     *
     * @param files confined filesystem guard rooted at Turboism home
     * @param pluginsDirectory {@code plugins/} directory under Turboism home
     * @param pluginId plugin identifier to match
     * @return structured installation matches split by artifact kind
     * @throws IOException when {@code pluginsDirectory} traverses a symbolic link or cannot be listed
     */
    static ResolvedInstallation resolve(
            final ConfinedPluginFiles files, final Path pluginsDirectory, final String pluginId) throws IOException {
        Objects.requireNonNull(files, "files");
        Objects.requireNonNull(pluginsDirectory, "pluginsDirectory");
        Objects.requireNonNull(pluginId, "pluginId");
        if (!Files.exists(pluginsDirectory, LinkOption.NOFOLLOW_LINKS)) {
            return ResolvedInstallation.EMPTY;
        }
        files.rejectLinks(pluginsDirectory);
        if (!Files.isDirectory(pluginsDirectory, LinkOption.NOFOLLOW_LINKS)) {
            return ResolvedInstallation.EMPTY;
        }
        final List<Path> jars = new ArrayList<>();
        final List<Path> pythonDirs = new ArrayList<>();
        try (var entries = Files.list(pluginsDirectory)) {
            for (Path path : entries.toList()) {
                if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
                        && path.getFileName().toString().endsWith(JAR_SUFFIX)) {
                    if (PluginArchiveMetadata.readIdentity(path)
                            .map(PluginArchiveMetadata.Identity::id)
                            .orElse("")
                            .equals(pluginId)) {
                        jars.add(path);
                    }
                } else if (PythonPluginZipInstaller.isPythonPluginDirectory(path)) {
                    if (PythonPluginZipInstaller.readMetadata(path, Locale.ROOT, false)
                            .map(PluginArchiveMetadata::id)
                            .orElse("")
                            .equals(pluginId)) {
                        pythonDirs.add(path);
                    }
                }
            }
        }
        final List<Path> sortedJars = jars.stream().sorted().toList();
        final List<Path> sortedPythonDirs = pythonDirs.stream().sorted().toList();
        final List<Path> all = new ArrayList<>(sortedJars.size() + sortedPythonDirs.size());
        all.addAll(sortedJars);
        all.addAll(sortedPythonDirs);
        return new ResolvedInstallation(all.stream().sorted().toList(), sortedPythonDirs, sortedJars);
    }

    /**
     * Matched installed plugin artifacts for one plugin identifier.
     *
     * @param allMatches all matching JAR files and Python plugin directories, sorted
     * @param pythonDirs matching Python plugin directories, sorted
     * @param jars matching JAR files, sorted
     */
    record ResolvedInstallation(List<Path> allMatches, List<Path> pythonDirs, List<Path> jars) {

        static final ResolvedInstallation EMPTY = new ResolvedInstallation(List.of(), List.of(), List.of());

        boolean isEmpty() {
            return allMatches.isEmpty();
        }

        boolean hasMultipleMatches() {
            return allMatches.size() > 1;
        }

        Optional<Path> singleTargetFor(final boolean isPythonZip) {
            if (allMatches.size() != 1) {
                return Optional.empty();
            }
            if (isPythonZip) {
                return pythonDirs.size() == 1 ? Optional.of(pythonDirs.get(0)) : Optional.empty();
            }
            return jars.size() == 1 ? Optional.of(jars.get(0)) : Optional.empty();
        }

        boolean hasOtherArtifactType(final boolean isPythonZip) {
            return isPythonZip ? !jars.isEmpty() : !pythonDirs.isEmpty();
        }
    }
}
