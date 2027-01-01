package dev.turboism.gradle.internal.boundary;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * Deterministic source file-count and line-count ratchet evaluator for {@code :runtime},
 * {@code :bootstrap}, core modules, shared plugin libraries, and all deployable plugins.
 *
 * <p>All filesystem walks sort paths deterministically and perform synchronous, bounded reads with
 * no timers or polling.
 */
public final class SourceRatchetEvaluator {

    /** Direct {@code .java} file-count threshold above which a core directory must have a {@code directoryRatchets} entry. */
    public static final int UNMANAGED_CORE_DIRECTORY_FILE_THRESHOLD = 20;

    private static final String DEFAULT_LINE_GUIDANCE =
            "decompose collaborators into package-private helpers instead of exceeding the baseline ceiling";

    private static final String PLUGIN_LINE_GUIDANCE =
            "decompose into package-private collaborators instead of exceeding the baseline ceiling"
                    + " in gradle/boundaries/ratchets.json";

    private SourceRatchetEvaluator() {}

    /**
     * Scans all governed core module {@code src/main/java} trees and rejects any directory whose
     * direct {@code .java} file count reaches or exceeds {@code threshold} without a matching
     * {@code directOnly} {@link DirectoryRatchet} specifying {@code maxFiles}.
     *
     * @param rootDir repository root directory
     * @param coreModuleMainJavaDirs map of Gradle module path to its {@code src/main/java} directory
     * @param directoryRatchets configured directory ratchets from {@code gradle/boundaries/ratchets.json}
     * @param threshold inclusive direct {@code .java} file-count threshold (e.g. {@link #UNMANAGED_CORE_DIRECTORY_FILE_THRESHOLD})
     * @return violation messages in deterministic sorted module and directory order
     */
    public static List<String> evaluateUnmanagedHighDensityCoreDirectories(
            Path rootDir,
            Map<String, Path> coreModuleMainJavaDirs,
            List<DirectoryRatchet> directoryRatchets,
            int threshold) {
        Set<String> managedDirectories = new HashSet<>();
        for (DirectoryRatchet spec : directoryRatchets) {
            if (spec.scope() == Scope.DIRECT_ONLY
                    && spec.maxFiles() != null
                    && spec.fileExtensions().contains(".java")) {
                managedDirectories.add(normalizeDirectoryKey(spec.directory()));
            }
        }
        List<String> violations = new ArrayList<>();
        for (String modulePath : new TreeSet<>(coreModuleMainJavaDirs.keySet())) {
            Path srcDir = coreModuleMainJavaDirs.get(modulePath);
            if (srcDir == null || !Files.isDirectory(srcDir)) {
                continue;
            }
            List<Path> directories;
            try (Stream<Path> stream = Files.walk(srcDir)) {
                directories = stream.filter(Files::isDirectory)
                        .sorted(Comparator.comparing(path -> toUnixPath(rootDir.relativize(path))))
                        .toList();
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
            for (Path dir : directories) {
                List<Path> directJavaFiles = collectJavaFiles(dir, Scope.DIRECT_ONLY, Set.of());
                if (directJavaFiles.size() < threshold) {
                    continue;
                }
                String relDir = normalizeDirectoryKey(toUnixPath(rootDir.relativize(dir)));
                if (!managedDirectories.contains(relDir)) {
                    violations.add("Unmanaged high-density core directory in "
                            + modulePath
                            + ": "
                            + relDir
                            + " contains "
                            + directJavaFiles.size()
                            + " direct .java files (>= threshold "
                            + threshold
                            + "); register a directOnly directoryRatchet with maxFiles in"
                            + " gradle/boundaries/ratchets.json");
                }
            }
        }
        return violations;
    }

    private static String normalizeDirectoryKey(String directory) {
        String normalized = directory.replace('\\', '/');
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }

    /**
     * Evaluates a single directory-scoped ratchet (for example, editor root, cubism root, cubism
     * sub-packages, bootstrap root, script package, or MCP domain), enforcing completeness of any
     * configured {@code legacyFileLimits}.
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
     * sub-packages, bootstrap root, script package, or MCP domain).
     *
     * @param rootDir repository root directory
     * @param spec directory ratchet specification
     * @param enforceLegacyCompleteness whether to reject {@code legacyFileLimits} entries whose
     *     target file no longer exists under {@code spec.directory()} and enforce tightening when
     *     the actual direct file count is below {@code spec.maxFiles()}
     * @return violation messages in deterministic sorted path order
     */
    public static List<String> evaluateDirectoryRatchet(
            Path rootDir, DirectoryRatchet spec, boolean enforceLegacyCompleteness) {
        Path baseDir = rootDir.resolve(spec.directory());
        if (!Files.isDirectory(baseDir)) {
            return List.of();
        }
        List<String> violations = new ArrayList<>();
        if (!spec.classifiedSubPackages().isEmpty()) {
            for (String subPkg : listImmediateSubdirectories(baseDir)) {
                if (!spec.classifiedSubPackages().contains(subPkg)) {
                    violations.add("Unclassified "
                            + spec.label()
                            + " sub-package "
                            + spec.directory()
                            + "/"
                            + subPkg
                            + ": classify it in gradle/boundaries/ratchets.json");
                }
            }
        }
        List<Path> matchedFiles =
                collectMatchingFiles(baseDir, spec.scope(), spec.excludedSubDirectories(), spec.fileExtensions());
        if (!spec.allowedRootFiles().isEmpty()) {
            List<Path> directFiles = spec.scope() == Scope.DIRECT_ONLY
                    ? matchedFiles
                    : collectMatchingFiles(baseDir, Scope.DIRECT_ONLY, Set.of(), spec.fileExtensions());
            for (Path file : directFiles) {
                String fileName = file.getFileName().toString();
                if (!spec.allowedRootFiles().contains(fileName)) {
                    violations.add(spec.label()
                            + " root package backflow violation: "
                            + spec.directory()
                            + "/"
                            + fileName
                            + " is not an allowed root assembly file; "
                            + spec.fileCountGuidance());
                }
            }
        }
        String extensionLabel = formatExtensionLabel(spec.fileExtensions());
        if (spec.maxFiles() != null && matchedFiles.size() > spec.maxFiles()) {
            violations.add(spec.label()
                    + " file-count ratchet exceeded: "
                    + spec.directory()
                    + " contains "
                    + matchedFiles.size()
                    + " direct "
                    + extensionLabel
                    + " files (limit: "
                    + spec.maxFiles()
                    + "); "
                    + spec.fileCountGuidance());
        } else if (enforceLegacyCompleteness && spec.maxFiles() != null && matchedFiles.size() < spec.maxFiles()) {
            violations.add(spec.label()
                    + " file-count ratchet can be tightened: "
                    + spec.directory()
                    + " now contains "
                    + matchedFiles.size()
                    + " direct "
                    + extensionLabel
                    + " files (< limit "
                    + spec.maxFiles()
                    + "); tighten maxFiles in gradle/boundaries/ratchets.json to "
                    + matchedFiles.size());
        }
        if (spec.maxFileLines() != null) {
            evaluateFileLineLimits(
                    baseDir,
                    spec.directory(),
                    spec.label(),
                    "",
                    matchedFiles,
                    spec.maxFileLines(),
                    spec.legacyFileLimits(),
                    spec.lineCountGuidance(),
                    enforceLegacyCompleteness,
                    violations);
        }
        return violations;
    }

    /**
     * Evaluates line-count ratchets across every top-level package under
     * {@code runtime/src/main/java/dev/turboism} using flat per-package ceilings.
     *
     * @param runtimeDevTurboismDir path to {@code runtime/src/main/java/dev/turboism}
     * @param maxLinesByPackage configured maximum line count per top-level package name
     * @param enforceExactKeys whether to reject configured package names missing from disk
     * @return violation messages in deterministic package and file path order
     */
    public static List<String> evaluateRuntimeTopPackageRatchets(
            Path runtimeDevTurboismDir, Map<String, Integer> maxLinesByPackage, boolean enforceExactKeys) {
        Map<String, LineRatchet> converted = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> entry : maxLinesByPackage.entrySet()) {
            converted.put(entry.getKey(), new LineRatchet(entry.getValue(), Map.of()));
        }
        return evaluateRuntimeTopPackageRatchets(runtimeDevTurboismDir, 1000, converted, enforceExactKeys);
    }

    /**
     * Evaluates line-count ratchets across every top-level package under
     * {@code runtime/src/main/java/dev/turboism}, applying {@code defaultMaxFileLines} as the
     * baseline ceiling and enforcing per-file {@code legacyFileLimits} with automatic stale and
     * invalid allowlist detection.
     *
     * <p>Every discovered top-level package must be present in {@code ratchetsByPackage}; missing
     * entries fail closed. When {@code enforceExactKeys} is {@code true}, stale package entries and
     * missing legacy files that no longer exist on disk are also rejected.
     *
     * @param runtimeDevTurboismDir path to {@code runtime/src/main/java/dev/turboism}
     * @param defaultMaxFileLines repository-wide default maximum line count per file
     * @param ratchetsByPackage configured line ratchet per top-level package name
     * @param enforceExactKeys whether to reject stale package entries and missing legacy files
     * @return violation messages in deterministic package and file path order
     */
    public static List<String> evaluateRuntimeTopPackageRatchets(
            Path runtimeDevTurboismDir,
            int defaultMaxFileLines,
            Map<String, LineRatchet> ratchetsByPackage,
            boolean enforceExactKeys) {
        if (!Files.isDirectory(runtimeDevTurboismDir)) {
            return List.of();
        }
        Set<String> discoveredPackages = listImmediateSubdirectories(runtimeDevTurboismDir);
        List<String> violations = new ArrayList<>();
        for (String pkg : discoveredPackages) {
            LineRatchet ratchet = ratchetsByPackage.get(pkg);
            if (ratchet == null) {
                violations.add("Missing :runtime top-level package line-count ratchet for dev.turboism."
                        + pkg
                        + ": register it in gradle/boundaries/ratchets.json");
                continue;
            }
            Path pkgDir = runtimeDevTurboismDir.resolve(pkg);
            List<Path> javaFiles = collectJavaFiles(pkgDir, Scope.RECURSIVE, Set.of());
            int effectiveDefault = ratchet.effectiveMaxFileLines(defaultMaxFileLines);
            evaluateFileLineLimits(
                    pkgDir,
                    "runtime/src/main/java/dev/turboism/" + pkg,
                    "Runtime package",
                    "",
                    javaFiles,
                    effectiveDefault,
                    ratchet.legacyFileLimits(),
                    DEFAULT_LINE_GUIDANCE,
                    enforceExactKeys,
                    violations);
        }
        if (enforceExactKeys) {
            for (String configuredPkg : new TreeSet<>(ratchetsByPackage.keySet())) {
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
     * Verifies fail-closed 1:1 coverage between non-runtime, non-deployable-plugin production
     * modules in {@code settings.gradle.kts} and the {@code moduleRatchets} map in
     * {@code gradle/boundaries/ratchets.json}.
     *
     * @param productionModulePaths Gradle project paths of all governed production modules
     * @param configuredModuleRatchets configured line ratchets keyed by Gradle project path
     * @return violation messages for missing or stale module ratchet entries
     */
    public static List<String> verifyModuleRatchetCompleteness(
            Set<String> productionModulePaths, Map<String, LineRatchet> configuredModuleRatchets) {
        List<String> violations = new ArrayList<>();
        for (String modulePath : new TreeSet<>(productionModulePaths)) {
            if (!configuredModuleRatchets.containsKey(modulePath)) {
                violations.add("Missing module line-count ratchet for "
                        + modulePath
                        + ": register it in moduleRatchets in gradle/boundaries/ratchets.json");
            }
        }
        for (String configuredModule : new TreeSet<>(configuredModuleRatchets.keySet())) {
            if (!productionModulePaths.contains(configuredModule)) {
                violations.add("Stale module ratchet in gradle/boundaries/ratchets.json: "
                        + configuredModule
                        + " is not a governed production module in settings.gradle.kts");
            }
        }
        return violations;
    }

    /**
     * Evaluates the single-file line-count ratchet for one production module's {@code src/main/java}
     * tree, applying {@code defaultMaxFileLines} and enforcing per-file {@code legacyFileLimits}.
     *
     * @param modulePath Gradle project path of the module (e.g. {@code :sdk})
     * @param rootDir repository root directory for reporting relative paths
     * @param moduleMainJavaDir path to {@code <moduleDir>/src/main/java}
     * @param defaultMaxFileLines repository-wide default maximum line count per file
     * @param ratchet module line ratchet specification
     * @param enforceLegacyCompleteness whether to reject {@code legacyFileLimits} entries whose
     *     target file no longer exists
     * @return violation messages in deterministic sorted path order
     */
    public static List<String> evaluateModuleLineRatchet(
            String modulePath,
            Path rootDir,
            Path moduleMainJavaDir,
            int defaultMaxFileLines,
            LineRatchet ratchet,
            boolean enforceLegacyCompleteness) {
        if (!Files.isDirectory(moduleMainJavaDir)) {
            return List.of();
        }
        List<Path> javaFiles = collectJavaFiles(moduleMainJavaDir, Scope.RECURSIVE, Set.of());
        String displayPrefix = toUnixPath(rootDir.relativize(moduleMainJavaDir));
        int effectiveDefault = ratchet.effectiveMaxFileLines(defaultMaxFileLines);
        List<String> violations = new ArrayList<>();
        evaluateFileLineLimits(
                moduleMainJavaDir,
                displayPrefix,
                "Module " + modulePath,
                "",
                javaFiles,
                effectiveDefault,
                ratchet.legacyFileLimits(),
                DEFAULT_LINE_GUIDANCE,
                enforceLegacyCompleteness,
                violations);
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
        List<Path> javaFiles = collectJavaFiles(pluginMainJavaDir, Scope.RECURSIVE, Set.of());
        String displayPrefix = toUnixPath(rootDir.relativize(pluginMainJavaDir));
        List<String> violations = new ArrayList<>();
        evaluateFileLineLimits(
                pluginMainJavaDir,
                displayPrefix,
                "Plugin",
                " in " + pluginPath,
                javaFiles,
                ratchet.maxFileLines(),
                ratchet.legacyFileLimits(),
                PLUGIN_LINE_GUIDANCE,
                enforceLegacyCompleteness,
                violations);
        return violations;
    }

    private static void evaluateFileLineLimits(
            Path baseDir,
            String displayPrefix,
            String label,
            String scopeSuffix,
            List<Path> javaFiles,
            int defaultCeiling,
            Map<String, Integer> legacyLimits,
            String lineCountGuidance,
            boolean enforceLegacyCompleteness,
            List<String> violations) {
        Set<String> seenLegacyPaths = new HashSet<>();
        for (Path file : javaFiles) {
            String relative = toUnixPath(baseDir.relativize(file));
            String displayPath = joinDisplayPath(displayPrefix, relative);
            int lineCount = countLines(file);
            Integer legacyLimit = legacyLimits.get(relative);
            int effectiveLimit = legacyLimit != null ? legacyLimit : defaultCeiling;
            if (legacyLimit != null) {
                seenLegacyPaths.add(relative);
                if (legacyLimit <= defaultCeiling) {
                    violations.add(label
                            + " line-count allowlist entry is invalid"
                            + scopeSuffix
                            + ": "
                            + displayPath
                            + " has legacy limit "
                            + legacyLimit
                            + " (<= default ceiling "
                            + defaultCeiling
                            + "); remove it from legacyFileLimits in gradle/boundaries/ratchets.json");
                } else if (lineCount <= defaultCeiling) {
                    violations.add(label
                            + " line-count allowlist entry is stale"
                            + scopeSuffix
                            + ": "
                            + displayPath
                            + " now has "
                            + lineCount
                            + " lines (<= default ceiling "
                            + defaultCeiling
                            + "); remove it from legacyFileLimits in gradle/boundaries/ratchets.json");
                } else if (legacyLimit > lineCount) {
                    violations.add(label
                            + " line-count allowlist entry can be tightened"
                            + scopeSuffix
                            + ": "
                            + displayPath
                            + " now has "
                            + lineCount
                            + " lines (< legacy limit "
                            + legacyLimit
                            + "); tighten legacyFileLimits in gradle/boundaries/ratchets.json to "
                            + lineCount);
                }
            }
            if (lineCount > effectiveLimit) {
                violations.add(label
                        + " line-count ratchet exceeded"
                        + scopeSuffix
                        + ": "
                        + displayPath
                        + " has "
                        + lineCount
                        + " lines (limit: "
                        + effectiveLimit
                        + "); "
                        + lineCountGuidance);
            }
        }
        if (enforceLegacyCompleteness && !legacyLimits.isEmpty()) {
            for (String missingPath : new TreeSet<>(legacyLimits.keySet())) {
                if (!seenLegacyPaths.contains(missingPath)) {
                    String displayPath = joinDisplayPath(displayPrefix, missingPath);
                    violations.add(label
                            + " line-count allowlist entry is stale"
                            + scopeSuffix
                            + ": "
                            + displayPath
                            + " no longer exists; remove it from legacyFileLimits in gradle/boundaries/ratchets.json");
                }
            }
        }
    }

    private static String joinDisplayPath(String displayPrefix, String relativePath) {
        return displayPrefix.isEmpty() ? relativePath : displayPrefix + "/" + relativePath;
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

    private static List<Path> collectJavaFiles(Path baseDir, Scope scope, Set<String> excludedSubDirectories) {
        return collectMatchingFiles(baseDir, scope, excludedSubDirectories, Set.of(".java"));
    }

    private static List<Path> collectMatchingFiles(
            Path baseDir, Scope scope, Set<String> excludedSubDirectories, Set<String> fileExtensions) {
        try (Stream<Path> stream = scope == Scope.DIRECT_ONLY ? Files.list(baseDir) : Files.walk(baseDir)) {
            return stream.filter(Files::isRegularFile)
                    .filter(path -> matchesAnyExtension(path.getFileName().toString(), fileExtensions))
                    .filter(path -> scope != Scope.SUBPACKAGES_ONLY || !baseDir.equals(path.getParent()))
                    .filter(path -> !isInExcludedSubDirectory(baseDir, path, excludedSubDirectories))
                    .sorted(Comparator.comparing(path -> toUnixPath(baseDir.relativize(path))))
                    .toList();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static boolean matchesAnyExtension(String fileName, Set<String> fileExtensions) {
        for (String ext : fileExtensions) {
            if (fileName.endsWith(ext)) {
                return true;
            }
        }
        return false;
    }

    private static String formatExtensionLabel(Set<String> fileExtensions) {
        if (fileExtensions.size() == 1) {
            return fileExtensions.iterator().next();
        }
        return String.join("/", new TreeSet<>(fileExtensions));
    }

    private static boolean isInExcludedSubDirectory(Path baseDir, Path file, Set<String> excludedSubDirectories) {
        if (excludedSubDirectories.isEmpty()) {
            return false;
        }
        String relative = toUnixPath(baseDir.relativize(file));
        int slash = relative.indexOf('/');
        if (slash < 0) {
            return false;
        }
        return excludedSubDirectories.contains(relative.substring(0, slash));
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
     * Declarative line-count ratchet with optional package/module-specific ceiling override and
     * per-file transitional {@code legacyFileLimits}.
     *
     * @param maxFileLines optional override for the default single-file line ceiling (null inherits
     *     {@code defaultMaxFileLines})
     * @param legacyFileLimits strictly non-increasing transitional line-count allowlist keyed by
     *     root-relative Unix path
     */
    public record LineRatchet(Integer maxFileLines, Map<String, Integer> legacyFileLimits) {

        /**
         * Compact constructor normalizing {@code legacyFileLimits} to an unmodifiable map.
         *
         * @param maxFileLines optional override for the default single-file line ceiling
         * @param legacyFileLimits strictly non-increasing transitional line-count allowlist
         */
        public LineRatchet {
            legacyFileLimits = legacyFileLimits == null ? Map.of() : Map.copyOf(legacyFileLimits);
        }

        /**
         * Returns the effective default single-file line ceiling for this ratchet.
         *
         * @param defaultMaxFileLines repository-wide default maximum line count per file
         * @return {@link #maxFileLines()} when non-null, otherwise {@code defaultMaxFileLines}
         */
        public int effectiveMaxFileLines(int defaultMaxFileLines) {
            return maxFileLines != null ? maxFileLines : defaultMaxFileLines;
        }
    }

    /**
     * Declarative specification for one directory-level file-count, line-count, sub-package
     * classification, and/or root-file allowlist ratchet.
     *
     * @param id unique identifier for the ratchet entry
     * @param label human-readable prefix used in violation messages
     * @param directory repository-relative directory path
     * @param scope which {@code .java} files under {@code directory} are evaluated
     * @param maxFiles optional maximum direct file count (null when not enforced)
     * @param maxFileLines optional maximum line count per file (null when not enforced)
     * @param fileCountGuidance remediation guidance appended to file-count and backflow violations
     * @param lineCountGuidance remediation guidance appended to line-count violations
     * @param legacyFileLimits strictly non-increasing transitional line-count allowlist keyed by
     *     directory-relative Unix path
     * @param classifiedSubPackages optional exhaustive set of immediate sub-package names allowed
     *     under {@code directory} (empty when not enforced)
     * @param allowedRootFiles optional exhaustive set of direct {@code .java} filenames allowed
     *     directly in {@code directory} (empty when not enforced)
     * @param excludedSubDirectories optional set of immediate subdirectory names excluded from
     *     recursive or subpackage-only line-count scans
     * @param fileExtensions optional set of filename suffixes to include (defaults to {@code .java}
     *     when null or empty)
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
            Map<String, Integer> legacyFileLimits,
            Set<String> classifiedSubPackages,
            Set<String> allowedRootFiles,
            Set<String> excludedSubDirectories,
            Set<String> fileExtensions) {

        /**
         * Compact constructor normalizing collection fields to immutable copies.
         *
         * @param id unique identifier for the ratchet entry
         * @param label human-readable prefix used in violation messages
         * @param directory repository-relative directory path
         * @param scope which matching files under {@code directory} are evaluated
         * @param maxFiles optional maximum direct file count (null when not enforced)
         * @param maxFileLines optional maximum line count per file (null when not enforced)
         * @param fileCountGuidance remediation guidance appended to file-count and backflow
         *     violations
         * @param lineCountGuidance remediation guidance appended to line-count violations
         * @param legacyFileLimits strictly non-increasing transitional line-count allowlist
         * @param classifiedSubPackages optional exhaustive set of immediate sub-packages
         * @param allowedRootFiles optional exhaustive set of allowed direct root filenames
         * @param excludedSubDirectories optional set of immediate subdirectories excluded from scan
         * @param fileExtensions optional set of filename suffixes (defaults to {@code .java})
         */
        public DirectoryRatchet {
            legacyFileLimits = legacyFileLimits == null ? Map.of() : Map.copyOf(legacyFileLimits);
            classifiedSubPackages = classifiedSubPackages == null ? Set.of() : Set.copyOf(classifiedSubPackages);
            allowedRootFiles = allowedRootFiles == null ? Set.of() : Set.copyOf(allowedRootFiles);
            excludedSubDirectories = excludedSubDirectories == null ? Set.of() : Set.copyOf(excludedSubDirectories);
            fileExtensions =
                    (fileExtensions == null || fileExtensions.isEmpty()) ? Set.of(".java") : Set.copyOf(fileExtensions);
        }

        /**
         * Convenience constructor for {@code .java}-scoped directory ratchets.
         *
         * @param id unique identifier for the ratchet entry
         * @param label human-readable prefix used in violation messages
         * @param directory repository-relative directory path
         * @param scope which {@code .java} files under {@code directory} are evaluated
         * @param maxFiles optional maximum direct file count (null when not enforced)
         * @param maxFileLines optional maximum line count per file (null when not enforced)
         * @param fileCountGuidance remediation guidance appended to file-count and backflow
         *     violations
         * @param lineCountGuidance remediation guidance appended to line-count violations
         * @param legacyFileLimits strictly non-increasing transitional line-count allowlist
         * @param classifiedSubPackages optional exhaustive set of immediate sub-packages
         * @param allowedRootFiles optional exhaustive set of allowed direct root filenames
         * @param excludedSubDirectories optional set of immediate subdirectories excluded from scan
         */
        public DirectoryRatchet(
                String id,
                String label,
                String directory,
                Scope scope,
                Integer maxFiles,
                Integer maxFileLines,
                String fileCountGuidance,
                String lineCountGuidance,
                Map<String, Integer> legacyFileLimits,
                Set<String> classifiedSubPackages,
                Set<String> allowedRootFiles,
                Set<String> excludedSubDirectories) {
            this(
                    id,
                    label,
                    directory,
                    scope,
                    maxFiles,
                    maxFileLines,
                    fileCountGuidance,
                    lineCountGuidance,
                    legacyFileLimits,
                    classifiedSubPackages,
                    allowedRootFiles,
                    excludedSubDirectories,
                    Set.of(".java"));
        }

        /**
         * Convenience constructor for directory ratchets with legacy file limits and no sub-package
         * classification or root-file restrictions.
         *
         * @param id unique identifier for the ratchet entry
         * @param label human-readable prefix used in violation messages
         * @param directory repository-relative directory path
         * @param scope which {@code .java} files under {@code directory} are evaluated
         * @param maxFiles optional maximum direct file count (null when not enforced)
         * @param maxFileLines optional maximum line count per file (null when not enforced)
         * @param fileCountGuidance remediation guidance appended to file-count violations
         * @param lineCountGuidance remediation guidance appended to line-count violations
         * @param legacyFileLimits strictly non-increasing transitional line-count allowlist
         */
        public DirectoryRatchet(
                String id,
                String label,
                String directory,
                Scope scope,
                Integer maxFiles,
                Integer maxFileLines,
                String fileCountGuidance,
                String lineCountGuidance,
                Map<String, Integer> legacyFileLimits) {
            this(
                    id,
                    label,
                    directory,
                    scope,
                    maxFiles,
                    maxFileLines,
                    fileCountGuidance,
                    lineCountGuidance,
                    legacyFileLimits,
                    Set.of(),
                    Set.of(),
                    Set.of());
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
            this(
                    id,
                    label,
                    directory,
                    scope,
                    maxFiles,
                    maxFileLines,
                    fileCountGuidance,
                    lineCountGuidance,
                    Map.of(),
                    Set.of(),
                    Set.of(),
                    Set.of());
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
