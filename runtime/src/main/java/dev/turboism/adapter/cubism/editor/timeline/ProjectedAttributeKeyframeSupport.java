package dev.turboism.adapter.cubism.editor.timeline;

import static dev.turboism.adapter.cubism.editor.timeline.TimelineProjectionValues.*;
import static dev.turboism.adapter.cubism.editor.timeline.TimelineTrackBindingSupport.*;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.sdk.cubism.animation.AnimationTimelineLifecycleEvent;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

/** Keyframe transform, verification, Bezier handle, and fade helpers for {@link ProjectedAttribute}. */
final class ProjectedAttributeKeyframeSupport {

    private final ProjectedAttribute attr;
    private final EditorTimelineAccessCore core;
    private final Object attribute;
    private final Object trackSource;
    private final Object sceneSource;
    private final Object fileContent;
    private final Optional<ParameterId> parameterId;
    private final AnimationAttributeKind kind;
    private final boolean editable;
    private final String id;
    private final boolean invalidateFormAnimationOnMutation;

    private ProjectedAttributeKeyframeSupport(final ProjectedAttribute attr) {
        this.attr = attr;
        this.core = attr.core;
        this.attribute = attr.attribute;
        this.trackSource = attr.trackSource;
        this.sceneSource = attr.sceneSource;
        this.fileContent = attr.fileContent;
        this.parameterId = attr.parameterId;
        this.kind = attr.kind;
        this.editable = attr.editable;
        this.id = attr.id;
        this.invalidateFormAnimationOnMutation = attr.invalidateFormAnimationOnMutation;
    }

    static ProjectedAttributeKeyframeSupport of(final ProjectedAttribute attr) {
        return new ProjectedAttributeKeyframeSupport(attr);
    }

    private Runnable attributeMutation(final Runnable mutation) {
        return attr.attributeMutation(mutation);
    }

    Object firstSceneInstance() {
        final List<?> instances = core.list(
                core.handles().sceneMovie().sceneSourceSceneInstances().invoke(sceneSource),
                "Editor animation scene instances");
        for (Object instance : instances) {
            if (core.handles().sceneMovie().sceneInstanceClass().isInstance(instance)) {
                return instance;
            }
        }
        throw new IllegalStateException("Editor animation scene has no live instance.");
    }

    Object currentTime(final Object instance) {
        final Object time =
                core.handles().sceneMovie().sceneInstanceCurrentTime().invoke(instance);
        if (time == null) {
            throw core.unavailable("Editor animation scene time is invalid.");
        }
        return time;
    }

    /** Evaluated model parameter set on this attribute's track instance. */
    Object modelParameterSet() {
        return modelParameterSet(firstSceneInstance());
    }

    Object modelParameterSet(final Object sceneInstance) {
        if (parameterId.isEmpty()) {
            throw new IllegalStateException("Editor animation attribute " + id + " carries no model parameter.");
        }
        for (Object trackInstance : core.list(
                core.handles().sceneMovie().sceneInstanceAllTracks().invoke(sceneInstance),
                "Editor animation track instances")) {
            if (!core.handles().trackCurve().trackModelInstanceClass().isInstance(trackInstance)) {
                continue;
            }
            if (core.handles().trackCurve().trackInstanceSource().invoke(trackInstance) == trackSource) {
                final Object modelInstance = core.handles()
                        .trackCurve()
                        .trackModelInstanceModelInstance()
                        .invoke(trackInstance);
                if (modelInstance == null) {
                    throw new IllegalStateException("Editor animation track has no live model instance.");
                }
                return core.handles().editLifecycle().modelParameterSet().invoke(modelInstance);
            }
        }
        throw new IllegalStateException("Editor animation track has no live model instance.");
    }

    /** Current evaluated value of this attribute's bound parameter. */
    double evaluatedParameterValue(final Object parameterSet) {
        final String wanted = parameterId.orElseThrow().value();
        for (Object parameter : core.list(
                core.handles().editLifecycle().parameterSetParameters().invoke(parameterSet),
                "Editor animation evaluated parameters")) {
            final Object parameterIdValue =
                    core.handles().editLifecycle().parameterId().invoke(parameter);
            if (wanted.equals(core.text(
                    core.handles().sceneMovie().idValue().invoke(parameterIdValue), "Editor animation parameter id"))) {
                return core.doubleValue(
                        core.handles().editLifecycle().parameterValue().invoke(parameter),
                        "Editor animation parameter value");
            }
        }
        throw new IllegalStateException("Editor animation parameter " + wanted + " is not evaluated.");
    }

    Object viewContext(final Object sceneDocument) {
        final List<?> contexts = core.list(
                core.handles().editLifecycle().sceneDocumentViewContexts().invoke(sceneDocument),
                "Editor animation scene view contexts");
        if (contexts.isEmpty()) {
            throw new IllegalStateException("Editor animation scene has no open view context.");
        }
        return contexts.get(0);
    }

    /**
     * Re-keys every frame through {@code mapping} inside one undo step,
     * preserving values, curve types, and stored bezier handles. Handles are
     * remapped by {@code remap}: translations shift them by the keyframe
     * delta while scaling applies the same affine transform as keyframes.
     */
    int transformKeyframes(
            final AnimationTimelineLifecycleEvent.Operation operation,
            final OptionalInt frameHint,
            final java.util.function.IntUnaryOperator mapping,
            final KeyframeRemap remap,
            final String label) {
        requireWritableAttribute();
        final List<KeyData> source = captureKeys();
        if (source.isEmpty()) {
            return 0;
        }
        final List<KeyData> mapped = new ArrayList<>(source.size());
        for (KeyData key : source) {
            mapped.add(remap.apply(key, mapping.applyAsInt(key.frame())));
        }
        mapped.sort(Comparator.comparingInt(KeyData::frame));
        final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
        return attr.runAttrWrite(operation, frameHint, OptionalInt.of(mapped.size()), () -> {
            core.writeWithLoopAssist(
                    sceneDocument,
                    sceneSource,
                    attribute,
                    label,
                    attributeMutation(() -> {
                        for (KeyData key : source) {
                            core.handles().trackCurve().attrRemoveValueAuto().invoke(attribute, key.frame());
                        }
                        insertKeys(mapped);
                    }),
                    () -> matchesKeyFrames(mapped, true));
            return mapped.size();
        });
    }

    int bakeEvaluatedOnEdt(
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
        final int estimatedCount = (int) (((long) toFrame - fromFrame) / stepFrames + 1L);
        return attr.runAttrWrite(
                AnimationTimelineLifecycleEvent.Operation.BAKE_EVALUATED_KEYFRAMES,
                OptionalInt.of(fromFrame),
                OptionalInt.of(estimatedCount),
                () -> {
                    final Object sceneInstance = firstSceneInstance();
                    final Object parameterSet = modelParameterSet(sceneInstance);
                    final Object rootTrack =
                            core.handles().sceneMovie().sceneInstanceRootTrack().invoke(sceneInstance);
                    final Object time = currentTime(sceneInstance);
                    final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
                    final Object viewContext = viewContext(sceneDocument);
                    final Object flags =
                            core.handles().animation().newEvalFlagsCreate().construct(Boolean.FALSE);
                    final int originalFrame = core.intValue(
                            core.handles().sceneMovie().sceneTimeFrame().invoke(time), "Editor animation scene time");
                    final List<BakedSample> samples = new ArrayList<>();
                    try {
                        for (long frame = fromFrame; frame <= toFrame; frame += stepFrames) {
                            core.handles().sceneMovie().sceneTimeSetFrame().invoke(time, (int) frame);
                            core.handles()
                                    .trackCurve()
                                    .trackInstanceUpdate()
                                    .invoke(rootTrack, viewContext, time, flags);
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
                                    core.setFloatKeyframeWithCurveType(
                                            attribute, sample.frame(), sample.value(), curveConstant);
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
                });
    }

    boolean matchesScalarKeyframe(final int frame, final double expectedValue) {
        if (!core.keyframeFrames(attribute).contains(frame)) {
            return false;
        }
        return matchesScalarKeyframeValue(frame, expectedValue);
    }

    boolean matchesScalarKeyframe(final Set<Integer> actualFrameSet, final int frame, final double expectedValue) {
        if (!actualFrameSet.contains(frame)) {
            return false;
        }
        return matchesScalarKeyframeValue(frame, expectedValue);
    }

    private boolean matchesScalarKeyframeValue(final int frame, final double expectedValue) {
        final double actual = core.scalarValue(attribute, frame);
        if (kind == AnimationAttributeKind.INTEGER) {
            return Math.round(actual) == Math.round(expectedValue);
        }
        return Math.abs(actual - expectedValue) <= 1e-4;
    }

    boolean matchesPointKeyframe(final int frame, final float expectedX, final float expectedY) {
        if (!core.keyframeFrames(attribute).contains(frame)) {
            return false;
        }
        return matchesPointKeyframeValue(frame, expectedX, expectedY);
    }

    boolean matchesPointKeyframe(
            final Set<Integer> actualFrameSet, final int frame, final float expectedX, final float expectedY) {
        if (!actualFrameSet.contains(frame)) {
            return false;
        }
        return matchesPointKeyframeValue(frame, expectedX, expectedY);
    }

    private boolean matchesPointKeyframeValue(final int frame, final float expectedX, final float expectedY) {
        final float[] actual = core.pointValueOf(attribute, frame);
        return Float.compare(actual[0], expectedX) == 0 && Float.compare(actual[1], expectedY) == 0;
    }

    boolean matchesCurveType(final int frame, final Object expectedCurveConstant) {
        final Object sequence = core.mutableSequence(attribute);
        return sequence != null && matchesCurveType(sequence, frame, expectedCurveConstant);
    }

    boolean matchesCurveType(final Object sequence, final int frame, final Object expectedCurveConstant) {
        return core.handles().trackCurve().mutableSequenceCurveType().invoke(sequence, frame) == expectedCurveConstant;
    }

    boolean matchesKeyFrames(final List<KeyData> expectedKeys, final boolean exactReplace) {
        final List<Integer> actualFrames = core.keyframeFrames(attribute);
        if (exactReplace) {
            final Set<Integer> expectedFrameSet = new HashSet<>();
            for (KeyData key : expectedKeys) {
                expectedFrameSet.add(key.frame());
            }
            if (actualFrames.size() != expectedFrameSet.size()) {
                return false;
            }
        }
        final Set<Integer> actualFrameSet = new HashSet<>(actualFrames);
        for (KeyData key : expectedKeys) {
            if (!actualFrameSet.contains(key.frame())) {
                return false;
            }
        }
        if (kind == AnimationAttributeKind.POINT && expectedKeys.stream().anyMatch(KeyData::hasPointCorner)) {
            final Object sequence = EditorTimelinePointSupport.pointSequence(core, attribute);
            if (sequence == null) {
                return false;
            }
            final java.util.Map<Integer, Boolean> expectedCorners = new java.util.HashMap<>();
            for (final KeyData key : expectedKeys) {
                if (key.hasPointCorner()) {
                    expectedCorners.put(key.frame(), key.pointCorner());
                }
            }
            final Map<Integer, Object> pointTnsByFrame = EditorTimelinePointSupport.pointTnsByFrame(core, sequence);
            for (final Map.Entry<Integer, Boolean> entry : expectedCorners.entrySet()) {
                if (!matchesPointCorner(pointTnsByFrame, entry.getKey(), entry.getValue())) {
                    return false;
                }
            }
        }
        return true;
    }

    boolean matchesBezierHandles(
            final Object sequence,
            final int frame,
            final AnimationBezierHandle inHandle,
            final AnimationBezierHandle outHandle) {
        final Object point = core.handles().trackCurve().mutableSequencePoint().invoke(sequence, frame);
        if (point == null) {
            return false;
        }
        if (inHandle != null) {
            final HandleData actualIn = handleData(
                    core, core.handles().trackCurve().bezierPointPrev().invoke(point));
            if (!matchesHandle(actualIn, inHandle)) {
                return false;
            }
        }
        if (outHandle != null) {
            final HandleData actualOut = handleData(
                    core, core.handles().trackCurve().bezierPointNext().invoke(point));
            if (!matchesHandle(actualOut, outHandle)) {
                return false;
            }
        }
        return true;
    }

    boolean matchesForceFixSmoothHandle(final Object sequence, final int frame, final boolean expected) {
        final Object point = core.handles().trackCurve().mutableSequencePoint().invoke(sequence, frame);
        if (point == null) {
            return false;
        }
        core.requireInstance(
                "cubism.editor-model.bezier-point.class", point, "Editor animation bezier point is invalid.");
        return core.flag(
                        core.handles()
                                .trackCurve()
                                .bezierPointForceFixSmoothHandle()
                                .invoke(point),
                        "Editor animation bezier force-fix smooth handle")
                == expected;
    }

    boolean matchesPointCorner(final Object sequence, final int frame, final boolean expected) {
        final Object point = EditorTimelinePointSupport.findPointTns(core, sequence, frame);
        if (point == null) {
            return false;
        }
        return core.flag(
                        core.handles().pointCurve().ptTnsCorner().invoke(point),
                        "Editor animation point keyframe corner")
                == expected;
    }

    boolean matchesPointCorner(final Map<Integer, Object> pointTnsByFrame, final int frame, final boolean expected) {
        return EditorTimelinePointSupport.matchesPointCorner(core, pointTnsByFrame, frame, expected);
    }

    private static boolean matchesHandle(final HandleData actual, final AnimationBezierHandle expected) {
        return actual != null
                && Float.compare(actual.frame(), expected.frame()) == 0
                && Math.abs(actual.value() - expected.value()) <= 1e-4
                && actual.corner() == expected.corner();
    }

    void replaceKeys(final List<KeyData> keys, final boolean replace) {
        if (replace) {
            for (int frame : core.keyframeFrames(attribute)) {
                core.handles().trackCurve().attrRemoveValueAuto().invoke(attribute, frame);
            }
        }
        insertKeys(keys);
    }

    private void insertKeys(final List<KeyData> keys) {
        final boolean bezierState =
                kind == AnimationAttributeKind.FLOAT && keys.stream().anyMatch(KeyData::hasBezierState);
        final boolean pointCornerState =
                kind == AnimationAttributeKind.POINT && keys.stream().anyMatch(KeyData::hasPointCorner);
        for (KeyData key : keys) {
            insertKey(key);
        }
        if (bezierState) {
            restoreHandles(keys);
            core.handles().trackCurve().mutableSequenceForceUpdate().invoke(core.mutableSequence(attribute));
        }
        if (pointCornerState) {
            restorePointCorners(keys);
            final Object pointSequence = EditorTimelinePointSupport.pointSequence(core, attribute);
            if (pointSequence != null) {
                core.handles().pointCurve().xyTnsSequenceSetDirty().invoke(pointSequence);
            }
        }
    }

    private void insertKey(final KeyData key) {
        switch (kind) {
            case FLOAT -> {
                if (key.curveType() != null) {
                    core.setFloatKeyframeWithCurveType(
                            attribute, key.frame(), key.value(), core.curveTypeConstant(key.curveType()));
                } else {
                    core.handles().trackCurve().attrSetValueAuto().invoke(attribute, key.frame(), key.value());
                }
            }
            case INTEGER -> core.handles().trackCurve().attrISetValueAuto().invoke(attribute, key.frame(), key.value());
            case POINT ->
                core.handles()
                        .trackCurve()
                        .attrPtSetValueAuto()
                        .invoke(attribute, key.frame(), key.pointX(), key.pointY());
            default ->
                throw new IllegalStateException("Editor animation attribute kind " + kind + " does not carry keys.");
        }
    }

    /** Re-applies stored bezier handles and smooth-handle lock onto the freshly inserted keys. */
    void restoreHandles(final List<KeyData> keys) {
        final Object sequence = core.mutableSequence(attribute);
        if (sequence == null) {
            return;
        }
        for (KeyData key : keys) {
            if (!key.hasBezierState()) {
                continue;
            }
            final Object point =
                    core.handles().trackCurve().mutableSequencePoint().invoke(sequence, key.frame());
            if (point == null) {
                continue;
            }
            core.requireInstance(
                    "cubism.editor-model.bezier-point.class", point, "Editor animation bezier point is invalid.");
            restoreHandle(core.handles().trackCurve().bezierPointPrev().invoke(point), key.inHandle());
            restoreHandle(core.handles().trackCurve().bezierPointNext().invoke(point), key.outHandle());
            if (key.forceFixSmoothHandle() != null) {
                core.handles()
                        .trackCurve()
                        .bezierPointSetForceFixSmoothHandle()
                        .invoke(point, key.forceFixSmoothHandle());
            }
        }
    }

    /** Re-applies stored spatial corner flags onto freshly inserted point keys. */
    void restorePointCorners(final List<KeyData> keys) {
        if (keys.isEmpty()) {
            return;
        }
        final Object sequence = EditorTimelinePointSupport.pointSequence(core, attribute);
        if (sequence == null) {
            return;
        }
        Map<Integer, Object> pointTnsByFrame = null;
        for (final KeyData key : keys) {
            if (!key.hasPointCorner()) {
                continue;
            }
            if (pointTnsByFrame == null) {
                pointTnsByFrame = EditorTimelinePointSupport.pointTnsByFrame(core, sequence);
            }
            final Object point = pointTnsByFrame.get(key.frame());
            if (point == null) {
                continue;
            }
            core.handles().pointCurve().ptTnsSetCorner().invoke(point, key.pointCorner());
        }
    }

    void restoreHandle(final Object controlPoint, final HandleData handle) {
        if (controlPoint == null || handle == null) {
            return;
        }
        core.requireInstance(
                "cubism.editor-model.bezier-ctrl-point.class",
                controlPoint,
                "Editor animation bezier control point is invalid.");
        core.handles().trackCurve().bezierCtrlPointSetPos().invoke(controlPoint, handle.frame());
        core.handles().trackCurve().bezierCtrlPointSetValue().invoke(controlPoint, handle.value());
        core.handles().trackCurve().bezierCtrlPointSetCorner().invoke(controlPoint, handle.corner());
    }

    /** Snapshots this attribute's live keys for move/copy transforms. */
    List<KeyData> captureKeys() {
        final Object sequence = kind == AnimationAttributeKind.FLOAT ? core.mutableSequence(attribute) : null;
        final Map<Integer, Boolean> pointCorners = kind == AnimationAttributeKind.POINT
                ? EditorTimelinePointSupport.pointCornersByFrame(
                        core, EditorTimelinePointSupport.pointSequence(core, attribute))
                : Map.of();
        final List<KeyData> keys = new ArrayList<>();
        for (int frame : core.keyframeFrames(attribute)) {
            final double value;
            final float[] point;
            if (kind == AnimationAttributeKind.POINT) {
                value = Double.NaN;
                point = core.pointValueOf(attribute, frame);
            } else {
                value = core.scalarValue(attribute, frame);
                point = null;
            }
            final AnimationCurveType curveType;
            final HandleData inHandle;
            final HandleData outHandle;
            final Boolean forceFixSmoothHandle;
            if (sequence != null) {
                curveType = core.curveType(
                        core.handles().trackCurve().mutableSequenceCurveType().invoke(sequence, frame));
                final Object bezier =
                        core.handles().trackCurve().mutableSequencePoint().invoke(sequence, frame);
                if (bezier == null) {
                    inHandle = null;
                    outHandle = null;
                    forceFixSmoothHandle = null;
                } else {
                    core.requireInstance(
                            "cubism.editor-model.bezier-point.class",
                            bezier,
                            "Editor animation bezier point is invalid.");
                    inHandle = handleData(
                            core, core.handles().trackCurve().bezierPointPrev().invoke(bezier));
                    outHandle = handleData(
                            core, core.handles().trackCurve().bezierPointNext().invoke(bezier));
                    forceFixSmoothHandle = core.flag(
                            core.handles()
                                    .trackCurve()
                                    .bezierPointForceFixSmoothHandle()
                                    .invoke(bezier),
                            "Editor animation bezier force-fix smooth handle");
                }
            } else {
                curveType = null;
                inHandle = null;
                outHandle = null;
                forceFixSmoothHandle = null;
            }
            keys.add(new KeyData(
                    frame,
                    value,
                    point == null ? 0.0F : point[0],
                    point == null ? 0.0F : point[1],
                    curveType,
                    inHandle,
                    outHandle,
                    forceFixSmoothHandle,
                    kind == AnimationAttributeKind.POINT ? pointCorners.get(frame) : null));
        }
        return keys;
    }

    OptionalInt fadeInMillis() {
        return readFadeOption("cubism.editor-model.attr.option-key-fade-in-msec");
    }

    OptionalInt fadeOutMillis() {
        return readFadeOption("cubism.editor-model.attr.option-key-fade-out-msec");
    }

    void setFadeMillis(final OptionalInt fadeInMillis, final OptionalInt fadeOutMillis) {
        Objects.requireNonNull(fadeInMillis, "fadeInMillis");
        Objects.requireNonNull(fadeOutMillis, "fadeOutMillis");
        validateFadeMillis("fadeInMillis", fadeInMillis);
        validateFadeMillis("fadeOutMillis", fadeOutMillis);
        EditorHostThread.dispatch("Cubism animation attribute fade write", () -> {
            requireWritableAttribute();
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            final String inKey = fadeOptionKey("cubism.editor-model.attr.option-key-fade-in-msec");
            final String outKey = fadeOptionKey("cubism.editor-model.attr.option-key-fade-out-msec");
            attr.runAttrWrite(
                    AnimationTimelineLifecycleEvent.Operation.SET_ATTRIBUTE_FADE_MILLIS,
                    () -> core.write(
                            sceneDocument,
                            attribute,
                            "Turboism: Set Attribute Fade",
                            attributeMutation(() -> {
                                writeFadeOptionOnEdt(inKey, fadeInMillis);
                                writeFadeOptionOnEdt(outKey, fadeOutMillis);
                            }),
                            () -> fadeInMillis.equals(readFadeOptionOnEdt(inKey))
                                    && fadeOutMillis.equals(readFadeOptionOnEdt(outKey))));
            return null;
        });
    }

    void setFadeInMillis(final OptionalInt fadeInMillis) {
        Objects.requireNonNull(fadeInMillis, "fadeInMillis");
        validateFadeMillis("fadeInMillis", fadeInMillis);
        EditorHostThread.dispatch("Cubism animation attribute fade-in write", () -> {
            requireWritableAttribute();
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            final String inKey = fadeOptionKey("cubism.editor-model.attr.option-key-fade-in-msec");
            attr.runAttrWrite(
                    AnimationTimelineLifecycleEvent.Operation.SET_ATTRIBUTE_FADE_IN_MILLIS,
                    () -> core.write(
                            sceneDocument,
                            attribute,
                            "Turboism: Set Attribute Fade-In",
                            attributeMutation(() -> writeFadeOptionOnEdt(inKey, fadeInMillis)),
                            () -> fadeInMillis.equals(readFadeOptionOnEdt(inKey))));
            return null;
        });
    }

    void setFadeOutMillis(final OptionalInt fadeOutMillis) {
        Objects.requireNonNull(fadeOutMillis, "fadeOutMillis");
        validateFadeMillis("fadeOutMillis", fadeOutMillis);
        EditorHostThread.dispatch("Cubism animation attribute fade-out write", () -> {
            requireWritableAttribute();
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            final String outKey = fadeOptionKey("cubism.editor-model.attr.option-key-fade-out-msec");
            attr.runAttrWrite(
                    AnimationTimelineLifecycleEvent.Operation.SET_ATTRIBUTE_FADE_OUT_MILLIS,
                    () -> core.write(
                            sceneDocument,
                            attribute,
                            "Turboism: Set Attribute Fade-Out",
                            attributeMutation(() -> writeFadeOptionOnEdt(outKey, fadeOutMillis)),
                            () -> fadeOutMillis.equals(readFadeOptionOnEdt(outKey))));
            return null;
        });
    }

    private OptionalInt readFadeOption(final String keyFieldAlias) {
        return EditorHostThread.dispatch("Cubism animation attribute fade read", () -> {
            core.requireCurrent();
            core.requireInstance("cubism.editor-model.attr.class", attribute, "Editor animation attribute is invalid.");
            final String key = fadeOptionKey(keyFieldAlias);
            return readFadeOptionOnEdt(key);
        });
    }

    private OptionalInt readFadeOptionOnEdt(final String key) {
        final Object raw = core.handles().trackCurve().attrGetOptionParam().invoke(attribute, key);
        if (raw == null) {
            return OptionalInt.empty();
        }
        if (raw instanceof Number number) {
            return OptionalInt.of(number.intValue());
        }
        throw core.unavailable("Editor animation attribute fade option value is invalid.");
    }

    private String fadeOptionKey(final String keyFieldAlias) {
        return core.text(
                TimelineCallSiteRouting.fadeOptionKeyHandle(core.handles(), keyFieldAlias)
                        .readStatic(),
                "Editor animation attribute fade option key");
    }

    private void writeFadeOptionOnEdt(final String key, final OptionalInt millis) {
        if (millis.isPresent()) {
            core.handles().trackCurve().attrSetOptionParam().invoke(attribute, key, millis.getAsInt());
            return;
        }
        final Object optionMap = core.handles().trackCurve().attrOptionParam().read(attribute);
        if (optionMap instanceof Map<?, ?> map) {
            map.remove(key);
        }
    }

    private static void validateFadeMillis(final String name, final OptionalInt millis) {
        if (millis.isPresent() && millis.getAsInt() < 0) {
            throw new IllegalArgumentException(name + " must be >= 0, got: " + millis.getAsInt());
        }
    }

    void requireWritableAttribute() {
        core.requireWriteAuthorization();
        core.requireCurrent();
        core.requireInstance("cubism.editor-model.attr.class", attribute, "Editor animation attribute is invalid.");
        final Object attrTrack = core.handles().trackCurve().attrTrack().invoke(attribute);
        if (invalidateFormAnimationOnMutation) {
            if (attrTrack != null && attrTrack != trackSource) {
                throw new IllegalStateException("Editor animation attribute reference is stale for the active scene.");
            }
        } else if (attrTrack != trackSource) {
            throw new IllegalStateException("Editor animation attribute reference is stale for the active scene.");
        }
        if (!core.flag(
                core.handles().trackCurve().attrEditable().invoke(attribute),
                "Editor animation attribute editability")) {
            throw new IllegalStateException("Editor animation attribute is not editable.");
        }
        if (kind == AnimationAttributeKind.FLOAT
                && core.flag(
                        core.handles().trackCurve().attrFReadOnly().invoke(attribute),
                        "Editor animation attribute read-only flag")) {
            throw new IllegalStateException("Editor animation attribute is read-only.");
        }
    }

    void setPointCornerOnEdt(final int frame, final boolean corner) {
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
        attr.runAttrWrite(
                AnimationTimelineLifecycleEvent.Operation.SET_POINT_CORNER,
                OptionalInt.of(frame),
                OptionalInt.of(1),
                () -> {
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
                                core.handles()
                                        .pointCurve()
                                        .xyTnsSequenceSetDirty()
                                        .invoke(sequence);
                            }),
                            () -> matchesPointCorner(sequence, frame, corner));
                    return null;
                });
    }

    void recordKeyframeOnEdt(final int frame, final AnimationCurveType curveType) {
        Objects.requireNonNull(curveType, "curveType");
        core.requireEvalAuthorization();
        requireWritableAttribute();
        final Object parameterSet = modelParameterSet();
        final double value = evaluatedParameterValue(parameterSet);
        final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
        final Object curveConstant = core.curveTypeConstant(curveType);
        attr.runAttrWrite(
                AnimationTimelineLifecycleEvent.Operation.SET_KEYFRAME,
                OptionalInt.of(frame),
                OptionalInt.of(1),
                () -> {
                    core.writeWithLoopAssist(
                            sceneDocument,
                            sceneSource,
                            attribute,
                            "Turboism: Record Animation Keyframe",
                            attributeMutation(
                                    () -> core.setFloatKeyframeWithCurveType(attribute, frame, value, curveConstant)),
                            () -> matchesScalarKeyframe(frame, value) && matchesCurveType(frame, curveConstant));
                    return null;
                });
    }
}
