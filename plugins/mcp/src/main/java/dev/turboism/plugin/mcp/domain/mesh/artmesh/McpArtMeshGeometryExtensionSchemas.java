package dev.turboism.plugin.mcp.domain.mesh.artmesh;

import static dev.turboism.plugin.mcp.domain.mesh.artmesh.McpArtMeshGeometryDomain.*;
import static dev.turboism.plugin.mcp.domain.mesh.artmesh.McpArtMeshGeometrySchemas.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.sdk.cubism.model.ArtMeshSmoothingSettings;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Extension tool schema definitions extracted from {@link McpArtMeshGeometrySchemas}. */
public final class McpArtMeshGeometryExtensionSchemas {
    private McpArtMeshGeometryExtensionSchemas() {}

    private static Map<String, Object> smoothingSchema() {
        return object(Map.of(
                "enabled",
                Map.of("type", "boolean"),
                "divisions",
                Map.of("type", "integer", "minimum", 1, "maximum", ArtMeshSmoothingSettings.MAX_DIVISIONS),
                "useEdgeRefine",
                Map.of("type", "boolean")));
    }

    private static Map<String, Object> autoMeshOptionsSchema() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("outerDensity", Map.of("type", "integer", "minimum", 1));
        props.put("innerDensity", Map.of("type", "integer", "minimum", 0));
        props.put("margin", Map.of("type", "integer", "minimum", 0));
        props.put("innerMargin", Map.of("type", "integer", "minimum", 0));
        props.put("minMargin", Map.of("type", "integer", "minimum", 0));
        props.put("densityScale", Map.of("type", "number", "exclusiveMinimum", 0));
        props.put("minBoundsPt", Map.of("type", "integer", "minimum", 0));
        props.put("thresholdAlpha", Map.of("type", "integer", "minimum", 0, "maximum", 255));
        return object(props);
    }

    private static Map<String, Object> presetEntrySchema() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("name", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put("builtIn", Map.of("type", "boolean"));
        props.put("options", autoMeshOptionsSchema());
        return object(props);
    }

    static Map<String, Object> getExtensionsDefinition() {
        final var input = Map.of(
                "type",
                "object",
                "properties",
                Map.of("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH)),
                "required",
                List.of("artMeshId"),
                "additionalProperties",
                false);
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        okFields.put("smoothing", smoothingSchema());
        okFields.put("meshLocked", Map.of("type", "boolean"));
        okFields.put("objectLocked", Map.of("type", "boolean"));
        okFields.put("storedAutoMeshOptions", autoMeshOptionsSchema());
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                GET_EXTENSIONS,
                "title",
                "Read ArtMesh extensions (smoothing, mesh lock, stored auto-mesh options)",
                "description",
                "Reads smooth subdivision settings, mesh-topology lock state (independent of object lock), and persisted MeshGenerateSetting options for an ArtMesh.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of("readOnlyHint", true, "destructiveHint", false, "idempotentHint", true, "openWorldHint", false));
    }

    static Map<String, Object> setSmoothingDefinition() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put("enabled", Map.of("type", "boolean"));
        props.put(
                "divisions",
                Map.of("type", "integer", "minimum", 1, "maximum", ArtMeshSmoothingSettings.MAX_DIVISIONS));
        props.put("useEdgeRefine", Map.of("type", "boolean"));
        final var input = Map.of(
                "type",
                "object",
                "properties",
                props,
                "required",
                List.of("artMeshId", "enabled"),
                "additionalProperties",
                false);
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        okFields.put("smoothing", smoothingSchema());
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                SET_SMOOTHING,
                "title",
                "Update ArtMesh smoothing settings",
                "description",
                "Updates CSubdivisionExtension smoothing settings (enabled, divisions, useEdgeRefine) on an ArtMesh in one Undo step.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }

    static Map<String, Object> setMeshLockDefinition() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put("meshLocked", Map.of("type", "boolean"));
        final var input = Map.of(
                "type",
                "object",
                "properties",
                props,
                "required",
                List.of("artMeshId", "meshLocked"),
                "additionalProperties",
                false);
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        okFields.put("meshLocked", Map.of("type", "boolean"));
        okFields.put("objectLocked", Map.of("type", "boolean"));
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                SET_MESH_LOCK,
                "title",
                "Update ArtMesh mesh-topology lock",
                "description",
                "Updates CEditableMeshExtension mesh-topology lock state independently from object-level lock in one Undo step.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }

    static Map<String, Object> setStoredAutoMeshOptionsDefinition() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put("preset", Map.of("enum", SUPPORTED_PRESETS));
        props.put("outerDensity", Map.of("type", "integer", "minimum", 1, "maximum", 10000));
        props.put("innerDensity", Map.of("type", "integer", "minimum", 0, "maximum", 10000));
        props.put("margin", Map.of("type", "integer", "minimum", 0, "maximum", 10000));
        props.put("innerMargin", Map.of("type", "integer", "minimum", 0, "maximum", 10000));
        props.put("minMargin", Map.of("type", "integer", "minimum", 0, "maximum", 10000));
        props.put("densityScale", Map.of("type", "number", "minimum", 0.0001, "maximum", 1000.0));
        props.put("minBoundsPt", Map.of("type", "integer", "minimum", 0, "maximum", 10000));
        props.put("thresholdAlpha", Map.of("type", "integer", "minimum", 0, "maximum", 255));
        final var input = Map.of(
                "type", "object", "properties", props, "required", List.of("artMeshId"), "additionalProperties", false);
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        okFields.put("options", autoMeshOptionsSchema());
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                SET_STORED_AUTO_MESH_OPTIONS,
                "title",
                "Update persisted ArtMesh auto-mesh options",
                "description",
                "Persists MeshGenerateSetting options on an ArtMesh without invoking updateMesh in one Undo step.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }

    static Map<String, Object> listAutoMeshPresetsDefinition() {
        final var input = Map.of("type", "object", "properties", Map.of(), "additionalProperties", false);
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("defaultPresets", Map.of("type", "array", "items", presetEntrySchema()));
        okFields.put("userPresets", Map.of("type", "array", "items", presetEntrySchema()));
        okFields.put("presets", Map.of("type", "array", "items", presetEntrySchema()));
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                LIST_AUTO_MESH_PRESETS,
                "title",
                "List native Cubism Auto-Mesh presets",
                "description",
                "Enumerates built-in default and user-saved Cubism MeshGeneratePreset entries.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of("readOnlyHint", true, "destructiveHint", false, "idempotentHint", true, "openWorldHint", false));
    }

    static Map<String, Object> applyAutoMeshPresetDefinition() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put("presetName", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        final var input = Map.of(
                "type",
                "object",
                "properties",
                props,
                "required",
                List.of("artMeshId", "presetName"),
                "additionalProperties",
                false);
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        okFields.put("presetName", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        okFields.put("options", autoMeshOptionsSchema());
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                APPLY_AUTO_MESH_PRESET,
                "title",
                "Apply native Auto-Mesh preset to ArtMesh",
                "description",
                "Applies a named native MeshGeneratePreset's options to an ArtMesh's persisted MeshGenerateSetting in one Undo step without invoking updateMesh.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }
}
