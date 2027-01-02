package dev.turboism.adapter.cubism.editor.history.decoder.swing;

import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.awt.geom.AffineTransform;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Formats verified host object summaries for Tier-1 and Tier-2 Swing undo decoders.
 *
 * <p>Indexes {@code summary.*} selectors per {@link VerifiedMemberResolver} and dispatches
 * type-specific summary formatting through the caller-supplied {@link Support} bridge.</p>
 */
public final class SwingHostObjectSummaryFormatter {

    private static final String SUMMARY_ALIAS_PREFIX = EditorSwingHistorySliceLoader.SUMMARY_ALIAS_PREFIX;
    private static final Map<VerifiedMemberResolver, Map<String, SummaryGroup>> SUMMARY_CACHE = new WeakHashMap<>();

    private record SummaryGroup(String typeSlug, Map<String, StaticSelector> members, Set<String> requiredAliases) {}

    /** Read-only decoder support callbacks used during recursive host object summary formatting. */
    public interface Support {

        /**
         * Returns whether the given resolver authorizes the required summary aliases.
         *
         * @param resolver verified member resolver
         * @param aliases required selector aliases
         * @return {@code true} when authorized
         */
        boolean authorized(VerifiedMemberResolver resolver, Set<String> aliases);

        /**
         * Reads a verified instance field from {@code target}.
         *
         * @param resolver verified member resolver
         * @param alias field selector alias
         * @param target host object instance
         * @return field value when readable and non-null
         */
        Optional<Object> readField(VerifiedMemberResolver resolver, String alias, Object target);

        /**
         * Invokes a verified no-arg method on {@code target}.
         *
         * @param resolver verified member resolver
         * @param alias method selector alias
         * @param target host object instance
         * @return return value when invokable and non-null
         */
        Optional<Object> invoke(VerifiedMemberResolver resolver, String alias, Object target);

        /**
         * Invokes a verified method with arguments on {@code target}.
         *
         * @param resolver verified member resolver
         * @param alias method selector alias
         * @param target host object instance
         * @param arguments invocation arguments
         * @return return value when invokable and non-null
         */
        Optional<Object> invoke(VerifiedMemberResolver resolver, String alias, Object target, Object... arguments);

        /**
         * Formats an arbitrary nested value at the specified recursion depth.
         *
         * @param resolver verified member resolver
         * @param value nested value to format
         * @param depth current recursion depth
         * @return formatted summary when representable
         */
        Optional<String> formatValue(VerifiedMemberResolver resolver, Object value, int depth);

        /**
         * Formats a scalar value (number, boolean, enum, or char sequence).
         *
         * @param value scalar candidate
         * @return formatted scalar text when supported
         */
        Optional<String> formatScalar(Object value);

        /**
         * Formats a paint object resolved from a host {@code paint-xs} wrapper.
         *
         * @param resolver verified member resolver
         * @param paint resolved paint object
         * @param depth current recursion depth
         * @return formatted paint summary when representable
         */
        Optional<String> formatPaint(VerifiedMemberResolver resolver, Object paint, int depth);

        /**
         * Formats a numeric value using the canonical history number representation.
         *
         * @param number numeric value
         * @return formatted number text
         */
        String formatNumber(Number number);

        /**
         * Sanitizes and bounds a text candidate.
         *
         * @param value text candidate
         * @param maxLength maximum allowed length
         * @return sanitized non-empty text when present
         */
        Optional<String> optionalText(Object value, int maxLength);

        /**
         * Strips control characters and bounds raw text to {@code maxLength}.
         *
         * @param raw raw character sequence
         * @param maxLength maximum allowed length
         * @return sanitized string
         */
        String sanitize(CharSequence raw, int maxLength);

        /**
         * Returns the maximum length for formatted summary values.
         *
         * @return maximum value length
         */
        int maxValueLength();
    }

    private SwingHostObjectSummaryFormatter() {}

    /**
     * Formats a host object summary using verified {@code summary.*} selectors when available.
     *
     * @param resolver verified member resolver
     * @param value host object to summarize
     * @param depth current recursion depth
     * @param support read-only formatting and reflection callbacks
     * @return formatted summary when a matching authorized summary group produces output
     */
    public static Optional<String> formatHostObjectSummary(
            final VerifiedMemberResolver resolver, final Object value, final int depth, final Support support) {
        final Map<String, SummaryGroup> index = summaryIndex(resolver);
        if (index.isEmpty()) {
            return Optional.empty();
        }
        final SummaryGroup group = findSummaryGroup(value.getClass(), index);
        if (group == null || !support.authorized(resolver, group.requiredAliases())) {
            return Optional.empty();
        }
        return switch (group.typeSlug()) {
            case "ld-color" -> formatLdColor(resolver, group, value, support);
            case "id" -> readSummaryText(resolver, group, "value", value, support);
            case "parts-data" ->
                readSummaryText(resolver, group, "local-name", value, support)
                        .or(() -> readSummaryText(resolver, group, "short-name", value, support));
            case "model" -> readSummaryText(resolver, group, "name", value, support);
            case "texture-image" -> formatTextureImage(resolver, group, value, support);
            case "ld-image" -> formatDimensions(resolver, group, value, support);
            case "draw-data-creator", "base-data-creator" ->
                readSummaryText(resolver, group, "local-name", value, support);
            case "parts-object" ->
                readSummaryMember(resolver, group, "data-id", value, support)
                        .flatMap(id -> support.formatValue(resolver, id, depth + 1));
            case "source-image" -> readSummaryText(resolver, group, "combo-box-text", value, support);
            case "texture-manager" ->
                readSummaryMember(resolver, group, "count", value, support)
                        .filter(Number.class::isInstance)
                        .map(Number.class::cast)
                        .map(count -> HistoryVocabulary.encodeValueToken(
                                "TEXTURE_COUNT", Integer.toString(count.intValue())));
            case "affine-transform" -> formatAffineTransform(value, support);
            case "i-color" -> formatIColor(resolver, group, value, depth, support);
            case "paint-xs" -> formatPaintXs(resolver, group, value, depth, support);
            case "param-def-set" ->
                readSummaryMember(resolver, group, "param-def-list", value, support)
                        .filter(Collection.class::isInstance)
                        .map(Collection.class::cast)
                        .map(list -> HistoryVocabulary.encodeValueToken("PARAM_COUNT", Integer.toString(list.size())));
            case "base-creator-ent" -> formatBaseCreatorEnt(resolver, group, value, depth, support);
            case "point-shape-fill" -> formatPointShapeFill(resolver, group, value, support);
            case "point-shape-fill-point" -> formatPointShapeFillPoint(resolver, group, value, depth, support);
            case "source-region" -> formatSourceRegion(resolver, group, value, depth, support);
            case "source-region-psd-layer" -> formatSourceRegionPsdLayer(resolver, group, value, depth, support);
            case "relocator-draw-layer" ->
                readSummaryMember(resolver, group, "ddc", value, support)
                        .flatMap(ddc -> support.formatValue(resolver, ddc, depth + 1));
            case "relocator-source-layer" -> formatRelocatorSourceLayer(resolver, group, value, depth, support);
            case "layer-ref" -> formatLayerRef(resolver, group, value, depth, support);
            case "movie-effect-visual-state" -> formatMovieEffectVisualState(resolver, group, value, depth, support);
            case "mv-attr-pt" -> formatMvAttrPt(resolver, group, value, support);
            case "mv-attr-f" -> formatMvAttrF(resolver, group, value, support);
            case "text-layer" -> formatTextLayer(resolver, group, value, depth, support);
            case "draw-data" -> formatDrawData(resolver, group, value, depth, support);
            case "mv-attr" -> formatMvAttr(resolver, group, value, depth, support);
            case "mv-track" -> formatMvTrack(resolver, group, value, depth, support);
            case "basic-morph" -> formatBasicMorph(resolver, group, value, support);
            default -> {
                for (final StaticSelector selector : group.members().values()) {
                    final Optional<String> formatted = readSummaryMember(resolver, selector, value, support)
                            .flatMap(memberValue -> support.formatValue(resolver, memberValue, depth + 1));
                    if (formatted.isPresent()) {
                        yield formatted;
                    }
                }
                yield Optional.empty();
            }
        };
    }

    private static Optional<String> formatLdColor(
            final VerifiedMemberResolver resolver,
            final SummaryGroup group,
            final Object value,
            final Support support) {
        final Optional<Object> red = readSummaryMember(resolver, group, "red", value, support);
        final Optional<Object> green = readSummaryMember(resolver, group, "green", value, support);
        final Optional<Object> blue = readSummaryMember(resolver, group, "blue", value, support);
        final Optional<Object> alpha = readSummaryMember(resolver, group, "alpha", value, support);
        if (red.isPresent()
                && green.isPresent()
                && blue.isPresent()
                && alpha.isPresent()
                && red.orElseThrow() instanceof Number r
                && green.orElseThrow() instanceof Number g
                && blue.orElseThrow() instanceof Number b
                && alpha.orElseThrow() instanceof Number a) {
            return Optional.of("rgba("
                    + support.formatNumber(r)
                    + ","
                    + support.formatNumber(g)
                    + ","
                    + support.formatNumber(b)
                    + ","
                    + support.formatNumber(a)
                    + ")");
        }
        return Optional.empty();
    }

    private static Optional<String> formatTextureImage(
            final VerifiedMemberResolver resolver,
            final SummaryGroup group,
            final Object value,
            final Support support) {
        final Optional<String> name = readSummaryText(resolver, group, "name", value, support);
        final Optional<Object> width = readSummaryMember(resolver, group, "width", value, support);
        final Optional<Object> height = readSummaryMember(resolver, group, "height", value, support);
        final boolean hasDimensions = width.isPresent()
                && height.isPresent()
                && width.orElseThrow() instanceof Number
                && height.orElseThrow() instanceof Number;
        if (name.isPresent() && hasDimensions) {
            final int w = ((Number) width.orElseThrow()).intValue();
            final int h = ((Number) height.orElseThrow()).intValue();
            return Optional.of(
                    support.sanitize(name.orElseThrow() + " (" + w + "x" + h + ")", support.maxValueLength()));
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
            final VerifiedMemberResolver resolver,
            final SummaryGroup group,
            final Object value,
            final Support support) {
        final Optional<Object> width = readSummaryMember(resolver, group, "width", value, support);
        final Optional<Object> height = readSummaryMember(resolver, group, "height", value, support);
        if (width.isPresent()
                && height.isPresent()
                && width.orElseThrow() instanceof Number w
                && height.orElseThrow() instanceof Number h) {
            return Optional.of(HistoryVocabulary.encodeValueToken(
                    "IMAGE_SIZE", Integer.toString(w.intValue()), Integer.toString(h.intValue())));
        }
        return Optional.empty();
    }

    private static Optional<String> formatAffineTransform(final Object value, final Support support) {
        if (!(value instanceof AffineTransform transform)) {
            return Optional.empty();
        }
        return Optional.of("["
                + support.formatNumber(transform.getScaleX())
                + ","
                + support.formatNumber(transform.getShearX())
                + ","
                + support.formatNumber(transform.getTranslateX())
                + ";"
                + support.formatNumber(transform.getShearY())
                + ","
                + support.formatNumber(transform.getScaleY())
                + ","
                + support.formatNumber(transform.getTranslateY())
                + "]");
    }

    private static Optional<String> formatIColor(
            final VerifiedMemberResolver resolver,
            final SummaryGroup group,
            final Object value,
            final int depth,
            final Support support) {
        final StaticSelector selector = group.members().get("get-color");
        if (selector == null || selector.kind() != StaticSelector.Kind.METHOD) {
            return Optional.empty();
        }
        final Optional<Object> rawColor = support.invoke(resolver, selector.alias(), value, new Object[] {null});
        if (rawColor.isEmpty()) {
            return Optional.empty();
        }
        return support.formatValue(resolver, rawColor.orElseThrow(), depth + 1);
    }

    private static Optional<String> formatPaintXs(
            final VerifiedMemberResolver resolver,
            final SummaryGroup group,
            final Object value,
            final int depth,
            final Support support) {
        final StaticSelector selector = group.members().get("get-paint");
        if (selector == null || selector.kind() != StaticSelector.Kind.METHOD) {
            return Optional.empty();
        }
        final Optional<Object> rawPaint = support.invoke(resolver, selector.alias(), value, new Object[] {null});
        if (rawPaint.isEmpty()) {
            return Optional.empty();
        }
        return support.formatPaint(resolver, rawPaint.orElseThrow(), depth);
    }

    private static Optional<String> formatBaseCreatorEnt(
            final VerifiedMemberResolver resolver,
            final SummaryGroup group,
            final Object value,
            final int depth,
            final Support support) {
        final Optional<String> id = readSummaryMember(resolver, group, "base-data-id", value, support)
                .flatMap(rawId -> support.formatValue(resolver, rawId, depth + 1));
        if (id.isPresent()) {
            return id;
        }
        final Optional<String> creator = readSummaryMember(resolver, group, "base-data-creator", value, support)
                .flatMap(rawCreator -> support.formatValue(resolver, rawCreator, depth + 1));
        if (creator.isPresent()) {
            return creator;
        }
        return readSummaryMember(resolver, group, "opacity", value, support)
                .filter(Number.class::isInstance)
                .map(Number.class::cast)
                .map(opacity -> HistoryVocabulary.encodeValueToken("OPACITY_VALUE", support.formatNumber(opacity)));
    }

    private static Optional<String> formatPointShapeFill(
            final VerifiedMemberResolver resolver,
            final SummaryGroup group,
            final Object value,
            final Support support) {
        return readSummaryMember(resolver, group, "stroke-opacity", value, support)
                .filter(Number.class::isInstance)
                .map(Number.class::cast)
                .map(opacity ->
                        HistoryVocabulary.encodeValueToken("STROKE_OPACITY_VALUE", support.formatNumber(opacity)));
    }

    private static Optional<String> formatPointShapeFillPoint(
            final VerifiedMemberResolver resolver,
            final SummaryGroup group,
            final Object value,
            final int depth,
            final Support support) {
        final Optional<String> parent = readSummaryMember(resolver, group, "parent", value, support)
                .flatMap(rawParent -> support.formatValue(resolver, rawParent, depth + 1));
        final Optional<String> weight = readSummaryMember(resolver, group, "weight", value, support)
                .filter(Number.class::isInstance)
                .map(Number.class::cast)
                .map(support::formatNumber);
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
            final VerifiedMemberResolver resolver,
            final SummaryGroup group,
            final Object value,
            final int depth,
            final Support support) {
        final Optional<String> sourceImage = readSummaryMember(resolver, group, "source-image", value, support)
                .flatMap(rawSource -> support.formatValue(resolver, rawSource, depth + 1));
        if (sourceImage.isPresent()) {
            return sourceImage;
        }
        return readSummaryMember(resolver, group, "region-image", value, support)
                .flatMap(rawImage -> support.formatValue(resolver, rawImage, depth + 1));
    }

    private static Optional<String> formatRelocatorSourceLayer(
            final VerifiedMemberResolver resolver,
            final SummaryGroup group,
            final Object value,
            final int depth,
            final Support support) {
        final Optional<String> sourceRegion = readSummaryMember(resolver, group, "source-region", value, support)
                .flatMap(rawRegion -> support.formatValue(resolver, rawRegion, depth + 1));
        if (sourceRegion.isPresent()) {
            return sourceRegion;
        }
        return readSummaryMember(resolver, group, "src-tex-image", value, support)
                .flatMap(rawTex -> support.formatValue(resolver, rawTex, depth + 1));
    }

    private static Optional<String> formatSourceRegionPsdLayer(
            final VerifiedMemberResolver resolver,
            final SummaryGroup group,
            final Object value,
            final int depth,
            final Support support) {
        final Optional<String> sourceImage = readSummaryMember(resolver, group, "source-image", value, support)
                .flatMap(rawSource -> support.formatValue(resolver, rawSource, depth + 1));
        if (sourceImage.isPresent()) {
            return sourceImage;
        }
        return readSummaryMember(resolver, group, "layer-image", value, support)
                .flatMap(rawImage -> support.formatValue(resolver, rawImage, depth + 1));
    }

    private static Optional<String> formatLayerRef(
            final VerifiedMemberResolver resolver,
            final SummaryGroup group,
            final Object value,
            final int depth,
            final Support support) {
        final Optional<String> opacity = readSummaryMember(resolver, group, "opacity", value, support)
                .filter(Number.class::isInstance)
                .map(Number.class::cast)
                .map(support::formatNumber);
        final Optional<String> visible = readSummaryMember(resolver, group, "visible", value, support)
                .filter(Boolean.class::isInstance)
                .map(Boolean.class::cast)
                .map(HistoryVocabulary::encodeBoolean);
        final Optional<String> editable = readSummaryMember(resolver, group, "editable", value, support)
                .filter(Boolean.class::isInstance)
                .map(Boolean.class::cast)
                .map(HistoryVocabulary::encodeBoolean);
        final Optional<String> transform = readSummaryMember(resolver, group, "transform", value, support)
                .flatMap(rawTransform -> support.formatValue(resolver, rawTransform, depth + 1)
                        .or(() -> formatAffineTransform(rawTransform, support)));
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

    private static Optional<String> formatMovieEffectVisualState(
            final VerifiedMemberResolver resolver,
            final SummaryGroup group,
            final Object value,
            final int depth,
            final Support support) {
        final Optional<String> xy = readSummaryMember(resolver, group, "xy", value, support)
                .flatMap(raw -> support.formatValue(resolver, raw, depth + 1));
        final Optional<String> scaleX = readSummaryMember(resolver, group, "scale-x", value, support)
                .flatMap(raw -> support.formatValue(resolver, raw, depth + 1));
        final Optional<String> scaleY = readSummaryMember(resolver, group, "scale-y", value, support)
                .flatMap(raw -> support.formatValue(resolver, raw, depth + 1));
        final Optional<String> rotate = readSummaryMember(resolver, group, "rotate", value, support)
                .flatMap(raw -> support.formatValue(resolver, raw, depth + 1));
        final Optional<String> anchorXy = readSummaryMember(resolver, group, "anchor-xy", value, support)
                .flatMap(raw -> support.formatValue(resolver, raw, depth + 1));
        final Optional<String> shear = readSummaryMember(resolver, group, "shear", value, support)
                .flatMap(raw -> support.formatValue(resolver, raw, depth + 1));
        if (xy.isEmpty()
                && scaleX.isEmpty()
                && scaleY.isEmpty()
                && rotate.isEmpty()
                && anchorXy.isEmpty()
                && shear.isEmpty()) {
            return Optional.empty();
        }
        final String unknown = HistoryVocabulary.encodeValueToken("UNKNOWN");
        return Optional.of(HistoryVocabulary.encodeValueToken(
                "MOVIE_EFFECT_VISUAL_SUMMARY",
                xy.orElse(unknown),
                scaleX.orElse(unknown),
                scaleY.orElse(unknown),
                rotate.orElse(unknown),
                anchorXy.orElse(unknown),
                shear.orElse(unknown)));
    }

    private static Optional<String> formatMvAttrPt(
            final VerifiedMemberResolver resolver,
            final SummaryGroup group,
            final Object value,
            final Support support) {
        final Optional<String> xRange = formatFiniteRange(
                readFiniteNumber(resolver, group, "cur-min-x", value, support),
                readFiniteNumber(resolver, group, "cur-max-x", value, support),
                support);
        final Optional<String> yRange = formatFiniteRange(
                readFiniteNumber(resolver, group, "cur-min-y", value, support),
                readFiniteNumber(resolver, group, "cur-max-y", value, support),
                support);
        final Optional<Integer> keyFrames = readKeyFrameCount(resolver, group, value, support);
        final String coords;
        if (xRange.isPresent() && yRange.isPresent()) {
            coords = "(" + xRange.orElseThrow() + "," + yRange.orElseThrow() + ")";
        } else if (xRange.isPresent()) {
            coords = "(" + xRange.orElseThrow() + ",?)";
        } else if (yRange.isPresent()) {
            coords = "(?," + yRange.orElseThrow() + ")";
        } else {
            coords = "";
        }
        if (!coords.isEmpty()) {
            final String withKeys = keyFrames
                    .filter(count -> count > 0)
                    .map(count -> coords + " [" + count + "]")
                    .orElse(coords);
            return support.optionalText(withKeys, support.maxValueLength());
        }
        return keyFrames
                .filter(count -> count > 0)
                .map(count -> HistoryVocabulary.encodeValueToken("ITEM_COUNT", Integer.toString(count)));
    }

    private static Optional<String> formatMvAttrF(
            final VerifiedMemberResolver resolver,
            final SummaryGroup group,
            final Object value,
            final Support support) {
        final Optional<String> range = formatFiniteRange(
                readFiniteNumber(resolver, group, "cur-min", value, support),
                readFiniteNumber(resolver, group, "cur-max", value, support),
                support);
        final Optional<Integer> keyFrames = readKeyFrameCount(resolver, group, value, support);
        if (range.isPresent()) {
            final String formatted = range.orElseThrow();
            final String withKeys = keyFrames
                    .filter(count -> count > 0)
                    .map(count -> formatted + " [" + count + "]")
                    .orElse(formatted);
            return support.optionalText(withKeys, support.maxValueLength());
        }
        return keyFrames
                .filter(count -> count > 0)
                .map(count -> HistoryVocabulary.encodeValueToken("ITEM_COUNT", Integer.toString(count)));
    }

    private static Optional<String> formatTextLayer(
            final VerifiedMemberResolver resolver,
            final SummaryGroup group,
            final Object value,
            final int depth,
            final Support support) {
        final Optional<String> text =
                readSummaryMember(resolver, group, "text", value, support).flatMap(v -> support.optionalText(v, 48));
        final Optional<String> fontSize =
                readFiniteNumber(resolver, group, "font-size", value, support).map(support::formatNumber);
        final Optional<String> strokeWidth = readFiniteNumber(resolver, group, "stroke-width", value, support)
                .map(support::formatNumber);
        final Optional<String> textAlign = readSummaryMember(resolver, group, "text-align", value, support)
                .filter(Number.class::isInstance)
                .map(Number.class::cast)
                .map(align -> Integer.toString(align.intValue()));
        final Optional<String> verticalLine = readSummaryMember(resolver, group, "vertical-line", value, support)
                .filter(Boolean.class::isInstance)
                .map(Boolean.class::cast)
                .map(HistoryVocabulary::encodeBoolean);
        final Optional<String> fillColor = readSummaryMember(resolver, group, "fill-color", value, support)
                .flatMap(raw -> support.formatValue(resolver, raw, depth + 1));
        final Optional<String> drawColor = readSummaryMember(resolver, group, "draw-color", value, support)
                .flatMap(raw -> support.formatValue(resolver, raw, depth + 1));
        if (text.isEmpty()
                && fontSize.isEmpty()
                && strokeWidth.isEmpty()
                && textAlign.isEmpty()
                && verticalLine.isEmpty()
                && fillColor.isEmpty()
                && drawColor.isEmpty()) {
            return Optional.empty();
        }
        final String unknown = HistoryVocabulary.encodeValueToken("UNKNOWN");
        return Optional.of(HistoryVocabulary.encodeValueToken(
                "TEXT_LAYER_SUMMARY",
                text.orElse(unknown),
                fontSize.orElse(unknown),
                strokeWidth.orElse(unknown),
                textAlign.orElse(unknown),
                verticalLine.orElse(unknown),
                fillColor.orElse(unknown),
                drawColor.orElse(unknown)));
    }

    private static Optional<String> formatDrawData(
            final VerifiedMemberResolver resolver,
            final SummaryGroup group,
            final Object value,
            final int depth,
            final Support support) {
        final Optional<String> drawDataId = readSummaryMember(resolver, group, "draw-data-id", value, support)
                .flatMap(raw -> support.formatValue(resolver, raw, depth + 1));
        final Optional<String> drawOrder = readSummaryMember(resolver, group, "draw-order", value, support)
                .filter(Number.class::isInstance)
                .map(Number.class::cast)
                .map(order -> Integer.toString(order.intValue()));
        final Optional<String> targetBaseDataId = readSummaryMember(
                        resolver, group, "target-base-data-id", value, support)
                .flatMap(raw -> support.formatValue(resolver, raw, depth + 1));
        if (drawDataId.isEmpty() && drawOrder.isEmpty() && targetBaseDataId.isEmpty()) {
            return Optional.empty();
        }
        final String unknown = HistoryVocabulary.encodeValueToken("UNKNOWN");
        return Optional.of(HistoryVocabulary.encodeValueToken(
                "DRAW_DATA_SUMMARY",
                drawDataId.orElse(unknown),
                drawOrder.orElse(unknown),
                targetBaseDataId.orElse(unknown)));
    }

    private static Optional<String> formatMvAttr(
            final VerifiedMemberResolver resolver,
            final SummaryGroup group,
            final Object value,
            final int depth,
            final Support support) {
        final Optional<String> name = readSummaryText(resolver, group, "name", value, support);
        final Optional<String> id = readSummaryMember(resolver, group, "id", value, support)
                .flatMap(raw -> support.formatValue(resolver, raw, depth + 1));
        final Optional<String> keyFrames =
                readKeyFrameCount(resolver, group, value, support).map(count -> Integer.toString(count));
        if (name.isEmpty() && id.isEmpty() && keyFrames.isEmpty()) {
            return Optional.empty();
        }
        final String unknown = HistoryVocabulary.encodeValueToken("UNKNOWN");
        return Optional.of(HistoryVocabulary.encodeValueToken(
                "MV_ATTR_SUMMARY", name.orElse(unknown), id.orElse(unknown), keyFrames.orElse(unknown)));
    }

    private static Optional<String> formatMvTrack(
            final VerifiedMemberResolver resolver,
            final SummaryGroup group,
            final Object value,
            final int depth,
            final Support support) {
        final Optional<String> name = readSummaryText(resolver, group, "name", value, support);
        final Optional<String> id = readSummaryMember(resolver, group, "id", value, support)
                .flatMap(raw -> support.formatValue(resolver, raw, depth + 1));
        final Optional<String> start = readSummaryMember(resolver, group, "start", value, support)
                .filter(Number.class::isInstance)
                .map(Number.class::cast)
                .map(n -> Integer.toString(n.intValue()));
        final Optional<String> duration = readSummaryMember(resolver, group, "duration", value, support)
                .filter(Number.class::isInstance)
                .map(Number.class::cast)
                .map(n -> Integer.toString(n.intValue()));
        if (name.isEmpty() && id.isEmpty() && start.isEmpty() && duration.isEmpty()) {
            return Optional.empty();
        }
        final String unknown = HistoryVocabulary.encodeValueToken("UNKNOWN");
        return Optional.of(HistoryVocabulary.encodeValueToken(
                "MV_TRACK_SUMMARY",
                name.orElse(unknown),
                id.orElse(unknown),
                start.orElse(unknown),
                duration.orElse(unknown)));
    }

    private static Optional<String> formatBasicMorph(
            final VerifiedMemberResolver resolver,
            final SummaryGroup group,
            final Object value,
            final Support support) {
        return readSummaryMember(resolver, group, "point-count", value, support)
                .filter(Number.class::isInstance)
                .map(Number.class::cast)
                .map(count ->
                        HistoryVocabulary.encodeValueToken("BASIC_MORPH_SUMMARY", Integer.toString(count.intValue())));
    }

    private static Optional<Double> readFiniteNumber(
            final VerifiedMemberResolver resolver,
            final SummaryGroup group,
            final String memberSlug,
            final Object value,
            final Support support) {
        return readSummaryMember(resolver, group, memberSlug, value, support)
                .filter(Number.class::isInstance)
                .map(Number.class::cast)
                .map(Number::doubleValue)
                .filter(Double::isFinite);
    }

    private static Optional<String> formatFiniteRange(
            final Optional<Double> min, final Optional<Double> max, final Support support) {
        if (min.isPresent() && max.isPresent()) {
            final String minText = support.formatNumber(min.orElseThrow());
            final String maxText = support.formatNumber(max.orElseThrow());
            return Optional.of(minText.equals(maxText) ? minText : minText + ".." + maxText);
        }
        if (min.isPresent()) {
            return Optional.of(support.formatNumber(min.orElseThrow()));
        }
        return max.map(support::formatNumber);
    }

    private static Optional<Integer> readKeyFrameCount(
            final VerifiedMemberResolver resolver,
            final SummaryGroup group,
            final Object value,
            final Support support) {
        return readSummaryMember(resolver, group, "key-frames", value, support)
                .filter(int[].class::isInstance)
                .map(int[].class::cast)
                .map(frames -> frames.length);
    }

    private static Optional<String> readSummaryText(
            final VerifiedMemberResolver resolver,
            final SummaryGroup group,
            final String memberSlug,
            final Object value,
            final Support support) {
        return readSummaryMember(resolver, group, memberSlug, value, support).flatMap(support::formatScalar);
    }

    private static Optional<Object> readSummaryMember(
            final VerifiedMemberResolver resolver,
            final SummaryGroup group,
            final String memberSlug,
            final Object value,
            final Support support) {
        final StaticSelector selector = group.members().get(memberSlug);
        return selector == null ? Optional.empty() : readSummaryMember(resolver, selector, value, support);
    }

    private static Optional<Object> readSummaryMember(
            final VerifiedMemberResolver resolver,
            final StaticSelector selector,
            final Object value,
            final Support support) {
        return switch (selector.kind()) {
            case FIELD -> support.readField(resolver, selector.alias(), value);
            case METHOD -> support.invoke(resolver, selector.alias(), value);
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
