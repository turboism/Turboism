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
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Decodes verified morph-target undo entries using passive getters only. */
final class MorphTargetUndoDecoder implements NativeHistoryDecoder {

    private static final String ADD_CLASS = "cubism.editor-history.semantic.morph-target-add.class";
    private static final String ADD_MORPH_TARGET = "cubism.editor-history.semantic.morph-target-add.morph-target";
    private static final String CONTROLLABLE_KEYFORMS = "cubism.editor-model.parameter-controllable.keyforms";
    private static final String CONTROLLABLE_MORPH_TARGET_SET =
            "cubism.editor-model.parameter-controllable.morph-target-set";

    private static final String PARAM_CLASS = "cubism.editor-history.semantic.morph-target-param.class";
    private static final String PARAM_MORPH_TARGET = "cubism.editor-history.semantic.morph-target-param.morph-target";
    private static final String MORPH_TARGET_OWNER = "cubism.editor-model.morph-target.owner";
    private static final String CONTROLLABLE_ID = "cubism.editor-model.parameter-controllable-source.id";
    private static final String ID_VALUE = "cubism.editor-model.id.value";

    private static final String BASE_MAP_CLASS = "cubism.editor-history.semantic.morph-target-base-param.class";
    private static final String BASE_MAP_OWNER = "cubism.editor-history.semantic.morph-target-base-param.map";

    private static final String TYPE_MORPH_TARGET = "MORPH_TARGET";
    private static final String TYPE_DRAWABLE_MORPH_TARGET = "DRAWABLE_MORPH_TARGET";
    private static final String TYPE_WARP_MORPH_TARGET = "WARP_MORPH_TARGET";
    private static final String TYPE_ROTATION_MORPH_TARGET = "ROTATION_MORPH_TARGET";
    private static final String DIAGNOSTIC_UNCHANGED = "history.detail.unchanged-basic-data";

    void registerExactRoutes(final NativeHistoryDecoderRegistry.ExactRouteRegistrar registrar) {
        registrar.register(
                ADD_CLASS,
                EditorHistorySemanticSelectorContract.MORPH_TARGET_ADD_REQUIRED_ALIASES,
                (entry, label, context, depth, registry) ->
                        decodeAdd(context.resolver(), context.handles(), entry, context.boundedLabel(label)),
                WriterFootprint.writer(MorphTargetUndoDecoder::collectAddWriterTargets));
        registrar.register(
                PARAM_CLASS,
                EditorHistorySemanticSelectorContract.MORPH_TARGET_PARAM_REQUIRED_ALIASES,
                (entry, label, context, depth, registry) ->
                        decodeParam(context.resolver(), context.handles(), entry, context.boundedLabel(label)),
                WriterFootprint.writer(MorphTargetUndoDecoder::collectParamWriterTargets));
        registrar.register(
                BASE_MAP_CLASS,
                EditorHistorySemanticSelectorContract.MORPH_TARGET_BASE_PARAM_REQUIRED_ALIASES,
                (entry, label, context, depth, registry) ->
                        decodeBaseMap(context.handles(), entry, context.boundedLabel(label)),
                WriterFootprint.writer(MorphTargetUndoDecoder::collectBaseMapWriterTargets));
    }

    private static void collectAddWriterTargets(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderRuntime handles,
            final Object entry,
            final WriterFootprint.TargetCollector collector) {
        final Object obj = handles.structure().morphTargetAddObj().invoke(entry);
        if (obj == null
                || !resolver.hasAlias(ADD_MORPH_TARGET)
                || !resolver.hasAlias(CONTROLLABLE_KEYFORMS)
                || !resolver.hasAlias(CONTROLLABLE_MORPH_TARGET_SET)) {
            collector.abortScan();
            return;
        }
        final Object morphTarget =
                handles.structure().morphTargetAddMorphTarget().invoke(entry);
        if (morphTarget == null) {
            collector.abortScan();
            return;
        }
        final Object keyforms =
                handles.structure().parameterControllableKeyforms().invoke(obj);
        if (keyforms == null) {
            collector.abortScan();
            return;
        }
        final Object morphTargetSet = handles.core().morphTargetSet().invoke(obj);
        if (morphTargetSet == null) {
            collector.abortScan();
            return;
        }
        collector.recordTarget(obj, WriterFootprint.TargetScope.DEFAULT);
        collector.recordTarget(morphTarget, WriterFootprint.TargetScope.DEFAULT);
        collector.recordTarget(keyforms, WriterFootprint.TargetScope.DEFAULT);
        collector.recordTarget(morphTargetSet, WriterFootprint.TargetScope.DEFAULT);
    }

    private static void collectParamWriterTargets(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderRuntime handles,
            final Object entry,
            final WriterFootprint.TargetCollector collector) {
        if (!resolver.hasAlias(PARAM_MORPH_TARGET) || !resolver.hasAlias(MORPH_TARGET_OWNER)) {
            collector.abortScan();
            return;
        }
        final Object morphTarget =
                handles.structure().morphTargetParamMorphTarget().invoke(entry);
        if (morphTarget == null) {
            collector.abortScan();
            return;
        }
        final Object owner = handles.core().morphTargetOwner().invoke(morphTarget);
        if (owner == null) {
            collector.abortScan();
            return;
        }
        collector.recordTarget(morphTarget, WriterFootprint.TargetScope.DEFAULT);
        collector.recordTarget(owner, WriterFootprint.TargetScope.DEFAULT);
    }

    private static void collectBaseMapWriterTargets(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderRuntime handles,
            final Object entry,
            final WriterFootprint.TargetCollector collector) {
        if (!resolver.hasAlias(BASE_MAP_OWNER)) {
            collector.abortScan();
            return;
        }
        final Object map = handles.structure().morphTargetBaseParamMap().invoke(entry);
        if (map == null) {
            collector.abortScan();
            return;
        }
        collector.recordTarget(map, WriterFootprint.TargetScope.DEFAULT);
    }

    boolean supports(final VerifiedMemberResolver resolver, final Object entry) {
        return isAddEntry(resolver, entry) || isParamEntry(resolver, entry) || isBaseMapEntry(resolver, entry);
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
        final String boundedLabel = context.boundedLabel(label);
        if (isAddEntry(resolver, entry)) {
            return decodeAdd(resolver, handles, entry, boundedLabel);
        }
        if (isParamEntry(resolver, entry)) {
            return decodeParam(resolver, handles, entry, boundedLabel);
        }
        return decodeBaseMap(handles, entry, boundedLabel);
    }

    private static NativeHistoryDecodeResult decodeAdd(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderRuntime handles,
            final Object entry,
            final String label) {
        final Object rawAdd = handles.structure().morphTargetAddIsAdd().invoke(entry);
        if (!(rawAdd instanceof Boolean isAdd)) {
            return NativeHistoryDecodeResult.failed("history.detail.morph-target-shape-invalid");
        }
        final Object rawObj = handles.structure().morphTargetAddObj().invoke(entry);
        final Optional<HistoryTarget> resolved = safeResolveModelTarget(resolver, rawObj);
        final Optional<String> targetId =
                resolved.flatMap(HistoryTarget::id).or(() -> safeControllableId(resolver, handles, rawObj));
        final Optional<String> displayName = resolved.flatMap(HistoryTarget::displayName);
        final String targetType = resolveMorphTargetType(resolved);
        final HistoryTarget target = new HistoryTarget(targetType, targetId, displayName);
        final boolean full = targetId.isPresent() || displayName.isPresent();
        final HistoryChange change = new HistoryChange(
                isAdd ? HistoryChange.Operation.ADD : HistoryChange.Operation.REMOVE,
                Optional.of(0),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()));
        return NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                label,
                full ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(change),
                Optional.empty(),
                full ? Optional.empty() : Optional.of("history.detail.native-target-unavailable")));
    }

    private static NativeHistoryDecodeResult decodeParam(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderRuntime handles,
            final Object entry,
            final String label) {
        final Optional<String> oldParamGuid = extractGuid(
                handles, handles.structure().morphTargetParamOldParameterGuid().invoke(entry));
        final Optional<String> newParamGuid = extractGuid(
                handles, handles.structure().morphTargetParamNewParameterGuid().invoke(entry));
        final Optional<String> oldKeyValue =
                formatFloat(handles.structure().morphTargetParamOldValue().invoke(entry));
        final Optional<String> newKeyValue =
                formatFloat(handles.structure().morphTargetParamNewValue().invoke(entry));
        final boolean paramGuidChanged = !oldParamGuid.equals(newParamGuid);
        final boolean keyValueChanged = !oldKeyValue.equals(newKeyValue);
        if (!paramGuidChanged && !keyValueChanged) {
            return NativeHistoryDecodeResult.noChange(DIAGNOSTIC_UNCHANGED);
        }
        final HistoryTarget target = resolveParamTarget(resolver, handles, entry);
        final HistoryEditContext editContext =
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());
        if (paramGuidChanged && !keyValueChanged) {
            return NativeHistoryDecodeResult.decoded(SemanticHistoryDetailFactory.set(
                    label,
                    HistoryOrigin.hostUnattributed(),
                    target,
                    "parameterGuid",
                    oldParamGuid,
                    newParamGuid,
                    editContext));
        }
        if (!paramGuidChanged) {
            return NativeHistoryDecodeResult.decoded(SemanticHistoryDetailFactory.set(
                    label,
                    HistoryOrigin.hostUnattributed(),
                    target,
                    "keyValue",
                    oldKeyValue,
                    newKeyValue,
                    editContext));
        }
        final List<HistoryChange> changes = new ArrayList<>(2);
        changes.add(new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of("parameterGuid"),
                oldParamGuid,
                newParamGuid,
                editContext));
        changes.add(new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of("keyValue"),
                oldKeyValue,
                newKeyValue,
                editContext));
        Optional<String> degradation = Optional.empty();
        for (final HistoryChange change : changes) {
            if (change.after().isEmpty()) {
                degradation = Optional.of("history.after-value-unavailable");
                break;
            }
            if (change.before().isEmpty() && degradation.isEmpty()) {
                degradation = Optional.of("history.before-value-unavailable");
            }
        }
        return NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                label,
                degradation.isEmpty() ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.copyOf(changes),
                Optional.empty(),
                degradation));
    }

    private static NativeHistoryDecodeResult decodeBaseMap(
            final HistoryDecoderRuntime handles, final Object entry, final String label) {
        final Optional<String> before = countIterable(
                handles.structure().morphTargetBaseParamOldEntries().invoke(entry));
        final Optional<String> after = countIterable(
                handles.structure().morphTargetBaseParamNewEntries().invoke(entry));
        final HistoryTarget target = new HistoryTarget(TYPE_MORPH_TARGET, Optional.empty(), Optional.empty());
        return NativeHistoryDecodeResult.decoded(SemanticHistoryDetailFactory.set(
                label,
                HistoryOrigin.hostUnattributed(),
                target,
                "baseParameterMap",
                before,
                after,
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of())));
    }

    private static boolean isAddEntry(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.MORPH_TARGET_ADD_REQUIRED_ALIASES)
                && HistoryDecoderRuntime.withHandles(resolver, handles -> handles.isExactClass(ADD_CLASS, entry));
    }

    private static boolean isParamEntry(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.MORPH_TARGET_PARAM_REQUIRED_ALIASES)
                && HistoryDecoderRuntime.withHandles(resolver, handles -> handles.isExactClass(PARAM_CLASS, entry));
    }

    private static boolean isBaseMapEntry(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.MORPH_TARGET_BASE_PARAM_REQUIRED_ALIASES)
                && HistoryDecoderRuntime.withHandles(resolver, handles -> handles.isExactClass(BASE_MAP_CLASS, entry));
    }

    private static HistoryTarget resolveParamTarget(
            final VerifiedMemberResolver resolver, final HistoryDecoderRuntime handles, final Object entry) {
        if (!resolver.hasAlias(PARAM_MORPH_TARGET) || !resolver.hasAlias(MORPH_TARGET_OWNER)) {
            return new HistoryTarget(TYPE_MORPH_TARGET, Optional.empty(), Optional.empty());
        }
        try {
            final Object morphTarget =
                    handles.structure().morphTargetParamMorphTarget().invoke(entry);
            if (morphTarget == null) {
                return new HistoryTarget(TYPE_MORPH_TARGET, Optional.empty(), Optional.empty());
            }
            final Object owner = handles.core().morphTargetOwner().invoke(morphTarget);
            final Optional<HistoryTarget> resolved = safeResolveModelTarget(resolver, owner);
            final Optional<String> targetId =
                    resolved.flatMap(HistoryTarget::id).or(() -> safeControllableId(resolver, handles, owner));
            final Optional<String> displayName = resolved.flatMap(HistoryTarget::displayName);
            return new HistoryTarget(TYPE_MORPH_TARGET, targetId, displayName);
        } catch (RuntimeException unavailable) {
            return new HistoryTarget(TYPE_MORPH_TARGET, Optional.empty(), Optional.empty());
        }
    }

    private static Optional<String> safeControllableId(
            final VerifiedMemberResolver resolver, final HistoryDecoderRuntime handles, final Object source) {
        if (source == null || !resolver.hasAlias(CONTROLLABLE_ID) || !resolver.hasAlias(ID_VALUE)) {
            return Optional.empty();
        }
        try {
            final Object rawId = handles.core().controllableSourceId().invoke(source);
            if (rawId == null) {
                return Optional.empty();
            }
            final String id = ModelTargetProjection.semanticString(
                    handles.core().idValue().invoke(rawId));
            return id.isEmpty() ? Optional.empty() : Optional.of(id);
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private static String resolveMorphTargetType(final Optional<HistoryTarget> resolved) {
        if (resolved.isEmpty()) {
            return TYPE_MORPH_TARGET;
        }
        return switch (resolved.orElseThrow().type()) {
            case ModelTargetProjection.TYPE_ART_MESH -> TYPE_DRAWABLE_MORPH_TARGET;
            case ModelTargetProjection.TYPE_WARP_DEFORMER -> TYPE_WARP_MORPH_TARGET;
            case ModelTargetProjection.TYPE_ROTATION_DEFORMER -> TYPE_ROTATION_MORPH_TARGET;
            default -> TYPE_MORPH_TARGET;
        };
    }

    private static Optional<HistoryTarget> safeResolveModelTarget(
            final VerifiedMemberResolver resolver, final Object rawObj) {
        if (rawObj == null) {
            return Optional.empty();
        }
        try {
            return ModelTargetProjection.resolve(resolver, rawObj);
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private static Optional<String> extractGuid(final HistoryDecoderRuntime handles, final Object rawGuid) {
        if (rawGuid == null) {
            return Optional.empty();
        }
        final String uuid =
                ModelTargetProjection.semanticString(handles.core().guidValue().invoke(rawGuid));
        return uuid.isEmpty() ? Optional.empty() : Optional.of(uuid);
    }

    private static Optional<String> formatFloat(final Object raw) {
        if (raw instanceof Float f && Float.isFinite(f)) {
            return Optional.of(Float.toString(f));
        }
        return Optional.empty();
    }

    private static Optional<String> countIterable(final Object raw) {
        if (!(raw instanceof Iterable<?> iterable)) {
            return Optional.empty();
        }
        int count = 0;
        for (final Object ignored : iterable) {
            count++;
            if (count >= 10_000) {
                break;
            }
        }
        return Optional.of(Integer.toString(count));
    }
}
