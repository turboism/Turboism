package dev.turboism.ui.appearance.control;

import dev.turboism.sdk.ui.appearance.PaletteEntryState;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import javax.swing.JComponent;

/** Restores native component state around transient appearance overlays. */
final class NativeStyleTracker {
    private final Map<Component, AppliedStyle> applied = Collections.synchronizedMap(new WeakHashMap<>());

    /**
     * Whether any styled component still needs its native state restored.
     *
     * <p>Event-maintained: set when a style is recorded and cleared once the last application is
     * restored, so a paint with nothing tracked never has to contend for the weak map's monitor. It
     * stays {@code true} while a coordinator override is revoked until the restore actually runs, which
     * is what keeps a reused renderer from keeping a revoked colour for a frame.</p>
     */
    private volatile boolean hasTrackedStyles;

    void apply(final Component component, final Optional<PaletteEntryState> style) {
        if (style.isEmpty()) {
            restoreRenderer(component);
            return;
        }
        final AppliedStyle previous = applied.get(component);
        final ComponentState observed = ComponentState.capture(component);
        final ComponentState nativeState =
                previous == null || !observed.equals(previous.applied()) ? observed : previous.nativeState();
        final NativeControlStyle overlay = NativeControlStyle.apply(
                nativeState.font(),
                nativeState.foreground(),
                nativeState.background(),
                nativeState.opaque(),
                style.orElseThrow());
        overlay.restore(component);
        final ComponentState result = ComponentState.capture(component);
        if (result.equals(nativeState)) {
            applied.remove(component);
            clearIfEmpty();
        } else {
            applied.put(component, new AppliedStyle(nativeState, result));
            hasTrackedStyles = true;
        }
    }

    /** Preserves host styling when Swing reuses a renderer for another row. */
    void restoreRenderer(final Component component) {
        if (!hasTrackedStyles) {
            return;
        }
        final AppliedStyle previous = applied.remove(component);
        clearIfEmpty();
        if (previous != null) previous.restore(component);
    }

    void restoreAll() {
        if (!hasTrackedStyles) {
            return;
        }
        final Map<Component, AppliedStyle> restore;
        synchronized (applied) {
            restore = Map.copyOf(applied);
            applied.clear();
        }
        hasTrackedStyles = false;
        restore.forEach((component, style) -> style.restore(component));
    }

    boolean hasTrackedStyles() {
        return hasTrackedStyles;
    }

    private void clearIfEmpty() {
        if (applied.isEmpty()) hasTrackedStyles = false;
    }

    private record AppliedStyle(ComponentState nativeState, ComponentState applied) {
        void restore(final Component component) {
            if (applied.equals(ComponentState.capture(component))) nativeState.restore(component);
        }
    }

    private record ComponentState(Font font, Color foreground, Color background, boolean opaque) {
        static ComponentState capture(final Component component) {
            return new ComponentState(
                    component.getFont(),
                    component.getForeground(),
                    component.getBackground(),
                    component instanceof JComponent swing && swing.isOpaque());
        }

        void restore(final Component component) {
            component.setFont(font);
            component.setForeground(foreground);
            component.setBackground(background);
            if (component instanceof JComponent swing) swing.setOpaque(opaque);
        }
    }
}
