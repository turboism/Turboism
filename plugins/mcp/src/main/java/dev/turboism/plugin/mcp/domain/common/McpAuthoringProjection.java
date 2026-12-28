package dev.turboism.plugin.mcp.domain.common;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.sdk.cubism.model.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Explicit projections of stored authoring data. No reflection, evaluation or selected-form reads. */
public final class McpAuthoringProjection {
    /** Constant or field for max rows. */
    public static final int MAX_ROWS = 100_000;

    private McpAuthoringProjection() {}

    /**
     * Handles mesh.
     *
     * @param snapshot snapshot
     * @return result of mesh
     */
    public static List<Map<String, Object>> mesh(ArtMeshAuthoringSnapshot snapshot) {
        var rows = new Rows();
        McpKeyformWritePlan.eligibility(snapshot).forEach(rows::add);
        points(rows, "source_position", "", snapshot.sourceGeometry().positions());
        points(rows, "source_uv", "", snapshot.sourceGeometry().uvs());
        var indices = snapshot.sourceGeometry().triangleIndices();
        for (int index = 0; index < indices.size(); index += 3)
            rows.add(Map.of(
                    "kind",
                    "source_triangle",
                    "index",
                    index / 3,
                    "a",
                    indices.get(index),
                    "b",
                    indices.get(index + 1),
                    "c",
                    indices.get(index + 2)));
        for (var axis : snapshot.axes())
            rows.add(axis(
                    axis.parameterGuid(),
                    axis.parameterId().value(),
                    axis.minimum(),
                    axis.defaultValue(),
                    axis.maximum(),
                    axis.keys()));
        for (var cell : snapshot.cells())
            rows.add(cell(
                    cell.formGuid(),
                    cell.coordinates().stream()
                            .map(c -> coordinate(c.parameterGuid(), c.value()))
                            .toList()));
        for (var form : snapshot.forms()) {
            var row = new LinkedHashMap<String, Object>();
            row.put("kind", "mesh_form");
            row.put("formGuid", form.formGuid());
            row.put("drawOrder", form.drawOrder());
            row.put("pointCount", form.positions().size());
            row.put("opacity", form.opacity().orElse(null));
            row.put("multiplyColor", colorMap(form.multiplyColor()));
            row.put("screenColor", colorMap(form.screenColor()));
            rows.add(java.util.Collections.unmodifiableMap(row));
            points(rows, "form_point", form.formGuid(), form.positions());
        }
        for (var morph : snapshot.morphKeys()) {
            var row = new LinkedHashMap<String, Object>();
            row.put("kind", "morph_key");
            row.put("parameterGuid", morph.parameterGuid());
            row.put("formGuid", morph.formGuid());
            row.put("keyValue", morph.keyValue().orElse(null));
            rows.add(java.util.Collections.unmodifiableMap(row));
        }
        return rows.finish();
    }

    /**
     * Handles art path.
     *
     * @param snapshot snapshot
     * @return result of art path
     */
    public static List<Map<String, Object>> artPath(ArtPathAuthoringSnapshot snapshot) {
        var rows = new Rows();
        McpKeyformWritePlan.eligibility(snapshot).forEach(rows::add);
        var sourceRow = new LinkedHashMap<String, Object>();
        sourceRow.put("kind", "art_path_source");
        sourceRow.put("closed", snapshot.closed());
        sourceRow.put("brushGuid", snapshot.brushGuid().orElse(null));
        sourceRow.put("curveType", snapshot.curveType().orElse(null));
        rows.add(java.util.Collections.unmodifiableMap(sourceRow));
        for (var axis : snapshot.axes())
            rows.add(axis(
                    axis.parameterGuid(),
                    axis.parameterId().value(),
                    axis.minimum(),
                    axis.defaultValue(),
                    axis.maximum(),
                    axis.keys()));
        for (var cell : snapshot.cells())
            rows.add(cell(
                    cell.formGuid(),
                    cell.coordinates().stream()
                            .map(c -> coordinate(c.parameterGuid(), c.value()))
                            .toList()));
        for (var form : snapshot.forms()) {
            var row = new LinkedHashMap<String, Object>();
            row.put("kind", "art_path_form");
            row.put("formGuid", form.formGuid());
            row.put("drawOrder", form.drawOrder());
            row.put("pointCount", form.controlPoints().size());
            row.put("opacity", form.opacity().orElse(null));
            row.put("multiplyColor", colorMap(form.multiplyColor()));
            row.put("screenColor", colorMap(form.screenColor()));
            rows.add(java.util.Collections.unmodifiableMap(row));
            artPathPoints(rows, form.formGuid(), form.controlPoints());
        }
        for (var morph : snapshot.morphKeys()) {
            var row = new LinkedHashMap<String, Object>();
            row.put("kind", "morph_key");
            row.put("parameterGuid", morph.parameterGuid());
            row.put("formGuid", morph.formGuid());
            row.put("keyValue", morph.keyValue().orElse(null));
            rows.add(java.util.Collections.unmodifiableMap(row));
        }
        return rows.finish();
    }

    /**
     * Handles warp.
     *
     * @param snapshot snapshot
     * @return result of warp
     */
    public static List<Map<String, Object>> warp(WarpAuthoringSnapshot snapshot) {
        var rows = new Rows();
        McpKeyformWritePlan.eligibility(snapshot).forEach(rows::add);
        rows.add(Map.of(
                "kind",
                "warp_grid",
                "rows",
                snapshot.rows(),
                "columns",
                snapshot.columns(),
                "quadTransform",
                snapshot.quadTransform()));
        for (var axis : snapshot.axes())
            rows.add(axis(
                    axis.parameterGuid(),
                    axis.parameterId().value(),
                    axis.minimum(),
                    axis.defaultValue(),
                    axis.maximum(),
                    axis.keys()));
        for (var cell : snapshot.cells())
            rows.add(cell(
                    cell.formGuid(),
                    cell.coordinates().stream()
                            .map(c -> coordinate(c.parameterGuid(), c.value()))
                            .toList()));
        for (var form : snapshot.forms()) {
            var row = new LinkedHashMap<String, Object>();
            row.put("kind", "warp_form");
            row.put("formGuid", form.formGuid());
            row.put("pointCount", form.controlPoints().size());
            row.put("opacity", form.opacity().orElse(null));
            row.put("multiplyColor", colorMap(form.multiplyColor()));
            row.put("screenColor", colorMap(form.screenColor()));
            rows.add(java.util.Collections.unmodifiableMap(row));
            points(rows, "form_point", form.formGuid(), form.controlPoints());
        }
        return rows.finish();
    }

    /**
     * Handles rotation.
     *
     * @param snapshot snapshot
     * @return result of rotation
     */
    public static List<Map<String, Object>> rotation(RotationAuthoringSnapshot snapshot) {
        var rows = new Rows();
        McpKeyformWritePlan.eligibility(snapshot).forEach(rows::add);
        rows.add(Map.of("kind", "rotation_source", "baseAngle", snapshot.baseAngle()));
        for (var axis : snapshot.axes())
            rows.add(axis(
                    axis.parameterGuid(),
                    axis.parameterId().value(),
                    axis.minimum(),
                    axis.defaultValue(),
                    axis.maximum(),
                    axis.keys()));
        for (var cell : snapshot.cells())
            rows.add(cell(
                    cell.formGuid(),
                    cell.coordinates().stream()
                            .map(c -> coordinate(c.parameterGuid(), c.value()))
                            .toList()));
        for (var form : snapshot.forms()) {
            var value = form.value();
            var row = new LinkedHashMap<String, Object>();
            row.put("kind", "rotation_form");
            row.put("formGuid", form.formGuid());
            row.put("angle", value.angle());
            row.put("originX", value.originX());
            row.put("originY", value.originY());
            row.put("scale", value.scale());
            row.put("reflectedX", value.reflectedX());
            row.put("reflectedY", value.reflectedY());
            row.put("opacity", form.opacity().orElse(null));
            row.put("multiplyColor", colorMap(form.multiplyColor()));
            row.put("screenColor", colorMap(form.screenColor()));
            rows.add(java.util.Collections.unmodifiableMap(row));
        }
        return rows.finish();
    }

    /**
     * Handles glue.
     *
     * @param snapshot snapshot
     * @return result of glue
     */
    public static List<Map<String, Object>> glue(GlueAuthoringSnapshot snapshot) {
        var rows = new Rows();
        McpKeyformWritePlan.eligibility(snapshot).forEach(rows::add);
        rows.add(Map.of(
                "kind",
                "glue_source",
                "drawableAGuid",
                snapshot.drawableAGuid(),
                "drawableBGuid",
                snapshot.drawableBGuid()));
        for (var axis : snapshot.axes())
            rows.add(axis(
                    axis.parameterGuid(),
                    axis.parameterId().value(),
                    axis.minimum(),
                    axis.defaultValue(),
                    axis.maximum(),
                    axis.keys()));
        for (var cell : snapshot.cells())
            rows.add(cell(
                    cell.formGuid(),
                    cell.coordinates().stream()
                            .map(c -> coordinate(c.parameterGuid(), c.value()))
                            .toList()));
        for (var form : snapshot.forms()) {
            rows.add(Map.of("kind", "glue_form", "formGuid", form.formGuid(), "intensity", form.intensity()));
        }
        return rows.finish();
    }

    /**
     * Handles part.
     *
     * @param snapshot snapshot
     * @return result of part
     */
    public static List<Map<String, Object>> part(PartAuthoringSnapshot snapshot) {
        var rows = new Rows();
        McpKeyformWritePlan.eligibility(snapshot).forEach(rows::add);
        rows.add(Map.of("kind", "part_source", "useOffscreen", snapshot.useOffscreen()));
        for (var axis : snapshot.axes())
            rows.add(axis(
                    axis.parameterGuid(),
                    axis.parameterId().value(),
                    axis.minimum(),
                    axis.defaultValue(),
                    axis.maximum(),
                    axis.keys()));
        for (var cell : snapshot.cells())
            rows.add(cell(
                    cell.formGuid(),
                    cell.coordinates().stream()
                            .map(c -> coordinate(c.parameterGuid(), c.value()))
                            .toList()));
        for (var form : snapshot.forms()) {
            var row = new LinkedHashMap<String, Object>();
            row.put("kind", "part_form");
            row.put("formGuid", form.formGuid());
            row.put("opacity", form.opacity());
            row.put("drawOrder", form.drawOrder().orElse(null));
            row.put("multiplyColor", colorMap(form.multiplyColor()));
            row.put("screenColor", colorMap(form.screenColor()));
            rows.add(java.util.Collections.unmodifiableMap(row));
        }
        for (var morph : snapshot.morphKeys()) {
            var row = new LinkedHashMap<String, Object>();
            row.put("kind", "morph_key");
            row.put("parameterGuid", morph.parameterGuid());
            row.put("formGuid", morph.formGuid());
            row.put("keyValue", morph.keyValue().orElse(null));
            rows.add(java.util.Collections.unmodifiableMap(row));
        }
        return rows.finish();
    }

    /**
     * Handles alias.
     *
     * @param snapshot snapshot
     * @return result of alias
     */
    public static List<Map<String, Object>> alias(AliasAuthoringSnapshot snapshot) {
        var rows = new Rows();
        McpKeyformWritePlan.eligibility(snapshot).forEach(rows::add);
        var sourceRow = new LinkedHashMap<String, Object>();
        sourceRow.put("kind", "alias_source");
        sourceRow.put("referenceObjectGuid", snapshot.referenceObjectGuid().orElse(null));
        sourceRow.put("useOffscreen", snapshot.useOffscreen());
        rows.add(java.util.Collections.unmodifiableMap(sourceRow));
        for (var axis : snapshot.axes())
            rows.add(axis(
                    axis.parameterGuid(),
                    axis.parameterId().value(),
                    axis.minimum(),
                    axis.defaultValue(),
                    axis.maximum(),
                    axis.keys()));
        for (var cell : snapshot.cells())
            rows.add(cell(
                    cell.formGuid(),
                    cell.coordinates().stream()
                            .map(c -> coordinate(c.parameterGuid(), c.value()))
                            .toList()));
        for (var form : snapshot.forms()) {
            var row = new LinkedHashMap<String, Object>();
            row.put("kind", "alias_form");
            row.put("formGuid", form.formGuid());
            row.put("opacity", form.opacity());
            row.put("drawOrder", form.drawOrder().orElse(null));
            row.put("multiplyColor", colorMap(form.multiplyColor()));
            row.put("screenColor", colorMap(form.screenColor()));
            rows.add(java.util.Collections.unmodifiableMap(row));
        }
        for (var morph : snapshot.morphKeys()) {
            var row = new LinkedHashMap<String, Object>();
            row.put("kind", "morph_key");
            row.put("parameterGuid", morph.parameterGuid());
            row.put("formGuid", morph.formGuid());
            row.put("keyValue", morph.keyValue().orElse(null));
            rows.add(java.util.Collections.unmodifiableMap(row));
        }
        return rows.finish();
    }

    private static Map<String, Object> colorMap(java.util.Optional<Color> color) {
        return color.map(c -> Map.<String, Object>of("r", c.red(), "g", c.green(), "b", c.blue(), "a", c.alpha()))
                .orElse(null);
    }

    private static Map<String, Object> axis(
            String guid, String id, float minimum, float defaultValue, float maximum, List<Float> keys) {
        if (keys.size() > 4096) throw new BudgetExceeded("Axis key budget exceeded");
        return Map.of(
                "kind",
                "axis",
                "parameterGuid",
                guid,
                "parameterId",
                id,
                "minimum",
                minimum,
                "defaultValue",
                defaultValue,
                "maximum",
                maximum,
                "keys",
                keys);
    }

    private static Map<String, Object> coordinate(String guid, float value) {
        return Map.of("parameterGuid", guid, "value", value);
    }

    private static Map<String, Object> cell(String guid, List<Map<String, Object>> coordinates) {
        if (coordinates.size() > 64) throw new BudgetExceeded("Cell axis budget exceeded");
        return Map.of("kind", "cell", "formGuid", guid, "coordinates", coordinates);
    }

    private static void artPathPoints(Rows rows, String guid, List<ArtPathPoint> points) {
        if ((long) rows.values.size() + points.size() > MAX_ROWS)
            throw new BudgetExceeded("Snapshot row budget exceeded");
        for (int index = 0; index < points.size(); index++) {
            var point = points.get(index);
            var row = new LinkedHashMap<String, Object>();
            row.put("kind", "art_path_form_point");
            row.put("formGuid", guid);
            row.put("index", index);
            row.put("pointId", point.pointId().orElse(null));
            row.put("x", point.position().x());
            row.put("y", point.position().y());
            row.put("width", point.width());
            row.put("opacity", point.opacity());
            row.put(
                    "color",
                    Map.of(
                            "r",
                            point.color().red(),
                            "g",
                            point.color().green(),
                            "b",
                            point.color().blue(),
                            "a",
                            point.color().alpha()));
            row.put("corner", point.corner());
            rows.add(java.util.Collections.unmodifiableMap(row));
        }
    }

    private static void points(Rows rows, String kind, String guid, List<Point2> points) {
        if ((long) rows.values.size() + points.size() > MAX_ROWS)
            throw new BudgetExceeded("Snapshot row budget exceeded");
        for (int index = 0; index < points.size(); index++) {
            var point = points.get(index);
            if (guid.isEmpty()) rows.add(Map.of("kind", kind, "index", index, "x", point.x(), "y", point.y()));
            else rows.add(Map.of("kind", kind, "formGuid", guid, "index", index, "x", point.x(), "y", point.y()));
        }
    }

    private static final class Rows {
        final ArrayList<Map<String, Object>> values = new ArrayList<>();

        void add(Map<String, Object> value) {
            if (values.size() >= MAX_ROWS) throw new BudgetExceeded("Snapshot row budget exceeded");
            values.add(value);
        }

        List<Map<String, Object>> finish() {
            return List.copyOf(values);
        }
    }

    /** BudgetExceeded definition for budget exceeded. */
    public static final class BudgetExceeded extends IllegalArgumentException {
        BudgetExceeded(String message) {
            super(message);
        }
    }

    /**
     * Handles row schema.
     *
     * @return result of row schema
     */
    public static Map<String, Object> rowSchema() {
        var alternatives = new ArrayList<Map<String, Object>>();
        for (String kind : List.of("source_position", "source_uv"))
            alternatives.add(
                    row(kind, Map.of("index", nonNegativeInteger(), "x", numberSchema(), "y", numberSchema())));
        alternatives.add(row(
                "source_triangle",
                Map.of(
                        "index",
                        nonNegativeInteger(),
                        "a",
                        nonNegativeInteger(),
                        "b",
                        nonNegativeInteger(),
                        "c",
                        nonNegativeInteger())));
        alternatives.add(row(
                "form_point",
                Map.of("formGuid", id(), "index", nonNegativeInteger(), "x", numberSchema(), "y", numberSchema())));
        alternatives.add(row(
                "axis",
                Map.of(
                        "parameterGuid",
                        id(),
                        "parameterId",
                        id(),
                        "minimum",
                        numberSchema(),
                        "defaultValue",
                        numberSchema(),
                        "maximum",
                        numberSchema(),
                        "keys",
                        Map.of("type", "array", "maxItems", 4096, "items", numberSchema()))));
        alternatives.add(row(
                "cell",
                Map.of(
                        "formGuid",
                        id(),
                        "coordinates",
                        Map.of(
                                "type",
                                "array",
                                "maxItems",
                                64,
                                "items",
                                object(Map.of("parameterGuid", id(), "value", numberSchema()))))));
        var supportFields = new LinkedHashMap<String, Object>();
        supportFields.put("hostVersion", Map.of("type", "string"));
        for (String field : List.of(
                "reviewedHost", "writerSelectors", "historySelectors", "transactionCoordinator", "writePermission"))
            supportFields.put(field, Map.of("enum", List.of("UNKNOWN", "PRESENT", "ABSENT")));
        var operations = new LinkedHashMap<String, Object>();
        for (var operation : OrdinaryKeyformWriteSupport.Operation.values())
            operations.put(operation.name(), Map.of("enum", List.of("UNKNOWN", "PRESENT", "ABSENT")));
        supportFields.put(
                "operationSelectors",
                Map.of("type", "object", "properties", operations, "additionalProperties", false));
        alternatives.add(row("ordinary_write_support", supportFields));
        alternatives.add(row(
                "ordinary_write_eligibility",
                Map.of(
                        "formGuid",
                        id(),
                        "snapshotEligible",
                        Map.of("type", "boolean"),
                        "reason",
                        Map.of(
                                "enum",
                                List.of(
                                        "INDEPENDENT_NON_DEFAULT_ORDINARY",
                                        "DEFAULT_FORM",
                                        "MORPH_REFERENCED_FORM",
                                        "NO_ORDINARY_CELL",
                                        "SHARED_FORM",
                                        "MISSING_DEFAULT_KEY_OR_AMBIGUOUS_AXIS",
                                        "DUPLICATE_CELL_TUPLE",
                                        "MISSING_EXACT_DEFAULT_CELL",
                                        "SHARED_OR_MORPH_DEFAULT_FORM")),
                        "hostWriteAdmission",
                        Map.of("const", "UNPROVEN"))));
        var nullableColor = Map.<String, Object>of(
                "oneOf",
                List.of(
                        object(Map.of(
                                "r", numberSchema(), "g", numberSchema(), "b", numberSchema(), "a", numberSchema())),
                        Map.of("type", "null")));
        var meshFormFields = new LinkedHashMap<String, Object>();
        meshFormFields.put("formGuid", id());
        meshFormFields.put("drawOrder", Map.of("type", "integer"));
        meshFormFields.put("pointCount", nonNegativeInteger());
        meshFormFields.put("opacity", Map.of("type", List.of("number", "null")));
        meshFormFields.put("multiplyColor", nullableColor);
        meshFormFields.put("screenColor", nullableColor);
        alternatives.add(row("mesh_form", meshFormFields));
        alternatives.add(row(
                "art_path_source",
                Map.of(
                        "closed",
                        Map.of("type", "boolean"),
                        "brushGuid",
                        Map.of("type", List.of("string", "null")),
                        "curveType",
                        Map.of("type", List.of("string", "null")))));
        var artPathFormFields = new LinkedHashMap<String, Object>();
        artPathFormFields.put("formGuid", id());
        artPathFormFields.put("drawOrder", Map.of("type", "integer"));
        artPathFormFields.put("pointCount", nonNegativeInteger());
        artPathFormFields.put("opacity", Map.of("type", List.of("number", "null")));
        artPathFormFields.put("multiplyColor", nullableColor);
        artPathFormFields.put("screenColor", nullableColor);
        alternatives.add(row("art_path_form", artPathFormFields));
        var artPathPointFields = new LinkedHashMap<String, Object>();
        artPathPointFields.put("formGuid", id());
        artPathPointFields.put("index", nonNegativeInteger());
        artPathPointFields.put("pointId", Map.of("type", List.of("string", "null")));
        artPathPointFields.put("x", numberSchema());
        artPathPointFields.put("y", numberSchema());
        artPathPointFields.put("width", numberSchema());
        artPathPointFields.put("opacity", numberSchema());
        artPathPointFields.put(
                "color",
                object(Map.of("r", numberSchema(), "g", numberSchema(), "b", numberSchema(), "a", numberSchema())));
        artPathPointFields.put("corner", Map.of("type", "boolean"));
        alternatives.add(row("art_path_form_point", artPathPointFields));
        var warpFormFields = new LinkedHashMap<String, Object>();
        warpFormFields.put("formGuid", id());
        warpFormFields.put("pointCount", nonNegativeInteger());
        warpFormFields.put("opacity", Map.of("type", List.of("number", "null")));
        warpFormFields.put("multiplyColor", nullableColor);
        warpFormFields.put("screenColor", nullableColor);
        alternatives.add(row("warp_form", warpFormFields));
        alternatives.add(row(
                "warp_grid",
                Map.of(
                        "rows",
                        nonNegativeInteger(),
                        "columns",
                        nonNegativeInteger(),
                        "quadTransform",
                        Map.of("type", "boolean"))));
        alternatives.add(row("rotation_source", Map.of("baseAngle", numberSchema())));
        var rotationFormFields = new LinkedHashMap<String, Object>();
        rotationFormFields.put("formGuid", id());
        rotationFormFields.put("angle", numberSchema());
        rotationFormFields.put("originX", numberSchema());
        rotationFormFields.put("originY", numberSchema());
        rotationFormFields.put("scale", numberSchema());
        rotationFormFields.put("reflectedX", Map.of("type", "boolean"));
        rotationFormFields.put("reflectedY", Map.of("type", "boolean"));
        rotationFormFields.put("opacity", Map.of("type", List.of("number", "null")));
        rotationFormFields.put("multiplyColor", nullableColor);
        rotationFormFields.put("screenColor", nullableColor);
        alternatives.add(row("rotation_form", rotationFormFields));
        alternatives.add(row("glue_source", Map.of("drawableAGuid", id(), "drawableBGuid", id())));
        alternatives.add(row("glue_form", Map.of("formGuid", id(), "intensity", numberSchema())));
        alternatives.add(row("part_source", Map.of("useOffscreen", Map.of("type", "boolean"))));
        var partFormFields = new LinkedHashMap<String, Object>();
        partFormFields.put("formGuid", id());
        partFormFields.put("opacity", numberSchema());
        partFormFields.put("drawOrder", Map.of("type", List.of("integer", "null")));
        partFormFields.put("multiplyColor", nullableColor);
        partFormFields.put("screenColor", nullableColor);
        alternatives.add(row("part_form", partFormFields));
        alternatives.add(row(
                "alias_source",
                Map.of(
                        "referenceObjectGuid",
                        Map.of("type", List.of("string", "null")),
                        "useOffscreen",
                        Map.of("type", "boolean"))));
        var aliasFormFields = new LinkedHashMap<String, Object>();
        aliasFormFields.put("formGuid", id());
        aliasFormFields.put("opacity", numberSchema());
        aliasFormFields.put("drawOrder", Map.of("type", List.of("integer", "null")));
        aliasFormFields.put("multiplyColor", nullableColor);
        aliasFormFields.put("screenColor", nullableColor);
        alternatives.add(row("alias_form", aliasFormFields));
        alternatives.add(row(
                "morph_key",
                Map.of(
                        "parameterGuid",
                        id(),
                        "formGuid",
                        id(),
                        "keyValue",
                        Map.of("type", List.of("number", "null")))));
        return Map.of("oneOf", alternatives);
    }

    private static Map<String, Object> row(String kind, Map<String, Object> fields) {
        var result = new LinkedHashMap<>(fields);
        result.put("kind", Map.of("const", kind));
        return object(result);
    }
}
