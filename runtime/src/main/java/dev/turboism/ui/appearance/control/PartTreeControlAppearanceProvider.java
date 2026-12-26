package dev.turboism.ui.appearance.control;

import dev.turboism.sdk.plugin.Registration;
import java.awt.Component;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/** Applies and restores bounded palette entries on native Part-tree labels. */
public final class PartTreeControlAppearanceProvider implements AutoCloseable {
    private final PaletteAppearanceCoordinator coordinator;
    private final NativeStyleTracker styles = new NativeStyleTracker();
    private final Registration changeSubscription;
    private final AtomicBoolean restorePending = new AtomicBoolean();

    public PartTreeControlAppearanceProvider(final PaletteAppearanceCoordinator coordinator) {
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        this.changeSubscription = coordinator.onChange(this::restore);
    }

    /**
     * Applies the currently resolved palette entry to one native Part-tree label, remembering its
     * original styling so it can be restored later.
     *
     * <p>The palette is chosen from {@code kind}: a part row resolves against PART, while deformer and
     * art-mesh rows share DEFORMER_PART. Must be called on the Swing event dispatch thread; off the
     * EDT the component is returned untouched.
     *
     * @param hostGeneration the host generation the caller is rendering for; an entry resolved under a
     *     different generation is not applied
     * @param partId the row's object id, used as the palette lookup key; must not be {@code null}
     * @param folder whether the row is a folder, accepted to match the host renderer hook's shape
     * @param kind which host object backs the row, selecting the palette
     * @param component the label component to style; must not be {@code null}
     * @return {@code component}, styled if a palette entry applied and unchanged otherwise
     * @throws NullPointerException if {@code partId} or {@code component} is {@code null}
     */
    public Component apply(
            final long hostGeneration,
            final String partId,
            final boolean folder,
            final NativePartTreeAppearanceBridge.Selectors.SourceKind kind,
            final Component component) {
        Objects.requireNonNull(partId, "partId");
        final Component target = Objects.requireNonNull(component, "component");
        if (!javax.swing.SwingUtilities.isEventDispatchThread()) return target;
        final PaletteAppearanceCoordinator.Palette palette =
                kind == NativePartTreeAppearanceBridge.Selectors.SourceKind.PART
                        ? PaletteAppearanceCoordinator.Palette.PART
                        : PaletteAppearanceCoordinator.Palette.DEFORMER_PART;
        styles.apply(target, coordinator.resolveCurrent(hostGeneration, palette, partId));
        return target;
    }

    void restoreRenderer(final Component component) {
        styles.restoreRenderer(component);
    }

    /**
     * Reports whether this provider can change anything for {@code hostGeneration}.
     *
     * <p>The host bridge checks this before extracting a row's part id, so a session with no PART or
     * DEFORMER_PART override and no styled renderer awaiting restore does no reflective work per painted
     * cell. Both palettes are consulted because the backing object's kind is only known after the row is
     * resolved. Tracked styles keep the answer {@code true} until the revocation's restore has actually
     * run, so a reused renderer cannot keep a revoked colour.</p>
     *
     * @param hostGeneration the host generation the caller is rendering for
     * @return {@code true} when styling may apply or a restore is still outstanding
     */
    boolean hasWork(final long hostGeneration) {
        return styles.hasTrackedStyles()
                || coordinator.hasActiveOverrides(hostGeneration, PaletteAppearanceCoordinator.Palette.PART)
                || coordinator.hasActiveOverrides(hostGeneration, PaletteAppearanceCoordinator.Palette.DEFORMER_PART);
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
