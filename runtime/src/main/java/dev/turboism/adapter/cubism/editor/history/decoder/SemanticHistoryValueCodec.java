package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.lang.reflect.Array;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/** Bounded typed value codecs used only after an exact semantic descriptor matches. */
final class SemanticHistoryValueCodec {

    private static final Pattern RGB = Pattern.compile("#[0-9a-fA-F]{6}");
    private static final Pattern RGBA = Pattern.compile("#[0-9a-fA-F]{8}");

    private SemanticHistoryValueCodec() {}

    static Optional<String> color(final String value) {
        final String normalized = Objects.requireNonNull(value, "value").strip();
        if (!RGB.matcher(normalized).matches() && !RGBA.matcher(normalized).matches()) {
            return Optional.empty();
        }
        return Optional.of(normalized.toLowerCase(Locale.ROOT));
    }

    static String rgb(final int red, final int green, final int blue) {
        return String.format(Locale.ROOT, "#%02x%02x%02x", channel(red), channel(green), channel(blue));
    }

    static String formatSafeValue(final Object raw, final boolean allowString) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof String text) {
            if (!allowString) {
                return null;
            }
            final String trimmed = text.trim();
            return trimmed.length() <= NativeHistoryDecodeContext.MAX_STRING_LENGTH
                    ? trimmed
                    : trimmed.substring(0, NativeHistoryDecodeContext.MAX_STRING_LENGTH);
        }
        if (raw instanceof Boolean bool) {
            return HistoryVocabulary.encodeBoolean(bool);
        }
        if (raw instanceof Integer || raw instanceof Long || raw instanceof Short || raw instanceof Byte) {
            return Long.toString(((Number) raw).longValue());
        }
        if (raw instanceof Float number) {
            return Float.isFinite(number) ? Float.toString(number) : null;
        }
        if (raw instanceof Double number) {
            return Double.isFinite(number) ? Double.toString(number) : null;
        }
        if (raw instanceof Collection<?> collection) {
            return HistoryVocabulary.encodeValueToken("ITEM_COUNT", Integer.toString(collection.size()));
        }
        if (raw instanceof Map<?, ?> map) {
            return HistoryVocabulary.encodeValueToken("ENTRY_COUNT", Integer.toString(map.size()));
        }
        if (raw.getClass().isArray()) {
            return HistoryVocabulary.encodeValueToken("ITEM_COUNT", Integer.toString(Array.getLength(raw)));
        }
        return null;
    }

    static String encodeSummaryParts(final List<String> parts) {
        if (parts.size() == 1) {
            return parts.get(0);
        }
        return HistoryVocabulary.encodeValueToken("SUMMARY_LIST", parts);
    }

    private static int channel(final int value) {
        if (value < 0 || value > 255) {
            throw new IllegalArgumentException("color channel must be between 0 and 255");
        }
        return value;
    }
}
