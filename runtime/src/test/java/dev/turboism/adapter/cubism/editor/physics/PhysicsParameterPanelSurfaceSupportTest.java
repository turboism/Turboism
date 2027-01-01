package dev.turboism.adapter.cubism.editor.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.PanelEventBridge;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.tools.FileObject;
import javax.tools.ForwardingJavaFileManager;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;

final class PhysicsParameterPanelSurfaceSupportTest {

    @Test
    void clearTopSlotOnEdtRemovesMatchingTopAndIgnoresMismatchedOrNullTargets() {
        final FakeBorderPane borderPane = new FakeBorderPane();
        final Object expectedRoot = new Object();
        final Object otherRoot = new Object();
        borderPane.setTop(expectedRoot);

        PhysicsParameterPanelSurfaceSupport.clearTopSlotOnEdt(null, expectedRoot, "remove failed");
        PhysicsParameterPanelSurfaceSupport.clearTopSlotOnEdt(borderPane, null, "remove failed");
        PhysicsParameterPanelSurfaceSupport.clearTopSlotOnEdt(borderPane, otherRoot, "remove failed");
        assertSame(expectedRoot, borderPane.getTop(), "mismatched root must not clear border pane top");
        assertEquals(0, borderPane.revalidateCount.get());
        assertEquals(0, borderPane.repaintCount.get());

        PhysicsParameterPanelSurfaceSupport.clearTopSlotOnEdt(borderPane, expectedRoot, "remove failed");
        assertNull(borderPane.getTop(), "matching root must clear border pane top");
        assertEquals(1, borderPane.revalidateCount.get());
        assertEquals(1, borderPane.repaintCount.get());
    }

    @Test
    void clearTopSlotOnEdtSwallowsNonFatalFailureAndRethrowsFatalError() {
        final Object root = new Object();
        final FailingBorderPane nonFatalPane = new FailingBorderPane(root, new IllegalStateException("boom"));
        PhysicsParameterPanelSurfaceSupport.clearTopSlotOnEdt(nonFatalPane, root, "remove failed");

        final FailingBorderPane fatalPane = new FailingBorderPane(root, new OutOfMemoryError("oom"));
        assertThrows(
                OutOfMemoryError.class,
                () -> PhysicsParameterPanelSurfaceSupport.clearTopSlotOnEdt(fatalPane, root, "remove failed"));
    }

    @Test
    void refreshGuardThrottlesRepeatedNonFatalFailuresResetsOnSuccessAndRethrowsFatalErrors() {
        final PhysicsParameterPanelSurfaceSupport support = new PhysicsParameterPanelSurfaceSupport();
        final PhysicsParameterPanelSurfaceSupport.RefreshGuard guard = support.refreshGuard();
        final AtomicInteger invocations = new AtomicInteger();

        support.runSafely(() -> true, invocations::incrementAndGet, "refresh failed");
        assertEquals(0, invocations.get(), "skipCondition=true must bypass action");
        assertFalse(guard.isFailureReported());

        support.runSafely(
                () -> false,
                () -> {
                    invocations.incrementAndGet();
                    throw new IllegalStateException("first failure");
                },
                "refresh failed");
        assertEquals(1, invocations.get());
        assertTrue(guard.isFailureReported(), "first non-fatal failure must mark failureReported");

        support.runSafely(
                () -> false,
                () -> {
                    invocations.incrementAndGet();
                    throw new IllegalStateException("second failure");
                },
                "refresh failed");
        assertEquals(2, invocations.get());
        assertTrue(guard.isFailureReported(), "repeated non-fatal failure must remain suppressed");

        support.runSafely(() -> true, invocations::incrementAndGet, "refresh failed");
        assertTrue(guard.isFailureReported(), "skipped execution must not reset failureReported");

        support.runSafely(() -> false, invocations::incrementAndGet, "refresh failed");
        assertEquals(3, invocations.get());
        assertFalse(guard.isFailureReported(), "successful execution must reset failureReported");

        assertThrows(
                OutOfMemoryError.class,
                () -> support.runSafely(
                        () -> false,
                        () -> {
                            throw new OutOfMemoryError("fatal");
                        },
                        "refresh failed"));
    }

    @Test
    void modelCacheGuardsEdtDisplayableActiveCheckAndSynchronizesModelSwitches() throws Exception {
        final PhysicsParameterPanelSurfaceSupport support = new PhysicsParameterPanelSurfaceSupport();
        final AtomicInteger closedCalls = new AtomicInteger();
        final PanelEventBridge bridge =
                new PanelEventBridge(() -> false, () -> false, () -> true, () -> {}, closedCalls::incrementAndGet);
        final AtomicInteger modelReads = new AtomicInteger();
        final AtomicInteger invalidations = new AtomicInteger();

        // Off-EDT call must return false without querying model.
        assertFalse(SwingUtilities.isEventDispatchThread());
        assertFalse(support.prepareAndSyncModel(
                bridge,
                () -> null,
                () -> true,
                () -> {
                    modelReads.incrementAndGet();
                    return null;
                },
                invalidations::incrementAndGet));
        assertEquals(0, modelReads.get());

        final Object settings1 = new Object();
        final FakeParameterSet paramSet1 = new FakeParameterSet(List.of(new FakeParameter("guid-a", "ParamAngleX")));
        final FakeModel model1 = new FakeModel(new FakeModelSource(settings1), paramSet1);

        final FakeParameterSet paramSet2 = new FakeParameterSet(List.of(new FakeParameter("guid-b", "ParamHairFront")));
        final FakeModel model2 = new FakeModel(null, paramSet2);

        final AtomicBoolean active = new AtomicBoolean(false);
        final AtomicReference<Object> currentModel = new AtomicReference<>(model1);
        final JPanel panel = onEdt(() -> new JPanel());

        // Inactive consumer check returns false before reading model.
        assertFalse(onEdt(() -> support.prepareAndSyncModel(
                bridge,
                () -> panel,
                active::get,
                () -> {
                    modelReads.incrementAndGet();
                    return currentModel.get();
                },
                invalidations::incrementAndGet)));
        assertEquals(0, modelReads.get());

        // Null model returns false without updating cache.
        active.set(true);
        currentModel.set(null);
        assertFalse(onEdt(() -> support.prepareAndSyncModel(
                bridge,
                () -> panel,
                active::get,
                () -> {
                    modelReads.incrementAndGet();
                    return currentModel.get();
                },
                invalidations::incrementAndGet)));
        assertEquals(1, modelReads.get());
        assertEquals(0, invalidations.get());

        // First model load populates cache and invalidates signature once.
        currentModel.set(model1);
        assertTrue(onEdt(() -> support.prepareAndSyncModel(
                bridge,
                () -> panel,
                active::get,
                () -> {
                    modelReads.incrementAndGet();
                    return currentModel.get();
                },
                invalidations::incrementAndGet)));
        assertSame(model1, support.modelCache().cachedModel());
        assertSame(settings1, support.settingsSet());
        assertSame(paramSet1, support.parameterSet());
        assertEquals(Map.of("guid-a", "ParamAngleX"), support.parameterIdsByGuid());
        assertEquals(1, invalidations.get());

        // Same model instance does not re-invalidate.
        assertTrue(onEdt(() -> support.prepareAndSyncModel(
                bridge,
                () -> panel,
                active::get,
                () -> {
                    modelReads.incrementAndGet();
                    return currentModel.get();
                },
                invalidations::incrementAndGet)));
        assertEquals(1, invalidations.get());

        // Switching to a model with null source clears settingsSet, refreshes parameters, and invalidates again.
        currentModel.set(model2);
        assertTrue(onEdt(() -> support.prepareAndSyncModel(
                bridge,
                () -> panel,
                active::get,
                () -> {
                    modelReads.incrementAndGet();
                    return currentModel.get();
                },
                invalidations::incrementAndGet)));
        assertSame(model2, support.modelCache().cachedModel());
        assertNull(support.settingsSet());
        assertSame(paramSet2, support.parameterSet());
        assertEquals(Map.of("guid-b", "ParamHairFront"), support.parameterIdsByGuid());
        assertEquals(2, invalidations.get());

        // After becoming displayable and then undisplayable, checkDisplayable triggers onClose and returns false.
        final JFrame frame = onEdt(() -> {
            final JFrame f = new JFrame("model-cache-displayable-test");
            f.getContentPane().add(panel);
            f.pack();
            return f;
        });
        try {
            assertTrue(onEdt(() -> support.prepareAndSyncModel(
                    bridge, () -> panel, () -> true, currentModel::get, invalidations::incrementAndGet)));
            onEdt(frame::dispose);
            assertFalse(onEdt(() -> support.prepareAndSyncModel(
                    bridge, () -> panel, () -> true, currentModel::get, invalidations::incrementAndGet)));
            assertEquals(1, closedCalls.get(), "undisplayable panel after display must trigger onClose");
        } finally {
            onEdt(frame::dispose);
        }
    }

    @Test
    void createRootBoxAndSectionBoxConfigureExpectedVBoxStyling() throws Exception {
        final ClassLoader loader = compileBoxFixtureLoader();
        final Color outerBg = new Color(0x2B2D30);
        final Color sectionBg = new Color(0x1E3D5A);

        final Object rootBox = PhysicsParameterPanelSurfaceSupport.createRootBox(loader, outerBg);
        assertEquals("com.live2d.ui.container.CVBox", rootBox.getClass().getName());
        assertEquals(Boolean.TRUE, rootBox.getClass().getField("opaque").get(rootBox));
        assertEquals(outerBg, rootBox.getClass().getField("backgroundColor").get(rootBox));
        assertEquals(
                NativePhysicsParameterSurfaceSupport.SECTION_GAP,
                rootBox.getClass().getField("spacing").getInt(rootBox));
        final Object rootPadding = rootBox.getClass().getField("padding").get(rootBox);
        assertEquals(
                NativePhysicsParameterSurfaceSupport.OUTER_PADDING,
                rootPadding.getClass().getField("top").getInt(rootPadding));
        assertEquals(
                NativePhysicsParameterSurfaceSupport.OUTER_PADDING,
                rootPadding.getClass().getField("left").getInt(rootPadding));
        assertEquals(
                NativePhysicsParameterSurfaceSupport.OUTER_PADDING,
                rootPadding.getClass().getField("bottom").getInt(rootPadding));
        assertEquals(
                NativePhysicsParameterSurfaceSupport.OUTER_PADDING,
                rootPadding.getClass().getField("right").getInt(rootPadding));

        final Object sectionBox = PhysicsParameterPanelSurfaceSupport.createSectionBox(loader, sectionBg);
        assertEquals("com.live2d.ui.container.CVBox", sectionBox.getClass().getName());
        assertEquals(Boolean.TRUE, sectionBox.getClass().getField("opaque").get(sectionBox));
        assertEquals(sectionBg, sectionBox.getClass().getField("backgroundColor").get(sectionBox));
        assertEquals(
                NativePhysicsParameterSurfaceSupport.ROW_GAP,
                sectionBox.getClass().getField("spacing").getInt(sectionBox));
        final Object sectionPadding = sectionBox.getClass().getField("padding").get(sectionBox);
        assertEquals(
                NativePhysicsParameterSurfaceSupport.SECTION_PADDING_Y,
                sectionPadding.getClass().getField("top").getInt(sectionPadding));
        assertEquals(
                NativePhysicsParameterSurfaceSupport.SECTION_PADDING_X,
                sectionPadding.getClass().getField("left").getInt(sectionPadding));
        assertEquals(
                NativePhysicsParameterSurfaceSupport.SECTION_PADDING_Y,
                sectionPadding.getClass().getField("bottom").getInt(sectionPadding));
        assertEquals(
                NativePhysicsParameterSurfaceSupport.SECTION_PADDING_X,
                sectionPadding.getClass().getField("right").getInt(sectionPadding));
    }

    private static <T> T onEdt(final Callable<T> action) throws Exception {
        if (SwingUtilities.isEventDispatchThread()) {
            return action.call();
        }
        final AtomicReference<T> result = new AtomicReference<>();
        final AtomicReference<Throwable> error = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                result.set(action.call());
            } catch (Throwable failure) {
                error.set(failure);
            }
        });
        if (error.get() != null) {
            throw new AssertionError("EDT action failed", error.get());
        }
        return result.get();
    }

    private static void onEdt(final Runnable action) throws Exception {
        if (SwingUtilities.isEventDispatchThread()) {
            action.run();
            return;
        }
        SwingUtilities.invokeAndWait(action);
    }

    private static ClassLoader compileBoxFixtureLoader() throws Exception {
        final Map<String, String> sources = Map.of(
                "com.live2d.type.CColor",
                """
                package com.live2d.type;
                import java.awt.Color;
                public final class CColor {
                    public final Color color;
                    public CColor(final Color color) { this.color = color; }
                }
                """,
                "com.live2d.type.CInsets",
                """
                package com.live2d.type;
                public final class CInsets {
                    public final int top;
                    public final int left;
                    public final int bottom;
                    public final int right;
                    public CInsets(final int top, final int left, final int bottom, final int right) {
                        this.top = top;
                        this.left = left;
                        this.bottom = bottom;
                        this.right = right;
                    }
                }
                """,
                "com.live2d.ui.container.CVBox",
                """
                package com.live2d.ui.container;
                import com.live2d.type.CColor;
                import com.live2d.type.CInsets;
                import java.awt.Color;
                public final class CVBox {
                    public Boolean opaque;
                    public Color backgroundColor;
                    public CInsets padding;
                    public int spacing;
                    public CVBox() {}
                    public void setOpaque(final boolean opaque) { this.opaque = Boolean.valueOf(opaque); }
                    public void setBackgroundColor(final CColor color) {
                        this.backgroundColor = color == null ? null : color.color;
                    }
                    public void setPadding(final CInsets insets) { this.padding = insets; }
                    public void setSpacing(final int spacing) { this.spacing = spacing; }
                }
                """);
        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "JDK JavaCompiler is required");
        final Map<String, byte[]> compiled = new HashMap<>();
        final StandardJavaFileManager standard = compiler.getStandardFileManager(null, null, null);
        final ForwardingJavaFileManager<StandardJavaFileManager> manager =
                new ForwardingJavaFileManager<>(standard) {
                    @Override
                    public JavaFileObject getJavaFileForOutput(
                            final Location location,
                            final String className,
                            final JavaFileObject.Kind kind,
                            final FileObject sibling) {
                        return new SimpleJavaFileObject(
                                URI.create("mem:///" + className.replace('.', '/') + kind.extension), kind) {
                            @Override
                            public OutputStream openOutputStream() {
                                return new ByteArrayOutputStream() {
                                    @Override
                                    public void close() {
                                        compiled.put(className, toByteArray());
                                    }
                                };
                            }
                        };
                    }
                };
        final List<JavaFileObject> units = new ArrayList<>(sources.size());
        for (final Map.Entry<String, String> entry : sources.entrySet()) {
            units.add(new SimpleJavaFileObject(
                    URI.create("string:///" + entry.getKey().replace('.', '/') + ".java"),
                    JavaFileObject.Kind.SOURCE) {
                @Override
                public CharSequence getCharContent(final boolean ignoreEncodingErrors) {
                    return entry.getValue();
                }
            });
        }
        assertTrue(
                compiler.getTask(null, manager, null, List.of(), null, units).call(),
                "in-memory compilation of CVBox fixture must succeed");
        return new ClassLoader(PhysicsParameterPanelSurfaceSupportTest.class.getClassLoader()) {
            @Override
            protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
                synchronized (getClassLoadingLock(name)) {
                    Class<?> loaded = findLoadedClass(name);
                    if (loaded == null && compiled.containsKey(name)) {
                        loaded = findClass(name);
                    }
                    if (loaded == null) {
                        loaded = super.loadClass(name, false);
                    }
                    if (resolve) {
                        resolveClass(loaded);
                    }
                    return loaded;
                }
            }

            @Override
            protected Class<?> findClass(final String name) throws ClassNotFoundException {
                final byte[] bytes = compiled.get(name);
                if (bytes != null) {
                    return defineClass(name, bytes, 0, bytes.length);
                }
                return super.findClass(name);
            }
        };
    }

    public static final class FakeBorderPane {
        private Object top;
        final AtomicInteger revalidateCount = new AtomicInteger();
        final AtomicInteger repaintCount = new AtomicInteger();

        public Object getTop() {
            return top;
        }

        public void setTop(final Object top) {
            this.top = top;
        }

        public void revalidate() {
            revalidateCount.incrementAndGet();
        }

        public void repaint() {
            repaintCount.incrementAndGet();
        }
    }

    public static final class FailingBorderPane {
        private final Object top;
        private final Throwable failure;

        FailingBorderPane(final Object top, final Throwable failure) {
            this.top = top;
            this.failure = failure;
        }

        public Object getTop() {
            return top;
        }

        public void setTop(final Object top) {
            if (failure instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (failure instanceof Error error) {
                throw error;
            }
            throw new RuntimeException(failure);
        }

        public void revalidate() {}

        public void repaint() {}
    }

    public static final class FakeModelSource {
        private final Object settingsSet;

        FakeModelSource(final Object settingsSet) {
            this.settingsSet = settingsSet;
        }

        public Object getPhysicsSettingsSourceSet() {
            return settingsSet;
        }
    }

    public static final class FakeModel {
        private final Object source;
        private final Object parameterSet;

        FakeModel(final Object source, final Object parameterSet) {
            this.source = source;
            this.parameterSet = parameterSet;
        }

        public Object getSource() {
            return source;
        }

        public Object getParameterSet() {
            return parameterSet;
        }
    }

    public static final class FakeParameterSet {
        private final List<Object> parameters;

        FakeParameterSet(final List<Object> parameters) {
            this.parameters = parameters;
        }

        public List<Object> getParameters() {
            return parameters;
        }
    }

    public static final class FakeParameter {
        private final FakeGuid guid;
        private final FakeId id;

        FakeParameter(final String guid, final String id) {
            this.guid = new FakeGuid(guid);
            this.id = new FakeId(id);
        }

        public FakeGuid getGuid() {
            return guid;
        }

        public FakeId getId() {
            return id;
        }
    }

    public static final class FakeGuid {
        private final String uuid;

        FakeGuid(final String uuid) {
            this.uuid = uuid;
        }

        public String getUuidString() {
            return uuid;
        }

        @Override
        public String toString() {
            return uuid;
        }
    }

    public static final class FakeId {
        private final String id;

        FakeId(final String id) {
            this.id = id;
        }

        public String getIdString() {
            return id;
        }

        @Override
        public String toString() {
            return id;
        }
    }
}
