package dev.turboism.adapter.cubism.editor.bridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.adapter.cubism.model.WarpDeformerPrimitives;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class NativeWarpBezierBridgeTest {

    @TempDir
    Path tempDir;

    @Test
    void addExtensionForwardsExplicitIndexAndUsesDefaultMaskForAppend() throws Exception {
        final Path classesDir = compileSources(
                tempDir,
                List.of(
                        new SourceUnit("com/live2d/cubism/doc/model/extension/ACExtension.java", """
                                package com.live2d.cubism.doc.model.extension;
                                public abstract class ACExtension {}
                                """),
                        new SourceUnit("com/live2d/cubism/doc/model/ACParameterControllableSource.java", """
                                package com.live2d.cubism.doc.model;
                                import com.live2d.cubism.doc.model.extension.ACExtension;
                                import java.util.ArrayList;
                                import java.util.List;
                                public class ACParameterControllableSource {
                                    public final List<Object> extensions = new ArrayList<>();
                                    public final List<String> invocations = new ArrayList<>();
                                    private static void addExtension$default(
                                            ACParameterControllableSource self,
                                            ACExtension ext,
                                            int index,
                                            int mask,
                                            Object marker) {
                                        self.invocations.add(index + ":" + mask);
                                        int effectiveIndex = (mask & 2) != 0 ? -1 : index;
                                        if (effectiveIndex < 0 || effectiveIndex >= self.extensions.size()) {
                                            self.extensions.add(ext);
                                        } else {
                                            self.extensions.add(effectiveIndex, ext);
                                        }
                                    }
                                }
                                """),
                        new SourceUnit("com/live2d/cubism/doc/model/deformer/warp/CWarpDeformerSource.java", """
                                package com.live2d.cubism.doc.model.deformer.warp;
                                import com.live2d.cubism.doc.model.ACParameterControllableSource;
                                public final class CWarpDeformerSource extends ACParameterControllableSource {}
                                """),
                        new SourceUnit(
                                "com/live2d/cubism/doc/model/extension/warpBezier/CWarpDeformerBezierExtension.java",
                                """
                                        package com.live2d.cubism.doc.model.extension.warpBezier;
                                        import com.live2d.cubism.doc.model.deformer.warp.CWarpDeformerSource;
                                        import com.live2d.cubism.doc.model.extension.ACExtension;
                                        public final class CWarpDeformerBezierExtension extends ACExtension {
                                            public final int cols;
                                            public final int rows;
                                            public final int level;
                                            private CWarpDeformerBezierExtension(
                                                    CWarpDeformerSource owner, int cols, int rows, int level) {
                                                this.cols = cols;
                                                this.rows = rows;
                                                this.level = level;
                                            }
                                        }
                                        """)));

        try (URLClassLoader loader =
                new URLClassLoader(new URL[] {classesDir.toUri().toURL()}, null)) {
            final Class<?> warpClass =
                    Class.forName("com.live2d.cubism.doc.model.deformer.warp.CWarpDeformerSource", true, loader);
            final Object warpSource = warpClass.getConstructor().newInstance();
            final WarpDeformerPrimitives.BezierExtensionBridge bridge =
                    NativeWarpBezierBridge.bezierExtensionBridge(loader);
            assertNotNull(bridge);

            final Object first = bridge.createBezierExtension(warpSource, 2, 2, 2);
            final Object second = bridge.createBezierExtension(warpSource, 1, 1, 3);
            final Object insertedAtZero = bridge.createBezierExtension(warpSource, 3, 3, 2);
            final Object insertedAtOne = bridge.createBezierExtension(warpSource, 4, 4, 2);

            // Append (-1) uses default mask 2 -> effectiveIndex = -1 (appends to end).
            bridge.addExtension(warpSource, first, WarpDeformerPrimitives.APPEND_EXTENSION_INDEX);
            bridge.addExtension(warpSource, second, WarpDeformerPrimitives.APPEND_EXTENSION_INDEX);
            // Explicit index >= 0 uses mask 0 -> inserts at exact index on a non-empty list.
            bridge.addExtension(warpSource, insertedAtZero, 0);
            bridge.addExtension(warpSource, insertedAtOne, 1);

            final List<?> extensions =
                    (List<?>) warpClass.getField("extensions").get(warpSource);
            final List<?> invocations =
                    (List<?>) warpClass.getField("invocations").get(warpSource);

            assertEquals(List.of("0:2", "0:2", "0:0", "1:0"), invocations);
            assertEquals(4, extensions.size());
            assertSame(insertedAtZero, extensions.get(0));
            assertSame(insertedAtOne, extensions.get(1));
            assertSame(first, extensions.get(2));
            assertSame(second, extensions.get(3));

            assertThrows(IllegalArgumentException.class, () -> bridge.addExtension(warpSource, first, -2));
        }
    }

    private static Path compileSources(final Path root, final List<SourceUnit> units) throws IOException {
        final Path srcDir = root.resolve("src");
        final Path outDir = root.resolve("out");
        Files.createDirectories(outDir);
        final List<Path> files = new ArrayList<>();
        for (final SourceUnit unit : units) {
            final Path path = srcDir.resolve(unit.relativePath());
            Files.createDirectories(path.getParent());
            Files.writeString(path, unit.source(), StandardCharsets.UTF_8);
            files.add(path);
        }
        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "JDK compiler must be available");
        try (StandardJavaFileManager fileManager =
                compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            final boolean ok = compiler.getTask(
                            null,
                            fileManager,
                            null,
                            List.of("-d", outDir.toString()),
                            null,
                            fileManager.getJavaFileObjectsFromPaths(files))
                    .call();
            if (!ok) {
                throw new IllegalStateException("Compilation of fake Cubism host classes failed");
            }
        }
        return outDir;
    }

    private record SourceUnit(String relativePath, String source) {}
}
