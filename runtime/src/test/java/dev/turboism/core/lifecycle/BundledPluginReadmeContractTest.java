package dev.turboism.core.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

final class BundledPluginReadmeContractTest {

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
