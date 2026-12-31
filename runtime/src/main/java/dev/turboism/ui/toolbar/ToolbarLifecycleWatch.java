package dev.turboism.ui.toolbar;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.host.EdtDispatch;
import java.awt.AWTEvent;
import java.awt.HeadlessException;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.beans.PropertyChangeListener;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import javax.swing.UIManager;

/** Event-driven native-widget identity observation. Runs only while a toolbar provider is applied. */
final class ToolbarLifecycleWatch implements Registration {

    private static final long STRUCTURE_EVENT_MASK = AWTEvent.CONTAINER_EVENT_MASK | AWTEvent.WINDOW_EVENT_MASK;

    private final Supplier<?> identity;
    private final BooleanSupplier detached;
    private final Runnable reconcile;
    private final AWTEventListener structureWatch;
    private final PropertyChangeListener appearance;
    private Object previous;
    private boolean previousDark;
    private boolean closed;
    private boolean reconcileQueued;
    private boolean appearanceQueued;
    private boolean started;

    ToolbarLifecycleWatch(Supplier<?> identity, BooleanSupplier detached, Runnable reconcile) {
        this.identity = identity;
        this.detached = detached;
        this.reconcile = reconcile;
        previous = identity.get();
        previousDark = ToolbarIconLoader.isDarkTheme();
        structureWatch = event -> queueReconcile();
        appearance = event -> {
            if ("lookAndFeel".equals(event.getPropertyName())) {
                EdtDispatch.postDeferred("toolbar-lifecycle-watch", this::appearanceChanged);
            }
        };
    }

    void start() {
        if (closed || started) return;
        started = true;
        try {
            Toolkit.getDefaultToolkit().addAWTEventListener(structureWatch, STRUCTURE_EVENT_MASK);
        } catch (HeadlessException | SecurityException ignored) {
            // Headless unit tests drive poll() or appearanceChanged() directly.
        }
        UIManager.addPropertyChangeListener(appearance);
    }

    private void queueReconcile() {
        if (closed || reconcileQueued) return;
        reconcileQueued = true;
        EdtDispatch.postDeferred("toolbar-lifecycle-watch", () -> {
            reconcileQueued = false;
            poll();
        });
    }

    void poll() {
        if (closed) return;
        try {
            final Object next = identity.get();
            final boolean currentDark = ToolbarIconLoader.isDarkTheme();
            if (!Objects.equals(previous, next) || detached.getAsBoolean() || currentDark != previousDark) {
                previousDark = currentDark;
                reconcile.run();
                previous = identity.get();
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            // A closing/replacing native frame may be temporarily unavailable. Never mutate a
            // guessed replacement; the next AWT structure event or provider disposal resolves it.
        }
    }

    void appearanceChanged() {
        if (closed || appearanceQueued) return;
        appearanceQueued = true;
        EdtDispatch.postDeferred("toolbar-lifecycle-watch", () -> {
            appearanceQueued = false;
            if (closed) return;
            try {
                previousDark = ToolbarIconLoader.isDarkTheme();
                reconcile.run();
                previous = identity.get();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
            }
        });
    }

    /** Test visibility: whether the event-driven AWT/theme observers are active. */
    boolean isEventDrivenActive() {
        return started && !closed;
    }

    @Override
    public void close() {
        EdtDispatch.runEventually("main-toolbar observer removal", () -> {
            if (closed) return;
            closed = true;
            if (started) {
                try {
                    Toolkit.getDefaultToolkit().removeAWTEventListener(structureWatch);
                } catch (HeadlessException | SecurityException ignored) {
                    // Nothing to remove in headless mode.
                }
                UIManager.removePropertyChangeListener(appearance);
                started = false;
            }
        });
    }
}
