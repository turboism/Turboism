package dev.turboism.sdk.appearance;

import java.util.Map;
import java.util.Objects;

/**
 * A plugin's request to install its own appearance over the Editor's.
 *
 * <p>Validated on construction: {@code appearanceId} must be 1-128 non-blank characters,
 * {@code base} and {@code palette} are mandatory, and {@code expectedRevision} must not be
 * negative. Violations throw {@link IllegalArgumentException} or {@link NullPointerException}.
 *
 * @param appearanceId the plugin-chosen identity of this appearance, 1-128 characters
 * @param base the light/dark foundation to build on
 * @param palette the colours to apply
 * @param deformerColors packed ARGB overrides for canvas controls. Omit a part to retain its native colors.
 * @param expectedRevision the {@link AppearanceStatus#revision()} the caller last observed; the
 *     apply is rejected if the current revision has moved on, giving optimistic concurrency
 */
public record AppearanceRequest(
        String appearanceId,
        AppearanceBase base,
        AppearancePalette palette,
        long expectedRevision,
        Map<DeformerPart, Integer> deformerColors) {
    /** Constant for native ID. */
    public static final String NATIVE_ID = "__native__";

    private static final int MAX_APPEARANCE_ID_LENGTH = 128;

    /**
     * The native entry overrides only canvas controls. Other themes can also use the native base.
     *
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    public boolean usesNativeInterface() {
        return base == AppearanceBase.NATIVE && NATIVE_ID.equals(appearanceId);
    }

    /**
     * Creates a new {@code AppearanceRequest} instance.
     *
     * @param appearanceId the appearance ID
     * @param base the base
     * @param palette the palette
     * @param expectedRevision the expected revision
     */
    public AppearanceRequest(
            String appearanceId, AppearanceBase base, AppearancePalette palette, long expectedRevision) {
        this(appearanceId, base, palette, expectedRevision, Map.of());
    }

    /**
     * Creates a new {@code AppearanceRequest} instance.
     *
     * @param appearanceId the appearance ID
     * @param base the base
     * @param palette the palette
     * @param expectedRevision the expected revision
     * @param deformerColors the deformer colors
     */
    public AppearanceRequest {
        deformerColors = Map.copyOf(deformerColors);
        Objects.requireNonNull(appearanceId, "appearanceId");
        if (appearanceId.isBlank() || appearanceId.length() > MAX_APPEARANCE_ID_LENGTH) {
            throw new IllegalArgumentException(
                    "appearanceId must contain 1-" + MAX_APPEARANCE_ID_LENGTH + " characters");
        }
        base = Objects.requireNonNull(base, "base");
        palette = Objects.requireNonNull(palette, "palette");
        if (expectedRevision < 0) {
            throw new IllegalArgumentException("expectedRevision must not be negative");
        }
    }
}
