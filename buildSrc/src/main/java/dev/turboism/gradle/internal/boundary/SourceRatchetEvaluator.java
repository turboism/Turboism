package dev.turboism.gradle.internal.boundary;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * Deterministic source file-count and line-count ratchet evaluator for {@code :runtime},
 * {@code :bootstrap}, and all deployable plugins.
 *
 * <p>All filesystem walks sort paths deterministically and perform synchronous, bounded reads with
 * no timers or polling.
 */
public final class SourceRatchetEvaluator {

    private SourceRatchetEvaluator() {}

    /**
     * Evaluates a single directory-scoped ratchet (for example, editor root, cubism root, cubism
     * sub-packages, bootstrap root, or script package), enforcing completeness of any configured
     * {@code legacyFileLimits}.
     *
     * @param rootDir repository root directory
     * @param spec directory ratchet specification
     * @return violation messages in deterministic sorted path order
     */
    public static List<String> evaluateDirectoryRatchet(Path rootDir, DirectoryRatchet spec) {
        return evaluateDirectoryRatchet(rootDir, spec, true);
    }

    /**
     * Evaluates a single directory-scoped ratchet (for example, editor root, cubism root, cubism
     * sub-packages, bootstrap root, or script package).
     *
     * @param rootDir repository root directory
     * @param spec directory ratchet specification
     * @param enforceLegacyCompleteness whether to reject {@code legacyFileLimits} entries whose
     *     target file no longer exists under {@code spec.directory()}
     * @return violation messages in deterministic sorted path order
     */
    public static List<String> evaluateDirectoryRatchet(
            Path rootDir, DirectoryRatchet spec, boolean enforceLegacyCompleteness) {
        Path baseDir = rootDir.resolve(spec.directory());
        if (!Files.isDirectory(baseDir)) {
            return List.of();
        }
        List<Path> javaFiles = collectJavaFiles(baseDir, spec.scope());
        List<String> violations = new ArrayList<>();
        if (spec.maxFiles() != null && javaFiles.size() > spec.maxFiles()) {
            violations.add(spec.label()
                    + " file-count ratchet exceeded: "
                    + spec.directory()
                    + " contains "
                    + javaFiles.size()
                    + " direct .java files (limit: "
                    + spec.maxFiles()
                    + "); "
                    + spec.fileCountGuidance());
        }
        if (spec.maxFileLines() != null) {
            Map<String, Integer> legacyLimits = spec.legacyFileLimits();
            Set<String> seenLegacyPaths = new HashSet<>();
            for (Path file : javaFiles) {
                String relative = toUnixPath(baseDir.relativize(file));
                int lineCount = countLines(file);
                Integer legacyLimit = legacyLimits.get(relative);
                int effectiveLimit = legacyLimit != null ? legacyLimit : spec.maxFileLines();
                if (legacyLimit != null) {
                    seenLegacyPaths.add(relative);
                    if (legacyLimit <= spec.maxFileLines()) {
                        violations.add(spec.label()
                                + " line-count allowlist entry is invalid: "
                                + spec.directory()
                                + "/"
                                + relative
                                + " has legacy limit "
                                + legacyLimit
                                + " (<= default ceiling "
                                + spec.maxFileLines()
                                + "); remove it from legacyFileLimits in gradle/boundaries/ratchets.json");
                    } else if (lineCount <= spec.maxFileLines()) {
                        violations.add(spec.label()
                                + " line-count allowlist entry is stale: "
                                + spec.directory()
                                + "/"
                                + relative
                                + " now has "
                                + lineCount
                                + " lines (<= default ceiling "
                                + spec.maxFileLines()
                                + "); remove it from legacyFileLimits in gradle/boundaries/ratchets.json");
                    }
                }
                if (lineCount > effectiveLimit) {
                    violations.add(spec.label()
                            + " line-count ratchet exceeded: "
                            + spec.directory()
                            + "/"
                            + relative
                            + " has "
                            + lineCount
                            + " lines (limit: "
                            + effectiveLimit
                            + "); "
                            + spec.lineCountGuidance());
                }
            }
            if (enforceLegacyCompleteness && !legacyLimits.isEmpty()) {
                for (String missingPath : new TreeSet<>(legacyLimits.keySet())) {
                    if (!seenLegacyPaths.contains(missingPath)) {
                        violations.add(spec.label()
                                + " line-count allowlist entry is stale: "
                                + spec.directory()
                                + "/"
                                + missingPath
                                + " no longer exists; remove it from legacyFileLimits in"
                                + " gradle/boundaries/ratchets.json");
                    }
                }
            }
        }
        return violations;
    }

    /**
     * Evaluates line-count ratchets across every top-level package under
     * {@code runtime/src/main/java/dev/turboism}.
     *
     * <p>Every discovered top-level package must be present in {@code maxLinesByPackage}; missing
     * entries fail closed. When {@code enforceExactKeys} is {@code true}, stale package entries in
     * {@code maxLinesByPackage} that no longer exist on disk are also rejected.
     *
     * @param runtimeDevTurboismDir path to {@code runtime/src/main/java/dev/turboism}
     * @param maxLinesByPackage configured maximum line count per top-level package name
     * @param enforceExactKeys whether to reject configured package names missing from disk
     * @return violation messages in deterministic package and file path order
     */
    public static List<String> evaluateRuntimeTopPackageRatchets(
            Path runtimeDevTurboismDir, Map<String, Integer> maxLinesByPackage, boolean enforceExactKeys) {
        if (!Files.isDirectory(runtimeDevTurboismDir)) {
            return List.of();
        }
        Set<String> discoveredPackages = listImmediateSubdirectories(runtimeDevTurboismDir);
        List<String> violations = new ArrayList<>();
        for (String pkg : discoveredPackages) {
            Integer limit = maxLinesByPackage.get(pkg);
            if (limit == null) {
                violations.add("Missing :runtime top-level package line-count ratchet for dev.turboism."
                        + pkg
                        + ": register it in gradle/boundaries/ratchets.json");
                continue;
            }
            Path pkgDir = runtimeDevTurboismDir.resolve(pkg);
            for (Path file : collectJavaFiles(pkgDir, Scope.RECURSIVE)) {
                int lineCount = countLines(file);
                if (lineCount > limit) {
                    String relative = toUnixPath(runtimeDevTurboismDir.relativize(file));
                    violations.add("Runtime package line-count ratchet exceeded: runtime/src/main/java/dev/turboism/"
                            + relative
                            + " has "
                            + lineCount
                            + " lines (limit: "
                            + limit
                            + "); decompose collaborators instead of exceeding the baseline ceiling");
                }
            }
        }
        if (enforceExactKeys) {
            for (String configuredPkg : new TreeSet<>(maxLinesByPackage.keySet())) {
                if (!discoveredPackages.contains(configuredPkg)) {
                    violations.add("Stale :runtime top-level package ratchet in gradle/boundaries/ratchets.json: "
                            + configuredPkg
                            + " does not exist under runtime/src/main/java/dev/turboism");
                }
            }
        }
        return violations;
    }

    /**
     * Verifies fail-closed 1:1 coverage between deployable plugins in {@code settings.gradle.kts}
     * and the {@code deployablePlugins} map in {@code gradle/boundaries/ratchets.json}.
     *
     * @param deployablePluginPaths Gradle project paths of all deployable plugins
     * @param configuredPluginLimits configured maximum line count per deployable plugin path
     * @return violation messages for missing or stale plugin ratchet entries
     */
    public static List<String> verifyDeployablePluginRatchetCompleteness(
            Set<String> deployablePluginPaths, Map<String, Integer> configuredPluginLimits) {
        List<String> violations = new ArrayList<>();
        for (String pluginPath : new TreeSet<>(deployablePluginPaths)) {
            if (!configuredPluginLimits.containsKey(pluginPath)) {
                violations.add("Missing deployable plugin line-count ratchet for "
                        + pluginPath
                        + ": register it in gradle/boundaries/ratchets.json");
            }
        }
        for (String configuredPlugin : new TreeSet<>(configuredPluginLimits.keySet())) {
            if (!deployablePluginPaths.contains(configuredPlugin)) {
                violations.add("Stale deployable plugin ratchet in gradle/boundaries/ratchets.json: "
                        + configuredPlugin
                        + " is not a deployable plugin in settings.gradle.kts");
            }
        }
        return violations;
    }

    /**
     * Evaluates the single-file line-count ratchet for one deployable plugin's own production Java
     * sources.
     *
     * @param pluginPath Gradle project path of the plugin (e.g. {@code :plugins:model-import-3d})
     * @param rootDir repository root directory for reporting relative paths
     * @param pluginMainJavaDir path to {@code <pluginDir>/src/main/java}
     * @param maxFileLines maximum permitted line count for any {@code .java} file in the plugin
     * @return violation messages in deterministic sorted path order
     */
    public static List<String> evaluatePluginLineRatchet(
            String pluginPath, Path rootDir, Path pluginMainJavaDir, int maxFileLines) {
        if (!Files.isDirectory(pluginMainJavaDir)) {
            return List.of();
        }
        List<String> violations = new ArrayList<>();
        for (Path file : collectJavaFiles(pluginMainJavaDir, Scope.RECURSIVE)) {
            int lineCount = countLines(file);
            if (lineCount > maxFileLines) {
                String relative = toUnixPath(rootDir.relativize(file));
                violations.add("Plugin line-count ratchet exceeded in "
                        + pluginPath
                        + ": "
                        + relative
                        + " has "
                        + lineCount
                        + " lines (limit: "
                        + maxFileLines
                        + "); decompose collaborators instead of exceeding the baseline ceiling");
            }
        }
        return violations;
    }

    private static Set<String> listImmediateSubdirectories(Path dir) {
        Set<String> names = new TreeSet<>();
        try (Stream<Path> stream = Files.list(dir)) {
            stream.filter(Files::isDirectory)
                    .forEach(path -> names.add(path.getFileName().toString()));
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        return names;
    }

    private static List<Path> collectJavaFiles(Path baseDir, Scope scope) {
        try (Stream<Path> stream = scope == Scope.DIRECT_ONLY ? Files.list(baseDir) : Files.walk(baseDir)) {
            return stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".java"))
                    .filter(path -> scope != Scope.SUBPACKAGES_ONLY || !baseDir.equals(path.getParent()))
                    .sorted(Comparator.comparing(path -> toUnixPath(baseDir.relativize(path))))
                    .toList();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static int countLines(Path file) {
        try {
            return Files.readAllLines(file, StandardCharsets.UTF_8).size();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static String toUnixPath(Path path) {
        return path.toString().replace('\\', '/');
    }

    /** File-selection scope for a {@link DirectoryRatchet}. */
    public enum Scope {
        /** Only {@code .java} files placed directly inside the target directory. */
        DIRECT_ONLY,
        /** Only {@code .java} files placed in subdirectories below the target directory. */
        SUBPACKAGES_ONLY,
        /** All {@code .java} files recursively under the target directory. */
        RECURSIVE
    }

    /**
     * Declarative specification for one directory-level file-count and/or line-count ratchet.
     *
     * @param id unique identifier for the ratchet entry
     * @param label human-readable prefix used in violation messages
     * @param directory repository-relative directory path
     * @param scope which {@code .java} files under {@code directory} are evaluated
     * @param maxFiles optional maximum direct file count (null when not enforced)
     * @param maxFileLines optional maximum line count per file (null when not enforced)
     * @param fileCountGuidance remediation guidance appended to file-count violations
     * @param lineCountGuidance remediation guidance appended to line-count violations
     * @param legacyFileLimits strictly non-increasing transitional line-count allowlist keyed by
     *     directory-relative Unix path
     */
    public record DirectoryRatchet(
            String id,
            String label,
            String directory,
            Scope scope,
            Integer maxFiles,
            Integer maxFileLines,
            String fileCountGuidance,
            String lineCountGuidance,
            Map<String, Integer> legacyFileLimits) {

        /**
         * Compact constructor normalizing {@code legacyFileLimits} to an unmodifiable map.
         *
         * @param id unique identifier for the ratchet entry
         * @param label human-readable prefix used in violation messages
         * @param directory repository-relative directory path
         * @param scope which {@code .java} files under {@code directory} are evaluated
         * @param maxFiles optional maximum direct file count (null when not enforced)
         * @param maxFileLines optional maximum line count per file (null when not enforced)
         * @param fileCountGuidance remediation guidance appended to file-count violations
         * @param lineCountGuidance remediation guidance appended to line-count violations
         * @param legacyFileLimits strictly non-increasing transitional line-count allowlist keyed by
         *     directory-relative Unix path
         */
        public DirectoryRatchet {
            legacyFileLimits = legacyFileLimits == null ? Map.of() : Map.copyOf(legacyFileLimits);
        }

        /**
         * Convenience constructor for directory ratchets without transitional legacy file limits.
         *
         * @param id unique identifier for the ratchet entry
         * @param label human-readable prefix used in violation messages
         * @param directory repository-relative directory path
         * @param scope which {@code .java} files under {@code directory} are evaluated
         * @param maxFiles optional maximum direct file count (null when not enforced)
         * @param maxFileLines optional maximum line count per file (null when not enforced)
         * @param fileCountGuidance remediation guidance appended to file-count violations
         * @param lineCountGuidance remediation guidance appended to line-count violations
         */
        public DirectoryRatchet(
                String id,
                String label,
                String directory,
                Scope scope,
                Integer maxFiles,
                Integer maxFileLines,
                String fileCountGuidance,
                String lineCountGuidance) {
            this(id, label, directory, scope, maxFiles, maxFileLines, fileCountGuidance, lineCountGuidance, Map.of());
        }
    }
}
