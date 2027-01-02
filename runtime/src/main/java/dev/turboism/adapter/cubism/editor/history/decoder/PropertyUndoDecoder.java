package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.core.reflect.HostKotlinInterop;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.awt.Color;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Decodes {@code PropertyUndo} entries for exact admitted model targets and allowlisted properties.
 *
 * <p>Uses only verified reflection selectors and strict type-checked value encoding. Unknown
 * targets, unmapped properties, or arbitrary value objects fail closed without invoking
 * {@link Object#toString()} on untrusted host objects.</p>
 */
final class PropertyUndoDecoder implements NativeHistoryDecoder {

    private static final String POST_STATE_UNAVAILABLE = "history.detail.post-state-unavailable";

    private static final String PARAMETER_CLASS = "cubism.editor-model.parameter-source.class";
    private static final String PARAMETER_ID = "cubism.editor-model.parameter-source.id";
    private static final String PARAMETER_NAME = "cubism.editor-model.parameter-source.name";
    private static final String PARAMETER_GROUP_CLASS = "object-context-menu.parameter-group.class";
    private static final String PARAMETER_GROUP_ID = "object-context-menu.parameter-group-id";
    private static final String PARAMETER_GROUP_NAME = "cubism.editor-model.parameter-group.name";
    private static final String ID_VALUE = "cubism.editor-model.id.value";

    private static final Set<String> MODEL_TARGET_ALIASES = Set.of(
            "cubism.editor-model.art-mesh-source.class",
            "cubism.editor-model.art-path-source.class",
            "cubism.editor-model.warp-source.class",
            "cubism.editor-model.rotation-source.class",
            "cubism.editor-model.part-source.class",
            "cubism.editor-model.glue-source.class",
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.parameter-controllable-source.local-name",
            "cubism.editor-model.part-source.id",
            "cubism.editor-model.part-id.value",
            ID_VALUE);

    private static final Map<String, String> PROPERTY_ALIASES = Map.ofEntries(
            Map.entry("opacity", "opacity"),
            Map.entry("draworder", "drawOrder"),
            Map.entry("multiplycolor", "multiplyColor"),
            Map.entry("screencolor", "screenColor"),
            Map.entry("visible", "visible"),
            Map.entry("visibility", "visible"),
            Map.entry("isvisible", "visible"),
            Map.entry("locked", "locked"),
            Map.entry("lock", "locked"),
            Map.entry("islocked", "locked"),
            Map.entry("name", "name"),
            Map.entry("id", "id"),
            Map.entry("culling", "culling"),
            Map.entry("labelcolor", "labelColor"),
            Map.entry("brushguid", "brushGuid"),
            Map.entry("curvetype", "curveType"),
            Map.entry("drawablea", "drawableA"),
            Map.entry("drawableb", "drawableB"),
            Map.entry("keyforms", "keyforms"),
            Map.entry("keyformbindings", "keyformBindings"),
            Map.entry("angle", "angle"),
            Map.entry("origin", "origin"),
            Map.entry("scale", "scale"),
            Map.entry("reflectx", "reflectX"),
            Map.entry("reflecty", "reflectY"),
            Map.entry("col", "col"),
            Map.entry("row", "row"),
            Map.entry("value", "value"),
            Map.entry("defaultvalue", "defaultValue"),
            Map.entry("minvalue", "minValue"),
            Map.entry("maxvalue", "maxValue"),
            Map.entry("repeat", "repeat"),
            Map.entry("description", "description"),
            Map.entry("combined", "combined"),
            Map.entry("parentgroupguid", "parentGroupGuid"),
            Map.entry("decimalplaces", "decimalPlaces"),
            Map.entry("snapepsilon", "snapEpsilon"),
            Map.entry("childguids", "childGuids"),
            Map.entry("folderisopened", "folderIsOpened"),
            Map.entry("intensity", "intensity"),
            Map.entry("selection", "selection"),
            Map.entry("translation", "translation"),
            Map.entry("autoyureconfig", "autoYureConfig"),
            Map.entry("originalshape", "originalShape"),
            Map.entry("parameterguid", "parameterGuid"),
            Map.entry("keyvalue", "keyValue"),
            Map.entry("baseparametermap", "baseParameterMap"),
            Map.entry("frame", "frame"),
            Map.entry("frames", "frames"),
            Map.entry("atlaslayout", "atlasLayout"),
            Map.entry("slidervalue", "sliderValue"),
            Map.entry("config", "config"),
            Map.entry("genericundo", "genericUndo"),
            Map.entry("invertclippingmask", "invertClippingMask"),
            Map.entry("clippingmasks", "clippingMasks"),
            Map.entry("userdata", "userData"),
            Map.entry("divnum", "divNum"),
            Map.entry("linealgorithm", "lineAlgorithm"),
            Map.entry("linealignment", "lineAlignment"),
            Map.entry("closed", "closed"),
            Map.entry("drawingcurvetype", "drawingCurveType"),
            Map.entry("widthcoefficient", "widthCoefficient"),
            Map.entry("referenceobjectguid", "referenceObjectGuid"),
            Map.entry("useoffscreen", "useOffscreen"),
            Map.entry("colorcomposition", "colorComposition"),
            Map.entry("alphacomposition", "alphaComposition"),
            Map.entry("tag", "tag"),
            Map.entry("lockmarker", "lockMarker"),
            Map.entry("lockonionskinmarker", "lockOnionSkinMarker"),
            Map.entry("defaultparametercurvetype", "defaultParameterCurveType"),
            Map.entry("defaultpartcurvetype", "defaultPartCurveType"),
            Map.entry("fixaspect", "fixAspect"),
            Map.entry("targetversion", "targetVersion"),
            Map.entry("exportmotionfile", "exportMotionFile"),
            Map.entry("selectstartframe", "selectStartFrame"),
            Map.entry("selectendframe", "selectEndFrame"),
            Map.entry("selectstartrow", "selectStartRow"),
            Map.entry("selectendrow", "selectEndRow"),
            Map.entry("absoluterangestart", "absoluteRangeStart"),
            Map.entry("absoluterangeend", "absoluteRangeEnd"),
            Map.entry("selectedtrack", "selectedTrack"),
            Map.entry("dragon", "dragOn"),
            Map.entry("currentframepos", "currentFramePos"),
            Map.entry("previousframepos", "previousFramePos"),
            Map.entry("start", "start"),
            Map.entry("internaloffset", "internalOffset"),
            Map.entry("duration", "duration"),
            Map.entry("editable", "editable"),
            Map.entry("mute", "mute"),
            Map.entry("guide", "guide"),
            Map.entry("targetdeformer", "targetDeformer"),
            Map.entry("lockedinhierarchy", "lockedInHierarchy"),
            Map.entry("enabledrawordergroup", "enableDrawOrderGroup"),
            Map.entry("defaultorder", "defaultOrder"),
            Map.entry("sketch", "sketch"),
            Map.entry("partseditcolor", "partsEditColor"),
            Map.entry("bindvertexuids", "bindVertexUids"),
            Map.entry("weights", "weights"),
            Map.entry("editing", "editing"),
            Map.entry("tabposoncanvas", "tabPosOnCanvas"),
            Map.entry("baseangle", "baseAngle"),
            Map.entry("useboneui", "useBoneUi"),
            Map.entry("handlelengthoncanvas", "handleLengthOnCanvas"),
            Map.entry("circleradiusoncanvas", "circleRadiusOnCanvas"),
            Map.entry("quadtransform", "quadTransform"),
            Map.entry("canvas", "canvas"),
            Map.entry("marker", "marker"),
            Map.entry("onionskinmarker", "onionSkinMarker"),
            Map.entry("movieinfo", "movieInfo"),
            Map.entry("loopmotioneditassist", "loopMotionEditAssist"),
            Map.entry("startframe", "startFrame"),
            Map.entry("textureuvdata", "textureUvData"),
            Map.entry("fixwidthdata", "fixWidthData"),
            Map.entry("spritedata", "spriteData"),
            Map.entry("textureinput", "textureInput"),
            Map.entry("vertexselection", "vertexSelection"),
            Map.entry("formediteffect", "formEditEffect"),
            Map.entry("paramtype", "paramType"));

    private static final Set<String> BLANKABLE_TEXT_PROPERTIES = Set.of("memo");

    static Set<String> allowlistedProperties() {
        return Set.copyOf(PROPERTY_ALIASES.values());
    }

    @Override
    public NativeHistoryDecodeResult decode(
            final Object entry,
            final String label,
            final NativeHistoryDecodeContext context,
            final int depth,
            final NativeHistoryDecoderRegistry registry) {
        final VerifiedMemberResolver resolver = context.resolver();
        final HistoryDecoderRuntime handles = context.handles();
        final Object propertyRef = handles.property().propertyProperty().invoke(entry);
        final String property = HostKotlinInterop.propertyName(resolver.hostClassLoader(), propertyRef)
                .map(PropertyUndoDecoder::normalizeProperty)
                .orElse(null);
        if (property == null) {
            return NativeHistoryDecodeResult.unsupported("history.semantic-operation-unmapped");
        }
        final Object targetObject = handles.property().propertyObject().invoke(entry);
        final Optional<HistoryTarget> target = resolveTarget(resolver, handles, targetObject);
        if (target.isEmpty()) {
            return NativeHistoryDecodeResult.unsupported("history.semantic-operation-unmapped");
        }
        final HistoryTarget trustedTarget = target.orElseThrow();
        final Optional<SemanticHistoryOperationCatalog.Descriptor> descriptor =
                SemanticHistoryOperationCatalog.descriptor(trustedTarget.type(), property);
        if (descriptor.isEmpty()) {
            return NativeHistoryDecodeResult.unsupported("history.semantic-operation-unmapped");
        }
        final SemanticHistoryOperationCatalog.Descriptor trustedDescriptor = descriptor.orElseThrow();
        final HistoryEditContext editContext = editContextFor(trustedDescriptor);
        if (editContext == null) {
            return NativeHistoryDecodeResult.unsupported("history.semantic-operation-unmapped");
        }
        final Object previous = handles.property().propertyPrevious().invoke(entry);
        final Optional<String> encodedBefore = encodeValue(trustedDescriptor.valueKind(), previous);
        if (previous != null
                && encodedBefore.isEmpty()
                && !isBlankableEmptyText(property, trustedDescriptor.valueKind(), previous)) {
            return NativeHistoryDecodeResult.unsupported("history.value-codec-unavailable");
        }
        final Object post;
        if (Boolean.TRUE.equals(handles.property().propertyCanRedo().invoke(entry))) {
            post = handles.property().propertyPost().invoke(entry);
        } else if (context.mayReadLiveTarget(entry)) {
            final HostKotlinInterop.PropertyRead liveRead =
                    HostKotlinInterop.readProperty(resolver.hostClassLoader(), propertyRef, targetObject);
            if (!liveRead.succeeded()) {
                return postStateUnavailable(label, trustedTarget, property, encodedBefore, editContext);
            }
            post = liveRead.value();
        } else {
            return postStateUnavailable(label, trustedTarget, property, encodedBefore, editContext);
        }
        final Optional<String> encodedAfter = encodeValue(trustedDescriptor.valueKind(), post);
        if (post != null
                && encodedAfter.isEmpty()
                && !isBlankableEmptyText(property, trustedDescriptor.valueKind(), post)) {
            return NativeHistoryDecodeResult.unsupported("history.value-codec-unavailable");
        }
        return NativeHistoryDecodeResult.decoded(SemanticHistoryDetailFactory.set(
                label,
                HistoryOrigin.hostUnattributed(),
                trustedTarget,
                property,
                encodedBefore,
                encodedAfter,
                editContext));
    }

    private static NativeHistoryDecodeResult postStateUnavailable(
            final String label,
            final HistoryTarget target,
            final String property,
            final Optional<String> encodedBefore,
            final HistoryEditContext editContext) {
        final HistoryChange change = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(property),
                encodedBefore,
                Optional.empty(),
                editContext);
        return NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                label,
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(change),
                Optional.empty(),
                Optional.of(POST_STATE_UNAVAILABLE)));
    }

    private static String normalizeProperty(final Object rawName) {
        if (!(rawName instanceof String text)) {
            return null;
        }
        final String normalized = text.strip().toLowerCase(Locale.ROOT);
        final String core = PROPERTY_ALIASES.get(normalized);
        if (core != null) {
            return core;
        }
        return NativeHistoryDomainCatalog.instance().propertyAliases().get(normalized);
    }

    private static Optional<HistoryTarget> resolveTarget(
            final VerifiedMemberResolver resolver, final HistoryDecoderRuntime handles, final Object targetObject) {
        if (targetObject == null) {
            return Optional.empty();
        }
        if (hasAllAliases(resolver, MODEL_TARGET_ALIASES)) {
            final Optional<HistoryTarget> modelTarget = ModelTargetProjection.resolve(resolver, targetObject);
            if (modelTarget.isPresent()) {
                return modelTarget;
            }
        }
        final Optional<HistoryTarget> domainTarget = ModelTargetProjection.resolveDomain(resolver, targetObject);
        if (domainTarget.isPresent()) {
            return domainTarget;
        }
        if (hasAllAliases(resolver, Set.of(PARAMETER_CLASS, PARAMETER_ID, ID_VALUE))
                && handles.isExactClass(PARAMETER_CLASS, targetObject)) {
            final Object rawId = handles.core().parameterSourceId().invoke(targetObject);
            final Object idValue =
                    rawId == null ? null : handles.core().idValue().invoke(rawId);
            final String id = ModelTargetProjection.semanticString(idValue);
            final String name = resolver.hasAlias(PARAMETER_NAME)
                    ? ModelTargetProjection.semanticString(
                            handles.core().parameterSourceName().invoke(targetObject))
                    : "";
            if (!id.isEmpty() || !name.isEmpty()) {
                return Optional.of(new HistoryTarget(
                        "PARAMETER",
                        id.isEmpty() ? Optional.empty() : Optional.of(id),
                        name.isEmpty() ? Optional.empty() : Optional.of(name)));
            }
        }
        if (hasAllAliases(resolver, Set.of(PARAMETER_GROUP_CLASS, PARAMETER_GROUP_ID))
                && handles.isExactClass(PARAMETER_GROUP_CLASS, targetObject)) {
            final Object rawId =
                    handles.property().objectContextMenuParameterGroupId().invoke(targetObject);
            final String id = rawId instanceof String
                    ? ModelTargetProjection.semanticString(rawId)
                    : (rawId != null && resolver.hasAlias(ID_VALUE)
                            ? ModelTargetProjection.semanticString(
                                    handles.core().idValue().invoke(rawId))
                            : "");
            final String name = resolver.hasAlias(PARAMETER_GROUP_NAME)
                    ? ModelTargetProjection.semanticString(
                            handles.core().parameterGroupName().invoke(targetObject))
                    : "";
            if (!id.isEmpty() || !name.isEmpty()) {
                return Optional.of(new HistoryTarget(
                        "PARAMETER_GROUP",
                        id.isEmpty() ? Optional.empty() : Optional.of(id),
                        name.isEmpty() ? Optional.empty() : Optional.of(name)));
            }
        }
        return Optional.empty();
    }

    private static boolean hasAllAliases(final VerifiedMemberResolver resolver, final Set<String> aliases) {
        return aliases.stream().allMatch(resolver::hasAlias);
    }

    private static HistoryEditContext editContextFor(final SemanticHistoryOperationCatalog.Descriptor descriptor) {
        if (descriptor.supports(HistoryEditContext.Kind.OBJECT)) {
            return new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());
        }
        if (descriptor.supports(HistoryEditContext.Kind.DEFAULT_FORM)) {
            return new HistoryEditContext(HistoryEditContext.Kind.DEFAULT_FORM, Optional.empty(), List.of());
        }
        return null;
    }

    private static Optional<String> encodeValue(
            final SemanticHistoryOperationCatalog.ValueKind kind, final Object value) {
        if (value == null) {
            return Optional.empty();
        }
        return switch (kind) {
            case TEXT, TARGET_ID -> {
                final String text = ModelTargetProjection.semanticString(value);
                yield text.isEmpty() ? Optional.empty() : Optional.of(text);
            }
            case BOOLEAN ->
                value instanceof Boolean flag ? Optional.of(HistoryVocabulary.encodeBoolean(flag)) : Optional.empty();
            case INTEGER ->
                value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long
                        ? Optional.of(Long.toString(((Number) value).longValue()))
                        : Optional.empty();
            case NUMBER -> {
                if (!(value instanceof Number number)) {
                    yield Optional.empty();
                }
                final double numeric = number.doubleValue();
                if (!Double.isFinite(numeric)) {
                    yield Optional.empty();
                }
                yield Optional.of(Double.toString(numeric));
            }
            case COLOR -> encodeColor(value);
            case BOUNDED_COLLECTION -> Optional.empty();
        };
    }

    private static boolean isBlankableEmptyText(
            final String property, final SemanticHistoryOperationCatalog.ValueKind kind, final Object value) {
        return kind == SemanticHistoryOperationCatalog.ValueKind.TEXT
                && BLANKABLE_TEXT_PROPERTIES.contains(property)
                && value instanceof String text
                && text.strip().isEmpty()
                && text.codePoints().noneMatch(Character::isISOControl);
    }

    private static Optional<String> encodeColor(final Object value) {
        if (value instanceof Color color) {
            return Optional.of(SemanticHistoryValueCodec.rgb(color.getRed(), color.getGreen(), color.getBlue()));
        }
        if (value instanceof String text) {
            return SemanticHistoryValueCodec.color(text);
        }
        return Optional.empty();
    }
}
