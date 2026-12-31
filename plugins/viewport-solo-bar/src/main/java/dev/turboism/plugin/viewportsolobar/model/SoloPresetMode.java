package dev.turboism.plugin.viewportsolobar.model;

import java.util.Locale;
import java.util.Optional;

/**
 * Supported non-target background display presets for modeling-view solo mode.
 */
public enum SoloPresetMode {
    /** Dim non-target objects with a semi-transparent mask color. */
    DIM("dim"),
    /** Hide non-target objects completely using a zero-alpha mask color. */
    HIDE("hide");

    private final String id;

    SoloPresetMode(final String id) {
        this.id = id;
    }

    /**
     * Returns the canonical lowercase identifier used in JSON preset configs and UI action payloads.
     *
     * @return canonical preset identifier
     */
    public String id() {
        return id;
    }

    /**
     * Parses a preset mode identifier case-insensitively.
     *
     * @param raw identifier string
     * @return matching {@link SoloPresetMode}, or empty when unrecognized
     */
    public static Optional<SoloPresetMode> fromId(final String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        final String normalized = raw.trim().toLowerCase(Locale.ROOT);
        for (final SoloPresetMode mode : values()) {
            if (mode.id.equals(normalized)) {
                return Optional.of(mode);
            }
        }
        return Optional.empty();
    }
}
