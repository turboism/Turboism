package dev.turboism.adapter.cubism.editor;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;
import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbolValues;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.bridge.NativeDeformerReparentBridge;
import dev.turboism.adapter.cubism.editor.bridge.NativeWarpBezierBridge;
import dev.turboism.adapter.cubism.editor.deformer.NativeSkinningBridge;
import dev.turboism.adapter.cubism.editor.model.NativeModelTemplateBridge;
import dev.turboism.adapter.cubism.editor.model.NativeModelTemplateResolver;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.skinning.SkinningService;
import dev.turboism.sdk.cubism.template.ModelTemplateService;
import java.io.IOException;
import java.lang.reflect.Field;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies per-{@link ClassLoader} cache isolation and steady-state cache hits across native editor bridges.
 */
final class NativeBridgeCachingAndIsolationTest {

    @TempDir
    Path tempDir;

    @Test
    void nativeDeformerReparentBridgeIsolatesCachedBindingsPerClassLoader() throws Exception {
        final String helperClassName = hostSymbol("helperClassName");
        final String singletonFieldName = hostSymbol("singletonFieldName");
        final String reparentMethodName = hostSymbol("reparentMethodName");
        final String helperPackage = helperClassName.substring(0, helperClassName.lastIndexOf('.'));
        final String helperSimpleName = helperClassName.substring(helperClassName.lastIndexOf('.') + 1);
        final String helperRelPath = helperClassName.replace('.', '/') + ".java";

        final Path classesDir = compileSources(
                tempDir.resolve("reparent"),
                List.of(
                        new SourceUnit("com/live2d/cubism/doc/model/CModel.java", """
                                package com.live2d.cubism.doc.model;
                                public final class CModel {}
                                """),
                        new SourceUnit("com/live2d/cubism/doc/model/ACParameterControllableSource.java", """
                                package com.live2d.cubism.doc.model;
                                public class ACParameterControllableSource {}
                                """),
                        new SourceUnit("com/live2d/type/CDeformerGuid.java", """
                                package com.live2d.type;
                                public final class CDeformerGuid {}
                                """),
                        new SourceUnit("com/live2d/undo/GroupUndo.java", """
                                package com.live2d.undo;
                                public final class GroupUndo {}
                                """),
                        new SourceUnit(helperRelPath, """
                                package %s;
                                import com.live2d.cubism.doc.model.ACParameterControllableSource;
                                import com.live2d.cubism.doc.model.CModel;
                                import com.live2d.type.CDeformerGuid;
                                import com.live2d.undo.GroupUndo;
                                public final class %s {
                                    public static final %s %s = new %s();
                                    public int callCount = 0;
                                    public Object lastModel;
                                    private void %s(
                                            CModel model,
                                            ACParameterControllableSource child,
                                            CDeformerGuid parent,
                                            GroupUndo undo,
                                            boolean a,
                                            boolean b) {
                                        callCount++;
                                        lastModel = model;
                                    }
                                }
                                """.formatted(
                                        helperPackage,
                                        helperSimpleName,
                                        helperSimpleName,
                                        singletonFieldName,
                                        helperSimpleName,
                                        reparentMethodName))));

        try (CountingUrlClassLoader loaderA = new CountingUrlClassLoader(classesDir);
                CountingUrlClassLoader loaderB = new CountingUrlClassLoader(classesDir)) {
            final Object modelA = Class.forName("com.live2d.cubism.doc.model.CModel", true, loaderA)
                    .getConstructor()
                    .newInstance();
            final Object childA = Class.forName(
                            "com.live2d.cubism.doc.model.ACParameterControllableSource", true, loaderA)
                    .getConstructor()
                    .newInstance();
            final Object guidA = Class.forName("com.live2d.type.CDeformerGuid", true, loaderA)
                    .getConstructor()
                    .newInstance();
            final Object undoA = Class.forName("com.live2d.undo.GroupUndo", true, loaderA)
                    .getConstructor()
                    .newInstance();

            final Object modelB = Class.forName("com.live2d.cubism.doc.model.CModel", true, loaderB)
                    .getConstructor()
                    .newInstance();
            final Object childB = Class.forName(
                            "com.live2d.cubism.doc.model.ACParameterControllableSource", true, loaderB)
                    .getConstructor()
                    .newInstance();
            final Object guidB = Class.forName("com.live2d.type.CDeformerGuid", true, loaderB)
                    .getConstructor()
                    .newInstance();
            final Object undoB = Class.forName("com.live2d.undo.GroupUndo", true, loaderB)
                    .getConstructor()
                    .newInstance();

            loaderA.resetCount();
            assertTrue(NativeDeformerReparentBridge.isAvailable(modelA, childA, guidA));
            assertTrue(NativeDeformerReparentBridge.reparentPreservingWorldSpace(modelA, childA, guidA, undoA));
            final int afterFirstA = loaderA.hostLoadCount();
            assertTrue(afterFirstA > 0, "First resolution on loaderA should load host classes");

            assertTrue(NativeDeformerReparentBridge.reparentPreservingWorldSpace(modelA, childA, guidA, undoA));
            assertEquals(afterFirstA, loaderA.hostLoadCount(), "Second call on loaderA must hit cached bridge");

            loaderB.resetCount();
            assertTrue(NativeDeformerReparentBridge.isAvailable(modelB, childB, guidB));
            assertTrue(NativeDeformerReparentBridge.reparentPreservingWorldSpace(modelB, childB, guidB, undoB));
            final int afterFirstB = loaderB.hostLoadCount();
            assertTrue(afterFirstB > 0, "First resolution on loaderB must resolve independently of loaderA");

            assertTrue(NativeDeformerReparentBridge.reparentPreservingWorldSpace(modelB, childB, guidB, undoB));
            assertEquals(afterFirstB, loaderB.hostLoadCount(), "Second call on loaderB must hit cached bridge");

            final Object singletonA = Class.forName(helperClassName, true, loaderA)
                    .getField(singletonFieldName)
                    .get(null);
            final Object singletonB = Class.forName(helperClassName, true, loaderB)
                    .getField(singletonFieldName)
                    .get(null);
            assertEquals(2, singletonA.getClass().getField("callCount").getInt(singletonA));
            assertSame(modelA, singletonA.getClass().getField("lastModel").get(singletonA));
            assertEquals(2, singletonB.getClass().getField("callCount").getInt(singletonB));
            assertSame(modelB, singletonB.getClass().getField("lastModel").get(singletonB));
        }
    }

    @Test
    void nativeWarpBezierBridgeIsolatesCachedBindingsPerClassLoader() throws Exception {
        final Path classesDir = compileSources(
                tempDir.resolve("warp-bezier"),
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
                                    public final List<Object> addedExtensions = new ArrayList<>();
                                    private static void addExtension$default(
                                            ACParameterControllableSource self,
                                            ACExtension ext,
                                            int index,
                                            int mask,
                                            Object marker) {
                                        self.addedExtensions.add(ext);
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

        try (CountingUrlClassLoader loaderA = new CountingUrlClassLoader(classesDir);
                CountingUrlClassLoader loaderB = new CountingUrlClassLoader(classesDir)) {
            final Object warpA = Class.forName(
                            "com.live2d.cubism.doc.model.deformer.warp.CWarpDeformerSource", true, loaderA)
                    .getConstructor()
                    .newInstance();
            final Object warpB = Class.forName(
                            "com.live2d.cubism.doc.model.deformer.warp.CWarpDeformerSource", true, loaderB)
                    .getConstructor()
                    .newInstance();

            loaderA.resetCount();
            NativeWarpBezierBridge.attachDefaultBezierExtensions(warpA, 4, 4);
            final int afterFirstA = loaderA.hostLoadCount();
            assertTrue(afterFirstA > 0, "First attach on loaderA should load host classes");

            NativeWarpBezierBridge.attachDefaultBezierExtensions(warpA, 6, 6);
            assertEquals(afterFirstA, loaderA.hostLoadCount(), "Second attach on loaderA must hit cached bridge");

            loaderB.resetCount();
            NativeWarpBezierBridge.attachDefaultBezierExtensions(warpB, 3, 3);
            final int afterFirstB = loaderB.hostLoadCount();
            assertTrue(afterFirstB > 0, "First attach on loaderB must resolve independently of loaderA");

            NativeWarpBezierBridge.attachDefaultBezierExtensions(warpB, 5, 5);
            assertEquals(afterFirstB, loaderB.hostLoadCount(), "Second attach on loaderB must hit cached bridge");

            final List<?> extA =
                    (List<?>) warpA.getClass().getField("addedExtensions").get(warpA);
            final List<?> extB =
                    (List<?>) warpB.getClass().getField("addedExtensions").get(warpB);
            assertEquals(4, extA.size(), "Two calls should attach 2+2 extensions on warpA");
            assertEquals(4, extB.size(), "Two calls should attach 2+2 extensions on warpB");
            assertSame(loaderA, extA.get(0).getClass().getClassLoader());
            assertSame(loaderB, extB.get(0).getClass().getClassLoader());
        }
    }

    @Test
    void nativeSkinningBridgeCachesOptionsAndContextHandlesPerClassLoader() throws Exception {
        final String instanceMethod = hostSymbol("nativeSkinningBridge.instance");
        final String optionsClass = hostSymbol("nativeSkinningBridge.options");
        final String algoEnumClass = hostSymbol("nativeSkinningBridge.optionsAlgorithmEnum");
        final String algoFieldName = hostSymbol("nativeSkinningBridge.optionsAlgorithmField");
        final String powerFieldName = hostSymbol("nativeSkinningBridge.optionsPowerField");
        final String optionsPkg = optionsClass.substring(0, optionsClass.lastIndexOf('.'));
        final String optionsSimple = optionsClass.substring(optionsClass.lastIndexOf('.') + 1);
        final String algoPkg = algoEnumClass.substring(0, algoEnumClass.lastIndexOf('.'));
        final String algoSimple = algoEnumClass.substring(algoEnumClass.lastIndexOf('.') + 1);

        final Path classesDir = compileSources(
                tempDir.resolve("skinning"),
                List.of(
                        new SourceUnit(algoEnumClass.replace('.', '/') + ".java", """
                                package %s;
                                public enum %s { DISTANCE, ROTATION }
                                """.formatted(algoPkg, algoSimple)),
                        new SourceUnit(optionsClass.replace('.', '/') + ".java", """
                                package %s;
                                import %s;
                                public final class %s {
                                    private %s %s;
                                    private float %s;
                                    public %s() {}
                                }
                                """.formatted(
                                        optionsPkg,
                                        algoEnumClass,
                                        optionsSimple,
                                        algoSimple,
                                        algoFieldName,
                                        powerFieldName,
                                        optionsSimple)),
                        new SourceUnit("com/live2d/cubism/CEAppCtrl.java", """
                                package com.live2d.cubism;
                                public final class CEAppCtrl {
                                    public static CEAppCtrl %s() { return null; }
                                }
                                """.formatted(instanceMethod))));

        try (CountingUrlClassLoader loader = new CountingUrlClassLoader(classesDir)) {
            final SkinningService.SkinningOptions opts =
                    new SkinningService.SkinningOptions(SkinningService.WeightAlgorithm.DISTANCE, 2.5f);

            loader.resetCount();
            final Object first = NativeSkinningBridge.buildNativeOptions(loader, opts);
            assertNotNull(first);
            final int loadsAfterFirst = loader.hostLoadCount();
            assertTrue(loadsAfterFirst > 0, "First buildNativeOptions should load native option classes");

            final Object second = NativeSkinningBridge.buildNativeOptions(loader, opts);
            assertNotNull(second);
            assertEquals(
                    loadsAfterFirst,
                    loader.hostLoadCount(),
                    "Repeated buildNativeOptions calls must hit cached handles");

            final Field algoField = second.getClass().getDeclaredField(algoFieldName);
            algoField.setAccessible(true);
            assertEquals("DISTANCE", ((Enum<?>) algoField.get(second)).name());
            final Field powerField = second.getClass().getDeclaredField(powerFieldName);
            powerField.setAccessible(true);
            assertEquals(2.5f, powerField.getFloat(second), 0.0001f);
        }
    }

    @Test
    void nativeModelTemplateResolverAndBridgeCacheDirectoriesListAndNoOpCallback() throws Exception {
        final String chooserViewClass =
                hostSymbolValues("chooserView").iterator().next();
        final String chooserPkg = chooserViewClass.substring(0, chooserViewClass.lastIndexOf('.'));
        final String chooserSimple = chooserViewClass.substring(chooserViewClass.lastIndexOf('.') + 1);
        final String instanceField = hostSymbol("instanceField");
        final String localDirMethod = hostSymbol("localDirectoryMethod");
        final String officialDirMethod = hostSymbol("officialDirectoryMethod");
        final String appInstanceMethod = hostSymbol("nativeSkinningBridge.instance");
        final Path localDir = tempDir.resolve("tpl-local");
        final Path officialDir = tempDir.resolve("tpl-official");
        Files.createDirectories(localDir);
        Files.createDirectories(officialDir);

        final Path classesDir = compileSources(
                tempDir.resolve("template"),
                List.of(
                        new SourceUnit("kotlin/jvm/functions/Function0.java", """
                                package kotlin.jvm.functions;
                                public interface Function0<R> {
                                    R invoke();
                                }
                                """),
                        new SourceUnit("com/live2d/cubism/CEAppCtrl.java", """
                                package com.live2d.cubism;
                                public final class CEAppCtrl {
                                    public static CEAppCtrl %s() { return null; }
                                }
                                """.formatted(appInstanceMethod)),
                        new SourceUnit(chooserViewClass.replace('.', '/') + ".java", """
                                package %s;
                                import java.io.File;
                                public final class %s {
                                    public static final Companion %s = new Companion();
                                    public static final class Companion {
                                        public File %s() { return new File("%s"); }
                                        public File %s() { return new File("%s"); }
                                    }
                                }
                                """.formatted(
                                        chooserPkg,
                                        chooserSimple,
                                        instanceField,
                                        localDirMethod,
                                        escapeJavaPath(localDir),
                                        officialDirMethod,
                                        escapeJavaPath(officialDir)))));

        try (CountingUrlClassLoader loader = new CountingUrlClassLoader(classesDir)) {
            loader.resetCount();
            final NativeModelTemplateResolver.ResolvedDirectories dirs1 =
                    NativeModelTemplateResolver.resolveDirectories(loader);
            final int afterFirstResolve = loader.hostLoadCount();
            assertTrue(afterFirstResolve > 0, "First resolveDirectories should load chooser view class");

            final NativeModelTemplateResolver.ResolvedDirectories dirs2 =
                    NativeModelTemplateResolver.resolveDirectories(loader);
            assertSame(dirs1, dirs2, "resolveDirectories must return cached handle for same ClassLoader");
            assertEquals(
                    afterFirstResolve,
                    loader.hostLoadCount(),
                    "Second resolveDirectories call must not re-load host classes");

            final EditorAuthoringTransactionCoordinator coordinator =
                    new EditorAuthoringTransactionCoordinator(new UnavailableStubHost());
            final EditorAuthoringWriter writer = write -> {
                throw new AssertionError("list must not invoke authoringWriter");
            };
            final NativeModelTemplateBridge bridge = new NativeModelTemplateBridge(loader, writer, coordinator);

            final AtomicReference<ModelTemplateService.TemplateCatalog> catalog1 = new AtomicReference<>();
            final AtomicReference<ModelTemplateService.TemplateCatalog> catalog2 = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> catalog1.set(bridge.list()));
            final int afterFirstList = loader.hostLoadCount();
            SwingUtilities.invokeAndWait(() -> catalog2.set(bridge.list()));
            assertEquals(
                    afterFirstList,
                    loader.hostLoadCount(),
                    "Repeated NativeModelTemplateBridge.list calls must hit cached directory/context handles");
            assertTrue(catalog1.get().available());
            assertTrue(catalog2.get().available());
        }
    }

    private static String escapeJavaPath(final Path path) {
        return path.toAbsolutePath().toString().replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static Path compileSources(final Path root, final List<SourceUnit> units) throws IOException {
        final Path srcRoot = root.resolve("src");
        final Path classesRoot = root.resolve("classes");
        Files.createDirectories(classesRoot);
        final List<Path> files = new ArrayList<>();
        for (final SourceUnit unit : units) {
            final Path file = srcRoot.resolve(unit.relativePath());
            Files.createDirectories(file.getParent());
            Files.writeString(file, unit.content(), StandardCharsets.UTF_8);
            files.add(file);
        }
        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "JDK compiler required for synthetic host fixtures");
        final List<String> args = new ArrayList<>();
        args.add("-d");
        args.add(classesRoot.toString());
        for (final Path file : files) {
            args.add(file.toString());
        }
        final int exitCode = compiler.run(null, null, null, args.toArray(String[]::new));
        assertEquals(0, exitCode, "Synthetic fixture compilation failed");
        return classesRoot;
    }

    private record SourceUnit(String relativePath, String content) {}

    private static final class CountingUrlClassLoader extends URLClassLoader {
        private final AtomicInteger hostLoads = new AtomicInteger();

        CountingUrlClassLoader(final Path classesDir) throws IOException {
            super(new URL[] {classesDir.toUri().toURL()}, null);
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            if (name.startsWith("com.live2d.") || name.startsWith("kotlin.")) {
                hostLoads.incrementAndGet();
            }
            return super.loadClass(name, resolve);
        }

        int hostLoadCount() {
            return hostLoads.get();
        }

        void resetCount() {
            hostLoads.set(0);
        }
    }

    private static final class UnavailableStubHost implements EditorAuthoringTransactionCoordinator.Host {
        @Override
        public boolean isCurrent(final EditorAuthoringTransactionCoordinator.Binding binding) {
            return false;
        }

        @Override
        public HistorySnapshot history(final EditorAuthoringTransactionCoordinator.Binding binding) {
            return HistorySnapshot.unavailable();
        }

        @Override
        public Object beginEdit(final EditorAuthoringTransactionCoordinator.Binding binding, final String label) {
            return new Object();
        }

        @Override
        public void endEdit(
                final EditorAuthoringTransactionCoordinator.Binding binding, final Object edit, final boolean abort) {}

        @Override
        public void undoEditGroup(final EditorAuthoringTransactionCoordinator.Binding binding, final Object edit) {}

        @Override
        public void refresh(
                final EditorAuthoringTransactionCoordinator.Binding binding,
                final Set<dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement> requirements) {}

        @Override
        public Optional<String> committedHistoryEntryId(
                final EditorAuthoringTransactionCoordinator.Binding binding,
                final HistorySnapshot before,
                final HistorySnapshot after,
                final String transactionId,
                final String label) {
            return Optional.empty();
        }

        @Override
        public String diagnosticId(final String code, final Throwable failure) {
            return "diag-" + code;
        }
    }
}
