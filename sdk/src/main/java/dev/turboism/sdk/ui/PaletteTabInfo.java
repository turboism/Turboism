package dev.turboism.sdk.ui;

import java.util.Objects;

/**
 * Immutable summary of a live workspace palette tab.
 *
 * @param paletteId host palette identifier
 * @param title localized tab display title reported by the host
 * @param custom {@code true} when contributed by a Turboism plugin rather than native Cubism
 * @param kind semantic palette kind classified by the runtime
 */
public record PaletteTabInfo(String paletteId, String title, boolean custom, Kind kind) {

    /** Semantic palette kinds classified by the runtime without exposing host class prefixes. */
    public enum Kind {
        PROJECT,
        PARTS,
        DEFORMER,
        PARAMETER,
        PARAMETER_INSPECTOR,
        INSPECTOR,
        TOOL_DETAILS,
        LOG,
        SCENE,
        TIMELINE,
        OUTLINER,
        RESOURCE,
        LIBRARY,
        CUSTOM,
        OTHER
    }

    public PaletteTabInfo {
        if (paletteId == null || paletteId.isBlank()) {
            throw new IllegalArgumentException("paletteId must not be null or blank");
        }
        if (title == null || title.isBlank()) {
            title = paletteId;
        }
        kind = Objects.requireNonNull(kind, "kind");
    }

    public PaletteTabInfo(final String paletteId, final String title, final boolean custom) {
        this(paletteId, title, custom, custom ? Kind.CUSTOM : Kind.OTHER);
    }
}
