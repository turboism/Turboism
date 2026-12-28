package dev.turboism.ui.appearance.control;

import java.awt.Component;
import java.util.Objects;

/** Applies and restores bounded palette entries on native Part-tree labels. */
public final class PartTreeControlAppearanceProvider implements AutoCloseable {
    private final NativeRendererAppearanceSupport support;

    /**
     * Creates a new {@code PartTreeControlAppearanceProvider} instance.
     *
     * @param coordinator the coordinator
     */
    public PartTreeControlAppearanceProvider(final PaletteAppearanceCoordinator coordinator) {
        this.support = new NativeRendererAppearanceSupport(
                coordinator,
                PaletteAppearanceCoordinator.Palette.PART,
                PaletteAppearanceCoordinator.Palette.DEFORMER_PART);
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
        final PaletteAppearanceCoordinator.Palette palette =
                kind == NativePartTreeAppearanceBridge.Selectors.SourceKind.PART
                        ? PaletteAppearanceCoordinator.Palette.PART
                        : PaletteAppearanceCoordinator.Palette.DEFORMER_PART;
        return support.apply(hostGeneration, palette, partId, target);
    }

    void restoreRenderer(final Component component) {
        support.restoreRenderer(component);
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
        return support.hasWork(hostGeneration);
    }

    void restore() {
        support.restore();
    }

    @Override
    public void close() {
        support.close();
    }
}
