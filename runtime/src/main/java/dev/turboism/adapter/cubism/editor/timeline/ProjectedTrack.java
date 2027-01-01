package dev.turboism.adapter.cubism.editor.timeline;

import static dev.turboism.adapter.cubism.editor.timeline.TimelineProjectionValues.*;
import static dev.turboism.adapter.cubism.editor.timeline.TimelineTrackBindingSupport.*;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.ow.MotionSyncBakeCommitTarget;
import dev.turboism.adapter.cubism.editor.timeline.shift.ProjectedTrackShiftSupport;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationEyeBlinkEffect;
import dev.turboism.sdk.cubism.model.AnimationFormAnimation;
import dev.turboism.sdk.cubism.model.AnimationFormEditEffect;
import dev.turboism.sdk.cubism.model.AnimationLipSyncEffect;
import dev.turboism.sdk.cubism.model.AnimationParamCtrlGroupsEffect;
import dev.turboism.sdk.cubism.model.AnimationParameterGroup;
import dev.turboism.sdk.cubism.model.AnimationSceneTrackSettings;
import dev.turboism.sdk.cubism.model.AnimationTextStyle;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.AnimationTrackMotionSyncState;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import dev.turboism.sdk.cubism.model.Point2;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.function.BooleanSupplier;

final class ProjectedTrack
        implements AnimationTrack, MotionSyncBakeCommitTarget, DeferredSemanticLifecycleScope.VetoGuarded {

    final EditorTimelineAccessCore core;
    final EditorAnimationTimelineAccess projector;
    final Object trackSource;
    final Object sceneSource;
    final Object fileContent;
    final String guid;
    private final String name;
    final AnimationTrackKind kind;
    private final int startFrame;
    private final int durationFrames;
    private final List<Integer> keyframeFrames;
    private final boolean visible;
    private final boolean editable;
    private final boolean muted;
    private final boolean repeat;
    private final boolean guide;
    private final List<AnimationTrack> children;
    final List<AnimationAttribute> attributes;
    private final Optional<String> linkedModelGuid;
    private final Optional<String> linkedSceneGuid;
    private final Optional<String> textContent;
    private final Map<Integer, String> userDataEvents;

    ProjectedTrack(
            final EditorTimelineAccessCore core,
            final EditorAnimationTimelineAccess projector,
            final Object trackSource,
            final Object sceneSource,
            final Object fileContent,
            final String guid,
            final String name,
            final AnimationTrackKind kind,
            final int startFrame,
            final int durationFrames,
            final List<Integer> keyframeFrames,
            final boolean visible,
            final boolean editable,
            final boolean muted,
            final boolean repeat,
            final boolean guide,
            final List<AnimationTrack> children,
            final List<AnimationAttribute> attributes,
            final Optional<String> linkedModelGuid,
            final Optional<String> linkedSceneGuid,
            final Optional<String> textContent,
            final Map<Integer, String> userDataEvents) {
        this.core = core;
        this.projector = projector;
        this.trackSource = trackSource;
        this.sceneSource = sceneSource;
        this.fileContent = fileContent;
        this.guid = guid;
        this.name = name;
        this.kind = kind;
        this.startFrame = startFrame;
        this.durationFrames = durationFrames;
        this.keyframeFrames = keyframeFrames;
        this.visible = visible;
        this.editable = editable;
        this.muted = muted;
        this.repeat = repeat;
        this.guide = guide;
        this.children = children;
        this.attributes = attributes;
        this.linkedModelGuid = linkedModelGuid;
        this.linkedSceneGuid = linkedSceneGuid;
        this.textContent = textContent;
        this.userDataEvents = userDataEvents;
    }

    @Override
    public String guid() {
        return guid;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public AnimationTrackKind kind() {
        return kind;
    }

    @Override
    public int startFrame() {
        return startFrame;
    }

    @Override
    public int durationFrames() {
        return durationFrames;
    }

    @Override
    public List<Integer> keyframeFrames() {
        return keyframeFrames;
    }

    @Override
    public boolean visible() {
        return visible;
    }

    @Override
    public boolean editable() {
        return editable;
    }

    @Override
    public boolean muted() {
        return muted;
    }

    @Override
    public boolean repeat() {
        return repeat;
    }

    @Override
    public boolean guide() {
        return guide;
    }

    @Override
    public List<AnimationTrack> children() {
        return children;
    }

    @Override
    public List<AnimationAttribute> attributes() {
        return attributes;
    }

    @Override
    public Optional<String> linkedModelGuid() {
        return linkedModelGuid;
    }

    @Override
    public Optional<String> linkedSceneGuid() {
        return linkedSceneGuid;
    }

    @Override
    public Optional<String> textContent() {
        return textContent;
    }

    @Override
    public Optional<AnimationTextStyle> textStyle() {
        if (kind != AnimationTrackKind.TEXT) {
            return Optional.empty();
        }
        return EditorHostThread.dispatch("Cubism animation text style read", () -> {
            core.requireCurrent();
            return projector.textStyle(trackSource);
        });
    }

    @Override
    public void setTextStyle(final AnimationTextStyle style) {
        Objects.requireNonNull(style, "style");
        EditorHostThread.dispatch("Cubism animation text style write", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            requireTextTrack();
            final Object textLayer =
                    core.handles().trackCurve().trackTextTextLayer().invoke(trackSource);
            if (textLayer == null) {
                throw new IllegalStateException("Text track has no TextLayer: " + guid);
            }
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            core.write(
                    sceneDocument,
                    trackSource,
                    "Turboism: Set Track Text Style",
                    () -> {
                        applyTextStyleToLayer(core, textLayer, style);
                        core.handles().trackCurve().trackSourceSetDirty().invoke(trackSource);
                    },
                    () -> matchesTextStyle(core, textLayer, style));
            return null;
        });
    }

    @Override
    public Optional<AnimationFormAnimation> formAnimation() {
        if (kind != AnimationTrackKind.LIVE2D_MODEL
                || !core.handles().trackCurve().trackModelClass().isInstance(trackSource)) {
            return Optional.empty();
        }
        final Object formAnimationSet =
                core.handles().trackCurve().trackModelFormAnimationSet().invoke(trackSource);
        if (formAnimationSet == null) {
            return Optional.empty();
        }
        return Optional.of(new ProjectedFormAnimation(core, trackSource, formAnimationSet, sceneSource, fileContent));
    }

    @Override
    public Optional<ParameterControllers> parameterControllers() {
        return ProjectedTrackParameterControllers.parameterControllers(this);
    }

    @Override
    public Optional<AnimationParamCtrlGroupsEffect> paramCtrlGroupsEffect() {
        return ProjectedTrackParameterControllers.paramCtrlGroupsEffect(this);
    }

    @Override
    public List<AnimationParameterGroup> parameterGroups() {
        return ProjectedTrackParameterGroupSupport.parameterGroups(this);
    }

    @Override
    public Optional<AnimationAttribute> visualFrameStepAttribute() {
        return ProjectedTrackParameterGroupSupport.visualFrameStepAttribute(this);
    }

    @Override
    public void setVisualFrameStepAttribute(final AnimationAttribute attribute) {
        ProjectedTrackParameterGroupSupport.setVisualFrameStepAttribute(this, attribute);
    }

    @Override
    public Map<Integer, String> userDataEvents() {
        return userDataEvents;
    }

    @Override
    public void setUserDataEvent(final int frame, final String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("user data event value must be non-blank");
        }
        editTrack(
                "Turboism: Set Track User Data Event",
                () -> {
                    final HashMap<Integer, String> updated = copyUserData();
                    updated.put(frame, value);
                    core.handles().trackCurve().trackSourceSetUserData().invoke(trackSource, updated);
                },
                () -> value.equals(copyUserData().get(frame)));
    }

    @Override
    public void removeUserDataEvent(final int frame) {
        editTrack(
                "Turboism: Remove Track User Data Event",
                () -> {
                    final HashMap<Integer, String> updated = copyUserData();
                    updated.remove(frame);
                    core.handles().trackCurve().trackSourceSetUserData().invoke(trackSource, updated);
                },
                () -> !copyUserData().containsKey(frame));
    }

    @Override
    public void setName(final String newName) {
        if (newName == null || newName.isBlank()) {
            throw new IllegalArgumentException("track name must be non-blank");
        }
        editTrack(
                "Turboism: Rename Track",
                () -> core.handles().trackCurve().trackSourceSetName().invoke(trackSource, newName),
                () -> newName.equals(
                        core.handles().trackCurve().trackSourceName().invoke(trackSource)));
    }

    @Override
    public void setStartFrame(final int newStartFrame) {
        shiftStartFrame(newStartFrame, true);
    }

    @Override
    public void shiftBy(final int deltaFrames) {
        ProjectedTrackShiftSupport.shiftBy(shiftContext(), deltaFrames, true);
    }

    @Override
    public void shiftBy(final int deltaFrames, final boolean includeChildren) {
        ProjectedTrackShiftSupport.shiftBy(shiftContext(), deltaFrames, includeChildren);
    }

    @Override
    public void shiftStartFrame(final int newStartFrame) {
        ProjectedTrackShiftSupport.shiftStartFrame(shiftContext(), newStartFrame, true);
    }

    @Override
    public void shiftStartFrame(final int newStartFrame, final boolean includeChildren) {
        ProjectedTrackShiftSupport.shiftStartFrame(shiftContext(), newStartFrame, includeChildren);
    }

    private ProjectedTrackShiftSupport.ShiftContext shiftContext() {
        final GeneratedTimelineTrackCurveCallSites tc = core.handles().trackCurve();
        return new ProjectedTrackShiftSupport.ShiftContext(
                core::requireWriteAuthorization,
                core::requireCurrent,
                trackSource,
                guid,
                () -> core.sceneDocument(fileContent, sceneSource),
                () -> tc.timelineTrackShiftUtilsInstance().readStatic(),
                (utils, target, delta, children) ->
                        tc.timelineTrackShiftUtilsShiftTrack().invoke(utils, target, delta, children),
                target -> tc.trackSourceHandler().invoke(target),
                (handler, label) -> tc.trackHandlerCreateSequenceUndo().invoke(handler, label),
                (handler, label) -> tc.trackHandlerCreateBasicDataUndo().invoke(handler, label),
                target -> tc.trackModelClass().isInstance(target),
                target -> tc.trackModelFormAnimationSet().invoke(target),
                formSet -> tc.formAnimationSetPrepareUndo().invoke(formSet),
                target -> tc.trackGroupClass().isInstance(target),
                target -> core.list(
                        tc.trackGroupLinkValidChildren().invoke(target),
                        "Editor animation group link-valid child tracks"),
                target -> core.flag(tc.trackSourceEditable().invoke(target), "Editor animation track editability"),
                target -> tc.trackSourceParent().invoke(target),
                target -> core.intValue(tc.trackSourceStart().invoke(target), "Editor animation track start frame"),
                core::writeWithUndos);
    }

    @Override
    public void setDurationFrames(final int newDurationFrames) {
        if (newDurationFrames <= 0) {
            throw new IllegalArgumentException("durationFrames must be > 0");
        }
        editTrack(
                "Turboism: Set Track Duration",
                () -> core.handles().trackCurve().trackSourceSetDuration().invoke(trackSource, newDurationFrames),
                () -> core.intValue(
                                core.handles()
                                        .trackCurve()
                                        .trackSourceDuration()
                                        .invoke(trackSource),
                                "Editor animation track duration")
                        == newDurationFrames);
    }

    @Override
    public void setVisible(final boolean newVisible) {
        editTrack(
                "Turboism: Set Track Visibility",
                () -> core.handles().trackCurve().trackSourceSetVisible().invoke(trackSource, newVisible),
                () -> core.flag(
                                core.handles().trackCurve().trackSourceVisible().invoke(trackSource),
                                "Editor animation track visibility")
                        == newVisible);
    }

    @Override
    public void setEditable(final boolean newEditable) {
        editTrack(
                "Turboism: Set Track Editability",
                () -> core.handles().trackCurve().trackSourceSetEditable().invoke(trackSource, newEditable),
                () -> core.flag(
                                core.handles()
                                        .trackCurve()
                                        .trackSourceEditable()
                                        .invoke(trackSource),
                                "Editor animation track editability")
                        == newEditable);
    }

    @Override
    public void setMuted(final boolean newMuted) {
        editTrack(
                "Turboism: Set Track Mute",
                () -> core.handles().trackCurve().trackSourceSetMute().invoke(trackSource, newMuted),
                () -> core.flag(
                                core.handles().trackCurve().trackSourceMute().invoke(trackSource),
                                "Editor animation track mute")
                        == newMuted);
    }

    @Override
    public void setRepeat(final boolean newRepeat) {
        editTrack(
                "Turboism: Set Track Repeat",
                () -> core.handles().trackCurve().trackSourceSetRepeat().invoke(trackSource, newRepeat),
                () -> core.flag(
                                core.handles().trackCurve().trackSourceRepeat().invoke(trackSource),
                                "Editor animation track repeat")
                        == newRepeat);
    }

    @Override
    public void setGuide(final boolean newGuide) {
        editTrack(
                "Turboism: Set Track Guide",
                () -> core.handles().trackCurve().trackSourceSetGuide().invoke(trackSource, newGuide),
                () -> core.flag(
                                core.handles().trackCurve().trackSourceGuide().invoke(trackSource),
                                "Editor animation track guide")
                        == newGuide);
    }

    @Override
    public boolean soloSwitch() {
        return EditorHostThread.dispatch("Cubism animation track read", () -> {
            core.requireCurrent();
            return core.flag(
                    core.handles().trackCurve().trackSourceSoloSwitch().invoke(trackSource),
                    "Editor animation track solo switch");
        });
    }

    @Override
    public void setSoloSwitch(final boolean soloSwitch) {
        editTrack(
                "Turboism: Set Track Solo Switch",
                () -> core.handles().trackCurve().trackSourceSetSoloSwitch().invoke(trackSource, soloSwitch),
                () -> core.flag(
                                core.handles()
                                        .trackCurve()
                                        .trackSourceSoloSwitch()
                                        .invoke(trackSource),
                                "Editor animation track solo switch")
                        == soloSwitch);
    }

    @Override
    public boolean soloOrVisible() {
        return EditorHostThread.dispatch("Cubism animation track read", () -> {
            core.requireCurrent();
            return core.flag(
                    core.handles().trackCurve().trackSourceSoloOrVisible().invoke(trackSource),
                    "Editor animation track solo or visible");
        });
    }

    @Override
    public int internalOffset() {
        return EditorHostThread.dispatch("Cubism animation track read", () -> {
            core.requireCurrent();
            return core.intValue(
                    core.handles().trackCurve().trackSourceInternalOffset().invoke(trackSource),
                    "Editor animation track internal offset");
        });
    }

    @Override
    public void setInternalOffset(final int internalOffset) {
        editTrack(
                "Turboism: Set Track Internal Offset",
                () -> core.handles().trackCurve().trackSourceSetInternalOffset().invoke(trackSource, internalOffset),
                () -> core.intValue(
                                core.handles()
                                        .trackCurve()
                                        .trackSourceInternalOffset()
                                        .invoke(trackSource),
                                "Editor animation track internal offset")
                        == internalOffset);
    }

    @Override
    public Point2 originPoint() {
        return EditorHostThread.dispatch("Cubism animation track read", () -> {
            core.requireCurrent();
            return core.point2Value(
                    core.handles().trackCurve().trackSourceOriginPoint().invoke(trackSource),
                    "Editor animation track origin point");
        });
    }

    @Override
    public void setOriginPoint(final Point2 originPoint) {
        Objects.requireNonNull(originPoint, "originPoint");
        EditorHostThread.dispatch("Cubism animation track write", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            final Point2 previous = core.point2Value(
                    core.handles().trackCurve().trackSourceOriginPoint().invoke(trackSource),
                    "Editor animation track origin point");
            core.writeWithLambdaUndo(
                    sceneDocument,
                    trackSource,
                    "Turboism: Set Track Origin Point",
                    () -> core.handles()
                            .trackCurve()
                            .trackSourceSetOriginPoint()
                            .invoke(trackSource, core.vector2(previous)),
                    () -> core.handles()
                            .trackCurve()
                            .trackSourceSetOriginPoint()
                            .invoke(trackSource, core.vector2(originPoint)),
                    () -> core.handles()
                            .trackCurve()
                            .trackSourceSetOriginPoint()
                            .invoke(trackSource, core.vector2(originPoint)),
                    () -> originPoint.equals(core.point2Value(
                            core.handles().trackCurve().trackSourceOriginPoint().invoke(trackSource),
                            "Editor animation track origin point")));
            return null;
        });
    }

    @Override
    public AnimationTrack addChildGroup(final String childName) {
        return addChildTrack(AnimationTrackKind.GROUP, childName);
    }

    @Override
    public AnimationTrack addChildTrack(final AnimationTrackKind childKind, final String childName) {
        if (childKind == null || childKind == AnimationTrackKind.OTHER) {
            throw new IllegalArgumentException("track kind must be a supported AnimationTrackKind");
        }
        if (childName == null || childName.isBlank()) {
            throw new IllegalArgumentException("track name must be non-blank");
        }
        return EditorHostThread.dispatch("Cubism animation child track creation", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            requireGroupTrack();
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            final Object created = createTrack(core, sceneSource, childKind, childName, false);
            final int insertIndex = core.list(
                            core.handles().trackCurve().trackGroupChildren().invoke(trackSource),
                            "Editor animation group track children")
                    .size();
            core.write(
                    sceneDocument,
                    trackSource,
                    childKind == AnimationTrackKind.GROUP
                            ? "Turboism: Add Child Group Track"
                            : "Turboism: Add Child Animation Track",
                    () -> core.handles()
                            .trackCurve()
                            .trackGroupAddChild()
                            .invoke(trackSource, created, insertIndex, Boolean.TRUE),
                    () -> containsTrack(core, trackSource, created)
                            && verifyTrackDefaultInvariants(core, created, childKind));
            return projector.track(created, sceneSource, fileContent, 1);
        });
    }

    @Override
    public AnimationTrack addChildTrack(
            final AnimationTrackKind childKind, final String childName, final AnimationTrackAssetBinding binding) {
        if (childKind == null || childKind == AnimationTrackKind.OTHER) {
            throw new IllegalArgumentException("track kind must be a supported AnimationTrackKind");
        }
        if (childName == null || childName.isBlank()) {
            throw new IllegalArgumentException("track name must be non-blank");
        }
        Objects.requireNonNull(binding, "binding");
        validateTrackAssetBinding(childKind, binding);
        final File resolvedFile = resolveBindingFile(binding);
        return EditorHostThread.dispatch("Cubism animation child track creation", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            requireGroupTrack();
            requireBindableSceneReference(core, fileContent, sceneSource, childKind, binding);
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            final Object created = createTrack(core, sceneSource, childKind, childName, true);
            final int insertIndex = core.list(
                            core.handles().trackCurve().trackGroupChildren().invoke(trackSource),
                            "Editor animation group track children")
                    .size();
            core.write(
                    sceneDocument,
                    trackSource,
                    "Turboism: Add Bound Child Animation Track",
                    () -> {
                        applyTrackAssetBinding(core, sceneSource, created, childKind, binding, resolvedFile, true);
                        core.handles()
                                .trackCurve()
                                .trackGroupAddChild()
                                .invoke(trackSource, created, insertIndex, Boolean.TRUE);
                    },
                    () -> containsTrack(core, trackSource, created)
                            && verifyTrackAssetBinding(core, created, childKind, binding));
            return projector.track(created, sceneSource, fileContent, 1);
        });
    }

    @Override
    public void bindAsset(final AnimationTrackAssetBinding binding) {
        Objects.requireNonNull(binding, "binding");
        validateTrackAssetBinding(kind, binding);
        final File resolvedFile = resolveBindingFile(binding);
        EditorHostThread.dispatch("Cubism animation track asset binding", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            requireBindableSceneReference(core, fileContent, sceneSource, kind, binding);
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            core.write(
                    sceneDocument,
                    trackSource,
                    "Turboism: Bind Track Asset",
                    () -> applyTrackAssetBinding(core, sceneSource, trackSource, kind, binding, resolvedFile, false),
                    () -> verifyTrackAssetBinding(core, trackSource, kind, binding));
            return null;
        });
    }

    @Override
    public void moveChild(final String childTrackGuid, final int targetIndex) {
        if (childTrackGuid == null || childTrackGuid.isBlank()) {
            throw new IllegalArgumentException("childTrackGuid must be non-blank");
        }
        if (targetIndex < 0) {
            throw new IllegalArgumentException("targetIndex must be >= 0");
        }
        EditorHostThread.dispatch("Cubism animation child track reorder", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            requireGroupTrack();
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            reorderChildInGroup(
                    core, sceneDocument, trackSource, childTrackGuid, targetIndex, "Turboism: Move Child Track");
            return null;
        });
    }

    @Override
    public void removeChild(final String childTrackGuid) {
        if (childTrackGuid == null || childTrackGuid.isBlank()) {
            throw new IllegalArgumentException("childTrackGuid must be non-blank");
        }
        EditorHostThread.dispatch("Cubism animation child track removal", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            requireGroupTrack();
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            final Object child = findDirectChildByGuid(core, trackSource, childTrackGuid);
            if (child == null) {
                throw new IllegalArgumentException("Child animation track not found: " + childTrackGuid);
            }
            core.write(
                    sceneDocument,
                    trackSource,
                    "Turboism: Remove Child Track",
                    () -> core.handles().trackCurve().trackGroupRemoveChild().invoke(trackSource, child, Boolean.TRUE),
                    () -> !containsTrack(core, trackSource, child));
            return null;
        });
    }

    @Override
    public int setParameterKeyframes(
            final Map<ParameterId, Map<Integer, Double>> parameterKeyframes, final OptionalInt durationFrames) {
        Objects.requireNonNull(parameterKeyframes, "parameterKeyframes");
        Objects.requireNonNull(durationFrames, "durationFrames");
        if (durationFrames.isPresent() && durationFrames.getAsInt() <= 0) {
            throw new IllegalArgumentException("durationFrames must be > 0");
        }
        final Map<ParameterId, Map<Integer, Double>> validated = new LinkedHashMap<>(parameterKeyframes.size());
        for (final Map.Entry<ParameterId, Map<Integer, Double>> entry : parameterKeyframes.entrySet()) {
            final ParameterId paramId = Objects.requireNonNull(entry.getKey(), "parameterId");
            final Map<Integer, Double> frames = Objects.requireNonNull(entry.getValue(), "keyframes");
            final Map<Integer, Double> frameCopy = new LinkedHashMap<>(frames.size());
            for (final Map.Entry<Integer, Double> kf : frames.entrySet()) {
                final Integer frame = Objects.requireNonNull(kf.getKey(), "frame");
                final Double value = Objects.requireNonNull(kf.getValue(), "value");
                if (!Double.isFinite(value)) {
                    throw new IllegalArgumentException("keyframe value must be finite");
                }
                frameCopy.put(frame, value);
            }
            validated.put(paramId, frameCopy);
        }
        return EditorHostThread.dispatch(
                "Cubism animation track batch keyframe write",
                () -> setParameterKeyframesOnEdt(validated, durationFrames));
    }

    private int setParameterKeyframesOnEdt(
            final Map<ParameterId, Map<Integer, Double>> parameterKeyframes, final OptionalInt durationFrames) {
        core.requireWriteAuthorization();
        core.requireCurrent();
        final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);

        final AnimationBakingBridge.SessionToken token =
                AnimationBakingBridge.enterBakeSession(trackSource, AnimationBakingBridge.BakeKind.SCENE_BAKE);
        try {
            final Map<ParameterId, ProjectedAttribute> attrsByParam = new LinkedHashMap<>();
            for (final AnimationAttribute attr : attributes) {
                if (attr instanceof ProjectedAttribute projected) {
                    projected.parameterId().ifPresent(paramId -> attrsByParam.putIfAbsent(paramId, projected));
                }
            }

            final List<Map.Entry<ProjectedAttribute, Map<Integer, Double>>> matched = new ArrayList<>();
            final List<Object> undoTargets = new ArrayList<>();
            final IdentityHashMap<Object, Boolean> seenTargets = new IdentityHashMap<>();
            if (durationFrames.isPresent()) {
                undoTargets.add(trackSource);
                seenTargets.put(trackSource, Boolean.TRUE);
            }
            for (final Map.Entry<ParameterId, Map<Integer, Double>> entry : parameterKeyframes.entrySet()) {
                final Map<Integer, Double> frames = entry.getValue();
                if (frames.isEmpty()) {
                    continue;
                }
                final ProjectedAttribute attr = AnimationBakingBridge.resolveParameterTrack(
                        trackSource, entry.getKey(), () -> attrsByParam.get(entry.getKey()));
                if (attr == null) {
                    continue;
                }
                attr.validateScalarWritable();
                matched.add(Map.entry(attr, frames));
                final Object nativeAttr =
                        AnimationBakingBridge.resolveCurveBuilder(trackSource, attr, attr::nativeAttribute);
                if (seenTargets.putIfAbsent(nativeAttr, Boolean.TRUE) == null) {
                    undoTargets.add(nativeAttr);
                }
            }

            if (undoTargets.isEmpty()) {
                return 0;
            }

            final int[] written = {0};
            core.writeBatch(
                    sceneDocument,
                    undoTargets,
                    "Turboism: Set Track Parameter Keyframes",
                    () -> {
                        if (durationFrames.isPresent()) {
                            core.handles()
                                    .trackCurve()
                                    .trackSourceSetDuration()
                                    .invoke(trackSource, durationFrames.getAsInt());
                        }
                        for (final Map.Entry<ProjectedAttribute, Map<Integer, Double>> entry : matched) {
                            final Object nativeAttr = AnimationBakingBridge.resolveCurveBuilder(
                                    trackSource, entry.getKey(), entry.getKey()::nativeAttribute);
                            for (final Map.Entry<Integer, Double> kf :
                                    entry.getValue().entrySet()) {
                                core.handles()
                                        .trackCurve()
                                        .attrSetValueAuto()
                                        .invoke(nativeAttr, kf.getKey(), kf.getValue());
                                written[0]++;
                            }
                        }
                    },
                    () -> {
                        if (durationFrames.isPresent()
                                && core.intValue(
                                                core.handles()
                                                        .trackCurve()
                                                        .trackSourceDuration()
                                                        .invoke(trackSource),
                                                "Editor animation track duration")
                                        != durationFrames.getAsInt()) {
                            return false;
                        }
                        final IdentityHashMap<Object, Set<Integer>> actualFramesByNativeAttr = new IdentityHashMap<>();
                        for (final Map.Entry<ProjectedAttribute, Map<Integer, Double>> entry : matched) {
                            final Map<Integer, Double> expectedFrames = entry.getValue();
                            if (expectedFrames.isEmpty()) {
                                continue;
                            }
                            final ProjectedAttribute attr = entry.getKey();
                            final Set<Integer> actualFrameSet = actualFramesByNativeAttr.computeIfAbsent(
                                    attr.nativeAttribute(),
                                    nativeAttr -> new HashSet<>(core.keyframeFrames(nativeAttr)));
                            for (final Map.Entry<Integer, Double> kf : expectedFrames.entrySet()) {
                                if (!attr.matchesScalarKeyframe(actualFrameSet, kf.getKey(), kf.getValue())) {
                                    return false;
                                }
                            }
                        }
                        return true;
                    });
            return written[0];
        } finally {
            AnimationBakingBridge.exitBakeSession(token);
        }
    }

    void editTrack(final String label, final Runnable mutation, final BooleanSupplier verifyApplied) {
        EditorHostThread.dispatch("Cubism animation track write", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            core.write(sceneDocument, trackSource, label, mutation, verifyApplied);
            return null;
        });
    }

    private HashMap<Integer, String> copyUserData() {
        final Object raw = core.handles().trackCurve().trackSourceUserData().invoke(trackSource);
        final HashMap<Integer, String> copy = new HashMap<>();
        if (raw instanceof Map<?, ?> existing) {
            for (Map.Entry<?, ?> entry : existing.entrySet()) {
                if (entry.getKey() instanceof Integer k && entry.getValue() instanceof String v) {
                    copy.put(k, v);
                }
            }
        }
        return copy;
    }

    private void requireGroupTrack() {
        if (kind != AnimationTrackKind.GROUP
                || !core.handles().trackCurve().trackGroupClass().isInstance(trackSource)) {
            throw new IllegalStateException("Track is not a group track: " + guid);
        }
    }

    @Override
    public Optional<AnimationEyeBlinkEffect> eyeBlinkEffect() {
        return ProjectedTrackEffectsSupport.eyeBlinkEffect(this);
    }

    @Override
    public void setEyeBlinkEffect(final AnimationEyeBlinkEffect effect) {
        ProjectedTrackEffectsSupport.setEyeBlinkEffect(this, effect);
    }

    @Override
    public Optional<AnimationLipSyncEffect> lipSyncEffect() {
        return ProjectedTrackEffectsSupport.lipSyncEffect(this);
    }

    @Override
    public void setLipSyncEffect(final AnimationLipSyncEffect effect) {
        ProjectedTrackEffectsSupport.setLipSyncEffect(this, effect);
    }

    @Override
    public int bakeLipSyncKeyframes(
            final String soundTrackGuid,
            final AnimationLipSyncEffect.VolumeType volumeType,
            final OptionalInt startFrame,
            final OptionalInt endFrame,
            final int frameStep,
            final boolean fitCurve) {
        return ProjectedTrackEffectsSupport.bakeLipSyncKeyframes(
                this, soundTrackGuid, volumeType, startFrame, endFrame, frameStep, fitCurve);
    }

    @Override
    public int bakeLipSyncKeyframes(
            final String soundTrackGuid,
            final AnimationLipSyncEffect.VolumeType volumeType,
            final OptionalInt startFrame,
            final OptionalInt endFrame,
            final int frameStep) {
        return ProjectedTrackEffectsSupport.bakeLipSyncKeyframes(
                this, soundTrackGuid, volumeType, startFrame, endFrame, frameStep, true);
    }

    @Override
    public EffectParameterBakeResult bakeLipSyncToParameters(final boolean clearSourceEffect) {
        return ProjectedTrackMotionSyncSupport.bakeEffectToParameters(this, true, clearSourceEffect);
    }

    @Override
    public EffectParameterBakeResult bakeEyeBlinkToParameters(final boolean clearSourceEffect) {
        return ProjectedTrackMotionSyncSupport.bakeEffectToParameters(this, false, clearSourceEffect);
    }

    @Override
    public Optional<AnimationFormEditEffect> formEditEffect() {
        return ProjectedTrackEffectsSupport.formEditEffect(this);
    }

    @Override
    public void setFormEditEffect(final AnimationFormEditEffect effect) {
        ProjectedTrackEffectsSupport.setFormEditEffect(this, effect);
    }

    @Override
    public Optional<AnimationSceneTrackSettings> sceneTrackSettings() {
        return ProjectedTrackEffectsSupport.sceneTrackSettings(this);
    }

    @Override
    public void setWorkAreaReferenced(final boolean referenced) {
        ProjectedTrackEffectsSupport.setWorkAreaReferenced(this, referenced);
    }

    @Override
    public void setTimeRemapped(final boolean enabled) {
        ProjectedTrackEffectsSupport.setTimeRemapped(this, enabled);
    }

    @Override
    public Optional<AnimationTrackMotionSyncState> motionSyncState() {
        return ProjectedTrackMotionSyncSupport.motionSyncState(this);
    }

    @Override
    public AnimationTrackMotionSyncState loadTemporaryMotionSyncSettings(
            final List<MotionSyncSettings.Setting> settings) {
        return ProjectedTrackMotionSyncSupport.loadTemporaryMotionSyncSettings(this, settings);
    }

    @Override
    public Optional<String> resetTemporaryMotionSyncTarget(final String settingId) {
        return ProjectedTrackMotionSyncSupport.resetTemporaryMotionSyncTarget(this, settingId);
    }

    @Override
    public void clearTemporaryMotionSyncSettings() {
        ProjectedTrackMotionSyncSupport.clearTemporaryMotionSyncSettings(this);
    }

    @Override
    public CompletionStage<MotionSyncSettings.BakeResult> bakeMotionSyncAsync(
            final MotionSyncSettings.TrackBakeRequest request) {
        return ProjectedTrackMotionSyncSupport.bakeMotionSyncAsync(this, request);
    }

    @Override
    public int commitMotionSyncBake(
            final Map<ParameterId, Map<Integer, Double>> parameterKeyframes,
            final int startFrame,
            final int frameCount,
            final MotionSyncSettings.BakeOptions options) {
        return ProjectedTrackMotionSyncSupport.commitMotionSyncBake(
                this, parameterKeyframes, startFrame, frameCount, options);
    }

    void requireTextTrack() {
        ProjectedTrackEffectsSupport.requireTextTrack(this);
    }
}
