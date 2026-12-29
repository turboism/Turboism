package dev.turboism.plugin.mcp.domain.animation;

import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsSimulatorTools.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;

import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.CursorAxis;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.CursorTrackingBinding;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.FadeType;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.NormalizationRange;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PendulumPresetVertex;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PlaybackAction;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PlaylistCatalog;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PlaylistItemEntry;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PlaylistMutationAction;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PlaylistMutationRequest;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PresetCatalog;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PresetEntry;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PresetKind;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PreviewMode;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.RandomPoseCatalog;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.RandomPoseGroupEntry;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.RandomPoseParameterEntry;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.RandomPosePresetEntry;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.RandomPoseUpdateRequest;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.ReleaseResponseMetric;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.SceneGroupBlendMode;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.SceneGroupItemEntry;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.SimulatedOutputMetric;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.SimulatorTab;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.SimulatorWindowState;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.TransientChannelMetric;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.WindowControlRequest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Request parsers and JSON projections for {@link McpPhysicsSimulatorTools}.
 */
final class McpPhysicsSimulatorCodec {

    private McpPhysicsSimulatorCodec() {}

    static WindowControlRequest windowRequest(final Map<String, Object> args) {
        return new WindowControlRequest(
                McpPhysicsDomain.optionalBoolean(args, ARG_PHYSICS_ENABLED),
                McpPhysicsDomain.optionalBoolean(args, ARG_CURSOR_TRACKING_ENABLED),
                McpPhysicsDomain.optionalBoolean(args, ARG_AUTO_BLINK_ENABLED),
                McpPhysicsDomain.optionalBoolean(args, ARG_BREATH_ENABLED),
                McpPhysicsDomain.optionalBoolean(args, ARG_HIT_AREA_VISIBLE),
                McpPhysicsDomain.optionalBoolean(args, ARG_PHYSICS_LOG_ENABLED),
                McpPhysicsDomain.optionalBoolean(args, ARG_ANGLE_INTERPOLATION_ENABLED),
                McpPhysicsDomain.optionalBoolean(args, ARG_AUTO_UPDATE_MAX_OUTPUT),
                optionalTab(args.get(ARG_ACTIVE_TAB)),
                McpPhysicsDomain.optionalText(args, ARG_SELECTED_GROUP_ID, McpPhysicsDomain.MAX_ID_LENGTH, null),
                McpPhysicsDomain.optionalInt(
                        args, ARG_CALCULATION_FPS, McpPhysicsDomain.MIN_FPS, McpPhysicsDomain.MAX_FPS),
                optionalPreviewMode(args.get(ARG_PREVIEW_MODE)),
                optionalPlaybackAction(args.get(ARG_PLAYBACK_ACTION)),
                McpPhysicsDomain.optionalBoolean(args, ARG_LOOP_ENABLED),
                McpPhysicsDomain.optionalBoolean(args, ARG_SHUFFLE_ENABLED),
                optionalFadeType(args.get(ARG_FADE_TYPE)),
                McpPhysicsDomain.optionalInt(args, ARG_FADE_DURATION_MS, MIN_FADE_DURATION_MS, MAX_FADE_DURATION_MS),
                McpPhysicsDomain.optionalInt(args, ARG_INTERVAL_MS, MIN_INTERVAL_MS, MAX_INTERVAL_MS),
                McpPhysicsDomain.optionalText(args, ARG_SELECTED_PLAYLIST_ID, McpPhysicsDomain.MAX_ID_LENGTH, null),
                McpPhysicsDomain.optionalText(args, ARG_SELECTED_SCENE_ITEM, McpPhysicsDomain.MAX_ID_LENGTH, null),
                McpPhysicsDomain.flag(args, ARG_TRIGGER_RANDOM_POSE),
                McpPhysicsDomain.flag(args, ARG_RESET_PARAMETERS),
                McpPhysicsDomain.flag(args, ARG_UNDO),
                McpPhysicsDomain.flag(args, ARG_REDO),
                McpPhysicsDomain.flag(args, ARG_COPY_OUTPUT_ROWS),
                McpPhysicsDomain.flag(args, ARG_PASTE_OUTPUT_ROWS));
    }

    static PlaylistMutationRequest playlistMutation(final Map<String, Object> args) {
        if (args.get(ARG_MUTATION) == null) {
            throw new IllegalArgumentException("playlists_manage requires a mutation");
        }
        final Integer itemIndex = McpPhysicsDomain.optionalInt(args, ARG_ITEM_INDEX, MIN_ITEM_INDEX, MAX_ITEM_INDEX);
        final Integer targetIndex =
                McpPhysicsDomain.optionalInt(args, ARG_TARGET_INDEX, MIN_ITEM_INDEX, MAX_ITEM_INDEX);
        final Float weight = args.containsKey(ARG_WEIGHT) && args.get(ARG_WEIGHT) != null
                ? Float.valueOf(McpPhysicsDomain.optionalFloat(args, ARG_WEIGHT, 1.0F))
                : null;
        return new PlaylistMutationRequest(
                parseMutation(args.get(ARG_MUTATION)),
                McpPhysicsDomain.optionalText(args, ARG_TARGET_ID, McpPhysicsDomain.MAX_ID_LENGTH, null),
                McpPhysicsDomain.optionalText(args, ARG_NAME, McpPhysicsDomain.MAX_ID_LENGTH, null),
                McpPhysicsDomain.optionalText(args, ARG_NEW_NAME, McpPhysicsDomain.MAX_ID_LENGTH, null),
                McpPhysicsDomain.optionalText(args, ARG_ITEM_ID, McpPhysicsDomain.MAX_ID_LENGTH, null),
                itemIndex == null ? MIN_ITEM_INDEX : itemIndex,
                optionalBlendMode(args.get(ARG_BLEND_MODE)),
                weight,
                targetIndex == null ? MIN_ITEM_INDEX : targetIndex);
    }

    static RandomPoseUpdateRequest randomPoseUpdate(final Map<String, Object> args) {
        final Integer currentIndex =
                McpPhysicsDomain.optionalInt(args, ARG_CURRENT_INDEX, 0, MAX_RANDOM_POSE_PRESET_INDEX);
        final Integer presetIndex =
                McpPhysicsDomain.optionalInt(args, ARG_PRESET_INDEX, 0, MAX_RANDOM_POSE_PRESET_INDEX);
        final List<RandomPoseParameterEntry> parameters = parseRandomPoseParameters(args.get(ARG_PARAMETERS));
        final List<RandomPoseGroupEntry> groups = parseRandomPoseGroups(args.get(ARG_GROUPS));
        return new RandomPoseUpdateRequest(currentIndex, presetIndex, parameters, groups);
    }

    static Map<String, Object> windowPayload(final String action, final SimulatorWindowState state) {
        return linked(entry("ok", true), entry(OUT_ACTION, action), entry("windowState", windowState(state)));
    }

    static Map<String, Object> cursorPayload(final String action, final List<CursorTrackingBinding> bindings) {
        return linked(
                entry("ok", true),
                entry(OUT_AVAILABLE, true),
                entry(OUT_ACTION, action),
                entry("bindings", cursorBindings(bindings)));
    }

    static Map<String, Object> playlistPayload(final String action, final PlaylistCatalog catalog) {
        return linked(entry("ok", true), entry(OUT_ACTION, action), entry(OUT_PLAYLISTS, playlists(catalog)));
    }

    static Map<String, Object> randomPosePayload(final String action, final RandomPoseCatalog catalog) {
        return linked(entry("ok", true), entry(OUT_ACTION, action), entry("randomPose", randomPose(catalog)));
    }

    static Map<String, Object> catalog(final PresetCatalog catalog) {
        return linked(
                entry(OUT_AVAILABLE, catalog.available()),
                entry(
                        "inputPresets",
                        catalog.inputPresets().stream()
                                .map(McpPhysicsSimulatorCodec::presetMap)
                                .toList()),
                entry(
                        "pendulumPresets",
                        catalog.pendulumPresets().stream()
                                .map(McpPhysicsSimulatorCodec::presetMap)
                                .toList()));
    }

    static Map<String, Object> catalogPayload(final String action, final PresetCatalog catalog) {
        final Map<String, Object> output = new LinkedHashMap<>();
        output.put("ok", true);
        output.put(OUT_ACTION, action);
        output.putAll(catalog(catalog));
        return output;
    }

    static Map<String, Object> presetMap(final PresetEntry preset) {
        return linked(
                entry("key", preset.key()),
                entry("name", preset.name()),
                entry("displayName", preset.displayName()),
                entry("aliasName", preset.aliasName()),
                entry("kind", wireName(preset.kind())),
                entry("builtIn", preset.builtIn()),
                entry("positionNormalization", rangeMap(preset.positionNormalization())),
                entry("angleNormalization", rangeMap(preset.angleNormalization())),
                entry(
                        "inputs",
                        preset.inputs().stream()
                                .map(input -> (Map<String, Object>) linked(
                                        entry("parameterId", input.parameterId()),
                                        entry("type", input.type()),
                                        entry("weight", (double) input.weight()),
                                        entry("reverse", input.reverse())))
                                .toList()),
                entry(
                        "vertices",
                        preset.vertices().stream()
                                .map(vertex -> (Map<String, Object>) linked(
                                        entry("index", vertex.index()),
                                        entry("x", (double) vertex.x()),
                                        entry("y", (double) vertex.y()),
                                        entry("mobility", (double) vertex.mobility()),
                                        entry("delay", (double) vertex.delay()),
                                        entry("acceleration", (double) vertex.acceleration()),
                                        entry("length", (double) vertex.length())))
                                .toList()));
    }

    private static Map<String, Object> rangeMap(final NormalizationRange range) {
        if (range == null) {
            return null;
        }
        return linked(
                entry("min", (double) range.min()),
                entry("default", (double) range.defaultValue()),
                entry("max", (double) range.max()));
    }

    static Map<String, Object> windowState(final SimulatorWindowState state) {
        return linked(
                entry(OUT_AVAILABLE, state.available()),
                entry("open", state.open()),
                entry("activeTab", wireName(state.activeTab())),
                entry("selectedGroupId", state.selectedGroupId()),
                entry("physicsEnabled", state.physicsEnabled()),
                entry("cursorTrackingEnabled", state.cursorTrackingEnabled()),
                entry("autoBlinkEnabled", state.autoBlinkEnabled()),
                entry("breathEnabled", state.breathEnabled()),
                entry("hitAreaVisible", state.hitAreaVisible()),
                entry("physicsLogEnabled", state.physicsLogEnabled()),
                entry("angleInterpolationEnabled", state.angleInterpolationEnabled()),
                entry("autoUpdateMaxOutput", state.autoUpdateMaxOutput()),
                entry("calculationFps", state.calculationFps()),
                entry("previewZoom", (double) state.previewZoom()),
                entry("previewMode", wireName(state.previewMode())),
                entry("playing", state.playing()),
                entry("loopEnabled", state.loopEnabled()),
                entry("shuffleEnabled", state.shuffleEnabled()),
                entry("fadeType", wireName(state.fadeType())),
                entry("fadeDurationMs", state.fadeDurationMs()),
                entry("intervalMs", state.intervalMs()),
                entry("selectedPlaylistId", state.selectedPlaylistId()),
                entry("selectedSceneItem", state.selectedSceneItem()));
    }

    static Map<String, Object> playlists(final PlaylistCatalog catalog) {
        return linked(
                entry(OUT_AVAILABLE, catalog.available()),
                entry("animationLinked", catalog.animationLinked()),
                entry("selectedPlaylistId", catalog.selectedPlaylistId()),
                entry("selectedSceneGroupId", catalog.selectedSceneGroupId()),
                entry(
                        "playlists",
                        catalog.playlists().stream()
                                .map(playlist -> (Map<String, Object>) linked(
                                        entry("id", playlist.id()),
                                        entry("name", playlist.name()),
                                        entry("items", items(playlist.items()))))
                                .toList()),
                entry(
                        "sceneGroups",
                        catalog.sceneGroups().stream()
                                .map(group -> (Map<String, Object>) linked(
                                        entry("id", group.id()),
                                        entry("name", group.name()),
                                        entry("items", items(group.items())),
                                        entry("blendItems", blendItems(group.blendItems()))))
                                .toList()));
    }

    private static List<Map<String, Object>> blendItems(final List<SceneGroupItemEntry> items) {
        return items.stream()
                .map(item -> (Map<String, Object>) linked(
                        entry("sceneId", item.sceneId()),
                        entry("sceneName", item.sceneName()),
                        entry("blendMode", wireName(item.blendMode())),
                        entry("weight", (double) item.weight()),
                        entry("durationSeconds", (double) item.durationSeconds())))
                .toList();
    }

    static Map<String, Object> randomPose(final RandomPoseCatalog catalog) {
        return linked(
                entry(OUT_AVAILABLE, catalog.available()),
                entry("currentIndex", catalog.currentIndex()),
                entry(
                        "presets",
                        catalog.presets().stream()
                                .map(McpPhysicsSimulatorCodec::randomPosePreset)
                                .toList()));
    }

    private static Map<String, Object> randomPosePreset(final RandomPosePresetEntry preset) {
        return linked(
                entry("index", preset.index()),
                entry("scrollPosition", preset.scrollPosition()),
                entry(
                        "parameters",
                        preset.parameters().stream()
                                .map(p -> (Map<String, Object>)
                                        linked(entry("parameterId", p.parameterId()), entry("enabled", p.enabled())))
                                .toList()),
                entry(
                        "groups",
                        preset.groups().stream()
                                .map(g -> (Map<String, Object>)
                                        linked(entry("groupId", g.groupId()), entry("expanded", g.expanded())))
                                .toList()));
    }

    private static List<Map<String, Object>> items(final List<PlaylistItemEntry> items) {
        return items.stream()
                .map(item -> (Map<String, Object>) linked(
                        entry("id", item.id()),
                        entry("name", item.name()),
                        entry("kind", item.kind()),
                        entry("durationSeconds", (double) item.durationSeconds())))
                .toList();
    }

    static List<Map<String, Object>> cursorBindings(final List<CursorTrackingBinding> bindings) {
        return bindings.stream()
                .map(binding -> (Map<String, Object>) linked(
                        entry("parameterId", binding.parameterId()),
                        entry("axis", wireName(binding.axis())),
                        entry("weight", (double) binding.weight())))
                .toList();
    }

    static List<Map<String, Object>> simulatedOutputs(final List<SimulatedOutputMetric> outputs) {
        return outputs.stream()
                .map(output -> (Map<String, Object>) linked(
                        entry("groupId", output.groupId()),
                        entry("parameterId", output.parameterId()),
                        entry("vertexIndex", output.vertexIndex()),
                        entry("type", output.type()),
                        entry("weight", (double) output.weight()),
                        entry("scale", (double) output.scale()),
                        entry("peakNegative", (double) output.peakNegative()),
                        entry("peakPositive", (double) output.peakPositive()),
                        entry("maxOutputPercent", (double) output.maxOutputPercent())))
                .toList();
    }

    static List<String> parseScenarios(final Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list) || list.size() > MAX_SCENARIOS) {
            throw new IllegalArgumentException("scenarios must be a list of at most " + MAX_SCENARIOS + " names");
        }
        final List<String> out = new ArrayList<>(list.size());
        for (Object item : list) {
            out.add(McpDomainSupport.text(item, McpPhysicsDomain.MAX_ID_LENGTH));
        }
        return List.copyOf(out);
    }

    static List<Map<String, Object>> transientChannels(final List<TransientChannelMetric> channels) {
        return channels.stream()
                .map(channel -> {
                    final Map<String, Object> row = linked(
                            entry("scenario", channel.scenario()),
                            entry("groupId", channel.groupId()),
                            entry("parameterId", channel.parameterId()),
                            entry("vertexIndex", channel.vertexIndex()),
                            entry("type", channel.type()),
                            entry("weight", (double) channel.weight()),
                            entry("scale", (double) channel.scale()),
                            entry("peakNegative", (double) channel.peakNegative()),
                            entry("peakPositive", (double) channel.peakPositive()),
                            entry("peakRatio", (double) channel.peakRatio()),
                            entry("saturationTimeRatio", (double) channel.saturationTimeRatio()),
                            entry("residualAfter2sStop", (double) channel.residualAfter2sStop()),
                            entry("settleSeconds", (double) channel.settleSeconds()),
                            entry("lastSecondSpan", (double) channel.lastSecondSpan()),
                            entry("saturationPassed", channel.saturationPassed()),
                            entry("residualPassed", channel.residualPassed()));
                    if (!channel.sampledTrace().isEmpty()) {
                        row.put(
                                "sampledTrace",
                                channel.sampledTrace().stream()
                                        .map(Float::doubleValue)
                                        .toList());
                    }
                    return row;
                })
                .toList();
    }

    static List<Map<String, Object>> releaseResponses(final List<ReleaseResponseMetric> responses) {
        return responses.stream()
                .map(metric -> {
                    final Map<String, Object> row = linked(
                            entry("scenario", metric.scenario()),
                            entry("rampFrames", metric.rampFrames()),
                            entry("groupId", metric.groupId()),
                            entry("inputParameterId", metric.inputParameterId()),
                            entry("maxRootStep", (double) metric.maxRootStep()),
                            entry("maxTipStep", (double) metric.maxTipStep()),
                            entry("mirroredTipSpan", (double) metric.mirroredTipSpan()),
                            entry("halfMirrorError", (double) metric.halfMirrorError()),
                            entry("lastSecondSpan", (double) metric.lastSecondSpan()),
                            entry("settleSeconds", (double) metric.settleSeconds()));
                    if (!metric.sampledPositiveTrace().isEmpty()) {
                        row.put(
                                "sampledPositiveTrace",
                                metric.sampledPositiveTrace().stream()
                                        .map(Float::doubleValue)
                                        .toList());
                    }
                    if (!metric.sampledNegativeTrace().isEmpty()) {
                        row.put(
                                "sampledNegativeTrace",
                                metric.sampledNegativeTrace().stream()
                                        .map(Float::doubleValue)
                                        .toList());
                    }
                    return row;
                })
                .toList();
    }

    /**
     * Parses moving pendulum segments for a preset definition.
     *
     * <p>Cubism stores only moving segments (index 1 and higher) inside pendulum presets, so every
     * authored item must resolve to a positive segment length without zeroing the first entry.</p>
     */
    static List<PendulumPresetVertex> parsePresetVertices(final Object raw) {
        if (!(raw instanceof List<?> list)
                || list.size() < MIN_PRESET_VERTICES
                || list.size() > McpPhysicsDomain.MAX_VERTICES) {
            throw new IllegalArgumentException("vertices must contain " + MIN_PRESET_VERTICES + ".."
                    + McpPhysicsDomain.MAX_VERTICES + " moving pendulum segments");
        }
        final List<PendulumPresetVertex> out = new ArrayList<>(list.size());
        float previousRawX = McpPhysicsDomain.DEFAULT_ZERO;
        float previousRawY = McpPhysicsDomain.DEFAULT_ZERO;
        float previousY = McpPhysicsDomain.DEFAULT_ZERO;
        for (int position = 0; position < list.size(); position++) {
            final Map<String, Object> map = McpPhysicsDomain.mapOf(list.get(position), "vertex");
            final Integer explicitIndex =
                    McpPhysicsDomain.optionalInt(map, "index", MIN_PRESET_VERTICES, McpPhysicsDomain.MAX_VERTICES);
            final int segmentIndex = explicitIndex == null ? position + 1 : explicitIndex;
            final float rawX = McpPhysicsDomain.optionalFloat(map, "x", McpPhysicsDomain.DEFAULT_ZERO);
            final boolean hasY = map.containsKey("y") && map.get("y") != null;
            final float rawY = hasY ? McpPhysicsDomain.optionalFloat(map, "y", previousRawY) : previousRawY;
            float length = McpPhysicsDomain.optionalFloat(
                    map, "length", McpPhysicsDomain.optionalFloat(map, "radius", McpPhysicsDomain.DEFAULT_ZERO));
            if (length <= MIN_PRESET_SEGMENT_LENGTH) {
                final float derived = (float) Math.hypot(rawX - previousRawX, rawY - previousRawY);
                if (derived > MIN_PRESET_SEGMENT_LENGTH) {
                    length = derived;
                } else {
                    throw new IllegalArgumentException("Preset pendulum segment " + segmentIndex
                            + " requires length > 0; set length, radius, or non-zero (x, y) deltas.");
                }
            }
            final float y = hasY ? rawY : previousY + length;
            out.add(new PendulumPresetVertex(
                    segmentIndex,
                    rawX,
                    y,
                    McpPhysicsDomain.optionalFloat(map, "mobility", McpPhysicsDomain.DEFAULT_MOBILITY),
                    McpPhysicsDomain.optionalFloat(map, "delay", McpPhysicsDomain.DEFAULT_DELAY),
                    McpPhysicsDomain.optionalFloat(map, "acceleration", McpPhysicsDomain.DEFAULT_ACCELERATION),
                    length));
            previousRawX = rawX;
            previousRawY = rawY;
            previousY = y;
        }
        return List.copyOf(out);
    }

    static List<CursorTrackingBinding> parseCursorBindings(final Object raw) {
        if (!(raw instanceof List<?> list) || list.size() > MAX_CURSOR_BINDINGS) {
            throw new IllegalArgumentException(
                    "bindings must be a list of at most " + MAX_CURSOR_BINDINGS + " cursor bindings");
        }
        final List<CursorTrackingBinding> out = new ArrayList<>(list.size());
        for (Object item : list) {
            final Map<String, Object> map = McpPhysicsDomain.mapOf(item, "binding");
            out.add(new CursorTrackingBinding(
                    McpPhysicsDomain.requiredText(map, "parameterId", McpPhysicsDomain.MAX_ID_LENGTH),
                    parseAxis(map.get("axis")),
                    McpPhysicsDomain.optionalFloat(map, "weight", DEFAULT_CURSOR_WEIGHT)));
        }
        return List.copyOf(out);
    }

    static PresetEntry findPreset(final PresetCatalog catalog, final PresetKind kind, final String name) {
        final String wanted = name.toLowerCase(Locale.ROOT);
        final List<PresetEntry> candidates = new ArrayList<>();
        if (kind == null || kind == PresetKind.INPUT) {
            candidates.addAll(catalog.inputPresets());
        }
        if (kind == null || kind == PresetKind.PHYSICS_MODEL) {
            candidates.addAll(catalog.pendulumPresets());
        }
        for (PresetEntry preset : candidates) {
            if (McpPhysicsDomain.PresetLookup.matchesPreset(preset, wanted)) {
                return preset;
            }
        }
        return null;
    }

    static PresetKind parseKind(final Object raw) {
        if (raw == null) {
            throw new IllegalArgumentException("kind is required (input or physics_model)");
        }
        final String text =
                McpDomainSupport.text(raw, McpPhysicsDomain.MAX_ID_LENGTH).toLowerCase(Locale.ROOT);
        return switch (text) {
            case KIND_INPUT -> PresetKind.INPUT;
            case KIND_PHYSICS_MODEL, KIND_PENDULUM -> PresetKind.PHYSICS_MODEL;
            default -> throw new IllegalArgumentException("kind must be input or physics_model");
        };
    }

    static PresetKind optionalKind(final Object raw) {
        return raw == null ? null : parseKind(raw);
    }

    private static CursorAxis parseAxis(final Object raw) {
        if (raw == null) {
            return CursorAxis.NONE;
        }
        final String text =
                McpDomainSupport.text(raw, McpPhysicsDomain.MAX_ID_LENGTH).toLowerCase(Locale.ROOT);
        return switch (text) {
            case AXIS_X -> CursorAxis.X;
            case AXIS_Y -> CursorAxis.Y;
            case AXIS_X_REVERSED -> CursorAxis.X_REVERSED;
            case AXIS_Y_REVERSED -> CursorAxis.Y_REVERSED;
            case AXIS_NONE -> CursorAxis.NONE;
            default -> throw new IllegalArgumentException("axis must be x, y, x_reversed, y_reversed, or none");
        };
    }

    private static SimulatorTab optionalTab(final Object raw) {
        if (raw == null) {
            return null;
        }
        final String text =
                McpDomainSupport.text(raw, McpPhysicsDomain.MAX_ID_LENGTH).toLowerCase(Locale.ROOT);
        return switch (text) {
            case TAB_PHYSICS -> SimulatorTab.PHYSICS;
            case TAB_PLAYLIST -> SimulatorTab.PLAYLIST;
            default -> throw new IllegalArgumentException("activeTab must be physics or playlist");
        };
    }

    private static PreviewMode optionalPreviewMode(final Object raw) {
        if (raw == null) {
            return null;
        }
        final String text =
                McpDomainSupport.text(raw, McpPhysicsDomain.MAX_ID_LENGTH).toLowerCase(Locale.ROOT);
        return switch (text) {
            case PREVIEW_MODE_A -> PreviewMode.MODE_A;
            case PREVIEW_MODE_B -> PreviewMode.MODE_B;
            case PREVIEW_MODE_POSE -> PreviewMode.POSE_ADJUST;
            default -> throw new IllegalArgumentException("previewMode must be mode_a, mode_b, or pose_adjust");
        };
    }

    private static PlaybackAction optionalPlaybackAction(final Object raw) {
        if (raw == null) {
            return null;
        }
        final String text =
                McpDomainSupport.text(raw, McpPhysicsDomain.MAX_ID_LENGTH).toLowerCase(Locale.ROOT);
        return switch (text) {
            case PLAYBACK_NONE -> PlaybackAction.NONE;
            case PLAYBACK_PLAY -> PlaybackAction.PLAY;
            case PLAYBACK_STOP -> PlaybackAction.STOP;
            case PLAYBACK_TOGGLE -> PlaybackAction.TOGGLE_PLAY;
            case PLAYBACK_NEXT -> PlaybackAction.NEXT;
            default ->
                throw new IllegalArgumentException("playbackAction must be none, play, stop, toggle_play, or next");
        };
    }

    private static FadeType optionalFadeType(final Object raw) {
        if (raw == null) {
            return null;
        }
        final String text =
                McpDomainSupport.text(raw, McpPhysicsDomain.MAX_ID_LENGTH).toLowerCase(Locale.ROOT);
        return switch (text) {
            case FADE_NONE -> FadeType.NONE;
            case FADE_LINEAR -> FadeType.LINEAR;
            case FADE_EASE -> FadeType.EASE;
            default -> throw new IllegalArgumentException("fadeType must be none, linear, or ease");
        };
    }

    private static List<RandomPoseParameterEntry> parseRandomPoseParameters(final Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list) || list.size() > MAX_RANDOM_POSE_ENTRIES) {
            throw new IllegalArgumentException(
                    "parameters must be a list of at most " + MAX_RANDOM_POSE_ENTRIES + " entries");
        }
        final List<RandomPoseParameterEntry> out = new ArrayList<>(list.size());
        for (Object item : list) {
            final Map<String, Object> map = McpPhysicsDomain.mapOf(item, "parameter");
            out.add(new RandomPoseParameterEntry(
                    McpPhysicsDomain.requiredText(map, "parameterId", McpPhysicsDomain.MAX_ID_LENGTH),
                    McpPhysicsDomain.booleanArg(map, "enabled", true)));
        }
        return List.copyOf(out);
    }

    private static List<RandomPoseGroupEntry> parseRandomPoseGroups(final Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list) || list.size() > MAX_RANDOM_POSE_ENTRIES) {
            throw new IllegalArgumentException(
                    "groups must be a list of at most " + MAX_RANDOM_POSE_ENTRIES + " entries");
        }
        final List<RandomPoseGroupEntry> out = new ArrayList<>(list.size());
        for (Object item : list) {
            final Map<String, Object> map = McpPhysicsDomain.mapOf(item, "group");
            out.add(new RandomPoseGroupEntry(
                    McpPhysicsDomain.requiredText(map, "groupId", McpPhysicsDomain.MAX_ID_LENGTH),
                    McpPhysicsDomain.booleanArg(map, "expanded", false)));
        }
        return List.copyOf(out);
    }

    private static SceneGroupBlendMode optionalBlendMode(final Object raw) {
        if (raw == null) {
            return null;
        }
        final String text =
                McpDomainSupport.text(raw, McpPhysicsDomain.MAX_ID_LENGTH).toLowerCase(Locale.ROOT);
        return switch (text) {
            case BLEND_OVERWRITE -> SceneGroupBlendMode.OVERWRITE;
            case BLEND_ADDITIVE -> SceneGroupBlendMode.ADDITIVE;
            default -> throw new IllegalArgumentException("blendMode must be overwrite or additive");
        };
    }

    private static PlaylistMutationAction parseMutation(final Object raw) {
        final String text =
                McpDomainSupport.text(raw, McpPhysicsDomain.MAX_ID_LENGTH).toLowerCase(Locale.ROOT);
        return switch (text) {
            case MUTATION_CREATE_PLAYLIST -> PlaylistMutationAction.CREATE_PLAYLIST;
            case MUTATION_RENAME_PLAYLIST -> PlaylistMutationAction.RENAME_PLAYLIST;
            case MUTATION_DUPLICATE_PLAYLIST -> PlaylistMutationAction.DUPLICATE_PLAYLIST;
            case MUTATION_DELETE_PLAYLIST -> PlaylistMutationAction.DELETE_PLAYLIST;
            case MUTATION_SELECT_PLAYLIST -> PlaylistMutationAction.SELECT_PLAYLIST;
            case MUTATION_CREATE_SCENE_GROUP -> PlaylistMutationAction.CREATE_SCENE_GROUP;
            case MUTATION_RENAME_SCENE_GROUP -> PlaylistMutationAction.RENAME_SCENE_GROUP;
            case MUTATION_DUPLICATE_SCENE_GROUP -> PlaylistMutationAction.DUPLICATE_SCENE_GROUP;
            case MUTATION_DELETE_SCENE_GROUP -> PlaylistMutationAction.DELETE_SCENE_GROUP;
            case MUTATION_SELECT_SCENE_GROUP -> PlaylistMutationAction.SELECT_SCENE_GROUP;
            case MUTATION_ADD_PLAYLIST_ITEM -> PlaylistMutationAction.ADD_PLAYLIST_ITEM;
            case MUTATION_REMOVE_PLAYLIST_ITEM -> PlaylistMutationAction.REMOVE_PLAYLIST_ITEM;
            case MUTATION_REORDER_PLAYLIST_ITEM -> PlaylistMutationAction.REORDER_PLAYLIST_ITEM;
            case MUTATION_ADD_SCENE_GROUP_ITEM -> PlaylistMutationAction.ADD_SCENE_GROUP_ITEM;
            case MUTATION_UPDATE_SCENE_GROUP_ITEM -> PlaylistMutationAction.UPDATE_SCENE_GROUP_ITEM;
            case MUTATION_REMOVE_SCENE_GROUP_ITEM -> PlaylistMutationAction.REMOVE_SCENE_GROUP_ITEM;
            case MUTATION_REORDER_SCENE_GROUP_ITEM -> PlaylistMutationAction.REORDER_SCENE_GROUP_ITEM;
            default -> throw new IllegalArgumentException("mutation must be one of " + PLAYLIST_MUTATIONS);
        };
    }

    static String wireName(final Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }
}
