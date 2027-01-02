package dev.turboism.adapter.cubism.editor.bridge;

import static dev.turboism.adapter.cubism.editor.bridge.NativeExtensionBridgeSelectors.ALIAS_UNDO_LISTENER_CLASS;

import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.mapping.verification.resolver.VerifiedClassCheck;
import dev.turboism.mapping.verification.resolver.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AutoFacePartSlot;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * Shared package-private helpers for native Cubism extension bridges ({@link NativeAutoYureBridge},
 * {@link NativeRotate3DBridge}, and {@link NativeAutoFaceBridge}), consolidating native Undo
 * admission, extension lookup, modeling context resolution, parameter/deformer lookup, model
 * refresh, and identifier extraction.
 */
final class NativeExtensionBridgeSupport {

    private static final float[] REQUIRED_AUTO_FACE_MOTION_KEYS = {-30.0f, 0.0f, 30.0f};

    private NativeExtensionBridgeSupport() {}

    static void requireAuthoringRuntime(
            final PhysicsAuthoringRuntime authoringRuntime, final String unavailableMessage) {
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(unavailableMessage);
        }
    }

    static <T> T withHandles(
            final VerifiedMemberResolver resolver,
            final java.util.function.Function<GeneratedEditorBridgeExtensionsCallSites, T> operation) {
        try (GeneratedEditorBridgeExtensionsCallSites handles =
                GeneratedEditorBridgeExtensionsCallSites.bind(resolver)) {
            return operation.apply(handles);
        }
    }

    static void admitKeyformUndo(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String transactionLabel,
            final Object targetSource,
            final String unavailableMessage) {
        final Object handler = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.parameterControllableSourceHandler().invoke(targetSource));
        if (handler == null) {
            throw new IllegalStateException(unavailableMessage);
        }
        final Object keyformUndo = NativeExtensionBridgeSupport.withHandles(
                resolver,
                h -> h.parameterControllableHandlerCreateUndoForKeyformEdit().invoke(handler, transactionLabel));
        EditorAuthoringWrite.requireUndoAccepted(
                NativeExtensionBridgeSupport.withHandles(
                        resolver, h -> h.undoAdd().invoke(edit, keyformUndo, Boolean.TRUE)),
                transactionLabel);
    }

    static void admitExtensionUndo(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String transactionLabel,
            final Object targetSource,
            final Object extension,
            final int index,
            final boolean isAdd,
            final Runnable onUndoReplay) {
        final Object undo = NativeExtensionBridgeSupport.withHandles(
                resolver,
                h -> h.undoAddRemoveExtensionCreate()
                        .construct(targetSource, extension, Integer.valueOf(index), Boolean.valueOf(isAdd)));
        EditorAuthoringWrite.requireUndoAccepted(
                NativeExtensionBridgeSupport.withHandles(
                        resolver, h -> h.undoAdd().invoke(edit, undo, Boolean.TRUE)),
                transactionLabel);
        final Object listener = resolver.createFunctionalProxy(ALIAS_UNDO_LISTENER_CLASS, ignored -> {
            onUndoReplay.run();
            return null;
        });
        NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.undoAddListener().invoke(undo, listener));
    }

    static Object admitExtensionApplyUndo(
            final VerifiedMemberResolver resolver,
            final PhysicsAuthoringRuntime authoringRuntime,
            final Object edit,
            final String transactionLabel,
            final Object modelSource,
            final Object targetSource,
            final ExtensionMatch existing,
            final String handlerUnavailableMessage,
            final Function<GeneratedEditorBridgeExtensionsCallSites, VerifiedConstructorCallSite> extensionConstructor,
            final Function<GeneratedEditorBridgeExtensionsCallSites, VerifiedClassCheck> extensionClass,
            final String invalidExtensionMessage) {
        admitKeyformUndo(resolver, edit, transactionLabel, targetSource, handlerUnavailableMessage);
        final Runnable refresh = () -> refreshModel(resolver, modelSource);
        if (existing == null) {
            final Object created =
                    withHandles(resolver, h -> extensionConstructor.apply(h).construct(targetSource));
            if (!withHandles(resolver, h -> extensionClass.apply(h).isInstance(created))) {
                throw new IllegalStateException(invalidExtensionMessage);
            }
            admitExtensionUndo(resolver, edit, transactionLabel, targetSource, created, -1, true, refresh);
            return created;
        }
        authoringRuntime.admitSimpleUndo(edit, transactionLabel, existing.extension(), refresh);
        return null;
    }

    static void attachExtensionIfCreated(
            final VerifiedMemberResolver resolver, final Object targetSource, final Object createdExtension) {
        if (createdExtension != null) {
            withHandles(
                    resolver, h -> h.parameterControllableSourceAddExtension().invoke(targetSource, createdExtension));
        }
    }

    static void admitExtensionRemovalUndo(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String transactionLabel,
            final Object modelSource,
            final Object targetSource,
            final ExtensionMatch existing) {
        admitExtensionUndo(
                resolver,
                edit,
                transactionLabel,
                targetSource,
                existing.extension(),
                existing.index(),
                false,
                () -> refreshModel(resolver, modelSource));
    }

    static void detachExtension(
            final VerifiedMemberResolver resolver, final Object targetSource, final Object extension) {
        withHandles(
                resolver, h -> h.parameterControllableSourceRemoveExtension().invoke(targetSource, extension));
    }

    static ExtensionMatch findExtension(
            final VerifiedMemberResolver resolver,
            final Object source,
            final java.util.function.Function<
                            GeneratedEditorBridgeExtensionsCallSites,
                            dev.turboism.mapping.verification.resolver.VerifiedClassCheck>
                    extensionClass) {
        return withHandles(resolver, handles -> {
            final Object rawExtensions =
                    handles.parameterControllableSourceExtensions().invoke(source);
            if (!(rawExtensions instanceof List<?> extensions)) {
                return null;
            }
            final dev.turboism.mapping.verification.resolver.VerifiedClassCheck check = extensionClass.apply(handles);
            for (int i = 0; i < extensions.size(); i++) {
                final Object extension = extensions.get(i);
                if (extension != null && check.isInstance(extension)) {
                    return new ExtensionMatch(extension, i);
                }
            }
            return null;
        });
    }

    static void refreshModel(final VerifiedMemberResolver resolver, final Object modelSource) {
        NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.modelSourceUpdateInstances().invoke(modelSource));
    }

    static String idValue(final VerifiedMemberResolver resolver, final Object idObject) {
        if (idObject == null) return null;
        final Object raw = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.idValue().invoke(idObject));
        return raw instanceof String s && !s.isBlank() ? s : null;
    }

    static String guidValue(final VerifiedMemberResolver resolver, final Object guidObject) {
        if (guidObject == null) return null;
        final Object raw = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.guidValue().invoke(guidObject));
        return raw instanceof String s && !s.isBlank() ? s : null;
    }

    static ModelingContext resolveModelingContext(
            final VerifiedMemberResolver resolver, final String unavailableMessage) {
        final Object document = resolveModelingDocument(resolver);
        final Object editMode = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.modelingDocumentEditMode().invoke(document));
        final Object view = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.modelingDocumentLastActiveView().invoke(document));
        final Object completePack = view == null
                ? null
                : NativeExtensionBridgeSupport.withHandles(
                        resolver, h -> h.viewCompletePack().invoke(view));
        if (editMode == null || completePack == null) {
            throw new IllegalStateException(unavailableMessage);
        }
        return new ModelingContext(completePack, editMode);
    }

    static Object resolveCompletePack(final VerifiedMemberResolver resolver, final String unavailableMessage) {
        final Object document = resolveModelingDocument(resolver);
        final Object view = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.modelingDocumentLastActiveView().invoke(document));
        final Object completePack = view == null
                ? null
                : NativeExtensionBridgeSupport.withHandles(
                        resolver, h -> h.viewCompletePack().invoke(view));
        if (completePack == null) {
            throw new IllegalStateException(unavailableMessage);
        }
        return completePack;
    }

    static Object resolveParameter(
            final VerifiedMemberResolver resolver, final Object model, final ParameterId parameterId) {
        final List<?> parameters = readParametersOrNull(resolver, model);
        if (parameters == null) {
            throw new IllegalStateException("Editor model parameter list is unavailable.");
        }
        for (final Object parameter : parameters) {
            if (parameter == null
                    || !NativeExtensionBridgeSupport.withHandles(
                            resolver, h -> h.parameterClass().isInstance(parameter))) continue;
            final String id = idValue(
                    resolver,
                    NativeExtensionBridgeSupport.withHandles(
                            resolver, h -> h.parameterId().invoke(parameter)));
            if (parameterId.value().equals(id)) {
                return parameter;
            }
        }
        throw new NoSuchElementException("Parameter not found: " + parameterId.value());
    }

    static ParameterTarget resolveParameterTarget(
            final VerifiedMemberResolver resolver, final Object model, final ParameterId parameterId) {
        final Object parameter = resolveParameter(resolver, model, parameterId);
        final Object source = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.parameterSource().invoke(parameter));
        if (source == null) {
            throw new IllegalStateException("Editor parameter source is unavailable for: " + parameterId.value());
        }
        final Object guid = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.parameterSourceGuid().invoke(source));
        final String guidValue = guidValue(resolver, guid);
        if (guidValue == null) {
            throw new IllegalStateException("Editor parameter GUID is unavailable for: " + parameterId.value());
        }
        return new ParameterTarget(parameter, source, guid, guidValue);
    }

    static Object resolveParameterGuid(
            final VerifiedMemberResolver resolver, final Object model, final ParameterId parameterId) {
        return resolveParameterGuidFromParameter(resolver, resolveParameter(resolver, model, parameterId), parameterId);
    }

    static Object resolveParameterGuidFromParameter(
            final VerifiedMemberResolver resolver, final Object parameter, final ParameterId parameterId) {
        final Object source = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.parameterSource().invoke(parameter));
        final Object guid = source == null
                ? null
                : NativeExtensionBridgeSupport.withHandles(
                        resolver, h -> h.parameterSourceGuid().invoke(source));
        if (guid == null) {
            throw new IllegalStateException("Editor parameter GUID is unavailable for: " + parameterId.value());
        }
        return guid;
    }

    static Map<String, ParameterId> indexParametersByGuid(final VerifiedMemberResolver resolver, final Object model) {
        final Map<String, ParameterId> map = new HashMap<>();
        final List<?> parameters = readParametersOrNull(resolver, model);
        if (parameters == null) {
            return map;
        }
        for (final Object parameter : parameters) {
            if (parameter == null
                    || !NativeExtensionBridgeSupport.withHandles(
                            resolver, h -> h.parameterClass().isInstance(parameter))) continue;
            final String id = idValue(
                    resolver,
                    NativeExtensionBridgeSupport.withHandles(
                            resolver, h -> h.parameterId().invoke(parameter)));
            final Object source = NativeExtensionBridgeSupport.withHandles(
                    resolver, h -> h.parameterSource().invoke(parameter));
            final String guid = source == null
                    ? null
                    : guidValue(
                            resolver,
                            NativeExtensionBridgeSupport.withHandles(
                                    resolver, h -> h.parameterSourceGuid().invoke(source)));
            if (id != null && guid != null) {
                map.put(guid, new ParameterId(id));
            }
        }
        return map;
    }

    static WarpDeformerMatch resolveWarpDeformer(
            final VerifiedMemberResolver resolver,
            final Object model,
            final DeformerId deformerId,
            final java.util.function.Function<
                            GeneratedEditorBridgeExtensionsCallSites,
                            dev.turboism.mapping.verification.resolver.VerifiedClassCheck>
                    requiredDeformerClass,
            final String notWarpMessage) {
        final Object rawDeformers =
                withHandles(resolver, h -> h.modelAllDeformers().invoke(model));
        if (!(rawDeformers instanceof List<?> deformers)) {
            throw new IllegalStateException("Editor model deformer list is unavailable.");
        }
        for (final Object deformer : deformers) {
            if (deformer == null) continue;
            final Object source = withHandles(resolver, h -> h.deformerSource().invoke(deformer));
            if (source == null) continue;
            final String id = idValue(
                    resolver,
                    withHandles(resolver, h -> h.parameterControllableSourceId().invoke(source)));
            if (!deformerId.value().equals(id)) continue;
            final boolean matchesDeformerClass = requiredDeformerClass == null
                    || withHandles(resolver, h -> requiredDeformerClass.apply(h).isInstance(deformer));
            if (!matchesDeformerClass
                    || !withHandles(resolver, h -> h.warpSourceClass().isInstance(source))) {
                throw new IllegalArgumentException(notWarpMessage);
            }
            return new WarpDeformerMatch(deformer, source);
        }
        throw new NoSuchElementException("Deformer not found: " + deformerId.value());
    }

    static AutoFaceWarpTarget resolveAutoFaceWarpTarget(
            final VerifiedMemberResolver resolver, final Object model, final DeformerId deformerId) {
        final WarpDeformerMatch warp = resolveWarpDeformer(
                resolver,
                model,
                deformerId,
                null,
                "Auto Facial Motion requires a warp deformer, but '"
                        + deformerId.value()
                        + "' is not a warp deformer.");
        final Object guid = withHandles(resolver, h -> h.deformerSourceGuid().invoke(warp.source()));
        if (guid == null) {
            throw new IllegalStateException("Editor deformer GUID is unavailable for: " + deformerId.value());
        }
        return new AutoFaceWarpTarget(deformerId, warp.source(), guid);
    }

    static Object resolveAutoFaceMotionSlot(final VerifiedMemberResolver resolver, final AutoFacePartSlot slot) {
        final Object nativeSlot =
                withHandles(resolver, h -> h.autoFaceMotionSlotValueOf().invokeStatic(slot.name()));
        if (nativeSlot == null
                || !withHandles(resolver, h -> h.autoFaceMotionSlotClass().isInstance(nativeSlot))) {
            throw new IllegalStateException("Native AutoFace motion slot is unavailable: " + slot);
        }
        return nativeSlot;
    }

    static boolean verifyAutoFaceMotionGenerated(
            final VerifiedMemberResolver resolver,
            final List<Object> assignedWarpSources,
            final ParameterId xParameterId,
            final ParameterId yParameterId) {
        if (assignedWarpSources.isEmpty()) {
            return false;
        }
        for (final Object warpSource : assignedWarpSources) {
            final Object grid = withHandles(
                    resolver, h -> h.parameterControllableKeyformGrid().invoke(warpSource));
            if (grid == null) {
                return false;
            }
            final Object rawBindings =
                    withHandles(resolver, h -> h.keyformGridBindings().invoke(grid));
            if (!(rawBindings instanceof List<?> bindings) || bindings.isEmpty()) {
                return false;
            }
            boolean hasX = false;
            boolean hasY = false;
            for (final Object binding : bindings) {
                if (binding == null) {
                    continue;
                }
                final String boundId = idValue(
                        resolver,
                        withHandles(resolver, h -> h.keyformBindingParameterId().invoke(binding)));
                if (xParameterId.value().equals(boundId) && hasNonEmptyKeys(resolver, binding)) {
                    hasX = true;
                }
                if (yParameterId.value().equals(boundId) && hasNonEmptyKeys(resolver, binding)) {
                    hasY = true;
                }
            }
            if (!hasX || !hasY) {
                return false;
            }
        }
        return true;
    }

    static void prepareAutoFaceMotionKeyframes(
            final VerifiedMemberResolver resolver,
            final Object modelSource,
            final Object model,
            final Object edit,
            final String transactionLabel,
            final List<AutoFaceWarpTarget> assignedTargets,
            final ParameterId xParameterId,
            final Object xParamGuid,
            final ParameterId yParameterId,
            final Object yParamGuid) {
        final Set<Object> seenSources = Collections.newSetFromMap(new IdentityHashMap<>());
        final List<PlannedKeyframePrebind> plans = new ArrayList<>();
        for (final AutoFaceWarpTarget target : assignedTargets) {
            if (!seenSources.add(target.source())) {
                continue;
            }
            final Object grid = withHandles(
                    resolver, h -> h.parameterControllableKeyformGrid().invoke(target.source()));
            if (grid == null) {
                throw new IllegalStateException("Editor deformer keyform grid is unavailable for: "
                        + target.deformerId().value());
            }
            final Object rawBindings =
                    withHandles(resolver, h -> h.keyformGridBindings().invoke(grid));
            final List<?> bindings = rawBindings instanceof List<?> list ? list : List.of();
            Object xBinding = null;
            Object yBinding = null;
            for (final Object binding : bindings) {
                if (binding == null) {
                    continue;
                }
                final String boundId = idValue(
                        resolver,
                        withHandles(resolver, h -> h.keyformBindingParameterId().invoke(binding)));
                final boolean matchesX = xParameterId.value().equals(boundId);
                final boolean matchesY = yParameterId.value().equals(boundId);
                if (!matchesX && !matchesY) {
                    throw new IllegalStateException("Warp deformer '"
                            + target.deformerId().value()
                            + "' is bound to parameter '"
                            + boundId
                            + "', which conflicts with Auto Facial Motion parameters ("
                            + xParameterId.value()
                            + ", "
                            + yParameterId.value()
                            + ").");
                }
                if (matchesX) {
                    xBinding = binding;
                }
                if (matchesY) {
                    yBinding = binding;
                }
            }
            final boolean xNeedsBind = xBinding == null || !hasRequiredAutoFaceMotionKeys(resolver, xBinding);
            final boolean yNeedsBind = yBinding == null || !hasRequiredAutoFaceMotionKeys(resolver, yBinding);
            if (xNeedsBind || yNeedsBind) {
                plans.add(new PlannedKeyframePrebind(
                        target, grid, xBinding != null, xNeedsBind, yBinding != null, yNeedsBind));
            }
        }
        if (plans.isEmpty()) {
            return;
        }
        final Object parameterSet =
                withHandles(resolver, h -> h.modelParameterSet().invoke(model));
        for (final PlannedKeyframePrebind plan : plans) {
            withHandles(resolver, h -> {
                final Object handler = h.parameterControllableSourceHandler()
                        .invoke(plan.target().source());
                if (handler == null) {
                    throw new IllegalStateException("Editor deformer handler is unavailable for: "
                            + plan.target().deformerId().value());
                }
                final Object allEditUndo =
                        h.parameterControllableHandlerCreateUndoForAllEdit().invoke(handler, transactionLabel);
                EditorAuthoringWrite.requireUndoAccepted(
                        h.undoAdd().invoke(edit, allEditUndo, Boolean.TRUE), transactionLabel);
                if (plan.xNeedsBind()) {
                    if (plan.xAlreadyBound()) {
                        if (parameterSet == null) {
                            throw new IllegalStateException("Editor model parameter set is unavailable.");
                        }
                        h.keyformGridRemoveAllKey().invoke(plan.grid(), parameterSet, xParamGuid);
                    }
                    for (final float key : REQUIRED_AUTO_FACE_MOTION_KEYS) {
                        h.keyformGridAddKey().invoke(plan.grid(), Float.valueOf(key), xParamGuid);
                    }
                }
                if (plan.yNeedsBind() && !xParameterId.equals(yParameterId)) {
                    if (plan.yAlreadyBound()) {
                        if (parameterSet == null) {
                            throw new IllegalStateException("Editor model parameter set is unavailable.");
                        }
                        h.keyformGridRemoveAllKey().invoke(plan.grid(), parameterSet, yParamGuid);
                    }
                    for (final float key : REQUIRED_AUTO_FACE_MOTION_KEYS) {
                        h.keyformGridAddKey().invoke(plan.grid(), Float.valueOf(key), yParamGuid);
                    }
                }
                return null;
            });
        }
        refreshModel(resolver, modelSource);
    }

    static void retargetAutoFaceEarEvaluatorsToFace(final VerifiedMemberResolver resolver, final Object generator) {
        final Object rawEvaluators = withHandles(
                resolver, h -> h.autoFaceMotionGeneratorEvaluatorsField().read(generator));
        if (!(rawEvaluators instanceof List<?> evaluators) || evaluators.isEmpty()) {
            return;
        }
        final Object leftEarSlot = resolveAutoFaceMotionSlot(resolver, AutoFacePartSlot.LEFT_EAR);
        final Object rightEarSlot = resolveAutoFaceMotionSlot(resolver, AutoFacePartSlot.RIGHT_EAR);
        final Object faceSlot = resolveAutoFaceMotionSlot(resolver, AutoFacePartSlot.FACE);
        withHandles(resolver, h -> {
            for (final Object evaluator : evaluators) {
                if (evaluator == null) {
                    continue;
                }
                final Object targetSlot = h.autoFaceMotionEvaluatorTargetSlot().invoke(evaluator);
                if (Objects.equals(targetSlot, leftEarSlot) || Objects.equals(targetSlot, rightEarSlot)) {
                    h.autoFaceMotionEvaluatorRetargetSlot().invoke(evaluator, faceSlot);
                }
            }
            return null;
        });
    }

    private static boolean hasRequiredAutoFaceMotionKeys(final VerifiedMemberResolver resolver, final Object binding) {
        final Object rawKeys = withHandles(resolver, h -> h.keyformBindingKeys().invoke(binding));
        if (rawKeys instanceof List<?> list) {
            if (list.size() != REQUIRED_AUTO_FACE_MOTION_KEYS.length) {
                return false;
            }
            for (int i = 0; i < REQUIRED_AUTO_FACE_MOTION_KEYS.length; i++) {
                if (!(list.get(i) instanceof Number number)
                        || number.floatValue() != REQUIRED_AUTO_FACE_MOTION_KEYS[i]) {
                    return false;
                }
            }
            return true;
        }
        if (rawKeys instanceof float[] floats) {
            if (floats.length != REQUIRED_AUTO_FACE_MOTION_KEYS.length) {
                return false;
            }
            for (int i = 0; i < REQUIRED_AUTO_FACE_MOTION_KEYS.length; i++) {
                if (floats[i] != REQUIRED_AUTO_FACE_MOTION_KEYS[i]) {
                    return false;
                }
            }
            return true;
        }
        if (rawKeys instanceof double[] doubles) {
            if (doubles.length != REQUIRED_AUTO_FACE_MOTION_KEYS.length) {
                return false;
            }
            for (int i = 0; i < REQUIRED_AUTO_FACE_MOTION_KEYS.length; i++) {
                if ((float) doubles[i] != REQUIRED_AUTO_FACE_MOTION_KEYS[i]) {
                    return false;
                }
            }
            return true;
        }
        if (rawKeys instanceof Object[] objects) {
            if (objects.length != REQUIRED_AUTO_FACE_MOTION_KEYS.length) {
                return false;
            }
            for (int i = 0; i < REQUIRED_AUTO_FACE_MOTION_KEYS.length; i++) {
                if (!(objects[i] instanceof Number number)
                        || number.floatValue() != REQUIRED_AUTO_FACE_MOTION_KEYS[i]) {
                    return false;
                }
            }
            return true;
        }
        return false;
    }

    private static boolean hasNonEmptyKeys(final VerifiedMemberResolver resolver, final Object binding) {
        final Object rawKeys = withHandles(resolver, h -> h.keyformBindingKeys().invoke(binding));
        if (rawKeys instanceof List<?> list) {
            return !list.isEmpty();
        }
        if (rawKeys instanceof float[] floats) {
            return floats.length > 0;
        }
        if (rawKeys instanceof double[] doubles) {
            return doubles.length > 0;
        }
        if (rawKeys instanceof Object[] objects) {
            return objects.length > 0;
        }
        return false;
    }

    private static Object resolveModelingDocument(final VerifiedMemberResolver resolver) {
        final Object app = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.appControllerInstance().invokeStatic());
        final Object document = app == null
                ? null
                : NativeExtensionBridgeSupport.withHandles(
                        resolver, h -> h.appControllerCurrentDocument().invoke(app));
        if (document == null
                || !NativeExtensionBridgeSupport.withHandles(
                        resolver, h -> h.modelingDocumentClass().isInstance(document))) {
            throw new IllegalStateException("The active Cubism document is not a modeling document.");
        }
        return document;
    }

    private static List<?> readParametersOrNull(final VerifiedMemberResolver resolver, final Object model) {
        final Object parameterSet = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.modelParameterSet().invoke(model));
        final Object rawParameters = parameterSet == null
                ? null
                : NativeExtensionBridgeSupport.withHandles(
                        resolver, h -> h.parameterSetParameters().invoke(parameterSet));
        return rawParameters instanceof List<?> parameters ? parameters : null;
    }

    record ExtensionMatch(Object extension, int index) {}

    record ModelingContext(Object completePack, Object editMode) {}

    record ParameterTarget(Object parameter, Object source, Object guid, String guidValue) {}

    record WarpDeformerMatch(Object deformer, Object source) {}

    record AutoFaceWarpTarget(DeformerId deformerId, Object source, Object guid) {}

    private record PlannedKeyframePrebind(
            AutoFaceWarpTarget target,
            Object grid,
            boolean xAlreadyBound,
            boolean xNeedsBind,
            boolean yAlreadyBound,
            boolean yNeedsBind) {}
}
