package dev.turboism.adapter.cubism.editor.history.decoder.basicdata;

import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.Objects;
import java.util.function.Function;

/**
 * One bounded history value produced by a BasicData codec.
 *
 * <p>A BasicData codec reads nullable and collection host fields whose absent state is a legitimate
 * edit: clearing a parent deformer, clearing a label colour, emptying a clipping-mask list, or
 * deleting the last user-data entry are ordinary modelling actions, and {@code null} from the host
 * field is the value itself rather than a missing read. Only a value the decoder could not read at
 * all stays unbounded. Keeping those two states apart stops
 * {@link BasicDataSummaryFormatters#resolveDetailDegradation} from degrading a legitimate
 * clear-or-initialize edit to {@code PARTIAL}.</p>
 *
 * <p>Instances are created through {@link #of(String)}, {@link #absent()}, {@link #unreadable()},
 * or one of the {@code ofNullable}/{@code ofReadable} adapters that classify a raw host value:</p>
 * <ul>
 *   <li>{@link #of(String)} carries the encoded bounded text of a read value;</li>
 *   <li>{@link #absent()} carries the shared {@code @hv:UNSET} token, the same encoding the Swing
 *       table-cell and empty-name decoders use for a deliberately empty value;</li>
 *   <li>{@link #unreadable()} carries no text and keeps the entry {@code PARTIAL}.</li>
 * </ul>
 *
 * @param readable whether the decoder could read the host value at all
 * @param text the encoded bounded value text, empty only when unreadable
 */
public record FormattedValue(boolean readable, String text) {

    /** Encoded canonical token for a legitimately absent value. */
    public static final String UNSET_TOKEN = HistoryVocabulary.encodeValueToken("UNSET");

    /**
     * Marker for a host value the decoder could not read, as opposed to a legitimately null value.
     *
     * <p>The field-diff loop substitutes it when a guarded live post holder is not the payload type
     * it guards, so an unread field never travels as {@code null} and is never mistaken for a
     * clear.</p>
     */
    public static final Object UNREADABLE_HOST_VALUE = new Object();

    private static final FormattedValue UNREADABLE = new FormattedValue(false, "");
    private static final FormattedValue ABSENT = new FormattedValue(true, UNSET_TOKEN);

    /**
     * Creates an immutable {@code FormattedValue}.
     *
     * @param readable whether the decoder could read the host value at all
     * @param text the encoded bounded value text
     */
    public FormattedValue {
        Objects.requireNonNull(text, "text");
        if (!readable && !text.isEmpty()) {
            throw new IllegalArgumentException("An unreadable value carries no text");
        }
    }

    /**
     * Returns the formatted text of a value the decoder read.
     *
     * @param text encoded bounded value text
     * @return the formatted value
     */
    public static FormattedValue of(final String text) {
        Objects.requireNonNull(text, "text");
        return new FormattedValue(true, text);
    }

    /**
     * Returns the shared value for a legitimately absent field: cleared, {@code null}, or empty.
     *
     * @return the absent value carrying the {@code @hv:UNSET} token
     */
    public static FormattedValue absent() {
        return ABSENT;
    }

    /**
     * Returns the shared value for a host value the decoder could not read.
     *
     * @return the unreadable value
     */
    public static FormattedValue unreadable() {
        return UNREADABLE;
    }

    /**
     * Classifies a nullable host value whose empty text can only describe a legitimate clear.
     *
     * <p>A {@code null} host value is the clear itself, an unreadable marker stays unreadable, and
     * the formatter is only invoked for a value that exists. An empty formatted text is the absent
     * state, because these codecs render a present value with at least one character.</p>
     *
     * @param raw the raw host value read from the payload
     * @param formatter bounded formatter for a present host value
     * @return the classified value
     */
    public static FormattedValue ofNullable(final Object raw, final Function<Object, String> formatter) {
        Objects.requireNonNull(formatter, "formatter");
        if (raw == UNREADABLE_HOST_VALUE) {
            return UNREADABLE;
        }
        if (raw == null) {
            return ABSENT;
        }
        final String formatted = formatter.apply(raw);
        return formatted == null || formatted.isEmpty() ? ABSENT : of(formatted);
    }

    /**
     * Classifies a host value that always renders text when it can be read.
     *
     * <p>An empty formatted text means the value exists but carries nothing the decoder can bound,
     * so the change stays unbounded and the detail degrades.</p>
     *
     * @param raw the raw host value read from the payload
     * @param formatter bounded formatter for a present host value
     * @return the classified value
     */
    public static FormattedValue ofReadable(final Object raw, final Function<Object, String> formatter) {
        Objects.requireNonNull(formatter, "formatter");
        if (raw == UNREADABLE_HOST_VALUE) {
            return UNREADABLE;
        }
        if (raw == null) {
            return ABSENT;
        }
        final String formatted = formatter.apply(raw);
        return formatted == null || formatted.isEmpty() ? UNREADABLE : of(formatted);
    }

    /**
     * Classifies a nullable integer host value.
     *
     * @param raw the raw host value read from the payload
     * @return the classified value
     */
    public static FormattedValue ofNullableInteger(final Object raw) {
        if (raw == null) {
            return ABSENT;
        }
        return raw instanceof Integer value ? of(Integer.toString(value)) : UNREADABLE;
    }
}
