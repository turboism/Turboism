package dev.turboism.ui.appearance.control;

import dev.turboism.sdk.plugin.Registration;
import java.awt.Component;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/** Applies and restores bounded palette entries on native deformer control rows. */
public final class DeformerControlRowAppearanceProvider implements AutoCloseable {
    private final PaletteAppearanceCoordinator coordinator;
    private final NativeStyleTracker styles = new NativeStyleTracker();
    private final Registration changeSubscription;
    private final AtomicBoolean restorePending = new AtomicBoolean();

    public DeformerControlRowAppearanceProvider(final PaletteAppearanceCoordinator coordinator) {
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        this.changeSubscription = coordinator.onChange(this::restore);
    }

    /**
     * Applies the currently resolved DEFORMER palette entry to one native deformer control-row
     * component, remembering its original styling so it can be restored later.
     *
     * <p>Must be called on the Swing event dispatch thread; off the EDT the component is returned
     * untouched rather than styled, so a stray host callback cannot corrupt Swing state.
     *
     * @param hostGeneration the host generation the caller is rendering for; an entry resolved under a
     *     different generation is not applied
     * @param id the deformer id whose palette entry is looked up; must not be {@code null}
     * @param component the row component to style; must not be {@code null}
     * @return {@code component}, styled if a palette entry applied and unchanged otherwise
     * @throws NullPointerException if {@code id} or {@code component} is {@code null}
     */
    public Component apply(final long hostGeneration, final String id, final Component component) {
        Objects.requireNonNull(id, "id");
        final Component target = Objects.requireNonNull(component, "component");
        if (!javax.swing.SwingUtilities.isEventDispatchThread()) return target;
        styles.apply(
                target, coordinator.resolveCurrent(hostGeneration, PaletteAppearanceCoordinator.Palette.DEFORMER, id));
        return target;
    }

    void restoreRenderer(final Component component) {
        styles.restoreRenderer(component);
    }

    /**
     * Reports whether this provider can change anything for {@code hostGeneration}.
     *
     * <p>The host bridge checks this before extracting a row's deformer id, so a session with no
     * DEFORMER override and no styled renderer awaiting restore does no reflective work per painted
     * cell. Tracked styles keep the answer {@code true} until the revocation's restore has actually run,
     * so a reused renderer cannot keep a revoked colour.</p>
     *
     * @param hostGeneration the host generation the caller is rendering for
     * @return {@code true} when styling may apply or a restore is still outstanding
     */
    boolean hasWork(final long hostGeneration) {
        return styles.hasTrackedStyles()
                || coordinator.hasActiveOverrides(hostGeneration, PaletteAppearanceCoordinator.Palette.DEFORMER);
    }

    void restore() {
        if (javax.swing.SwingUtilities.isEventDispatchThread()) {
            restorePending.set(false);
            runRestore();
            return;
        }
        if (!restorePending.compareAndSet(false, true)) return;
        javax.swing.SwingUtilities.invokeLater(() -> {
            if (restorePending.compareAndSet(true, false)) {
                runRestore();
            }
        });
    }

    private void runRestore() {
        styles.restoreAll();
        PaletteTableRepaint.request();
    }

    @Override
    public void close() {
        changeSubscription.close();
        restore();
    }
}
