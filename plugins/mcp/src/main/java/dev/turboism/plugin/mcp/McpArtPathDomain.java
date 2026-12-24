package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpJsonSupport.safeMessage;
import static dev.turboism.plugin.mcp.McpSchemas.*;
import static dev.turboism.plugin.mcp.McpSchemas.entry;
import static dev.turboism.plugin.mcp.McpSchemas.immutableMap;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.edit.EditArtPathData;
import dev.turboism.sdk.cubism.edit.EditLabelColor;
import dev.turboism.sdk.cubism.edit.EditLabelColorType;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtPathBrushPreset;
import dev.turboism.sdk.cubism.model.ArtPathGeometry;
import dev.turboism.sdk.cubism.model.ArtPathKeyform;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.ArtPaths;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.json.Json;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;

/** MCP read/write projection of the exact-version Cubism 5.1+ ArtPath SDK surface. */
final class McpArtPathDomain {

    static final String ART_PATHS_READ = "turboism.art_paths.read";
    static final String ART_PATHS_WRITE = "turboism.art_paths.write";
    static final String ART_PATH_CAPABILITY_ID = "cubism.editor-model.art-path-inspector.write";
    static final List<String> SUPPORTED_VERSIONS =
            ReviewedVersions.since("5.1.00").stream().sorted().toList();

    private static final int DEFAULT_LIMIT = 100;
    private static final int MAX_LIMIT = 200;
    private static final int MAX_CONTROL_POINTS = 4096;
    private static final int MAX_CLIPPING_MASKS = 256;
    private static final List<String> WRITE_OPERATIONS =
            List.of("create", "rename", "set_id", "edit", "set_geometry", "set_brush", "delete");

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;

    McpArtPathDomain(final CubismFacade cubism, final McpExecutionBridge execution) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.execution = Objects.requireNonNull(execution, "execution");
    }

    McpToolCatalog tools() {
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
        return McpVersionSupport.exact(
                "cubism.editor-model.objects.read",
                SUPPORTED_VERSIONS,
                List.of(
                        McpVersionSupport.OperationSupport.available(
                                "list",
                                McpOperationEffect.READ,
                                true,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                SUPPORTED_VERSIONS,
                                "Exact-version Cubism 5.1+ Editor ArtPath collection projection."),
                        McpVersionSupport.OperationSupport.available(
                                "get",
                                McpOperationEffect.READ,
                                true,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                SUPPORTED_VERSIONS,
                                "Exact-version Cubism 5.1+ Editor ArtPath lookup and inspection projection."),
                        McpVersionSupport.OperationSupport.available(
                                "brushes",
                                McpOperationEffect.READ,
                                true,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                SUPPORTED_VERSIONS,
                                "Exact-version Cubism 5.1+ Editor ArtPath brush preset catalog read-only projection."),
                        McpVersionSupport.OperationSupport.available(
                                "keyform",
                                McpOperationEffect.READ,
                                true,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                SUPPORTED_VERSIONS,
                                "Exact-version Cubism 5.1+ Editor ArtPath single stored ordinary keyform lookup.")));
    }

    private static McpVersionSupport writeVersionSupport() {
        final ArrayList<McpVersionSupport.OperationSupport> operations = new ArrayList<>();
        for (String operation : WRITE_OPERATIONS) {
            operations.add(McpVersionSupport.OperationSupport.available(
                    operation,
                    McpOperationEffect.UNDOABLE_WRITE,
                    true,
                    McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                    SUPPORTED_VERSIONS,
                    "Verified Cubism 5.1+ ArtPath selector contracts plus Runtime native Undo envelope."));
        }
        return McpVersionSupport.exact(ART_PATH_CAPABILITY_ID, SUPPORTED_VERSIONS, List.copyOf(operations));
    }

    private Map<String, Object> read(final Map<String, Object> arguments) {
        String operation = "unknown";
        try {
            final Map<String, Object> checked = copyObject(arguments, "arguments");
            operation = requiredString(checked, "operation");
            return envelope(
                    switch (operation) {
                        case "list" -> list(checked);
                        case "get" -> get(checked);
                        case "brushes" -> brushes(checked);
                        case "keyform" -> keyform(checked);
                        default ->
                            readFailure(
                                    operation,
                                    "AVAILABLE",
                                    "INVALID_ARGUMENT",
                                    "operation must be list, get, brushes, or keyform",
                                    safeStateToken());
                    });
        } catch (NoActiveModel failure) {
            return envelope(
                    readFailure(operation, "UNAVAILABLE", "NO_ACTIVE_MODEL", "No active Cubism model document", null));
        } catch (NoSuchElementException failure) {
            final Map<String, Object> state = safeStateToken();
            return envelope(readFailure(
                    operation,
                    state == null ? "UNAVAILABLE" : "AVAILABLE",
                    "ART_PATH_NOT_FOUND",
                    "The requested ArtPath is absent from the active model",
                    state));
        } catch (dev.turboism.sdk.permission.CubismPermissionException | SecurityException failure) {
            return envelope(readFailure(
                    operation,
                    "UNAVAILABLE",
                    "PERMISSION_DENIED",
                    "The MCP plugin is not permitted to read the active Cubism model",
                    null));
        } catch (UnsupportedOperationException failure) {
            return envelope(readFailure(
                    operation,
                    "UNAVAILABLE",
                    "NO_VERIFIED_PROVIDER",
                    "The active Cubism version has no admitted ArtPath reader",
                    null));
        } catch (IllegalArgumentException failure) {
            return envelope(readFailure(
                    operation,
                    safeStateToken() == null ? "UNAVAILABLE" : "AVAILABLE",
                    "INVALID_ARGUMENT",
                    safeMessage(failure),
                    safeStateToken()));
        } catch (RuntimeException failure) {
            return envelope(readFailure(operation, "UNAVAILABLE", errorCode(failure), safeMessage(failure), null));
        }
    }

    private Map<String, Object> list(final Map<String, Object> arguments) {
        only(arguments, "operation", "offset", "limit");
        final int offset = optionalInteger(arguments, "offset", 0, 0, Integer.MAX_VALUE);
        final int limit = optionalInteger(arguments, "limit", DEFAULT_LIMIT, 1, MAX_LIMIT);
        final Context context = context();
        final List<ArtPath> all = context.artPaths().all();
        final int from = Math.min(offset, all.size());
        final int to = Math.min(all.size(), from + limit);
        final ArrayList<Map<String, Object>> items = new ArrayList<>(to - from);
        for (int index = from; index < to; index++) {
            items.add(artPath(all.get(index)));
        }
        final Integer nextOffset = to < all.size() ? to : null;
        return success(
                "list",
                context,
                linked(
                        entry("items", List.copyOf(items)),
                        entry("offset", offset),
                        entry("limit", limit),
                        entry("total", all.size()),
                        entry("nextOffset", nextOffset)));
    }

    private Map<String, Object> get(final Map<String, Object> arguments) {
        only(arguments, "operation", "id");
        final Context context = context();
        final ArtPath value = context.artPaths().find(new ArtPathId(requiredString(arguments, "id")));
        return success("get", context, artPath(value));
    }

    private Map<String, Object> brushes(final Map<String, Object> arguments) {
        only(arguments, "operation", "offset", "limit");
        final int offset = optionalInteger(arguments, "offset", 0, 0, Integer.MAX_VALUE);
        final int limit = optionalInteger(arguments, "limit", DEFAULT_LIMIT, 1, MAX_LIMIT);
        final Context context = context();
        final List<ArtPathBrushPreset> all = context.artPaths().brushes();
        final int from = Math.min(offset, all.size());
        final int to = Math.min(all.size(), from + limit);
        final ArrayList<Map<String, Object>> items = new ArrayList<>(to - from);
        for (int index = from; index < to; index++) {
            items.add(brushPreset(all.get(index)));
        }
        final Integer nextOffset = to < all.size() ? to : null;
        return success(
                "brushes",
                context,
                linked(
                        entry("items", List.copyOf(items)),
                        entry("offset", offset),
                        entry("limit", limit),
                        entry("total", all.size()),
                        entry("nextOffset", nextOffset)));
    }

    private Map<String, Object> keyform(final Map<String, Object> arguments) {
        only(arguments, "operation", "id", "coordinates");
        final Context context = context();
        final ArtPath value = context.artPaths().find(new ArtPathId(requiredString(arguments, "id")));
        final List<ArtPathAuthoringSnapshot.Coordinate> coordinates = parseCoordinates(arguments.get("coordinates"));
        final ArtPathKeyform keyform = value.ordinaryKeyform(coordinates);
        final ArtPathAuthoringSnapshot.Form form = keyform.snapshot();
        return success(
                "keyform",
                context,
                linked(
                        entry(
                                "coordinates",
                                keyform.coordinates().stream()
                                        .map(c -> linked(
                                                entry("parameterGuid", c.parameterGuid()), entry("value", c.value())))
                                        .toList()),
                        entry("defaultKeyform", keyform.defaultKeyform()),
                        entry("formGuid", form.formGuid()),
                        entry("drawOrder", form.drawOrder()),
                        entry("opacity", form.opacity()),
                        entry(
                                "controlPoints",
                                form.controlPoints().stream()
                                        .map(McpArtPathDomain::controlPoint)
                                        .toList())));
    }

    private static List<ArtPathAuthoringSnapshot.Coordinate> parseCoordinates(final Object raw) {
        if (!(raw instanceof List<?> items) || items.isEmpty()) {
            throw new IllegalArgumentException("coordinates must be a non-empty array");
        }
        final List<ArtPathAuthoringSnapshot.Coordinate> out = new ArrayList<>(items.size());
        for (int index = 0; index < items.size(); index++) {
            final Object item = items.get(index);
            if (!(item instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("coordinates[" + index + "] must be an object");
            }
            final Object rawGuid = map.get("parameterGuid");
            if (!(rawGuid instanceof String guid) || guid.isBlank()) {
                throw new IllegalArgumentException("coordinates[" + index + "].parameterGuid must be non-blank");
            }
            final Object rawValue = map.get("value");
            if (!(rawValue instanceof Number n) || !Float.isFinite(n.floatValue())) {
                throw new IllegalArgumentException("coordinates[" + index + "].value must be a finite number");
            }
            out.add(new ArtPathAuthoringSnapshot.Coordinate(guid, n.floatValue()));
        }
        return List.copyOf(out);
    }

    private static Map<String, Object> brushPreset(final ArtPathBrushPreset preset) {
        return linked(
                entry("guid", preset.guid()),
                entry("name", preset.name()),
                entry("id", preset.id().orElse(null)),
                entry("curveType", preset.drawingCurveType().orElse(null)),
                entry("widthCoefficient", preset.widthCoefficient()));
    }

    private Map<String, Object> write(final Map<String, Object> arguments) {
        final Map<String, Object> checked = copyObject(arguments, "arguments");
        final String operation = requiredString(checked, "operation");
        try {
            return envelope(
                    switch (operation) {
                        case "create" -> create(checked);
                        case "rename" -> rename(checked);
                        case "set_id" -> setId(checked);
                        case "edit" -> edit(checked);
                        case "set_geometry" -> setGeometry(checked);
                        case "set_brush" -> setBrush(checked);
                        case "delete" -> delete(checked);
                        default ->
                            writeFailure(
                                    operation,
                                    "NOT_APPLIED",
                                    "INVALID_ARGUMENT",
                                    "operation must be create, rename, set_id, edit, set_geometry, set_brush, or delete",
                                    null,
                                    null);
                    });
        } catch (StaleState failure) {
            return envelope(writeFailure(
                    operation, "REJECTED_STALE", "STALE_STATE", failure.getMessage(), null, safeStateToken()));
        } catch (NoSuchElementException failure) {
            return envelope(writeFailure(
                    operation,
                    "NOT_APPLIED",
                    "ART_PATH_NOT_FOUND",
                    "The requested ArtPath is absent from the active model",
                    target(arguments.get("id")),
                    safeStateToken()));
        } catch (dev.turboism.sdk.permission.CubismPermissionException | SecurityException failure) {
            return envelope(writeFailure(
                    operation,
                    "NOT_APPLIED",
                    "PERMISSION_DENIED",
                    "The MCP plugin is not permitted to modify the active Cubism model",
                    target(arguments.get("id")),
                    safeStateToken()));
        } catch (UnsupportedOperationException failure) {
            return envelope(writeFailure(
                    operation,
                    "UNAVAILABLE",
                    "NO_VERIFIED_PROVIDER",
                    "The active Cubism version has no admitted ArtPath writer",
                    target(arguments.get("id")),
                    safeStateToken()));
        } catch (IllegalArgumentException failure) {
            return envelope(writeFailure(
                    operation,
                    "NOT_APPLIED",
                    "INVALID_ARGUMENT",
                    safeMessage(failure),
                    target(arguments.get("id")),
                    safeStateToken()));
        } catch (IllegalStateException failure) {
            final boolean stale = safeMessage(failure).toLowerCase(Locale.ROOT).contains("stale");
            return envelope(writeFailure(
                    operation,
                    stale ? "REJECTED_STALE" : "OUTCOME_UNKNOWN",
                    stale ? "STALE_REFERENCE" : "WRITE_FAILED",
                    stale
                            ? "The ArtPath reference became stale before the write completed"
                            : "The ArtPath write outcome could not be proven",
                    target(arguments.get("id")),
                    safeStateToken()));
        } catch (RuntimeException failure) {
            return envelope(writeFailure(
                    operation,
                    "OUTCOME_UNKNOWN",
                    "WRITE_FAILED",
                    "The ArtPath write outcome could not be proven",
                    target(arguments.get("id")),
                    safeStateToken()));
        }
    }

    private Map<String, Object> create(final Map<String, Object> arguments) {
        only(
                arguments,
                "operation",
                "name",
                "controlPoints",
                "closed",
                "brushGuid",
                "curveType",
                "parent",
                "expectedState");
        final Context beforeContext = context();
        requireExpectedState(arguments.get("expectedState"), beforeContext);
        final String name = requiredBoundedString(arguments, "name", 1, 1024);
        final List<ArtPathPoint> controlPoints = parseControlPoints(arguments.get("controlPoints"));
        final boolean closed = arguments.containsKey("closed")
                && arguments.get("closed") != null
                && requiredBoolean(arguments, "closed");
        final Optional<String> brushGuid = optionalNullableBoundedString(arguments, "brushGuid", 1, 256);
        final Optional<String> curveType = optionalNullableBoundedString(arguments, "curveType", 1, 64);
        final Optional<ModelObjectReference> parent = parseOptionalParentReference(arguments.get("parent"));
        final ArtPathGeometry geometry = new ArtPathGeometry(controlPoints, closed, brushGuid, curveType);
        final ArtPath created = beforeContext.artPaths().create(name, parent, geometry);
        final Context afterContext = context();
        final Map<String, Object> after = artPath(afterContext.artPaths().find(created.id()));
        return writeSuccess(
                "create", "APPLIED", target(created.id().value()), null, after, beforeContext, afterContext);
    }

    private Map<String, Object> setGeometry(final Map<String, Object> arguments) {
        only(
                arguments,
                "operation",
                "id",
                "controlPoints",
                "closed",
                "curveType",
                "clippingMaskIds",
                "invertClippingMask",
                "expectedState");
        final List<ArtPathPoint> controlPoints =
                arguments.containsKey("controlPoints") ? parseControlPoints(arguments.get("controlPoints")) : null;
        final Boolean closed = arguments.containsKey("closed") ? requiredBoolean(arguments, "closed") : null;
        final String curveType =
                arguments.containsKey("curveType") ? requiredBoundedString(arguments, "curveType", 1, 64) : null;
        final List<ArtMeshId> clippingMaskIds = arguments.containsKey("clippingMaskIds")
                ? parseClippingMaskIds(arguments.get("clippingMaskIds"))
                : null;
        final Boolean invertClippingMask =
                arguments.containsKey("invertClippingMask") ? requiredBoolean(arguments, "invertClippingMask") : null;
        if (controlPoints == null
                && closed == null
                && curveType == null
                && clippingMaskIds == null
                && invertClippingMask == null) {
            throw new IllegalArgumentException(
                    "set_geometry requires at least one of controlPoints, closed, curveType, clippingMaskIds, or invertClippingMask");
        }
        return mutate(arguments, "set_geometry", requiredString(arguments, "id"), (model, value) -> {
            if (controlPoints != null) value.setControlPoints(controlPoints);
            if (closed != null) value.setClosed(closed);
            if (curveType != null) value.setCurveType(curveType);
            if (clippingMaskIds != null) value.setClippingMaskIds(clippingMaskIds);
            if (invertClippingMask != null) value.setInvertClippingMask(invertClippingMask);
        });
    }

    private Map<String, Object> setBrush(final Map<String, Object> arguments) {
        only(arguments, "operation", "id", "brushGuid", "expectedState");
        if (!arguments.containsKey("brushGuid")) {
            throw new IllegalArgumentException("set_brush requires brushGuid (string or null)");
        }
        final Optional<String> brushGuid = optionalNullableBoundedString(arguments, "brushGuid", 1, 256);
        return mutate(
                arguments,
                "set_brush",
                requiredString(arguments, "id"),
                (model, value) -> value.setBrushGuid(brushGuid));
    }

    private Map<String, Object> rename(final Map<String, Object> arguments) {
        only(arguments, "operation", "id", "name", "expectedState");
        final String requested = requiredBoundedString(arguments, "name", 1, 1024);
        return mutate(arguments, "rename", requiredString(arguments, "id"), (model, value) -> value.setName(requested));
    }

    private Map<String, Object> setId(final Map<String, Object> arguments) {
        only(arguments, "operation", "id", "newId", "expectedState");
        final String newId = requiredBoundedString(arguments, "newId", 1, 256);
        return mutate(arguments, "set_id", newId, (model, value) -> value.setId(new ArtPathId(newId)));
    }

    private Map<String, Object> edit(final Map<String, Object> arguments) {
        only(
                arguments,
                "operation",
                "id",
                "opacity",
                "drawOrder",
                "visible",
                "locked",
                "parent",
                "parentIndex",
                "expectedState");
        final Float opacity = arguments.containsKey("opacity") ? requiredFloat(arguments, "opacity", 0.0F, 1.0F) : null;
        final Integer drawOrder =
                arguments.containsKey("drawOrder") ? requiredInteger(arguments, "drawOrder", 0, 1000) : null;
        final Boolean visible = arguments.containsKey("visible") ? requiredBoolean(arguments, "visible") : null;
        final Boolean locked = arguments.containsKey("locked") ? requiredBoolean(arguments, "locked") : null;
        final Map<String, Object> parent = arguments.containsKey("parent") && arguments.get("parent") != null
                ? copyObject(arguments.get("parent"), "parent")
                : null;
        final int parentIndex = optionalInteger(arguments, "parentIndex", -1, -1, Integer.MAX_VALUE);
        if (opacity == null && drawOrder == null && visible == null && locked == null && parent == null) {
            throw new IllegalArgumentException(
                    "edit requires at least one of opacity, drawOrder, visible, locked, or parent");
        }
        final String parentKind =
                parent == null ? null : requiredString(parent, "kind").toLowerCase(Locale.ROOT);
        final String parentId = parent == null ? null : requiredBoundedString(parent, "id", 1, 256);
        if (parent != null) {
            only(parent, "kind", "id");
            if (!"part".equals(parentKind)
                    && !"warp_deformer".equals(parentKind)
                    && !"rotation_deformer".equals(parentKind)
                    && !"deformer".equals(parentKind)) {
                throw new IllegalArgumentException(
                        "parent.kind must be part, warp_deformer, rotation_deformer, or deformer");
            }
        }
        return mutate(arguments, "edit", requiredString(arguments, "id"), (model, value) -> {
            if (visible != null) value.setVisible(visible);
            if (locked != null) value.setLocked(locked);
            if (opacity != null) value.setOpacity(opacity);
            if (drawOrder != null) value.setDrawOrder(drawOrder);
            if (parentKind != null) {
                if ("part".equals(parentKind)) {
                    final Part targetPart = model.parts().find(new PartId(parentId));
                    value.setParent(targetPart, parentIndex);
                } else {
                    final Deformer targetDeformer = model.deformers().find(new DeformerId(parentId));
                    value.setParent(targetDeformer, parentIndex);
                }
            }
        });
    }

    private Map<String, Object> delete(final Map<String, Object> arguments) {
        only(arguments, "operation", "id", "expectedState");
        final Context beforeContext = context();
        requireExpectedState(arguments.get("expectedState"), beforeContext);
        final String id = requiredString(arguments, "id");
        final ArtPathId artPathId = new ArtPathId(id);
        final ArtPath value = beforeContext.artPaths().find(artPathId);
        final Map<String, Object> before = artPath(value);
        beforeContext.artPaths().remove(artPathId);
        final Context afterContext = context();
        return writeSuccess("delete", "APPLIED", target(id), before, null, beforeContext, afterContext);
    }

    private Map<String, Object> mutate(
            final Map<String, Object> arguments,
            final String operation,
            final String readbackId,
            final java.util.function.BiConsumer<CubismModel, ArtPath> mutation) {
        final Context beforeContext = context();
        requireExpectedState(arguments.get("expectedState"), beforeContext);
        final String originalId = requiredString(arguments, "id");
        final ArtPath value = beforeContext.artPaths().find(new ArtPathId(originalId));
        final Map<String, Object> before = artPath(value);
        try {
            Objects.requireNonNull(mutation, "mutation").accept(beforeContext.model(), value);
        } catch (dev.turboism.sdk.permission.CubismPermissionException
                | SecurityException
                | IllegalArgumentException
                | UnsupportedOperationException
                | NoSuchElementException failure) {
            throw failure;
        } catch (IllegalStateException failure) {
            if (safeMessage(failure).toLowerCase(Locale.ROOT).contains("stale")) {
                throw failure;
            }
            return mutationFailure(operation, originalId, readbackId, before);
        } catch (RuntimeException failure) {
            return mutationFailure(operation, originalId, readbackId, before);
        }
        final Context afterContext = context();
        final Map<String, Object> after = artPath(afterContext.artPaths().find(new ArtPathId(readbackId)));
        final String outcome = before.equals(after) ? "NO_CHANGE" : "APPLIED";
        return writeSuccess(operation, outcome, target(originalId), before, after, beforeContext, afterContext);
    }

    private Map<String, Object> mutationFailure(
            final String operation,
            final String originalId,
            final String readbackId,
            final Map<String, Object> before) {
        try {
            final Context afterContext = context();
            final ArtPath current = findAfterFailure(afterContext.artPaths(), originalId, readbackId);
            final Map<String, Object> readback = artPath(current);
            final boolean restored = before.equals(readback);
            return writeFailure(
                    operation,
                    restored ? "ROLLED_BACK" : "OUTCOME_UNKNOWN",
                    restored ? "WRITE_ROLLED_BACK" : "WRITE_FAILED",
                    restored
                            ? "The ArtPath write failed and restoration was verified"
                            : "The ArtPath write failed and restoration could not be verified",
                    target(originalId),
                    stateToken(afterContext));
        } catch (RuntimeException readbackFailure) {
            return writeFailure(
                    operation,
                    "OUTCOME_UNKNOWN",
                    "WRITE_FAILED",
                    "The ArtPath write failed and the resulting state could not be read",
                    target(originalId),
                    safeStateToken());
        }
    }

    private static ArtPath findAfterFailure(final ArtPaths artPaths, final String originalId, final String readbackId) {
        try {
            return artPaths.find(new ArtPathId(readbackId));
        } catch (NoSuchElementException absentAtReadbackId) {
            if (readbackId.equals(originalId)) throw absentAtReadbackId;
            return artPaths.find(new ArtPathId(originalId));
        }
    }

    private static void requireExpectedState(final Object expectedValue, final Context actual) {
        if (expectedValue == null) return;
        final Map<String, Object> expected = copyObject(expectedValue, "expectedState");
        only(
                expected,
                "documentId",
                "modelId",
                "historyAvailability",
                "historyGeneration",
                "historyRevision",
                "providerVersion");
        final Map<String, Object> current = stateToken(actual);
        for (String field : List.of(
                "documentId",
                "modelId",
                "historyAvailability",
                "historyGeneration",
                "historyRevision",
                "providerVersion")) {
            if (!Objects.equals(expected.get(field), current.get(field))) {
                throw new StaleState("expectedState does not match current " + field);
            }
        }
    }

    private Map<String, Object> safeStateToken() {
        try {
            return stateToken(context());
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static Map<String, Object> writeSuccess(
            final String operation,
            final String outcome,
            final Map<String, Object> target,
            final Map<String, Object> before,
            final Map<String, Object> after,
            final Context beforeContext,
            final Context afterContext) {
        return linked(
                entry("ok", true),
                entry("operation", operation),
                entry("outcome", outcome),
                entry("target", target),
                entry("provider", provider(afterContext.providerVersion())),
                entry("result", linked(entry("before", before), entry("after", after), entry("readback", after))),
                entry("history", history(beforeContext.history(), afterContext.history())),
                entry("stateToken", stateToken(afterContext)));
    }

    private static Map<String, Object> writeFailure(
            final String operation,
            final String outcome,
            final String code,
            final String message,
            final Map<String, Object> target,
            final Map<String, Object> stateToken) {
        return linked(
                entry("ok", false),
                entry("operation", operation),
                entry("outcome", outcome),
                entry("target", target),
                entry("provider", providerForState(stateToken)),
                entry("stateToken", stateToken),
                entry("error", linked(entry("code", code), entry("message", message))));
    }

    private static Map<String, Object> history(final HistorySnapshot before, final HistorySnapshot after) {
        final HistoryEntry appended = newHistoryEntry(before, after);
        final int entriesAdded = appended == null ? 0 : 1;
        final String label = appended == null ? null : appended.label();
        return linked(
                entry("availability", after.availability().name()),
                entry("generation", after.generation()),
                entry("revisionBefore", before.revision()),
                entry("revisionAfter", after.revision()),
                entry("positionBefore", before.position()),
                entry("positionAfter", after.position()),
                entry("entriesAdded", entriesAdded),
                entry(
                        "entryId",
                        appended == null
                                ? null
                                : appended.entryId().map(id -> id.value()).orElse(null)),
                entry(
                        "transactionId",
                        appended == null ? null : appended.transactionId().orElse(null)),
                entry("label", label));
    }

    private static HistoryEntry newHistoryEntry(final HistorySnapshot before, final HistorySnapshot after) {
        if (before.availability() != HistorySnapshot.Availability.AVAILABLE
                || after.availability() != HistorySnapshot.Availability.AVAILABLE
                || before.generation() != after.generation()
                || after.revision() <= before.revision()
                || !before.documentBindingId().equals(after.documentBindingId())
                || !before.managerBindingId().equals(after.managerBindingId())) {
            return null;
        }
        if (after.entries().isEmpty() || after.entries().size() != after.position()) return null;
        final int index = after.position() - 1;
        if (index == before.position()) {
            if (!before.entries().subList(0, index).equals(after.entries().subList(0, index))) return null;
        } else {
            return null;
        }
        return after.entries().get(index);
    }

    private static Map<String, Object> target(final Object id) {
        if (!(id instanceof String text) || text.isBlank()) return null;
        return linked(entry("kind", "art_path"), entry("id", text));
    }

    private Context context() {
        final DocumentSnapshot document =
                cubism.activeModelDocument().orElseThrow(() -> new NoActiveModel("No active Cubism model document"));
        final ModelSnapshot modelSnapshot =
                cubism.activeModel().orElseThrow(() -> new NoActiveModel("No active Cubism model"));
        final CubismModel model = cubism.model().active();
        final ArtPaths artPaths = Objects.requireNonNull(model.artPaths(), "artPaths");
        final String providerVersion = artPaths.providerVersion()
                .filter(SUPPORTED_VERSIONS::contains)
                .orElseThrow(
                        () -> new UnsupportedOperationException("No exact-version Editor ArtPath provider is bound"));
        final HistorySnapshot history = Objects.requireNonNull(cubism.history().snapshot(), "history snapshot");
        return new Context(document, modelSnapshot, model, artPaths, providerVersion, history);
    }

    /** Projects an {@link ArtPath} snapshot into a validated {@link EditArtPathData} payload. */
    static EditArtPathData toEditData(final ArtPath value) {
        final ArtPath checked = Objects.requireNonNull(value, "artPath");
        return new EditArtPathData(
                checked.name(),
                checked.parentPartId(),
                checked.parentDeformerId(),
                checked.drawOrder(),
                checked.getOpacity(),
                checked.brushGuid(),
                checked.curveType(),
                checked.controlPointCount(),
                EditLabelColor.of(EditLabelColorType.UNDEFINED));
    }

    private static Map<String, Object> artPath(final ArtPath value) {
        final ArtPath checked = Objects.requireNonNull(value, "artPath");
        final EditArtPathData data = toEditData(checked);
        final List<Map<String, Object>> controlPoints = checked.controlPoints().stream()
                .map(McpArtPathDomain::controlPoint)
                .toList();
        final List<String> clippingMaskIds =
                checked.clippingMaskIds().stream().map(ArtMeshId::value).toList();
        return linked(
                entry("id", checked.id().value()),
                entry("name", data.name()),
                entry("index", checked.index()),
                entry("parentPartId", data.parentId().map(PartId::value).orElse(null)),
                entry(
                        "parentDeformerId",
                        data.parentDeformerId().map(DeformerId::value).orElse(null)),
                entry("visible", checked.visible()),
                entry("locked", checked.locked()),
                entry("visibleInHierarchy", checked.visibleInHierarchy()),
                entry("lockedInHierarchy", checked.lockedInHierarchy()),
                entry("opacity", (float) data.opacity()),
                entry("drawOrder", data.drawOrder()),
                entry("brushGuid", data.brushGuid().orElse(null)),
                entry("curveType", data.curveType().orElse(null)),
                entry("controlPointCount", data.controlPointCount()),
                entry("controlPoints", controlPoints),
                entry("closed", checked.closed()),
                entry("clippingMaskIds", clippingMaskIds),
                entry("invertClippingMask", checked.invertClippingMask()),
                entry("availability", "AVAILABLE"));
    }

    private static Map<String, Object> controlPoint(final ArtPathPoint point) {
        return linked(
                entry("pointId", point.pointId().orElse(null)),
                entry("x", point.position().x()),
                entry("y", point.position().y()),
                entry("width", point.width()),
                entry("opacity", point.opacity()),
                entry(
                        "color",
                        linked(
                                entry("red", point.color().red()),
                                entry("green", point.color().green()),
                                entry("blue", point.color().blue()),
                                entry("alpha", point.color().alpha()))),
                entry("corner", point.corner()));
    }

    private static Map<String, Object> success(final String operation, final Context context, final Object result) {
        return linked(
                entry("ok", true),
                entry("operation", operation),
                entry("availability", "AVAILABLE"),
                entry("provider", provider(context.providerVersion())),
                entry("stateToken", stateToken(context)),
                entry("result", result));
    }

    private static Map<String, Object> readFailure(
            final String operation,
            final String availability,
            final String code,
            final String message,
            final Map<String, Object> stateToken) {
        return linked(
                entry("ok", false),
                entry("operation", operation),
                entry("availability", availability),
                entry("provider", providerForState(stateToken)),
                entry("stateToken", stateToken),
                entry("error", linked(entry("code", code), entry("message", message))));
    }

    private static Map<String, Object> provider() {
        return provider(null);
    }

    private static Map<String, Object> provider(final String activeVersion) {
        return linked(
                entry("capabilityId", ART_PATH_CAPABILITY_ID),
                entry("supportedVersions", SUPPORTED_VERSIONS),
                entry("activeVersion", activeVersion));
    }

    private static Map<String, Object> providerForState(final Map<String, Object> stateToken) {
        if (stateToken != null
                && stateToken.get("providerVersion") instanceof String version
                && SUPPORTED_VERSIONS.contains(version)) {
            return provider(version);
        }
        return provider();
    }

    private static Map<String, Object> stateToken(final Context context) {
        return linked(
                entry("documentId", context.document().documentId()),
                entry("modelId", context.modelSnapshot().modelId()),
                entry("historyAvailability", context.history().availability().name()),
                entry("historyGeneration", context.history().generation()),
                entry("historyRevision", context.history().revision()),
                entry("providerVersion", context.providerVersion()));
    }

    private static Map<String, Object> envelope(final Map<String, Object> output) {
        final Map<String, Object> safe = McpJsonSupport.encodable(output);
        return linked(
                entry("content", List.of(linked(entry("type", "text"), entry("text", Json.stringify(safe))))),
                entry("structuredContent", safe),
                entry("isError", !Boolean.TRUE.equals(safe.get("ok"))));
    }

    private static Map<String, Object> readDefinition() {
        return linked(
                entry("name", ART_PATHS_READ),
                entry("title", "Read Cubism ArtPaths"),
                entry(
                        "description",
                        "Reads Cubism 5.1+ ArtPath objects and brush presets from the active modeling document "
                                + "(operation: list, get, or brushes). Exposes ID, name, parent part/deformer, "
                                + "visibility/lock flags, opacity, draw order, brush GUID, curve type, control points, "
                                + "closed flag, clipping mask metadata, and read-only brush catalog presets."),
                entry(
                        "inputSchema",
                        object(
                                properties(
                                        entry(
                                                "operation",
                                                enumSchema(
                                                        "Read operation.",
                                                        List.of("list", "get", "brushes", "keyform"))),
                                        entry("id", stringSchema("ArtPath ID (required for get and keyform).", 1, 256)),
                                        entry(
                                                "coordinates",
                                                linked(
                                                        entry("type", "array"),
                                                        entry(
                                                                "description",
                                                                "Complete parameter-GUID coordinate tuple (required for keyform)."),
                                                        entry("minItems", 1),
                                                        entry("maxItems", 32),
                                                        entry(
                                                                "items",
                                                                object(
                                                                        properties(
                                                                                entry(
                                                                                        "parameterGuid",
                                                                                        stringSchema(
                                                                                                "Parameter GUID.",
                                                                                                1,
                                                                                                256)),
                                                                                entry(
                                                                                        "value",
                                                                                        Map.of("type", "number"))),
                                                                        List.of("parameterGuid", "value"))))),
                                        entry(
                                                "offset",
                                                integerSchema(
                                                        "Zero-based list offset (list or brushes).",
                                                        0,
                                                        Integer.MAX_VALUE)),
                                        entry(
                                                "limit",
                                                integerSchema(
                                                        "Maximum items to return (list or brushes, 1..200).",
                                                        1,
                                                        MAX_LIMIT))),
                                List.of("operation"))),
                entry("outputSchema", readOutputSchema()),
                entry(
                        "annotations",
                        linked(
                                entry("readOnlyHint", true),
                                entry("destructiveHint", false),
                                entry("idempotentHint", true))));
    }

    private static Map<String, Object> writeDefinition() {
        return linked(
                entry("name", ART_PATHS_WRITE),
                entry("title", "Edit Cubism ArtPaths"),
                entry(
                        "description",
                        "Performs undoable Cubism 5.1+ ArtPath authoring and lifecycle edits (operation: create, rename, "
                                + "set_id, edit, set_geometry, set_brush, or delete). "
                                + "All mutations run inside the native Editor Undo envelope with palette refresh."),
                entry(
                        "inputSchema",
                        object(
                                properties(
                                        entry("operation", enumSchema("Write operation.", WRITE_OPERATIONS)),
                                        entry(
                                                "id",
                                                stringSchema(
                                                        "Target ArtPath ID (required except for create).", 1, 256)),
                                        entry("name", stringSchema("Display name (create or rename).", 1, 1024)),
                                        entry("newId", stringSchema("New Cubism ID (set_id only).", 1, 256)),
                                        entry(
                                                "opacity",
                                                linked(
                                                        entry("type", "number"),
                                                        entry("description", "Opacity within [0, 1] (edit only)."),
                                                        entry("minimum", 0.0),
                                                        entry("maximum", 1.0))),
                                        entry(
                                                "drawOrder",
                                                integerSchema("Draw order within [0, 1000] (edit only).", 0, 1000)),
                                        entry(
                                                "visible",
                                                linked(
                                                        entry("type", "boolean"),
                                                        entry("description", "Visibility flag (edit only)."))),
                                        entry(
                                                "locked",
                                                linked(
                                                        entry("type", "boolean"),
                                                        entry("description", "Lock flag (edit only)."))),
                                        entry(
                                                "controlPoints",
                                                linked(
                                                        entry("type", "array"),
                                                        entry(
                                                                "description",
                                                                "Ordered ArtPath control points (create or set_geometry; >= 2 points)."),
                                                        entry("minItems", 2),
                                                        entry("maxItems", MAX_CONTROL_POINTS),
                                                        entry("items", controlPointInputSchema()))),
                                        entry(
                                                "closed",
                                                linked(
                                                        entry("type", "boolean"),
                                                        entry(
                                                                "description",
                                                                "Whether the ArtPath curve is closed (create or set_geometry)."))),
                                        entry(
                                                "brushGuid",
                                                linked(
                                                        entry("type", List.of("string", "null")),
                                                        entry(
                                                                "description",
                                                                "Brush GUID or null to clear (create or set_brush)."))),
                                        entry(
                                                "curveType",
                                                stringSchema(
                                                        "Line algorithm / curve type (create or set_geometry).",
                                                        1,
                                                        64)),
                                        entry(
                                                "clippingMaskIds",
                                                linked(
                                                        entry("type", "array"),
                                                        entry(
                                                                "description",
                                                                "Clipping mask ArtMesh IDs (set_geometry only)."),
                                                        entry("maxItems", MAX_CLIPPING_MASKS),
                                                        entry("items", stringSchema()))),
                                        entry(
                                                "invertClippingMask",
                                                linked(
                                                        entry("type", "boolean"),
                                                        entry(
                                                                "description",
                                                                "Invert clipping mask flag (set_geometry only)."))),
                                        entry(
                                                "parent",
                                                object(
                                                        properties(
                                                                entry(
                                                                        "kind",
                                                                        enumSchema(
                                                                                "Parent kind.",
                                                                                List.of(
                                                                                        "part",
                                                                                        "warp_deformer",
                                                                                        "rotation_deformer",
                                                                                        "deformer"))),
                                                                entry("id", stringSchema("Parent object ID.", 1, 256))),
                                                        List.of("kind", "id"))),
                                        entry(
                                                "parentIndex",
                                                integerSchema(
                                                        "Sibling index under parent; -1 appends (edit only).",
                                                        -1,
                                                        Integer.MAX_VALUE)),
                                        entry(
                                                "expectedState",
                                                object(
                                                        properties(
                                                                entry("documentId", Map.of("type", "string")),
                                                                entry("modelId", Map.of("type", "string")),
                                                                entry("historyAvailability", Map.of("type", "string")),
                                                                entry("historyGeneration", Map.of("type", "integer")),
                                                                entry("historyRevision", Map.of("type", "integer")),
                                                                entry("providerVersion", Map.of("type", "string"))),
                                                        List.of()))),
                                List.of("operation"))),
                entry("outputSchema", writeOutputSchema()),
                entry(
                        "annotations",
                        linked(
                                entry("readOnlyHint", false),
                                entry("destructiveHint", true),
                                entry("idempotentHint", false))));
    }

    private static Map<String, Object> readOutputSchema() {
        return linked(
                entry("$schema", "https://json-schema.org/draft/2020-12/schema"),
                entry(
                        "oneOf",
                        List.of(
                                object(
                                        linked(
                                                entry("ok", constant(true)),
                                                entry("operation", constant("list")),
                                                entry("availability", constant("AVAILABLE")),
                                                entry("provider", providerSchema()),
                                                entry("stateToken", stateTokenSchema()),
                                                entry("result", pageSchema())),
                                        List.of("ok", "operation", "availability", "provider", "stateToken", "result")),
                                object(
                                        linked(
                                                entry("ok", constant(true)),
                                                entry("operation", constant("get")),
                                                entry("availability", constant("AVAILABLE")),
                                                entry("provider", providerSchema()),
                                                entry("stateToken", stateTokenSchema()),
                                                entry("result", artPathSchema())),
                                        List.of("ok", "operation", "availability", "provider", "stateToken", "result")),
                                object(
                                        linked(
                                                entry("ok", constant(true)),
                                                entry("operation", constant("brushes")),
                                                entry("availability", constant("AVAILABLE")),
                                                entry("provider", providerSchema()),
                                                entry("stateToken", stateTokenSchema()),
                                                entry("result", brushPageSchema())),
                                        List.of("ok", "operation", "availability", "provider", "stateToken", "result")),
                                object(
                                        linked(
                                                entry("ok", constant(true)),
                                                entry("operation", constant("keyform")),
                                                entry("availability", constant("AVAILABLE")),
                                                entry("provider", providerSchema()),
                                                entry("stateToken", stateTokenSchema()),
                                                entry("result", keyformResultSchema())),
                                        List.of("ok", "operation", "availability", "provider", "stateToken", "result")),
                                failureSchema())));
    }

    private static Map<String, Object> keyformResultSchema() {
        return object(
                linked(
                        entry(
                                "coordinates",
                                linked(
                                        entry("type", "array"),
                                        entry(
                                                "items",
                                                object(
                                                        linked(
                                                                entry("parameterGuid", Map.of("type", "string")),
                                                                entry("value", Map.of("type", "number"))),
                                                        List.of("parameterGuid", "value"))))),
                        entry("defaultKeyform", Map.of("type", "boolean")),
                        entry("formGuid", Map.of("type", "string")),
                        entry("drawOrder", Map.of("type", "integer")),
                        entry("opacity", Map.of("type", "number")),
                        entry("controlPoints", linked(entry("type", "array"), entry("items", controlPointSchema())))),
                List.of("coordinates", "defaultKeyform", "formGuid", "drawOrder", "opacity", "controlPoints"));
    }

    private static Map<String, Object> writeOutputSchema() {
        return linked(
                entry("$schema", "https://json-schema.org/draft/2020-12/schema"),
                entry(
                        "oneOf",
                        List.of(
                                object(
                                        linked(
                                                entry("ok", constant(true)),
                                                entry("operation", enumSchema(WRITE_OPERATIONS)),
                                                entry("outcome", enumSchema(List.of("APPLIED", "NO_CHANGE"))),
                                                entry("target", targetSchema()),
                                                entry("provider", providerSchema()),
                                                entry("result", writeResultSchema()),
                                                entry("history", historySchema()),
                                                entry("stateToken", stateTokenSchema())),
                                        List.of(
                                                "ok",
                                                "operation",
                                                "outcome",
                                                "target",
                                                "provider",
                                                "result",
                                                "history",
                                                "stateToken")),
                                object(
                                        linked(
                                                entry("ok", constant(false)),
                                                entry("operation", stringSchema()),
                                                entry(
                                                        "outcome",
                                                        enumSchema(List.of(
                                                                "NOT_APPLIED",
                                                                "REJECTED_STALE",
                                                                "UNAVAILABLE",
                                                                "ROLLED_BACK",
                                                                "RECOVERY_FAILED",
                                                                "OUTCOME_UNKNOWN"))),
                                                entry("target", nullableObjectSchema(targetSchema())),
                                                entry("provider", providerSchema()),
                                                entry("stateToken", nullableObjectSchema(stateTokenSchema())),
                                                entry(
                                                        "error",
                                                        object(
                                                                linked(
                                                                        entry("code", stringSchema()),
                                                                        entry("message", stringSchema())),
                                                                List.of("code", "message")))),
                                        List.of(
                                                "ok",
                                                "operation",
                                                "outcome",
                                                "target",
                                                "provider",
                                                "stateToken",
                                                "error")))));
    }

    private static Map<String, Object> writeResultSchema() {
        return object(
                linked(
                        entry("before", nullableObjectSchema(artPathSchema())),
                        entry("after", nullableObjectSchema(artPathSchema())),
                        entry("readback", nullableObjectSchema(artPathSchema()))),
                List.of("before", "after", "readback"));
    }

    private static Map<String, Object> targetSchema() {
        return object(linked(entry("kind", constant("art_path")), entry("id", stringSchema())), List.of("kind", "id"));
    }

    private static Map<String, Object> brushPageSchema() {
        return object(
                linked(
                        entry("items", arraySchema(brushPresetSchema())),
                        entry("offset", integerSchema(0, null)),
                        entry("limit", integerSchema(1, MAX_LIMIT)),
                        entry("total", integerSchema(0, null)),
                        entry("nextOffset", nullableIntegerSchema(0))),
                List.of("items", "offset", "limit", "total", "nextOffset"));
    }

    private static Map<String, Object> brushPresetSchema() {
        return object(
                linked(
                        entry("guid", stringSchema()),
                        entry("name", stringSchema()),
                        entry("id", nullableStringSchema()),
                        entry("curveType", nullableStringSchema()),
                        entry("widthCoefficient", numberSchema())),
                List.of("guid", "name", "id", "curveType", "widthCoefficient"));
    }

    private static Map<String, Object> pageSchema() {
        return object(
                linked(
                        entry("items", arraySchema(artPathSchema())),
                        entry("offset", integerSchema(0, null)),
                        entry("limit", integerSchema(1, MAX_LIMIT)),
                        entry("total", integerSchema(0, null)),
                        entry("nextOffset", nullableIntegerSchema(0))),
                List.of("items", "offset", "limit", "total", "nextOffset"));
    }

    private static Map<String, Object> artPathSchema() {
        return object(
                linked(
                        entry("id", stringSchema()),
                        entry("name", stringSchema()),
                        entry("index", integerSchema(0, null)),
                        entry("parentPartId", nullableStringSchema()),
                        entry("parentDeformerId", nullableStringSchema()),
                        entry("visible", Map.of("type", "boolean")),
                        entry("locked", Map.of("type", "boolean")),
                        entry("visibleInHierarchy", Map.of("type", "boolean")),
                        entry("lockedInHierarchy", Map.of("type", "boolean")),
                        entry("opacity", numberSchema()),
                        entry("drawOrder", integerSchema(null, null)),
                        entry("brushGuid", nullableStringSchema()),
                        entry("curveType", nullableStringSchema()),
                        entry("controlPointCount", integerSchema(0, null)),
                        entry("controlPoints", arraySchema(controlPointSchema())),
                        entry("closed", Map.of("type", "boolean")),
                        entry("clippingMaskIds", arraySchema(stringSchema())),
                        entry("invertClippingMask", Map.of("type", "boolean")),
                        entry("availability", constant("AVAILABLE"))),
                List.of(
                        "id",
                        "name",
                        "index",
                        "parentPartId",
                        "parentDeformerId",
                        "visible",
                        "locked",
                        "visibleInHierarchy",
                        "lockedInHierarchy",
                        "opacity",
                        "drawOrder",
                        "brushGuid",
                        "curveType",
                        "controlPointCount",
                        "controlPoints",
                        "closed",
                        "clippingMaskIds",
                        "invertClippingMask",
                        "availability"));
    }

    private static Map<String, Object> controlPointSchema() {
        return object(
                linked(
                        entry("pointId", nullableStringSchema()),
                        entry("x", numberSchema()),
                        entry("y", numberSchema()),
                        entry("width", numberSchema()),
                        entry("opacity", numberSchema()),
                        entry("color", colorSchema()),
                        entry("corner", Map.of("type", "boolean"))),
                List.of("pointId", "x", "y", "width", "opacity", "color", "corner"));
    }

    private static Map<String, Object> controlPointInputSchema() {
        return object(
                linked(
                        entry("pointId", nullableStringSchema()),
                        entry("x", numberSchema()),
                        entry("y", numberSchema()),
                        entry("width", linked(entry("type", "number"), entry("minimum", 0.0))),
                        entry("opacity", linked(entry("type", "number"), entry("minimum", 0.0), entry("maximum", 1.0))),
                        entry("color", colorSchema()),
                        entry("corner", Map.of("type", "boolean"))),
                List.of("x", "y"));
    }

    private static Map<String, Object> colorSchema() {
        final Map<String, Object> channel =
                linked(entry("type", "number"), entry("minimum", 0.0), entry("maximum", 1.0));
        return object(
                linked(entry("red", channel), entry("green", channel), entry("blue", channel), entry("alpha", channel)),
                List.of("red", "green", "blue", "alpha"));
    }

    private static Map<String, Object> historySchema() {
        return object(
                linked(
                        entry("availability", enumSchema(List.of("AVAILABLE", "UNAVAILABLE"))),
                        entry("generation", integerSchema(0, null)),
                        entry("revisionBefore", integerSchema(0, null)),
                        entry("revisionAfter", integerSchema(0, null)),
                        entry("positionBefore", integerSchema(0, null)),
                        entry("positionAfter", integerSchema(0, null)),
                        entry("entriesAdded", integerSchema(0, null)),
                        entry("entryId", nullableStringSchema()),
                        entry("transactionId", nullableStringSchema()),
                        entry("label", nullableStringSchema())),
                List.of(
                        "availability",
                        "generation",
                        "revisionBefore",
                        "revisionAfter",
                        "positionBefore",
                        "positionAfter",
                        "entriesAdded",
                        "entryId",
                        "transactionId",
                        "label"));
    }

    private static Map<String, Object> providerSchema() {
        return object(
                linked(
                        entry("capabilityId", constant(ART_PATH_CAPABILITY_ID)),
                        entry(
                                "supportedVersions",
                                linked(
                                        entry("type", "array"),
                                        entry("items", enumSchema(SUPPORTED_VERSIONS)),
                                        entry("minItems", SUPPORTED_VERSIONS.size()),
                                        entry("maxItems", SUPPORTED_VERSIONS.size()))),
                        entry(
                                "activeVersion",
                                linked(
                                        entry("type", List.of("string", "null")),
                                        entry(
                                                "enum",
                                                java.util.stream.Stream.concat(
                                                                SUPPORTED_VERSIONS.stream(),
                                                                java.util.stream.Stream.of((String) null))
                                                        .toList())))),
                List.of("capabilityId", "supportedVersions", "activeVersion"));
    }

    private static Map<String, Object> stateTokenSchema() {
        return object(
                linked(
                        entry("documentId", stringSchema()),
                        entry("modelId", stringSchema()),
                        entry("historyAvailability", enumSchema(List.of("AVAILABLE", "UNAVAILABLE"))),
                        entry("historyGeneration", integerSchema(0, null)),
                        entry("historyRevision", integerSchema(0, null)),
                        entry("providerVersion", enumSchema(SUPPORTED_VERSIONS))),
                List.of(
                        "documentId",
                        "modelId",
                        "historyAvailability",
                        "historyGeneration",
                        "historyRevision",
                        "providerVersion"));
    }

    private static Map<String, Object> failureSchema() {
        return object(
                linked(
                        entry("ok", constant(false)),
                        entry("operation", stringSchema()),
                        entry("availability", enumSchema(List.of("AVAILABLE", "UNAVAILABLE"))),
                        entry("provider", providerSchema()),
                        entry("stateToken", nullableObjectSchema(stateTokenSchema())),
                        entry(
                                "error",
                                object(
                                        linked(entry("code", stringSchema()), entry("message", stringSchema())),
                                        List.of("code", "message")))),
                List.of("ok", "operation", "availability", "provider", "stateToken", "error"));
    }

    private static Map<String, Object> copyObject(final Object raw, final String label) {
        if (raw == null) return Map.of();
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(label + " must be a JSON object");
        }
        final LinkedHashMap<String, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                throw new IllegalArgumentException(label + " keys must be strings");
            }
            copy.put(key, entry.getValue());
        }
        return Collections.unmodifiableMap(copy);
    }

    private static void only(final Map<String, Object> arguments, final String... allowed) {
        final java.util.Set<String> valid = java.util.Set.of(allowed);
        for (String key : arguments.keySet()) {
            if (!valid.contains(key)) {
                throw new IllegalArgumentException("Unsupported argument: " + key);
            }
        }
    }

    private static String requiredString(final Map<String, Object> arguments, final String key) {
        return requiredBoundedString(arguments, key, 1, 256);
    }

    private static String requiredBoundedString(
            final Map<String, Object> arguments, final String key, final int min, final int max) {
        final Object raw = arguments.get(key);
        if (!(raw instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException(key + " must be a non-blank string");
        }
        if (text.length() < min || text.length() > max) {
            throw new IllegalArgumentException(key + " length must be between " + min + " and " + max);
        }
        return text;
    }

    private static int optionalInteger(
            final Map<String, Object> arguments, final String key, final int fallback, final int min, final int max) {
        if (!arguments.containsKey(key) || arguments.get(key) == null) return fallback;
        return requiredInteger(arguments, key, min, max);
    }

    private static int requiredInteger(
            final Map<String, Object> arguments, final String key, final int min, final int max) {
        final Object raw = arguments.get(key);
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(key + " must be an integer");
        }
        final double d = number.doubleValue();
        if (!Double.isFinite(d) || d != Math.rint(d)) {
            throw new IllegalArgumentException(key + " must be an integer");
        }
        final long l = number.longValue();
        if (l < min || l > max) {
            throw new IllegalArgumentException(key + " must be between " + min + " and " + max);
        }
        return (int) l;
    }

    private static float requiredFloat(
            final Map<String, Object> arguments, final String key, final float min, final float max) {
        final Object raw = arguments.get(key);
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(key + " must be a number");
        }
        final float value = number.floatValue();
        if (!Float.isFinite(value) || value < min || value > max) {
            throw new IllegalArgumentException(key + " must be between " + min + " and " + max);
        }
        return value;
    }

    private static boolean requiredBoolean(final Map<String, Object> arguments, final String key) {
        final Object raw = arguments.get(key);
        if (!(raw instanceof Boolean flag)) {
            throw new IllegalArgumentException(key + " must be a boolean");
        }
        return flag;
    }

    private static Optional<String> optionalNullableBoundedString(
            final Map<String, Object> arguments, final String key, final int min, final int max) {
        if (!arguments.containsKey(key) || arguments.get(key) == null) {
            return Optional.empty();
        }
        return Optional.of(requiredBoundedString(arguments, key, min, max));
    }

    private static Optional<ModelObjectReference> parseOptionalParentReference(final Object rawParent) {
        if (rawParent == null) {
            return Optional.empty();
        }
        final Map<String, Object> parent = copyObject(rawParent, "parent");
        only(parent, "kind", "id");
        final String parentKind = requiredString(parent, "kind").toLowerCase(Locale.ROOT);
        final String parentId = requiredBoundedString(parent, "id", 1, 256);
        final ModelObjectKind kind =
                switch (parentKind) {
                    case "part" -> ModelObjectKind.PART;
                    case "warp_deformer" -> ModelObjectKind.WARP_DEFORMER;
                    case "rotation_deformer" -> ModelObjectKind.ROTATION_DEFORMER;
                    case "deformer" -> ModelObjectKind.WARP_DEFORMER;
                    default ->
                        throw new IllegalArgumentException(
                                "parent.kind must be part, warp_deformer, rotation_deformer, or deformer");
                };
        return Optional.of(new ModelObjectReference(kind, parentId));
    }

    private static List<ArtPathPoint> parseControlPoints(final Object raw) {
        if (!(raw instanceof List<?> list) || list.size() < 2 || list.size() > MAX_CONTROL_POINTS) {
            throw new IllegalArgumentException(
                    "controlPoints must be an array with 2.." + MAX_CONTROL_POINTS + " points");
        }
        final List<ArtPathPoint> points = new ArrayList<>(list.size());
        for (int index = 0; index < list.size(); index++) {
            final Map<String, Object> item = copyObject(list.get(index), "controlPoints[" + index + "]");
            only(item, "pointId", "x", "y", "width", "opacity", "color", "corner");
            final float x = requiredFiniteFloat(item, "x");
            final float y = requiredFiniteFloat(item, "y");
            final float width = item.containsKey("width") && item.get("width") != null
                    ? requiredFloat(item, "width", 0.0F, Float.MAX_VALUE)
                    : 1.0F;
            final float opacity = item.containsKey("opacity") && item.get("opacity") != null
                    ? requiredFloat(item, "opacity", 0.0F, 1.0F)
                    : 1.0F;
            final Color color = item.containsKey("color") && item.get("color") != null
                    ? parseColor(item.get("color"))
                    : ArtPathPoint.DEFAULT_COLOR;
            final boolean corner =
                    item.containsKey("corner") && item.get("corner") != null && requiredBoolean(item, "corner");
            final Optional<String> pointId = optionalNullableBoundedString(item, "pointId", 1, 256);
            points.add(new ArtPathPoint(pointId, new Point2(x, y), width, opacity, color, corner));
        }
        return List.copyOf(points);
    }

    private static Color parseColor(final Object raw) {
        final Map<String, Object> color = copyObject(raw, "color");
        only(color, "red", "green", "blue", "alpha");
        return new Color(
                requiredFloat(color, "red", 0.0F, 1.0F),
                requiredFloat(color, "green", 0.0F, 1.0F),
                requiredFloat(color, "blue", 0.0F, 1.0F),
                requiredFloat(color, "alpha", 0.0F, 1.0F));
    }

    private static List<ArtMeshId> parseClippingMaskIds(final Object raw) {
        if (!(raw instanceof List<?> list) || list.size() > MAX_CLIPPING_MASKS) {
            throw new IllegalArgumentException(
                    "clippingMaskIds must be an array with at most " + MAX_CLIPPING_MASKS + " IDs");
        }
        final List<ArtMeshId> ids = new ArrayList<>(list.size());
        for (int index = 0; index < list.size(); index++) {
            final Object item = list.get(index);
            if (!(item instanceof String text) || text.isBlank() || text.length() > 256) {
                throw new IllegalArgumentException(
                        "clippingMaskIds[" + index + "] must be a non-blank string of length 1..256");
            }
            ids.add(new ArtMeshId(text));
        }
        return List.copyOf(ids);
    }

    private static float requiredFiniteFloat(final Map<String, Object> arguments, final String key) {
        final Object raw = arguments.get(key);
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(key + " must be a number");
        }
        final float value = number.floatValue();
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException(key + " must be a finite number");
        }
        return value;
    }

    private static String errorCode(final RuntimeException failure) {
        final String message = safeMessage(failure).toLowerCase(Locale.ROOT);
        if (message.contains("stale")) return "STALE_REFERENCE";
        return "HOST_UNAVAILABLE";
    }

    private static Map<String, Object> enumSchema(final String description, final List<String> values) {
        return immutableMap(entry("type", "string"), entry("description", description), entry("enum", values));
    }

    private static Map<String, Object> enumSchema(final List<String> values) {
        return linked(entry("type", "string"), entry("enum", values));
    }

    private static Map<String, Object> stringSchema() {
        return Map.of("type", "string");
    }

    private static Map<String, Object> nullableStringSchema() {
        return Map.of("type", List.of("string", "null"));
    }

    private static Map<String, Object> stringSchema(final String description, final int min, final int max) {
        return immutableMap(
                entry("type", "string"),
                entry("description", description),
                entry("minLength", min),
                entry("maxLength", max));
    }

    private static Map<String, Object> numberSchema() {
        return Map.of("type", "number");
    }

    private static Map<String, Object> integerSchema(final Integer minimum, final Integer maximum) {
        final LinkedHashMap<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "integer");
        if (minimum != null) schema.put("minimum", minimum);
        if (maximum != null) schema.put("maximum", maximum);
        return Collections.unmodifiableMap(schema);
    }

    private static Map<String, Object> integerSchema(final String description, final int min, final int max) {
        return immutableMap(
                entry("type", "integer"),
                entry("description", description),
                entry("minimum", min),
                entry("maximum", max));
    }

    private static Map<String, Object> nullableObjectSchema(final Map<String, Object> schema) {
        return linked(entry("oneOf", List.of(schema, Map.of("type", "null"))));
    }

    private static Map<String, Object> nullableIntegerSchema(final int minimum) {
        return linked(entry("type", List.of("integer", "null")), entry("minimum", minimum));
    }

    private static Map<String, Object> arraySchema(final Map<String, Object> items) {
        return linked(entry("type", "array"), entry("items", items));
    }

    private static Map<String, Object> constant(final Object value) {
        return Map.of("const", value);
    }

    private record Context(
            DocumentSnapshot document,
            ModelSnapshot modelSnapshot,
            CubismModel model,
            ArtPaths artPaths,
            String providerVersion,
            HistorySnapshot history) {}

    private static final class NoActiveModel extends RuntimeException {
        NoActiveModel(final String message) {
            super(message);
        }
    }

    private static final class StaleState extends RuntimeException {
        StaleState(final String message) {
            super(message);
        }
    }
}
