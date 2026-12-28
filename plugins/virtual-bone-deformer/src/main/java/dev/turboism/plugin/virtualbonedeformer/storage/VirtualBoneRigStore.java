package dev.turboism.plugin.virtualbonedeformer.storage;

import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.BoneInheritMode;
import dev.turboism.plugin.virtualbonedeformer.model.BoneTransform;
import dev.turboism.plugin.virtualbonedeformer.model.BoneWeight;
import dev.turboism.plugin.virtualbonedeformer.model.ControlPointWeights;
import dev.turboism.plugin.virtualbonedeformer.model.IkConstraintDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.ParameterBoneChannel;
import dev.turboism.plugin.virtualbonedeformer.model.ParameterBoneMapping;
import dev.turboism.plugin.virtualbonedeformer.model.SkeletalPhysicsConfig;
import dev.turboism.plugin.virtualbonedeformer.model.SkinningMethod;
import dev.turboism.plugin.virtualbonedeformer.model.TransformConstraintDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.model.WarpBindingDefinition;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.storage.StoragePath;
import dev.turboism.sdk.storage.StorageRoot;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Pure-JDK JSON sidecar serializer and parser for per-model {@link VirtualBoneRig} definitions
 * persisted strictly inside plugin storage ({@link StorageRoot#DATA}), keyed by {@code modelGuid}.
 *
 * <p>Nothing is ever persisted into {@code .cmo3} project files.</p>
 */
public final class VirtualBoneRigStore {

    /** Maximum byte size permitted per model sidecar file (2 MiB). */
    public static final int MAX_STORE_BYTES = 2 * 1024 * 1024;

    private static final int SCHEMA_VERSION = 1;
    private static final String DIRECTORY_PREFIX = "rigs/";
    private static final String FILE_EXTENSION = ".json";

    private VirtualBoneRigStore() {}

    /**
     * Resolves the external sidecar storage path for one Cubism model GUID.
     *
     * @param modelGuid owning model GUID
     * @return sandboxed plugin storage path
     */
    public static StoragePath storagePathForModel(final String modelGuid) {
        final String sanitized = Objects.requireNonNull(modelGuid, "modelGuid").replaceAll("[^A-Za-z0-9_-]", "_");
        return new StoragePath(StorageRoot.DATA, DIRECTORY_PREFIX + sanitized + FILE_EXTENSION);
    }

    /**
     * Serializes a model's virtual bone rigs to deterministic UTF-8 JSON.
     *
     * @param rigs virtual bone rigs to serialize
     * @return formatted JSON document
     */
    public static String serialize(final List<VirtualBoneRig> rigs) {
        Objects.requireNonNull(rigs, "rigs");
        final StringBuilder sb = new StringBuilder();
        sb.append("{\n  \"schemaVersion\": ").append(SCHEMA_VERSION).append(",\n  \"rigs\": [");
        for (int i = 0; i < rigs.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('\n');
            appendRig(sb, rigs.get(i));
        }
        sb.append("\n  ]\n}\n");
        return sb.toString();
    }

    /**
     * Parses a sidecar JSON payload into immutable {@link VirtualBoneRig} instances.
     *
     * @param json UTF-8 JSON content
     * @return parsed rigs (empty when blank or absent)
     */
    public static List<VirtualBoneRig> parse(final String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        final Map<String, ?> root = Json.parseObject(json);
        final Object rawRigs = root.get("rigs");
        if (!(rawRigs instanceof List<?> items)) {
            return List.of();
        }
        final List<VirtualBoneRig> out = new ArrayList<>(items.size());
        for (final Object item : items) {
            if (item instanceof Map<?, ?> map) {
                final VirtualBoneRig rig = decodeRig(map);
                if (rig != null) {
                    out.add(rig);
                }
            }
        }
        return List.copyOf(out);
    }

    private static void appendRig(final StringBuilder sb, final VirtualBoneRig rig) {
        sb.append("    {\n");
        appendStr(sb, "rigId", rig.rigId(), true);
        appendStr(sb, "modelGuid", rig.modelGuid(), true);
        appendStr(sb, "displayName", rig.displayName(), true);
        appendStr(sb, "parentPartId", rig.parentPartId().map(PartId::value).orElse(""), true);
        sb.append("      \"enabled\": ").append(rig.enabled()).append(",\n");

        sb.append("      \"bones\": [");
        for (int i = 0; i < rig.bones().size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            final BoneDefinition b = rig.bones().get(i);
            sb.append("\n        {")
                    .append("\"boneId\": ")
                    .append(quote(b.boneId()))
                    .append(", \"name\": ")
                    .append(quote(b.name()))
                    .append(", \"parentBoneId\": ")
                    .append(quote(b.parentBoneId().orElse("")))
                    .append(", \"length\": ")
                    .append(b.length())
                    .append(", \"restTransform\": ");
            appendTransform(sb, b.restTransform());
            sb.append(", \"poseTransform\": ");
            appendTransform(sb, b.poseTransform());
            sb.append(", \"inheritMode\": ")
                    .append(quote(b.inheritMode().name()))
                    .append(", \"visible\": ")
                    .append(b.visible())
                    .append(", \"locked\": ")
                    .append(b.locked())
                    .append(", \"linkedTargetGuids\": ");
            appendStringList(sb, b.linkedTargetGuids());
            sb.append(", \"parentNativeDeformerGuid\": ")
                    .append(quote(b.parentNativeDeformerGuid().orElse("")))
                    .append(", \"childNativeObjectGuids\": ");
            appendStringList(sb, b.childNativeObjectGuids());
            sb.append(", \"backingDeformerId\": ")
                    .append(quote(b.backingDeformerId().orElse("")));
            sb.append('}');
        }
        sb.append("],\n");

        sb.append("      \"ikConstraints\": [");
        for (int i = 0; i < rig.ikConstraints().size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            final IkConstraintDefinition ik = rig.ikConstraints().get(i);
            sb.append("\n        {")
                    .append("\"id\": ")
                    .append(quote(ik.id()))
                    .append(", \"name\": ")
                    .append(quote(ik.name()))
                    .append(", \"order\": ")
                    .append(ik.order())
                    .append(", \"parentBoneId\": ")
                    .append(quote(ik.parentBoneId()))
                    .append(", \"childBoneId\": ")
                    .append(quote(ik.childBoneId().orElse("")))
                    .append(", \"targetBoneId\": ")
                    .append(quote(ik.targetBoneId().orElse("")))
                    .append(", \"targetX\": ")
                    .append(ik.targetX())
                    .append(", \"targetY\": ")
                    .append(ik.targetY())
                    .append(", \"bendDirection\": ")
                    .append(ik.bendDirection())
                    .append(", \"mix\": ")
                    .append(ik.mix())
                    .append(", \"softness\": ")
                    .append(ik.softness())
                    .append(", \"compress\": ")
                    .append(ik.compress())
                    .append(", \"stretch\": ")
                    .append(ik.stretch())
                    .append(", \"uniform\": ")
                    .append(ik.uniform())
                    .append(", \"enabled\": ")
                    .append(ik.enabled())
                    .append('}');
        }
        sb.append("],\n");

        sb.append("      \"transformConstraints\": [");
        for (int i = 0; i < rig.transformConstraints().size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            final TransformConstraintDefinition tc = rig.transformConstraints().get(i);
            sb.append("\n        {")
                    .append("\"id\": ")
                    .append(quote(tc.id()))
                    .append(", \"name\": ")
                    .append(quote(tc.name()))
                    .append(", \"order\": ")
                    .append(tc.order())
                    .append(", \"targetBoneId\": ")
                    .append(quote(tc.targetBoneId()))
                    .append(", \"constrainedBoneIds\": ");
            appendStringList(sb, tc.constrainedBoneIds());
            sb.append(", \"offsetX\": ")
                    .append(tc.offsetX())
                    .append(", \"offsetY\": ")
                    .append(tc.offsetY())
                    .append(", \"offsetRotationDeg\": ")
                    .append(tc.offsetRotationDeg())
                    .append(", \"offsetScaleX\": ")
                    .append(tc.offsetScaleX())
                    .append(", \"offsetScaleY\": ")
                    .append(tc.offsetScaleY())
                    .append(", \"offsetShearY\": ")
                    .append(tc.offsetShearY())
                    .append(", \"mixRotate\": ")
                    .append(tc.mixRotate())
                    .append(", \"mixX\": ")
                    .append(tc.mixX())
                    .append(", \"mixY\": ")
                    .append(tc.mixY())
                    .append(", \"mixScaleX\": ")
                    .append(tc.mixScaleX())
                    .append(", \"mixScaleY\": ")
                    .append(tc.mixScaleY())
                    .append(", \"mixShearY\": ")
                    .append(tc.mixShearY())
                    .append(", \"local\": ")
                    .append(tc.local())
                    .append(", \"relative\": ")
                    .append(tc.relative())
                    .append(", \"enabled\": ")
                    .append(tc.enabled())
                    .append('}');
        }
        sb.append("],\n");

        sb.append("      \"physicsConfigs\": [");
        for (int i = 0; i < rig.physicsConfigs().size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            final SkeletalPhysicsConfig p = rig.physicsConfigs().get(i);
            sb.append("\n        {")
                    .append("\"id\": ")
                    .append(quote(p.id()))
                    .append(", \"name\": ")
                    .append(quote(p.name()))
                    .append(", \"order\": ")
                    .append(p.order())
                    .append(", \"boneId\": ")
                    .append(quote(p.boneId()))
                    .append(", \"xInfluence\": ")
                    .append(p.xInfluence())
                    .append(", \"yInfluence\": ")
                    .append(p.yInfluence())
                    .append(", \"rotateInfluence\": ")
                    .append(p.rotateInfluence())
                    .append(", \"scaleXInfluence\": ")
                    .append(p.scaleXInfluence())
                    .append(", \"shearXInfluence\": ")
                    .append(p.shearXInfluence())
                    .append(", \"inertia\": ")
                    .append(p.inertia())
                    .append(", \"strength\": ")
                    .append(p.strength())
                    .append(", \"damping\": ")
                    .append(p.damping())
                    .append(", \"massInverse\": ")
                    .append(p.massInverse())
                    .append(", \"wind\": ")
                    .append(p.wind())
                    .append(", \"gravity\": ")
                    .append(p.gravity())
                    .append(", \"mix\": ")
                    .append(p.mix())
                    .append(", \"limit\": ")
                    .append(p.limit())
                    .append(", \"stepRate\": ")
                    .append(p.stepRate())
                    .append(", \"enabled\": ")
                    .append(p.enabled())
                    .append('}');
        }
        sb.append("],\n");

        sb.append("      \"warpBindings\": [");
        for (int i = 0; i < rig.warpBindings().size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            final WarpBindingDefinition wb = rig.warpBindings().get(i);
            sb.append("\n        {")
                    .append("\"warpDeformerId\": ")
                    .append(quote(wb.warpDeformerId()))
                    .append(", \"warpDeformerGuid\": ")
                    .append(quote(wb.warpDeformerGuid()))
                    .append(", \"skinningMethod\": ")
                    .append(quote(wb.skinningMethod().name()))
                    .append(", \"maxRotationStepDeg\": ")
                    .append(wb.maxRotationStepDeg())
                    .append(", \"autoWeightRadius\": ")
                    .append(wb.autoWeightRadius())
                    .append(", \"autoWeightFalloff\": ")
                    .append(wb.autoWeightFalloff())
                    .append(", \"controlPointWeights\": [");
            for (int j = 0; j < wb.controlPointWeights().size(); j++) {
                if (j > 0) {
                    sb.append(',');
                }
                final ControlPointWeights cpw = wb.controlPointWeights().get(j);
                sb.append("{\"index\": ").append(cpw.controlPointIndex()).append(", \"weights\": [");
                for (int k = 0; k < cpw.weights().size(); k++) {
                    if (k > 0) {
                        sb.append(',');
                    }
                    final BoneWeight bw = cpw.weights().get(k);
                    sb.append("{\"boneId\": ")
                            .append(quote(bw.boneId()))
                            .append(", \"weight\": ")
                            .append(bw.weight())
                            .append('}');
                }
                sb.append("]}");
            }
            sb.append("]}");
        }
        sb.append("],\n");

        sb.append("      \"parameterMappings\": [");
        for (int i = 0; i < rig.parameterMappings().size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            final ParameterBoneMapping pm = rig.parameterMappings().get(i);
            sb.append("\n        {")
                    .append("\"parameterId\": ")
                    .append(quote(pm.parameterId()))
                    .append(", \"boneId\": ")
                    .append(quote(pm.boneId()))
                    .append(", \"channel\": ")
                    .append(quote(pm.channel().name()))
                    .append(", \"minParam\": ")
                    .append(pm.minParam())
                    .append(", \"defaultParam\": ")
                    .append(pm.defaultParam())
                    .append(", \"maxParam\": ")
                    .append(pm.maxParam())
                    .append(", \"minDelta\": ")
                    .append(pm.minDelta())
                    .append(", \"defaultDelta\": ")
                    .append(pm.defaultDelta())
                    .append(", \"maxDelta\": ")
                    .append(pm.maxDelta())
                    .append('}');
        }
        sb.append("]\n    }");
    }

    private static VirtualBoneRig decodeRig(final Map<?, ?> map) {
        try {
            final String rigId = str(map, "rigId");
            final String modelGuid = str(map, "modelGuid");
            final String displayName = str(map, "displayName");
            final String partStr = str(map, "parentPartId");
            final Optional<PartId> parentPartId =
                    partStr.isBlank() ? Optional.empty() : Optional.of(new PartId(partStr));
            final boolean enabled = bool(map, "enabled", true);

            final List<BoneDefinition> bones = decodeBones(map.get("bones"));
            final List<IkConstraintDefinition> iks = decodeIkConstraints(map.get("ikConstraints"));
            final List<TransformConstraintDefinition> tcs = decodeTransformConstraints(map.get("transformConstraints"));
            final List<SkeletalPhysicsConfig> physics = decodePhysics(map.get("physicsConfigs"));
            final List<WarpBindingDefinition> bindings = decodeWarpBindings(map.get("warpBindings"));
            final List<ParameterBoneMapping> mappings = decodeParamMappings(map.get("parameterMappings"));

            return new VirtualBoneRig(
                    rigId, modelGuid, displayName, parentPartId, bones, iks, tcs, physics, bindings, mappings, enabled);
        } catch (final RuntimeException malformed) {
            return null;
        }
    }

    private static List<BoneDefinition> decodeBones(final Object raw) {
        final List<BoneDefinition> out = new ArrayList<>();
        if (!(raw instanceof List<?> list)) {
            return out;
        }
        for (final Object item : list) {
            if (item instanceof Map<?, ?> m) {
                final String parentStr = str(m, "parentBoneId");
                final String parentNativeStr = str(m, "parentNativeDeformerGuid");
                final String backingDeformerStr = str(m, "backingDeformerId");
                out.add(new BoneDefinition(
                        str(m, "boneId"),
                        str(m, "name"),
                        parentStr.isBlank() ? Optional.empty() : Optional.of(parentStr),
                        dbl(m, "length", 0.0),
                        decodeTransform(m.get("restTransform"), BoneTransform.IDENTITY),
                        decodeTransform(m.get("poseTransform"), BoneTransform.ZERO_DELTA),
                        BoneInheritMode.valueOf(strOrDefault(m, "inheritMode", BoneInheritMode.NORMAL.name())),
                        bool(m, "visible", true),
                        bool(m, "locked", false),
                        stringList(m.get("linkedTargetGuids")),
                        parentNativeStr.isBlank() ? Optional.empty() : Optional.of(parentNativeStr),
                        stringList(m.get("childNativeObjectGuids")),
                        backingDeformerStr.isBlank() ? Optional.empty() : Optional.of(backingDeformerStr)));
            }
        }
        return out;
    }

    private static BoneTransform decodeTransform(final Object raw, final BoneTransform fallback) {
        if (!(raw instanceof Map<?, ?> m)) {
            return fallback;
        }
        return new BoneTransform(
                dbl(m, "x", fallback.x()),
                dbl(m, "y", fallback.y()),
                dbl(m, "rotationDeg", fallback.rotationDeg()),
                dbl(m, "scaleX", fallback.scaleX()),
                dbl(m, "scaleY", fallback.scaleY()),
                dbl(m, "shearX", fallback.shearX()),
                dbl(m, "shearY", fallback.shearY()));
    }

    private static List<IkConstraintDefinition> decodeIkConstraints(final Object raw) {
        final List<IkConstraintDefinition> out = new ArrayList<>();
        if (!(raw instanceof List<?> list)) {
            return out;
        }
        for (final Object item : list) {
            if (item instanceof Map<?, ?> m) {
                final String childStr = str(m, "childBoneId");
                final String targetStr = str(m, "targetBoneId");
                out.add(new IkConstraintDefinition(
                        str(m, "id"),
                        str(m, "name"),
                        intVal(m, "order", 0),
                        str(m, "parentBoneId"),
                        childStr.isBlank() ? Optional.empty() : Optional.of(childStr),
                        targetStr.isBlank() ? Optional.empty() : Optional.of(targetStr),
                        dbl(m, "targetX", 0.0),
                        dbl(m, "targetY", 0.0),
                        intVal(m, "bendDirection", 1),
                        dbl(m, "mix", 1.0),
                        dbl(m, "softness", 0.0),
                        bool(m, "compress", false),
                        bool(m, "stretch", false),
                        bool(m, "uniform", false),
                        bool(m, "enabled", true)));
            }
        }
        return out;
    }

    private static List<TransformConstraintDefinition> decodeTransformConstraints(final Object raw) {
        final List<TransformConstraintDefinition> out = new ArrayList<>();
        if (!(raw instanceof List<?> list)) {
            return out;
        }
        for (final Object item : list) {
            if (item instanceof Map<?, ?> m) {
                out.add(new TransformConstraintDefinition(
                        str(m, "id"),
                        str(m, "name"),
                        intVal(m, "order", 0),
                        str(m, "targetBoneId"),
                        stringList(m.get("constrainedBoneIds")),
                        dbl(m, "offsetX", 0.0),
                        dbl(m, "offsetY", 0.0),
                        dbl(m, "offsetRotationDeg", 0.0),
                        dbl(m, "offsetScaleX", 0.0),
                        dbl(m, "offsetScaleY", 0.0),
                        dbl(m, "offsetShearY", 0.0),
                        dbl(m, "mixRotate", 1.0),
                        dbl(m, "mixX", 1.0),
                        dbl(m, "mixY", 1.0),
                        dbl(m, "mixScaleX", 1.0),
                        dbl(m, "mixScaleY", 1.0),
                        dbl(m, "mixShearY", 1.0),
                        bool(m, "local", false),
                        bool(m, "relative", false),
                        bool(m, "enabled", true)));
            }
        }
        return out;
    }

    private static List<SkeletalPhysicsConfig> decodePhysics(final Object raw) {
        final List<SkeletalPhysicsConfig> out = new ArrayList<>();
        if (!(raw instanceof List<?> list)) {
            return out;
        }
        for (final Object item : list) {
            if (item instanceof Map<?, ?> m) {
                out.add(new SkeletalPhysicsConfig(
                        str(m, "id"),
                        str(m, "name"),
                        intVal(m, "order", 0),
                        str(m, "boneId"),
                        dbl(m, "xInfluence", 0.25),
                        dbl(m, "yInfluence", 0.25),
                        dbl(m, "rotateInfluence", 1.0),
                        dbl(m, "scaleXInfluence", 0.15),
                        dbl(m, "shearXInfluence", 0.1),
                        dbl(m, "inertia", 0.5),
                        dbl(m, "strength", 120.0),
                        dbl(m, "damping", 0.85),
                        dbl(m, "massInverse", 1.0),
                        dbl(m, "wind", 0.0),
                        dbl(m, "gravity", -9.8),
                        dbl(m, "mix", 1.0),
                        dbl(m, "limit", 200.0),
                        dbl(m, "stepRate", SkeletalPhysicsConfig.DEFAULT_STEP_RATE),
                        bool(m, "enabled", true)));
            }
        }
        return out;
    }

    private static List<WarpBindingDefinition> decodeWarpBindings(final Object raw) {
        final List<WarpBindingDefinition> out = new ArrayList<>();
        if (!(raw instanceof List<?> list)) {
            return out;
        }
        for (final Object item : list) {
            if (item instanceof Map<?, ?> m) {
                final List<ControlPointWeights> cpWeights = new ArrayList<>();
                if (m.get("controlPointWeights") instanceof List<?> rawCpw) {
                    for (final Object cpObj : rawCpw) {
                        if (cpObj instanceof Map<?, ?> cpMap) {
                            final List<BoneWeight> bwList = new ArrayList<>();
                            if (cpMap.get("weights") instanceof List<?> rawWeights) {
                                for (final Object wObj : rawWeights) {
                                    if (wObj instanceof Map<?, ?> wMap) {
                                        bwList.add(new BoneWeight(str(wMap, "boneId"), dbl(wMap, "weight", 0.0)));
                                    }
                                }
                            }
                            cpWeights.add(new ControlPointWeights(intVal(cpMap, "index", 0), bwList));
                        }
                    }
                }
                out.add(new WarpBindingDefinition(
                        str(m, "warpDeformerId"),
                        str(m, "warpDeformerGuid"),
                        SkinningMethod.valueOf(strOrDefault(m, "skinningMethod", SkinningMethod.DQS.name())),
                        dbl(m, "maxRotationStepDeg", WarpBindingDefinition.DEFAULT_MAX_ROTATION_STEP_DEG),
                        cpWeights,
                        dbl(m, "autoWeightRadius", WarpBindingDefinition.DEFAULT_AUTO_WEIGHT_RADIUS),
                        dbl(m, "autoWeightFalloff", WarpBindingDefinition.DEFAULT_AUTO_WEIGHT_FALLOFF)));
            }
        }
        return out;
    }

    private static List<ParameterBoneMapping> decodeParamMappings(final Object raw) {
        final List<ParameterBoneMapping> out = new ArrayList<>();
        if (!(raw instanceof List<?> list)) {
            return out;
        }
        for (final Object item : list) {
            if (item instanceof Map<?, ?> m) {
                out.add(new ParameterBoneMapping(
                        str(m, "parameterId"),
                        str(m, "boneId"),
                        ParameterBoneChannel.valueOf(str(m, "channel")),
                        dbl(m, "minParam", -1.0),
                        dbl(m, "defaultParam", 0.0),
                        dbl(m, "maxParam", 1.0),
                        dbl(m, "minDelta", 0.0),
                        dbl(m, "defaultDelta", 0.0),
                        dbl(m, "maxDelta", 0.0)));
            }
        }
        return out;
    }

    private static void appendTransform(final StringBuilder sb, final BoneTransform t) {
        sb.append("{\"x\": ")
                .append(t.x())
                .append(", \"y\": ")
                .append(t.y())
                .append(", \"rotationDeg\": ")
                .append(t.rotationDeg())
                .append(", \"scaleX\": ")
                .append(t.scaleX())
                .append(", \"scaleY\": ")
                .append(t.scaleY())
                .append(", \"shearX\": ")
                .append(t.shearX())
                .append(", \"shearY\": ")
                .append(t.shearY())
                .append('}');
    }

    private static void appendStringList(final StringBuilder sb, final List<String> values) {
        sb.append('[');
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(quote(values.get(i)));
        }
        sb.append(']');
    }

    private static void appendStr(final StringBuilder sb, final String key, final String value, final boolean comma) {
        sb.append("      ").append(quote(key)).append(": ").append(quote(value));
        if (comma) {
            sb.append(',');
        }
        sb.append('\n');
    }

    private static String quote(final String value) {
        final String safe = value == null ? "" : value;
        final StringBuilder sb = new StringBuilder(safe.length() + 2);
        sb.append('"');
        for (int i = 0; i < safe.length(); i++) {
            final char c = safe.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> sb.append(c);
            }
        }
        sb.append('"');
        return sb.toString();
    }

    private static String str(final Map<?, ?> map, final String key) {
        final Object v = map.get(key);
        return v == null ? "" : String.valueOf(v);
    }

    private static String strOrDefault(final Map<?, ?> map, final String key, final String fallback) {
        final String v = str(map, key);
        return v.isBlank() ? fallback : v;
    }

    private static double dbl(final Map<?, ?> map, final String key, final double fallback) {
        final Object v = map.get(key);
        return v instanceof Number n ? n.doubleValue() : fallback;
    }

    private static int intVal(final Map<?, ?> map, final String key, final int fallback) {
        final Object v = map.get(key);
        return v instanceof Number n ? n.intValue() : fallback;
    }

    private static boolean bool(final Map<?, ?> map, final String key, final boolean fallback) {
        final Object v = map.get(key);
        return v instanceof Boolean b ? b : fallback;
    }

    private static List<String> stringList(final Object raw) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        final List<String> out = new ArrayList<>(list.size());
        for (final Object item : list) {
            if (item != null) {
                out.add(String.valueOf(item));
            }
        }
        return out;
    }
}
