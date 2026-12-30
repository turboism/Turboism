package dev.turboism.plugin.mcp.domain.session;

import dev.turboism.sdk.cubism.command.*;
import dev.turboism.sdk.cubism.command.export.EditorSceneExportScope;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import dev.turboism.sdk.cubism.model.CubismMocFormat;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

/** Package-private MCP argument parser for {@link EditorFileCommandOptions}. */
final class McpDocumentFileOptionParser {

    private McpDocumentFileOptionParser() {}

    // Schema-validated MCP file command options carry String-keyed JSON maps.
    @SuppressWarnings("unchecked")
    static Optional<EditorFileCommandOptions> parseOptions(EditorFileCommand command, Map<String, Object> args) {
        return switch (command) {
            case EXPORT_EMBEDDED_MODEL -> {
                if (!args.containsKey("settings")) {
                    yield Optional.empty();
                }
                var raw = (Map<String, Object>) args.get("settings");
                yield Optional.of(new EditorEmbeddedModelExportOptions(parseMocExportSettings(raw)));
            }
            case EXPORT_MOTION -> {
                boolean hasAny = args.containsKey("targetTrack")
                        || args.containsKey("outputWorkArea")
                        || args.containsKey("parameterExportMode")
                        || args.containsKey("partOpacityExportMode")
                        || args.containsKey("modelOpacityExportMode")
                        || args.containsKey("lipSyncExportMode")
                        || args.containsKey("eyeBlinkExportMode")
                        || args.containsKey("exportEvents")
                        || args.containsKey("bakeLipSyncAndEyeBlink")
                        || args.containsKey("applyFrameStepping")
                        || args.containsKey("sceneScope");
                if (!hasAny) {
                    yield Optional.empty();
                }
                var defaults = EditorMotionExportOptions.defaults();
                var track = args.containsKey("targetTrack")
                        ? parseTrackTarget((Map<String, Object>) args.get("targetTrack"))
                        : defaults.targetTrack();
                var sceneScope = parseSceneScope(args.get("sceneScope"), defaults.sceneScope());
                yield Optional.of(new EditorMotionExportOptions(
                        track,
                        booleanArg(args, "outputWorkArea", defaults.outputWorkArea()),
                        enumArg(
                                args,
                                "parameterExportMode",
                                EditorMotionExportOptions.ParameterExportMode.class,
                                defaults.parameterExportMode()),
                        enumArg(
                                args,
                                "partOpacityExportMode",
                                EditorMotionExportOptions.PartOpacityExportMode.class,
                                defaults.partOpacityExportMode()),
                        enumArg(
                                args,
                                "modelOpacityExportMode",
                                EditorMotionExportOptions.CurveExportMode.class,
                                defaults.modelOpacityExportMode()),
                        enumArg(
                                args,
                                "lipSyncExportMode",
                                EditorMotionExportOptions.CurveExportMode.class,
                                defaults.lipSyncExportMode()),
                        enumArg(
                                args,
                                "eyeBlinkExportMode",
                                EditorMotionExportOptions.CurveExportMode.class,
                                defaults.eyeBlinkExportMode()),
                        booleanArg(args, "exportEvents", defaults.exportEvents()),
                        booleanArg(args, "bakeLipSyncAndEyeBlink", defaults.bakeLipSyncAndEyeBlink()),
                        booleanArg(args, "applyFrameStepping", defaults.applyFrameStepping()),
                        sceneScope));
            }
            case IMPORT_MOTION -> {
                boolean hasAny = args.containsKey("targetTrack")
                        || args.containsKey("overwriteExistingKeyframes")
                        || args.containsKey("mtnSimplificationThreshold")
                        || args.containsKey("versionMismatchPolicy");
                if (!hasAny) {
                    yield Optional.empty();
                }
                var defaults = EditorMotionImportOptions.defaults();
                var track = args.containsKey("targetTrack")
                        ? parseTrackTarget((Map<String, Object>) args.get("targetTrack"))
                        : defaults.targetTrack();
                var versionPolicy = args.containsKey("versionMismatchPolicy")
                        ? EditorMotionImportOptions.VersionMismatchPolicy.valueOf(
                                (String) args.get("versionMismatchPolicy"))
                        : defaults.versionMismatchPolicy();
                double threshold = MtnMotionNormalizer.validateSimplificationThreshold(
                        doubleArg(args, "mtnSimplificationThreshold", defaults.mtnSimplificationThreshold()));
                yield Optional.of(new EditorMotionImportOptions(
                        track,
                        booleanArg(args, "overwriteExistingKeyframes", defaults.overwriteExistingKeyframes()),
                        threshold,
                        versionPolicy));
            }
            case REPLACE_MODEL, REPLACE_MODEL_RESOURCE -> {
                if (!args.containsKey("targetTrack")) {
                    yield Optional.empty();
                }
                yield Optional.of(new EditorModelTrackSelectionOptions(
                        parseTrackTarget((Map<String, Object>) args.get("targetTrack"))));
            }
            case OPEN -> {
                boolean hasPolicy = args.containsKey("blendModePolicy") && args.get("blendModePolicy") != null;
                boolean hasRatio =
                        args.containsKey("previewReductionRatio") && args.get("previewReductionRatio") != null;
                if (!hasPolicy && !hasRatio) {
                    yield Optional.empty();
                }
                var policy = hasPolicy
                        ? PsdBlendModePolicy.valueOf((String) args.get("blendModePolicy"))
                        : PsdBlendModePolicy.FOLLOW_TARGET_VERSION;
                var ratio = hasRatio
                        ? OptionalInt.of(((Number) args.get("previewReductionRatio")).intValue())
                        : OptionalInt.empty();
                yield Optional.of(new EditorPsdImportOptions(policy, ratio));
            }
            case REIMPORT_PSD -> {
                var mode = EditorPsdReimportOptions.Mode.valueOf((String) args.get("mode"));
                List<RawImageId> rawImageIds = List.of();
                if (args.containsKey("rawImageIds") && args.get("rawImageIds") != null) {
                    var rawList = (List<Object>) args.get("rawImageIds");
                    rawImageIds = rawList.stream()
                            .map(id -> new RawImageId((String) id))
                            .toList();
                }
                var policy = args.containsKey("blendModePolicy") && args.get("blendModePolicy") != null
                        ? PsdBlendModePolicy.valueOf((String) args.get("blendModePolicy"))
                        : PsdBlendModePolicy.FOLLOW_TARGET_VERSION;
                yield Optional.of(new EditorPsdReimportOptions(mode, rawImageIds, policy));
            }
            case EXPORT_MODEL_PART_PACKAGE -> {
                var rawList = (List<Object>) args.get("partIds");
                if (rawList == null || rawList.isEmpty()) {
                    throw new IllegalArgumentException("partIds must be non-empty");
                }
                List<PartId> partIds =
                        rawList.stream().map(id -> new PartId((String) id)).toList();
                boolean includeDescendants = booleanArg(args, "includeDescendants", true);
                yield Optional.of(new EditorModelPartPackageExportOptions(partIds, includeDescendants));
            }
            case IMPORT_MODEL_PART_PACKAGE -> {
                Optional<PartId> targetParentPartId =
                        args.containsKey("targetParentPartId") && args.get("targetParentPartId") != null
                                ? Optional.of(new PartId((String) args.get("targetParentPartId")))
                                : Optional.empty();
                var policy = args.containsKey("conflictPolicy") && args.get("conflictPolicy") != null
                        ? EditorModelPartPackageImportOptions.ConflictPolicy.valueOf(
                                (String) args.get("conflictPolicy"))
                        : EditorModelPartPackageImportOptions.ConflictPolicy.MERGE_COMPATIBLE;
                yield Optional.of(new EditorModelPartPackageImportOptions(targetParentPartId, policy));
            }
            case EXPORT_PHYSICS_SETTINGS -> {
                if (!args.containsKey("ignorePhysicsFps") || args.get("ignorePhysicsFps") == null) {
                    yield Optional.empty();
                }
                Object raw = args.get("ignorePhysicsFps");
                if (!(raw instanceof Boolean ignorePhysicsFps)) {
                    throw new IllegalArgumentException("ignorePhysicsFps must be a boolean");
                }
                yield Optional.of(new EditorFileCommandOptions.PhysicsSettingsExportOptions(ignorePhysicsFps));
            }
            case IMPORT_SCENE_FROM_ANIMATION -> {
                boolean hasSceneNames = args.containsKey("sceneNames") && args.get("sceneNames") != null;
                boolean hasSceneGuids = args.containsKey("sceneGuids") && args.get("sceneGuids") != null;
                boolean hasTagSuffix = args.containsKey("tagSuffix") && args.get("tagSuffix") != null;
                boolean hasOpenImportedScenes =
                        args.containsKey("openImportedScenes") && args.get("openImportedScenes") != null;
                if (!hasSceneNames && !hasSceneGuids && !hasTagSuffix && !hasOpenImportedScenes) {
                    yield Optional.empty();
                }
                List<String> sceneNames = hasSceneNames ? stringListArg(args, "sceneNames") : List.of();
                List<String> sceneGuids = hasSceneGuids ? stringListArg(args, "sceneGuids") : List.of();
                Optional<String> tagSuffix =
                        hasTagSuffix ? Optional.of((String) args.get("tagSuffix")) : Optional.empty();
                boolean openImportedScenes = booleanArg(args, "openImportedScenes", false);
                yield Optional.of(new EditorSceneImportOptions(sceneNames, sceneGuids, tagSuffix, openImportedScenes));
            }
            default -> McpCsvOptionsParser.parse(command, args);
        };
    }

    private static CubismMocExportSettings parseMocExportSettings(Map<String, Object> raw) {
        float originX = floatArg(raw, "originX", 0f);
        float originY = floatArg(raw, "originY", 0f);
        float pixelsPerUnit = floatArg(raw, "pixelsPerUnit", 100f);
        boolean includeInvisibleParts = booleanArg(raw, "includeInvisibleParts", false);
        boolean includeSketchParts = booleanArg(raw, "includeSketchParts", false);
        boolean includeInvisibleMeshes = booleanArg(raw, "includeInvisibleMeshes", false);
        boolean includeInvisibleAliases = booleanArg(raw, "includeInvisibleAliases", false);
        boolean extendEdgeColors = booleanArg(raw, "extendEdgeColors", true);
        boolean includeArtMeshDisplayInfo = booleanArg(raw, "includeArtMeshDisplayInfo", true);
        Optional<CubismMocFormat> targetFormat = raw.containsKey("targetFormat")
                ? Optional.of(CubismMocFormat.valueOf((String) raw.get("targetFormat")))
                : Optional.empty();
        boolean includeModelJson = booleanArg(raw, "includeModelJson", true);
        boolean includePhysicsJson = booleanArg(raw, "includePhysicsJson", true);
        return new CubismMocExportSettings(
                originX,
                originY,
                pixelsPerUnit,
                includeInvisibleParts,
                includeSketchParts,
                includeInvisibleMeshes,
                includeInvisibleAliases,
                extendEdgeColors,
                includeArtMeshDisplayInfo,
                targetFormat,
                includeModelJson,
                includePhysicsJson);
    }

    private static EditorSceneExportScope parseSceneScope(Object raw, EditorSceneExportScope defaultScope) {
        if (raw == null) {
            return defaultScope;
        }
        if (raw instanceof String modeText) {
            var mode = EditorSceneExportScope.SelectionMode.valueOf(modeText);
            return switch (mode) {
                case ACTIVE_SCENE -> EditorSceneExportScope.activeScene();
                case EXPORT_FLAGGED_SCENES -> EditorSceneExportScope.exportFlaggedScenes();
                case EXPLICIT_SCENES ->
                    throw new IllegalArgumentException(
                            "sceneScope EXPLICIT_SCENES requires an object with non-empty sceneIdentifiers");
            };
        }
        if (raw instanceof Map<?, ?> map) {
            Object rawMode = map.get("mode");
            if (!(rawMode instanceof String modeText)) {
                throw new IllegalArgumentException("sceneScope.mode must be a string");
            }
            var mode = EditorSceneExportScope.SelectionMode.valueOf(modeText);
            List<String> identifiers = List.of();
            if (map.containsKey("sceneIdentifiers") && map.get("sceneIdentifiers") != null) {
                Object rawIds = map.get("sceneIdentifiers");
                if (!(rawIds instanceof List<?> list)) {
                    throw new IllegalArgumentException("sceneScope.sceneIdentifiers must be a list of strings");
                }
                List<String> parsed = new ArrayList<>(list.size());
                for (Object item : list) {
                    if (!(item instanceof String text)) {
                        throw new IllegalArgumentException("sceneScope.sceneIdentifiers entries must be strings");
                    }
                    parsed.add(text);
                }
                identifiers = List.copyOf(parsed);
            }
            return new EditorSceneExportScope(mode, identifiers);
        }
        throw new IllegalArgumentException("sceneScope must be a string mode name or object");
    }

    private static EditorModelTrackTarget parseTrackTarget(Map<String, Object> raw) {
        boolean hasIndex = raw.containsKey("trackIndex");
        boolean hasId = raw.containsKey("trackId");
        if (hasIndex && hasId) {
            throw new IllegalArgumentException("specify at most one of trackIndex or trackId");
        }
        if (hasIndex) {
            return EditorModelTrackTarget.byIndex(((Number) raw.get("trackIndex")).intValue());
        }
        if (hasId) {
            return EditorModelTrackTarget.byId((String) raw.get("trackId"));
        }
        return EditorModelTrackTarget.first();
    }

    private static boolean booleanArg(Map<String, Object> map, String key, boolean defaultValue) {
        return map.containsKey(key) ? (Boolean) map.get(key) : defaultValue;
    }

    private static <E extends Enum<E>> E enumArg(
            Map<String, Object> map, String key, Class<E> enumType, E defaultValue) {
        if (!map.containsKey(key) || map.get(key) == null) {
            return defaultValue;
        }
        Object raw = map.get(key);
        if (!(raw instanceof String text)) {
            throw new IllegalArgumentException(key + " must be a string enum name");
        }
        try {
            return Enum.valueOf(enumType, text);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException(
                    "Invalid " + key + " value '" + text + "'; expected one of "
                            + Arrays.toString(enumType.getEnumConstants()),
                    invalid);
        }
    }

    private static float floatArg(Map<String, Object> map, String key, float defaultValue) {
        return map.containsKey(key) ? ((Number) map.get(key)).floatValue() : defaultValue;
    }

    private static double doubleArg(Map<String, Object> map, String key, double defaultValue) {
        return map.containsKey(key) ? ((Number) map.get(key)).doubleValue() : defaultValue;
    }

    private static List<String> stringListArg(Map<String, Object> map, String key) {
        Object raw = map.get(key);
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException(key + " must be a list of strings");
        }
        List<String> result = new ArrayList<>(list.size());
        for (Object item : list) {
            if (!(item instanceof String text)) {
                throw new IllegalArgumentException(key + " entries must be strings");
            }
            result.add(text);
        }
        return List.copyOf(result);
    }

    static Optional<Color> parseOptionalBackgroundColor(final Map<String, Object> args) {
        if (!args.containsKey("backgroundColor") || args.get("backgroundColor") == null) {
            return Optional.empty();
        }
        return Optional.of(parseBackgroundColor(args.get("backgroundColor")));
    }

    private static Color parseBackgroundColor(final Object raw) {
        if (raw instanceof String text) {
            return parseHexColor(text);
        }
        if (raw instanceof Map<?, ?> map) {
            for (Object key : map.keySet()) {
                if (!(key instanceof String name)
                        || (!name.equals("red")
                                && !name.equals("green")
                                && !name.equals("blue")
                                && !name.equals("alpha"))) {
                    throw new IllegalArgumentException("backgroundColor contains unsupported key: " + key);
                }
            }
            float red = requiredUnitChannel(map, "red");
            float green = requiredUnitChannel(map, "green");
            float blue = requiredUnitChannel(map, "blue");
            float alpha =
                    map.containsKey("alpha") && map.get("alpha") != null ? requiredUnitChannel(map, "alpha") : 1.0f;
            return new Color(red, green, blue, alpha);
        }
        throw new IllegalArgumentException(
                "backgroundColor must be a #RRGGBB/#RRGGBBAA hex string or {red, green, blue, alpha?} object");
    }

    private static Color parseHexColor(final String raw) {
        String trimmed = raw.trim();
        if (!trimmed.startsWith("#")) {
            throw new IllegalArgumentException("backgroundColor hex string must start with '#'");
        }
        String digits = trimmed.substring(1);
        if (digits.length() != 6 && digits.length() != 8) {
            throw new IllegalArgumentException("backgroundColor hex string must be #RRGGBB or #RRGGBBAA");
        }
        float red = parseHexByte(digits, 0) / 255.0f;
        float green = parseHexByte(digits, 2) / 255.0f;
        float blue = parseHexByte(digits, 4) / 255.0f;
        float alpha = digits.length() == 8 ? parseHexByte(digits, 6) / 255.0f : 1.0f;
        return new Color(red, green, blue, alpha);
    }

    private static int parseHexByte(final String digits, final int offset) {
        int hi = Character.digit(digits.charAt(offset), 16);
        int lo = Character.digit(digits.charAt(offset + 1), 16);
        if (hi < 0 || lo < 0) {
            throw new IllegalArgumentException("backgroundColor contains invalid hexadecimal digit");
        }
        return (hi << 4) | lo;
    }

    private static float requiredUnitChannel(final Map<?, ?> map, final String key) {
        Object value = map.get(key);
        if (!(value instanceof Number number)) {
            throw new IllegalArgumentException("backgroundColor." + key + " must be a number in [0, 1]");
        }
        float channel = number.floatValue();
        if (!Float.isFinite(channel) || channel < 0.0f || channel > 1.0f) {
            throw new IllegalArgumentException("backgroundColor." + key + " must be between 0 and 1");
        }
        return channel;
    }
}
