package dev.turboism.plugin.mcp.domain.animation;

import static dev.turboism.plugin.mcp.domain.animation.McpAnimationDomain.*;
import static dev.turboism.plugin.mcp.domain.animation.McpAnimationValueCodec.*;

import dev.turboism.plugin.mcp.support.McpWriteResults;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationKeyframeBatchResult;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.OptionalInt;

/**
 * Handles scene, keyframe, and keyframe-batch writes for {@link McpAnimationDomain}.
 */
final class McpAnimationWriteHandler {

    private final McpAnimationDomain domain;

    McpAnimationWriteHandler(final McpAnimationDomain domain) {
        this.domain = domain;
    }

    Map<String, Object> sceneWrite(final Map<String, Object> args) {
        return domain.idempotentWrite(SCENE_WRITE, args, () -> {
            final AnimationDocument document = domain.requireAnimationDocument();
            final String action = requireText(args.get("action"), "action");
            String createdGuid = null;
            switch (action) {
                case "rename" ->
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")))
                            .rename(requireText(args.get("name"), "name"));
                case "activate" ->
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")))
                            .activate();
                case "setDefaultCurveType" ->
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setDefaultCurveType(McpAnimationProjection.parseCurveType(args.get("curveType")));
                case "setDefaultPartCurveType" ->
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setDefaultPartCurveType(McpAnimationProjection.parseCurveType(args.get("curveType")));
                case "setLockMarker" ->
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setLockMarker(requireBool(args.get("lockMarker"), "lockMarker"));
                case "setFreezeMode" ->
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setFreezeMode(requireBool(args.get("freezeMode"), "freezeMode"));
                case "setFreezePos" ->
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setFreezePos(requireInt(args.get("freezePos"), "freezePos"));
                case "setFixAspect" ->
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setFixAspect(requireBool(args.get("fixAspect"), "fixAspect"));
                case "setExportMotionFile" ->
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setExportMotionFile(requireBool(args.get("exportMotionFile"), "exportMotionFile"));
                case "setLoopMotionEditAssist" ->
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setLoopMotionEditAssist(
                                    requireBool(args.get("loopMotionEditAssist"), "loopMotionEditAssist"));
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
                    final AnimationScene source =
                            McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
                    final String name = requireText(args.get("name"), "name");
                    createdGuid = document.duplicateScene(source.guid(), name).guid();
                }
                case "reorder" ->
                    document.reorderScene(
                            requireText(args.get("sceneGuid"), "sceneGuid"),
                            requireInt(args.get("targetIndex"), "targetIndex"));
                case "delete" -> document.deleteScene(requireText(args.get("sceneGuid"), "sceneGuid"));
                case "setTiming" -> {
                    final AnimationScene scene =
                            McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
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
                    final AnimationScene scene =
                            McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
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
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setLoopMotion(requireBool(args.get("loopMotion"), "loopMotion"));
                case "setWorkspaceRange" ->
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setWorkspaceRange(
                                    requireInt(args.get("startFrame"), "startFrame"),
                                    requireInt(args.get("endFrame"), "endFrame"));
                case "setTag" ->
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setTag(optionalText(args.get("tag")));
                case "setMarker" ->
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")))
                            .setMarker(requireInt(args.get("frame"), "frame"), requireText(args.get("label"), "label"));
                case "removeMarker" ->
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")))
                            .removeMarker(requireInt(args.get("frame"), "frame"));
                case "addGroupTrack" -> {
                    final AnimationScene scene =
                            McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
                    createdGuid = scene.addGroupTrack(requireText(args.get("name"), "name"))
                            .guid();
                }
                case "addTrack" -> {
                    final AnimationScene scene =
                            McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
                    final AnimationTrackKind kind = McpAnimationProjection.parseTrackKind(args.get("trackKind"));
                    final String trackName = requireText(args.get("name"), "name");
                    if (hasAssetBindingArgs(args)) {
                        createdGuid = domain.withTrackAssetBinding(
                                kind,
                                args,
                                binding ->
                                        scene.addTrack(kind, trackName, binding).guid());
                    } else if (args.get("textStyle") != null) {
                        if (kind != AnimationTrackKind.TEXT) {
                            throw new IllegalArgumentException("textStyle is only supported for TEXT tracks");
                        }
                        createdGuid = scene.addTrack(
                                        kind,
                                        trackName,
                                        AnimationTrackAssetBinding.ofText("", parseTextStyle(args.get("textStyle"))))
                                .guid();
                    } else {
                        createdGuid = scene.addTrack(kind, trackName).guid();
                    }
                }
                case "removeTrack" ->
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")))
                            .removeTrack(requireText(args.get("trackGuid"), "trackGuid"));
                case "reorderTrack" ->
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")))
                            .reorderTrack(
                                    requireText(args.get("trackGuid"), "trackGuid"),
                                    requireInt(args.get("targetIndex"), "targetIndex"));
                case "setTrackProperties" -> {
                    final AnimationScene scene =
                            McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
                    final AnimationTrack track =
                            McpAnimationProjection.resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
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
                    if (args.get("guide") != null) {
                        track.setGuide(requireBool(args.get("guide"), "guide"));
                        updated = true;
                    }
                    if (args.get("soloSwitch") != null) {
                        track.setSoloSwitch(requireBool(args.get("soloSwitch"), "soloSwitch"));
                        updated = true;
                    }
                    if (args.get("internalOffset") != null) {
                        track.setInternalOffset(requireInt(args.get("internalOffset"), "internalOffset"));
                        updated = true;
                    }
                    if (args.get("originPoint") != null) {
                        track.setOriginPoint(parseOriginPoint(args.get("originPoint")));
                        updated = true;
                    }
                    if (args.get("textStyle") != null) {
                        track.setTextStyle(parseTextStyle(args.get("textStyle")));
                        updated = true;
                    }
                    if (!updated) {
                        throw new IllegalArgumentException("setTrackProperties requires at least one track property");
                    }
                }
                case "addChildGroup" -> {
                    final AnimationScene scene =
                            McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
                    final AnimationTrack track =
                            McpAnimationProjection.resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
                    createdGuid = track.addChildGroup(requireText(args.get("name"), "name"))
                            .guid();
                }
                case "addChildTrack" -> {
                    final AnimationScene scene =
                            McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
                    final AnimationTrack track =
                            McpAnimationProjection.resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
                    final AnimationTrackKind childKind = McpAnimationProjection.parseTrackKind(args.get("trackKind"));
                    final String childName = requireText(args.get("name"), "name");
                    if (hasAssetBindingArgs(args)) {
                        createdGuid = domain.withTrackAssetBinding(
                                childKind,
                                args,
                                binding -> track.addChildTrack(childKind, childName, binding)
                                        .guid());
                    } else if (args.get("textStyle") != null) {
                        if (childKind != AnimationTrackKind.TEXT) {
                            throw new IllegalArgumentException("textStyle is only supported for TEXT tracks");
                        }
                        createdGuid = track.addChildTrack(
                                        childKind,
                                        childName,
                                        AnimationTrackAssetBinding.ofText("", parseTextStyle(args.get("textStyle"))))
                                .guid();
                    } else {
                        createdGuid = track.addChildTrack(childKind, childName).guid();
                    }
                }
                case "bindTrackAsset" -> {
                    final AnimationScene scene =
                            McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
                    final AnimationTrack track =
                            McpAnimationProjection.resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
                    domain.withTrackAssetBinding(track.kind(), args, binding -> {
                        track.bindAsset(binding);
                        return null;
                    });
                }
                case "setTrackUserDataEvent" -> {
                    final AnimationScene scene =
                            McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
                    final AnimationTrack track =
                            McpAnimationProjection.resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
                    track.setUserDataEvent(
                            requireInt(args.get("frame"), "frame"), requireString(args.get("value"), "value"));
                }
                case "removeTrackUserDataEvent" -> {
                    final AnimationScene scene =
                            McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
                    final AnimationTrack track =
                            McpAnimationProjection.resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
                    track.removeUserDataEvent(requireInt(args.get("frame"), "frame"));
                }
                case "moveChildTrack" -> {
                    final AnimationScene scene =
                            McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
                    final AnimationTrack track =
                            McpAnimationProjection.resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
                    track.moveChild(
                            requireText(args.get("childTrackGuid"), "childTrackGuid"),
                            requireInt(args.get("targetIndex"), "targetIndex"));
                }
                case "removeChildTrack" -> {
                    final AnimationScene scene =
                            McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
                    final AnimationTrack track =
                            McpAnimationProjection.resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
                    track.removeChild(requireText(args.get("childTrackGuid"), "childTrackGuid"));
                }
                case "setSceneTrackSettings" -> {
                    final AnimationScene scene =
                            McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
                    final AnimationTrack track =
                            McpAnimationProjection.resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
                    final Boolean workAreaReferenced = args.get("workAreaReferenced") == null
                            ? null
                            : requireBool(args.get("workAreaReferenced"), "workAreaReferenced");
                    final Boolean timeRemapped = args.get("timeRemapped") == null
                            ? null
                            : requireBool(args.get("timeRemapped"), "timeRemapped");
                    if (workAreaReferenced == null && timeRemapped == null) {
                        throw new IllegalArgumentException(
                                "setSceneTrackSettings requires workAreaReferenced or timeRemapped");
                    }
                    if (workAreaReferenced != null) {
                        track.setWorkAreaReferenced(workAreaReferenced);
                    }
                    if (timeRemapped != null) {
                        track.setTimeRemapped(timeRemapped);
                    }
                }
                case "setTextStyle" -> {
                    final AnimationScene scene =
                            McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
                    final AnimationTrack track =
                            McpAnimationProjection.resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
                    track.setTextStyle(parseTextStyle(args.get("textStyle")));
                }
                default -> throw new IllegalArgumentException("Unsupported scene action: " + action);
            }
            return writeResult(requireText(args.get("operationId"), "operationId"), action, null, createdGuid);
        });
    }

    Map<String, Object> keyframeBatchWrite(final Map<String, Object> args) {
        return domain.idempotentWrite(KEYFRAME_BATCH_WRITE, args, () -> {
            final AnimationDocument document = domain.requireAnimationDocument();
            final AnimationScene scene =
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
            final McpAnimationProjection.ParsedBatch parsedBatch =
                    McpAnimationProjection.parseBatchOperations(scene, args.get("operations"));
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("operationId", requireText(args.get("operationId"), "operationId"));
            out.put("action", "batchWrite");
            if (parsedBatch.operations().isEmpty() && parsedBatch.hasCloseLoop()) {
                out.put("affectedCount", 0);
                out.put("appliedOperations", 0);
                out.put("affectedAttributes", 0);
                out.put("materializedKeyframes", 0);
                out.put("closedAttributes", parsedBatch.closedAttributes());
                out.put("skippedAttributes", parsedBatch.skippedAttributes());
                return McpWriteResults.envelope(out);
            }
            final AnimationKeyframeBatchResult result = scene.applyKeyframeBatch(parsedBatch.operations());
            out.put("affectedCount", result.appliedOperations());
            out.put("appliedOperations", result.appliedOperations());
            out.put("affectedAttributes", result.affectedAttributes());
            out.put("materializedKeyframes", result.materializedKeyframes());
            if (parsedBatch.hasCloseLoop()) {
                out.put("closedAttributes", parsedBatch.closedAttributes());
                out.put("skippedAttributes", parsedBatch.skippedAttributes());
            }
            return McpWriteResults.envelope(out);
        });
    }

    Map<String, Object> keyframeWrite(final Map<String, Object> args) {
        return domain.idempotentWrite(KEYFRAME_WRITE, args, () -> {
            final AnimationDocument document = domain.requireAnimationDocument();
            final String action = requireText(args.get("action"), "action");
            final AnimationScene scene =
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
            final String trackGuid = optionalText(args.get("trackGuid"));
            final AnimationAttribute attribute = McpAnimationProjection.resolveAttribute(
                    scene, trackGuid, requireText(args.get("attributeGuid"), "attributeGuid"));
            Integer affected = null;
            switch (action) {
                case "setScalar" -> {
                    final int frame = requireInt(args.get("frame"), "frame");
                    final double value = requireDouble(args.get("value"), "value");
                    if (args.get("curveType") != null) {
                        attribute.setKeyframe(
                                frame, value, McpAnimationProjection.parseCurveType(args.get("curveType")));
                    } else {
                        attribute.setKeyframe(frame, value);
                    }
                    affected = 1;
                }
                case "setPoint" -> {
                    final int frame = requireInt(args.get("frame"), "frame");
                    final float x = (float) requireDouble(args.get("x"), "x");
                    final float y = (float) requireDouble(args.get("y"), "y");
                    if (args.get("pointCorner") != null) {
                        attribute.setKeyframe(frame, x, y, requireBool(args.get("pointCorner"), "pointCorner"));
                    } else {
                        attribute.setKeyframe(frame, x, y);
                    }
                    affected = 1;
                }
                case "setPointCorner" -> {
                    attribute.setPointCorner(
                            requireInt(args.get("frame"), "frame"),
                            requireBool(args.get("pointCorner"), "pointCorner"));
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
                    final AnimationAttribute source = McpAnimationProjection.resolveAttribute(
                            scene, null, requireText(args.get("sourceAttributeGuid"), "sourceAttributeGuid"));
                    affected = attribute.copyKeyframesFrom(source, Boolean.TRUE.equals(args.get("replace")));
                }
                case "applyCurveType" -> {
                    final AnimationCurveType curveType = McpAnimationProjection.parseCurveType(args.get("curveType"));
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
                case "setForceFixSmoothHandle" -> {
                    attribute.setForceFixSmoothHandle(
                            requireInt(args.get("frame"), "frame"),
                            requireBool(args.get("forceFixSmoothHandle"), "forceFixSmoothHandle"));
                    affected = 1;
                }
                case "record" -> {
                    final AnimationCurveType curveType = args.get("curveType") != null
                            ? McpAnimationProjection.parseCurveType(args.get("curveType"))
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
                case "setFade" -> {
                    final boolean hasIn = args.containsKey("fadeInMillis");
                    final boolean hasOut = args.containsKey("fadeOutMillis");
                    if (!hasIn && !hasOut) {
                        throw new IllegalArgumentException(
                                "setFade requires at least one of fadeInMillis or fadeOutMillis");
                    }
                    final OptionalInt inMillis =
                            hasIn ? optionalNullableInt(args.get("fadeInMillis"), "fadeInMillis") : OptionalInt.empty();
                    final OptionalInt outMillis = hasOut
                            ? optionalNullableInt(args.get("fadeOutMillis"), "fadeOutMillis")
                            : OptionalInt.empty();
                    if (hasIn && hasOut) {
                        attribute.setFadeMillis(inMillis, outMillis);
                    } else if (hasIn) {
                        attribute.setFadeInMillis(inMillis);
                    } else {
                        attribute.setFadeOutMillis(outMillis);
                    }
                    affected = 1;
                }
                default -> throw new IllegalArgumentException("Unsupported keyframe action: " + action);
            }
            return writeResult(requireText(args.get("operationId"), "operationId"), action, affected, null);
        });
    }
}
