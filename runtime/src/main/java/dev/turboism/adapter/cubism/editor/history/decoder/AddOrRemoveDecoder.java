package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryDecoderRegistry.WriterFootprint;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Direction and target decoder for verified {@code Undo_AddOrRemove} subclasses and polymorphic fallback. */
final class AddOrRemoveDecoder implements NativeHistoryDecoder {

    static final String POLYMORPHIC_FALLBACK_DIAGNOSTIC = "history.detail.add-remove-polymorphic-fallback";

    /** Host {@code Undo_AddOrRemove.insertIndex} sentinel meaning unspecified / default-append position. */
    private static final int UNSPECIFIED_INSERT_INDEX = -1;

    private static final String GUID_VALUE_ALIAS = "cubism.editor-model.guid.value";

    private static final List<TargetDescriptor> DESCRIPTORS = List.of(
            TargetDescriptor.withIdAndRefinedName(
                    "cubism.editor-history.semantic.add-remove.parameter.class",
                    "cubism.editor-history.semantic.add-remove.parameter.item",
                    "cubism.editor-model.parameter-source.id",
                    "cubism.editor-model.id.value",
                    "PARAMETER",
                    EditorHistorySemanticSelectorContract.ADD_REMOVE_PARAMETER_REQUIRED_ALIASES),
            TargetDescriptor.withIdAndRefinedName(
                    "cubism.editor-history.semantic.add-remove.part.class",
                    "cubism.editor-history.semantic.add-remove.part.item",
                    "cubism.editor-model.part-source.id",
                    "cubism.editor-model.part-id.value",
                    "PART",
                    EditorHistorySemanticSelectorContract.ADD_REMOVE_PART_REQUIRED_ALIASES),
            TargetDescriptor.withIdAndRefinedName(
                    "cubism.editor-history.semantic.add-remove.drawable.class",
                    "cubism.editor-history.semantic.add-remove.drawable.item",
                    "cubism.editor-model.parameter-controllable-source.id",
                    "cubism.editor-model.id.value",
                    "DRAWABLE",
                    EditorHistorySemanticSelectorContract.ADD_REMOVE_DRAWABLE_REQUIRED_ALIASES),
            TargetDescriptor.withIdAndRefinedName(
                    "cubism.editor-history.semantic.add-remove.deformer.class",
                    "cubism.editor-history.semantic.add-remove.deformer.item",
                    "cubism.editor-model.parameter-controllable-source.id",
                    "cubism.editor-model.id.value",
                    "DEFORMER",
                    EditorHistorySemanticSelectorContract.ADD_REMOVE_DEFORMER_REQUIRED_ALIASES),
            TargetDescriptor.withIdAndRefinedName(
                    "cubism.editor-history.semantic.add-remove.parameter-group.class",
                    "cubism.editor-history.semantic.add-remove.parameter-group.item",
                    "cubism.editor-model.parameter-group.id",
                    "cubism.editor-model.id.value",
                    "PARAMETER_GROUP",
                    EditorHistorySemanticSelectorContract.ADD_REMOVE_PARAMETER_GROUP_REQUIRED_ALIASES),
            TargetDescriptor.withIdAndRefinedName(
                    "cubism.editor-history.semantic.add-remove.affecter.class",
                    "cubism.editor-history.semantic.add-remove.affecter.item",
                    "cubism.editor-model.parameter-controllable-source.id",
                    "cubism.editor-model.id.value",
                    "GLUE",
                    EditorHistorySemanticSelectorContract.ADD_REMOVE_AFFECTER_REQUIRED_ALIASES),
            TargetDescriptor.withNameOnly(
                    "cubism.editor-history.semantic.add-remove.texture-atlas.class",
                    "cubism.editor-history.semantic.add-remove.texture-atlas.item",
                    "cubism.editor-model.texture-atlas.name",
                    "TEXTURE_ATLAS",
                    EditorHistorySemanticSelectorContract.ADD_REMOVE_TEXTURE_ATLAS_REQUIRED_ALIASES),
            TargetDescriptor.withNameOnly(
                    "cubism.editor-history.semantic.add-remove.model-image.class",
                    "cubism.editor-history.semantic.add-remove.model-image.item",
                    "cubism.editor-model.model-image.name",
                    "MODEL_IMAGE",
                    EditorHistorySemanticSelectorContract.ADD_REMOVE_MODEL_IMAGE_REQUIRED_ALIASES),
            TargetDescriptor.withNameOnly(
                    "cubism.editor-history.semantic.add-remove.model-image-group.class",
                    "cubism.editor-history.semantic.add-remove.model-image-group.item",
                    "cubism.editor-model.model-image-group.group-name",
                    "MODEL_IMAGE_GROUP",
                    EditorHistorySemanticSelectorContract.ADD_REMOVE_MODEL_IMAGE_GROUP_REQUIRED_ALIASES),
            TargetDescriptor.withIdAndName(
                    "cubism.editor-history.semantic.add-remove.raw-image.class",
                    "cubism.editor-history.semantic.add-remove.raw-image.item",
                    "cubism.editor-model.layered-image.guid",
                    GUID_VALUE_ALIAS,
                    "cubism.editor-model.layered-image.name",
                    "RAW_IMAGE",
                    EditorHistorySemanticSelectorContract.ADD_REMOVE_RAW_IMAGE_REQUIRED_ALIASES),
            TargetDescriptor.withUnwrappedIdAndName(
                    "cubism.editor-history.semantic.add-remove.raw-image-wrapper.class",
                    "cubism.editor-history.semantic.add-remove.raw-image-wrapper.item",
                    "cubism.editor-model.layered-image-wrapper.image",
                    "cubism.editor-model.layered-image.guid",
                    GUID_VALUE_ALIAS,
                    "cubism.editor-model.layered-image.name",
                    "RAW_IMAGE_WRAPPER",
                    EditorHistorySemanticSelectorContract.ADD_REMOVE_RAW_IMAGE_WRAPPER_REQUIRED_ALIASES),
            TargetDescriptor.withNameOnly(
                    "cubism.editor-history.semantic.add-remove.model-image-input.class",
                    "cubism.editor-history.semantic.add-remove.model-image-input.item",
                    "cubism.editor-model.model-image.name",
                    "MODEL_IMAGE_INPUT",
                    EditorHistorySemanticSelectorContract.ADD_REMOVE_MODEL_IMAGE_INPUT_REQUIRED_ALIASES),
            TargetDescriptor.withDirectIdValue(
                    "cubism.editor-history.semantic.add-remove.layer-input.class",
                    "cubism.editor-history.semantic.add-remove.layer-input.guid",
                    GUID_VALUE_ALIAS,
                    "LAYER_INPUT",
                    EditorHistorySemanticSelectorContract.ADD_REMOVE_LAYER_INPUT_REQUIRED_ALIASES),
            TargetDescriptor.withIdAndName(
                    "cubism.editor-history.semantic.add-remove.child-layer.class",
                    "cubism.editor-history.semantic.add-remove.child-layer.item",
                    "cubism.editor-model.layer-entry.guid",
                    GUID_VALUE_ALIAS,
                    "cubism.editor-model.layer-entry.name",
                    "CHILD_LAYER",
                    EditorHistorySemanticSelectorContract.ADD_REMOVE_CHILD_LAYER_REQUIRED_ALIASES),
            TargetDescriptor.withIdAndName(
                    "cubism.editor-history.semantic.add-remove.extension.class",
                    "cubism.editor-history.semantic.add-remove.extension.item",
                    "cubism.editor-history.semantic.extension.guid",
                    GUID_VALUE_ALIAS,
                    null,
                    "EXTENSION",
                    EditorHistorySemanticSelectorContract.ADD_REMOVE_MODEL_EXTENSION_REQUIRED_ALIASES),
            TargetDescriptor.withIdAndName(
                    "cubism.editor-history.semantic.add-remove.track.class",
                    "cubism.editor-history.semantic.add-remove.track.item",
                    "cubism.editor-model.track-source.guid",
                    GUID_VALUE_ALIAS,
                    "cubism.editor-model.track-source.name",
                    "ANIMATION_TRACK",
                    EditorHistorySemanticSelectorContract.ADD_REMOVE_TRACK_REQUIRED_ALIASES),
            TargetDescriptor.withIdAndName(
                    "cubism.editor-history.semantic.add-remove.step-frame.class",
                    "cubism.editor-history.semantic.add-remove.step-frame.item",
                    "cubism.editor-model.attr.guid",
                    GUID_VALUE_ALIAS,
                    "cubism.editor-model.attr.name",
                    "STEP_FRAME",
                    EditorHistorySemanticSelectorContract.ADD_REMOVE_STEP_FRAME_REQUIRED_ALIASES),
            TargetDescriptor.withFieldId(
                    "cubism.editor-history.semantic.add-remove.param-ctrl-group.class",
                    "cubism.editor-history.semantic.add-remove.param-ctrl-group.item",
                    "cubism.editor-model.mv-param-ctrl-group.head-guid",
                    GUID_VALUE_ALIAS,
                    "PARAM_CTRL_GROUP",
                    EditorHistorySemanticSelectorContract.ADD_REMOVE_PARAM_CTRL_GROUP_REQUIRED_ALIASES),
            TargetDescriptor.withFieldItemIdAndName(
                    "cubism.editor-history.semantic.add-remove.marker-attr.class",
                    "cubism.editor-history.semantic.add-remove.marker-attr.item",
                    "cubism.editor-model.attr.guid",
                    GUID_VALUE_ALIAS,
                    "cubism.editor-model.attr.name",
                    "MARKER_ATTR",
                    EditorHistorySemanticSelectorContract.ADD_REMOVE_MARKER_ATTR_REQUIRED_ALIASES),
            // Bytecode audit (5.1.00–5.3.05): autoDeformerCreate/b is an obfuscated preview-dialog tree node
            // without a stable GUID or name accessor; keep as typed-only with history.detail.native-target-unavailable.
            TargetDescriptor.typedOnly(
                    "cubism.editor-history.semantic.add-remove.auto-deformer-ignore.class",
                    null,
                    "AUTO_DEFORMER_IGNORE_NODE",
                    EditorHistorySemanticSelectorContract.ADD_REMOVE_AUTO_DEFORMER_IGNORE_REQUIRED_ALIASES),
            TargetDescriptor.typedOnly(
                    "cubism.editor-history.semantic.add-remove.auto-deformer-node.class",
                    null,
                    "AUTO_DEFORMER_NODE",
                    EditorHistorySemanticSelectorContract.ADD_REMOVE_AUTO_DEFORMER_NODE_REQUIRED_ALIASES));

    static Set<String> declaredTargetTypes() {
        final Set<String> types = new HashSet<>();
        for (final TargetDescriptor descriptor : DESCRIPTORS) {
            types.add(descriptor.targetType());
        }
        types.add(ModelTargetProjection.TYPE_ART_MESH);
        types.add(ModelTargetProjection.TYPE_ART_PATH);
        types.add(ModelTargetProjection.TYPE_WARP_DEFORMER);
        types.add(ModelTargetProjection.TYPE_ROTATION_DEFORMER);
        types.add("DEFORM_PATH");
        types.add("AUTO_YURE");
        types.add("ROTATE_3D");
        return Set.copyOf(types);
    }

    static Set<String> declaredDiagnosticCodes() {
        return Set.of(
                POLYMORPHIC_FALLBACK_DIAGNOSTIC,
                "history.detail.add-remove-shape-invalid",
                "history.detail.native-target-unavailable");
    }

    void registerExactRoutes(final NativeHistoryDecoderRegistry.ExactRouteRegistrar registrar) {
        for (final TargetDescriptor descriptor : DESCRIPTORS) {
            final WriterFootprint footprint = descriptor.typedFallback()
                    ? WriterFootprint.knownLeaf()
                    : WriterFootprint.writer((resolver, handles, entry, collector) ->
                            collectWriterTargets(handles, entry, descriptor, collector));
            registrar.register(
                    descriptor.classAlias(),
                    descriptor.allRequiredAliases(),
                    (entry, label, context, depth, registry) -> decodeDescriptor(entry, label, context, descriptor),
                    footprint);
        }
    }

    private static void collectWriterTargets(
            final HistoryDecoderRuntime handles,
            final Object entry,
            final TargetDescriptor descriptor,
            final WriterFootprint.TargetCollector collector) {
        final Object owner = handles.structure().addRemoveOwner().invoke(entry);
        final Object rawItem = descriptor.itemIsField()
                ? handles.catalogField(descriptor.itemAlias()).read(entry)
                : handles.catalogMethod(descriptor.itemAlias()).invoke(entry);
        if (owner == null || rawItem == null) {
            collector.abortScan();
            return;
        }
        collector.recordTarget(owner, WriterFootprint.TargetScope.DEFAULT);
        if ("EXTENSION".equals(descriptor.targetType())) {
            collector.recordTarget(owner, WriterFootprint.TargetScope.ORIGINAL_SHAPE);
        } else if ("TEXTURE_ATLAS".equals(descriptor.targetType())) {
            collector.recordTarget(owner, WriterFootprint.TargetScope.TEXTURE_ATLAS);
        }
        collector.recordTarget(rawItem, WriterFootprint.TargetScope.DEFAULT);
        if (descriptor.unwrapAlias() != null) {
            final Object unwrapped =
                    handles.catalogMethod(descriptor.unwrapAlias()).invoke(rawItem);
            if (unwrapped == null) {
                collector.abortScan();
                return;
            }
            if (unwrapped != rawItem) {
                collector.recordTarget(unwrapped, WriterFootprint.TargetScope.DEFAULT);
            }
        }
    }

    boolean supports(final VerifiedMemberResolver resolver, final Object entry) {
        if (!NativeHistoryDecoderRegistry.authorized(
                resolver, EditorHistorySemanticSelectorContract.ADD_REMOVE_REQUIRED_ALIASES)) {
            return false;
        }
        return targetDescriptor(resolver, entry).isPresent();
    }

    boolean supportsPolymorphic(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.ADD_REMOVE_REQUIRED_ALIASES)
                && HistoryDecoderRuntime.withHandles(
                        resolver,
                        handles -> handles.structure().addRemoveClass().isInstance(entry));
    }

    @Override
    public NativeHistoryDecodeResult decode(
            final Object entry,
            final String label,
            final NativeHistoryDecodeContext context,
            final int depth,
            final NativeHistoryDecoderRegistry registry) {
        final TargetDescriptor descriptor =
                targetDescriptor(context.resolver(), entry).orElseThrow();
        return decodeDescriptor(entry, label, context, descriptor);
    }

    private NativeHistoryDecodeResult decodeDescriptor(
            final Object entry,
            final String label,
            final NativeHistoryDecodeContext context,
            final TargetDescriptor descriptor) {
        final VerifiedMemberResolver resolver = context.resolver();
        final HistoryDecoderRuntime handles = context.handles();
        final Optional<HistoryChange.Operation> operation = decodeOperation(handles, entry);
        if (operation.isEmpty()) {
            return NativeHistoryDecodeResult.failed("history.detail.add-remove-shape-invalid");
        }
        final Optional<HistoryTarget> target = target(resolver, handles, entry, descriptor);
        final boolean hasIdentity = target.isPresent()
                && (target.orElseThrow().id().isPresent()
                        || target.orElseThrow().displayName().isPresent());
        final HistoryChange change = new HistoryChange(
                operation.orElseThrow(),
                target.isPresent() ? Optional.of(0) : Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()));
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                context.boundedLabel(label),
                hasIdentity ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                target.map(List::of).orElse(List.of()),
                List.of(change),
                Optional.empty(),
                hasIdentity ? Optional.empty() : Optional.of("history.detail.native-target-unavailable"));
        return NativeHistoryDecodeResult.decoded(detail);
    }

    /** Decodes any unrecognized {@code Undo_AddOrRemove} subclass via verified base selectors at PARTIAL detail. */
    NativeHistoryDecodeResult decodePolymorphic(
            final Object entry, final String label, final NativeHistoryDecodeContext context) {
        final Optional<HistoryChange.Operation> operation = decodeOperation(context.handles(), entry);
        if (operation.isEmpty()) {
            return NativeHistoryDecodeResult.failed("history.detail.add-remove-shape-invalid");
        }
        final HistoryChange change = new HistoryChange(
                operation.orElseThrow(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()));
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                context.boundedLabel(label),
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(change),
                Optional.empty(),
                Optional.of(POLYMORPHIC_FALLBACK_DIAGNOSTIC));
        return NativeHistoryDecodeResult.decoded(detail);
    }

    private static Optional<HistoryChange.Operation> decodeOperation(
            final HistoryDecoderRuntime handles, final Object entry) {
        final Object rawAdd = handles.structure().addRemoveIsAdd().invoke(entry);
        final Object rawIndex = handles.structure().addRemoveIndex().invoke(entry);
        handles.structure().addRemoveOwner().invoke(entry);
        if (!(rawAdd instanceof Boolean isAdd)
                || !(rawIndex instanceof Integer index)
                || index < UNSPECIFIED_INSERT_INDEX) {
            return Optional.empty();
        }
        return Optional.of(isAdd ? HistoryChange.Operation.ADD : HistoryChange.Operation.REMOVE);
    }

    private static Optional<TargetDescriptor> targetDescriptor(
            final VerifiedMemberResolver resolver, final Object entry) {
        return HistoryDecoderRuntime.withHandles(resolver, handles -> {
            for (final TargetDescriptor descriptor : DESCRIPTORS) {
                if (NativeHistoryDecoderRegistry.authorized(resolver, descriptor.requiredAliases())
                        && handles.isExactClass(descriptor.classAlias(), entry)) {
                    return Optional.of(descriptor);
                }
            }
            return Optional.empty();
        });
    }

    private static Optional<HistoryTarget> target(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderRuntime handles,
            final Object entry,
            final TargetDescriptor descriptor) {
        if (descriptor.itemAlias() == null) {
            return Optional.of(new HistoryTarget(descriptor.targetType(), Optional.empty(), Optional.empty()));
        }
        final Object rawItem = descriptor.itemIsField()
                ? handles.catalogField(descriptor.itemAlias()).read(entry)
                : handles.catalogMethod(descriptor.itemAlias()).invoke(entry);
        if (rawItem == null) {
            return descriptor.typedFallback()
                    ? Optional.of(new HistoryTarget(descriptor.targetType(), Optional.empty(), Optional.empty()))
                    : Optional.empty();
        }
        if (descriptor.typedFallback()) {
            return Optional.of(new HistoryTarget(descriptor.targetType(), Optional.empty(), Optional.empty()));
        }
        final Object item = descriptor.unwrapAlias() != null
                ? handles.catalogMethod(descriptor.unwrapAlias()).invoke(rawItem)
                : rawItem;
        if (item == null) {
            return Optional.empty();
        }
        if ("EXTENSION".equals(descriptor.targetType())) {
            final Optional<HistoryTarget> domainTarget = safeResolveDomainTarget(resolver, item);
            if (domainTarget.isPresent()) {
                return domainTarget;
            }
        }
        final Optional<String> id = resolveId(handles, item, descriptor);
        final String targetType = refineTargetType(handles, item, descriptor.targetType());
        final Optional<String> displayName = descriptor.nameAlias() != null
                ? resolveNameByAlias(handles, item, descriptor.nameAlias())
                : resolveDisplayName(handles, item, targetType);
        final Optional<String> effectiveId = id.isPresent() ? id : (descriptor.nameAsId() ? displayName : id);
        if (effectiveId.isEmpty() && displayName.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.of(new HistoryTarget(targetType, effectiveId, displayName));
        } catch (IllegalArgumentException invalid) {
            return Optional.empty();
        }
    }

    private static Optional<String> resolveId(
            final HistoryDecoderRuntime handles, final Object item, final TargetDescriptor descriptor) {
        if (descriptor.idValueAlias() == null) {
            return Optional.empty();
        }
        final Object hostId;
        if (descriptor.idAlias() == null) {
            hostId = item;
        } else if (descriptor.idIsField()) {
            hostId = handles.catalogField(descriptor.idAlias()).read(item);
        } else {
            hostId = handles.catalogMethod(descriptor.idAlias()).invoke(item);
        }
        if (hostId == null) {
            return Optional.empty();
        }
        final Object value = handles.catalogMethod(descriptor.idValueAlias()).invoke(hostId);
        final String id = ModelTargetProjection.semanticString(value);
        return id.isEmpty() ? Optional.empty() : Optional.of(id);
    }

    private static Optional<String> resolveNameByAlias(
            final HistoryDecoderRuntime handles, final Object item, final String nameAlias) {
        try {
            final String name = ModelTargetProjection.semanticString(
                    handles.catalogMethod(nameAlias).invoke(item));
            return name.isEmpty() ? Optional.empty() : Optional.of(name);
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private static String refineTargetType(
            final HistoryDecoderRuntime handles, final Object item, final String fallbackType) {
        if ("DRAWABLE".equals(fallbackType)) {
            if (safeExactInstance(handles, "cubism.editor-model.art-mesh-source.class", item)) {
                return ModelTargetProjection.TYPE_ART_MESH;
            }
            if (safeExactInstance(handles, "cubism.editor-model.art-path-source.class", item)) {
                return ModelTargetProjection.TYPE_ART_PATH;
            }
        }
        if ("DEFORMER".equals(fallbackType)) {
            if (safeExactInstance(handles, "cubism.editor-model.warp-source.class", item)) {
                return ModelTargetProjection.TYPE_WARP_DEFORMER;
            }
            if (safeExactInstance(handles, "cubism.editor-model.rotation-source.class", item)) {
                return ModelTargetProjection.TYPE_ROTATION_DEFORMER;
            }
        }
        return fallbackType;
    }

    private static Optional<String> resolveDisplayName(
            final HistoryDecoderRuntime handles, final Object item, final String targetType) {
        final String nameAlias =
                switch (targetType) {
                    case "PARAMETER" -> "cubism.editor-model.parameter-source.name";
                    case "PARAMETER_GROUP" -> "cubism.editor-model.parameter-group.name";
                    case "PART",
                            "ART_MESH",
                            "ART_PATH",
                            "WARP_DEFORMER",
                            "ROTATION_DEFORMER",
                            "DRAWABLE",
                            "DEFORMER",
                            "GLUE" -> "cubism.editor-model.parameter-controllable-source.local-name";
                    default -> null;
                };
        if (nameAlias == null) {
            return Optional.empty();
        }
        return resolveNameByAlias(handles, item, nameAlias);
    }

    private static Optional<HistoryTarget> safeResolveDomainTarget(
            final VerifiedMemberResolver resolver, final Object item) {
        try {
            return ModelTargetProjection.resolveDomain(resolver, item);
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private static boolean safeExactInstance(
            final HistoryDecoderRuntime handles, final String classAlias, final Object candidate) {
        try {
            return handles.isExactClass(classAlias, candidate);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private record TargetDescriptor(
            String classAlias,
            String itemAlias,
            boolean itemIsField,
            String unwrapAlias,
            String idAlias,
            boolean idIsField,
            String idValueAlias,
            String nameAlias,
            String targetType,
            boolean nameAsId,
            boolean typedFallback,
            Set<String> requiredAliases,
            Set<String> allRequiredAliases) {

        private static Set<String> combineRequiredAliases(final Set<String> specificAliases) {
            final Set<String> combined =
                    new HashSet<>(EditorHistorySemanticSelectorContract.ADD_REMOVE_REQUIRED_ALIASES);
            combined.addAll(specificAliases);
            return Set.copyOf(combined);
        }

        static TargetDescriptor withIdAndRefinedName(
                final String classAlias,
                final String itemAlias,
                final String idAlias,
                final String idValueAlias,
                final String targetType,
                final Set<String> requiredAliases) {
            return new TargetDescriptor(
                    classAlias,
                    itemAlias,
                    false,
                    null,
                    idAlias,
                    false,
                    idValueAlias,
                    null,
                    targetType,
                    false,
                    false,
                    requiredAliases,
                    combineRequiredAliases(requiredAliases));
        }

        static TargetDescriptor withIdAndName(
                final String classAlias,
                final String itemAlias,
                final String idAlias,
                final String idValueAlias,
                final String nameAlias,
                final String targetType,
                final Set<String> requiredAliases) {
            return new TargetDescriptor(
                    classAlias,
                    itemAlias,
                    false,
                    null,
                    idAlias,
                    false,
                    idValueAlias,
                    nameAlias,
                    targetType,
                    false,
                    false,
                    requiredAliases,
                    combineRequiredAliases(requiredAliases));
        }

        static TargetDescriptor withUnwrappedIdAndName(
                final String classAlias,
                final String itemAlias,
                final String unwrapAlias,
                final String idAlias,
                final String idValueAlias,
                final String nameAlias,
                final String targetType,
                final Set<String> requiredAliases) {
            return new TargetDescriptor(
                    classAlias,
                    itemAlias,
                    false,
                    unwrapAlias,
                    idAlias,
                    false,
                    idValueAlias,
                    nameAlias,
                    targetType,
                    false,
                    false,
                    requiredAliases,
                    combineRequiredAliases(requiredAliases));
        }

        static TargetDescriptor withFieldId(
                final String classAlias,
                final String itemAlias,
                final String idAlias,
                final String idValueAlias,
                final String targetType,
                final Set<String> requiredAliases) {
            return new TargetDescriptor(
                    classAlias,
                    itemAlias,
                    false,
                    null,
                    idAlias,
                    true,
                    idValueAlias,
                    null,
                    targetType,
                    false,
                    false,
                    requiredAliases,
                    combineRequiredAliases(requiredAliases));
        }

        static TargetDescriptor withFieldItemIdAndName(
                final String classAlias,
                final String itemAlias,
                final String idAlias,
                final String idValueAlias,
                final String nameAlias,
                final String targetType,
                final Set<String> requiredAliases) {
            return new TargetDescriptor(
                    classAlias,
                    itemAlias,
                    true,
                    null,
                    idAlias,
                    false,
                    idValueAlias,
                    nameAlias,
                    targetType,
                    false,
                    false,
                    requiredAliases,
                    combineRequiredAliases(requiredAliases));
        }

        static TargetDescriptor withDirectIdValue(
                final String classAlias,
                final String itemAlias,
                final String idValueAlias,
                final String targetType,
                final Set<String> requiredAliases) {
            return new TargetDescriptor(
                    classAlias,
                    itemAlias,
                    false,
                    null,
                    null,
                    false,
                    idValueAlias,
                    null,
                    targetType,
                    false,
                    false,
                    requiredAliases,
                    combineRequiredAliases(requiredAliases));
        }

        static TargetDescriptor withNameOnly(
                final String classAlias,
                final String itemAlias,
                final String nameAlias,
                final String targetType,
                final Set<String> requiredAliases) {
            return new TargetDescriptor(
                    classAlias,
                    itemAlias,
                    false,
                    null,
                    null,
                    false,
                    null,
                    nameAlias,
                    targetType,
                    true,
                    false,
                    requiredAliases,
                    combineRequiredAliases(requiredAliases));
        }

        static TargetDescriptor typedOnly(
                final String classAlias,
                final String itemAlias,
                final String targetType,
                final Set<String> requiredAliases) {
            return new TargetDescriptor(
                    classAlias,
                    itemAlias,
                    false,
                    null,
                    null,
                    false,
                    null,
                    null,
                    targetType,
                    false,
                    true,
                    requiredAliases,
                    combineRequiredAliases(requiredAliases));
        }
    }
}
