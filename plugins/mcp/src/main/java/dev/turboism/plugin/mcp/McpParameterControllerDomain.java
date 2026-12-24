package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;
import static dev.turboism.plugin.mcp.McpWriteResults.envelope;

import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.ParameterControllerKind;
import dev.turboism.sdk.cubism.model.ParameterControllerMarker;
import dev.turboism.sdk.cubism.model.ParameterControllerTargetTracking;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import dev.turboism.sdk.permission.CubismPermissionException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Exposes Cubism 5.2+ Animation Parameter Controller inspection, transaction-eligible native-Undo
 * modeling authoring (upsert, remove, import, line conversion/splitting/reversal, calculation
 * order), and standalone headless preview baking on Cubism Editor 5.2.00 through 5.3.05.
 */
final class McpParameterControllerDomain {

    static final String READ = "turboism.parameter_controller.read";
    static final String APPLY = "turboism.parameter_controller.apply";

    static final String OP_UPSERT_CONTROLLER = "upsert_controller";
    static final String OP_REMOVE_CONTROLLER = "remove_controller";
    static final String OP_IMPORT_JSON = "import_json";
    static final String OP_CONVERT_TO_LINE = "convert_to_line";
    static final String OP_SPLIT_LINE = "split_line";
    static final String OP_REVERSE_LINE_DIRECTION = "reverse_line_direction";
    static final String OP_SET_CALCULATION_ORDER = "set_calculation_order";
    static final String OP_PREVIEW_BAKE = "preview_bake";
    private static final List<String> OPERATIONS = List.of(
            OP_UPSERT_CONTROLLER,
            OP_REMOVE_CONTROLLER,
            OP_IMPORT_JSON,
            OP_CONVERT_TO_LINE,
            OP_SPLIT_LINE,
            OP_REVERSE_LINE_DIRECTION,
            OP_SET_CALCULATION_ORDER,
            OP_PREVIEW_BAKE);
    private static final List<String> CONTROLLER_KINDS = List.of("SINGLE_POINT", "DIRECTION");

    private static final int MAX_ID_LENGTH = 256;
    private static final int MAX_JSON_LENGTH = 2 * 1024 * 1024;
    private static final Set<String> READ_KEYS = Set.of("includeJson", "includeCalculationOrder");
    private static final Set<String> APPLY_KEYS = Set.of(
            "expectedState",
            "operation",
            "controllerGuid",
            "name",
            "kind",
            "standAlone",
            "controlParameterIds",
            "targetTracking",
            "json",
            "startControllerGuid",
            "endControllerGuid",
            "lineControllerGuid",
            "calculationOrder");
    private static final Set<String> STATE_KEYS = Set.of(
            "documentId",
            "modelId",
            "historyGeneration",
            "historyRevision",
            "historyDocumentBinding",
            "historyManagerBinding");
    private static final Set<String> TRACKING_KEYS = Set.of("targetControllerGuid", "weight");
    private static final Set<String> CALC_ORDER_UPDATE_KEYS = Set.of("headControllerGuid", "enabled");

    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> contextSupplier;

    McpParameterControllerDomain(
            final McpExecutionBridge execution, final Supplier<McpStoredAuthoringDomain.Context> contextSupplier) {
        this.execution = Objects.requireNonNull(execution, "execution");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
    }

    McpToolCatalog tools() {
        final List<String> versions =
                ReviewedVersions.since("5.2.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        readDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.parameter-controller.read",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "list",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Reads Parameter Controllers on the active model track with a fresh "
                                                        + "state token."),
                                        McpVersionSupport.OperationSupport.available(
                                                "export_json",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Exports the active track's Parameter Controllers as "
                                                        + ".paramctrl3.json without opening any UI dialog."),
                                        McpVersionSupport.OperationSupport.available(
                                                "calculation_order",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Reads ordered Parameter Controller calculation groups when "
                                                        + "includeCalculationOrder=true."))),
                        execution,
                        this::read),
                McpRegisteredTool.typed(
                        applyDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.parameter-controller.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                OP_UPSERT_CONTROLLER,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Creates or updates one Single-point or Direction Parameter "
                                                        + "Controller with optional target tracking (0–100) and joins "
                                                        + "active authoring transactions."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_REMOVE_CONTROLLER,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Removes one Parameter Controller by GUID and joins active authoring "
                                                        + "transactions."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_IMPORT_JSON,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Imports a .paramctrl3.json document headlessly and joins active "
                                                        + "authoring transactions."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_CONVERT_TO_LINE,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Converts two single-point Parameter Controllers into a Line "
                                                        + "Parameter Controller with native Undo admission and joins "
                                                        + "active authoring transactions."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_SPLIT_LINE,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Splits a Line Parameter Controller into two single-point "
                                                        + "controllers with native Undo admission and joins active "
                                                        + "authoring transactions."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_REVERSE_LINE_DIRECTION,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Reverses the direction of a Line Parameter Controller with native "
                                                        + "Undo admission and joins active authoring transactions."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_SET_CALCULATION_ORDER,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Reorders or toggles Parameter Controller calculation groups with "
                                                        + "native Undo admission and joins active authoring "
                                                        + "transactions."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_PREVIEW_BAKE,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                false,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Runs a headless Parameter Controller preview bake into the active "
                                                        + "animation scene timeline via AnimationBakingBridge. "
                                                        + "Standalone timeline write (not modeling-transaction "
                                                        + "eligible)."))),
                        execution,
                        this::apply)));
    }

    private Map<String, Object> read(final Map<String, Object> args) {
        try {
            if (!READ_KEYS.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument in parameter_controller.read");
            }
            final boolean includeJson = optionalBoolean(args, "includeJson", false);
            final boolean includeCalculationOrder = optionalBoolean(args, "includeCalculationOrder", false);
            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            final ParameterControllers handle = active.model().parameterControllers();
            final List<Map<String, Object>> controllers = projectControllers(handle.controllers());
            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("state", active.binding());
            output.put("controllerCount", controllers.size());
            output.put("controllers", controllers);
            if (includeJson) {
                output.put("json", handle.exportJson());
            }
            if (includeCalculationOrder) {
                output.put("calculationOrder", projectCalculationOrder(handle.calculationOrder()));
            }
            return envelope(Collections.unmodifiableMap(output));
        } catch (RuntimeException failure) {
            return error(failure);
        }
    }

    private Map<String, Object> apply(final Map<String, Object> args) {
        try {
            if (!APPLY_KEYS.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument in parameter_controller.apply");
            }
            final Map<String, Object> expectedState = parseExpectedState(args.get("expectedState"));
            final String operation = requiredText(args, "operation");
            if (!OPERATIONS.contains(operation)) {
                throw new IllegalArgumentException("operation must be one of " + String.join(", ", OPERATIONS));
            }

            ParameterControllers.ControllerSpec upsertSpec = null;
            String removeGuid = null;
            String importJsonPayload = null;
            String startGuid = null;
            String endGuid = null;
            String lineGuid = null;
            List<ParameterControllers.CalculationOrderUpdate> calcOrderUpdates = null;

            switch (operation) {
                case OP_UPSERT_CONTROLLER -> {
                    requireAllowedArgs(
                            args,
                            Set.of(
                                    "expectedState",
                                    "operation",
                                    "controllerGuid",
                                    "name",
                                    "kind",
                                    "standAlone",
                                    "controlParameterIds",
                                    "targetTracking"),
                            operation);
                    final String controllerGuid = optionalText(args, "controllerGuid");
                    final String name = requiredText(args, "name");
                    final String kindName = requiredText(args, "kind");
                    if (!CONTROLLER_KINDS.contains(kindName)) {
                        throw new IllegalArgumentException(
                                "kind must be one of " + String.join(", ", CONTROLLER_KINDS));
                    }
                    final boolean standAlone = optionalBoolean(args, "standAlone", false);
                    final List<ParameterId> controlParams = parseParameterIds(args.get("controlParameterIds"));
                    final ParameterControllerTargetTracking tracking =
                            args.containsKey("targetTracking") && args.get("targetTracking") != null
                                    ? parseTargetTracking(args.get("targetTracking"))
                                    : null;
                    upsertSpec = new ParameterControllers.ControllerSpec(
                            controllerGuid,
                            name,
                            ParameterControllerKind.valueOf(kindName),
                            standAlone,
                            controlParams,
                            tracking);
                }
                case OP_REMOVE_CONTROLLER -> {
                    requireAllowedArgs(args, Set.of("expectedState", "operation", "controllerGuid"), operation);
                    removeGuid = requiredText(args, "controllerGuid");
                }
                case OP_IMPORT_JSON -> {
                    requireAllowedArgs(args, Set.of("expectedState", "operation", "json"), operation);
                    importJsonPayload = requiredJson(args, "json");
                }
                case OP_CONVERT_TO_LINE -> {
                    requireAllowedArgs(
                            args,
                            Set.of("expectedState", "operation", "startControllerGuid", "endControllerGuid"),
                            operation);
                    startGuid = requiredText(args, "startControllerGuid");
                    endGuid = requiredText(args, "endControllerGuid");
                }
                case OP_SPLIT_LINE, OP_REVERSE_LINE_DIRECTION -> {
                    requireAllowedArgs(args, Set.of("expectedState", "operation", "lineControllerGuid"), operation);
                    lineGuid = requiredText(args, "lineControllerGuid");
                }
                case OP_SET_CALCULATION_ORDER -> {
                    requireAllowedArgs(args, Set.of("expectedState", "operation", "calculationOrder"), operation);
                    calcOrderUpdates = parseCalculationOrderUpdates(args.get("calculationOrder"));
                }
                case OP_PREVIEW_BAKE -> requireAllowedArgs(args, Set.of("expectedState", "operation"), operation);
                default ->
                    throw new IllegalArgumentException("operation must be one of " + String.join(", ", OPERATIONS));
            }

            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            if (!matchesState(expectedState, active.binding())) {
                return error(
                        "STALE_STATE",
                        "Document, model, or history state changed since expectedState was captured; re-read "
                                + "parameter_controller.read.");
            }

            final CubismModel model = active.model();
            final ParameterControllers controllersHandle = model.parameterControllers();
            String createdGuid = null;
            List<String> createdGuids = null;
            ParameterControllers.PreviewBakeResult previewBakeResult = null;
            switch (operation) {
                case OP_UPSERT_CONTROLLER -> controllersHandle.upsertController(upsertSpec);
                case OP_REMOVE_CONTROLLER -> controllersHandle.removeController(removeGuid);
                case OP_IMPORT_JSON -> controllersHandle.importJson(importJsonPayload);
                case OP_CONVERT_TO_LINE -> createdGuid = controllersHandle.convertToLineController(startGuid, endGuid);
                case OP_SPLIT_LINE -> createdGuids = controllersHandle.splitLineController(lineGuid);
                case OP_REVERSE_LINE_DIRECTION ->
                    createdGuid = controllersHandle.reverseLineControllerDirection(lineGuid);
                case OP_SET_CALCULATION_ORDER -> controllersHandle.setCalculationOrder(calcOrderUpdates);
                case OP_PREVIEW_BAKE -> previewBakeResult = controllersHandle.previewBake();
                default -> throw new IllegalArgumentException("Unsupported operation: " + operation);
            }

            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("operation", operation);
            if (removeGuid != null) {
                output.put("controllerGuid", removeGuid);
            } else if (upsertSpec != null && upsertSpec.controllerGuid() != null) {
                output.put("controllerGuid", upsertSpec.controllerGuid());
            }
            if (createdGuid != null) {
                output.put("createdControllerGuid", createdGuid);
            }
            if (createdGuids != null) {
                output.put("createdControllerGuids", createdGuids);
            }
            if (previewBakeResult != null) {
                final Map<String, Object> bakeMap = new LinkedHashMap<>();
                bakeMap.put("bakedGroupCount", previewBakeResult.bakedGroupCount());
                bakeMap.put("bakedHeadControllerGuids", previewBakeResult.bakedHeadControllerGuids());
                bakeMap.put("succeeded", previewBakeResult.succeeded());
                output.put("previewBake", Collections.unmodifiableMap(bakeMap));
            }
            output.put("undoEnvelope", "STANDALONE_NATIVE_UNDO");
            try {
                final McpStoredAuthoringDomain.Context after = contextSupplier.get();
                output.put("state", after.binding());
                final ParameterControllers afterHandle = after.model().parameterControllers();
                final List<Map<String, Object>> controllers = projectControllers(afterHandle.controllers());
                output.put("controllerCount", controllers.size());
                output.put("controllers", controllers);
                if (OP_SET_CALCULATION_ORDER.equals(operation)) {
                    output.put("calculationOrder", projectCalculationOrder(afterHandle.calculationOrder()));
                }
            } catch (RuntimeException readbackFailure) {
                output.put("readbackUnavailable", true);
            }
            return envelope(Collections.unmodifiableMap(output));
        } catch (RuntimeException failure) {
            return error(failure);
        }
    }

    private static void requireAllowedArgs(
            final Map<String, Object> args, final Set<String> allowed, final String operation) {
        for (final Map.Entry<String, Object> entry : args.entrySet()) {
            if (entry.getValue() != null && !allowed.contains(entry.getKey())) {
                throw new IllegalArgumentException(entry.getKey() + " must not be supplied for " + operation);
            }
        }
    }

    private static List<Map<String, Object>> projectCalculationOrder(
            final List<ParameterControllers.CalculationOrderEntry> entries) {
        final List<Map<String, Object>> rows = new ArrayList<>(entries.size());
        for (final ParameterControllers.CalculationOrderEntry entry : entries) {
            final Map<String, Object> row = new LinkedHashMap<>();
            row.put("trackGuid", entry.trackGuid());
            row.put("headControllerGuid", entry.headControllerGuid());
            row.put("controllerGuids", entry.controllerGuids());
            row.put("enabled", entry.enabled());
            rows.add(Collections.unmodifiableMap(row));
        }
        return Collections.unmodifiableList(rows);
    }

    private static List<ParameterControllers.CalculationOrderUpdate> parseCalculationOrderUpdates(final Object raw) {
        if (!(raw instanceof List<?> items) || items.isEmpty()) {
            throw new IllegalArgumentException(
                    "calculationOrder must be a non-empty array of {headControllerGuid, enabled} objects");
        }
        final List<ParameterControllers.CalculationOrderUpdate> updates = new ArrayList<>(items.size());
        for (final Object item : items) {
            final Map<String, Object> map = requireObject(item, "calculationOrder[]", CALC_ORDER_UPDATE_KEYS);
            final String headGuid = requiredText(map, "headControllerGuid");
            if (!map.containsKey("enabled") || !(map.get("enabled") instanceof Boolean enabled)) {
                throw new IllegalArgumentException("calculationOrder[].enabled must be a boolean");
            }
            updates.add(new ParameterControllers.CalculationOrderUpdate(headGuid, enabled));
        }
        return List.copyOf(updates);
    }

    private static List<Map<String, Object>> projectControllers(final List<ParameterControllerMarker> markers) {
        final List<Map<String, Object>> rows = new ArrayList<>(markers.size());
        for (final ParameterControllerMarker marker : markers) {
            final Map<String, Object> row = new LinkedHashMap<>();
            row.put("guid", marker.guid());
            row.put("name", marker.name());
            row.put("kind", marker.kind().name());
            row.put("standAlone", marker.standAlone());
            row.put(
                    "controlParameterIds",
                    marker.controlParameterIds().stream()
                            .map(ParameterId::value)
                            .toList());
            row.put("pointGuids", marker.pointGuids());
            marker.targetTracking().ifPresent(tracking -> {
                final Map<String, Object> t = new LinkedHashMap<>();
                t.put("targetControllerGuid", tracking.targetControllerGuid());
                t.put("weight", tracking.weight());
                row.put("targetTracking", Collections.unmodifiableMap(t));
            });
            rows.add(Collections.unmodifiableMap(row));
        }
        return Collections.unmodifiableList(rows);
    }

    private static List<ParameterId> parseParameterIds(final Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> items)) {
            throw new IllegalArgumentException("controlParameterIds must be an array of parameter ID strings");
        }
        final List<ParameterId> ids = new ArrayList<>(items.size());
        for (final Object item : items) {
            if (!(item instanceof String value) || value.isBlank() || value.length() > MAX_ID_LENGTH) {
                throw new IllegalArgumentException(
                        "controlParameterIds entries must be non-blank strings up to " + MAX_ID_LENGTH + " chars");
            }
            ids.add(new ParameterId(value));
        }
        return List.copyOf(ids);
    }

    private static ParameterControllerTargetTracking parseTargetTracking(final Object raw) {
        final Map<String, Object> map = requireObject(raw, "targetTracking", TRACKING_KEYS);
        final String targetGuid = requiredText(map, "targetControllerGuid");
        final float weight = requiredFiniteFloat(map, "weight", "targetTracking");
        return new ParameterControllerTargetTracking(targetGuid, weight);
    }

    private static Map<String, Object> parseExpectedState(final Object raw) {
        final Map<String, Object> map = requireObject(raw, "expectedState", STATE_KEYS);
        final Map<String, Object> parsed = new LinkedHashMap<>();
        parsed.put("documentId", requiredText(map, "documentId"));
        parsed.put("modelId", requiredText(map, "modelId"));
        parsed.put("historyGeneration", requiredLong(map, "historyGeneration"));
        parsed.put("historyRevision", requiredLong(map, "historyRevision"));
        parsed.put("historyDocumentBinding", requiredText(map, "historyDocumentBinding"));
        parsed.put("historyManagerBinding", requiredText(map, "historyManagerBinding"));
        return parsed;
    }

    private static boolean matchesState(final Map<String, Object> expected, final Map<String, Object> actual) {
        if (!Objects.equals(expected.get("documentId"), actual.get("documentId"))
                || !Objects.equals(expected.get("modelId"), actual.get("modelId"))
                || !Objects.equals(expected.get("historyDocumentBinding"), actual.get("historyDocumentBinding"))
                || !Objects.equals(expected.get("historyManagerBinding"), actual.get("historyManagerBinding"))) {
            return false;
        }
        return numberEquals(expected.get("historyGeneration"), actual.get("historyGeneration"))
                && numberEquals(expected.get("historyRevision"), actual.get("historyRevision"));
    }

    private static boolean numberEquals(final Object a, final Object b) {
        return a instanceof Number na && b instanceof Number nb && na.longValue() == nb.longValue();
    }

    private static Map<String, Object> requireObject(
            final Object raw, final String label, final Set<String> allowedKeys) {
        if (!(raw instanceof Map<?, ?> rawMap)) {
            throw new IllegalArgumentException(label + " must be an object");
        }
        final Map<String, Object> result = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : rawMap.entrySet()) {
            if (!(entry.getKey() instanceof String key) || !allowedKeys.contains(key)) {
                throw new IllegalArgumentException("Unknown field in " + label + ": " + entry.getKey());
            }
            result.put(key, entry.getValue());
        }
        return result;
    }

    private static String requiredText(final Map<String, Object> map, final String key) {
        final Object raw = map.get(key);
        if (!(raw instanceof String value) || value.isBlank() || value.length() > MAX_ID_LENGTH) {
            throw new IllegalArgumentException(key + " must be a non-blank string up to " + MAX_ID_LENGTH + " chars");
        }
        return value;
    }

    private static String optionalText(final Map<String, Object> map, final String key) {
        if (!map.containsKey(key) || map.get(key) == null) {
            return null;
        }
        return requiredText(map, key);
    }

    private static String requiredJson(final Map<String, Object> map, final String key) {
        final Object raw = map.get(key);
        if (!(raw instanceof String value) || value.isBlank() || value.length() > MAX_JSON_LENGTH) {
            throw new IllegalArgumentException(
                    key + " must be a non-blank JSON string up to " + MAX_JSON_LENGTH + " chars");
        }
        return value;
    }

    private static long requiredLong(final Map<String, Object> map, final String key) {
        final Object raw = map.get(key);
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(key + " must be an integer");
        }
        final double asDouble = number.doubleValue();
        if (!Double.isFinite(asDouble) || Math.rint(asDouble) != asDouble || number.longValue() < 0L) {
            throw new IllegalArgumentException(key + " must be a non-negative integer");
        }
        return number.longValue();
    }

    private static float requiredFiniteFloat(final Map<String, Object> map, final String key, final String owner) {
        final Object raw = map.get(key);
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(owner + "." + key + " must be a finite number");
        }
        final float value = number.floatValue();
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException(owner + "." + key + " must be finite");
        }
        return value;
    }

    private static boolean optionalBoolean(final Map<String, Object> map, final String key, final boolean fallback) {
        if (!map.containsKey(key) || map.get(key) == null) {
            return fallback;
        }
        final Object raw = map.get(key);
        if (!(raw instanceof Boolean flag)) {
            throw new IllegalArgumentException(key + " must be a boolean");
        }
        return flag;
    }

    private static Map<String, Object> error(final String code, final String message) {
        return envelope(Map.of("ok", false, "error", code, "message", message));
    }

    private static Map<String, Object> error(final RuntimeException failure) {
        if (failure instanceof McpStoredAuthoringDomain.NoModel) {
            return error("NO_ACTIVE_MODEL", "No active model document");
        }
        if (failure instanceof McpDomainSupport.Stale) {
            return error("STALE_STATE", "Document, model, or history state changed; rediscover.");
        }
        if (failure instanceof NoSuchElementException) {
            return error("NOT_FOUND", messageOf(failure, "Target parameter controller or track not found"));
        }
        if (failure instanceof SecurityException || failure instanceof CubismPermissionException) {
            return error("PERMISSION_DENIED", "Model read/write permission is required");
        }
        if (failure instanceof UnsupportedOperationException) {
            return error(
                    "UNAVAILABLE",
                    messageOf(failure, "Parameter Controller authoring is unavailable on this Cubism Editor version"));
        }
        if (failure instanceof IllegalArgumentException) {
            return error("INVALID_ARGUMENT", messageOf(failure, "Invalid Parameter Controller request"));
        }
        return error("WRITE_FAILED", messageOf(failure, "Parameter Controller operation failed"));
    }

    private static String messageOf(final RuntimeException failure, final String fallback) {
        final String msg = failure.getMessage();
        return msg == null || msg.isBlank() ? fallback : msg;
    }

    private static Map<String, Object> stateSchema() {
        return object(
                linked(
                        entry("documentId", text(MAX_ID_LENGTH)),
                        entry("modelId", text(MAX_ID_LENGTH)),
                        entry("historyGeneration", nonNegativeInteger()),
                        entry("historyRevision", nonNegativeInteger()),
                        entry("historyDocumentBinding", text(MAX_ID_LENGTH)),
                        entry("historyManagerBinding", text(MAX_ID_LENGTH))),
                List.of(
                        "documentId",
                        "modelId",
                        "historyGeneration",
                        "historyRevision",
                        "historyDocumentBinding",
                        "historyManagerBinding"));
    }

    private static Map<String, Object> targetTrackingSchema() {
        return object(
                linked(
                        entry("targetControllerGuid", text(MAX_ID_LENGTH)),
                        entry("weight", Map.of("type", "number", "minimum", 0, "maximum", 100))),
                List.of("targetControllerGuid", "weight"));
    }

    private static Map<String, Object> controllerSchema() {
        return object(
                linked(
                        entry("guid", text(MAX_ID_LENGTH)),
                        entry("name", text(MAX_ID_LENGTH)),
                        entry("kind", Map.of("type", "string", "enum", CONTROLLER_KINDS)),
                        entry("standAlone", Map.of("type", "boolean")),
                        entry("controlParameterIds", Map.of("type", "array", "items", text(MAX_ID_LENGTH))),
                        entry("pointGuids", Map.of("type", "array", "items", text(MAX_ID_LENGTH))),
                        entry("targetTracking", targetTrackingSchema())),
                List.of("guid", "name", "kind", "standAlone", "controlParameterIds", "pointGuids"));
    }

    private static Map<String, Object> calculationOrderEntrySchema() {
        return object(
                linked(
                        entry("trackGuid", text(MAX_ID_LENGTH)),
                        entry("headControllerGuid", text(MAX_ID_LENGTH)),
                        entry("controllerGuids", Map.of("type", "array", "items", text(MAX_ID_LENGTH))),
                        entry("enabled", Map.of("type", "boolean"))),
                List.of("trackGuid", "headControllerGuid", "controllerGuids", "enabled"));
    }

    private static Map<String, Object> calculationOrderUpdateSchema() {
        return object(
                linked(entry("headControllerGuid", text(MAX_ID_LENGTH)), entry("enabled", Map.of("type", "boolean"))),
                List.of("headControllerGuid", "enabled"));
    }

    private static Map<String, Object> previewBakeSchema() {
        return object(
                linked(
                        entry("bakedGroupCount", nonNegativeInteger()),
                        entry("bakedHeadControllerGuids", Map.of("type", "array", "items", text(MAX_ID_LENGTH))),
                        entry("succeeded", Map.of("type", "boolean"))),
                List.of("bakedGroupCount", "bakedHeadControllerGuids", "succeeded"));
    }

    private static Map<String, Object> readOutputSchema() {
        return object(
                linked(
                        entry("ok", Map.of("type", "boolean")),
                        entry("state", stateSchema()),
                        entry("controllerCount", nonNegativeInteger()),
                        entry("controllers", Map.of("type", "array", "items", controllerSchema())),
                        entry("json", Map.of("type", "string")),
                        entry("calculationOrder", Map.of("type", "array", "items", calculationOrderEntrySchema())),
                        entry("error", Map.of("type", "string")),
                        entry("message", Map.of("type", "string"))),
                List.of("ok"));
    }

    private static Map<String, Object> applyOutputSchema() {
        return object(
                linked(
                        entry("ok", Map.of("type", "boolean")),
                        entry("operation", Map.of("type", "string", "enum", OPERATIONS)),
                        entry("controllerGuid", text(MAX_ID_LENGTH)),
                        entry("createdControllerGuid", text(MAX_ID_LENGTH)),
                        entry("createdControllerGuids", Map.of("type", "array", "items", text(MAX_ID_LENGTH))),
                        entry("previewBake", previewBakeSchema()),
                        entry("undoEnvelope", Map.of("type", "string")),
                        entry("state", stateSchema()),
                        entry("controllerCount", nonNegativeInteger()),
                        entry("controllers", Map.of("type", "array", "items", controllerSchema())),
                        entry("calculationOrder", Map.of("type", "array", "items", calculationOrderEntrySchema())),
                        entry("readbackUnavailable", Map.of("type", "boolean")),
                        entry("error", Map.of("type", "string")),
                        entry("message", Map.of("type", "string"))),
                List.of("ok"));
    }

    private static Map<String, Object> readDefinition() {
        return linked(
                entry("name", READ),
                entry("title", "Read Parameter Controllers"),
                entry(
                        "description",
                        "Reads Cubism 5.2+ Animation Parameter Controllers (Single-point and Direction) on Cubism "
                                + "5.2.00–5.3.05, optionally exports .paramctrl3.json and calculation order "
                                + "headlessly, and returns a fresh state token for "
                                + "turboism.parameter_controller.apply."),
                entry(
                        "inputSchema",
                        object(
                                linked(
                                        entry("includeJson", Map.of("type", "boolean")),
                                        entry("includeCalculationOrder", Map.of("type", "boolean"))),
                                List.of())),
                entry("outputSchema", readOutputSchema()),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", true,
                                "destructiveHint", false,
                                "idempotentHint", true,
                                "openWorldHint", false)));
    }

    private static Map<String, Object> applyDefinition() {
        final Map<String, Object> inputSchema = object(
                linked(
                        entry("expectedState", stateSchema()),
                        entry("operation", Map.of("type", "string", "enum", OPERATIONS)),
                        entry("controllerGuid", text(MAX_ID_LENGTH)),
                        entry("name", text(MAX_ID_LENGTH)),
                        entry("kind", Map.of("type", "string", "enum", CONTROLLER_KINDS)),
                        entry("standAlone", Map.of("type", "boolean")),
                        entry("controlParameterIds", Map.of("type", "array", "items", text(MAX_ID_LENGTH))),
                        entry("targetTracking", targetTrackingSchema()),
                        entry("json", text(MAX_JSON_LENGTH)),
                        entry("startControllerGuid", text(MAX_ID_LENGTH)),
                        entry("endControllerGuid", text(MAX_ID_LENGTH)),
                        entry("lineControllerGuid", text(MAX_ID_LENGTH)),
                        entry("calculationOrder", Map.of("type", "array", "items", calculationOrderUpdateSchema()))),
                List.of("expectedState", "operation"));

        return linked(
                entry("name", APPLY),
                entry("title", "Mutate, Reorder, Import, or Preview-Bake Parameter Controllers"),
                entry(
                        "description",
                        "Creates, updates, removes, converts/splits/reverses line controllers, reorders calculation "
                                + "groups, or headlessly imports (.paramctrl3.json) Cubism 5.2+ Animation Parameter "
                                + "Controllers on Cubism 5.2.00–5.3.05 with native Undo admission (joining active "
                                + "turboism.transaction.execute envelopes), or runs standalone timeline preview_bake "
                                + "(not modeling-transaction eligible). Requires a fresh expectedState token from "
                                + "turboism.parameter_controller.read."),
                entry("inputSchema", inputSchema),
                entry("outputSchema", applyOutputSchema()),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", false,
                                "destructiveHint", false,
                                "idempotentHint", false,
                                "openWorldHint", false)));
    }
}
