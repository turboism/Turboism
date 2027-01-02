package dev.turboism.adapter.cubism.warpalt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.warp.WarpAltMirrorParticipation.FallbackGestureEvent;
import dev.turboism.sdk.cubism.warp.WarpAltMirrorParticipation.FallbackGesturePhase;
import dev.turboism.sdk.plugin.Registration;
import java.awt.event.AWTEventListener;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JPanel;
import org.junit.jupiter.api.Test;

final class RuntimeWarpAltMirrorParticipationTest {

    @Test
    void incursZeroAwtListenerOverheadWhenNativeMirrorIsActive() {
        final AtomicInteger addCount = new AtomicInteger();
        final AtomicInteger removeCount = new AtomicInteger();
        final RuntimeWarpAltMirrorParticipation participation = new RuntimeWarpAltMirrorParticipation(
                () -> true,
                new RuntimeWarpAltMirrorParticipation.AwtListenerRegistrar() {
                    @Override
                    public void add(final AWTEventListener listener, final long eventMask) {
                        addCount.incrementAndGet();
                    }

                    @Override
                    public void remove(final AWTEventListener listener) {
                        removeCount.incrementAndGet();
                    }
                },
                null);

        final Registration registration = participation.subscribeFallbackGestures(ignored -> {});
        assertEquals(0, addCount.get(), "native active must mount zero AWT listeners");
        assertFalse(participation.isFallbackListenerMounted());
        registration.close();
        assertEquals(0, removeCount.get());
    }

    @Test
    void mountsSingleAwtListenerOffEdtWhenNativeInactiveAndCleansUpOnClose() throws Exception {
        final AtomicInteger addCount = new AtomicInteger();
        final AtomicInteger removeCount = new AtomicInteger();
        final AtomicReference<AWTEventListener> capturedListener = new AtomicReference<>();
        final RuntimeWarpAltMirrorParticipation participation = new RuntimeWarpAltMirrorParticipation(
                () -> false,
                new RuntimeWarpAltMirrorParticipation.AwtListenerRegistrar() {
                    @Override
                    public void add(final AWTEventListener listener, final long eventMask) {
                        addCount.incrementAndGet();
                        capturedListener.set(listener);
                    }

                    @Override
                    public void remove(final AWTEventListener listener) {
                        removeCount.incrementAndGet();
                    }
                },
                null);

        final List<FallbackGestureEvent> events = new CopyOnWriteArrayList<>();
        final AtomicBoolean dispatchedOffCallingThread = new AtomicBoolean();
        final Thread callerThread = Thread.currentThread();
        final CountDownLatch latch = new CountDownLatch(2);

        final Registration reg1 = participation.subscribeFallbackGestures(event -> {
            if (Thread.currentThread() != callerThread && !javax.swing.SwingUtilities.isEventDispatchThread()) {
                dispatchedOffCallingThread.set(true);
            }
            events.add(event);
            latch.countDown();
        });
        final Registration reg2 = participation.subscribeFallbackGestures(ignored -> {});
        assertEquals(1, addCount.get(), "multiple subscribers must share a single fallback AWT listener");
        assertTrue(participation.isFallbackListenerMounted());

        final AWTEventListener listener = capturedListener.get();
        assertNotNull(listener);

        final JPanel canvas = new JPanel();
        // Plain click without Alt must be ignored.
        listener.eventDispatched(new MouseEvent(
                canvas, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), 0, 5, 5, 1, false, MouseEvent.BUTTON1));
        listener.eventDispatched(new MouseEvent(
                canvas, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, 5, 5, 1, false, MouseEvent.BUTTON1));

        // Alt+Shift+Button1 press -> horizontal axis (2), followed by release -> axis 0.
        listener.eventDispatched(new MouseEvent(
                canvas,
                MouseEvent.MOUSE_PRESSED,
                System.currentTimeMillis(),
                InputEvent.ALT_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK | InputEvent.BUTTON1_DOWN_MASK,
                10,
                10,
                1,
                false,
                MouseEvent.BUTTON1));
        listener.eventDispatched(new MouseEvent(
                canvas,
                MouseEvent.MOUSE_RELEASED,
                System.currentTimeMillis(),
                0,
                10,
                10,
                1,
                false,
                MouseEvent.BUTTON1));

        assertTrue(latch.await(5, TimeUnit.SECONDS), "expected pressed and released fallback events");
        assertTrue(dispatchedOffCallingThread.get(), "fallback gestures must be dispatched off-EDT on worker lane");
        assertEquals(
                List.of(
                        new FallbackGestureEvent(FallbackGesturePhase.PRESSED, 2),
                        new FallbackGestureEvent(FallbackGesturePhase.RELEASED, 0)),
                events);

        reg1.close();
        assertEquals(0, removeCount.get());
        reg2.close();
        assertEquals(1, removeCount.get(), "closing last fallback subscriber must unmount AWT listener");
        assertFalse(participation.isFallbackListenerMounted());
    }

    @Test
    void activatesFallbackListenerMidSessionWhenNativeMirrorBecomesInactive() throws Exception {
        final AtomicBoolean nativeActive = new AtomicBoolean(true);
        final AtomicInteger addCount = new AtomicInteger();
        final AtomicInteger removeCount = new AtomicInteger();
        final AtomicReference<AWTEventListener> capturedListener = new AtomicReference<>();
        final RuntimeWarpAltMirrorParticipation participation = new RuntimeWarpAltMirrorParticipation(
                nativeActive::get,
                new RuntimeWarpAltMirrorParticipation.AwtListenerRegistrar() {
                    @Override
                    public void add(final AWTEventListener listener, final long eventMask) {
                        addCount.incrementAndGet();
                        capturedListener.set(listener);
                    }

                    @Override
                    public void remove(final AWTEventListener listener) {
                        removeCount.incrementAndGet();
                    }
                },
                null);

        final List<FallbackGestureEvent> events = new CopyOnWriteArrayList<>();
        final CountDownLatch latch = new CountDownLatch(2);
        final Registration reg = participation.subscribeFallbackGestures(event -> {
            events.add(event);
            latch.countDown();
        });

        // Initially native mirror is active -> zero AWT listener overhead.
        assertEquals(0, addCount.get(), "native active must mount zero AWT listeners");
        assertFalse(participation.isFallbackListenerMounted());

        // Mid-session native mirror becomes inactive -> fallback AWT listener mounts automatically.
        nativeActive.set(false);
        participation.onNativeStateChanged();
        assertEquals(1, addCount.get(), "mid-session native deactivation must mount single fallback AWT listener");
        assertTrue(participation.isFallbackListenerMounted());

        final AWTEventListener listener = capturedListener.get();
        assertNotNull(listener);
        final JPanel canvas = new JPanel();
        listener.eventDispatched(new MouseEvent(
                canvas,
                MouseEvent.MOUSE_PRESSED,
                System.currentTimeMillis(),
                InputEvent.ALT_DOWN_MASK | InputEvent.BUTTON1_DOWN_MASK,
                10,
                10,
                1,
                false,
                MouseEvent.BUTTON1));
        listener.eventDispatched(new MouseEvent(
                canvas,
                MouseEvent.MOUSE_RELEASED,
                System.currentTimeMillis(),
                0,
                10,
                10,
                1,
                false,
                MouseEvent.BUTTON1));

        assertTrue(latch.await(5, TimeUnit.SECONDS), "fallback gestures must be delivered after native deactivation");
        assertEquals(
                List.of(
                        new FallbackGestureEvent(FallbackGesturePhase.PRESSED, 1),
                        new FallbackGestureEvent(FallbackGesturePhase.RELEASED, 0)),
                events);

        // If native mirror reactivates later, fallback AWT listener unmounts again.
        nativeActive.set(true);
        participation.onNativeStateChanged();
        assertEquals(1, removeCount.get(), "native reactivation must unmount fallback AWT listener");
        assertFalse(participation.isFallbackListenerMounted());

        reg.close();
    }
}
