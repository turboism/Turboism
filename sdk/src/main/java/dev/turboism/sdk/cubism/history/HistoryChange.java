package dev.turboism.sdk.cubism.history;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One trusted semantic change within a history entry.
 *
 * @param operation the operation
 * @param targetIndex the target index
 * @param property the property
 * @param before the before
 * @param after the after
 * @param context the context
 * @param relation the relation
 */
@CubismEditor
public record HistoryChange(
        Operation operation,
        Optional<Integer> targetIndex,
        Optional<String> property,
        Optional<String> before,
        Optional<String> after,
        HistoryEditContext context,
        Optional<HistoryRelationChange> relation) {

    private static final int MAX_PROPERTY_LENGTH = 128;
    private static final int MAX_VALUE_LENGTH = 256;

    /**
     * Creates a new {@code HistoryChange} instance.
     *
     * @param operation the operation
     * @param targetIndex the target index
     * @param property the property
     * @param before the before
     * @param after the after
     * @param context the context
     * @param relation the relation
     */
    public HistoryChange {
        operation = Objects.requireNonNull(operation, "operation");
        targetIndex = Objects.requireNonNull(targetIndex, "targetIndex").map(HistoryChange::validTargetIndex);
        property = normalizedOptional(property, "property", MAX_PROPERTY_LENGTH, false);
        before = normalizedOptional(before, "before", MAX_VALUE_LENGTH, true);
        after = normalizedOptional(after, "after", MAX_VALUE_LENGTH, true);
        context = Objects.requireNonNull(context, "context");
        relation = Objects.requireNonNull(relation, "relation");
        if (relation.isPresent()) {
            validateRelation(operation, targetIndex, property, before, after, context);
        }
    }

    /**
     * Creates a change without a verified edit location.
     *
     * <p>This compatibility overload derives an {@link HistoryEditContext.Kind#UNKNOWN}
     * context and therefore cannot support a new {@code FULL} detail by itself.</p>
     *
     * @param operation the operation
     * @param targetIndex the target index
     * @param property the property
     * @param before the before
     * @param after the after
     */
    public HistoryChange(
            final Operation operation,
            final Optional<Integer> targetIndex,
            final Optional<String> property,
            final Optional<String> before,
            final Optional<String> after) {
        this(
                operation,
                targetIndex,
                property,
                before,
                after,
                new HistoryEditContext(HistoryEditContext.Kind.UNKNOWN, Optional.empty(), List.of()),
                Optional.empty());
    }

    /**
     * Creates a change with a verified edit context and no direct relation.
     *
     * @param operation the operation
     * @param targetIndex the target index
     * @param property the property
     * @param before the before
     * @param after the after
     * @param context the context
     */
    public HistoryChange(
            final Operation operation,
            final Optional<Integer> targetIndex,
            final Optional<String> property,
            final Optional<String> before,
            final Optional<String> after,
            final HistoryEditContext context) {
        this(operation, targetIndex, property, before, after, context, Optional.empty());
    }

    /**
     * Creates a complete SET change for one indexed target.
     *
     * @param targetIndex the target index
     * @param property the property
     * @param before the before
     * @param after the after
     * @return the set
     */
    public static HistoryChange set(
            final int targetIndex, final String property, final String before, final String after) {
        return new HistoryChange(
                Operation.SET,
                Optional.of(targetIndex),
                Optional.of(property),
                Optional.of(before),
                Optional.of(after),
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()),
                Optional.empty());
    }

    private static int validTargetIndex(final int value) {
        if (value < 0) {
            throw new IllegalArgumentException("targetIndex must not be negative");
        }
        return value;
    }

    private static void validateRelation(
            final Operation operation,
            final Optional<Integer> targetIndex,
            final Optional<String> property,
            final Optional<String> before,
            final Optional<String> after,
            final HistoryEditContext context) {
        if (operation != Operation.SET) {
            throw new IllegalArgumentException("relation changes must use SET operation");
        }
        if (targetIndex.isEmpty()) {
            throw new IllegalArgumentException("relation changes require targetIndex");
        }
        if (property.isPresent() || before.isPresent() || after.isPresent()) {
            throw new IllegalArgumentException("relation changes must not contain scalar property or values");
        }
        if (context.kind() != HistoryEditContext.Kind.OBJECT) {
            throw new IllegalArgumentException("relation changes require OBJECT context");
        }
    }

    private static Optional<String> normalizedOptional(
            final Optional<String> value, final String fieldName, final int maxLength, final boolean allowEmpty) {
        return Objects.requireNonNull(value, fieldName)
                .map(item -> normalizedText(item, fieldName, maxLength, allowEmpty));
    }

    private static String normalizedText(
            final String value, final String fieldName, final int maxLength, final boolean allowEmpty) {
        final String normalized = Objects.requireNonNull(value, fieldName).strip();
        if (!allowEmpty && normalized.isEmpty()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        if (normalized.length() > maxLength) {
            throw new IllegalArgumentException(fieldName + " must not exceed " + maxLength + " characters");
        }
        if (normalized.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException(fieldName + " must not contain control characters");
        }
        return normalized;
    }

    /** The mutation kind a change applied to its target; {@code UNKNOWN} when unrecognized. */
    @CubismEditor
    public enum Operation {
        /** Set option. */
        SET,
        /** Add option. */
        ADD,
        /** Remove option. */
        REMOVE,
        /**
         * A proven whole-object translation: every observed point or anchor moved by the same
         * delta. The change's {@code after} value carries the bounded signed delta, or the new
         * absolute origin when the form exposes one.
         */
        MOVE,
        /** Unknown option. */
        UNKNOWN
    }
}
