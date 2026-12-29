package dev.turboism.plugin.mcp.domain.animation;

import static dev.turboism.plugin.mcp.domain.animation.McpAnimationDomain.*;

import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationBezierHandlePair;
import dev.turboism.sdk.cubism.model.AnimationCurveTools;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationEasingPreset;
import dev.turboism.sdk.cubism.model.AnimationEyeBlinkEffect;
import dev.turboism.sdk.cubism.model.AnimationFormAnimation;
import dev.turboism.sdk.cubism.model.AnimationFormEditEffect;
import dev.turboism.sdk.cubism.model.AnimationFormKeyframe;
import dev.turboism.sdk.cubism.model.AnimationFormObjectSnapshot;
import dev.turboism.sdk.cubism.model.AnimationFormObjectTrack;
import dev.turboism.sdk.cubism.model.AnimationFormPatch;
import dev.turboism.sdk.cubism.model.AnimationFormPoint;
import dev.turboism.sdk.cubism.model.AnimationFormScope;
import dev.turboism.sdk.cubism.model.AnimationFormState;
import dev.turboism.sdk.cubism.model.AnimationIntervalCapabilities;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationKeyframeBatchOperation;
import dev.turboism.sdk.cubism.model.AnimationLipSyncEffect;
import dev.turboism.sdk.cubism.model.AnimationParamCtrlGroupsEffect;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationSceneTrackSettings;
import dev.turboism.sdk.cubism.model.AnimationTemplate;
import dev.turboism.sdk.cubism.model.AnimationTemplateRow;
import dev.turboism.sdk.cubism.model.AnimationTextStyle;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.AnimationTrackMotionSyncState;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Set;

final class McpAnimationProjection {
    private McpAnimationProjection() {}

    record ParsedBatch(
            List<AnimationKeyframeBatchOperation> operations,
            List<String> closedAttributes,
            List<Map<String, Object>> skippedAttributes,
            boolean hasCloseLoop) {}

    static ParsedBatch parseBatchOperations(final AnimationScene scene, final Object raw) {
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException("operations must be an array");
        }
        if (list.size() > AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS) {
            throw new IllegalArgumentException("operations size (" + list.size() + ") exceeds maximum of "
                    + AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS);
        }
        final List<AnimationKeyframeBatchOperation> parsed = new ArrayList<>(list.size());
        final List<String> closedAttributes = new ArrayList<>();
        final List<Map<String, Object>> skippedAttributes = new ArrayList<>();
        boolean hasCloseLoop = false;
        int materializedBudget = 0;
        for (int i = 0; i < list.size(); i++) {
            final Object entry = list.get(i);
            if (!(entry instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("operations[" + i + "] must be an object");
            }
            final String action = requireText(map.get("action"), "operations[" + i + "].action");
            final String attributeGuid = requireText(map.get("attributeGuid"), "operations[" + i + "].attributeGuid");
            switch (action) {
                case "setScalar" -> {
                    final int frame = requireInt(map.get("frame"), "operations[" + i + "].frame");
                    final double value = requireDouble(map.get("value"), "operations[" + i + "].value");
                    final Optional<AnimationCurveType> curveType = map.get("curveType") == null
                            ? Optional.empty()
                            : Optional.of(parseCurveType(map.get("curveType")));
                    parsed.add(new AnimationKeyframeBatchOperation.SetScalar(attributeGuid, frame, value, curveType));
                }
                case "setPoint" -> {
                    final int frame = requireInt(map.get("frame"), "operations[" + i + "].frame");
                    final float x = (float) requireDouble(map.get("x"), "operations[" + i + "].x");
                    final float y = (float) requireDouble(map.get("y"), "operations[" + i + "].y");
                    parsed.add(new AnimationKeyframeBatchOperation.SetPoint(attributeGuid, frame, x, y));
                }
                case "remove" -> {
                    final int frame = requireInt(map.get("frame"), "operations[" + i + "].frame");
                    parsed.add(new AnimationKeyframeBatchOperation.RemoveKeyframe(attributeGuid, frame));
                }
                case "setCurveType" -> {
                    final int frame = requireInt(map.get("frame"), "operations[" + i + "].frame");
                    final AnimationCurveType curveType = parseCurveType(map.get("curveType"));
                    parsed.add(new AnimationKeyframeBatchOperation.SetCurveType(attributeGuid, frame, curveType));
                }
                case "setBezierHandles" -> {
                    final int frame = requireInt(map.get("frame"), "operations[" + i + "].frame");
                    final AnimationBezierHandle inHandle = optionalHandle(map.get("inHandle"));
                    final AnimationBezierHandle outHandle = optionalHandle(map.get("outHandle"));
                    parsed.add(new AnimationKeyframeBatchOperation.SetBezierHandles(
                            attributeGuid, frame, Optional.ofNullable(inHandle), Optional.ofNullable(outHandle)));
                }
                case "setForceFixSmoothHandle" -> {
                    final int frame = requireInt(map.get("frame"), "operations[" + i + "].frame");
                    final boolean forceFixSmoothHandle =
                            requireBool(map.get("forceFixSmoothHandle"), "operations[" + i + "].forceFixSmoothHandle");
                    parsed.add(new AnimationKeyframeBatchOperation.SetForceFixSmoothHandle(
                            attributeGuid, frame, forceFixSmoothHandle));
                }
                case "applyEasingPreset" -> {
                    final int startFrame = requireInt(map.get("startFrame"), "operations[" + i + "].startFrame");
                    final int endFrame = requireInt(map.get("endFrame"), "operations[" + i + "].endFrame");
                    final AnimationEasingPreset preset = parseEasingPreset(map.get("preset"));
                    final AnimationBezierHandlePair preview = preset.mapHandles(startFrame, 0.0, endFrame, 1.0);
                    if (preview.outHandle().frame() < startFrame
                            || preview.outHandle().frame() > endFrame
                            || preview.inHandle().frame() < startFrame
                            || preview.inHandle().frame() > endFrame) {
                        throw new IllegalArgumentException("Out-of-bounds easing handles for preset: " + preset);
                    }
                    materializedBudget++;
                    parsed.add(new AnimationKeyframeBatchOperation.ApplyEasingPreset(
                            attributeGuid, startFrame, endFrame, preset));
                }
                case "tidyHandles" -> {
                    final int startFrame = requireInt(map.get("startFrame"), "operations[" + i + "].startFrame");
                    final int endFrame = requireInt(map.get("endFrame"), "operations[" + i + "].endFrame");
                    materializedBudget++;
                    parsed.add(new AnimationKeyframeBatchOperation.TidyHandles(attributeGuid, startFrame, endFrame));
                }
                case "applyFrameStep" -> {
                    final int startFrame = requireInt(map.get("startFrame"), "operations[" + i + "].startFrame");
                    final int endFrame = requireInt(map.get("endFrame"), "operations[" + i + "].endFrame");
                    final int stepFrames = requireInt(map.get("stepFrames"), "operations[" + i + "].stepFrames");
                    materializedBudget += AnimationCurveTools.frameStepSampleCount(startFrame, endFrame, stepFrames);
                    parsed.add(new AnimationKeyframeBatchOperation.ApplyFrameStep(
                            attributeGuid, startFrame, endFrame, stepFrames));
                }
                case "closeLoop" -> {
                    hasCloseLoop = true;
                    final int startFrame = map.get("startFrame") == null
                            ? scene.startFrame()
                            : requireInt(map.get("startFrame"), "operations[" + i + "].startFrame");
                    final int endFrame = map.get("endFrame") == null
                            ? scene.startFrame() + scene.durationFrames()
                            : requireInt(map.get("endFrame"), "operations[" + i + "].endFrame");
                    if (endFrame <= startFrame) {
                        throw new IllegalArgumentException(
                                "endFrame (" + endFrame + ") must be greater than startFrame (" + startFrame + ")");
                    }
                    final AnimationCurveTools.LoopAnchor anchor = map.get("anchor") == null
                            ? AnimationCurveTools.LoopAnchor.MATCH_START
                            : parseLoopAnchor(map.get("anchor"));
                    final boolean alignTangents = map.get("alignTangents") == null
                            || requireBool(map.get("alignTangents"), "operations[" + i + "].alignTangents");
                    if ("*".equals(attributeGuid)) {
                        materializedBudget += expandWildcardCloseLoop(
                                scene.tracks(),
                                startFrame,
                                endFrame,
                                anchor,
                                alignTangents,
                                parsed,
                                closedAttributes,
                                skippedAttributes);
                    } else {
                        materializedBudget += 2;
                        parsed.add(new AnimationKeyframeBatchOperation.CloseLoop(
                                attributeGuid, startFrame, endFrame, anchor, alignTangents));
                        closedAttributes.add(attributeGuid);
                    }
                }
                default -> throw new IllegalArgumentException("Unsupported batch keyframe action: " + action);
            }
            if (parsed.size() > AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS) {
                throw new IllegalArgumentException("expanded operations size (" + parsed.size()
                        + ") exceeds maximum of " + AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS);
            }
            if (materializedBudget > AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS) {
                throw new IllegalArgumentException("materialized keyframe budget (" + materializedBudget
                        + ") exceeds maximum of " + AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS);
            }
        }
        return new ParsedBatch(
                List.copyOf(parsed), List.copyOf(closedAttributes), List.copyOf(skippedAttributes), hasCloseLoop);
    }

    static int expandWildcardCloseLoop(
            final List<AnimationTrack> tracks,
            final int sceneStartFrame,
            final int sceneEndFrame,
            final AnimationCurveTools.LoopAnchor anchor,
            final boolean alignTangents,
            final List<AnimationKeyframeBatchOperation> parsed,
            final List<String> closedAttributes,
            final List<Map<String, Object>> skippedAttributes) {
        int addedBudget = 0;
        for (final AnimationTrack track : tracks) {
            if (track.kind() == AnimationTrackKind.SOUND) {
                for (final AnimationAttribute attr : track.attributes()) {
                    skippedAttributes.add(Map.of("attributeGuid", attr.guid(), "reason", "SOUND_TRACK"));
                }
            } else {
                final int localStart = sceneStartFrame - track.startFrame();
                final int localEnd = sceneEndFrame - track.startFrame();
                for (final AnimationAttribute attr : track.attributes()) {
                    if (!attr.editable()) {
                        skippedAttributes.add(Map.of("attributeGuid", attr.guid(), "reason", "NOT_EDITABLE"));
                        continue;
                    }
                    if (attr.kind() == AnimationAttributeKind.OTHER) {
                        skippedAttributes.add(Map.of("attributeGuid", attr.guid(), "reason", "UNSUPPORTED_KIND"));
                        continue;
                    }
                    if (attr.keyframes().isEmpty()) {
                        skippedAttributes.add(Map.of("attributeGuid", attr.guid(), "reason", "NO_KEYFRAMES"));
                        continue;
                    }
                    parsed.add(new AnimationKeyframeBatchOperation.CloseLoop(
                            attr.guid(), localStart, localEnd, anchor, alignTangents));
                    closedAttributes.add(attr.guid());
                    addedBudget += 2;
                }
            }
            addedBudget += expandWildcardCloseLoop(
                    track.children(),
                    sceneStartFrame,
                    sceneEndFrame,
                    anchor,
                    alignTangents,
                    parsed,
                    closedAttributes,
                    skippedAttributes);
        }
        return addedBudget;
    }

    static AnimationCurveTools.LoopAnchor parseLoopAnchor(final Object raw) {
        final String name = requireText(raw, "anchor");
        try {
            return AnimationCurveTools.LoopAnchor.valueOf(name);
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException("Invalid loop anchor: " + name, failure);
        }
    }

    static AnimationEasingPreset parseEasingPreset(final Object raw) {
        final String name = requireText(raw, "preset");
        try {
            return AnimationEasingPreset.valueOf(name);
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException("Invalid easing preset: " + name, failure);
        }
    }

    static Set<String> allowedExtensionsForTrackKind(final AnimationTrackKind kind) {
        return switch (kind) {
            case SOUND -> SOUND_EXTENSIONS;
            case IMAGE, GUIDE_IMAGE -> IMAGE_EXTENSIONS;
            case LIVE2D_MODEL -> MODEL_EXTENSIONS;
            case MOC3 -> MOC3_EXTENSIONS;
            default -> throw new IllegalArgumentException("Track kind " + kind + " does not accept a file grant");
        };
    }

    static AnimationFormScope parseFormScope(final Object raw) {
        final String name = requireText(raw, "scope");
        try {
            return AnimationFormScope.valueOf(name);
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException("Invalid scope: " + name, failure);
        }
    }

    static List<AnimationFormPoint> parseFormPoints(final Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            throw new IllegalArgumentException("points must be a non-empty array");
        }
        final List<AnimationFormPoint> points = new ArrayList<>(list.size());
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("points entry must be an object");
            }
            final float x = (float) requireDouble(map.get("x"), "point.x");
            final float y = (float) requireDouble(map.get("y"), "point.y");
            points.add(new AnimationFormPoint(x, y));
        }
        return points;
    }

    static Map<String, Object> projectFormObjectTrack(
            final AnimationFormObjectSnapshot snapshot,
            final boolean includeSampledInterpolation,
            final boolean includeLegacyPoints) {
        final AnimationFormObjectTrack track = snapshot.track();
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("objectGuid", track.objectGuid());
        out.put("objectName", track.objectName());
        out.put("scope", track.scope().name());
        out.put("parentDeformerGuid", track.parentDeformerGuid().orElse(null));
        out.put("topologyMatched", track.topologyMatched().orElse(null));
        out.put(
                "keyframes",
                track.keyframes().stream()
                        .map(kf -> projectFormKeyframe(kf, includeLegacyPoints))
                        .toList());
        out.put(
                "timeRemapping",
                snapshot.timeRemappingAttribute()
                        .map(attr -> projectAttribute(attr, true, false))
                        .orElse(null));
        if (includeSampledInterpolation) {
            final Map<String, Object> projectedState = snapshot.interpolatedFormState()
                    .map(McpAnimationProjection::projectFormState)
                    .orElse(null);
            if (includeLegacyPoints) {
                out.put("interpolatedForm", projectedState != null ? projectedState.get("points") : null);
            }
            out.put("interpolatedFormState", projectedState);
        }
        return out;
    }

    static Map<String, Object> projectFormKeyframe(
            final AnimationFormKeyframe keyframe, final boolean includeLegacyPoints) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("frame", keyframe.frame());
        final Map<String, Object> targetStateMap = keyframe.targetState()
                .map(McpAnimationProjection::projectFormState)
                .orElse(null);
        final Map<String, Object> originalStateMap = keyframe.originalState()
                .map(McpAnimationProjection::projectFormState)
                .orElse(null);
        if (includeLegacyPoints) {
            out.put(
                    "points",
                    targetStateMap != null ? targetStateMap.get("points") : projectFormPoints(keyframe.points()));
            out.put(
                    "originalPoints",
                    originalStateMap != null
                            ? originalStateMap.get("points")
                            : projectFormPoints(keyframe.originalPoints()));
        }
        if (targetStateMap != null) {
            out.put("targetState", targetStateMap);
        }
        if (originalStateMap != null) {
            out.put("originalState", originalStateMap);
        }
        return out;
    }

    static Map<String, Object> projectFormState(final AnimationFormState state) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("points", projectFormPoints(state.points()));
        state.drawOrder().ifPresent(value -> out.put("drawOrder", value));
        state.opacity().ifPresent(value -> out.put("opacity", value));
        state.multiplyColor().ifPresent(value -> out.put("multiplyColor", projectFormColor(value)));
        state.screenColor().ifPresent(value -> out.put("screenColor", projectFormColor(value)));
        state.rotation().ifPresent(value -> out.put("rotation", projectRotationDeformerForm(value)));
        state.artPathPoints().ifPresent(value -> out.put("artPathPoints", projectArtPathPoints(value)));
        return out;
    }

    static Map<String, Object> projectFormColor(final Color color) {
        return Map.of("red", color.red(), "green", color.green(), "blue", color.blue(), "alpha", color.alpha());
    }

    static Map<String, Object> projectRotationDeformerForm(final RotationDeformerForm rotation) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("angle", rotation.angle());
        out.put("originX", rotation.originX());
        out.put("originY", rotation.originY());
        out.put("scale", rotation.scale());
        out.put("reflectedX", rotation.reflectedX());
        out.put("reflectedY", rotation.reflectedY());
        return out;
    }

    static List<Map<String, Object>> projectArtPathPoints(final List<ArtPathPoint> points) {
        return points.stream()
                .map(pt -> {
                    final Map<String, Object> entry = new LinkedHashMap<>();
                    pt.pointId().ifPresent(id -> entry.put("pointId", id));
                    entry.put("x", pt.position().x());
                    entry.put("y", pt.position().y());
                    entry.put("width", pt.width());
                    entry.put("opacity", pt.opacity());
                    entry.put("color", projectFormColor(pt.color()));
                    entry.put("corner", pt.corner());
                    return entry;
                })
                .toList();
    }

    static boolean hasExtendedFormPatchArgs(final Map<String, Object> args) {
        return args.get("drawOrder") != null
                || args.get("opacity") != null
                || args.get("multiplyColor") != null
                || args.get("screenColor") != null
                || args.get("rotation") != null
                || args.get("artPathPoints") != null;
    }

    static AnimationFormPatch parseFormPatch(final Map<String, Object> args) {
        final AnimationFormPatch.Builder builder = AnimationFormPatch.builder();
        if (args.get("points") != null) {
            builder.points(parseFormPoints(args.get("points")));
        }
        if (args.get("drawOrder") != null) {
            builder.drawOrder(requireInt(args.get("drawOrder"), "drawOrder"));
        }
        if (args.get("opacity") != null) {
            builder.opacity((float) requireDouble(args.get("opacity"), "opacity"));
        }
        if (args.get("multiplyColor") != null) {
            builder.multiplyColor(parseFormColor(args.get("multiplyColor"), "multiplyColor"));
        }
        if (args.get("screenColor") != null) {
            builder.screenColor(parseFormColor(args.get("screenColor"), "screenColor"));
        }
        if (args.get("rotation") != null) {
            builder.rotation(parseRotationDeformerForm(args.get("rotation")));
        }
        if (args.get("artPathPoints") != null) {
            builder.artPathPoints(parseArtPathPoints(args.get("artPathPoints")));
        }
        return builder.build();
    }

    static Color parseFormColor(final Object raw, final String fieldName) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(fieldName + " must be an object");
        }
        final float red = (float) requireDouble(map.get("red"), fieldName + ".red");
        final float green = (float) requireDouble(map.get("green"), fieldName + ".green");
        final float blue = (float) requireDouble(map.get("blue"), fieldName + ".blue");
        final float alpha =
                map.get("alpha") != null ? (float) requireDouble(map.get("alpha"), fieldName + ".alpha") : 1.0f;
        return new Color(red, green, blue, alpha);
    }

    static RotationDeformerForm parseRotationDeformerForm(final Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("rotation must be an object");
        }
        return new RotationDeformerForm(
                (float) requireDouble(map.get("angle"), "rotation.angle"),
                (float) requireDouble(map.get("originX"), "rotation.originX"),
                (float) requireDouble(map.get("originY"), "rotation.originY"),
                (float) requireDouble(map.get("scale"), "rotation.scale"),
                requireBool(map.get("reflectedX"), "rotation.reflectedX"),
                requireBool(map.get("reflectedY"), "rotation.reflectedY"));
    }

    static List<ArtPathPoint> parseArtPathPoints(final Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            throw new IllegalArgumentException("artPathPoints must be a non-empty array");
        }
        final List<ArtPathPoint> result = new ArrayList<>(list.size());
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("artPathPoints entry must be an object");
            }
            final Optional<String> pointId = Optional.ofNullable(optionalText(map.get("pointId")));
            final float x = (float) requireDouble(map.get("x"), "artPathPoint.x");
            final float y = (float) requireDouble(map.get("y"), "artPathPoint.y");
            final float width = (float) requireDouble(map.get("width"), "artPathPoint.width");
            final float opacity = (float) requireDouble(map.get("opacity"), "artPathPoint.opacity");
            final Color color = map.get("color") != null
                    ? parseFormColor(map.get("color"), "artPathPoint.color")
                    : ArtPathPoint.DEFAULT_COLOR;
            final boolean corner = Boolean.TRUE.equals(map.get("corner"));
            result.add(new ArtPathPoint(pointId, new Point2(x, y), width, opacity, color, corner));
        }
        return result;
    }

    static List<Map<String, Object>> projectFormPoints(final List<AnimationFormPoint> points) {
        return points.stream()
                .map(pt -> Map.<String, Object>of("x", pt.x(), "y", pt.y()))
                .toList();
    }

    static AnimationScene resolveScene(final AnimationDocument document, final String sceneGuid) {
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

    static AnimationTrack resolveTrack(final AnimationScene scene, final String trackGuid) {
        final AnimationTrack found = findTrack(scene.tracks(), trackGuid);
        if (found == null) {
            throw new NoSuchElementException("Animation track not found: " + trackGuid);
        }
        return found;
    }

    static AnimationTrack findTrack(final List<AnimationTrack> tracks, final String trackGuid) {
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

    static AnimationAttribute resolveAttribute(
            final AnimationScene scene, final String trackGuid, final String attributeGuid) {
        final List<AnimationTrack> searchRoots =
                trackGuid != null ? List.of(resolveTrack(scene, trackGuid)) : scene.tracks();
        final AnimationAttribute found = findAttribute(searchRoots, attributeGuid);
        if (found == null) {
            throw new NoSuchElementException("Animation attribute not found: " + attributeGuid);
        }
        return found;
    }

    static AnimationAttribute findAttribute(final List<AnimationTrack> tracks, final String attributeGuid) {
        for (AnimationTrack track : tracks) {
            for (AnimationAttribute attribute : track.attributes()) {
                if (attributeGuid.equals(attribute.guid())) {
                    return attribute;
                }
            }
            final Optional<AnimationFormAnimation> formAnim = track.formAnimation();
            if (formAnim.isPresent()) {
                final AnimationFormAnimation fa = formAnim.get();
                for (AnimationFormObjectTrack objectTrack : fa.tracks()) {
                    final Optional<AnimationAttribute> timeRemap =
                            fa.timeRemappingAttribute(objectTrack.objectGuid(), objectTrack.scope());
                    if (timeRemap.isPresent()
                            && attributeGuid.equals(timeRemap.get().guid())) {
                        return timeRemap.get();
                    }
                }
            }
            final AnimationAttribute nested = findAttribute(track.children(), attributeGuid);
            if (nested != null) {
                return nested;
            }
        }
        return null;
    }

    static Map<String, Object> projectScene(
            final AnimationScene scene,
            final boolean includeKeyframes,
            final boolean includeFormAnimation,
            final boolean includeCapabilities) {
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
        out.put("defaultPartCurveType", scene.defaultPartCurveType().name());
        out.put("lockMarker", scene.lockMarker());
        out.put("freezeMode", scene.freezeMode());
        out.put("freezePos", scene.freezePos());
        out.put("fixAspect", scene.fixAspect());
        out.put("exportMotionFile", scene.exportMotionFile());
        Boolean loopMotionEditAssist;
        try {
            loopMotionEditAssist = scene.loopMotionEditAssist();
        } catch (final UnsupportedOperationException unavailable) {
            loopMotionEditAssist = null;
        }
        out.put("loopMotionEditAssist", loopMotionEditAssist);
        out.put(
                "tracks",
                scene.tracks().stream()
                        .map(track -> projectTrack(track, includeKeyframes, includeFormAnimation, includeCapabilities))
                        .toList());
        return out;
    }

    static Map<String, Object> projectSceneTrackSettings(final AnimationSceneTrackSettings settings) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("workAreaReferenced", settings.workAreaReferenced());
        out.put("timeRemapped", settings.timeRemapped());
        out.put("resourceSceneStartFrame", settings.resourceSceneStartFrame());
        out.put("resourceSceneEndFrame", settings.resourceSceneEndFrame());
        out.put("resourceSceneDuration", settings.resourceSceneDuration());
        out.put("timeRemapRangeMin", settings.timeRemapRangeMin());
        out.put("timeRemapRangeMax", settings.timeRemapRangeMax());
        final Map<String, Object> size = new LinkedHashMap<>();
        size.put("width", settings.resourceSceneSize().width());
        size.put("height", settings.resourceSceneSize().height());
        out.put("resourceSceneSize", size);
        out.put("timeRemapAttributeId", settings.timeRemapAttributeId().orElse(null));
        return out;
    }

    static Map<String, Object> projectMotionSyncState(final AnimationTrackMotionSyncState state) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put(
                "accessibleSettingId",
                state.accessibleSetting().map(s -> s.id()).orElse(null));
        out.put("accessibleSettingTemporary", state.accessibleSettingTemporary());
        out.put("hasTemporarySettings", state.hasTemporarySettings());
        out.put(
                "referredSettingIds",
                state.referredSettings().stream().map(s -> s.id()).toList());
        out.put(
                "temporarySettingIds",
                state.temporarySettings().stream().map(s -> s.id()).toList());
        return out;
    }

    static Map<String, Object> projectTrack(
            final AnimationTrack track,
            final boolean includeKeyframes,
            final boolean includeFormAnimation,
            final boolean includeCapabilities) {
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
        out.put("guide", track.guide());
        out.put("soloSwitch", track.soloSwitch());
        out.put("soloOrVisible", track.soloOrVisible());
        out.put("internalOffset", track.internalOffset());
        final Point2 originPoint = track.originPoint();
        if (originPoint != null) {
            final Map<String, Object> originMap = new LinkedHashMap<>();
            originMap.put("x", originPoint.x());
            originMap.put("y", originPoint.y());
            out.put("originPoint", originMap);
        } else {
            out.put("originPoint", null);
        }
        out.put("linkedModelGuid", track.linkedModelGuid().orElse(null));
        out.put("linkedSceneGuid", track.linkedSceneGuid().orElse(null));
        out.put("textContent", track.textContent().orElse(null));
        out.put(
                "textStyle",
                track.textStyle().map(McpAnimationProjection::projectTextStyle).orElse(null));
        final Map<String, String> userDataEvents = new LinkedHashMap<>();
        track.userDataEvents().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> userDataEvents.put(String.valueOf(entry.getKey()), entry.getValue()));
        out.put("userDataEvents", userDataEvents);
        out.put(
                "eyeBlinkEffect",
                track.eyeBlinkEffect()
                        .map(McpAnimationProjection::projectEyeBlink)
                        .orElse(null));
        out.put(
                "lipSyncEffect",
                track.lipSyncEffect()
                        .map(McpAnimationProjection::projectLipSync)
                        .orElse(null));
        out.put(
                "formEditEffect",
                track.formEditEffect()
                        .map(McpAnimationProjection::projectFormEdit)
                        .orElse(null));
        out.put(
                "paramCtrlGroupsEffect",
                track.paramCtrlGroupsEffect()
                        .map(effect -> projectParamCtrlGroupsEffect(effect, includeKeyframes, includeCapabilities))
                        .orElse(null));
        out.put(
                "sceneTrackSettings",
                track.sceneTrackSettings()
                        .map(McpAnimationProjection::projectSceneTrackSettings)
                        .orElse(null));
        Map<String, Object> motionSyncState;
        try {
            motionSyncState = track.motionSyncState()
                    .map(McpAnimationProjection::projectMotionSyncState)
                    .orElse(null);
        } catch (final UnsupportedOperationException unavailable) {
            motionSyncState = null;
        }
        out.put("motionSyncState", motionSyncState);
        if (includeFormAnimation) {
            out.put(
                    "formAnimation",
                    track.formAnimation()
                            .map(formAnim ->
                                    formAnim
                                            .readObjectSnapshots(Optional.empty(), Optional.empty(), Optional.empty())
                                            .stream()
                                            .map(snapshot -> projectFormObjectTrack(snapshot, false, false))
                                            .toList())
                            .orElse(null));
        }
        out.put(
                "attributes",
                track.attributes().stream()
                        .map(attr -> projectAttribute(attr, includeKeyframes, includeCapabilities))
                        .toList());
        out.put(
                "children",
                track.children().stream()
                        .map(child -> projectTrack(child, includeKeyframes, includeFormAnimation, includeCapabilities))
                        .toList());
        return out;
    }

    static Map<String, Object> projectParamCtrlGroupsEffect(
            final AnimationParamCtrlGroupsEffect effect,
            final boolean includeKeyframes,
            final boolean includeCapabilities) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("active", effect.active());
        out.put("name", effect.name());
        out.put(
                "groups",
                effect.groups().stream()
                        .map(group -> projectParamCtrlGroup(group, includeKeyframes, includeCapabilities))
                        .toList());
        out.put(
                "markerAttributes",
                effect.markerAttributes().stream()
                        .map(attr -> projectAttribute(attr, includeKeyframes, includeCapabilities))
                        .toList());
        return out;
    }

    static Map<String, Object> projectParamCtrlGroup(
            final AnimationParamCtrlGroupsEffect.Group group,
            final boolean includeKeyframes,
            final boolean includeCapabilities) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("headControllerGuid", group.headControllerGuid());
        out.put("expanded", group.expanded());
        out.put("controllerGuids", group.controllerGuids());
        out.put(
                "blendAttribute",
                group.blendAttribute()
                        .map(attr -> projectAttribute(attr, includeKeyframes, includeCapabilities))
                        .orElse(null));
        return out;
    }

    static Map<String, Object> projectAttribute(
            final AnimationAttribute attribute, final boolean includeKeyframes, final boolean includeCapabilities) {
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
        out.put(
                "fadeInMillis",
                attribute.fadeInMillis().isPresent() ? attribute.fadeInMillis().getAsInt() : null);
        out.put(
                "fadeOutMillis",
                attribute.fadeOutMillis().isPresent()
                        ? attribute.fadeOutMillis().getAsInt()
                        : null);
        if (includeCapabilities) {
            out.put("intervalCapabilities", projectIntervalCapabilities(attribute.intervalCapabilities()));
        }
        if (includeKeyframes) {
            out.put(
                    "keyframes",
                    attribute.keyframes().stream()
                            .map(McpAnimationProjection::projectKeyframe)
                            .toList());
        }
        return out;
    }

    static Map<String, Object> projectIntervalCapabilities(final AnimationIntervalCapabilities capabilities) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("supportsInterpolation", capabilities.supportsInterpolation());
        out.put("supportsEasingPreset", capabilities.supportsEasingPreset());
        out.put("supportsFrameStep", capabilities.supportsFrameStep());
        out.put("supportsHandleTools", capabilities.supportsHandleTools());
        out.put("readOnlyReason", capabilities.readOnlyReason().orElse(null));
        return out;
    }

    static Map<String, Object> projectKeyframe(final AnimationKeyframe keyframe) {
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
                keyframe.inHandle().map(McpAnimationProjection::projectHandle).orElse(null));
        out.put(
                "outHandle",
                keyframe.outHandle().map(McpAnimationProjection::projectHandle).orElse(null));
        out.put("forceFixSmoothHandle", keyframe.forceFixSmoothHandle().orElse(null));
        return out;
    }

    static Map<String, Object> projectHandle(final AnimationBezierHandle handle) {
        return Map.of("frame", handle.frame(), "value", handle.value(), "corner", handle.corner());
    }

    static AnimationCurveType parseCurveType(final Object raw) {
        final String name = requireText(raw, "curveType");
        try {
            return AnimationCurveType.valueOf(name);
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException("Invalid curveType: " + name, failure);
        }
    }

    static AnimationTrackKind parseTrackKind(final Object raw) {
        final String name = requireText(raw, "trackKind");
        try {
            return AnimationTrackKind.valueOf(name);
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException("Invalid trackKind: " + name, failure);
        }
    }

    static String requireString(final Object raw, final String name) {
        if (!(raw instanceof String text)) {
            throw new IllegalArgumentException(name + " must be a string");
        }
        return text;
    }

    static AnimationBezierHandle optionalHandle(final Object raw) {
        if (raw == null) {
            return null;
        }
        return requireHandle(raw, "handle");
    }

    static AnimationBezierHandle requireHandle(final Object raw, final String name) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(name + " must be an object");
        }
        final float frame = (float) requireDouble(map.get("frame"), name + ".frame");
        final double value = requireDouble(map.get("value"), name + ".value");
        final boolean corner = requireBool(map.get("corner"), name + ".corner");
        return new AnimationBezierHandle(frame, value, corner);
    }

    static String optionalText(final Object raw) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof String text)) {
            throw new IllegalArgumentException("Expected string value");
        }
        return text;
    }

    static String requireText(final Object raw, final String name) {
        if (!(raw instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException(name + " must be a non-blank string");
        }
        return text.strip();
    }

    static int requireInt(final Object raw, final String name) {
        if (!(raw instanceof Number number)
                || !Double.isFinite(number.doubleValue())
                || number.doubleValue() != Math.floor(number.doubleValue())) {
            throw new IllegalArgumentException(name + " must be an integer");
        }
        return number.intValue();
    }

    static double requireDouble(final Object raw, final String name) {
        if (!(raw instanceof Number number) || !Double.isFinite(number.doubleValue())) {
            throw new IllegalArgumentException(name + " must be a finite number");
        }
        return number.doubleValue();
    }

    static boolean requireBool(final Object raw, final String name) {
        if (!(raw instanceof Boolean value)) {
            throw new IllegalArgumentException(name + " must be a boolean");
        }
        return value;
    }

    static Map<String, Object> projectBookmarkTrack(
            final AnimationParameterBookmarkService.ParameterBookmarkTrackSnapshot track) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("trackGuid", track.trackGuid());
        out.put("trackName", track.trackName());
        out.put(
                "labels",
                track.labels().stream()
                        .map(McpAnimationProjection::projectBookmarkLabel)
                        .toList());
        return out;
    }

    static Map<String, Object> projectBookmarkLabel(
            final AnimationParameterBookmarkService.ParameterBookmarkSnapshot label) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("index", label.index());
        out.put("title", label.title());
        out.put("paramIds", label.paramIds().stream().map(ParameterId::value).toList());
        out.put("trackPosition", projectPoint(label.position().trackPosition()));
        out.put("canvasPosition", projectPoint(label.position().canvasPosition()));
        out.put("viewPosition", projectPoint(label.position().viewPosition()));
        out.put("windowX", label.position().windowX());
        out.put("windowY", label.position().windowY());
        return out;
    }

    static Map<String, Object> projectBookmarkCopyTarget(
            final AnimationParameterBookmarkService.ParameterBookmarkCopyTarget target) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("trackGuid", target.trackGuid());
        out.put("copiedTitles", target.copiedTitles());
        out.put("skippedReasons", target.skippedReasons());
        out.put(
                "missingParameters",
                target.missingParameters().stream().map(ParameterId::value).toList());
        return out;
    }

    static Map<String, Object> projectPoint(final Point2 point) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("x", point.x());
        out.put("y", point.y());
        return out;
    }

    static AnimationParameterBookmarkService.ParameterBookmarkPosition parseBookmarkPosition(
            final Map<String, Object> args) {
        return new AnimationParameterBookmarkService.ParameterBookmarkPosition(
                parsePoint(args.get("trackPosition")),
                parsePoint(args.get("canvasPosition")),
                parsePoint(args.get("viewPosition")),
                optionalIntOrZero(args.get("windowX")),
                optionalIntOrZero(args.get("windowY")));
    }

    static Point2 parsePoint(final Object raw) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("Label coordinates must be objects with x and y");
        }
        return new Point2((float) requireDouble(map.get("x"), "x"), (float) requireDouble(map.get("y"), "y"));
    }

    static int optionalIntOrZero(final Object raw) {
        return raw == null ? 0 : requireInt(raw, "windowPosition");
    }

    static List<String> requireTextList(final Object raw, final String name) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            throw new IllegalArgumentException(name + " must be a non-empty array");
        }
        final List<String> values = new ArrayList<>(list.size());
        for (final Object item : list) {
            values.add(requireText(item, name + "[]"));
        }
        return List.copyOf(values);
    }

    static List<Integer> parseIntegerList(final Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException("labelIndices must be an array");
        }
        final List<Integer> values = new ArrayList<>(list.size());
        for (final Object item : list) {
            values.add(requireInt(item, "labelIndices[]"));
        }
        return List.copyOf(values);
    }

    static AnimationParameterBookmarkService.ParameterBookmarkConflictPolicy parseConflictPolicy(final Object raw) {
        if (raw == null) {
            return AnimationParameterBookmarkService.ParameterBookmarkConflictPolicy.SKIP_DUPLICATE_PARAMETERS;
        }
        final String name = requireText(raw, "conflictPolicy");
        for (final AnimationParameterBookmarkService.ParameterBookmarkConflictPolicy policy :
                AnimationParameterBookmarkService.ParameterBookmarkConflictPolicy.values()) {
            if (policy.name().equals(name)) {
                return policy;
            }
        }
        throw new IllegalArgumentException("Unsupported conflictPolicy: " + name);
    }

    static Map<String, Object> projectEyeBlink(final AnimationEyeBlinkEffect effect) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("active", effect.active());
        out.put("name", effect.name());
        out.put(
                "targetParameterIds",
                effect.targetParameterIds().stream().map(ParameterId::value).toList());
        out.put("invert", effect.invert());
        out.put("relative", effect.relative());
        return out;
    }

    static Map<String, Object> projectLipSync(final AnimationLipSyncEffect effect) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("active", effect.active());
        out.put("name", effect.name());
        out.put(
                "targetParameterIds",
                effect.targetParameterIds().stream().map(ParameterId::value).toList());
        out.put("syncTrackGuid", effect.syncTrackGuid().orElse(null));
        out.put("invert", effect.invert());
        out.put("relative", effect.relative());
        return out;
    }

    static Map<String, Object> projectFormEdit(final AnimationFormEditEffect effect) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("applyEditResult", effect.applyEditResult());
        out.put("localFormAnimation", effect.localFormAnimation());
        out.put("flattenView", effect.flattenView());
        return out;
    }

    static Map<String, Object> projectTemplateRow(final AnimationTemplateRow row) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("attributeId", row.attributeId());
        out.put(
                "keyframes",
                row.keyframes().stream()
                        .map(McpAnimationProjection::projectKeyframe)
                        .toList());
        out.put("rangeMin", row.rangeMin().isPresent() ? row.rangeMin().getAsDouble() : null);
        out.put("rangeMax", row.rangeMax().isPresent() ? row.rangeMax().getAsDouble() : null);
        out.put("orderNumber", row.orderNumber().isPresent() ? row.orderNumber().getAsInt() : null);
        return out;
    }

    static AnimationTemplate parseTemplate(final Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("template must be an object");
        }
        final int startFrame = requireInt(map.get("startFrame"), "template.startFrame");
        final int endFrame = requireInt(map.get("endFrame"), "template.endFrame");
        final Object rawRows = map.get("rows");
        if (!(rawRows instanceof List<?> list)) {
            throw new IllegalArgumentException("template.rows must be an array");
        }
        final List<AnimationTemplateRow> rows = new ArrayList<>(list.size());
        for (final Object item : list) {
            if (!(item instanceof Map<?, ?> rowMap)) {
                throw new IllegalArgumentException("template.rows entries must be objects");
            }
            final String attrId = requireText(rowMap.get("attributeId"), "row.attributeId");
            final Object rawKfs = rowMap.get("keyframes");
            if (!(rawKfs instanceof List<?> kfList)) {
                throw new IllegalArgumentException("row.keyframes must be an array");
            }
            final List<AnimationKeyframe> keyframes = new ArrayList<>(kfList.size());
            for (final Object kfObj : kfList) {
                if (!(kfObj instanceof Map<?, ?> kfMap)) {
                    throw new IllegalArgumentException("row.keyframes entries must be objects");
                }
                final int frame = requireInt(kfMap.get("frame"), "keyframe.frame");
                final Object ptObj = kfMap.get("pointValue");
                if (ptObj instanceof Map<?, ?> ptMap) {
                    final float px = (float) requireDouble(ptMap.get("x"), "pointValue.x");
                    final float py = (float) requireDouble(ptMap.get("y"), "pointValue.y");
                    keyframes.add(AnimationKeyframe.point(frame, px, py));
                } else {
                    final double val = requireDouble(kfMap.get("value"), "keyframe.value");
                    final Object rawCt = kfMap.get("curveType");
                    if (rawCt == null) {
                        keyframes.add(AnimationKeyframe.scalar(frame, val));
                    } else {
                        final AnimationCurveType ct = parseCurveType(rawCt);
                        final AnimationBezierHandle inH = optionalHandle(kfMap.get("inHandle"));
                        final AnimationBezierHandle outH = optionalHandle(kfMap.get("outHandle"));
                        final Boolean forceFixSmoothHandle = kfMap.get("forceFixSmoothHandle") == null
                                ? null
                                : requireBool(kfMap.get("forceFixSmoothHandle"), "keyframe.forceFixSmoothHandle");
                        keyframes.add(AnimationKeyframe.scalar(
                                frame,
                                val,
                                ct,
                                Optional.ofNullable(inH),
                                Optional.ofNullable(outH),
                                Optional.ofNullable(forceFixSmoothHandle)));
                    }
                }
            }
            final OptionalDouble rangeMin = rowMap.get("rangeMin") == null
                    ? OptionalDouble.empty()
                    : OptionalDouble.of(requireDouble(rowMap.get("rangeMin"), "row.rangeMin"));
            final OptionalDouble rangeMax = rowMap.get("rangeMax") == null
                    ? OptionalDouble.empty()
                    : OptionalDouble.of(requireDouble(rowMap.get("rangeMax"), "row.rangeMax"));
            final OptionalInt orderNumber = optionalNullableInt(rowMap.get("orderNumber"), "row.orderNumber");
            rows.add(new AnimationTemplateRow(attrId, keyframes, rangeMin, rangeMax, orderNumber));
        }
        return new AnimationTemplate(startFrame, endFrame, rows);
    }

    static Map<String, Object> projectTextStyle(final AnimationTextStyle style) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("fontName", style.fontName());
        out.put("fontStyle", style.fontStyle());
        out.put("fontSize", style.fontSize());
        out.put("fillColor", projectRgbaColor(style.fillColor()));
        out.put("strokeColor", projectRgbaColor(style.strokeColor()));
        out.put("strokeWidth", style.strokeWidth());
        out.put("lineFeed", style.lineFeed());
        out.put("verticalLine", style.verticalLine());
        out.put("textAlign", style.textAlign().name());
        out.put("cap", style.cap());
        out.put("join", style.join());
        out.put("miterLimit", style.miterLimit());
        return out;
    }

    static Map<String, Object> projectRgbaColor(final Color color) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("red", color.red());
        out.put("green", color.green());
        out.put("blue", color.blue());
        out.put("alpha", color.alpha());
        return out;
    }

    static AnimationTextStyle parseTextStyle(final Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("textStyle must be an object");
        }
        final String fontName = requireText(map.get("fontName"), "textStyle.fontName");
        final int fontStyle = requireInt(map.get("fontStyle"), "textStyle.fontStyle");
        final float fontSize = (float) requireDouble(map.get("fontSize"), "textStyle.fontSize");
        final Color fillColor = parseRgbaColor(map.get("fillColor"), "textStyle.fillColor");
        final Color strokeColor = parseRgbaColor(map.get("strokeColor"), "textStyle.strokeColor");
        final float strokeWidth = (float) requireDouble(map.get("strokeWidth"), "textStyle.strokeWidth");
        final float lineFeed = (float) requireDouble(map.get("lineFeed"), "textStyle.lineFeed");
        final boolean verticalLine = requireBool(map.get("verticalLine"), "textStyle.verticalLine");
        final AnimationTextStyle.TextAlignment textAlign = parseTextAlignment(map.get("textAlign"));
        final int cap = requireInt(map.get("cap"), "textStyle.cap");
        final int join = requireInt(map.get("join"), "textStyle.join");
        final float miterLimit = (float) requireDouble(map.get("miterLimit"), "textStyle.miterLimit");
        return new AnimationTextStyle(
                fontName,
                fontStyle,
                fontSize,
                fillColor,
                strokeColor,
                strokeWidth,
                lineFeed,
                verticalLine,
                textAlign,
                cap,
                join,
                miterLimit);
    }

    static Color parseRgbaColor(final Object raw, final String name) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(name + " must be an object with red, green, blue, and alpha");
        }
        final float red = (float) requireDouble(map.get("red"), name + ".red");
        final float green = (float) requireDouble(map.get("green"), name + ".green");
        final float blue = (float) requireDouble(map.get("blue"), name + ".blue");
        final float alpha = (float) requireDouble(map.get("alpha"), name + ".alpha");
        return new Color(red, green, blue, alpha);
    }

    static AnimationTextStyle.TextAlignment parseTextAlignment(final Object raw) {
        final String name = requireText(raw, "textStyle.textAlign");
        try {
            return AnimationTextStyle.TextAlignment.valueOf(name);
        } catch (final IllegalArgumentException failure) {
            throw new IllegalArgumentException("Invalid textStyle.textAlign: " + name, failure);
        }
    }

    static Point2 parseOriginPoint(final Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("originPoint must be an object with numeric x and y");
        }
        final float x = (float) requireDouble(map.get("x"), "originPoint.x");
        final float y = (float) requireDouble(map.get("y"), "originPoint.y");
        if (!Float.isFinite(x) || !Float.isFinite(y)) {
            throw new IllegalArgumentException("originPoint coordinates must be finite floats");
        }
        return new Point2(x, y);
    }

    static List<ParameterId> parseParameterIds(final Object raw) {
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException("targetParameterIds must be an array");
        }
        final List<ParameterId> ids = new ArrayList<>(list.size());
        for (final Object item : list) {
            ids.add(new ParameterId(requireText(item, "targetParameterIds[]")));
        }
        return List.copyOf(ids);
    }

    static OptionalInt optionalNullableInt(final Object raw, final String name) {
        if (raw == null) {
            return OptionalInt.empty();
        }
        return OptionalInt.of(requireInt(raw, name));
    }
}
