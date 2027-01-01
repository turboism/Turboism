package dev.turboism.plugin.mcp.domain.session.command;

import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.immutableMap;

import dev.turboism.plugin.mcp.domain.session.command.McpParameterizedCommandRegistry.NonHeadlessUiEntry;
import dev.turboism.sdk.cubism.command.EditorEditExtensionInterpolationRequest;
import dev.turboism.sdk.cubism.command.EditorInversionOfMovementRequest;
import dev.turboism.sdk.cubism.command.EditorModelingReflectionRequest;
import dev.turboism.sdk.cubism.command.EditorMorphTargetConstraintEditRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.model.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Schema builders, argument parsers, and non-headless UI command governance catalog for
 * {@link McpParameterizedCommandRegistry}.
 */
public final class McpParameterizedCommandSchemas {

    static final int MAX_ARGUMENT_STRING_LENGTH = McpParameterizedCommandRegistry.MAX_ARGUMENT_STRING_LENGTH;

    /**
     * Explicit governance catalog of the 19 pure-UI / preference dialog commands that remain
     * fail-closed and are intentionally excluded from headless MCP execution.
     */
    static final List<NonHeadlessUiEntry> NON_HEADLESS_UI_COMMANDS = List.of(
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.ART_PATH_BRUSH_DIALOG,
                    "PREFERENCE_DIALOG",
                    "Interactive ArtPath brush editor dialog; no headless persistence contract.",
                    "Use ArtPaths#setBrushGuid for binding existing brushes."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.COLLECTION,
                    "PURE_UI_DIALOG",
                    "Interactive asset collection browser dialog; no headless execution contract.",
                    "None (UI-only browser)."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.CREATE_ROTATION_DEFORMER,
                    "INTERACTIVE_CREATION_DIALOG",
                    "Interactive rotation-deformer creation dialog; superseded by canonical SDK domain API.",
                    "Use ModelObjects#createRotationDeformer / turboism.model.objects."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.CREATE_WARP_DEFORMER,
                    "INTERACTIVE_CREATION_DIALOG",
                    "Interactive warp-deformer creation dialog; superseded by canonical SDK domain API.",
                    "Use ModelObjects#createWarpDeformer / turboism.model.objects."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.FIND_OBJECT_DIALOG,
                    "PURE_UI_DIALOG",
                    "Interactive Swing object-search dialog; no headless state mutation.",
                    "Use CubismModel read collections or turboism.model.snapshot."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.KEYBOARD_SHORTCUT_SETTING,
                    "PREFERENCE_DIALOG",
                    "Interactive keyboard-shortcut binding dialog; UI-only preference surface.",
                    "None (UI-only preference)."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.OPEN_LINE_INFO_PICK_DIALOG,
                    "PURE_UI_DIALOG",
                    "Interactive viewport line-info picker dialog requiring pointer interaction.",
                    "None (interactive viewport tool)."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.OPEN_MOTIONPATH_SETTING,
                    "PREFERENCE_DIALOG",
                    "Interactive timeline motion-path display preference dialog.",
                    "None (UI-only display preference)."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.OPEN_ONIONSKIN_SETTING,
                    "PREFERENCE_DIALOG",
                    "Interactive viewport onion-skin display preference dialog.",
                    "None (UI-only display preference)."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.SETTING_GUIDES_MODELING_SETTING,
                    "PREFERENCE_DIALOG",
                    "Interactive modeling guide-line overlay preference dialog.",
                    "None (UI-only overlay preference)."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.SHOW_ANIMATION_PREVIEW_SETTING_DIALOG,
                    "PREFERENCE_DIALOG",
                    "Interactive animation preview window preference dialog.",
                    "None (UI-only preview preference)."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.SHOW_CONFIG_DIALOG,
                    "PREFERENCE_DIALOG",
                    "Interactive global application preferences dialog.",
                    "None (UI-only application settings)."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.SHOW_EFFECT_SETTING_DIALOG,
                    "INTERACTIVE_SETTINGS_DIALOG",
                    "Interactive effect-parameter-group dialog; superseded by canonical SDK domain API.",
                    "Use CubismModel#effectParameterGroups / EffectParameterGroups."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.SHOW_LABEL_COPY_DIALOG,
                    "PURE_UI_DIALOG",
                    "Interactive timeline label-copy dialog requiring user selection.",
                    "Use turboism.animation.bookmark.write with action=copyLabels."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.SHOW_MOTION_SYNC_SETTING_DAILOG,
                    "INTERACTIVE_SETTINGS_DIALOG",
                    "Interactive MotionSync configuration dialog; superseded by canonical SDK domain API.",
                    "Use CubismModel#motionSyncSettings / MotionSyncSettings."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.SHOW_ROTATE3D_SETTING_DIALOG,
                    "PURE_UI_DIALOG",
                    "Interactive 3D rotation preview dialog.",
                    "None (UI-only preview dialog)."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.SHOW_SHOW_LABEL_COPY_DIALOG,
                    "PURE_UI_DIALOG",
                    "Legacy interactive label-copy dialog (absent on Cubism 5.3.00+).",
                    "Use turboism.animation.bookmark.write with action=copyLabels."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.WORKSPACE_SETTING,
                    "PREFERENCE_DIALOG",
                    "Interactive workspace layout preferences dialog.",
                    "Use Workspace domain API for workspace state."));

    private McpParameterizedCommandSchemas() {}

    static String optionalString(final Map<String, Object> arguments, final String key) {
        if (!arguments.containsKey(key) || arguments.get(key) == null) {
            return null;
        }
        return McpHistoryCommandDomain.requiredString(arguments, key);
    }

    static boolean optionalBoolean(final Map<String, Object> arguments, final String key, final boolean defaultValue) {
        if (!arguments.containsKey(key) || arguments.get(key) == null) {
            return defaultValue;
        }
        return McpHistoryCommandDomain.requiredBoolean(arguments, key);
    }

    static EditorModelingReflectionRequest.Axis reflectionAxis(final String raw) {
        try {
            return EditorModelingReflectionRequest.Axis.valueOf(raw.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException failure) {
            throw new McpHistoryCommandDomain.InputException("axis must be HORIZONTAL, VERTICAL, or BOTH");
        }
    }

    static EditorEditExtensionInterpolationRequest.InterpolationType interpolationType(final String raw) {
        try {
            return EditorEditExtensionInterpolationRequest.InterpolationType.valueOf(raw.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException failure) {
            throw new McpHistoryCommandDomain.InputException("interpolationType must be LINEAR or ELLIPTICAL");
        }
    }

    static EditorMorphTargetConstraintEditRequest.Action morphConstraintAction(final String raw) {
        try {
            return EditorMorphTargetConstraintEditRequest.Action.valueOf(raw.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException failure) {
            throw new McpHistoryCommandDomain.InputException("action must be ADD, REMOVE, or CLEAR");
        }
    }

    static String optionalEmptyString(final Map<String, Object> arguments, final String key) {
        final Object value = arguments.get(key);
        if (value == null) {
            return "";
        }
        if (!(value instanceof String text) || text.length() > MAX_ARGUMENT_STRING_LENGTH) {
            throw new McpHistoryCommandDomain.InputException(key + " must be a string");
        }
        return text;
    }

    static EditorInversionOfMovementRequest parseInversionOfMovement(final Map<String, Object> arguments) {
        final List<String> parameterIds = McpMultiKeyCommandContracts.resolveParameterIds(arguments);
        final boolean invertHorizontal = McpHistoryCommandDomain.requiredBoolean(arguments, "invertHorizontal");
        final boolean invertVertical = McpHistoryCommandDomain.requiredBoolean(arguments, "invertVertical");
        final boolean skipSetupCulling =
                optionalBoolean(arguments, "skipSetupCulling").orElse(false);
        final Optional<Boolean> reflectRotDeformerPosition = optionalBoolean(arguments, "reflectRotDeformerPosition");
        return new EditorInversionOfMovementRequest(
                parameterIds, invertHorizontal, invertVertical, skipSetupCulling, reflectRotDeformerPosition);
    }

    static Optional<Boolean> optionalBoolean(final Map<String, Object> arguments, final String key) {
        final Object value = arguments.get(key);
        if (value == null) {
            return Optional.empty();
        }
        return Optional.of(McpHistoryCommandDomain.requiredBoolean(arguments, key));
    }

    static Optional<Float> optionalFloat(final Map<String, Object> arguments, final String key) {
        final Object value = arguments.get(key);
        if (value == null) {
            return Optional.empty();
        }
        return Optional.of(McpHistoryCommandDomain.requiredFloat(arguments, key));
    }

    static Optional<Integer> optionalInteger(final Map<String, Object> arguments, final String key) {
        final Object value = arguments.get(key);
        if (value == null) {
            return Optional.empty();
        }
        return Optional.of(McpHistoryCommandDomain.requiredInteger(arguments, key));
    }

    static Color color(final Map<String, Object> values) {
        McpHistoryCommandDomain.only(values, "red", "green", "blue", "alpha");
        return new Color(
                McpHistoryCommandDomain.requiredFloat(values, "red"),
                McpHistoryCommandDomain.requiredFloat(values, "green"),
                McpHistoryCommandDomain.requiredFloat(values, "blue"),
                McpHistoryCommandDomain.requiredFloat(values, "alpha"));
    }

    static Map<String, Object> objectSchema(final Map<String, Object> properties, final List<String> required) {
        return immutableMap(
                entry("type", "object"),
                entry("properties", properties),
                entry("required", List.copyOf(required)),
                entry("additionalProperties", false));
    }

    static Map<String, Object> constantSchema(final Object value) {
        return immutableMap(entry("const", value));
    }

    static Map<String, Object> stringSchema(final String description, final int minimum, final int maximum) {
        return immutableMap(
                entry("type", "string"),
                entry("description", description),
                entry("minLength", minimum),
                entry("maxLength", maximum));
    }

    static Map<String, Object> integerSchema(final String description, final int minimum, final int maximum) {
        return immutableMap(
                entry("type", "integer"),
                entry("description", description),
                entry("minimum", minimum),
                entry("maximum", maximum));
    }

    static Map<String, Object> booleanSchema() {
        return immutableMap(entry("type", "boolean"));
    }

    static List<String> optionalStringList(final Map<String, Object> arguments, final String key) {
        final Object value = arguments.get(key);
        if (value == null) {
            return List.of();
        }
        if (!(value instanceof List<?> rawList)) {
            throw new McpHistoryCommandDomain.InputException(key + " must be an array of strings");
        }
        final List<String> result = new ArrayList<>(rawList.size());
        for (Object item : rawList) {
            if (!(item instanceof String text) || text.isBlank() || text.length() > MAX_ARGUMENT_STRING_LENGTH) {
                throw new McpHistoryCommandDomain.InputException(key + " entries must be non-blank strings");
            }
            result.add(text.trim());
        }
        return List.copyOf(result);
    }

    static Map<String, Object> stringArraySchema(final String description) {
        return immutableMap(
                entry("type", "array"),
                entry("description", description),
                entry("items", stringSchema("Non-blank identifier.", 1, MAX_ARGUMENT_STRING_LENGTH)));
    }

    static Map<String, Object> numberSchema() {
        return immutableMap(entry("type", "number"));
    }
}
