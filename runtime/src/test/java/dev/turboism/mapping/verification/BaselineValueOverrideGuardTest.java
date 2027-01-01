package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Static guard preventing unallowlisted {@code baselineValue(table, key)} or single-arg
 * {@code hostSymbol(id)} calls from targeting keys that have version-specific {@code values.overrides}.
 *
 * <p>Calling {@code baselineValue} or single-arg {@code hostSymbol} on a version-varying key silently
 * resolves the oldest baseline value (e.g. Cubism 5.0.00) instead of the active host version's value.
 */
final class BaselineValueOverrideGuardTest {

    private static final Path HOST_SYMBOLS_RESOURCE =
            Path.of("runtime/src/main/resources/dev/turboism/mapping/host-symbols.json");
    private static final Path TARGET_CLASSES_DIR =
            Path.of("runtime/src/main/resources/dev/turboism/adapter/cubism/target-classes");

    /**
     * Explicit, documented baseline-only lookups that intentionally target Cubism 5.0/5.1 baseline values.
     * Format: {@code "<repo-relative-path>|<table-or-host-symbols>#<key>"}.
     */
    private static final Set<String> ALLOWLIST = Set.of(
            "runtime/src/main/java/dev/turboism/adapter/cubism/optimization/deferred/DeferredGlErrorCheckTarget.java"
                    + "|optimization-render-host-names#errorOwner",
            "runtime/src/main/java/dev/turboism/adapter/cubism/optimization/triangulation/LazyTriangulationEdgePreparation.java"
                    + "|optimization-mesh-host-names#math");

    private static final Pattern STRING_CONST_PATTERN =
            Pattern.compile("\\bstatic\\s+final\\s+String\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*=\\s*\"([^\"]*)\"\\s*;");
    private static final Pattern BASELINE_VALUE_CALL =
            Pattern.compile("\\bbaselineValue\\s*\\(\\s*([^,()]+?)\\s*,\\s*([^,()]+?)\\s*\\)");
    private static final Pattern SINGLE_ARG_HOST_SYMBOL_CALL =
            Pattern.compile("\\bhostSymbol\\s*\\(\\s*([^,()]+?)\\s*\\)");

    @Test
    void noUnallowlistedBaselineValueOrSingleArgHostSymbolTargetsOverriddenKeys() throws IOException {
        final Path repoRoot = findRepoRoot();
        final Set<String> overriddenHostSymbols = loadOverriddenKeys(repoRoot.resolve(HOST_SYMBOLS_RESOURCE));
        final Map<String, Set<String>> overriddenTargetClassKeys =
                loadOverriddenTargetClassKeys(repoRoot.resolve(TARGET_CLASSES_DIR));

        final List<String> violations = new ArrayList<>();
        final Set<String> matchedAllowlist = new LinkedHashSet<>();

        for (final Path javaFile : findMainJavaFiles(repoRoot)) {
            final String relPath = repoRoot.relativize(javaFile).toString().replace('\\', '/');
            final String source = Files.readString(javaFile, StandardCharsets.UTF_8);
            final List<Finding> findings =
                    scanSource(relPath, source, overriddenTargetClassKeys, overriddenHostSymbols);
            for (final Finding finding : findings) {
                final String allowKey = finding.allowlistKey();
                if (ALLOWLIST.contains(allowKey)) {
                    matchedAllowlist.add(allowKey);
                } else {
                    violations.add(finding.describe());
                }
            }
        }

        assertTrue(
                violations.isEmpty(),
                "Unallowlisted baselineValue/single-arg hostSymbol call(s) targeting keys with values.overrides:\n  - "
                        + String.join("\n  - ", violations));

        final Set<String> staleAllowlist = new LinkedHashSet<>(ALLOWLIST);
        staleAllowlist.removeAll(matchedAllowlist);
        assertTrue(
                staleAllowlist.isEmpty(),
                "Stale allowlist entries in BaselineValueOverrideGuardTest (remove if no longer needed): "
                        + staleAllowlist);
    }

    @Test
    void scannerRejectsUnallowlistedBaselineValueAndSingleArgHostSymbolCalls() {
        final Map<String, Set<String>> overriddenTargetKeys =
                Map.of("optimization-host-names", Set.of("textureUploadPreparationTarget"));
        final Set<String> overriddenHostSymbols = Set.of("changingSymbol");

        final String sample = """
                class Sample {
                    private static final String TABLE = "optimization-host-names";
                    private static final String KEY = "textureUploadPreparationTarget";
                    private static final String SYM = "changingSymbol";
                    // TargetClassTable.baselineValue("optimization-host-names", "textureUploadPreparationTarget")
                    /* VersionedHostSymbolTable.hostSymbol("changingSymbol") */
                    String badLiteral = TargetClassTable.baselineValue("optimization-host-names", "textureUploadPreparationTarget");
                    String badConst = TargetClassTable.baselineValue(TABLE, KEY);
                    String badHostSymbol = VersionedHostSymbolTable.hostSymbol(SYM);
                    String okVersioned = VersionedHostSymbolTable.hostSymbol("5.3.05", SYM);
                    String okInvariant = TargetClassTable.baselineValue("optimization-host-names", "methodDescriptor");
                }
                """;

        final List<Finding> findings =
                scanSource("sample/Sample.java", sample, overriddenTargetKeys, overriddenHostSymbols);
        assertEquals(3, findings.size(), "Expected 3 violations, got: " + findings);
        assertEquals(
                "sample/Sample.java|optimization-host-names#textureUploadPreparationTarget",
                findings.get(0).allowlistKey());
        assertEquals(
                "sample/Sample.java|optimization-host-names#textureUploadPreparationTarget",
                findings.get(1).allowlistKey());
        assertEquals(
                "sample/Sample.java|host-symbols#changingSymbol",
                findings.get(2).allowlistKey());
    }

    private static List<Finding> scanSource(
            final String relPath,
            final String source,
            final Map<String, Set<String>> overriddenTargetClassKeys,
            final Set<String> overriddenHostSymbols) {
        final String stripped = stripCommentsPreservingStrings(source);
        final Map<String, String> constants = extractStringConstants(stripped);
        final List<Finding> findings = new ArrayList<>();

        final Matcher baselineMatcher = BASELINE_VALUE_CALL.matcher(stripped);
        while (baselineMatcher.find()) {
            final String table = resolveStringExpr(baselineMatcher.group(1), constants);
            final String key = resolveStringExpr(baselineMatcher.group(2), constants);
            if (table != null && key != null) {
                final Set<String> overridden = overriddenTargetClassKeys.get(table);
                if (overridden != null && overridden.contains(key)) {
                    findings.add(new Finding(relPath, table, key, "baselineValue(" + table + ", " + key + ")"));
                }
            }
        }

        final Matcher hostSymbolMatcher = SINGLE_ARG_HOST_SYMBOL_CALL.matcher(stripped);
        while (hostSymbolMatcher.find()) {
            final String arg = hostSymbolMatcher.group(1).trim();
            // Skip method declarations like `hostSymbol(final String id)`
            if (arg.contains(" ")) {
                continue;
            }
            final String id = resolveStringExpr(arg, constants);
            if (id != null && overriddenHostSymbols.contains(id)) {
                findings.add(new Finding(relPath, "host-symbols", id, "hostSymbol(" + id + ")"));
            }
        }

        return findings;
    }

    private static Map<String, String> extractStringConstants(final String strippedSource) {
        final Map<String, String> constants = new HashMap<>();
        final Matcher matcher = STRING_CONST_PATTERN.matcher(strippedSource);
        while (matcher.find()) {
            constants.put(matcher.group(1), matcher.group(2));
        }
        return constants;
    }

    private static String resolveStringExpr(final String rawExpr, final Map<String, String> constants) {
        final String expr = rawExpr.trim();
        if (expr.length() >= 2 && expr.startsWith("\"") && expr.endsWith("\"")) {
            return expr.substring(1, expr.length() - 1);
        }
        return constants.get(expr);
    }

    private static String stripCommentsPreservingStrings(final String source) {
        final StringBuilder out = new StringBuilder(source.length());
        final int len = source.length();
        boolean inString = false;
        boolean inChar = false;
        boolean inLineComment = false;
        boolean inBlockComment = false;
        for (int i = 0; i < len; i++) {
            final char c = source.charAt(i);
            final char next = i + 1 < len ? source.charAt(i + 1) : '\0';
            if (inLineComment) {
                if (c == '\n') {
                    inLineComment = false;
                    out.append(c);
                }
                continue;
            }
            if (inBlockComment) {
                if (c == '*' && next == '/') {
                    inBlockComment = false;
                    i++;
                } else if (c == '\n') {
                    out.append(c);
                }
                continue;
            }
            if (inString) {
                out.append(c);
                if (c == '\\' && i + 1 < len) {
                    out.append(next);
                    i++;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (inChar) {
                out.append(c);
                if (c == '\\' && i + 1 < len) {
                    out.append(next);
                    i++;
                } else if (c == '\'') {
                    inChar = false;
                }
                continue;
            }
            if (c == '/' && next == '/') {
                inLineComment = true;
                i++;
                continue;
            }
            if (c == '/' && next == '*') {
                inBlockComment = true;
                i++;
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == '\'') {
                inChar = true;
            }
            out.append(c);
        }
        return out.toString();
    }

    private static Map<String, Set<String>> loadOverriddenTargetClassKeys(final Path targetClassesDir)
            throws IOException {
        final Map<String, Set<String>> result = new LinkedHashMap<>();
        try (Stream<Path> files = Files.list(targetClassesDir)) {
            for (final Path file : files.sorted().toList()) {
                final String fileName = file.getFileName().toString();
                if (!fileName.endsWith(".json")) {
                    continue;
                }
                final String tableId = fileName.substring(0, fileName.length() - ".json".length());
                final Set<String> overridden = loadOverriddenKeys(file);
                if (!overridden.isEmpty()) {
                    result.put(tableId, overridden);
                }
            }
        }
        return result;
    }

    private static final ObjectMapper JSON = new ObjectMapper();

    private static Set<String> loadOverriddenKeys(final Path jsonFile) throws IOException {
        return loadOverriddenKeys(jsonFile, resolveMappingRoot(jsonFile), new LinkedHashSet<>());
    }

    private static Set<String> loadOverriddenKeys(final Path jsonFile, final Path mappingRoot, final Set<Path> visited)
            throws IOException {
        final Path normalized = jsonFile.toAbsolutePath().normalize();
        if (!visited.add(normalized)) {
            return Set.of();
        }
        final JsonNode root = JSON.readTree(Files.readString(normalized, StandardCharsets.UTF_8));
        final Set<String> keys = new LinkedHashSet<>();
        final JsonNode includesNode = root.get("includes");
        if (includesNode != null && includesNode.isArray() && mappingRoot != null) {
            for (final JsonNode inc : includesNode) {
                if (inc != null && inc.isTextual()) {
                    final Path incFile = mappingRoot.resolve(inc.asText()).normalize();
                    if (Files.isRegularFile(incFile)) {
                        keys.addAll(loadOverriddenKeys(incFile, mappingRoot, visited));
                    }
                }
            }
        }
        final JsonNode valuesNode = root.get("values");
        if (valuesNode == null || !valuesNode.isObject()) {
            return keys;
        }
        final JsonNode overridesNode = valuesNode.get("overrides");
        if (overridesNode == null || !overridesNode.isObject()) {
            return keys;
        }
        overridesNode.fields().forEachRemaining(entry -> {
            final JsonNode overrideValues = entry.getValue();
            if (overrideValues != null && overrideValues.isObject()) {
                overrideValues.fieldNames().forEachRemaining(keys::add);
            }
        });
        return keys;
    }

    private static Path resolveMappingRoot(final Path tableFile) {
        Path cur = tableFile.toAbsolutePath().normalize().getParent();
        while (cur != null) {
            if (Files.isRegularFile(cur.resolve("host-class-catalog.json"))) {
                return cur;
            }
            final Path candidate = cur.resolve("dev/turboism/mapping");
            if (Files.isRegularFile(candidate.resolve("host-class-catalog.json"))) {
                return candidate;
            }
            cur = cur.getParent();
        }
        return tableFile.toAbsolutePath().normalize().getParent();
    }

    private static List<Path> findMainJavaFiles(final Path repoRoot) throws IOException {
        final List<Path> files = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(repoRoot)) {
            walk.filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> {
                        final String norm = repoRoot.relativize(p).toString().replace('\\', '/');
                        return !norm.startsWith("build/")
                                && !norm.contains("/build/")
                                && norm.contains("/src/main/java/");
                    })
                    .sorted()
                    .forEach(files::add);
        }
        return files;
    }

    private static Path findRepoRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.exists(current.resolve("settings.gradle"))
                    || Files.exists(current.resolve("settings.gradle.kts"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException(
                "Could not locate repository root from " + Path.of("").toAbsolutePath());
    }

    private record Finding(String relPath, String table, String key, String call) {
        String allowlistKey() {
            return relPath + "|" + table + "#" + key;
        }

        String describe() {
            return relPath + " calls " + call + " (key '" + key + "' has values.overrides in " + table + ")";
        }
    }
}
