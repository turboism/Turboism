package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.core.reflect.MethodHandleCache;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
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
final class NativePhysicsBridge {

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

    private static final String ALIAS_PHYSICS_SET = "cubism.editor-model.model-source.physics-settings-source-set";
    private static final String ALIAS_PHYSICS_SET_CLASS = "cubism.editor-model.physics-settings-source-set.class";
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

    static PhysicsGroupDetails readDetails(
            final VerifiedMemberResolver resolver, final Object rawSource, final Map<String, ParameterId> paramByGuid) {
        final boolean enabled = readBoolean(rawSource, "getEnable", true);
        final float normPosMin = readFloat(rawSource, "getNormalizedPositionValueMin", DEFAULT_NORM_MIN);
        final float normPosDef = readFloat(rawSource, "getNormalizedPositionDefaultValue", DEFAULT_NORM_VALUE);
        final float normPosMax = readFloat(rawSource, "getNormalizedPositionValueMax", DEFAULT_NORM_MAX);
        final float normAngMin = readFloat(rawSource, "getNormalizedAngleValueMin", DEFAULT_NORM_MIN);
        final float normAngDef = readFloat(rawSource, "getNormalizedAngleDefaultValue", DEFAULT_NORM_VALUE);
        final float normAngMax = readFloat(rawSource, "getNormalizedAngleValueMax", DEFAULT_NORM_MAX);

        final List<PhysicsSettings.InputBinding> inputs = new ArrayList<>();
        final Object rawInputs = resolver.invoke(ALIAS_PHYSICS_INPUTS, rawSource);
        if (rawInputs instanceof List<?> inputList) {
            for (final Object rawInput : inputList) {
                if (rawInput == null) continue;
                final ParameterId paramId = resolveParamId(resolver, invoke(rawInput, "getSource"), paramByGuid);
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
        final Object rawOutputs = resolver.invoke(ALIAS_PHYSICS_OUTPUTS, rawSource);
        if (rawOutputs instanceof List<?> outputList) {
            for (final Object rawOutput : outputList) {
                if (rawOutput == null) continue;
                final ParameterId paramId = resolveParamId(resolver, invoke(rawOutput, "getDestination"), paramByGuid);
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
        final Object rawVertices = resolver.invoke(ALIAS_PHYSICS_VERTICES, rawSource);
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

    static void replace(
            final VerifiedMemberResolver resolver,
            final EditorParameterCombinedAccess.ModelGuard modelGuard,
            final String identity,
            final Object modelSource,
            final Object model,
            final PhysicsSettings.DocumentSpec document) {
        Objects.requireNonNull(document, "document");
        EditorHostThread.dispatch(WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final Object settingsSet = resolver.invoke(ALIAS_PHYSICS_SET, modelSource);
            if (settingsSet == null || !resolver.isInstance(ALIAS_PHYSICS_SET_CLASS, settingsSet)) {
                throw new UnsupportedOperationException("Editor physics settings document is unavailable.");
            }
            final ClassLoader loader = settingsSet.getClass().getClassLoader();
            final Map<String, Object> nativeParamGuids = nativeParameterGuidsById(resolver, model);
            validateParametersExist(document, nativeParamGuids);

            final Class<?> vectorClass = loadClass(loader, VECTOR2_CLASS);
            final Class<?> settingIdClass = loadClass(loader, PHYSICS_SETTING_ID_CLASS);
            final Class<?> sourceClass = loadClass(loader, PHYSICS_SOURCE_CLASS);
            final Class<?> inputClass = loadClass(loader, PHYSICS_INPUT_CLASS);
            final Class<?> outputClass = loadClass(loader, PHYSICS_OUTPUT_CLASS);
            final Class<?> vertexClass = loadClass(loader, PHYSICS_VERTEX_CLASS);
            final Class<?> sourceTypeClass = loadClass(loader, PHYSICS_SOURCE_TYPE_CLASS);
            final Class<?> arrayListClass = loadClass(loader, ARRAY_LIST_CLASS);

            invoke(settingsSet, "setGravity", newVector(vectorClass, document.gravityX(), document.gravityY()));
            invoke(settingsSet, "setWind", newVector(vectorClass, document.windX(), document.windY()));
            invokeTyped(settingsSet, "setSettingFPS", new Class<?>[] {Integer.class}, document.settingFps());
            invoke(settingsSet, "clearSource");

            int index = 0;
            for (final PhysicsSettings.GroupSpec group : document.groups()) {
                final Object settingId = newInstance(settingIdClass, new Class<?>[] {String.class}, group.id());
                final Object nativeGroup = newInstance(sourceClass, new Class<?>[] {settingIdClass}, settingId);
                invoke(nativeGroup, "setName", group.name());
                invokeTyped(nativeGroup, "setEnable", new Class<?>[] {boolean.class}, group.enabled());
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

                @SuppressWarnings("unchecked")
                final List<Object> nativeInputs = (List<Object>) newInstance(arrayListClass, new Class<?>[0]);
                for (final PhysicsSettings.InputBinding in : group.inputs()) {
                    final Object item = newInstance(inputClass, new Class<?>[0]);
                    final Object guid = nativeParamGuids.get(in.parameterId().value());
                    invoke(item, "setSource", guid);
                    invoke(item, "setType", toSourceTypeEnum(sourceTypeClass, in.type()));
                    invokeTyped(item, "setWeight", new Class<?>[] {float.class}, in.weight());
                    invokeTyped(item, "setReverse", new Class<?>[] {boolean.class}, in.reverse());
                    invokeTyped(item, "setAngleScale", new Class<?>[] {float.class}, in.angleScale());
                    invoke(
                            item,
                            "setTranslationScale",
                            newVector(vectorClass, in.translationScaleX(), in.translationScaleY()));
                    nativeInputs.add(item);
                }
                invokeTyped(nativeGroup, "setInputs", new Class<?>[] {arrayListClass}, nativeInputs);

                @SuppressWarnings("unchecked")
                final List<Object> nativeOutputs = (List<Object>) newInstance(arrayListClass, new Class<?>[0]);
                for (final PhysicsSettings.OutputBinding out : group.outputs()) {
                    final Object item = newInstance(outputClass, new Class<?>[0]);
                    final Object guid = nativeParamGuids.get(out.parameterId().value());
                    invoke(item, "setDestination", guid);
                    invokeTyped(item, "setVertexIndex", new Class<?>[] {int.class}, out.vertexIndex());
                    invoke(item, "setType", toSourceTypeEnum(sourceTypeClass, out.type()));
                    invokeTyped(item, "setWeight", new Class<?>[] {float.class}, out.weight());
                    invokeTyped(item, "setReverse", new Class<?>[] {boolean.class}, out.reverse());
                    invokeTyped(item, "setAngleScale", new Class<?>[] {float.class}, out.angleScale());
                    invoke(
                            item,
                            "setTranslationScale",
                            newVector(vectorClass, out.translationScaleX(), out.translationScaleY()));
                    nativeOutputs.add(item);
                }
                invokeTyped(nativeGroup, "setOutputs", new Class<?>[] {arrayListClass}, nativeOutputs);

                @SuppressWarnings("unchecked")
                final List<Object> nativeVertices = (List<Object>) newInstance(arrayListClass, new Class<?>[0]);
                final List<PhysicsSettings.PendulumVertex> normalizedVertices =
                        normalizePendulumVertices(group.vertices());
                for (final PhysicsSettings.PendulumVertex vertex : normalizedVertices) {
                    final Object item = newInstance(vertexClass, new Class<?>[0]);
                    invoke(item, "setPosition", newVector(vectorClass, vertex.x(), vertex.y()));
                    invokeTyped(item, "setMobility", new Class<?>[] {float.class}, vertex.mobility());
                    invokeTyped(item, "setDelay", new Class<?>[] {float.class}, vertex.delay());
                    invokeTyped(item, "setAcceleration", new Class<?>[] {float.class}, vertex.acceleration());
                    invokeTyped(item, "setRadius", new Class<?>[] {float.class}, vertex.radius());
                    nativeVertices.add(item);
                }
                invokeTyped(nativeGroup, "setVertices", new Class<?>[] {arrayListClass}, nativeVertices);

                // Syncs native pendulum positions from segment lengths without appending an extra default vertex.
                invoke(nativeGroup, "updatePhysicsSettings");
                invokeTyped(settingsSet, "add", new Class<?>[] {sourceClass, int.class}, nativeGroup, index++);
            }
            invoke(settingsSet, "setup", modelSource);
            resolver.invoke(ALIAS_UPDATE_INSTANCES, modelSource);
            modelGuard.requireCurrent(identity, model);
            return null;
        });
    }

    /**
     * Normalizes pendulum vertices so vertex zero anchors at the origin and every moving segment
     * carries a positive length matching Cubism's {@code adjustSimulator()} geometry.
     */
    static List<PhysicsSettings.PendulumVertex> normalizePendulumVertices(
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
            final VerifiedMemberResolver resolver, final Object model) {
        final Map<String, Object> byId = new LinkedHashMap<>();
        final Object parameterSet = resolver.invoke(ALIAS_PARAMETER_SET, model);
        final Object rawList = resolver.invoke(ALIAS_PARAMETERS, parameterSet);
        if (!(rawList instanceof List<?> params)) {
            throw new UnsupportedOperationException("Editor parameter collection is unavailable.");
        }
        for (final Object parameter : params) {
            final Object paramSource = resolver.invoke(ALIAS_PARAMETER_SOURCE, parameter);
            final Object rawId = resolver.invoke(ALIAS_PARAMETER_ID, parameter);
            final Object idVal = resolver.invoke(ALIAS_ID_VALUE, rawId);
            final Object guid = resolver.invoke(ALIAS_PARAM_GUID, paramSource);
            if (idVal instanceof String id && !id.isBlank() && guid != null) {
                byId.putIfAbsent(id, guid);
            }
        }
        return byId;
    }

    private static void validateParametersExist(
            final PhysicsSettings.DocumentSpec document, final Map<String, Object> nativeParamGuids) {
        for (final PhysicsSettings.GroupSpec group : document.groups()) {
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
                if (out.vertexIndex() >= group.vertices().size()) {
                    throw new IllegalArgumentException(
                            "Physics output vertexIndex " + out.vertexIndex() + " exceeds group vertex count.");
                }
            }
        }
    }

    private static ParameterId resolveParamId(
            final VerifiedMemberResolver resolver, final Object rawGuid, final Map<String, ParameterId> paramByGuid) {
        if (rawGuid == null) return null;
        final Object raw = resolver.invoke(ALIAS_GUID_VALUE, rawGuid);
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
            return Class.forName(name, false, loader);
        } catch (ClassNotFoundException failure) {
            throw new UnsupportedOperationException("Cubism physics class unavailable: " + name, failure);
        }
    }

    private static Object newInstance(final Class<?> type, final Class<?>[] parameterTypes, final Object... arguments) {
        try {
            final Constructor<?> ctor = type.getDeclaredConstructor(parameterTypes);
            ctor.setAccessible(true);
            return ctor.newInstance(arguments);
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
            return MethodHandleCache.method(receiver.getClass(), methodName, types)
                    .invoke(receiver, args);
        } catch (NoSuchMethodException | IllegalAccessException failure) {
            throw new UnsupportedOperationException(
                    "Cubism physics method unavailable: " + receiver.getClass().getSimpleName() + "." + methodName,
                    failure);
        } catch (InvocationTargetException failure) {
            if (failure.getCause() instanceof RuntimeException runtime) throw runtime;
            throw new IllegalStateException("Cubism physics invocation failed: " + methodName, failure.getCause());
        }
    }

    record PhysicsGroupDetails(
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
