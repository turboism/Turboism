package dev.turboism.adapter.cubism.editor.history.decoder.basicdata;

import static dev.turboism.adapter.cubism.editor.history.decoder.basicdata.BasicDataFieldCatalog.COORDINATES_PER_VERTEX;
import static dev.turboism.adapter.cubism.editor.history.decoder.basicdata.BasicDataFieldCatalog.INDICES_PER_TRIANGLE;
import static dev.turboism.adapter.cubism.editor.history.decoder.basicdata.BasicDataFieldCatalog.OBJECT_CONTEXT;

import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Bounded value and collection summary formatters for {@code BasicDataUndoDecoder}.
 */
public final class BasicDataSummaryFormatters {

    public static final int MAX_CHANGE_VALUE_LENGTH = 256;

    private BasicDataSummaryFormatters() {}

    public static String topologySummary(final int positionFloats, final int indexCount) {
        return HistoryVocabulary.encodeValueToken(
                "MESH_TOPOLOGY",
                Integer.toString(positionFloats / COORDINATES_PER_VERTEX),
                Integer.toString(indexCount / INDICES_PER_TRIANGLE));
    }

    public static void addChangeIfDifferent(
            final List<HistoryChange> changes, final String property, final String before, final String after) {
        if (before.equals(after)) {
            return;
        }
        changes.add(new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(property),
                Optional.of(boundValue(before)),
                Optional.of(boundValue(after)),
                OBJECT_CONTEXT));
    }

    public static String boundValue(final String value) {
        if (value.length() <= MAX_CHANGE_VALUE_LENGTH) {
            return value;
        }
        return value.substring(0, MAX_CHANGE_VALUE_LENGTH - 3) + "...";
    }

    public static int clampByte(final float value) {
        if (!Float.isFinite(value)) {
            return 0;
        }
        return Math.max(0, Math.min(255, Math.round(value * 255.0f)));
    }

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

    public static String formatIntListSummary(final Object raw, final int maxNodes) {
        if (!(raw instanceof Collection<?> list) || list.isEmpty()) {
            return "";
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
        return encodeBoundedCollectionSummary("ITEM_COUNT", list.size(), "FRAME_LIST", previewItems, list.size(), hash);
    }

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

    public static String encodeSummaryParts(final List<String> parts) {
        if (parts.isEmpty()) {
            return "";
        }
        return parts.size() == 1 ? parts.get(0) : HistoryVocabulary.encodeValueToken("SUMMARY_LIST", parts);
    }

    public static String formatFloatObj(final Object raw) {
        if (!(raw instanceof Number num)) {
            return "";
        }
        final float f = normalizeZero(num.floatValue());
        return Float.isFinite(f) ? Float.toString(f) : "";
    }

    public static float normalizeZero(final float value) {
        return value == 0.0f ? 0.0f : value;
    }
}
