package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.adapter.cubism.editor.history.decoder.swing.SwingHostObjectSummaryFormatter;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.LinearGradientPaint;
import java.awt.Paint;
import java.awt.RadialGradientPaint;
import java.awt.TexturePaint;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Array;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.swing.undo.UndoableEdit;

/** Shared read-only helpers for Tier-1 and Tier-2 Swing undo decoders. */
final class SwingUndoDecoderSupport {

    static final int MAX_SUMMARY_LENGTH = 256;
    static final int MAX_ID_LENGTH = 256;
    static final int MAX_PROPERTY_LENGTH = 128;
    static final int MAX_VALUE_LENGTH = 256;

    private static final int MAX_SUMMARY_DEPTH = 3;
    private static final Set<String> HOST_GUID_ALIASES =
            Set.of(EditorSwingHistorySliceLoader.SCENE_BLENDING_GUID_UUID_STRING_ALIAS);
    private static final Set<String> HOST_ID_ALIASES = Set.of(EditorSwingHistorySliceLoader.SUMMARY_ID_VALUE_ALIAS);
    private static final SwingHostObjectSummaryFormatter.Support SUMMARY_SUPPORT =
            new SwingHostObjectSummaryFormatter.Support() {
                @Override
                public boolean authorized(final VerifiedMemberResolver resolver, final Set<String> aliases) {
                    return SwingUndoDecoderSupport.authorized(resolver, aliases);
                }

                @Override
                public Optional<Object> readField(
                        final VerifiedMemberResolver resolver, final String alias, final Object target) {
                    return SwingUndoDecoderSupport.readField(resolver, alias, target);
                }

                @Override
                public Optional<Object> invoke(
                        final VerifiedMemberResolver resolver, final String alias, final Object target) {
                    return SwingUndoDecoderSupport.invoke(resolver, alias, target);
                }

                @Override
                public Optional<Object> invoke(
                        final VerifiedMemberResolver resolver,
                        final String alias,
                        final Object target,
                        final Object... arguments) {
                    return SwingUndoDecoderSupport.invoke(resolver, alias, target, arguments);
                }

                @Override
                public Optional<String> formatValue(
                        final VerifiedMemberResolver resolver, final Object value, final int depth) {
                    return SwingUndoDecoderSupport.formatValue(resolver, value, depth);
                }

                @Override
                public Optional<String> formatScalar(final Object value) {
                    return SwingUndoDecoderSupport.formatScalar(value);
                }

                @Override
                public Optional<String> formatPaint(
                        final VerifiedMemberResolver resolver, final Object paint, final int depth) {
                    return SwingUndoDecoderSupport.formatPaintValue(resolver, paint, depth);
                }

                @Override
                public String formatNumber(final Number number) {
                    return SwingUndoDecoderSupport.formatNumber(number);
                }

                @Override
                public Optional<String> optionalText(final Object value, final int maxLength) {
                    return SwingUndoDecoderSupport.optionalText(value, maxLength);
                }

                @Override
                public String sanitize(final CharSequence raw, final int maxLength) {
                    return SwingUndoDecoderSupport.sanitize(raw, maxLength);
                }

                @Override
                public int maxValueLength() {
                    return MAX_VALUE_LENGTH;
                }
            };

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
            return HistoryDecoderRuntime.withHandles(resolver, handles -> handles.isExactClass(alias, target));
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    record FieldReadResult(boolean readable, Object value) {
        static final FieldReadResult FAILED = new FieldReadResult(false, null);

        static FieldReadResult ok(final Object value) {
            return new FieldReadResult(true, value);
        }
    }

    static Optional<Object> readField(final VerifiedMemberResolver resolver, final String alias, final Object target) {
        if (resolver == null || target == null || !resolver.hasAlias(alias)) {
            return Optional.empty();
        }
        return readFieldValue(resolver, alias, target, false);
    }

    static FieldReadResult readFieldNullable(
            final VerifiedMemberResolver resolver, final String alias, final Object target) {
        if (resolver == null || target == null || !resolver.hasAlias(alias)) {
            return FieldReadResult.FAILED;
        }
        return readFieldResult(resolver, alias, target, false);
    }

    static Optional<Object> readStaticField(final VerifiedMemberResolver resolver, final String alias) {
        if (resolver == null || !resolver.hasAlias(alias)) {
            return Optional.empty();
        }
        return readFieldValue(resolver, alias, null, true);
    }

    private static Optional<Object> readFieldValue(
            final VerifiedMemberResolver resolver, final String alias, final Object target, final boolean isStatic) {
        final FieldReadResult result = readFieldResult(resolver, alias, target, isStatic);
        return result.readable() ? Optional.ofNullable(result.value()) : Optional.empty();
    }

    private static FieldReadResult readFieldResult(
            final VerifiedMemberResolver resolver, final String alias, final Object target, final boolean isStatic) {
        try {
            final Object value = HistoryDecoderRuntime.withHandles(resolver, handles -> {
                final var field = isStatic ? handles.catalogStaticField(alias) : handles.catalogField(alias);
                return isStatic ? field.readStatic() : field.read(target);
            });
            return FieldReadResult.ok(value);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return FieldReadResult.FAILED;
        }
    }

    static boolean isLazyPrimitiveAfterPopulated(final Object edit) {
        if (!(edit instanceof UndoableEdit undoable)) {
            return false;
        }
        if (SwingUndoDecoderRegistry.wasLazyPrimitiveAfterPopulated(edit)) {
            return true;
        }
        try {
            if (undoable.canRedo()) {
                SwingUndoDecoderRegistry.markLazyPrimitiveAfterPopulated(edit);
                return true;
            }
            return false;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    static Optional<Object> invoke(final VerifiedMemberResolver resolver, final String alias, final Object target) {
        if (target == null || !resolver.hasAlias(alias)) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(HistoryDecoderRuntime.withHandles(
                    resolver, handles -> handles.catalogMethod(alias).invoke(target)));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return Optional.empty();
        }
    }

    static Optional<Object> invoke(
            final VerifiedMemberResolver resolver, final String alias, final Object target, final Object... arguments) {
        if (target == null || !resolver.hasAlias(alias)) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(HistoryDecoderRuntime.withHandles(
                    resolver, handles -> handles.catalogMethod(alias).invoke(target, arguments)));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return Optional.empty();
        }
    }

    static String summary(final String label) {
        final String sanitized = sanitize(label, MAX_SUMMARY_LENGTH);
        return sanitized.isEmpty() ? "History entry" : sanitized;
    }

    static HistoryEntryDetail fullDetail(
            final String label, final HistoryTarget target, final List<HistoryChange> changes) {
        return fullDetail(label, List.of(target), changes);
    }

    static HistoryEntryDetail fullDetail(
            final String label, final List<HistoryTarget> targets, final List<HistoryChange> changes) {
        return new HistoryEntryDetail(
                summary(label),
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                targets,
                changes,
                Optional.empty(),
                Optional.empty());
    }

    static HistoryEntryDetail partialDetail(
            final String label,
            final HistoryTarget target,
            final String placeholderProperty,
            final String degradationCode) {
        return partialDetail(label, List.of(target), placeholderProperty, degradationCode);
    }

    static HistoryEntryDetail partialDetail(
            final String label,
            final List<HistoryTarget> targets,
            final String placeholderProperty,
            final String degradationCode) {
        return new HistoryEntryDetail(
                summary(label),
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                targets,
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of(placeholderProperty),
                        Optional.empty(),
                        Optional.empty(),
                        OBJECT_CONTEXT)),
                Optional.empty(),
                Optional.of(degradationCode));
    }

    static Optional<String> optionalText(final Object value, final int maxLength) {
        if (!(value instanceof CharSequence text)) {
            return Optional.empty();
        }
        final String sanitized = sanitize(text, maxLength);
        return sanitized.isEmpty() ? Optional.empty() : Optional.of(sanitized);
    }

    static Optional<String> optionalHostGuid(
            final VerifiedMemberResolver resolver, final Object value, final int maxLength) {
        if (resolver == null
                || value == null
                || !authorized(resolver, HOST_GUID_ALIASES)
                || !resolver.hasAlias(EditorSwingHistorySliceLoader.SCENE_BLENDING_GUID_UUID_STRING_ALIAS)) {
            return Optional.empty();
        }
        return invoke(resolver, EditorSwingHistorySliceLoader.SCENE_BLENDING_GUID_UUID_STRING_ALIAS, value)
                .flatMap(v -> optionalText(v, maxLength));
    }

    static Optional<String> optionalHostId(
            final VerifiedMemberResolver resolver, final Object value, final int maxLength) {
        if (resolver == null
                || value == null
                || !authorized(resolver, HOST_ID_ALIASES)
                || !resolver.hasAlias(EditorSwingHistorySliceLoader.SUMMARY_ID_VALUE_ALIAS)) {
            return Optional.empty();
        }
        return readField(resolver, EditorSwingHistorySliceLoader.SUMMARY_ID_VALUE_ALIAS, value)
                .flatMap(v -> optionalText(v, maxLength));
    }

    static String sanitize(final CharSequence raw, final int maxLength) {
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
        if (value instanceof Boolean flag) {
            return Optional.of(HistoryVocabulary.encodeBoolean(flag));
        }
        if (value instanceof Enum<?> enumValue) {
            return Optional.of(HistoryEnumValueEncoder.encodeByHostClassOrUnknown(enumValue));
        }
        if (value instanceof CharSequence) {
            return optionalText(value, MAX_VALUE_LENGTH);
        }
        return Optional.empty();
    }

    static Optional<String> formatValue(final VerifiedMemberResolver resolver, final Object value) {
        return formatValue(resolver, value, 0);
    }

    static Optional<String> formatValue(final VerifiedMemberResolver resolver, final Object value, final int depth) {
        if (value == null) {
            return Optional.empty();
        }
        if (value instanceof CharSequence) {
            return optionalText(value, MAX_VALUE_LENGTH);
        }
        final Optional<String> scalar = formatScalar(value);
        if (scalar.isPresent()) {
            return scalar;
        }
        if (value instanceof BufferedImage image) {
            return Optional.of(HistoryVocabulary.encodeValueToken(
                    "IMAGE_SIZE", Integer.toString(image.getWidth()), Integer.toString(image.getHeight())));
        }
        if (value instanceof File file) {
            return optionalText(file.getName(), MAX_VALUE_LENGTH);
        }
        if (value.getClass().isArray()) {
            return Optional.of(
                    HistoryVocabulary.encodeValueToken("ITEM_COUNT", Integer.toString(Array.getLength(value))));
        }
        if (value instanceof Collection<?> collection) {
            return Optional.of(HistoryVocabulary.encodeValueToken("ITEM_COUNT", Integer.toString(collection.size())));
        }
        if (value instanceof Map<?, ?> map) {
            return Optional.of(HistoryVocabulary.encodeValueToken("ENTRY_COUNT", Integer.toString(map.size())));
        }
        if (resolver != null && depth < MAX_SUMMARY_DEPTH) {
            final Optional<String> hostSummary =
                    SwingHostObjectSummaryFormatter.formatHostObjectSummary(resolver, value, depth, SUMMARY_SUPPORT);
            if (hostSummary.isPresent()) {
                return hostSummary;
            }
        }
        if (value instanceof Point2D point) {
            return Optional.of("(" + formatNumber(point.getX()) + "," + formatNumber(point.getY()) + ")");
        }
        return Optional.empty();
    }

    private static Optional<String> formatPaintValue(
            final VerifiedMemberResolver resolver, final Object paint, final int depth) {
        final Optional<String> nested = formatValue(resolver, paint, depth + 1);
        if (nested.isPresent()) {
            return nested;
        }
        if (paint instanceof Color color) {
            return Optional.of(formatAwtColor(color));
        }
        if (paint instanceof GradientPaint gradient) {
            return Optional.of(HistoryVocabulary.encodeValueToken(
                    "PAINT_GRADIENT", formatAwtColor(gradient.getColor1()), formatAwtColor(gradient.getColor2())));
        }
        if (paint instanceof LinearGradientPaint) {
            return Optional.of(HistoryVocabulary.encodeValueToken("PAINT_LINEAR_GRADIENT"));
        }
        if (paint instanceof RadialGradientPaint) {
            return Optional.of(HistoryVocabulary.encodeValueToken("PAINT_RADIAL_GRADIENT"));
        }
        if (paint instanceof TexturePaint) {
            return Optional.of(HistoryVocabulary.encodeValueToken("PAINT_TEXTURE"));
        }
        if (paint instanceof Paint) {
            return Optional.of(HistoryVocabulary.encodeValueToken("PAINT_GENERIC"));
        }
        return Optional.empty();
    }

    private static String formatAwtColor(final Color color) {
        return "rgba("
                + formatNumber(color.getRed() / 255.0f)
                + ","
                + formatNumber(color.getGreen() / 255.0f)
                + ","
                + formatNumber(color.getBlue() / 255.0f)
                + ","
                + formatNumber(color.getAlpha() / 255.0f)
                + ")";
    }
}
