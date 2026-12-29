package dev.turboism.ui.overlay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.CanvasOverlayVerificationManifest;
import dev.turboism.mapping.verification.ReviewedResourceTable;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.UiCanvasOverlayAliases;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.CanvasOverlayPointerListener;
import dev.turboism.sdk.ui.CanvasOverlayScene;
import dev.turboism.sdk.ui.CanvasPointerDisposition;
import dev.turboism.sdk.ui.CanvasPointerEvent;
import dev.turboism.sdk.ui.OverlayContribution;
import dev.turboism.sdk.ui.appearance.UiColor;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import javax.swing.SwingUtilities;
import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public final class VerifiedCanvasOverlayHostOperationsTest {

    private static final String CUBISM_VERSION = "5.3.05";
    private static final UiColor COLOR_A = new UiColor(1.0F, 0.25F, 0.5F, 1.0F);
    private static final UiColor COLOR_B = new UiColor(0.1F, 0.8F, 0.2F, 1.0F);

    /** Shared probe invoked by synthetic host classes loaded in the isolated host classloader. */
    public static final class HostProbe {
        public static volatile HostProbe current;

        public final AtomicInteger repaintCalls = new AtomicInteger();
        public final AtomicInteger lineUploads = new AtomicInteger();
        public final AtomicInteger pointUploads = new AtomicInteger();
        public final AtomicInteger floatBufferUploads = new AtomicInteger();
        public final AtomicInteger vec2Creations = new AtomicInteger();
        public final AtomicInteger attachCalls = new AtomicInteger();
        public final AtomicInteger setVolatileCalls = new AtomicInteger();
        public final AtomicInteger actionManagerGetViewContextCalls = new AtomicInteger();
        public final AtomicInteger actionPackCalls = new AtomicInteger();
        public final AtomicBoolean failNextLineUpload = new AtomicBoolean();
        public final AtomicBoolean failNextPointUpload = new AtomicBoolean();

        public void resetCounters() {
            repaintCalls.set(0);
            lineUploads.set(0);
            pointUploads.set(0);
            floatBufferUploads.set(0);
            vec2Creations.set(0);
            attachCalls.set(0);
            setVolatileCalls.set(0);
            actionManagerGetViewContextCalls.set(0);
            actionPackCalls.set(0);
        }
    }

    @AfterEach
    void cleanup() {
        HostProbe.current = null;
        System.getProperties().remove(NativeCanvasOverlayBridge.UPDATE_SCENE_PROPERTY);
        System.getProperties().remove(NativeCanvasOverlayBridge.MOUSE_ACTION_PROPERTY);
        System.getProperties().remove(NativeCanvasOverlayBridge.KEY_PRESSED_PROPERTY);
        System.getProperties().remove(NativeCanvasOverlayBridge.FAILURE_PROPERTY);
    }

    @Test
    void staticSceneUploadsOnceAcross100FramesAndReuploadsOnceAfterSceneUpdate(@TempDir final Path tempDir)
            throws Exception {
        final HostProbe probe = new HostProbe();
        HostProbe.current = probe;
        try (SyntheticHost host = SyntheticHost.compile(tempDir)) {
            final VerifiedCanvasOverlayHostOperations ops = new VerifiedCanvasOverlayHostOperations(host.resolver);
            final var handlesField = VerifiedCanvasOverlayHostOperations.class.getDeclaredField("handles");
            handlesField.setAccessible(true);
            final Object handlesObj = handlesField.get(ops);
            final var missing = new ArrayList<String>();
            for (final var comp : handlesObj.getClass().getRecordComponents()) {
                if (comp.getAccessor().invoke(handlesObj) == null) {
                    missing.add(comp.getName());
                }
            }
            assertEquals(
                    List.of(
                            "pointRendererGetMeshUpdated",
                            "meshUpdatedInvoke",
                            "materialSetColor2Arg",
                            "materialSetVector42Arg"),
                    missing,
                    "unexpected missing handles");
            final CanvasOverlayEntry entry = new CanvasOverlayEntry(new OverlayContribution("static", "canvas", 100));
            entry.updateScene(sampleScene(10.0F));

            final Registration registration = ops.install(List.of(entry));
            try {
                final BiConsumer<Object, Object> updateScene = updateSceneSlot();
                final Object view = host.newModelingView();
                final Object gl = new Object();

                for (int i = 0; i < 100; i++) {
                    updateScene.accept(view, gl);
                }

                assertEquals(1L, ops.dispatcher().mergeCount());
                assertEquals(1, probe.lineUploads.get());
                assertEquals(1, probe.pointUploads.get());
                assertEquals(1, probe.floatBufferUploads.get());
                assertEquals(1 + 1, probe.attachCalls.get()); // 1 line entity + 1 point entity
                assertEquals(2, probe.vec2Creations.get());

                // Mutating the scene triggers exactly one new merge and upload.
                entry.updateScene(sampleScene(25.0F));
                for (int i = 0; i < 20; i++) {
                    updateScene.accept(view, gl);
                }

                assertEquals(2L, ops.dispatcher().mergeCount());
                assertEquals(2, probe.lineUploads.get());
                assertEquals(2, probe.pointUploads.get());
                assertEquals(2, probe.floatBufferUploads.get());
                assertEquals(4, probe.vec2Creations.get());
            } finally {
                registration.close();
            }
        }
    }

    @Test
    void viewportSwitchDetachesReattachesAndForcesReupload(@TempDir final Path tempDir) throws Exception {
        final HostProbe probe = new HostProbe();
        HostProbe.current = probe;
        try (SyntheticHost host = SyntheticHost.compile(tempDir)) {
            final VerifiedCanvasOverlayHostOperations ops = new VerifiedCanvasOverlayHostOperations(host.resolver);
            final CanvasOverlayEntry entry = new CanvasOverlayEntry(new OverlayContribution("guide", "canvas", 100));
            entry.updateScene(sampleScene(5.0F));

            final Registration registration = ops.install(List.of(entry));
            try {
                final BiConsumer<Object, Object> updateScene = updateSceneSlot();
                final Object view1 = host.newModelingView();
                final Object view2 = host.newModelingView();
                final Object gl = new Object();

                updateScene.accept(view1, gl);
                updateScene.accept(view1, gl);
                assertEquals(1, probe.lineUploads.get());
                assertEquals(1, probe.pointUploads.get());
                assertEquals(2, host.modelChildren(view1).size());
                assertEquals(0, host.modelChildren(view2).size());

                // Switch viewport -> detach from view1, attach to view2, force re-upload.
                updateScene.accept(view2, gl);
                assertEquals(2, probe.lineUploads.get());
                assertEquals(2, probe.pointUploads.get());
                assertEquals(0, host.modelChildren(view1).size());
                assertEquals(2, host.modelChildren(view2).size());

                // Subsequent unchanged frames on view2 perform zero uploads.
                updateScene.accept(view2, gl);
                updateScene.accept(view2, gl);
                assertEquals(2, probe.lineUploads.get());
                assertEquals(2, probe.pointUploads.get());
            } finally {
                registration.close();
            }
        }
    }

    @Test
    void uploadFailureDoesNotAdvanceSceneVersionAndRetriesNextFrame(@TempDir final Path tempDir) throws Exception {
        final HostProbe probe = new HostProbe();
        HostProbe.current = probe;
        try (SyntheticHost host = SyntheticHost.compile(tempDir)) {
            final VerifiedCanvasOverlayHostOperations ops = new VerifiedCanvasOverlayHostOperations(host.resolver);
            final CanvasOverlayEntry entry = new CanvasOverlayEntry(new OverlayContribution("retry", "canvas", 100));
            entry.updateScene(sampleScene(15.0F));

            final Registration registration = ops.install(List.of(entry));
            try {
                final BiConsumer<Object, Object> updateScene = updateSceneSlot();
                final Object view = host.newModelingView();
                final Object gl = new Object();

                probe.failNextLineUpload.set(true);
                updateScene.accept(view, gl);
                assertEquals(0, probe.lineUploads.get());
                assertEquals(0, probe.pointUploads.get());

                // Next frame on the same scene retries safely and succeeds.
                updateScene.accept(view, gl);
                assertEquals(1, probe.lineUploads.get());
                assertEquals(1, probe.pointUploads.get());

                // Subsequent frame is cached (zero uploads).
                updateScene.accept(view, gl);
                assertEquals(1, probe.lineUploads.get());
                assertEquals(1, probe.pointUploads.get());
            } finally {
                registration.close();
            }
        }
    }

    @Test
    void mouseActionShortCircuitsWithZeroHostCallsWhenNoPointerListenersRegistered(@TempDir final Path tempDir)
            throws Exception {
        final HostProbe probe = new HostProbe();
        HostProbe.current = probe;
        try (SyntheticHost host = SyntheticHost.compile(tempDir)) {
            final VerifiedCanvasOverlayHostOperations ops = new VerifiedCanvasOverlayHostOperations(host.resolver);
            final CanvasOverlayEntry entry = new CanvasOverlayEntry(new OverlayContribution("passive", "canvas", 100));
            entry.updateScene(sampleScene(1.0F));

            final Registration registration = ops.install(List.of(entry));
            try {
                final BiPredicate<Object, Object> mouseAction = mouseActionSlot();
                final Object view = host.newModelingView();
                final Object actionManager = host.newActionManager(view);
                final Object actionPack = host.newActionPack(
                        12.0F, 34.0F, false, false, true, false, false, false, false, MouseEvent.BUTTON1, 0);

                for (int i = 0; i < 50; i++) {
                    assertFalse(mouseAction.test(actionManager, actionPack));
                }

                assertEquals(0, probe.actionManagerGetViewContextCalls.get());
                assertEquals(0, probe.actionPackCalls.get());
            } finally {
                registration.close();
            }
        }
    }

    @Test
    void mouseActionAndKeyPressedPreservePointerAndCancelSemanticsViaPreboundHandles(@TempDir final Path tempDir)
            throws Exception {
        final HostProbe probe = new HostProbe();
        HostProbe.current = probe;
        try (SyntheticHost host = SyntheticHost.compile(tempDir)) {
            final VerifiedCanvasOverlayHostOperations ops = new VerifiedCanvasOverlayHostOperations(host.resolver);
            final CanvasOverlayEntry entry =
                    new CanvasOverlayEntry(new OverlayContribution("interactive", "canvas", 100));
            final List<String> events = new ArrayList<>();
            final CanvasOverlayPointerListener listener = new CanvasOverlayPointerListener() {
                @Override
                public CanvasPointerDisposition onPointerPress(final CanvasPointerEvent event) {
                    events.add("press:" + event.canvasPosition().x() + ","
                            + event.canvasPosition().y()
                            + ":" + event.button() + ":" + event.shiftDown() + ":" + event.controlDown() + ":"
                            + event.altDown());
                    return CanvasPointerDisposition.CONSUMED;
                }

                @Override
                public CanvasPointerDisposition onPointerMove(final CanvasPointerEvent event) {
                    events.add("move:" + event.canvasPosition().x() + ","
                            + event.canvasPosition().y());
                    return CanvasPointerDisposition.CONSUMED;
                }

                @Override
                public CanvasPointerDisposition onPointerRelease(final CanvasPointerEvent event) {
                    events.add("release:" + event.canvasPosition().x() + ","
                            + event.canvasPosition().y());
                    return CanvasPointerDisposition.CONSUMED;
                }

                @Override
                public boolean onDragCancel() {
                    events.add("cancel");
                    return true;
                }
            };
            entry.setPointerListener(listener);

            final Registration registration = ops.install(List.of(entry));
            try {
                final BiPredicate<Object, Object> mouseAction = mouseActionSlot();
                final BiPredicate<Object, Object> keyPressed = keyPressedSlot();
                final Object view = host.newModelingView();
                final Object actionManager = host.newActionManager(view);

                // Press -> Drag -> Release
                assertTrue(mouseAction.test(
                        actionManager,
                        host.newActionPack(
                                10.5F, 20.5F, true, false, false, false, true, true, false, MouseEvent.BUTTON1, 0)));
                assertTrue(ops.dispatcher().hasActiveDragCapture());

                assertTrue(mouseAction.test(
                        actionManager,
                        host.newActionPack(
                                15.0F, 25.0F, false, true, false, false, false, false, false, MouseEvent.BUTTON1, 0)));

                assertTrue(mouseAction.test(
                        actionManager,
                        host.newActionPack(
                                18.0F, 28.0F, false, false, false, true, false, false, false, MouseEvent.BUTTON1, 0)));
                assertFalse(ops.dispatcher().hasActiveDragCapture());

                // Press + Escape cancel
                assertTrue(mouseAction.test(
                        actionManager,
                        host.newActionPack(
                                1.0F, 2.0F, true, false, false, false, false, false, false, MouseEvent.BUTTON1, 0)));
                assertTrue(keyPressed.test(
                        view,
                        host.newActionPack(
                                0.0F, 0.0F, false, false, false, false, false, false, false, 0, KeyEvent.VK_ESCAPE)));
                assertFalse(ops.dispatcher().hasActiveDragCapture());

                // Press + Secondary-click cancel
                assertTrue(mouseAction.test(
                        actionManager,
                        host.newActionPack(
                                3.0F, 4.0F, true, false, false, false, false, false, false, MouseEvent.BUTTON1, 0)));
                assertTrue(mouseAction.test(
                        actionManager,
                        host.newActionPack(
                                3.0F, 4.0F, true, false, false, false, false, false, false, MouseEvent.BUTTON3, 0)));
                assertFalse(ops.dispatcher().hasActiveDragCapture());

                assertEquals(
                        List.of(
                                "press:10.5,20.5:PRIMARY:true:true:false",
                                "move:15.0,25.0",
                                "release:18.0,28.0",
                                "press:1.0,2.0:PRIMARY:false:false:false",
                                "cancel",
                                "press:3.0,4.0:PRIMARY:false:false:false",
                                "cancel"),
                        events);

                // Detaching listener re-enables zero-reflection short-circuit.
                entry.setPointerListener(null);
                probe.resetCounters();
                assertFalse(mouseAction.test(
                        actionManager,
                        host.newActionPack(
                                9.0F, 9.0F, false, false, true, false, false, false, false, MouseEvent.BUTTON1, 0)));
                assertEquals(0, probe.actionManagerGetViewContextCalls.get());
                assertEquals(0, probe.actionPackCalls.get());
            } finally {
                registration.close();
            }
        }
    }

    @Test
    void switchingModelingViewInOnUpdateSceneCancelsActiveDrag(@TempDir final Path tempDir) throws Exception {
        final HostProbe probe = new HostProbe();
        HostProbe.current = probe;
        try (SyntheticHost host = SyntheticHost.compile(tempDir)) {
            final VerifiedCanvasOverlayHostOperations ops = new VerifiedCanvasOverlayHostOperations(host.resolver);
            final AtomicInteger cancels = new AtomicInteger();

            final CanvasOverlayEntry entry = new CanvasOverlayEntry(new OverlayContribution("overlay", "canvas", 100));
            entry.setPointerListener(new CanvasOverlayPointerListener() {
                @Override
                public CanvasPointerDisposition onPointerPress(final CanvasPointerEvent event) {
                    return CanvasPointerDisposition.CONSUMED;
                }

                @Override
                public boolean onDragCancel() {
                    cancels.incrementAndGet();
                    entry.requestRepaint();
                    return true;
                }
            });

            try (Registration slots = NativeCanvasOverlayBridge.installStableSlots();
                    Registration reg = ops.install(List.of(entry))) {
                final BiConsumer<Object, Object> updateScene = updateSceneSlot();
                final BiPredicate<Object, Object> mouseAction = mouseActionSlot();

                final Object view1 = host.newModelingView();
                final Object view2 = host.newModelingView();
                final Object actionManager = host.newActionManager(view1);

                // First bind on view1 with no active drag has no cancel side effects.
                updateScene.accept(view1, "gl");
                assertEquals(0, cancels.get());

                // Start drag on view1.
                assertTrue(mouseAction.test(
                        actionManager,
                        host.newActionPack(
                                12.0F, 34.0F, true, false, false, false, false, false, false, MouseEvent.BUTTON1, 0)));
                assertTrue(ops.dispatcher().hasActiveDragCapture());

                // Updating the same view keeps active drag intact.
                updateScene.accept(view1, "gl");
                assertTrue(ops.dispatcher().hasActiveDragCapture());
                assertEquals(0, cancels.get());

                // Switching to view2 cancels active drag once and clears capture.
                updateScene.accept(view2, "gl");
                assertFalse(ops.dispatcher().hasActiveDragCapture());
                assertEquals(1, cancels.get());

                // Subsequent updates on view2 do not emit duplicate cancels.
                updateScene.accept(view2, "gl");
                assertEquals(1, cancels.get());
            }
        }
    }

    @Test
    void mouseActionOnDifferentModelingViewCancelsStaleDragBeforeDispatching(@TempDir final Path tempDir)
            throws Exception {
        final HostProbe probe = new HostProbe();
        HostProbe.current = probe;
        try (SyntheticHost host = SyntheticHost.compile(tempDir)) {
            final VerifiedCanvasOverlayHostOperations ops = new VerifiedCanvasOverlayHostOperations(host.resolver);
            final AtomicInteger cancels = new AtomicInteger();
            final AtomicInteger moves = new AtomicInteger();

            final CanvasOverlayEntry entry = new CanvasOverlayEntry(new OverlayContribution("overlay", "canvas", 100));
            entry.setPointerListener(new CanvasOverlayPointerListener() {
                @Override
                public CanvasPointerDisposition onPointerPress(final CanvasPointerEvent event) {
                    return CanvasPointerDisposition.CONSUMED;
                }

                @Override
                public CanvasPointerDisposition onPointerMove(final CanvasPointerEvent event) {
                    moves.incrementAndGet();
                    return CanvasPointerDisposition.IGNORED;
                }

                @Override
                public boolean onDragCancel() {
                    cancels.incrementAndGet();
                    return true;
                }
            });

            try (Registration slots = NativeCanvasOverlayBridge.installStableSlots();
                    Registration reg = ops.install(List.of(entry))) {
                final BiConsumer<Object, Object> updateScene = updateSceneSlot();
                final BiPredicate<Object, Object> mouseAction = mouseActionSlot();

                final Object view1 = host.newModelingView();
                final Object view2 = host.newModelingView();

                updateScene.accept(view1, "gl");
                assertTrue(mouseAction.test(
                        host.newActionManager(view1),
                        host.newActionPack(
                                12.0F, 34.0F, true, false, false, false, false, false, false, MouseEvent.BUTTON1, 0)));
                assertTrue(ops.dispatcher().hasActiveDragCapture());
                probe.repaintCalls.set(0);

                // Pointer move arrives on view2 before onUpdateScene(view2) fires.
                final boolean consumed = mouseAction.test(
                        host.newActionManager(view2),
                        host.newActionPack(
                                12.0F, 34.0F, false, false, true, false, false, false, false, MouseEvent.BUTTON1, 0));
                SwingUtilities.invokeAndWait(() -> {});
                assertFalse(consumed, "new view pointer move must not be swallowed by stale drag capture");
                assertFalse(ops.dispatcher().hasActiveDragCapture());
                assertEquals(1, cancels.get());
                assertEquals(1, moves.get());
                assertTrue(probe.repaintCalls.get() > 0);
            }
        }
    }

    @Test
    void setPointerListenerReplaceAndDetachThroughHostCancelPreviousListenerOnly(@TempDir final Path tempDir)
            throws Exception {
        final HostProbe probe = new HostProbe();
        HostProbe.current = probe;
        try (SyntheticHost host = SyntheticHost.compile(tempDir)) {
            final VerifiedCanvasOverlayHostOperations ops = new VerifiedCanvasOverlayHostOperations(host.resolver);
            final AtomicInteger cancelsA = new AtomicInteger();
            final AtomicInteger cancelsB = new AtomicInteger();

            final CanvasOverlayPointerListener listenerA = new CanvasOverlayPointerListener() {
                @Override
                public CanvasPointerDisposition onPointerPress(final CanvasPointerEvent event) {
                    return CanvasPointerDisposition.CONSUMED;
                }

                @Override
                public boolean onDragCancel() {
                    cancelsA.incrementAndGet();
                    return true;
                }
            };
            final CanvasOverlayPointerListener listenerB = new CanvasOverlayPointerListener() {
                @Override
                public CanvasPointerDisposition onPointerPress(final CanvasPointerEvent event) {
                    return CanvasPointerDisposition.CONSUMED;
                }

                @Override
                public boolean onDragCancel() {
                    cancelsB.incrementAndGet();
                    return true;
                }
            };

            final CanvasOverlayEntry entry = new CanvasOverlayEntry(new OverlayContribution("overlay", "canvas", 100));
            entry.setPointerListener(listenerA);

            try (Registration slots = NativeCanvasOverlayBridge.installStableSlots();
                    Registration reg = ops.install(List.of(entry))) {
                final BiPredicate<Object, Object> mouseAction = mouseActionSlot();

                final Object manager = host.newActionManager(host.newModelingView());
                assertTrue(mouseAction.test(
                        manager,
                        host.newActionPack(
                                12.0F, 34.0F, true, false, false, false, false, false, false, MouseEvent.BUTTON1, 0)));
                assertTrue(ops.dispatcher().hasActiveDragCapture());

                // Replace A -> B cancels A once and does not notify B.
                entry.setPointerListener(listenerB);
                assertFalse(ops.dispatcher().hasActiveDragCapture());
                assertEquals(1, cancelsA.get());
                assertEquals(0, cancelsB.get());

                // Start drag on B, then detach to null cancels B once.
                assertTrue(mouseAction.test(
                        manager,
                        host.newActionPack(
                                12.0F, 34.0F, true, false, false, false, false, false, false, MouseEvent.BUTTON1, 0)));
                assertTrue(ops.dispatcher().hasActiveDragCapture());
                entry.setPointerListener(null);
                assertFalse(ops.dispatcher().hasActiveDragCapture());
                assertEquals(1, cancelsB.get());
            }
        }
    }

    private static CanvasOverlayScene sampleScene(final float offset) {
        return new CanvasOverlayScene(
                List.of(new CanvasOverlayScene.LineLayer(
                        List.of(List.of(new Point2(offset, 0.0F), new Point2(offset + 10.0F, 5.0F))), COLOR_A, 2.0F)),
                List.of(new CanvasOverlayScene.PointLayer(
                        List.of(new Point2(offset, 1.0F), new Point2(offset + 2.0F, 3.0F)), 8, COLOR_A, COLOR_B)),
                List.of());
    }

    @SuppressWarnings("unchecked")
    private static BiConsumer<Object, Object> updateSceneSlot() {
        final Object slot = System.getProperties().get(NativeCanvasOverlayBridge.UPDATE_SCENE_PROPERTY);
        assertNotNull(slot, "UPDATE_SCENE_PROPERTY should be installed");
        return (BiConsumer<Object, Object>) slot;
    }

    @SuppressWarnings("unchecked")
    private static BiPredicate<Object, Object> mouseActionSlot() {
        final Object slot = System.getProperties().get(NativeCanvasOverlayBridge.MOUSE_ACTION_PROPERTY);
        assertNotNull(slot, "MOUSE_ACTION_PROPERTY should be installed");
        return (BiPredicate<Object, Object>) slot;
    }

    @SuppressWarnings("unchecked")
    private static BiPredicate<Object, Object> keyPressedSlot() {
        final Object slot = System.getProperties().get(NativeCanvasOverlayBridge.KEY_PRESSED_PROPERTY);
        assertNotNull(slot, "KEY_PRESSED_PROPERTY should be installed");
        return (BiPredicate<Object, Object>) slot;
    }

    private static final class SyntheticHost implements AutoCloseable {
        final URLClassLoader loader;
        final VerifiedMemberResolver resolver;
        final Class<?> modelingViewClass;
        final Class<?> actionManagerClass;
        final Class<?> actionPackClass;

        private SyntheticHost(
                final URLClassLoader loader,
                final VerifiedMemberResolver resolver,
                final Class<?> modelingViewClass,
                final Class<?> actionManagerClass,
                final Class<?> actionPackClass) {
            this.loader = loader;
            this.resolver = resolver;
            this.modelingViewClass = modelingViewClass;
            this.actionManagerClass = actionManagerClass;
            this.actionPackClass = actionPackClass;
        }

        Object newModelingView() throws Exception {
            return modelingViewClass.getDeclaredConstructor().newInstance();
        }

        Object newActionManager(final Object viewContext) throws Exception {
            return actionManagerClass
                    .getDeclaredConstructor(modelingViewClass.getSuperclass())
                    .newInstance(viewContext);
        }

        Object newActionPack(
                final float x,
                final float y,
                final boolean pressed,
                final boolean dragged,
                final boolean moved,
                final boolean released,
                final boolean shift,
                final boolean ctrl,
                final boolean alt,
                final int mouseButton,
                final int keyCode)
                throws Exception {
            return actionPackClass
                    .getDeclaredConstructor(
                            float.class,
                            float.class,
                            boolean.class,
                            boolean.class,
                            boolean.class,
                            boolean.class,
                            boolean.class,
                            boolean.class,
                            boolean.class,
                            int.class,
                            int.class)
                    .newInstance(x, y, pressed, dragged, moved, released, shift, ctrl, alt, mouseButton, keyCode);
        }

        @SuppressWarnings("unchecked")
        List<Object> modelChildren(final Object modelingView) throws Exception {
            final Object model = modelingViewClass.getMethod("getModel").invoke(modelingView);
            return (List<Object>) model.getClass().getMethod("getChildren").invoke(model);
        }

        @Override
        public void close() throws Exception {
            loader.close();
        }

        static SyntheticHost compile(final Path tempDir) throws Exception {
            final Map<String, String> t = ReviewedResourceTable.values("canvas-overlay", CUBISM_VERSION);
            final String probeType = HostProbe.class.getCanonicalName();

            final String modelingViewBinary = t.get("modelingViewInternalName").replace('/', '.');
            final String viewContextBinary = t.get("viewContextInternalName").replace('/', '.');
            final String actionManagerBinary =
                    t.get("actionManagerInternalName").replace('/', '.');
            final String actionPackBinary = t.get("actionPackInternalName").replace('/', '.');
            final String vec2Binary = t.get("vec2ClassName");
            final String vec4Binary = t.get("vec4ClassName");
            final String colorBinary = t.get("colorClassName");
            final String entityBinary = t.get("entityClassName");
            final String entitiesBinary = t.get("entitiesClassName");
            final String linesBinary = t.get("simpleLinesEntityClassName");
            final String pointsBinary = t.get("simplePointsEntityClassName");
            final String shaderBinary = t.get("shaderClassName");
            final String materialBinary = t.get("materialClassName");
            final String lineShaderBinary = t.get("lineShaderClassName");
            final String pointShaderBinary = t.get("pointShaderClassName");
            final String sortingLayerBaseBinary = ReviewedResourceTable.hostSymbol("sortingLayerClass");
            final String sortingLayerUiBinary = t.get("sortingLayerUiClassName");

            final String modelBinary = "com.live2d.cubism.doc.model.CModel";
            final String sceneGraphBinary = "com.live2d.cubism.view.context.CESceneGraphEx";
            final String rendererBinary = "com.live2d.graphics3d.component.AGRenderer";
            final String pointRendererBinary = "com.live2d.graphics3d.component.GPointRenderer";
            final String floatBufBinary = "com.live2d.graphics3d.mesh.a.b";
            final String mouseWrapBinary = "com.live2d.ui.event.m";
            final String keyWrapBinary = "com.live2d.ui.event.j";

            final Path srcDir = tempDir.resolve("src");
            final Path outDir = tempDir.resolve("out");
            Files.createDirectories(srcDir);
            Files.createDirectories(outDir);

            final List<Path> files = new ArrayList<>();
            files.add(writeSource(
                    srcDir,
                    vec2Binary,
                    "public class " + simpleName(vec2Binary) + " {\n"
                            + "  private final float x, y;\n"
                            + "  public " + simpleName(vec2Binary) + "(float x, float y) {\n"
                            + "    this.x = x; this.y = y;\n"
                            + "    if (" + probeType + ".current != null) " + probeType
                            + ".current.vec2Creations.incrementAndGet();\n"
                            + "  }\n"
                            + "  public float getX() { return x; }\n"
                            + "  public float getY() { return y; }\n"
                            + "}\n"));
            files.add(writeSource(
                    srcDir,
                    vec4Binary,
                    "public class " + simpleName(vec4Binary) + " {\n"
                            + "  public " + simpleName(vec4Binary) + "() {}\n"
                            + "  public void " + t.get("vec4SetMethod") + "(int i, float v) {}\n"
                            + "}\n"));
            files.add(writeSource(
                    srcDir,
                    colorBinary,
                    "public class " + simpleName(colorBinary) + " {\n"
                            + "  public " + simpleName(colorBinary) + "(float r, float g, float b, float a) {}\n"
                            + "  public static " + simpleName(colorBinary) + " "
                            + ReviewedResourceTable.hostSymbol("color.toPremultipliedDefault")
                            + "(" + simpleName(colorBinary)
                            + " c, float r, float g, float b, float a, int mask, Object obj) { return c; }\n"
                            + "}\n"));
            files.add(writeSource(srcDir, shaderBinary, "public class " + simpleName(shaderBinary) + " {}\n"));
            files.add(writeSource(
                    srcDir,
                    materialBinary,
                    "public class " + simpleName(materialBinary) + " {\n"
                            + "  public void " + ReviewedResourceTable.hostSymbol("gMaterial.setColor")
                            + "(String name, " + colorBinary + " color, Integer idx) {}\n"
                            + "  public void " + ReviewedResourceTable.hostSymbol("gMaterial.setVector4")
                            + "(String name, " + vec4Binary + " vec, Integer idx) {}\n"
                            + "}\n"));
            files.add(writeSource(
                    srcDir, sortingLayerBaseBinary, "public class " + simpleName(sortingLayerBaseBinary) + " {}\n"));
            files.add(writeSource(
                    srcDir,
                    sortingLayerUiBinary,
                    "public class " + simpleName(sortingLayerUiBinary) + " extends " + sortingLayerBaseBinary + " {\n"
                            + "  public static final " + simpleName(sortingLayerUiBinary) + " "
                            + t.get("sortingLayerUiFieldName") + " = new " + simpleName(sortingLayerUiBinary) + "();\n"
                            + "}\n"));
            files.add(writeSource(
                    srcDir,
                    lineShaderBinary,
                    "public class " + simpleName(lineShaderBinary) + " {\n"
                            + "  public static final " + simpleName(lineShaderBinary) + " "
                            + t.get("lineShaderFieldName") + " = new " + simpleName(lineShaderBinary) + "();\n"
                            + "  private final " + shaderBinary + " shader = new " + shaderBinary + "();\n"
                            + "  public " + shaderBinary + " " + ReviewedResourceTable.hostSymbol("linesShaderMethod")
                            + "() { return shader; }\n"
                            + "}\n"));
            files.add(writeSource(
                    srcDir,
                    pointShaderBinary,
                    "public class " + simpleName(pointShaderBinary) + " {\n"
                            + "  public static final " + simpleName(pointShaderBinary) + " "
                            + ReviewedResourceTable.hostSymbol("defaultColorName") + " = new "
                            + simpleName(pointShaderBinary) + "();\n"
                            + "  private final " + shaderBinary + " shader = new " + shaderBinary + "();\n"
                            + "  public " + shaderBinary + " " + t.get("pointShaderMethodName")
                            + "() { return shader; }\n"
                            + "}\n"));
            files.add(writeSource(
                    srcDir,
                    floatBufBinary,
                    "public class " + simpleName(floatBufBinary) + " {\n"
                            + "  public void " + t.get("floatBufferUploadMethod") + "() {\n"
                            + "    if (" + probeType + ".current != null) " + probeType
                            + ".current.floatBufferUploads.incrementAndGet();\n"
                            + "  }\n"
                            + "}\n"));
            files.add(writeSource(
                    srcDir,
                    rendererBinary,
                    "public class " + simpleName(rendererBinary) + " {\n"
                            + "  private final " + materialBinary + " material = new " + materialBinary + "();\n"
                            + "  public void setOrderInLayer(int order) {}\n"
                            + "  public void " + ReviewedResourceTable.hostSymbol("agRenderer.setSortingLayer")
                            + "(" + sortingLayerBaseBinary + " layer) {}\n"
                            + "  public " + materialBinary + " "
                            + ReviewedResourceTable.hostSymbol("aGRenderer.getMaterial")
                            + "() { return material; }\n"
                            + "}\n"));
            files.add(writeSource(
                    srcDir,
                    pointRendererBinary,
                    "public class " + simpleName(pointRendererBinary) + " extends " + rendererBinary + " {\n"
                            + "  private final " + floatBufBinary + " buf = new " + floatBufBinary + "();\n"
                            + "  public void setStep(int s) {}\n"
                            + "  public void setPointCount(int c) {}\n"
                            + "  public void " + t.get("pointRendererSetPointSizeMethod") + "(float s) {}\n"
                            + "  public void " + t.get("pointRendererSetPositionsMethod") + "(float[] p) {}\n"
                            + "  public void " + t.get("pointRendererSetIndicesMethod") + "(int[] i) {}\n"
                            + "  public void " + t.get("pointRendererUpdateMeshDataMethod") + "() {\n"
                            + "    if (" + probeType + ".current != null) {\n"
                            + "      if (" + probeType
                            + ".current.failNextPointUpload.compareAndSet(true, false)) throw new IllegalStateException(\"point upload fail\");\n"
                            + "      " + probeType + ".current.pointUploads.incrementAndGet();\n"
                            + "    }\n"
                            + "  }\n"
                            + "  public " + floatBufBinary + " " + t.get("pointRendererGetPositionsBufferMethod")
                            + "() { return buf; }\n"
                            + "}\n"));
            files.add(writeSource(
                    srcDir,
                    entityBinary,
                    "public class " + simpleName(entityBinary) + " {\n"
                            + "  private final " + rendererBinary + " renderer = new " + rendererBinary + "();\n"
                            + "  public " + rendererBinary + " getRenderer() { return renderer; }\n"
                            + "}\n"));
            files.add(writeSource(
                    srcDir,
                    entitiesBinary,
                    "public class " + simpleName(entitiesBinary) + " extends java.util.ArrayList<Object> {\n"
                            + "  public static void " + ReviewedResourceTable.hostSymbol("entities.addDefault")
                            + "(" + simpleName(entitiesBinary) + " list, " + entityBinary
                            + " entity, int idx, int mask, Object obj) {\n"
                            + "    list.add(entity);\n"
                            + "    if (" + probeType + ".current != null) " + probeType
                            + ".current.attachCalls.incrementAndGet();\n"
                            + "  }\n"
                            + "}\n"));
            files.add(writeSource(
                    srcDir,
                    linesBinary,
                    "public class " + simpleName(linesBinary) + " extends " + entityBinary + " {\n"
                            + "  public " + simpleName(linesBinary) + "(String name, " + shaderBinary + " shader) {}\n"
                            + "  public void " + t.get("simpleLinesSetupMethod")
                            + "(java.util.ArrayList lines, " + colorBinary + " color, float width, " + shaderBinary
                            + " shader, int mode) {\n"
                            + "    if (" + probeType + ".current != null) {\n"
                            + "      if (" + probeType
                            + ".current.failNextLineUpload.compareAndSet(true, false)) throw new IllegalStateException(\"line upload fail\");\n"
                            + "      " + probeType + ".current.lineUploads.incrementAndGet();\n"
                            + "    }\n"
                            + "  }\n"
                            + "}\n"));
            files.add(writeSource(
                    srcDir,
                    pointsBinary,
                    "public class " + simpleName(pointsBinary) + " extends " + entityBinary + " {\n"
                            + "  private final " + pointRendererBinary + " pointRenderer = new " + pointRendererBinary
                            + "();\n"
                            + "  public " + simpleName(pointsBinary) + "(String name, " + shaderBinary + " shader) {}\n"
                            + "  public " + pointRendererBinary + " getPointRenderer() { return pointRenderer; }\n"
                            + "}\n"));
            files.add(writeSource(
                    srcDir,
                    modelBinary,
                    "public class " + simpleName(modelBinary) + " {\n"
                            + "  private final " + entitiesBinary + " children = new " + entitiesBinary + "();\n"
                            + "  public " + entitiesBinary + " getChildren() { return children; }\n"
                            + "}\n"));
            files.add(writeSource(
                    srcDir,
                    sceneGraphBinary,
                    "public class " + simpleName(sceneGraphBinary) + " {\n"
                            + "  public void " + t.get("sceneGraphSetVolatileMethod") + "(" + entityBinary
                            + " entity) {\n"
                            + "    if (" + probeType + ".current != null) " + probeType
                            + ".current.setVolatileCalls.incrementAndGet();\n"
                            + "  }\n"
                            + "}\n"));
            files.add(writeSource(
                    srcDir,
                    viewContextBinary,
                    "public class " + simpleName(viewContextBinary) + " {\n"
                            + "  private final " + sceneGraphBinary + " sceneGraph = new " + sceneGraphBinary + "();\n"
                            + "  public final void repaintCanvas() {\n"
                            + "    if (" + probeType + ".current != null) " + probeType
                            + ".current.repaintCalls.incrementAndGet();\n"
                            + "  }\n"
                            + "  public final " + sceneGraphBinary + " getSceneGraph() { return sceneGraph; }\n"
                            + "}\n"));
            files.add(writeSource(
                    srcDir,
                    modelingViewBinary,
                    "public class " + simpleName(modelingViewBinary) + " extends " + viewContextBinary + " {\n"
                            + "  private final " + modelBinary + " model = new " + modelBinary + "();\n"
                            + "  public " + modelBinary + " getModel() { return model; }\n"
                            + "}\n"));
            files.add(writeSource(
                    srcDir,
                    mouseWrapBinary,
                    "public class " + simpleName(mouseWrapBinary) + " {\n"
                            + "  private final java.awt.event.MouseEvent awt;\n"
                            + "  public " + simpleName(mouseWrapBinary) + "(int button) {\n"
                            + "    java.awt.Component src = new java.awt.Panel();\n"
                            + "    this.awt = new java.awt.event.MouseEvent(src, java.awt.event.MouseEvent.MOUSE_PRESSED, 0L, 0, 0, 0, 1, false, button);\n"
                            + "  }\n"
                            + "  public java.awt.event.MouseEvent " + t.get("mouseEventAwtMethod")
                            + "() { return awt; }\n"
                            + "}\n"));
            files.add(writeSource(
                    srcDir,
                    keyWrapBinary,
                    "public class " + simpleName(keyWrapBinary) + " {\n"
                            + "  private final java.awt.event.KeyEvent awt;\n"
                            + "  public " + simpleName(keyWrapBinary) + "(int keyCode) {\n"
                            + "    java.awt.Component src = new java.awt.Panel();\n"
                            + "    this.awt = new java.awt.event.KeyEvent(src, java.awt.event.KeyEvent.KEY_PRESSED, 0L, 0, keyCode, (char) 0);\n"
                            + "  }\n"
                            + "  public java.awt.event.KeyEvent " + t.get("keyEventAwtMethod") + "() { return awt; }\n"
                            + "}\n"));
            files.add(writeSource(
                    srcDir,
                    actionPackBinary,
                    "public class " + simpleName(actionPackBinary) + " {\n"
                            + "  private final " + vec2Binary + " pos;\n"
                            + "  private final boolean pressed, dragged, moved, released, shift, ctrl, alt;\n"
                            + "  private final " + mouseWrapBinary + " mouse;\n"
                            + "  private final " + keyWrapBinary + " key;\n"
                            + "  public " + simpleName(actionPackBinary)
                            + "(float x, float y, boolean pressed, boolean dragged, boolean moved, boolean released, boolean shift, boolean ctrl, boolean alt, int button, int keyCode) {\n"
                            + "    this.pos = new " + vec2Binary + "(x, y);\n"
                            + "    this.pressed = pressed; this.dragged = dragged; this.moved = moved; this.released = released;\n"
                            + "    this.shift = shift; this.ctrl = ctrl; this.alt = alt;\n"
                            + "    this.mouse = button != 0 ? new " + mouseWrapBinary + "(button) : null;\n"
                            + "    this.key = keyCode != 0 ? new " + keyWrapBinary + "(keyCode) : null;\n"
                            + "  }\n"
                            + "  private void mark() { if (" + probeType + ".current != null) " + probeType
                            + ".current.actionPackCalls.incrementAndGet(); }\n"
                            + "  public " + vec2Binary + " " + t.get("actionPackPosOnCanvasMethod")
                            + "() { mark(); return pos; }\n"
                            + "  public boolean " + t.get("actionPackIsMousePressedMethod")
                            + "() { mark(); return pressed; }\n"
                            + "  public boolean " + t.get("actionPackIsMouseDraggedMethod")
                            + "() { mark(); return dragged; }\n"
                            + "  public boolean " + t.get("actionPackIsMouseMovedMethod")
                            + "() { mark(); return moved; }\n"
                            + "  public boolean " + t.get("actionPackIsMouseReleasedMethod")
                            + "() { mark(); return released; }\n"
                            + "  public boolean " + t.get("actionPackShiftMethod") + "() { mark(); return shift; }\n"
                            + "  public boolean " + t.get("actionPackCtrlMethod") + "() { mark(); return ctrl; }\n"
                            + "  public boolean " + t.get("actionPackAltMethod") + "() { mark(); return alt; }\n"
                            + "  public " + mouseWrapBinary + " " + t.get("actionPackMouseMethod")
                            + "() { mark(); return mouse; }\n"
                            + "  public " + keyWrapBinary + " " + t.get("actionPackKeyMethod")
                            + "() { mark(); return key; }\n"
                            + "}\n"));
            files.add(writeSource(
                    srcDir,
                    actionManagerBinary,
                    "public class " + simpleName(actionManagerBinary) + " {\n"
                            + "  private final " + viewContextBinary + " viewContext;\n"
                            + "  public " + simpleName(actionManagerBinary) + "(" + viewContextBinary
                            + " viewContext) { this.viewContext = viewContext; }\n"
                            + "  public final " + viewContextBinary + " getViewContext() {\n"
                            + "    if (" + probeType + ".current != null) " + probeType
                            + ".current.actionManagerGetViewContextCalls.incrementAndGet();\n"
                            + "    return viewContext;\n"
                            + "  }\n"
                            + "}\n"));

            final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
            assertNotNull(compiler, "JDK JavaCompiler required for test");
            final var diagnostics = new javax.tools.DiagnosticCollector<javax.tools.JavaFileObject>();
            try (StandardJavaFileManager fm =
                    compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
                final var units = fm.getJavaFileObjectsFromPaths(files);
                final List<String> options =
                        List.of("-classpath", System.getProperty("java.class.path"), "-d", outDir.toString());
                final boolean compiled = compiler.getTask(null, fm, diagnostics, options, null, units)
                        .call();
                assertTrue(compiled, () -> "synthetic host compile failed: " + diagnostics.getDiagnostics());
            }

            final URLClassLoader loader =
                    new URLClassLoader(
                            new URL[] {outDir.toUri().toURL()},
                            VerifiedCanvasOverlayHostOperationsTest.class.getClassLoader()) {
                        @Override
                        protected Class<?> loadClass(final String name, final boolean resolve)
                                throws ClassNotFoundException {
                            if (name.startsWith("com.live2d.")) {
                                synchronized (getClassLoadingLock(name)) {
                                    Class<?> loaded = findLoadedClass(name);
                                    if (loaded == null) {
                                        loaded = findClass(name);
                                    }
                                    if (resolve) {
                                        resolveClass(loaded);
                                    }
                                    return loaded;
                                }
                            }
                            return super.loadClass(name, resolve);
                        }
                    };
            final List<StaticSelector> selectors = List.of(
                    StaticSelector.method(
                            UiCanvasOverlayAliases.MODELING_VIEW_GET_MODEL,
                            t.get("modelingViewInternalName"),
                            "getModel",
                            "()L" + modelBinary.replace('.', '/') + ";",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            UiCanvasOverlayAliases.VIEW_CONTEXT_REPAINT_CANVAS,
                            t.get("viewContextInternalName"),
                            "repaintCanvas",
                            "()V",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            UiCanvasOverlayAliases.VIEW_CONTEXT_GET_SCENE_GRAPH,
                            t.get("viewContextInternalName"),
                            "getSceneGraph",
                            "()L" + sceneGraphBinary.replace('.', '/') + ";",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            UiCanvasOverlayAliases.ACTION_MANAGER_GET_VIEW_CONTEXT,
                            t.get("actionManagerInternalName"),
                            "getViewContext",
                            "()L" + t.get("viewContextInternalName") + ";",
                            StaticSelector.ACCESS_PUBLIC));
            final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                    CUBISM_VERSION,
                    CanvasOverlayVerificationManifest.ADAPTER_SLICE_ID,
                    Set.of(CanvasOverlayVerificationManifest.CAPABILITY_ID),
                    selectors,
                    loader);
            return new SyntheticHost(
                    loader,
                    resolver,
                    Class.forName(modelingViewBinary, false, loader),
                    Class.forName(actionManagerBinary, false, loader),
                    Class.forName(actionPackBinary, false, loader));
        }

        private static Path writeSource(final Path srcDir, final String binaryName, final String body)
                throws Exception {
            final int dot = binaryName.lastIndexOf('.');
            final String pkg = binaryName.substring(0, dot);
            final String simple = binaryName.substring(dot + 1);
            final Path file = srcDir.resolve(pkg.replace('.', '/')).resolve(simple + ".java");
            Files.createDirectories(file.getParent());
            Files.writeString(file, "package " + pkg + ";\n\n" + body, StandardCharsets.UTF_8);
            return file;
        }

        private static String simpleName(final String binaryName) {
            return binaryName.substring(binaryName.lastIndexOf('.') + 1);
        }
    }
}
