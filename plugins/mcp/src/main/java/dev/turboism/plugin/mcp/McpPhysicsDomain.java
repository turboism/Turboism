package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;
import static dev.turboism.plugin.mcp.McpWriteResults.envelope;

import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.model.PhysicsSettingsSource;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/** Exposes Cubism physics pendulum settings read and structured write operations. */
final class McpPhysicsDomain {

    static final String READ = "turboism.physics.read";
    static final String APPLY = "turboism.physics.apply";

    private static final String MODE_UPSERT = "upsert";
    private static final String MODE_REPLACE = "replace";
    private static final String MODE_DELETE = "delete";
    private static final List<String> MODES = List.of(MODE_UPSERT, MODE_REPLACE, MODE_DELETE);
    private static final List<String> SOURCE_TYPES = List.of("X", "Y", "ANGLE");
    private static final int MAX_GROUPS = 128;
    private static final int MAX_BINDINGS = 64;
    private static final int MAX_VERTICES = 32;
    private static final int MAX_ID_LENGTH = 256;
    private static final float DEFAULT_NORM_MIN = -10.0F;
    private static final float DEFAULT_NORM_VALUE = 0.0F;
    private static final float DEFAULT_NORM_MAX = 10.0F;
    private static final float DEFAULT_WEIGHT = 100.0F;
    private static final float DEFAULT_SCALE = 1.0F;
    private static final float DEFAULT_ZERO = 0.0F;
    private static final float DEFAULT_MOBILITY = 0.9F;
    private static final float DEFAULT_DELAY = 0.9F;
    private static final float DEFAULT_ACCELERATION = 1.0F;
    private static final float DEFAULT_RADIUS = 10.0F;
    private static final int DEFAULT_VERTEX_INDEX = 1;
    private static final int MIN_FPS = 1;
    private static final int MAX_FPS = 240;

    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> contextSupplier;

    McpPhysicsDomain(
            final McpExecutionBridge execution, final Supplier<McpStoredAuthoringDomain.Context> contextSupplier) {
        this.execution = Objects.requireNonNull(execution, "execution");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
    }

    McpToolCatalog tools() {
        final List<String> versions =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        readDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.physics.read",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "physics_read",
                                        McpOperationEffect.READ,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Reads active model physics gravity, wind, FPS, and pendulum groups."))),
                        execution,
                        this::read),
                McpRegisteredTool.typed(
                        applyDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.physics.read",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "physics_apply",
                                        McpOperationEffect.UNDOABLE_WRITE,
                                        false,
                                        McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                        versions,
                                        "Upserts, deletes, or replaces active model physics pendulum groups."))),
                        execution,
                        this::apply)));
    }

    private Map<String, Object> read(final Map<String, Object> args) {
        try {
            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            final PhysicsSettings settings = active.model().physicsSettings();
            return envelope(project(settings, active.binding()));
        } catch (RuntimeException failure) {
            return error(failure);
        }
    }

    private Map<String, Object> apply(final Map<String, Object> args) {
        try {
            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            final CubismModel model = active.model();
            final PhysicsSettings existing = model.physicsSettings();
            final String mode =
                    args.containsKey("mode") ? McpDomainSupport.text(args.get("mode"), MAX_ID_LENGTH) : MODE_UPSERT;
            if (!MODES.contains(mode)) {
                throw new IllegalArgumentException("mode must be upsert, replace, or delete");
            }
            final float gravityX = optionalFloat(args, "gravityX", existing.gravityX());
            final float gravityY = optionalFloat(args, "gravityY", existing.gravityY());
            final float windX = optionalFloat(args, "windX", existing.windX());
            final float windY = optionalFloat(args, "windY", existing.windY());
            final Integer settingFps = args.containsKey("settingFps")
                    ? (args.get("settingFps") == null ? null : boundedInt(args.get("settingFps"), MIN_FPS, MAX_FPS))
                    : existing.settingFps();

            final Map<String, PhysicsSettings.GroupSpec> nextById = new LinkedHashMap<>();
            if (!MODE_REPLACE.equals(mode)) {
                for (PhysicsSettingsSource source : existing.sources()) {
                    nextById.put(source.id(), toGroupSpec(source));
                }
            }
            if (MODE_DELETE.equals(mode)) {
                final Set<String> toDelete = parseIdSet(args.get("groupIds"));
                if (toDelete.isEmpty()) {
                    throw new IllegalArgumentException("delete mode requires non-empty groupIds");
                }
                for (String id : toDelete) {
                    nextById.remove(id);
                }
            } else if (args.containsKey("groups")) {
                final List<PhysicsSettings.GroupSpec> parsed = parseGroups(args.get("groups"));
                for (PhysicsSettings.GroupSpec group : parsed) {
                    nextById.put(group.id(), group);
                }
            } else if (MODE_REPLACE.equals(mode)) {
                // Allow replace with omitted groups to clear all groups cleanly.
            }

            final PhysicsSettings.DocumentSpec document = new PhysicsSettings.DocumentSpec(
                    gravityX, gravityY, windX, windY, settingFps, List.copyOf(nextById.values()));
            model.replacePhysicsSettings(document);
            final PhysicsSettings updated = model.physicsSettings();
            return envelope(project(updated, contextSupplier.get().binding()));
        } catch (RuntimeException failure) {
            return error(failure);
        }
    }

    private static PhysicsSettings.GroupSpec toGroupSpec(final PhysicsSettingsSource source) {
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
                source.vertices());
    }

    private static Map<String, Object> project(final PhysicsSettings settings, final Map<String, Object> state) {
        final List<Map<String, Object>> groups = new ArrayList<>();
        for (PhysicsSettingsSource source : settings.sources()) {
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
                                    .map(in -> linked(
                                            entry(
                                                    "parameterId",
                                                    in.parameterId().value()),
                                            entry("type", in.type()),
                                            entry("weight", (double) in.weight()),
                                            entry("reverse", in.reverse()),
                                            entry("angleScale", (double) in.angleScale()),
                                            entry("translationScaleX", (double) in.translationScaleX()),
                                            entry("translationScaleY", (double) in.translationScaleY())))
                                    .toList()),
                    entry(
                            "outputs",
                            source.outputs().stream()
                                    .map(out -> linked(
                                            entry(
                                                    "parameterId",
                                                    out.parameterId().value()),
                                            entry("vertexIndex", out.vertexIndex()),
                                            entry("type", out.type()),
                                            entry("weight", (double) out.weight()),
                                            entry("reverse", out.reverse()),
                                            entry("angleScale", (double) out.angleScale()),
                                            entry("translationScaleX", (double) out.translationScaleX()),
                                            entry("translationScaleY", (double) out.translationScaleY())))
                                    .toList()),
                    entry(
                            "vertices",
                            source.vertices().stream()
                                    .map(v -> linked(
                                            entry("x", (double) v.x()),
                                            entry("y", (double) v.y()),
                                            entry("mobility", (double) v.mobility()),
                                            entry("delay", (double) v.delay()),
                                            entry("acceleration", (double) v.acceleration()),
                                            entry("radius", (double) v.radius())))
                                    .toList())));
        }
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

    private static List<PhysicsSettings.GroupSpec> parseGroups(final Object raw) {
        if (!(raw instanceof List<?> list) || list.size() > MAX_GROUPS) {
            throw new IllegalArgumentException("groups must be a list of at most " + MAX_GROUPS + " physics groups");
        }
        final List<PhysicsSettings.GroupSpec> result = new ArrayList<>(list.size());
        for (Object item : list) {
            final Map<String, Object> map = mapOf(item, "group");
            final String id = McpDomainSupport.text(map.get("id"), MAX_ID_LENGTH);
            final String name = map.containsKey("name") ? McpDomainSupport.text(map.get("name"), MAX_ID_LENGTH) : id;
            final boolean enabled = !Boolean.FALSE.equals(map.get("enabled"));
            final Map<String, Object> norm =
                    map.containsKey("normalization") ? mapOf(map.get("normalization"), "normalization") : Map.of();
            final float posMin = optionalFloat(norm, "positionMin", DEFAULT_NORM_MIN);
            final float posDef = optionalFloat(norm, "positionDefault", DEFAULT_NORM_VALUE);
            final float posMax = optionalFloat(norm, "positionMax", DEFAULT_NORM_MAX);
            final float angMin = optionalFloat(norm, "angleMin", DEFAULT_NORM_MIN);
            final float angDef = optionalFloat(norm, "angleDefault", DEFAULT_NORM_VALUE);
            final float angMax = optionalFloat(norm, "angleMax", DEFAULT_NORM_MAX);
            final List<PhysicsSettings.InputBinding> inputs = parseInputs(map.get("inputs"));
            final List<PhysicsSettings.OutputBinding> outputs = parseOutputs(map.get("outputs"));
            final List<PhysicsSettings.PendulumVertex> vertices = parseVertices(map.get("vertices"));
            result.add(new PhysicsSettings.GroupSpec(
                    id, name, enabled, posMin, posDef, posMax, angMin, angDef, angMax, inputs, outputs, vertices));
        }
        return result;
    }

    private static List<PhysicsSettings.InputBinding> parseInputs(final Object raw) {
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

    private static List<PhysicsSettings.OutputBinding> parseOutputs(final Object raw) {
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
            out.add(new PhysicsSettings.OutputBinding(
                    new ParameterId(McpDomainSupport.text(map.get("parameterId"), MAX_ID_LENGTH)),
                    vertexIndex,
                    parseType(map.get("type")),
                    optionalFloat(map, "weight", DEFAULT_WEIGHT),
                    Boolean.TRUE.equals(map.get("reverse")),
                    optionalFloat(map, "angleScale", DEFAULT_SCALE),
                    optionalFloat(map, "translationScaleX", DEFAULT_ZERO),
                    optionalFloat(map, "translationScaleY", DEFAULT_ZERO)));
        }
        return out;
    }

    private static List<PhysicsSettings.PendulumVertex> parseVertices(final Object raw) {
        if (raw == null) {
            return List.of(
                    new PhysicsSettings.PendulumVertex(
                            DEFAULT_ZERO, DEFAULT_ZERO, DEFAULT_ZERO, DEFAULT_ZERO, DEFAULT_ACCELERATION, DEFAULT_ZERO),
                    new PhysicsSettings.PendulumVertex(
                            DEFAULT_ZERO,
                            DEFAULT_RADIUS,
                            DEFAULT_MOBILITY,
                            DEFAULT_DELAY,
                            DEFAULT_ACCELERATION,
                            DEFAULT_RADIUS));
        }
        if (!(raw instanceof List<?> list) || list.size() < 2 || list.size() > MAX_VERTICES) {
            throw new IllegalArgumentException("vertices must contain 2.." + MAX_VERTICES + " pendulum points");
        }
        final List<PhysicsSettings.PendulumVertex> out = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            final Map<String, Object> map = mapOf(list.get(i), "vertex");
            final float defaultRadius = i == 0 ? DEFAULT_ZERO : DEFAULT_RADIUS;
            out.add(new PhysicsSettings.PendulumVertex(
                    optionalFloat(map, "x", DEFAULT_ZERO),
                    optionalFloat(map, "y", i * DEFAULT_RADIUS),
                    optionalFloat(map, "mobility", i == 0 ? DEFAULT_ZERO : DEFAULT_MOBILITY),
                    optionalFloat(map, "delay", i == 0 ? DEFAULT_ZERO : DEFAULT_DELAY),
                    optionalFloat(map, "acceleration", DEFAULT_ACCELERATION),
                    optionalFloat(map, "radius", defaultRadius)));
        }
        return out;
    }

    private static Set<String> parseIdSet(final Object raw) {
        if (!(raw instanceof List<?> list) || list.size() > MAX_GROUPS) {
            throw new IllegalArgumentException("groupIds must be a list of at most " + MAX_GROUPS + " IDs");
        }
        final Set<String> ids = new LinkedHashSet<>();
        for (Object item : list) {
            ids.add(McpDomainSupport.text(item, MAX_ID_LENGTH));
        }
        return ids;
    }

    private static String parseType(final Object raw) {
        if (raw == null) return "X";
        final String text = McpDomainSupport.text(raw, 32).toUpperCase(Locale.ROOT);
        if (!SOURCE_TYPES.contains(text)) {
            throw new IllegalArgumentException("type must be X, Y, or ANGLE");
        }
        return text;
    }

    private static float optionalFloat(final Map<String, Object> map, final String key, final float fallback) {
        if (!map.containsKey(key) || map.get(key) == null) return fallback;
        if (!(map.get(key) instanceof Number n) || !Float.isFinite(n.floatValue())) {
            throw new IllegalArgumentException(key + " must be a finite number");
        }
        return n.floatValue();
    }

    private static int boundedInt(final Object raw, final int min, final int max) {
        if (!(raw instanceof Number n)) throw new IllegalArgumentException("Expected integer");
        final int value = n.intValue();
        if (value < min || value > max) {
            throw new IllegalArgumentException("Integer out of bounds [" + min + ", " + max + "]");
        }
        return value;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> mapOf(final Object raw, final String label) {
        if (!(raw instanceof Map<?, ?> map)) throw new IllegalArgumentException(label + " must be an object");
        return (Map<String, Object>) map;
    }

    private static Map<String, Object> error(final RuntimeException failure) {
        final String code = failure instanceof McpStoredAuthoringDomain.NoModel
                ? "NO_ACTIVE_MODEL"
                : failure instanceof NoSuchElementException
                        ? "NOT_FOUND"
                        : failure instanceof SecurityException
                                        || failure instanceof dev.turboism.sdk.permission.CubismPermissionException
                                ? "PERMISSION_DENIED"
                                : failure instanceof UnsupportedOperationException
                                        ? "UNAVAILABLE"
                                        : failure instanceof IllegalArgumentException
                                                ? "INVALID_ARGUMENT"
                                                : "PHYSICS_FAILED";
        final String msg = failure.getMessage() == null ? code : failure.getMessage();
        return envelope(linked(entry("ok", false), entry("error", code), entry("message", msg)));
    }

    private static Map<String, Object> readDefinition() {
        return linked(
                entry("name", READ),
                entry("title", "Read physics settings"),
                entry(
                        "description",
                        "Reads active Cubism model physics settings including gravity, wind, FPS, and every physics group with full inputs, outputs, normalization, and pendulum vertices."),
                entry("inputSchema", object(Map.of(), List.of())),
                entry("outputSchema", outputSchema()),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", true,
                                "destructiveHint", false,
                                "idempotentHint", true,
                                "openWorldHint", false)));
    }

    private static Map<String, Object> applyDefinition() {
        final Map<String, Object> normSchema = object(
                properties(
                        entry("positionMin", numberSchema()),
                        entry("positionDefault", numberSchema()),
                        entry("positionMax", numberSchema()),
                        entry("angleMin", numberSchema()),
                        entry("angleDefault", numberSchema()),
                        entry("angleMax", numberSchema())),
                List.of());
        final Map<String, Object> inputBindingSchema = object(
                properties(
                        entry("parameterId", text(MAX_ID_LENGTH)),
                        entry("type", enumSchema(SOURCE_TYPES)),
                        entry("weight", numberSchema()),
                        entry("reverse", booleanSchema()),
                        entry("angleScale", numberSchema()),
                        entry("translationScaleX", numberSchema()),
                        entry("translationScaleY", numberSchema())),
                List.of("parameterId"));
        final Map<String, Object> outputBindingSchema = object(
                properties(
                        entry("parameterId", text(MAX_ID_LENGTH)),
                        entry("vertexIndex", Map.of("type", "integer", "minimum", 0, "maximum", MAX_VERTICES - 1)),
                        entry("type", enumSchema(SOURCE_TYPES)),
                        entry("weight", numberSchema()),
                        entry("reverse", booleanSchema()),
                        entry("angleScale", numberSchema()),
                        entry("translationScaleX", numberSchema()),
                        entry("translationScaleY", numberSchema())),
                List.of("parameterId"));
        final Map<String, Object> vertexSchema = object(
                properties(
                        entry("x", numberSchema()),
                        entry("y", numberSchema()),
                        entry("mobility", numberSchema()),
                        entry("delay", numberSchema()),
                        entry("acceleration", numberSchema()),
                        entry("radius", Map.of("type", "number", "minimum", 0))),
                List.of());
        final Map<String, Object> groupSchema = object(
                properties(
                        entry("id", text(MAX_ID_LENGTH)),
                        entry("name", text(MAX_ID_LENGTH)),
                        entry("enabled", booleanSchema()),
                        entry("normalization", normSchema),
                        entry("inputs", boundedArray(inputBindingSchema, MAX_BINDINGS)),
                        entry("outputs", boundedArray(outputBindingSchema, MAX_BINDINGS)),
                        entry("vertices", array(vertexSchema, 2, MAX_VERTICES))),
                List.of("id"));

        return linked(
                entry("name", APPLY),
                entry("title", "Apply physics pendulum settings"),
                entry(
                        "description",
                        "Creates, updates, deletes, or replaces Cubism physics pendulum groups (inputs, outputs, pendulum vertices, gravity, wind, FPS). Use mode='upsert' (default) to add or update groups by id while preserving existing groups, mode='replace' to set the complete list, or mode='delete' with groupIds."),
                entry(
                        "inputSchema",
                        object(
                                properties(
                                        entry("mode", enumSchema(MODES)),
                                        entry("gravityX", numberSchema()),
                                        entry("gravityY", numberSchema()),
                                        entry("windX", numberSchema()),
                                        entry("windY", numberSchema()),
                                        entry(
                                                "settingFps",
                                                nullable(Map.of(
                                                        "type", "integer", "minimum", MIN_FPS, "maximum", MAX_FPS))),
                                        entry("groups", boundedArray(groupSchema, MAX_GROUPS)),
                                        entry("groupIds", boundedArray(text(MAX_ID_LENGTH), MAX_GROUPS))),
                                List.of())),
                entry("outputSchema", outputSchema()),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", false,
                                "destructiveHint", false,
                                "idempotentHint", true,
                                "openWorldHint", false)));
    }

    private static Map<String, Object> outputSchema() {
        final Map<String, Object> okOut = linked(
                entry("type", "object"),
                entry(
                        "properties",
                        properties(
                                entry("ok", constant(true)),
                                entry("state", McpDocumentFileSchemas.state()),
                                entry("gravityX", numberSchema()),
                                entry("gravityY", numberSchema()),
                                entry("windX", numberSchema()),
                                entry("windY", numberSchema()),
                                entry("settingFps", nullable(Map.of("type", "integer"))),
                                entry("groupCount", nonNegativeInteger()),
                                entry("groups", Map.of("type", "array")))),
                entry("required", List.of("ok", "gravityX", "gravityY", "windX", "windY", "groupCount", "groups")),
                entry("additionalProperties", true));
        final Map<String, Object> errOut = object(
                properties(entry("ok", constant(false)), entry("error", text(128)), entry("message", stringSchema())));
        return oneOf(okOut, errOut);
    }
}
