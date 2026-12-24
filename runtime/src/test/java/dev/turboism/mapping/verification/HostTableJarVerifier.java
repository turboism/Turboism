package dev.turboism.mapping.verification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Static verifier that checks every resolved class entry in {@code host-class-catalog.json},
 * {@code host-symbols.json}, and all {@code target-classes/*.json} tables against a map of
 * reviewed Cubism host JAR class inventories.
 */
final class HostTableJarVerifier {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern DESCRIPTOR_CLASS_PATTERN = Pattern.compile("L((?:com/live2d|dev/turboism)/[^;]+);");
    private static final String CLASS_SUFFIX = ".class";
    private static final String SYNTHETIC_SUFFIX = ".synthetic";

    private HostTableJarVerifier() {}

    record MissingEntry(String tableName, String entryKey, String className, List<String> missingVersions) {
        String format() {
            return tableName + " [" + entryKey + "] -> " + className + " missing in " + missingVersions;
        }
    }

    record VerificationResult(
            int versionsChecked, int tablesChecked, int catalogSymbolsChecked, List<MissingEntry> missingEntries) {

        boolean isSuccess() {
            return missingEntries.isEmpty();
        }

        String formatFailureSummary() {
            final StringBuilder sb = new StringBuilder();
            sb.append("Host table static JAR verification failed with ")
                    .append(missingEntries.size())
                    .append(" missing class reference(s) across ")
                    .append(versionsChecked)
                    .append(" version(s), ")
                    .append(tablesChecked)
                    .append(" table(s), and ")
                    .append(catalogSymbolsChecked)
                    .append(" catalog symbol(s):");
            for (MissingEntry entry : missingEntries) {
                sb.append('\n').append("  - ").append(entry.format());
            }
            return sb.toString();
        }
    }

    /** Reads internal class names (e.g. {@code com/live2d/...}) from a JAR file. */
    static Set<String> readJarClasses(final Path jarPath) throws IOException {
        final Set<String> classes = new LinkedHashSet<>();
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            final var entries = jar.entries();
            while (entries.hasMoreElements()) {
                final JarEntry entry = entries.nextElement();
                final String name = entry.getName();
                if (!entry.isDirectory() && name.endsWith(CLASS_SUFFIX)) {
                    classes.add(name.substring(0, name.length() - CLASS_SUFFIX.length()));
                }
            }
        }
        return Collections.unmodifiableSet(classes);
    }

    /** Verifies the catalog, host-symbols table, and all target-class tables against {@code jarClassesByVersion}. */
    static VerificationResult verify(
            final Map<String, Set<String>> jarClassesByVersion,
            final Path catalogPath,
            final Path hostSymbolsPath,
            final List<Path> targetClassTablePaths)
            throws IOException {
        final List<String> allVersions = List.copyOf(jarClassesByVersion.keySet());
        final JsonNode catalogRoot = MAPPER.readTree(catalogPath.toFile());
        final JsonNode symbolsNode = catalogRoot.path("symbols");

        final Map<MissingKey, List<String>> missingByKey = new LinkedHashMap<>();

        // 1. Verify host-class-catalog.json across all provided JAR versions.
        int catalogSymbolCount = 0;
        final Iterator<Map.Entry<String, JsonNode>> symIt = symbolsNode.fields();
        while (symIt.hasNext()) {
            final Map.Entry<String, JsonNode> entry = symIt.next();
            final String symbolId = entry.getKey();
            final JsonNode spec = entry.getValue();
            catalogSymbolCount++;
            for (String version : allVersions) {
                final String resolved = resolveCatalogSymbol(spec, version);
                if (resolved != null && !jarClassesByVersion.get(version).contains(resolved)) {
                    recordMissing(missingByKey, catalogPath.getFileName().toString(), symbolId, resolved, version);
                }
            }
        }

        // 2. Verify host-symbols.json (classes + values) and all target-classes/*.json tables (classes).
        int tablesChecked = 0;
        if (hostSymbolsPath != null) {
            verifyTable(hostSymbolsPath, symbolsNode, jarClassesByVersion, missingByKey, true);
            tablesChecked++;
        }
        for (Path tablePath : targetClassTablePaths) {
            verifyTable(tablePath, symbolsNode, jarClassesByVersion, missingByKey, false);
            tablesChecked++;
        }

        final List<MissingEntry> missingEntries = new ArrayList<>(missingByKey.size());
        for (Map.Entry<MissingKey, List<String>> entry : missingByKey.entrySet()) {
            final MissingKey key = entry.getKey();
            missingEntries.add(
                    new MissingEntry(key.tableName(), key.entryKey(), key.className(), List.copyOf(entry.getValue())));
        }
        return new VerificationResult(
                allVersions.size(), tablesChecked, catalogSymbolCount, List.copyOf(missingEntries));
    }

    private static void verifyTable(
            final Path tablePath,
            final JsonNode catalogSymbols,
            final Map<String, Set<String>> jarClassesByVersion,
            final Map<MissingKey, List<String>> missingByKey,
            final boolean verifyValues)
            throws IOException {
        final JsonNode table = MAPPER.readTree(tablePath.toFile());
        final String tableName = tablePath.getFileName().toString();
        final List<String> supportedVersions = resolveSupportedVersions(table, jarClassesByVersion.keySet());

        for (String version : supportedVersions) {
            final Set<String> jarClasses = jarClassesByVersion.get(version);
            if (jarClasses == null) {
                continue;
            }
            // Verify resolved class entries (default / overrides).
            final List<String> rawEntries = resolveClassList(table, version);
            for (String raw : rawEntries) {
                if (raw.startsWith("@")) {
                    final String symbolId = raw.substring(1);
                    final JsonNode spec = catalogSymbols.get(symbolId);
                    if (spec == null) {
                        recordMissing(missingByKey, tableName, raw, "<unknown catalog symbol>", version);
                        continue;
                    }
                    final String resolved = resolveCatalogSymbol(spec, version);
                    if (resolved == null) {
                        recordMissing(missingByKey, tableName, raw, "<null catalog reference>", version);
                    } else if (!jarClasses.contains(resolved)) {
                        recordMissing(missingByKey, tableName, raw, resolved, version);
                    }
                } else {
                    final String internal = normalizeInternalName(raw);
                    if (!jarClasses.contains(internal)) {
                        recordMissing(missingByKey, tableName, "classes", internal, version);
                    }
                }
            }

            // Verify class-typed entries in host-symbols.json values (default / overrides),
            // honoring <key>.synthetic == "true".
            if (!verifyValues) {
                continue;
            }
            final Map<String, String> resolvedValues = resolveValues(table.get("values"), version);
            for (Map.Entry<String, String> valEntry : resolvedValues.entrySet()) {
                final String key = valEntry.getKey();
                final String value = valEntry.getValue();
                if (value == null || key.endsWith(SYNTHETIC_SUFFIX)) {
                    continue;
                }
                if ("true".equals(resolvedValues.get(key + SYNTHETIC_SUFFIX))) {
                    continue;
                }
                for (String referencedClass : extractReferencedHostClasses(value)) {
                    if (!jarClasses.contains(referencedClass)) {
                        recordMissing(missingByKey, tableName, "values." + key, referencedClass, version);
                    }
                }
            }
        }
    }

    private static List<String> resolveSupportedVersions(final JsonNode table, final Set<String> availableVersions) {
        final JsonNode supported = table.get("supportedVersions");
        if (supported == null || !supported.isArray() || supported.isEmpty()) {
            return List.copyOf(availableVersions);
        }
        final List<String> result = new ArrayList<>();
        for (JsonNode v : supported) {
            final String version = v.asText();
            if (availableVersions.contains(version)) {
                result.add(version);
            }
        }
        return result;
    }

    private static String resolveCatalogSymbol(final JsonNode spec, final String version) {
        final JsonNode overrides = spec.get("overrides");
        if (overrides != null && overrides.isObject()) {
            final Iterator<Map.Entry<String, JsonNode>> it = overrides.fields();
            while (it.hasNext()) {
                final Map.Entry<String, JsonNode> entry = it.next();
                if (matchesVersionSpec(version, entry.getKey())) {
                    final JsonNode value = entry.getValue();
                    return value.isNull() ? null : normalizeInternalName(value.asText());
                }
            }
        }
        final JsonNode def = spec.get("default");
        return def == null || def.isNull() ? null : normalizeInternalName(def.asText());
    }

    private static List<String> resolveClassList(final JsonNode table, final String version) {
        final JsonNode overrides = table.get("overrides");
        if (overrides != null && overrides.isObject()) {
            final Iterator<Map.Entry<String, JsonNode>> it = overrides.fields();
            while (it.hasNext()) {
                final Map.Entry<String, JsonNode> entry = it.next();
                if (matchesVersionSpec(version, entry.getKey())) {
                    return readStringArray(entry.getValue());
                }
            }
        }
        return readStringArray(table.get("default"));
    }

    private static Map<String, String> resolveValues(final JsonNode valuesNode, final String version) {
        if (valuesNode == null || !valuesNode.isObject()) {
            return Map.of();
        }
        final Map<String, String> merged = new LinkedHashMap<>();
        final JsonNode def = valuesNode.get("default");
        if (def != null && def.isObject()) {
            final Iterator<Map.Entry<String, JsonNode>> it = def.fields();
            while (it.hasNext()) {
                final Map.Entry<String, JsonNode> entry = it.next();
                merged.put(
                        entry.getKey(),
                        entry.getValue().isNull() ? null : entry.getValue().asText());
            }
        }
        final JsonNode overrides = valuesNode.get("overrides");
        if (overrides != null && overrides.isObject()) {
            final Iterator<Map.Entry<String, JsonNode>> it = overrides.fields();
            while (it.hasNext()) {
                final Map.Entry<String, JsonNode> rangeEntry = it.next();
                if (matchesVersionSpec(version, rangeEntry.getKey())
                        && rangeEntry.getValue().isObject()) {
                    final Iterator<Map.Entry<String, JsonNode>> patchIt =
                            rangeEntry.getValue().fields();
                    while (patchIt.hasNext()) {
                        final Map.Entry<String, JsonNode> patch = patchIt.next();
                        merged.put(
                                patch.getKey(),
                                patch.getValue().isNull()
                                        ? null
                                        : patch.getValue().asText());
                    }
                }
            }
        }
        return merged;
    }

    private static List<String> extractReferencedHostClasses(final String value) {
        final List<String> classes = new ArrayList<>();
        final Matcher matcher = DESCRIPTOR_CLASS_PATTERN.matcher(value);
        while (matcher.find()) {
            classes.add(matcher.group(1));
        }
        if (!classes.isEmpty()) {
            return classes;
        }
        if (value.endsWith(".") || value.endsWith("/")) {
            return List.of();
        }
        if (value.startsWith("com.live2d.")
                || value.startsWith("com/live2d/")
                || value.startsWith("dev.turboism.")
                || value.startsWith("dev/turboism/")) {
            return List.of(normalizeInternalName(value));
        }
        return List.of();
    }

    private static List<String> readStringArray(final JsonNode node) {
        if (node == null || !node.isArray()) {
            return List.of();
        }
        final List<String> list = new ArrayList<>(node.size());
        for (JsonNode elem : node) {
            if (elem.isTextual()) {
                list.add(elem.asText());
            }
        }
        return list;
    }

    private static String normalizeInternalName(final String name) {
        return name.replace('.', '/');
    }

    private static boolean matchesVersionSpec(final String version, final String spec) {
        final int rangeIdx = spec.indexOf("..");
        if (rangeIdx < 0) {
            return version.equals(spec);
        }
        final String start = spec.substring(0, rangeIdx);
        final String end = spec.substring(rangeIdx + 2);
        return compareVersions(version, start) >= 0 && compareVersions(version, end) <= 0;
    }

    private static int compareVersions(final String left, final String right) {
        final String[] a = left.split("\\.");
        final String[] b = right.split("\\.");
        final int len = Math.max(a.length, b.length);
        for (int i = 0; i < len; i++) {
            final int ai = i < a.length ? Integer.parseInt(a[i]) : 0;
            final int bi = i < b.length ? Integer.parseInt(b[i]) : 0;
            if (ai != bi) {
                return Integer.compare(ai, bi);
            }
        }
        return 0;
    }

    private static void recordMissing(
            final Map<MissingKey, List<String>> missingByKey,
            final String tableName,
            final String entryKey,
            final String className,
            final String version) {
        missingByKey
                .computeIfAbsent(new MissingKey(tableName, entryKey, className), ignored -> new ArrayList<>())
                .add(version);
    }

    private record MissingKey(String tableName, String entryKey, String className) {}
}
