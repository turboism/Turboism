package dev.turboism.plugin.mcp;

import dev.turboism.sdk.cubism.CubismEditorApiUnavailableException;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.permission.CubismPermissionException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;

/**
 * MCP tool domain exposing animation document reads, scene/track/keyframe/Bezier-handle writes,
 * playback control, and two-phase evaluated curve baking.
 */
final class McpAnimationDomain {

    static final String READ = "turboism.animation.read";
    static final String SCENE_WRITE = "turboism.animation.scene.write";
    static final String TRACK_WRITE = "turboism.animation.track.write";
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
        final List<String> versions =
                ReviewedVersions.since("5.3.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        McpAnimationSchemas.readDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-timeline.read",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "animation_timeline_read",
                                        McpOperationEffect.READ,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Reads animation scenes, tracks, attributes, keyframes, and Bezier handles."))),
                        execution,
                        this::read),
                McpRegisteredTool.typed(
                        McpAnimationSchemas.sceneWriteDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-timeline.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "animation_scene_write",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Mutates animation scene metadata/lifecycle; joins ambient authoring transactions when active."))),
                        execution,
                        this::sceneWrite),
                McpRegisteredTool.typed(
                        McpAnimationSchemas.trackWriteDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-timeline.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "animation_track_write",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Mutates animation track lifecycle/properties; operations without verified host selectors fail closed."))),
                        execution,
                        this::trackWrite),
                McpRegisteredTool.typed(
                        McpAnimationSchemas.keyframeWriteDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-timeline.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "animation_keyframe_write",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Mutates animation keyframes, curve types, and Bezier handles inside a native Undo envelope."))),
                        execution,
                        this::keyframeWrite),
                McpRegisteredTool.typed(
                        McpAnimationSchemas.playbackDefinition(),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-timeline.playback",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "animation_playback_control",
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Reads/seeks scene playhead frame and activates animation scenes."))),
                        execution,
                        this::playback),
                McpRegisteredTool.typed(
                        McpAnimationSchemas.bakeDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-timeline.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "animation_curve_bake",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Two-phase evaluated curve baking: samples across frame range, restores playhead, writes in one Undo step."))),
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
                case "create" -> {
                    final AnimationScene created = document.createScene(requireText(args.get("name"), "name"));
                    createdGuid = created.guid();
                }
                case "delete" -> document.deleteScene(requireText(args.get("sceneGuid"), "sceneGuid"));
                case "rename" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .rename(requireText(args.get("name"), "name"));
                case "activate" ->
                    resolveScene(document, optionalText(args.get("sceneGuid"))).activate();
                case "setDefaultCurveType" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setDefaultCurveType(parseCurveType(args.get("curveType")));
                case "setTag" ->
                    resolveScene(document, optionalText(args.get("sceneGuid"))).setTag(optionalText(args.get("tag")));
                case "setMarker" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setMarker(requireInt(args.get("frame"), "frame"), requireText(args.get("text"), "text"));
                case "removeMarker" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .removeMarker(requireInt(args.get("frame"), "frame"));
                case "clearMarkers" ->
                    resolveScene(document, optionalText(args.get("sceneGuid"))).clearMarkers();
                case "setDurationFrames" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setDurationFrames(requireInt(args.get("durationFrames"), "durationFrames"));
                case "setFramesPerSecond" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setFramesPerSecond(requireDouble(args.get("framesPerSecond"), "framesPerSecond"));
                case "setCanvasSize" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setCanvasSize(
                                    requireInt(args.get("width"), "width"), requireInt(args.get("height"), "height"));
                case "setLoopMotion" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setLoopMotion(requireBool(args.get("loopMotion"), "loopMotion"));
                case "setWorkspaceRange" ->
                    resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setWorkspaceRange(
                                    requireInt(args.get("startFrame"), "startFrame"),
                                    requireInt(args.get("endFrame"), "endFrame"));
                default -> throw new IllegalArgumentException("Unsupported scene action: " + action);
            }
            return writeResult(requireText(args.get("operationId"), "operationId"), action, null, createdGuid);
        });
    }

    private Map<String, Object> trackWrite(final Map<String, Object> args) {
        return idempotentWrite(TRACK_WRITE, args, () -> {
            final AnimationDocument document = requireAnimationDocument();
            final String action = requireText(args.get("action"), "action");
            final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
            String createdGuid = null;
            switch (action) {
                case "create" -> {
                    final AnimationTrack created =
                            scene.createTrack(requireText(args.get("name"), "name"), parseTrackKind(args.get("kind")));
                    createdGuid = created.guid();
                }
                case "remove" -> scene.removeTrack(requireText(args.get("trackGuid"), "trackGuid"));
                case "rename" ->
                    resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"))
                            .rename(requireText(args.get("name"), "name"));
                case "setStartFrame" ->
                    resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"))
                            .setStartFrame(requireInt(args.get("startFrame"), "startFrame"));
                case "setDurationFrames" ->
                    resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"))
                            .setDurationFrames(requireInt(args.get("durationFrames"), "durationFrames"));
                case "setVisible" ->
                    resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"))
                            .setVisible(requireBool(args.get("visible"), "visible"));
                case "setMuted" ->
                    resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"))
                            .setMuted(requireBool(args.get("muted"), "muted"));
                case "setRepeat" ->
                    resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"))
                            .setRepeat(requireBool(args.get("repeat"), "repeat"));
                case "moveToGroup" ->
                    resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"))
                            .moveToGroup(optionalText(args.get("groupTrackGuid")));
                default -> throw new IllegalArgumentException("Unsupported track action: " + action);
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
            final AnimationDocument document = requireAnimationDocument();
            final AnimationScene scene = resolveScene(document, optionalText(args.get("sceneGuid")));
            final AnimationAttribute attribute = resolveAttribute(
                    scene,
                    optionalText(args.get("trackGuid")),
                    requireText(args.get("attributeGuid"), "attributeGuid"));
            final int fromFrame = requireInt(args.get("fromFrame"), "fromFrame");
            final int toFrame = requireInt(args.get("toFrame"), "toFrame");
            final int stepFrames = requireInt(args.get("stepFrames"), "stepFrames");
            final AnimationCurveType curveType =
                    args.get("curveType") != null ? parseCurveType(args.get("curveType")) : scene.defaultCurveType();
            final int baked = attribute.bakeEvaluated(fromFrame, toFrame, stepFrames, curveType);
            return writeResult(requireText(args.get("operationId"), "operationId"), "bake", baked, null);
        });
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
        final String name = requireText(raw, "kind");
        try {
            return AnimationTrackKind.valueOf(name);
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException("Invalid track kind: " + name, failure);
        }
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
