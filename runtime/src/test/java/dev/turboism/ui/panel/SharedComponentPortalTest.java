package dev.turboism.ui.panel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.ui.host.SharedViewStateAdapter;
import java.awt.BorderLayout;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

final class SharedComponentPortalTest {

    @Test
    void externalReclaimIsolatesRuntimeExceptionAndLinkageErrorAndStillRunsOnDisposed() throws Exception {
        final List<String> events = new CopyOnWriteArrayList<>();
        final AtomicInteger disposed = new AtomicInteger();

        runOnEdt(() -> {
            final JPanel originalParent = new JPanel(new BorderLayout());
            final JPanel target = new JPanel();
            originalParent.add(target, BorderLayout.CENTER);

            final SharedComponentPortal portal =
                    SharedComponentPortal.attach(target, "card-test", null, disposed::incrementAndGet);
            portal.openSecondaryView(false, true, () -> {
                events.add("reclaim-1");
                throw new IllegalStateException("reclaim runtime failure");
            });
            portal.openSecondaryView(false, true, () -> {
                events.add("reclaim-2");
                throw new NoClassDefFoundError("reclaim.MissingType");
            });
            portal.openSecondaryView(false, true, () -> events.add("reclaim-3"));

            // Externally reparenting the target triggers onTargetHierarchyChanged.
            final JPanel externalParent = new JPanel(new BorderLayout());
            externalParent.add(target, BorderLayout.CENTER);

            assertTrue(portal.isClosed());
        });

        assertEquals(List.of("reclaim-1", "reclaim-2", "reclaim-3"), events);
        assertEquals(1, disposed.get());
    }

    @Test
    void externalReclaimPropagatesVirtualMachineErrorAfterRunningOnDisposed() throws Exception {
        final AtomicInteger disposed = new AtomicInteger();
        final AtomicReference<Throwable> thrown = new AtomicReference<>();

        runOnEdt(() -> {
            final JPanel originalParent = new JPanel(new BorderLayout());
            final JPanel target = new JPanel();
            originalParent.add(target, BorderLayout.CENTER);

            final SharedComponentPortal portal =
                    SharedComponentPortal.attach(target, "card-fatal", null, disposed::incrementAndGet);
            portal.openSecondaryView(false, true, () -> {
                throw new OutOfMemoryError("synthetic reclaim oom");
            });

            final JPanel externalParent = new JPanel(new BorderLayout());
            try {
                externalParent.add(target, BorderLayout.CENTER);
            } catch (final Throwable failure) {
                thrown.set(failure);
            }
        });

        assertThrows(OutOfMemoryError.class, () -> {
            if (thrown.get() != null) {
                throw thrown.get();
            }
        });
        assertEquals(1, disposed.get());
    }

    @Test
    void externalReclaimIsolatesViewStateAdapterCloseFailureAndStillRunsCallbacksAndOnDisposed() throws Exception {
        final List<String> events = new CopyOnWriteArrayList<>();
        final AtomicInteger disposed = new AtomicInteger();

        runOnEdt(() -> {
            final JPanel originalParent = new JPanel(new BorderLayout());
            final JPanel target = new JPanel();
            originalParent.add(target, BorderLayout.CENTER);

            final SharedViewStateAdapter failingAdapter = new SharedViewStateAdapter() {
                @Override
                public Object captureViewState(final JComponent component) {
                    return null;
                }

                @Override
                public void applyViewState(final JComponent component, final Object state) {}

                @Override
                public void closeViewStateAdapter(final JComponent component) {
                    events.add("adapter-close");
                    throw new IllegalStateException("view state adapter close boom");
                }
            };

            final SharedComponentPortal portal = SharedComponentPortal.attach(
                    target, "card-adapter-fail", null, disposed::incrementAndGet, false, failingAdapter);
            portal.openSecondaryView(false, true, () -> events.add("reclaim-callback"));

            final JPanel externalParent = new JPanel(new BorderLayout());
            externalParent.add(target, BorderLayout.CENTER);

            assertTrue(portal.isClosed());
        });

        assertEquals(List.of("adapter-close", "reclaim-callback"), events);
        assertEquals(1, disposed.get());
    }

    private static void runOnEdt(final Runnable action) throws Exception {
        if (SwingUtilities.isEventDispatchThread()) {
            action.run();
        } else {
            SwingUtilities.invokeAndWait(action);
        }
    }
}
