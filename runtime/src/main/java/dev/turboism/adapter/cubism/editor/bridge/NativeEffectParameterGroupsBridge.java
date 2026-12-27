package dev.turboism.adapter.cubism.editor.bridge;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.EffectParameterGroups;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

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

    private static final String ALIAS_MODEL_INFO = "cubism.editor-model.model-source.model-info";
    private static final String ALIAS_EFFECT_GROUPS = "cubism.editor-model.model-info.effect-parameter-groups";
    private static final String ALIAS_EFFECT_GROUPS_CLASS = "cubism.editor-model.effect-parameter-groups.class";
    private static final String ALIAS_GET_GROUP = "cubism.editor-model.effect-parameter-groups.get-group";
    private static final String ALIAS_ADD_ALL = "cubism.editor-model.effect-parameter-groups.add-all";
    private static final String ALIAS_CLEAR = "cubism.editor-model.effect-parameter-groups.clear";
    private static final String ALIAS_UPDATE = "cubism.editor-model.effect-parameter-groups.update";
    private static final String ALIAS_TYPE_EYE_BLINK = "cubism.editor-model.effect-parameter-type.eye-blink";
    private static final String ALIAS_TYPE_LIPSYNC = "cubism.editor-model.effect-parameter-type.lipsync";

    private static final String ALIAS_PARAMETER_SET = "cubism.editor-model.model.parameter-set";
    private static final String ALIAS_PARAMETERS = "cubism.editor-model.parameter-set.parameters";
    private static final String ALIAS_PARAMETER_CLASS = "cubism.editor-model.parameter.class";
    private static final String ALIAS_PARAMETER_SOURCE = "cubism.editor-model.parameter.source";
    private static final String ALIAS_PARAMETER_ID = "cubism.editor-model.parameter.id";
    private static final String ALIAS_PARAM_GUID = "cubism.editor-model.parameter-source.guid";
    private static final String ALIAS_ID_VALUE = "cubism.editor-model.id.value";
    private static final String ALIAS_GUID_VALUE = "cubism.editor-model.guid.value";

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
        Objects.requireNonNull(spec, "spec");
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
            final Object eyeBlinkType = resolver.readStaticField(ALIAS_TYPE_EYE_BLINK);
            final Object lipSyncType = resolver.readStaticField(ALIAS_TYPE_LIPSYNC);
            final String subjectId = identity + ":effect-parameter-groups";

            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(OPERATION_ID, ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(REFUSAL_LABEL)
                            .admit((edit, transactionLabel) -> authoringRuntime.admitSimpleUndo(
                                    edit,
                                    transactionLabel,
                                    effectGroups,
                                    () -> resolver.invoke(ALIAS_UPDATE, effectGroups)))
                            .mutate(() -> {
                                resolver.invoke(ALIAS_CLEAR, effectGroups, eyeBlinkType);
                                if (!eyeBlinkGuids.isEmpty()) {
                                    resolver.invoke(ALIAS_ADD_ALL, effectGroups, eyeBlinkType, eyeBlinkGuids);
                                }
                                resolver.invoke(ALIAS_CLEAR, effectGroups, lipSyncType);
                                if (!lipSyncGuids.isEmpty()) {
                                    resolver.invoke(ALIAS_ADD_ALL, effectGroups, lipSyncType, lipSyncGuids);
                                }
                                resolver.invoke(ALIAS_UPDATE, effectGroups);
                            })
                            .verifyApplied(() -> {
                                final EffectParameterGroups readback = readOnEdt(resolver, modelSource, model);
                                return readback.eyeBlinkParameterIds().equals(spec.eyeBlinkParameterIds())
                                        && readback.lipSyncParameterIds().equals(spec.lipSyncParameterIds());
                            })
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, ACTION_NAME))
                            .build());
            return readOnEdt(resolver, modelSource, model);
        });
    }

    private static EffectParameterGroups readOnEdt(
            final VerifiedMemberResolver resolver, final Object modelSource, final Object model) {
        final Object effectGroups = resolveEffectGroups(resolver, modelSource);
        final Map<String, ParameterId> guidToId = indexParametersByGuid(resolver, model);
        final List<ParameterId> eyeBlink =
                readGroup(resolver, effectGroups, resolver.readStaticField(ALIAS_TYPE_EYE_BLINK), guidToId);
        final List<ParameterId> lipSync =
                readGroup(resolver, effectGroups, resolver.readStaticField(ALIAS_TYPE_LIPSYNC), guidToId);
        return new Snapshot(eyeBlink, lipSync);
    }

    private static Object resolveEffectGroups(final VerifiedMemberResolver resolver, final Object modelSource) {
        final Object modelInfo = resolver.invoke(ALIAS_MODEL_INFO, modelSource);
        if (modelInfo == null) {
            throw new IllegalStateException("Editor model source has no CModelInfo.");
        }
        final Object effectGroups = resolver.invoke(ALIAS_EFFECT_GROUPS, modelInfo);
        if (effectGroups == null || !resolver.isInstance(ALIAS_EFFECT_GROUPS_CLASS, effectGroups)) {
            throw new IllegalStateException("Editor model info has no CEffectParameterGroups.");
        }
        return effectGroups;
    }

    private static List<ParameterId> readGroup(
            final VerifiedMemberResolver resolver,
            final Object effectGroups,
            final Object effectType,
            final Map<String, ParameterId> guidToId) {
        final Object raw = resolver.invoke(ALIAS_GET_GROUP, effectGroups, effectType);
        if (!(raw instanceof List<?> guidList) || guidList.isEmpty()) {
            return List.of();
        }
        final List<ParameterId> result = new ArrayList<>(guidList.size());
        for (final Object guid : guidList) {
            if (guid == null) {
                continue;
            }
            final String guidStr = stringValue(resolver.invoke(ALIAS_GUID_VALUE, guid));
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
        final Object paramSet = resolver.invoke(ALIAS_PARAMETER_SET, model);
        final Object rawParams = paramSet == null ? null : resolver.invoke(ALIAS_PARAMETERS, paramSet);
        if (!(rawParams instanceof List<?> params)) {
            return result;
        }
        for (final Object param : params) {
            if (param == null || !resolver.isInstance(ALIAS_PARAMETER_CLASS, param)) {
                continue;
            }
            final Object idObj = resolver.invoke(ALIAS_PARAMETER_ID, param);
            final String idStr = idObj == null ? null : stringValue(resolver.invoke(ALIAS_ID_VALUE, idObj));
            final Object source = resolver.invoke(ALIAS_PARAMETER_SOURCE, param);
            final Object guidObj = source == null ? null : resolver.invoke(ALIAS_PARAM_GUID, source);
            final String guidStr = guidObj == null ? null : stringValue(resolver.invoke(ALIAS_GUID_VALUE, guidObj));
            if (idStr != null && !idStr.isBlank() && guidStr != null && !guidStr.isBlank()) {
                result.put(guidStr, new ParameterId(idStr));
            }
        }
        return result;
    }

    private static Map<ParameterId, Object> indexParametersById(
            final VerifiedMemberResolver resolver, final Object model) {
        final Map<ParameterId, Object> result = new LinkedHashMap<>();
        final Object paramSet = resolver.invoke(ALIAS_PARAMETER_SET, model);
        final Object rawParams = paramSet == null ? null : resolver.invoke(ALIAS_PARAMETERS, paramSet);
        if (!(rawParams instanceof List<?> params)) {
            return result;
        }
        for (final Object param : params) {
            if (param == null || !resolver.isInstance(ALIAS_PARAMETER_CLASS, param)) {
                continue;
            }
            final Object idObj = resolver.invoke(ALIAS_PARAMETER_ID, param);
            final String idStr = idObj == null ? null : stringValue(resolver.invoke(ALIAS_ID_VALUE, idObj));
            final Object source = resolver.invoke(ALIAS_PARAMETER_SOURCE, param);
            final Object guidObj = source == null ? null : resolver.invoke(ALIAS_PARAM_GUID, source);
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
