package dev.turboism.plugin.mcp.domain.animation;

import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ARG_INPUTS;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ARG_INPUT_PRESET;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ARG_NORMALIZATION;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ARG_OUTPUTS;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ARG_PENDULUM_PRESET;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ARG_VERTICES;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.DEFAULT_ACCELERATION;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.DEFAULT_DELAY;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.DEFAULT_MOBILITY;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.DEFAULT_NORM_MAX;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.DEFAULT_NORM_MIN;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.DEFAULT_NORM_VALUE;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.DEFAULT_RADIUS;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.DEFAULT_SCALE;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.DEFAULT_VERTEX_INDEX;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.DEFAULT_WEIGHT;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.DEFAULT_ZERO;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.LEGACY_PARAMETER_IDS;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.MAX_BINDINGS;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.MAX_GROUPS;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.MAX_ID_LENGTH;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.MAX_VERTICES;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.MIN_SEGMENT_LENGTH;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ROOT_DELAY;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ROOT_MOBILITY;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.TYPE_ANGLE;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.TYPE_X;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.TYPE_Y;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.boundedInt;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.mapOf;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.optionalFloat;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.optionalText;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.parseType;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;

import dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.NormBounds;
import dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.PresetLookup;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.model.PhysicsSettingsSource;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.AdjustedOutputScale;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.InputPresetEntry;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.NormalizationRange;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PendulumPresetVertex;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PresetEntry;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PresetKind;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Projection and parsing helpers for {@link McpPhysicsDomain}.
 */
final class McpPhysicsCodec {

    private McpPhysicsCodec() {}

    static PhysicsSettings.GroupSpec toGroupSpec(final PhysicsSettingsSource source) {
        return new PhysicsSettings.GroupSpec(
                source.id(),
                source.name(),
                source.enabled(),
                source.normalizationPositionMin(),
                source.normalizationPositionDefault(),
                source.normalizationPositionMax(),
                source.normalizationAngleMin(),
                source.normalizationAngleDefault(),
                source.normalizationAngleMax(),
                source.inputs(),
                source.outputs(),
                sanitizeExistingVertices(source.vertices()));
    }

    /** Repairs legacy zero-length segments on untouched existing groups so upserts stay safe. */
    private static List<PhysicsSettings.PendulumVertex> sanitizeExistingVertices(
            final List<PhysicsSettings.PendulumVertex> raw) {
        if (raw == null || raw.isEmpty()) {
            return defaultVertices();
        }
        final List<PhysicsSettings.PendulumVertex> out = new ArrayList<>(raw.size());
        final PhysicsSettings.PendulumVertex root = raw.get(0);
        out.add(new PhysicsSettings.PendulumVertex(
                DEFAULT_ZERO, DEFAULT_ZERO, root.mobility(), root.delay(), root.acceleration(), DEFAULT_ZERO));
        float previousRawX = root.x();
        float previousRawY = root.y();
        float cumulativeY = DEFAULT_ZERO;
        for (int index = 1; index < raw.size(); index++) {
            final PhysicsSettings.PendulumVertex vertex = raw.get(index);
            float length = vertex.length();
            if (length <= MIN_SEGMENT_LENGTH) {
                final float derived = (float) Math.hypot(vertex.x() - previousRawX, vertex.y() - previousRawY);
                length = derived > MIN_SEGMENT_LENGTH ? derived : DEFAULT_RADIUS;
            }
            cumulativeY += length;
            out.add(new PhysicsSettings.PendulumVertex(
                    DEFAULT_ZERO, cumulativeY, vertex.mobility(), vertex.delay(), vertex.acceleration(), length));
            previousRawX = vertex.x();
            previousRawY = vertex.y();
        }
        return List.copyOf(out);
    }

    static Map<String, Object> projectSettings(final PhysicsSettings settings, final Map<String, Object> state) {
        final List<Map<String, Object>> groups = projectGroups(settings.sources());
        return linked(
                entry("ok", true),
                entry("state", state),
                entry("gravityX", (double) settings.gravityX()),
                entry("gravityY", (double) settings.gravityY()),
                entry("windX", (double) settings.windX()),
                entry("windY", (double) settings.windY()),
                entry("settingFps", settings.settingFps()),
                entry("groupCount", groups.size()),
                entry("groups", List.copyOf(groups)));
    }

    static List<Map<String, Object>> projectGroups(final List<? extends PhysicsSettingsSource> sources) {
        final List<Map<String, Object>> groups = new ArrayList<>();
        for (PhysicsSettingsSource source : sources) {
            groups.add(linked(
                    entry("id", source.id()),
                    entry("name", source.name()),
                    entry("enabled", source.enabled()),
                    entry("totalAngle", (double) source.totalAngle()),
                    entry("inputCount", source.inputCount()),
                    entry("outputCount", source.outputCount()),
                    entry("vertexCount", source.vertexCount()),
                    entry(
                            "normalization",
                            linked(
                                    entry("positionMin", (double) source.normalizationPositionMin()),
                                    entry("positionDefault", (double) source.normalizationPositionDefault()),
                                    entry("positionMax", (double) source.normalizationPositionMax()),
                                    entry("angleMin", (double) source.normalizationAngleMin()),
                                    entry("angleDefault", (double) source.normalizationAngleDefault()),
                                    entry("angleMax", (double) source.normalizationAngleMax()))),
                    entry(
                            "inputs",
                            source.inputs().stream()
                                    .map(McpPhysicsCodec::projectInput)
                                    .toList()),
                    entry(
                            "outputs",
                            source.outputs().stream()
                                    .map(McpPhysicsCodec::projectOutput)
                                    .toList()),
                    entry(
                            "vertices",
                            source.vertices().stream()
                                    .map(McpPhysicsCodec::projectVertex)
                                    .toList())));
        }
        return List.copyOf(groups);
    }

    private static Map<String, Object> projectInput(final PhysicsSettings.InputBinding input) {
        return linked(
                entry("parameterId", input.parameterId().value()),
                entry("type", input.type()),
                entry("weight", (double) input.weight()),
                entry("reverse", input.reverse()),
                entry("angleScale", (double) input.angleScale()),
                entry("translationScaleX", (double) input.translationScaleX()),
                entry("translationScaleY", (double) input.translationScaleY()));
    }

    private static Map<String, Object> projectOutput(final PhysicsSettings.OutputBinding output) {
        return linked(
                entry("parameterId", output.parameterId().value()),
                entry("vertexIndex", output.vertexIndex()),
                entry("type", output.type()),
                entry("weight", (double) output.weight()),
                entry("scale", (double) output.effectiveScale()),
                entry("reverse", output.reverse()),
                entry("angleScale", (double) output.angleScale()),
                entry("translationScaleX", (double) output.translationScaleX()),
                entry("translationScaleY", (double) output.translationScaleY()));
    }

    private static Map<String, Object> projectVertex(final PhysicsSettings.PendulumVertex vertex) {
        return linked(
                entry("x", (double) vertex.x()),
                entry("y", (double) vertex.y()),
                entry("mobility", (double) vertex.mobility()),
                entry("delay", (double) vertex.delay()),
                entry("acceleration", (double) vertex.acceleration()),
                entry("length", (double) vertex.length()),
                entry("radius", (double) vertex.radius()));
    }

    static List<Map<String, Object>> adjustedOutputs(final List<AdjustedOutputScale> outputs) {
        return outputs.stream()
                .map(item -> (Map<String, Object>) linked(
                        entry("groupId", item.groupId()),
                        entry("parameterId", item.parameterId()),
                        entry("vertexIndex", item.vertexIndex()),
                        entry("type", item.type()),
                        entry("previousScale", (double) item.previousScale()),
                        entry("newScale", (double) item.newScale()),
                        entry("measuredMaxOutputPercent", (double) item.measuredMaxOutputPercent()),
                        entry("adjusted", item.adjusted())))
                .toList();
    }

    static List<PhysicsSettings.GroupSpec> parseGroups(
            final Object raw, final PresetLookup presets, final Set<String> modelParameters) {
        if (!(raw instanceof List<?> list) || list.size() > MAX_GROUPS) {
            throw new IllegalArgumentException("groups must be a list of at most " + MAX_GROUPS + " physics groups");
        }
        final List<PhysicsSettings.GroupSpec> result = new ArrayList<>(list.size());
        for (Object item : list) {
            final Map<String, Object> map = mapOf(item, "group");
            final String id = McpDomainSupport.text(map.get("id"), MAX_ID_LENGTH);
            final String name = map.containsKey("name") ? McpDomainSupport.text(map.get("name"), MAX_ID_LENGTH) : id;
            final boolean enabled = !Boolean.FALSE.equals(map.get("enabled"));
            final PresetEntry inputPreset =
                    presets.find(PresetKind.INPUT, optionalText(map, ARG_INPUT_PRESET, MAX_ID_LENGTH, null));
            final PresetEntry pendulumPreset =
                    presets.find(PresetKind.PHYSICS_MODEL, optionalText(map, ARG_PENDULUM_PRESET, MAX_ID_LENGTH, null));
            final NormBounds norm =
                    parseNormalization(map.get(ARG_NORMALIZATION), presetNormalization(inputPreset, pendulumPreset));
            final List<PhysicsSettings.InputBinding> inputs = map.containsKey(ARG_INPUTS)
                    ? parseInputs(map.get(ARG_INPUTS))
                    : inputPreset == null ? List.of() : fromPresetInputs(inputPreset.inputs(), modelParameters);
            final List<PhysicsSettings.OutputBinding> outputs = parseOutputs(map.get(ARG_OUTPUTS));
            final List<PhysicsSettings.PendulumVertex> vertices = map.containsKey(ARG_VERTICES)
                    ? parseVertices(map.get(ARG_VERTICES), null)
                    : pendulumPreset == null ? defaultVertices() : fromPresetVertices(pendulumPreset.vertices());
            result.add(new PhysicsSettings.GroupSpec(
                    id,
                    name,
                    enabled,
                    norm.positionMin(),
                    norm.positionDefault(),
                    norm.positionMax(),
                    norm.angleMin(),
                    norm.angleDefault(),
                    norm.angleMax(),
                    inputs,
                    outputs,
                    vertices));
        }
        return result;
    }

    static List<PhysicsSettings.InputBinding> parseInputs(final Object raw) {
        if (raw == null) return List.of();
        if (!(raw instanceof List<?> list) || list.size() > MAX_BINDINGS) {
            throw new IllegalArgumentException("inputs exceeds maximum size " + MAX_BINDINGS);
        }
        final List<PhysicsSettings.InputBinding> out = new ArrayList<>(list.size());
        for (Object item : list) {
            final Map<String, Object> map = mapOf(item, "input");
            out.add(new PhysicsSettings.InputBinding(
                    new ParameterId(McpDomainSupport.text(map.get("parameterId"), MAX_ID_LENGTH)),
                    parseType(map.get("type")),
                    optionalFloat(map, "weight", DEFAULT_WEIGHT),
                    Boolean.TRUE.equals(map.get("reverse")),
                    optionalFloat(map, "angleScale", DEFAULT_SCALE),
                    optionalFloat(map, "translationScaleX", DEFAULT_ZERO),
                    optionalFloat(map, "translationScaleY", DEFAULT_ZERO)));
        }
        return out;
    }

    static List<PhysicsSettings.OutputBinding> parseOutputs(final Object raw) {
        if (raw == null) return List.of();
        if (!(raw instanceof List<?> list) || list.size() > MAX_BINDINGS) {
            throw new IllegalArgumentException("outputs exceeds maximum size " + MAX_BINDINGS);
        }
        final List<PhysicsSettings.OutputBinding> out = new ArrayList<>(list.size());
        for (Object item : list) {
            final Map<String, Object> map = mapOf(item, "output");
            final int vertexIndex = map.containsKey("vertexIndex")
                    ? boundedInt(map.get("vertexIndex"), 0, MAX_VERTICES - 1)
                    : DEFAULT_VERTEX_INDEX;
            final String type = parseType(map.get("type"));
            float angleScale = DEFAULT_SCALE;
            float translationScaleX = DEFAULT_ZERO;
            float translationScaleY = DEFAULT_ZERO;
            if (map.containsKey("scale") && map.get("scale") != null) {
                final float scale = optionalFloat(map, "scale", DEFAULT_SCALE);
                switch (type) {
                    case TYPE_ANGLE -> angleScale = scale;
                    case TYPE_X -> translationScaleX = scale;
                    case TYPE_Y -> translationScaleY = scale;
                    default -> throw new IllegalStateException("Unexpected physics output type: " + type);
                }
            }
            out.add(new PhysicsSettings.OutputBinding(
                    new ParameterId(McpDomainSupport.text(map.get("parameterId"), MAX_ID_LENGTH)),
                    vertexIndex,
                    type,
                    optionalFloat(map, "weight", DEFAULT_WEIGHT),
                    Boolean.TRUE.equals(map.get("reverse")),
                    optionalFloat(map, "angleScale", angleScale),
                    optionalFloat(map, "translationScaleX", translationScaleX),
                    optionalFloat(map, "translationScaleY", translationScaleY)));
        }
        return out;
    }

    /**
     * Parses chained pendulum vertices. Moving segments require a positive length, either explicit
     * or derived from the authored position deltas.
     */
    static List<PhysicsSettings.PendulumVertex> parseVertices(
            final Object raw, final List<PhysicsSettings.PendulumVertex> fallback) {
        if (raw == null) {
            return fallback == null ? defaultVertices() : fallback;
        }
        if (!(raw instanceof List<?> list) || list.size() < 2 || list.size() > MAX_VERTICES) {
            throw new IllegalArgumentException("vertices must contain 2.." + MAX_VERTICES + " pendulum points");
        }
        final List<PhysicsSettings.PendulumVertex> out = new ArrayList<>(list.size());
        final Map<String, Object> root = mapOf(list.get(0), "vertex");
        out.add(new PhysicsSettings.PendulumVertex(
                DEFAULT_ZERO,
                DEFAULT_ZERO,
                optionalFloat(root, "mobility", ROOT_MOBILITY),
                optionalFloat(root, "delay", ROOT_DELAY),
                optionalFloat(root, "acceleration", DEFAULT_ACCELERATION),
                DEFAULT_ZERO));
        float previousRawX = optionalFloat(root, "x", DEFAULT_ZERO);
        float previousRawY = optionalFloat(root, "y", DEFAULT_ZERO);
        float previousY = DEFAULT_ZERO;
        for (int index = 1; index < list.size(); index++) {
            final Map<String, Object> map = mapOf(list.get(index), "vertex");
            final float rawX = optionalFloat(map, "x", DEFAULT_ZERO);
            final boolean hasY = map.containsKey("y") && map.get("y") != null;
            final float rawY = hasY ? optionalFloat(map, "y", previousRawY) : previousRawY;
            float length = optionalFloat(map, "length", optionalFloat(map, "radius", DEFAULT_ZERO));
            if (length <= MIN_SEGMENT_LENGTH) {
                final float derived = (float) Math.hypot(rawX - previousRawX, rawY - previousRawY);
                if (derived > MIN_SEGMENT_LENGTH) {
                    length = derived;
                } else {
                    throw new IllegalArgumentException("Pendulum segment " + index
                            + " requires length > 0; set length, radius, or non-zero (x, y) deltas, "
                            + "or supply a pendulumPreset.");
                }
            }
            final float y = hasY ? rawY : previousY + length;
            out.add(new PhysicsSettings.PendulumVertex(
                    rawX,
                    y,
                    optionalFloat(map, "mobility", DEFAULT_MOBILITY),
                    optionalFloat(map, "delay", DEFAULT_DELAY),
                    optionalFloat(map, "acceleration", DEFAULT_ACCELERATION),
                    length));
            previousRawX = rawX;
            previousRawY = rawY;
            previousY = y;
        }
        return List.copyOf(out);
    }

    static List<PhysicsSettings.PendulumVertex> defaultVertices() {
        return List.of(
                new PhysicsSettings.PendulumVertex(
                        DEFAULT_ZERO, DEFAULT_ZERO, ROOT_MOBILITY, ROOT_DELAY, DEFAULT_ACCELERATION, DEFAULT_ZERO),
                new PhysicsSettings.PendulumVertex(
                        DEFAULT_ZERO,
                        DEFAULT_RADIUS,
                        DEFAULT_MOBILITY,
                        DEFAULT_DELAY,
                        DEFAULT_ACCELERATION,
                        DEFAULT_RADIUS));
    }

    /**
     * Converts pendulum preset vertices into a complete group chain with a fixed root anchor.
     *
     * <p>Cubism pendulum presets store moving segments starting at index 1; prepending the fixed
     * root anchor keeps 1-based output vertex indices aligned with the live group.</p>
     */
    static List<PhysicsSettings.PendulumVertex> fromPresetVertices(final List<PendulumPresetVertex> vertices) {
        if (vertices == null || vertices.isEmpty()) {
            return defaultVertices();
        }
        final PendulumPresetVertex first = vertices.get(0);
        final boolean hasRoot = first.index() == 0 && first.length() <= MIN_SEGMENT_LENGTH;
        final List<PhysicsSettings.PendulumVertex> out = new ArrayList<>(vertices.size() + (hasRoot ? 0 : 1));
        float previousY = DEFAULT_ZERO;
        if (!hasRoot) {
            out.add(new PhysicsSettings.PendulumVertex(
                    DEFAULT_ZERO, DEFAULT_ZERO, ROOT_MOBILITY, ROOT_DELAY, DEFAULT_ACCELERATION, DEFAULT_ZERO));
        }
        for (int index = 0; index < vertices.size(); index++) {
            final PendulumPresetVertex vertex = vertices.get(index);
            if (hasRoot && index == 0) {
                out.add(new PhysicsSettings.PendulumVertex(
                        DEFAULT_ZERO,
                        DEFAULT_ZERO,
                        vertex.mobility(),
                        vertex.delay(),
                        vertex.acceleration(),
                        DEFAULT_ZERO));
                continue;
            }
            final float length = vertex.length() > MIN_SEGMENT_LENGTH ? vertex.length() : DEFAULT_RADIUS;
            final float y = vertex.y() > previousY ? vertex.y() : previousY + length;
            out.add(new PhysicsSettings.PendulumVertex(
                    vertex.x(), y, vertex.mobility(), vertex.delay(), vertex.acceleration(), length));
            previousY = y;
        }
        return List.copyOf(out);
    }

    /** Resolves input preset bindings and maps legacy Cubism 2 parameter IDs to Cubism 3+ IDs. */
    static List<PhysicsSettings.InputBinding> fromPresetInputs(
            final List<InputPresetEntry> inputs, final Set<String> modelParameters) {
        final List<PhysicsSettings.InputBinding> out = new ArrayList<>(inputs.size());
        for (InputPresetEntry input : inputs) {
            out.add(new PhysicsSettings.InputBinding(
                    new ParameterId(resolvePresetParameterId(input.parameterId(), modelParameters)),
                    parseType(input.type()),
                    input.weight(),
                    input.reverse(),
                    DEFAULT_SCALE,
                    DEFAULT_ZERO,
                    DEFAULT_ZERO));
        }
        return List.copyOf(out);
    }

    private static String resolvePresetParameterId(final String rawId, final Set<String> modelParameters) {
        if (modelParameters == null || modelParameters.isEmpty() || modelParameters.contains(rawId)) {
            return rawId;
        }
        final String modern = LEGACY_PARAMETER_IDS.get(rawId);
        return modern != null && modelParameters.contains(modern) ? modern : rawId;
    }

    static Set<String> modelParameterIds(final CubismModel model) {
        try {
            final Set<String> ids = new LinkedHashSet<>();
            for (var parameter : model.parameters().all()) {
                ids.add(parameter.id().value());
            }
            return Set.copyOf(ids);
        } catch (UnsupportedOperationException unavailable) {
            return Set.of();
        }
    }

    static List<InputPresetEntry> toPresetInputs(final List<PhysicsSettings.InputBinding> inputs) {
        final List<InputPresetEntry> out = new ArrayList<>(inputs.size());
        for (PhysicsSettings.InputBinding input : inputs) {
            out.add(new InputPresetEntry(input.parameterId().value(), input.type(), input.weight(), input.reverse()));
        }
        return List.copyOf(out);
    }

    static NormBounds presetNormalization(final PresetEntry inputPreset, final PresetEntry pendulumPreset) {
        final NormalizationRange position = inputPreset == null ? null : inputPreset.positionNormalization();
        final NormalizationRange angle = inputPreset == null ? null : inputPreset.angleNormalization();
        if (position == null && angle == null) {
            return NormBounds.defaults();
        }
        return new NormBounds(
                position == null ? DEFAULT_NORM_MIN : position.min(),
                position == null ? DEFAULT_NORM_VALUE : position.defaultValue(),
                position == null ? DEFAULT_NORM_MAX : position.max(),
                angle == null ? DEFAULT_NORM_MIN : angle.min(),
                angle == null ? DEFAULT_NORM_VALUE : angle.defaultValue(),
                angle == null ? DEFAULT_NORM_MAX : angle.max());
    }

    static NormBounds parseNormalization(final Object raw, final NormBounds base) {
        if (raw == null) {
            return base;
        }
        final Map<String, Object> map = mapOf(raw, ARG_NORMALIZATION);
        return new NormBounds(
                optionalFloat(map, "positionMin", base.positionMin()),
                optionalFloat(map, "positionDefault", base.positionDefault()),
                optionalFloat(map, "positionMax", base.positionMax()),
                optionalFloat(map, "angleMin", base.angleMin()),
                optionalFloat(map, "angleDefault", base.angleDefault()),
                optionalFloat(map, "angleMax", base.angleMax()));
    }
}
