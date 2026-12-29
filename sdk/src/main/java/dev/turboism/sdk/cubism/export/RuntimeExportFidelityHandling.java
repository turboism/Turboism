package dev.turboism.sdk.cubism.export;

import dev.turboism.sdk.CubismEditor;
import java.util.Locale;
import java.util.Objects;

/**
 * Classification of how a model feature degrades when exported to an older MOC3 target format.
 */
@CubismEditor
public enum RuntimeExportFidelityHandling {
    /** Feature is baked or flattened into a static or lower-level representation. */
    BAKED("baked", 1),
    /** Feature is approximated with a visually similar fallback supported by the target runtime. */
    APPROXIMATED("approximated", 2),
    /** Feature cannot be represented by the target runtime and is omitted. */
    DROPPED("dropped", 3);

    private final String id;
    private final int severityRank;

    RuntimeExportFidelityHandling(final String id, final int severityRank) {
        this.id = id;
        this.severityRank = severityRank;
    }

    /**
     * Returns the stable lowercase wire identifier for JSON and MCP schemas.
     *
     * @return lowercase handling identifier
     */
    public String id() {
        return id;
    }

    /**
     * Returns the monotonic degradation severity rank ({@code BAKED < APPROXIMATED < DROPPED}).
     *
     * @return positive severity rank
     */
    public int severityRank() {
        return severityRank;
    }

    /**
     * Parses a handling classification from its wire identifier or enum constant name (case-insensitive).
     *
     * @param raw wire identifier or enum name
     * @return matching handling classification
     * @throws IllegalArgumentException when {@code raw} does not match a known handling value
     */
    public static RuntimeExportFidelityHandling fromId(final String raw) {
        Objects.requireNonNull(raw, "raw");
        final String normalized = raw.trim().toLowerCase(Locale.ROOT);
        for (final RuntimeExportFidelityHandling value : values()) {
            if (value.id.equals(normalized)) {
                return value;
            }
        }
        throw new IllegalArgumentException("Unknown fidelity handling: " + raw);
    }
}
