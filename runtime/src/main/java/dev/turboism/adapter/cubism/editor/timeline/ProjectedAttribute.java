package dev.turboism.adapter.cubism.editor.timeline;

import static dev.turboism.adapter.cubism.editor.timeline.TimelineProjectionValues.*;
import static dev.turboism.adapter.cubism.editor.timeline.TimelineTrackBindingSupport.*;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.timeline.attribute.ProjectedAttributePropertiesSupport;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationIntervalCapabilities;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Set;

final class ProjectedAttribute implements AnimationAttribute {

    final EditorTimelineAccessCore core;
    final Object attribute;
    final Object trackSource;
    final Object sceneSource;
    final Object fileContent;
    final String id;
    private final String name;
    private final String guid;
    private final String effectId;
    final Optional<ParameterId> parameterId;
    private final Optional<PartId> partId;
    final AnimationAttributeKind kind;
    private final boolean active;
    final boolean editable;
    private final List<AnimationKeyframe> keyframes;
    final boolean invalidateFormAnimationOnMutation;

    ProjectedAttribute(
            final EditorTimelineAccessCore core,
            final Object attribute,
            final Object trackSource,
            final Object sceneSource,
            final Object fileContent,
            final String id,
            final String name,
            final String guid,
            final String effectId,
            final Optional<ParameterId> parameterId,
            final Optional<PartId> partId,
            final AnimationAttributeKind kind,
            final boolean active,
            final boolean editable,
            final List<AnimationKeyframe> keyframes) {
        this(
                core,
                attribute,
                trackSource,
                sceneSource,
                fileContent,
                id,
                name,
                guid,
                effectId,
                parameterId,
                partId,
                kind,
                active,
                editable,
                keyframes,
                false);
    }

    ProjectedAttribute(
            final EditorTimelineAccessCore core,
            final Object attribute,
            final Object trackSource,
            final Object sceneSource,
            final Object fileContent,
            final String id,
            final String name,
            final String guid,
            final String effectId,
            final Optional<ParameterId> parameterId,
            final Optional<PartId> partId,
            final AnimationAttributeKind kind,
            final boolean active,
            final boolean editable,
            final List<AnimationKeyframe> keyframes,
            final boolean invalidateFormAnimationOnMutation) {
        this.core = core;
        this.attribute = attribute;
        this.trackSource = trackSource;
        this.sceneSource = sceneSource;
        this.fileContent = fileContent;
        this.id = id;
        this.name = name;
        this.guid = guid;
        this.effectId = effectId;
        this.parameterId = parameterId;
        this.partId = partId;
        this.kind = kind;
        this.active = active;
        this.editable = editable;
        this.keyframes = keyframes;
        this.invalidateFormAnimationOnMutation = invalidateFormAnimationOnMutation;
    }

    Runnable attributeMutation(final Runnable mutation) {
        if (!invalidateFormAnimationOnMutation) {
            return mutation;
        }
        return () -> {
            mutation.run();
            AnimationBakingBridge.invalidateForFormAnimationMutation(trackSource);
        };
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public String guid() {
        return guid;
    }

    @Override
    public String effectId() {
        return effectId;
    }

    @Override
    public Optional<ParameterId> parameterId() {
        return parameterId;
    }

    @Override
    public Optional<PartId> partId() {
        return partId;
    }

    @Override
    public AnimationAttributeKind kind() {
        return kind;
    }

    @Override
    public boolean active() {
        return active;
    }

    @Override
    public void setActive(final boolean active) {
        core.requireWriteAuthorization();
        EditorHostThread.dispatch("Cubism animation attribute active write", () -> {
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            core.write(
                    sceneDocument,
                    attribute,
                    "Turboism: Set Animation Attribute Active",
                    attributeMutation(
                            () -> core.handles().trackCurve().attrSetActive().invoke(attribute, active)),
                    () -> core.flag(
                                    core.handles().trackCurve().attrActive().invoke(attribute),
                                    "Editor animation attribute active")
                            == active);
            return null;
        });
    }

    @Override
    public boolean editable() {
        return editable;
    }

    private ProjectedAttributePropertiesSupport properties() {
        return new ProjectedAttributePropertiesSupport(
                new ProjectedAttributePropertiesSupport.HostAccess(
                        core::requireCurrent,
                        core::requireWriteAuthorization,
                        attr -> core.requireInstance(
                                "cubism.editor-model.attr.class", attr, "Editor animation attribute is invalid."),
                        core::flag,
                        core::unavailable,
                        (label, mutation, verifier) -> core.write(
                                core.sceneDocument(fileContent, sceneSource),
                                attribute,
                                label,
                                attributeMutation(mutation),
                                verifier),
                        () -> core.handles().attributeProperties(),
                        () -> core.handles().trackCurve().attrSetFreezeMode(),
                        () -> core.handles().trackCurve().attrFReadOnly()),
                attribute,
                kind);
    }

    @Override
    public void setEditable(final boolean editable) {
        properties().setEditable(editable);
    }

    @Override
    public boolean freezeMode() {
        return properties().freezeMode();
    }

    @Override
    public void setFreezeMode(final boolean freezeMode) {
        properties().setFreezeMode(freezeMode);
    }

    @Override
    public boolean shyMode() {
        return properties().shyMode();
    }

    @Override
    public void setShyMode(final boolean shyMode) {
        properties().setShyMode(shyMode);
    }

    @Override
    public AdaptType adaptType() {
        return properties().adaptType();
    }

    @Override
    public void setAdaptType(final AdaptType adaptType) {
        properties().setAdaptType(adaptType);
    }

    @Override
    public boolean repeat() {
        return properties().repeat();
    }

    @Override
    public void setRepeat(final boolean repeat) {
        properties().setRepeat(repeat);
    }

    @Override
    public OptionalDouble repeatMin() {
        return properties().repeatMin();
    }

    @Override
    public OptionalDouble repeatMax() {
        return properties().repeatMax();
    }

    @Override
    public void setRepeatRange(final float min, final float max) {
        properties().setRepeatRange(min, max);
    }

    @Override
    public boolean readOnly() {
        return properties().readOnly();
    }

    @Override
    public void setReadOnly(final boolean readOnly) {
        properties().setReadOnly(readOnly);
    }

    @Override
    public List<AnimationKeyframe> keyframes() {
        return keyframes;
    }

    @Override
    public void setKeyframe(final int frame, final double value) {
        EditorHostThread.dispatch("Cubism animation keyframe write", () -> {
            setKeyframeOnEdt(frame, value);
            return null;
        });
    }

    private void setKeyframeOnEdt(final int frame, final double value) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("keyframe value must be finite");
        }
        validateScalarWritable();
        final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
        core.writeWithLoopAssist(
                sceneDocument,
                sceneSource,
                attribute,
                "Turboism: Set Animation Keyframe",
                attributeMutation(
                        () -> core.handles().trackCurve().attrSetValueAuto().invoke(attribute, frame, value)),
                () -> matchesScalarKeyframe(frame, value));
    }

    @Override
    public int setKeyframes(final Map<Integer, Double> keyframesByFrame) {
        Objects.requireNonNull(keyframesByFrame, "keyframesByFrame");
        final Map<Integer, Double> validated = new LinkedHashMap<>(keyframesByFrame.size());
        for (final Map.Entry<Integer, Double> entry : keyframesByFrame.entrySet()) {
            final Integer frame = Objects.requireNonNull(entry.getKey(), "frame");
            final Double value = Objects.requireNonNull(entry.getValue(), "value");
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("keyframe value must be finite");
            }
            validated.put(frame, value);
        }
        return EditorHostThread.dispatch("Cubism animation keyframe batch write", () -> setKeyframesOnEdt(validated));
    }

    private int setKeyframesOnEdt(final Map<Integer, Double> keyframesByFrame) {
        validateScalarWritable();
        if (keyframesByFrame.isEmpty()) {
            return 0;
        }
        final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
        core.writeWithLoopAssist(
                sceneDocument,
                sceneSource,
                attribute,
                "Turboism: Set Animation Keyframes",
                attributeMutation(() -> {
                    for (final Map.Entry<Integer, Double> entry : keyframesByFrame.entrySet()) {
                        core.handles()
                                .trackCurve()
                                .attrSetValueAuto()
                                .invoke(attribute, entry.getKey(), entry.getValue());
                    }
                }),
                () -> {
                    final Set<Integer> actualFrameSet = new HashSet<>(core.keyframeFrames(attribute));
                    for (final Map.Entry<Integer, Double> entry : keyframesByFrame.entrySet()) {
                        if (!matchesScalarKeyframe(actualFrameSet, entry.getKey(), entry.getValue())) {
                            return false;
                        }
                    }
                    return true;
                });
        return keyframesByFrame.size();
    }

    Object nativeAttribute() {
        return attribute;
    }

    Object trackSource() {
        return trackSource;
    }

    boolean invalidatesFormAnimation() {
        return invalidateFormAnimationOnMutation;
    }

    @Override
    public AnimationIntervalCapabilities intervalCapabilities() {
        final boolean mutable = kind == AnimationAttributeKind.FLOAT
                && EditorHostThread.dispatch(
                        "Cubism animation attribute capability read", () -> core.mutableSequence(attribute) != null);
        return AnimationIntervalCapabilities.evaluate(kind, active, editable, mutable);
    }

    @Override
    public AnimationIntervalCapabilities intervalCapabilities(final int startFrame, final int endFrame) {
        final boolean mutable = kind == AnimationAttributeKind.FLOAT
                && EditorHostThread.dispatch(
                        "Cubism animation attribute capability read", () -> core.mutableSequence(attribute) != null);
        return AnimationIntervalCapabilities.evaluateInterval(kind, active, editable, mutable, startFrame, endFrame);
    }

    void validateScalarWritable() {
        if (kind == AnimationAttributeKind.POINT) {
            throw new IllegalArgumentException("point attributes require x/y keyframe values");
        }
        requireWritableAttribute();
    }

    @Override
    public void setKeyframe(final int frame, final double value, final AnimationCurveType curveType) {
        EditorHostThread.dispatch("Cubism animation keyframe write", () -> {
            setKeyframeOnEdt(frame, value, curveType);
            return null;
        });
    }

    private void setKeyframeOnEdt(final int frame, final double value, final AnimationCurveType curveType) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("keyframe value must be finite");
        }
        Objects.requireNonNull(curveType, "curveType");
        if (kind != AnimationAttributeKind.FLOAT) {
            throw new IllegalArgumentException("curve types only apply to float attributes");
        }
        requireWritableAttribute();
        if (core.mutableSequence(attribute) == null) {
            throw new IllegalStateException("Editor animation attribute sequence is not mutable.");
        }
        final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
        final Object curveConstant = core.curveTypeConstant(curveType);
        core.writeWithLoopAssist(
                sceneDocument,
                sceneSource,
                attribute,
                "Turboism: Set Animation Keyframe",
                attributeMutation(() -> core.setFloatKeyframeWithCurveType(attribute, frame, value, curveConstant)),
                () -> matchesScalarKeyframe(frame, value) && matchesCurveType(frame, curveConstant));
    }

    @Override
    public void setKeyframe(final int frame, final float x, final float y) {
        EditorHostThread.dispatch("Cubism animation keyframe write", () -> {
            setKeyframeOnEdt(frame, x, y);
            return null;
        });
    }

    private void setKeyframeOnEdt(final int frame, final float x, final float y) {
        if (!Float.isFinite(x) || !Float.isFinite(y)) {
            throw new IllegalArgumentException("keyframe coordinates must be finite");
        }
        if (kind != AnimationAttributeKind.POINT) {
            throw new IllegalArgumentException("x/y keyframes only apply to point attributes");
        }
        requireWritableAttribute();
        final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
        core.writeWithLoopAssist(
                sceneDocument,
                sceneSource,
                attribute,
                "Turboism: Set Animation Keyframe",
                attributeMutation(
                        () -> core.handles().trackCurve().attrPtSetValueAuto().invoke(attribute, frame, x, y)),
                () -> matchesPointKeyframe(frame, x, y));
    }

    @Override
    public void setKeyframe(final int frame, final float x, final float y, final boolean corner) {
        EditorHostThread.dispatch("Cubism animation keyframe write", () -> {
            setKeyframeOnEdt(frame, x, y, corner);
            return null;
        });
    }

    private void setKeyframeOnEdt(final int frame, final float x, final float y, final boolean corner) {
        if (!Float.isFinite(x) || !Float.isFinite(y)) {
            throw new IllegalArgumentException("keyframe coordinates must be finite");
        }
        if (kind != AnimationAttributeKind.POINT) {
            throw new IllegalArgumentException("x/y keyframes only apply to point attributes");
        }
        requireWritableAttribute();
        final Object sequence = EditorTimelinePointSupport.pointSequence(core, attribute);
        if (sequence == null) {
            throw new IllegalStateException("Editor animation point attribute sequence is not mutable.");
        }
        final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
        core.writeWithLoopAssist(
                sceneDocument,
                sceneSource,
                attribute,
                "Turboism: Set Animation Keyframe",
                attributeMutation(() -> {
                    core.handles().trackCurve().attrPtSetValueAuto().invoke(attribute, frame, x, y);
                    final Object point = EditorTimelinePointSupport.findPointTns(core, sequence, frame);
                    if (point == null) {
                        throw new IllegalStateException(
                                "Keyframe disappeared before point corner write at frame " + frame);
                    }
                    core.handles().pointCurve().ptTnsSetCorner().invoke(point, corner);
                    core.handles().pointCurve().xyTnsSequenceSetDirty().invoke(sequence);
                }),
                () -> matchesPointKeyframe(frame, x, y) && matchesPointCorner(sequence, frame, corner));
    }

    @Override
    public void removeKeyframe(final int frame) {
        EditorHostThread.dispatch("Cubism animation keyframe write", () -> {
            removeKeyframeOnEdt(frame);
            return null;
        });
    }

    private void removeKeyframeOnEdt(final int frame) {
        if (!core.keyframeFrames(attribute).contains(frame)) {
            return;
        }
        requireWritableAttribute();
        final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
        core.writeWithLoopAssist(
                sceneDocument,
                sceneSource,
                attribute,
                "Turboism: Remove Animation Keyframe",
                attributeMutation(
                        () -> core.handles().trackCurve().attrRemoveValueAuto().invoke(attribute, frame)),
                () -> !core.keyframeFrames(attribute).contains(frame));
    }

    @Override
    public int offsetKeyframes(final int frameDelta) {
        if (frameDelta == 0) {
            return keyframes.size();
        }
        return EditorHostThread.dispatch(
                "Cubism animation keyframe write",
                () -> transformKeyframes(
                        frame -> frame + frameDelta, KeyData::shiftedTo, "Turboism: Offset Animation Keyframes"));
    }

    @Override
    public int scaleKeyframeTimes(final double factor, final int originFrame) {
        if (!Double.isFinite(factor) || factor <= 0.0) {
            throw new IllegalArgumentException("scale factor must be positive and finite");
        }
        return EditorHostThread.dispatch(
                "Cubism animation keyframe write",
                () -> transformKeyframes(
                        frame -> originFrame + (int) Math.round((frame - originFrame) * factor),
                        (key, newFrame) -> key.scaledTo(newFrame, originFrame, factor),
                        "Turboism: Scale Animation Keyframe Times"));
    }

    @Override
    public int quantizeKeyframes(final int stepFrames) {
        if (stepFrames <= 0) {
            throw new IllegalArgumentException("step must be positive");
        }
        return EditorHostThread.dispatch(
                "Cubism animation keyframe write",
                () -> transformKeyframes(
                        frame -> (int) (Math.round(frame / (double) stepFrames) * stepFrames),
                        KeyData::shiftedTo,
                        "Turboism: Quantize Animation Keyframes"));
    }

    @Override
    public int copyKeyframesFrom(final AnimationAttribute source, final boolean replace) {
        return EditorHostThread.dispatch(
                "Cubism animation keyframe write", () -> copyKeyframesFromOnEdt(source, replace));
    }

    private int copyKeyframesFromOnEdt(final AnimationAttribute source, final boolean replace) {
        Objects.requireNonNull(source, "source");
        if (!(source instanceof ProjectedAttribute projected)) {
            throw new IllegalArgumentException("source attribute must come from an Editor animation timeline");
        }
        if (projected.kind != kind) {
            throw new IllegalArgumentException("source attribute kind " + projected.kind + " does not match " + kind);
        }
        requireWritableAttribute();
        final List<KeyData> sourceKeys = projected.captureKeys();
        if (sourceKeys.isEmpty() && !replace) {
            return 0;
        }
        final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
        core.writeWithLoopAssist(
                sceneDocument,
                sceneSource,
                attribute,
                "Turboism: Copy Animation Keyframes",
                attributeMutation(() -> replaceKeys(sourceKeys, replace)),
                () -> matchesKeyFrames(sourceKeys, replace));
        return sourceKeys.size();
    }

    @Override
    public int applyCurveType(final AnimationCurveType curveType) {
        Objects.requireNonNull(curveType, "curveType");
        return applyCurveType(curveType, Integer.MIN_VALUE, Integer.MAX_VALUE);
    }

    @Override
    public int applyCurveType(final AnimationCurveType curveType, final int fromFrame, final int toFrame) {
        return EditorHostThread.dispatch(
                "Cubism animation keyframe write", () -> applyCurveTypeOnEdt(curveType, fromFrame, toFrame));
    }

    private int applyCurveTypeOnEdt(final AnimationCurveType curveType, final int fromFrame, final int toFrame) {
        Objects.requireNonNull(curveType, "curveType");
        if (fromFrame > toFrame) {
            throw new IllegalArgumentException("fromFrame must be <= toFrame");
        }
        if (kind != AnimationAttributeKind.FLOAT) {
            throw new IllegalArgumentException("curve types only apply to float attributes");
        }
        requireWritableAttribute();
        final Object sequence = core.mutableSequence(attribute);
        if (sequence == null) {
            throw new IllegalStateException("Editor animation attribute sequence is not mutable.");
        }
        final List<Integer> targets = new ArrayList<>();
        for (int frame : core.keyframeFrames(attribute)) {
            if (frame >= fromFrame && frame <= toFrame) {
                targets.add(frame);
            }
        }
        if (targets.isEmpty()) {
            return 0;
        }
        final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
        final Object curveConstant = core.curveTypeConstant(curveType);
        core.writeWithLoopAssist(
                sceneDocument,
                sceneSource,
                attribute,
                "Turboism: Apply Animation Curve Type",
                attributeMutation(() -> {
                    for (int frame : targets) {
                        core.handles()
                                .trackCurve()
                                .mutableSequenceSetCurveType()
                                .invoke(sequence, frame, curveConstant);
                    }
                }),
                () -> {
                    for (int frame : targets) {
                        if (!matchesCurveType(sequence, frame, curveConstant)) {
                            return false;
                        }
                    }
                    return true;
                });
        return targets.size();
    }

    @Override
    public void setBezierHandles(
            final int frame, final AnimationBezierHandle inHandle, final AnimationBezierHandle outHandle) {
        if (inHandle == null && outHandle == null) {
            throw new IllegalArgumentException("at least one of inHandle or outHandle must be non-null");
        }
        EditorHostThread.dispatch("Cubism animation bezier handle write", () -> {
            setBezierHandlesOnEdt(frame, inHandle, outHandle);
            return null;
        });
    }

    private void setBezierHandlesOnEdt(
            final int frame, final AnimationBezierHandle inHandle, final AnimationBezierHandle outHandle) {
        if (kind != AnimationAttributeKind.FLOAT) {
            throw new IllegalArgumentException("bezier handles only apply to float attributes");
        }
        requireWritableAttribute();
        final Object sequence = core.mutableSequence(attribute);
        if (sequence == null) {
            throw new IllegalStateException("Editor animation attribute sequence is not mutable.");
        }
        final Object existingPoint =
                core.handles().trackCurve().mutableSequencePoint().invoke(sequence, frame);
        if (existingPoint == null) {
            throw new IllegalArgumentException("No keyframe exists at frame " + frame);
        }
        core.requireInstance(
                "cubism.editor-model.bezier-point.class", existingPoint, "Editor animation bezier point is invalid.");
        final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
        core.writeWithLoopAssist(
                sceneDocument,
                sceneSource,
                attribute,
                "Turboism: Set Animation Bezier Handles",
                attributeMutation(() -> {
                    final Object point =
                            core.handles().trackCurve().mutableSequencePoint().invoke(sequence, frame);
                    if (point == null) {
                        throw new IllegalStateException(
                                "Keyframe disappeared before bezier handle write at frame " + frame);
                    }
                    core.requireInstance(
                            "cubism.editor-model.bezier-point.class",
                            point,
                            "Editor animation bezier point is invalid.");
                    if (inHandle != null) {
                        restoreHandle(
                                core.handles().trackCurve().bezierPointPrev().invoke(point),
                                new HandleData(inHandle.frame(), inHandle.value(), inHandle.corner()));
                    }
                    if (outHandle != null) {
                        restoreHandle(
                                core.handles().trackCurve().bezierPointNext().invoke(point),
                                new HandleData(outHandle.frame(), outHandle.value(), outHandle.corner()));
                    }
                    core.handles().trackCurve().mutableSequenceForceUpdate().invoke(sequence);
                }),
                () -> matchesBezierHandles(sequence, frame, inHandle, outHandle));
    }

    @Override
    public void setForceFixSmoothHandle(final int frame, final boolean forceFixSmoothHandle) {
        EditorHostThread.dispatch("Cubism animation bezier smooth-handle lock write", () -> {
            setForceFixSmoothHandleOnEdt(frame, forceFixSmoothHandle);
            return null;
        });
    }

    private void setForceFixSmoothHandleOnEdt(final int frame, final boolean forceFixSmoothHandle) {
        if (kind != AnimationAttributeKind.FLOAT) {
            throw new IllegalArgumentException("bezier smooth-handle lock only applies to float attributes");
        }
        requireWritableAttribute();
        final Object sequence = core.mutableSequence(attribute);
        if (sequence == null) {
            throw new IllegalStateException("Editor animation attribute sequence is not mutable.");
        }
        final Object existingPoint =
                core.handles().trackCurve().mutableSequencePoint().invoke(sequence, frame);
        if (existingPoint == null) {
            throw new IllegalArgumentException("No keyframe exists at frame " + frame);
        }
        core.requireInstance(
                "cubism.editor-model.bezier-point.class", existingPoint, "Editor animation bezier point is invalid.");
        final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
        core.writeWithLoopAssist(
                sceneDocument,
                sceneSource,
                attribute,
                "Turboism: Set Animation Bezier Smooth-Handle Lock",
                attributeMutation(() -> {
                    final Object point =
                            core.handles().trackCurve().mutableSequencePoint().invoke(sequence, frame);
                    if (point == null) {
                        throw new IllegalStateException(
                                "Keyframe disappeared before bezier smooth-handle lock write at frame " + frame);
                    }
                    core.requireInstance(
                            "cubism.editor-model.bezier-point.class",
                            point,
                            "Editor animation bezier point is invalid.");
                    core.handles()
                            .trackCurve()
                            .bezierPointSetForceFixSmoothHandle()
                            .invoke(point, forceFixSmoothHandle);
                    core.handles().trackCurve().mutableSequenceForceUpdate().invoke(sequence);
                }),
                () -> matchesForceFixSmoothHandle(sequence, frame, forceFixSmoothHandle));
    }

    @Override
    public void setPointCorner(final int frame, final boolean corner) {
        EditorHostThread.dispatch("Cubism animation point corner write", () -> {
            setPointCornerOnEdt(frame, corner);
            return null;
        });
    }

    private void setPointCornerOnEdt(final int frame, final boolean corner) {
        if (kind != AnimationAttributeKind.POINT) {
            throw new IllegalArgumentException("point corner only applies to point attributes");
        }
        requireWritableAttribute();
        final Object sequence = EditorTimelinePointSupport.pointSequence(core, attribute);
        if (sequence == null) {
            throw new IllegalStateException("Editor animation point attribute sequence is not mutable.");
        }
        final Object existingPoint = EditorTimelinePointSupport.findPointTns(core, sequence, frame);
        if (existingPoint == null) {
            throw new IllegalArgumentException("No keyframe exists at frame " + frame);
        }
        final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
        core.writeWithLoopAssist(
                sceneDocument,
                sceneSource,
                attribute,
                "Turboism: Set Animation Point Corner",
                attributeMutation(() -> {
                    final Object point = EditorTimelinePointSupport.findPointTns(core, sequence, frame);
                    if (point == null) {
                        throw new IllegalStateException(
                                "Keyframe disappeared before point corner write at frame " + frame);
                    }
                    core.handles().pointCurve().ptTnsSetCorner().invoke(point, corner);
                    core.handles().pointCurve().xyTnsSequenceSetDirty().invoke(sequence);
                }),
                () -> matchesPointCorner(sequence, frame, corner));
    }

    @Override
    public void recordKeyframe(final int frame, final AnimationCurveType curveType) {
        EditorHostThread.dispatch("Cubism animation keyframe write", () -> {
            recordKeyframeOnEdt(frame, curveType);
            return null;
        });
    }

    private void recordKeyframeOnEdt(final int frame, final AnimationCurveType curveType) {
        Objects.requireNonNull(curveType, "curveType");
        core.requireEvalAuthorization();
        requireWritableAttribute();
        final Object parameterSet = modelParameterSet();
        final double value = evaluatedParameterValue(parameterSet);
        final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
        final Object curveConstant = core.curveTypeConstant(curveType);
        core.writeWithLoopAssist(
                sceneDocument,
                sceneSource,
                attribute,
                "Turboism: Record Animation Keyframe",
                attributeMutation(() -> core.setFloatKeyframeWithCurveType(attribute, frame, value, curveConstant)),
                () -> matchesScalarKeyframe(frame, value) && matchesCurveType(frame, curveConstant));
    }

    @Override
    public int bakeEvaluated(
            final int fromFrame, final int toFrame, final int stepFrames, final AnimationCurveType curveType) {
        return EditorHostThread.dispatch(
                "Cubism animation keyframe write", () -> bakeEvaluatedOnEdt(fromFrame, toFrame, stepFrames, curveType));
    }

    private int bakeEvaluatedOnEdt(
            final int fromFrame, final int toFrame, final int stepFrames, final AnimationCurveType curveType) {
        Objects.requireNonNull(curveType, "curveType");
        if (fromFrame > toFrame) {
            throw new IllegalArgumentException("fromFrame must be <= toFrame");
        }
        if (stepFrames <= 0) {
            throw new IllegalArgumentException("step must be positive");
        }
        core.requireEvalAuthorization();
        requireWritableAttribute();
        final Object sceneInstance = firstSceneInstance();
        final Object parameterSet = modelParameterSet(sceneInstance);
        final Object rootTrack =
                core.handles().sceneMovie().sceneInstanceRootTrack().invoke(sceneInstance);
        final Object time = currentTime(sceneInstance);
        final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
        final Object viewContext = viewContext(sceneDocument);
        final Object flags = core.handles().animation().newEvalFlagsCreate().construct(Boolean.FALSE);
        final int originalFrame =
                core.intValue(core.handles().sceneMovie().sceneTimeFrame().invoke(time), "Editor animation scene time");
        final List<BakedSample> samples = new ArrayList<>();
        try {
            for (long frame = fromFrame; frame <= toFrame; frame += stepFrames) {
                core.handles().sceneMovie().sceneTimeSetFrame().invoke(time, (int) frame);
                core.handles().trackCurve().trackInstanceUpdate().invoke(rootTrack, viewContext, time, flags);
                samples.add(new BakedSample((int) frame, evaluatedParameterValue(parameterSet)));
            }
        } finally {
            core.handles().sceneMovie().sceneTimeSetFrame().invoke(time, originalFrame);
        }
        final Object curveConstant = core.curveTypeConstant(curveType);
        core.writeWithLoopAssist(
                sceneDocument,
                sceneSource,
                attribute,
                "Turboism: Bake Evaluated Keyframes",
                attributeMutation(() -> {
                    for (BakedSample sample : samples) {
                        core.setFloatKeyframeWithCurveType(attribute, sample.frame(), sample.value(), curveConstant);
                    }
                }),
                () -> {
                    final Set<Integer> actualFrameSet = new HashSet<>(core.keyframeFrames(attribute));
                    for (BakedSample sample : samples) {
                        if (!matchesScalarKeyframe(actualFrameSet, sample.frame(), sample.value())) {
                            return false;
                        }
                    }
                    return true;
                });
        return samples.size();
    }

    /** First live instance of the scene this attribute animates. */
    private Object firstSceneInstance() {
        return ProjectedAttributeKeyframeSupport.of(this).firstSceneInstance();
    }

    private Object currentTime(final Object instance) {
        return ProjectedAttributeKeyframeSupport.of(this).currentTime(instance);
    }

    private Object modelParameterSet() {
        return ProjectedAttributeKeyframeSupport.of(this).modelParameterSet();
    }

    private Object modelParameterSet(final Object sceneInstance) {
        return ProjectedAttributeKeyframeSupport.of(this).modelParameterSet(sceneInstance);
    }

    private double evaluatedParameterValue(final Object parameterSet) {
        return ProjectedAttributeKeyframeSupport.of(this).evaluatedParameterValue(parameterSet);
    }

    private int transformKeyframes(
            final java.util.function.IntUnaryOperator frameTransform, final KeyframeRemap remap, final String label) {
        return ProjectedAttributeKeyframeSupport.of(this).transformKeyframes(frameTransform, remap, label);
    }

    private Object viewContext(final Object sceneDocument) {
        return ProjectedAttributeKeyframeSupport.of(this).viewContext(sceneDocument);
    }

    boolean matchesScalarKeyframe(final int frame, final double expectedValue) {
        return ProjectedAttributeKeyframeSupport.of(this).matchesScalarKeyframe(frame, expectedValue);
    }

    boolean matchesScalarKeyframe(final Set<Integer> actualFrameSet, final int frame, final double expectedValue) {
        return ProjectedAttributeKeyframeSupport.of(this).matchesScalarKeyframe(actualFrameSet, frame, expectedValue);
    }

    boolean matchesPointKeyframe(final int frame, final float expectedX, final float expectedY) {
        return ProjectedAttributeKeyframeSupport.of(this).matchesPointKeyframe(frame, expectedX, expectedY);
    }

    boolean matchesPointKeyframe(
            final Set<Integer> actualFrameSet, final int frame, final float expectedX, final float expectedY) {
        return ProjectedAttributeKeyframeSupport.of(this)
                .matchesPointKeyframe(actualFrameSet, frame, expectedX, expectedY);
    }

    boolean matchesCurveType(final int frame, final Object expectedCurveConstant) {
        return ProjectedAttributeKeyframeSupport.of(this).matchesCurveType(frame, expectedCurveConstant);
    }

    boolean matchesCurveType(final Object sequence, final int frame, final Object expectedCurveConstant) {
        return ProjectedAttributeKeyframeSupport.of(this).matchesCurveType(sequence, frame, expectedCurveConstant);
    }

    private boolean matchesKeyFrames(final List<KeyData> expectedKeys, final boolean exactReplace) {
        return ProjectedAttributeKeyframeSupport.of(this).matchesKeyFrames(expectedKeys, exactReplace);
    }

    boolean matchesBezierHandles(
            final Object sequence,
            final int frame,
            final AnimationBezierHandle inHandle,
            final AnimationBezierHandle outHandle) {
        return ProjectedAttributeKeyframeSupport.of(this).matchesBezierHandles(sequence, frame, inHandle, outHandle);
    }

    boolean matchesForceFixSmoothHandle(final Object sequence, final int frame, final boolean expected) {
        return ProjectedAttributeKeyframeSupport.of(this).matchesForceFixSmoothHandle(sequence, frame, expected);
    }

    boolean matchesPointCorner(final Object sequence, final int frame, final boolean expected) {
        return ProjectedAttributeKeyframeSupport.of(this).matchesPointCorner(sequence, frame, expected);
    }

    private void replaceKeys(final List<KeyData> keys, final boolean replace) {
        ProjectedAttributeKeyframeSupport.of(this).replaceKeys(keys, replace);
    }

    void restoreHandles(final List<KeyData> keys) {
        ProjectedAttributeKeyframeSupport.of(this).restoreHandles(keys);
    }

    void restorePointCorners(final List<KeyData> keys) {
        ProjectedAttributeKeyframeSupport.of(this).restorePointCorners(keys);
    }

    void restoreHandle(final Object controlPoint, final HandleData handle) {
        ProjectedAttributeKeyframeSupport.of(this).restoreHandle(controlPoint, handle);
    }

    List<KeyData> captureKeys() {
        return ProjectedAttributeKeyframeSupport.of(this).captureKeys();
    }

    @Override
    public OptionalInt fadeInMillis() {
        return ProjectedAttributeKeyframeSupport.of(this).fadeInMillis();
    }

    @Override
    public OptionalInt fadeOutMillis() {
        return ProjectedAttributeKeyframeSupport.of(this).fadeOutMillis();
    }

    @Override
    public void setFadeMillis(final OptionalInt fadeInMillis, final OptionalInt fadeOutMillis) {
        ProjectedAttributeKeyframeSupport.of(this).setFadeMillis(fadeInMillis, fadeOutMillis);
    }

    @Override
    public void setFadeInMillis(final OptionalInt fadeInMillis) {
        ProjectedAttributeKeyframeSupport.of(this).setFadeInMillis(fadeInMillis);
    }

    @Override
    public void setFadeOutMillis(final OptionalInt fadeOutMillis) {
        ProjectedAttributeKeyframeSupport.of(this).setFadeOutMillis(fadeOutMillis);
    }

    void requireWritableAttribute() {
        ProjectedAttributeKeyframeSupport.of(this).requireWritableAttribute();
    }
}
