package dev.turboism.ui.overlay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.ui.CanvasOverlayPointerListener;
import dev.turboism.sdk.ui.CanvasOverlayScene;
import dev.turboism.sdk.ui.CanvasPointerButton;
import dev.turboism.sdk.ui.CanvasPointerDisposition;
import dev.turboism.sdk.ui.CanvasPointerEvent;
import dev.turboism.sdk.ui.OverlayContribution;
import dev.turboism.sdk.ui.appearance.UiColor;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class CanvasOverlayDispatcherTest {

    private static final UiColor COLOR_A = new UiColor(1.0F, 0.0F, 0.0F, 1.0F);
    private static final UiColor COLOR_B = new UiColor(0.0F, 1.0F, 0.0F, 1.0F);

    @Test
    void dispatchesPointerPressInDescendingPriorityAndFallsThroughOnYielded() {
        final CanvasOverlayDispatcher dispatcher = new CanvasOverlayDispatcher();
        final List<String> order = new ArrayList<>();

        final CanvasOverlayEntry lower = new CanvasOverlayEntry(new OverlayContribution("vbd", "canvas", 100));
        lower.setPointerListener(new CanvasOverlayPointerListener() {
            @Override
            public CanvasPointerDisposition onPointerPress(final CanvasPointerEvent event) {
                order.add("vbd:press");
                return CanvasPointerDisposition.CONSUMED;
            }

            @Override
            public CanvasPointerDisposition onPointerMove(final CanvasPointerEvent event) {
                order.add("vbd:move");
                return CanvasPointerDisposition.CONSUMED;
            }

            @Override
            public CanvasPointerDisposition onPointerRelease(final CanvasPointerEvent event) {
                order.add("vbd:release");
                return CanvasPointerDisposition.CONSUMED;
            }
        });

        final CanvasOverlayEntry higher = new CanvasOverlayEntry(new OverlayContribution("ik", "canvas", 140));
        higher.setPointerListener(new CanvasOverlayPointerListener() {
            @Override
            public CanvasPointerDisposition onPointerPress(final CanvasPointerEvent event) {
                order.add("ik:yield");
                return CanvasPointerDisposition.YIELDED;
            }
        });

        dispatcher.updateEntries(List.of(lower, higher));

        final CanvasPointerEvent press =
                new CanvasPointerEvent(new Point2(10, 20), CanvasPointerButton.PRIMARY, false, false, false);
        assertTrue(dispatcher.dispatchPointerPress(press));
        assertTrue(dispatcher.hasActiveDragCapture());
        assertTrue(dispatcher.dispatchPointerMove(press));
        assertTrue(dispatcher.dispatchPointerRelease(press));
        assertFalse(dispatcher.hasActiveDragCapture());

        assertEquals(List.of("ik:yield", "vbd:press", "vbd:move", "vbd:release"), order);
    }

    @Test
    void returnsFalseWhenAllOverlaysIgnoreSoNativeToolsReceiveEvent() {
        final CanvasOverlayDispatcher dispatcher = new CanvasOverlayDispatcher();
        final CanvasOverlayEntry entry = new CanvasOverlayEntry(new OverlayContribution("a", "canvas", 100));
        entry.setPointerListener(new CanvasOverlayPointerListener() {});
        dispatcher.updateEntries(List.of(entry));

        final CanvasPointerEvent event =
                new CanvasPointerEvent(new Point2(0, 0), CanvasPointerButton.PRIMARY, false, false, false);
        assertFalse(dispatcher.dispatchPointerPress(event));
        assertFalse(dispatcher.hasActiveDragCapture());
        assertFalse(dispatcher.dispatchPointerMove(event));
        assertFalse(dispatcher.dispatchPointerRelease(event));
    }

    @Test
    void escapeAndSecondaryClickCancelActiveDragCapture() {
        final CanvasOverlayDispatcher dispatcher = new CanvasOverlayDispatcher();
        final AtomicInteger cancels = new AtomicInteger();

        final CanvasOverlayEntry entry = new CanvasOverlayEntry(new OverlayContribution("drag", "canvas", 100));
        entry.setPointerListener(new CanvasOverlayPointerListener() {
            @Override
            public CanvasPointerDisposition onPointerPress(final CanvasPointerEvent event) {
                return CanvasPointerDisposition.CONSUMED;
            }

            @Override
            public boolean onDragCancel() {
                cancels.incrementAndGet();
                return true;
            }
        });
        dispatcher.updateEntries(List.of(entry));

        final CanvasPointerEvent primary =
                new CanvasPointerEvent(new Point2(5, 5), CanvasPointerButton.PRIMARY, false, false, false);
        final CanvasPointerEvent secondary =
                new CanvasPointerEvent(new Point2(5, 5), CanvasPointerButton.SECONDARY, false, false, false);

        assertTrue(dispatcher.dispatchPointerPress(primary));
        assertTrue(dispatcher.dispatchCancel());
        assertFalse(dispatcher.hasActiveDragCapture());
        assertEquals(1, cancels.get());

        // Cancel with no active drag returns false so native Escape works normally.
        assertFalse(dispatcher.dispatchCancel());

        // Secondary click during active drag cancels and consumes.
        assertTrue(dispatcher.dispatchPointerPress(primary));
        assertTrue(dispatcher.dispatchPointerPress(secondary));
        assertFalse(dispatcher.hasActiveDragCapture());
        assertEquals(2, cancels.get());
    }

    @Test
    void containsExceptionsFromMisbehavingPluginListenersFailOpen() {
        final CanvasOverlayDispatcher dispatcher = new CanvasOverlayDispatcher();

        final CanvasOverlayEntry broken = new CanvasOverlayEntry(new OverlayContribution("broken", "canvas", 200));
        broken.setPointerListener(new CanvasOverlayPointerListener() {
            @Override
            public CanvasPointerDisposition onPointerPress(final CanvasPointerEvent event) {
                throw new IllegalStateException("boom");
            }
        });

        final CanvasOverlayEntry healthy = new CanvasOverlayEntry(new OverlayContribution("healthy", "canvas", 100));
        healthy.setPointerListener(new CanvasOverlayPointerListener() {
            @Override
            public CanvasPointerDisposition onPointerPress(final CanvasPointerEvent event) {
                return CanvasPointerDisposition.CONSUMED;
            }
        });

        dispatcher.updateEntries(List.of(broken, healthy));
        final CanvasPointerEvent event =
                new CanvasPointerEvent(new Point2(1, 2), CanvasPointerButton.PRIMARY, false, false, false);
        assertTrue(dispatcher.dispatchPointerPress(event));
    }

    @Test
    void mergedSceneOrdersAscendingByPriorityAndTessellatesCircles() {
        final CanvasOverlayDispatcher dispatcher = new CanvasOverlayDispatcher();

        final CanvasOverlayEntry low = new CanvasOverlayEntry(new OverlayContribution("low", "canvas", 100));
        low.updateScene(new CanvasOverlayScene(
                List.of(new CanvasOverlayScene.LineLayer(
                        List.of(List.of(new Point2(0, 0), new Point2(10, 0))), COLOR_A, 2.0F)),
                List.of(),
                List.of()));

        final CanvasOverlayEntry high = new CanvasOverlayEntry(new OverlayContribution("high", "canvas", 140));
        high.updateScene(new CanvasOverlayScene(
                List.of(),
                List.of(new CanvasOverlayScene.PointLayer(List.of(new Point2(5, 5)), 8, COLOR_B, COLOR_A)),
                List.of(new CanvasOverlayScene.CircleLayer(new Point2(0, 0), 25.0F, COLOR_B, 1.5F, 16))));

        dispatcher.updateEntries(List.of(high, low));
        final CanvasOverlayScene merged = dispatcher.mergedScene();
        assertEquals(2, merged.lineLayers().size());
        assertEquals(COLOR_A, merged.lineLayers().get(0).color());
        assertEquals(COLOR_B, merged.lineLayers().get(1).color());
        assertEquals(17, merged.lineLayers().get(1).polylines().get(0).size());
        assertEquals(1, merged.pointLayers().size());
        assertTrue(merged.circleLayers().isEmpty());
    }

    @Test
    void sceneVersionIncrementsOnMutationsAndMergedSceneCachesTessellatedSnapshot() {
        final CanvasOverlayDispatcher dispatcher = new CanvasOverlayDispatcher();
        assertEquals(0L, dispatcher.sceneVersion());
        assertSame(CanvasOverlayScene.EMPTY, dispatcher.mergedScene());
        assertEquals(0L, dispatcher.mergeCount());

        final CanvasOverlayEntry entry = new CanvasOverlayEntry(new OverlayContribution("circle", "canvas", 100));
        entry.updateScene(new CanvasOverlayScene(
                List.of(),
                List.of(),
                List.of(new CanvasOverlayScene.CircleLayer(new Point2(0, 0), 12.0F, COLOR_A, 1.5F, 16))));

        dispatcher.updateEntries(List.of(entry));
        final long v1 = dispatcher.sceneVersion();
        assertEquals(1L, v1);

        final CanvasOverlayScene first = dispatcher.mergedScene();
        assertEquals(1L, dispatcher.mergeCount());
        for (int i = 0; i < 100; i++) {
            assertSame(first, dispatcher.mergedScene());
        }
        assertEquals(1L, dispatcher.mergeCount());

        // Event-driven scene update bumps version and invalidates cache.
        entry.updateScene(new CanvasOverlayScene(
                List.of(new CanvasOverlayScene.LineLayer(
                        List.of(List.of(new Point2(1, 2), new Point2(3, 4))), COLOR_B, 2.0F)),
                List.of(),
                List.of()));
        final long v2 = dispatcher.sceneVersion();
        assertEquals(2L, v2);
        final CanvasOverlayScene second = dispatcher.mergedScene();
        assertEquals(2L, dispatcher.mergeCount());
        assertEquals(1, second.lineLayers().size());
        assertEquals(COLOR_B, second.lineLayers().get(0).color());
        for (int i = 0; i < 20; i++) {
            assertSame(second, dispatcher.mergedScene());
        }
        assertEquals(2L, dispatcher.mergeCount());

        // Clear bumps version and resets merged scene to EMPTY.
        entry.clear();
        assertEquals(3L, dispatcher.sceneVersion());
        assertSame(CanvasOverlayScene.EMPTY, dispatcher.mergedScene());
        assertEquals(3L, dispatcher.mergeCount());

        // Detaching entry stops further mutations from bumping this dispatcher's version.
        dispatcher.updateEntries(List.of());
        final long v4 = dispatcher.sceneVersion();
        assertEquals(4L, v4);
        entry.updateScene(new CanvasOverlayScene(
                List.of(new CanvasOverlayScene.LineLayer(
                        List.of(List.of(new Point2(5, 6), new Point2(7, 8))), COLOR_A, 1.0F)),
                List.of(),
                List.of()));
        assertEquals(v4, dispatcher.sceneVersion());
    }

    @Test
    void hasPointerListenersTracksDynamicAttachmentDetachmentAndClear() {
        final CanvasOverlayDispatcher dispatcher = new CanvasOverlayDispatcher();
        assertFalse(dispatcher.hasPointerListeners());

        final CanvasOverlayEntry first = new CanvasOverlayEntry(new OverlayContribution("first", "canvas", 100));
        final CanvasOverlayEntry second = new CanvasOverlayEntry(new OverlayContribution("second", "canvas", 200));
        dispatcher.updateEntries(List.of(first, second));
        assertFalse(dispatcher.hasPointerListeners());

        final CanvasOverlayPointerListener listenerA = new CanvasOverlayPointerListener() {};
        final CanvasOverlayPointerListener listenerB = new CanvasOverlayPointerListener() {};

        first.setPointerListener(listenerA);
        assertTrue(dispatcher.hasPointerListeners());

        second.setPointerListener(listenerB);
        assertTrue(dispatcher.hasPointerListeners());

        first.setPointerListener(null);
        assertTrue(dispatcher.hasPointerListeners());

        second.clear();
        assertFalse(dispatcher.hasPointerListeners());

        first.setPointerListener(listenerA);
        assertTrue(dispatcher.hasPointerListeners());

        dispatcher.updateEntries(List.of(second));
        assertFalse(dispatcher.hasPointerListeners());
    }

    @Test
    void sceneRevisionIncrementsMonotonicallyAndMergedSceneCachesUntilChanged() {
        final CanvasOverlayDispatcher dispatcher = new CanvasOverlayDispatcher();
        final CanvasOverlayEntry entry = new CanvasOverlayEntry(new OverlayContribution("rev", "canvas", 100));
        assertEquals(0L, entry.sceneRevision());

        final long initialRev = dispatcher.sceneRevision();
        final CanvasOverlayScene empty1 = dispatcher.mergedScene();
        final CanvasOverlayScene empty2 = dispatcher.mergedScene();
        assertSame(empty1, empty2);
        assertEquals(initialRev, dispatcher.sceneRevision());

        dispatcher.updateEntries(List.of(entry));
        final long afterBindRev = dispatcher.sceneRevision();
        assertTrue(afterBindRev > initialRev);

        entry.updateScene(new CanvasOverlayScene(
                List.of(new CanvasOverlayScene.LineLayer(
                        List.of(List.of(new Point2(0, 0), new Point2(10, 0))), COLOR_A, 2.0F)),
                List.of(),
                List.of()));
        assertEquals(1L, entry.sceneRevision());

        final CanvasOverlayScene firstMerged = dispatcher.mergedScene();
        final long afterFirstUpdateRev = dispatcher.sceneRevision();
        assertTrue(afterFirstUpdateRev > afterBindRev);
        assertEquals(1, firstMerged.lineLayers().size());

        // Repeated calls with no mutation return the exact cached instance
        assertSame(firstMerged, dispatcher.mergedScene());
        assertEquals(afterFirstUpdateRev, dispatcher.sceneRevision());

        // Explicit dirty mark advances revision and invalidates cache
        dispatcher.markSceneDirty();
        final long afterDirtyRev = dispatcher.sceneRevision();
        assertTrue(afterDirtyRev > afterFirstUpdateRev);
        final CanvasOverlayScene rebuilt = dispatcher.mergedScene();
        assertNotSame(firstMerged, rebuilt);
        assertSame(rebuilt, dispatcher.mergedScene());

        // Clearing entry advances revision and returns empty scene
        entry.clear();
        assertEquals(2L, entry.sceneRevision());
        final CanvasOverlayScene cleared = dispatcher.mergedScene();
        assertTrue(dispatcher.sceneRevision() > afterDirtyRev);
        assertTrue(cleared.isEmpty());
    }

    @Test
    void detachingPointerListenerCancelsPreviousListenerBeforeClearingReference() {
        final CanvasOverlayDispatcher dispatcher = new CanvasOverlayDispatcher();
        final AtomicInteger cancels = new AtomicInteger();

        final CanvasOverlayEntry entry = new CanvasOverlayEntry(new OverlayContribution("detach", "canvas", 100));
        entry.bindHostCallbacks(() -> {}, () -> dispatcher.cancelDragFor(entry.id()));

        final CanvasOverlayPointerListener listener = new CanvasOverlayPointerListener() {
            @Override
            public CanvasPointerDisposition onPointerPress(final CanvasPointerEvent event) {
                return CanvasPointerDisposition.CONSUMED;
            }

            @Override
            public boolean onDragCancel() {
                cancels.incrementAndGet();
                return true;
            }
        };
        entry.setPointerListener(listener);
        dispatcher.updateEntries(List.of(entry));

        final CanvasPointerEvent primary =
                new CanvasPointerEvent(new Point2(4, 6), CanvasPointerButton.PRIMARY, false, false, false);
        assertTrue(dispatcher.dispatchPointerPress(primary));
        assertTrue(dispatcher.hasActiveDragCapture());

        entry.setPointerListener(null);

        assertFalse(dispatcher.hasActiveDragCapture());
        assertNull(entry.pointerListener());
        assertEquals(1, cancels.get());
    }

    @Test
    void replacingPointerListenerCancelsOldListenerOnlyAndPreservesSameListenerDrag() {
        final CanvasOverlayDispatcher dispatcher = new CanvasOverlayDispatcher();
        final AtomicInteger cancelsA = new AtomicInteger();
        final AtomicInteger cancelsB = new AtomicInteger();

        final CanvasOverlayEntry entry = new CanvasOverlayEntry(new OverlayContribution("replace", "canvas", 100));
        entry.bindHostCallbacks(() -> {}, () -> dispatcher.cancelDragFor(entry.id()));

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
        entry.setPointerListener(listenerA);
        dispatcher.updateEntries(List.of(entry));

        final CanvasPointerEvent primary =
                new CanvasPointerEvent(new Point2(4, 6), CanvasPointerButton.PRIMARY, false, false, false);
        assertTrue(dispatcher.dispatchPointerPress(primary));
        assertTrue(dispatcher.hasActiveDragCapture());

        entry.setPointerListener(listenerB);

        assertFalse(dispatcher.hasActiveDragCapture());
        assertSame(listenerB, entry.pointerListener());
        assertEquals(1, cancelsA.get());
        assertEquals(0, cancelsB.get());

        // Re-setting the exact same listener instance does not cancel an active drag.
        assertTrue(dispatcher.dispatchPointerPress(primary));
        assertTrue(dispatcher.hasActiveDragCapture());
        entry.setPointerListener(listenerB);
        assertTrue(dispatcher.hasActiveDragCapture());
        assertEquals(0, cancelsB.get());
    }

    @Test
    void reentrantSetPointerListenerInsideOnDragCancelPreservesInnerUpdate() {
        final CanvasOverlayDispatcher dispatcher = new CanvasOverlayDispatcher();
        final AtomicInteger cancelsA = new AtomicInteger();
        final AtomicInteger cancelsB = new AtomicInteger();
        final AtomicInteger cancelsC = new AtomicInteger();

        final CanvasOverlayEntry entry = new CanvasOverlayEntry(new OverlayContribution("reentrant", "canvas", 100));
        entry.bindHostCallbacks(() -> {}, () -> dispatcher.cancelDragFor(entry.id()));

        final CanvasOverlayPointerListener listenerB = new CanvasOverlayPointerListener() {
            @Override
            public boolean onDragCancel() {
                cancelsB.incrementAndGet();
                return true;
            }
        };
        final CanvasOverlayPointerListener listenerC = new CanvasOverlayPointerListener() {
            @Override
            public boolean onDragCancel() {
                cancelsC.incrementAndGet();
                return true;
            }
        };
        final CanvasOverlayPointerListener listenerA = new CanvasOverlayPointerListener() {
            @Override
            public CanvasPointerDisposition onPointerPress(final CanvasPointerEvent event) {
                return CanvasPointerDisposition.CONSUMED;
            }

            @Override
            public boolean onDragCancel() {
                cancelsA.incrementAndGet();
                entry.setPointerListener(listenerC);
                return true;
            }
        };

        entry.setPointerListener(listenerA);
        dispatcher.updateEntries(List.of(entry));

        final CanvasPointerEvent primary =
                new CanvasPointerEvent(new Point2(2, 3), CanvasPointerButton.PRIMARY, false, false, false);
        assertTrue(dispatcher.dispatchPointerPress(primary));
        assertTrue(dispatcher.hasActiveDragCapture());

        entry.setPointerListener(listenerB);

        assertFalse(dispatcher.hasActiveDragCapture());
        assertSame(listenerC, entry.pointerListener());
        assertEquals(1, cancelsA.get());
        assertEquals(0, cancelsB.get());
        assertEquals(0, cancelsC.get());
    }

    @Test
    void setPointerListenerUpdatesReferenceEvenIfCancelCallbackThrows() {
        final CanvasOverlayEntry entry = new CanvasOverlayEntry(new OverlayContribution("throw", "canvas", 100));
        entry.bindHostCallbacks(() -> {}, () -> {
            throw new IllegalStateException("cancel failure");
        });

        final CanvasOverlayPointerListener listenerA = new CanvasOverlayPointerListener() {};
        final CanvasOverlayPointerListener listenerB = new CanvasOverlayPointerListener() {};
        entry.setPointerListener(listenerA);

        assertThrows(IllegalStateException.class, () -> entry.setPointerListener(listenerB));
        assertSame(listenerB, entry.pointerListener());
    }

    @Test
    void hasPointerListenersTracksAttachDetachClearAndEntryRemovalEventDriven() {
        final CanvasOverlayDispatcher dispatcher = new CanvasOverlayDispatcher();
        assertFalse(dispatcher.hasPointerListeners());
        assertFalse(dispatcher.hasActiveDragCapture());

        final CanvasOverlayEntry entryA = new CanvasOverlayEntry(new OverlayContribution("a", "canvas", 100));
        final CanvasOverlayEntry entryB = new CanvasOverlayEntry(new OverlayContribution("b", "canvas", 200));
        entryA.bindHostCallbacks(() -> {}, () -> dispatcher.cancelDragFor(entryA.id()));
        entryB.bindHostCallbacks(() -> {}, () -> dispatcher.cancelDragFor(entryB.id()));

        dispatcher.updateEntries(List.of(entryA, entryB));
        assertFalse(dispatcher.hasPointerListeners());

        final CanvasOverlayPointerListener capturingListener = new CanvasOverlayPointerListener() {
            @Override
            public CanvasPointerDisposition onPointerPress(final CanvasPointerEvent event) {
                return CanvasPointerDisposition.CONSUMED;
            }
        };
        final CanvasOverlayPointerListener passiveListener = new CanvasOverlayPointerListener() {};

        // Dynamic attach on entryA flips flag to true immediately
        entryA.setPointerListener(capturingListener);
        assertTrue(dispatcher.hasPointerListeners());

        // Second listener attached on entryB; detaching entryA keeps flag true
        entryB.setPointerListener(passiveListener);
        assertTrue(dispatcher.hasPointerListeners());
        entryA.setPointerListener(null);
        assertTrue(dispatcher.hasPointerListeners());

        // Removing entryB drops flag to false and unbinds its listener-change callback
        dispatcher.updateEntries(List.of(entryA));
        assertFalse(dispatcher.hasPointerListeners());
        entryB.setPointerListener(null);
        entryB.setPointerListener(passiveListener);
        assertFalse(dispatcher.hasPointerListeners());

        // Re-attach on entryA, capture drag, then clear() resets both listener and drag flags
        entryA.setPointerListener(capturingListener);
        assertTrue(dispatcher.hasPointerListeners());
        final CanvasPointerEvent press =
                new CanvasPointerEvent(new Point2(1, 1), CanvasPointerButton.PRIMARY, false, false, false);
        assertTrue(dispatcher.dispatchPointerPress(press));
        assertTrue(dispatcher.hasActiveDragCapture());

        entryA.clear();
        assertFalse(dispatcher.hasPointerListeners());
        assertFalse(dispatcher.hasActiveDragCapture());

        // Pre-attached listener before updateEntries is detected immediately on registration
        final CanvasOverlayEntry preAttached = new CanvasOverlayEntry(new OverlayContribution("pre", "canvas", 50));
        preAttached.setPointerListener(passiveListener);
        dispatcher.updateEntries(List.of(preAttached));
        assertTrue(dispatcher.hasPointerListeners());

        dispatcher.updateEntries(List.of());
        assertFalse(dispatcher.hasPointerListeners());
    }
}
