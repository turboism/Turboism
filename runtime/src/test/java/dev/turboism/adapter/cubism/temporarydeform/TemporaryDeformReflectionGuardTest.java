package dev.turboism.adapter.cubism.temporarydeform;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Guards that {@code adapter.cubism.temporarydeform} routes all reflection through {@code core.reflect}. */
final class TemporaryDeformReflectionGuardTest {

    private static final Pattern RAW_REFLECTION = Pattern.compile(
            "Class\\.forName|\\.getMethod\\(|\\.getDeclaredMethod|\\.getMethods\\(|\\.getDeclaredMethods\\("
                    + "|\\.getField\\(|\\.getDeclaredField|\\.getConstructor\\(|\\.getDeclaredConstructor\\(");

    @Test
    void temporaryDeformPackageUsesNoRawReflectionLookupsAndNoLocalHandleCache() throws IOException {
        final Path dir = Path.of("src/main/java/dev/turboism/adapter/cubism/temporarydeform");
        assertTrue(Files.isDirectory(dir), "missing temporarydeform package dir: " + dir.toAbsolutePath());
        assertFalse(
                Files.exists(dir.resolve("TemporaryDeformHandleCache.java")),
                "TemporaryDeformHandleCache.java must remain removed in favor of core.reflect.HostHandleBinder");
        final List<Path> javaFiles;
        try (Stream<Path> files = Files.list(dir)) {
            javaFiles = files.filter(path -> path.toString().endsWith(".java"))
                    .sorted()
                    .toList();
        }
        assertFalse(javaFiles.isEmpty(), "expected Java sources in temporarydeform package");
        for (final Path path : javaFiles) {
            final String source = Files.readString(path);
            assertFalse(
                    RAW_REFLECTION.matcher(source).find(),
                    () -> "raw reflection lookup found in " + path.getFileName());
        }
    }
}
