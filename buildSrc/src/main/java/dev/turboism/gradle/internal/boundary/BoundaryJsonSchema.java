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
 * Package-private JSON schema validation and typed field-parsing helpers shared by
 * {@link BoundaryConfigLoader}.
 */
final class BoundaryJsonSchema {

    private BoundaryJsonSchema() {}

    static Map<String, Object> readJsonObject(Path file) {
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

    static void requireSchemaVersion(Map<String, Object> root, String source) {
        int version = requirePositiveInt(root, "schemaVersion", source);
        if (version != BoundaryConfigLoader.SUPPORTED_SCHEMA_VERSION) {
            throw new GradleException(source
                    + ": unsupported schemaVersion "
                    + version
                    + " (expected "
                    + BoundaryConfigLoader.SUPPORTED_SCHEMA_VERSION
                    + ")");
        }
    }

    static void requireExactKeys(Map<String, Object> obj, Set<String> expected, String source) {
        for (String key : expected) {
            if (!obj.containsKey(key)) {
                throw new GradleException(source + ": missing required field '" + key + "'");
            }
        }
        requireAllowedKeys(obj, expected, source);
    }

    static void requireAllowedKeys(Map<String, Object> obj, Set<String> allowed, String source) {
        for (String key : obj.keySet()) {
            if (!allowed.contains(key)) {
                throw new GradleException(source + ": unknown field '" + key + "'");
            }
        }
    }

    static String requireNonBlankString(Map<String, Object> obj, String key, String source) {
        Object value = obj.get(key);
        if (!(value instanceof String str) || str.isBlank()) {
            throw new GradleException(source + "." + key + ": expected non-blank string");
        }
        return str;
    }

    static String requireStringAllowEmpty(Map<String, Object> obj, String key, String source) {
        Object value = obj.get(key);
        if (!(value instanceof String str)) {
            throw new GradleException(source + "." + key + ": expected string");
        }
        return str;
    }

    static int requirePositiveInt(Map<String, Object> obj, String key, String source) {
        Integer value = optionalPositiveInt(obj, key, source);
        if (value == null) {
            throw new GradleException(source + "." + key + ": missing required positive integer");
        }
        return value;
    }

    static int requireNonNegativeInt(Map<String, Object> obj, String key, String source) {
        if (!obj.containsKey(key) || obj.get(key) == null) {
            throw new GradleException(source + "." + key + ": missing required non-negative integer");
        }
        Object value = obj.get(key);
        if (!(value instanceof Long number) || number < 0 || number > Integer.MAX_VALUE) {
            throw new GradleException(source + "." + key + ": expected non-negative integer, got " + value);
        }
        return number.intValue();
    }

    static Integer optionalPositiveInt(Map<String, Object> obj, String key, String source) {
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
    static List<Object> requireList(Map<String, Object> obj, String key, String source) {
        Object value = obj.get(key);
        if (!(value instanceof List<?> list)) {
            throw new GradleException(source + "." + key + ": expected JSON array");
        }
        return (List<Object>) list;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> requireMap(Map<String, Object> obj, String key, String source) {
        Object value = obj.get(key);
        if (!(value instanceof Map<?, ?> map)) {
            throw new GradleException(source + "." + key + ": expected JSON object");
        }
        return (Map<String, Object>) map;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> requireObject(Object value, String source) {
        if (!(value instanceof Map<?, ?> map)) {
            throw new GradleException(source + ": expected JSON object");
        }
        return (Map<String, Object>) map;
    }

    static List<String> requireUniqueStringList(Map<String, Object> obj, String key, String source) {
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

    static Set<String> requireUniqueStringSet(Map<String, Object> obj, String key, String source) {
        return Collections.unmodifiableSet(new LinkedHashSet<>(requireUniqueStringList(obj, key, source)));
    }

    static Set<String> parseFileExtensions(Map<String, Object> obj, String key, String source) {
        Set<String> extensions = requireUniqueStringSet(obj, key, source);
        if (extensions.isEmpty()) {
            throw new GradleException(source + "." + key + ": must not be empty");
        }
        for (String ext : extensions) {
            if (!ext.startsWith(".") || ext.length() < 2) {
                throw new GradleException(source + "." + key + ": invalid file extension '" + ext
                        + "' (expected suffix starting with '.')");
            }
        }
        return extensions;
    }

    static Map<String, SourceRatchetEvaluator.PluginLineRatchet> parsePluginLineRatchetMap(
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

    static Map<String, BoundaryConfigLoader.NestedPackageSpec> parseNestedPackages(
            Map<String, Object> raw, String source) {
        Map<String, BoundaryConfigLoader.NestedPackageSpec> result = new LinkedHashMap<>();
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
                    new BoundaryConfigLoader.NestedPackageSpec(
                            requireUniqueStringSet(obj, "allowedRootFiles", entrySource),
                            requireUniqueStringSet(obj, "classifiedSubPackages", entrySource)));
        }
        return Collections.unmodifiableMap(result);
    }

    static Map<String, Integer> parsePositiveIntMap(Map<String, Object> raw, String source) {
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

    static Map<String, Integer> parseLegacyFileLimits(Map<String, Object> raw, int defaultCeiling, String source) {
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

    static Map<String, SourceRatchetEvaluator.LineRatchet> parseLineRatchetMap(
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

    static Map<String, Set<String>> parseStringToStringSetMap(Map<String, Object> raw, String source) {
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

    static List<BoundaryConfigLoader.SubPackageRule> parseSubPackageRules(List<Object> rawRules, String source) {
        List<BoundaryConfigLoader.SubPackageRule> result = new ArrayList<>(rawRules.size());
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
            result.add(new BoundaryConfigLoader.SubPackageRule(
                    sourcePrefix, forbiddenPrefixes, message, excludedSourcePrefixes, allowedTargetPrefixes));
        }
        return result;
    }

    static SourceRatchetEvaluator.Scope parseScope(String raw, String source) {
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

    static Map<String, List<List<String>>> parsePackageCycleBaselines(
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

    static Integer optionalNonNegativeInt(Map<String, Object> obj, String key, String source) {
        if (!obj.containsKey(key) || obj.get(key) == null) {
            return null;
        }
        Object value = obj.get(key);
        if (!(value instanceof Long number) || number < 0 || number > Integer.MAX_VALUE) {
            throw new GradleException(source + "." + key + ": expected non-negative integer, got " + value);
        }
        return number.intValue();
    }

    static Map<String, Map<String, PackageCouplingRatchetChecker.PackageEdgeLimit>> parsePackageEdgeRatchets(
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

    static void validateKnownProject(String projectPath, Set<String> knownProjects, String source) {
        if (!knownProjects.isEmpty() && !knownProjects.contains(projectPath)) {
            throw new GradleException(source + ": references unknown Gradle project '" + projectPath + "'");
        }
    }
}
