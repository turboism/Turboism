package dev.turboism.adapter.cubism.temporarydeform;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

final class TemporaryDeformReflectionGuardTest {

    private static final Pattern RAW_REFLECTION = Pattern.compile(
            "Class\\.forName|\\.getMethod\\(|\\.getDeclaredMethod|\\.getMethods\\(|\\.getField\\(|\\.getDeclaredField|\\.getConstructor\\(");

    @Test
    void temporaryDeformAdaptersUseNoRawReflectionLookups() throws IOException {
        assertFalse(
                Files.exists(Path.of(
                        "src/main/java/dev/turboism/adapter/cubism/temporarydeform/TemporaryDeformHandleCache.java")),
                "TemporaryDeformHandleCache must remain consolidated into dev.turboism.core.reflect");

        for (final String file : new String[] {
            "src/main/java/dev/turboism/adapter/cubism/temporarydeform/NativeArtMeshTargetAdapter.java",
            "src/main/java/dev/turboism/adapter/cubism/temporarydeform/NativeRotationDeformerTargetAdapter.java",
            "src/main/java/dev/turboism/adapter/cubism/temporarydeform/TemporaryDeformCoordinator.java",
            "src/main/java/dev/turboism/adapter/cubism/temporarydeform/NativeTemporaryDeformToolDetailAdapter.java",
            "src/main/java/dev/turboism/adapter/cubism/temporarydeform/NativeTemporaryDeformHandlerAdapter.java",
            "src/main/java/dev/turboism/adapter/cubism/temporarydeform/NativeWarpDeformerTargetAdapter.java"
        }) {
            final Path path = Path.of(file);
            assertTrue(Files.isRegularFile(path), "missing adapter file: " + path.toAbsolutePath());
            final String source = Files.readString(path);
            assertFalse(
                    RAW_REFLECTION.matcher(source).find(),
                    () -> "raw reflection lookup found in " + path.getFileName());
        }
    }
}
