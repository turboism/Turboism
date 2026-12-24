package dev.turboism.sdk.cubism.history;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;

/**
 * Structured, immutable detail for a history entry when its semantics are known safely.
 *
 * @param kind the kind
 * @param targetType the target type
 * @param targetId the target ID
 * @param property the property
 * @param before the before
 * @param after the after
 * @param detailLevel the detail level
 */
@CubismEditor
public record HistoryAction(
        Kind kind,
        String targetType,
        String targetId,
        String property,
        Optional<String> before,
        Optional<String> after,
        DetailLevel detailLevel) {

    /**
     * Creates a new {@code HistoryAction} instance.
     *
     * @param kind the kind
     * @param targetType the target type
     * @param targetId the target ID
     * @param property the property
     * @param before the before
     * @param after the after
     * @param detailLevel the detail level
     */
    public HistoryAction {
        kind = Objects.requireNonNull(kind, "kind");
        targetType = requireText(targetType, "targetType");
        targetId = requireText(targetId, "targetId");
        property = requireText(property, "property");
        before = Objects.requireNonNull(before, "before").map(String::strip);
        after = Objects.requireNonNull(after, "after").map(String::strip);
        detailLevel = Objects.requireNonNull(detailLevel, "detailLevel");
        if (detailLevel == DetailLevel.LABEL_ONLY) {
            throw new IllegalArgumentException("Structured actions must be PARTIAL or FULL");
        }
    }

    /** The semantic operation kind a history entry performed; {@code UNKNOWN} when unrecognized. */
    @CubismEditor
    public enum Kind {
        /** Set parameter value option. */
        SET_PARAMETER_VALUE,
        /** Unknown option. */
        UNKNOWN
    }

    /** How much trusted detail a history entry carries. */
    @CubismEditor
    public enum DetailLevel {
        /** Full option. */
        FULL,
        /** Partial option. */
        PARTIAL,
        /** Label only option. */
        LABEL_ONLY
    }

    private static String requireText(final String value, final String name) {
        final String text = Objects.requireNonNull(value, name).strip();
        if (text.isEmpty()) throw new IllegalArgumentException(name + " must not be blank");
        return text;
    }
}
