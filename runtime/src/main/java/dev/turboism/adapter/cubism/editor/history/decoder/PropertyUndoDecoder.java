package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Decodes verified {@code PropertyUndo} entries whose target, property, and typed values match
 * {@link SemanticHistoryOperationCatalog}.
 *
 * <p>Never invokes {@link Object#toString()} on arbitrary native values and never infers a semantic
 * property from a localized presentation label.</p>
 */
final class PropertyUndoDecoder implements NativeHistoryDecoder {

    private static final String PROPERTY_NAME = "cubism.editor-history.semantic.property.name";
    private static final String PROPERTY_OBJECT = "cubism.editor-history.semantic.property.object";
    private static final String PROPERTY_PREVIOUS = "cubism.editor-history.semantic.property.previous";
    private static final String PROPERTY_POST = "cubism.editor-history.semantic.property.post";

    private static final String DIAGNOSTIC_UNMAPPED = "history.semantic-operation-unmapped";
    private static final String DIAGNOSTIC_POST_UNAVAILABLE = "history.detail.post-state-unavailable";
    private static final String DIAGNOSTIC_VALUE_UNSUPPORTED = "history.detail.value-unsupported";

    private static final Map<String, String> NORMALIZED_PROPERTIES = Map.ofEntries(
            Map.entry("name", "name"),
            Map.entry("localName", "name"),
            Map.entry("visible", "visible"),
            Map.entry("isVisible", "visible"),
            Map.entry("locked", "locked"),
            Map.entry("isLocked", "locked"),
            Map.entry("opacity", "opacity"),
            Map.entry("drawOrder", "drawOrder"),
            Map.entry("culling", "culling"),
            Map.entry("value", "value"),
            Map.entry("col", "col"),
            Map.entry("row", "row"),
            Map.entry("angle", "angle"),
            Map.entry("baseAngle", "angle"),
            Map.entry("scale", "scale"),
            Map.entry("reflectX", "reflectX"),
            Map.entry("reflectY", "reflectY"));

    @Override
    public NativeHistoryDecodeResult decode(
            final Object entry,
            final String label,
            final NativeHistoryDecodeContext context,
            final int depth,
            final NativeHistoryDecoderRegistry registry) {
        final VerifiedMemberResolver resolver = context.resolver();
        final Object rawName = resolver.invoke(PROPERTY_NAME, entry);
        final String property = normalizeProperty(rawName);
        if (property == null) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_UNMAPPED);
        }
        final Object rawObject = resolver.invoke(PROPERTY_OBJECT, entry);
        final Optional<HistoryTarget> target = resolveTarget(resolver, rawObject);
        if (target.isEmpty()) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_UNMAPPED);
        }
        final Optional<SemanticHistoryOperationCatalog.Descriptor> descriptor =
                SemanticHistoryOperationCatalog.descriptor(target.orElseThrow().type(), property);
        if (descriptor.isEmpty()) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_UNMAPPED);
        }
        final Object post = resolver.invoke(PROPERTY_POST, entry);
        if (post == null) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_POST_UNAVAILABLE);
        }
        final Object previous = resolver.invoke(PROPERTY_PREVIOUS, entry);
        final SemanticHistoryOperationCatalog.ValueKind valueKind =
                descriptor.orElseThrow().valueKind();
        final Optional<String> afterValue = encodeValue(post, valueKind);
        if (afterValue.isEmpty()) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_VALUE_UNSUPPORTED);
        }
        final Optional<String> beforeValue;
        if (previous == null) {
            beforeValue = Optional.empty();
        } else {
            beforeValue = encodeValue(previous, valueKind);
            if (beforeValue.isEmpty()) {
                return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_VALUE_UNSUPPORTED);
            }
        }
        final HistoryEditContext.Kind scope = descriptor.orElseThrow().supports(HistoryEditContext.Kind.OBJECT)
                ? HistoryEditContext.Kind.OBJECT
                : HistoryEditContext.Kind.DEFAULT_FORM;
        final HistoryChange change = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(property),
                beforeValue,
                afterValue,
                new HistoryEditContext(scope, Optional.empty(), List.of()));
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                label,
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(target.orElseThrow()),
                List.of(change),
                Optional.empty(),
                Optional.empty());
        return NativeHistoryDecodeResult.decoded(detail);
    }

    private static String normalizeProperty(final Object rawName) {
        if (!(rawName instanceof String name)) {
            return null;
        }
        return NORMALIZED_PROPERTIES.get(name.strip());
    }

    private static Optional<HistoryTarget> resolveTarget(
            final VerifiedMemberResolver resolver, final Object rawObject) {
        if (rawObject == null) {
            return Optional.empty();
        }
        try {
            return ModelTargetProjection.resolve(resolver, rawObject);
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private static Optional<String> encodeValue(
            final Object value, final SemanticHistoryOperationCatalog.ValueKind kind) {
        return switch (kind) {
            case TEXT -> {
                if (!(value instanceof String text)) {
                    yield Optional.empty();
                }
                final String normalized = ModelTargetProjection.semanticString(text);
                yield normalized.isEmpty() ? Optional.empty() : Optional.of(normalized);
            }
            case BOOLEAN -> value instanceof Boolean flag ? Optional.of(Boolean.toString(flag)) : Optional.empty();
            case INTEGER -> {
                if (value instanceof Integer
                        || value instanceof Long
                        || value instanceof Short
                        || value instanceof Byte) {
                    yield Optional.of(Long.toString(((Number) value).longValue()));
                }
                yield Optional.empty();
            }
            case NUMBER -> {
                if (value instanceof Float f && Float.isFinite(f)) {
                    yield Optional.of(Float.toString(f));
                }
                if (value instanceof Double d && Double.isFinite(d)) {
                    yield Optional.of(Double.toString(d));
                }
                if (value instanceof Integer
                        || value instanceof Long
                        || value instanceof Short
                        || value instanceof Byte) {
                    yield Optional.of(Long.toString(((Number) value).longValue()));
                }
                yield Optional.empty();
            }
            case COLOR -> value instanceof String text ? SemanticHistoryValueCodec.color(text) : Optional.empty();
            case TARGET_ID, BOUNDED_COLLECTION -> Optional.empty();
        };
    }
}
