package dev.turboism.plugin.mcp;

import dev.turboism.sdk.cubism.CubismEditorApiUnavailableException;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.permission.CubismPermissionException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * MCP tool domain exposing animation document reads, implemented scene/keyframe/Bezier-handle writes,
 * playback control, and two-phase evaluated curve baking.
 */
final class McpAnimationDomain {

    static final String READ = "turboism.animation.read";
    static final String SCENE_WRITE = "turboism.animation.scene.write";
    static final String KEYFRAME_WRITE = "turboism.animation.keyframe.write";
    static final String PLAYBACK = "turboism.animation.playback";
    static final String BAKE = "turboism.animation.bake";

    private static final int MAX_RESULTS_PER_SESSION = 128;

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;
    private final Map<ResultKey, StoredResult> results = new HashMap<>();

    McpAnimationDomain(final CubismFacade cubism, final McpExecutionBridge execution) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.execution = Objects.requireNonNull(execution, "execution");
    }

    McpToolCatalog tools() {
        final List<String> readAndPlaybackVersions =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        final List<String> writeVersions =
                ReviewedVersions.since("5.2.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        McpAnimationSchemas.readDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-timeline.read",
                                readAndPlaybackVersions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "animation_timeline_read",
                                        McpOperationEffect.READ,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        readAndPlaybackVersions,
                                        "Reads animation scenes, tracks, attributes, keyframes, and Bezier handles."))),
                        execution,
                        this::read),
                McpRegisteredTool.typed(
                        McpAnimationSchemas.sceneWriteDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-timeline.write",
                                writeVersions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "animation_scene_write",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                false,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                writeVersions,
                                                "Mutates animation scene lifecycle, scene properties, and track hierarchy/properties inside the scene's native Undo envelope."))),
                        execution,
                        this::sceneWrite),
                McpRegisteredTool.typed(
                        McpAnimationSchemas.keyframeWriteDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-timeline.write",
                                writeVersions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "animation_keyframe_write",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                false,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                writeVersions,
                                                "Mutates animation keyframes, curve types, Bezier handles, and attribute flags inside the scene's native Undo envelope."))),
                        execution,
                        this::keyframeWrite),
                McpRegisteredTool.typed(
                        McpAnimationSchemas.playbackDefinition(),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-playback",
                                readAndPlaybackVersions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "animation_playback_control",
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        readAndPlaybackVersions,
                                        "Reads/seeks scene playhead frame and activates animation scenes."))),
                        execution,
                        this::playback),
                McpRegisteredTool.typed(
                        McpAnimationSchemas.bakeDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.physics.bake",
                                readAndPlaybackVersions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "animation_curve_bake",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                false,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                writeVersions,
                                                "Two-phase evaluated curve baking: samples across frame range, restores playhead, writes in one Undo step."),
                                        McpVersionSupport.OperationSupport.available(
                                                "animation_physics_bake",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                false,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                readAndPlaybackVersions,
                                                "Non-dialog native physics-to-animation baking across all or filtered physics groups/outputs with two-loop settle pass, optimal Bezier curve fitting, ParamBreath exclusion, optional _COPY scene backup, and single native Undo step."))),
                        execution,
                        this::bake)));
    }

    synchronized void dropSession(final String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            return;
        }
        results.keySet().removeIf(key -> key.session().equals(sessionId));
    }

    private Map<String, Object> read(final Map<String, Object> args) {
        try {
            final AnimationDocument document = requireAnimationDocument();
            final String sceneGuid = optionalText(args.get("sceneGuid"));
            final boolean includeKeyframes = !Boolean.FALSE.equals(args.get("includeKeyframes"));
            final List<Map<String, Object>> scenes = new ArrayList<>();
            for (AnimationScene scene : document.scenes()) {
                if (sceneGuid != null && !sceneGuid.equals(scene.guid())) {
                    continue;
                }
                scenes.add(projectScene(scene, includeKeyframes));
            }
            if (sceneGuid != null && scenes.isEmpty()) {
                return error("NOT_FOUND");
            }
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("animationName", document.animationName());
            out.put("sceneCount", document.sceneCount());
            out.put("currentSceneName", document.currentSceneName().orElse(null));
            out.put("sceneNames", document.sceneNames());
            out.put("scenes", scenes);
            return McpWriteResults.envelope(out);
        } catch (RuntimeException failure) {
            return error(errorCode(failure));
        }
    }

    private Map<String, Object> sceneWrite(final Map<String, Object> args) {
        return idempotentWrite(SCENE_WRITE, args, () -> {
            final AnimationDocument document = requireAnimationDocument();
            final String action = requireText(args.get("action"), "action");
            String createdGuid = null;
            switch (action) {
                case "rename" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .rename(requireText(args.get("name"), "name"));
                case "activate" ->
                    resolveScene(document, optionalText(args.get("sceneGuid"))).activate();
                case "setDefaultCurveType" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setDefaultCurveType(parseCurveType(args.get("curveType")));
                case "create" -> {
                    final AnimationScene created = document.createScene(requireText(args.get("name"), "name"));
                    if (args.get("startFrame") != null) {
                        created.setStartFrame(requireInt(args.get("startFrame"), "startFrame"));
                    }
                    if (args.get("durationFrames") != null) {
                        created.setDurationFrames(requireInt(args.get("durationFrames"), "durationFrames"));
                    }
                    if (args.get("framesPerSecond") != null) {
                        created.setFramesPerSecond(
                                (float) requireDouble(args.get("framesPerSecond"), "framesPerSecond"));
                    }
                    createdGuid = created.guid();
                }
                case "duplicate" -> {
                    final AnimationScene source = resolveScene(document, optionalText(args.get("sceneGuid")));
                    final String name = requireText(args.get("name"), "name");
                    createdGuid = document.duplicateScene(source.guid(), name).guid();
                }
                case "reorder" ->
                    document.reorderScene(
                            requireText(args.get("sceneGuid"), "sceneGuid"),
                            requireInt(args.get("targetIndex"), "targetIndex"));
                case "delete" -> document.deleteScene(requireText(args.get("sceneGuid"), "sceneGuid"));
                case "setTiming" -> {
                    final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
                    boolean updated = false;
                    if (args.get("startFrame") != null) {
                        scene.setStartFrame(requireInt(args.get("startFrame"), "startFrame"));
                        updated = true;
                    }
                    if (args.get("durationFrames") != null) {
                        scene.setDurationFrames(requireInt(args.get("durationFrames"), "durationFrames"));
                        updated = true;
                    }
                    if (args.get("framesPerSecond") != null) {
                        scene.setFramesPerSecond((float) requireDouble(args.get("framesPerSecond"), "framesPerSecond"));
                        updated = true;
                    }
                    if (!updated) {
                        throw new IllegalArgumentException(
                                "setTiming requires at least one of startFrame, durationFrames, or framesPerSecond");
                    }
                }
                case "setCanvas" -> {
                    final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
                    boolean updated = false;
                    if (args.get("width") != null) {
                        scene.setWidth(requireInt(args.get("width"), "width"));
                        updated = true;
                    }
                    if (args.get("height") != null) {
                        scene.setHeight(requireInt(args.get("height"), "height"));
                        updated = true;
                    }
                    if (!updated) {
                        throw new IllegalArgumentException("setCanvas requires at least one of width or height");
                    }
                }
                case "setLoopMotion" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setLoopMotion(requireBool(args.get("loopMotion"), "loopMotion"));
                case "setWorkspaceRange" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setWorkspaceRange(
                                    requireInt(args.get("startFrame"), "startFrame"),
                                    requireInt(args.get("endFrame"), "endFrame"));
                case "setTag" ->
                    resolveScene(document, optionalText(args.get("sceneGuid"))).setTag(optionalText(args.get("tag")));
                case "setMarker" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setMarker(requireInt(args.get("frame"), "frame"), requireText(args.get("label"), "label"));
                case "removeMarker" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .removeMarker(requireInt(args.get("frame"), "frame"));
                case "addGroupTrack" -> {
                    final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
                    createdGuid = scene.addGroupTrack(requireText(args.get("name"), "name"))
                            .guid();
                }
                case "addTrack" -> {
                    final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
                    createdGuid = scene.addTrack(
                                    parseTrackKind(args.get("trackKind")), requireText(args.get("name"), "name"))
                            .guid();
                }
                case "removeTrack" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .removeTrack(requireText(args.get("trackGuid"), "trackGuid"));
                case "reorderTrack" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .reorderTrack(
                                    requireText(args.get("trackGuid"), "trackGuid"),
                                    requireInt(args.get("targetIndex"), "targetIndex"));
                case "setTrackProperties" -> {
                    final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
                    final AnimationTrack track = resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
                    boolean updated = false;
                    if (args.get("name") != null) {
                        track.setName(requireText(args.get("name"), "name"));
                        updated = true;
                    }
                    if (args.get("startFrame") != null) {
                        track.setStartFrame(requireInt(args.get("startFrame"), "startFrame"));
                        updated = true;
                    }
                    if (args.get("durationFrames") != null) {
                        track.setDurationFrames(requireInt(args.get("durationFrames"), "durationFrames"));
                        updated = true;
                    }
                    if (args.get("visible") != null) {
                        track.setVisible(requireBool(args.get("visible"), "visible"));
                        updated = true;
                    }
                    if (args.get("editable") != null) {
                        track.setEditable(requireBool(args.get("editable"), "editable"));
                        updated = true;
                    }
                    if (args.get("muted") != null) {
                        track.setMuted(requireBool(args.get("muted"), "muted"));
                        updated = true;
                    }
                    if (args.get("repeat") != null) {
                        track.setRepeat(requireBool(args.get("repeat"), "repeat"));
                        updated = true;
                    }
                    if (!updated) {
                        throw new IllegalArgumentException("setTrackProperties requires at least one track property");
                    }
                }
                case "addChildGroup" -> {
                    final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
                    final AnimationTrack track = resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
                    createdGuid = track.addChildGroup(requireText(args.get("name"), "name"))
                            .guid();
                }
                case "addChildTrack" -> {
                    final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
                    final AnimationTrack track = resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
                    createdGuid = track.addChildTrack(
                                    parseTrackKind(args.get("trackKind")), requireText(args.get("name"), "name"))
                            .guid();
                }
                case "setTrackUserDataEvent" -> {
                    final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
                    final AnimationTrack track = resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
                    track.setUserDataEvent(
                            requireInt(args.get("frame"), "frame"), requireString(args.get("value"), "value"));
                }
                case "removeTrackUserDataEvent" -> {
                    final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
                    final AnimationTrack track = resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
                    track.removeUserDataEvent(requireInt(args.get("frame"), "frame"));
                }
                case "moveChildTrack" -> {
                    final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
                    final AnimationTrack track = resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
                    track.moveChild(
                            requireText(args.get("childTrackGuid"), "childTrackGuid"),
                            requireInt(args.get("targetIndex"), "targetIndex"));
                }
                case "removeChildTrack" -> {
                    final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
                    final AnimationTrack track = resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
                    track.removeChild(requireText(args.get("childTrackGuid"), "childTrackGuid"));
                }
                default -> throw new IllegalArgumentException("Unsupported scene action: " + action);
            }
            return writeResult(requireText(args.get("operationId"), "operationId"), action, null, createdGuid);
        });
    }

    private Map<String, Object> keyframeWrite(final Map<String, Object> args) {
        return idempotentWrite(KEYFRAME_WRITE, args, () -> {
            final AnimationDocument document = requireAnimationDocument();
            final String action = requireText(args.get("action"), "action");
            final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
            final String trackGuid = optionalText(args.get("trackGuid"));
            final AnimationAttribute attribute =
                    resolveAttribute(scene, trackGuid, requireText(args.get("attributeGuid"), "attributeGuid"));
            Integer affected = null;
            switch (action) {
                case "setScalar" -> {
                    final int frame = requireInt(args.get("frame"), "frame");
                    final double value = requireDouble(args.get("value"), "value");
                    if (args.get("curveType") != null) {
                        attribute.setKeyframe(frame, value, parseCurveType(args.get("curveType")));
                    } else {
                        attribute.setKeyframe(frame, value);
                    }
                    affected = 1;
                }
                case "setPoint" -> {
                    attribute.setKeyframe(
                            requireInt(args.get("frame"), "frame"), (float) requireDouble(args.get("x"), "x"), (float)
                                    requireDouble(args.get("y"), "y"));
                    affected = 1;
                }
                case "remove" -> {
                    attribute.removeKeyframe(requireInt(args.get("frame"), "frame"));
                    affected = 1;
                }
                case "offset" -> affected = attribute.offsetKeyframes(requireInt(args.get("frameDelta"), "frameDelta"));
                case "scaleTimes" ->
                    affected = attribute.scaleKeyframeTimes(
                            requireDouble(args.get("factor"), "factor"),
                            requireInt(args.get("originFrame"), "originFrame"));
                case "quantize" ->
                    affected = attribute.quantizeKeyframes(requireInt(args.get("stepFrames"), "stepFrames"));
                case "copyFrom" -> {
                    final AnimationAttribute source = resolveAttribute(
                            scene, null, requireText(args.get("sourceAttributeGuid"), "sourceAttributeGuid"));
                    affected = attribute.copyKeyframesFrom(source, Boolean.TRUE.equals(args.get("replace")));
                }
                case "applyCurveType" -> {
                    final AnimationCurveType curveType = parseCurveType(args.get("curveType"));
                    if (args.get("fromFrame") != null || args.get("toFrame") != null) {
                        affected = attribute.applyCurveType(
                                curveType,
                                requireInt(args.get("fromFrame"), "fromFrame"),
                                requireInt(args.get("toFrame"), "toFrame"));
                    } else {
                        affected = attribute.applyCurveType(curveType);
                    }
                }
                case "setBezierHandles" -> {
                    final int frame = requireInt(args.get("frame"), "frame");
                    final AnimationBezierHandle inHandle = optionalHandle(args.get("inHandle"));
                    final AnimationBezierHandle outHandle = optionalHandle(args.get("outHandle"));
                    attribute.setBezierHandles(frame, inHandle, outHandle);
                    affected = 1;
                }
                case "setInHandle" -> {
                    attribute.setInHandle(
                            requireInt(args.get("frame"), "frame"), requireHandle(args.get("inHandle"), "inHandle"));
                    affected = 1;
                }
                case "setOutHandle" -> {
                    attribute.setOutHandle(
                            requireInt(args.get("frame"), "frame"), requireHandle(args.get("outHandle"), "outHandle"));
                    affected = 1;
                }
                case "record" -> {
                    final AnimationCurveType curveType = args.get("curveType") != null
                            ? parseCurveType(args.get("curveType"))
                            : scene.defaultCurveType();
                    attribute.recordKeyframe(requireInt(args.get("frame"), "frame"), curveType);
                    affected = 1;
                }
                case "setAttributeProperties" -> {
                    boolean updated = false;
                    if (args.get("active") != null) {
                        attribute.setActive(requireBool(args.get("active"), "active"));
                        updated = true;
                    }
                    if (args.get("editable") != null) {
                        attribute.setEditable(requireBool(args.get("editable"), "editable"));
                        updated = true;
                    }
                    if (!updated) {
                        throw new IllegalArgumentException(
                                "setAttributeProperties requires at least one of active or editable");
                    }
                    affected = 1;
                }
                default -> throw new IllegalArgumentException("Unsupported keyframe action: " + action);
            }
            return writeResult(requireText(args.get("operationId"), "operationId"), action, affected, null);
        });
    }

    private Map<String, Object> playback(final Map<String, Object> args) {
        try {
            final AnimationDocument document = requireAnimationDocument();
            final String action = requireText(args.get("action"), "action");
            final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
            switch (action) {
                case "getPlayhead" -> {}
                case "seek" -> scene.seekTo(requireInt(args.get("frame"), "frame"));
                case "activateScene" -> scene.activate();
                default -> throw new IllegalArgumentException("Unsupported playback action: " + action);
            }
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("action", action);
            out.put("sceneGuid", scene.guid());
            out.put("sceneName", scene.name());
            out.put("playheadFrame", scene.playheadFrame());
            out.put("current", scene.current());
            return McpWriteResults.envelope(out);
        } catch (RuntimeException failure) {
            return error(errorCode(failure));
        }
    }

    private Map<String, Object> bake(final Map<String, Object> args) {
        return idempotentWrite(BAKE, args, () -> {
            final String mode = optionalText(args.get("mode"));
            if (mode == null || "evaluated".equals(mode)) {
                final AnimationDocument document = requireAnimationDocument();
                final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
                final AnimationAttribute attribute = resolveAttribute(
                        scene,
                        optionalText(args.get("trackGuid")),
                        requireText(args.get("attributeGuid"), "attributeGuid"));
                final int fromFrame = requireInt(args.get("fromFrame"), "fromFrame");
                final int toFrame = requireInt(args.get("toFrame"), "toFrame");
                final int stepFrames = requireInt(args.get("stepFrames"), "stepFrames");
                final AnimationCurveType curveType = args.get("curveType") != null
                        ? parseCurveType(args.get("curveType"))
                        : scene.defaultCurveType();
                final int baked = attribute.bakeEvaluated(fromFrame, toFrame, stepFrames, curveType);
                return writeResult(requireText(args.get("operationId"), "operationId"), "bake", baked, null);
            }
            if ("physics".equals(mode)) {
                return bakePhysics(args);
            }
            throw new IllegalArgumentException("Unsupported bake mode: " + mode);
        });
    }

    private Map<String, Object> bakePhysics(final Map<String, Object> args) {
        final CubismModel activeModel = cubism.model().active();
        if (activeModel == null) {
            throw new NoActiveDocumentException();
        }
        final List<AnimationDocument> documents = activeModel.animationDocuments();
        if (documents.isEmpty()) {
            throw new NoAnimationDocumentException();
        }
        final String requestedAnimName = optionalText(args.get("animationName"));
        final AnimationDocument document = requestedAnimName == null
                ? documents.get(0)
                : documents.stream()
                        .filter(doc -> requestedAnimName.equals(doc.animationName()))
                        .findFirst()
                        .orElseThrow(
                                () -> new NoSuchElementException("Unknown animation document: " + requestedAnimName));
        final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
        final String requestedTrackGuid = optionalText(args.get("trackGuid"));
        final AnimationTrack track = requestedTrackGuid != null
                ? resolveTrack(scene, requestedTrackGuid)
                : findFirstModelTrack(scene.tracks())
                        .orElseThrow(() ->
                                new NoSuchElementException("No LIVE2D_MODEL track found in scene: " + scene.guid()));

        final Optional<Integer> startFrame = args.get("fromFrame") != null
                ? Optional.of(requireInt(args.get("fromFrame"), "fromFrame"))
                : Optional.empty();
        final Optional<Integer> endFrame = args.get("toFrame") != null
                ? Optional.of(requireInt(args.get("toFrame"), "toFrame"))
                : Optional.empty();
        final Set<String> groupIds =
                new LinkedHashSet<>(parseStringList(args.get("physicsGroupIds"), "physicsGroupIds"));
        final Set<ParameterId> outputParamIds = new LinkedHashSet<>();
        for (final String paramId : parseStringList(args.get("outputParameterIds"), "outputParameterIds")) {
            outputParamIds.add(new ParameterId(paramId));
        }
        final Optional<Double> physicsFps = args.get("physicsFps") != null
                ? Optional.of(requireDouble(args.get("physicsFps"), "physicsFps"))
                : Optional.empty();
        final boolean includeBreath = Boolean.FALSE.equals(args.get("excludeBreathParameter"));
        final PhysicsSettings.CurveMode curveMode = args.get("curveMode") != null
                ? parsePhysicsCurveMode(args.get("curveMode"))
                : PhysicsSettings.CurveMode.OPTIMAL_CURVE;
        final boolean duplicateBackup = Boolean.TRUE.equals(args.get("duplicateSceneBackup"));

        final PhysicsSettings.PhysicsBakeRequest request = new PhysicsSettings.PhysicsBakeRequest(
                new PhysicsSettings.PhysicsBakeTarget(document.animationName(), scene.guid(), track.guid()),
                startFrame,
                endFrame,
                groupIds,
                outputParamIds,
                physicsFps,
                includeBreath,
                curveMode,
                duplicateBackup);
        final PhysicsSettings.PhysicsBakeResult result = activeModel.bakePhysics(request);

        final Map<String, Integer> keyframesByParam = new LinkedHashMap<>();
        result.keyframeCountsByParameter().forEach((paramId, count) -> keyframesByParam.put(paramId.value(), count));
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("operationId", requireText(args.get("operationId"), "operationId"));
        out.put("action", "bakePhysics");
        out.put("affectedCount", result.totalKeyframesWritten());
        out.put("createdGuid", result.backupSceneGuid().orElse(null));
        out.put("mode", "physics");
        out.put("animationName", result.animationName());
        out.put("sceneGuid", result.sceneGuid());
        out.put("trackGuid", result.trackGuid());
        out.put("startFrame", result.fromFrame());
        out.put("endFrame", result.toFrame());
        out.put("physicsFps", result.framesPerSecond());
        out.put("curveMode", result.curveMode().name());
        out.put("backupSceneGuid", result.backupSceneGuid().orElse(null));
        out.put("backupSceneName", result.backupSceneGuid().isPresent() ? scene.name() + "_COPY" : null);
        out.put(
                "bakedParameterIds",
                result.keyframeCountsByParameter().keySet().stream()
                        .map(ParameterId::value)
                        .toList());
        out.put("keyframesByParameter", keyframesByParam);
        return McpWriteResults.envelope(out);
    }

    private static Optional<AnimationTrack> findFirstModelTrack(final List<AnimationTrack> tracks) {
        for (final AnimationTrack track : tracks) {
            if (track.kind() == AnimationTrackKind.LIVE2D_MODEL) {
                return Optional.of(track);
            }
            final Optional<AnimationTrack> nested = findFirstModelTrack(track.children());
            if (nested.isPresent()) {
                return nested;
            }
        }
        return Optional.empty();
    }

    private static List<String> parseStringList(final Object raw, final String field) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException(field + " must be an array of strings");
        }
        final List<String> values = new ArrayList<>(list.size());
        for (final Object item : list) {
            if (!(item instanceof String text) || text.isBlank()) {
                throw new IllegalArgumentException(field + " elements must be non-blank strings");
            }
            values.add(text);
        }
        return List.copyOf(values);
    }

    private static PhysicsSettings.CurveMode parsePhysicsCurveMode(final Object raw) {
        final String text = requireText(raw, "curveMode");
        try {
            return PhysicsSettings.CurveMode.valueOf(text);
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException("Unsupported physics curveMode: " + text, failure);
        }
    }

    private Map<String, Object> idempotentWrite(
            final String tool,
            final Map<String, Object> args,
            final java.util.function.Supplier<Map<String, Object>> action) {
        final String session = McpRequestRegistry.currentSessionId();
        final String operationId;
        try {
            operationId = requireText(args.get("operationId"), "operationId");
        } catch (IllegalArgumentException failure) {
            return error("INVALID_ARGUMENT");
        }
        final String fingerprint = McpWriteResults.digest(Map.of("tool", tool, "args", args));
        final ResultKey key = new ResultKey(session, tool + ":" + operationId);
        synchronized (this) {
            final StoredResult existing = results.get(key);
            if (existing != null) {
                return existing.fingerprint().equals(fingerprint) ? existing.output() : error("OPERATION_ID_CONFLICT");
            }
            if (!session.isBlank()
                    && McpWriteResults.sessionEntryCount(results, ResultKey::session, session)
                            >= MAX_RESULTS_PER_SESSION) {
                return error("RESULT_STORE_FULL");
            }
        }
        try {
            final Map<String, Object> output = action.get();
            if (!session.isBlank()) {
                synchronized (this) {
                    results.put(key, new StoredResult(fingerprint, output));
                }
            }
            return output;
        } catch (RuntimeException failure) {
            return error(errorCode(failure));
        }
    }

    private AnimationDocument requireAnimationDocument() {
        final CubismModel activeModel = cubism.model().active();
        if (activeModel == null) {
            throw new NoActiveDocumentException();
        }
        final List<AnimationDocument> documents = activeModel.animationDocuments();
        if (documents.isEmpty()) {
            throw new NoAnimationDocumentException();
        }
        return documents.get(0);
    }

    private static AnimationScene resolveScene(final AnimationDocument document, final String sceneGuid) {
        final List<AnimationScene> scenes = document.scenes();
        if (sceneGuid != null) {
            for (AnimationScene scene : scenes) {
                if (sceneGuid.equals(scene.guid())) {
                    return scene;
                }
            }
            throw new NoSuchElementException("Animation scene not found: " + sceneGuid);
        }
        for (AnimationScene scene : scenes) {
            if (scene.current()) {
                return scene;
            }
        }
        if (!scenes.isEmpty()) {
            return scenes.get(0);
        }
        throw new NoSuchElementException("Animation document has no scenes");
    }

    private static AnimationTrack resolveTrack(final AnimationScene scene, final String trackGuid) {
        final AnimationTrack found = findTrack(scene.tracks(), trackGuid);
        if (found == null) {
            throw new NoSuchElementException("Animation track not found: " + trackGuid);
        }
        return found;
    }

    private static AnimationTrack findTrack(final List<AnimationTrack> tracks, final String trackGuid) {
        for (AnimationTrack track : tracks) {
            if (trackGuid.equals(track.guid())) {
                return track;
            }
            final AnimationTrack nested = findTrack(track.children(), trackGuid);
            if (nested != null) {
                return nested;
            }
        }
        return null;
    }

    private static AnimationAttribute resolveAttribute(
            final AnimationScene scene, final String trackGuid, final String attributeGuid) {
        final List<AnimationTrack> searchRoots =
                trackGuid != null ? List.of(resolveTrack(scene, trackGuid)) : scene.tracks();
        final AnimationAttribute found = findAttribute(searchRoots, attributeGuid);
        if (found == null) {
            throw new NoSuchElementException("Animation attribute not found: " + attributeGuid);
        }
        return found;
    }

    private static AnimationAttribute findAttribute(final List<AnimationTrack> tracks, final String attributeGuid) {
        for (AnimationTrack track : tracks) {
            for (AnimationAttribute attribute : track.attributes()) {
                if (attributeGuid.equals(attribute.guid())) {
                    return attribute;
                }
            }
            final AnimationAttribute nested = findAttribute(track.children(), attributeGuid);
            if (nested != null) {
                return nested;
            }
        }
        return null;
    }

    private static Map<String, Object> projectScene(final AnimationScene scene, final boolean includeKeyframes) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("guid", scene.guid());
        out.put("name", scene.name());
        out.put("current", scene.current());
        out.put("tag", scene.tag().orElse(null));
        final Map<String, String> markers = new LinkedHashMap<>();
        scene.markers().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> markers.put(String.valueOf(entry.getKey()), entry.getValue()));
        out.put("markers", markers);
        out.put("startFrame", scene.startFrame());
        out.put("durationFrames", scene.durationFrames());
        out.put("framesPerSecond", scene.framesPerSecond());
        out.put("width", scene.width());
        out.put("height", scene.height());
        out.put("loopMotion", scene.loopMotion());
        out.put("workspaceStartFrame", scene.workspaceStartFrame());
        out.put("workspaceEndFrame", scene.workspaceEndFrame());
        out.put("playheadFrame", scene.playheadFrame());
        out.put("defaultCurveType", scene.defaultCurveType().name());
        out.put(
                "tracks",
                scene.tracks().stream()
                        .map(track -> projectTrack(track, includeKeyframes))
                        .toList());
        return out;
    }

    private static Map<String, Object> projectTrack(final AnimationTrack track, final boolean includeKeyframes) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("guid", track.guid());
        out.put("name", track.name());
        out.put("kind", track.kind().name());
        out.put("startFrame", track.startFrame());
        out.put("durationFrames", track.durationFrames());
        out.put("keyframeFrames", track.keyframeFrames());
        out.put("visible", track.visible());
        out.put("editable", track.editable());
        out.put("muted", track.muted());
        out.put("repeat", track.repeat());
        out.put("linkedModelGuid", track.linkedModelGuid().orElse(null));
        out.put("linkedSceneGuid", track.linkedSceneGuid().orElse(null));
        final Map<String, String> userDataEvents = new LinkedHashMap<>();
        track.userDataEvents().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> userDataEvents.put(String.valueOf(entry.getKey()), entry.getValue()));
        out.put("userDataEvents", userDataEvents);
        out.put(
                "attributes",
                track.attributes().stream()
                        .map(attr -> projectAttribute(attr, includeKeyframes))
                        .toList());
        out.put(
                "children",
                track.children().stream()
                        .map(child -> projectTrack(child, includeKeyframes))
                        .toList());
        return out;
    }

    private static Map<String, Object> projectAttribute(
            final AnimationAttribute attribute, final boolean includeKeyframes) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("guid", attribute.guid());
        out.put("id", attribute.id());
        out.put("name", attribute.name());
        out.put("effectId", attribute.effectId());
        out.put("parameterId", attribute.parameterId().map(id -> id.value()).orElse(null));
        out.put("partId", attribute.partId().map(id -> id.value()).orElse(null));
        out.put("kind", attribute.kind().name());
        out.put("active", attribute.active());
        out.put("editable", attribute.editable());
        if (includeKeyframes) {
            out.put(
                    "keyframes",
                    attribute.keyframes().stream()
                            .map(McpAnimationDomain::projectKeyframe)
                            .toList());
        }
        return out;
    }

    private static Map<String, Object> projectKeyframe(final AnimationKeyframe keyframe) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("frame", keyframe.frame());
        out.put("value", keyframe.value().isPresent() ? keyframe.value().getAsDouble() : null);
        out.put(
                "pointValue",
                keyframe.pointValue()
                        .map(point -> Map.<String, Object>of("x", point.x(), "y", point.y()))
                        .orElse(null));
        out.put("curveType", keyframe.curveType().map(Enum::name).orElse(null));
        out.put(
                "inHandle",
                keyframe.inHandle().map(McpAnimationDomain::projectHandle).orElse(null));
        out.put(
                "outHandle",
                keyframe.outHandle().map(McpAnimationDomain::projectHandle).orElse(null));
        return out;
    }

    private static Map<String, Object> projectHandle(final AnimationBezierHandle handle) {
        return Map.of("frame", handle.frame(), "value", handle.value(), "corner", handle.corner());
    }

    private static AnimationCurveType parseCurveType(final Object raw) {
        final String name = requireText(raw, "curveType");
        try {
            return AnimationCurveType.valueOf(name);
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException("Invalid curveType: " + name, failure);
        }
    }

    private static AnimationTrackKind parseTrackKind(final Object raw) {
        final String name = requireText(raw, "trackKind");
        try {
            return AnimationTrackKind.valueOf(name);
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException("Invalid trackKind: " + name, failure);
        }
    }

    private static String requireString(final Object raw, final String name) {
        if (!(raw instanceof String text)) {
            throw new IllegalArgumentException(name + " must be a string");
        }
        return text;
    }

    private static AnimationBezierHandle optionalHandle(final Object raw) {
        if (raw == null) {
            return null;
        }
        return requireHandle(raw, "handle");
    }

    private static AnimationBezierHandle requireHandle(final Object raw, final String name) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(name + " must be an object");
        }
        final float frame = (float) requireDouble(map.get("frame"), name + ".frame");
        final double value = requireDouble(map.get("value"), name + ".value");
        final boolean corner = requireBool(map.get("corner"), name + ".corner");
        return new AnimationBezierHandle(frame, value, corner);
    }

    private static String optionalText(final Object raw) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof String text)) {
            throw new IllegalArgumentException("Expected string value");
        }
        return text;
    }

    private static String requireText(final Object raw, final String name) {
        if (!(raw instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException(name + " must be a non-blank string");
        }
        return text.strip();
    }

    private static int requireInt(final Object raw, final String name) {
        if (!(raw instanceof Number number)
                || !Double.isFinite(number.doubleValue())
                || number.doubleValue() != Math.floor(number.doubleValue())) {
            throw new IllegalArgumentException(name + " must be an integer");
        }
        return number.intValue();
    }

    private static double requireDouble(final Object raw, final String name) {
        if (!(raw instanceof Number number) || !Double.isFinite(number.doubleValue())) {
            throw new IllegalArgumentException(name + " must be a finite number");
        }
        return number.doubleValue();
    }

    private static boolean requireBool(final Object raw, final String name) {
        if (!(raw instanceof Boolean value)) {
            throw new IllegalArgumentException(name + " must be a boolean");
        }
        return value;
    }

    private static Map<String, Object> writeResult(
            final String operationId, final String action, final Integer affectedCount, final String createdGuid) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("operationId", operationId);
        out.put("action", action);
        if (affectedCount != null) {
            out.put("affectedCount", affectedCount);
        }
        if (createdGuid != null) {
            out.put("createdGuid", createdGuid);
        }
        return McpWriteResults.envelope(out);
    }

    private static Map<String, Object> error(final String code) {
        return McpWriteResults.envelope(Map.of("ok", false, "error", code));
    }

    private static String errorCode(final RuntimeException failure) {
        if (failure instanceof NoActiveDocumentException) return "NO_ACTIVE_DOCUMENT";
        if (failure instanceof NoAnimationDocumentException) return "NO_ANIMATION_DOCUMENT";
        if (failure instanceof NoSuchElementException) return "NOT_FOUND";
        if (failure instanceof SecurityException || failure instanceof CubismPermissionException)
            return "PERMISSION_DENIED";
        if (failure instanceof UnsupportedOperationException || failure instanceof CubismEditorApiUnavailableException)
            return "UNAVAILABLE";
        if (failure instanceof IllegalArgumentException) return "INVALID_ARGUMENT";
        return "WRITE_FAILED";
    }

    private record ResultKey(String session, String id) {}

    private record StoredResult(String fingerprint, Map<String, Object> output) {}

    private static final class NoActiveDocumentException extends RuntimeException {}

    private static final class NoAnimationDocumentException extends RuntimeException {}
}
