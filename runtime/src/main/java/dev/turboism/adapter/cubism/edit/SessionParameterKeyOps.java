package dev.turboism.adapter.cubism.edit;

import dev.turboism.mapping.verification.selector.EditorEditParameterKeySelectorContract;
import dev.turboism.sdk.cubism.edit.EditSessionException;
import dev.turboism.sdk.cubism.edit.EditUnavailableException;
import dev.turboism.sdk.cubism.edit.ParameterKeyOps;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Parameter-key (keyform) family routed through the session's verified member surface:
 * {@code AddParameterKey}, {@code DeleteParameterKey},
 * {@code MoveParameterKey}, {@code GetParameterKeys}, and {@code GetObjectsByParameterKeys}.
 *
 * <p>Each operation gates on its declared capability row and member set before touching the
 * host, routes normal parameters through {@code KeyformGridSource} and BlendShape
 * ({@code MORPH_TARGET}) parameters through {@code KeyFormMorphTargetSet}, captures pre-mutation
 * Undo (including {@code CExtendedInterpolationExtension} Undo when present), and finishes with
 * extended-interpolation cache rebuild and the verified refresh envelope.</p>
 */
final class SessionParameterKeyOps implements ParameterKeyOps {

    private static final double KEY_MATCH_TOLERANCE = 1.0e-4;

    private final EditSessionOps ops;
    private final Set<Object> extendedInterpolationListenerSources = Collections.newSetFromMap(new IdentityHashMap<>());

    SessionParameterKeyOps(final EditSessionOps ops) {
        this.ops = Objects.requireNonNull(ops, "ops");
    }

    @Override
    public boolean addParameterKey(final AddParameterKey request) throws EditSessionException {
        ops.requireAdmitting();
        Objects.requireNonNull(request, "request");
        return ops.dispatch("AddParameterKey", access -> {
            ops.require(
                    access,
                    EditorEditParameterKeySelectorContract.ADD_PARAMETER_KEY_CAPABILITY_ID,
                    EditorEditParameterKeySelectorContract.ADD_PARAMETER_KEY_REQUIRED_ALIASES,
                    "AddParameterKey");
            final Object source = ops.requireObjectSource(access, request.object());
            final Object parameterSource = ops.requireParameterSource(access, request.parameter());
            final Object guid = ops.parameterGuid(access, parameterSource);
            if (isMorphTargetParameter(access, parameterSource)) {
                return addMorphParameterKey(access, source, parameterSource, guid, request);
            }
            final Object grid = ops.keyformGrid(access, source);
            ops.captureUndoForAllEdit(access, source, "Turboism: Add Parameter Key");
            recordExtendedInterpolationUndo(
                    access,
                    EditorEditParameterKeySelectorContract.ADD_PARAMETER_KEY_CAPABILITY_ID,
                    source,
                    "Turboism: Add Parameter Key");
            access.invoke(
                    "cubism.editor-model.keyform-grid.add-key", grid, Float.valueOf((float) request.keyValue()), guid);
            rebuildExtendedInterpolation(
                    access, EditorEditParameterKeySelectorContract.ADD_PARAMETER_KEY_CAPABILITY_ID, source);
            ops.finishWrite(access);
            ops.recordMutation(
                    CubismOperation.CREATE_PARAMETER_BINDING_POINT,
                    request.object().id(),
                    "AddParameterKey");
            return true;
        });
    }

    @Override
    public boolean deleteParameterKey(final DeleteParameterKey request) throws EditSessionException {
        ops.requireAdmitting();
        Objects.requireNonNull(request, "request");
        return ops.dispatch("DeleteParameterKey", access -> {
            ops.require(
                    access,
                    EditorEditParameterKeySelectorContract.DELETE_PARAMETER_KEY_CAPABILITY_ID,
                    EditorEditParameterKeySelectorContract.DELETE_PARAMETER_KEY_REQUIRED_ALIASES,
                    "DeleteParameterKey");
            final Object parameterSource = request.parameter()
                    .map(id -> ops.requireParameterSource(access, id))
                    .orElse(null);
            final Object parameterGuid = parameterSource == null ? null : ops.parameterGuid(access, parameterSource);
            final boolean parameterIsMorph = parameterSource != null && isMorphTargetParameter(access, parameterSource);
            if (parameterIsMorph) {
                ops.require(
                        access,
                        EditorEditParameterKeySelectorContract.DELETE_PARAMETER_KEY_CAPABILITY_ID,
                        EditorEditParameterKeySelectorContract.DELETE_MORPH_PARAMETER_KEY_REQUIRED_ALIASES,
                        "DeleteParameterKey(BlendShape)");
            }
            final Object parameterSet = access.invoke("cubism.editor-model.model.parameter-set", access.model());
            final List<Object> targets = targetObjects(access, request.object().orElse(null));
            boolean deleted = false;
            for (final Object source : targets) {
                final boolean objectMatches = request.object()
                        .map(ref -> ref.id().equals(ops.objectId(access, source)))
                        .orElse(true);
                if (!objectMatches) {
                    continue;
                }
                boolean captured = false;
                boolean sourceMutated = false;
                if (!parameterIsMorph) {
                    final Object grid = ops.keyformGrid(access, source);
                    for (final Object binding : ops.list(
                            access.invoke("cubism.editor-model.keyform-grid.bindings", grid),
                            "Editor keyform bindings")) {
                        final Object bindingGuid =
                                access.invoke("cubism.editor-model.keyform-binding.parameter-guid", binding);
                        final boolean parameterMatches = parameterGuid == null || bindingGuid.equals(parameterGuid);
                        final List<Float> keys = ops.bindingKeys(access, binding);
                        final boolean valueMatches = request.keyValue()
                                .map(value -> contains(keys, value))
                                .orElse(false);
                        if (!bindingMatches(request, parameterMatches, valueMatches)) {
                            continue;
                        }
                        if (!captured) {
                            captureWriteUndo(
                                    access,
                                    EditorEditParameterKeySelectorContract.DELETE_PARAMETER_KEY_CAPABILITY_ID,
                                    source,
                                    "Turboism: Delete Parameter Key");
                            captured = true;
                        }
                        if (request.keyValue().isPresent() && request.strict()) {
                            access.invoke(
                                    "cubism.editor-model.keyform-grid.remove-key",
                                    grid,
                                    Float.valueOf(request.keyValue().get().floatValue()),
                                    bindingGuid);
                        } else {
                            access.invoke(
                                    "cubism.editor-model.keyform-grid.remove-all-key", grid, parameterSet, bindingGuid);
                        }
                        deleted = true;
                        sourceMutated = true;
                    }
                }
                if (parameterIsMorph || request.parameter().isEmpty()) {
                    final boolean morphDeleted = deleteMorphParameterKeys(
                            access, source, request, parameterGuid, parameterIsMorph, captured);
                    if (morphDeleted) {
                        deleted = true;
                        sourceMutated = true;
                    }
                }
                if (sourceMutated) {
                    rebuildExtendedInterpolation(
                            access, EditorEditParameterKeySelectorContract.DELETE_PARAMETER_KEY_CAPABILITY_ID, source);
                }
            }
            if (deleted) {
                ops.finishWrite(access);
                ops.recordMutation(
                        CubismOperation.DELETE_PARAMETER_BINDING_POINT,
                        request.object()
                                .map(ModelObjectReference::id)
                                .or(() -> request.parameter().map(ParameterId::value)),
                        "DeleteParameterKey");
            }
            return deleted;
        });
    }

    @Override
    public boolean moveParameterKey(final MoveParameterKey request) throws EditSessionException {
        ops.requireAdmitting();
        Objects.requireNonNull(request, "request");
        return ops.dispatch("MoveParameterKey", access -> {
            ops.require(
                    access,
                    EditorEditParameterKeySelectorContract.MOVE_PARAMETER_KEY_CAPABILITY_ID,
                    EditorEditParameterKeySelectorContract.MOVE_PARAMETER_KEY_REQUIRED_ALIASES,
                    "MoveParameterKey");
            final Object parameterSource = request.parameter()
                    .map(id -> ops.requireParameterSource(access, id))
                    .orElse(null);
            final Object parameterGuid = parameterSource == null ? null : ops.parameterGuid(access, parameterSource);
            final boolean parameterIsMorph = parameterSource != null && isMorphTargetParameter(access, parameterSource);
            if (parameterIsMorph) {
                ops.require(
                        access,
                        EditorEditParameterKeySelectorContract.MOVE_PARAMETER_KEY_CAPABILITY_ID,
                        EditorEditParameterKeySelectorContract.MOVE_MORPH_PARAMETER_KEY_REQUIRED_ALIASES,
                        "MoveParameterKey(BlendShape)");
            }
            final List<Object> targets = targetObjects(access, request.object().orElse(null));
            boolean moved = false;
            for (final Object source : targets) {
                boolean captured = false;
                boolean sourceMutated = false;
                if (!parameterIsMorph) {
                    final Object grid = ops.keyformGrid(access, source);
                    for (final Object binding : ops.list(
                            access.invoke("cubism.editor-model.keyform-grid.bindings", grid),
                            "Editor keyform bindings")) {
                        final Object bindingGuid =
                                access.invoke("cubism.editor-model.keyform-binding.parameter-guid", binding);
                        if (parameterGuid != null && !bindingGuid.equals(parameterGuid)) {
                            continue;
                        }
                        final ArrayList<Float> before = new ArrayList<>(ops.bindingKeys(access, binding));
                        final int fromIndex = indexOf(before, request.fromValue());
                        if (fromIndex < 0) {
                            continue;
                        }
                        final int collisionIndex = indexOf(before, request.toValue());
                        if (collisionIndex >= 0) {
                            if (!request.forceOverwrite()) {
                                continue;
                            }
                            if (collisionIndex == fromIndex) {
                                continue;
                            }
                            if (!captured) {
                                captureWriteUndo(
                                        access,
                                        EditorEditParameterKeySelectorContract.MOVE_PARAMETER_KEY_CAPABILITY_ID,
                                        source,
                                        "Turboism: Move Parameter Key");
                                captured = true;
                            }
                            access.invoke(
                                    "cubism.editor-model.keyform-grid.remove-key",
                                    grid,
                                    Float.valueOf((float) request.toValue()),
                                    bindingGuid);
                            before.remove(collisionIndex);
                        }
                        final int adjustedFromIndex = indexOf(before, request.fromValue());
                        if (adjustedFromIndex < 0) {
                            continue;
                        }
                        // Cubism pairs each existing key with after[before.indexOf(k)], then sorts
                        // coordinates and reorders keyform data by original index. Keep source order.
                        final ArrayList<Float> after = new ArrayList<>(before);
                        after.set(adjustedFromIndex, Float.valueOf((float) request.toValue()));
                        if (!captured) {
                            captureWriteUndo(
                                    access,
                                    EditorEditParameterKeySelectorContract.MOVE_PARAMETER_KEY_CAPABILITY_ID,
                                    source,
                                    "Turboism: Move Parameter Key");
                            captured = true;
                        }
                        access.invoke(
                                "cubism.editor-model.keyform-grid.rearrange-keys",
                                grid,
                                bindingGuid,
                                List.copyOf(before),
                                List.copyOf(after));
                        moved = true;
                        sourceMutated = true;
                    }
                }
                if (parameterIsMorph || request.parameter().isEmpty()) {
                    final boolean morphMoved =
                            moveMorphParameterKeys(access, source, request, parameterGuid, parameterIsMorph, captured);
                    if (morphMoved) {
                        moved = true;
                        sourceMutated = true;
                    }
                }
                if (sourceMutated) {
                    rebuildExtendedInterpolation(
                            access, EditorEditParameterKeySelectorContract.MOVE_PARAMETER_KEY_CAPABILITY_ID, source);
                }
            }
            if (moved) {
                ops.finishWrite(access);
                ops.recordMutation(
                        CubismOperation.MOVE_PARAMETER_BINDING_POINT,
                        request.object()
                                .map(ModelObjectReference::id)
                                .or(() -> request.parameter().map(ParameterId::value)),
                        "MoveParameterKey");
            }
            return moved;
        });
    }

    @Override
    public List<ParameterKeyValues> parameterKeys(final GetParameterKeys request) throws EditSessionException {
        ops.requireAdmitting();
        Objects.requireNonNull(request, "request");
        return ops.dispatch("GetParameterKeys", access -> {
            ops.require(
                    access,
                    EditorEditParameterKeySelectorContract.GET_PARAMETER_KEYS_CAPABILITY_ID,
                    EditorEditParameterKeySelectorContract.GET_PARAMETER_KEYS_REQUIRED_ALIASES,
                    "GetParameterKeys");
            final Object source = ops.requireObjectSource(access, request.object());
            final Object grid = ops.keyformGrid(access, source);
            final ArrayList<ParameterKeyValues> result = new ArrayList<>();
            final Set<ParameterId> seenParameters = new HashSet<>();
            for (final Object binding : ops.list(
                    access.invoke("cubism.editor-model.keyform-grid.bindings", grid), "Editor keyform bindings")) {
                final ParameterId parameterId = new ParameterId(ops.idValue(
                        access, access.invoke("cubism.editor-model.keyform-binding.parameter-id", binding)));
                final ArrayList<Double> keys = new ArrayList<>();
                for (final Float key : ops.bindingKeys(access, binding)) {
                    keys.add(key.doubleValue());
                }
                seenParameters.add(parameterId);
                result.add(new ParameterKeyValues(parameterId, List.copyOf(keys)));
            }
            final boolean modelHasMorphParams = hasMorphTargetParameters(access);
            if (modelHasMorphParams) {
                ops.require(
                        access,
                        EditorEditParameterKeySelectorContract.GET_PARAMETER_KEYS_CAPABILITY_ID,
                        EditorEditParameterKeySelectorContract.MORPH_TARGET_READ_ALIASES,
                        "GetParameterKeys(BlendShape)");
            }
            if (modelHasMorphParams
                    || access.authorizesFeature(
                            EditorEditParameterKeySelectorContract.GET_PARAMETER_KEYS_CAPABILITY_ID,
                            EditorEditParameterKeySelectorContract.MORPH_TARGET_READ_ALIASES)) {
                final Object morphSet = optionalMorphTargetSet(access, source);
                if (morphSet != null) {
                    final Map<Object, ParameterId> parameterIdsByGuid = parameterIdsByGuid(access);
                    final Map<ParameterId, List<Double>> morphKeysByParameter = new LinkedHashMap<>();
                    for (final Object morphTarget : morphTargets(access, morphSet)) {
                        final Object bindingGuid =
                                access.invoke("cubism.editor-model.morph-target.parameter-guid", morphTarget);
                        final ParameterId paramId = parameterIdsByGuid.get(bindingGuid);
                        if (paramId == null || seenParameters.contains(paramId)) {
                            continue;
                        }
                        final double value = ops.number(
                                access.invoke("cubism.editor-model.morph-target.key-value", morphTarget),
                                "Editor morph target key value");
                        morphKeysByParameter
                                .computeIfAbsent(paramId, ignored -> new ArrayList<>())
                                .add(value);
                    }
                    for (final Map.Entry<ParameterId, List<Double>> entry : morphKeysByParameter.entrySet()) {
                        entry.getValue().sort(Comparator.naturalOrder());
                        result.add(new ParameterKeyValues(entry.getKey(), List.copyOf(entry.getValue())));
                    }
                }
            }
            return List.copyOf(result);
        });
    }

    @Override
    public List<ModelObjectId> objectsByParameterKeys(final GetObjectsByParameterKeys request)
            throws EditSessionException {
        ops.requireAdmitting();
        Objects.requireNonNull(request, "request");
        return ops.dispatch("GetObjectsByParameterKeys", access -> {
            ops.require(
                    access,
                    EditorEditParameterKeySelectorContract.GET_OBJECTS_BY_PARAMETER_KEYS_CAPABILITY_ID,
                    EditorEditParameterKeySelectorContract.GET_OBJECTS_BY_PARAMETER_KEYS_REQUIRED_ALIASES,
                    "GetObjectsByParameterKeys");
            final Object parameterSource = ops.requireParameterSource(access, request.parameter());
            final Object guid = ops.parameterGuid(access, parameterSource);
            final boolean isMorph = isMorphTargetParameter(access, parameterSource);
            if (isMorph) {
                ops.require(
                        access,
                        EditorEditParameterKeySelectorContract.GET_OBJECTS_BY_PARAMETER_KEYS_CAPABILITY_ID,
                        EditorEditParameterKeySelectorContract.MORPH_TARGET_READ_ALIASES,
                        "GetObjectsByParameterKeys(BlendShape)");
            }
            final ArrayList<ModelObjectId> matches = new ArrayList<>();
            for (final Object source : ops.allObjectSources(access)) {
                if (isMorph) {
                    final Object morphSet = optionalMorphTargetSet(access, source);
                    if (morphSet != null && containsMorphKey(access, morphSet, guid, request.keyValue())) {
                        matches.add(new ModelObjectId(ops.objectId(access, source)));
                    }
                } else {
                    final Object grid = ops.keyformGrid(access, source);
                    final Object binding = ops.findBinding(access, grid, guid);
                    if (binding == null) {
                        continue;
                    }
                    if (contains(ops.bindingKeys(access, binding), request.keyValue())) {
                        matches.add(new ModelObjectId(ops.objectId(access, source)));
                    }
                }
            }
            return List.copyOf(matches);
        });
    }

    // ------------------------------------------------------------------
    // BlendShape (KeyFormMorphTargetSet) routing
    // ------------------------------------------------------------------

    private boolean addMorphParameterKey(
            final EditSessionOpsAccess access,
            final Object source,
            final Object parameterSource,
            final Object guid,
            final AddParameterKey request)
            throws EditSessionException {
        ops.require(
                access,
                EditorEditParameterKeySelectorContract.ADD_PARAMETER_KEY_CAPABILITY_ID,
                EditorEditParameterKeySelectorContract.ADD_MORPH_PARAMETER_KEY_REQUIRED_ALIASES,
                "AddParameterKey(BlendShape)");
        final Object morphSet =
                requireMorphTargetSet(access, source, request.object().id());
        final float keyValue = (float) request.keyValue();
        final Object canAdd = access.invoke(
                "cubism.editor-model.morph-target-set.can-add-key", morphSet, parameterSource, Float.valueOf(keyValue));
        if (!Boolean.TRUE.equals(canAdd)) {
            return false;
        }
        captureWriteUndo(
                access,
                EditorEditParameterKeySelectorContract.ADD_PARAMETER_KEY_CAPABILITY_ID,
                source,
                "Turboism: Add Parameter Key");
        captureMorphSetUndo(access, morphSet, "Turboism: Add Parameter Key");
        final Object authoringUtils = access.readStaticField("cubism.editor-model.morph-authoring-utils.instance");
        final Object created = access.invoke(
                "cubism.editor-model.morph-authoring-utils.create-key",
                authoringUtils,
                access.model(),
                source,
                Float.valueOf(keyValue),
                guid,
                null);
        if (created == null || !containsMorphKey(access, morphSet, guid, request.keyValue())) {
            throw new EditUnavailableException(
                    "cubism.edit.blendshape-write-failed",
                    "BlendShape key creation did not take effect on "
                            + request.object().id());
        }
        rebuildExtendedInterpolation(
                access, EditorEditParameterKeySelectorContract.ADD_PARAMETER_KEY_CAPABILITY_ID, source);
        ops.finishWrite(access);
        ops.recordMutation(
                CubismOperation.CREATE_PARAMETER_BINDING_POINT, request.object().id(), "AddParameterKey");
        return true;
    }

    private boolean deleteMorphParameterKeys(
            final EditSessionOpsAccess access,
            final Object source,
            final DeleteParameterKey request,
            final Object parameterGuid,
            final boolean parameterIsMorph,
            final boolean alreadyCaptured)
            throws EditSessionException {
        final boolean hasReadAliases = access.authorizesFeature(
                EditorEditParameterKeySelectorContract.DELETE_PARAMETER_KEY_CAPABILITY_ID,
                EditorEditParameterKeySelectorContract.MORPH_TARGET_READ_ALIASES);
        if (!parameterIsMorph && !hasReadAliases) {
            if (hasMorphTargetParameters(access)) {
                ops.require(
                        access,
                        EditorEditParameterKeySelectorContract.DELETE_PARAMETER_KEY_CAPABILITY_ID,
                        EditorEditParameterKeySelectorContract.DELETE_MORPH_PARAMETER_KEY_REQUIRED_ALIASES,
                        "DeleteParameterKey(BlendShape)");
            }
            return false;
        }
        final Object morphSet = parameterIsMorph && request.object().isPresent()
                ? requireMorphTargetSet(access, source, request.object().get().id())
                : optionalMorphTargetSet(access, source);
        if (morphSet == null) {
            return false;
        }
        final Map<Object, List<Object>> grouped = groupMorphTargetsByParameterGuid(access, morphSet);
        if (grouped.isEmpty()) {
            return false;
        }
        boolean captured = alreadyCaptured;
        boolean morphUndoCaptured = false;
        boolean deleted = false;
        for (final Map.Entry<Object, List<Object>> entry : grouped.entrySet()) {
            final Object bindingGuid = entry.getKey();
            final List<Object> groupTargets = entry.getValue();
            final boolean parameterMatches = parameterGuid == null || bindingGuid.equals(parameterGuid);
            final List<Float> keys = morphTargetKeys(access, groupTargets);
            final boolean valueMatches =
                    request.keyValue().map(value -> contains(keys, value)).orElse(false);
            if (!bindingMatches(request, parameterMatches, valueMatches)) {
                continue;
            }
            if (!parameterIsMorph) {
                ops.require(
                        access,
                        EditorEditParameterKeySelectorContract.DELETE_PARAMETER_KEY_CAPABILITY_ID,
                        EditorEditParameterKeySelectorContract.DELETE_MORPH_PARAMETER_KEY_REQUIRED_ALIASES,
                        "DeleteParameterKey(BlendShape)");
            }
            final List<Object> toRemove = new ArrayList<>();
            if (request.keyValue().isPresent() && request.strict()) {
                final double targetValue = request.keyValue().get();
                for (final Object mt : groupTargets) {
                    if (Math.abs(morphKeyValue(access, mt) - targetValue) < KEY_MATCH_TOLERANCE) {
                        toRemove.add(mt);
                    }
                }
            } else {
                toRemove.addAll(groupTargets);
            }
            if (toRemove.isEmpty()) {
                continue;
            }
            if (!captured) {
                captureWriteUndo(
                        access,
                        EditorEditParameterKeySelectorContract.DELETE_PARAMETER_KEY_CAPABILITY_ID,
                        source,
                        "Turboism: Delete Parameter Key");
                captured = true;
            }
            if (!morphUndoCaptured) {
                captureMorphSetUndo(access, morphSet, "Turboism: Delete Parameter Key");
                morphUndoCaptured = true;
            }
            final Set<String> candidateOrphanFormGuids = new HashSet<>();
            for (final Object mt : toRemove) {
                candidateOrphanFormGuids.add(
                        formGuidValue(access, access.invoke("cubism.editor-model.morph-target.keyform-guid", mt)));
                access.invoke("cubism.editor-model.morph-target-set.remove", morphSet, mt);
            }
            removeOrphanedForms(access, source, morphSet, candidateOrphanFormGuids);
            if (!hasRemainingMorphTargetForParameter(access, morphSet, bindingGuid)) {
                final Object constraints = access.invoke("cubism.editor-model.morph-target-set.constraints", morphSet);
                access.removeMorphConstraints(constraints, bindingGuid);
            }
            deleted = true;
        }
        return deleted;
    }

    private boolean moveMorphParameterKeys(
            final EditSessionOpsAccess access,
            final Object source,
            final MoveParameterKey request,
            final Object parameterGuid,
            final boolean parameterIsMorph,
            final boolean alreadyCaptured)
            throws EditSessionException {
        final boolean hasReadAliases = access.authorizesFeature(
                EditorEditParameterKeySelectorContract.MOVE_PARAMETER_KEY_CAPABILITY_ID,
                EditorEditParameterKeySelectorContract.MORPH_TARGET_READ_ALIASES);
        if (!parameterIsMorph && !hasReadAliases) {
            if (hasMorphTargetParameters(access)) {
                ops.require(
                        access,
                        EditorEditParameterKeySelectorContract.MOVE_PARAMETER_KEY_CAPABILITY_ID,
                        EditorEditParameterKeySelectorContract.MOVE_MORPH_PARAMETER_KEY_REQUIRED_ALIASES,
                        "MoveParameterKey(BlendShape)");
            }
            return false;
        }
        final Object morphSet = parameterIsMorph && request.object().isPresent()
                ? requireMorphTargetSet(access, source, request.object().get().id())
                : optionalMorphTargetSet(access, source);
        if (morphSet == null) {
            return false;
        }
        final Map<Object, List<Object>> grouped = groupMorphTargetsByParameterGuid(access, morphSet);
        if (grouped.isEmpty()) {
            return false;
        }
        boolean captured = alreadyCaptured;
        boolean morphUndoCaptured = false;
        boolean moved = false;
        for (final Map.Entry<Object, List<Object>> entry : grouped.entrySet()) {
            final Object bindingGuid = entry.getKey();
            if (parameterGuid != null && !bindingGuid.equals(parameterGuid)) {
                continue;
            }
            final List<Object> groupTargets = entry.getValue();
            Object fromTarget = null;
            Object collisionTarget = null;
            for (final Object mt : groupTargets) {
                final float val = morphKeyValue(access, mt);
                if (fromTarget == null && Math.abs(val - request.fromValue()) < KEY_MATCH_TOLERANCE) {
                    fromTarget = mt;
                }
                if (collisionTarget == null && Math.abs(val - request.toValue()) < KEY_MATCH_TOLERANCE) {
                    collisionTarget = mt;
                }
            }
            if (fromTarget == null) {
                continue;
            }
            if (collisionTarget != null) {
                if (collisionTarget == fromTarget || !request.forceOverwrite()) {
                    continue;
                }
            }
            if (!parameterIsMorph) {
                ops.require(
                        access,
                        EditorEditParameterKeySelectorContract.MOVE_PARAMETER_KEY_CAPABILITY_ID,
                        EditorEditParameterKeySelectorContract.MOVE_MORPH_PARAMETER_KEY_REQUIRED_ALIASES,
                        "MoveParameterKey(BlendShape)");
            }
            if (!captured) {
                captureWriteUndo(
                        access,
                        EditorEditParameterKeySelectorContract.MOVE_PARAMETER_KEY_CAPABILITY_ID,
                        source,
                        "Turboism: Move Parameter Key");
                captured = true;
            }
            if (!morphUndoCaptured) {
                captureMorphSetUndo(access, morphSet, "Turboism: Move Parameter Key");
                morphUndoCaptured = true;
            }
            if (collisionTarget != null) {
                final String removedFormGuid = formGuidValue(
                        access, access.invoke("cubism.editor-model.morph-target.keyform-guid", collisionTarget));
                access.invoke("cubism.editor-model.morph-target-set.remove", morphSet, collisionTarget);
                removeOrphanedForms(access, source, morphSet, Set.of(removedFormGuid));
            }
            final Object morphUtils = access.readStaticField("cubism.editor-model.morph-target-utils.instance");
            final Object changeUndo = access.invoke(
                    "cubism.editor-model.morph-target.change-parameter",
                    morphUtils,
                    fromTarget,
                    bindingGuid,
                    Float.valueOf((float) request.toValue()));
            if (changeUndo != null) {
                ops.addUndo(access, changeUndo, "Turboism: Move Parameter Key");
            }
            moved = true;
        }
        return moved;
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private void captureWriteUndo(
            final EditSessionOpsAccess access, final String capabilityId, final Object source, final String label) {
        ops.captureUndoForAllEdit(access, source, label);
        recordExtendedInterpolationUndo(access, capabilityId, source, label);
    }

    private void captureMorphSetUndo(final EditSessionOpsAccess access, final Object morphSet, final String label) {
        final Object morphUndo = access.invoke("cubism.editor-model.morph-target-set.create-undo", morphSet, label);
        if (morphUndo != null) {
            ops.addUndo(access, morphUndo, label);
        }
    }

    private Object requireMorphTargetSet(final EditSessionOpsAccess access, final Object source, final String objectId)
            throws EditSessionException {
        final Object morphSet = optionalMorphTargetSet(access, source);
        if (morphSet == null) {
            throw new EditUnavailableException(
                    "cubism.edit.blendshape-unsupported",
                    "Target object does not support BlendShape parameter keys: " + objectId);
        }
        return morphSet;
    }

    private Object optionalMorphTargetSet(final EditSessionOpsAccess access, final Object source) {
        final Object morphSet = access.invoke("cubism.editor-model.parameter-controllable.morph-target-set", source);
        if (morphSet == null || !access.isInstance("cubism.editor-model.morph-target-set.class", morphSet)) {
            return null;
        }
        return morphSet;
    }

    private List<Object> morphTargets(final EditSessionOpsAccess access, final Object morphSet) {
        return ops.list(
                access.invoke("cubism.editor-model.morph-target-set.morph-targets", morphSet), "Editor morph targets");
    }

    private Map<Object, List<Object>> groupMorphTargetsByParameterGuid(
            final EditSessionOpsAccess access, final Object morphSet) {
        final Map<Object, List<Object>> grouped = new LinkedHashMap<>();
        for (final Object mt : morphTargets(access, morphSet)) {
            final Object bindingGuid = access.invoke("cubism.editor-model.morph-target.parameter-guid", mt);
            grouped.computeIfAbsent(bindingGuid, ignored -> new ArrayList<>()).add(mt);
        }
        return grouped;
    }

    private List<Float> morphTargetKeys(final EditSessionOpsAccess access, final List<Object> targets) {
        final List<Float> keys = new ArrayList<>(targets.size());
        for (final Object mt : targets) {
            keys.add(morphKeyValue(access, mt));
        }
        return keys;
    }

    private float morphKeyValue(final EditSessionOpsAccess access, final Object morphTarget) {
        return (float) ops.number(
                access.invoke("cubism.editor-model.morph-target.key-value", morphTarget),
                "Editor morph target key value");
    }

    private boolean containsMorphKey(
            final EditSessionOpsAccess access,
            final Object morphSet,
            final Object parameterGuid,
            final double targetValue) {
        for (final Object mt : morphTargets(access, morphSet)) {
            final Object bindingGuid = access.invoke("cubism.editor-model.morph-target.parameter-guid", mt);
            if (parameterGuid.equals(bindingGuid)
                    && Math.abs(morphKeyValue(access, mt) - targetValue) < KEY_MATCH_TOLERANCE) {
                return true;
            }
        }
        return false;
    }

    private boolean hasRemainingMorphTargetForParameter(
            final EditSessionOpsAccess access, final Object morphSet, final Object parameterGuid) {
        for (final Object mt : morphTargets(access, morphSet)) {
            final Object bindingGuid = access.invoke("cubism.editor-model.morph-target.parameter-guid", mt);
            if (parameterGuid.equals(bindingGuid)) {
                return true;
            }
        }
        return false;
    }

    private void removeOrphanedForms(
            final EditSessionOpsAccess access,
            final Object source,
            final Object morphSet,
            final Set<String> candidateFormGuids) {
        if (candidateFormGuids.isEmpty()) {
            return;
        }
        final Set<String> remainingFormGuids = new HashSet<>();
        for (final Object remaining : morphTargets(access, morphSet)) {
            remainingFormGuids.add(
                    formGuidValue(access, access.invoke("cubism.editor-model.morph-target.keyform-guid", remaining)));
        }
        final Set<String> toRemove = new HashSet<>(candidateFormGuids);
        toRemove.removeAll(remainingFormGuids);
        if (toRemove.isEmpty()) {
            return;
        }
        final List<?> forms = liveSourceKeyforms(access, source);
        forms.removeIf(form -> toRemove.contains(
                formGuidValue(access, access.invoke("cubism.editor-history.semantic.form.guid", form))));
    }

    private boolean hasMorphTargetParameters(final EditSessionOpsAccess access) {
        for (final Object parameter : ops.parameters(access)) {
            final Object parameterSource = access.invoke("cubism.editor-model.parameter.source", parameter);
            if (parameterSource != null && isMorphTargetParameter(access, parameterSource)) {
                return true;
            }
        }
        return false;
    }

    private String formGuidValue(final EditSessionOpsAccess access, final Object hostFormGuid) {
        return ops.text(access.invoke("cubism.editor-model.form-guid.value", hostFormGuid), "Editor form guid");
    }

    private boolean isMorphTargetParameter(final EditSessionOpsAccess access, final Object parameterSource) {
        return Boolean.TRUE.equals(access.invoke("cubism.editor-model.parameter-source.morph-target", parameterSource));
    }

    private List<?> liveSourceKeyforms(final EditSessionOpsAccess access, final Object source) {
        final String alias =
                switch (ops.kindOf(access, source)) {
                    case ART_MESH -> "cubism.editor-model.art-mesh-source.keyforms";
                    case WARP_DEFORMER -> "cubism.editor-model.warp-source.keyforms";
                    case ROTATION_DEFORMER -> "cubism.editor-model.rotation-source.keyforms";
                    case GLUE -> "cubism.editor-model.glue-source.keyforms";
                    case PART -> "cubism.editor-model.part-source.keyforms";
                    case ART_PATH -> "cubism.editor-model.art-path-source.keyforms";
                };
        final Object raw = access.invoke(alias, source);
        if (!(raw instanceof List<?> list)) {
            throw ops.unavailable("Editor object keyforms list is unavailable.");
        }
        return list;
    }

    private void recordExtendedInterpolationUndo(
            final EditSessionOpsAccess access, final String capabilityId, final Object source, final String label) {
        if (!access.authorizesFeature(
                capabilityId, EditorEditParameterKeySelectorContract.EXTENDED_INTERPOLATION_SYNC_ALIASES)) {
            return;
        }
        access.recordExtendedInterpolationUndo(source, ops.editToken(), label);
        if (extendedInterpolationListenerSources.add(source)) {
            access.registerExtendedInterpolationUndoListener(ops.editToken(), source);
        }
    }

    private void rebuildExtendedInterpolation(
            final EditSessionOpsAccess access, final String capabilityId, final Object source) {
        if (!access.authorizesFeature(
                capabilityId, EditorEditParameterKeySelectorContract.EXTENDED_INTERPOLATION_SYNC_ALIASES)) {
            return;
        }
        access.rebuildExtendedInterpolation(source);
    }

    private Map<Object, ParameterId> parameterIdsByGuid(final EditSessionOpsAccess access) {
        final Map<Object, ParameterId> idsByGuid = new HashMap<>();
        for (final Object parameter : ops.parameters(access)) {
            final Object parameterSource = access.invoke("cubism.editor-model.parameter.source", parameter);
            if (parameterSource != null) {
                final Object guid = ops.parameterGuid(access, parameterSource);
                final ParameterId id = new ParameterId(ops.parameterSourceId(access, parameterSource));
                idsByGuid.putIfAbsent(guid, id);
            }
        }
        return idsByGuid;
    }

    private List<Object> targetObjects(
            final EditSessionOpsAccess access, final dev.turboism.sdk.cubism.model.ModelObjectReference object) {
        if (object == null) {
            return ops.allObjectSources(access);
        }
        return List.of(ops.requireObjectSource(access, object));
    }

    /**
     * Strict requests match conjunctively (parameter and value filters must both hold when
     * present); loose requests match a binding when any supplied filter hits — the official
     * "any filter matches" shape.
     */
    private boolean bindingMatches(
            final DeleteParameterKey request, final boolean parameterMatches, final boolean valueMatches) {
        if (request.strict()) {
            return parameterMatches && (request.keyValue().isEmpty() || valueMatches);
        }
        return (request.parameter().isPresent() && parameterMatches)
                || (request.keyValue().isPresent() && valueMatches)
                || (request.parameter().isEmpty() && request.keyValue().isEmpty());
    }

    private static boolean contains(final List<Float> keys, final double value) {
        return indexOf(keys, value) >= 0;
    }

    private static int indexOf(final List<Float> keys, final double value) {
        for (int i = 0; i < keys.size(); i++) {
            if (Math.abs(keys.get(i) - value) < KEY_MATCH_TOLERANCE) {
                return i;
            }
        }
        return -1;
    }
}
