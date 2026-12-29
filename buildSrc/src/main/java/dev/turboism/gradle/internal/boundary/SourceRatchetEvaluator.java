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
     * @param configuredPluginLimits configured per-plugin line ratchets
     * @return violation messages for missing or stale plugin ratchet entries
     */
    public static List<String> verifyDeployablePluginRatchetCompleteness(
            Set<String> deployablePluginPaths, Map<String, PluginLineRatchet> configuredPluginLimits) {
        return verifyProjectRatchetCompleteness(
                deployablePluginPaths, configuredPluginLimits.keySet(), "deployable plugin");
    }

    /**
     * Verifies fail-closed 1:1 coverage between shared plugin libraries ({@code :plugins:shared:*})
     * in {@code settings.gradle.kts} and the {@code sharedPluginLibraries} map in
     * {@code gradle/boundaries/ratchets.json}.
     *
     * @param sharedLibraryPaths Gradle project paths of all shared plugin libraries
     * @param configuredLibraryLimits configured per-library line ratchets
     * @return violation messages for missing or stale shared plugin library ratchet entries
     */
    public static List<String> verifySharedPluginLibraryRatchetCompleteness(
            Set<String> sharedLibraryPaths, Map<String, PluginLineRatchet> configuredLibraryLimits) {
        return verifyProjectRatchetCompleteness(
                sharedLibraryPaths, configuredLibraryLimits.keySet(), "shared plugin library");
    }

    private static List<String> verifyProjectRatchetCompleteness(
            Set<String> actualPaths, Set<String> configuredPaths, String kindLabel) {
        List<String> violations = new ArrayList<>();
        for (String projectPath : new TreeSet<>(actualPaths)) {
            if (!configuredPaths.contains(projectPath)) {
                violations.add("Missing "
                        + kindLabel
                        + " line-count ratchet for "
                        + projectPath
                        + ": register it in gradle/boundaries/ratchets.json");
            }
        }
        for (String configuredPath : new TreeSet<>(configuredPaths)) {
            if (!actualPaths.contains(configuredPath)) {
                violations.add("Stale "
                        + kindLabel
                        + " ratchet in gradle/boundaries/ratchets.json: "
                        + configuredPath
                        + " is not a "
                        + kindLabel
                        + " in settings.gradle.kts");
            }
        }
        return violations;
    }

    /**
     * Evaluates the per-file line-count ratchet for one deployable plugin or shared plugin library,
     * enforcing completeness of any configured {@code legacyFileLimits}.
     *
     * @param pluginPath Gradle project path (e.g. {@code :plugins:model-import-3d} or
     *     {@code :plugins:shared:declarative-mesh})
     * @param rootDir repository root directory for reporting relative paths
     * @param pluginMainJavaDir path to {@code <projectDir>/src/main/java}
     * @param ratchet line-count ratchet specification (default ceiling plus per-file legacy limits)
     * @return violation messages in deterministic sorted path order
     */
    public static List<String> evaluatePluginLineRatchet(
            String pluginPath, Path rootDir, Path pluginMainJavaDir, PluginLineRatchet ratchet) {
        return evaluatePluginLineRatchet(pluginPath, rootDir, pluginMainJavaDir, ratchet, true);
    }

    /**
     * Evaluates the per-file line-count ratchet for one deployable plugin or shared plugin library.
     *
     * @param pluginPath Gradle project path (e.g. {@code :plugins:model-import-3d} or
     *     {@code :plugins:shared:declarative-mesh})
     * @param rootDir repository root directory for reporting relative paths
     * @param pluginMainJavaDir path to {@code <projectDir>/src/main/java}
     * @param ratchet line-count ratchet specification (default ceiling plus per-file legacy limits)
     * @param enforceLegacyCompleteness whether to reject {@code legacyFileLimits} entries whose
     *     target file no longer exists under {@code pluginMainJavaDir}
     * @return violation messages in deterministic sorted path order
     */
    public static List<String> evaluatePluginLineRatchet(
            String pluginPath,
            Path rootDir,
            Path pluginMainJavaDir,
            PluginLineRatchet ratchet,
            boolean enforceLegacyCompleteness) {
        if (!Files.isDirectory(pluginMainJavaDir)) {
            return List.of();
        }
        Map<String, Integer> legacyLimits = ratchet.legacyFileLimits();
        Set<String> seenLegacyPaths = new HashSet<>();
        List<String> violations = new ArrayList<>();
        for (Path file : collectJavaFiles(pluginMainJavaDir, Scope.RECURSIVE)) {
            String sourceRelative = toUnixPath(pluginMainJavaDir.relativize(file));
            String repoRelative = toUnixPath(rootDir.relativize(file));
            int lineCount = countLines(file);
            Integer legacyLimit = legacyLimits.get(sourceRelative);
            int effectiveLimit = legacyLimit != null ? legacyLimit : ratchet.maxFileLines();
            if (legacyLimit != null) {
                seenLegacyPaths.add(sourceRelative);
                if (legacyLimit <= ratchet.maxFileLines()) {
                    violations.add("Plugin line-count allowlist entry is invalid in "
                            + pluginPath
                            + ": "
                            + repoRelative
                            + " has legacy limit "
                            + legacyLimit
                            + " (<= default ceiling "
                            + ratchet.maxFileLines()
                            + "); remove it from legacyFileLimits in gradle/boundaries/ratchets.json");
                } else if (lineCount <= ratchet.maxFileLines()) {
                    violations.add("Plugin line-count allowlist entry is stale in "
                            + pluginPath
                            + ": "
                            + repoRelative
                            + " now has "
                            + lineCount
                            + " lines (<= default ceiling "
                            + ratchet.maxFileLines()
                            + "); remove it from legacyFileLimits in gradle/boundaries/ratchets.json");
                } else if (legacyLimit > lineCount) {
                    violations.add("Plugin line-count allowlist entry can be tightened in "
                            + pluginPath
                            + ": "
                            + repoRelative
                            + " now has "
                            + lineCount
                            + " lines (< legacy limit "
                            + legacyLimit
                            + "); tighten legacyFileLimits in gradle/boundaries/ratchets.json to "
                            + lineCount);
                }
            }
            if (lineCount > effectiveLimit) {
                violations.add("Plugin line-count ratchet exceeded in "
                        + pluginPath
                        + ": "
                        + repoRelative
                        + " has "
                        + lineCount
                        + " lines (limit: "
                        + effectiveLimit
                        + "); decompose into package-private collaborators instead of exceeding the baseline ceiling"
                        + " in gradle/boundaries/ratchets.json");
            }
        }
        if (enforceLegacyCompleteness && !legacyLimits.isEmpty()) {
            for (String missingPath : new TreeSet<>(legacyLimits.keySet())) {
                if (!seenLegacyPaths.contains(missingPath)) {
                    String displayPath = toUnixPath(rootDir.relativize(pluginMainJavaDir.resolve(missingPath)));
                    violations.add("Plugin line-count allowlist entry is stale in "
                            + pluginPath
                            + ": "
                            + displayPath
                            + " no longer exists; remove it from legacyFileLimits in gradle/boundaries/ratchets.json");
                }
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

    /**
     * Declarative per-file line-count ratchet for a deployable plugin or shared plugin library.
     *
     * @param maxFileLines default maximum line count permitted for normal {@code .java} files
     * @param legacyFileLimits strictly non-increasing transitional line-count allowlist keyed by
     *     {@code src/main/java}-relative Unix path
     */
    public record PluginLineRatchet(int maxFileLines, Map<String, Integer> legacyFileLimits) {

        /**
         * Compact constructor normalizing {@code legacyFileLimits} to an unmodifiable map.
         *
         * @param maxFileLines default maximum line count permitted for normal {@code .java} files
         * @param legacyFileLimits strictly non-increasing transitional line-count allowlist keyed by
         *     {@code src/main/java}-relative Unix path
         */
        public PluginLineRatchet {
            legacyFileLimits = legacyFileLimits == null ? Map.of() : Map.copyOf(legacyFileLimits);
        }

        /**
         * Convenience constructor for plugins/libraries without transitional legacy file limits.
         *
         * @param maxFileLines default maximum line count permitted for all {@code .java} files
         */
        public PluginLineRatchet(int maxFileLines) {
            this(maxFileLines, Map.of());
        }
    }
}
