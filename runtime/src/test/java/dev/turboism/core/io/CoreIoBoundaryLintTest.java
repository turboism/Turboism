package dev.turboism.core.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Source-level boundary lint preventing `:runtime` packages outside {@code dev.turboism.core.io}
 * from duplicating Wine {@code 0x1126} handling, {@code .corrupt.bak} preservation literals, or
 * {@code NOFOLLOW_LINKS} symlink-chain parent-walking loops, and keeping {@code dev.turboism.core.io}
 * free of imports on `:runtime` feature packages.
 */
class CoreIoBoundaryLintTest {

    private static final String CORE_IO_PREFIX = "dev/turboism/core/io/";
    private static final Pattern WINE_ERROR_PATTERN = Pattern.compile("(?i)0x1126");
    private static final Pattern CORRUPT_BAK_LITERAL = Pattern.compile("\"[^\"]*\\.corrupt\\.bak[^\"]*\"");
    private static final Pattern WHILE_LOOP_START = Pattern.compile("\\bwhile\\s*\\(");
    private static final Pattern FORBIDDEN_CORE_IO_IMPORT = Pattern.compile(
            "^\\s*import\\s+(?:static\\s+)?dev\\.turboism\\.(update|config|distribution|pluginmanagement|worktime|ui)\\.",
            Pattern.MULTILINE);
    private static final Set<String> IGNORED = Set.of();

    @Test
    void runtimeSourcesOutsideCoreIoDoNotDuplicateConfinedIoHelpers() throws IOException {
        final Path root = repositoryRoot();
        assertEquals(List.of(), inspectRoot(root.resolve("runtime/src/main/java")));
        assertEquals(List.of(), inspectRoot(root.resolve("core/io/src/main/java")));
    }

    @Test
    void detectsDuplicatedWine0x1126OutsideCoreIo(@TempDir final Path fixtureRoot) throws IOException {
        final Path offender = fixtureRoot.resolve("dev/turboism/example/LeakyHelper.java");
        Files.createDirectories(offender.getParent());
        Files.writeString(offender, """
                package dev.turboism.example;
                final class LeakyHelper {
                    static final String REASON = "Unknown error: 0x1126";
                }
                """);

        final List<String> violations = inspectRoot(fixtureRoot);
        assertFalse(violations.isEmpty());
        assertTrue(violations.stream().anyMatch(v -> v.contains("0x1126")));
    }

    @Test
    void detectsDuplicatedCorruptBakLiteralOutsideCoreIo(@TempDir final Path fixtureRoot) throws IOException {
        final Path offender = fixtureRoot.resolve("dev/turboism/example/StateStore.java");
        Files.createDirectories(offender.getParent());
        Files.writeString(offender, """
                package dev.turboism.example;
                final class StateStore {
                    static final String SUFFIX = ".corrupt.bak";
                }
                """);

        final List<String> violations = inspectRoot(fixtureRoot);
        assertFalse(violations.isEmpty());
        assertTrue(violations.stream().anyMatch(v -> v.contains(".corrupt.bak")));
    }

    @Test
    void detectsDuplicatedSymlinkWalkLoopOutsideCoreIo(@TempDir final Path fixtureRoot) throws IOException {
        final Path offender = fixtureRoot.resolve("dev/turboism/example/PathChecker.java");
        Files.createDirectories(offender.getParent());
        Files.writeString(offender, """
                package dev.turboism.example;
                import java.nio.file.Files;
                import java.nio.file.LinkOption;
                import java.nio.file.Path;
                final class PathChecker {
                    static void check(Path p) {
                        while (p != null) {
                            if (Files.exists(p, LinkOption.NOFOLLOW_LINKS) && Files.isSymbolicLink(p)) {
                                throw new IllegalStateException();
                            }
                            p = p.getParent();
                        }
                    }
                }
                """);

        final List<String> violations = inspectRoot(fixtureRoot);
        assertFalse(violations.isEmpty());
        assertTrue(violations.stream().anyMatch(v -> v.contains("symlink-chain")));
    }

    @Test
    void rejectsCoreIoImportingFeaturePackages(@TempDir final Path fixtureRoot) throws IOException {
        final Path offender = fixtureRoot.resolve("dev/turboism/core/io/BadDependency.java");
        Files.createDirectories(offender.getParent());
        Files.writeString(offender, """
                package dev.turboism.core.io;
                import dev.turboism.update.UpdateFileSupport;
                final class BadDependency {}
                """);

        final List<String> violations = inspectRoot(fixtureRoot);
        assertFalse(violations.isEmpty());
        assertTrue(violations.stream().anyMatch(v -> v.contains("feature package")));
    }

    static List<String> inspectRoot(final Path mainJavaRoot) throws IOException {
        final List<String> violations = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(mainJavaRoot)) {
            final List<Path> sources = paths.filter(path -> path.toString().endsWith(".java"))
                    .sorted()
                    .toList();
            for (final Path source : sources) {
                final String relative =
                        mainJavaRoot.relativize(source).toString().replace('\\', '/');
                if (IGNORED.contains(relative)) {
                    continue;
                }
                final String content = Files.readString(source, StandardCharsets.UTF_8);
                if (relative.startsWith(CORE_IO_PREFIX)) {
                    if (FORBIDDEN_CORE_IO_IMPORT.matcher(content).find()) {
                        violations.add(relative + ": dev.turboism.core.io must not import :runtime feature packages");
                    }
                    continue;
                }
                if (WINE_ERROR_PATTERN.matcher(content).find()) {
                    violations.add(relative + ": duplicated Wine 0x1126 check outside dev.turboism.core.io");
                }
                if (CORRUPT_BAK_LITERAL.matcher(content).find()) {
                    violations.add(relative + ": duplicated .corrupt.bak literal outside dev.turboism.core.io");
                }
                if (containsSymlinkWalkLoop(content)) {
                    violations.add(relative + ": duplicated symlink-chain walk loop outside dev.turboism.core.io");
                }
            }
        }
        return violations;
    }

    private static boolean containsSymlinkWalkLoop(final String source) {
        final Matcher matcher = WHILE_LOOP_START.matcher(source);
        while (matcher.find()) {
            int index = matcher.end() - 1;
            int parenDepth = 0;
            while (index < source.length()) {
                final char ch = source.charAt(index);
                if (ch == '(') {
                    parenDepth++;
                } else if (ch == ')') {
                    parenDepth--;
                    if (parenDepth == 0) {
                        index++;
                        break;
                    }
                }
                index++;
            }
            while (index < source.length() && Character.isWhitespace(source.charAt(index))) {
                index++;
            }
            if (index >= source.length() || source.charAt(index) != '{') {
                continue;
            }
            final int blockStart = index;
            int braceDepth = 0;
            int blockEnd = blockStart;
            for (int cursor = blockStart; cursor < source.length(); cursor++) {
                final char ch = source.charAt(cursor);
                if (ch == '{') {
                    braceDepth++;
                } else if (ch == '}') {
                    braceDepth--;
                    if (braceDepth == 0) {
                        blockEnd = cursor + 1;
                        break;
                    }
                }
            }
            final String loop = source.substring(matcher.start(), blockEnd);
            if (loop.contains("getParent()")
                    && loop.contains("isSymbolicLink")
                    && (loop.contains("NOFOLLOW_LINKS") || loop.contains("Files.isSymbolicLink"))) {
                return true;
            }
        }
        return false;
    }

    private static Path repositoryRoot() {
        Path current = Path.of("").toAbsolutePath().normalize();
        while (current != null) {
            if (Files.isDirectory(current.resolve("runtime/src/main/java"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("Could not locate repository root containing runtime/src/main/java");
    }
}
