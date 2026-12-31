package dev.turboism.plugin.mcp.domain.session.parameter;

import static dev.turboism.plugin.mcp.domain.session.parameter.McpParameterDomain.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;
import static dev.turboism.plugin.mcp.support.McpSchemas.properties;

import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.plugin.mcp.support.McpLabelStyleSupport;
import dev.turboism.sdk.cubism.model.ParameterMetadata;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class McpParameterSchemas {
    private McpParameterSchemas() {}

    static Map<String, Object> parameterWriteDefinition() {
        return linked(
                entry("name", PARAMETERS_WRITE),
                entry("title", "Write model parameter"),
                entry(
                        "description",
                        "Applies one typed, undoable parameter or parameter-group write against the active Cubism model. "
                                + "Requires expectedState matching the current document, model, and history revision. "
                                + "Destructive operations (remove, remove_many, delete_group) require confirmDelete=true. "
                                + "Eligible for turboism.transaction.execute. Use turboism.parameters.update_definition "
                                + "for standalone parameter-definition updates."),
                entry("inputSchema", parameterWriteInputSchema()),
                entry("outputSchema", parameterWriteOutputSchema()),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", false,
                                "destructiveHint", true,
                                "idempotentHint", false)));
    }

    static Map<String, Object> updateDefinitionToolDefinition() {
        return linked(
                entry("name", PARAMETERS_UPDATE_DEFINITION),
                entry("title", "Update parameter definition"),
                entry(
                        "description",
                        "Standalone undoable write that updates a parameter's definition (Parameter#updateDefinition). "
                                + "Requires expectedState matching the current document, model, and history revision. "
                                + "Not eligible for turboism.transaction.execute because AuthoringTransactionService "
                                + "rejects parameter-definition updates inside ambient edits."),
                entry("inputSchema", updateDefinitionInputSchema()),
                entry("outputSchema", parameterWriteOutputSchema()),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", false,
                                "destructiveHint", false,
                                "idempotentHint", true)));
    }

    static Map<String, Object> bindingWriteDefinition() {
        return linked(
                entry("name", BINDINGS_WRITE),
                entry("title", "Write parameter binding"),
                entry(
                        "description",
                        "Applies one typed, undoable parameter-binding write against the active Cubism model. "
                                + "Requires expectedState matching the current document, model, and history revision. "
                                + "Individual blend_shape binding CRUD is rejected; batch transfer_morph_clamped remains "
                                + "available. Eligible for turboism.transaction.execute."),
                entry("inputSchema", bindingWriteInputSchema()),
                entry("outputSchema", bindingWriteOutputSchema()),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", false,
                                "destructiveHint", true,
                                "idempotentHint", false)));
    }

    static Map<String, Object> parameterWriteInputSchema() {
        return oneOf(
                typedOperation(
                        "set_value",
                        properties(entry(PARAMETER, stringSchema()), entry("value", Map.of("type", "number"))),
                        List.of(PARAMETER, "value")),
                typedOperation("reset_default", properties(entry(PARAMETER, stringSchema())), List.of(PARAMETER)),
                typedOperation(
                        "set_decimal_places",
                        properties(entry(PARAMETER, stringSchema()), entry("decimalPlaces", decimalPlacesSchema())),
                        List.of(PARAMETER, "decimalPlaces")),
                typedOperation(
                        "set_description",
                        properties(entry(PARAMETER, stringSchema()), entry("description", descriptionSchema())),
                        List.of(PARAMETER, "description")),
                typedOperation(
                        "set_group_description",
                        properties(entry(GROUP, stringSchema()), entry("description", descriptionSchema())),
                        List.of(GROUP, "description")),
                typedOperation(
                        CREATE,
                        properties(entry(DEFINITION, creationSchema()), entry(GROUP, stringSchema())),
                        List.of(DEFINITION)),
                flatCreateVariant(ID),
                flatCreateVariant(PARAMETER),
                typedOperation(
                        MANY,
                        properties(entry(DEFINITIONS, arraySchema(creationSchema(), 1)), entry(GROUP, stringSchema())),
                        List.of(DEFINITIONS)),
                typedOperation("copy", properties(entry(PARAMETER, stringSchema())), List.of(PARAMETER)),
                typedOperation(
                        "remove",
                        properties(entry(PARAMETER, stringSchema()), entry(CONFIRM_DELETE, booleanSchema())),
                        List.of(PARAMETER)),
                typedOperation(
                        "remove_many",
                        properties(
                                entry("parameterIds", arraySchema(stringSchema(), 1)),
                                entry(CONFIRM_DELETE, booleanSchema())),
                        List.of("parameterIds")),
                typedOperation(
                        CREATE_GROUP,
                        properties(
                                entry("name", stringSchema()),
                                entry(
                                        McpLabelStyleSupport.FIELD_LABEL_COLOR,
                                        McpLabelStyleSupport.labelColorInputSchema()),
                                entry(
                                        McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR,
                                        McpLabelStyleSupport.labelTextColorInputSchema())),
                        List.of("name")),
                typedOperation(
                        "set_group_label_color",
                        properties(
                                entry(GROUP, stringSchema()),
                                entry(
                                        McpLabelStyleSupport.FIELD_LABEL_COLOR,
                                        McpLabelStyleSupport.labelColorInputSchema()),
                                entry(
                                        McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR,
                                        McpLabelStyleSupport.labelTextColorInputSchema())),
                        List.of(GROUP)),
                typedOperation(
                        "set_parameter_label_text_color",
                        properties(
                                entry(PARAMETER, stringSchema()),
                                entry(
                                        McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR,
                                        McpLabelStyleSupport.labelTextColorInputSchema())),
                        List.of(PARAMETER, McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR)),
                typedOperation(
                        "rename_group",
                        properties(entry(GROUP, stringSchema()), entry("name", stringSchema())),
                        List.of(GROUP, "name")),
                typedOperation(
                        "delete_group",
                        properties(entry(GROUP, stringSchema()), entry(CONFIRM_DELETE, booleanSchema())),
                        List.of(GROUP)),
                typedOperation(
                        "move_to_group",
                        properties(entry(PARAMETER, stringSchema()), entry(GROUP, stringSchema())),
                        List.of(PARAMETER, GROUP)),
                typedOperation(
                        "combine",
                        properties(entry("parameterIdA", stringSchema()), entry("parameterIdB", stringSchema())),
                        List.of("parameterIdA", "parameterIdB")),
                typedOperation("uncombine", properties(entry(PARAMETER, stringSchema())), List.of(PARAMETER)));
    }

    static Map<String, Object> updateDefinitionInputSchema() {
        return object(
                properties(
                        entry(EXPECTED_STATE, McpExpectedState.schema()),
                        entry(PARAMETER, stringSchema()),
                        entry(DEFINITION, definitionSchema()),
                        entry("decimalPlaces", decimalPlacesSchema()),
                        entry("description", descriptionSchema())),
                List.of(EXPECTED_STATE, PARAMETER, DEFINITION));
    }

    static Map<String, Object> bindingWriteInputSchema() {
        return oneOf(
                typedOperation(
                        "bind",
                        properties(
                                entry(PARAMETER, stringSchema()),
                                entry("target", targetSchema()),
                                entry("points", arraySchema(pointSchema(), 1))),
                        List.of(PARAMETER, "target", "points")),
                typedOperation(
                        "create_point",
                        properties(
                                entry(PARAMETER, stringSchema()),
                                entry("target", targetSchema()),
                                entry("point", pointSchema())),
                        List.of(PARAMETER, "target", "point")),
                typedOperation(
                        "move_point",
                        properties(
                                entry(PARAMETER, stringSchema()),
                                entry("target", targetSchema()),
                                entry("pointId", canonicalPointIdSchema()),
                                entry("value", Map.of("type", "number"))),
                        List.of(PARAMETER, "target", "pointId", "value")),
                typedOperation(
                        "delete_point",
                        properties(
                                entry(PARAMETER, stringSchema()),
                                entry("target", targetSchema()),
                                entry("pointId", canonicalPointIdSchema())),
                        List.of(PARAMETER, "target", "pointId")),
                typedOperation(
                        "unbind",
                        properties(entry(PARAMETER, stringSchema()), entry("target", targetSchema())),
                        List.of(PARAMETER, "target")),
                typedOperation(
                        "invert_all_bindings",
                        properties(
                                entry("scope", enumSchema(List.of("all_target_bindings"))),
                                entry("targets", arraySchema(targetSchema(), 1))),
                        List.of("scope", "targets")),
                transferOperation("transfer"),
                transferOperation("transfer_clamped"),
                transferOperation("transfer_morph_clamped"));
    }

    static Map<String, Object> parameterWriteOutputSchema() {
        final LinkedHashMap<String, Object> commonFields = linked(
                entry("ok", linked(entry("type", "boolean"), entry("const", true))),
                entry(OP, stringSchema()),
                entry("retryable", linked(entry("type", "boolean"), entry("const", false))),
                entry(PARAMETER, stringSchema()),
                entry("parameterIds", arraySchema(stringSchema())),
                entry("parameter", parameterObjectSchema()),
                entry("created", arraySchema(parameterObjectSchema())),
                entry("removed", booleanSchema()),
                entry(GROUP, stringSchema()),
                entry("name", linked(entry("type", "string"))),
                entry("description", nullableStringSchema()),
                entry("parentGroupId", nullableStringSchema()),
                entry(McpLabelStyleSupport.FIELD_LABEL_COLOR, nullableStringSchema()),
                entry(McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR, nullableStringSchema()),
                entry("parameterIdA", stringSchema()),
                entry("parameterIdB", stringSchema()),
                entry("combined", booleanSchema()));
        final LinkedHashMap<String, Object> appliedProps = new LinkedHashMap<>(commonFields);
        appliedProps.put("outcome", linked(entry("type", "string"), entry("const", "APPLIED")));
        appliedProps.put("postState", McpExpectedState.schema());
        final Map<String, Object> applied =
                object(appliedProps, List.of("ok", OP, "outcome", "retryable", "postState"));

        final LinkedHashMap<String, Object> warningProps = new LinkedHashMap<>(commonFields);
        warningProps.put("outcome", linked(entry("type", "string"), entry("const", "APPLIED_WITH_READBACK_WARNING")));
        warningProps.put("postState", linked(entry("type", "null")));
        warningProps.put("readbackWarning", errorObjectSchema());
        warningProps.put("diagnosticId", stringSchema());
        final Map<String, Object> appliedWarning = object(
                warningProps,
                List.of("ok", OP, "outcome", "retryable", "postState", "readbackWarning", "diagnosticId"));

        return linked(
                entry("$schema", "https://json-schema.org/draft/2020-12/schema"),
                entry("oneOf", List.of(applied, appliedWarning, writeFailureOutputSchema())));
    }

    static Map<String, Object> bindingWriteOutputSchema() {
        final LinkedHashMap<String, Object> commonFields = linked(
                entry("ok", linked(entry("type", "boolean"), entry("const", true))),
                entry(OP, enumSchema(BINDING_WRITE_OPERATIONS)),
                entry("retryable", linked(entry("type", "boolean"), entry("const", false))),
                entry(
                        "canonicalPointIds",
                        linked(entry("oneOf", List.of(arraySchema(stringSchema()), Map.of("type", "null"))))),
                entry(PARAMETER, stringSchema()),
                entry("target", oneOf(targetSchema(), bindingResultsSchema())),
                entry("bound", booleanSchema()),
                entry("binding", oneOf(bindingObjectSchema(), Map.of("type", "null"))),
                entry("scope", enumSchema(List.of("all_target_bindings"))),
                entry("targets", arraySchema(targetSchema())),
                entry("affectedParameterIds", arraySchema(stringSchema())),
                entry("affectedBindings", arraySchema(bindingObjectSchema())),
                entry("sourceParameterId", stringSchema()),
                entry("targetParameterId", stringSchema()),
                entry("source", bindingResultsSchema()));

        final LinkedHashMap<String, Object> appliedProps = new LinkedHashMap<>(commonFields);
        appliedProps.put("outcome", linked(entry("type", "string"), entry("const", "APPLIED")));
        appliedProps.put("postState", McpExpectedState.schema());
        final Map<String, Object> applied =
                object(appliedProps, List.of("ok", OP, "outcome", "retryable", "postState"));

        final LinkedHashMap<String, Object> warningProps = new LinkedHashMap<>(commonFields);
        warningProps.put("outcome", linked(entry("type", "string"), entry("const", "APPLIED_WITH_READBACK_WARNING")));
        warningProps.put("postState", linked(entry("type", "null")));
        warningProps.put("readbackWarning", errorObjectSchema());
        warningProps.put("diagnosticId", stringSchema());
        final Map<String, Object> appliedWarning = object(
                warningProps,
                List.of("ok", OP, "outcome", "retryable", "postState", "readbackWarning", "diagnosticId"));

        return linked(
                entry("$schema", "https://json-schema.org/draft/2020-12/schema"),
                entry("oneOf", List.of(applied, appliedWarning, writeFailureOutputSchema())));
    }

    static Map<String, Object> writeFailureOutputSchema() {
        return object(
                linked(
                        entry("ok", linked(entry("type", "boolean"), entry("const", false))),
                        entry(OP, stringSchema()),
                        entry("outcome", enumSchema(List.of("NOT_APPLIED", "OUTCOME_UNKNOWN"))),
                        entry("retryable", linked(entry("type", "boolean"), entry("const", false))),
                        entry("diagnosticId", stringSchema()),
                        entry("error", errorObjectSchema())),
                List.of("ok", OP, "outcome", "retryable", "error"));
    }

    static Map<String, Object> errorObjectSchema() {
        return object(
                linked(
                        entry("code", linked(entry("type", "string"), entry("minLength", 1))),
                        entry("message", linked(entry("type", "string"), entry("minLength", 1)))),
                List.of("code", "message"));
    }

    static Map<String, Object> parameterObjectSchema() {
        return object(
                linked(
                        entry(ID, stringSchema()),
                        entry("name", linked(entry("type", "string"))),
                        entry("value", Map.of("type", "number")),
                        entry("minimumValue", Map.of("type", "number")),
                        entry("defaultValue", Map.of("type", "number")),
                        entry("maximumValue", Map.of("type", "number")),
                        entry(TYPE, enumSchema(List.of("normal", "blend_shape"))),
                        entry(REPEAT, booleanSchema()),
                        entry("decimalPlaces", linked(entry("type", List.of("integer", "null")))),
                        entry("snapEpsilon", linked(entry("type", List.of("number", "null")))),
                        entry("interpolationEpsilon", linked(entry("type", List.of("number", "null")))),
                        entry("description", nullableStringSchema())),
                List.of(ID, "name", "value", "minimumValue", "defaultValue", "maximumValue", TYPE, REPEAT));
    }

    static Map<String, Object> bindingPointOutputSchema() {
        return object(
                linked(entry(ID, stringSchema()), entry("value", Map.of("type", "number"))), List.of(ID, "value"));
    }

    static Map<String, Object> bindingObjectSchema() {
        return object(
                linked(
                        entry(PARAMETER, stringSchema()),
                        entry("target", targetSchema()),
                        entry("family", linked(entry("type", "string"), entry("minLength", 1))),
                        entry("points", arraySchema(bindingPointOutputSchema()))),
                List.of(PARAMETER, "target", "family", "points"));
    }

    static Map<String, Object> bindingResultEntrySchema() {
        return object(
                linked(
                        entry(PARAMETER, stringSchema()),
                        entry("target", targetSchema()),
                        entry("bound", booleanSchema()),
                        entry("binding", oneOf(bindingObjectSchema(), Map.of("type", "null")))),
                List.of(PARAMETER, "target", "bound", "binding"));
    }

    static Map<String, Object> bindingResultsSchema() {
        return object(
                linked(entry(PARAMETER, stringSchema()), entry("bindings", arraySchema(bindingResultEntrySchema()))),
                List.of(PARAMETER, "bindings"));
    }

    static Map<String, Object> typedOperation(
            final String operation, final Map<String, Object> operationProperties, final List<String> required) {
        final LinkedHashMap<String, Object> properties = new LinkedHashMap<>(
                linked(entry(OP, enumSchema(List.of(operation))), entry(EXPECTED_STATE, McpExpectedState.schema())));
        properties.putAll(operationProperties);
        final ArrayList<String> requiredFields = new ArrayList<>();
        requiredFields.add(OP);
        requiredFields.add(EXPECTED_STATE);
        requiredFields.addAll(required);
        return object(properties, List.copyOf(requiredFields));
    }

    static Map<String, Object> transferOperation(final String operation) {
        return typedOperation(
                operation,
                properties(
                        entry("sourceParameterId", stringSchema()),
                        entry("targetParameterId", stringSchema()),
                        entry("targets", arraySchema(targetSchema(), 1)),
                        entry("invertAfterTransfer", Map.of("type", "boolean"))),
                List.of("sourceParameterId", "targetParameterId", "targets"));
    }

    static Map<String, Object> creationSchema() {
        return oneOf(creationVariant(ID), creationVariant(PARAMETER));
    }

    static Map<String, Object> creationVariant(final String key) {
        final Map<String, Object> fields = definitionFields(key);
        fields.put("decimalPlaces", decimalPlacesSchema());
        fields.put("description", descriptionSchema());
        return object(fields, List.of(key, "name", "minimumValue", "defaultValue", "maximumValue"));
    }

    static Map<String, Object> flatCreateVariant(final String key) {
        final Map<String, Object> fields = definitionFields(key);
        fields.put(GROUP, stringSchema());
        fields.put("decimalPlaces", decimalPlacesSchema());
        fields.put("description", descriptionSchema());
        return typedOperation(CREATE, fields, List.of(key, "name", "minimumValue", "defaultValue", "maximumValue"));
    }

    static Map<String, Object> definitionSchema() {
        return object(
                definitionFields(ID),
                List.of(ID, "name", "minimumValue", "defaultValue", "maximumValue", TYPE, REPEAT));
    }

    static Map<String, Object> definitionFields(final String key) {
        return new LinkedHashMap<>(properties(
                entry(key, stringSchema()),
                entry("name", stringSchema()),
                entry("minimumValue", Map.of("type", "number")),
                entry("defaultValue", Map.of("type", "number")),
                entry("maximumValue", Map.of("type", "number")),
                entry(TYPE, enumSchema(List.of("normal", "blend_shape"))),
                entry(REPEAT, Map.of("type", "boolean"))));
    }

    static Map<String, Object> targetSchema() {
        return object(
                properties(
                        entry(
                                TYPE,
                                enumSchema(List.of(
                                        "art_mesh",
                                        "art_path",
                                        "warp_deformer",
                                        "rotation_deformer",
                                        "part",
                                        "alias",
                                        "glue"))),
                        entry(ID, stringSchema())),
                List.of(TYPE, ID));
    }

    static Map<String, Object> pointSchema() {
        return object(
                properties(
                        entry(
                                ID,
                                linked(
                                        entry("type", "string"),
                                        entry("minLength", 1),
                                        entry("maxLength", 256),
                                        entry("deprecated", true),
                                        entry(
                                                "description",
                                                "Optional provisional input label. Cubism may replace it; use the canonical ID returned by MCP for move/delete."))),
                        entry("value", Map.of("type", "number"))),
                List.of("value"));
    }

    static Map<String, Object> canonicalPointIdSchema() {
        return linked(
                entry("type", "string"),
                entry("minLength", 1),
                entry("maxLength", 256),
                entry("description", "Canonical binding point ID returned by the latest binding read/write response."));
    }

    static Map<String, Object> arraySchema(final Map<String, Object> items) {
        return linked(entry("type", "array"), entry("items", items));
    }

    static Map<String, Object> arraySchema(final Map<String, Object> items, final int minimumItems) {
        return linked(entry("type", "array"), entry("minItems", minimumItems), entry("items", items));
    }

    @SafeVarargs
    static Map<String, Object> oneOf(final Map<String, Object>... alternatives) {
        return linked(entry("oneOf", List.of(alternatives)));
    }

    static Map<String, Object> stringSchema() {
        return linked(entry("type", "string"), entry("minLength", 1), entry("maxLength", 256));
    }

    static Map<String, Object> decimalPlacesSchema() {
        return linked(
                entry("type", "integer"),
                entry("minimum", ParameterMetadata.MIN_DECIMAL_PLACES),
                entry("maximum", ParameterMetadata.MAX_DECIMAL_PLACES));
    }

    static Map<String, Object> descriptionSchema() {
        return linked(entry("type", "string"), entry("minLength", 0), entry("maxLength", 1024));
    }

    static Map<String, Object> nullableStringSchema() {
        return linked(entry("type", List.of("string", "null")));
    }

    static Map<String, Object> enumSchema(final List<String> values) {
        return linked(entry("type", "string"), entry("enum", values));
    }
}
