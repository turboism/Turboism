package dev.turboism.adapter.cubism.editor.history.decoder.basicdata;

import static dev.turboism.adapter.cubism.editor.history.decoder.basicdata.BasicDataFieldCatalog.COORDINATES_PER_VERTEX;
import static dev.turboism.adapter.cubism.editor.history.decoder.basicdata.BasicDataFieldCatalog.INDICES_PER_TRIANGLE;
import static dev.turboism.adapter.cubism.editor.history.decoder.basicdata.BasicDataFieldCatalog.OBJECT_CONTEXT;

import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * Bounded value and collection summary formatters for {@code BasicDataUndoDecoder}.
 */
public final class BasicDataSummaryFormatters {

    /** Maximum character length for bounded history change values. */
    public static final int MAX_CHANGE_VALUE_LENGTH = 256;

    private BasicDataSummaryFormatters() {}

    /**
     * Encodes a mesh topology summary token from vertex coordinate and triangle index counts.
     *
     * @param positionFloats total float count in the position array
     * @param indexCount total triangle index count
     * @return encoded topology summary token
     */
    public static String topologySummary(final int positionFloats, final int indexCount) {
        return HistoryVocabulary.encodeValueToken(
                "MESH_TOPOLOGY",
                Integer.toString(positionFloats / COORDINATES_PER_VERTEX),
                Integer.toString(indexCount / INDICES_PER_TRIANGLE));
    }

    /**
     * Appends a {@link HistoryChange} when normalized {@code before} and {@code after} differ.
     * Null, empty, and whitespace-only values are normalized to {@link Optional#empty()}, so the
     * detail degrades to {@code PARTIAL}: use this overload only for codecs whose empty text can
     * only mean an unreadable value.
     *
     * @param changes mutable list receiving the change entry
     * @param property property identifier
     * @param before formatted pre-edit value
     * @param after formatted post-edit value
     */
    public static void addChangeIfDifferent(
            final List<HistoryChange> changes, final String property, final String before, final String after) {
        final Optional<String> normalizedBefore = normalizeOptionalValue(before);
        final Optional<String> normalizedAfter = normalizeOptionalValue(after);
        if (normalizedBefore.equals(normalizedAfter)) {
            return;
        }
        changes.add(new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(property),
                normalizedBefore,
                normalizedAfter,
                OBJECT_CONTEXT));
    }

    /**
     * Appends a {@link HistoryChange} when two formatted values differ, keeping a legitimately
     * absent field a bounded value instead of an unavailable one.
     *
     * <p>A {@link FormattedValue#absent()} side is reported as the {@code @hv:UNSET} token, so
     * clearing or initializing a nullable or collection field stays {@code FULL}; only a
     * {@link FormattedValue#unreadable()} side is reported as {@link Optional#empty()}, which is
     * what degrades the detail. Both sides unreadable is not a change the decoder can report.</p>
     *
     * @param changes mutable list receiving the change entry
     * @param property property identifier
     * @param before formatted pre-edit value
     * @param after formatted post-edit value
     */
    public static void addChangeIfDifferent(
            final List<HistoryChange> changes,
            final String property,
            final FormattedValue before,
            final FormattedValue after) {
        if (!before.readable() && !after.readable()) {
            return;
        }
        final Optional<String> normalizedBefore = normalizeFormattedValue(before);
        final Optional<String> normalizedAfter = normalizeFormattedValue(after);
        if (normalizedBefore.equals(normalizedAfter)) {
            return;
        }
        changes.add(new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(property),
                normalizedBefore,
                normalizedAfter,
                OBJECT_CONTEXT));
    }

    private static Optional<String> normalizeFormattedValue(final FormattedValue value) {
        return value.readable() ? Optional.of(boundValue(value.text())) : Optional.empty();
    }

    private static Optional<String> normalizeOptionalValue(final String value) {
        return Optional.ofNullable(value)
                .map(String::strip)
                .filter(s -> !s.isEmpty())
                .map(BasicDataSummaryFormatters::boundValue);
    }

    /**
     * Resolves the degradation code for a finalized BasicData detail: missing target identity
     * degrades with {@code targetUnresolvedCode}, while any non-relation {@code SET} change with
     * an empty {@code after} or {@code before} degrades with the canonical value-unavailable code.
     *
     * @param target resolved history target
     * @param changes finalized history changes
     * @param targetUnresolvedCode diagnostic code when target identity is absent
     * @return degradation code when detail must be {@code PARTIAL}, or empty for {@code FULL}
     */
    public static Optional<String> resolveDetailDegradation(
            final HistoryTarget target, final List<HistoryChange> changes, final String targetUnresolvedCode) {
        if (target.id().isEmpty()) {
            return Optional.of(targetUnresolvedCode);
        }
        boolean missingBefore = false;
        for (final HistoryChange change : changes) {
            if (change.operation() == HistoryChange.Operation.SET
                    && change.relation().isEmpty()) {
                if (change.after().isEmpty()) {
                    return Optional.of("history.after-value-unavailable");
                }
                if (change.before().isEmpty()) {
                    missingBefore = true;
                }
            }
        }
        return missingBefore ? Optional.of("history.before-value-unavailable") : Optional.empty();
    }

    /**
     * Truncates a formatted change value to {@link #MAX_CHANGE_VALUE_LENGTH} characters.
     *
     * @param value formatted value string
     * @return bounded value string
     */
    public static String boundValue(final String value) {
        if (value.length() <= MAX_CHANGE_VALUE_LENGTH) {
            return value;
        }
        return value.substring(0, MAX_CHANGE_VALUE_LENGTH - 3) + "...";
    }

    /**
     * Clamps a normalized float color channel in {@code [0, 1]} to an 8-bit integer in {@code [0, 255]}.
     *
     * @param value normalized float channel value
     * @return clamped 8-bit integer value
     */
    public static int clampByte(final float value) {
        if (!Float.isFinite(value)) {
            return 0;
        }
        return Math.max(0, Math.min(255, Math.round(value * 255.0f)));
    }

    /**
     * Formats a {@code long[]} value as a bounded length-and-hash summary token.
     *
     * @param raw candidate {@code long[]} object
     * @return encoded summary token, or empty string if not a {@code long[]}
     */
    public static String formatLongArraySummary(final Object raw) {
        if (!(raw instanceof long[] values)) {
            return "";
        }
        if (values.length == 0) {
            return HistoryVocabulary.encodeValueToken("ITEM_COUNT", "0");
        }
        return HistoryVocabulary.encodeValueToken(
                "ARRAY_SUMMARY",
                Integer.toString(values.length),
                String.format(Locale.ROOT, "%08x", Arrays.hashCode(values)));
    }

    /**
     * Formats a {@code float[]} value as a bounded length-and-hash summary token.
     *
     * @param raw candidate {@code float[]} object
     * @return encoded summary token, or empty string if not a {@code float[]}
     */
    public static String formatFloatArraySummary(final Object raw) {
        if (!(raw instanceof float[] values)) {
            return "";
        }
        if (values.length == 0) {
            return HistoryVocabulary.encodeValueToken("ITEM_COUNT", "0");
        }
        int hash = 1;
        for (final float v : values) {
            hash = 31 * hash + Float.floatToIntBits(normalizeZero(v));
        }
        return HistoryVocabulary.encodeValueToken(
                "ARRAY_SUMMARY", Integer.toString(values.length), String.format(Locale.ROOT, "%08x", hash));
    }

    /**
     * Formats an {@code int[]} value as a bounded length-and-hash summary token.
     *
     * @param raw candidate {@code int[]} object
     * @return encoded summary token, or empty string if not an {@code int[]}
     */
    public static String formatIntArraySummary(final Object raw) {
        if (!(raw instanceof int[] values)) {
            return "";
        }
        if (values.length == 0) {
            return HistoryVocabulary.encodeValueToken("ITEM_COUNT", "0");
        }
        return HistoryVocabulary.encodeValueToken(
                "ARRAY_SUMMARY",
                Integer.toString(values.length),
                String.format(Locale.ROOT, "%08x", Arrays.hashCode(values)));
    }

    /**
     * Formats a collection of integers as a bounded preview and hash summary token.
     *
     * <p>An empty collection is a legitimate edit — the last marker or user-data entry was
     * removed — and keeps the same {@code ITEM_COUNT:0} encoding the array summaries use, so it
     * stays a bounded value. Only a value that is not a collection at all is unreadable.</p>
     *
     * @param raw candidate integer collection
     * @param maxNodes maximum preview elements to include
     * @return the formatted collection summary, or an unreadable value
     */
    public static FormattedValue formatIntListSummary(final Object raw, final int maxNodes) {
        if (raw == null) {
            return FormattedValue.absent();
        }
        if (!(raw instanceof Collection<?> list)) {
            return FormattedValue.unreadable();
        }
        if (list.isEmpty()) {
            return FormattedValue.of(HistoryVocabulary.encodeValueToken("ITEM_COUNT", "0"));
        }
        final List<String> previewItems = new ArrayList<>(Math.min(list.size(), maxNodes));
        int hash = 1;
        for (final Object item : list) {
            if (item instanceof Integer intVal) {
                hash = 31 * hash + intVal;
                if (previewItems.size() < maxNodes) {
                    previewItems.add(intVal.toString());
                }
            }
        }
        return FormattedValue.of(encodeBoundedCollectionSummary(
                "ITEM_COUNT", list.size(), "FRAME_LIST", previewItems, list.size(), hash));
    }

    /**
     * Formats an integer-keyed string map as a bounded entry count, preview, and hash summary.
     *
     * <p>An empty map is a legitimate edit — the last marker or user-data entry was removed — and
     * keeps an explicit {@code ENTRY_COUNT:0} encoding so it stays a bounded value. Only a value
     * that is not a map at all is unreadable.</p>
     *
     * @param raw candidate map
     * @param maxNodes maximum preview entries to include
     * @param semanticText projection normalizing one map value to bounded semantic text
     * @return the encoded map summary, empty string when {@code raw} is not a map
     */
    public static String formatIntStringMapSummary(
            final Object raw, final int maxNodes, final Function<Object, String> semanticText) {
        Objects.requireNonNull(semanticText, "semanticText");
        if (!(raw instanceof Map<?, ?> map)) {
            return "";
        }
        if (map.isEmpty()) {
            return HistoryVocabulary.encodeValueToken("ENTRY_COUNT", "0");
        }
        final List<Integer> keys = new ArrayList<>();
        for (final Object key : map.keySet()) {
            if (key instanceof Integer intKey) {
                keys.add(intKey);
            }
        }
        Collections.sort(keys);
        final List<String> previewItems = new ArrayList<>(Math.min(keys.size(), maxNodes));
        int hash = 1;
        for (final Integer key : keys) {
            final String val = semanticText.apply(map.get(key));
            hash = 31 * hash + Objects.hash(key, val);
            if (previewItems.size() < maxNodes) {
                previewItems.add(key + "=" + val);
            }
        }
        return encodeBoundedCollectionSummary(
                "ENTRY_COUNT", map.size(), "MAP_ENTRIES", previewItems, keys.size(), hash);
    }

    /**
     * Encodes a collection summary with count, bounded preview, and hash that fits within
     * {@link #MAX_CHANGE_VALUE_LENGTH}.
     *
     * @param countToken vocabulary token name for the total count
     * @param totalCount total item count
     * @param previewToken vocabulary token name for the preview list
     * @param previewItems candidate preview items
     * @param totalElements total element count represented by the preview
     * @param hash deterministic hash over all elements
     * @return encoded summary token
     */
    public static String encodeBoundedCollectionSummary(
            final String countToken,
            final int totalCount,
            final String previewToken,
            final List<String> previewItems,
            final int totalElements,
            final int hash) {
        final String countEncoded = HistoryVocabulary.encodeValueToken(countToken, Integer.toString(totalCount));
        final String hashEncoded =
                HistoryVocabulary.encodeValueToken("VALUE_HASH", String.format(Locale.ROOT, "%08x", hash));
        for (int limit = previewItems.size(); limit >= 0; limit--) {
            final boolean truncated = limit < totalElements;
            final List<String> parts = new ArrayList<>(3);
            parts.add(countEncoded);
            if (limit > 0) {
                final StringBuilder preview = new StringBuilder();
                for (int i = 0; i < limit; i++) {
                    if (i > 0) {
                        preview.append(',');
                    }
                    preview.append(previewItems.get(i));
                }
                if (truncated) {
                    preview.append(",+").append(totalElements - limit);
                }
                parts.add(HistoryVocabulary.encodeValueToken(previewToken, preview.toString()));
            }
            if (truncated) {
                parts.add(hashEncoded);
            }
            final String encoded = encodeSummaryParts(parts);
            if (encoded.length() <= MAX_CHANGE_VALUE_LENGTH) {
                return encoded;
            }
        }
        return encodeSummaryParts(List.of(countEncoded, hashEncoded));
    }

    /**
     * Formats a nullable numeric movie export field, returning an {@code UNKNOWN} token if absent or non-finite.
     *
     * @param raw candidate numeric object
     * @return formatted number string or {@code UNKNOWN} token
     */
    public static String formatNullableMovieNumber(final Object raw) {
        if (raw instanceof Integer i) {
            return Integer.toString(i);
        }
        if (raw instanceof Long l) {
            return Long.toString(l);
        }
        if (raw instanceof Number n) {
            final double d = n.doubleValue();
            if (Double.isFinite(d)) {
                return Double.toString(d);
            }
        }
        return HistoryVocabulary.encodeValueToken("UNKNOWN");
    }

    /**
     * Encodes one or more summary parts into a single history value token.
     *
     * @param parts summary token parts
     * @return single token or {@code SUMMARY_LIST} token
     */
    public static String encodeSummaryParts(final List<String> parts) {
        if (parts.isEmpty()) {
            return "";
        }
        return parts.size() == 1 ? parts.get(0) : HistoryVocabulary.encodeValueToken("SUMMARY_LIST", parts);
    }

    /**
     * Formats a numeric object as a normalized finite float string.
     *
     * @param raw candidate numeric object
     * @return formatted float string, or empty string if not a finite number
     */
    public static String formatFloatObj(final Object raw) {
        if (!(raw instanceof Number num)) {
            return "";
        }
        final float f = normalizeZero(num.floatValue());
        return Float.isFinite(f) ? Float.toString(f) : "";
    }

    /**
     * Normalizes negative zero ({@code -0.0f}) to positive zero ({@code 0.0f}).
     *
     * @param value float value
     * @return normalized float value
     */
    public static float normalizeZero(final float value) {
        return value == 0.0f ? 0.0f : value;
    }
}
