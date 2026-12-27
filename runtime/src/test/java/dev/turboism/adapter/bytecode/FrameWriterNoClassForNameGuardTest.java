package dev.turboism.adapter.bytecode;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Static architecture guard enforcing that production bytecode transformers in {@code :runtime}
 * and {@code :bootstrap} never use {@link Class#forName}-based frame computation or bypass
 * {@link AdapterBytecode} to instantiate ASM's default {@link org.objectweb.asm.ClassWriter}.
 */
final class FrameWriterNoClassForNameGuardTest {

    private static final String CANONICAL_FACTORY = "runtime/dev/turboism/adapter/bytecode/AdapterBytecode.java";

    private static final Pattern NEW_CLASS_WRITER = Pattern.compile("\\bnew\\s+ClassWriter\\s*\\(");
    private static final Pattern EXTENDS_CLASS_WRITER = Pattern.compile("\\bextends\\s+ClassWriter\\b");
    private static final Pattern CLASS_FOR_NAME = Pattern.compile("\\bClass\\s*\\.\\s*forName\\s*\\(");
    private static final Pattern GET_COMMON_SUPER_CLASS = Pattern.compile("\\bgetCommonSuperClass\\s*\\([^)]*\\)");
    private static final Pattern CLASSLOADER_FRAME_MODE =
            Pattern.compile("\\bFrameWriterMode\\s*\\.\\s*CLASSLOADER\\b");

    private static final Pattern BLOCK_COMMENT = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);
    private static final Pattern LINE_COMMENT = Pattern.compile("//[^\\r\\n]*");

    @Test
    void runtimeAndBootstrapProductionCodeNeverUsesClassForNameFrameComputation() throws IOException {
        final Path runtimeRoot = resolveSourceRoot("src/main/java", "runtime/src/main/java");
        final Path bootstrapRoot = resolveSourceRoot("../bootstrap/src/main/java", "bootstrap/src/main/java");

        assertTrue(Files.isDirectory(runtimeRoot), "Runtime source directory must exist: " + runtimeRoot);
        assertTrue(Files.isDirectory(bootstrapRoot), "Bootstrap source directory must exist: " + bootstrapRoot);

        final List<String> violations = new ArrayList<>();
        scanModule(runtimeRoot, "runtime", violations);
        scanModule(bootstrapRoot, "bootstrap", violations);

        assertTrue(
                violations.isEmpty(),
                "Load-time bytecode transformers must use AdapterBytecode's resource-based frame writers "
                        + "and must never invoke Class.forName during frame computation:\n  "
                        + String.join("\n  ", violations));
    }

    @Test
    void guardStablyFailsWhenClassForNameOrRawClassWriterIsIntroduced() {
        final List<String> factoryForName = findViolations(
                CANONICAL_FACTORY,
                "class AdapterBytecode { String commonSuperClass() { return Class.forName(\"a\").getName(); } }");
        assertFalse(factoryForName.isEmpty(), "AdapterBytecode calling Class.forName must fail the guard");

        final List<String> rawWriterInTransformer = findViolations(
                "runtime/dev/turboism/adapter/cubism/ExampleTransformer.java",
                "class ExampleTransformer { void run() { new ClassWriter(ClassWriter.COMPUTE_FRAMES); } }");
        assertFalse(
                rawWriterInTransformer.isEmpty(),
                "Direct new ClassWriter(...) outside AdapterBytecode must fail the guard");

        final List<String> bootstrapSubclass = findViolations(
                "bootstrap/dev/turboism/bootstrap/ExampleWriter.java",
                "class ExampleWriter extends ClassWriter { protected String getCommonSuperClass(String a, String b) { "
                        + "return Class.forName(a).getName(); } }");
        assertFalse(
                bootstrapSubclass.isEmpty(),
                "Extending ClassWriter or calling Class.forName in getCommonSuperClass must fail the guard");

        final List<String> legacyMode = findViolations(
                "runtime/dev/turboism/adapter/cubism/LegacyPatcher.java",
                "class LegacyPatcher { Object m = FrameWriterMode.CLASSLOADER; }");
        assertFalse(legacyMode.isEmpty(), "FrameWriterMode.CLASSLOADER reference must fail the guard");
    }

    private static Path resolveSourceRoot(final String moduleRelative, final String repoRelative) {
        final Path modulePath = Paths.get(moduleRelative).toAbsolutePath().normalize();
        if (Files.isDirectory(modulePath)) {
            return modulePath;
        }
        return Paths.get(repoRelative).toAbsolutePath().normalize();
    }

    private static void scanModule(final Path sourceRoot, final String moduleLabel, final List<String> violations)
            throws IOException {
        final List<Path> javaFiles;
        try (Stream<Path> walk = Files.walk(sourceRoot)) {
            javaFiles =
                    walk.filter(p -> p.toString().endsWith(".java")).sorted().toList();
        }
        for (final Path file : javaFiles) {
            final String rel =
                    moduleLabel + "/" + sourceRoot.relativize(file).toString().replace('\\', '/');
            final String source = Files.readString(file, StandardCharsets.UTF_8);
            violations.addAll(findViolations(rel, source));
        }
    }

    static List<String> findViolations(final String relPath, final String rawSource) {
        final String content = stripComments(rawSource);
        final List<String> hits = new ArrayList<>();

        if (CANONICAL_FACTORY.equals(relPath)) {
            collectMatches(
                    relPath,
                    content,
                    CLASS_FOR_NAME,
                    "AdapterBytecode must not call Class.forName during frame computation",
                    hits);
        } else {
            collectMatches(
                    relPath,
                    content,
                    NEW_CLASS_WRITER,
                    "must construct ClassWriter through AdapterBytecode instead of new ClassWriter(...)",
                    hits);
            collectMatches(
                    relPath,
                    content,
                    EXTENDS_CLASS_WRITER,
                    "must not subclass ClassWriter outside AdapterBytecode",
                    hits);
            if (GET_COMMON_SUPER_CLASS.matcher(content).find()) {
                collectMatches(
                        relPath,
                        content,
                        CLASS_FOR_NAME,
                        "must not call Class.forName in a file overriding getCommonSuperClass",
                        hits);
            }
        }

        collectMatches(
                relPath,
                content,
                CLASSLOADER_FRAME_MODE,
                "must not reference removed FrameWriterMode.CLASSLOADER",
                hits);

        return hits;
    }

    private static void collectMatches(
            final String relPath,
            final String content,
            final Pattern pattern,
            final String reason,
            final List<String> hits) {
        final Matcher matcher = pattern.matcher(content);
        while (matcher.find()) {
            final int line = countLines(content, matcher.start());
            hits.add(relPath + ":" + line + " " + reason);
        }
    }

    private static String stripComments(final String source) {
        final String withoutBlock = BLOCK_COMMENT.matcher(source).replaceAll(match -> {
            final String text = match.group();
            final StringBuilder newlines = new StringBuilder();
            for (int i = 0; i < text.length(); i++) {
                if (text.charAt(i) == '\n') {
                    newlines.append('\n');
                }
            }
            return newlines.toString();
        });
        return LINE_COMMENT.matcher(withoutBlock).replaceAll("");
    }

    private static int countLines(final String text, final int offset) {
        int line = 1;
        for (int i = 0; i < offset && i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                line++;
            }
        }
        return line;
    }
}
