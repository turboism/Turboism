package dev.turboism.adapter.cubism.editor.physics;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.MethodHandleCache;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.PhysicsSettingsLifecycleEvent;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;

/**
 * Reads detailed Cubism physics groups and replaces the native {@code CPhysicsSettingsSourceSet}
 * on the Editor thread using verified model-source entry points.
 */
public final class NativePhysicsBridge {

    private static final String PHYSICS_SOURCE_CLASS = "com.live2d.cubism.doc.gameData.physics.CPhysicsSettingsSource";
    private static final String PHYSICS_INPUT_CLASS = "com.live2d.cubism.doc.gameData.physics.CPhysicsInput";
    private static final String PHYSICS_OUTPUT_CLASS = "com.live2d.cubism.doc.gameData.physics.CPhysicsOutput";
    private static final String PHYSICS_VERTEX_CLASS = "com.live2d.cubism.doc.gameData.physics.CPhysicsVertex";
    private static final String PHYSICS_SOURCE_TYPE_CLASS =
            "com.live2d.cubism.doc.gameData.physics.CPhysicsController$CPhysicsSourceType";
    private static final String PHYSICS_SETTING_ID_CLASS = "com.live2d.cubism.doc.model.id.CPhysicsSettingId";
    private static final String VECTOR2_CLASS = "com.live2d.graphics3d.type.GVector2";
    private static final String ARRAY_LIST_CLASS = "com.live2d.type.CArrayList";

    private static final String TYPE_X = "X";
    private static final String TYPE_Y = "Y";
    private static final String TYPE_ANGLE = "ANGLE";
    private static final String ENUM_X = "SRC_TO_X";
    private static final String ENUM_Y = "SRC_TO_Y";
    private static final String ENUM_ANGLE = "SRC_TO_G_ANGLE";
    private static final String WRITE_LABEL = "Replace physics settings";
    private static final String OPERATION_ID = "cubism.model.physics.replace";
    private static final String ACTION_NAME = "Turboism: Replace Physics Settings";
    private static final String REFUSAL_LABEL = "Model.replacePhysicsSettings";
    private static final float FLOAT_TOLERANCE = 1.0E-5F;

    private static final String ALIAS_PHYSICS_SET = "cubism.editor-model.model-source.physics-settings-source-set";
    private static final String ALIAS_PHYSICS_SET_CLASS = "cubism.editor-model.physics-settings-source-set.class";
    private static final String ALIAS_PHYSICS_SOURCES = "cubism.editor-model.physics-settings-source-set.sources";
    private static final String ALIAS_PHYSICS_SOURCE_ID = "cubism.editor-model.physics-settings-source.id";
    private static final String ALIAS_PHYSICS_SOURCE_NAME = "cubism.editor-model.physics-settings-source.name";
    private static final String ALIAS_PARAMETER_SET = "cubism.editor-model.model.parameter-set";
    private static final String ALIAS_PARAMETERS = "cubism.editor-model.parameter-set.parameters";
    private static final String ALIAS_PARAMETER_SOURCE = "cubism.editor-model.parameter.source";
    private static final String ALIAS_PARAMETER_ID = "cubism.editor-model.parameter.id";
    private static final String ALIAS_ID_VALUE = "cubism.editor-model.id.value";
    private static final String ALIAS_PARAM_GUID = "cubism.editor-model.parameter-source.guid";
    private static final String ALIAS_GUID_VALUE = "cubism.editor-model.guid.value";
    private static final String ALIAS_UPDATE_INSTANCES = "cubism.editor-model.model-source.update-instances";
    private static final String ALIAS_PHYSICS_INPUTS = "cubism.editor-model.physics-settings-source.inputs";
    private static final String ALIAS_PHYSICS_OUTPUTS = "cubism.editor-model.physics-settings-source.outputs";
    private static final String ALIAS_PHYSICS_VERTICES = "cubism.editor-model.physics-settings-source.vertices";

    private static final float DEFAULT_NORM_MIN = -10.0F;
    private static final float DEFAULT_NORM_VALUE = 0.0F;
    private static final float DEFAULT_NORM_MAX = 10.0F;
    private static final float DEFAULT_WEIGHT = 100.0F;
    private static final float DEFAULT_SCALE = 1.0F;
    private static final float DEFAULT_MOBILITY = 0.9F;
    private static final float DEFAULT_DELAY = 0.9F;
    private static final float DEFAULT_ACCELERATION = 1.0F;
    private static final float DEFAULT_RADIUS = 10.0F;
    private static final float MIN_RADIUS = 0.0F;
    private static final float MIN_SEGMENT_LENGTH = 1.0E-4F;
    private static final float ROOT_COORD = 0.0F;
    private static final float ROOT_MOBILITY = 0.0F;
    private static final float ROOT_DELAY = 0.0F;
    private static final float ROOT_ACCELERATION = 1.0F;
    private static final int DEFAULT_OUTPUT_VERTEX_INDEX = 1;

    private NativePhysicsBridge() {}

    /**
     * Reads normalized physics group details from a native Cubism physics settings source.
     *
     * @param resolver verified member resolver for the active Cubism host
     * @param rawSource native physics settings source object
     * @param paramByGuid lookup map from parameter GUID string to {@link ParameterId}
     * @return extracted {@link PhysicsGroupDetails}
     */
    public static PhysicsGroupDetails readDetails(
            final VerifiedMemberResolver resolver, final Object rawSource, final Map<String, ParameterId> paramByGuid) {
        try (GeneratedEditorPhysicsCallSites handles = GeneratedEditorPhysicsCallSites.bind(resolver)) {
            return readDetails(handles, rawSource, paramByGuid);
        }
    }

    private static PhysicsGroupDetails readDetails(
            final GeneratedEditorPhysicsCallSites handles,
            final Object rawSource,
            final Map<String, ParameterId> paramByGuid) {
        final boolean enabled = readBoolean(rawSource, "getEnable", true);
        final float normPosMin = readFloat(rawSource, "getNormalizedPositionValueMin", DEFAULT_NORM_MIN);
        final float normPosDef = readFloat(rawSource, "getNormalizedPositionDefaultValue", DEFAULT_NORM_VALUE);
        final float normPosMax = readFloat(rawSource, "getNormalizedPositionValueMax", DEFAULT_NORM_MAX);
        final float normAngMin = readFloat(rawSource, "getNormalizedAngleValueMin", DEFAULT_NORM_MIN);
        final float normAngDef = readFloat(rawSource, "getNormalizedAngleDefaultValue", DEFAULT_NORM_VALUE);
        final float normAngMax = readFloat(rawSource, "getNormalizedAngleValueMax", DEFAULT_NORM_MAX);

        final List<PhysicsSettings.InputBinding> inputs = new ArrayList<>();
        final Object rawInputs = handles.physicsSettingsSourceInputs().invoke(rawSource);
        if (rawInputs instanceof List<?> inputList) {
            for (final Object rawInput : inputList) {
                if (rawInput == null) continue;
                final ParameterId paramId = resolveParamId(handles, invoke(rawInput, "getSource"), paramByGuid);
                if (paramId == null) continue;
                final float[] tScale = readVector(invoke(rawInput, "getTranslationScale"));
                inputs.add(new PhysicsSettings.InputBinding(
                        paramId,
                        toTypeName(invoke(rawInput, "getType")),
                        readFloat(rawInput, "getWeight", DEFAULT_WEIGHT),
                        readBoolean(rawInput, "isReverse", false),
                        readFloat(rawInput, "getAngleScale", DEFAULT_SCALE),
                        tScale[0],
                        tScale[1]));
            }
        }

        final List<PhysicsSettings.OutputBinding> outputs = new ArrayList<>();
        final Object rawOutputs = handles.physicsSettingsSourceOutputs().invoke(rawSource);
        if (rawOutputs instanceof List<?> outputList) {
            for (final Object rawOutput : outputList) {
                if (rawOutput == null) continue;
                final ParameterId paramId = resolveParamId(handles, invoke(rawOutput, "getDestination"), paramByGuid);
                if (paramId == null) continue;
                final float[] tScale = readVector(invoke(rawOutput, "getTranslationScale"));
                final int vertexIndex = readInt(rawOutput, "getVertexIndex", DEFAULT_OUTPUT_VERTEX_INDEX);
                outputs.add(new PhysicsSettings.OutputBinding(
                        paramId,
                        vertexIndex,
                        toTypeName(invoke(rawOutput, "getType")),
                        readFloat(rawOutput, "getWeight", DEFAULT_WEIGHT),
                        readBoolean(rawOutput, "isReverse", false),
                        readFloat(rawOutput, "getAngleScale", DEFAULT_SCALE),
                        tScale[0],
                        tScale[1]));
            }
        }

        final List<PhysicsSettings.PendulumVertex> vertices = new ArrayList<>();
        final Object rawVertices = handles.physicsSettingsSourceVertices().invoke(rawSource);
        if (rawVertices instanceof List<?> vertexList) {
            for (final Object rawVertex : vertexList) {
                if (rawVertex == null) continue;
                final float[] pos = readVector(invoke(rawVertex, "getPosition"));
                vertices.add(new PhysicsSettings.PendulumVertex(
                        pos[0],
                        pos[1],
                        readFloat(rawVertex, "getMobility", DEFAULT_MOBILITY),
                        readFloat(rawVertex, "getDelay", DEFAULT_DELAY),
                        readFloat(rawVertex, "getAcceleration", DEFAULT_ACCELERATION),
                        Math.max(MIN_RADIUS, readFloat(rawVertex, "getRadius", DEFAULT_RADIUS))));
            }
        }

        return new PhysicsGroupDetails(
                enabled,
                normPosMin,
                normPosDef,
                normPosMax,
                normAngMin,
                normAngDef,
                normAngMax,
                List.copyOf(inputs),
                List.copyOf(outputs),
                List.copyOf(vertices));
    }

    /**
     * Replaces the native Cubism physics settings document inside an authoring transaction.
     *
     * @param resolver verified member resolver for the active Cubism host
     * @param modelGuard guard verifying the target model is still active
     * @param authoringRuntime physics authoring runtime providing undo/transaction support
     * @param identity logical model identity string
     * @param modelSource native model source object
     * @param model native model object
     * @param document target physics document specification
     */
    public static void replace(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final PhysicsSettings.DocumentSpec document) {
        replace(
                resolver,
                modelGuard,
                authoringRuntime,
                identity,
                modelSource,
                model,
                document,
                new PhysicsSettingsLifecycleEvents());
    }

    /**
     * Replaces the native Cubism physics settings document inside an authoring transaction and
     * publishes {@link PhysicsSettingsLifecycleEvent} states.
     *
     * @param resolver verified member resolver for the active Cubism host
     * @param modelGuard guard verifying the target model is still active
     * @param authoringRuntime physics authoring runtime providing undo/transaction support
     * @param identity logical model identity string
     * @param modelSource native model source object
     * @param model native model object
     * @param document target physics document specification
     * @param lifecycleEvents publisher for {@link PhysicsSettingsLifecycleEvent}
     */
    public static void replace(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final PhysicsSettings.DocumentSpec document,
            final PhysicsSettingsLifecycleEvents lifecycleEvents) {
        Objects.requireNonNull(document, "document");
        final PhysicsSettingsLifecycleEvents events =
                lifecycleEvents != null ? lifecycleEvents : new PhysicsSettingsLifecycleEvents();
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Physics settings editing requires a verified authoring transaction runtime.");
        }
        final int groupCount = document.groups().size();
        final int settingFps = document.settingFps();
        PhysicsSettingsWriteCoordinator.execute(
                events,
                PhysicsSettingsLifecycleEvent.Operation.REPLACE,
                identity,
                groupCount,
                settingFps,
                () -> EditorHostThread.dispatch(WRITE_LABEL, () -> {
                    modelGuard.requireCurrent(identity, model);
                    try (GeneratedEditorPhysicsCallSites handles = GeneratedEditorPhysicsCallSites.bind(resolver)) {
                        final Object settingsSet =
                                handles.modelSourcePhysicsSettingsSourceSet().invoke(modelSource);
                        if (settingsSet == null
                                || !handles.physicsSettingsSourceSetClass().isInstance(settingsSet)) {
                            throw new UnsupportedOperationException("Editor physics settings document is unavailable.");
                        }
                        final ClassLoader loader = settingsSet.getClass().getClassLoader();
                        final Map<String, Object> nativeParamGuids = nativeParameterGuidsById(handles, model);
                        final List<List<PhysicsSettings.PendulumVertex>> normalizedVerticesByGroup =
                                new ArrayList<>(document.groups().size());
                        for (final PhysicsSettings.GroupSpec group : document.groups()) {
                            normalizedVerticesByGroup.add(normalizePendulumVertices(group.vertices()));
                        }
                        validateParametersExist(document, normalizedVerticesByGroup, nativeParamGuids);

                        final Map<String, ParameterId> paramByGuid = parameterIdsByGuid(handles, model);
                        final PhysicsSetSnapshot before = captureSnapshot(handles, settingsSet);
                        if (matchesDocument(
                                handles, settingsSet, before, document, normalizedVerticesByGroup, paramByGuid)) {
                            return Boolean.FALSE;
                        }

                        final Class<?> vectorClass = loadClass(loader, VECTOR2_CLASS);
                        final Class<?> settingIdClass = loadClass(loader, PHYSICS_SETTING_ID_CLASS);
                        final Class<?> sourceClass = loadClass(loader, PHYSICS_SOURCE_CLASS);
                        final Class<?> inputClass = loadClass(loader, PHYSICS_INPUT_CLASS);
                        final Class<?> outputClass = loadClass(loader, PHYSICS_OUTPUT_CLASS);
                        final Class<?> vertexClass = loadClass(loader, PHYSICS_VERTEX_CLASS);
                        final Class<?> sourceTypeClass = loadClass(loader, PHYSICS_SOURCE_TYPE_CLASS);
                        final Class<?> arrayListClass = loadClass(loader, ARRAY_LIST_CLASS);
                        final String subjectId = identity + ":physics:settings";

                        authoringRuntime
                                .authoringWriter()
                                .apply(EditorAuthoringWrite.of(OPERATION_ID, ACTION_NAME)
                                        .subject(subjectId)
                                        .refusalLabel(REFUSAL_LABEL)
                                        .admit((edit, transactionLabel) -> authoringRuntime.admitSimpleUndo(
                                                edit,
                                                transactionLabel,
                                                settingsSet,
                                                () -> refreshPhysics(resolver, settingsSet, modelSource)))
                                        .mutate(() -> {
                                            invoke(
                                                    settingsSet,
                                                    "setGravity",
                                                    newVector(vectorClass, document.gravityX(), document.gravityY()));
                                            invoke(
                                                    settingsSet,
                                                    "setWind",
                                                    newVector(vectorClass, document.windX(), document.windY()));
                                            invokeTyped(
                                                    settingsSet,
                                                    "setSettingFPS",
                                                    new Class<?>[] {Integer.class},
                                                    document.settingFps());
                                            invoke(settingsSet, "clearSource");

                                            int index = 0;
                                            for (int groupIndex = 0;
                                                    groupIndex
                                                            < document.groups().size();
                                                    groupIndex++) {
                                                final PhysicsSettings.GroupSpec group =
                                                        document.groups().get(groupIndex);
                                                final List<PhysicsSettings.PendulumVertex> normalizedVertices =
                                                        normalizedVerticesByGroup.get(groupIndex);
                                                final Object settingId = newInstance(
                                                        settingIdClass, new Class<?>[] {String.class}, group.id());
                                                final Object nativeGroup = newInstance(
                                                        sourceClass, new Class<?>[] {settingIdClass}, settingId);
                                                invoke(nativeGroup, "setName", group.name());
                                                invokeTyped(
                                                        nativeGroup,
                                                        "setEnable",
                                                        new Class<?>[] {boolean.class},
                                                        group.enabled());
                                                invokeTyped(
                                                        nativeGroup,
                                                        "setNormalizedPositionValueMin",
                                                        new Class<?>[] {float.class},
                                                        group.normalizationPositionMin());
                                                invokeTyped(
                                                        nativeGroup,
                                                        "setNormalizedPositionDefaultValue",
                                                        new Class<?>[] {float.class},
                                                        group.normalizationPositionDefault());
                                                invokeTyped(
                                                        nativeGroup,
                                                        "setNormalizedPositionValueMax",
                                                        new Class<?>[] {float.class},
                                                        group.normalizationPositionMax());
                                                invokeTyped(
                                                        nativeGroup,
                                                        "setNormalizedAngleValueMin",
                                                        new Class<?>[] {float.class},
                                                        group.normalizationAngleMin());
                                                invokeTyped(
                                                        nativeGroup,
                                                        "setNormalizedAngleDefaultValue",
                                                        new Class<?>[] {float.class},
                                                        group.normalizationAngleDefault());
                                                invokeTyped(
                                                        nativeGroup,
                                                        "setNormalizedAngleValueMax",
                                                        new Class<?>[] {float.class},
                                                        group.normalizationAngleMax());

                                                // Reflectively constructed host ArrayList is populated as List<Object>.
                                                @SuppressWarnings("unchecked")
                                                final List<Object> nativeInputs =
                                                        (List<Object>) newInstance(arrayListClass, new Class<?>[0]);
                                                for (final PhysicsSettings.InputBinding in : group.inputs()) {
                                                    final Object item = newInstance(inputClass, new Class<?>[0]);
                                                    final Object guid = nativeParamGuids.get(
                                                            in.parameterId().value());
                                                    invoke(item, "setSource", guid);
                                                    invoke(
                                                            item,
                                                            "setType",
                                                            toSourceTypeEnum(sourceTypeClass, in.type()));
                                                    invokeTyped(
                                                            item,
                                                            "setWeight",
                                                            new Class<?>[] {float.class},
                                                            in.weight());
                                                    invokeTyped(
                                                            item,
                                                            "setReverse",
                                                            new Class<?>[] {boolean.class},
                                                            in.reverse());
                                                    invokeTyped(
                                                            item,
                                                            "setAngleScale",
                                                            new Class<?>[] {float.class},
                                                            in.angleScale());
                                                    invoke(
                                                            item,
                                                            "setTranslationScale",
                                                            newVector(
                                                                    vectorClass,
                                                                    in.translationScaleX(),
                                                                    in.translationScaleY()));
                                                    nativeInputs.add(item);
                                                }
                                                invokeTyped(
                                                        nativeGroup,
                                                        "setInputs",
                                                        new Class<?>[] {arrayListClass},
                                                        nativeInputs);

                                                // Reflectively constructed host ArrayList is populated as List<Object>.
                                                @SuppressWarnings("unchecked")
                                                final List<Object> nativeOutputs =
                                                        (List<Object>) newInstance(arrayListClass, new Class<?>[0]);
                                                for (final PhysicsSettings.OutputBinding out : group.outputs()) {
                                                    final Object item = newInstance(outputClass, new Class<?>[0]);
                                                    final Object guid = nativeParamGuids.get(
                                                            out.parameterId().value());
                                                    invoke(item, "setDestination", guid);
                                                    invokeTyped(
                                                            item,
                                                            "setVertexIndex",
                                                            new Class<?>[] {int.class},
                                                            out.vertexIndex());
                                                    invoke(
                                                            item,
                                                            "setType",
                                                            toSourceTypeEnum(sourceTypeClass, out.type()));
                                                    invokeTyped(
                                                            item,
                                                            "setWeight",
                                                            new Class<?>[] {float.class},
                                                            out.weight());
                                                    invokeTyped(
                                                            item,
                                                            "setReverse",
                                                            new Class<?>[] {boolean.class},
                                                            out.reverse());
                                                    invokeTyped(
                                                            item,
                                                            "setAngleScale",
                                                            new Class<?>[] {float.class},
                                                            out.angleScale());
                                                    invoke(
                                                            item,
                                                            "setTranslationScale",
                                                            newVector(
                                                                    vectorClass,
                                                                    out.translationScaleX(),
                                                                    out.translationScaleY()));
                                                    nativeOutputs.add(item);
                                                }
                                                invokeTyped(
                                                        nativeGroup,
                                                        "setOutputs",
                                                        new Class<?>[] {arrayListClass},
                                                        nativeOutputs);

                                                // Reflectively constructed host ArrayList is populated as List<Object>.
                                                @SuppressWarnings("unchecked")
                                                final List<Object> nativeVertices =
                                                        (List<Object>) newInstance(arrayListClass, new Class<?>[0]);
                                                for (final PhysicsSettings.PendulumVertex vertex : normalizedVertices) {
                                                    final Object item = newInstance(vertexClass, new Class<?>[0]);
                                                    invoke(
                                                            item,
                                                            "setPosition",
                                                            newVector(vectorClass, vertex.x(), vertex.y()));
                                                    invokeTyped(
                                                            item,
                                                            "setMobility",
                                                            new Class<?>[] {float.class},
                                                            vertex.mobility());
                                                    invokeTyped(
                                                            item,
                                                            "setDelay",
                                                            new Class<?>[] {float.class},
                                                            vertex.delay());
                                                    invokeTyped(
                                                            item,
                                                            "setAcceleration",
                                                            new Class<?>[] {float.class},
                                                            vertex.acceleration());
                                                    invokeTyped(
                                                            item,
                                                            "setRadius",
                                                            new Class<?>[] {float.class},
                                                            vertex.radius());
                                                    nativeVertices.add(item);
                                                }
                                                invokeTyped(
                                                        nativeGroup,
                                                        "setVertices",
                                                        new Class<?>[] {arrayListClass},
                                                        nativeVertices);

                                                // Syncs native pendulum positions from segment lengths without
                                                // appending an
                                                // extra
                                                // default vertex.
                                                invoke(nativeGroup, "updatePhysicsSettings");
                                                invokeTyped(
                                                        settingsSet,
                                                        "add",
                                                        new Class<?>[] {sourceClass, int.class},
                                                        nativeGroup,
                                                        index++);
                                            }
                                            refreshPhysics(resolver, settingsSet, modelSource);
                                        })
                                        .verifyApplied(() -> verifyReplaced(handles, settingsSet, document))
                                        .compensate(() -> restoreSnapshot(
                                                resolver, settingsSet, modelSource, vectorClass, sourceClass, before))
                                        .restored(() -> verifySnapshot(handles, settingsSet, before))
                                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                                        .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, ACTION_NAME))
                                        .build());
                        modelGuard.requireCurrent(identity, model);
                        return Boolean.TRUE;
                    }
                }),
                Boolean::booleanValue);
    }

    /**
     * Normalizes pendulum vertices so vertex zero anchors at the origin and every moving segment
     * carries a positive length matching Cubism's {@code adjustSimulator()} geometry.
     *
     * @param rawVertices input pendulum vertices
     * @return normalized list of pendulum vertices
     */
    public static List<PhysicsSettings.PendulumVertex> normalizePendulumVertices(
            final List<PhysicsSettings.PendulumVertex> rawVertices) {
        if (rawVertices == null || rawVertices.isEmpty()) {
            return List.of(
                    new PhysicsSettings.PendulumVertex(
                            ROOT_COORD, ROOT_COORD, ROOT_MOBILITY, ROOT_DELAY, ROOT_ACCELERATION, MIN_RADIUS),
                    new PhysicsSettings.PendulumVertex(
                            ROOT_COORD,
                            DEFAULT_RADIUS,
                            DEFAULT_MOBILITY,
                            DEFAULT_DELAY,
                            DEFAULT_ACCELERATION,
                            DEFAULT_RADIUS));
        }
        final List<PhysicsSettings.PendulumVertex> normalized = new ArrayList<>(rawVertices.size());
        final PhysicsSettings.PendulumVertex root = rawVertices.get(0);
        normalized.add(new PhysicsSettings.PendulumVertex(
                ROOT_COORD, ROOT_COORD, root.mobility(), root.delay(), root.acceleration(), MIN_RADIUS));
        float prevRawX = root.x();
        float prevRawY = root.y();
        float cumulativeY = ROOT_COORD;
        for (int i = 1; i < rawVertices.size(); i++) {
            final PhysicsSettings.PendulumVertex current = rawVertices.get(i);
            float segmentLength = current.radius();
            if (segmentLength <= MIN_SEGMENT_LENGTH) {
                final float dx = current.x() - prevRawX;
                final float dy = current.y() - prevRawY;
                final float derived = (float) Math.hypot(dx, dy);
                if (derived > MIN_SEGMENT_LENGTH) {
                    segmentLength = derived;
                } else {
                    throw new IllegalArgumentException(
                            "Pendulum segment " + i + " requires a positive length (radius > 0).");
                }
            }
            cumulativeY += segmentLength;
            normalized.add(new PhysicsSettings.PendulumVertex(
                    ROOT_COORD,
                    cumulativeY,
                    current.mobility(),
                    current.delay(),
                    current.acceleration(),
                    segmentLength));
            prevRawX = current.x();
            prevRawY = current.y();
        }
        return List.copyOf(normalized);
    }

    private static Map<String, Object> nativeParameterGuidsById(
            final GeneratedEditorPhysicsCallSites handles, final Object model) {
        final Map<String, Object> byId = new LinkedHashMap<>();
        final Object parameterSet = handles.modelParameterSet().invoke(model);
        final Object rawList = handles.parameterSetParameters().invoke(parameterSet);
        if (!(rawList instanceof List<?> params)) {
            throw new UnsupportedOperationException("Editor parameter collection is unavailable.");
        }
        for (final Object parameter : params) {
            final Object paramSource = handles.parameterSource().invoke(parameter);
            final Object rawId = handles.parameterId().invoke(parameter);
            final Object idVal = handles.idValue().invoke(rawId);
            final Object guid = handles.parameterSourceGuid().invoke(paramSource);
            if (idVal instanceof String id && !id.isBlank() && guid != null) {
                byId.putIfAbsent(id, guid);
            }
        }
        return byId;
    }

    /**
     * Validates that all parameter references in the physics document exist in the target model.
     *
     * @param document physics document specification
     * @param normalizedVerticesByGroup normalized pendulum vertices per physics group
     * @param nativeParamGuids map of native parameter IDs to native GUID objects
     */
    public static void validateParametersExist(
            final PhysicsSettings.DocumentSpec document,
            final List<List<PhysicsSettings.PendulumVertex>> normalizedVerticesByGroup,
            final Map<String, Object> nativeParamGuids) {
        for (int groupIndex = 0; groupIndex < document.groups().size(); groupIndex++) {
            final PhysicsSettings.GroupSpec group = document.groups().get(groupIndex);
            final List<PhysicsSettings.PendulumVertex> normalizedVertices = normalizedVerticesByGroup.get(groupIndex);
            for (final PhysicsSettings.InputBinding in : group.inputs()) {
                if (!nativeParamGuids.containsKey(in.parameterId().value())) {
                    throw new NoSuchElementException("Unknown physics input parameter: "
                            + in.parameterId().value());
                }
            }
            for (final PhysicsSettings.OutputBinding out : group.outputs()) {
                if (!nativeParamGuids.containsKey(out.parameterId().value())) {
                    throw new NoSuchElementException("Unknown physics output parameter: "
                            + out.parameterId().value());
                }
                if (out.vertexIndex() < 0 || out.vertexIndex() >= normalizedVertices.size()) {
                    throw new IllegalArgumentException(
                            "Physics output vertexIndex " + out.vertexIndex() + " exceeds group vertex count.");
                }
            }
        }
    }

    private static void refreshPhysics(
            final VerifiedMemberResolver resolver, final Object settingsSet, final Object modelSource) {
        invoke(settingsSet, "setup", modelSource);
        try (GeneratedEditorPhysicsCallSites handles = GeneratedEditorPhysicsCallSites.bind(resolver)) {
            handles.modelSourceUpdateInstances().invoke(modelSource);
        }
        NativePhysicsWindowController.refreshOpenPhysicsPanel();
    }

    private static Map<String, ParameterId> parameterIdsByGuid(
            final GeneratedEditorPhysicsCallSites handles, final Object model) {
        final Map<String, ParameterId> byGuid = new LinkedHashMap<>();
        final Object parameterSet = handles.modelParameterSet().invoke(model);
        final Object rawList = handles.parameterSetParameters().invoke(parameterSet);
        if (!(rawList instanceof List<?> params)) {
            return byGuid;
        }
        for (final Object parameter : params) {
            final Object paramSource = handles.parameterSource().invoke(parameter);
            final Object rawId = handles.parameterId().invoke(parameter);
            final Object idVal = handles.idValue().invoke(rawId);
            final Object guid = handles.parameterSourceGuid().invoke(paramSource);
            final Object guidVal = guid == null ? null : handles.guidValue().invoke(guid);
            if (idVal instanceof String id && !id.isBlank() && guidVal instanceof String guidText) {
                byGuid.putIfAbsent(guidText, new ParameterId(id));
            }
        }
        return byGuid;
    }

    private static PhysicsSetSnapshot captureSnapshot(
            final GeneratedEditorPhysicsCallSites handles, final Object settingsSet) {
        final float[] gravity = readVector(invoke(settingsSet, "getGravity"));
        final float[] wind = readVector(invoke(settingsSet, "getWind"));
        final Object rawFps = invoke(settingsSet, "getSettingFPS");
        final int fps = rawFps instanceof Number number ? number.intValue() : 0;
        final List<Object> sources = readNativeSources(handles, settingsSet);
        return new PhysicsSetSnapshot(gravity[0], gravity[1], wind[0], wind[1], fps, List.copyOf(sources));
    }

    private static List<Object> readNativeSources(
            final GeneratedEditorPhysicsCallSites handles, final Object settingsSet) {
        final Object raw = handles.physicsSettingsSourceSetSources().invoke(settingsSet);
        if (raw instanceof List<?> list) {
            return new ArrayList<>(list);
        }
        return List.of();
    }

    private static boolean matchesDocument(
            final GeneratedEditorPhysicsCallSites handles,
            final Object settingsSet,
            final PhysicsSetSnapshot before,
            final PhysicsSettings.DocumentSpec document,
            final List<List<PhysicsSettings.PendulumVertex>> normalizedVerticesByGroup,
            final Map<String, ParameterId> paramByGuid) {
        if (!sameFloat(before.gravityX(), document.gravityX())
                || !sameFloat(before.gravityY(), document.gravityY())
                || !sameFloat(before.windX(), document.windX())
                || !sameFloat(before.windY(), document.windY())
                || before.settingFps() != document.settingFps()
                || before.sources().size() != document.groups().size()) {
            return false;
        }
        for (int index = 0; index < before.sources().size(); index++) {
            final Object rawSource = before.sources().get(index);
            final PhysicsSettings.GroupSpec group = document.groups().get(index);
            final Object rawId = handles.physicsSettingsSourceId().invoke(rawSource);
            final Object idVal = rawId == null ? null : handles.idValue().invoke(rawId);
            final Object nameVal = handles.physicsSettingsSourceName().invoke(rawSource);
            if (!Objects.equals(group.id(), idVal) || !Objects.equals(group.name(), nameVal)) {
                return false;
            }
            final PhysicsGroupDetails existing = readDetails(handles, rawSource, paramByGuid);
            if (existing.enabled() != group.enabled()
                    || !sameFloat(existing.normPosMin(), group.normalizationPositionMin())
                    || !sameFloat(existing.normPosDefault(), group.normalizationPositionDefault())
                    || !sameFloat(existing.normPosMax(), group.normalizationPositionMax())
                    || !sameFloat(existing.normAngleMin(), group.normalizationAngleMin())
                    || !sameFloat(existing.normAngleDefault(), group.normalizationAngleDefault())
                    || !sameFloat(existing.normAngleMax(), group.normalizationAngleMax())
                    || !existing.inputs().equals(group.inputs())
                    || !existing.outputs().equals(group.outputs())
                    || !sameVertices(existing.vertices(), normalizedVerticesByGroup.get(index))) {
                return false;
            }
        }
        return true;
    }

    private static boolean sameVertices(
            final List<PhysicsSettings.PendulumVertex> left, final List<PhysicsSettings.PendulumVertex> right) {
        if (left.size() != right.size()) return false;
        for (int i = 0; i < left.size(); i++) {
            final PhysicsSettings.PendulumVertex a = left.get(i);
            final PhysicsSettings.PendulumVertex b = right.get(i);
            if (!sameFloat(a.x(), b.x())
                    || !sameFloat(a.y(), b.y())
                    || !sameFloat(a.mobility(), b.mobility())
                    || !sameFloat(a.delay(), b.delay())
                    || !sameFloat(a.acceleration(), b.acceleration())
                    || !sameFloat(a.radius(), b.radius())) {
                return false;
            }
        }
        return true;
    }

    private static boolean verifyReplaced(
            final GeneratedEditorPhysicsCallSites handles,
            final Object settingsSet,
            final PhysicsSettings.DocumentSpec document) {
        final float[] gravity = readVector(invoke(settingsSet, "getGravity"));
        final float[] wind = readVector(invoke(settingsSet, "getWind"));
        final Object rawFps = invoke(settingsSet, "getSettingFPS");
        final int fps = rawFps instanceof Number number ? number.intValue() : -1;
        return sameFloat(gravity[0], document.gravityX())
                && sameFloat(gravity[1], document.gravityY())
                && sameFloat(wind[0], document.windX())
                && sameFloat(wind[1], document.windY())
                && fps == document.settingFps()
                && readNativeSources(handles, settingsSet).size()
                        == document.groups().size();
    }

    private static void restoreSnapshot(
            final VerifiedMemberResolver resolver,
            final Object settingsSet,
            final Object modelSource,
            final Class<?> vectorClass,
            final Class<?> sourceClass,
            final PhysicsSetSnapshot snapshot) {
        invoke(settingsSet, "setGravity", newVector(vectorClass, snapshot.gravityX(), snapshot.gravityY()));
        invoke(settingsSet, "setWind", newVector(vectorClass, snapshot.windX(), snapshot.windY()));
        invokeTyped(settingsSet, "setSettingFPS", new Class<?>[] {Integer.class}, snapshot.settingFps());
        invoke(settingsSet, "clearSource");
        int index = 0;
        for (final Object rawSource : snapshot.sources()) {
            invokeTyped(settingsSet, "add", new Class<?>[] {sourceClass, int.class}, rawSource, index++);
        }
        refreshPhysics(resolver, settingsSet, modelSource);
    }

    private static boolean verifySnapshot(
            final GeneratedEditorPhysicsCallSites handles,
            final Object settingsSet,
            final PhysicsSetSnapshot snapshot) {
        final float[] gravity = readVector(invoke(settingsSet, "getGravity"));
        final float[] wind = readVector(invoke(settingsSet, "getWind"));
        final Object rawFps = invoke(settingsSet, "getSettingFPS");
        final int fps = rawFps instanceof Number number ? number.intValue() : -1;
        return sameFloat(gravity[0], snapshot.gravityX())
                && sameFloat(gravity[1], snapshot.gravityY())
                && sameFloat(wind[0], snapshot.windX())
                && sameFloat(wind[1], snapshot.windY())
                && fps == snapshot.settingFps()
                && readNativeSources(handles, settingsSet).size()
                        == snapshot.sources().size();
    }

    private static boolean sameFloat(final float left, final float right) {
        return Math.abs(left - right) <= FLOAT_TOLERANCE;
    }

    private record PhysicsSetSnapshot(
            float gravityX, float gravityY, float windX, float windY, int settingFps, List<Object> sources) {}

    private static ParameterId resolveParamId(
            final GeneratedEditorPhysicsCallSites handles,
            final Object rawGuid,
            final Map<String, ParameterId> paramByGuid) {
        if (rawGuid == null) return null;
        final Object raw = handles.guidValue().invoke(rawGuid);
        return raw instanceof String guid ? paramByGuid.get(guid) : null;
    }

    private static String toTypeName(final Object enumVal) {
        if (!(enumVal instanceof Enum<?> value)) return TYPE_X;
        return switch (value.name()) {
            case ENUM_Y -> TYPE_Y;
            case ENUM_ANGLE -> TYPE_ANGLE;
            default -> TYPE_X;
        };
    }

    private static Object toSourceTypeEnum(final Class<?> enumClass, final String type) {
        final String normalized = type.strip().toUpperCase(Locale.ROOT);
        final String enumName =
                switch (normalized) {
                    case TYPE_X, ENUM_X -> ENUM_X;
                    case TYPE_Y, ENUM_Y -> ENUM_Y;
                    case TYPE_ANGLE, ENUM_ANGLE -> ENUM_ANGLE;
                    default -> throw new IllegalArgumentException("Unsupported physics source type: " + type);
                };
        // Host enum class is resolved reflectively for Enum.valueOf lookup.
        @SuppressWarnings({"rawtypes", "unchecked"})
        final Object result = Enum.valueOf((Class<? extends Enum>) enumClass, enumName);
        return result;
    }

    private static Object newVector(final Class<?> vectorClass, final float x, final float y) {
        return newInstance(vectorClass, new Class<?>[] {float.class, float.class}, x, y);
    }

    private static float[] readVector(final Object vec) {
        if (vec == null) return new float[] {0.0F, 0.0F};
        return new float[] {readFloat(vec, "getX", 0.0F), readFloat(vec, "getY", 0.0F)};
    }

    private static float readFloat(final Object target, final String getter, final float fallback) {
        final Object val = invoke(target, getter);
        return val instanceof Number n && Float.isFinite(n.floatValue()) ? n.floatValue() : fallback;
    }

    private static int readInt(final Object target, final String getter, final int fallback) {
        final Object val = invoke(target, getter);
        return val instanceof Number n ? n.intValue() : fallback;
    }

    private static boolean readBoolean(final Object target, final String getter, final boolean fallback) {
        final Object val = invoke(target, getter);
        return val instanceof Boolean b ? b : fallback;
    }

    private static Class<?> loadClass(final ClassLoader loader, final String name) {
        try {
            return HostClassCache.load(loader, name, false);
        } catch (ClassNotFoundException failure) {
            throw new UnsupportedOperationException("Cubism physics class unavailable: " + name, failure);
        }
    }

    private static Object newInstance(final Class<?> type, final Class<?>[] parameterTypes, final Object... arguments) {
        try {
            final Constructor<?> ctor = HostHandleBinder.declaredConstructorMember(type, parameterTypes);
            return HostHandleBinder.newInstance(ctor, arguments);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Failed to instantiate Cubism physics object: " + type.getName(), failure);
        }
    }

    private static Object invoke(final Object receiver, final String methodName, final Object... args) {
        final Class<?>[] types = new Class<?>[args.length];
        for (int i = 0; i < args.length; i++) {
            types[i] = args[i].getClass();
        }
        return invokeTyped(receiver, methodName, types, args);
    }

    private static Object invokeTyped(
            final Object receiver, final String methodName, final Class<?>[] types, final Object... args) {
        try {
            return HostHandleBinder.invokeMethod(
                    MethodHandleCache.method(receiver.getClass(), methodName, types), receiver, args);
        } catch (NoSuchMethodException | IllegalAccessException failure) {
            throw new UnsupportedOperationException(
                    "Cubism physics method unavailable: " + receiver.getClass().getSimpleName() + "." + methodName,
                    failure);
        } catch (InvocationTargetException failure) {
            if (failure.getCause() instanceof RuntimeException runtime) throw runtime;
            throw new IllegalStateException("Cubism physics invocation failed: " + methodName, failure.getCause());
        }
    }

    /**
     * Immutable snapshot of normalized physics group settings, bindings, and pendulum vertices.
     *
     * @param enabled whether the physics group is enabled
     * @param normPosMin minimum normalized position value
     * @param normPosDefault default normalized position value
     * @param normPosMax maximum normalized position value
     * @param normAngleMin minimum normalized angle value
     * @param normAngleDefault default normalized angle value
     * @param normAngleMax maximum normalized angle value
     * @param inputs physics input parameter bindings
     * @param outputs physics output parameter bindings
     * @param vertices pendulum chain vertices
     */
    public record PhysicsGroupDetails(
            boolean enabled,
            float normPosMin,
            float normPosDefault,
            float normPosMax,
            float normAngleMin,
            float normAngleDefault,
            float normAngleMax,
            List<PhysicsSettings.InputBinding> inputs,
            List<PhysicsSettings.OutputBinding> outputs,
            List<PhysicsSettings.PendulumVertex> vertices) {}
}
