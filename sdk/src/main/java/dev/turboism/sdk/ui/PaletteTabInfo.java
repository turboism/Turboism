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
        /** Project option. */
        PROJECT,
        /** Parts option. */
        PARTS,
        /** Deformer option. */
        DEFORMER,
        /** Parameter option. */
        PARAMETER,
        /** Parameter inspector option. */
        PARAMETER_INSPECTOR,
        /** Inspector option. */
        INSPECTOR,
        /** Tool details option. */
        TOOL_DETAILS,
        /** Log option. */
        LOG,
        /** Scene option. */
        SCENE,
        /** Timeline option. */
        TIMELINE,
        /** Outliner option. */
        OUTLINER,
        /** Resource option. */
        RESOURCE,
        /** Library option. */
        LIBRARY,
        /** Custom option. */
        CUSTOM,
        /** Other option. */
        OTHER
    }

    /**
     * Creates a new {@code PaletteTabInfo} instance.
     *
     * @param paletteId the palette ID
     * @param title the title
     * @param custom the custom
     * @param kind the kind
     */
    public PaletteTabInfo {
        if (paletteId == null || paletteId.isBlank()) {
            throw new IllegalArgumentException("paletteId must not be null or blank");
        }
        if (title == null || title.isBlank()) {
            title = paletteId;
        }
        kind = Objects.requireNonNull(kind, "kind");
    }

    /**
     * Creates a new {@code PaletteTabInfo} instance.
     *
     * @param paletteId the palette ID
     * @param title the title
     * @param custom the custom
     */
    public PaletteTabInfo(final String paletteId, final String title, final boolean custom) {
        this(paletteId, title, custom, custom ? Kind.CUSTOM : Kind.OTHER);
    }
}
