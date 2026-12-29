package dev.turboism.adapter.cubism.customtree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.reflect.HostSlotRegistry;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

final class CustomTreeSlotBridgeSupportTest {

    private static final String SLOT_A = "turboism.test.customtree.slot-a";
    private static final String SLOT_B = "turboism.test.customtree.slot-b";
    private static final String SLOT_C = "turboism.test.customtree.slot-c";

    @Test
    void installsDispatchesAndReleasesSlotsCleanly() {
        final CustomTreeSlotBridgeSupport support =
                new CustomTreeSlotBridgeSupport("already installed", "slot occupied: ");
        final AtomicInteger biCalls = new AtomicInteger();
        final AtomicInteger consumerCalls = new AtomicInteger();
        final AtomicBoolean uiClosed = new AtomicBoolean();
        final AtomicBoolean listenerAttached = new AtomicBoolean();
        final AtomicBoolean beforeCloseCalled = new AtomicBoolean();

        final BiConsumer<Object, Object> biSlot = support.biConsumerSlot((a, b) -> biCalls.incrementAndGet());
        final Consumer<Object> consumerSlot = support.consumerSlot(v -> consumerCalls.incrementAndGet());
        final Predicate<Object> predSlot = support.predicateSlot("match"::equals);

        // Before install, active guard suppresses dispatch and predicate returns false.
        biSlot.accept("x", "y");
        consumerSlot.accept("x");
        assertFalse(predSlot.test("match"));
        assertEquals(0, biCalls.get());
        assertEquals(0, consumerCalls.get());

        final Map<String, Object> slots = new LinkedHashMap<>();
        slots.put(SLOT_A, biSlot);
        slots.put(SLOT_B, consumerSlot);
        slots.put(SLOT_C, predSlot);

        support.install(slots, () -> () -> uiClosed.set(true), () -> listenerAttached.set(true));
        try {
            assertTrue(listenerAttached.get());
            final Properties props = HostSlotRegistry.backingProperties();
            assertSame(biSlot, props.get(SLOT_A));
            assertSame(consumerSlot, props.get(SLOT_B));
            assertSame(predSlot, props.get(SLOT_C));

            biSlot.accept("x", "y");
            consumerSlot.accept("x");
            assertTrue(predSlot.test("match"));
            assertFalse(predSlot.test("other"));
            assertEquals(1, biCalls.get());
            assertEquals(1, consumerCalls.get());

            assertThrows(IllegalStateException.class, () -> support.install(slots, () -> () -> {}, () -> {}));
        } finally {
            support.close(() -> listenerAttached.set(false), () -> beforeCloseCalled.set(true));
        }

        assertFalse(listenerAttached.get());
        assertTrue(beforeCloseCalled.get());
        assertTrue(uiClosed.get());
        final Properties props = HostSlotRegistry.backingProperties();
        assertNull(props.get(SLOT_A));
        assertNull(props.get(SLOT_B));
        assertNull(props.get(SLOT_C));

        // After close, dispatch is inactive again.
        biSlot.accept("x", "y");
        assertEquals(1, biCalls.get());
        assertFalse(predSlot.test("match"));
    }

    @Test
    void detectsSlotConflictWithoutMutatingExistingSlots() {
        final Properties props = HostSlotRegistry.backingProperties();
        final Object sentinel = new Object();
        synchronized (props) {
            HostSlotRegistry.put(props, SLOT_B, sentinel);
        }
        try {
            final CustomTreeSlotBridgeSupport support =
                    new CustomTreeSlotBridgeSupport("already installed", "slot occupied: ");
            final Map<String, Object> slots = new LinkedHashMap<>();
            slots.put(SLOT_A, support.consumerSlot(v -> {}));
            slots.put(SLOT_B, support.consumerSlot(v -> {}));

            final IllegalStateException error =
                    assertThrows(IllegalStateException.class, () -> support.install(slots, () -> () -> {}, () -> {}));
            assertTrue(error.getMessage().contains(SLOT_B));
            assertNull(props.get(SLOT_A));
            assertSame(sentinel, props.get(SLOT_B));
        } finally {
            synchronized (props) {
                HostSlotRegistry.remove(props, SLOT_B, sentinel);
            }
        }
    }

    @Test
    void rollsBackPublishedSlotsWhenUiBridgeOrListenerInstallFails() {
        final CustomTreeSlotBridgeSupport support =
                new CustomTreeSlotBridgeSupport("already installed", "slot occupied: ");
        final AtomicBoolean uiClosed = new AtomicBoolean();
        final Map<String, Object> slots = new LinkedHashMap<>();
        slots.put(SLOT_A, support.consumerSlot(v -> {}));
        slots.put(SLOT_B, support.consumerSlot(v -> {}));

        assertThrows(
                IllegalStateException.class,
                () -> support.install(slots, () -> () -> uiClosed.set(true), () -> {
                    throw new IllegalStateException("listener boom");
                }));

        assertTrue(uiClosed.get());
        final Properties props = HostSlotRegistry.backingProperties();
        assertNull(props.get(SLOT_A));
        assertNull(props.get(SLOT_B));
    }
}
