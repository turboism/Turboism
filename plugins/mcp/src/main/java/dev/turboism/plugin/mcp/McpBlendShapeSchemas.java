package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;

import java.util.*;

/** Explicit schemas keep morph authoring separate from ordinary keyform tools. */
final class McpBlendShapeSchemas {
    private static final int HASH_LENGTH = 64;
    private static final int POINT_COMPONENTS = 2;
    private static final int MINIMUM_ITEMS = 1;
    private static final int MINIMUM_WEIGHT = 0;

    private static final String DOCUMENT_ID = "documentId";
    private static final String MODEL_ID = "modelId";
    private static final String KIND = "kind";
    private static final String ART_MESH = "art_mesh";
    private static final String WARP_DEFORMER = "warp_deformer";
    private static final String ROTATION_DEFORMER = "rotation_deformer";
    private static final String OBJECT_ID = "objectId";
    private static final String PARAMETER_ID = "parameterId";
    private static final String EXPECTED_HASH = "expectedHash";
    private static final String OPERATION_ID = "operationId";
    private static final String KEYS = "keys";
    private static final String KEY = "key";
    private static final String VALUE_MODE = "valueMode";
    private static final String TARGET = "TARGET";
    private static final String DELTA = "DELTA";
    private static final String GEOMETRY = "geometry";
    private static final String WEIGHT_LIMITS = "weightLimits";
    private static final String WEIGHT = "weight";
    private static final String TYPE = "type";
    private static final String NUMBER = "number";
    private static final String MINIMUM = "minimum";
    private static final String MAXIMUM = "maximum";
    private static final String OK = "ok";
    private static final String ERROR = "error";
    private static final String STATE_HASH = "stateHash";
    private static final String STATE = "state";
    private static final String OBJECT = "object";
    private static final String ADDITIONAL_PROPERTIES = "additionalProperties";
    private static final String PARAMETERS = "parameters";
    private static final String OUTCOME = "outcome";
    private static final String TRANSACTION_OUTCOME = "transactionOutcome";
    private static final String RECEIPT = "receipt";
    private static final String NULL = "null";
    private static final String DIAGNOSTIC_ID = "diagnosticId";
    private static final String NAME = "name";
    private static final String TITLE = "title";
    private static final String READ_BLEND_SHAPES = "Read blend shapes";
    private static final String BIND_BLEND_SHAPES = "Bind blend shapes";
    private static final String WRITE_BLEND_SHAPES = "Write blend shapes";
    private static final String DESCRIPTION = "description";
    private static final String READ_DESCRIPTION =
            "Read all blend parameters, stored targets, implicit base geometry and weight limits on one object.";
    private static final String WRITE_DESCRIPTION =
            "Author native blend targets in one owned Undo transaction. Requires the latest read stateHash. Zero is an implicit immutable base. DELTA adds to base geometry, including rotation scale. Neutral ordinary grids only; native exact-host admission remains authoritative.";
    private static final String INPUT_SCHEMA = "inputSchema";
    private static final String OUTPUT_SCHEMA = "outputSchema";
    private static final String POSITIONS = "positions";
    private static final String ROTATION = "rotation";
    private static final String ANGLE = "angle";
    private static final String ORIGIN_X = "originX";
    private static final String ORIGIN_Y = "originY";
    private static final String SCALE = "scale";

    private McpBlendShapeSchemas() {}

    static Map<String, Object> definition(String name) {
        var fields = new LinkedHashMap<String, Object>(Map.of(
                DOCUMENT_ID,
                id(),
                MODEL_ID,
                id(),
                KIND,
                enumSchema(List.of(ART_MESH, WARP_DEFORMER, ROTATION_DEFORMER)),
                OBJECT_ID,
                id()));
        boolean read = name.equals(McpBlendShapeDomain.READ), bind = name.equals(McpBlendShapeDomain.BIND);
        if (!read) {
            fields.put(PARAMETER_ID, id());
            fields.put(EXPECTED_HASH, text(HASH_LENGTH, HASH_LENGTH));
            fields.put(OPERATION_ID, shortId());
            if (bind) fields.put(KEYS, array(numberSchema(), POINT_COMPONENTS, McpBlendShapeValues.MAX_KEYS));
            else {
                fields.put(KEY, numberSchema());
                fields.put(VALUE_MODE, enumSchema(List.of(TARGET, DELTA)));
                fields.put(GEOMETRY, geometry());
            }
        }
        var required = List.copyOf(fields.keySet());
        if (!read)
            fields.put(
                    WEIGHT_LIMITS,
                    boundedArray(
                            object(Map.of(
                                    PARAMETER_ID,
                                    id(),
                                    KEY,
                                    numberSchema(),
                                    WEIGHT,
                                    Map.of(TYPE, NUMBER, MINIMUM, MINIMUM_WEIGHT, MAXIMUM, MINIMUM_ITEMS))),
                            McpBlendShapeValues.MAX_KEYS));
        var resultFields = new LinkedHashMap<String, Object>();
        resultFields.put(OK, booleanSchema());
        resultFields.put(ERROR, stringSchema());
        resultFields.put(STATE_HASH, text(HASH_LENGTH, HASH_LENGTH));
        resultFields.put(STATE, Map.of(TYPE, OBJECT, ADDITIONAL_PROPERTIES, true));
        resultFields.put(
                PARAMETERS,
                boundedArray(Map.of(TYPE, OBJECT, ADDITIONAL_PROPERTIES, true), McpBlendShapeDomain.MAX_PARAMETERS));
        resultFields.put(OPERATION_ID, stringSchema());
        resultFields.put(OUTCOME, stringSchema());
        resultFields.put(TRANSACTION_OUTCOME, stringSchema());
        resultFields.put(RECEIPT, Map.of(TYPE, List.of(OBJECT, NULL), ADDITIONAL_PROPERTIES, true));
        resultFields.put(DIAGNOSTIC_ID, nullableString());
        return Map.of(
                NAME,
                name,
                TITLE,
                read ? READ_BLEND_SHAPES : bind ? BIND_BLEND_SHAPES : WRITE_BLEND_SHAPES,
                DESCRIPTION,
                read ? READ_DESCRIPTION : WRITE_DESCRIPTION,
                INPUT_SCHEMA,
                object(fields, required),
                OUTPUT_SCHEMA,
                object(resultFields, List.of(OK)));
    }

    private static Map<String, Object> geometry() {
        return oneOf(
                object(Map.of(
                        POSITIONS,
                        array(
                                array(numberSchema(), POINT_COMPONENTS, POINT_COMPONENTS),
                                MINIMUM_ITEMS,
                                McpBlendShapeValues.MAX_POINTS))),
                object(Map.of(
                        ROTATION,
                        object(Map.of(
                                ANGLE,
                                numberSchema(),
                                ORIGIN_X,
                                numberSchema(),
                                ORIGIN_Y,
                                numberSchema(),
                                SCALE,
                                numberSchema())))));
    }
}
