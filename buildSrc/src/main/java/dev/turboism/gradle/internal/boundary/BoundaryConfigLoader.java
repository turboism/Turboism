package dev.turboism.gradle.internal.boundary;

import static dev.turboism.gradle.internal.boundary.BoundaryJsonSchema.optionalPositiveInt;
import static dev.turboism.gradle.internal.boundary.BoundaryJsonSchema.parseFileExtensions;
import static dev.turboism.gradle.internal.boundary.BoundaryJsonSchema.parseLegacyFileLimits;
import static dev.turboism.gradle.internal.boundary.BoundaryJsonSchema.parseLineRatchetMap;
import static dev.turboism.gradle.internal.boundary.BoundaryJsonSchema.parseNestedPackages;
import static dev.turboism.gradle.internal.boundary.BoundaryJsonSchema.parsePackageCycleBaselines;
import static dev.turboism.gradle.internal.boundary.BoundaryJsonSchema.parsePackageEdgeRatchets;
import static dev.turboism.gradle.internal.boundary.BoundaryJsonSchema.parsePluginLineRatchetMap;
import static dev.turboism.gradle.internal.boundary.BoundaryJsonSchema.parsePositiveIntMap;
import static dev.turboism.gradle.internal.boundary.BoundaryJsonSchema.parseScope;
import static dev.turboism.gradle.internal.boundary.BoundaryJsonSchema.parseStringToStringSetMap;
import static dev.turboism.gradle.internal.boundary.BoundaryJsonSchema.parseSubPackageRules;
import static dev.turboism.gradle.internal.boundary.BoundaryJsonSchema.readJsonObject;
import static dev.turboism.gradle.internal.boundary.BoundaryJsonSchema.requireAllowedKeys;
import static dev.turboism.gradle.internal.boundary.BoundaryJsonSchema.requireExactKeys;
import static dev.turboism.gradle.internal.boundary.BoundaryJsonSchema.requireList;
import static dev.turboism.gradle.internal.boundary.BoundaryJsonSchema.requireMap;
import static dev.turboism.gradle.internal.boundary.BoundaryJsonSchema.requireNonBlankString;
import static dev.turboism.gradle.internal.boundary.BoundaryJsonSchema.requireNonNegativeInt;
import static dev.turboism.gradle.internal.boundary.BoundaryJsonSchema.requireObject;
import static dev.turboism.gradle.internal.boundary.BoundaryJsonSchema.requirePositiveInt;
import static dev.turboism.gradle.internal.boundary.BoundaryJsonSchema.requireSchemaVersion;
import static dev.turboism.gradle.internal.boundary.BoundaryJsonSchema.requireUniqueStringList;
import static dev.turboism.gradle.internal.boundary.BoundaryJsonSchema.requireUniqueStringSet;
import static dev.turboism.gradle.internal.boundary.BoundaryJsonSchema.validateKnownProject;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.gradle.api.GradleException;

/**
 * Fail-closed loader and validator for the declarative boundary configuration files under
 * {@code gradle/boundaries/}.
 *
 * <p>Every JSON file is parsed with {@link StrictJsonParser} (rejecting duplicate keys, invalid
 * UTF-8, comments, and trailing tokens) and then validated against a closed schema: missing
 * required fields, unknown fields, duplicate list entries, non-positive limits, unsupported schema
 * versions, and unknown Gradle project paths all fail fast with a {@link GradleException}.
 */
public final class BoundaryConfigLoader {

    /** Supported schema version for all declarative boundary JSON files. */
    public static final int SUPPORTED_SCHEMA_VERSION = 1;

    private static final Pattern DEPLOYABLE_PLUGIN_PATH = Pattern.compile("^:plugins:[a-z0-9-]+$");
    private static final Pattern SHARED_PLUGIN_LIBRARY_PATH = Pattern.compile("^:plugins:shared:[a-z0-9-]+$");

    private BoundaryConfigLoader() {}

    /**
     * Loads and validates {@code gradle/boundaries/ratchets.json}.
     *
     * @param file path to {@code ratchets.json}
     * @param knownProjects all Gradle project paths in the build, or empty to skip cross-project
     *     existence checks in minimal fixture builds
     * @return validated {@link RatchetsConfig}
     * @throws GradleException when the file is missing, malformed, or violates the schema
     */
    public static RatchetsConfig loadRatchets(Path file, Set<String> knownProjects) {
        String source = file.toString();
        Map<String, Object> root = readJsonObject(file);
        Set<String> requiredKeys = Set.of(
                "schemaVersion",
                "defaultMaxFileLines",
                "directoryRatchets",
                "runtimeTopPackages",
                "deployablePlugins",
                "sharedPluginLibraries");
        Set<String> allowedKeys = Set.of(
                "schemaVersion",
                "defaultMaxFileLines",
                "directoryRatchets",
                "runtimeTopPackages",
                "moduleRatchets",
                "packageCycleBaselines",
                "packageEdgeRatchets",
                "permissionConvergence",
                "inheritanceDepthRatchets",
                "deployablePlugins",
                "sharedPluginLibraries");
        for (String key : requiredKeys) {
            if (!root.containsKey(key)) {
                throw new GradleException(source + ": missing required field '" + key + "'");
            }
        }
        requireAllowedKeys(root, allowedKeys, source);
        requireSchemaVersion(root, source);
        int defaultMaxFileLines = requirePositiveInt(root, "defaultMaxFileLines", source);

        List<SourceRatchetEvaluator.DirectoryRatchet> directoryRatchets = new ArrayList<>();
        Set<String> seenIds = new LinkedHashSet<>();
        List<Object> rawRatchets = requireList(root, "directoryRatchets", source);
        for (int index = 0; index < rawRatchets.size(); index++) {
            String entrySource = source + ".directoryRatchets[" + index + "]";
            Map<String, Object> entry = requireObject(rawRatchets.get(index), entrySource);
            requireAllowedKeys(
                    entry,
                    Set.of(
                            "id",
                            "label",
                            "directory",
                            "scope",
                            "maxFiles",
                            "maxFileLines",
                            "fileCountGuidance",
                            "lineCountGuidance",
                            "legacyFileLimits",
                            "classifiedSubPackages",
                            "allowedRootFiles",
                            "excludedSubDirectories",
                            "fileExtensions"),
                    entrySource);
            String id = requireNonBlankString(entry, "id", entrySource);
            if (!seenIds.add(id)) {
                throw new GradleException(entrySource + ": duplicate directoryRatchet id '" + id + "'");
            }
            String label = requireNonBlankString(entry, "label", entrySource);
            String directory = requireNonBlankString(entry, "directory", entrySource);
            SourceRatchetEvaluator.Scope scope =
                    parseScope(requireNonBlankString(entry, "scope", entrySource), entrySource);
            Integer maxFiles = optionalPositiveInt(entry, "maxFiles", entrySource);
            Integer maxFileLines = optionalPositiveInt(entry, "maxFileLines", entrySource);
            Set<String> classifiedSubPackages = entry.containsKey("classifiedSubPackages")
                    ? requireUniqueStringSet(entry, "classifiedSubPackages", entrySource)
                    : Set.of();
            Set<String> allowedRootFiles = entry.containsKey("allowedRootFiles")
                    ? requireUniqueStringSet(entry, "allowedRootFiles", entrySource)
                    : Set.of();
            Set<String> excludedSubDirectories = entry.containsKey("excludedSubDirectories")
                    ? requireUniqueStringSet(entry, "excludedSubDirectories", entrySource)
                    : Set.of();
            Set<String> fileExtensions = entry.containsKey("fileExtensions")
                    ? parseFileExtensions(entry, "fileExtensions", entrySource)
                    : Set.of(".java");
            if (maxFiles == null
                    && maxFileLines == null
                    && classifiedSubPackages.isEmpty()
                    && allowedRootFiles.isEmpty()) {
                throw new GradleException(
                        entrySource
                                + ": must specify at least one of 'maxFiles', 'maxFileLines', 'classifiedSubPackages', or 'allowedRootFiles'");
            }
            String fileCountGuidance = (maxFiles != null || !allowedRootFiles.isEmpty())
                    ? requireNonBlankString(entry, "fileCountGuidance", entrySource)
                    : "";
            String lineCountGuidance =
                    maxFileLines != null ? requireNonBlankString(entry, "lineCountGuidance", entrySource) : "";
            Map<String, Integer> legacyFileLimits = Map.of();
            if (entry.containsKey("legacyFileLimits")) {
                if (maxFileLines == null) {
                    throw new GradleException(
                            entrySource + ": 'legacyFileLimits' requires 'maxFileLines' to be specified");
                }
                legacyFileLimits = parseLegacyFileLimits(
                        requireMap(entry, "legacyFileLimits", entrySource),
                        maxFileLines,
                        entrySource + ".legacyFileLimits");
            }
            directoryRatchets.add(new SourceRatchetEvaluator.DirectoryRatchet(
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
                    fileExtensions));
        }

        Map<String, SourceRatchetEvaluator.LineRatchet> runtimeTopPackages = parseLineRatchetMap(
                requireMap(root, "runtimeTopPackages", source), defaultMaxFileLines, source + ".runtimeTopPackages");
        if (runtimeTopPackages.isEmpty()) {
            throw new GradleException(source + ".runtimeTopPackages: must not be empty");
        }

        Map<String, SourceRatchetEvaluator.LineRatchet> moduleRatchets = Map.of();
        if (root.containsKey("moduleRatchets")) {
            moduleRatchets = parseLineRatchetMap(
                    requireMap(root, "moduleRatchets", source), defaultMaxFileLines, source + ".moduleRatchets");
            for (String modulePath : moduleRatchets.keySet()) {
                validateKnownProject(modulePath, knownProjects, source + ".moduleRatchets");
            }
        }

        Map<String, List<List<String>>> packageCycleBaselines = Map.of();
        if (root.containsKey("packageCycleBaselines")) {
            packageCycleBaselines = parsePackageCycleBaselines(
                    requireMap(root, "packageCycleBaselines", source),
                    knownProjects,
                    source + ".packageCycleBaselines");
        }

        Map<String, Map<String, PackageCouplingRatchetChecker.PackageEdgeLimit>> packageEdgeRatchets = Map.of();
        if (root.containsKey("packageEdgeRatchets")) {
            packageEdgeRatchets = parsePackageEdgeRatchets(
                    requireMap(root, "packageEdgeRatchets", source), knownProjects, source + ".packageEdgeRatchets");
        }

        Map<String, SourceRatchetEvaluator.PluginLineRatchet> deployablePlugins = parsePluginLineRatchetMap(
                requireMap(root, "deployablePlugins", source),
                defaultMaxFileLines,
                DEPLOYABLE_PLUGIN_PATH,
                "deployable plugin",
                knownProjects,
                source + ".deployablePlugins");

        Map<String, SourceRatchetEvaluator.PluginLineRatchet> sharedPluginLibraries = parsePluginLineRatchetMap(
                requireMap(root, "sharedPluginLibraries", source),
                defaultMaxFileLines,
                SHARED_PLUGIN_LIBRARY_PATH,
                "shared plugin library",
                knownProjects,
                source + ".sharedPluginLibraries");

        PermissionConvergenceRatchetEvaluator.PermissionConvergenceRatchet permissionConvergence = null;
        if (root.containsKey("permissionConvergence")) {
            String pcSource = source + ".permissionConvergence";
            Map<String, Object> pc = requireMap(root, "permissionConvergence", source);
            requireExactKeys(
                    pc,
                    Set.of(
                            "permissionCheckedRoot",
                            "maxPermissionCheckedFiles",
                            "maxPermissionCheckedFileLines",
                            "explicitDomainSourceFile",
                            "maxExplicitDomainBranches"),
                    pcSource);
            permissionConvergence = new PermissionConvergenceRatchetEvaluator.PermissionConvergenceRatchet(
                    requireNonBlankString(pc, "permissionCheckedRoot", pcSource),
                    requirePositiveInt(pc, "maxPermissionCheckedFiles", pcSource),
                    requirePositiveInt(pc, "maxPermissionCheckedFileLines", pcSource),
                    requireNonBlankString(pc, "explicitDomainSourceFile", pcSource),
                    requireNonNegativeInt(pc, "maxExplicitDomainBranches", pcSource));
        }

        List<InheritanceDepthRatchetEvaluator.InheritanceDepthRatchet> inheritanceDepthRatchets = new ArrayList<>();
        if (root.containsKey("inheritanceDepthRatchets")) {
            Set<String> seenInheritanceIds = new LinkedHashSet<>();
            List<Object> rawInheritanceRatchets = requireList(root, "inheritanceDepthRatchets", source);
            for (int index = 0; index < rawInheritanceRatchets.size(); index++) {
                String entrySource = source + ".inheritanceDepthRatchets[" + index + "]";
                Map<String, Object> entry = requireObject(rawInheritanceRatchets.get(index), entrySource);
                requireAllowedKeys(
                        entry,
                        Set.of(
                                "id",
                                "label",
                                "directory",
                                "maxDepth",
                                "allowedPolymorphicRoots",
                                "legacyMaxDepthByLeaf",
                                "guidance"),
                        entrySource);
                String id = requireNonBlankString(entry, "id", entrySource);
                if (!seenInheritanceIds.add(id)) {
                    throw new GradleException(entrySource + ": duplicate inheritanceDepthRatchet id '" + id + "'");
                }
                String label = requireNonBlankString(entry, "label", entrySource);
                String directory = requireNonBlankString(entry, "directory", entrySource);
                int maxDepth = requirePositiveInt(entry, "maxDepth", entrySource);
                Set<String> allowedPolymorphicRoots = entry.containsKey("allowedPolymorphicRoots")
                        ? requireUniqueStringSet(entry, "allowedPolymorphicRoots", entrySource)
                        : Set.of();
                Map<String, Integer> legacyMaxDepthByLeaf = entry.containsKey("legacyMaxDepthByLeaf")
                        ? parsePositiveIntMap(
                                requireMap(entry, "legacyMaxDepthByLeaf", entrySource),
                                entrySource + ".legacyMaxDepthByLeaf")
                        : Map.of();
                for (Map.Entry<String, Integer> legacy : legacyMaxDepthByLeaf.entrySet()) {
                    if (legacy.getValue() <= maxDepth) {
                        throw new GradleException(entrySource
                                + ".legacyMaxDepthByLeaf."
                                + legacy.getKey()
                                + ": legacy depth "
                                + legacy.getValue()
                                + " must exceed maxDepth ("
                                + maxDepth
                                + ")");
                    }
                }
                String guidance = requireNonBlankString(entry, "guidance", entrySource);
                inheritanceDepthRatchets.add(new InheritanceDepthRatchetEvaluator.InheritanceDepthRatchet(
                        id, label, directory, maxDepth, allowedPolymorphicRoots, legacyMaxDepthByLeaf, guidance));
            }
        }

        return new RatchetsConfig(
                SUPPORTED_SCHEMA_VERSION,
                defaultMaxFileLines,
                List.copyOf(directoryRatchets),
                Collections.unmodifiableMap(runtimeTopPackages),
                Collections.unmodifiableMap(moduleRatchets),
                Collections.unmodifiableMap(packageCycleBaselines),
                Collections.unmodifiableMap(packageEdgeRatchets),
                Collections.unmodifiableMap(deployablePlugins),
                Collections.unmodifiableMap(sharedPluginLibraries),
                permissionConvergence,
                List.copyOf(inheritanceDepthRatchets));
    }

    /**
     * Loads and validates {@code gradle/boundaries/runtime-rules.json}.
     *
     * @param file path to {@code runtime-rules.json}
     * @param knownProjects all Gradle project paths in the build, or empty to skip cross-project
     *     existence checks in minimal fixture builds
     * @return validated {@link RuntimeRulesConfig}
     * @throws GradleException when the file is missing, malformed, or violates the schema
     */
    public static RuntimeRulesConfig loadRuntimeRules(Path file, Set<String> knownProjects) {
        String source = file.toString();
        Map<String, Object> root = readJsonObject(file);
        requireExactKeys(
                root,
                Set.of(
                        "schemaVersion",
                        "compositionLayers",
                        "corePackages",
                        "featureImpls",
                        "infraPackages",
                        "leafPackages",
                        "classifiedRuntimeSubPackages",
                        "leafSubPackages",
                        "admittedBytecodePackages",
                        "packageRules",
                        "packageWaivers",
                        "classifiedOptimizationSubPackages",
                        "cubismSubPackageAllowedTargets",
                        "subPackageRules",
                        "subPackageWaivers",
                        "bootstrapClassifiedSubPackages",
                        "bootstrapSubPackageRules",
                        "kernelModules"),
                source);
        requireSchemaVersion(root, source);

        Set<String> compositionLayers = requireUniqueStringSet(root, "compositionLayers", source);
        Set<String> corePackages = requireUniqueStringSet(root, "corePackages", source);
        Set<String> featureImpls = requireUniqueStringSet(root, "featureImpls", source);
        Set<String> infraPackages = requireUniqueStringSet(root, "infraPackages", source);
        Set<String> leafPackages = requireUniqueStringSet(root, "leafPackages", source);
        Set<String> classifiedRuntimeSubPackages = requireUniqueStringSet(root, "classifiedRuntimeSubPackages", source);
        Set<String> leafSubPackages = requireUniqueStringSet(root, "leafSubPackages", source);
        Set<String> admittedBytecodePackages = requireUniqueStringSet(root, "admittedBytecodePackages", source);
        Set<String> classifiedOptimizationSubPackages =
                requireUniqueStringSet(root, "classifiedOptimizationSubPackages", source);
        Set<String> bootstrapClassifiedSubPackages =
                requireUniqueStringSet(root, "bootstrapClassifiedSubPackages", source);

        List<PackageRule> packageRules = new ArrayList<>();
        List<Object> rawPackageRules = requireList(root, "packageRules", source);
        for (int index = 0; index < rawPackageRules.size(); index++) {
            String entrySource = source + ".packageRules[" + index + "]";
            Map<String, Object> entry = requireObject(rawPackageRules.get(index), entrySource);
            requireExactKeys(entry, Set.of("sourceTopPackages", "forbiddenTopPackages", "message"), entrySource);
            packageRules.add(new PackageRule(
                    requireUniqueStringSet(entry, "sourceTopPackages", entrySource),
                    requireUniqueStringSet(entry, "forbiddenTopPackages", entrySource),
                    requireNonBlankString(entry, "message", entrySource)));
        }

        Map<String, Set<String>> packageWaivers =
                parseStringToStringSetMap(requireMap(root, "packageWaivers", source), source + ".packageWaivers");
        Map<String, Set<String>> cubismSubPackageAllowedTargets = parseStringToStringSetMap(
                requireMap(root, "cubismSubPackageAllowedTargets", source), source + ".cubismSubPackageAllowedTargets");
        List<SubPackageRule> subPackageRules =
                parseSubPackageRules(requireList(root, "subPackageRules", source), source + ".subPackageRules");
        Map<String, Set<String>> subPackageWaivers =
                parseStringToStringSetMap(requireMap(root, "subPackageWaivers", source), source + ".subPackageWaivers");
        List<SubPackageRule> bootstrapSubPackageRules = parseSubPackageRules(
                requireList(root, "bootstrapSubPackageRules", source), source + ".bootstrapSubPackageRules");

        List<KernelBytecodeScanner.Rule> kernelModules = new ArrayList<>();
        Set<String> seenKernelProjects = new LinkedHashSet<>();
        List<Object> rawKernels = requireList(root, "kernelModules", source);
        for (int index = 0; index < rawKernels.size(); index++) {
            String entrySource = source + ".kernelModules[" + index + "]";
            Map<String, Object> entry = requireObject(rawKernels.get(index), entrySource);
            requireExactKeys(
                    entry,
                    Set.of(
                            "projectPath",
                            "ownerLabel",
                            "sourceDir",
                            "importRejectionDescription",
                            "allowedImportPrefixes",
                            "forbiddenBinaryPrefixes",
                            "allowedDevTurboismRoots",
                            "allowedBinaryPrefixMembers"),
                    entrySource);
            String projectPath = requireNonBlankString(entry, "projectPath", entrySource);
            if (!seenKernelProjects.add(projectPath)) {
                throw new GradleException(entrySource + ": duplicate kernel module projectPath '" + projectPath + "'");
            }
            validateKnownProject(projectPath, knownProjects, entrySource);
            kernelModules.add(new KernelBytecodeScanner.Rule(
                    projectPath,
                    requireNonBlankString(entry, "ownerLabel", entrySource),
                    requireNonBlankString(entry, "sourceDir", entrySource),
                    requireNonBlankString(entry, "importRejectionDescription", entrySource),
                    requireUniqueStringList(entry, "allowedImportPrefixes", entrySource),
                    requireUniqueStringList(entry, "forbiddenBinaryPrefixes", entrySource),
                    requireUniqueStringSet(entry, "allowedDevTurboismRoots", entrySource),
                    parseStringToStringSetMap(
                            requireMap(entry, "allowedBinaryPrefixMembers", entrySource),
                            entrySource + ".allowedBinaryPrefixMembers")));
        }

        return new RuntimeRulesConfig(
                SUPPORTED_SCHEMA_VERSION,
                compositionLayers,
                corePackages,
                featureImpls,
                infraPackages,
                leafPackages,
                classifiedRuntimeSubPackages,
                leafSubPackages,
                admittedBytecodePackages,
                List.copyOf(packageRules),
                packageWaivers,
                classifiedOptimizationSubPackages,
                cubismSubPackageAllowedTargets,
                List.copyOf(subPackageRules),
                subPackageWaivers,
                bootstrapClassifiedSubPackages,
                List.copyOf(bootstrapSubPackageRules),
                List.copyOf(kernelModules));
    }

    /**
     * Loads and validates {@code gradle/boundaries/plugin-rules.json}.
     *
     * @param file path to {@code plugin-rules.json}
     * @param knownProjects all Gradle project paths in the build, or empty to skip cross-project
     *     existence checks in minimal fixture builds
     * @return validated {@link PluginRulesConfig}
     * @throws GradleException when the file is missing, malformed, or violates the schema
     */
    public static PluginRulesConfig loadPluginRules(Path file, Set<String> knownProjects) {
        String source = file.toString();
        Map<String, Object> root = readJsonObject(file);
        Set<String> requiredKeys = Set.of(
                "schemaVersion",
                "allowedBinaryRoots",
                "forbiddenDottedExtras",
                "dependencyScopes",
                "externalComponents",
                "boundaryExtras",
                "subPackageSpecs",
                "subPackageWaivers",
                "permissionAuditWaivers");
        for (String key : requiredKeys) {
            if (!root.containsKey(key)) {
                throw new GradleException(source + ": missing required field '" + key + "'");
            }
        }
        requireAllowedKeys(
                root,
                Set.of(
                        "schemaVersion",
                        "allowedBinaryRoots",
                        "allowedBinaryPrefixes",
                        "forbiddenBinaryPrefixes",
                        "forbiddenDottedExtras",
                        "dependencyScopes",
                        "externalComponents",
                        "boundaryExtras",
                        "subPackageSpecs",
                        "subPackageWaivers",
                        "permissionAuditWaivers"),
                source);
        requireSchemaVersion(root, source);

        Set<String> allowedBinaryRoots = requireUniqueStringSet(root, "allowedBinaryRoots", source);
        Set<String> allowedBinaryPrefixes = root.containsKey("allowedBinaryPrefixes")
                ? requireUniqueStringSet(root, "allowedBinaryPrefixes", source)
                : Set.of();
        Set<String> forbiddenBinaryPrefixes = root.containsKey("forbiddenBinaryPrefixes")
                ? requireUniqueStringSet(root, "forbiddenBinaryPrefixes", source)
                : Set.of();
        Set<String> forbiddenDottedExtras = requireUniqueStringSet(root, "forbiddenDottedExtras", source);
        Map<String, Set<String>> dependencyScopes =
                parseStringToStringSetMap(requireMap(root, "dependencyScopes", source), source + ".dependencyScopes");
        for (Set<String> targets : dependencyScopes.values()) {
            for (String target : targets) {
                validateKnownProject(target, knownProjects, source + ".dependencyScopes");
            }
        }

        Map<String, Set<String>> externalComponents = parseStringToStringSetMap(
                requireMap(root, "externalComponents", source), source + ".externalComponents");
        for (String pluginPath : externalComponents.keySet()) {
            validateKnownProject(pluginPath, knownProjects, source + ".externalComponents");
        }

        Map<String, PluginBoundaryExtras> boundaryExtras = new LinkedHashMap<>();
        Map<String, Object> rawExtras = requireMap(root, "boundaryExtras", source);
        for (Map.Entry<String, Object> entry : rawExtras.entrySet()) {
            String pluginPath = entry.getKey();
            String entrySource = source + ".boundaryExtras." + pluginPath;
            validateKnownProject(pluginPath, knownProjects, entrySource);
            Map<String, Object> obj = requireObject(entry.getValue(), entrySource);
            requireAllowedKeys(
                    obj, Set.of("forbiddenSourceTokens", "contractTaskNames", "allowedBinaryRoots"), entrySource);
            List<String> tokens = obj.containsKey("forbiddenSourceTokens")
                    ? requireUniqueStringList(obj, "forbiddenSourceTokens", entrySource)
                    : List.of();
            List<String> tasks = obj.containsKey("contractTaskNames")
                    ? requireUniqueStringList(obj, "contractTaskNames", entrySource)
                    : List.of();
            Set<String> roots = obj.containsKey("allowedBinaryRoots")
                    ? requireUniqueStringSet(obj, "allowedBinaryRoots", entrySource)
                    : allowedBinaryRoots;
            boundaryExtras.put(pluginPath, new PluginBoundaryExtras(tokens, tasks, roots));
        }

        Map<String, PluginSubPackageSpec> subPackageSpecs = new LinkedHashMap<>();
        Map<String, Object> rawSpecs = requireMap(root, "subPackageSpecs", source);
        for (Map.Entry<String, Object> entry : rawSpecs.entrySet()) {
            String pluginPath = entry.getKey();
            String entrySource = source + ".subPackageSpecs." + pluginPath;
            validateKnownProject(pluginPath, knownProjects, entrySource);
            Map<String, Object> obj = requireObject(entry.getValue(), entrySource);
            requireAllowedKeys(
                    obj,
                    Set.of("rootPackage", "allowedRootFiles", "classifiedSubPackages", "rules", "nestedPackages"),
                    entrySource);
            Map<String, NestedPackageSpec> nestedPackages = obj.containsKey("nestedPackages")
                    ? parseNestedPackages(
                            requireMap(obj, "nestedPackages", entrySource), entrySource + ".nestedPackages")
                    : Map.of();
            subPackageSpecs.put(
                    pluginPath,
                    new PluginSubPackageSpec(
                            requireNonBlankString(obj, "rootPackage", entrySource),
                            requireUniqueStringSet(obj, "allowedRootFiles", entrySource),
                            requireUniqueStringSet(obj, "classifiedSubPackages", entrySource),
                            parseSubPackageRules(requireList(obj, "rules", entrySource), entrySource + ".rules"),
                            nestedPackages));
        }

        Map<String, Map<String, Set<String>>> subPackageWaivers = new LinkedHashMap<>();
        Map<String, Object> rawSubWaivers = requireMap(root, "subPackageWaivers", source);
        for (Map.Entry<String, Object> entry : rawSubWaivers.entrySet()) {
            String pluginPath = entry.getKey();
            String entrySource = source + ".subPackageWaivers." + pluginPath;
            validateKnownProject(pluginPath, knownProjects, entrySource);
            subPackageWaivers.put(
                    pluginPath, parseStringToStringSetMap(requireObject(entry.getValue(), entrySource), entrySource));
        }

        Map<String, Map<String, String>> permissionAuditWaivers = new LinkedHashMap<>();
        Map<String, Object> rawPermWaivers = requireMap(root, "permissionAuditWaivers", source);
        for (Map.Entry<String, Object> entry : rawPermWaivers.entrySet()) {
            String pluginPath = entry.getKey();
            String entrySource = source + ".permissionAuditWaivers." + pluginPath;
            validateKnownProject(pluginPath, knownProjects, entrySource);
            Map<String, Object> inner = requireObject(entry.getValue(), entrySource);
            Map<String, String> parsedInner = new LinkedHashMap<>();
            for (Map.Entry<String, Object> reasonEntry : inner.entrySet()) {
                if (!(reasonEntry.getValue() instanceof String reason) || reason.isBlank()) {
                    throw new GradleException(
                            entrySource + "." + reasonEntry.getKey() + ": expected non-blank waiver reason string");
                }
                parsedInner.put(reasonEntry.getKey(), reason);
            }
            permissionAuditWaivers.put(pluginPath, Collections.unmodifiableMap(parsedInner));
        }

        return new PluginRulesConfig(
                SUPPORTED_SCHEMA_VERSION,
                allowedBinaryRoots,
                allowedBinaryPrefixes,
                forbiddenBinaryPrefixes,
                forbiddenDottedExtras,
                dependencyScopes,
                externalComponents,
                Collections.unmodifiableMap(boundaryExtras),
                Collections.unmodifiableMap(subPackageSpecs),
                Collections.unmodifiableMap(subPackageWaivers),
                Collections.unmodifiableMap(permissionAuditWaivers));
    }

    /**
     * Declarative ratchet configuration loaded from {@code gradle/boundaries/ratchets.json}.
     *
     * @param schemaVersion configuration schema version
     * @param defaultMaxFileLines default single-file line ceiling applied to packages, modules, and
     *     plugins unless overridden
     * @param directoryRatchets explicit directory-level file-count, line-count, sub-package, and
     *     root-file ratchets
     * @param runtimeTopPackages line-count ratchets per {@code :runtime} top-level package
     * @param moduleRatchets line-count ratchets per non-runtime, non-plugin production module
     * @param packageCycleBaselines strongly connected component baselines per core module
     * @param packageEdgeRatchets per-package cross-package edge-count ratchets per core module
     * @param deployablePlugins per-file line ratchets per deployable plugin project path
     * @param sharedPluginLibraries per-file line ratchets per shared plugin library project path
     * @param permissionConvergence optional architectural convergence ratchet for the permission subsystem
     * @param inheritanceDepthRatchets optional implementation inheritance-depth ratchets
     */
    public record RatchetsConfig(
            int schemaVersion,
            int defaultMaxFileLines,
            List<SourceRatchetEvaluator.DirectoryRatchet> directoryRatchets,
            Map<String, SourceRatchetEvaluator.LineRatchet> runtimeTopPackages,
            Map<String, SourceRatchetEvaluator.LineRatchet> moduleRatchets,
            Map<String, List<List<String>>> packageCycleBaselines,
            Map<String, Map<String, PackageCouplingRatchetChecker.PackageEdgeLimit>> packageEdgeRatchets,
            Map<String, SourceRatchetEvaluator.PluginLineRatchet> deployablePlugins,
            Map<String, SourceRatchetEvaluator.PluginLineRatchet> sharedPluginLibraries,
            PermissionConvergenceRatchetEvaluator.PermissionConvergenceRatchet permissionConvergence,
            List<InheritanceDepthRatchetEvaluator.InheritanceDepthRatchet> inheritanceDepthRatchets) {

        /**
         * Compact constructor normalizing {@code inheritanceDepthRatchets} to an immutable list.
         *
         * @param schemaVersion configuration schema version
         * @param defaultMaxFileLines default single-file line ceiling
         * @param directoryRatchets explicit directory-level ratchets
         * @param runtimeTopPackages line-count ratchets per {@code :runtime} top-level package
         * @param moduleRatchets line-count ratchets per production module
         * @param packageCycleBaselines strongly connected component baselines per core module
         * @param packageEdgeRatchets per-package cross-package edge-count ratchets
         * @param deployablePlugins per-file line ratchets per deployable plugin
         * @param sharedPluginLibraries per-file line ratchets per shared plugin library
         * @param permissionConvergence optional architectural convergence ratchet for the permission subsystem
         * @param inheritanceDepthRatchets optional implementation inheritance-depth ratchets
         */
        public RatchetsConfig {
            inheritanceDepthRatchets =
                    inheritanceDepthRatchets == null ? List.of() : List.copyOf(inheritanceDepthRatchets);
        }

        /**
         * Convenience constructor without {@code inheritanceDepthRatchets}.
         *
         * @param schemaVersion configuration schema version
         * @param defaultMaxFileLines default single-file line ceiling
         * @param directoryRatchets explicit directory-level ratchets
         * @param runtimeTopPackages line-count ratchets per {@code :runtime} top-level package
         * @param moduleRatchets line-count ratchets per production module
         * @param packageCycleBaselines strongly connected component baselines per core module
         * @param packageEdgeRatchets per-package cross-package edge-count ratchets
         * @param deployablePlugins per-file line ratchets per deployable plugin
         * @param sharedPluginLibraries per-file line ratchets per shared plugin library
         * @param permissionConvergence optional architectural convergence ratchet for the permission subsystem
         */
        public RatchetsConfig(
                int schemaVersion,
                int defaultMaxFileLines,
                List<SourceRatchetEvaluator.DirectoryRatchet> directoryRatchets,
                Map<String, SourceRatchetEvaluator.LineRatchet> runtimeTopPackages,
                Map<String, SourceRatchetEvaluator.LineRatchet> moduleRatchets,
                Map<String, List<List<String>>> packageCycleBaselines,
                Map<String, Map<String, PackageCouplingRatchetChecker.PackageEdgeLimit>> packageEdgeRatchets,
                Map<String, SourceRatchetEvaluator.PluginLineRatchet> deployablePlugins,
                Map<String, SourceRatchetEvaluator.PluginLineRatchet> sharedPluginLibraries,
                PermissionConvergenceRatchetEvaluator.PermissionConvergenceRatchet permissionConvergence) {
            this(
                    schemaVersion,
                    defaultMaxFileLines,
                    directoryRatchets,
                    runtimeTopPackages,
                    moduleRatchets,
                    packageCycleBaselines,
                    packageEdgeRatchets,
                    deployablePlugins,
                    sharedPluginLibraries,
                    permissionConvergence,
                    List.of());
        }

        /**
         * Convenience constructor without {@code permissionConvergence} and {@code inheritanceDepthRatchets}.
         *
         * @param schemaVersion configuration schema version
         * @param defaultMaxFileLines default single-file line ceiling
         * @param directoryRatchets explicit directory-level ratchets
         * @param runtimeTopPackages line-count ratchets per {@code :runtime} top-level package
         * @param moduleRatchets line-count ratchets per production module
         * @param packageCycleBaselines strongly connected component baselines per core module
         * @param packageEdgeRatchets per-package cross-package edge-count ratchets
         * @param deployablePlugins per-file line ratchets per deployable plugin
         * @param sharedPluginLibraries per-file line ratchets per shared plugin library
         */
        public RatchetsConfig(
                int schemaVersion,
                int defaultMaxFileLines,
                List<SourceRatchetEvaluator.DirectoryRatchet> directoryRatchets,
                Map<String, SourceRatchetEvaluator.LineRatchet> runtimeTopPackages,
                Map<String, SourceRatchetEvaluator.LineRatchet> moduleRatchets,
                Map<String, List<List<String>>> packageCycleBaselines,
                Map<String, Map<String, PackageCouplingRatchetChecker.PackageEdgeLimit>> packageEdgeRatchets,
                Map<String, SourceRatchetEvaluator.PluginLineRatchet> deployablePlugins,
                Map<String, SourceRatchetEvaluator.PluginLineRatchet> sharedPluginLibraries) {
            this(
                    schemaVersion,
                    defaultMaxFileLines,
                    directoryRatchets,
                    runtimeTopPackages,
                    moduleRatchets,
                    packageCycleBaselines,
                    packageEdgeRatchets,
                    deployablePlugins,
                    sharedPluginLibraries,
                    null,
                    List.of());
        }
    }

    /**
     * Top-level {@code :runtime} package direction rule.
     *
     * @param sourceTopPackages source top-level packages governed by this rule
     * @param forbiddenTopPackages target top-level packages that may not be referenced
     * @param message architectural explanation printed in violation messages
     */
    public record PackageRule(Set<String> sourceTopPackages, Set<String> forbiddenTopPackages, String message) {}

    /**
     * Sub-package direction rule shared by {@code :runtime} and plugin sub-package specifications.
     *
     * @param sourcePrefix slash-delimited source prefix (may be empty for root-wide rules)
     * @param forbiddenPrefixes slash-delimited forbidden target prefixes
     * @param message architectural explanation printed in violation messages
     * @param excludedSourcePrefixes narrower source prefixes exempt from this rule
     * @param allowedTargetPrefixes narrower target prefixes allowed under a broader forbidden prefix
     */
    public record SubPackageRule(
            String sourcePrefix,
            Set<String> forbiddenPrefixes,
            String message,
            Set<String> excludedSourcePrefixes,
            Set<String> allowedTargetPrefixes) {}

    /**
     * Declarative runtime and kernel boundary rules loaded from {@code gradle/boundaries/runtime-rules.json}.
     *
     * @param schemaVersion configuration schema version
     * @param compositionLayers top-level composition packages
     * @param corePackages top-level core/surface packages ({@code core}, {@code adapter}, {@code mapping}, {@code ui})
     * @param featureImpls top-level feature implementation packages
     * @param infraPackages non-leaf shared infrastructure packages
     * @param leafPackages bottom-most leaf top-level packages ({@code internal}, {@code runtime})
     * @param classifiedRuntimeSubPackages classified sub-packages under {@code dev.turboism.runtime}
     * @param leafSubPackages leaf sub-packages under {@code dev.turboism.runtime}
     * @param admittedBytecodePackages top-level packages allowed to reference ASM/JVMTI bytecode APIs
     * @param packageRules top-level {@code :runtime} layering rules
     * @param packageWaivers per-file top-level layering waivers (empty by design)
     * @param classifiedOptimizationSubPackages exhaustive sub-packages under {@code adapter.cubism.optimization}
     * @param cubismSubPackageAllowedTargets exhaustive non-optimization {@code adapter.cubism} sub-packages and allowed targets
     * @param subPackageRules explicit intra-runtime sub-package rules
     * @param subPackageWaivers per-file sub-package waivers (empty by design)
     * @param bootstrapClassifiedSubPackages exhaustive sub-packages under {@code dev.turboism.bootstrap}
     * @param bootstrapSubPackageRules declarative directional layering rules for {@code :bootstrap}
     * @param kernelModules pure-kernel module source and bytecode isolation rules
     */
    public record RuntimeRulesConfig(
            int schemaVersion,
            Set<String> compositionLayers,
            Set<String> corePackages,
            Set<String> featureImpls,
            Set<String> infraPackages,
            Set<String> leafPackages,
            Set<String> classifiedRuntimeSubPackages,
            Set<String> leafSubPackages,
            Set<String> admittedBytecodePackages,
            List<PackageRule> packageRules,
            Map<String, Set<String>> packageWaivers,
            Set<String> classifiedOptimizationSubPackages,
            Map<String, Set<String>> cubismSubPackageAllowedTargets,
            List<SubPackageRule> subPackageRules,
            Map<String, Set<String>> subPackageWaivers,
            Set<String> bootstrapClassifiedSubPackages,
            List<SubPackageRule> bootstrapSubPackageRules,
            List<KernelBytecodeScanner.Rule> kernelModules) {

        /**
         * Returns the union of all classified {@code :runtime} top-level packages.
         *
         * @return immutable set of every classified {@code :runtime} top-level package
         */
        public Set<String> classifiedTopPackages() {
            Set<String> all = new LinkedHashSet<>();
            all.addAll(compositionLayers);
            all.addAll(corePackages);
            all.addAll(featureImpls);
            all.addAll(infraPackages);
            all.addAll(leafPackages);
            return Collections.unmodifiableSet(all);
        }
    }

    /**
     * Per-plugin boundary extras (forbidden source tokens, contract verification tasks, and allowed binary roots).
     *
     * @param forbiddenSourceTokens tokens forbidden in production Java sources
     * @param contractTaskNames additional per-plugin verification task names
     * @param allowedBinaryRoots allowed {@code dev/turboism/<root>} binary roots
     */
    public record PluginBoundaryExtras(
            List<String> forbiddenSourceTokens, List<String> contractTaskNames, Set<String> allowedBinaryRoots) {}

    /**
     * Nested sub-package classification and root-file allowlist inside a plugin sub-package
     * (for example {@code dev.turboism.plugin.mcp.domain}).
     *
     * @param allowedRootFiles production Java filenames permitted directly in the nested package
     * @param classifiedSubPackages exhaustive immediate sub-packages under the nested package
     */
    public record NestedPackageSpec(Set<String> allowedRootFiles, Set<String> classifiedSubPackages) {}

    /**
     * Intra-plugin sub-package layout and direction contract for one first-party plugin.
     *
     * @param rootPackage plugin root Java package (e.g. {@code dev.turboism.plugin.mcp})
     * @param allowedRootFiles production Java filenames permitted directly in {@code rootPackage}
     * @param classifiedSubPackages exhaustive immediate sub-packages under {@code rootPackage}
     * @param rules intra-plugin sub-package direction rules
     * @param nestedPackages optional nested package layout rules keyed by root-relative package path
     */
    public record PluginSubPackageSpec(
            String rootPackage,
            Set<String> allowedRootFiles,
            Set<String> classifiedSubPackages,
            List<SubPackageRule> rules,
            Map<String, NestedPackageSpec> nestedPackages) {

        /**
         * Compact constructor normalizing {@code nestedPackages} to an unmodifiable map.
         *
         * @param rootPackage plugin root Java package (e.g. {@code dev.turboism.plugin.mcp})
         * @param allowedRootFiles production Java filenames permitted directly in {@code rootPackage}
         * @param classifiedSubPackages exhaustive immediate sub-packages under {@code rootPackage}
         * @param rules intra-plugin sub-package direction rules
         * @param nestedPackages optional nested package layout rules keyed by root-relative package path
         */
        public PluginSubPackageSpec {
            nestedPackages = nestedPackages == null
                    ? Map.of()
                    : Collections.unmodifiableMap(new LinkedHashMap<>(nestedPackages));
        }
    }

    /**
     * Declarative plugin boundary rules loaded from {@code gradle/boundaries/plugin-rules.json}.
     *
     * @param schemaVersion configuration schema version
     * @param allowedBinaryRoots default allowed {@code dev/turboism/<root>} binary roots for plugins
     * @param allowedBinaryPrefixes exact {@code dev/turboism/<prefix>} sub-package prefixes allowed
     *     in plugin bytecode
     * @param forbiddenBinaryPrefixes narrower {@code dev/turboism/<prefix>} sub-package prefixes
     *     denied even under {@code allowedBinaryPrefixes}
     * @param forbiddenDottedExtras extra {@code dev.turboism.<root>} dotted prefixes forbidden in plugin bytecode
     * @param dependencyScopes allowed project dependencies per Gradle configuration
     * @param externalComponents admitted third-party {@code group:name:version} coordinates per plugin
     * @param boundaryExtras per-plugin source/contract/binary extras
     * @param subPackageSpecs per-plugin sub-package layering specifications
     * @param subPackageWaivers per-plugin sub-package waivers (empty by design)
     * @param permissionAuditWaivers per-plugin permission audit waivers (empty by design)
     */
    public record PluginRulesConfig(
            int schemaVersion,
            Set<String> allowedBinaryRoots,
            Set<String> allowedBinaryPrefixes,
            Set<String> forbiddenBinaryPrefixes,
            Set<String> forbiddenDottedExtras,
            Map<String, Set<String>> dependencyScopes,
            Map<String, Set<String>> externalComponents,
            Map<String, PluginBoundaryExtras> boundaryExtras,
            Map<String, PluginSubPackageSpec> subPackageSpecs,
            Map<String, Map<String, Set<String>>> subPackageWaivers,
            Map<String, Map<String, String>> permissionAuditWaivers) {

        /**
         * Convenience constructor without explicit binary prefix rules.
         *
         * @param schemaVersion configuration schema version
         * @param allowedBinaryRoots default allowed binary roots
         * @param forbiddenDottedExtras extra forbidden dotted roots
         * @param dependencyScopes allowed project dependencies per configuration
         * @param externalComponents admitted third-party coordinates per plugin
         * @param boundaryExtras per-plugin extras
         * @param subPackageSpecs per-plugin sub-package specs
         * @param subPackageWaivers per-plugin sub-package waivers
         * @param permissionAuditWaivers per-plugin permission audit waivers
         */
        public PluginRulesConfig(
                int schemaVersion,
                Set<String> allowedBinaryRoots,
                Set<String> forbiddenDottedExtras,
                Map<String, Set<String>> dependencyScopes,
                Map<String, Set<String>> externalComponents,
                Map<String, PluginBoundaryExtras> boundaryExtras,
                Map<String, PluginSubPackageSpec> subPackageSpecs,
                Map<String, Map<String, Set<String>>> subPackageWaivers,
                Map<String, Map<String, String>> permissionAuditWaivers) {
            this(
                    schemaVersion,
                    allowedBinaryRoots,
                    Set.of(),
                    Set.of(),
                    forbiddenDottedExtras,
                    dependencyScopes,
                    externalComponents,
                    boundaryExtras,
                    subPackageSpecs,
                    subPackageWaivers,
                    permissionAuditWaivers);
        }
    }
}
