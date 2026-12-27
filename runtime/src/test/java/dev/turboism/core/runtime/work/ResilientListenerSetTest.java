package dev.turboism.core.runtime.work;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.plugin.Registration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

final class ResilientListenerSetTest {

    @Test
    void registrationCloseIsIdempotentAndRemovesOnlyTargetEntry() {
        final ResilientListenerSet<Consumer<String>> listeners = new ResilientListenerSet<>("test.listener");
        final List<String> received = new ArrayList<>();
        final Consumer<String> shared = value -> received.add("shared:" + value);

        final Registration first = listeners.add(shared);
        final Registration second = listeners.add(shared);
        final Registration third = listeners.add(value -> received.add("other:" + value));

        listeners.notifyAll(listener -> listener.accept("a"));
        assertEquals(List.of("shared:a", "shared:a", "other:a"), received);

        first.close();
        first.close();
        received.clear();
        listeners.notifyAll(listener -> listener.accept("b"));
        assertEquals(List.of("shared:b", "other:b"), received);

        second.close();
        third.close();
        assertTrue(listeners.isEmpty());
    }

    @Test
    void isolatesRuntimeExceptionAndLinkageErrorWithoutSkippingSubsequentListeners() {
        final ResilientListenerSet<Runnable> listeners = new ResilientListenerSet<>("test.isolation");
        final List<String> order = new ArrayList<>();

        listeners.add(() -> {
            order.add("first");
            throw new IllegalStateException("boom");
        });
        listeners.add(() -> {
            order.add("second");
            throw new NoClassDefFoundError("missing.Type");
        });
        listeners.add(() -> order.add("third"));

        listeners.notifyAll(Runnable::run);
        assertEquals(List.of("first", "second", "third"), order);
    }

    @Test
    void propagatesVirtualMachineErrorWithoutSwallowing() {
        final ResilientListenerSet<Runnable> listeners = new ResilientListenerSet<>("test.fatal");
        final AtomicInteger trailing = new AtomicInteger();

        listeners.add(() -> {
            throw new OutOfMemoryError("synthetic oom");
        });
        listeners.add(trailing::incrementAndGet);

        assertThrows(OutOfMemoryError.class, () -> listeners.notifyAll(Runnable::run));
        assertEquals(0, trailing.get());
    }

    @Test
    void snapshotIterationAllowsListenersToUnregisterDuringDispatch() {
        final ResilientListenerSet<Runnable> listeners = new ResilientListenerSet<>("test.snapshot");
        final AtomicInteger calls = new AtomicInteger();
        final Registration[] holder = new Registration[1];
        holder[0] = listeners.add(() -> {
            calls.incrementAndGet();
            holder[0].close();
        });
        listeners.add(calls::incrementAndGet);

        listeners.notifyAll(Runnable::run);
        assertEquals(2, calls.get());

        listeners.notifyAll(Runnable::run);
        assertEquals(3, calls.get());
    }

    @Test
    void closeAndNotifySnapshotsAndClearsBeforeInvokingAndMarksClosed() {
        final ResilientListenerSet<Runnable> listeners = new ResilientListenerSet<>("test.close");
        final List<String> order = new ArrayList<>();

        listeners.add(() -> {
            assertTrue(listeners.isClosed());
            assertTrue(listeners.isEmpty());
            order.add("first");
            throw new IllegalStateException("non-fatal");
        });
        listeners.add(() -> order.add("second"));

        assertFalse(listeners.isClosed());
        listeners.closeAndNotify(Runnable::run);
        assertTrue(listeners.isClosed());
        assertEquals(List.of("first", "second"), order);

        // Subsequent closeAndNotify is a no-op.
        listeners.closeAndNotify(Runnable::run);
        assertEquals(List.of("first", "second"), order);

        // addOrInvokeIfClosed runs immediately and isolates non-fatal errors once closed.
        final AtomicInteger lateCalls = new AtomicInteger();
        listeners.addOrInvokeIfClosed(
                () -> {
                    lateCalls.incrementAndGet();
                    throw new NoClassDefFoundError("late.Type");
                },
                Runnable::run);
        assertEquals(1, lateCalls.get());

        // Fatal errors in closed-state immediate invocation still propagate.
        assertThrows(
                OutOfMemoryError.class,
                () -> listeners.addOrInvokeIfClosed(
                        () -> {
                            throw new OutOfMemoryError("late fatal");
                        },
                        Runnable::run));
    }
}
