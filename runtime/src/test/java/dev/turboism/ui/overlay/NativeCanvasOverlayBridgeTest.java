package dev.turboism.ui.overlay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.plugin.Registration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

final class NativeCanvasOverlayBridgeTest {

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
}
