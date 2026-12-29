package dev.turboism.core.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

final class BundledPluginReadmeContractTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final List<String> PLUGIN_README_FILENAMES =
            List.of("README.md", "README_zh.md", "README_ja.md", "README_ko.md");
    private static final Path PLUGIN_DESCRIPTOR_REL_PATH = Path.of("src/main/resources/META-INF/turboism/plugin.json");
    private static final Path PERMISSION_IDS_REL_PATH =
            Path.of("sdk/src/main/resources/dev/turboism/sdk/permission/permission-ids.txt");
    private static final Pattern COMPAT_BLOCK =
            Pattern.compile("<!--\\s*compatibility:begin\\s*-->.*?<!--\\s*compatibility:end\\s*-->", Pattern.DOTALL);
    private static final Pattern CHANGELOG_SECTION = Pattern.compile(
            "(?m)^##\\s+(?:Changelog|更新日志|变更日志|変更履歴|변경\\s*(?:이력|기록|로그|내역)).*?(?=^##\\s+|\\z)", Pattern.DOTALL);
    private static final Pattern PERMISSIONS_SECTION =
            Pattern.compile("(?im)^##\\s+[^\\n]*(?:Permissions|权限|權限|権限|권한)[^\\n]*$.*?(?=^##\\s+|\\z)", Pattern.DOTALL);
    private static final Pattern FENCED_CODE = Pattern.compile("```.*?```", Pattern.DOTALL);
    private static final Pattern PERMISSION_TOKEN = Pattern.compile("`(turboism\\.[a-z0-9]+(?:\\.[a-z0-9-]+)+)`");

    private static final List<ReadmeSpec> READMES = List.of(
            new ReadmeSpec(
                    "README.md",
                    "### First-Party Plugins",
                    "### GraalVM",
                    Pattern.compile("\\*\\*(\\d+) first-party plugins\\*\\*")),
            new ReadmeSpec(
                    "docs/en/README.md",
                    "### First-Party Plugins",
                    "### GraalVM",
                    Pattern.compile("\\*\\*(\\d+) first-party plugins\\*\\*")),
            new ReadmeSpec(
                    "docs/zh/README.md", "### 第一方插件", "### GraalVM", Pattern.compile("\\*\\*(\\d+) 个第一方插件\\*\\*")),
            new ReadmeSpec(
                    "docs/ja/README.md",
                    "### ファーストパーティプラグイン",
                    "### GraalVM",
                    Pattern.compile("\\*\\*(\\d+) 個のファーストパーティプラグイン\\*\\*")),
            new ReadmeSpec(
                    "docs/ko/README.md",
                    "### 퍼스트파티 플러그인",
                    "### GraalVM",
                    Pattern.compile("\\*\\*퍼스트파티 플러그인 (\\d+)개\\*\\*")));

    private static final Pattern CODE_SPAN = Pattern.compile("`([^`]+)`");

    @Test
    void allReadmesMatchReleasePluginsRosterAndCount() throws Exception {
        final Path root = locateRepoRoot();
        final Set<String> expectedPlugins =
                Files.readAllLines(root.resolve("packaging/release-plugins.txt"), StandardCharsets.UTF_8).stream()
                        .map(String::strip)
                        .filter(line -> !line.isEmpty())
                        .map(line -> line.substring(line.lastIndexOf(':') + 1))
                        .collect(Collectors.toCollection(LinkedHashSet::new));

        for (final ReadmeSpec spec : READMES) {
            final String content = Files.readString(root.resolve(spec.relativePath()), StandardCharsets.UTF_8);
            final int start = content.indexOf(spec.sectionStart());
            final int end = content.indexOf(spec.sectionEnd(), start);
            assertTrue(start >= 0 && end > start, spec.relativePath() + ": missing First-Party Plugins section");

            final String section = content.substring(start, end);
            final Matcher countMatcher = spec.countPattern().matcher(section);
            assertTrue(countMatcher.find(), spec.relativePath() + ": missing declared first-party plugin count");
            final int declaredCount = Integer.parseInt(countMatcher.group(1));
            assertEquals(
                    expectedPlugins.size(),
                    declaredCount,
                    spec.relativePath() + ": declared bundled plugin count drifted from packaging/release-plugins.txt");

            final Set<String> documentedPlugins = new LinkedHashSet<>();
            for (final String rawLine : section.lines().toList()) {
                final String line = rawLine.strip();
                if (!line.startsWith("|") || line.startsWith("| ---") || !line.contains("`")) {
                    continue;
                }
                final String[] columns = line.split("\\|");
                if (columns.length < 3) {
                    continue;
                }
                final String pluginColumn = columns[2];
                final Matcher codeMatcher = CODE_SPAN.matcher(pluginColumn);
                while (codeMatcher.find()) {
                    final String pluginId = codeMatcher.group(1).strip();
                    assertTrue(
                            documentedPlugins.add(pluginId),
                            spec.relativePath() + ": duplicate bundled plugin entry `" + pluginId + "`");
                }
            }

            assertEquals(
                    expectedPlugins,
                    documentedPlugins,
                    spec.relativePath() + ": bundled plugin table drifted from packaging/release-plugins.txt");
        }
    }

    @Test
    void allFirstPartyPluginReadmesMatchManifestPermissionsAndInterface() throws Exception {
        final Path root = locateRepoRoot();
        final Set<String> knownPermissions = loadKnownPermissionIds(root);
        final Path pluginsDir = root.resolve("plugins");
        final List<Path> pluginModules;
        try (Stream<Path> stream = Files.list(pluginsDir)) {
            pluginModules = stream.filter(Files::isDirectory)
                    .filter(dir -> Files.isRegularFile(dir.resolve(PLUGIN_DESCRIPTOR_REL_PATH)))
                    .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                    .toList();
        }
        assertTrue(!pluginModules.isEmpty(), "Expected at least one first-party plugin module under plugins/");

        final List<String> violations = new ArrayList<>();
        for (final Path moduleDir : pluginModules) {
            final JsonNode descriptor = JSON.readTree(
                    Files.readString(moduleDir.resolve(PLUGIN_DESCRIPTOR_REL_PATH), StandardCharsets.UTF_8));
            final Set<String> expectedPermissions = new TreeSet<>();
            final JsonNode permissionsNode = descriptor.path("permissions");
            if (permissionsNode.isArray()) {
                for (final JsonNode permission : permissionsNode) {
                    final String id = permission.path("id").asText("").strip();
                    if (!id.isEmpty()) {
                        expectedPermissions.add(id);
                    }
                }
            }
            final String expectedUi =
                    descriptor.path("environment").path("ui").asText("").strip();
            assertTrue(
                    !expectedUi.isEmpty(),
                    "plugins/" + moduleDir.getFileName() + ": plugin.json is missing environment.ui");

            for (final String readmeName : PLUGIN_README_FILENAMES) {
                final Path readmePath = moduleDir.resolve(readmeName);
                final boolean isPrimary = "README.md".equals(readmeName);
                final String displayPath = "plugins/" + moduleDir.getFileName() + "/" + readmeName;
                if (!Files.isRegularFile(readmePath)) {
                    if (isPrimary) {
                        violations.add(displayPath + ": primary README.md is missing");
                    }
                    continue;
                }
                final String readmeText = Files.readString(readmePath, StandardCharsets.UTF_8);
                violations.addAll(validatePluginReadme(
                        displayPath, readmeText, expectedPermissions, expectedUi, isPrimary, knownPermissions));
            }
        }

        assertTrue(
                violations.isEmpty(),
                "Plugin README manifest contract violations:\n- " + String.join("\n- ", violations));
    }

    @Test
    void validatePluginReadmeRejectsMissingRequiredPermission() {
        final Set<String> known = Set.of("turboism.file.read", "turboism.event.subscribe");
        final Set<String> expected = Set.of("turboism.file.read", "turboism.event.subscribe");

        final String englishMissing = """
                ---
                interface: swing
                ---

                # Demo

                ## Permissions

                | Permission | Scope | Why |
                |---|---|---|
                | `turboism.event.subscribe` | `application` | Subscribes to events. |
                """;
        final List<String> enErrors =
                validatePluginReadme("plugins/demo/README.md", englishMissing, expected, "swing", true, known);
        assertTrue(
                enErrors.stream()
                        .anyMatch(e -> e.contains("plugins/demo/README.md")
                                && e.contains("missing required permissions")
                                && e.contains("turboism.file.read")),
                "Expected missing permission error, got: " + enErrors);

        final String zhMissing = """
                ---
                interface: swing
                ---

                # 演示插件

                ## 权限

                | 权限 | 范围 | 请求原因 |
                |---|---|---|
                | `turboism.event.subscribe` | `application` | 订阅事件。 |
                """;
        final List<String> zhErrors =
                validatePluginReadme("plugins/demo/README_zh.md", zhMissing, expected, "swing", false, known);
        assertTrue(
                zhErrors.stream()
                        .anyMatch(e -> e.contains("plugins/demo/README_zh.md")
                                && e.contains("missing required permissions")
                                && e.contains("turboism.file.read")),
                "Expected localized missing permission error, got: " + zhErrors);
    }

    @Test
    void validatePluginReadmeRejectsUndeclaredGhostPermission() {
        final Set<String> known = Set.of("turboism.file.read", "turboism.file.write", "turboism.event.subscribe");
        final Set<String> expected = Set.of("turboism.event.subscribe");

        final String ghostReadme = """
                ---
                interface: none
                ---

                # Demo

                ## Permissions

                | Permission | Scope | Why |
                |---|---|---|
                | `turboism.event.subscribe` | `application` | Subscribes. |
                | `turboism.file.write` | `application` | Ghost permission. |
                """;
        final List<String> errors =
                validatePluginReadme("plugins/demo/README.md", ghostReadme, expected, "none", true, known);
        assertTrue(
                errors.stream()
                        .anyMatch(e -> e.contains("plugins/demo/README.md")
                                && e.contains("undeclared permissions")
                                && e.contains("turboism.file.write")),
                "Expected ghost permission error, got: " + errors);
    }

    @Test
    void validatePluginReadmeRejectsMismatchedInterfaceFrontMatter() {
        final Set<String> known = Set.of("turboism.event.subscribe");
        final Set<String> expected = Set.of("turboism.event.subscribe");

        final String mismatchedZh = """
                ---
                interface: none
                ---

                # 演示插件

                ## 权限

                - `turboism.event.subscribe`：订阅事件。
                """;
        final List<String> errors =
                validatePluginReadme("plugins/demo/README_zh.md", mismatchedZh, expected, "swing", false, known);
        assertTrue(
                errors.stream()
                        .anyMatch(e -> e.contains("plugins/demo/README_zh.md")
                                && e.contains("front matter interface='none'")
                                && e.contains("expected 'swing'")),
                "Expected interface mismatch error, got: " + errors);
    }

    @Test
    void validatePluginReadmeIgnoresChangelogPermissionsAndAllowsRenamedHeadings() {
        final Set<String> known = Set.of("turboism.event.subscribe", "turboism.file.write");
        final Set<String> expected = Set.of("turboism.event.subscribe");

        final String renamedWithChangelog = """
                ---
                interface: panel
                ---

                # 演示插件

                ## 安全与访问范围

                - `turboism.event.subscribe`：订阅事件。

                ## 更新日志

                ### 0.68.2

                - 移除了历史权限 `turboism.file.write`。
                """;
        final List<String> errors = validatePluginReadme(
                "plugins/demo/README_zh.md", renamedWithChangelog, expected, "panel", false, known);
        assertEquals(List.of(), errors);
    }

    static List<String> validatePluginReadme(
            final String displayPath,
            final String readmeText,
            final Set<String> expectedPermissions,
            final String expectedUi,
            final boolean requireInterfaceFrontMatter,
            final Set<String> knownPermissions) {
        final List<String> errors = new ArrayList<>();
        final Map<String, String> frontMatter = parseFrontMatter(readmeText);
        if (frontMatter.containsKey("interface")) {
            final String actualUi = frontMatter.get("interface");
            if (!expectedUi.equals(actualUi)) {
                errors.add(displayPath + ": front matter interface='" + actualUi + "'; expected '" + expectedUi + "'");
            }
        } else if (requireInterfaceFrontMatter) {
            errors.add(displayPath + ": missing front matter interface; expected '" + expectedUi + "'");
        }

        final Set<String> documented = extractDocumentedPermissions(readmeText, expectedPermissions, knownPermissions);
        final Set<String> missing = new TreeSet<>(expectedPermissions);
        missing.removeAll(documented);
        if (!missing.isEmpty()) {
            errors.add(displayPath + ": missing required permissions: " + String.join(", ", missing));
        }
        final Set<String> extra = new TreeSet<>(documented);
        extra.removeAll(expectedPermissions);
        if (!extra.isEmpty()) {
            errors.add(displayPath + ": undeclared permissions listed: " + String.join(", ", extra));
        }
        return errors;
    }

    private static Set<String> extractDocumentedPermissions(
            final String readmeText, final Set<String> expectedPermissions, final Set<String> knownPermissions) {
        final String withoutFrontMatter = stripFrontMatter(readmeText);
        final String withoutCompat = COMPAT_BLOCK.matcher(withoutFrontMatter).replaceAll("");
        final String withoutChangelog = CHANGELOG_SECTION.matcher(withoutCompat).replaceAll("");
        final String withoutFenced = FENCED_CODE.matcher(withoutChangelog).replaceAll("");

        final Matcher sectionMatcher = PERMISSIONS_SECTION.matcher(withoutFenced);
        final Set<String> extracted = new TreeSet<>();
        boolean foundPermissionsSection = false;
        while (sectionMatcher.find()) {
            foundPermissionsSection = true;
            final Matcher tokenMatcher = PERMISSION_TOKEN.matcher(sectionMatcher.group());
            while (tokenMatcher.find()) {
                extracted.add(tokenMatcher.group(1));
            }
        }
        if (foundPermissionsSection) {
            return extracted;
        }
        final Matcher fallbackMatcher = PERMISSION_TOKEN.matcher(withoutFenced);
        while (fallbackMatcher.find()) {
            final String token = fallbackMatcher.group(1);
            if (knownPermissions.contains(token) || expectedPermissions.contains(token)) {
                extracted.add(token);
            }
        }
        return extracted;
    }

    private static Map<String, String> parseFrontMatter(final String text) {
        final List<String> lines = text.lines().toList();
        if (lines.isEmpty() || !"---".equals(lines.get(0))) {
            return Map.of();
        }
        final Map<String, String> values = new LinkedHashMap<>();
        for (int i = 1; i < lines.size(); i++) {
            final String line = lines.get(i);
            if ("---".equals(line)) {
                return values;
            }
            final String trimmed = line.strip();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            final int colon = line.indexOf(':');
            if (colon <= 0) {
                continue;
            }
            final String key = line.substring(0, colon).strip();
            String value = line.substring(colon + 1).strip();
            if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                value = value.substring(1, value.length() - 1);
            }
            values.put(key, value);
        }
        return Map.of();
    }

    private static String stripFrontMatter(final String text) {
        final List<String> lines = text.lines().toList();
        if (lines.isEmpty() || !"---".equals(lines.get(0))) {
            return text;
        }
        for (int i = 1; i < lines.size(); i++) {
            if ("---".equals(lines.get(i))) {
                return String.join("\n", lines.subList(i + 1, lines.size()));
            }
        }
        return text;
    }

    private static Set<String> loadKnownPermissionIds(final Path root) throws Exception {
        return Files.readAllLines(root.resolve(PERMISSION_IDS_REL_PATH), StandardCharsets.UTF_8).stream()
                .map(String::strip)
                .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static Path locateRepoRoot() {
        Path root = Path.of("").toAbsolutePath().normalize();
        while (root != null && !Files.isRegularFile(root.resolve("settings.gradle.kts"))) {
            root = root.getParent();
        }
        assertNotNull(root, "Could not locate Turboism repository root (settings.gradle.kts)");
        return root;
    }

    private record ReadmeSpec(String relativePath, String sectionStart, String sectionEnd, Pattern countPattern) {}
}
