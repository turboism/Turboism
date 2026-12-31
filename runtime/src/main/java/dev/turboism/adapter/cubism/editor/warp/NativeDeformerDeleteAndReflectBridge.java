package dev.turboism.adapter.cubism.editor.warp;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.CoordinatorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.object.EditorCurrentGuard;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.mapping.verification.DeformerLifecycleVerificationManifest;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.DeformerDeleteAndReflectResult;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Selection-free, dialog-free native pipeline for {@code Deformer.deleteAndReflectToChildren()}
 * across Cubism Editor 5.0.00–5.3.05.
 *
 * <p>Aligns with {@code CModelingEditMode_Main.command_deleteDeformerAndSetParam()} across three
 * version tiers inside a single {@link EditorAuthoringTransactionCoordinator} transaction:</p>
 *
 * <ul>
 *   <li>{@code 5.0.00–5.3.05}: pre-write form animation guard ({@code formAnimation/t.a}) and
 *       native reflect-delete ({@code ModelHandler.a(List, CModel, true)}).</li>
 *   <li>{@code 5.0.00–5.1.03}: direct child keyform propagation via
 *       {@code KeyformGridSource.addKey(float, CParameterGuid)}.</li>
 *   <li>{@code 5.2.00–5.3.05}: direct child keyform propagation via
 *       {@code KeyformUtils.a(ACParameterControllableSource, List<KeyformUtils$a>)}.</li>
 *   <li>{@code 5.3.04–5.3.05}: BlendShape morph target propagation ({@code MorphTargetUtils.a}),
 *       parent weight constraint snapshot/clear/finally-restore, and descendant constraint
 *       migration ({@code com/live2d/cubism/doc/modeling/util/s.a}) without triggering modal
 *       dialogs or selection changes.</li>
 * </ul>
 */
final class NativeDeformerDeleteAndReflectBridge {

    private static final String UNSUPPORTED_MESSAGE =
            "Deformer delete and reflect to children is unavailable on this Cubism Editor build.";
    private static final int COPY_DEFAULT_ARG_MASK = 1;
    private static final int REINIT_DEFAULT_ARG_MASK = 2;

    private NativeDeformerDeleteAndReflectBridge() {}

    static DeformerDeleteAndReflectResult deleteAndReflectToChildren(
            final VerifiedMemberResolver editorResolver,
            final VerifiedMemberResolver lifecycleResolver,
            final EditorCurrentGuard currentGuard,
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            final String identity,
            final Object modelSource,
            final Object model,
            final String deformerId,
            final Object deformerSource) {
        Objects.requireNonNull(editorResolver, "editorResolver");
        Objects.requireNonNull(deformerSource, "deformerSource");
        if (deformerId == null || deformerId.isBlank()) {
            throw new IllegalArgumentException("deformerId must not be blank");
        }
        NativeDeformerLifecycleBridge.requireLifecycleAliases(
                lifecycleResolver,
                DeformerLifecycleVerificationManifest.DELETE_AND_REFLECT_ALIASES,
                UNSUPPORTED_MESSAGE);
        final boolean useKeyformUtilsV52 = hasAllAliases(
                lifecycleResolver, DeformerLifecycleVerificationManifest.DELETE_AND_REFLECT_KEYFORM_V52_ALIASES);
        final boolean useKeyformAddKeyV50 = hasAllAliases(
                lifecycleResolver, DeformerLifecycleVerificationManifest.DELETE_AND_REFLECT_KEYFORM_V50_ALIASES);
        if (!useKeyformUtilsV52 && !useKeyformAddKeyV50) {
            throw new UnsupportedOperationException(UNSUPPORTED_MESSAGE);
        }
        final boolean useBlendShapeV5304 = hasAllAliases(
                lifecycleResolver, DeformerLifecycleVerificationManifest.DELETE_AND_REFLECT_BLENDSHAPE_V5304_ALIASES);
        NativeDeformerLifecycleBridge.requireCoordinator(
                coordinator, binding, "Delete deformer and reflect to children");

        final CoordinatorAuthoringWriter writer = new CoordinatorAuthoringWriter(coordinator, editorResolver, binding);
        return EditorHostThread.dispatch(
                "Delete deformer and reflect to children",
                () -> EditorDeformerEvaluationSupport.withWarpSites(
                        editorResolver,
                        editorSites ->
                                NativeDeformerLifecycleBridge.withLifecycleSites(lifecycleResolver, lifecycleSites -> {
                                    currentGuard.requireCurrent(identity, model);
                                    final String targetGuidValue =
                                            NativeDeformerLifecycleBridge.readGuidValue(editorResolver, deformerSource);
                                    if (targetGuidValue == null
                                            || !NativeDeformerLifecycleBridge.containsDeformerGuid(
                                                    editorResolver, modelSource, targetGuidValue)) {
                                        throw new NoSuchElementException("Cubism Deformer is absent: " + deformerId);
                                    }
                                    if (Boolean.TRUE.equals(editorSites
                                            .parameterControllableSourceLockedInHierarchy()
                                            .invoke(deformerSource))) {
                                        throw new IllegalStateException(
                                                "Deformer is locked in hierarchy and cannot be deleted and reflected: "
                                                        + deformerId);
                                    }
                                    requireFormAnimationAllowsDelete(
                                            lifecycleSites, modelSource, deformerSource, deformerId);

                                    final Object modelHandler =
                                            editorSites.modelSourceHandler().invoke(modelSource);
                                    if (modelHandler == null
                                            || !lifecycleSites
                                                    .modelHandlerClass()
                                                    .isInstance(modelHandler)) {
                                        throw new IllegalStateException(
                                                "Editor ModelHandler is unavailable for deformer delete and reflect.");
                                    }

                                    final List<ModelObjectReference> affectedChildren =
                                            NativeDeformerLifecycleBridge.collectDirectDeformerChildren(
                                                    editorResolver, modelSource, targetGuidValue);
                                    final List<Object> directChildSources =
                                            collectDirectChildSources(lifecycleSites, deformerSource);
                                    final Map<String, ParameterId> parameterIdsByGuid =
                                            collectParameterIdsByGuid(editorSites, model);
                                    final List<KeyformSpec> parentKeyformSpecs =
                                            collectParentKeyformSpecs(editorSites, lifecycleSites, deformerSource);
                                    final List<MorphSpec> parentMorphSpecs = useBlendShapeV5304
                                            ? collectParentMorphSpecs(editorSites, lifecycleSites, deformerSource)
                                            : List.of();
                                    final Object parentConstraintSet = useBlendShapeV5304
                                            ? readParentConstraintSet(editorSites, lifecycleSites, deformerSource)
                                            : null;
                                    final Map<?, ?> descendantConstraintMap = useBlendShapeV5304
                                            ? collectDescendantConstraintMap(lifecycleSites, model, deformerSource)
                                            : null;

                                    final Set<ParameterId> propagatedParameters = new LinkedHashSet<>();
                                    final String subjectId = identity + ":deformer:" + deformerId;

                                    writer.apply(EditorAuthoringWrite.of(
                                                    "cubism.deformer.delete-and-reflect",
                                                    "Turboism: Delete Deformer and Reflect to Children")
                                            .subject(subjectId)
                                            .refusalLabel("Deformer.deleteAndReflectToChildren")
                                            .admit((edit, label) -> EditorDeformerEvaluationSupport.runWithWarpSites(
                                                    editorResolver,
                                                    es -> NativeDeformerLifecycleBridge.runWithLifecycleSites(
                                                            lifecycleResolver, ls -> {
                                                                propagateKeyformsToChildren(
                                                                        editorResolver,
                                                                        es,
                                                                        ls,
                                                                        directChildSources,
                                                                        parentKeyformSpecs,
                                                                        useKeyformUtilsV52,
                                                                        edit,
                                                                        label,
                                                                        parameterIdsByGuid,
                                                                        propagatedParameters);
                                                                if (useBlendShapeV5304) {
                                                                    propagateMorphTargetsToChildren(
                                                                            es,
                                                                            ls,
                                                                            model,
                                                                            directChildSources,
                                                                            parentMorphSpecs,
                                                                            edit,
                                                                            parameterIdsByGuid,
                                                                            propagatedParameters);
                                                                    deleteWithConstraintMigration(
                                                                            editorResolver,
                                                                            es,
                                                                            ls,
                                                                            modelHandler,
                                                                            deformerSource,
                                                                            model,
                                                                            parentConstraintSet,
                                                                            descendantConstraintMap,
                                                                            edit);
                                                                } else {
                                                                    invokeModelHandlerDeleteAndReflect(
                                                                            editorResolver,
                                                                            ls,
                                                                            modelHandler,
                                                                            deformerSource,
                                                                            model,
                                                                            edit);
                                                                }
                                                                NativeDeformerLifecycleBridge.refreshModel(
                                                                        editorResolver, modelSource);
                                                            })))
                                            .mutate(() -> NativeDeformerLifecycleBridge.refreshModel(
                                                    editorResolver, modelSource))
                                            .verifyApplied(() -> !NativeDeformerLifecycleBridge.containsDeformerGuid(
                                                    editorResolver, modelSource, targetGuidValue))
                                            .refresh(NativeDeformerLifecycleBridge.LIFECYCLE_REFRESH)
                                            .build());

                                    return new DeformerDeleteAndReflectResult(
                                            new DeformerId(deformerId),
                                            affectedChildren,
                                            List.copyOf(propagatedParameters));
                                })));
    }

    private static boolean hasAllAliases(final VerifiedMemberResolver resolver, final Set<String> aliases) {
        if (resolver == null) {
            return false;
        }
        for (final String alias : aliases) {
            if (!resolver.hasAlias(alias)) {
                return false;
            }
        }
        return true;
    }

    private static void requireFormAnimationAllowsDelete(
            final GeneratedDeformerLifecycleCallSites lifecycleSites,
            final Object modelSource,
            final Object deformerSource,
            final String deformerId) {
        final Object guard = lifecycleSites.formAnimationGuardInstance().readStatic();
        final Object allowed = guard == null
                ? Boolean.FALSE
                : lifecycleSites.formAnimationGuardCanDelete().invoke(guard, modelSource, List.of(deformerSource));
        if (!Boolean.TRUE.equals(allowed)) {
            throw new IllegalStateException(
                    "Deformer is protected by form animation and cannot be deleted and reflected: " + deformerId);
        }
    }

    private static List<Object> collectDirectChildSources(
            final GeneratedDeformerLifecycleCallSites lifecycleSites, final Object deformerSource) {
        final Object rawChildren =
                lifecycleSites.deformerSourceDeformerChildren().invoke(deformerSource);
        if (!(rawChildren instanceof Iterable<?> iterable)) {
            return List.of();
        }
        final List<Object> children = new ArrayList<>();
        for (final Object child : iterable) {
            if (child != null) {
                children.add(child);
            }
        }
        return List.copyOf(children);
    }

    private static Map<String, ParameterId> collectParameterIdsByGuid(
            final GeneratedEditorWarpCallSites editorSites, final Object model) {
        final Object parameterSet = editorSites.modelParameterSet().invoke(model);
        if (parameterSet == null) {
            return Map.of();
        }
        final Object rawParams = editorSites.parameterSetParameters().invoke(parameterSet);
        if (!(rawParams instanceof Iterable<?> parameters)) {
            return Map.of();
        }
        final Map<String, ParameterId> result = new LinkedHashMap<>();
        for (final Object parameter : parameters) {
            if (parameter == null) {
                continue;
            }
            final Object paramSource = editorSites.parameterSource().invoke(parameter);
            if (paramSource == null) {
                continue;
            }
            final Object guidObj = editorSites.parameterSourceGuid().invoke(paramSource);
            final Object guidText =
                    guidObj == null ? null : editorSites.guidValue().invoke(guidObj);
            final Object idObj = editorSites.parameterSourceId().invoke(paramSource);
            final Object idText = idObj == null ? null : editorSites.idValue().invoke(idObj);
            if (guidText instanceof String g && !g.isBlank() && idText instanceof String id && !id.isBlank()) {
                result.putIfAbsent(g, new ParameterId(id));
            }
        }
        return result;
    }

    private static List<KeyformSpec> collectParentKeyformSpecs(
            final GeneratedEditorWarpCallSites editorSites,
            final GeneratedDeformerLifecycleCallSites lifecycleSites,
            final Object deformerSource) {
        final Object grid =
                lifecycleSites.parameterControllableSourceKeyformGridSource().invoke(deformerSource);
        if (grid == null) {
            return List.of();
        }
        final Object rawBindings = editorSites.keyformGridBindings().invoke(grid);
        if (!(rawBindings instanceof Iterable<?> bindings)) {
            return List.of();
        }
        final List<KeyformSpec> specs = new ArrayList<>();
        for (final Object binding : bindings) {
            if (binding == null) {
                continue;
            }
            final Object paramGuid = editorSites.keyformBindingParameterGuid().invoke(binding);
            if (paramGuid == null) {
                continue;
            }
            final Object rawKeys = lifecycleSites.keyformBindingSourceKeys().invoke(binding);
            if (!(rawKeys instanceof Iterable<?> keyIterable)) {
                continue;
            }
            final List<Float> keys = new ArrayList<>();
            for (final Object rawKey : keyIterable) {
                if (rawKey instanceof Number number) {
                    keys.add(Float.valueOf(number.floatValue()));
                }
            }
            if (!keys.isEmpty()) {
                specs.add(new KeyformSpec(paramGuid, List.copyOf(keys)));
            }
        }
        return List.copyOf(specs);
    }

    private static List<MorphSpec> collectParentMorphSpecs(
            final GeneratedEditorWarpCallSites editorSites,
            final GeneratedDeformerLifecycleCallSites lifecycleSites,
            final Object deformerSource) {
        final Object morphSet =
                lifecycleSites.parameterControllableSourceMorphTargetSet().invoke(deformerSource);
        if (morphSet == null) {
            return List.of();
        }
        final Object rawTargets = editorSites.morphTargetSetMorphTargets().invoke(morphSet);
        if (!(rawTargets instanceof Iterable<?> targets)) {
            return List.of();
        }
        final List<MorphSpec> specs = new ArrayList<>();
        for (final Object target : targets) {
            if (target == null) {
                continue;
            }
            final Object paramGuid = editorSites.morphTargetParameterGuid().invoke(target);
            final Object rawKeyValue = editorSites.morphTargetKeyValue().invoke(target);
            if (paramGuid != null && rawKeyValue instanceof Number number) {
                specs.add(new MorphSpec(paramGuid, Float.valueOf(number.floatValue())));
            }
        }
        return List.copyOf(specs);
    }

    private static Object readParentConstraintSet(
            final GeneratedEditorWarpCallSites editorSites,
            final GeneratedDeformerLifecycleCallSites lifecycleSites,
            final Object deformerSource) {
        final Object morphSet =
                lifecycleSites.parameterControllableSourceMorphTargetSet().invoke(deformerSource);
        return morphSet == null ? null : editorSites.morphTargetSetConstraints().invoke(morphSet);
    }

    private static Map<?, ?> collectDescendantConstraintMap(
            final GeneratedDeformerLifecycleCallSites lifecycleSites, final Object model, final Object deformerSource) {
        final Object migrationHelper =
                lifecycleSites.constraintMigrationHelperInstance().readStatic();
        if (migrationHelper == null) {
            return null;
        }
        final Object raw = lifecycleSites
                .constraintMigrationHelperCollectDescendants()
                .invoke(migrationHelper, model, List.of(deformerSource));
        return raw instanceof Map<?, ?> map ? map : null;
    }

    private static void propagateKeyformsToChildren(
            final VerifiedMemberResolver editorResolver,
            final GeneratedEditorWarpCallSites editorSites,
            final GeneratedDeformerLifecycleCallSites lifecycleSites,
            final List<Object> directChildSources,
            final List<KeyformSpec> parentKeyformSpecs,
            final boolean useKeyformUtilsV52,
            final Object edit,
            final String label,
            final Map<String, ParameterId> parameterIdsByGuid,
            final Set<ParameterId> propagatedParameters) {
        if (directChildSources.isEmpty() || parentKeyformSpecs.isEmpty()) {
            return;
        }
        final Object keyformUtils =
                useKeyformUtilsV52 ? lifecycleSites.keyformUtilsInstance().readStatic() : null;
        if (useKeyformUtilsV52 && keyformUtils == null) {
            return;
        }
        final List<Object> keyformUtilsParams =
                useKeyformUtilsV52 ? buildKeyformUtilsParams(lifecycleSites, parentKeyformSpecs) : List.of();

        boolean propagatedAny = false;
        for (final Object child : directChildSources) {
            final Object childHandler =
                    editorSites.parameterControllableSourceHandler().invoke(child);
            if (childHandler != null) {
                final Object gridUndo = lifecycleSites
                        .parameterControllableHandlerCreateUndoKeyformGridEdit()
                        .invoke(childHandler, label);
                if (gridUndo != null) {
                    NativeDeformerLifecycleBridge.addUndoEdit(editorResolver, edit, gridUndo);
                }
            }
            if (useKeyformUtilsV52) {
                lifecycleSites.keyformUtilsAddKeys().invoke(keyformUtils, child, keyformUtilsParams);
                propagatedAny = true;
            } else {
                final Object childGrid = lifecycleSites
                        .parameterControllableSourceKeyformGridSource()
                        .invoke(child);
                if (childGrid != null) {
                    for (final KeyformSpec spec : parentKeyformSpecs) {
                        for (final Float key : spec.keys()) {
                            lifecycleSites.keyformGridSourceAddKey().invoke(childGrid, key, spec.parameterGuid());
                        }
                    }
                    propagatedAny = true;
                }
            }
        }
        if (propagatedAny) {
            for (final KeyformSpec spec : parentKeyformSpecs) {
                recordPropagatedParameter(editorSites, spec.parameterGuid(), parameterIdsByGuid, propagatedParameters);
            }
        }
    }

    private static List<Object> buildKeyformUtilsParams(
            final GeneratedDeformerLifecycleCallSites lifecycleSites, final List<KeyformSpec> specs) {
        final List<Object> params = new ArrayList<>(specs.size());
        for (final KeyformSpec spec : specs) {
            params.add(lifecycleSites.keyformUtilsKeyParamInit().construct(spec.parameterGuid(), spec.keys()));
        }
        return params;
    }

    private static void propagateMorphTargetsToChildren(
            final GeneratedEditorWarpCallSites editorSites,
            final GeneratedDeformerLifecycleCallSites lifecycleSites,
            final Object model,
            final List<Object> directChildSources,
            final List<MorphSpec> parentMorphSpecs,
            final Object edit,
            final Map<String, ParameterId> parameterIdsByGuid,
            final Set<ParameterId> propagatedParameters) {
        if (directChildSources.isEmpty() || parentMorphSpecs.isEmpty()) {
            return;
        }
        final Object morphTargetUtils =
                lifecycleSites.morphTargetUtilsInstance().readStatic();
        if (morphTargetUtils == null) {
            return;
        }
        for (final Object child : directChildSources) {
            for (final MorphSpec spec : parentMorphSpecs) {
                lifecycleSites
                        .morphTargetUtilsAddMorphTarget()
                        .invoke(morphTargetUtils, model, child, spec.keyValue(), spec.parameterGuid(), edit);
            }
        }
        for (final MorphSpec spec : parentMorphSpecs) {
            recordPropagatedParameter(editorSites, spec.parameterGuid(), parameterIdsByGuid, propagatedParameters);
        }
    }

    private static void deleteWithConstraintMigration(
            final VerifiedMemberResolver editorResolver,
            final GeneratedEditorWarpCallSites editorSites,
            final GeneratedDeformerLifecycleCallSites lifecycleSites,
            final Object modelHandler,
            final Object deformerSource,
            final Object model,
            final Object parentConstraintSet,
            final Map<?, ?> descendantConstraintMap,
            final Object edit) {
        if (parentConstraintSet != null) {
            final Object constraintSnapshot = editorSites
                    .copyHelperCopy()
                    .invokeStatic(parentConstraintSet, null, Integer.valueOf(COPY_DEFAULT_ARG_MASK), null);
            try {
                lifecycleSites.morphConstraintSetClear().invoke(parentConstraintSet);
                invokeModelHandlerDeleteAndReflect(
                        editorResolver, lifecycleSites, modelHandler, deformerSource, model, edit);
            } finally {
                lifecycleSites
                        .copyableHelperReinit()
                        .invokeStatic(
                                parentConstraintSet,
                                constraintSnapshot,
                                null,
                                Integer.valueOf(REINIT_DEFAULT_ARG_MASK),
                                null);
            }
        } else {
            invokeModelHandlerDeleteAndReflect(
                    editorResolver, lifecycleSites, modelHandler, deformerSource, model, edit);
        }
        if (descendantConstraintMap != null && !descendantConstraintMap.isEmpty()) {
            final Object migrationHelper =
                    lifecycleSites.constraintMigrationHelperInstance().readStatic();
            if (migrationHelper != null) {
                lifecycleSites
                        .constraintMigrationHelperMigrate()
                        .invoke(migrationHelper, descendantConstraintMap, List.of(), edit);
            }
        }
    }

    private static void invokeModelHandlerDeleteAndReflect(
            final VerifiedMemberResolver editorResolver,
            final GeneratedDeformerLifecycleCallSites lifecycleSites,
            final Object modelHandler,
            final Object deformerSource,
            final Object model,
            final Object edit) {
        final Object undoable = lifecycleSites
                .modelHandlerDeleteAndReflect()
                .invoke(modelHandler, List.of(deformerSource), model, Boolean.TRUE);
        if (undoable != null) {
            NativeDeformerLifecycleBridge.addUndoEdit(editorResolver, edit, undoable);
        }
    }

    private static void recordPropagatedParameter(
            final GeneratedEditorWarpCallSites editorSites,
            final Object paramGuid,
            final Map<String, ParameterId> parameterIdsByGuid,
            final Set<ParameterId> propagatedParameters) {
        final Object guidVal = editorSites.guidValue().invoke(paramGuid);
        if (guidVal instanceof String g) {
            final ParameterId paramId = parameterIdsByGuid.get(g);
            if (paramId != null) {
                propagatedParameters.add(paramId);
            }
        }
    }

    private record KeyformSpec(Object parameterGuid, List<Float> keys) {}

    private record MorphSpec(Object parameterGuid, Float keyValue) {}
}
