package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/** Shared read-only helpers for Tier-1 and Tier-2 Swing undo decoders. */
final class SwingUndoDecoderSupport {

    static final int MAX_SUMMARY_LENGTH = 256;
    static final int MAX_ID_LENGTH = 256;
    static final int MAX_PROPERTY_LENGTH = 128;
    static final int MAX_VALUE_LENGTH = 256;

    static final HistoryEditContext OBJECT_CONTEXT =
            new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());
    static final HistoryEditContext DOCUMENT_CONTEXT =
            new HistoryEditContext(HistoryEditContext.Kind.DOCUMENT, Optional.empty(), List.of());

    private SwingUndoDecoderSupport() {}

    static boolean authorized(final VerifiedMemberResolver resolver, final Set<String> aliases) {
        try {
            return resolver.authorizesFeature(
                    EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                    EditorSwingHistorySliceLoader.CAPABILITY_SWING_SEMANTIC_READ,
                    aliases);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    static boolean isExactInstance(final VerifiedMemberResolver resolver, final String alias, final Object target) {
        if (target == null || !resolver.hasAlias(alias)) {
            return false;
        }
        try {
            return resolver.isExactInstance(alias, target);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    static Optional<Object> readField(final VerifiedMemberResolver resolver, final String alias, final Object target) {
        if (target == null || !resolver.hasAlias(alias)) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(resolver.readField(alias, target));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return Optional.empty();
        }
    }

    static Optional<Object> invoke(final VerifiedMemberResolver resolver, final String alias, final Object target) {
        if (target == null || !resolver.hasAlias(alias)) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(resolver.invoke(alias, target));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return Optional.empty();
        }
    }

    static String summary(final String label) {
        final String sanitized = sanitize(label, MAX_SUMMARY_LENGTH);
        return sanitized.isEmpty() ? "History entry" : sanitized;
    }

    static Optional<String> optionalText(final Object value, final int maxLength) {
        if (value == null) {
            return Optional.empty();
        }
        final String sanitized = sanitize(String.valueOf(value), maxLength);
        return sanitized.isEmpty() ? Optional.empty() : Optional.of(sanitized);
    }

    static String sanitize(final String raw, final int maxLength) {
        if (raw == null) {
            return "";
        }
        final StringBuilder cleaned = new StringBuilder(Math.min(raw.length(), maxLength));
        for (int i = 0; i < raw.length(); i++) {
            final char ch = raw.charAt(i);
            cleaned.append(Character.isISOControl(ch) ? ' ' : ch);
        }
        final String stripped = cleaned.toString().strip();
        if (stripped.length() <= maxLength) {
            return stripped;
        }
        return stripped.substring(0, maxLength).strip();
    }

    static String formatNumber(final Number number) {
        if (number instanceof Float || number instanceof Double) {
            final double value = number.doubleValue();
            if (!Double.isFinite(value)) {
                return String.valueOf(value);
            }
            if (Math.rint(value) == value && Math.abs(value) < 1e9) {
                return String.format(Locale.ROOT, "%.1f", value);
            }
            return String.format(Locale.ROOT, "%.4f", value)
                    .replaceAll("0+$", "")
                    .replaceAll("\\.$", ".0");
        }
        return String.valueOf(number);
    }

    static Optional<String> formatScalar(final Object value) {
        if (value == null) {
            return Optional.empty();
        }
        if (value instanceof Number number) {
            return Optional.of(formatNumber(number));
        }
        if (value instanceof Boolean || value instanceof Enum<?>) {
            return Optional.of(value.toString());
        }
        return optionalText(value, MAX_VALUE_LENGTH);
    }
}
