package dev.turboism.adapter.cubism.editor.bridge;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.transaction.AnimationBakeLifecycleEvents;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.animation.AnimationBakeLifecycleEvent;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.EffectParameterGroups;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Reads and replaces Cubism Eye Blink and Lip Sync parameter groups ({@code CEffectParameterGroups})
 * using verified selector contracts and native {@code SimpleUndo} admission.
 */
public final class NativeEffectParameterGroupsBridge {

    private static final String READ_LABEL = "Read Eye Blink and Lip Sync parameter groups";
    private static final String WRITE_LABEL = "Replace Eye Blink and Lip Sync parameter groups";
    private static final String OPERATION_ID = "cubism.model.effect-parameter-groups.replace";
    private static final String ACTION_NAME = "Turboism: Replace Eye Blink and Lip Sync Groups";
    private static final String REFUSAL_LABEL = "CubismModel.replaceEffectParameterGroups";

    private NativeEffectParameterGroupsBridge() {}

    /**
     * Performs read on the active editor adapter.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @return read result
     */
    public static EffectParameterGroups read(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object modelSource,
            final Object model) {
        return EditorHostThread.dispatch(READ_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            return readOnEdt(resolver, modelSource, model);
        });
    }

    /**
     * Performs replace on the active editor adapter.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param spec spec
     * @return replace result
     */
    public static EffectParameterGroups replace(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final EffectParameterGroups.DocumentSpec spec) {
        return replace(
                resolver,
                modelGuard,
                authoringRuntime,
                identity,
                modelSource,
                model,
                spec,
                AnimationBakeLifecycleEvents.NO_OP);
    }

    /**
     * Performs replace on the active editor adapter with four-phase {@link AnimationBakeLifecycleEvent}
     * publication and veto guarding.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param spec spec
     * @param bakeLifecycleEvents animation bake lifecycle event publisher
     * @return replace result
     */
    public static EffectParameterGroups replace(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final EffectParameterGroups.DocumentSpec spec,
            final AnimationBakeLifecycleEvents bakeLifecycleEvents) {
        Objects.requireNonNull(spec, "spec");
        final AnimationBakeLifecycleEvents events =
                bakeLifecycleEvents == null ? AnimationBakeLifecycleEvents.NO_OP : bakeLifecycleEvents;
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Eye Blink and Lip Sync parameter group writing requires a verified authoring transaction runtime.");
        }
        return EditorHostThread.dispatch(WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final Map<ParameterId, Object> idToGuid = indexParametersById(resolver, model);
            final List<Object> eyeBlinkGuids =
                    resolveGuids(spec.eyeBlinkParameterIds(), idToGuid, "eyeBlinkParameterIds");
            final List<Object> lipSyncGuids = resolveGuids(spec.lipSyncParameterIds(), idToGuid, "lipSyncParameterIds");
            final Object effectGroups = resolveEffectGroups(resolver, modelSource);
            final Object eyeBlinkType = NativeExtensionBridgeSupport.withHandles(
                    resolver, h -> h.effectParameterTypeEyeBlink().readStatic());
            final Object lipSyncType = NativeExtensionBridgeSupport.withHandles(
                    resolver, h -> h.effectParameterTypeLipsync().readStatic());
            final String subjectId = identity + ":effect-parameter-groups";

            return events.execute(
                    AnimationBakeLifecycleEvent.Kind.EFFECT_PARAMETER_GROUPS_REPLACE,
                    AnimationBakeLifecycleEvent.Mode.SYNC,
                    identity,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    () -> {
                        authoringRuntime
                                .authoringWriter()
                                .apply(EditorAuthoringWrite.of(OPERATION_ID, ACTION_NAME)
                                        .subject(subjectId)
                                        .refusalLabel(REFUSAL_LABEL)
                                        .admit((edit, transactionLabel) -> authoringRuntime.admitSimpleUndo(
                                                edit,
                                                transactionLabel,
                                                effectGroups,
                                                () -> NativeExtensionBridgeSupport.withHandles(
                                                        resolver,
                                                        h -> h.effectParameterGroupsUpdate()
                                                                .invoke(effectGroups))))
                                        .mutate(() -> {
                                            NativeExtensionBridgeSupport.withHandles(
                                                    resolver,
                                                    h -> h.effectParameterGroupsClear()
                                                            .invoke(effectGroups, eyeBlinkType));
                                            if (!eyeBlinkGuids.isEmpty()) {
                                                NativeExtensionBridgeSupport.withHandles(
                                                        resolver,
                                                        h -> h.effectParameterGroupsAddAll()
                                                                .invoke(effectGroups, eyeBlinkType, eyeBlinkGuids));
                                            }
                                            NativeExtensionBridgeSupport.withHandles(
                                                    resolver,
                                                    h -> h.effectParameterGroupsClear()
                                                            .invoke(effectGroups, lipSyncType));
                                            if (!lipSyncGuids.isEmpty()) {
                                                NativeExtensionBridgeSupport.withHandles(
                                                        resolver,
                                                        h -> h.effectParameterGroupsAddAll()
                                                                .invoke(effectGroups, lipSyncType, lipSyncGuids));
                                            }
                                            NativeExtensionBridgeSupport.withHandles(
                                                    resolver,
                                                    h -> h.effectParameterGroupsUpdate()
                                                            .invoke(effectGroups));
                                        })
                                        .verifyApplied(() -> {
                                            final EffectParameterGroups readback =
                                                    readOnEdt(resolver, modelSource, model);
                                            return readback.eyeBlinkParameterIds()
                                                            .equals(spec.eyeBlinkParameterIds())
                                                    && readback.lipSyncParameterIds()
                                                            .equals(spec.lipSyncParameterIds());
                                        })
                                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                                        .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, ACTION_NAME))
                                        .build());
                        return readOnEdt(resolver, modelSource, model);
                    },
                    result -> new AnimationBakeLifecycleEvents.BakeMetrics(
                            result.eyeBlinkParameterIds().size()
                                    + result.lipSyncParameterIds().size(),
                            0,
                            0));
        });
    }

    private static EffectParameterGroups readOnEdt(
            final VerifiedMemberResolver resolver, final Object modelSource, final Object model) {
        final Object effectGroups = resolveEffectGroups(resolver, modelSource);
        final Map<String, ParameterId> guidToId = indexParametersByGuid(resolver, model);
        final List<ParameterId> eyeBlink = readGroup(
                resolver,
                effectGroups,
                NativeExtensionBridgeSupport.withHandles(
                        resolver, h -> h.effectParameterTypeEyeBlink().readStatic()),
                guidToId);
        final List<ParameterId> lipSync = readGroup(
                resolver,
                effectGroups,
                NativeExtensionBridgeSupport.withHandles(
                        resolver, h -> h.effectParameterTypeLipsync().readStatic()),
                guidToId);
        return new Snapshot(eyeBlink, lipSync);
    }

    private static Object resolveEffectGroups(final VerifiedMemberResolver resolver, final Object modelSource) {
        final Object modelInfo = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.modelSourceModelInfo().invoke(modelSource));
        if (modelInfo == null) {
            throw new IllegalStateException("Editor model source has no CModelInfo.");
        }
        final Object effectGroups = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.modelInfoEffectParameterGroups().invoke(modelInfo));
        if (effectGroups == null
                || !NativeExtensionBridgeSupport.withHandles(
                        resolver, h -> h.effectParameterGroupsClass().isInstance(effectGroups))) {
            throw new IllegalStateException("Editor model info has no CEffectParameterGroups.");
        }
        return effectGroups;
    }

    private static List<ParameterId> readGroup(
            final VerifiedMemberResolver resolver,
            final Object effectGroups,
            final Object effectType,
            final Map<String, ParameterId> guidToId) {
        final Object raw = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.effectParameterGroupsGetGroup().invoke(effectGroups, effectType));
        if (!(raw instanceof List<?> guidList) || guidList.isEmpty()) {
            return List.of();
        }
        final List<ParameterId> result = new ArrayList<>(guidList.size());
        for (final Object guid : guidList) {
            if (guid == null) {
                continue;
            }
            final String guidStr = stringValue(NativeExtensionBridgeSupport.withHandles(
                    resolver, h -> h.guidValue().invoke(guid)));
            final ParameterId paramId = guidStr == null ? null : guidToId.get(guidStr);
            if (paramId != null && !result.contains(paramId)) {
                result.add(paramId);
            }
        }
        return List.copyOf(result);
    }

    private static List<Object> resolveGuids(
            final List<ParameterId> ids, final Map<ParameterId, Object> idToGuid, final String label) {
        final List<Object> guids = new ArrayList<>(ids.size());
        for (final ParameterId id : ids) {
            final Object guid = idToGuid.get(id);
            if (guid == null) {
                throw new IllegalArgumentException("Unknown parameter ID in " + label + ": " + id.value());
            }
            guids.add(guid);
        }
        return guids;
    }

    private static Map<String, ParameterId> indexParametersByGuid(
            final VerifiedMemberResolver resolver, final Object model) {
        final Map<String, ParameterId> result = new LinkedHashMap<>();
        final Object paramSet = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.modelParameterSet().invoke(model));
        final Object rawParams = paramSet == null
                ? null
                : NativeExtensionBridgeSupport.withHandles(
                        resolver, h -> h.parameterSetParameters().invoke(paramSet));
        if (!(rawParams instanceof List<?> params)) {
            return result;
        }
        for (final Object param : params) {
            if (param == null
                    || !NativeExtensionBridgeSupport.withHandles(
                            resolver, h -> h.parameterClass().isInstance(param))) {
                continue;
            }
            final Object idObj = NativeExtensionBridgeSupport.withHandles(
                    resolver, h -> h.parameterId().invoke(param));
            final String idStr = idObj == null
                    ? null
                    : stringValue(NativeExtensionBridgeSupport.withHandles(
                            resolver, h -> h.idValue().invoke(idObj)));
            final Object source = NativeExtensionBridgeSupport.withHandles(
                    resolver, h -> h.parameterSource().invoke(param));
            final Object guidObj = source == null
                    ? null
                    : NativeExtensionBridgeSupport.withHandles(
                            resolver, h -> h.parameterSourceGuid().invoke(source));
            final String guidStr = guidObj == null
                    ? null
                    : stringValue(NativeExtensionBridgeSupport.withHandles(
                            resolver, h -> h.guidValue().invoke(guidObj)));
            if (idStr != null && !idStr.isBlank() && guidStr != null && !guidStr.isBlank()) {
                result.put(guidStr, new ParameterId(idStr));
            }
        }
        return result;
    }

    private static Map<ParameterId, Object> indexParametersById(
            final VerifiedMemberResolver resolver, final Object model) {
        final Map<ParameterId, Object> result = new LinkedHashMap<>();
        final Object paramSet = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.modelParameterSet().invoke(model));
        final Object rawParams = paramSet == null
                ? null
                : NativeExtensionBridgeSupport.withHandles(
                        resolver, h -> h.parameterSetParameters().invoke(paramSet));
        if (!(rawParams instanceof List<?> params)) {
            return result;
        }
        for (final Object param : params) {
            if (param == null
                    || !NativeExtensionBridgeSupport.withHandles(
                            resolver, h -> h.parameterClass().isInstance(param))) {
                continue;
            }
            final Object idObj = NativeExtensionBridgeSupport.withHandles(
                    resolver, h -> h.parameterId().invoke(param));
            final String idStr = idObj == null
                    ? null
                    : stringValue(NativeExtensionBridgeSupport.withHandles(
                            resolver, h -> h.idValue().invoke(idObj)));
            final Object source = NativeExtensionBridgeSupport.withHandles(
                    resolver, h -> h.parameterSource().invoke(param));
            final Object guidObj = source == null
                    ? null
                    : NativeExtensionBridgeSupport.withHandles(
                            resolver, h -> h.parameterSourceGuid().invoke(source));
            if (idStr != null && !idStr.isBlank() && guidObj != null) {
                result.put(new ParameterId(idStr), guidObj);
            }
        }
        return result;
    }

    private static String stringValue(final Object value) {
        return value instanceof String s ? s : value == null ? null : value.toString();
    }

    private record Snapshot(List<ParameterId> eyeBlinkParameterIds, List<ParameterId> lipSyncParameterIds)
            implements EffectParameterGroups {}
}
