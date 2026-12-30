package dev.turboism.plugin.mcp.domain.mesh;

import static dev.turboism.plugin.mcp.support.McpDomainSupport.requireObject;
import static dev.turboism.plugin.mcp.support.McpDomainSupport.requiredFiniteFloat;
import static dev.turboism.plugin.mcp.support.McpDomainSupport.requiredText;
import static dev.turboism.plugin.mcp.support.McpDomainSupport.wave1Error;
import static dev.turboism.plugin.mcp.support.McpExpectedState.matchesStrictWave1State;
import static dev.turboism.plugin.mcp.support.McpExpectedState.parseStrictWave1State;
import static dev.turboism.plugin.mcp.support.McpExpectedState.strictWave1Schema;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.geometry.McpWarpQuality;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AutoCreateDeformersResult;
import dev.turboism.sdk.cubism.model.AutoDeformerSlot;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.DeformerContainmentReport;
import dev.turboism.sdk.cubism.model.DeformerDeleteAndReflectResult;
import dev.turboism.sdk.cubism.model.DeformerOriginalShape;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Exposes typed Cubism deformer lifecycle operations (auto-create, smart warp expansion, warp
 * reshape, original-shape inspect/restore/update/delete, rotation parameter addition) and read-only
 * evaluated parent-child containment validation on Swing EDT.
 */
public final class McpDeformerLifecycleDomain {

    /** Constant or field for auto create. */
    public static final String AUTO_CREATE = "turboism.deformer.auto_create";
    /** Constant or field for smart expand. */
    public static final String SMART_EXPAND = "turboism.deformer.smart_expand";
    /** Constant or field for reshape. */
    public static final String RESHAPE = "turboism.deformer.reshape";
    /** Constant or field for original shape. */
    public static final String ORIGINAL_SHAPE = "turboism.deformer.original_shape";
    /** Constant or field for add rotation parameter. */
    public static final String ADD_ROTATION_PARAMETER = "turboism.deformer.add_rotation_parameter";
    /** Constant or field for validate containment. */
    public static final String VALIDATE_CONTAINMENT = "turboism.deformer.validate_containment";
    /** Constant or field for delete and reflect. */
    public static final String DELETE_AND_REFLECT = "turboism.deformer.delete_and_reflect";

    /** Constant or field for op auto create. */
    public static final String OP_AUTO_CREATE = "auto_create";
    /** Constant or field for op smart expand. */
    public static final String OP_SMART_EXPAND = "smart_expand";
    /** Constant or field for op reshape. */
    public static final String OP_RESHAPE = "reshape";
    /** Constant or field for op original shape inspect. */
    public static final String OP_ORIGINAL_SHAPE_INSPECT = "inspect";
    /** Constant or field for op original shape restore. */
    public static final String OP_ORIGINAL_SHAPE_RESTORE = "restore";
    /** Constant or field for op original shape update. */
    public static final String OP_ORIGINAL_SHAPE_UPDATE = "update";
    /** Constant or field for op original shape delete. */
    public static final String OP_ORIGINAL_SHAPE_DELETE = "delete";
    /** Constant or field for op original shape set auto refresh. */
    public static final String OP_ORIGINAL_SHAPE_SET_AUTO_REFRESH = "set_auto_refresh";
    /** Constant or field for op original shape lock auto refresh. */
    public static final String OP_ORIGINAL_SHAPE_LOCK_AUTO_REFRESH = "lock_auto_refresh";
    /** Constant or field for op add rotation parameter. */
    public static final String OP_ADD_ROTATION_PARAMETER = "add_rotation_parameter";
    /** Constant or field for op validate containment. */
    public static final String OP_VALIDATE_CONTAINMENT = "validate_containment";
    /** Constant or field for op delete and reflect. */
    public static final String OP_DELETE_AND_REFLECT = "delete_and_reflect";

    private static final List<String> ORIGINAL_SHAPE_OPS = List.of(
            OP_ORIGINAL_SHAPE_INSPECT,
            OP_ORIGINAL_SHAPE_RESTORE,
            OP_ORIGINAL_SHAPE_UPDATE,
            OP_ORIGINAL_SHAPE_DELETE,
            OP_ORIGINAL_SHAPE_SET_AUTO_REFRESH,
            OP_ORIGINAL_SHAPE_LOCK_AUTO_REFRESH);
    private static final List<String> ORIGINAL_SHAPE_CREATION_METHODS = Arrays.stream(
                    DeformerOriginalShape.CreationMethod.values())
            .map(Enum::name)
            .toList();
    private static final List<String> AUTO_SLOTS =
            Arrays.stream(AutoDeformerSlot.values()).map(Enum::name).toList();
    private static final int MAX_ID_LENGTH = 256;
    private static final int MAX_ASSIGNMENTS = 512;

    private static final Set<String> AUTO_CREATE_KEYS = Set.of("expectedState", "assignments");
    private static final Set<String> ASSIGNMENT_KEYS = Set.of("artMeshId", "slot");
    private static final Set<String> SMART_EXPAND_KEYS = Set.of("expectedState", "deformerId");
    private static final Set<String> RESHAPE_KEYS = Set.of("expectedState", "deformerId", "editLevel");
    private static final Set<String> ORIGINAL_SHAPE_KEYS =
            Set.of("expectedState", "operation", "deformerId", "autoRefreshAvailable");
    private static final Set<String> ADD_ROTATION_PARAM_KEYS =
            Set.of("expectedState", "deformerId", "parameterName", "parameterId", "maxAngle");
    private static final Set<String> VALIDATE_CONTAINMENT_KEYS = Set.of("deformerId");
    private static final Set<String> DELETE_AND_REFLECT_KEYS = Set.of("expectedState", "deformerId");
    private static final List<String> CHILD_KINDS = Arrays.stream(ModelObjectKind.values())
            .map(k -> k.name().toLowerCase(Locale.ROOT))
            .toList();

    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> contextSupplier;

    /**
     * Creates a new {@code McpDeformerLifecycleDomain} instance.
     *
     * @param execution the execution
     * @param contextSupplier the context supplier
     */
    public McpDeformerLifecycleDomain(
            final McpExecutionBridge execution, final Supplier<McpStoredAuthoringDomain.Context> contextSupplier) {
        this.execution = Objects.requireNonNull(execution, "execution");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        final List<String> v50 =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        final List<String> v51 =
                ReviewedVersions.since("5.1.00").stream().sorted().toList();
        final List<String> v52 =
                ReviewedVersions.since("5.2.00").stream().sorted().toList();
        final List<String> v53 =
                ReviewedVersions.since("5.3.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        autoCreateDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.deformer.lifecycle.auto-create",
                                v51,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                OP_AUTO_CREATE,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                v51,
                                                "Auto-creates standard head/body deformers from explicit ArtMesh-to-slot assignments inside one native Undo entry."))),
                        execution,
                        this::autoCreate),
                McpRegisteredTool.typed(
                        smartExpandDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.deformer.lifecycle.smart-expand",
                                v53,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                OP_SMART_EXPAND,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                v53,
                                                "Smart-expands a WarpDeformer while preserving child element positions inside one native Undo entry."))),
                        execution,
                        this::smartExpand),
                McpRegisteredTool.typed(
                        reshapeDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.deformer.lifecycle.reshape",
                                v50,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                OP_RESHAPE,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                v50,
                                                "Reshapes a WarpDeformer to a target edit level (1..3) inside one native Undo entry."))),
                        execution,
                        this::reshape),
                McpRegisteredTool.typed(
                        originalShapeDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.deformer.lifecycle.original-shape",
                                v52,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                OP_ORIGINAL_SHAPE_INSPECT,
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                v52,
                                                "Inspects a deformer's recorded original shape availability, geometry, metadata, and auto-refresh state."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_ORIGINAL_SHAPE_RESTORE,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                v52,
                                                "Restores a deformer to its recorded original shape inside one native Undo entry."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_ORIGINAL_SHAPE_UPDATE,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                v52,
                                                "Updates a deformer's recorded original shape from its current state inside one native Undo entry."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_ORIGINAL_SHAPE_DELETE,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                v52,
                                                "Deletes a deformer's recorded original shape inside one native Undo entry."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_ORIGINAL_SHAPE_SET_AUTO_REFRESH,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                v52,
                                                "Sets auto-refresh availability on a deformer's recorded original shape inside one native Undo entry."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_ORIGINAL_SHAPE_LOCK_AUTO_REFRESH,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                v52,
                                                "Locks (disables) auto-refresh on a deformer's recorded original shape inside one native Undo entry."))),
                        execution,
                        this::originalShape),
                McpRegisteredTool.typed(
                        addRotationParameterDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.deformer.lifecycle.rotation-param",
                                v50,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                OP_ADD_ROTATION_PARAMETER,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                v50,
                                                "Creates and binds a rotation parameter to a RotationDeformer inside one native Undo entry."))),
                        execution,
                        this::addRotationParameter),
                McpRegisteredTool.typed(
                        validateContainmentDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.read",
                                v50,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                OP_VALIDATE_CONTAINMENT,
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                v50,
                                                "Runs read-only evaluated parent-child containment validation on one or all WarpDeformers."))),
                        execution,
                        this::validateContainment),
                McpRegisteredTool.typed(
                        deleteAndReflectDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.deformer.lifecycle.delete-and-reflect",
                                v50,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                OP_DELETE_AND_REFLECT,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                v50,
                                                "Reflects a deformer's deformation and parameter keys onto its direct children and deletes the deformer inside one native Undo entry."))),
                        execution,
                        this::deleteAndReflect)));
    }

    private Map<String, Object> autoCreate(final Map<String, Object> args) {
        try {
            if (!AUTO_CREATE_KEYS.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument in deformer.auto_create");
            }
            final Map<String, Object> expectedState = parseStrictWave1State(args.get("expectedState"));
            final Map<ArtMeshId, AutoDeformerSlot> assignments = parseAssignments(args.get("assignments"));
            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            if (!matchesStrictWave1State(expectedState, active.binding())) {
                return staleStateError();
            }
            final AutoCreateDeformersResult result = active.model().deformers().autoCreate(assignments);
            final List<Map<String, Object>> createdDeformers =
                    new ArrayList<>(result.createdDeformers().size());
            result.createdDeformers().forEach((slot, id) -> {
                final Map<String, Object> row = new LinkedHashMap<>();
                row.put("slot", slot.name());
                row.put("deformerId", id.value());
                createdDeformers.add(Collections.unmodifiableMap(row));
            });

            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("operation", OP_AUTO_CREATE);
            output.put("createdCount", createdDeformers.size());
            output.put("createdDeformers", Collections.unmodifiableList(createdDeformers));
            output.put("undoEnvelope", "STANDALONE_NATIVE_UNDO");
            attachReadbackState(output);
            return envelope(Collections.unmodifiableMap(output));
        } catch (RuntimeException failure) {
            return error(failure);
        }
    }

    private Map<String, Object> smartExpand(final Map<String, Object> args) {
        try {
            if (!SMART_EXPAND_KEYS.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument in deformer.smart_expand");
            }
            final Map<String, Object> expectedState = parseStrictWave1State(args.get("expectedState"));
            final DeformerId deformerId = new DeformerId(requiredText(args, "deformerId"));
            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            if (!matchesStrictWave1State(expectedState, active.binding())) {
                return staleStateError();
            }
            final Deformer deformer = active.model().deformers().find(deformerId);
            if (!(deformer instanceof WarpDeformer warp)) {
                throw new IllegalArgumentException("Target deformer is not a WarpDeformer: " + deformerId.value());
            }
            warp.smartExpand();

            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("operation", OP_SMART_EXPAND);
            output.put("deformerId", deformerId.value());
            output.put("undoEnvelope", "STANDALONE_NATIVE_UNDO");
            attachReadbackState(output);
            return envelope(Collections.unmodifiableMap(output));
        } catch (RuntimeException failure) {
            return error(failure);
        }
    }

    private Map<String, Object> reshape(final Map<String, Object> args) {
        try {
            if (!RESHAPE_KEYS.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument in deformer.reshape");
            }
            final Map<String, Object> expectedState = parseStrictWave1State(args.get("expectedState"));
            final DeformerId deformerId = new DeformerId(requiredText(args, "deformerId"));
            final int editLevel = McpDomainSupport.integer(args.get("editLevel"));
            if (editLevel < 1 || editLevel > 3) {
                throw new IllegalArgumentException("editLevel must be between 1 and 3");
            }
            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            if (!matchesStrictWave1State(expectedState, active.binding())) {
                return staleStateError();
            }
            final Deformer deformer = active.model().deformers().find(deformerId);
            if (!(deformer instanceof WarpDeformer warp)) {
                throw new IllegalArgumentException("Target deformer is not a WarpDeformer: " + deformerId.value());
            }
            warp.reshape(editLevel);

            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("operation", OP_RESHAPE);
            output.put("deformerId", deformerId.value());
            output.put("editLevel", editLevel);
            output.put("undoEnvelope", "STANDALONE_NATIVE_UNDO");
            attachReadbackState(output);
            return envelope(Collections.unmodifiableMap(output));
        } catch (RuntimeException failure) {
            return error(failure);
        }
    }

    private Map<String, Object> originalShape(final Map<String, Object> args) {
        try {
            if (!ORIGINAL_SHAPE_KEYS.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument in deformer.original_shape");
            }
            final String operation = requiredText(args, "operation");
            if (!ORIGINAL_SHAPE_OPS.contains(operation)) {
                throw new IllegalArgumentException("operation must be one of " + String.join(", ", ORIGINAL_SHAPE_OPS));
            }
            final DeformerId deformerId = new DeformerId(requiredText(args, "deformerId"));
            final boolean isRead = OP_ORIGINAL_SHAPE_INSPECT.equals(operation);
            final boolean isSetAutoRefresh = OP_ORIGINAL_SHAPE_SET_AUTO_REFRESH.equals(operation);
            final Boolean autoRefreshAvailable;
            if (isSetAutoRefresh) {
                final Object rawFlag = args.get("autoRefreshAvailable");
                if (!(rawFlag instanceof Boolean flag)) {
                    throw new IllegalArgumentException("autoRefreshAvailable must be a boolean for set_auto_refresh");
                }
                autoRefreshAvailable = flag;
            } else {
                if (args.containsKey("autoRefreshAvailable")) {
                    throw new IllegalArgumentException("autoRefreshAvailable is only supported for set_auto_refresh");
                }
                autoRefreshAvailable = null;
            }
            final Map<String, Object> expectedState = isRead ? null : parseStrictWave1State(args.get("expectedState"));

            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            if (!isRead && !matchesStrictWave1State(expectedState, active.binding())) {
                return staleStateError();
            }
            final Deformer deformer = active.model().deformers().find(deformerId);
            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("operation", operation);
            output.put("deformerId", deformerId.value());

            if (isRead) {
                output.put("hasOriginalShape", deformer.hasOriginalShape());
                deformer.originalShape()
                        .ifPresent(snapshot -> output.put("originalShape", serializeOriginalShape(snapshot)));
                output.put("state", active.binding());
                return envelope(Collections.unmodifiableMap(output));
            }

            switch (operation) {
                case OP_ORIGINAL_SHAPE_RESTORE -> deformer.restoreOriginalShape();
                case OP_ORIGINAL_SHAPE_UPDATE -> deformer.updateOriginalShape();
                case OP_ORIGINAL_SHAPE_DELETE -> deformer.deleteOriginalShape();
                case OP_ORIGINAL_SHAPE_SET_AUTO_REFRESH ->
                    deformer.setOriginalShapeAutoRefresh(Boolean.TRUE.equals(autoRefreshAvailable));
                case OP_ORIGINAL_SHAPE_LOCK_AUTO_REFRESH -> deformer.lockOriginalShapeAutoRefresh();
                default -> throw new IllegalArgumentException("Unsupported operation: " + operation);
            }
            output.put("undoEnvelope", "STANDALONE_NATIVE_UNDO");
            try {
                final McpStoredAuthoringDomain.Context after = contextSupplier.get();
                final Deformer refreshed = after.model().deformers().find(deformerId);
                output.put("state", after.binding());
                output.put("hasOriginalShape", refreshed.hasOriginalShape());
                refreshed
                        .originalShape()
                        .ifPresent(snapshot -> output.put("originalShape", serializeOriginalShape(snapshot)));
            } catch (RuntimeException readbackFailure) {
                output.put("readbackUnavailable", true);
            }
            return envelope(Collections.unmodifiableMap(output));
        } catch (RuntimeException failure) {
            return error(failure);
        }
    }

    private Map<String, Object> addRotationParameter(final Map<String, Object> args) {
        try {
            if (!ADD_ROTATION_PARAM_KEYS.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument in deformer.add_rotation_parameter");
            }
            final Map<String, Object> expectedState = parseStrictWave1State(args.get("expectedState"));
            final DeformerId deformerId = new DeformerId(requiredText(args, "deformerId"));
            final String parameterName = requiredText(args, "parameterName");
            final ParameterId parameterId = new ParameterId(requiredText(args, "parameterId"));
            final float maxAngle = requiredFiniteFloat(args, "maxAngle", "add_rotation_parameter");
            if (maxAngle <= 0.0f) {
                throw new IllegalArgumentException("maxAngle must be positive");
            }

            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            if (!matchesStrictWave1State(expectedState, active.binding())) {
                return staleStateError();
            }
            final Deformer deformer = active.model().deformers().find(deformerId);
            if (!(deformer instanceof RotationDeformer rotation)) {
                throw new IllegalArgumentException("Target deformer is not a RotationDeformer: " + deformerId.value());
            }
            final ParameterId created = rotation.addRotationParameter(parameterName, parameterId, maxAngle);

            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("operation", OP_ADD_ROTATION_PARAMETER);
            output.put("deformerId", deformerId.value());
            output.put("parameterName", parameterName);
            output.put("parameterId", created.value());
            output.put("maxAngle", maxAngle);
            output.put("undoEnvelope", "STANDALONE_NATIVE_UNDO");
            attachReadbackState(output);
            return envelope(Collections.unmodifiableMap(output));
        } catch (RuntimeException failure) {
            return error(failure);
        }
    }

    private Map<String, Object> deleteAndReflect(final Map<String, Object> args) {
        try {
            if (!DELETE_AND_REFLECT_KEYS.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument in deformer.delete_and_reflect");
            }
            final Map<String, Object> expectedState = parseStrictWave1State(args.get("expectedState"));
            final DeformerId deformerId = new DeformerId(requiredText(args, "deformerId"));
            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            if (!matchesStrictWave1State(expectedState, active.binding())) {
                return staleStateError();
            }
            final Deformer deformer = active.model().deformers().find(deformerId);
            final DeformerDeleteAndReflectResult result = deformer.deleteAndReflectToChildren();
            final List<Map<String, Object>> affectedChildren =
                    new ArrayList<>(result.affectedChildren().size());
            for (final ModelObjectReference child : result.affectedChildren()) {
                final Map<String, Object> row = new LinkedHashMap<>();
                row.put("kind", child.kind().name().toLowerCase(Locale.ROOT));
                row.put("id", child.id());
                affectedChildren.add(Collections.unmodifiableMap(row));
            }
            final List<String> reflectedParameters = result.reflectedParameters().stream()
                    .map(ParameterId::value)
                    .toList();

            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("operation", OP_DELETE_AND_REFLECT);
            output.put("deformerId", result.deletedDeformerId().value());
            output.put("affectedChildCount", affectedChildren.size());
            output.put("affectedChildren", Collections.unmodifiableList(affectedChildren));
            output.put("reflectedParameterCount", reflectedParameters.size());
            output.put("reflectedParameters", reflectedParameters);
            output.put("undoEnvelope", "STANDALONE_NATIVE_UNDO");
            attachReadbackState(output);
            return envelope(Collections.unmodifiableMap(output));
        } catch (RuntimeException failure) {
            return error(failure);
        }
    }

    private Map<String, Object> validateContainment(final Map<String, Object> args) {
        try {
            if (!VALIDATE_CONTAINMENT_KEYS.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument in deformer.validate_containment");
            }
            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            final List<DeformerContainmentReport> reports;
            if (args.containsKey("deformerId") && args.get("deformerId") != null) {
                final DeformerId deformerId = new DeformerId(requiredText(args, "deformerId"));
                final Deformer deformer = active.model().deformers().find(deformerId);
                if (!(deformer instanceof WarpDeformer warp)) {
                    throw new IllegalArgumentException("Target deformer is not a WarpDeformer: " + deformerId.value());
                }
                reports = List.of(warp.validateContainment());
            } else {
                reports = active.model().deformers().validateContainment();
            }

            final List<Map<String, Object>> projected = new ArrayList<>(reports.size());
            int totalViolations = 0;
            for (final DeformerContainmentReport report : reports) {
                totalViolations += report.violations().size();
                projected.add(McpWarpQuality.projectContainmentReport(report));
            }
            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("state", active.binding());
            output.put("checkedDeformerCount", projected.size());
            output.put("valid", totalViolations == 0);
            output.put("totalViolations", totalViolations);
            output.put("verdict", totalViolations == 0 ? "PASS" : "FINDINGS");
            output.put("reports", Collections.unmodifiableList(projected));
            return envelope(Collections.unmodifiableMap(output));
        } catch (RuntimeException failure) {
            return error(failure);
        }
    }

    private void attachReadbackState(final Map<String, Object> output) {
        try {
            output.put("state", contextSupplier.get().binding());
        } catch (RuntimeException readbackFailure) {
            output.put("readbackUnavailable", true);
        }
    }

    private static Map<String, Object> staleStateError() {
        return wave1Error(
                "STALE_STATE",
                "Document, model, or history state changed since expectedState was captured; refresh state before retrying.");
    }

    private static Map<ArtMeshId, AutoDeformerSlot> parseAssignments(final Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty() || list.size() > MAX_ASSIGNMENTS) {
            throw new IllegalArgumentException(
                    "assignments must be a non-empty array of 1.." + MAX_ASSIGNMENTS + " entries");
        }
        final Map<ArtMeshId, AutoDeformerSlot> map = new LinkedHashMap<>();
        for (int i = 0; i < list.size(); i++) {
            final Map<String, Object> item = requireObject(list.get(i), "assignments[" + i + "]", ASSIGNMENT_KEYS);
            final ArtMeshId artMeshId = new ArtMeshId(requiredText(item, "artMeshId"));
            final String slotName = requiredText(item, "slot");
            if (!AUTO_SLOTS.contains(slotName)) {
                throw new IllegalArgumentException("Invalid auto-deformer slot: " + slotName);
            }
            if (map.put(artMeshId, AutoDeformerSlot.valueOf(slotName)) != null) {
                throw new IllegalArgumentException("Duplicate artMeshId in assignments: " + artMeshId.value());
            }
        }
        return map;
    }

    private static Map<String, Object> error(final RuntimeException failure) {
        return wave1Error(
                failure,
                "Target deformer or ArtMesh not found",
                "Deformer lifecycle operation is unavailable on this Cubism Editor version",
                "Invalid deformer lifecycle request",
                "Deformer lifecycle operation failed");
    }

    private static Map<String, Object> autoCreateDefinition() {
        final Map<String, Object> assignmentItem = object(
                linked(
                        entry("artMeshId", text(MAX_ID_LENGTH)),
                        entry("slot", Map.of("type", "string", "enum", AUTO_SLOTS))),
                List.of("artMeshId", "slot"));
        final Map<String, Object> inputSchema = object(
                linked(
                        entry("expectedState", strictWave1Schema()),
                        entry("assignments", nonEmptyBoundedArray(assignmentItem, MAX_ASSIGNMENTS))),
                List.of("expectedState", "assignments"));
        final Map<String, Object> createdItem = object(
                linked(entry("slot", enumSchema(AUTO_SLOTS)), entry("deformerId", text(MAX_ID_LENGTH))),
                List.of("slot", "deformerId"));
        final Map<String, Object> outputSchema = object(
                linked(
                        entry("ok", Map.of("type", "boolean")),
                        entry("operation", constant(OP_AUTO_CREATE)),
                        entry("createdCount", nonNegativeInteger()),
                        entry("createdDeformers", array(createdItem)),
                        entry("undoEnvelope", stringSchema()),
                        entry("state", strictWave1Schema()),
                        entry("readbackUnavailable", booleanSchema()),
                        entry("error", stringSchema()),
                        entry("message", stringSchema())),
                List.of("ok"));
        return writeToolDefinition(
                AUTO_CREATE,
                "Auto-Create Deformers",
                "Runs Cubism native automatic deformer generation (Cubism 5.1.00+) from explicit ArtMesh-to-slot assignments inside one native Undo entry.",
                inputSchema,
                outputSchema);
    }

    private static Map<String, Object> smartExpandDefinition() {
        final Map<String, Object> inputSchema = object(
                linked(entry("expectedState", strictWave1Schema()), entry("deformerId", text(MAX_ID_LENGTH))),
                List.of("expectedState", "deformerId"));
        final Map<String, Object> outputSchema = object(
                linked(
                        entry("ok", Map.of("type", "boolean")),
                        entry("operation", constant(OP_SMART_EXPAND)),
                        entry("deformerId", text(MAX_ID_LENGTH)),
                        entry("undoEnvelope", stringSchema()),
                        entry("state", strictWave1Schema()),
                        entry("readbackUnavailable", booleanSchema()),
                        entry("error", stringSchema()),
                        entry("message", stringSchema())),
                List.of("ok"));
        return writeToolDefinition(
                SMART_EXPAND,
                "Smart-Expand Warp Deformer",
                "Expands a WarpDeformer while preserving child element positions (Cubism 5.3.00+) inside one native Undo entry.",
                inputSchema,
                outputSchema);
    }

    private static Map<String, Object> reshapeDefinition() {
        final Map<String, Object> inputSchema = object(
                linked(
                        entry("expectedState", strictWave1Schema()),
                        entry("deformerId", text(MAX_ID_LENGTH)),
                        entry("editLevel", Map.of("type", "integer", "minimum", 1, "maximum", 3))),
                List.of("expectedState", "deformerId", "editLevel"));
        final Map<String, Object> outputSchema = object(
                linked(
                        entry("ok", Map.of("type", "boolean")),
                        entry("operation", constant(OP_RESHAPE)),
                        entry("deformerId", text(MAX_ID_LENGTH)),
                        entry("editLevel", Map.of("type", "integer", "minimum", 1, "maximum", 3)),
                        entry("undoEnvelope", stringSchema()),
                        entry("state", strictWave1Schema()),
                        entry("readbackUnavailable", booleanSchema()),
                        entry("error", stringSchema()),
                        entry("message", stringSchema())),
                List.of("ok"));
        return writeToolDefinition(
                RESHAPE,
                "Reshape Warp Deformer",
                "Reshapes a WarpDeformer to the requested edit level (1..3) on Cubism 5.0.00+ inside one native Undo entry.",
                inputSchema,
                outputSchema);
    }

    private static Map<String, Object> serializeOriginalShape(final DeformerOriginalShape snapshot) {
        final Map<String, Object> map = new LinkedHashMap<>();
        final List<Map<String, Object>> positions =
                new ArrayList<>(snapshot.positions().size());
        for (final Point2 p : snapshot.positions()) {
            final Map<String, Object> pt = new LinkedHashMap<>();
            pt.put("x", p.x());
            pt.put("y", p.y());
            positions.add(Collections.unmodifiableMap(pt));
        }
        if (snapshot instanceof DeformerOriginalShape.Warp warp) {
            map.put("kind", "warp");
            map.put("positions", Collections.unmodifiableList(positions));
            warp.lastUpdatedTime().ifPresent(zdt -> map.put("lastUpdatedTime", zdt.toString()));
            map.put("autoRefreshAvailable", warp.autoRefreshAvailable());
            map.put("creationMethod", warp.creationMethod().name());
            map.put("available", warp.available());
            map.put("col", warp.col());
            map.put("row", warp.row());
        } else if (snapshot instanceof DeformerOriginalShape.Rotation rotation) {
            map.put("kind", "rotation");
            map.put("positions", Collections.unmodifiableList(positions));
            rotation.lastUpdatedTime().ifPresent(zdt -> map.put("lastUpdatedTime", zdt.toString()));
            map.put("autoRefreshAvailable", rotation.autoRefreshAvailable());
            map.put("creationMethod", rotation.creationMethod().name());
            map.put("available", rotation.available());
            map.put("baseAngle", rotation.baseAngle());
            map.put("globalAngle", rotation.globalAngle());
            map.put("globalScale", rotation.globalScale());
            map.put("circleRadiusTimesScale", rotation.circleRadiusTimesScale());
            map.put("handleLength", rotation.handleLength());
            map.put("reflectX", rotation.reflectX());
            map.put("reflectY", rotation.reflectY());
        }
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, Object> originalShapeDefinition() {
        final Map<String, Object> inputSchema = object(
                linked(
                        entry("expectedState", strictWave1Schema()),
                        entry("operation", enumSchema(ORIGINAL_SHAPE_OPS)),
                        entry("deformerId", text(MAX_ID_LENGTH)),
                        entry("autoRefreshAvailable", booleanSchema())),
                List.of("operation", "deformerId"));
        final Map<String, Object> pointSchema =
                object(linked(entry("x", numberSchema()), entry("y", numberSchema())), List.of("x", "y"));
        final Map<String, Object> originalShapeSchema = object(
                linked(
                        entry("kind", enumSchema(List.of("warp", "rotation"))),
                        entry("positions", array(pointSchema)),
                        entry("lastUpdatedTime", stringSchema()),
                        entry("autoRefreshAvailable", booleanSchema()),
                        entry("creationMethod", enumSchema(ORIGINAL_SHAPE_CREATION_METHODS)),
                        entry("available", booleanSchema()),
                        entry("col", nonNegativeInteger()),
                        entry("row", nonNegativeInteger()),
                        entry("baseAngle", numberSchema()),
                        entry("globalAngle", numberSchema()),
                        entry("globalScale", numberSchema()),
                        entry("circleRadiusTimesScale", numberSchema()),
                        entry("handleLength", numberSchema()),
                        entry("reflectX", booleanSchema()),
                        entry("reflectY", booleanSchema())),
                List.of("kind", "positions", "autoRefreshAvailable", "creationMethod", "available"));
        final Map<String, Object> outputSchema = object(
                linked(
                        entry("ok", Map.of("type", "boolean")),
                        entry("operation", enumSchema(ORIGINAL_SHAPE_OPS)),
                        entry("deformerId", text(MAX_ID_LENGTH)),
                        entry("hasOriginalShape", booleanSchema()),
                        entry("originalShape", originalShapeSchema),
                        entry("undoEnvelope", stringSchema()),
                        entry("state", strictWave1Schema()),
                        entry("readbackUnavailable", booleanSchema()),
                        entry("error", stringSchema()),
                        entry("message", stringSchema())),
                List.of("ok"));
        return writeToolDefinition(
                ORIGINAL_SHAPE,
                "Inspect or Manage Deformer Original Shape",
                "Inspects, restores, updates, deletes, or configures auto-refresh on a deformer's recorded original shape on Cubism 5.2.00+. Fails closed with UNAVAILABLE on 5.0.00–5.1.03.",
                inputSchema,
                outputSchema);
    }

    private static Map<String, Object> addRotationParameterDefinition() {
        final Map<String, Object> inputSchema = object(
                linked(
                        entry("expectedState", strictWave1Schema()),
                        entry("deformerId", text(MAX_ID_LENGTH)),
                        entry("parameterName", text(MAX_ID_LENGTH)),
                        entry("parameterId", text(MAX_ID_LENGTH)),
                        entry("maxAngle", Map.of("type", "number", "exclusiveMinimum", 0))),
                List.of("expectedState", "deformerId", "parameterName", "parameterId", "maxAngle"));
        final Map<String, Object> outputSchema = object(
                linked(
                        entry("ok", Map.of("type", "boolean")),
                        entry("operation", constant(OP_ADD_ROTATION_PARAMETER)),
                        entry("deformerId", text(MAX_ID_LENGTH)),
                        entry("parameterName", text(MAX_ID_LENGTH)),
                        entry("parameterId", text(MAX_ID_LENGTH)),
                        entry("maxAngle", numberSchema()),
                        entry("undoEnvelope", stringSchema()),
                        entry("state", strictWave1Schema()),
                        entry("readbackUnavailable", booleanSchema()),
                        entry("error", stringSchema()),
                        entry("message", stringSchema())),
                List.of("ok"));
        return writeToolDefinition(
                ADD_ROTATION_PARAMETER,
                "Add Rotation Parameter to Rotation Deformer",
                "Creates and binds a rotation parameter to a RotationDeformer on Cubism 5.0.00+ inside one native Undo entry.",
                inputSchema,
                outputSchema);
    }

    private static Map<String, Object> validateContainmentDefinition() {
        final Map<String, Object> violationSchema = object(
                linked(
                        entry("code", stringSchema()),
                        entry("severity", constant("WARNING")),
                        entry("parentDeformerId", text(MAX_ID_LENGTH)),
                        entry("childId", text(MAX_ID_LENGTH)),
                        entry("childKind", enumSchema(List.of("art_mesh", "warp_deformer", "rotation_deformer"))),
                        entry("vertexIndex", nonNegativeInteger()),
                        entry(
                                "evaluatedPosition",
                                object(
                                        linked(entry("x", numberSchema()), entry("y", numberSchema())),
                                        List.of("x", "y"))),
                        entry("distanceOutside", numberSchema())),
                List.of(
                        "code",
                        "severity",
                        "parentDeformerId",
                        "childId",
                        "childKind",
                        "vertexIndex",
                        "evaluatedPosition",
                        "distanceOutside"));
        final Map<String, Object> reportSchema = object(
                linked(
                        entry("parentDeformerId", text(MAX_ID_LENGTH)),
                        entry("contained", booleanSchema()),
                        entry("checkedChildCount", nonNegativeInteger()),
                        entry("checkedVertexCount", nonNegativeInteger()),
                        entry("outOfBoundsVertexCount", nonNegativeInteger()),
                        entry("violationCount", nonNegativeInteger()),
                        entry("violations", array(violationSchema))),
                List.of(
                        "parentDeformerId",
                        "contained",
                        "checkedChildCount",
                        "checkedVertexCount",
                        "outOfBoundsVertexCount",
                        "violationCount",
                        "violations"));
        final Map<String, Object> inputSchema = object(linked(entry("deformerId", text(MAX_ID_LENGTH))), List.of());
        final Map<String, Object> outputSchema = object(
                linked(
                        entry("ok", Map.of("type", "boolean")),
                        entry("state", strictWave1Schema()),
                        entry("checkedDeformerCount", nonNegativeInteger()),
                        entry("valid", booleanSchema()),
                        entry("totalViolations", nonNegativeInteger()),
                        entry("verdict", enumSchema(List.of("PASS", "FINDINGS"))),
                        entry("reports", array(reportSchema)),
                        entry("error", stringSchema()),
                        entry("message", stringSchema())),
                List.of("ok"));
        return readToolDefinition(
                VALIDATE_CONTAINMENT,
                "Validate Evaluated Warp Deformer Containment",
                "Read-only evaluated parent-child containment validator for one or all WarpDeformers on Cubism 5.0.00+, detecting ArtMesh vertices and child deformer points outside their parent WarpDeformer boundary.",
                inputSchema,
                outputSchema);
    }

    private static Map<String, Object> deleteAndReflectDefinition() {
        final Map<String, Object> inputSchema = object(
                linked(entry("expectedState", strictWave1Schema()), entry("deformerId", text(MAX_ID_LENGTH))),
                List.of("expectedState", "deformerId"));
        final Map<String, Object> childItem = object(
                linked(entry("kind", enumSchema(CHILD_KINDS)), entry("id", text(MAX_ID_LENGTH))),
                List.of("kind", "id"));
        final Map<String, Object> outputSchema = object(
                linked(
                        entry("ok", Map.of("type", "boolean")),
                        entry("operation", constant(OP_DELETE_AND_REFLECT)),
                        entry("deformerId", text(MAX_ID_LENGTH)),
                        entry("affectedChildCount", nonNegativeInteger()),
                        entry("affectedChildren", array(childItem)),
                        entry("reflectedParameterCount", nonNegativeInteger()),
                        entry("reflectedParameters", array(text(MAX_ID_LENGTH))),
                        entry("undoEnvelope", stringSchema()),
                        entry("state", strictWave1Schema()),
                        entry("readbackUnavailable", booleanSchema()),
                        entry("error", stringSchema()),
                        entry("message", stringSchema())),
                List.of("ok"));
        return writeToolDefinition(
                DELETE_AND_REFLECT,
                "Delete Deformer and Reflect to Children",
                "Reflects a deformer's deformation and bound parameter keyforms onto its direct child objects, reparents those children, and deletes the deformer on Cubism 5.0.00+ inside one native Undo entry.",
                inputSchema,
                outputSchema);
    }
}
