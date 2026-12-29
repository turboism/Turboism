package dev.turboism.sdk.cubism.export;

import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Per-scene track traversal index capturing exportable attributes, user-data events, and motion3 findings.
 */
final class PreflightSceneIndex {

    final AnimationScene scene;
    final List<RuntimeAnimationExporter.ExportableAttribute> exportableAttributes;
    final List<Map.Entry<Integer, String>> trackUserDataEvents;
    final List<RuntimeExportPreflightIssue> motion3Findings;

    private PreflightSceneIndex(
            final AnimationScene scene,
            final List<RuntimeAnimationExporter.ExportableAttribute> exportableAttributes,
            final List<Map.Entry<Integer, String>> trackUserDataEvents,
            final List<RuntimeExportPreflightIssue> motion3Findings) {
        this.scene = scene;
        this.exportableAttributes = exportableAttributes;
        this.trackUserDataEvents = trackUserDataEvents;
        this.motion3Findings = motion3Findings;
    }

    static PreflightSceneIndex capture(
            final AnimationScene scene,
            final PreflightModelIndex modelIndex,
            final boolean collectTrackUserData,
            final boolean collectMotion3Findings,
            final BooleanSupplier cancelled) {
        final List<RuntimeAnimationExporter.ExportableAttribute> exportableAttributes = new ArrayList<>();
        final List<Map.Entry<Integer, String>> trackUserDataEvents =
                collectTrackUserData ? new ArrayList<>() : List.of();
        final List<RuntimeExportPreflightIssue> motion3Findings =
                collectMotion3Findings ? new ArrayList<>() : List.of();
        final String sceneId = scene.guid() == null ? "" : scene.guid();
        visitTracks(
                scene,
                sceneId,
                RuntimeExportPreflightEngine.safeList(scene::tracks),
                true,
                modelIndex,
                collectTrackUserData ? trackUserDataEvents : null,
                collectMotion3Findings ? motion3Findings : null,
                exportableAttributes,
                cancelled);
        if (collectTrackUserData && trackUserDataEvents.size() > 1) {
            trackUserDataEvents.sort(Map.Entry.comparingByKey());
        }
        return new PreflightSceneIndex(
                scene,
                List.copyOf(exportableAttributes),
                collectTrackUserData ? List.copyOf(trackUserDataEvents) : List.of(),
                collectMotion3Findings ? List.copyOf(motion3Findings) : List.of());
    }

    private static void visitTracks(
            final AnimationScene scene,
            final String sceneId,
            final List<AnimationTrack> tracks,
            final boolean ancestorExportable,
            final PreflightModelIndex modelIndex,
            final List<Map.Entry<Integer, String>> trackUserDataEvents,
            final List<RuntimeExportPreflightIssue> motion3Findings,
            final List<RuntimeAnimationExporter.ExportableAttribute> exportableAttributes,
            final BooleanSupplier cancelled) {
        if (tracks == null) {
            return;
        }
        for (final AnimationTrack track : tracks) {
            RuntimeExportPreflightEngine.throwIfCancelled(cancelled);
            if (track == null) {
                continue;
            }
            final boolean trackExportable = ancestorExportable && track.visible() && !track.muted();
            final int trackStartFrame = trackExportable ? track.startFrame() : 0;
            if (trackExportable && trackUserDataEvents != null) {
                for (final Map.Entry<Integer, String> entry : RuntimeExportPreflightEngine.safeMap(
                                track::userDataEvents)
                        .entrySet()) {
                    trackUserDataEvents.add(Map.entry(entry.getKey() + trackStartFrame, entry.getValue()));
                }
            }
            final List<AnimationAttribute> attributes = RuntimeExportPreflightEngine.safeList(track::attributes);
            for (final AnimationAttribute attr : attributes) {
                RuntimeExportPreflightEngine.throwIfCancelled(cancelled);
                if (attr == null) {
                    continue;
                }
                final boolean scalarKind =
                        attr.kind() == AnimationAttributeKind.FLOAT || attr.kind() == AnimationAttributeKind.INTEGER;
                List<AnimationKeyframe> capturedKeyframes = null;
                if (motion3Findings != null) {
                    if (attr.parameterId().isPresent()) {
                        final String paramId = attr.parameterId().orElseThrow().value();
                        if (!modelIndex.parameterIds.contains(paramId)) {
                            motion3Findings.add(new RuntimeExportPreflightIssue(
                                    RuntimeExportPreflightStage.MOTION3,
                                    paramId,
                                    "parameter",
                                    attr.name(),
                                    "MOTION3_UNRESOLVED_PARAMETER_REF",
                                    RuntimeExportPreflightSeverity.ERROR,
                                    "Animation scene '" + scene.name() + "' references unknown parameter '" + paramId
                                            + "'.",
                                    "Create parameter '" + paramId + "' on the model or remove its animation curve.",
                                    List.of(sceneId, paramId)));
                        }
                    }
                    if (attr.partId().isPresent()) {
                        final String partId = attr.partId().orElseThrow().value();
                        if (!modelIndex.partIds.contains(partId)) {
                            motion3Findings.add(new RuntimeExportPreflightIssue(
                                    RuntimeExportPreflightStage.MOTION3,
                                    partId,
                                    "part",
                                    attr.name(),
                                    "MOTION3_UNRESOLVED_PART_REF",
                                    RuntimeExportPreflightSeverity.ERROR,
                                    "Animation scene '" + scene.name() + "' references unknown part '" + partId + "'.",
                                    "Create part '" + partId + "' on the model or remove its PartOpacity curve.",
                                    List.of(sceneId, partId)));
                        }
                    }
                    if (scalarKind) {
                        capturedKeyframes = RuntimeExportPreflightEngine.safeList(attr::keyframes);
                        validateAttributeCurve(scene, sceneId, attr, capturedKeyframes, motion3Findings, cancelled);
                    }
                }
                if (trackExportable && attr.active()) {
                    exportableAttributes.add(
                            new RuntimeAnimationExporter.ExportableAttribute(attr, trackStartFrame, capturedKeyframes));
                }
            }
            visitTracks(
                    scene,
                    sceneId,
                    RuntimeExportPreflightEngine.safeList(track::children),
                    trackExportable,
                    modelIndex,
                    trackUserDataEvents,
                    motion3Findings,
                    exportableAttributes,
                    cancelled);
        }
    }

    private static void validateAttributeCurve(
            final AnimationScene scene,
            final String sceneId,
            final AnimationAttribute attr,
            final List<AnimationKeyframe> keys,
            final List<RuntimeExportPreflightIssue> findings,
            final BooleanSupplier cancelled) {
        if (keys.isEmpty()) {
            return;
        }
        final String targetId = attr.parameterId()
                .map(ParameterId::value)
                .orElseGet(() -> attr.partId().map(p -> p.value()).orElse(attr.id()));
        final String objectKind = attr.parameterId().isPresent() ? "parameter" : "animation_attribute";
        Set<Integer> seenFrames = null;
        int prevFrame = Integer.MIN_VALUE;
        boolean hasPrev = false;
        for (int i = 0; i < keys.size(); i++) {
            RuntimeExportPreflightEngine.throwIfCancelled(cancelled);
            final AnimationKeyframe key = keys.get(i);
            final int frame = key.frame();
            final boolean duplicate;
            if (seenFrames != null) {
                duplicate = !seenFrames.add(frame);
            } else if (!hasPrev || frame > prevFrame) {
                prevFrame = frame;
                hasPrev = true;
                duplicate = false;
            } else if (frame == prevFrame) {
                duplicate = true;
            } else {
                seenFrames = new HashSet<>(keys.size());
                for (int j = 0; j < i; j++) {
                    seenFrames.add(keys.get(j).frame());
                }
                duplicate = !seenFrames.add(frame);
            }
            if (duplicate) {
                findings.add(new RuntimeExportPreflightIssue(
                        RuntimeExportPreflightStage.MOTION3,
                        targetId,
                        objectKind,
                        attr.name(),
                        "MOTION3_CURVE_DUPLICATE_FRAME",
                        RuntimeExportPreflightSeverity.ERROR,
                        "Curve '" + targetId + "' in scene '" + scene.name() + "' has duplicate keyframe at frame "
                                + frame + ".",
                        "Deduplicate keyframes at frame " + frame + " on curve '" + targetId + "'.",
                        List.of(sceneId, targetId)));
            }
            if (key.value().isPresent() && !Double.isFinite(key.value().getAsDouble())) {
                findings.add(new RuntimeExportPreflightIssue(
                        RuntimeExportPreflightStage.MOTION3,
                        targetId,
                        objectKind,
                        attr.name(),
                        "MOTION3_CURVE_UNEXPRESSIBLE",
                        RuntimeExportPreflightSeverity.ERROR,
                        "Curve '" + targetId + "' in scene '" + scene.name()
                                + "' has non-finite keyframe value at frame " + frame + ".",
                        "Replace the non-finite keyframe value on curve '" + targetId + "'.",
                        List.of(targetId)));
            }
            validateBezierHandle(scene, attr, targetId, objectKind, key.inHandle(), "in", findings);
            validateBezierHandle(scene, attr, targetId, objectKind, key.outHandle(), "out", findings);
        }
    }

    private static void validateBezierHandle(
            final AnimationScene scene,
            final AnimationAttribute attr,
            final String targetId,
            final String objectKind,
            final Optional<AnimationBezierHandle> handleOpt,
            final String side,
            final List<RuntimeExportPreflightIssue> findings) {
        if (handleOpt.isEmpty()) {
            return;
        }
        final AnimationBezierHandle handle = handleOpt.orElseThrow();
        if (!Double.isFinite(handle.frame()) || !Double.isFinite(handle.value())) {
            findings.add(new RuntimeExportPreflightIssue(
                    RuntimeExportPreflightStage.MOTION3,
                    targetId,
                    objectKind,
                    attr.name(),
                    "MOTION3_CURVE_UNEXPRESSIBLE",
                    RuntimeExportPreflightSeverity.ERROR,
                    "Curve '" + targetId + "' in scene '" + scene.name() + "' has non-finite " + side
                            + " bezier handle.",
                    "Reset or adjust the bezier handle on curve '" + targetId + "'.",
                    List.of(targetId)));
        }
    }
}
