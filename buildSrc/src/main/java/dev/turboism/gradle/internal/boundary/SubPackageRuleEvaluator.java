package dev.turboism.gradle.internal.boundary;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * Pure rule compiler and evaluator for {@code :runtime} top-level layering, bytecode boundaries,
 * intra-runtime sub-package rules, plugin sub-package boundaries, and stale-waiver verification.
 */
public final class SubPackageRuleEvaluator {

    private SubPackageRuleEvaluator() {}

    /**
     * Precomputed slash/dotted representation of a single sub-package dependency rule.
     *
     * @param sourcePrefix slash-delimited source prefix (may be empty for root-wide rules)
     * @param sourceDotted dot-delimited equivalent of {@code sourcePrefix}
     * @param forbiddenPrefixes slash-delimited forbidden target prefixes mapped to dotted prefixes
     * @param message architectural explanation printed in violation messages
     * @param excludedSourcePrefixes narrower source prefixes exempt from this rule
     * @param allowedTargetDotted dot-delimited target prefixes permitted under broader forbidden prefixes
     */
    public record CompiledRule(
            String sourcePrefix,
            String sourceDotted,
            Map<String, String> forbiddenPrefixes,
            String message,
            Set<String> excludedSourcePrefixes,
            List<String> allowedTargetDotted) {

        /**
         * Compiles a declarative {@link BoundaryConfigLoader.SubPackageRule} into fast prefix tables.
         *
         * @param rule declarative sub-package rule
         * @return compiled rule ready for repeated evaluation
         */
        public static CompiledRule from(BoundaryConfigLoader.SubPackageRule rule) {
            return of(
                    rule.sourcePrefix(),
                    rule.forbiddenPrefixes(),
                    rule.message(),
                    rule.excludedSourcePrefixes(),
                    rule.allowedTargetPrefixes());
        }

        /**
         * Compiles a rule directly from raw prefix sets.
         *
         * @param sourcePrefix slash-delimited source prefix
         * @param forbiddenPrefixes slash-delimited forbidden target prefixes
         * @param message architectural explanation printed in violation messages
         * @param excludedSourcePrefixes narrower source prefixes exempt from this rule
         * @param allowedTargetPrefixes narrower target prefixes allowed under a broader forbidden prefix
         * @return compiled rule
         */
        public static CompiledRule of(
                String sourcePrefix,
                Set<String> forbiddenPrefixes,
                String message,
                Set<String> excludedSourcePrefixes,
                Set<String> allowedTargetPrefixes) {
            Map<String, String> pairs = new LinkedHashMap<>();
            for (String prefix : forbiddenPrefixes) {
                pairs.put(prefix, prefix.replace('/', '.'));
            }
            List<String> allowedDotted = new ArrayList<>(allowedTargetPrefixes.size());
            for (String prefix : allowedTargetPrefixes) {
                allowedDotted.add(prefix.replace('/', '.'));
            }
            return new CompiledRule(
                    sourcePrefix,
                    sourcePrefix.replace('/', '.'),
                    Collections.unmodifiableMap(pairs),
                    message,
                    Set.copyOf(excludedSourcePrefixes),
                    List.copyOf(allowedDotted));
        }
    }

    /**
     * Mutable session state tracking seen source files and exercised sub-package waivers so stale
     * waivers can be rejected after a full scan.
     */
    public static final class WaiverTracker {
        private final Set<String> seenRuntimeFiles = new HashSet<>();
        private final Map<String, Set<String>> hitRuntimeSubPackageWaivers = new HashMap<>();
        private final Map<String, Set<String>> seenPluginFiles = new HashMap<>();
        private final Map<String, Map<String, Set<String>>> hitPluginSubPackageWaivers = new HashMap<>();

        /** Creates an empty waiver tracker for one boundary-check invocation. */
        public WaiverTracker() {}

        void recordRuntimeFile(String relative) {
            seenRuntimeFiles.add(relative);
        }

        void recordRuntimeWaiverHit(String relative, String forbiddenPrefix) {
            hitRuntimeSubPackageWaivers
                    .computeIfAbsent(relative, ignored -> new HashSet<>())
                    .add(forbiddenPrefix);
        }

        void recordPluginFile(String pluginPath, String relative) {
            seenPluginFiles
                    .computeIfAbsent(pluginPath, ignored -> new HashSet<>())
                    .add(relative);
        }

        void recordPluginWaiverHit(String pluginPath, String relative, String forbiddenPrefix) {
            hitPluginSubPackageWaivers
                    .computeIfAbsent(pluginPath, ignored -> new HashMap<>())
                    .computeIfAbsent(relative, ignored -> new HashSet<>())
                    .add(forbiddenPrefix);
        }
    }

    /**
     * Compiles the complete ordered list of {@code :runtime} sub-package rules from declarative
     * configuration (explicit rules, optimization root/sibling isolation, {@code adapter.cubism}
     * allowed-target matrix, leaf {@code runtime.*} rules, and {@code ingress} composition rules).
     *
     * @param config loaded {@code gradle/boundaries/runtime-rules.json}
     * @return immutable list of compiled rules
     */
    public static List<CompiledRule> buildRuntimeSubPackageRules(BoundaryConfigLoader.RuntimeRulesConfig config) {
        List<CompiledRule> rules = new ArrayList<>();
        for (BoundaryConfigLoader.SubPackageRule rule : config.subPackageRules()) {
            rules.add(CompiledRule.from(rule));
        }

        Set<String> optSubPackages = config.classifiedOptimizationSubPackages();
        Set<String> optSubPrefixes = new LinkedHashSet<>();
        for (String pkg : optSubPackages) {
            optSubPrefixes.add("adapter/cubism/optimization/" + pkg + "/");
        }
        rules.add(CompiledRule.of(
                "adapter/cubism/optimization/",
                optSubPrefixes,
                "shared optimization root package must stay strictly one-way and not import any optimization sub-package",
                optSubPrefixes,
                Set.of()));

        for (String pkg : new TreeSet<>(optSubPackages)) {
            Set<String> siblings = new LinkedHashSet<>();
            for (String other : optSubPackages) {
                if (!other.equals(pkg)) {
                    siblings.add("adapter/cubism/optimization/" + other + "/");
                }
            }
            rules.add(CompiledRule.of(
                    "adapter/cubism/optimization/" + pkg + "/",
                    siblings,
                    "optimization sub-package '" + pkg + "' must stay isolated from sibling optimization sub-packages",
                    Set.of(),
                    Set.of()));
        }

        Map<String, Set<String>> cubismAllowed = config.cubismSubPackageAllowedTargets();
        Set<String> allCubismSubPrefixes = new LinkedHashSet<>();
        for (String pkg : cubismAllowed.keySet()) {
            allCubismSubPrefixes.add("adapter/cubism/" + pkg + "/");
        }
        allCubismSubPrefixes.add("adapter/cubism/optimization/");

        for (String pkg : new TreeSet<>(cubismAllowed.keySet())) {
            String sourcePrefix = "adapter/cubism/" + pkg + "/";
            Set<String> descendants = new LinkedHashSet<>();
            for (String candidate : cubismAllowed.keySet()) {
                if (!candidate.equals(pkg) && candidate.startsWith(pkg + "/")) {
                    descendants.add("adapter/cubism/" + candidate + "/");
                }
            }
            Set<String> allowedPrefixes = new LinkedHashSet<>();
            for (String target : cubismAllowed.get(pkg)) {
                allowedPrefixes.add("adapter/cubism/" + target + "/");
            }
            allowedPrefixes.add(sourcePrefix);
            Set<String> forbidden = new LinkedHashSet<>(allCubismSubPrefixes);
            forbidden.remove(sourcePrefix);
            rules.add(CompiledRule.of(
                    sourcePrefix,
                    forbidden,
                    "adapter.cubism." + pkg + " must respect its declared sub-package dependency boundaries",
                    descendants,
                    allowedPrefixes));
        }

        Set<String> forbiddenForLeaf = new LinkedHashSet<>();
        for (String base : List.of("adapter", "ui", "hook", "mapping", "core", "bootstrap")) {
            forbiddenForLeaf.add(base + "/");
        }
        for (String pkg : config.compositionLayers()) {
            forbiddenForLeaf.add(pkg + "/");
        }
        for (String pkg : config.featureImpls()) {
            forbiddenForLeaf.add(pkg + "/");
        }
        for (String pkg : config.infraPackages()) {
            forbiddenForLeaf.add(pkg + "/");
        }
        for (String leaf : new TreeSet<>(config.leafSubPackages())) {
            rules.add(CompiledRule.of(
                    "runtime/" + leaf + "/",
                    forbiddenForLeaf,
                    "leaf runtime." + leaf
                            + " package must not reach into core, feature, surface, or ingress composition layers",
                    Set.of(),
                    Set.of()));
        }

        Set<String> compositionPrefixes = new LinkedHashSet<>();
        for (String pkg : config.compositionLayers()) {
            compositionPrefixes.add(pkg + "/");
        }
        rules.add(CompiledRule.of(
                "ingress/",
                Set.of("kernel/", "shell/", "distribution/", "pluginmanagement/", "bootstrap/"),
                "ingress composition seam must not reach into kernel, shell, distribution, pluginmanagement, or bootstrap",
                Set.of(),
                Set.of()));
        rules.add(CompiledRule.of(
                "",
                Set.of("ingress/"),
                "only composition layers (kernel, shell, distribution, pluginmanagement) may reference ingress",
                compositionPrefixes,
                Set.of()));

        return List.copyOf(rules);
    }

    /**
     * Evaluates top-level layering, bytecode boundaries, and sub-package boundaries for a single
     * {@code :runtime} Java source file.
     *
     * @param relative slash-delimited path relative to {@code dev/turboism/}
     * @param source pre-read source file
     * @param config loaded runtime boundary rules
     * @param compiledSubPackageRules precompiled runtime sub-package rules
     * @param tracker waiver tracker recording seen files and waiver hits
     * @return violation messages in deterministic order
     */
    public static List<String> checkRuntimePackageBoundaries(
            String relative,
            JavaSourceScan.SourceFile source,
            BoundaryConfigLoader.RuntimeRulesConfig config,
            List<CompiledRule> compiledSubPackageRules,
            WaiverTracker tracker) {
        int slash = relative.indexOf('/');
        if (slash <= 0) {
            return List.of();
        }
        String topPackage = relative.substring(0, slash);
        List<JavaSourceScan.QualifiedReference> references = JavaSourceScan.runtimePackageReferences(source);
        List<DottedReference> devTurboismRefs = new ArrayList<>();
        for (JavaSourceScan.QualifiedReference ref : references) {
            String target = ref.target();
            if (target.startsWith("dev.turboism.")) {
                devTurboismRefs.add(new DottedReference(ref.lineNumber(), target.substring("dev.turboism.".length())));
            }
        }

        List<String> violations = new ArrayList<>();
        Set<String> topWaivers = config.packageWaivers().getOrDefault(relative, Set.of());
        for (BoundaryConfigLoader.PackageRule rule : config.packageRules()) {
            if (!rule.sourceTopPackages().contains(topPackage)) {
                continue;
            }
            for (DottedReference ref : devTurboismRefs) {
                int dot = ref.dotted().indexOf('.');
                String target = dot >= 0 ? ref.dotted().substring(0, dot) : ref.dotted();
                if (!rule.forbiddenTopPackages().contains(target) || topWaivers.contains(target)) {
                    continue;
                }
                violations.add("Runtime layering violation in runtime/.../"
                        + relative
                        + ":"
                        + ref.lineNumber()
                        + ": dev.turboism."
                        + topPackage
                        + " must not reference dev.turboism."
                        + target
                        + " ("
                        + rule.message()
                        + "); add a runtimePackageWaivers entry only for a documented debt");
            }
        }

        if (!config.admittedBytecodePackages().contains(topPackage)) {
            for (JavaSourceScan.QualifiedReference ref : references) {
                if (JavaSourceScan.isBytecodeReference(ref.target())) {
                    violations.add("Runtime bytecode boundary violation in runtime/.../"
                            + relative
                            + ":"
                            + ref.lineNumber()
                            + ": dev.turboism."
                            + topPackage
                            + " must not reference "
                            + ref.target()
                            + " (keep bytecode verification in mapping and host weaving in adapter)");
                }
            }
        }
        violations.addAll(JavaSourceScan.runtimeClassWriterBoundaries(source));

        tracker.recordRuntimeFile(relative);
        List<CompiledRule> applicable = applicableRules(relative, compiledSubPackageRules);
        if (!applicable.isEmpty() && !devTurboismRefs.isEmpty()) {
            Set<String> waivedPrefixes = config.subPackageWaivers().getOrDefault(relative, Set.of());
            for (CompiledRule rule : applicable) {
                for (DottedReference ref : devTurboismRefs) {
                    Map.Entry<String, String> forbidden = firstMatchingForbidden(rule, ref.dotted());
                    if (forbidden == null) {
                        continue;
                    }
                    String forbiddenSlash = forbidden.getKey();
                    String forbiddenDotted = forbidden.getValue();
                    if (isAllowedTarget(rule, forbiddenSlash, ref.dotted())) {
                        continue;
                    }
                    if (waivedPrefixes.contains(forbiddenSlash)) {
                        tracker.recordRuntimeWaiverHit(relative, forbiddenSlash);
                        continue;
                    }
                    violations.add("Runtime sub-package violation in runtime/.../"
                            + relative
                            + ":"
                            + ref.lineNumber()
                            + ": "
                            + rule.sourcePrefix()
                            + " must not reference "
                            + forbiddenDotted
                            + " ("
                            + rule.message()
                            + "); add a runtimeSubPackageWaivers entry only for a documented debt");
                }
            }
        }
        return violations;
    }

    /**
     * Rejects stale {@code runtimeSubPackageWaivers} entries whose file no longer exists or whose
     * waived prefix is no longer referenced.
     *
     * @param configuredWaivers configured waivers from {@code runtime-rules.json}
     * @param tracker tracker populated during the runtime scan
     * @param enforceMissingFiles whether to reject entries for files not seen on disk
     * @return violation messages
     */
    public static List<String> checkRuntimeSubPackageWaivers(
            Map<String, Set<String>> configuredWaivers, WaiverTracker tracker, boolean enforceMissingFiles) {
        List<String> violations = new ArrayList<>();
        for (Map.Entry<String, Set<String>> entry : configuredWaivers.entrySet()) {
            String relative = entry.getKey();
            if (!tracker.seenRuntimeFiles.contains(relative)) {
                if (enforceMissingFiles) {
                    violations.add("Stale runtimeSubPackageWaivers entry for runtime/.../"
                            + relative
                            + ": file no longer exists; remove the waiver entry");
                }
                continue;
            }
            Set<String> hits = tracker.hitRuntimeSubPackageWaivers.getOrDefault(relative, Set.of());
            for (String prefix : new TreeSet<>(entry.getValue())) {
                if (!hits.contains(prefix)) {
                    violations.add("Stale runtimeSubPackageWaivers entry for runtime/.../"
                            + relative
                            + " -> "
                            + prefix
                            + ": import no longer violates any sub-package rule; remove the waiver entry");
                }
            }
        }
        return violations;
    }

    /**
     * Evaluates intra-plugin package acyclicity, sub-package classification, root/nested backflow
     * guards, and sub-package direction rules for one deployable plugin or shared plugin library.
     *
     * @param rootDir repository root directory
     * @param pluginPath Gradle project path of the plugin
     * @param srcDirs main Java source directories of the plugin
     * @param spec optional plugin sub-package specification from {@code plugin-rules.json}
     * @param pluginWaivers optional waivers for this plugin
     * @param tracker waiver tracker recording seen files and waiver hits
     * @return violation messages
     */
    public static List<String> checkPluginSubPackageBoundaries(
            Path rootDir,
            String pluginPath,
            List<Path> srcDirs,
            BoundaryConfigLoader.PluginSubPackageSpec spec,
            Map<String, Set<String>> pluginWaivers,
            WaiverTracker tracker) {
        List<JavaSourceScan.SourceFile> pluginSources = new ArrayList<>();
        for (Path srcDir : srcDirs) {
            pluginSources.addAll(RuntimeBoundaryScanner.readJavaSources(rootDir, srcDir));
        }

        List<String> violations =
                new ArrayList<>(PackageAcyclicityChecker.checkPluginSources(pluginPath, pluginSources));
        Set<String> declaredPackages = extractDeclaredPackages(pluginSources);
        if (spec == null) {
            if (declaredPackages.size() > 1) {
                violations.add("Missing subPackageSpecs entry for multi-package plugin "
                        + pluginPath
                        + " ("
                        + declaredPackages.size()
                        + " packages: "
                        + String.join(", ", new TreeSet<>(declaredPackages))
                        + "): declare it in gradle/boundaries/plugin-rules.json");
            }
            return violations;
        }

        Map<String, Set<String>> waivers = pluginWaivers == null ? Map.of() : pluginWaivers;
        List<CompiledRule> compiledRules = new ArrayList<>(spec.rules().size());
        for (BoundaryConfigLoader.SubPackageRule rule : spec.rules()) {
            compiledRules.add(CompiledRule.from(rule));
        }
        if (compiledRules.isEmpty() && waivers.isEmpty()) {
            violations.add("Plugin "
                    + pluginPath
                    + " subPackageSpecs entry in gradle/boundaries/plugin-rules.json has empty rules and no"
                    + " subPackageWaivers entry; declare explicit sub-package boundary rules");
        }

        String rootPackageSlash = spec.rootPackage().replace('.', '/');
        String rootPackageDotPrefix = spec.rootPackage() + ".";
        for (Path srcDir : srcDirs) {
            Path pkgRoot = srcDir.resolve(rootPackageSlash);
            if (!Files.isDirectory(pkgRoot)) {
                continue;
            }
            for (String subPkg : listImmediateSubdirs(pkgRoot)) {
                if (!spec.classifiedSubPackages().contains(subPkg)) {
                    violations.add("Unclassified "
                            + pluginPath
                            + " sub-package "
                            + spec.rootPackage()
                            + "."
                            + subPkg
                            + ": classify it in gradle/boundaries/plugin-rules.json");
                }
            }
            for (Map.Entry<String, BoundaryConfigLoader.NestedPackageSpec> nestedEntry :
                    spec.nestedPackages().entrySet()) {
                String nestedRel = nestedEntry.getKey();
                BoundaryConfigLoader.NestedPackageSpec nestedSpec = nestedEntry.getValue();
                Path nestedDir = pkgRoot.resolve(nestedRel);
                if (!Files.isDirectory(nestedDir)) {
                    continue;
                }
                String nestedDotted = spec.rootPackage() + "." + nestedRel.replace('/', '.');
                for (String subPkg : listImmediateSubdirs(nestedDir)) {
                    if (!nestedSpec.classifiedSubPackages().contains(subPkg)) {
                        violations.add("Unclassified "
                                + pluginPath
                                + " nested sub-package "
                                + nestedDotted
                                + "."
                                + subPkg
                                + ": classify it in gradle/boundaries/plugin-rules.json");
                    }
                }
                for (String fileName : listImmediateJavaFileNames(nestedDir)) {
                    if (!"package-info.java".equals(fileName)
                            && !nestedSpec.allowedRootFiles().contains(fileName)) {
                        violations.add("Plugin nested-package backflow violation in "
                                + pluginPath
                                + " ("
                                + nestedDotted
                                + "/"
                                + fileName
                                + "): non-entrypoint production classes must live in a classified sub-package ("
                                + String.join(", ", new TreeSet<>(nestedSpec.classifiedSubPackages()))
                                + ")");
                    }
                }
            }
            for (Path file : listJavaFilesSorted(pkgRoot)) {
                String relative = toUnixPath(pkgRoot.relativize(file));
                tracker.recordPluginFile(pluginPath, relative);
                if (relative.indexOf('/') < 0) {
                    if (!"package-info.java".equals(relative)
                            && !spec.allowedRootFiles().contains(relative)) {
                        violations.add("Plugin root-package backflow violation in "
                                + pluginPath
                                + " ("
                                + spec.rootPackage()
                                + "/"
                                + relative
                                + "): non-entrypoint production classes must live in a classified sub-package ("
                                + String.join(", ", new TreeSet<>(spec.classifiedSubPackages()))
                                + ")");
                    }
                    continue;
                }
                List<CompiledRule> applicable = applicableRules(relative, compiledRules);
                if (applicable.isEmpty()) {
                    continue;
                }
                JavaSourceScan.SourceFile source = readSourceFile(rootDir, file);
                List<DottedReference> pluginRefs = new ArrayList<>();
                for (JavaSourceScan.QualifiedReference ref : JavaSourceScan.runtimePackageReferences(source)) {
                    if (ref.target().startsWith(rootPackageDotPrefix)) {
                        pluginRefs.add(new DottedReference(
                                ref.lineNumber(), ref.target().substring(rootPackageDotPrefix.length())));
                    }
                }
                if (pluginRefs.isEmpty()) {
                    continue;
                }
                Set<String> waivedPrefixes = waivers.getOrDefault(relative, Set.of());
                for (CompiledRule rule : applicable) {
                    for (DottedReference ref : pluginRefs) {
                        Map.Entry<String, String> forbidden = firstMatchingForbidden(rule, ref.dotted());
                        if (forbidden == null) {
                            continue;
                        }
                        String forbiddenSlash = forbidden.getKey();
                        String forbiddenDotted = forbidden.getValue();
                        if (isAllowedTarget(rule, forbiddenSlash, ref.dotted())) {
                            continue;
                        }
                        if (waivedPrefixes.contains(forbiddenSlash)) {
                            tracker.recordPluginWaiverHit(pluginPath, relative, forbiddenSlash);
                            continue;
                        }
                        violations.add("Plugin sub-package violation in "
                                + pluginPath
                                + " ("
                                + spec.rootPackage()
                                + "/"
                                + relative
                                + ":"
                                + ref.lineNumber()
                                + "): "
                                + rule.sourcePrefix()
                                + " must not reference "
                                + spec.rootPackage()
                                + "."
                                + forbiddenDotted
                                + " ("
                                + rule.message()
                                + "); add a pluginSubPackageWaivers entry only for a documented debt");
                    }
                }
            }
        }
        return violations;
    }

    /**
     * Rejects stale {@code pluginSubPackageWaivers} entries whose file no longer exists or whose
     * waived prefix is no longer referenced.
     *
     * @param configuredWaivers configured waivers from {@code plugin-rules.json}
     * @param tracker tracker populated during the plugin scan
     * @param enforceMissingFiles whether to reject entries for files not seen on disk
     * @return violation messages
     */
    public static List<String> checkPluginSubPackageWaivers(
            Map<String, Map<String, Set<String>>> configuredWaivers,
            WaiverTracker tracker,
            boolean enforceMissingFiles) {
        List<String> violations = new ArrayList<>();
        for (Map.Entry<String, Map<String, Set<String>>> pluginEntry : configuredWaivers.entrySet()) {
            String pluginPath = pluginEntry.getKey();
            Set<String> seenFiles = tracker.seenPluginFiles.getOrDefault(pluginPath, Set.of());
            Map<String, Set<String>> hitMap = tracker.hitPluginSubPackageWaivers.getOrDefault(pluginPath, Map.of());
            for (Map.Entry<String, Set<String>> fileEntry :
                    pluginEntry.getValue().entrySet()) {
                String relative = fileEntry.getKey();
                if (!seenFiles.contains(relative)) {
                    if (enforceMissingFiles) {
                        violations.add("Stale pluginSubPackageWaivers entry for "
                                + pluginPath
                                + " ("
                                + relative
                                + "): file no longer exists; remove the waiver entry");
                    }
                    continue;
                }
                Set<String> hits = hitMap.getOrDefault(relative, Set.of());
                for (String prefix : new TreeSet<>(fileEntry.getValue())) {
                    if (!hits.contains(prefix)) {
                        violations.add("Stale pluginSubPackageWaivers entry for "
                                + pluginPath
                                + " ("
                                + relative
                                + " -> "
                                + prefix
                                + "): import no longer violates any sub-package rule; remove the waiver entry");
                    }
                }
            }
        }
        return violations;
    }

    private static List<CompiledRule> applicableRules(String relative, List<CompiledRule> rules) {
        List<CompiledRule> applicable = new ArrayList<>();
        for (CompiledRule rule : rules) {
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

    private static Map.Entry<String, String> firstMatchingForbidden(CompiledRule rule, String referenced) {
        for (Map.Entry<String, String> entry : rule.forbiddenPrefixes().entrySet()) {
            if (referenced.startsWith(entry.getValue())) {
                return entry;
            }
        }
        return null;
    }

    private static boolean isAllowedTarget(CompiledRule rule, String forbiddenSlash, String referenced) {
        for (String allowed : rule.allowedTargetDotted()) {
            if (referenced.startsWith(allowed)) {
                return true;
            }
        }
        return rule.sourcePrefix().startsWith(forbiddenSlash) && referenced.startsWith(rule.sourceDotted());
    }

    private static Set<String> extractDeclaredPackages(List<JavaSourceScan.SourceFile> sources) {
        Set<String> packages = new LinkedHashSet<>();
        for (JavaSourceScan.SourceFile source : sources) {
            for (String rawLine : source.lines()) {
                String trimmed = rawLine.trim();
                if (trimmed.startsWith("package ") && trimmed.endsWith(";")) {
                    String pkg = trimmed.substring("package ".length(), trimmed.length() - 1)
                            .trim();
                    if (!pkg.isEmpty()) {
                        packages.add(pkg);
                    }
                    break;
                }
            }
        }
        return packages;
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

    private static List<String> listImmediateJavaFileNames(Path dir) {
        try (Stream<Path> stream = Files.list(dir)) {
            return stream.filter(Files::isRegularFile)
                    .map(path -> path.getFileName().toString())
                    .filter(name -> name.endsWith(".java"))
                    .sorted()
                    .toList();
        } catch (IOException exception) {
            throw new UncheckedIOException("Failed to list Java files in " + dir, exception);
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
        try {
            return new JavaSourceScan.SourceFile(
                    toUnixPath(rootDir.relativize(file)), Files.readAllLines(file, StandardCharsets.UTF_8));
        } catch (IOException exception) {
            throw new UncheckedIOException("Failed to read source file " + file, exception);
        }
    }

    private static String toUnixPath(Path path) {
        return path.toString().replace('\\', '/');
    }

    private record DottedReference(int lineNumber, String dotted) {}
}
