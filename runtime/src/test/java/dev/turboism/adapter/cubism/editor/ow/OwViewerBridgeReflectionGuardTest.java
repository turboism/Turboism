package dev.turboism.adapter.cubism.editor.ow;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Guards that the {@code OWViewer} bridges keep every reflective member scan inside
 * {@link OwViewerMemberCache} instead of rescanning host metadata on the Swing EDT hot path.
 */
final class OwViewerBridgeReflectionGuardTest {

    private static final Path EDITOR_PACKAGE = Path.of("src/main/java/dev/turboism/adapter/cubism/editor/ow");

    private static final Pattern UNCACHED_SCAN = Pattern.compile("\\.getMethods\\(\\)"
            + "|\\.getDeclaredMethods\\(\\)"
            + "|\\.getDeclaredField\\("
            + "|\\.getDeclaredConstructors\\(\\)"
            + "|\\.getDeclaredConstructor\\(");

    private static final List<String> BRIDGE_SOURCES = List.of(
            "NativeExpressionPoseBridge.java",
            "NativeOwHitAreaBridge.java",
            "NativeOwModelSettingsBridge.java",
            "NativeOwMotionBridge.java",
            "NativeOwUserDataBridge.java",
            "NativeOwWindowController.java",
            "OwViewerSessionKernel.java");

    @Test
    void owViewerBridgesRouteEveryMemberScanThroughTheClassValueCache() throws IOException {
        assertTrue(Files.isDirectory(EDITOR_PACKAGE), "missing editor package dir: " + EDITOR_PACKAGE);
        for (final String file : BRIDGE_SOURCES) {
            final Path path = EDITOR_PACKAGE.resolve(file);
            assertTrue(Files.exists(path), "missing OWViewer bridge source: " + path);
            final String source = Files.readString(path);
            final Matcher scan = UNCACHED_SCAN.matcher(source);
            assertFalse(scan.find(), () -> "uncached member scan outside OwViewerMemberCache: " + file);
        }
    }

    @Test
    void memberCacheOwnsTheHostMetadataScans() throws IOException {
        final String facadeSource = Files.readString(EDITOR_PACKAGE.resolve("OwViewerMemberCache.java"));
        assertFalse(
                UNCACHED_SCAN.matcher(facadeSource).find(),
                "OwViewerMemberCache must delegate scans to dev.turboism.core.reflect");
        assertTrue(facadeSource.contains("HostHandleBinder."), "OwViewerMemberCache must delegate to HostHandleBinder");
        final Path coreReflectPackage = Path.of("src/main/java/dev/turboism/core/reflect");
        final String reflectHandlesSource = Files.readString(coreReflectPackage.resolve("HostHandleBinder.java"));
        final String typeCacheSource = Files.readString(coreReflectPackage.resolve("HostHandleTypeCache.java"));
        assertTrue(
                reflectHandlesSource.contains("HostHandleTypeCache."),
                "HostHandleBinder must delegate shared host metadata scans to HostHandleTypeCache");
        assertTrue(
                UNCACHED_SCAN.matcher(typeCacheSource).find(),
                "HostHandleTypeCache must own the shared host metadata scans");
    }
}
