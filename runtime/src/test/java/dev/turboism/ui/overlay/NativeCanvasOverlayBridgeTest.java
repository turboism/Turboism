package dev.turboism.ui.overlay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.plugin.Registration;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

final class NativeCanvasOverlayBridgeTest {

    private static final NativeCanvasOverlayBridge.Handler NOOP_HANDLER = new NativeCanvasOverlayBridge.Handler() {
        @Override
        public void onUpdateScene(final Object modelingView, final Object glContext) {}

        @Override
        public boolean onMouseAction(final Object actionManager, final Object actionPack) {
            return false;
        }

        @Override
        public boolean onKeyPressed(final Object modelingView, final Object actionPack) {
            return false;
        }
    };

    @AfterEach
    void cleanSlots() {
        System.getProperties().remove(NativeCanvasOverlayBridge.UPDATE_SCENE_PROPERTY);
        System.getProperties().remove(NativeCanvasOverlayBridge.MOUSE_ACTION_PROPERTY);
        System.getProperties().remove(NativeCanvasOverlayBridge.KEY_PRESSED_PROPERTY);
        System.getProperties().remove(NativeCanvasOverlayBridge.FAILURE_PROPERTY);
    }

    @Test
    @SuppressWarnings("unchecked")
    void installsLoaderNeutralJdkFunctionalSlotsAndCleansUpOnClose() {
        final List<String> events = new ArrayList<>();
        final NativeCanvasOverlayBridge.Handler handler = new NativeCanvasOverlayBridge.Handler() {
            @Override
            public void onUpdateScene(final Object modelingView, final Object glContext) {
                events.add("scene:" + modelingView + ":" + glContext);
            }

            @Override
            public boolean onMouseAction(final Object actionManager, final Object actionPack) {
                events.add("mouse:" + actionManager + ":" + actionPack);
                return "consume".equals(actionPack);
            }

            @Override
            public boolean onKeyPressed(final Object modelingView, final Object actionPack) {
                events.add("key:" + modelingView + ":" + actionPack);
                return "ESC".equals(actionPack);
            }
        };

        try (Registration slots = NativeCanvasOverlayBridge.installStableSlots();
                Registration reg = NativeCanvasOverlayBridge.install(handler)) {
            final BiConsumer<Object, Object> sceneSlot = (BiConsumer<Object, Object>)
                    System.getProperties().get(NativeCanvasOverlayBridge.UPDATE_SCENE_PROPERTY);
            final BiPredicate<Object, Object> pointerSlot = (BiPredicate<Object, Object>)
                    System.getProperties().get(NativeCanvasOverlayBridge.MOUSE_ACTION_PROPERTY);
            final BiPredicate<Object, Object> keySlot = (BiPredicate<Object, Object>)
                    System.getProperties().get(NativeCanvasOverlayBridge.KEY_PRESSED_PROPERTY);

            assertNotNull(sceneSlot);
            assertNotNull(pointerSlot);
            assertNotNull(keySlot);

            sceneSlot.accept("view1", "gl1");
            assertTrue(pointerSlot.test("mgr", "consume"));
            assertFalse(pointerSlot.test("mgr", "ignore"));
            assertTrue(keySlot.test("view1", "ESC"));
            assertFalse(keySlot.test("view1", "A"));

            assertEquals(
                    List.of("scene:view1:gl1", "mouse:mgr:consume", "mouse:mgr:ignore", "key:view1:ESC", "key:view1:A"),
                    events);
        }

        assertNull(System.getProperties().get(NativeCanvasOverlayBridge.UPDATE_SCENE_PROPERTY));
        assertNull(System.getProperties().get(NativeCanvasOverlayBridge.MOUSE_ACTION_PROPERTY));
        assertNull(System.getProperties().get(NativeCanvasOverlayBridge.KEY_PRESSED_PROPERTY));
        assertNull(System.getProperties().get(NativeCanvasOverlayBridge.FAILURE_PROPERTY));
    }

    @Test
    void rejectsConcurrentSecondInstallationAndRecoversAfterClose() {
        final Registration first = NativeCanvasOverlayBridge.install(NOOP_HANDLER);
        try {
            assertThrows(IllegalStateException.class, () -> NativeCanvasOverlayBridge.install(NOOP_HANDLER));
        } finally {
            first.close();
        }
        try (Registration next = NativeCanvasOverlayBridge.install(NOOP_HANDLER)) {
            assertNotNull(next);
        }
    }

    @Test
    void partialPropertyPublicationRollsBackAndLeavesTheBridgeReusable() {
        final Properties original = System.getProperties();
        final ThrowOnFailurePropertyPut broken = new ThrowOnFailurePropertyPut(original);
        System.setProperties(broken);
        try {
            assertThrows(IllegalStateException.class, () -> NativeCanvasOverlayBridge.install(NOOP_HANDLER));
            assertFalse(broken.containsKey(NativeCanvasOverlayBridge.UPDATE_SCENE_PROPERTY));
            assertFalse(broken.containsKey(NativeCanvasOverlayBridge.MOUSE_ACTION_PROPERTY));
            assertFalse(broken.containsKey(NativeCanvasOverlayBridge.KEY_PRESSED_PROPERTY));
            assertFalse(broken.containsKey(NativeCanvasOverlayBridge.FAILURE_PROPERTY));
        } finally {
            System.setProperties(original);
        }

        try (Registration ignored = NativeCanvasOverlayBridge.install(NOOP_HANDLER)) {
            assertTrue(NativeCanvasOverlayBridge.activeGeneration() != 0L);
        }
    }

    @Test
    void installRollbackPropagatesFatalErrorWhenCleanupFailsWithFatal() {
        final Properties realProperties = System.getProperties();
        final OutOfMemoryError cleanupOom = new OutOfMemoryError("synthetic OOM during property cleanup");
        final Properties failingProperties = new Properties() {
            @Override
            public synchronized boolean remove(final Object key, final Object value) {
                if (NativeCanvasOverlayBridge.UPDATE_SCENE_PROPERTY.equals(key)) {
                    throw cleanupOom;
                }
                return super.remove(key, value);
            }
        };
        failingProperties.putAll(realProperties);
        failingProperties.put(NativeCanvasOverlayBridge.FAILURE_PROPERTY, new Object());

        try {
            System.setProperties(failingProperties);
            final OutOfMemoryError thrown =
                    assertThrows(OutOfMemoryError.class, () -> NativeCanvasOverlayBridge.install(NOOP_HANDLER));
            assertSame(cleanupOom, thrown, "Fatal cleanup error must be prioritized over ordinary install failure");
            assertEquals(1, thrown.getSuppressed().length);
            assertTrue(thrown.getSuppressed()[0] instanceof IllegalStateException);
        } finally {
            System.setProperties(realProperties);
        }

        try (Registration next = NativeCanvasOverlayBridge.install(NOOP_HANDLER)) {
            assertNotNull(next);
        }
    }

    @Test
    void closedGenerationCannotReactivateWhenANewerBridgeIsInstalled() {
        final Registration first = NativeCanvasOverlayBridge.install(NOOP_HANDLER);
        final long firstGeneration = NativeCanvasOverlayBridge.activeGeneration();
        assertTrue(NativeCanvasOverlayBridge.isGenerationActive(firstGeneration));
        first.close();
        assertFalse(NativeCanvasOverlayBridge.isGenerationActive(firstGeneration));

        final Registration second = NativeCanvasOverlayBridge.install(NOOP_HANDLER);
        try {
            final long secondGeneration = NativeCanvasOverlayBridge.activeGeneration();
            assertTrue(secondGeneration != firstGeneration);
            assertFalse(NativeCanvasOverlayBridge.isGenerationActive(firstGeneration));
            assertTrue(NativeCanvasOverlayBridge.isGenerationActive(secondGeneration));
        } finally {
            second.close();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void firstFailureReportsBurstIsSuppressedAndLaterIntervalReportsAgain() throws Exception {
        assertTrue(NativeCanvasOverlayBridge.shouldReport(1_000L, Long.MIN_VALUE));
        assertFalse(NativeCanvasOverlayBridge.shouldReport(1_000L, 1_000L));
        assertTrue(NativeCanvasOverlayBridge.shouldReport(1_000L + 30_000_000_000L, 1_000L));
        assertTrue(NativeCanvasOverlayBridge.shouldReport(Long.MIN_VALUE + 30_000_000_010L, Long.MAX_VALUE - 10L));

        final Registration installed = NativeCanvasOverlayBridge.install(NOOP_HANDLER);
        final Consumer<Object> failure =
                (Consumer<Object>) System.getProperties().get(NativeCanvasOverlayBridge.FAILURE_PROPERTY);
        final List<String> reported = new CopyOnWriteArrayList<>();
        try {
            RuntimeDiagnostics.clear();
            RuntimeDiagnostics.install(
                    (level, component, message, attached) -> reported.add(component + ":" + message));
            final Field sentinel = NativeCanvasOverlayBridge.class.getDeclaredField("LAST_FAILURE_REPORT");
            sentinel.setAccessible(true);
            final AtomicLong last = (AtomicLong) sentinel.get(null);

            last.set(Long.MIN_VALUE);
            failure.accept(new IllegalStateException("first failure"));
            assertEquals(1, reported.size());
            assertTrue(reported.get(0).contains("canvas-overlay:Canvas overlay hook failed safely"));

            failure.accept(new IllegalStateException("burst failure"));
            assertEquals(1, reported.size());

            last.set(Long.MIN_VALUE);
            failure.accept(new IllegalStateException("later failure"));
            assertEquals(2, reported.size());
        } finally {
            RuntimeDiagnostics.clear();
            installed.close();
        }
    }

    private static final class ThrowOnFailurePropertyPut extends Properties {
        private ThrowOnFailurePropertyPut(final Properties seed) {
            super();
            super.putAll(seed);
        }

        @Override
        public synchronized Object put(final Object key, final Object value) {
            if (NativeCanvasOverlayBridge.FAILURE_PROPERTY.equals(key)) {
                throw new IllegalStateException("injected failure property publication failure");
            }
            return super.put(key, value);
        }
    }
}
