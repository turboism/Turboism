package dev.turboism.gradle.internal.boundary;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * Pure filesystem-backed boundary scanners extracted from {@code gradle/module-boundaries.gradle.kts}.
 *
 * <p>Covers package classification guards, {@code :bootstrap} sub-package layering, opaque user-file
 * surface isolation, kernel source/bytecode walks, and core-module package acyclicity / coupling
 * ratchet evaluation.
 */
public final class RuntimeBoundaryScanner {

    private RuntimeBoundaryScanner() {}

    /**
     * Reads all {@code .java} files under {@code dir} in deterministic sorted path order.
     *
     * @param rootDir repository root directory for relative display paths
     * @param dir directory to walk recursively
     * @return list of source files, or empty when {@code dir} does not exist
     */
    public static List<JavaSourceScan.SourceFile> readJavaSources(Path rootDir, Path dir) {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> stream = Files.walk(dir)) {
            return stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".java"))
                    .sorted(Comparator.comparing(Path::toString))
                    .map(file -> readSourceFile(rootDir, file))
                    .toList();
        } catch (IOException exception) {
            throw new UncheckedIOException("Failed to walk Java sources under " + dir, exception);
        }
    }

    /**
     * Verifies that every immediate top-level package under {@code runtime/src/main/java/dev/turboism}
     * is classified in {@code gradle/boundaries/runtime-rules.json}.
     *
     * @param rootDir repository root directory
     * @param classifiedTopPackages union of all classified runtime top-level packages
     * @return violation messages
     */
    public static List<String> checkRuntimeTopPackageClassification(Path rootDir, Set<String> classifiedTopPackages) {
        Path devRoot = rootDir.resolve("runtime/src/main/java/dev/turboism");
        if (!Files.isDirectory(devRoot)) {
            return List.of();
        }
        List<String> violations = new ArrayList<>();
        for (String pkg : listImmediateSubdirs(devRoot)) {
            if (!classifiedTopPackages.contains(pkg)) {
                violations.add("Unclassified :runtime top-level package dev.turboism."
                        + pkg
                        + ": classify it in gradle/boundaries/runtime-rules.json");
            }
        }
        return violations;
    }

    /**
     * Verifies that every immediate sub-package under {@code dev.turboism.runtime} is classified.
     *
     * @param rootDir repository root directory
     * @param classifiedRuntimeSubPackages classified sub-packages under {@code dev.turboism.runtime}
     * @return violation messages
     */
    public static List<String> checkRuntimeRuntimeSubPackageClassification(
            Path rootDir, Set<String> classifiedRuntimeSubPackages) {
        Path runtimeRoot = rootDir.resolve("runtime/src/main/java/dev/turboism/runtime");
        if (!Files.isDirectory(runtimeRoot)) {
            return List.of();
        }
        List<String> violations = new ArrayList<>();
        for (String pkg : listImmediateSubdirs(runtimeRoot)) {
            if (!classifiedRuntimeSubPackages.contains(pkg)) {
                violations.add("Unclassified :runtime sub-package dev.turboism.runtime."
                        + pkg
                        + ": classify it in gradle/boundaries/runtime-rules.json");
            }
        }
        return violations;
    }

    /**
     * Verifies that every immediate sub-package under {@code adapter/cubism/optimization} (main and
     * tooling source sets) is classified.
     *
     * @param rootDir repository root directory
     * @param classifiedOptimizationSubPackages classified optimization sub-packages
     * @return violation messages
     */
    public static List<String> checkRuntimeOptimizationSubPackageClassification(
            Path rootDir, Set<String> classifiedOptimizationSubPackages) {
        List<Path> optRoots = List.of(
                rootDir.resolve("runtime/src/main/java/dev/turboism/adapter/cubism/optimization"),
                rootDir.resolve("runtime/src/tooling/java/dev/turboism/adapter/cubism/optimization"));
        Set<String> subPackages = new TreeSet<>();
        for (Path dir : optRoots) {
            if (Files.isDirectory(dir)) {
                subPackages.addAll(listImmediateSubdirs(dir));
            }
        }
        List<String> violations = new ArrayList<>();
        for (String pkg : subPackages) {
            if (!classifiedOptimizationSubPackages.contains(pkg)) {
                violations.add(
                        "Unclassified :runtime optimization sub-package dev.turboism.adapter.cubism.optimization."
                                + pkg
                                + ": classify it in gradle/boundaries/runtime-rules.json");
            }
        }
        return violations;
    }

    /**
     * Verifies that every non-optimization sub-package under {@code adapter/cubism} (main and
     * tooling source sets) is classified in {@code cubismSubPackageAllowedTargets}.
     *
     * @param rootDir repository root directory
     * @param classifiedCubismSubPackages keys of {@code cubismSubPackageAllowedTargets}
     * @return violation messages
     */
    public static List<String> checkRuntimeCubismSubPackageClassification(
            Path rootDir, Set<String> classifiedCubismSubPackages) {
        List<Path> cubismRoots = List.of(
                rootDir.resolve("runtime/src/main/java/dev/turboism/adapter/cubism"),
                rootDir.resolve("runtime/src/tooling/java/dev/turboism/adapter/cubism"));
        Set<String> subPackages = new TreeSet<>();
        for (Path baseDir : cubismRoots) {
            if (!Files.isDirectory(baseDir)) {
                continue;
            }
            try (Stream<Path> stream = Files.walk(baseDir)) {
                List<Path> dirs = stream.filter(Files::isDirectory)
                        .filter(dir -> !dir.equals(baseDir))
                        .toList();
                for (Path dir : dirs) {
                    String rel = toUnixPath(baseDir.relativize(dir));
                    if ("optimization".equals(rel) || rel.startsWith("optimization/")) {
                        continue;
                    }
                    if (hasJavaFilesOrNoSubdirs(dir)) {
                        subPackages.add(rel);
                    }
                }
            } catch (IOException exception) {
                throw new UncheckedIOException("Failed to walk adapter.cubism under " + baseDir, exception);
            }
        }
        List<String> violations = new ArrayList<>();
        for (String pkg : subPackages) {
            if (!classifiedCubismSubPackages.contains(pkg)) {
                violations.add("Unclassified :runtime adapter.cubism sub-package dev.turboism.adapter.cubism."
                        + pkg.replace('/', '.')
                        + ": classify it in gradle/boundaries/runtime-rules.json");
            }
        }
        return violations;
    }

    /**
     * Verifies {@code :bootstrap} sub-package classification (including nested domain sub-packages)
     * and declarative directional layering rules loaded from {@code gradle/boundaries/runtime-rules.json}.
     *
     * @param rootDir repository root directory
     * @param bootstrapClassifiedSubPackages exhaustive classified {@code :bootstrap} sub-packages (slash-delimited)
     * @param bootstrapSubPackageRules declarative {@code :bootstrap} sub-package direction rules
     * @return violation messages
     */
    public static List<String> checkBootstrapSubPackageBoundaries(
            Path rootDir,
            Set<String> bootstrapClassifiedSubPackages,
            List<BoundaryConfigLoader.SubPackageRule> bootstrapSubPackageRules) {
        Path bootstrapRoot = rootDir.resolve("bootstrap/src/main/java/dev/turboism/bootstrap");
        if (!Files.isDirectory(bootstrapRoot)) {
            return List.of();
        }
        List<String> violations = new ArrayList<>();
        Set<String> discoveredSubPackages = new TreeSet<>();
        try (Stream<Path> stream = Files.walk(bootstrapRoot)) {
            List<Path> dirs = stream.filter(Files::isDirectory)
                    .filter(dir -> !dir.equals(bootstrapRoot))
                    .toList();
            for (Path dir : dirs) {
                if (hasJavaFilesOrNoSubdirs(dir)) {
                    discoveredSubPackages.add(toUnixPath(bootstrapRoot.relativize(dir)));
                }
            }
        } catch (IOException exception) {
            throw new UncheckedIOException("Failed to walk :bootstrap sub-packages under " + bootstrapRoot, exception);
        }
        for (String pkg : discoveredSubPackages) {
            if (!bootstrapClassifiedSubPackages.contains(pkg)) {
                violations.add("Unclassified :bootstrap sub-package dev.turboism.bootstrap."
                        + pkg.replace('/', '.')
                        + ": classify it in gradle/boundaries/runtime-rules.json");
            }
        }
        List<SubPackageRuleEvaluator.CompiledRule> compiledRules = new ArrayList<>(bootstrapSubPackageRules.size());
        for (BoundaryConfigLoader.SubPackageRule rule : bootstrapSubPackageRules) {
            compiledRules.add(SubPackageRuleEvaluator.CompiledRule.from(rule));
        }
        List<Path> javaFiles = listJavaFilesSorted(bootstrapRoot);
        for (Path file : javaFiles) {
            String rel = toUnixPath(bootstrapRoot.relativize(file));
            List<SubPackageRuleEvaluator.CompiledRule> applicable = applicableBootstrapRules(rel, compiledRules);
            if (applicable.isEmpty()) {
                continue;
            }
            List<String> lines = readAllLines(file);
            List<JavaSourceScan.QualifiedReference> references = JavaSourceScan.bootstrapPackageReferences(
                    new JavaSourceScan.SourceFile("bootstrap/src/main/java/dev/turboism/bootstrap/" + rel, lines));
            for (JavaSourceScan.QualifiedReference reference : references) {
                String referenced = reference.target().substring("dev.turboism.bootstrap.".length());
                for (SubPackageRuleEvaluator.CompiledRule rule : applicable) {
                    if (matchesBootstrapForbidden(rule, referenced) && !isAllowedBootstrapTarget(rule, referenced)) {
                        violations.add("bootstrap/src/main/java/dev/turboism/bootstrap/"
                                + rel
                                + ":"
                                + reference.lineNumber()
                                + ": "
                                + rule.message()
                                + " dev.turboism.bootstrap."
                                + referenced);
                        break;
                    }
                }
            }
        }
        return violations;
    }

    /**
     * Ensures opaque user-file runtime code does not call the predecessor string file chooser.
     *
     * @param rootDir repository root directory
     * @return violation messages
     */
    public static List<String> checkOpaqueUserFileRuntime(Path rootDir) {
        Path runtimeDir = rootDir.resolve("runtime/src/main/java/dev/turboism/userfile");
        if (!Files.isDirectory(runtimeDir)) {
            return List.of();
        }
        List<String> violations = new ArrayList<>();
        for (Path file : listJavaFilesSorted(runtimeDir)) {
            String source = readText(file);
            if (source.contains("dev.turboism.sdk.ui.FileChooserRequest")
                    || source.contains("dev.turboism.sdk.ui.UiHostCapabilityService")
                    || source.contains("requestFile(")) {
                violations.add("Opaque user-file runtime must not call the predecessor string chooser: "
                        + rootDir.relativize(file));
            }
        }
        return violations;
    }

    /**
     * Ensures opaque user-file SDK types do not expose {@code Path}, {@code File}, or {@code URI}.
     *
     * @param rootDir repository root directory
     * @return violation messages
     */
    public static List<String> checkOpaqueUserFileSdk(Path rootDir) {
        Path sdkUi = rootDir.resolve("sdk/src/main/java/dev/turboism/sdk/ui");
        if (!Files.isDirectory(sdkUi)) {
            return List.of();
        }
        List<String> violations = new ArrayList<>();
        for (Path file : listJavaFilesSorted(sdkUi)) {
            if (!file.getFileName().toString().startsWith("UserFile")) {
                continue;
            }
            String source = readText(file);
            if (source.contains("java.nio.file.Path")
                    || source.contains("java.io.File")
                    || source.contains("java.net.URI")) {
                violations.add("Opaque user-file SDK must not expose path/file/URI types: " + rootDir.relativize(file));
            }
        }
        return violations;
    }

    /**
     * Scans all Java production sources of a pure-kernel module against its source import allowlist.
     *
     * @param rootDir repository root directory
     * @param rule kernel isolation rule
     * @return violation messages
     */
    public static List<String> checkKernelModuleSources(Path rootDir, KernelBytecodeScanner.Rule rule) {
        Path sourceRoot = rootDir.resolve(rule.sourceDir());
        if (!Files.isDirectory(sourceRoot)) {
            return List.of(rule.ownerLabel() + " production sources are missing at " + rootDir.relativize(sourceRoot));
        }
        List<String> violations = new ArrayList<>();
        for (Path file : listJavaFilesSorted(sourceRoot)) {
            String display = rootDir.relativize(file).toString();
            violations.addAll(KernelBytecodeScanner.scanSourceImports(display, readAllLines(file), rule));
        }
        return violations;
    }

    /**
     * Scans all compiled {@code .class} files of a pure-kernel module against its bytecode denylist.
     *
     * @param rootDir repository root directory
     * @param classesDir compiled main classes directory of the kernel module
     * @param rule kernel isolation rule
     * @return violation messages
     */
    public static List<String> checkKernelModuleBytecode(
            Path rootDir, Path classesDir, KernelBytecodeScanner.Rule rule) {
        if (!Files.isDirectory(classesDir)) {
            return List.of(rule.ownerLabel() + " has no compiled classes at " + rootDir.relativize(classesDir));
        }
        List<String> violations = new ArrayList<>();
        try (Stream<Path> stream = Files.walk(classesDir)) {
            List<Path> classFiles = stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".class"))
                    .sorted(Comparator.comparing(Path::toString))
                    .toList();
            for (Path file : classFiles) {
                String display = rootDir.relativize(file).toString();
                violations.addAll(KernelBytecodeScanner.scanClassBytes(display, Files.readAllBytes(file), rule));
            }
        } catch (IOException exception) {
            throw new UncheckedIOException("Failed to scan kernel classes under " + classesDir, exception);
        }
        return violations;
    }

    /**
     * Evaluates package acyclicity and per-package edge-count ratchets across all governed core
     * modules.
     *
     * @param rootDir repository root directory
     * @param coreModuleMainJavaDirs map of Gradle project path to its {@code src/main/java} directory
     * @param ratchetsConfig loaded ratchet configuration
     * @param enforceExactEntries whether to reject stale module keys and loosely configured ratchets
     * @return violation messages
     */
    public static List<String> checkCoreModulePackageGraph(
            Path rootDir,
            Map<String, Path> coreModuleMainJavaDirs,
            BoundaryConfigLoader.RatchetsConfig ratchetsConfig,
            boolean enforceExactEntries) {
        List<String> violations = new ArrayList<>();
        Set<String> coreModulePaths = coreModuleMainJavaDirs.keySet();
        Map<String, List<List<String>>> baselines = ratchetsConfig.packageCycleBaselines();
        Map<String, Map<String, PackageCouplingRatchetChecker.PackageEdgeLimit>> edgeRatchets =
                ratchetsConfig.packageEdgeRatchets();
        if (enforceExactEntries) {
            for (String staleModule : new TreeSet<>(baselines.keySet())) {
                if (!coreModulePaths.contains(staleModule)) {
                    violations.add("Stale packageCycleBaselines entry in gradle/boundaries/ratchets.json: "
                            + staleModule
                            + " is not a governed core module");
                }
            }
            for (String staleModule : new TreeSet<>(edgeRatchets.keySet())) {
                if (!coreModulePaths.contains(staleModule)) {
                    violations.add("Stale packageEdgeRatchets entry in gradle/boundaries/ratchets.json: "
                            + staleModule
                            + " is not a governed core module");
                }
            }
        }
        for (String modulePath : new TreeSet<>(coreModulePaths)) {
            List<JavaSourceScan.SourceFile> moduleSources =
                    readJavaSources(rootDir, coreModuleMainJavaDirs.get(modulePath));
            List<List<String>> baseline = baselines.getOrDefault(modulePath, List.of());
            violations.addAll(PackageAcyclicityChecker.checkModuleSources(
                    modulePath, moduleSources, baseline, enforceExactEntries));
            Map<String, PackageCouplingRatchetChecker.PackageEdgeLimit> moduleEdgeLimits =
                    edgeRatchets.getOrDefault(modulePath, Map.of());
            if (!moduleEdgeLimits.isEmpty()) {
                violations.addAll(PackageCouplingRatchetChecker.checkModuleSources(
                        modulePath, moduleSources, moduleEdgeLimits, enforceExactEntries));
            }
        }
        return violations;
    }

    private static List<SubPackageRuleEvaluator.CompiledRule> applicableBootstrapRules(
            String relative, List<SubPackageRuleEvaluator.CompiledRule> rules) {
        List<SubPackageRuleEvaluator.CompiledRule> applicable = new ArrayList<>();
        for (SubPackageRuleEvaluator.CompiledRule rule : rules) {
            if (!relative.startsWith(rule.sourcePrefix())) {
                continue;
            }
            boolean excluded = false;
            for (String excludedPrefix : rule.excludedSourcePrefixes()) {
                if (relative.startsWith(excludedPrefix)) {
                    excluded = true;
                    break;
                }
            }
            if (!excluded) {
                applicable.add(rule);
            }
        }
        return applicable;
    }

    private static boolean matchesBootstrapForbidden(SubPackageRuleEvaluator.CompiledRule rule, String referenced) {
        for (Map.Entry<String, String> entry : rule.forbiddenPrefixes().entrySet()) {
            String slash = entry.getKey();
            if ("*".equals(slash) || referenced.startsWith(entry.getValue())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isAllowedBootstrapTarget(SubPackageRuleEvaluator.CompiledRule rule, String referenced) {
        for (String allowed : rule.allowedTargetDotted()) {
            if (referenced.startsWith(allowed)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasJavaFilesOrNoSubdirs(Path dir) throws IOException {
        boolean hasJava = false;
        boolean hasSubdirs = false;
        try (Stream<Path> children = Files.list(dir)) {
            for (Path child : children.toList()) {
                if (Files.isRegularFile(child) && child.getFileName().toString().endsWith(".java")) {
                    hasJava = true;
                } else if (Files.isDirectory(child)) {
                    hasSubdirs = true;
                }
            }
        }
        return hasJava || !hasSubdirs;
    }

    private static List<String> listImmediateSubdirs(Path dir) {
        try (Stream<Path> stream = Files.list(dir)) {
            return stream.filter(Files::isDirectory)
                    .map(path -> path.getFileName().toString())
                    .sorted()
                    .toList();
        } catch (IOException exception) {
            throw new UncheckedIOException("Failed to list subdirectories of " + dir, exception);
        }
    }

    private static List<Path> listJavaFilesSorted(Path root) {
        try (Stream<Path> stream = Files.walk(root)) {
            return stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".java"))
                    .sorted(Comparator.comparing(Path::toString))
                    .toList();
        } catch (IOException exception) {
            throw new UncheckedIOException("Failed to walk Java files under " + root, exception);
        }
    }

    private static JavaSourceScan.SourceFile readSourceFile(Path rootDir, Path file) {
        return new JavaSourceScan.SourceFile(toUnixPath(rootDir.relativize(file)), readAllLines(file));
    }

    private static List<String> readAllLines(Path file) {
        try {
            return Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException("Failed to read " + file, exception);
        }
    }

    private static String readText(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException("Failed to read " + file, exception);
        }
    }

    private static String toUnixPath(Path path) {
        return path.toString().replace('\\', '/');
    }
}
