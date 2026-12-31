package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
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
import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Array;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.WeakHashMap;
import javax.swing.undo.UndoableEdit;

/** Shared read-only helpers for Tier-1 and Tier-2 Swing undo decoders. */
final class SwingUndoDecoderSupport {

    static final int MAX_SUMMARY_LENGTH = 256;
    static final int MAX_ID_LENGTH = 256;
    static final int MAX_PROPERTY_LENGTH = 128;
    static final int MAX_VALUE_LENGTH = 256;

    private static final int MAX_SUMMARY_DEPTH = 3;
    private static final String SUMMARY_ALIAS_PREFIX = EditorSwingHistorySliceLoader.SUMMARY_ALIAS_PREFIX;
    private static final Set<String> HOST_GUID_ALIASES =
            Set.of(EditorSwingHistorySliceLoader.SCENE_BLENDING_GUID_UUID_STRING_ALIAS);
    private static final Set<String> HOST_ID_ALIASES = Set.of(EditorSwingHistorySliceLoader.SUMMARY_ID_VALUE_ALIAS);
    private static final Map<VerifiedMemberResolver, Map<String, SummaryGroup>> SUMMARY_CACHE = new WeakHashMap<>();

    private record SummaryGroup(String typeSlug, Map<String, StaticSelector> members, Set<String> requiredAliases) {}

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

    static Optional<Object> readField(final VerifiedMemberResolver resolver, final String alias, final Object target) {
        if (target == null || !resolver.hasAlias(alias)) {
            return Optional.empty();
        }
        return readFieldValue(resolver, alias, target, false);
    }

    static Optional<Object> readStaticField(final VerifiedMemberResolver resolver, final String alias) {
        if (resolver == null || !resolver.hasAlias(alias)) {
            return Optional.empty();
        }
        return readFieldValue(resolver, alias, null, true);
    }

    private static Optional<Object> readFieldValue(
            final VerifiedMemberResolver resolver, final String alias, final Object target, final boolean isStatic) {
        try {
            return Optional.ofNullable(HistoryDecoderRuntime.withHandles(resolver, handles -> {
                final var field = isStatic ? handles.catalogStaticField(alias) : handles.catalogField(alias);
                return isStatic ? field.readStatic() : field.read(target);
            }));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return Optional.empty();
        }
    }

    static boolean isLazyPrimitiveAfterPopulated(final Object edit) {
        if (!(edit instanceof UndoableEdit undoable)) {
            return false;
        }
        try {
            return undoable.canRedo();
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
        return new HistoryEntryDetail(
                summary(label),
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                changes,
                Optional.empty(),
                Optional.empty());
    }

    static HistoryEntryDetail partialDetail(
            final String label,
            final HistoryTarget target,
            final String placeholderProperty,
            final String degradationCode) {
        return new HistoryEntryDetail(
                summary(label),
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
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

    private static Optional<String> formatValue(
            final VerifiedMemberResolver resolver, final Object value, final int depth) {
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
            final Optional<String> hostSummary = formatHostObjectSummary(resolver, value, depth);
            if (hostSummary.isPresent()) {
                return hostSummary;
            }
        }
        if (value instanceof Point2D point) {
            return Optional.of("(" + formatNumber(point.getX()) + "," + formatNumber(point.getY()) + ")");
        }
        return Optional.empty();
    }

    private static Optional<String> formatHostObjectSummary(
            final VerifiedMemberResolver resolver, final Object value, final int depth) {
        final Map<String, SummaryGroup> index = summaryIndex(resolver);
        if (index.isEmpty()) {
            return Optional.empty();
        }
        final SummaryGroup group = findSummaryGroup(value.getClass(), index);
        if (group == null || !authorized(resolver, group.requiredAliases())) {
            return Optional.empty();
        }
        return switch (group.typeSlug()) {
            case "ld-color" -> formatLdColor(resolver, group, value);
            case "id" -> readSummaryText(resolver, group, "value", value);
            case "parts-data" ->
                readSummaryText(resolver, group, "local-name", value)
                        .or(() -> readSummaryText(resolver, group, "short-name", value));
            case "model" -> readSummaryText(resolver, group, "name", value);
            case "texture-image" -> formatTextureImage(resolver, group, value);
            case "ld-image" -> formatDimensions(resolver, group, value);
            case "draw-data-creator", "base-data-creator" -> readSummaryText(resolver, group, "local-name", value);
            case "parts-object" ->
                readSummaryMember(resolver, group, "data-id", value)
                        .flatMap(id -> formatValue(resolver, id, depth + 1));
            case "source-image" -> readSummaryText(resolver, group, "combo-box-text", value);
            case "texture-manager" ->
                readSummaryMember(resolver, group, "count", value)
                        .filter(Number.class::isInstance)
                        .map(Number.class::cast)
                        .map(count -> HistoryVocabulary.encodeValueToken(
                                "TEXTURE_COUNT", Integer.toString(count.intValue())));
            case "affine-transform" -> formatAffineTransform(value);
            case "paint-xs" -> formatPaintXs(resolver, group, value, depth);
            case "param-def-set" ->
                readSummaryMember(resolver, group, "param-def-list", value)
                        .filter(Collection.class::isInstance)
                        .map(Collection.class::cast)
                        .map(list -> HistoryVocabulary.encodeValueToken("PARAM_COUNT", Integer.toString(list.size())));
            case "base-creator-ent" -> formatBaseCreatorEnt(resolver, group, value, depth);
            case "point-shape-fill" -> formatPointShapeFill(resolver, group, value);
            case "point-shape-fill-point" -> formatPointShapeFillPoint(resolver, group, value, depth);
            case "source-region" -> formatSourceRegion(resolver, group, value, depth);
            case "source-region-psd-layer" -> formatSourceRegionPsdLayer(resolver, group, value, depth);
            case "relocator-draw-layer" ->
                readSummaryMember(resolver, group, "ddc", value).flatMap(ddc -> formatValue(resolver, ddc, depth + 1));
            case "relocator-source-layer" -> formatRelocatorSourceLayer(resolver, group, value, depth);
            case "layer-ref" -> formatLayerRef(resolver, group, value, depth);
            default -> {
                for (final StaticSelector selector : group.members().values()) {
                    final Optional<String> formatted =
                            readSummaryMember(resolver, selector, value).flatMap(SwingUndoDecoderSupport::formatScalar);
                    if (formatted.isPresent()) {
                        yield formatted;
                    }
                }
                yield Optional.empty();
            }
        };
    }

    private static Optional<String> formatLdColor(
            final VerifiedMemberResolver resolver, final SummaryGroup group, final Object value) {
        final Optional<Object> red = readSummaryMember(resolver, group, "red", value);
        final Optional<Object> green = readSummaryMember(resolver, group, "green", value);
        final Optional<Object> blue = readSummaryMember(resolver, group, "blue", value);
        final Optional<Object> alpha = readSummaryMember(resolver, group, "alpha", value);
        if (red.isPresent()
                && green.isPresent()
                && blue.isPresent()
                && alpha.isPresent()
                && red.orElseThrow() instanceof Number r
                && green.orElseThrow() instanceof Number g
                && blue.orElseThrow() instanceof Number b
                && alpha.orElseThrow() instanceof Number a) {
            return Optional.of("rgba("
                    + formatNumber(r)
                    + ","
                    + formatNumber(g)
                    + ","
                    + formatNumber(b)
                    + ","
                    + formatNumber(a)
                    + ")");
        }
        return Optional.empty();
    }

    private static Optional<String> formatTextureImage(
            final VerifiedMemberResolver resolver, final SummaryGroup group, final Object value) {
        final Optional<String> name = readSummaryText(resolver, group, "name", value);
        final Optional<Object> width = readSummaryMember(resolver, group, "width", value);
        final Optional<Object> height = readSummaryMember(resolver, group, "height", value);
        final boolean hasDimensions = width.isPresent()
                && height.isPresent()
                && width.orElseThrow() instanceof Number
                && height.orElseThrow() instanceof Number;
        if (name.isPresent() && hasDimensions) {
            final int w = ((Number) width.orElseThrow()).intValue();
            final int h = ((Number) height.orElseThrow()).intValue();
            return Optional.of(sanitize(name.orElseThrow() + " (" + w + "x" + h + ")", MAX_VALUE_LENGTH));
        }
        if (name.isPresent()) {
            return name;
        }
        if (hasDimensions) {
            final int w = ((Number) width.orElseThrow()).intValue();
            final int h = ((Number) height.orElseThrow()).intValue();
            return Optional.of(
                    HistoryVocabulary.encodeValueToken("IMAGE_SIZE", Integer.toString(w), Integer.toString(h)));
        }
        return Optional.empty();
    }

    private static Optional<String> formatDimensions(
            final VerifiedMemberResolver resolver, final SummaryGroup group, final Object value) {
        final Optional<Object> width = readSummaryMember(resolver, group, "width", value);
        final Optional<Object> height = readSummaryMember(resolver, group, "height", value);
        if (width.isPresent()
                && height.isPresent()
                && width.orElseThrow() instanceof Number w
                && height.orElseThrow() instanceof Number h) {
            return Optional.of(HistoryVocabulary.encodeValueToken(
                    "IMAGE_SIZE", Integer.toString(w.intValue()), Integer.toString(h.intValue())));
        }
        return Optional.empty();
    }

    private static Optional<String> formatAffineTransform(final Object value) {
        if (!(value instanceof AffineTransform transform)) {
            return Optional.empty();
        }
        return Optional.of("["
                + formatNumber(transform.getScaleX())
                + ","
                + formatNumber(transform.getShearX())
                + ","
                + formatNumber(transform.getTranslateX())
                + ";"
                + formatNumber(transform.getShearY())
                + ","
                + formatNumber(transform.getScaleY())
                + ","
                + formatNumber(transform.getTranslateY())
                + "]");
    }

    private static Optional<String> formatPaintXs(
            final VerifiedMemberResolver resolver, final SummaryGroup group, final Object value, final int depth) {
        final StaticSelector selector = group.members().get("get-paint");
        if (selector == null || selector.kind() != StaticSelector.Kind.METHOD) {
            return Optional.empty();
        }
        final Optional<Object> rawPaint = invoke(resolver, selector.alias(), value, new Object[] {null});
        if (rawPaint.isEmpty()) {
            return Optional.empty();
        }
        final Object paint = rawPaint.orElseThrow();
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

    private static Optional<String> formatBaseCreatorEnt(
            final VerifiedMemberResolver resolver, final SummaryGroup group, final Object value, final int depth) {
        final Optional<String> id = readSummaryMember(resolver, group, "base-data-id", value)
                .flatMap(rawId -> formatValue(resolver, rawId, depth + 1));
        if (id.isPresent()) {
            return id;
        }
        final Optional<String> creator = readSummaryMember(resolver, group, "base-data-creator", value)
                .flatMap(rawCreator -> formatValue(resolver, rawCreator, depth + 1));
        if (creator.isPresent()) {
            return creator;
        }
        return readSummaryMember(resolver, group, "opacity", value)
                .filter(Number.class::isInstance)
                .map(Number.class::cast)
                .map(opacity -> HistoryVocabulary.encodeValueToken("OPACITY_VALUE", formatNumber(opacity)));
    }

    private static Optional<String> formatPointShapeFill(
            final VerifiedMemberResolver resolver, final SummaryGroup group, final Object value) {
        return readSummaryMember(resolver, group, "stroke-opacity", value)
                .filter(Number.class::isInstance)
                .map(Number.class::cast)
                .map(opacity -> HistoryVocabulary.encodeValueToken("STROKE_OPACITY_VALUE", formatNumber(opacity)));
    }

    private static Optional<String> formatPointShapeFillPoint(
            final VerifiedMemberResolver resolver, final SummaryGroup group, final Object value, final int depth) {
        final Optional<String> parent = readSummaryMember(resolver, group, "parent", value)
                .flatMap(rawParent -> formatValue(resolver, rawParent, depth + 1));
        final Optional<String> weight = readSummaryMember(resolver, group, "weight", value)
                .filter(Number.class::isInstance)
                .map(Number.class::cast)
                .map(SwingUndoDecoderSupport::formatNumber);
        if (parent.isPresent() && weight.isPresent()) {
            return Optional.of(HistoryVocabulary.encodeValueToken(
                    "NAMED_POINT_WEIGHT", parent.orElseThrow(), weight.orElseThrow()));
        }
        if (parent.isPresent()) {
            return parent;
        }
        return weight.map(w -> HistoryVocabulary.encodeValueToken("POINT_WEIGHT", w));
    }

    private static Optional<String> formatSourceRegion(
            final VerifiedMemberResolver resolver, final SummaryGroup group, final Object value, final int depth) {
        final Optional<String> sourceImage = readSummaryMember(resolver, group, "source-image", value)
                .flatMap(rawSource -> formatValue(resolver, rawSource, depth + 1));
        if (sourceImage.isPresent()) {
            return sourceImage;
        }
        return readSummaryMember(resolver, group, "region-image", value)
                .flatMap(rawImage -> formatValue(resolver, rawImage, depth + 1));
    }

    private static Optional<String> formatRelocatorSourceLayer(
            final VerifiedMemberResolver resolver, final SummaryGroup group, final Object value, final int depth) {
        final Optional<String> sourceRegion = readSummaryMember(resolver, group, "source-region", value)
                .flatMap(rawRegion -> formatValue(resolver, rawRegion, depth + 1));
        if (sourceRegion.isPresent()) {
            return sourceRegion;
        }
        return readSummaryMember(resolver, group, "src-tex-image", value)
                .flatMap(rawTex -> formatValue(resolver, rawTex, depth + 1));
    }

    private static Optional<String> formatSourceRegionPsdLayer(
            final VerifiedMemberResolver resolver, final SummaryGroup group, final Object value, final int depth) {
        final Optional<String> sourceImage = readSummaryMember(resolver, group, "source-image", value)
                .flatMap(rawSource -> formatValue(resolver, rawSource, depth + 1));
        if (sourceImage.isPresent()) {
            return sourceImage;
        }
        return readSummaryMember(resolver, group, "layer-image", value)
                .flatMap(rawImage -> formatValue(resolver, rawImage, depth + 1));
    }

    private static Optional<String> formatLayerRef(
            final VerifiedMemberResolver resolver, final SummaryGroup group, final Object value, final int depth) {
        final Optional<String> opacity = readSummaryMember(resolver, group, "opacity", value)
                .filter(Number.class::isInstance)
                .map(Number.class::cast)
                .map(SwingUndoDecoderSupport::formatNumber);
        final Optional<String> visible = readSummaryMember(resolver, group, "visible", value)
                .filter(Boolean.class::isInstance)
                .map(Boolean.class::cast)
                .map(Object::toString);
        final Optional<String> editable = readSummaryMember(resolver, group, "editable", value)
                .filter(Boolean.class::isInstance)
                .map(Boolean.class::cast)
                .map(Object::toString);
        final Optional<String> transform = readSummaryMember(resolver, group, "transform", value)
                .flatMap(rawTransform ->
                        formatValue(resolver, rawTransform, depth + 1).or(() -> formatAffineTransform(rawTransform)));
        if (opacity.isEmpty() && visible.isEmpty() && editable.isEmpty() && transform.isEmpty()) {
            return Optional.empty();
        }
        final String unknown = HistoryVocabulary.encodeValueToken("UNKNOWN");
        return Optional.of(HistoryVocabulary.encodeValueToken(
                "LAYER_REF_SUMMARY",
                opacity.orElse(unknown),
                visible.orElse(unknown),
                editable.orElse(unknown),
                transform.orElse(unknown)));
    }

    private static Optional<String> readSummaryText(
            final VerifiedMemberResolver resolver,
            final SummaryGroup group,
            final String memberSlug,
            final Object value) {
        return readSummaryMember(resolver, group, memberSlug, value).flatMap(SwingUndoDecoderSupport::formatScalar);
    }

    private static Optional<Object> readSummaryMember(
            final VerifiedMemberResolver resolver,
            final SummaryGroup group,
            final String memberSlug,
            final Object value) {
        final StaticSelector selector = group.members().get(memberSlug);
        return selector == null ? Optional.empty() : readSummaryMember(resolver, selector, value);
    }

    private static Optional<Object> readSummaryMember(
            final VerifiedMemberResolver resolver, final StaticSelector selector, final Object value) {
        return switch (selector.kind()) {
            case FIELD -> readField(resolver, selector.alias(), value);
            case METHOD -> invoke(resolver, selector.alias(), value);
            default -> Optional.empty();
        };
    }

    private static SummaryGroup findSummaryGroup(final Class<?> startClass, final Map<String, SummaryGroup> index) {
        final Queue<Class<?>> queue = new ArrayDeque<>();
        final Set<Class<?>> visited = new HashSet<>();
        queue.add(startClass);
        visited.add(startClass);
        while (!queue.isEmpty()) {
            final Class<?> current = queue.poll();
            final SummaryGroup match = index.get(current.getName().replace('.', '/'));
            if (match != null) {
                return match;
            }
            final Class<?> superClass = current.getSuperclass();
            if (superClass != null && superClass != Object.class && visited.add(superClass)) {
                queue.add(superClass);
            }
            for (final Class<?> iface : current.getInterfaces()) {
                if (visited.add(iface)) {
                    queue.add(iface);
                }
            }
        }
        return null;
    }

    private static Map<String, SummaryGroup> summaryIndex(final VerifiedMemberResolver resolver) {
        synchronized (SUMMARY_CACHE) {
            final Map<String, SummaryGroup> cached = SUMMARY_CACHE.get(resolver);
            if (cached != null) {
                return cached;
            }
        }
        final Map<String, SummaryGroup> built = buildSummaryIndex(resolver);
        synchronized (SUMMARY_CACHE) {
            final Map<String, SummaryGroup> existing = SUMMARY_CACHE.get(resolver);
            if (existing != null) {
                return existing;
            }
            SUMMARY_CACHE.put(resolver, built);
            return built;
        }
    }

    private static Map<String, SummaryGroup> buildSummaryIndex(final VerifiedMemberResolver resolver) {
        final Map<String, String> ownerToSlug = new HashMap<>();
        final Map<String, Map<String, StaticSelector>> ownerToMembers = new HashMap<>();
        final Map<String, Set<String>> ownerToAliases = new HashMap<>();

        for (final StaticSelector selector : resolver.verifiedSelectors()) {
            if (selector.kind() != StaticSelector.Kind.METHOD && selector.kind() != StaticSelector.Kind.FIELD) {
                continue;
            }
            final String alias = selector.alias();
            if (!alias.startsWith(SUMMARY_ALIAS_PREFIX)) {
                continue;
            }
            final String rest = alias.substring(SUMMARY_ALIAS_PREFIX.length());
            final int dot = rest.indexOf('.');
            if (dot <= 0 || dot >= rest.length() - 1) {
                continue;
            }
            final String typeSlug = rest.substring(0, dot);
            final String memberSlug = rest.substring(dot + 1);
            final String owner = selector.ownerInternalName();
            ownerToSlug.putIfAbsent(owner, typeSlug);
            ownerToMembers
                    .computeIfAbsent(owner, ignored -> new LinkedHashMap<>())
                    .putIfAbsent(memberSlug, selector);
            ownerToAliases
                    .computeIfAbsent(owner, ignored -> new LinkedHashSet<>())
                    .add(alias);
        }

        final Map<String, SummaryGroup> groups = new HashMap<>();
        for (final Map.Entry<String, String> entry : ownerToSlug.entrySet()) {
            final String owner = entry.getKey();
            groups.put(
                    owner,
                    new SummaryGroup(
                            entry.getValue(),
                            Map.copyOf(ownerToMembers.getOrDefault(owner, Map.of())),
                            Set.copyOf(ownerToAliases.getOrDefault(owner, Set.of()))));
        }
        return Map.copyOf(groups);
    }
}
