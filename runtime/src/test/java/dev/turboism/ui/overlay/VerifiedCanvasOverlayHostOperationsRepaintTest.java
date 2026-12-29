package dev.turboism.ui.overlay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.UiCanvasOverlayAliases;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.OverlayContribution;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link VerifiedCanvasOverlayHostOperations#requestRepaint()} invokes the host repaint
 * directly when called on the Swing EDT and dispatches via {@link SwingUtilities#invokeLater}
 * when called from a non-EDT thread.
 */
final class VerifiedCanvasOverlayHostOperationsRepaintTest {

    public static final class FakeModelingView {
        private final AtomicInteger repaintCount = new AtomicInteger();
        private final AtomicBoolean allRepaintsOnEdt = new AtomicBoolean(true);
        private volatile CountDownLatch repaintLatch;

        public Object getModel() {
            return null;
        }

        public void repaintCanvas() {
            if (!SwingUtilities.isEventDispatchThread()) {
                allRepaintsOnEdt.set(false);
            }
            repaintCount.incrementAndGet();
            final CountDownLatch latch = repaintLatch;
            if (latch != null) {
                latch.countDown();
            }
        }

        public Object getSceneGraph() {
            return null;
        }

        public Object getViewContext() {
            return this;
        }
    }

    @Test
    void requestRepaintRunsOnEdtWhenCalledFromEdtOrBackgroundThread() throws Exception {
        final String fakeInternal = FakeModelingView.class.getName().replace('.', '/');
        final List<StaticSelector> selectors = List.of(
                StaticSelector.method(
                        UiCanvasOverlayAliases.MODELING_VIEW_GET_MODEL,
                        fakeInternal,
                        "getModel",
                        "()Ljava/lang/Object;",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.method(
                        UiCanvasOverlayAliases.VIEW_CONTEXT_REPAINT_CANVAS,
                        fakeInternal,
                        "repaintCanvas",
                        "()V",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.method(
                        UiCanvasOverlayAliases.VIEW_CONTEXT_GET_SCENE_GRAPH,
                        fakeInternal,
                        "getSceneGraph",
                        "()Ljava/lang/Object;",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.method(
                        UiCanvasOverlayAliases.ACTION_MANAGER_GET_VIEW_CONTEXT,
                        fakeInternal,
                        "getViewContext",
                        "()Ljava/lang/Object;",
                        StaticSelector.ACCESS_PUBLIC));

        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                "5.3.05",
                "ui-canvas-overlay",
                Set.of("ui.canvas.overlay"),
                selectors,
                FakeModelingView.class.getClassLoader());

        final VerifiedCanvasOverlayHostOperations hostOps = new VerifiedCanvasOverlayHostOperations(resolver);
        final FakeModelingView fakeView = new FakeModelingView();
        final CanvasOverlayEntry entry = new CanvasOverlayEntry(new OverlayContribution("repaint.test", "canvas", 100));

        try (Registration slots = NativeCanvasOverlayBridge.installStableSlots();
                Registration installed = hostOps.install(List.of(entry))) {
            @SuppressWarnings("unchecked")
            final BiConsumer<Object, Object> updateSceneHook = (BiConsumer<Object, Object>)
                    System.getProperties().get(NativeCanvasOverlayBridge.UPDATE_SCENE_PROPERTY);
            // Bind boundModelingView via the bridge's onUpdateScene hook
            updateSceneHook.accept(fakeView, null);

            // 1. Direct EDT call invokes repaintCanvas synchronously on EDT
            SwingUtilities.invokeAndWait(hostOps::requestRepaint);
            assertEquals(1, fakeView.repaintCount.get());
            assertTrue(fakeView.allRepaintsOnEdt.get());

            // 2. Background thread call dispatches repaintCanvas onto EDT via SwingUtilities.invokeLater
            final CountDownLatch offEdtLatch = new CountDownLatch(1);
            fakeView.repaintLatch = offEdtLatch;
            CompletableFuture.runAsync(() -> {
                        assertFalse(SwingUtilities.isEventDispatchThread());
                        hostOps.requestRepaint();
                    })
                    .get(3, TimeUnit.SECONDS);

            assertTrue(offEdtLatch.await(3, TimeUnit.SECONDS), "Expected off-EDT repaint to execute on EDT");
            assertEquals(2, fakeView.repaintCount.get());
            assertTrue(fakeView.allRepaintsOnEdt.get(), "All repaintCanvas invocations must run on Swing EDT");
        }
    }
}
