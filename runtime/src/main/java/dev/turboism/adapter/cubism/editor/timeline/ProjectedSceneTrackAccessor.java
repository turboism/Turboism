package dev.turboism.adapter.cubism.editor.timeline;

import static dev.turboism.adapter.cubism.editor.timeline.TimelineProjectionValues.KeyData;

import dev.turboism.adapter.cubism.editor.timeline.EditorTimelinePointSupport.TimelineTransactionIndex;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Shared live track traversal, metadata, keyframe, and Bezier handle accessor for {@link ProjectedScene}. */
final class ProjectedSceneTrackAccessor {

    private final ProjectedScene scene;
    private final EditorTimelineAccessCore core;

    ProjectedSceneTrackAccessor(final ProjectedScene scene) {
        this.scene = scene;
        this.core = scene.core;
    }

    void writeKeyframe(final AnimationAttributeKind kind, final Object nativeAttr, final AnimationKeyframe kf) {
        if (kind == AnimationAttributeKind.POINT) {
            final Point2 pt = kf.pointValue().orElseThrow();
            core.handles().trackCurve().attrPtSetValueAuto().invoke(nativeAttr, kf.frame(), pt.x(), pt.y());
            return;
        }
        final double val = kf.value().orElseThrow();
        if (kind == AnimationAttributeKind.INTEGER) {
            core.handles().trackCurve().attrISetValueAuto().invoke(nativeAttr, kf.frame(), val);
            return;
        }
        final Object curveConst = core.curveTypeConstant(kf.curveType().orElse(AnimationCurveType.LINEAR));
        core.setFloatKeyframeWithCurveType(nativeAttr, kf.frame(), val, curveConst);
    }

    void writeBezierHandles(
            final Object sequence,
            final int frame,
            final AnimationBezierHandle inHandle,
            final AnimationBezierHandle outHandle) {
        writeBezierState(sequence, frame, inHandle, outHandle, null);
    }

    void writeBezierState(
            final Object sequence,
            final int frame,
            final AnimationBezierHandle inHandle,
            final AnimationBezierHandle outHandle,
            final Boolean forceFixSmoothHandle) {
        if (inHandle == null && outHandle == null && forceFixSmoothHandle == null) {
            return;
        }
        final Object point = core.handles().trackCurve().mutableSequencePoint().invoke(sequence, frame);
        if (point == null) {
            throw new IllegalStateException("Keyframe disappeared before bezier handle write at frame " + frame);
        }
        core.requireInstance(
                "cubism.editor-model.bezier-point.class", point, "Editor animation bezier point is invalid.");
        if (inHandle != null) {
            writeControlPoint(core.handles().trackCurve().bezierPointPrev().invoke(point), inHandle);
        }
        if (outHandle != null) {
            writeControlPoint(core.handles().trackCurve().bezierPointNext().invoke(point), outHandle);
        }
        if (forceFixSmoothHandle != null) {
            core.handles().trackCurve().bezierPointSetForceFixSmoothHandle().invoke(point, forceFixSmoothHandle);
        }
    }

    void writePointCorners(
            final Object nativeAttr, final List<AnimationKeyframe> keyframes, final TimelineTransactionIndex txIndex) {
        Object pointSequence = null;
        boolean dirty = false;
        for (final AnimationKeyframe kf : keyframes) {
            if (kf.pointCorner().isEmpty()) {
                continue;
            }
            if (pointSequence == null) {
                pointSequence = EditorTimelinePointSupport.pointSequence(core, nativeAttr);
                if (pointSequence == null) {
                    throw new IllegalStateException("Editor animation point attribute sequence is not mutable.");
                }
            }
            final Object point = txIndex.findPointTns(pointSequence, kf.frame());
            if (point == null) {
                throw new IllegalStateException(
                        "Keyframe disappeared before point corner write at frame " + kf.frame());
            }
            core.handles()
                    .pointCurve()
                    .ptTnsSetCorner()
                    .invoke(point, kf.pointCorner().get());
            dirty = true;
        }
        if (dirty) {
            core.handles().pointCurve().xyTnsSequenceSetDirty().invoke(pointSequence);
        }
    }

    boolean matchesForceFixSmoothHandlePoint(final Object bezierPoint, final boolean expected) {
        core.requireInstance(
                "cubism.editor-model.bezier-point.class", bezierPoint, "Editor animation bezier point is invalid.");
        return core.flag(
                        core.handles()
                                .trackCurve()
                                .bezierPointForceFixSmoothHandle()
                                .invoke(bezierPoint),
                        "Editor animation bezier force-fix smooth handle")
                == expected;
    }

    boolean matchesPointCorner(
            final Object nativeAttr,
            final int frame,
            final boolean expected,
            final TimelineTransactionIndex verifyIndex) {
        final Object pointSequence = EditorTimelinePointSupport.pointSequence(core, nativeAttr);
        if (pointSequence == null) {
            return false;
        }
        return EditorTimelinePointSupport.matchesPointCorner(
                core, verifyIndex.pointTnsByFrame(pointSequence), frame, expected);
    }

    private void writeControlPoint(final Object controlPoint, final AnimationBezierHandle handle) {
        if (controlPoint == null) {
            throw new IllegalStateException("Bezier control point is unavailable for handle write.");
        }
        core.requireInstance(
                "cubism.editor-model.bezier-ctrl-point.class",
                controlPoint,
                "Editor animation bezier control point is invalid.");
        core.handles().trackCurve().bezierCtrlPointSetPos().invoke(controlPoint, handle.frame());
        core.handles().trackCurve().bezierCtrlPointSetValue().invoke(controlPoint, handle.value());
        core.handles().trackCurve().bezierCtrlPointSetCorner().invoke(controlPoint, handle.corner());
    }

    List<AnimationKeyframe> readLiveKeyframes(final ProjectedAttribute pa) {
        final List<KeyData> keys = pa.captureKeys();
        final List<AnimationKeyframe> result = new ArrayList<>(keys.size());
        for (final KeyData key : keys) {
            if (pa.kind() == AnimationAttributeKind.POINT) {
                result.add(AnimationKeyframe.point(
                        key.frame(), key.pointX(), key.pointY(), Optional.ofNullable(key.pointCorner())));
            } else {
                final AnimationBezierHandle inH = key.inHandle() == null
                        ? null
                        : new AnimationBezierHandle(
                                key.inHandle().frame(),
                                key.inHandle().value(),
                                key.inHandle().corner());
                final AnimationBezierHandle outH = key.outHandle() == null
                        ? null
                        : new AnimationBezierHandle(
                                key.outHandle().frame(),
                                key.outHandle().value(),
                                key.outHandle().corner());
                final AnimationCurveType curve = key.curveType() != null
                        ? key.curveType()
                        : (pa.kind() == AnimationAttributeKind.INTEGER
                                ? AnimationCurveType.STEP
                                : AnimationCurveType.LINEAR);
                result.add(AnimationKeyframe.scalar(
                        key.frame(),
                        key.value(),
                        curve,
                        Optional.ofNullable(inH),
                        Optional.ofNullable(outH),
                        Optional.ofNullable(key.forceFixSmoothHandle())));
            }
        }
        return result;
    }

    void collectLiveTracks(
            final List<AnimationTrack> sourceTracks,
            final Map<String, ProjectedTrack> trackByGuid,
            final Map<String, ProjectedAttribute> attrByGuid) {
        collectLiveTracks(sourceTracks, trackByGuid, attrByGuid, null, null);
    }

    void collectLiveTracks(
            final List<AnimationTrack> sourceTracks,
            final Map<String, ProjectedTrack> trackByGuid,
            final Map<String, ProjectedAttribute> attrByGuid,
            final Map<String, Map<String, ProjectedAttribute>> paramAttrByTrackAndParamId) {
        collectLiveTracks(sourceTracks, trackByGuid, attrByGuid, paramAttrByTrackAndParamId, null);
    }

    void collectLiveTracksWithOwners(
            final List<AnimationTrack> sourceTracks,
            final Map<String, ProjectedTrack> trackByGuid,
            final Map<String, ProjectedTrack> attrOwnerByGuid,
            final Map<String, ProjectedAttribute> attrByGuid) {
        collectLiveTracks(sourceTracks, trackByGuid, attrByGuid, null, attrOwnerByGuid);
    }

    private void collectLiveTracks(
            final List<AnimationTrack> sourceTracks,
            final Map<String, ProjectedTrack> trackByGuid,
            final Map<String, ProjectedAttribute> attrByGuid,
            final Map<String, Map<String, ProjectedAttribute>> paramAttrByTrackAndParamId,
            final Map<String, ProjectedTrack> attrOwnerByGuid) {
        for (final AnimationTrack track : sourceTracks) {
            if (track instanceof ProjectedTrack pt) {
                trackByGuid.put(pt.guid(), pt);
                final Map<String, ProjectedAttribute> byParam = paramAttrByTrackAndParamId != null
                        ? paramAttrByTrackAndParamId.computeIfAbsent(pt.guid(), k -> new LinkedHashMap<>())
                        : null;
                for (final AnimationAttribute attr : pt.attributes()) {
                    if (attr instanceof ProjectedAttribute pa) {
                        attrByGuid.put(pa.guid(), pa);
                        if (byParam != null && pa.parameterId().isPresent()) {
                            byParam.put(pa.parameterId().get().value(), pa);
                        }
                        if (attrOwnerByGuid != null) {
                            attrOwnerByGuid.put(pa.guid(), pt);
                        }
                    }
                }
            }
            collectLiveTracks(track.children(), trackByGuid, attrByGuid, paramAttrByTrackAndParamId, attrOwnerByGuid);
        }
    }

    boolean readLiveBezierRestricted() {
        if (!core.handles().sceneMovie().hasSceneSourceMovieInfo()
                || !core.handles().sceneMovie().hasMovieInfoBezierRestricted()) {
            return false;
        }
        final Object info = core.handles().sceneMovie().sceneSourceMovieInfo().invoke(scene.sceneSource);
        if (info == null) {
            return false;
        }
        final Object flag =
                core.handles().sceneMovie().movieInfoBezierRestricted().invoke(info);
        return flag instanceof Boolean b && b;
    }

    int readTrackStart(final Object trackSource, final int fallback) {
        if (!core.handles().trackCurve().hasTrackSourceStart()) {
            return fallback;
        }
        final Object raw = core.handles().trackCurve().trackSourceStart().invoke(trackSource);
        return raw instanceof Number n ? n.intValue() : fallback;
    }

    int readTrackDuration(final Object trackSource, final int fallback) {
        if (!core.handles().trackCurve().hasTrackSourceDuration()) {
            return fallback;
        }
        final Object raw = core.handles().trackCurve().trackSourceDuration().invoke(trackSource);
        return raw instanceof Number n ? n.intValue() : fallback;
    }

    boolean readTrackEditable(final Object trackSource, final boolean fallback) {
        if (!core.handles().trackCurve().hasTrackSourceEditable()) {
            return fallback;
        }
        final Object raw = core.handles().trackCurve().trackSourceEditable().invoke(trackSource);
        return raw instanceof Boolean b ? b : fallback;
    }

    boolean readAttributeEditable(final Object nativeAttr, final boolean fallback) {
        if (!core.handles().trackCurve().hasAttrEditable()) {
            return fallback;
        }
        final Object raw = core.handles().trackCurve().attrEditable().invoke(nativeAttr);
        return raw instanceof Boolean b ? b : fallback;
    }
}
