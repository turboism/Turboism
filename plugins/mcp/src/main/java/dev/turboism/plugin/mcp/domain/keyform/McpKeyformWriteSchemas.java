package dev.turboism.plugin.mcp.domain.keyform;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.domain.common.McpHead3dLibrary;
import dev.turboism.plugin.mcp.domain.common.McpKeyformWritePlan;
import dev.turboism.plugin.mcp.geometry.head3d.McpHead3dProjector;
import dev.turboism.plugin.mcp.geometry.pose.McpPreCommitGeometryGate;
import dev.turboism.plugin.mcp.geometry.quality.McpGeometryTransforms;
import java.util.*;

/** Closed ordinary-write union; never accepts arbitrary SDK method/property names. */
public final class McpKeyformWriteSchemas {
    /**
     * Handles definition.
     *
     * @param name name
     * @param query query
     * @return result of definition
     */
    public static Map<String, Object> definition(String name, boolean query) {
        return Map.of(
                "name",
                name,
                "title",
                query ? "Read retained keyform operation result" : "Write ordinary stored keyforms",
                "description",
                query
                        ? "Read a historical operation result in the current MCP session without touching the model. Missing result means unknown, not unchanged. Retention lasts until server stops, at most 256 admitted operations; no eviction/replay."
                        : "Edit independent non-default ordinary ArtMesh/Warp/Rotation forms using issued session snapshots. All targets are preflighted against complete stored state and parent identities before one SDK transaction. ArtMesh edits accept positions, integer drawOrder (0..1000), and/or absolute ordinary opacity (0..1, requires observed stored opacity and independent native admission); omitted fields retain expected snapshot values. Combined batches preserve omitted fields; opacity batches include all retained target vertices in the point budget. Max 8 objects/64 forms/16384 points/768KiB. Reuse the same operationId and exact request to retrieve an admitted result; conflicting reuse is rejected. Query keyforms.result after timeout; do not blindly retry. No default/shared/Morph/topology writes, parameter movement, file saving or UI selection. Reread snapshots after commit. This tool owns its transaction and cannot nest in transaction.execute.",
                "inputSchema",
                query ? object(Map.of("operationId", text(128))) : input(),
                "outputSchema",
                output(),
                "annotations",
                Map.of(
                        "readOnlyHint",
                        query,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }

    /**
     * Handles input.
     *
     * @return result of input
     */
    public static Map<String, Object> input() {
        var coordinates = nonEmptyBoundedArray(
                object(Map.of("parameterGuid", text(4096), "value", Map.of("type", "number"))), 64);
        var point = object(Map.of("x", Map.of("type", "number"), "y", Map.of("type", "number")));
        var pointOverride = object(Map.of(
                "index",
                Map.of("type", "integer", "minimum", 0, "maximum", McpKeyformWritePlan.MAX_POINTS - 1),
                "x",
                Map.of("type", "number"),
                "y",
                Map.of("type", "number")));
        var pointDelta = object(Map.of(
                "index",
                Map.of("type", "integer", "minimum", 0, "maximum", McpKeyformWritePlan.MAX_POINTS - 1),
                "dx",
                Map.of("type", "number"),
                "dy",
                Map.of("type", "number")));
        var overridesArray = nonEmptyBoundedArray(pointOverride, McpKeyformWritePlan.MAX_POINTS);
        var deltasArray = nonEmptyBoundedArray(pointDelta, McpKeyformWritePlan.MAX_POINTS);
        var rotationProps = new LinkedHashMap<String, Object>();
        rotationProps.put("angle", Map.of("type", "number"));
        rotationProps.put("angleDelta", Map.of("type", "number"));
        rotationProps.put("originX", Map.of("type", "number"));
        rotationProps.put("originDx", Map.of("type", "number"));
        rotationProps.put("originY", Map.of("type", "number"));
        rotationProps.put("originDy", Map.of("type", "number"));
        rotationProps.put("scale", Map.of("type", "number", "exclusiveMinimum", 0));
        rotationProps.put("scaleDelta", Map.of("type", "number"));
        rotationProps.put("reflectedX", Map.of("type", "boolean"));
        rotationProps.put("reflectedY", Map.of("type", "boolean"));
        var rotationObj = new LinkedHashMap<>(object(rotationProps));
        rotationObj.put("required", List.of());
        var rotation = Collections.unmodifiableMap(rotationObj);
        var colorUnitProps = new LinkedHashMap<String, Object>();
        colorUnitProps.put("r", Map.of("type", "number", "minimum", 0, "maximum", 1));
        colorUnitProps.put("g", Map.of("type", "number", "minimum", 0, "maximum", 1));
        colorUnitProps.put("b", Map.of("type", "number", "minimum", 0, "maximum", 1));
        colorUnitProps.put("a", Map.of("type", "number", "minimum", 0, "maximum", 1));
        var colorUnit = object(colorUnitProps);
        var targets = new ArrayList<Object>();
        for (String kind : List.of("art_mesh", "warp_deformer", "rotation_deformer", "glue", "part", "alias")) {
            Map<String, Object> edit;
            if (kind.equals("rotation_deformer")) {
                var editProps = new LinkedHashMap<String, Object>();
                editProps.put("formGuid", text(4096));
                editProps.put("coordinates", coordinates);
                editProps.put("form", rotation);
                editProps.put("opacity", Map.of("type", "number", "minimum", 0, "maximum", 1));
                editProps.put("multiplyColor", colorUnit);
                editProps.put("screenColor", colorUnit);
                var rotEdit = new LinkedHashMap<>(object(editProps));
                rotEdit.put("required", List.of("formGuid", "coordinates"));
                edit = Collections.unmodifiableMap(rotEdit);
            } else if (kind.equals("warp_deformer")) {
                var editProps = new LinkedHashMap<String, Object>();
                editProps.put("formGuid", text(4096));
                editProps.put("coordinates", coordinates);
                editProps.put("controlPoints", nonEmptyBoundedArray(point, McpKeyformWritePlan.MAX_POINTS));
                editProps.put("controlPointOverrides", overridesArray);
                editProps.put("controlPointDeltas", deltasArray);
                editProps.put("opacity", Map.of("type", "number", "minimum", 0, "maximum", 1));
                editProps.put("multiplyColor", colorUnit);
                editProps.put("screenColor", colorUnit);
                var warpEdit = new LinkedHashMap<>(object(editProps));
                warpEdit.put("required", List.of("formGuid", "coordinates"));
                edit = Collections.unmodifiableMap(warpEdit);
            } else if (kind.equals("glue")) {
                edit = object(Map.of(
                        "formGuid",
                        text(4096),
                        "coordinates",
                        coordinates,
                        "intensity",
                        Map.of("type", "number", "minimum", 0, "maximum", 1)));
            } else if (kind.equals("part") || kind.equals("alias")) {
                var editProps = new LinkedHashMap<String, Object>();
                editProps.put("formGuid", text(4096));
                editProps.put("coordinates", coordinates);
                editProps.put("opacity", Map.of("type", "number", "minimum", 0, "maximum", 1));
                editProps.put("drawOrder", Map.of("type", "integer", "minimum", 0, "maximum", 1000));
                editProps.put("multiplyColor", colorUnit);
                editProps.put("screenColor", colorUnit);
                var scalarEdit = new LinkedHashMap<>(object(editProps));
                scalarEdit.put("required", List.of("formGuid", "coordinates"));
                edit = Collections.unmodifiableMap(scalarEdit);
            } else {
                var editProps = new LinkedHashMap<String, Object>();
                editProps.put("formGuid", text(4096));
                editProps.put("coordinates", coordinates);
                editProps.put("positions", nonEmptyBoundedArray(point, McpKeyformWritePlan.MAX_POINTS));
                editProps.put("positionOverrides", overridesArray);
                editProps.put("positionDeltas", deltasArray);
                editProps.put("drawOrder", Map.of("type", "integer", "minimum", 0, "maximum", 1000));
                editProps.put("opacity", Map.of("type", "number", "minimum", 0, "maximum", 1));
                editProps.put("multiplyColor", colorUnit);
                editProps.put("screenColor", colorUnit);
                var meshEdit = new LinkedHashMap<>(object(editProps));
                meshEdit.put("required", List.of("formGuid", "coordinates"));
                edit = Collections.unmodifiableMap(meshEdit);
            }
            targets.add(object(Map.of(
                    "kind",
                    Map.of("const", kind),
                    "objectId",
                    text(4096),
                    "snapshotId",
                    text(128),
                    "edits",
                    nonEmptyBoundedArray(edit, McpKeyformWritePlan.MAX_EDITS))));
        }
        var rootProps = new LinkedHashMap<String, Object>();
        rootProps.put("documentId", text(4096));
        rootProps.put("modelId", text(4096));
        rootProps.put("operationId", text(128));
        rootProps.put("allowHistoryAdvance", Map.of("type", "boolean"));
        rootProps.put("geometrySafety", McpPreCommitGeometryGate.policyInputSchema());
        rootProps.put("targets", nonEmptyBoundedArray(Map.of("oneOf", targets), McpKeyformWriteDomain.MAX_TARGETS));
        var root = new LinkedHashMap<>(object(rootProps));
        root.put("required", List.of("documentId", "modelId", "operationId", "targets"));
        return Collections.unmodifiableMap(root);
    }

    /**
     * Handles manage definition.
     *
     * @return result of manage definition
     */
    public static Map<String, Object> manageDefinition() {
        var coordItem = new LinkedHashMap<String, Object>();
        coordItem.put("parameterGuid", text(4096));
        coordItem.put("parameterId", text(4096));
        coordItem.put("value", Map.of("type", "number"));
        var coordItemSchema = new LinkedHashMap<>(object(coordItem));
        coordItemSchema.put("required", List.of("value"));
        var coordList = nonEmptyBoundedArray(Collections.unmodifiableMap(coordItemSchema), 64);
        var coordMap = Map.of("type", "object", "additionalProperties", Map.of("type", "number"));
        var coordinates = Map.of("oneOf", List.of(coordList, coordMap));

        var point = object(Map.of("x", Map.of("type", "number"), "y", Map.of("type", "number")));
        var pointOverride = object(Map.of(
                "index",
                Map.of("type", "integer", "minimum", 0, "maximum", McpKeyformWritePlan.MAX_POINTS - 1),
                "x",
                Map.of("type", "number"),
                "y",
                Map.of("type", "number")));
        var pointDelta = object(Map.of(
                "index",
                Map.of("type", "integer", "minimum", 0, "maximum", McpKeyformWritePlan.MAX_POINTS - 1),
                "dx",
                Map.of("type", "number"),
                "dy",
                Map.of("type", "number")));
        var mirrorProps = new LinkedHashMap<String, Object>();
        mirrorProps.put("coordinates", coordinates);
        mirrorProps.put("axisX", Map.of("type", "number"));
        var mirrorSchema = new LinkedHashMap<>(object(mirrorProps));
        mirrorSchema.put("required", List.of("coordinates"));

        var volumeAxisProps = new LinkedHashMap<String, Object>();
        volumeAxisProps.put("parameterId", text(4096));
        volumeAxisProps.put("parameterGuid", text(4096));
        volumeAxisProps.put("component", Map.of("enum", List.of("YAW", "PITCH", "ROLL")));
        volumeAxisProps.put("degreesPerUnit", Map.of("type", "number"));
        var volumeAxisSchema = new LinkedHashMap<>(object(volumeAxisProps));
        volumeAxisSchema.put("required", List.of("component", "degreesPerUnit"));

        var profileProps = new LinkedHashMap<String, Object>();
        profileProps.put("centerX", Map.of("type", "number"));
        profileProps.put("centerY", Map.of("type", "number"));
        profileProps.put("radiusX", Map.of("type", "number", "exclusiveMinimum", 0));
        profileProps.put("radiusY", Map.of("type", "number", "exclusiveMinimum", 0));
        profileProps.put("depth", Map.of("type", "number", "minimum", 0));
        profileProps.put("cameraDistance", Map.of("type", "number", "exclusiveMinimum", 0));
        profileProps.put(
                "anchorBottom",
                Map.of(
                        "type",
                        "number",
                        "minimum",
                        0,
                        "maximum",
                        1,
                        "description",
                        "Bottom-edge anchoring factor in [0..1] (e.g. 0.7..0.9 keeps the lower head/neck junction steady while the face and cranium rotate in 3D)."));
        var profileSchema = new LinkedHashMap<>(object(profileProps));
        profileSchema.put("required", List.of());

        var colorProps = new LinkedHashMap<String, Object>();
        colorProps.put("r", Map.of("type", "number", "minimum", 0, "maximum", 1));
        colorProps.put("g", Map.of("type", "number", "minimum", 0, "maximum", 1));
        colorProps.put("b", Map.of("type", "number", "minimum", 0, "maximum", 1));
        colorProps.put("a", Map.of("type", "number", "minimum", 0, "maximum", 1));
        var artPathPointProps = new LinkedHashMap<String, Object>();
        artPathPointProps.put("pointId", text(4096));
        artPathPointProps.put("x", Map.of("type", "number"));
        artPathPointProps.put("y", Map.of("type", "number"));
        artPathPointProps.put("width", Map.of("type", "number", "minimum", 0));
        artPathPointProps.put("opacity", Map.of("type", "number", "minimum", 0, "maximum", 1));
        artPathPointProps.put("color", object(colorProps));
        artPathPointProps.put("corner", Map.of("type", "boolean"));
        var artPathPointObj = new LinkedHashMap<>(object(artPathPointProps));
        artPathPointObj.put("required", List.of("x", "y"));
        var controlPointItem = Collections.unmodifiableMap(artPathPointObj);

        var opProps = new LinkedHashMap<String, Object>();
        opProps.put(
                "action",
                Map.of(
                        "enum",
                        List.of(
                                "create_points",
                                "move_point",
                                "delete_points",
                                "adjust_warp",
                                "adjust_mesh",
                                "adjust_art_path",
                                "adjust_rotation",
                                "adjust_glue",
                                "adjust_part",
                                "adjust_alias",
                                "subdivide_warp",
                                "project_head_volume",
                                "project_head_3d")));
        opProps.put(
                "objectKind",
                Map.of(
                        "enum",
                        List.of(
                                "art_mesh",
                                "art_path",
                                "warp_deformer",
                                "rotation_deformer",
                                "part",
                                "alias",
                                "glue")));
        opProps.put("objectId", text(4096));
        opProps.put(
                "rows",
                Map.of(
                        "type",
                        "integer",
                        "minimum",
                        1,
                        "maximum",
                        64,
                        "description",
                        "Target conversion row divisions for subdivide_warp (recommended 16..24 for studio head/face/hair warps)."));
        opProps.put(
                "columns",
                Map.of(
                        "type",
                        "integer",
                        "minimum",
                        1,
                        "maximum",
                        64,
                        "description",
                        "Target conversion column divisions for subdivide_warp (recommended 16..24 for studio head/face/hair warps)."));
        opProps.put("quadTransform", Map.of("type", "boolean"));
        opProps.put("parameterId", text(4096));
        opProps.put("values", nonEmptyBoundedArray(Map.of("type", "number"), 65));
        opProps.put("pointId", text(4096));
        opProps.put("pointIds", nonEmptyBoundedArray(text(4096), 65));
        opProps.put("value", Map.of("type", "number"));
        opProps.put("unbind", Map.of("type", "boolean"));
        opProps.put("coordinates", coordinates);
        opProps.put(
                "fromDefault",
                Map.of(
                        "type",
                        "boolean",
                        "description",
                        "Default true: starts from the default keyform and replaces prior edits. Set false to stack transform or deltas onto the current keyform."));
        opProps.put("transform", McpGeometryTransforms.schema());
        opProps.put("mirrorXFrom", Collections.unmodifiableMap(mirrorSchema));
        opProps.put("axes", nonEmptyBoundedArray(Collections.unmodifiableMap(volumeAxisSchema), 3));
        opProps.put("profile", Collections.unmodifiableMap(profileSchema));
        opProps.put(
                "layer",
                Map.of(
                        "enum",
                        List.of(
                                McpHead3dProjector.LAYER_FACE,
                                McpHead3dProjector.LAYER_FEATURES,
                                McpHead3dProjector.LAYER_NOSE,
                                McpHead3dProjector.LAYER_EARS,
                                McpHead3dProjector.LAYER_HAIR_FRONT,
                                McpHead3dProjector.LAYER_HAIR_SIDE,
                                McpHead3dProjector.LAYER_HAIR_BACK,
                                McpHead3dProjector.LAYER_NECK,
                                McpHead3dProjector.LAYER_HEAD_MACRO,
                                McpHead3dProjector.LAYER_HEAD_ROTATION),
                        "description",
                        "Anatomical depth layer for project_head_3d (face, features, nose, ears, hair_front, hair_side, hair_back, neck, head_macro, head_rotation)."));
        opProps.put("headReference", McpHead3dLibrary.headReferenceSchema(false));
        opProps.put(
                "strength",
                Map.of(
                        "type",
                        "number",
                        "minimum",
                        0,
                        "maximum",
                        2,
                        "description",
                        "Projection strength multiplier for project_head_3d (default 1.0; set 0 to reset head-axis keyforms back to default and prevent parent double-transforms)."));
        opProps.put("controlPoints", nonEmptyBoundedArray(controlPointItem, McpKeyformWritePlan.MAX_POINTS));
        opProps.put("controlPointOverrides", nonEmptyBoundedArray(pointOverride, McpKeyformWritePlan.MAX_POINTS));
        opProps.put("controlPointDeltas", nonEmptyBoundedArray(pointDelta, McpKeyformWritePlan.MAX_POINTS));
        opProps.put("positions", nonEmptyBoundedArray(point, McpKeyformWritePlan.MAX_POINTS));
        opProps.put("positionOverrides", nonEmptyBoundedArray(pointOverride, McpKeyformWritePlan.MAX_POINTS));
        opProps.put("positionDeltas", nonEmptyBoundedArray(pointDelta, McpKeyformWritePlan.MAX_POINTS));
        opProps.put("drawOrder", Map.of("type", "integer", "minimum", 0, "maximum", 1000));
        opProps.put("opacity", Map.of("type", "number", "minimum", 0, "maximum", 1));
        opProps.put("intensity", Map.of("type", "number", "minimum", 0, "maximum", 1));
        opProps.put("multiplyColor", object(colorProps));
        opProps.put("screenColor", object(colorProps));
        var rotProps = new LinkedHashMap<String, Object>();
        rotProps.put("angle", Map.of("type", "number"));
        rotProps.put("angleDelta", Map.of("type", "number"));
        rotProps.put("originX", Map.of("type", "number"));
        rotProps.put("originDx", Map.of("type", "number"));
        rotProps.put("originY", Map.of("type", "number"));
        rotProps.put("originDy", Map.of("type", "number"));
        rotProps.put("scale", Map.of("type", "number", "exclusiveMinimum", 0));
        rotProps.put("scaleDelta", Map.of("type", "number"));
        rotProps.put("reflectedX", Map.of("type", "boolean"));
        rotProps.put("reflectedY", Map.of("type", "boolean"));
        var rotSchema = new LinkedHashMap<>(object(rotProps));
        rotSchema.put("required", List.of());
        opProps.put("form", Collections.unmodifiableMap(rotSchema));
        var opSchema = new LinkedHashMap<>(object(opProps));
        opSchema.put("required", List.of("action", "objectKind", "objectId"));
        var inputProps = new LinkedHashMap<String, Object>();
        inputProps.put(
                "operations",
                nonEmptyBoundedArray(
                        Collections.unmodifiableMap(opSchema), McpKeyformWriteDomain.MAX_MANAGE_OPERATIONS));
        inputProps.put("geometrySafety", McpPreCommitGeometryGate.policyInputSchema());
        var inputMap = new LinkedHashMap<>(object(inputProps));
        inputMap.put("required", List.of("operations"));
        var input = Collections.unmodifiableMap(inputMap);
        var okProps = new LinkedHashMap<String, Object>();
        okProps.put("ok", Map.of("const", true));
        okProps.put("appliedCount", Map.of("type", "integer", "minimum", 0));
        okProps.put("safetyReport", McpPreCommitGeometryGate.safetyReportSchema());
        var okOutputMap = new LinkedHashMap<>(object(okProps));
        okOutputMap.put("required", List.of("ok", "appliedCount"));
        var okOutput = Collections.unmodifiableMap(okOutputMap);
        var errProps = new LinkedHashMap<String, Object>();
        errProps.put("ok", Map.of("const", false));
        errProps.put("error", text(128));
        errProps.put("message", text(1024));
        errProps.put("safetyReport", McpPreCommitGeometryGate.safetyReportSchema());
        var errOutputMap = new LinkedHashMap<>(object(errProps));
        errOutputMap.put("required", List.of("ok", "error", "message"));
        var errOutput = Collections.unmodifiableMap(errOutputMap);
        return Map.of(
                "name",
                McpKeyformWriteDomain.MANAGE,
                "title",
                "Batch create, sculpt, transform, mirror, or project keyforms",
                "description",
                "High-velocity batch keyform authoring (up to 256 operations in one Undo transaction, auto-grouped per object). Supports create_points, move_point, delete_points, adjust_warp, adjust_mesh, adjust_art_path (Cubism 5.0+ ArtPaths with per-point width/opacity/color/corner, drawOrder, opacity, multiplyColor, and screenColor), adjust_rotation, adjust_glue (per-keyform Glue intensity in [0..1]), adjust_part (Cubism 5.3+ Part non-default ordinary keyform opacity, drawOrder, multiplyColor, and screenColor), adjust_alias (Cubism 5.3+ Model Alias non-default ordinary keyform opacity, drawOrder, multiplyColor, and screenColor), subdivide_warp, project_head_volume, and project_head_3d. Non-default ordinary keyforms on adjust_mesh/adjust_art_path/adjust_warp/adjust_rotation/adjust_part/adjust_alias also support multiplyColor and screenColor ({r,g,b,a} in [0..1]). Use subdivide_warp (rows/columns 12..24, quadTransform: true) to losslessly upsample coarse 3x3/4x4 WarpDeformers (preserving all stored keyforms and BlendShape morphs) before high-precision 3D curves. PREFERRED for 9-axis head rigging: project_head_3d aligns a 3D anime head-and-neck reference mesh ('anime_standard', 'anime_chibi', 'anime_sharp', or custom referenceId from head3d.load) onto canvas landmarks ({centerX, faceHalfWidth, eyeY, chinY, neckBaseY?}) and computes occluding-silhouette + depth-layered 9-axis keyforms per anatomical layer (face, features, nose, ears, hair_front, hair_side, hair_back, neck, head_rotation) in exact canvas coordinates—compensating active ancestor WarpDeformers automatically and auto-mapping ParamAngleX/Y/Z when axes is omitted. Use strength=0 on any unused parent Head_Warp. Coordinates accept {paramId: value} maps or [{parameterId|parameterGuid, value}] lists. adjust_warp/adjust_mesh/adjust_art_path accept transform (units: 'local'|'relative', perspective:{x,y}, sculpt:[{u,v,radius,dx,dy}], wave:{axis,anchor,stage,amplitude,flare?}, taper:{top,bottom,left,right} as 1.0-centered multipliers, translate, scale, rotateDeg, shear, bend), mirrorXFrom, or explicit points/deltas/overrides.",
                "inputSchema",
                input,
                "outputSchema",
                Map.of("oneOf", List.of(okOutput, errOutput)),
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        false,
                        "openWorldHint",
                        false));
    }

    private static Map<String, Object> output() {
        var history = object(Map.of(
                "availability",
                Map.of("type", "string"),
                "generation",
                Map.of("type", "integer"),
                "revision",
                Map.of("type", "integer"),
                "position",
                Map.of("type", "integer"),
                "documentBindingId",
                Map.of("type", "string"),
                "managerBindingId",
                Map.of("type", "string")));
        var receipt = object(Map.of(
                "transactionId",
                Map.of("type", "string"),
                "label",
                Map.of("type", "string"),
                "historyEntryId",
                nullableString(),
                "historyBefore",
                history,
                "historyAfter",
                history));
        var target = object(Map.of(
                "kind",
                Map.of("enum", List.of("art_mesh", "warp_deformer", "rotation_deformer", "glue", "part", "alias")),
                "objectId",
                Map.of("type", "string"),
                "sourceGuid",
                Map.of("type", "string"),
                "beforeHash",
                Map.of("type", "string"),
                "expectedAfterHash",
                Map.of("type", "string"),
                "readbackVerified",
                Map.of("type", "boolean")));
        var fields = new LinkedHashMap<String, Object>();
        fields.put("ok", Map.of("type", "boolean"));
        fields.put("operationId", Map.of("type", "string"));
        fields.put(
                "outcome",
                Map.of(
                        "enum",
                        List.of(
                                "APPLIED",
                                "NO_CHANGE",
                                "APPLIED_WITH_READBACK_WARNING",
                                "ROLLED_BACK",
                                "NOT_APPLIED",
                                "OUTCOME_UNKNOWN",
                                "RUNNING")));
        fields.put("code", Map.of("type", "string"));
        fields.put("message", Map.of("type", "string"));
        fields.put("transactionOutcome", nullableString());
        fields.put("diagnosticId", nullableString());
        fields.put("receipt", Map.of("oneOf", List.of(receipt, Map.of("type", "null"))));
        fields.put("targets", Map.of("type", "array", "maxItems", McpKeyformWriteDomain.MAX_TARGETS, "items", target));
        fields.put("safetyReport", McpPreCommitGeometryGate.safetyReportSchema());
        var outMap = new LinkedHashMap<>(object(fields));
        outMap.put(
                "required",
                List.of(
                        "ok",
                        "operationId",
                        "outcome",
                        "code",
                        "message",
                        "transactionOutcome",
                        "diagnosticId",
                        "receipt",
                        "targets"));
        return Collections.unmodifiableMap(outMap);
    }
}
