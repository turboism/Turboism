package dev.turboism.ui.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.surface.HostInputActivityEvent;
import dev.turboism.test.ui.SwingUiTest;
import java.awt.event.AWTEventListener;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JPanel;
import org.junit.jupiter.api.Test;

@SwingUiTest
final class RuntimeHostInputActivityPublisherTest {

    @Test
    void mountsSingleAwtListenerOnDemandAndPublishesAsyncTransitions() throws Exception {
        final AtomicInteger addCount = new AtomicInteger();
        final AtomicInteger removeCount = new AtomicInteger();
        final AtomicReference<AWTEventListener> capturedListener = new AtomicReference<>();
        final SharedHostReadinessObserver.AwtListenerRegistrar registrar =
                new SharedHostReadinessObserver.AwtListenerRegistrar() {
                    @Override
                    public boolean add(final AWTEventListener listener, final long eventMask) {
                        addCount.incrementAndGet();
                        capturedListener.set(listener);
                        return true;
                    }

                    @Override
                    public void remove(final AWTEventListener listener) {
                        removeCount.incrementAndGet();
                    }
                };

        final RuntimeScheduler scheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(50, 1, 8, ignored -> {}, Clock.systemUTC()),
                ignored -> {});
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        try (RuntimeHostInputActivityPublisher publisher = new RuntimeHostInputActivityPublisher(registrar)) {
            publisher.attachEventBroker(broker);
            assertEquals(0, addCount.get(), "must not mount AWT listener without subscribers");
            assertFalse(publisher.isMounted());

            final RuntimeEventBroker.Owner admitted1 = broker.admit("plugin.recent-preview");
            final RuntimeEventBroker.Owner admitted2 = broker.admit("plugin.other");
            admitted1.activate();
            admitted2.activate();
            final PluginEventOwnerKey owner1 = admitted1.key();
            final PluginEventOwnerKey owner2 = admitted2.key();
            final List<Boolean> received = new CopyOnWriteArrayList<>();
            final AtomicReference<CountDownLatch> latchRef = new AtomicReference<>(new CountDownLatch(2));

            final Registration sub1 =
                    broker.subscribe(owner1, HostInputActivityEvent.class, EventPriority.NORMAL, event -> {
                        received.add(event.active());
                        latchRef.get().countDown();
                    });
            final Registration sub2 =
                    broker.subscribe(owner2, HostInputActivityEvent.class, EventPriority.NORMAL, ignored -> {});

            assertEquals(1, addCount.get(), "multiple subscribers must mount only 1 AWT listener");
            assertTrue(publisher.isMounted());
            final AWTEventListener listener = capturedListener.get();
            assertNotNull(listener);

            final JPanel source = new JPanel();
            listener.eventDispatched(new MouseEvent(
                    source,
                    MouseEvent.MOUSE_PRESSED,
                    System.currentTimeMillis(),
                    InputEvent.BUTTON1_DOWN_MASK,
                    10,
                    10,
                    1,
                    false,
                    MouseEvent.BUTTON1));
            // Duplicate active input while already active must not emit a duplicate true event.
            listener.eventDispatched(
                    new KeyEvent(source, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, KeyEvent.VK_SPACE, ' '));
            // Releasing mouse while key is still held keeps input active.
            listener.eventDispatched(new MouseEvent(
                    source,
                    MouseEvent.MOUSE_RELEASED,
                    System.currentTimeMillis(),
                    0,
                    10,
                    10,
                    1,
                    false,
                    MouseEvent.BUTTON1));
            // Releasing the last held key transitions back to idle.
            listener.eventDispatched(
                    new KeyEvent(source, KeyEvent.KEY_RELEASED, System.currentTimeMillis(), 0, KeyEvent.VK_SPACE, ' '));

            assertTrue(latchRef.get().await(5, TimeUnit.SECONDS), "expected active and idle transitions");
            assertEquals(List.of(true, false), received);

            // Losing window focus clears held input and transitions back to idle.
            latchRef.set(new CountDownLatch(2));
            received.clear();
            listener.eventDispatched(new MouseEvent(
                    source,
                    MouseEvent.MOUSE_PRESSED,
                    System.currentTimeMillis(),
                    InputEvent.BUTTON1_DOWN_MASK,
                    10,
                    10,
                    1,
                    false,
                    MouseEvent.BUTTON1));
            final java.awt.Window window = new java.awt.Window(null);
            try {
                listener.eventDispatched(new WindowEvent(window, WindowEvent.WINDOW_LOST_FOCUS));
            } finally {
                window.dispose();
            }
            assertTrue(latchRef.get().await(5, TimeUnit.SECONDS), "window focus loss must emit idle");
            assertEquals(List.of(true, false), received);

            // Closing one subscriber keeps listener mounted; closing the last unmounts it.
            sub1.close();
            assertEquals(0, removeCount.get());
            assertTrue(publisher.isMounted());
            sub2.close();
            assertEquals(1, removeCount.get(), "closing last subscriber must unmount AWT listener");
            assertFalse(publisher.isMounted());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void detachAndRebindRemoveSubscriptionDemandListenerFromPreviousBroker() {
        final AtomicInteger addCount = new AtomicInteger();
        final AtomicInteger removeCount = new AtomicInteger();
        final SharedHostReadinessObserver.AwtListenerRegistrar registrar =
                new SharedHostReadinessObserver.AwtListenerRegistrar() {
                    @Override
                    public boolean add(final AWTEventListener listener, final long eventMask) {
                        addCount.incrementAndGet();
                        return true;
                    }

                    @Override
                    public void remove(final AWTEventListener listener) {
                        removeCount.incrementAndGet();
                    }
                };
        final RuntimeEventBroker broker1 = RuntimeEventBroker.synchronousOnly();
        final RuntimeEventBroker broker2 = RuntimeEventBroker.synchronousOnly();
        try (RuntimeHostInputActivityPublisher publisher = new RuntimeHostInputActivityPublisher(registrar)) {
            publisher.attachEventBroker(broker1);
            publisher.detachEventBroker();
            publisher.attachEventBroker(broker1);
            publisher.attachEventBroker(broker2);

            // Subscribing on detached broker1 must not mount or affect publisher now bound to broker2.
            final Registration staleSub = broker1.subscribe(
                    broker1.pluginOwner("plugin.stale"),
                    HostInputActivityEvent.class,
                    EventPriority.NORMAL,
                    ignored -> {});
            assertEquals(0, addCount.get(), "detached broker must not retain publisher demand listener");
            assertFalse(publisher.isMounted());
            staleSub.close();

            // Subscribing on active broker2 mounts exactly once.
            final Registration activeSub = broker2.subscribe(
                    broker2.pluginOwner("plugin.active"),
                    HostInputActivityEvent.class,
                    EventPriority.NORMAL,
                    ignored -> {});
            assertEquals(1, addCount.get());
            assertTrue(publisher.isMounted());
            activeSub.close();
            assertEquals(1, removeCount.get());
            assertFalse(publisher.isMounted());
        }
    }
}
