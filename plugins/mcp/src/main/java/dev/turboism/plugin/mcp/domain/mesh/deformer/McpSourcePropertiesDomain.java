package dev.turboism.plugin.mcp.domain.mesh.deformer;

import static dev.turboism.plugin.mcp.support.McpWriteResults.*;

import dev.turboism.plugin.mcp.domain.common.McpAuthoringSnapshotStore;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.common.McpTransactionDomain;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpLabelStyleSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionMatrix;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.*;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.cubism.transaction.*;
import dev.turboism.sdk.ui.appearance.NativeLabelColor;
import dev.turboism.sdk.ui.appearance.PaletteEntry;
import dev.turboism.sdk.ui.appearance.UiColor;
import java.util.*;
import java.util.function.Supplier;

/** Direct batched source-property and appearance reads and writes in one Undo transaction. */
public final class McpSourcePropertiesDomain {
    /** Cross-package constant or field for read. */
    public static final String READ = "turboism.authoring.properties.read";
    /** Cross-package constant or field for write. */
    public static final String WRITE = "turboism.authoring.properties.write";

    /** Constant or field for result. */
    public static final String RESULT = "turboism.authoring.properties.result";

    private static final int MAX_TARGETS = 64;
    private static final int MAX_MASK_IDS = 64;
    private static final int ID_LIMIT = 4096;
    private static final int MAX_NAME_LENGTH = 256;
    private static final int MAX_ID_LENGTH = 256;
    private static final int MIN_DRAW_ORDER = 0;
    private static final int MAX_DRAW_ORDER = 1000;
    private static final float MIN_OPACITY = 0.0F;
    private static final float MAX_OPACITY = 1.0F;
    private static final String KIND_ART_MESH = "art_mesh";
    private static final String KIND_WARP_DEFORMER = "warp_deformer";
    private static final String KIND_ROTATION_DEFORMER = "rotation_deformer";
    private static final String KIND_PART = "part";
    private static final String KIND_ALIAS = "alias";
    private static final String KIND_PARAMETER_GROUP = "parameter_group";
    private static final String KIND_PARAMETER = "parameter";
    private static final String OUTCOME_UI_ONLY = "NOT_REQUIRED";
    private static final Set<String> KINDS = Set.of(
            KIND_ART_MESH,
            KIND_WARP_DEFORMER,
            KIND_ROTATION_DEFORMER,
            KIND_PART,
            KIND_ALIAS,
            KIND_PARAMETER_GROUP,
            KIND_PARAMETER);

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> context;
    private final McpLabelStyleSupport labelStyles;

    /**
     * Creates a new {@code McpSourcePropertiesDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     * @param ignoredSnapshots the ignored snapshots
     * @param context the context
     */
    public McpSourcePropertiesDomain(
            final CubismFacade cubism,
            final McpExecutionBridge execution,
            final McpAuthoringSnapshotStore ignoredSnapshots,
            final Supplier<McpStoredAuthoringDomain.Context> context) {
        this(cubism, execution, ignoredSnapshots, context, new McpLabelStyleSupport());
    }

    /**
     * Creates a new {@code McpSourcePropertiesDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     * @param ignoredSnapshots the ignored snapshots
     * @param context the context
     * @param labelStyles the label styles
     */
    public McpSourcePropertiesDomain(
            final CubismFacade cubism,
            final McpExecutionBridge execution,
            final McpAuthoringSnapshotStore ignoredSnapshots,
            final Supplier<McpStoredAuthoringDomain.Context> context,
            final McpLabelStyleSupport labelStyles) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.execution = Objects.requireNonNull(execution, "execution");
        this.context = Objects.requireNonNull(context, "context");
        this.labelStyles = Objects.requireNonNull(labelStyles, "labelStyles");
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        final List<String> versions =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        final List<String> readVersions = McpVersionMatrix.capability("cubism.editor-model.objects.read");
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        McpSourcePropertiesSchemas.readDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.read",
                                readVersions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "source_properties_read",
                                        McpOperationEffect.READ,
                                        true,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        readVersions,
                                        "Reads ArtMesh and Deformer source properties and appearance metadata"))),
                        execution,
                        this::read),
                McpRegisteredTool.typed(
                        McpSourcePropertiesSchemas.writeDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "source_properties_batch",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Batched source property and appearance edits for ArtMeshes and Deformers in one Undo transaction or joined outer transaction."))),
                        execution,
                        this::write)));
    }

    private Map<String, Object> read(final Map<String, Object> args) {
        try {
            final var current = scope(args);
            final List<TargetRef> targets = resolveReadTargets(args);
            final List<Map<String, Object>> objects = new ArrayList<>(targets.size());
            for (TargetRef ref : targets) {
                objects.add(Map.of(
                        "kind", ref.kind(),
                        "objectId", ref.objectId(),
                        "properties", readProperties(current.model(), ref.kind(), ref.objectId())));
            }
            final LinkedHashMap<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("state", current.binding());

            McpDomainSupport.addReadTargets(out, args, objects);
            return envelope(out);
        } catch (RuntimeException failure) {
            return errorEnvelope(failure);
        }
    }

    private Map<String, Object> write(final Map<String, Object> args) {
        try {
            scope(args);
            if (!(args.get("targets") instanceof List<?> rawTargets)
                    || rawTargets.isEmpty()
                    || rawTargets.size() > MAX_TARGETS) {
                throw new IllegalArgumentException("targets must contain 1.." + MAX_TARGETS + " items");
            }
            final List<WriteItem> items = new ArrayList<>(rawTargets.size());
            boolean hasNativeWrites = false;
            for (Object raw : rawTargets) {
                if (!(raw instanceof Map<?, ?> map)) throw new IllegalArgumentException("target must be an object");
                final String kind = kind(map.get("kind"));
                final String objectId = McpDomainSupport.text(map.get("objectId"), ID_LIMIT);
                if (!(map.get("properties") instanceof Map<?, ?> rawProps) || rawProps.isEmpty()) {
                    throw new IllegalArgumentException("properties must be a non-empty object");
                }
                // Validated MCP source-properties JSON object always has String keys.
                @SuppressWarnings("unchecked")
                final Map<String, Object> props = (Map<String, Object>) rawProps;
                if (KIND_WARP_DEFORMER.equals(kind) && props.containsKey(McpDeformerInspector.MODE)) {
                    McpDeformerInspector.changeGlobalMode(
                            scope(args).model(),
                            objectId,
                            props,
                            rawTargets.size(),
                            args.get(McpDeformerInspector.CONFIRM));
                    return envelope(Map.of(
                            "ok", true, "appliedCount", rawTargets.size(), "transactionOutcome", OUTCOME_UI_ONLY));
                }
                final WriteItem parsed = parseWriteItem(kind, objectId, props);
                if (!parsed.nativeProperties().isEmpty()) {
                    hasNativeWrites = true;
                }
                items.add(parsed);
            }
            final CubismModel preflightModel = scope(args).model();
            validatePartMaskIds(preflightModel, items);
            final List<ResolvedTextColor> textOverrides = resolveTextColorTargets(preflightModel, items, false);
            if (!hasNativeWrites) {
                if (!McpTransactionDomain.isInDryRun()) {
                    for (ResolvedTextColor override : textOverrides) {
                        labelStyles.applyTextColor(
                                override.paletteKey(), override.objectId(), override.entry(), override.color());
                    }
                }
                final LinkedHashMap<String, Object> out = new LinkedHashMap<>();
                out.put("ok", true);
                out.put("appliedCount", items.size());
                out.put("transactionOutcome", OUTCOME_UI_ONLY);
                out.put("state", context.get().binding());
                return envelope(out);
            }
            final int[] applied = new int[1];
            final RuntimeException[] innerFailure = new RuntimeException[1];
            final var tx = McpTransactionDomain.executeOrJoin(
                    cubism.authoringTransactions(), AuthoringTransactionOptions.of("MCP source properties"), () -> {
                        try {
                            final CubismModel model = scope(args).model();
                            for (WriteItem item : items) {
                                if (!item.nativeProperties().isEmpty()) {
                                    applyNativeProperties(model, item);
                                }
                                applied[0]++;
                            }
                            return Boolean.TRUE;
                        } catch (RuntimeException ex) {
                            innerFailure[0] = ex;
                            throw ex;
                        }
                    });
            if (tx.successful() && !McpTransactionDomain.isInDryRun()) {
                final List<ResolvedTextColor> committedOverrides =
                        resolveTextColorTargets(scope(args).model(), items, true);
                for (ResolvedTextColor override : committedOverrides) {
                    labelStyles.applyTextColor(
                            override.paletteKey(), override.objectId(), override.entry(), override.color());
                }
            }
            final LinkedHashMap<String, Object> out = new LinkedHashMap<>();
            out.put("ok", tx.successful());
            out.put("appliedCount", applied[0]);
            out.put("transactionOutcome", tx.outcome().name());
            out.put("state", context.get().binding());
            if (!tx.successful()) {
                out.put("error", tx.outcome().name());
                final String detail = innerFailure[0] != null
                        ? innerFailure[0].getClass().getSimpleName() + ": " + innerFailure[0].getMessage()
                        : tx.outcome().name();
                out.put(
                        "message",
                        "Property write did not commit (" + tx.outcome().name() + "): " + detail);
            }
            return envelope(out);
        } catch (RuntimeException failure) {
            return errorEnvelope(failure);
        }
    }

    private static Map<String, Object> readProperties(final CubismModel model, final String kind, final String id) {
        final LinkedHashMap<String, Object> out = new LinkedHashMap<>();
        switch (kind) {
            case KIND_ART_MESH -> {
                final Drawable d = model.drawables().find(new ArtMeshId(id));
                out.put("name", safeCall(d::name, id));
                out.put("visible", safeCall(d::visible, true));
                out.put("locked", safeCall(d::locked, false));
                out.put("culling", safeCall(d::culling, false));
                out.put("opacity", (double) safeCall(d::getOpacity, 1.0F));
                out.put("drawOrder", safeDrawOrder(d));
                out.put("invertedMask", safeCall(d::invertedMask, false));
                final String blendMode = safeCall(() -> d.blendMode().name(), null);
                if (blendMode != null) {
                    out.put("blendMode", blendMode);
                }
                safeColor(d::multiplyColor).ifPresent(c -> out.put("multiplyColor", c));
                safeColor(d::screenColor).ifPresent(c -> out.put("screenColor", c));
                putLabelStyles(out, () -> d.ui().nativeLabelColor(), () -> d.ui().partPaletteEntry());
            }
            case KIND_WARP_DEFORMER, KIND_ROTATION_DEFORMER -> {
                final Deformer d = model.deformers().find(new DeformerId(id));
                if (KIND_WARP_DEFORMER.equals(kind) ? !(d instanceof WarpDeformer) : !(d instanceof RotationDeformer)) {
                    throw new IllegalArgumentException("Deformer kind mismatch for " + id);
                }
                McpDeformerInspector.read(d, out);
                out.put("name", safeCall(d::name, id));
                out.put("visible", safeCall(d::visible, true));
                out.put("locked", safeCall(d::locked, false));
                out.put("opacity", (double) safeCall(d::getOpacity, 1.0F));
                safeColor(d::multiplyColor).ifPresent(c -> out.put("multiplyColor", c));
                safeColor(d::screenColor).ifPresent(c -> out.put("screenColor", c));
                putLabelStyles(out, () -> d.ui().nativeLabelColor(), () -> d.ui().partPaletteEntry());
            }
            case KIND_PART -> {
                final Part p = model.parts().find(new PartId(id));
                out.put("name", safeCall(p::name, id));
                out.put("visible", safeCall(p::visible, true));
                out.put("locked", safeCall(p::locked, false));
                out.put("opacity", (double) safeCall(p::getOpacity, 1.0F));
                final Optional<String> shortName = safeCall(p::shortName, null);
                if (shortName != null && shortName.isPresent()) {
                    out.put("shortName", shortName.get());
                }
                final Integer defaultOrder = safeCall(p::defaultOrder, null);
                if (defaultOrder != null) {
                    out.put("defaultOrder", defaultOrder);
                }
                final Boolean sketch = safeCall(p::sketch, null);
                if (sketch != null) {
                    out.put("sketch", sketch);
                }
                safeOptionalColor(p::editColor).ifPresent(c -> out.put("editColor", c));
                final Boolean useOffscreen = safeCall(p::useOffscreen, null);
                if (useOffscreen != null) {
                    out.put("useOffscreen", useOffscreen);
                }
                final Boolean invertClippingMask = safeCall(p::invertClippingMask, null);
                if (invertClippingMask != null) {
                    out.put("invertClippingMask", invertClippingMask);
                }
                final Boolean enableDrawOrderGroup = safeCall(p::enableDrawOrderGroup, null);
                if (enableDrawOrderGroup != null) {
                    out.put("enableDrawOrderGroup", enableDrawOrderGroup);
                }
                final AlphaComposition alphaComposition = safeCall(p::alphaComposition, null);
                if (alphaComposition != null && alphaComposition != AlphaComposition.UNKNOWN) {
                    out.put("alphaComposition", alphaComposition.name());
                }
                final String partBlendMode = safeCall(() -> p.blendMode().name(), null);
                if (partBlendMode != null) {
                    out.put("blendMode", partBlendMode);
                }
                safeColor(p::multiplyColor).ifPresent(c -> out.put("multiplyColor", c));
                safeColor(p::screenColor).ifPresent(c -> out.put("screenColor", c));
                final List<String> maskIds = safeCall(
                        () -> p.maskIds().stream().map(ArtMeshId::value).toList(), null);
                if (maskIds != null) {
                    out.put("maskIds", maskIds);
                }
                putLabelStyles(out, () -> p.ui().nativeLabelColor(), () -> p.ui().partPaletteEntry());
            }
            case KIND_ALIAS -> {
                final Alias a = model.aliases().find(new AliasId(id));
                out.put("name", safeCall(a::name, id));
                out.put("visible", safeCall(a::visible, true));
                out.put("locked", safeCall(a::locked, false));
                out.put("opacity", (double) safeCall(a::getOpacity, 1.0F));
                final Integer drawOrder = safeCall(a::drawOrder, null);
                if (drawOrder != null) {
                    out.put("drawOrder", drawOrder);
                }
                final Boolean useOffscreen = safeCall(a::useOffscreen, null);
                if (useOffscreen != null) {
                    out.put("useOffscreen", useOffscreen);
                }
                final Boolean invertClippingMask = safeCall(a::invertClippingMask, null);
                if (invertClippingMask != null) {
                    out.put("invertClippingMask", invertClippingMask);
                }
                final String aliasBlendMode = safeCall(() -> a.blendMode().name(), null);
                if (aliasBlendMode != null) {
                    out.put("blendMode", aliasBlendMode);
                }
                final AlphaComposition alphaComposition = safeCall(a::alphaComposition, null);
                if (alphaComposition != null && alphaComposition != AlphaComposition.UNKNOWN) {
                    out.put("alphaComposition", alphaComposition.name());
                }
                safeColor(a::multiplyColor).ifPresent(c -> out.put("multiplyColor", c));
                safeColor(a::screenColor).ifPresent(c -> out.put("screenColor", c));
                final List<String> maskIds = safeCall(
                        () -> a.maskIds().stream().map(ArtMeshId::value).toList(), null);
                if (maskIds != null) {
                    out.put("maskIds", maskIds);
                }
                final Optional<ModelObjectReference> ref = safeCall(a::referenceObject, Optional.empty());
                if (ref != null && ref.isPresent()) {
                    out.put("referenceObjectId", ref.get().id());
                    out.put("referenceObjectKind", ref.get().kind().name().toLowerCase(Locale.ROOT));
                }
                final Boolean circulated = safeCall(a::circulated, null);
                if (circulated != null) {
                    out.put("circulated", circulated);
                }
            }
            case KIND_PARAMETER_GROUP -> {
                final ParameterGroup g = model.parameterGroups().find(new ParameterGroupId(id));
                out.put("name", safeCall(() -> g.name().orElse(id), id));
                putLabelStyles(out, () -> g.ui().nativeLabelColor(), () -> g.ui().parameterPaletteEntry());
            }
            case KIND_PARAMETER -> {
                final Parameter p = model.parameters().find(new ParameterId(id));
                out.put("name", safeCall(() -> p.name().orElse(id), id));
                final Map<String, Object> textColor =
                        McpLabelStyleSupport.safeReadTextColor(() -> p.ui().parameterPaletteEntry());
                if (textColor != null) {
                    out.put(McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR, textColor);
                }
            }
            default -> throw new IllegalArgumentException("Unsupported kind: " + kind);
        }
        return Collections.unmodifiableMap(out);
    }

    private static void putLabelStyles(
            final Map<String, Object> target,
            final Supplier<Optional<dev.turboism.sdk.ui.appearance.NativeLabelColorState>> nativeColorReader,
            final Supplier<Optional<PaletteEntry>> paletteEntryReader) {
        final Map<String, Object> labelColor = McpLabelStyleSupport.safeReadNativeLabelColor(nativeColorReader);
        if (labelColor != null) {
            target.put(McpLabelStyleSupport.FIELD_LABEL_COLOR, labelColor);
        }
        final Map<String, Object> textColor = McpLabelStyleSupport.safeReadTextColor(paletteEntryReader);
        if (textColor != null) {
            target.put(McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR, textColor);
        }
    }

    /** Reads drawable drawOrder with a stored-keyform fallback when Core evaluated data is unavailable. */
    private static int safeDrawOrder(final Drawable drawable) {
        try {
            return drawable.drawOrder();
        } catch (RuntimeException ignored) {
            try {
                final var forms = drawable.authoringSnapshot().forms();
                return forms.isEmpty() ? 0 : forms.get(0).drawOrder();
            } catch (RuntimeException unavailable) {
                return 0;
            }
        }
    }

    private static WriteItem parseWriteItem(
            final String kind, final String objectId, final Map<String, Object> rawProps) {
        final LinkedHashMap<String, Object> nativeProps = new LinkedHashMap<>();
        boolean hasTextColor = false;
        Optional<UiColor> textColor = Optional.empty();
        for (Map.Entry<String, Object> entry : rawProps.entrySet()) {
            final String key = entry.getKey();
            if (McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR.equals(key)) {
                hasTextColor = true;
                textColor = McpLabelStyleSupport.parseOptionalTextColor(entry.getValue());
            } else if (McpLabelStyleSupport.FIELD_LABEL_COLOR.equals(key)) {
                if (KIND_PARAMETER.equals(kind)) {
                    throw new IllegalArgumentException(
                            "Parameters do not support native labelColor; use labelTextColor");
                }
                nativeProps.put(key, McpLabelStyleSupport.parseNativeLabelColor(entry.getValue()));
            } else {
                nativeProps.put(key, entry.getValue());
            }
        }
        return new WriteItem(kind, objectId, Collections.unmodifiableMap(nativeProps), hasTextColor, textColor);
    }

    private static void applyNativeProperties(final CubismModel model, final WriteItem item) {
        // Apply ID mutations last so other property setters always operate on the pre-rename handle.
        final List<Map.Entry<String, Object>> ordered =
                new ArrayList<>(item.nativeProperties().entrySet());
        ordered.sort((a, b) -> Boolean.compare("id".equals(a.getKey()), "id".equals(b.getKey())));
        switch (item.kind()) {
            case KIND_ART_MESH -> {
                final Drawable d = model.drawables().find(new ArtMeshId(item.objectId()));
                for (Map.Entry<String, Object> entry : ordered) {
                    switch (entry.getKey()) {
                        case "name" -> d.setName(McpDomainSupport.text(entry.getValue(), MAX_NAME_LENGTH));
                        case "id" -> d.setId(McpDomainSupport.text(entry.getValue(), MAX_ID_LENGTH));
                        case "visible" -> d.setVisible(requireBool(entry.getValue(), "visible"));
                        case "locked" -> d.setLocked(requireBool(entry.getValue(), "locked"));
                        case "culling" -> d.setCulling(requireBool(entry.getValue(), "culling"));
                        case "opacity" -> d.setOpacity(requireOpacity(entry.getValue()));
                        case "drawOrder" -> d.setDrawOrder(requireDrawOrder(entry.getValue()));
                        case "invertedMask" -> d.setInvertedMask(requireBool(entry.getValue(), "invertedMask"));
                        case "colorComposition" -> d.setColorComposition(parseColorComposition(entry.getValue()));
                        case "alphaComposition" -> d.setAlphaComposition(parseAlphaComposition(entry.getValue()));
                        case "multiplyColor" -> d.setMultiplyColor(parseColor(entry.getValue()));
                        case "screenColor" -> d.setScreenColor(parseColor(entry.getValue()));
                        case McpLabelStyleSupport.FIELD_LABEL_COLOR ->
                            d.ui().setNativeLabelColor((NativeLabelColor) entry.getValue());
                        default ->
                            throw new IllegalArgumentException("Unsupported ArtMesh property: " + entry.getKey());
                    }
                }
            }
            case KIND_WARP_DEFORMER, KIND_ROTATION_DEFORMER -> {
                final Deformer d = model.deformers().find(new DeformerId(item.objectId()));
                if (KIND_WARP_DEFORMER.equals(item.kind())
                        ? !(d instanceof WarpDeformer)
                        : !(d instanceof RotationDeformer)) {
                    throw new IllegalArgumentException("Deformer kind mismatch for " + item.objectId());
                }
                McpDeformerInspector.apply(model, d, item.objectId(), item.nativeProperties());
                for (Map.Entry<String, Object> entry : ordered) {
                    if (McpDeformerInspector.handles(entry.getKey())) continue;
                    switch (entry.getKey()) {
                        case "name" -> d.setName(McpDomainSupport.text(entry.getValue(), MAX_NAME_LENGTH));
                        case "id" -> d.setId(new DeformerId(McpDomainSupport.text(entry.getValue(), MAX_ID_LENGTH)));
                        case "visible" -> d.setVisible(requireBool(entry.getValue(), "visible"));
                        case "locked" -> d.setLocked(requireBool(entry.getValue(), "locked"));
                        case "opacity" -> d.setOpacity(requireOpacity(entry.getValue()));
                        case "multiplyColor" -> d.setMultiplyColor(parseColor(entry.getValue()));
                        case "screenColor" -> d.setScreenColor(parseColor(entry.getValue()));
                        case McpLabelStyleSupport.FIELD_LABEL_COLOR ->
                            d.ui().setNativeLabelColor((NativeLabelColor) entry.getValue());
                        default ->
                            throw new IllegalArgumentException("Unsupported Deformer property: " + entry.getKey());
                    }
                }
            }
            case KIND_PART -> {
                final Part p = model.parts().find(new PartId(item.objectId()));
                for (Map.Entry<String, Object> entry : ordered) {
                    switch (entry.getKey()) {
                        case "name" -> p.setName(McpDomainSupport.text(entry.getValue(), MAX_NAME_LENGTH));
                        case "id" -> p.setId(new PartId(McpDomainSupport.text(entry.getValue(), MAX_ID_LENGTH)));
                        case "shortName" -> p.setShortName(parseOptionalShortName(entry.getValue()));
                        case "defaultOrder" -> p.setDefaultOrder(McpDomainSupport.integer(entry.getValue()));
                        case "sketch" -> p.setSketch(requireBool(entry.getValue(), "sketch"));
                        case "editColor" -> p.setEditColor(parseOptionalColor(entry.getValue()));
                        case "visible" -> p.setVisible(requireBool(entry.getValue(), "visible"));
                        case "locked" -> p.setLocked(requireBool(entry.getValue(), "locked"));
                        case "opacity" -> p.setOpacity(requireOpacity(entry.getValue()));
                        case "useOffscreen" -> p.setUseOffscreen(requireBool(entry.getValue(), "useOffscreen"));
                        case "invertClippingMask" ->
                            p.setInvertClippingMask(requireBool(entry.getValue(), "invertClippingMask"));
                        case "enableDrawOrderGroup" ->
                            p.setEnableDrawOrderGroup(requireBool(entry.getValue(), "enableDrawOrderGroup"));
                        case "colorComposition" -> p.setColorComposition(parseColorComposition(entry.getValue()));
                        case "alphaComposition" -> p.setAlphaComposition(parseAlphaComposition(entry.getValue()));
                        case "multiplyColor" -> p.setMultiplyColor(parseColor(entry.getValue()));
                        case "screenColor" -> p.setScreenColor(parseColor(entry.getValue()));
                        case "maskIds" ->
                            p.setMaskIds(parseMaskIds(entry.getValue()).stream()
                                    .map(ArtMeshId::new)
                                    .toList());
                        case McpLabelStyleSupport.FIELD_LABEL_COLOR ->
                            p.ui().setNativeLabelColor((NativeLabelColor) entry.getValue());
                        default -> throw new IllegalArgumentException("Unsupported Part property: " + entry.getKey());
                    }
                }
            }
            case KIND_ALIAS -> {
                final Alias a = model.aliases().find(new AliasId(item.objectId()));
                String pendingRefId = null;
                String pendingRefKind = null;
                for (Map.Entry<String, Object> entry : ordered) {
                    switch (entry.getKey()) {
                        case "name" -> a.setName(McpDomainSupport.text(entry.getValue(), MAX_NAME_LENGTH));
                        case "id" -> a.setId(new AliasId(McpDomainSupport.text(entry.getValue(), MAX_ID_LENGTH)));
                        case "visible" -> a.setVisible(requireBool(entry.getValue(), "visible"));
                        case "locked" -> a.setLocked(requireBool(entry.getValue(), "locked"));
                        case "opacity" -> a.setOpacity(requireOpacity(entry.getValue()));
                        case "drawOrder" -> a.setDrawOrder(requireDrawOrder(entry.getValue()));
                        case "useOffscreen" -> a.setUseOffscreen(requireBool(entry.getValue(), "useOffscreen"));
                        case "invertClippingMask" ->
                            a.setInvertClippingMask(requireBool(entry.getValue(), "invertClippingMask"));
                        case "colorComposition" -> a.setColorComposition(parseColorComposition(entry.getValue()));
                        case "alphaComposition" -> a.setAlphaComposition(parseAlphaComposition(entry.getValue()));
                        case "multiplyColor" -> a.setMultiplyColor(parseColor(entry.getValue()));
                        case "screenColor" -> a.setScreenColor(parseColor(entry.getValue()));
                        case "maskIds" ->
                            a.setMaskIds(parseMaskIds(entry.getValue()).stream()
                                    .map(ArtMeshId::new)
                                    .toList());
                        case "referenceObjectId" ->
                            pendingRefId = McpDomainSupport.text(entry.getValue(), MAX_ID_LENGTH);
                        case "referenceObjectKind" -> pendingRefKind = McpDomainSupport.text(entry.getValue(), 64);
                        default -> throw new IllegalArgumentException("Unsupported Alias property: " + entry.getKey());
                    }
                }
                if (pendingRefId != null || pendingRefKind != null) {
                    if (pendingRefId == null || pendingRefKind == null) {
                        throw new IllegalArgumentException(
                                "Alias referenceObjectId and referenceObjectKind must be provided together");
                    }
                    final dev.turboism.sdk.cubism.model.ModelObjectKind refKind =
                            dev.turboism.sdk.cubism.model.ModelObjectKind.valueOf(
                                    pendingRefKind.trim().toUpperCase(Locale.ROOT));
                    a.setReferenceObject(new ModelObjectReference(refKind, pendingRefId));
                }
            }
            case KIND_PARAMETER_GROUP -> {
                final ParameterGroup g = model.parameterGroups().find(new ParameterGroupId(item.objectId()));
                for (Map.Entry<String, Object> entry : item.nativeProperties().entrySet()) {
                    if (McpLabelStyleSupport.FIELD_LABEL_COLOR.equals(entry.getKey())) {
                        g.ui().setNativeLabelColor((NativeLabelColor) entry.getValue());
                    } else {
                        throw new IllegalArgumentException("Unsupported ParameterGroup property: " + entry.getKey());
                    }
                }
            }
            case KIND_PARAMETER -> {
                for (String key : item.nativeProperties().keySet()) {
                    throw new IllegalArgumentException("Unsupported Parameter property: " + key);
                }
            }
            default -> throw new IllegalArgumentException("Unsupported kind: " + item.kind());
        }
    }

    /** Validates all palette text-color targets before mutating any object or transaction. */
    private static List<ResolvedTextColor> resolveTextColorTargets(
            final CubismModel model, final List<WriteItem> items, final boolean afterCommit) {
        final List<ResolvedTextColor> resolved = new ArrayList<>();
        for (WriteItem item : items) {
            if (!item.hasTextColor()) {
                continue;
            }
            final ResolvedTextColor target = resolveTextColorTarget(model, item, afterCommit);
            if (target.color().isPresent() && target.entry().isEmpty()) {
                throw new UnsupportedOperationException(
                        "Palette label text color is unavailable for " + target.paletteKey() + ":" + target.objectId());
            }
            resolved.add(target);
        }
        return resolved;
    }

    private static ResolvedTextColor resolveTextColorTarget(
            final CubismModel model, final WriteItem item, final boolean afterCommit) {
        final String id = afterCommit && item.nativeProperties().get("id") instanceof String updatedId
                ? updatedId
                : item.objectId();
        return switch (item.kind()) {
            case KIND_ART_MESH -> {
                final Drawable d = model.drawables().find(new ArtMeshId(id));
                yield new ResolvedTextColor(
                        McpLabelStyleSupport.PALETTE_ART_MESH, id, d.ui().partPaletteEntry(), item.textColor());
            }
            case KIND_WARP_DEFORMER, KIND_ROTATION_DEFORMER -> {
                final Deformer d = model.deformers().find(new DeformerId(id));
                if (KIND_WARP_DEFORMER.equals(item.kind())
                        ? !(d instanceof WarpDeformer)
                        : !(d instanceof RotationDeformer)) {
                    throw new IllegalArgumentException("Deformer kind mismatch for " + id);
                }
                yield new ResolvedTextColor(
                        McpLabelStyleSupport.PALETTE_DEFORMER, id, d.ui().partPaletteEntry(), item.textColor());
            }
            case KIND_PART -> {
                final Part p = model.parts().find(new PartId(id));
                yield new ResolvedTextColor(
                        McpLabelStyleSupport.PALETTE_PART, id, p.ui().partPaletteEntry(), item.textColor());
            }
            case KIND_ALIAS -> throw new IllegalArgumentException("Alias does not support palette label text color");
            case KIND_PARAMETER_GROUP -> {
                final ParameterGroup g = model.parameterGroups().find(new ParameterGroupId(id));
                yield new ResolvedTextColor(
                        McpLabelStyleSupport.PALETTE_PARAMETER_GROUP,
                        id,
                        g.ui().parameterPaletteEntry(),
                        item.textColor());
            }
            case KIND_PARAMETER -> {
                final Parameter p = model.parameters().find(new ParameterId(id));
                yield new ResolvedTextColor(
                        McpLabelStyleSupport.PALETTE_PARAMETER, id, p.ui().parameterPaletteEntry(), item.textColor());
            }
            default -> throw new IllegalArgumentException("Unsupported kind: " + item.kind());
        };
    }

    private static List<TargetRef> resolveReadTargets(final Map<String, Object> args) {
        if (args.get("targets") instanceof List<?> rawList) {
            if (rawList.isEmpty() || rawList.size() > MAX_TARGETS) {
                throw new IllegalArgumentException("targets must contain 1.." + MAX_TARGETS + " items");
            }
            final List<TargetRef> result = new ArrayList<>(rawList.size());
            for (Object item : rawList) {
                if (!(item instanceof Map<?, ?> m)) throw new IllegalArgumentException("target must be an object");
                result.add(new TargetRef(kind(m.get("kind")), McpDomainSupport.text(m.get("objectId"), ID_LIMIT)));
            }
            return result;
        }
        if (args.containsKey("kind") && args.containsKey("objectId")) {
            return List.of(
                    new TargetRef(kind(args.get("kind")), McpDomainSupport.text(args.get("objectId"), ID_LIMIT)));
        }
        throw new IllegalArgumentException("Specify either (kind + objectId) or targets");
    }

    private McpStoredAuthoringDomain.Context scope(final Map<String, Object> args) {
        final var current = context.get();
        if (args.containsKey("documentId")
                && !McpDomainSupport.text(args.get("documentId"), ID_LIMIT)
                        .equals(current.binding().get("documentId"))) {
            throw new McpDomainSupport.Stale();
        }
        if (args.containsKey("modelId")
                && !McpDomainSupport.text(args.get("modelId"), ID_LIMIT)
                        .equals(current.binding().get("modelId"))) {
            throw new McpDomainSupport.Stale();
        }
        return current;
    }

    private static <T> T safeCall(final Supplier<T> getter, final T fallback) {
        try {
            return getter.get();
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    private static Optional<Map<String, Object>> safeColor(final Supplier<Color> getter) {
        try {
            final Color c = getter.get();
            if (c == null) return Optional.empty();
            return Optional.of(colorMap(c));
        } catch (RuntimeException ignored) {
            return Optional.empty();
        }
    }

    private static Optional<Map<String, Object>> safeOptionalColor(final Supplier<Optional<Color>> getter) {
        try {
            final Optional<Color> c = getter.get();
            if (c == null || c.isEmpty()) return Optional.empty();
            return Optional.of(colorMap(c.get()));
        } catch (RuntimeException ignored) {
            return Optional.empty();
        }
    }

    private static Map<String, Object> colorMap(final Color c) {
        return Map.of(
                "red", (double) c.red(),
                "green", (double) c.green(),
                "blue", (double) c.blue(),
                "alpha", (double) c.alpha());
    }

    /** Preflight-validates all Part maskIds references against model drawables before starting a transaction. */
    private static void validatePartMaskIds(final CubismModel model, final List<WriteItem> items) {
        Set<String> drawableIds = null;
        for (WriteItem item : items) {
            if (!KIND_PART.equals(item.kind()) || !item.nativeProperties().containsKey("maskIds")) {
                continue;
            }
            final List<String> maskIds = parseMaskIds(item.nativeProperties().get("maskIds"));
            if (maskIds.isEmpty()) {
                continue;
            }
            if (drawableIds == null) {
                drawableIds = new HashSet<>();
                for (Drawable d : model.drawables().all()) {
                    drawableIds.add(d.id().value());
                }
            }
            for (String maskId : maskIds) {
                if (!drawableIds.contains(maskId)) {
                    throw new NoSuchElementException("Unknown mask ArtMesh: " + maskId);
                }
            }
        }
    }

    private static List<String> parseMaskIds(final Object raw) {
        if (!(raw instanceof List<?> list) || list.size() > MAX_MASK_IDS) {
            throw new IllegalArgumentException("maskIds must be an array of at most " + MAX_MASK_IDS + " IDs");
        }
        final List<String> ids = new ArrayList<>(list.size());
        final Set<String> seen = new HashSet<>(list.size());
        for (Object item : list) {
            final String id = McpDomainSupport.text(item, ID_LIMIT);
            if (!seen.add(id)) {
                throw new IllegalArgumentException("Duplicate mask ArtMesh ID: " + id);
            }
            ids.add(id);
        }
        return List.copyOf(ids);
    }

    private static ColorComposition parseColorComposition(final Object raw) {
        final ColorComposition composition = ColorComposition.valueOf(McpDomainSupport.text(raw, 64));
        if (composition == ColorComposition.UNKNOWN) {
            throw new IllegalArgumentException("colorComposition cannot be UNKNOWN");
        }
        return composition;
    }

    private static AlphaComposition parseAlphaComposition(final Object raw) {
        final String text = McpDomainSupport.text(raw, 64);
        final AlphaComposition composition = AlphaComposition.valueOf(text);
        if (composition == AlphaComposition.UNKNOWN) {
            throw new IllegalArgumentException("alphaComposition cannot be UNKNOWN");
        }
        return composition;
    }

    private static Optional<String> parseOptionalShortName(final Object raw) {
        if (raw == null) {
            return Optional.empty();
        }
        if (!(raw instanceof String s)
                || s.length() > MAX_NAME_LENGTH
                || s.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("shortName must be a printable string or null");
        }
        return s.isBlank() ? Optional.empty() : Optional.of(s);
    }

    private static Optional<Color> parseOptionalColor(final Object raw) {
        return raw == null ? Optional.empty() : Optional.of(parseColor(raw));
    }

    private static boolean requireBool(final Object value, final String field) {
        if (!(value instanceof Boolean b)) throw new IllegalArgumentException(field + " must be a boolean");
        return b;
    }

    private static float requireOpacity(final Object value) {
        if (!(value instanceof Number n)) throw new IllegalArgumentException("opacity must be a number");
        final float v = n.floatValue();
        if (!Float.isFinite(v) || v < MIN_OPACITY || v > MAX_OPACITY) {
            throw new IllegalArgumentException("opacity must be within [0, 1]");
        }
        return v;
    }

    private static int requireDrawOrder(final Object value) {
        if (!(value instanceof Number n)) throw new IllegalArgumentException("drawOrder must be an integer");
        final int v = n.intValue();
        if (v < MIN_DRAW_ORDER || v > MAX_DRAW_ORDER) {
            throw new IllegalArgumentException("drawOrder must be within [0, 1000]");
        }
        return v;
    }

    private static Color parseColor(final Object value) {
        if (!(value instanceof Map<?, ?> m)) throw new IllegalArgumentException("Color must be an object");
        return new Color(
                finiteFloat(m.get("red"), "red"),
                finiteFloat(m.get("green"), "green"),
                finiteFloat(m.get("blue"), "blue"),
                finiteFloat(m.get("alpha"), "alpha"));
    }

    private static float finiteFloat(final Object raw, final String field) {
        if (!(raw instanceof Number n) || !Float.isFinite(n.floatValue())) {
            throw new IllegalArgumentException(field + " must be a finite number");
        }
        return n.floatValue();
    }

    private static String kind(final Object raw) {
        final String k = McpDomainSupport.text(raw, 32);
        if (!KINDS.contains(k)) throw new IllegalArgumentException("Unsupported kind: " + k);
        return k;
    }

    /**
     * Handles drop session.
     *
     * @param session the session
     */
    public void dropSession(final String session) {
        // Stateless batch domain holds no per-session buffers.
    }

    private static Map<String, Object> errorEnvelope(final RuntimeException e) {
        final String code = McpDomainSupport.errorCode(e, "WRITE_FAILED");
        final String message = e.getMessage() == null ? code : e.getMessage();
        return envelope(Map.of("ok", false, "error", code, "message", message));
    }

    private record TargetRef(String kind, String objectId) {}

    private record WriteItem(
            String kind,
            String objectId,
            Map<String, Object> nativeProperties,
            boolean hasTextColor,
            Optional<UiColor> textColor) {}

    private record ResolvedTextColor(
            String paletteKey, String objectId, Optional<PaletteEntry> entry, Optional<UiColor> color) {}
}
