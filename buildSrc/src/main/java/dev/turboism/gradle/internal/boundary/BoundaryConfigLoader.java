package dev.turboism.gradle.internal.boundary;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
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
                            "excludedSubDirectories"),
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
                    excludedSubDirectories));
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

        return new RatchetsConfig(
                SUPPORTED_SCHEMA_VERSION,
                defaultMaxFileLines,
                List.copyOf(directoryRatchets),
                Collections.unmodifiableMap(runtimeTopPackages),
                Collections.unmodifiableMap(moduleRatchets),
                Collections.unmodifiableMap(packageCycleBaselines),
                Collections.unmodifiableMap(packageEdgeRatchets),
                Collections.unmodifiableMap(deployablePlugins),
                Collections.unmodifiableMap(sharedPluginLibraries));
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
        requireExactKeys(
                root,
                Set.of(
                        "schemaVersion",
                        "allowedBinaryRoots",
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
                forbiddenDottedExtras,
                dependencyScopes,
                externalComponents,
                Collections.unmodifiableMap(boundaryExtras),
                Collections.unmodifiableMap(subPackageSpecs),
                Collections.unmodifiableMap(subPackageWaivers),
                Collections.unmodifiableMap(permissionAuditWaivers));
    }

    private static Map<String, Object> readJsonObject(Path file) {
        if (!Files.isRegularFile(file)) {
            throw new GradleException("Boundary configuration file missing: " + file);
        }
        try {
            byte[] bytes = Files.readAllBytes(file);
            return StrictJsonParser.parseObject(bytes, file.toString());
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static void requireSchemaVersion(Map<String, Object> root, String source) {
        int version = requirePositiveInt(root, "schemaVersion", source);
        if (version != SUPPORTED_SCHEMA_VERSION) {
            throw new GradleException(
                    source + ": unsupported schemaVersion " + version + " (expected " + SUPPORTED_SCHEMA_VERSION + ")");
        }
    }

    private static void requireExactKeys(Map<String, Object> obj, Set<String> expected, String source) {
        for (String key : expected) {
            if (!obj.containsKey(key)) {
                throw new GradleException(source + ": missing required field '" + key + "'");
            }
        }
        requireAllowedKeys(obj, expected, source);
    }

    private static void requireAllowedKeys(Map<String, Object> obj, Set<String> allowed, String source) {
        for (String key : obj.keySet()) {
            if (!allowed.contains(key)) {
                throw new GradleException(source + ": unknown field '" + key + "'");
            }
        }
    }

    private static String requireNonBlankString(Map<String, Object> obj, String key, String source) {
        Object value = obj.get(key);
        if (!(value instanceof String str) || str.isBlank()) {
            throw new GradleException(source + "." + key + ": expected non-blank string");
        }
        return str;
    }

    private static String requireStringAllowEmpty(Map<String, Object> obj, String key, String source) {
        Object value = obj.get(key);
        if (!(value instanceof String str)) {
            throw new GradleException(source + "." + key + ": expected string");
        }
        return str;
    }

    private static int requirePositiveInt(Map<String, Object> obj, String key, String source) {
        Integer value = optionalPositiveInt(obj, key, source);
        if (value == null) {
            throw new GradleException(source + "." + key + ": missing required positive integer");
        }
        return value;
    }

    private static Integer optionalPositiveInt(Map<String, Object> obj, String key, String source) {
        if (!obj.containsKey(key) || obj.get(key) == null) {
            return null;
        }
        Object value = obj.get(key);
        if (!(value instanceof Long number) || number <= 0 || number > Integer.MAX_VALUE) {
            throw new GradleException(source + "." + key + ": expected positive integer, got " + value);
        }
        return number.intValue();
    }

    @SuppressWarnings("unchecked")
    private static List<Object> requireList(Map<String, Object> obj, String key, String source) {
        Object value = obj.get(key);
        if (!(value instanceof List<?> list)) {
            throw new GradleException(source + "." + key + ": expected JSON array");
        }
        return (List<Object>) list;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> requireMap(Map<String, Object> obj, String key, String source) {
        Object value = obj.get(key);
        if (!(value instanceof Map<?, ?> map)) {
            throw new GradleException(source + "." + key + ": expected JSON object");
        }
        return (Map<String, Object>) map;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> requireObject(Object value, String source) {
        if (!(value instanceof Map<?, ?> map)) {
            throw new GradleException(source + ": expected JSON object");
        }
        return (Map<String, Object>) map;
    }

    private static List<String> requireUniqueStringList(Map<String, Object> obj, String key, String source) {
        List<Object> raw = requireList(obj, key, source);
        List<String> result = new ArrayList<>(raw.size());
        Set<String> seen = new LinkedHashSet<>();
        for (int index = 0; index < raw.size(); index++) {
            Object item = raw.get(index);
            if (!(item instanceof String str) || str.isBlank()) {
                throw new GradleException(source + "." + key + "[" + index + "]: expected non-blank string");
            }
            if (!seen.add(str)) {
                throw new GradleException(source + "." + key + ": duplicate entry '" + str + "'");
            }
            result.add(str);
        }
        return List.copyOf(result);
    }

    private static Set<String> requireUniqueStringSet(Map<String, Object> obj, String key, String source) {
        return Collections.unmodifiableSet(new LinkedHashSet<>(requireUniqueStringList(obj, key, source)));
    }

    private static Map<String, SourceRatchetEvaluator.PluginLineRatchet> parsePluginLineRatchetMap(
            Map<String, Object> raw,
            int defaultMaxFileLines,
            Pattern pathPattern,
            String kindLabel,
            Set<String> knownProjects,
            String source) {
        if (raw.isEmpty()) {
            throw new GradleException(source + ": must not be empty");
        }
        Map<String, SourceRatchetEvaluator.PluginLineRatchet> result = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : raw.entrySet()) {
            String projectPath = entry.getKey();
            if (!pathPattern.matcher(projectPath).matches()) {
                throw new GradleException(source + ": invalid " + kindLabel + " path '" + projectPath + "'");
            }
            validateKnownProject(projectPath, knownProjects, source);
            String entrySource = source + "." + projectPath;
            Object rawValue = entry.getValue();
            if (rawValue instanceof Long number) {
                if (number <= 0 || number > Integer.MAX_VALUE) {
                    throw new GradleException(entrySource + ": expected positive integer, got " + rawValue);
                }
                result.put(projectPath, new SourceRatchetEvaluator.PluginLineRatchet(number.intValue()));
            } else if (rawValue instanceof Map<?, ?>) {
                Map<String, Object> obj = requireObject(rawValue, entrySource);
                requireAllowedKeys(obj, Set.of("maxFileLines", "legacyFileLimits"), entrySource);
                int maxFileLines = obj.containsKey("maxFileLines")
                        ? requirePositiveInt(obj, "maxFileLines", entrySource)
                        : defaultMaxFileLines;
                Map<String, Integer> legacyFileLimits = obj.containsKey("legacyFileLimits")
                        ? parsePositiveIntMap(
                                requireMap(obj, "legacyFileLimits", entrySource), entrySource + ".legacyFileLimits")
                        : Map.of();
                for (Map.Entry<String, Integer> legacy : legacyFileLimits.entrySet()) {
                    if (legacy.getValue() <= maxFileLines) {
                        throw new GradleException(entrySource
                                + ".legacyFileLimits."
                                + legacy.getKey()
                                + ": legacy limit "
                                + legacy.getValue()
                                + " must exceed maxFileLines ("
                                + maxFileLines
                                + ")");
                    }
                }
                result.put(projectPath, new SourceRatchetEvaluator.PluginLineRatchet(maxFileLines, legacyFileLimits));
            } else {
                throw new GradleException(
                        entrySource + ": expected positive integer or ratchet object, got " + rawValue);
            }
        }
        return result;
    }

    private static Map<String, NestedPackageSpec> parseNestedPackages(Map<String, Object> raw, String source) {
        Map<String, NestedPackageSpec> result = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : raw.entrySet()) {
            String nestedPath = entry.getKey();
            if (nestedPath.isBlank() || nestedPath.startsWith("/") || nestedPath.endsWith("/")) {
                throw new GradleException(
                        source + ": invalid nested package path '" + nestedPath + "' (expected relative path)");
            }
            String entrySource = source + "." + nestedPath;
            Map<String, Object> obj = requireObject(entry.getValue(), entrySource);
            requireExactKeys(obj, Set.of("allowedRootFiles", "classifiedSubPackages"), entrySource);
            result.put(
                    nestedPath,
                    new NestedPackageSpec(
                            requireUniqueStringSet(obj, "allowedRootFiles", entrySource),
                            requireUniqueStringSet(obj, "classifiedSubPackages", entrySource)));
        }
        return Collections.unmodifiableMap(result);
    }

    private static Map<String, Integer> parsePositiveIntMap(Map<String, Object> raw, String source) {
        Map<String, Integer> result = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : raw.entrySet()) {
            String key = entry.getKey();
            if (key.isBlank()) {
                throw new GradleException(source + ": blank map key is forbidden");
            }
            Object value = entry.getValue();
            if (!(value instanceof Long number) || number <= 0 || number > Integer.MAX_VALUE) {
                throw new GradleException(source + "." + key + ": expected positive integer, got " + value);
            }
            result.put(key, number.intValue());
        }
        return result;
    }

    private static Map<String, Integer> parseLegacyFileLimits(
            Map<String, Object> raw, int defaultCeiling, String source) {
        Map<String, Integer> legacyFileLimits = parsePositiveIntMap(raw, source);
        for (Map.Entry<String, Integer> legacy : legacyFileLimits.entrySet()) {
            if (legacy.getValue() <= defaultCeiling) {
                throw new GradleException(source
                        + "."
                        + legacy.getKey()
                        + ": legacy limit "
                        + legacy.getValue()
                        + " must exceed maxFileLines ("
                        + defaultCeiling
                        + ")");
            }
        }
        return legacyFileLimits;
    }

    private static Map<String, SourceRatchetEvaluator.LineRatchet> parseLineRatchetMap(
            Map<String, Object> raw, int defaultMaxFileLines, String source) {
        Map<String, SourceRatchetEvaluator.LineRatchet> result = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : raw.entrySet()) {
            String key = entry.getKey();
            if (key.isBlank()) {
                throw new GradleException(source + ": blank map key is forbidden");
            }
            String entrySource = source + "." + key;
            Object value = entry.getValue();
            if (value instanceof Long number) {
                if (number <= 0 || number > Integer.MAX_VALUE) {
                    throw new GradleException(entrySource + ": expected positive integer, got " + value);
                }
                result.put(key, new SourceRatchetEvaluator.LineRatchet(number.intValue(), Map.of()));
            } else if (value instanceof Map<?, ?>) {
                Map<String, Object> obj = requireObject(value, entrySource);
                requireAllowedKeys(obj, Set.of("maxFileLines", "legacyFileLimits"), entrySource);
                Integer maxFileLines = optionalPositiveInt(obj, "maxFileLines", entrySource);
                int effectiveDefault = maxFileLines != null ? maxFileLines : defaultMaxFileLines;
                Map<String, Integer> legacyFileLimits = Map.of();
                if (obj.containsKey("legacyFileLimits")) {
                    legacyFileLimits = parseLegacyFileLimits(
                            requireMap(obj, "legacyFileLimits", entrySource),
                            effectiveDefault,
                            entrySource + ".legacyFileLimits");
                }
                result.put(key, new SourceRatchetEvaluator.LineRatchet(maxFileLines, legacyFileLimits));
            } else {
                throw new GradleException(entrySource + ": expected positive integer or ratchet object, got " + value);
            }
        }
        return result;
    }

    private static Map<String, Set<String>> parseStringToStringSetMap(Map<String, Object> raw, String source) {
        Map<String, Set<String>> result = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : raw.entrySet()) {
            String key = entry.getKey();
            if (key.isBlank()) {
                throw new GradleException(source + ": blank map key is forbidden");
            }
            if (!(entry.getValue() instanceof List<?> rawList)) {
                throw new GradleException(source + "." + key + ": expected JSON array of strings");
            }
            Set<String> values = new LinkedHashSet<>();
            for (int index = 0; index < rawList.size(); index++) {
                Object item = rawList.get(index);
                if (!(item instanceof String str) || str.isBlank()) {
                    throw new GradleException(source + "." + key + "[" + index + "]: expected non-blank string");
                }
                if (!values.add(str)) {
                    throw new GradleException(source + "." + key + ": duplicate entry '" + str + "'");
                }
            }
            result.put(key, Collections.unmodifiableSet(values));
        }
        return Collections.unmodifiableMap(result);
    }

    private static List<SubPackageRule> parseSubPackageRules(List<Object> rawRules, String source) {
        List<SubPackageRule> result = new ArrayList<>(rawRules.size());
        for (int index = 0; index < rawRules.size(); index++) {
            String entrySource = source + "[" + index + "]";
            Map<String, Object> entry = requireObject(rawRules.get(index), entrySource);
            requireAllowedKeys(
                    entry,
                    Set.of(
                            "sourcePrefix",
                            "forbiddenPrefixes",
                            "message",
                            "excludedSourcePrefixes",
                            "allowedTargetPrefixes"),
                    entrySource);
            String sourcePrefix = requireStringAllowEmpty(entry, "sourcePrefix", entrySource);
            Set<String> forbiddenPrefixes = requireUniqueStringSet(entry, "forbiddenPrefixes", entrySource);
            String message = requireNonBlankString(entry, "message", entrySource);
            Set<String> excludedSourcePrefixes = entry.containsKey("excludedSourcePrefixes")
                    ? requireUniqueStringSet(entry, "excludedSourcePrefixes", entrySource)
                    : Set.of();
            Set<String> allowedTargetPrefixes = entry.containsKey("allowedTargetPrefixes")
                    ? requireUniqueStringSet(entry, "allowedTargetPrefixes", entrySource)
                    : Set.of();
            result.add(new SubPackageRule(
                    sourcePrefix, forbiddenPrefixes, message, excludedSourcePrefixes, allowedTargetPrefixes));
        }
        return result;
    }

    private static SourceRatchetEvaluator.Scope parseScope(String raw, String source) {
        return switch (raw) {
            case "directOnly" -> SourceRatchetEvaluator.Scope.DIRECT_ONLY;
            case "subpackagesOnly" -> SourceRatchetEvaluator.Scope.SUBPACKAGES_ONLY;
            case "recursive" -> SourceRatchetEvaluator.Scope.RECURSIVE;
            default ->
                throw new GradleException(source
                        + ".scope: unknown scope '"
                        + raw
                        + "' (expected directOnly, subpackagesOnly, or recursive)");
        };
    }

    private static Map<String, List<List<String>>> parsePackageCycleBaselines(
            Map<String, Object> raw, Set<String> knownProjects, String source) {
        Map<String, List<List<String>>> result = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : raw.entrySet()) {
            String projectPath = entry.getKey();
            if (projectPath.isBlank()) {
                throw new GradleException(source + ": blank project path is forbidden");
            }
            validateKnownProject(projectPath, knownProjects, source);
            String entrySource = source + "." + projectPath;
            if (!(entry.getValue() instanceof List<?> rawCycles)) {
                throw new GradleException(entrySource + ": expected JSON array of package cycles");
            }
            List<List<String>> parsedCycles = new ArrayList<>(rawCycles.size());
            Set<String> seenPackagesInModule = new LinkedHashSet<>();
            for (int cycleIndex = 0; cycleIndex < rawCycles.size(); cycleIndex++) {
                String cycleSource = entrySource + "[" + cycleIndex + "]";
                Object rawCycle = rawCycles.get(cycleIndex);
                if (!(rawCycle instanceof List<?> rawPackages)) {
                    throw new GradleException(cycleSource + ": expected JSON array of package names");
                }
                if (rawPackages.size() < 2) {
                    throw new GradleException(
                            cycleSource + ": package cycle baseline must contain at least 2 packages");
                }
                List<String> packages = new ArrayList<>(rawPackages.size());
                Set<String> seenInCycle = new LinkedHashSet<>();
                for (int pkgIndex = 0; pkgIndex < rawPackages.size(); pkgIndex++) {
                    Object item = rawPackages.get(pkgIndex);
                    if (!(item instanceof String pkg) || pkg.isBlank()) {
                        throw new GradleException(
                                cycleSource + "[" + pkgIndex + "]: expected non-blank package name string");
                    }
                    if (!seenInCycle.add(pkg)) {
                        throw new GradleException(cycleSource + ": duplicate package '" + pkg + "'");
                    }
                    if (!seenPackagesInModule.add(pkg)) {
                        throw new GradleException(
                                entrySource + ": package '" + pkg + "' appears in multiple baseline cycles");
                    }
                    packages.add(pkg);
                }
                parsedCycles.add(List.copyOf(packages));
            }
            result.put(projectPath, List.copyOf(parsedCycles));
        }
        return result;
    }

    private static Integer optionalNonNegativeInt(Map<String, Object> obj, String key, String source) {
        if (!obj.containsKey(key) || obj.get(key) == null) {
            return null;
        }
        Object value = obj.get(key);
        if (!(value instanceof Long number) || number < 0 || number > Integer.MAX_VALUE) {
            throw new GradleException(source + "." + key + ": expected non-negative integer, got " + value);
        }
        return number.intValue();
    }

    private static Map<String, Map<String, PackageCouplingRatchetChecker.PackageEdgeLimit>> parsePackageEdgeRatchets(
            Map<String, Object> raw, Set<String> knownProjects, String source) {
        Map<String, Map<String, PackageCouplingRatchetChecker.PackageEdgeLimit>> result = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : raw.entrySet()) {
            String projectPath = entry.getKey();
            if (projectPath.isBlank()) {
                throw new GradleException(source + ": blank project path is forbidden");
            }
            validateKnownProject(projectPath, knownProjects, source);
            String entrySource = source + "." + projectPath;
            Map<String, Object> rawPackages = requireObject(entry.getValue(), entrySource);
            if (rawPackages.isEmpty()) {
                throw new GradleException(entrySource + ": must contain at least one package entry");
            }
            Map<String, PackageCouplingRatchetChecker.PackageEdgeLimit> parsedPackages = new LinkedHashMap<>();
            for (Map.Entry<String, Object> pkgEntry : rawPackages.entrySet()) {
                String pkg = pkgEntry.getKey();
                if (pkg.isBlank()) {
                    throw new GradleException(entrySource + ": blank package name is forbidden");
                }
                String pkgSource = entrySource + "." + pkg;
                Map<String, Object> spec = requireObject(pkgEntry.getValue(), pkgSource);
                requireAllowedKeys(spec, Set.of("maxOutgoing", "maxIncoming"), pkgSource);
                Integer maxOutgoing = optionalNonNegativeInt(spec, "maxOutgoing", pkgSource);
                Integer maxIncoming = optionalNonNegativeInt(spec, "maxIncoming", pkgSource);
                if (maxOutgoing == null && maxIncoming == null) {
                    throw new GradleException(
                            pkgSource + ": must specify at least one of 'maxOutgoing' or 'maxIncoming'");
                }
                parsedPackages.put(pkg, new PackageCouplingRatchetChecker.PackageEdgeLimit(maxOutgoing, maxIncoming));
            }
            result.put(projectPath, Collections.unmodifiableMap(parsedPackages));
        }
        return result;
    }

    private static void validateKnownProject(String projectPath, Set<String> knownProjects, String source) {
        if (!knownProjects.isEmpty() && !knownProjects.contains(projectPath)) {
            throw new GradleException(source + ": references unknown Gradle project '" + projectPath + "'");
        }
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
            Map<String, SourceRatchetEvaluator.PluginLineRatchet> sharedPluginLibraries) {}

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
            Set<String> forbiddenDottedExtras,
            Map<String, Set<String>> dependencyScopes,
            Map<String, Set<String>> externalComponents,
            Map<String, PluginBoundaryExtras> boundaryExtras,
            Map<String, PluginSubPackageSpec> subPackageSpecs,
            Map<String, Map<String, Set<String>>> subPackageWaivers,
            Map<String, Map<String, String>> permissionAuditWaivers) {}
}
