package dev.turboism.ui.overlay;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.plugin.Registration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import org.junit.jupiter.api.Test;

final class NativeBoundingBoxOverlayButtonBridgeStableSlotTest {

    @Test
    void stableSlotsRemainIdentityStableAcrossPluginRegistrationAndReload() {
        System.getProperties().remove(NativeBoundingBoxOverlayButtonBridge.SETUP_PROPERTY);
        System.getProperties().remove(NativeBoundingBoxOverlayButtonBridge.FAILURE_PROPERTY);
        try (Registration stable = NativeBoundingBoxOverlayButtonBridge.installStableSlots()) {
            final Object setupSlot = System.getProperties().get(NativeBoundingBoxOverlayButtonBridge.SETUP_PROPERTY);
            final Object failureSlot =
                    System.getProperties().get(NativeBoundingBoxOverlayButtonBridge.FAILURE_PROPERTY);
            assertNotNull(setupSlot, "stable setup slot must be installed before weaving");
            assertNotNull(failureSlot, "stable failure slot must be installed before weaving");

            @SuppressWarnings("unchecked")
            final BiFunction<Object, Object, Object> cachedSlot = (BiFunction<Object, Object, Object>) setupSlot;

            // Invoking cached slot before any plugin registers returns empty array (no cached null).
            final Object[] beforeRegister = (Object[]) cachedSlot.apply("overlay", "scene");
            assertEquals(0, beforeRegister.length);

            // First plugin registration routes through the exact same cached slot instance.
            final AtomicInteger firstCalls = new AtomicInteger();
            try (Registration first = NativeBoundingBoxOverlayButtonBridge.install((overlay, scene) -> {
                firstCalls.incrementAndGet();
                return new Object[] {"btn-1"};
            })) {
                assertSame(setupSlot, System.getProperties().get(NativeBoundingBoxOverlayButtonBridge.SETUP_PROPERTY));
                assertArrayEquals(new Object[] {"btn-1"}, (Object[]) cachedSlot.apply("overlay", "scene"));
                assertEquals(1, firstCalls.get());
            }

            // After first plugin closes, cached slot returns empty array again.
            assertEquals(0, ((Object[]) cachedSlot.apply("overlay", "scene")).length);

            // Second plugin registration (reload) routes through the exact same cached slot instance.
            final AtomicInteger secondCalls = new AtomicInteger();
            try (Registration second = NativeBoundingBoxOverlayButtonBridge.install((overlay, scene) -> {
                secondCalls.incrementAndGet();
                return new Object[] {"btn-2"};
            })) {
                assertSame(setupSlot, System.getProperties().get(NativeBoundingBoxOverlayButtonBridge.SETUP_PROPERTY));
                assertArrayEquals(new Object[] {"btn-2"}, (Object[]) cachedSlot.apply("overlay", "scene"));
                assertEquals(1, secondCalls.get());
            }
        }
        assertNull(System.getProperties().get(NativeBoundingBoxOverlayButtonBridge.SETUP_PROPERTY));
        assertNull(System.getProperties().get(NativeBoundingBoxOverlayButtonBridge.FAILURE_PROPERTY));
    }
}
