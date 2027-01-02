package dev.turboism.adapter.cubism.editor.history.decoder.basicdata;

import static dev.turboism.adapter.cubism.editor.history.decoder.basicdata.BasicDataFieldCatalog.OBJECT_CONTEXT;
import static dev.turboism.adapter.cubism.editor.history.decoder.basicdata.BasicDataSummaryFormatters.MAX_CHANGE_VALUE_LENGTH;

import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Property comparison helpers shared by {@code BasicDataUndoDecoder} and
 * {@code DirectControllableSourceUndoDecoder}.
 */
public final class BasicDataPropertyComparators {

    private static final String UNSET_VALUE = HistoryVocabulary.encodeValueToken("UNSET");

    private BasicDataPropertyComparators() {}

    /**
     * Appends a {@link HistoryChange.Operation#SET} change when both {@code beforeRaw} and
     * {@code afterRaw} normalize to distinct non-empty strings.
     *
     * @param changes mutable list receiving the change entry
     * @param property property identifier
     * @param beforeRaw raw pre-edit value
     * @param afterRaw raw post-edit value
     */
    public static void compareString(
            final List<HistoryChange> changes, final String property, final Object beforeRaw, final Object afterRaw) {
        final String before = semanticString(beforeRaw);
        final String after = semanticString(afterRaw);
        if (before.isEmpty() || after.isEmpty() || before.equals(after)) {
            return;
        }
        changes.add(new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(property),
                Optional.of(before),
                Optional.of(after),
                OBJECT_CONTEXT));
    }

    /**
     * Appends a {@link HistoryChange.Operation#SET} change for a nullable name property, encoding
     * any empty ({@code null}, {@code ""}, or whitespace-only) side as {@code @hv:UNSET}. Fails
     * closed without emitting a change if either raw value is a non-{@code String} object or
     * contains ISO control characters.
     *
     * @param changes mutable list receiving the change entry
     * @param property property identifier
     * @param beforeRaw raw pre-edit value
     * @param afterRaw raw post-edit value
     */
    public static void compareNullableName(
            final List<HistoryChange> changes, final String property, final Object beforeRaw, final Object afterRaw) {
        if (!isValidNullableStringRaw(beforeRaw) || !isValidNullableStringRaw(afterRaw)) {
            return;
        }
        final String before = semanticString(beforeRaw);
        final String after = semanticString(afterRaw);
        if (before.equals(after)) {
            return;
        }
        changes.add(new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(property),
                Optional.of(before.isEmpty() ? UNSET_VALUE : before),
                Optional.of(after.isEmpty() ? UNSET_VALUE : after),
                OBJECT_CONTEXT));
    }

    /**
     * Appends a {@link HistoryChange.Operation#SET} change when both {@code beforeRaw} and
     * {@code afterRaw} are distinct {@link Boolean} values.
     *
     * @param changes mutable list receiving the change entry
     * @param property property identifier
     * @param beforeRaw raw pre-edit value
     * @param afterRaw raw post-edit value
     */
    public static void compareBoolean(
            final List<HistoryChange> changes, final String property, final Object beforeRaw, final Object afterRaw) {
        if (!(beforeRaw instanceof Boolean left) || !(afterRaw instanceof Boolean right)) {
            return;
        }
        if (Objects.equals(left, right)) {
            return;
        }
        changes.add(new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(property),
                Optional.of(HistoryVocabulary.encodeBoolean(left)),
                Optional.of(HistoryVocabulary.encodeBoolean(right)),
                OBJECT_CONTEXT));
    }

    private static boolean isValidNullableStringRaw(final Object raw) {
        if (raw == null) {
            return true;
        }
        if (!(raw instanceof String text)) {
            return false;
        }
        return !text.strip().codePoints().anyMatch(Character::isISOControl);
    }

    private static String semanticString(final Object value) {
        if (!(value instanceof String text)) {
            return "";
        }
        final String normalized = text.strip();
        if (normalized.isEmpty() || normalized.codePoints().anyMatch(Character::isISOControl)) {
            return "";
        }
        return normalized
                .codePoints()
                .limit(MAX_CHANGE_VALUE_LENGTH)
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
                .toString();
    }
}
