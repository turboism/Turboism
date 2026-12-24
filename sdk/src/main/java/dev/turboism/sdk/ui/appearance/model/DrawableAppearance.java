package dev.turboism.sdk.ui.appearance.model;

import dev.turboism.sdk.ui.appearance.NativeLabelColor;
import dev.turboism.sdk.ui.appearance.NativeLabelColorState;
import dev.turboism.sdk.ui.appearance.PaletteEntry;
import java.util.Optional;

/** UI projections of one Cubism ArtMesh where a verified renderer seam exists. */
public interface DrawableAppearance {

    /**
     * Returns the ArtMesh's entry in the Part palette, when a verified renderer exposes it.
     *
     * @return an optional part palette entry
     */
    Optional<PaletteEntry> partPaletteEntry();

    /**
     * Returns the ArtMesh's entry in the Deformer palette, when a verified renderer exposes it.
     *
     * @return an optional deformer palette entry
     */
    Optional<PaletteEntry> deformerPaletteEntry();

    /**
     * Returns the ArtMesh's native label color state, when the host exposes it.
     *
     * @return an optional native label color
     */
    Optional<NativeLabelColorState> nativeLabelColor();

    /**
     * Writes the ArtMesh's native label color through the Editor authoring path.
     *
     * @param color the color
     */
    void setNativeLabelColor(NativeLabelColor color);

    /**
     * Returns a fail-closed projection: no entries are reported and writes throw.
     *
     * @return the unavailable
     */
    static DrawableAppearance unavailable() {
        return new DrawableAppearance() {
            @Override
            public Optional<PaletteEntry> partPaletteEntry() {
                return Optional.empty();
            }

            @Override
            public Optional<PaletteEntry> deformerPaletteEntry() {
                return Optional.empty();
            }

            @Override
            public Optional<NativeLabelColorState> nativeLabelColor() {
                return Optional.empty();
            }

            @Override
            public void setNativeLabelColor(final NativeLabelColor color) {
                throw new UnsupportedOperationException("Cubism ArtMesh label color is unavailable");
            }
        };
    }
}
