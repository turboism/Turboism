package dev.turboism.adapter.cubism.editor.parameter;

import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.transaction.*;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorParameterInterpolationSelectorContract;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.*;
import java.util.*;
import java.util.function.Supplier;
import javax.swing.SwingUtilities;

/** Native extended interpolation authoring across ArtMesh, WarpDeformer, RotationDeformer, and ArtPath. */
final class EditorParameterInterpolationAccess implements AutoCloseable {
    private static final long MAX_POSITION_SAMPLES = 32_000_000;
    private static final int MAX_GRID_FORMS = 4096;
    private static final ParameterInterpolation DEFAULT_LINEAR =
            new ParameterInterpolation(ParameterInterpolation.Method.LINEAR, 0, 1.0f);
    private static final Set<String> DIAGNOSTIC_READ_ALIASES = Set.of(
            "cubism.editor-model.parameter-controllable.keyform-grid",
            "cubism.editor-model.keyform-grid.find-binding",
            "cubism.editor-model.keyform-grid.bindings",
            "cubism.editor-model.keyform-binding.extended-type",
            "cubism.editor-model.keyform-binding.insert-count",
            "cubism.editor-model.keyform-binding.extended-scale",
            "cubism.editor-model.keyform-binding.illegal-extended",
            "cubism.editor-model.keyform-binding.keys",
            "cubism.editor-model.extended-type.linear",
            "cubism.editor-model.extended-type.ellipse",
            "cubism.editor-model.extended-type.sns-curve",
            "cubism.editor-model.parameter-controllable-source.extensions",
            "cubism.editor-model.extended-interpolation.class",
            "cubism.editor-model.extended-interpolation.enabled",
            "cubism.editor-model.extended-interpolation.grid");
    private static final Set<String> BLEND_SHAPE_READ_ALIASES = Set.of(
            "cubism.editor-model.extended-type.linear",
            "cubism.editor-model.extended-type.ellipse",
            "cubism.editor-model.extended-type.sns-curve",
            "cubism.editor-model.parameter-controllable-source.extensions",
            "cubism.editor-model.parameter-controllable-source.extended-morph-set",
            "cubism.editor-model.extended-interpolation.class",
            "cubism.editor-model.extended-interpolation.morph-set",
            "cubism.editor-model.extended-morph-set.enabled",
            "cubism.editor-model.extended-morph-set.contains-illegal",
            "cubism.editor-model.extended-morph-set.setting",
            "cubism.editor-model.extended-morph-set.extended-keys",
            "cubism.editor-model.extended-morph-setting.type",
            "cubism.editor-model.extended-morph-setting.insert-count",
            "cubism.editor-model.extended-morph-setting.scale",
            "cubism.editor-model.extended-morph-setting.illegal");
    private final VerifiedMemberResolver resolver;
    private final GeneratedEditorParameterCallSites callSites;
    private final boolean ownsCallSites;
    private final EditorAuthoringWriter writer;

    EditorParameterInterpolationAccess(VerifiedMemberResolver resolver, EditorAuthoringWriter writer) {
        this(resolver, writer, null);
    }

    EditorParameterInterpolationAccess(
            VerifiedMemberResolver resolver,
            EditorAuthoringWriter writer,
            GeneratedEditorParameterCallSites sharedCallSites) {
        this.resolver = resolver;
        this.callSites =
                sharedCallSites != null ? sharedCallSites : GeneratedEditorParameterCallSites.bind(this.resolver);
        this.ownsCallSites = sharedCallSites == null;
        this.writer = writer;
    }

    @Override
    public void close() {
        if (ownsCallSites) {
            callSites.close();
        }
    }

    ParameterInterpolation read(ParameterBindingTarget target, Object source, Object parameterGuid) {
        Objects.requireNonNull(target, "target");
        requireReadAuthorized();
        return settings(requireBinding(source, parameterGuid));
    }

    ParameterInterpolationDiagnostics readDiagnostics(
            ParameterBindingTarget target, Object source, Object parameterGuid) {
        Objects.requireNonNull(target, "target");
        requireReadAliasesAuthorized(DIAGNOSTIC_READ_ALIASES);
        Object grid = callSites.parameterControllableKeyformGrid().invoke(source);
        Object binding = Objects.requireNonNull(
                callSites.keyformGridFindBinding().invoke(grid, parameterGuid),
                "The target is not bound to this parameter.");
        ParameterInterpolation settings = settings(binding);
        boolean illegal = flag(callSites.keyformBindingIllegalExtended().invoke(binding));
        boolean containsIllegal = illegal;
        if (!containsIllegal) {
            for (Object candidate : list(callSites.keyformGridBindings().invoke(grid))) {
                if (flag(callSites.keyformBindingIllegalExtended().invoke(candidate))) {
                    containsIllegal = true;
                    break;
                }
            }
        }
        Object ext = extension(source);
        boolean extEnabled =
                ext != null && flag(callSites.extendedInterpolationEnabled().invoke(ext));
        boolean enabled = extEnabled
                && settings.method() != ParameterInterpolation.Method.LINEAR
                && settings.insertPointCount() > 0;
        List<Float> extendedKeys = List.of();
        if (ext != null) {
            Object extGrid = callSites.extendedInterpolationGrid().invoke(ext);
            if (extGrid != null) {
                Object extBinding = callSites.keyformGridFindBinding().invoke(extGrid, parameterGuid);
                if (extBinding != null) {
                    extendedKeys = list(callSites.keyformBindingKeys().invoke(extBinding)).stream()
                            .map(EditorParameterInterpolationAccess::number)
                            .toList();
                }
            }
        }
        return new ParameterInterpolationDiagnostics(settings, enabled, illegal, containsIllegal, extendedKeys);
    }

    ParameterInterpolation readBlendShape(Object source, Object parameterGuid) {
        return readBlendShapeDiagnostics(source, parameterGuid).settings();
    }

    ParameterInterpolationDiagnostics readBlendShapeDiagnostics(Object source, Object parameterGuid) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(parameterGuid, "parameterGuid");
        requireReadAliasesAuthorized(BLEND_SHAPE_READ_ALIASES);
        return readBlendShapeDiagnosticsUnchecked(source, parameterGuid);
    }

    private ParameterInterpolationDiagnostics readBlendShapeDiagnosticsUnchecked(Object source, Object parameterGuid) {
        Object ext = extension(source);
        Object morphSet = extendedMorphSet(source, ext);
        if (morphSet == null) {
            return new ParameterInterpolationDiagnostics(DEFAULT_LINEAR, false, false, false, List.of());
        }
        boolean containsIllegal =
                flag(callSites.extendedMorphSetContainsIllegal().invoke(morphSet));
        boolean setEnabled = flag(callSites.extendedMorphSetEnabled().invoke(morphSet));
        Object setting = callSites.extendedMorphSetSetting().invoke(morphSet, parameterGuid);
        if (setting == null) {
            return new ParameterInterpolationDiagnostics(DEFAULT_LINEAR, false, false, containsIllegal, List.of());
        }
        ParameterInterpolation parsed = morphSettings(setting);
        boolean illegal = flag(callSites.extendedMorphSettingIllegal().invoke(setting));
        boolean enabled =
                setEnabled && parsed.method() != ParameterInterpolation.Method.LINEAR && parsed.insertPointCount() > 0;
        List<Float> extendedKeys = readExtendedMorphKeys(morphSet, parameterGuid);
        return new ParameterInterpolationDiagnostics(parsed, enabled, illegal, containsIllegal, extendedKeys);
    }

    void writeBlendShape(
            Object source,
            Object modelSource,
            ParameterBindingTarget target,
            Object parameterGuid,
            ParameterInterpolation requested,
            Runnable requireCurrent,
            EditorAuthoringTransactionCoordinator coordinator,
            EditorAuthoringTransactionCoordinator.Binding authoringBinding) {
        Objects.requireNonNull(requested, "settings");
        mutateBlendShapeInterpolation(
                source, modelSource, target, parameterGuid, requested, requireCurrent, coordinator, authoringBinding);
    }

    void removeBlendShape(
            Object source,
            Object modelSource,
            ParameterBindingTarget target,
            Object parameterGuid,
            Runnable requireCurrent,
            EditorAuthoringTransactionCoordinator coordinator,
            EditorAuthoringTransactionCoordinator.Binding authoringBinding) {
        mutateBlendShapeInterpolation(
                source, modelSource, target, parameterGuid, null, requireCurrent, coordinator, authoringBinding);
    }

    private void mutateBlendShapeInterpolation(
            Object source,
            Object modelSource,
            ParameterBindingTarget target,
            Object parameterGuid,
            ParameterInterpolation requested,
            Runnable requireCurrent,
            EditorAuthoringTransactionCoordinator coordinator,
            EditorAuthoringTransactionCoordinator.Binding authoringBinding) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(parameterGuid, "parameterGuid");
        requireAuthorized(target.type());
        requireCurrent.run();
        String paramGuidText = guid(parameterGuid);
        Snapshot before = snapshot(target, source);
        long nonzeroKeyCount = before.target().morphKeys().stream()
                .filter(key -> key.parameterGuid().equals(paramGuidText))
                .count();
        if (requested != null && nonzeroKeyCount == 0) {
            throw new IllegalArgumentException("The target has no BlendShape morph targets for this parameter.");
        }
        Object existingExt = extension(source);
        Object existingMorphSet = extendedMorphSet(source, existingExt);
        if (requested == null) {
            if (existingMorphSet == null
                    || callSites.extendedMorphSetSetting().invoke(existingMorphSet, parameterGuid) == null) {
                return;
            }
        } else {
            if (existingMorphSet != null) {
                Object existingSetting = callSites.extendedMorphSetSetting().invoke(existingMorphSet, parameterGuid);
                if (existingSetting != null && morphSettings(existingSetting).equals(requested)) {
                    return;
                }
            }
            if (requested.method() != ParameterInterpolation.Method.LINEAR && requested.insertPointCount() > 0) {
                long totalKeys = Math.addExact(nonzeroKeyCount, 1L);
                long generatedForParam;
                try {
                    generatedForParam = Math.multiplyExact(Math.max(0L, totalKeys - 1L), requested.insertPointCount());
                } catch (ArithmeticException overflow) {
                    throw new IllegalArgumentException(
                            "Native interpolation cache exceeds the form/position budget.", overflow);
                }
                long existingMorphForms =
                        before.cache().map(Cache::morphExtendedForms).orElse(0);
                long existingParamKeys = existingMorphSet == null
                        ? 0L
                        : readExtendedMorphKeys(existingMorphSet, parameterGuid).size();
                long projectedMorphForms;
                try {
                    projectedMorphForms =
                            Math.addExact(Math.max(0L, existingMorphForms - existingParamKeys), generatedForParam);
                } catch (ArithmeticException overflow) {
                    throw new IllegalArgumentException(
                            "Native interpolation cache exceeds the form/position budget.", overflow);
                }
                if (exceedsBudget(projectedMorphForms, before.target().samplesPerForm())) {
                    throw new IllegalArgumentException("Native interpolation cache exceeds the form/position budget.");
                }
            }
        }
        Supplier<Snapshot> reader = () -> {
            requireCurrent.run();
            return snapshot(target, source);
        };
        String family = targetFamily(target.type());
        String operationId = requested != null
                ? "cubism." + family + ".blend-shape-interpolation"
                : "cubism." + family + ".blend-shape-interpolation.remove";
        String undoLabel = requested != null
                ? "Turboism: Set BlendShape Interpolation"
                : "Turboism: Remove BlendShape Interpolation";
        Object[] undo = new Object[1];
        Object[] structuralUndo = new Object[1];
        Object app = callSites.appControllerInstanceStatic().invokeStatic();
        writer.apply(EditorAuthoringWrite.of(operationId, undoLabel)
                .subject(authoringBinding.modelIdentity() + ":" + family + ":" + target.id())
                .admit((edit, label) -> {
                    undo[0] = callSites.newGroupUndoCreate().construct(label);
                    Object ext = extension(source);
                    if (ext == null) {
                        ext = callSites.newExtendedInterpolationCreate().construct(source);
                        if (!callSites.extendedInterpolationClass().isInstance(ext)
                                || callSites.extendedInterpolationOwner().invoke(ext) != source) {
                            throw new IllegalStateException("Invalid native interpolation extension.");
                        }
                        structuralUndo[0] =
                                callSites.newUndoAddRemoveExtensionCreate().construct(source, ext, -1, true);
                        callSites.textureAtlasGroupUndoAdd().invoke(undo[0], structuralUndo[0]);
                    } else {
                        Object extUndo = callSites.newSimpleUndoCreate().construct(label, ext, null);
                        callSites.textureAtlasGroupUndoAdd().invoke(undo[0], extUndo);
                    }
                    admitUndoAndListeners(
                            undo[0], edit, source, modelSource, target, app, coordinator, authoringBinding);
                })
                .mutate(() -> {
                    if (!reader.get().equals(before)) {
                        throw new IllegalStateException("Interpolation source changed before mutation.");
                    }
                    if (structuralUndo[0] != null) {
                        callSites.textureAtlasUndoForceRedo().invoke(structuralUndo[0]);
                    }
                    Object ext = extension(source);
                    Object morphSet = Objects.requireNonNull(
                            extendedMorphSet(source, ext), "Native extended morph target set is unavailable.");
                    if (requested != null) {
                        callSites
                                .extendedMorphSetSetSetting()
                                .invoke(
                                        morphSet,
                                        parameterGuid,
                                        nativeType(requested.method()),
                                        requested.insertPointCount(),
                                        requested.angleScale());
                    } else {
                        callSites.extendedMorphSetRemoveSetting().invoke(morphSet, parameterGuid);
                    }
                    rebuild(source);
                })
                .verifyApplied(() -> {
                    Snapshot after = reader.get();
                    if (!before.target().equals(after.target())
                            || !before.otherExtensions().equals(after.otherExtensions())
                            || !before.axes().equals(after.axes())) {
                        return false;
                    }
                    Object ext = extension(source);
                    Object morphSet = extendedMorphSet(source, ext);
                    if (requested == null) {
                        return morphSet == null
                                || callSites.extendedMorphSetSetting().invoke(morphSet, parameterGuid) == null;
                    }
                    if (morphSet == null || after.cache().isEmpty()) {
                        return false;
                    }
                    Object setting = callSites.extendedMorphSetSetting().invoke(morphSet, parameterGuid);
                    return setting != null && morphSettings(setting).equals(requested);
                })
                .compensate(() -> {
                    requireCurrent.run();
                    if (undo[0] != null) callSites.undoExecuteUndo().invoke(undo[0]);
                    callSites.modelSourceUpdateInstances().invoke(modelSource);
                })
                .restored(() -> {
                    if (coordinator.isCreatedTargetRestored(authoringBinding, source)) return true;
                    try {
                        return reader.get().equals(before);
                    } catch (RuntimeException unreadable) {
                        return false;
                    }
                })
                .refresh(refreshRequirements(target.type()))
                .build());
    }

    void bakeBlendShape(
            Object source,
            Object modelSource,
            ParameterBindingTarget target,
            Runnable requireCurrent,
            EditorAuthoringTransactionCoordinator coordinator,
            EditorAuthoringTransactionCoordinator.Binding authoringBinding) {
        Objects.requireNonNull(target, "target");
        requireAuthorized(target.type());
        requireCurrent.run();
        Object ext = extension(source);
        Object morphSet = extendedMorphSet(source, ext);
        if (ext == null || morphSet == null || !morphExtendedEnabled(morphSet)) {
            return;
        }
        if (flag(callSites.extendedMorphSetContainsIllegal().invoke(morphSet))) {
            throw new IllegalStateException(
                    "Cannot bake BlendShape extended interpolation while illegal settings exist.");
        }
        Snapshot before = snapshot(target, source);
        List<?> previewMorphForms = morphTargetExtendedKeyforms(ext);
        long totalAfterBake = Math.addExact(before.target().sourceFormGuids().size(), previewMorphForms.size());
        if (exceedsBudget(totalAfterBake, before.target().samplesPerForm())) {
            throw new IllegalArgumentException("Baked BlendShape forms exceed the form/position budget.");
        }
        Supplier<Snapshot> reader = () -> {
            requireCurrent.run();
            return snapshot(target, source);
        };
        String family = targetFamily(target.type());
        String operationId = "cubism." + family + ".blend-shape-interpolation.bake";
        Object[] undo = new Object[1];
        int[] bakedFormCount = new int[1];
        Object app = callSites.appControllerInstanceStatic().invokeStatic();
        writer.apply(EditorAuthoringWrite.of(operationId, "Turboism: Bake BlendShape Extended Interpolation")
                .subject(authoringBinding.modelIdentity() + ":" + family + ":" + target.id())
                .admit((edit, label) -> {
                    undo[0] = callSites.newGroupUndoCreate().construct(label);
                    Object allEdit = callSites
                            .parameterControllableHandlerCreateUndoForAllEdit()
                            .invoke(
                                    callSites
                                            .parameterControllableSourceHandler()
                                            .invoke(source),
                                    label);
                    callSites.textureAtlasGroupUndoAdd().invoke(undo[0], allEdit);
                    Object extUndo = callSites.newSimpleUndoCreate().construct(label, ext, null);
                    callSites.textureAtlasGroupUndoAdd().invoke(undo[0], extUndo);
                    admitUndoAndListeners(
                            undo[0], edit, source, modelSource, target, app, coordinator, authoringBinding);
                })
                .mutate(() -> {
                    if (!reader.get().equals(before)) {
                        throw new IllegalStateException("Interpolation source changed before bake.");
                    }
                    rebuild(source);
                    List<?> generatedForms = new ArrayList<>(morphTargetExtendedKeyforms(ext));
                    bakedFormCount[0] = generatedForms.size();
                    Collection<Object> keyforms = EditorHostCollections.asMutableCollection(
                            sourceKeyforms(target.type(), source),
                            "Native keyform collection is unavailable for bake.");
                    keyforms.addAll(generatedForms);
                    Object targetMorphSet =
                            callSites.parameterControllableMorphTargetSet().invoke(source);
                    if (targetMorphSet == null) {
                        throw new IllegalStateException("Native morph target set is unavailable for bake.");
                    }
                    callSites.extendedMorphSetBake().invoke(morphSet, targetMorphSet);
                    Map<String, Object> morphParamGuids = new LinkedHashMap<>();
                    for (Object morphTarget :
                            list(callSites.morphTargetSetMorphTargets().invoke(targetMorphSet))) {
                        Object pGuid = callSites.morphTargetParameterGuid().invoke(morphTarget);
                        morphParamGuids.putIfAbsent(guid(pGuid), pGuid);
                    }
                    for (Object pGuid : morphParamGuids.values()) {
                        callSites.extendedMorphSetRemoveSetting().invoke(morphSet, pGuid);
                    }
                    rebuild(source);
                })
                .verifyApplied(() -> {
                    Snapshot after = reader.get();
                    if (!before.otherExtensions().equals(after.otherExtensions())
                            || !before.axes().equals(after.axes())) {
                        return false;
                    }
                    Object currentExt = extension(source);
                    Object currentMorphSet = extendedMorphSet(source, currentExt);
                    if (morphExtendedEnabled(currentMorphSet)) {
                        return false;
                    }
                    if (currentExt != null
                            && !morphTargetExtendedKeyforms(currentExt).isEmpty()) {
                        return false;
                    }
                    return after.target().sourceFormGuids().size()
                                    == before.target().sourceFormGuids().size() + bakedFormCount[0]
                            && after.target().morphKeys().size()
                                    >= before.target().morphKeys().size() + bakedFormCount[0];
                })
                .compensate(() -> {
                    requireCurrent.run();
                    if (undo[0] != null) callSites.undoExecuteUndo().invoke(undo[0]);
                    callSites.modelSourceUpdateInstances().invoke(modelSource);
                })
                .restored(() -> {
                    if (coordinator.isCreatedTargetRestored(authoringBinding, source)) return true;
                    try {
                        return reader.get().equals(before);
                    } catch (RuntimeException unreadable) {
                        return false;
                    }
                })
                .refresh(refreshRequirements(target.type()))
                .build());
    }

    private void admitUndoAndListeners(
            Object groupUndo,
            Object edit,
            Object source,
            Object modelSource,
            ParameterBindingTarget target,
            Object app,
            EditorAuthoringTransactionCoordinator coordinator,
            EditorAuthoringTransactionCoordinator.Binding authoringBinding) {
        if (!Boolean.TRUE.equals(callSites.undoAdd().invoke(edit, groupUndo, true))) {
            throw new IllegalStateException("Cubism rejected interpolation Undo admission.");
        }
        var listener = resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
            rebuild(source);
            return null;
        });
        if (Boolean.FALSE.equals(callSites.undoAddListener().invoke(groupUndo, listener))) {
            throw new IllegalStateException("Cubism rejected interpolation Undo listener.");
        }
        if (coordinator.claimRootUndoListener(authoringBinding, edit, "parameter-interpolation.model-refresh")) {
            var rootListener = resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                callSites.modelSourceUpdateInstances().invoke(modelSource);
                Object pack = callSites.appControllerCompletePack().invoke(app);
                callSites.completePackUpdateParameter().invoke(pack, true);
                callSites.completePackRepaintCanvas().invoke(pack, true);
                return null;
            });
            if (Boolean.FALSE.equals(callSites.undoAddListener().invoke(edit, rootListener))) {
                throw new IllegalStateException("Cubism rejected interpolation root Undo listener.");
            }
        }
        if (coordinator.claimRootUndoListener(
                authoringBinding, edit, "parameter-interpolation.palette-refresh:" + target.type())) {
            var paletteListener = resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                Object pack = callSites.appControllerCompletePack().invoke(app);
                if (target.type() == ParameterBindingTargetType.ART_MESH
                        || target.type() == ParameterBindingTargetType.ART_PATH) {
                    callSites.completePackUpdatePartPalette().invoke(pack, true);
                } else {
                    callSites.completePackUpdateDeformerPalette().invoke(pack, true);
                }
                return null;
            });
            if (Boolean.FALSE.equals(callSites.undoAddListener().invoke(edit, paletteListener))) {
                throw new IllegalStateException("Cubism rejected interpolation palette Undo listener.");
            }
        }
    }

    private static Set<EditorRefreshRequirement> refreshRequirements(ParameterBindingTargetType type) {
        return Set.of(
                EditorRefreshRequirement.MODEL_INSTANCES,
                EditorRefreshRequirement.PARAMETER_PALETTE,
                type == ParameterBindingTargetType.ART_MESH || type == ParameterBindingTargetType.ART_PATH
                        ? EditorRefreshRequirement.PART_PALETTE
                        : EditorRefreshRequirement.DEFORMER_PALETTE,
                EditorRefreshRequirement.CANVAS,
                EditorRefreshRequirement.MARK_DIRTY);
    }

    private Object sourceKeyforms(ParameterBindingTargetType type, Object source) {
        return switch (type) {
            case ART_MESH -> callSites.artMeshSourceKeyforms().invoke(source);
            case ART_PATH -> callSites.artPathSourceKeyforms().invoke(source);
            case WARP_DEFORMER -> callSites.warpSourceKeyforms().invoke(source);
            case ROTATION_DEFORMER -> callSites.rotationSourceKeyforms().invoke(source);
            case GLUE ->
                throw new UnsupportedOperationException(
                        "Extended parameter interpolation is not supported for Glue targets.");
            case PART, ALIAS ->
                throw new UnsupportedOperationException(
                        "Extended parameter interpolation is not supported for " + type + " targets.");
        };
    }

    void write(
            Object source,
            Object modelSource,
            ParameterBindingTarget target,
            Object parameterGuid,
            ParameterInterpolation requested,
            Runnable requireCurrent,
            EditorAuthoringTransactionCoordinator coordinator,
            EditorAuthoringTransactionCoordinator.Binding authoringBinding) {
        writeMany(
                source,
                modelSource,
                target,
                Map.of(parameterGuid, requested),
                requireCurrent,
                coordinator,
                authoringBinding);
    }

    void writeMany(
            Object source,
            Object modelSource,
            ParameterBindingTarget target,
            Map<Object, ParameterInterpolation> requests,
            Runnable requireCurrent,
            EditorAuthoringTransactionCoordinator coordinator,
            EditorAuthoringTransactionCoordinator.Binding authoringBinding) {
        Objects.requireNonNull(target, "target");
        requireAuthorized(target.type());
        requireCurrent.run();
        requests = Map.copyOf(requests);
        if (requests.isEmpty()) return;
        Map<String, ParameterInterpolation> selected = new LinkedHashMap<>();
        for (var entry : requests.entrySet()) {
            Object binding = requireBinding(source, entry.getKey());
            var requested = Objects.requireNonNull(entry.getValue(), "settings");
            if (requested.method() != ParameterInterpolation.Method.LINEAR
                    && list(callSites.keyformBindingKeys().invoke(binding)).size() < 3) {
                throw new IllegalArgumentException(
                        requested.method() + " interpolation requires at least three source keys.");
            }
            if (selected.put(guid(callSites.keyformBindingParameterGuid().invoke(binding)), requested) != null)
                throw new IllegalArgumentException("Duplicate parameter identity.");
        }
        var before = snapshot(target, source);
        long expectedGrid = expectedGridChecked(before.axes(), selected);
        boolean anyAxisExtended = before.axes().stream().anyMatch(axis -> {
            var setting = selected.getOrDefault(axis.guid(), axis.settings());
            return setting.method() != ParameterInterpolation.Method.LINEAR && setting.insertPointCount() > 0;
        });
        boolean expectedEnabled = anyAxisExtended || before.morphExtendedEnabled();
        if (before.axes().stream()
                        .allMatch(axis -> axis.settings().equals(selected.getOrDefault(axis.guid(), axis.settings())))
                && (!expectedEnabled && before.cache().isEmpty()
                        || before.cache()
                                .filter(cache -> cache.enabled() == expectedEnabled
                                        && (!anyAxisExtended || cache.gridForms() == expectedGrid))
                                .isPresent())) return;
        int samplesPerForm = before.target().samplesPerForm();
        if (exceedsBudget(expectedGrid, samplesPerForm)) {
            throw new IllegalArgumentException("Native interpolation cache exceeds the form/position budget.");
        }
        Supplier<Snapshot> reader = () -> {
            requireCurrent.run();
            return snapshot(target, source);
        };
        String family = targetFamily(target.type());
        String operationId = "cubism." + family + ".parameter-interpolation";
        Object[] undo = new Object[1];
        Object[] preparedExtension = new Object[1];
        Object[] structuralUndo = new Object[1];
        Object app = callSites.appControllerInstanceStatic().invokeStatic();
        writer.apply(EditorAuthoringWrite.of(operationId, "Turboism: Set Parameter Interpolation")
                .subject(authoringBinding.modelIdentity() + ":" + family + ":" + target.id())
                .admit((edit, label) -> {
                    undo[0] = callSites.newGroupUndoCreate().construct(label);
                    preparedExtension[0] = extension(source);
                    if (preparedExtension[0] == null) {
                        preparedExtension[0] =
                                callSites.newExtendedInterpolationCreate().construct(source);
                        if (!callSites.extendedInterpolationClass().isInstance(preparedExtension[0])
                                || callSites.extendedInterpolationOwner().invoke(preparedExtension[0]) != source) {
                            throw new IllegalStateException("Invalid native interpolation extension.");
                        }
                        structuralUndo[0] = callSites
                                .newUndoAddRemoveExtensionCreate()
                                .construct(source, preparedExtension[0], -1, true);
                        callSites.textureAtlasGroupUndoAdd().invoke(undo[0], structuralUndo[0]);
                    }
                    Object allEdit = callSites
                            .parameterControllableHandlerCreateUndoForAllEdit()
                            .invoke(
                                    callSites
                                            .parameterControllableSourceHandler()
                                            .invoke(source),
                                    label);
                    callSites.textureAtlasGroupUndoAdd().invoke(undo[0], allEdit);
                    if (!Boolean.TRUE.equals(callSites.undoAdd().invoke(edit, undo[0], true))) {
                        throw new IllegalStateException("Cubism rejected interpolation Undo admission.");
                    }
                    var listener =
                            resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                rebuild(source);
                                return null;
                            });
                    if (Boolean.FALSE.equals(callSites.undoAddListener().invoke(undo[0], listener))) {
                        throw new IllegalStateException("Cubism rejected interpolation Undo listener.");
                    }
                    if (coordinator.claimRootUndoListener(
                            authoringBinding, edit, "parameter-interpolation.model-refresh")) {
                        var rootListener =
                                resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                    callSites.modelSourceUpdateInstances().invoke(modelSource);
                                    Object pack = callSites
                                            .appControllerCompletePack()
                                            .invoke(app);
                                    callSites.completePackUpdateParameter().invoke(pack, true);
                                    callSites.completePackRepaintCanvas().invoke(pack, true);
                                    return null;
                                });
                        if (Boolean.FALSE.equals(callSites.undoAddListener().invoke(edit, rootListener))) {
                            throw new IllegalStateException("Cubism rejected interpolation root Undo listener.");
                        }
                    }
                    if (coordinator.claimRootUndoListener(
                            authoringBinding, edit, "parameter-interpolation.palette-refresh:" + target.type())) {
                        var paletteListener =
                                resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                    Object pack = callSites
                                            .appControllerCompletePack()
                                            .invoke(app);
                                    if (target.type() == ParameterBindingTargetType.ART_MESH
                                            || target.type() == ParameterBindingTargetType.ART_PATH) {
                                        callSites
                                                .completePackUpdatePartPalette()
                                                .invoke(pack, true);
                                    } else {
                                        callSites
                                                .completePackUpdateDeformerPalette()
                                                .invoke(pack, true);
                                    }
                                    return null;
                                });
                        if (Boolean.FALSE.equals(callSites.undoAddListener().invoke(edit, paletteListener))) {
                            throw new IllegalStateException("Cubism rejected interpolation palette Undo listener.");
                        }
                    }
                })
                .mutate(() -> {
                    if (!reader.get().equals(before))
                        throw new IllegalStateException("Interpolation source changed before mutation.");
                    // Admit the structural Undo before publishing the extension. forceRedo
                    // activates the native Undo flags, unlike calling addExtension directly.
                    if (structuralUndo[0] != null)
                        callSites.textureAtlasUndoForceRedo().invoke(structuralUndo[0]);
                    for (var entry : selected.entrySet()) {
                        Object currentBinding = list(callSites
                                        .keyformGridBindings()
                                        .invoke(callSites
                                                .parameterControllableKeyformGrid()
                                                .invoke(source)))
                                .stream()
                                .filter(candidate -> guid(callSites
                                                .keyformBindingParameterGuid()
                                                .invoke(candidate))
                                        .equals(entry.getKey()))
                                .findFirst()
                                .orElseThrow();
                        var requested = entry.getValue();
                        callSites
                                .keyformBindingSetExtendedType()
                                .invoke(currentBinding, nativeType(requested.method()));
                        callSites.keyformBindingSetInsertCount().invoke(currentBinding, requested.insertPointCount());
                        callSites.keyformBindingSetExtendedScale().invoke(currentBinding, requested.angleScale());
                    }
                    rebuild(source);
                    // The applied predicate reads source-local banks and cache. The
                    // coordinator coalesces MODEL_INSTANCES at commit, including for
                    // standalone writes; refreshing here rebuilds earlier caches in
                    // a composed import once for every subsequent interpolation edit.
                })
                .verifyApplied(() -> {
                    Snapshot after = reader.get();
                    if (!before.target().equals(after.target())
                            || !before.otherExtensions().equals(after.otherExtensions())) return false;
                    List<Axis> expectedAxes = before.axes().stream()
                            .map(axis -> selected.containsKey(axis.guid())
                                    ? new Axis(
                                            axis.guid(),
                                            axis.keys(),
                                            selected.get(axis.guid()),
                                            axis.legacyType(),
                                            false)
                                    : axis)
                            .toList();
                    if (!expectedAxes.equals(after.axes()) || after.cache().isEmpty()) return false;
                    Cache cache = after.cache().orElseThrow();
                    boolean axisExtended = expectedAxes.stream()
                            .anyMatch(a -> a.settings().method() != ParameterInterpolation.Method.LINEAR
                                    && a.settings().insertPointCount() > 0);
                    boolean enabled = axisExtended || cache.morphExtendedEnabled();
                    return cache.enabled() == enabled && (!axisExtended || cache.gridForms() == expectedGrid);
                })
                .compensate(() -> {
                    requireCurrent.run();
                    if (undo[0] != null) callSites.undoExecuteUndo().invoke(undo[0]);
                    callSites.modelSourceUpdateInstances().invoke(modelSource);
                })
                .restored(() -> {
                    if (coordinator.isCreatedTargetRestored(authoringBinding, source)) return true;
                    try {
                        return reader.get().equals(before);
                    } catch (RuntimeException unreadable) {
                        return false;
                    }
                })
                .refresh(Set.of(
                        EditorRefreshRequirement.MODEL_INSTANCES,
                        EditorRefreshRequirement.PARAMETER_PALETTE,
                        target.type() == ParameterBindingTargetType.ART_MESH
                                        || target.type() == ParameterBindingTargetType.ART_PATH
                                ? EditorRefreshRequirement.PART_PALETTE
                                : EditorRefreshRequirement.DEFORMER_PALETTE,
                        EditorRefreshRequirement.CANVAS,
                        EditorRefreshRequirement.MARK_DIRTY))
                .build());
    }

    private record Axis(
            String guid, List<Float> keys, ParameterInterpolation settings, Object legacyType, boolean illegal) {}

    private record MorphKeyRecord(String parameterGuid, String keyformGuid, Optional<Float> keyValue) {}

    private record TargetSnapshot(
            ParameterBindingTargetType type,
            Object stored,
            List<Float> sourceOpacities,
            List<MorphKeyRecord> morphKeys,
            List<Long> morphOnlyFormFingerprints,
            Set<String> sourceFormGuids,
            int samplesPerForm) {}

    private record Cache(
            boolean enabled, boolean morphExtendedEnabled, long gridForms, int morphExtendedForms, long fingerprint) {}

    private record Snapshot(
            TargetSnapshot target,
            List<Axis> axes,
            List<Object> otherExtensions,
            boolean morphExtendedEnabled,
            Optional<Cache> cache) {}

    private Snapshot snapshot(ParameterBindingTarget target, Object source) {
        TargetSnapshot targetSnapshot = captureTarget(target, source);
        Object ext = extension(source);
        List<Object> otherExtensions = new ArrayList<>(
                list(callSites.parameterControllableSourceExtensions().invoke(source)));
        if (ext != null) otherExtensions.remove(ext);
        Object extendedMorphSet = extendedMorphSet(source, ext);
        boolean morphExtendedEnabled = morphExtendedEnabled(extendedMorphSet);
        return new Snapshot(
                targetSnapshot,
                axes(callSites.parameterControllableKeyformGrid().invoke(source)),
                List.copyOf(otherExtensions),
                morphExtendedEnabled,
                ext == null ? Optional.empty() : Optional.of(cache(ext, source, targetSnapshot, extendedMorphSet)));
    }

    private TargetSnapshot captureTarget(ParameterBindingTarget target, Object source) {
        return switch (target.type()) {
            case ART_MESH -> captureArtMesh(new ArtMeshId(target.id()), source);
            case ART_PATH -> captureArtPath(source);
            case WARP_DEFORMER -> captureWarp(new DeformerId(target.id()), source);
            case ROTATION_DEFORMER -> captureRotation(new DeformerId(target.id()), source);
            case GLUE ->
                throw new UnsupportedOperationException(
                        "Extended parameter interpolation is not supported for Glue targets.");
            case PART, ALIAS ->
                throw new UnsupportedOperationException(
                        "Extended parameter interpolation is not supported for " + target.type() + " targets.");
        };
    }

    private TargetSnapshot captureArtPath(Object source) {
        List<?> forms = list(callSites.artPathSourceKeyforms().invoke(source));
        List<Float> opacities = forms.stream()
                .map(form -> number(callSites.drawableFormOpacity().invoke(form)))
                .toList();
        Set<String> sourceFormGuids = new LinkedHashSet<>();
        int samplesPerForm = 0;
        for (Object form : forms) {
            sourceFormGuids.add(guid(callSites.formGuid().invoke(form)));
            if (samplesPerForm == 0) {
                samplesPerForm =
                        list(callSites.artPathFormPositions().invoke(form)).size();
            }
        }
        String sourceGuid = guid(callSites.artMeshSourceGuid().invoke(source));
        return new TargetSnapshot(
                ParameterBindingTargetType.ART_PATH,
                List.of(sourceGuid, List.copyOf(sourceFormGuids), samplesPerForm),
                List.copyOf(opacities),
                List.of(),
                List.of(),
                Set.copyOf(sourceFormGuids),
                samplesPerForm);
    }

    private TargetSnapshot captureArtMesh(ArtMeshId id, Object source) {
        ArtMeshAuthoringSnapshot stored = new EditorArtMeshAuthoringReadAccess(resolver).read(id, source);
        List<Float> opacities = list(callSites.artMeshSourceKeyforms().invoke(source)).stream()
                .map(form -> number(callSites.drawableFormOpacity().invoke(form)))
                .toList();
        Set<String> sourceFormGuids = new LinkedHashSet<>();
        for (ArtMeshAuthoringSnapshot.Form form : stored.forms()) {
            sourceFormGuids.add(form.formGuid());
        }
        List<MorphKeyRecord> morphKeys = stored.morphKeys().stream()
                .map(key -> new MorphKeyRecord(key.parameterGuid(), key.formGuid(), key.keyValue()))
                .toList();
        return new TargetSnapshot(
                ParameterBindingTargetType.ART_MESH,
                stored,
                List.copyOf(opacities),
                List.copyOf(morphKeys),
                List.of(),
                Set.copyOf(sourceFormGuids),
                stored.sourceGeometry().positions().size());
    }

    private TargetSnapshot captureWarp(DeformerId id, Object source) {
        WarpAuthoringSnapshot stored = new EditorWarpAuthoringReadAccess(resolver).read(id, source);
        int samplesPerForm = Math.multiplyExact(stored.rows() + 1, stored.columns() + 1);
        Set<String> storedGridFormGuids = new HashSet<>();
        for (WarpAuthoringSnapshot.Form form : stored.forms()) {
            storedGridFormGuids.add(form.formGuid());
        }
        Set<String> sourceFormGuids = new LinkedHashSet<>();
        List<Float> opacities = new ArrayList<>();
        List<Long> morphOnlyFingerprints = new ArrayList<>();
        for (Object form : list(callSites.warpSourceKeyforms().invoke(source))) {
            String formGuid =
                    text(callSites.formGuidValue().invoke(callSites.formGuid().invoke(form)));
            sourceFormGuids.add(formGuid);
            float opacity = number(callSites.deformerFormOpacity().invoke(form));
            opacities.add(opacity);
            if (!storedGridFormGuids.contains(formGuid)) {
                Fingerprint fp = new Fingerprint();
                fp.text(formGuid);
                fingerprintWarpForm(form, samplesPerForm, fp);
                morphOnlyFingerprints.add(fp.finish());
            }
        }
        return new TargetSnapshot(
                ParameterBindingTargetType.WARP_DEFORMER,
                stored,
                List.copyOf(opacities),
                readMorphKeys(source),
                List.copyOf(morphOnlyFingerprints),
                Set.copyOf(sourceFormGuids),
                samplesPerForm);
    }

    private TargetSnapshot captureRotation(DeformerId id, Object source) {
        RotationAuthoringSnapshot stored = new EditorRotationAuthoringReadAccess(resolver).read(id, source);
        Set<String> storedGridFormGuids = new HashSet<>();
        for (RotationAuthoringSnapshot.Form form : stored.forms()) {
            storedGridFormGuids.add(form.formGuid());
        }
        Set<String> sourceFormGuids = new LinkedHashSet<>();
        List<Float> opacities = new ArrayList<>();
        List<Long> morphOnlyFingerprints = new ArrayList<>();
        for (Object form : list(callSites.rotationSourceKeyforms().invoke(source))) {
            String formGuid =
                    text(callSites.formGuidValue().invoke(callSites.formGuid().invoke(form)));
            sourceFormGuids.add(formGuid);
            float opacity = number(callSites.deformerFormOpacity().invoke(form));
            opacities.add(opacity);
            if (!storedGridFormGuids.contains(formGuid)) {
                Fingerprint fp = new Fingerprint();
                fp.text(formGuid);
                fingerprintRotationForm(form, fp);
                morphOnlyFingerprints.add(fp.finish());
            }
        }
        return new TargetSnapshot(
                ParameterBindingTargetType.ROTATION_DEFORMER,
                stored,
                List.copyOf(opacities),
                readMorphKeys(source),
                List.copyOf(morphOnlyFingerprints),
                Set.copyOf(sourceFormGuids),
                1);
    }

    private List<MorphKeyRecord> readMorphKeys(Object source) {
        Object set = callSites.parameterControllableMorphTargetSet().invoke(source);
        if (set == null) return List.of();
        List<MorphKeyRecord> morphKeys = new ArrayList<>();
        for (Object morphTarget : list(callSites.morphTargetSetMorphTargets().invoke(set))) {
            Object keyValue = callSites.morphTargetKeyValue().invoke(morphTarget);
            morphKeys.add(new MorphKeyRecord(
                    guid(callSites.morphTargetParameterGuid().invoke(morphTarget)),
                    text(callSites
                            .formGuidValue()
                            .invoke(callSites.morphTargetKeyformGuid().invoke(morphTarget))),
                    keyValue == null ? Optional.empty() : Optional.of(number(keyValue))));
        }
        return List.copyOf(morphKeys);
    }

    private void rebuild(Object source) {
        Object extension = extension(source);
        if (extension != null) {
            callSites.extendedInterpolationSetupForms().invoke(extension, true, true);
            callSites.extendedInterpolationUpdateForms().invoke(extension, true);
        }
    }

    /**
     * Cached form UUIDs are allocated again by native setupFormStructure. Normalize
     * only those IDs to bank indices: every position/transform, opacity, order, grid coordinate,
     * morph extended keyform, and alias relation is still checked. User/source form IDs remain exact.
     */
    private Cache cache(Object extension, Object owner, TargetSnapshot stored, Object extendedMorphSet) {
        if (callSites.extendedInterpolationOwner().invoke(extension) != owner)
            throw new IllegalStateException("Foreign interpolation owner.");
        Object enabled = callSites.extendedInterpolationEnabled().invoke(extension);
        if (!(enabled instanceof Boolean flag)) throw new IllegalStateException("Invalid interpolation enabled flag.");
        Object grid = callSites.extendedInterpolationGrid().invoke(extension);
        Fingerprint fingerprint = new Fingerprint();
        long rows = 0, samples = 0;
        List<?> forms = list(callSites.extendedInterpolationForms().invoke(extension));
        if (forms.size() > MAX_GRID_FORMS)
            throw new IllegalStateException("Stored interpolation cache exceeds budget.");
        Set<String> sourceIds = stored.sourceFormGuids();
        Map<String, Integer> cacheIds = new HashMap<>();
        for (int i = 0; i < forms.size(); i++) {
            String id =
                    text(callSites.formGuidValue().invoke(callSites.formGuid().invoke(forms.get(i))));
            if (sourceIds.contains(id) || cacheIds.putIfAbsent(id, i) != null)
                throw new IllegalStateException("Duplicate cached/source form identity.");
        }
        Set<Integer> referencedCache = new HashSet<>();
        if (grid != null) {
            for (Axis axis : axes(grid)) fingerprint.text(axis.toString());
            List<?> cells = list(callSites.keyformGridRows().invoke(grid));
            rows = cells.size();
            if (rows > MAX_GRID_FORMS) throw new IllegalStateException("Stored interpolation grid exceeds budget.");
            for (Object row : cells) {
                String id = text(callSites
                        .formGuidValue()
                        .invoke(callSites.keyformGridRowGuid().invoke(row)));
                Integer cached = cacheIds.get(id);
                if (cached != null) {
                    fingerprint.text("CACHE");
                    fingerprint.integer(cached);
                    referencedCache.add(cached);
                } else {
                    if (!sourceIds.contains(id))
                        throw new IllegalStateException("Interpolation grid refers to an unknown form.");
                    fingerprint.text("SOURCE");
                    fingerprint.text(id);
                }
                Object access = callSites.keyformOnGridAccessKey().invoke(row);
                for (Object coordinate :
                        list(callSites.keyformAccessKeyCoordinates().invoke(access))) {
                    Object binding = callSites.keyOnParameterBinding().invoke(coordinate);
                    fingerprint.text(
                            guid(callSites.keyformBindingParameterGuid().invoke(binding)));
                    fingerprint.integer(Float.floatToIntBits(
                            number(callSites.keyOnParameterValue().invoke(coordinate))));
                }
            }
        }
        if (referencedCache.size() != forms.size())
            throw new IllegalStateException("Unreferenced interpolation cache form.");
        for (Object form : forms) {
            samples = Math.addExact(
                    samples, fingerprintCachedForm(stored.type(), form, stored.samplesPerForm(), fingerprint));
            if (samples > MAX_POSITION_SAMPLES)
                throw new IllegalStateException("Stored interpolation positions exceed budget.");
        }
        fingerprint.integer(forms.size());

        boolean morphExtendedEnabled = morphExtendedEnabled(extendedMorphSet);
        boolean morphNeedsSetup = morphNeedsSetup(extendedMorphSet);
        boolean morphContainsIllegal = morphContainsIllegal(extendedMorphSet);
        fingerprint.integer(morphExtendedEnabled ? 1 : 0);
        fingerprint.integer(morphNeedsSetup ? 1 : 0);
        fingerprint.integer(morphContainsIllegal ? 1 : 0);
        fingerprintMorphSettings(extendedMorphSet, owner, fingerprint);
        List<?> morphForms = morphTargetExtendedKeyforms(extension);
        if (morphForms.size() > MAX_GRID_FORMS)
            throw new IllegalStateException("Stored morph interpolation cache exceeds budget.");
        Set<String> morphCacheIds = new HashSet<>();
        for (Object morphForm : morphForms) {
            String id =
                    text(callSites.formGuidValue().invoke(callSites.formGuid().invoke(morphForm)));
            if (sourceIds.contains(id) || cacheIds.containsKey(id) || !morphCacheIds.add(id))
                throw new IllegalStateException("Duplicate morph interpolation cache form identity.");
            samples = Math.addExact(
                    samples, fingerprintCachedForm(stored.type(), morphForm, stored.samplesPerForm(), fingerprint));
            if (samples > MAX_POSITION_SAMPLES)
                throw new IllegalStateException("Stored interpolation positions exceed budget.");
        }
        fingerprint.integer(morphForms.size());
        return new Cache(flag, morphExtendedEnabled, rows, morphForms.size(), fingerprint.finish());
    }

    private int fingerprintCachedForm(
            ParameterBindingTargetType type, Object form, int expectedSamples, Fingerprint fingerprint) {
        return switch (type) {
            case ART_MESH -> fingerprintArtMeshForm(form, expectedSamples, fingerprint);
            case ART_PATH -> fingerprintArtPathForm(form, expectedSamples, fingerprint);
            case WARP_DEFORMER -> fingerprintWarpForm(form, expectedSamples, fingerprint);
            case ROTATION_DEFORMER -> fingerprintRotationForm(form, fingerprint);
            case GLUE ->
                throw new UnsupportedOperationException(
                        "Extended parameter interpolation is not supported for Glue targets.");
            case PART, ALIAS ->
                throw new UnsupportedOperationException(
                        "Extended parameter interpolation is not supported for " + type + " targets.");
        };
    }

    private int fingerprintArtPathForm(Object form, int expectedPoints, Fingerprint fingerprint) {
        List<?> points = list(callSites.artPathFormPositions().invoke(form));
        if (points.size() != expectedPoints) {
            throw new IllegalStateException("Cached/source ArtPath control-point counts differ.");
        }
        fingerprint.integer(points.size());
        for (Object point : points) {
            Object curvePos = callSites.artPathPointCurvePosition().invoke(point);
            Object vec = callSites.splineCurvePointPoint().invoke(curvePos);
            float x = number(callSites.vectorX().invoke(vec));
            float y = number(callSites.vectorY().invoke(vec));
            if (!Float.isFinite(x) || !Float.isFinite(y)) {
                throw new IllegalStateException("Nonfinite interpolation ArtPath control point.");
            }
            fingerprint.integer(Float.floatToIntBits(x));
            fingerprint.integer(Float.floatToIntBits(y));
        }
        fingerprint.integer((Integer) callSites.drawableFormDrawOrder().invoke(form));
        fingerprint.integer(
                Float.floatToIntBits(number(callSites.drawableFormOpacity().invoke(form))));
        return points.size();
    }

    private int fingerprintArtMeshForm(Object form, int expectedVertices, Fingerprint fingerprint) {
        Object data = callSites.artMeshFormPositions().invoke(form);
        if (!(data instanceof float[] positions) || positions.length % 2 != 0)
            throw new IllegalStateException("Invalid cached positions.");
        if (positions.length / 2 != expectedVertices)
            throw new IllegalStateException("Cached/source vertex counts differ.");
        fingerprint.integer(positions.length);
        for (float value : positions) {
            if (!Float.isFinite(value)) throw new IllegalStateException("Nonfinite interpolation position.");
            fingerprint.integer(Float.floatToIntBits(value));
        }
        fingerprint.integer((Integer) callSites.drawableFormDrawOrder().invoke(form));
        fingerprint.integer(
                Float.floatToIntBits(number(callSites.drawableFormOpacity().invoke(form))));
        return positions.length / 2;
    }

    private int fingerprintWarpForm(Object form, int expectedPoints, Fingerprint fingerprint) {
        Object data = callSites.warpFormPositions().invoke(form);
        if (!(data instanceof float[] positions) || positions.length % 2 != 0)
            throw new IllegalStateException("Invalid cached warp positions.");
        if (positions.length / 2 != expectedPoints)
            throw new IllegalStateException("Cached/source warp control counts differ.");
        fingerprint.integer(positions.length);
        for (float value : positions) {
            if (!Float.isFinite(value)) throw new IllegalStateException("Nonfinite interpolation warp position.");
            fingerprint.integer(Float.floatToIntBits(value));
        }
        fingerprint.integer(
                Float.floatToIntBits(number(callSites.deformerFormOpacity().invoke(form))));
        return positions.length / 2;
    }

    private int fingerprintRotationForm(Object form, Fingerprint fingerprint) {
        fingerprint.integer(
                Float.floatToIntBits(number(callSites.rotationFormAngle().invoke(form))));
        fingerprint.integer(
                Float.floatToIntBits(number(callSites.rotationFormOriginX().invoke(form))));
        fingerprint.integer(
                Float.floatToIntBits(number(callSites.rotationFormOriginY().invoke(form))));
        fingerprint.integer(
                Float.floatToIntBits(number(callSites.rotationFormScale().invoke(form))));
        fingerprint.integer(flag(callSites.rotationFormReflectX().invoke(form)) ? 1 : 0);
        fingerprint.integer(flag(callSites.rotationFormReflectY().invoke(form)) ? 1 : 0);
        fingerprint.integer(
                Float.floatToIntBits(number(callSites.deformerFormOpacity().invoke(form))));
        return 1;
    }

    private Object extendedMorphSet(Object source, Object extension) {
        Object set = callSites.parameterControllableSourceExtendedMorphSet().invoke(source);
        if (set != null || extension == null) return set;
        return callSites.extendedInterpolationMorphSet().invoke(extension);
    }

    private boolean morphExtendedEnabled(Object extendedMorphSet) {
        if (extendedMorphSet == null) return false;
        Object result = callSites.extendedMorphSetEnabled().invoke(extendedMorphSet);
        if (result instanceof Boolean enabled) return enabled;
        throw new IllegalStateException("Invalid morph extended interpolation enabled flag.");
    }

    private boolean morphNeedsSetup(Object extendedMorphSet) {
        if (extendedMorphSet == null) return false;
        Object result = callSites.extendedMorphSetNeedsSetup().invoke(extendedMorphSet);
        if (result instanceof Boolean needsSetup) return needsSetup;
        throw new IllegalStateException("Invalid morph extended interpolation setup flag.");
    }

    private boolean morphContainsIllegal(Object extendedMorphSet) {
        if (extendedMorphSet == null) return false;
        Object result = callSites.extendedMorphSetContainsIllegal().invoke(extendedMorphSet);
        if (result instanceof Boolean containsIllegal) return containsIllegal;
        throw new IllegalStateException("Invalid morph extended interpolation illegal flag.");
    }

    private void fingerprintMorphSettings(Object extendedMorphSet, Object source, Fingerprint fingerprint) {
        if (extendedMorphSet == null) {
            fingerprint.integer(0);
            return;
        }
        Object targetMorphSet = callSites.parameterControllableMorphTargetSet().invoke(source);
        if (targetMorphSet == null) {
            fingerprint.integer(0);
            return;
        }
        Map<String, Object> distinctParamGuids = new LinkedHashMap<>();
        for (Object morphTarget : list(callSites.morphTargetSetMorphTargets().invoke(targetMorphSet))) {
            Object pGuid = callSites.morphTargetParameterGuid().invoke(morphTarget);
            distinctParamGuids.putIfAbsent(guid(pGuid), pGuid);
        }
        fingerprint.integer(distinctParamGuids.size());
        for (var entry : distinctParamGuids.entrySet()) {
            fingerprint.text(entry.getKey());
            Object setting = callSites.extendedMorphSetSetting().invoke(extendedMorphSet, entry.getValue());
            if (setting == null) {
                fingerprint.integer(0);
            } else {
                fingerprint.integer(1);
                ParameterInterpolation parsed = morphSettings(setting);
                fingerprint.integer(parsed.method().ordinal());
                fingerprint.integer(parsed.insertPointCount());
                fingerprint.integer(Float.floatToIntBits(parsed.angleScale()));
                fingerprint.integer(flag(callSites.extendedMorphSettingIllegal().invoke(setting)) ? 1 : 0);
            }
        }
    }

    private List<?> morphTargetExtendedKeyforms(Object extension) {
        Object result = callSites.extendedInterpolationMorphForms().invoke(extension);
        return result == null ? List.of() : list(result);
    }

    private List<Float> readExtendedMorphKeys(Object morphSet, Object parameterGuid) {
        Object keys = callSites.extendedMorphSetExtendedKeys().invoke(morphSet, parameterGuid);
        if (keys == null) return List.of();
        return list(keys).stream()
                .map(EditorParameterInterpolationAccess::number)
                .toList();
    }

    private ParameterInterpolation morphSettings(Object setting) {
        Object value = callSites.extendedMorphSettingType().invoke(setting);
        for (ParameterInterpolation.Method method : ParameterInterpolation.Method.values()) {
            if (value == nativeType(method)) {
                return new ParameterInterpolation(
                        method,
                        (Integer) callSites.extendedMorphSettingInsertCount().invoke(setting),
                        number(callSites.extendedMorphSettingScale().invoke(setting)));
            }
        }
        throw new IllegalStateException("Unknown native morph interpolation type.");
    }

    private List<Axis> axes(Object grid) {
        var axes = new ArrayList<Axis>();
        for (Object binding : list(callSites.keyformGridBindings().invoke(grid))) {
            axes.add(new Axis(
                    guid(callSites.keyformBindingParameterGuid().invoke(binding)),
                    list(callSites.keyformBindingKeys().invoke(binding)).stream()
                            .map(EditorParameterInterpolationAccess::number)
                            .toList(),
                    settings(binding),
                    Objects.requireNonNull(callSites.keyformBindingLegacyType().invoke(binding)),
                    (Boolean) callSites.keyformBindingIllegalExtended().invoke(binding)));
        }
        return List.copyOf(axes);
    }

    private static long expectedGridChecked(List<Axis> axes, Map<String, ParameterInterpolation> selected) {
        try {
            return expectedGrid(axes, selected);
        } catch (ArithmeticException overflow) {
            throw new IllegalArgumentException(
                    "Native interpolation cache exceeds the form/position budget.", overflow);
        }
    }

    private static long expectedGrid(List<Axis> axes, Map<String, ParameterInterpolation> selected) {
        long forms = 1;
        for (Axis axis : axes) {
            ParameterInterpolation setting = selected.getOrDefault(axis.guid(), axis.settings());
            long count = axis.keys().size();
            if (setting.method() != ParameterInterpolation.Method.LINEAR)
                count = Math.addExact(count, Math.multiplyExact(count - 1, setting.insertPointCount()));
            forms = Math.multiplyExact(forms, count);
        }
        return forms;
    }

    private static boolean exceedsBudget(long expectedGrid, int samplesPerForm) {
        if (expectedGrid > MAX_GRID_FORMS) return true;
        try {
            return Math.multiplyExact(expectedGrid, samplesPerForm) > MAX_POSITION_SAMPLES;
        } catch (ArithmeticException overflow) {
            return true;
        }
    }

    private Object requireBinding(Object source, Object parameterGuid) {
        return Objects.requireNonNull(
                callSites
                        .keyformGridFindBinding()
                        .invoke(callSites.parameterControllableKeyformGrid().invoke(source), parameterGuid),
                "The target is not bound to this parameter.");
    }

    private Object extension(Object source) {
        Object found = null;
        for (Object candidate :
                list(callSites.parameterControllableSourceExtensions().invoke(source))) {
            if (callSites.extendedInterpolationClass().isInstance(candidate)) {
                if (found != null) throw new IllegalStateException("Duplicate interpolation extensions.");
                found = candidate;
            }
        }
        return found;
    }

    private ParameterInterpolation settings(Object binding) {
        Object value = callSites.keyformBindingExtendedType().invoke(binding);
        for (ParameterInterpolation.Method method : ParameterInterpolation.Method.values()) {
            if (value == nativeType(method))
                return new ParameterInterpolation(
                        method,
                        (Integer) callSites.keyformBindingInsertCount().invoke(binding),
                        number(callSites.keyformBindingExtendedScale().invoke(binding)));
        }
        throw new IllegalStateException("Unknown native interpolation type.");
    }

    private Object nativeType(ParameterInterpolation.Method method) {
        return (switch (method) {
                    case LINEAR -> callSites.extendedTypeLinear();
                    case ELLIPSE -> callSites.extendedTypeEllipse();
                    case SNS_CURVE -> callSites.extendedTypeSnsCurve();
                })
                .readStatic();
    }

    private void requireReadAuthorized() {
        requireReadAliasesAuthorized(EditorParameterInterpolationSelectorContract.READ_REQUIRED_ALIASES);
    }

    private void requireReadAliasesAuthorized(Set<String> requiredAliases) {
        if (!SwingUtilities.isEventDispatchThread())
            throw new IllegalStateException("Interpolation requires the Editor thread.");
        if (EditorParameterInterpolationSelectorContract.SUPPORTED_CUBISM_VERSIONS.stream()
                        .noneMatch(resolver::isExactCubismVersion)
                || !resolver.authorizesFeature(
                        EditorParameterInterpolationSelectorContract.ADAPTER_SLICE_ID,
                        EditorParameterInterpolationSelectorContract.READ_CAPABILITY_ID,
                        requiredAliases)) {
            throw new UnsupportedOperationException("Native interpolation requires exact verified evidence; Cubism "
                    + resolver.cubismVersion() + " does not carry it.");
        }
    }

    private void requireAuthorized(ParameterBindingTargetType type) {
        if (!SwingUtilities.isEventDispatchThread())
            throw new IllegalStateException("Interpolation requires the Editor thread.");
        Set<String> requiredAliases = new HashSet<>(EditorParameterInterpolationSelectorContract.REQUIRED_ALIASES);
        requiredAliases.addAll(EditorParameterInterpolationSelectorContract.MORPH_CACHE_ALIASES);
        requiredAliases.addAll(
                switch (type) {
                    case ART_MESH -> EditorParameterInterpolationSelectorContract.ART_MESH_REQUIRED_ALIASES;
                    case ART_PATH -> EditorParameterInterpolationSelectorContract.ART_PATH_REQUIRED_ALIASES;
                    case WARP_DEFORMER -> EditorParameterInterpolationSelectorContract.WARP_REQUIRED_ALIASES;
                    case ROTATION_DEFORMER -> EditorParameterInterpolationSelectorContract.ROTATION_REQUIRED_ALIASES;
                    case GLUE ->
                        throw new UnsupportedOperationException(
                                "Native extended interpolation is not supported for GLUE targets.");
                    case PART, ALIAS ->
                        throw new UnsupportedOperationException(
                                "Native extended interpolation is not supported for " + type + " targets.");
                });
        String capabilityId = type == ParameterBindingTargetType.ART_PATH
                ? EditorParameterInterpolationSelectorContract.ART_PATH_CAPABILITY_ID
                : EditorParameterInterpolationSelectorContract.CAPABILITY_ID;
        if (EditorParameterInterpolationSelectorContract.SUPPORTED_CUBISM_VERSIONS.stream()
                        .noneMatch(resolver::isExactCubismVersion)
                || !resolver.authorizesFeature(
                        EditorParameterInterpolationSelectorContract.ADAPTER_SLICE_ID,
                        capabilityId,
                        Set.copyOf(requiredAliases))) {
            throw new UnsupportedOperationException("Native interpolation requires exact verified evidence; Cubism "
                    + resolver.cubismVersion() + " does not carry it.");
        }
    }

    private static String targetFamily(ParameterBindingTargetType type) {
        return switch (type) {
            case ART_MESH -> "art-mesh";
            case ART_PATH -> "art-path";
            case WARP_DEFORMER -> "warp-deformer";
            case ROTATION_DEFORMER -> "rotation-deformer";
            case GLUE -> "glue";
            case PART -> "part";
            case ALIAS -> "alias";
        };
    }

    private String guid(Object guid) {
        return text(callSites.guidValue().invoke(guid));
    }

    private static boolean flag(Object value) {
        if (value instanceof Boolean bool) return bool;
        throw new IllegalStateException("Expected native boolean.");
    }

    private static String text(Object value) {
        return EditorAuthoringCoercions.requireText(value, () -> new IllegalStateException("Missing identity."));
    }

    private static List<?> list(Object value) {
        return EditorAuthoringCoercions.copyList(value, () -> new IllegalStateException("Expected native list."));
    }

    private static float number(Object value) {
        return EditorAuthoringCoercions.requireFiniteFloat(
                value, () -> new IllegalStateException("Expected finite native float."));
    }

    /** Computes a zero-allocation 64-bit SplitMix64 fingerprint for rollback equality checks. */
    private static final class Fingerprint {
        private static final long SPLITMIX_GAMMA = 0x9E3779B97F4A7C15L;
        private static final long MIX_MULTIPLIER_A = 0xBF58476D1CE4E5B9L;
        private static final long MIX_MULTIPLIER_B = 0x94D049BB133111EBL;
        private static final long UNSIGNED_INT_MASK = 0xFFFFFFFFL;
        private static final int SHIFT_A = 30;
        private static final int SHIFT_B = 27;
        private static final int SHIFT_C = 31;

        private long state = SPLITMIX_GAMMA;

        void integer(final int value) {
            state = mix(state ^ (value & UNSIGNED_INT_MASK));
        }

        void text(final String value) {
            final int length = value.length();
            integer(length);
            for (int i = 0; i < length; i++) {
                state = mix(state ^ value.charAt(i));
            }
        }

        long finish() {
            return mix(state);
        }

        private static long mix(long value) {
            value += SPLITMIX_GAMMA;
            value = (value ^ (value >>> SHIFT_A)) * MIX_MULTIPLIER_A;
            value = (value ^ (value >>> SHIFT_B)) * MIX_MULTIPLIER_B;
            return value ^ (value >>> SHIFT_C);
        }
    }
}
