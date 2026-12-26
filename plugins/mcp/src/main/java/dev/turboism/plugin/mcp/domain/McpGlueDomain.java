package dev.turboism.plugin.mcp.domain;

import static dev.turboism.plugin.mcp.domain.McpArtPathGlueSupport.NoActiveModel;
import static dev.turboism.plugin.mcp.domain.McpArtPathGlueSupport.page;
import static dev.turboism.plugin.mcp.support.McpDomainSupport.envelope;
import static dev.turboism.plugin.mcp.support.McpJsonSupport.safeMessage;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.GlueVertexBinding;
import dev.turboism.sdk.cubism.model.Glues;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** MCP read/write projection of the exact-version Cubism Glue SDK surface. */
public final class McpGlueDomain {

    /** Cross-package constant or field for glues read. */
    public static final String GLUES_READ = "turboism.glues.read";
    /** Cross-package constant or field for glues write. */
    public static final String GLUES_WRITE = "turboism.glues.write";

    static final String GLUE_CAPABILITY_ID = "cubism.editor-model.glue-inspector.write";
    static final List<String> SUPPORTED_VERSIONS =
            ReviewedVersions.since("5.0.00").stream().sorted().toList();

    private static final int DEFAULT_LIMIT = 100;
    private static final int MAX_LIMIT = 200;
    private static final List<String> WRITE_OPERATIONS = List.of(
            "set_name",
            "set_id",
            "set_intensity",
            "set_drawable_a",
            "set_drawable_b",
            "set_vertex_bindings",
            "create",
            "delete");
    private static final McpArtPathGlueSupport SUPPORT =
            new McpArtPathGlueSupport(GLUE_CAPABILITY_ID, SUPPORTED_VERSIONS, "glue", glueSchema(), MAX_LIMIT);

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;

    /**
     * Creates a new {@code McpGlueDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     */
    public McpGlueDomain(final CubismFacade cubism, final McpExecutionBridge execution) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.execution = Objects.requireNonNull(execution, "execution");
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        readDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        readVersionSupport(),
                        execution,
                        this::read),
                McpRegisteredTool.typed(
                        writeDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        writeVersionSupport(),
                        execution,
                        this::write)));
    }

    private static McpVersionSupport readVersionSupport() {
        return SUPPORT.readVersionSupport(
                "Exact-version Editor Glue collection projection.",
                "Exact-version Editor Glue lookup and state projection.");
    }

    private static McpVersionSupport writeVersionSupport() {
        return SUPPORT.writeVersionSupport(
                WRITE_OPERATIONS,
                "Verified selector contracts plus Runtime native Undo and transaction tests; "
                        + "exact-host readiness is tracked separately.");
    }

    private Map<String, Object> read(final Map<String, Object> arguments) {
        return SUPPORT.dispatchRead(
                arguments,
                () -> SUPPORT.safeStateToken(this::context),
                this::list,
                this::get,
                "GLUE_NOT_FOUND",
                "The requested Glue is absent from the active model",
                "The active Cubism version has no admitted Glue reader",
                McpGlueDomain::errorCode);
    }

    private Map<String, Object> list(final Map<String, Object> arguments) {
        only(arguments, "operation", "offset", "limit", McpListQuery.EXPECTED_STATE);
        final int offset = optionalInteger(arguments, "offset", 0, 0, Integer.MAX_VALUE);
        final int limit = optionalInteger(arguments, "limit", DEFAULT_LIMIT, 1, MAX_LIMIT);
        final Context context = context();
        SUPPORT.verifyReadExpectedState(arguments, context);
        return SUPPORT.success(
                "list", context, page(context.glues().all(), offset, limit, context, McpGlueDomain::glue));
    }

    private Map<String, Object> get(final Map<String, Object> arguments) {
        only(arguments, "operation", "id");
        final Context context = context();
        final Glue value = context.glues().find(new GlueId(requiredString(arguments, "id")));
        return SUPPORT.success("get", context, glue(value));
    }

    private Map<String, Object> write(final Map<String, Object> arguments) {
        final Map<String, Object> checked = copyObject(arguments, "arguments");
        final String operation = requiredString(checked, "operation");
        try {
            return envelope(
                    switch (operation) {
                        case "set_name" -> setName(checked);
                        case "set_id" -> setId(checked);
                        case "set_intensity" -> setIntensity(checked);
                        case "set_drawable_a" -> setDrawable(checked, true);
                        case "set_drawable_b" -> setDrawable(checked, false);
                        case "set_vertex_bindings" -> setVertexBindings(checked);
                        case "create" -> create(checked);
                        case "delete" -> delete(checked);
                        default ->
                            SUPPORT.writeFailure(
                                    operation,
                                    "NOT_APPLIED",
                                    "INVALID_ARGUMENT",
                                    "operation must be set_name, set_id, set_intensity, set_drawable_a, "
                                            + "set_drawable_b, set_vertex_bindings, create, or delete",
                                    null,
                                    null);
                    });
        } catch (McpDomainSupport.Stale failure) {
            return envelope(SUPPORT.writeFailure(
                    operation,
                    "REJECTED_STALE",
                    "STALE_STATE",
                    failure.getMessage(),
                    null,
                    SUPPORT.safeStateToken(this::context)));
        } catch (java.util.NoSuchElementException failure) {
            return envelope(SUPPORT.writeFailure(
                    operation,
                    "NOT_APPLIED",
                    "create".equals(operation) ? "ART_MESH_NOT_FOUND" : "GLUE_NOT_FOUND",
                    "create".equals(operation)
                            ? safeMessage(failure)
                            : "The requested Glue is absent from the active model",
                    SUPPORT.target(arguments.get("id")),
                    SUPPORT.safeStateToken(this::context)));
        } catch (dev.turboism.sdk.permission.CubismPermissionException | SecurityException failure) {
            return envelope(SUPPORT.writeFailure(
                    operation,
                    "NOT_APPLIED",
                    "PERMISSION_DENIED",
                    "The MCP plugin is not permitted to modify the active Cubism model",
                    SUPPORT.target(arguments.get("id")),
                    SUPPORT.safeStateToken(this::context)));
        } catch (UnsupportedOperationException failure) {
            return envelope(SUPPORT.writeFailure(
                    operation,
                    "UNAVAILABLE",
                    "NO_VERIFIED_PROVIDER",
                    "The active Cubism version has no admitted Glue writer",
                    SUPPORT.target(arguments.get("id")),
                    SUPPORT.safeStateToken(this::context)));
        } catch (IllegalArgumentException failure) {
            return envelope(SUPPORT.writeFailure(
                    operation,
                    "NOT_APPLIED",
                    "INVALID_ARGUMENT",
                    safeMessage(failure),
                    SUPPORT.target(arguments.get("id")),
                    SUPPORT.safeStateToken(this::context)));
        } catch (IllegalStateException failure) {
            final boolean stale =
                    safeMessage(failure).toLowerCase(java.util.Locale.ROOT).contains("stale");
            return envelope(SUPPORT.writeFailure(
                    operation,
                    stale ? "REJECTED_STALE" : "OUTCOME_UNKNOWN",
                    stale ? "STALE_REFERENCE" : "WRITE_FAILED",
                    stale
                            ? "The Glue reference became stale before the write completed"
                            : "The Glue write outcome could not be proven",
                    SUPPORT.target(arguments.get("id")),
                    SUPPORT.safeStateToken(this::context)));
        } catch (RuntimeException failure) {
            return envelope(SUPPORT.writeFailure(
                    operation,
                    "OUTCOME_UNKNOWN",
                    "WRITE_FAILED",
                    "The Glue write outcome could not be proven",
                    SUPPORT.target(arguments.get("id")),
                    SUPPORT.safeStateToken(this::context)));
        }
    }

    private Map<String, Object> setName(final Map<String, Object> arguments) {
        only(arguments, "operation", "id", "name", "expectedState");
        final String requested = requiredBoundedString(arguments, "name", 1, 1024);
        return mutate(arguments, "set_name", requiredString(arguments, "id"), value -> value.setName(requested));
    }

    private Map<String, Object> setId(final Map<String, Object> arguments) {
        only(arguments, "operation", "id", "newId", "expectedState");
        final String newId = requiredBoundedString(arguments, "newId", 1, 256);
        return mutate(arguments, "set_id", newId, value -> value.setId(new GlueId(newId)));
    }

    private Map<String, Object> setDrawable(final Map<String, Object> arguments, final boolean first) {
        only(arguments, "operation", "id", "drawableId", "expectedState");
        final String drawableId = requiredBoundedString(arguments, "drawableId", 1, 256);
        return mutate(
                arguments, first ? "set_drawable_a" : "set_drawable_b", requiredString(arguments, "id"), value -> {
                    if (first) {
                        value.setDrawableA(new ArtMeshId(drawableId));
                    } else {
                        value.setDrawableB(new ArtMeshId(drawableId));
                    }
                });
    }

    private Map<String, Object> setIntensity(final Map<String, Object> arguments) {
        only(arguments, "operation", "id", "intensity", "expectedState");
        final float intensity = requiredFloat(arguments, "intensity", 0.0F, 1.0F);
        return mutate(
                arguments, "set_intensity", requiredString(arguments, "id"), value -> value.setIntensity(intensity));
    }

    private Map<String, Object> setVertexBindings(final Map<String, Object> arguments) {
        only(arguments, "operation", "id", "vertexBindings", "expectedState");
        final List<GlueVertexBinding> bindings = requiredVertexBindings(arguments, "vertexBindings");
        return mutate(
                arguments,
                "set_vertex_bindings",
                requiredString(arguments, "id"),
                value -> value.setVertexBindings(bindings));
    }

    private Map<String, Object> create(final Map<String, Object> arguments) {
        only(arguments, "operation", "name", "drawableAId", "drawableBId", "vertexBindings", "expectedState");
        final String name = requiredBoundedString(arguments, "name", 1, 1024);
        final String drawableAId = requiredBoundedString(arguments, "drawableAId", 1, 256);
        final String drawableBId = requiredBoundedString(arguments, "drawableBId", 1, 256);
        final List<GlueVertexBinding> vertexBindings =
                arguments.containsKey("vertexBindings") ? requiredVertexBindings(arguments, "vertexBindings") : null;
        final Context beforeContext = context();
        SUPPORT.requireExpectedState(arguments.get("expectedState"), beforeContext);
        final Glue created = vertexBindings == null
                ? beforeContext.glues().create(name, new ArtMeshId(drawableAId), new ArtMeshId(drawableBId))
                : beforeContext
                        .glues()
                        .create(name, new ArtMeshId(drawableAId), new ArtMeshId(drawableBId), vertexBindings);
        final String createdId = created.id().value();
        final Context afterContext = context();
        final Map<String, Object> after = glue(afterContext.glues().find(new GlueId(createdId)));
        return SUPPORT.writeSuccess(
                "create", "APPLIED", SUPPORT.target(createdId), null, after, beforeContext, afterContext);
    }

    private Map<String, Object> delete(final Map<String, Object> arguments) {
        only(arguments, "operation", "id", "expectedState");
        final String id = requiredBoundedString(arguments, "id", 1, 256);
        final Context beforeContext = context();
        SUPPORT.requireExpectedState(arguments.get("expectedState"), beforeContext);
        final Glue existing = beforeContext.glues().find(new GlueId(id));
        final Map<String, Object> before = glue(existing);
        beforeContext.glues().remove(new GlueId(id));
        final Context afterContext = context();
        final boolean stillPresent = afterContext.glues().all().stream()
                .anyMatch(value -> value.id().value().equals(id));
        if (stillPresent) {
            return SUPPORT.writeFailure(
                    "delete",
                    "OUTCOME_UNKNOWN",
                    "WRITE_FAILED",
                    "The Glue remained present after delete",
                    SUPPORT.target(id),
                    SUPPORT.stateToken(afterContext));
        }
        return SUPPORT.writeSuccess("delete", "APPLIED", SUPPORT.target(id), before, null, beforeContext, afterContext);
    }

    private Map<String, Object> mutate(
            final Map<String, Object> arguments,
            final String operation,
            final String readbackId,
            final java.util.function.Consumer<Glue> mutation) {
        final Context beforeContext = context();
        SUPPORT.requireExpectedState(arguments.get("expectedState"), beforeContext);
        final String originalId = requiredString(arguments, "id");
        final Glue value = beforeContext.glues().find(new GlueId(originalId));
        final Map<String, Object> before = glue(value);
        try {
            Objects.requireNonNull(mutation, "mutation").accept(value);
        } catch (dev.turboism.sdk.permission.CubismPermissionException
                | SecurityException
                | IllegalArgumentException
                | UnsupportedOperationException failure) {
            throw failure;
        } catch (IllegalStateException failure) {
            if (safeMessage(failure).toLowerCase(java.util.Locale.ROOT).contains("stale")) {
                throw failure;
            }
            return mutationFailure(operation, originalId, readbackId, before, failure);
        } catch (RuntimeException failure) {
            return mutationFailure(operation, originalId, readbackId, before, failure);
        }
        final Context afterContext = context();
        final Map<String, Object> after = glue(afterContext.glues().find(new GlueId(readbackId)));
        final String outcome = before.equals(after) ? "NO_CHANGE" : "APPLIED";
        return SUPPORT.writeSuccess(
                operation, outcome, SUPPORT.target(originalId), before, after, beforeContext, afterContext);
    }

    private Map<String, Object> mutationFailure(
            final String operation,
            final String originalId,
            final String readbackId,
            final Map<String, Object> before,
            final RuntimeException failure) {
        try {
            final Context afterContext = context();
            final Glue current = findAfterFailure(afterContext.glues(), originalId, readbackId);
            final Map<String, Object> readback = glue(current);
            final boolean restored = before.equals(readback);
            return SUPPORT.writeFailure(
                    operation,
                    restored ? "ROLLED_BACK" : "OUTCOME_UNKNOWN",
                    restored ? "WRITE_ROLLED_BACK" : "WRITE_FAILED",
                    restored
                            ? "The Glue write failed and restoration was verified"
                            : "The Glue write failed and restoration could not be verified",
                    SUPPORT.target(originalId),
                    SUPPORT.stateToken(afterContext));
        } catch (RuntimeException readbackFailure) {
            return SUPPORT.writeFailure(
                    operation,
                    "OUTCOME_UNKNOWN",
                    "WRITE_FAILED",
                    "The Glue write failed and the resulting state could not be read",
                    SUPPORT.target(originalId),
                    SUPPORT.safeStateToken(this::context));
        }
    }

    private static Glue findAfterFailure(final Glues glues, final String originalId, final String readbackId) {
        try {
            return glues.find(new GlueId(readbackId));
        } catch (java.util.NoSuchElementException absentAtReadbackId) {
            if (readbackId.equals(originalId)) throw absentAtReadbackId;
            return glues.find(new GlueId(originalId));
        }
    }

    private Context context() {
        final DocumentSnapshot document =
                cubism.activeModelDocument().orElseThrow(() -> new NoActiveModel("No active Cubism model document"));
        final ModelSnapshot modelSnapshot =
                cubism.activeModel().orElseThrow(() -> new NoActiveModel("No active Cubism model"));
        final CubismModel model = cubism.model().active();
        final Glues glues = Objects.requireNonNull(model.glues(), "glues");
        final String providerVersion = glues.providerVersion()
                .filter(SUPPORTED_VERSIONS::contains)
                .orElseThrow(() -> new UnsupportedOperationException("No exact-version Editor Glue provider is bound"));
        final HistorySnapshot history = Objects.requireNonNull(cubism.history().snapshot(), "history snapshot");
        return new Context(document, modelSnapshot, glues, providerVersion, history);
    }

    private static Map<String, Object> glue(final Glue value) {
        final Glue checked = Objects.requireNonNull(value, "glue");
        return linked(
                entry("id", checked.id().value()),
                entry("name", checked.name()),
                entry("index", checked.index()),
                entry("intensity", checked.intensity()),
                entry("drawableAId", checked.drawableAId().value()),
                entry("drawableBId", checked.drawableBId().value()),
                entry(
                        "parameterIds",
                        checked.parameterIds().stream().map(id -> id.value()).toList()),
                entry(
                        "vertexBindings",
                        checked.vertexBindings().stream()
                                .map(McpGlueDomain::vertexBinding)
                                .toList()),
                entry("availability", "AVAILABLE"));
    }

    private static Map<String, Object> vertexBinding(final GlueVertexBinding binding) {
        return linked(
                entry("vertexIndexA", binding.vertexIndexA()),
                entry("vertexIndexB", binding.vertexIndexB()),
                entry("weightA", binding.weightA()),
                entry("weightB", binding.weightB()));
    }

    private static Map<String, Object> readDefinition() {
        return immutableMap(
                entry("name", GLUES_READ),
                entry("title", "Read Cubism Glues"),
                entry(
                        "description",
                        "Lists or reads Glue authoring state from the active Cubism model. The same closed contract is"
                                + " exact-routed for reviewed Cubism Editor 5.0.00 through 5.3.04."),
                entry(
                        "inputSchema",
                        oneOf(
                                object(
                                        linked(
                                                entry("operation", constant("list")),
                                                entry("offset", nonNegativeInteger()),
                                                entry("limit", integer(1, MAX_LIMIT)),
                                                entry(
                                                        McpListQuery.EXPECTED_STATE,
                                                        oneOf(McpExpectedState.schema(), SUPPORT.stateTokenSchema()))),
                                        List.of("operation")),
                                object(
                                        linked(entry("operation", constant("get")), entry("id", text(1, 256))),
                                        List.of("operation", "id")))),
                entry("outputSchema", SUPPORT.readOutputSchema()),
                entry(
                        "annotations",
                        immutableMap(
                                entry("readOnlyHint", true),
                                entry("destructiveHint", false),
                                entry("idempotentHint", true))));
    }

    private static Map<String, Object> writeDefinition() {
        return immutableMap(
                entry("name", GLUES_WRITE),
                entry("title", "Write Cubism Glue"),
                entry(
                        "description",
                        "Applies one Undo-aware Glue authoring mutation (including create and delete) to the active"
                                + " model. The exact provider is admitted independently for reviewed Cubism Editor"
                                + " 5.0.00 through 5.3.05."),
                entry(
                        "inputSchema",
                        oneOf(
                                object(
                                        linked(
                                                entry("operation", constant("set_name")),
                                                entry("id", text(1, 256)),
                                                entry("name", text(1, 1024)),
                                                entry("expectedState", SUPPORT.stateTokenSchema())),
                                        List.of("operation", "id", "name")),
                                object(
                                        linked(
                                                entry("operation", constant("set_id")),
                                                entry("id", text(1, 256)),
                                                entry("newId", text(1, 256)),
                                                entry("expectedState", SUPPORT.stateTokenSchema())),
                                        List.of("operation", "id", "newId")),
                                object(
                                        linked(
                                                entry("operation", constant("set_intensity")),
                                                entry("id", text(1, 256)),
                                                entry(
                                                        "intensity",
                                                        immutableMap(
                                                                entry("type", "number"),
                                                                entry("minimum", 0.0),
                                                                entry("maximum", 1.0))),
                                                entry("expectedState", SUPPORT.stateTokenSchema())),
                                        List.of("operation", "id", "intensity")),
                                object(
                                        linked(
                                                entry("operation", constant("set_drawable_a")),
                                                entry("id", text(1, 256)),
                                                entry("drawableId", text(1, 256)),
                                                entry("expectedState", SUPPORT.stateTokenSchema())),
                                        List.of("operation", "id", "drawableId")),
                                object(
                                        linked(
                                                entry("operation", constant("set_drawable_b")),
                                                entry("id", text(1, 256)),
                                                entry("drawableId", text(1, 256)),
                                                entry("expectedState", SUPPORT.stateTokenSchema())),
                                        List.of("operation", "id", "drawableId")),
                                object(
                                        linked(
                                                entry("operation", constant("set_vertex_bindings")),
                                                entry("id", text(1, 256)),
                                                entry("vertexBindings", array(vertexBindingSchema())),
                                                entry("expectedState", SUPPORT.stateTokenSchema())),
                                        List.of("operation", "id", "vertexBindings")),
                                object(
                                        linked(
                                                entry("operation", constant("create")),
                                                entry("name", text(1, 1024)),
                                                entry("drawableAId", text(1, 256)),
                                                entry("drawableBId", text(1, 256)),
                                                entry("vertexBindings", array(vertexBindingSchema())),
                                                entry("expectedState", SUPPORT.stateTokenSchema())),
                                        List.of("operation", "name", "drawableAId", "drawableBId")),
                                object(
                                        linked(
                                                entry("operation", constant("delete")),
                                                entry("id", text(1, 256)),
                                                entry("expectedState", SUPPORT.stateTokenSchema())),
                                        List.of("operation", "id")))),
                entry("outputSchema", SUPPORT.writeOutputSchema(WRITE_OPERATIONS)),
                entry(
                        "annotations",
                        immutableMap(
                                entry("readOnlyHint", false),
                                entry("destructiveHint", false),
                                entry("idempotentHint", true))));
    }

    private static Map<String, Object> glueSchema() {
        return object(
                linked(
                        entry("id", stringSchema()),
                        entry("name", stringSchema()),
                        entry("index", nonNegativeInteger()),
                        entry("intensity", numberSchema()),
                        entry("drawableAId", stringSchema()),
                        entry("drawableBId", stringSchema()),
                        entry("parameterIds", array(stringSchema())),
                        entry("vertexBindings", array(vertexBindingSchema())),
                        entry("availability", constant("AVAILABLE"))),
                List.of(
                        "id",
                        "name",
                        "index",
                        "intensity",
                        "drawableAId",
                        "drawableBId",
                        "parameterIds",
                        "vertexBindings",
                        "availability"));
    }

    private static Map<String, Object> vertexBindingSchema() {
        return object(
                linked(
                        entry("vertexIndexA", nonNegativeInteger()),
                        entry("vertexIndexB", nonNegativeInteger()),
                        entry(
                                "weightA",
                                immutableMap(entry("type", "number"), entry("minimum", 0.0), entry("maximum", 1.0))),
                        entry(
                                "weightB",
                                immutableMap(entry("type", "number"), entry("minimum", 0.0), entry("maximum", 1.0)))),
                List.of("vertexIndexA", "vertexIndexB", "weightA", "weightB"));
    }

    private static String requiredString(final Map<String, Object> values, final String key) {
        final Object value = values.get(key);
        if (!(value instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException(key + " must be a non-blank string");
        }
        return text;
    }

    private static String requiredBoundedString(
            final Map<String, Object> values, final String key, final int minimum, final int maximum) {
        final String value = requiredString(values, key);
        if (value.length() < minimum || value.length() > maximum) {
            throw new IllegalArgumentException(key + " is outside the supported length");
        }
        return value;
    }

    private static int optionalInteger(
            final Map<String, Object> values,
            final String key,
            final int defaultValue,
            final int minimum,
            final int maximum) {
        if (!values.containsKey(key)) return defaultValue;
        final Object value = values.get(key);
        if (!(value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long)) {
            throw new IllegalArgumentException(key + " must be an integer");
        }
        final long number = ((Number) value).longValue();
        if (number < minimum || number > maximum) {
            throw new IllegalArgumentException(key + " is outside the supported range");
        }
        return (int) number;
    }

    private static void only(final Map<String, Object> values, final String... names) {
        final List<String> allowed = List.of(names);
        for (String key : values.keySet()) {
            if (!allowed.contains(key)) {
                throw new IllegalArgumentException("unsupported argument: " + key);
            }
        }
    }

    private static Map<String, Object> copyObject(final Map<String, Object> value, final String label) {
        Objects.requireNonNull(value, label);
        return Collections.unmodifiableMap(new LinkedHashMap<>(value));
    }

    private static Map<String, Object> copyObject(final Object value, final String label) {
        if (!(value instanceof Map<?, ?> raw)) {
            throw new IllegalArgumentException(label + " must be an object");
        }
        final LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : raw.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                throw new IllegalArgumentException(label + " contains a non-string key");
            }
            result.put(key, entry.getValue());
        }
        return Collections.unmodifiableMap(result);
    }

    private static List<GlueVertexBinding> requiredVertexBindings(final Map<String, Object> values, final String key) {
        final Object raw = values.get(key);
        if (!(raw instanceof List<?> items)) {
            throw new IllegalArgumentException(key + " must be an array");
        }
        final ArrayList<GlueVertexBinding> result = new ArrayList<>(items.size());
        for (int index = 0; index < items.size(); index++) {
            final Map<String, Object> item = copyObject(items.get(index), key + "[" + index + "]");
            only(item, "vertexIndexA", "vertexIndexB", "weightA", "weightB");
            result.add(new GlueVertexBinding(
                    requiredInteger(item, "vertexIndexA", 0, Integer.MAX_VALUE),
                    requiredInteger(item, "vertexIndexB", 0, Integer.MAX_VALUE),
                    requiredFloat(item, "weightA", 0.0F, 1.0F),
                    requiredFloat(item, "weightB", 0.0F, 1.0F)));
        }
        return List.copyOf(result);
    }

    private static int requiredInteger(
            final Map<String, Object> values, final String key, final int minimum, final int maximum) {
        if (!values.containsKey(key)) {
            throw new IllegalArgumentException(key + " is required");
        }
        return optionalInteger(values, key, minimum, minimum, maximum);
    }

    private static float requiredFloat(
            final Map<String, Object> values, final String key, final float minimum, final float maximum) {
        final Object value = values.get(key);
        if (!(value instanceof Number number)) {
            throw new IllegalArgumentException(key + " must be a number");
        }
        final double raw = number.doubleValue();
        if (!Double.isFinite(raw) || raw < minimum || raw > maximum) {
            throw new IllegalArgumentException(key + " is outside the supported range");
        }
        final float result = number.floatValue();
        if (!Float.isFinite(result)) {
            throw new IllegalArgumentException(key + " must be finite");
        }
        return result;
    }

    private static String errorCode(final RuntimeException failure) {
        if (failure instanceof IllegalArgumentException) return "INVALID_ARGUMENT";
        if (failure instanceof UnsupportedOperationException) return "NO_VERIFIED_PROVIDER";
        return "UNAVAILABLE";
    }

    private record Context(
            DocumentSnapshot document,
            ModelSnapshot modelSnapshot,
            Glues glues,
            String providerVersion,
            HistorySnapshot history)
            implements McpArtPathGlueSupport.StateView {}
}
