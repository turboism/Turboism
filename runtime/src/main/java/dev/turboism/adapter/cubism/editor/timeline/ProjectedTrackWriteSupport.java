package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.transaction.AnimationBakeLifecycleEvents;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.mapping.verification.selector.EditorAnimationTimelineEditSelectorContract;
import dev.turboism.sdk.cubism.animation.AnimationBakeLifecycleEvent;
import dev.turboism.sdk.cubism.animation.AnimationTimelineLifecycleEvent;
import dev.turboism.sdk.cubism.event.AnimationParameterGroupLifecycleEvent;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationParameterGroup;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

/**
 * Lifecycle-guarded batch parameter keyframe and effect-to-parameter bake helpers extracted from
 * {@link ProjectedTrack} and {@link ProjectedTrackMotionSyncSupport}.
 */
final class ProjectedTrackWriteSupport {

    private static final String LIVE2D_PARAM_ATTR_PREFIX = "live2dParam_";

    private ProjectedTrackWriteSupport() {}

    static AnimationTimelineLifecycleEvent.Operation createTrackOperation(final AnimationTrackKind kind) {
        return switch (kind) {
            case GROUP -> AnimationTimelineLifecycleEvent.Operation.CREATE_GROUP_TRACK;
            case TEXT -> AnimationTimelineLifecycleEvent.Operation.CREATE_TEXT_TRACK;
            case SCENE -> AnimationTimelineLifecycleEvent.Operation.CREATE_SCENE_TRACK;
            case IMAGE, GUIDE_IMAGE -> AnimationTimelineLifecycleEvent.Operation.CREATE_IMAGE_TRACK;
            case SOUND -> AnimationTimelineLifecycleEvent.Operation.CREATE_SOUND_TRACK;
            default -> AnimationTimelineLifecycleEvent.Operation.SET_SCENE_MODEL_TRACK_BINDINGS;
        };
    }

    static int setParameterKeyframes(
            final ProjectedTrack track,
            final Map<ParameterId, Map<Integer, Double>> parameterKeyframes,
            final OptionalInt durationFrames) {
        Objects.requireNonNull(parameterKeyframes, "parameterKeyframes");
        Objects.requireNonNull(durationFrames, "durationFrames");
        if (durationFrames.isPresent() && durationFrames.getAsInt() <= 0) {
            throw new IllegalArgumentException("durationFrames must be > 0");
        }
        final Map<ParameterId, Map<Integer, Double>> validated = new LinkedHashMap<>(parameterKeyframes.size());
        int minFrame = Integer.MAX_VALUE;
        int maxFrame = Integer.MIN_VALUE;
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
                if (frame < minFrame) {
                    minFrame = frame;
                }
                if (frame > maxFrame) {
                    maxFrame = frame;
                }
                frameCopy.put(frame, value);
            }
            validated.put(paramId, frameCopy);
        }
        final OptionalInt startOpt = minFrame <= maxFrame ? OptionalInt.of(minFrame) : OptionalInt.empty();
        final OptionalInt endOpt = minFrame <= maxFrame ? OptionalInt.of(maxFrame) : OptionalInt.empty();
        return EditorHostThread.dispatch(
                "Cubism animation track batch keyframe write",
                () -> setParameterKeyframesOnEdt(track, validated, durationFrames, startOpt, endOpt));
    }

    private static int setParameterKeyframesOnEdt(
            final ProjectedTrack track,
            final Map<ParameterId, Map<Integer, Double>> parameterKeyframes,
            final OptionalInt durationFrames,
            final OptionalInt startFrame,
            final OptionalInt endFrame) {
        final EditorTimelineAccessCore core = track.core;
        core.requireWriteAuthorization();
        core.requireCurrent();
        return track.runTrackWrite(
                AnimationTimelineLifecycleEvent.Operation.SET_TRACK_PARAMETER_KEYFRAMES, startFrame, endFrame, () -> {
                    final Object sceneDocument = core.sceneDocument(track.fileContent, track.sceneSource);
                    final AnimationBakingBridge.SessionToken token = AnimationBakingBridge.enterBakeSession(
                            track.trackSource, AnimationBakingBridge.BakeKind.SCENE_BAKE);
                    try {
                        final Map<ParameterId, ProjectedAttribute> attrsByParam = new LinkedHashMap<>();
                        for (final AnimationAttribute attr : track.attributes) {
                            if (attr instanceof ProjectedAttribute projected) {
                                projected
                                        .parameterId()
                                        .ifPresent(paramId -> attrsByParam.putIfAbsent(paramId, projected));
                            }
                        }

                        final List<Map.Entry<ProjectedAttribute, Map<Integer, Double>>> matched = new ArrayList<>();
                        final List<Object> undoTargets = new ArrayList<>();
                        final IdentityHashMap<Object, Boolean> seenTargets = new IdentityHashMap<>();
                        if (durationFrames.isPresent()) {
                            undoTargets.add(track.trackSource);
                            seenTargets.put(track.trackSource, Boolean.TRUE);
                        }
                        for (final Map.Entry<ParameterId, Map<Integer, Double>> entry : parameterKeyframes.entrySet()) {
                            final Map<Integer, Double> frames = entry.getValue();
                            if (frames.isEmpty()) {
                                continue;
                            }
                            final ProjectedAttribute attr = AnimationBakingBridge.resolveParameterTrack(
                                    track.trackSource, entry.getKey(), () -> attrsByParam.get(entry.getKey()));
                            if (attr == null) {
                                continue;
                            }
                            attr.validateScalarWritable();
                            matched.add(Map.entry(attr, frames));
                            final Object nativeAttr = AnimationBakingBridge.resolveCurveBuilder(
                                    track.trackSource, attr, attr::nativeAttribute);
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
                                                .invoke(track.trackSource, durationFrames.getAsInt());
                                    }
                                    for (final Map.Entry<ProjectedAttribute, Map<Integer, Double>> entry : matched) {
                                        final Object nativeAttr = AnimationBakingBridge.resolveCurveBuilder(
                                                track.trackSource, entry.getKey(), entry.getKey()::nativeAttribute);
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
                                                                    .invoke(track.trackSource),
                                                            "Editor animation track duration")
                                                    != durationFrames.getAsInt()) {
                                        return false;
                                    }
                                    final IdentityHashMap<Object, Set<Integer>> actualFramesByNativeAttr =
                                            new IdentityHashMap<>();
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
                                            if (!attr.matchesScalarKeyframe(
                                                    actualFrameSet, kf.getKey(), kf.getValue())) {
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
                });
    }

    static AnimationTrack.EffectParameterBakeResult bakeEffectToParameters(
            final ProjectedTrack track, final boolean lipSync, final boolean clearSourceEffect) {
        final String effectName = lipSync ? "LipSync" : "EyeBlink";
        final EditorTimelineAccessCore core = track.core;
        return EditorHostThread.dispatch("Cubism animation " + effectName + " parameter bake", () -> {
            requireEffectParameterBakeAuthorization(core);
            core.requireCurrent();
            final var tc = core.handles().trackCurve();
            if ((track.kind != AnimationTrackKind.LIVE2D_MODEL && track.kind != AnimationTrackKind.MOC3)
                    || !tc.trackMotionExportableClass().isInstance(track.trackSource)) {
                throw new IllegalStateException("Track is not a motion-exportable model track: " + track.guid);
            }
            final Object nativeEffect =
                    (lipSync ? tc.trackModelLipSync() : tc.trackModelEyeBlink()).invoke(track.trackSource);
            if (nativeEffect == null) {
                throw new IllegalStateException(
                        "Motion-exportable track has no " + effectName + " effect: " + track.guid);
            }
            core.requireInstance(
                    lipSync
                            ? "cubism.editor-model.effect-lip-sync.class"
                            : "cubism.editor-model.effect-eye-blink.class",
                    nativeEffect,
                    "Editor animation " + effectName + " effect is invalid.");
            final AnimationBakeLifecycleEvent.Kind bakeKind = lipSync
                    ? AnimationBakeLifecycleEvent.Kind.LIP_SYNC_TO_PARAMETERS
                    : AnimationBakeLifecycleEvent.Kind.EYE_BLINK_TO_PARAMETERS;
            return core.bakeEvents()
                    .execute(
                            bakeKind,
                            AnimationBakeLifecycleEvent.Mode.SYNC,
                            track.guid,
                            track.resolveSceneGuidOnEdt(),
                            Optional.of(track.guid),
                            Optional.empty(),
                            () -> executeEffectParameterBakeOnEdt(
                                    track, core, tc, nativeEffect, effectName, lipSync, clearSourceEffect),
                            result -> new AnimationBakeLifecycleEvents.BakeMetrics(
                                    result.bakedParameterIds().size(),
                                    result.keyframeCountsByParameter().values().stream()
                                            .mapToInt(Integer::intValue)
                                            .sum(),
                                    0));
        });
    }

    private static AnimationTrack.EffectParameterBakeResult executeEffectParameterBakeOnEdt(
            final ProjectedTrack track,
            final EditorTimelineAccessCore core,
            final GeneratedTimelineTrackCurveCallSites tc,
            final Object nativeEffect,
            final String effectName,
            final boolean lipSync,
            final boolean clearSourceEffect) {
        final List<ParameterId> paramIds = decodeEffectParameterIds(
                core,
                (lipSync ? tc.effectLipSyncParamAttrIds() : tc.effectEyeBlinkParamAttrIds()).invoke(nativeEffect));
        final Object keyParamEffect = tc.trackMotionExportableKeyParam().invoke(track.trackSource);
        final Map<String, Object> keyParamByAttrId = new LinkedHashMap<>();
        if (keyParamEffect != null) {
            for (final Object attr : core.objectArray(
                    tc.effectAttrs().invoke(keyParamEffect), "Editor animation parameter attributes")) {
                if (attr != null) {
                    keyParamByAttrId.putIfAbsent(
                            core.text(
                                    core.handles()
                                            .sceneMovie()
                                            .idValue()
                                            .invoke(tc.attrId().invoke(attr)),
                                    "attr id"),
                            attr);
                }
            }
        }
        final Map<ParameterId, Object> targetAttrs = new LinkedHashMap<>();
        for (final ParameterId paramId : paramIds) {
            final Object attr = keyParamByAttrId.get(LIVE2D_PARAM_ATTR_PREFIX + paramId.value());
            if (attr != null) {
                targetAttrs.putIfAbsent(paramId, attr);
            }
        }
        final Object baker = tc.timelineEffectBakeSingleton().readStatic();
        if (baker == null) {
            throw new IllegalStateException("Cubism timeline effect baker singleton is unavailable.");
        }
        if (targetAttrs.isEmpty()) {
            return new AnimationTrack.EffectParameterBakeResult(List.of(), Map.of(), false);
        }
        final List<Object> sourceEffectAttrs = clearSourceEffect
                ? core.objectArray(
                        tc.effectAttrs().invoke(nativeEffect), "Editor animation " + effectName + " effect attributes")
                : List.of();
        final List<Object> undoTargets = new ArrayList<>();
        final IdentityHashMap<Object, Boolean> seen = new IdentityHashMap<>();
        for (final Object attr : targetAttrs.values()) {
            if (seen.putIfAbsent(attr, Boolean.TRUE) == null) {
                undoTargets.add(attr);
            }
        }
        if (clearSourceEffect && seen.putIfAbsent(nativeEffect, Boolean.TRUE) == null) {
            undoTargets.add(nativeEffect);
        }
        core.writeBatch(
                core.sceneDocument(track.fileContent, track.sceneSource),
                undoTargets,
                "Turboism: Bake " + effectName + " to Parameters",
                () -> {
                    (lipSync ? tc.timelineEffectBakeLipSync() : tc.timelineEffectBakeEyeBlink())
                            .invoke(baker, track.trackSource);
                    for (final Object attr : sourceEffectAttrs) {
                        if (attr != null) {
                            tc.attrClearValue().invoke(attr);
                        }
                    }
                },
                () -> {
                    for (final Object attr : sourceEffectAttrs) {
                        if (attr != null && !core.keyframeFrames(attr).isEmpty()) {
                            return false;
                        }
                    }
                    return true;
                });
        final Map<ParameterId, Integer> counts = new LinkedHashMap<>();
        for (final Map.Entry<ParameterId, Object> entry : targetAttrs.entrySet()) {
            counts.put(entry.getKey(), core.keyframeFrames(entry.getValue()).size());
        }
        return new AnimationTrack.EffectParameterBakeResult(
                List.copyOf(targetAttrs.keySet()), counts, clearSourceEffect);
    }

    private static void requireEffectParameterBakeAuthorization(final EditorTimelineAccessCore core) {
        if (!core.writeAuthorized()
                || !core.resolver.authorizesFeature(
                        EditorAnimationTimelineEditSelectorContract.ADAPTER_SLICE_ID,
                        EditorAnimationTimelineEditSelectorContract.WRITE_CAPABILITY_ID,
                        EditorAnimationTimelineEditSelectorContract.EFFECT_PARAMETER_BAKE_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Animation track effect parameter baking is unavailable without exact verified host evidence.");
        }
    }

    private static List<ParameterId> decodeEffectParameterIds(
            final EditorTimelineAccessCore core, final Object rawList) {
        if (rawList == null) {
            return List.of();
        }
        final List<?> items = core.list(rawList, "Editor animation effect parameter attribute ids");
        final List<ParameterId> result = new ArrayList<>(items.size());
        for (final Object attrId : items) {
            if (attrId == null) {
                continue;
            }
            final String raw = core.text(
                    core.handles().sceneMovie().idValue().invoke(attrId),
                    "Editor animation effect parameter attribute id");
            final String paramId =
                    raw.startsWith(LIVE2D_PARAM_ATTR_PREFIX) ? raw.substring(LIVE2D_PARAM_ATTR_PREFIX.length()) : raw;
            if (!paramId.isBlank()) {
                result.add(new ParameterId(paramId));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Projection and write helpers for {@code CMvEffect_Live2DParameter.getParameterGroupList()} and
     * {@code CMvEffect_VisualDefault.attrFrameStep} on a {@link ProjectedTrack}.
     */
    static final class ParameterGroupSupport {

        private ParameterGroupSupport() {}

        static List<AnimationParameterGroup> parameterGroups(final ProjectedTrack track) {
            return EditorHostThread.dispatch("Cubism animation parameter groups read", () -> {
                final EditorTimelineAccessCore core = track.core;
                core.requireCurrent();
                final GeneratedTimelineTrackCurveCallSites tc = core.handles().trackCurve();
                final GeneratedTimelineParameterGroupCallSites pg =
                        core.handles().parameterGroup();
                final Object effectManager = tc.trackSourceEffectManager().invoke(track.trackSource);
                if (effectManager == null) {
                    return List.of();
                }
                core.requireInstance(
                        "cubism.editor-model.effect-manager.class",
                        effectManager,
                        "Editor animation effect manager is invalid.");
                final List<Object> effects =
                        core.objectArray(pg.effectManagerEffects().invoke(effectManager), "Editor animation effects");
                for (final Object effect : effects) {
                    if (effect == null || !pg.effectParameterClass().isInstance(effect)) {
                        continue;
                    }
                    final String effectId = core.text(
                            core.handles()
                                    .sceneMovie()
                                    .idValue()
                                    .invoke(tc.effectId().invoke(effect)),
                            "Editor animation parameter effect id");
                    final Object rawList = pg.effectParameterGroupList().invoke(effect);
                    if (rawList == null) {
                        return List.of();
                    }
                    final List<?> rawGroups = core.list(rawList, "Editor animation parameter groups");
                    final List<AnimationParameterGroup> result = new ArrayList<>(rawGroups.size());
                    for (final Object group : rawGroups) {
                        if (group == null) {
                            continue;
                        }
                        core.requireInstance(
                                "cubism.editor-model.mv-parameter-group.class",
                                group,
                                "Editor animation parameter group is invalid.");
                        final String id = core.text(
                                core.handles()
                                        .sceneMovie()
                                        .idValue()
                                        .invoke(pg.mvParameterGroupId().invoke(group)),
                                "Editor animation parameter group id");
                        final Object rawGuid = pg.mvParameterGroupGuid().invoke(group);
                        final Optional<String> guid = rawGuid == null
                                ? Optional.empty()
                                : Optional.of(core.guidValue(rawGuid, "Editor animation parameter group guid"));
                        result.add(new ProjectedParameterGroup(core, track, group, effectId, id, guid));
                    }
                    return List.copyOf(result);
                }
                return List.of();
            });
        }

        static Optional<AnimationAttribute> visualFrameStepAttribute(final ProjectedTrack track) {
            return EditorHostThread.dispatch("Cubism animation track visual frame-step read", () -> {
                final EditorTimelineAccessCore core = track.core;
                core.requireCurrent();
                final GeneratedTimelineTrackCurveCallSites tc = core.handles().trackCurve();
                final GeneratedTimelineParameterGroupCallSites pg =
                        core.handles().parameterGroup();
                final Object visualEffect = tc.trackSourceVisualEffect().invoke(track.trackSource);
                if (visualEffect == null || !pg.effectVisualDefaultClass().isInstance(visualEffect)) {
                    return Optional.empty();
                }
                final Object rawAttr = pg.effectVisualDefaultAttrFrameStep().invoke(visualEffect);
                if (rawAttr == null) {
                    return Optional.empty();
                }
                final String effectId = core.text(
                        core.handles()
                                .sceneMovie()
                                .idValue()
                                .invoke(tc.effectId().invoke(visualEffect)),
                        "Editor animation visual-default effect id");
                return Optional.of(projectFrameStepAttribute(core, rawAttr, effectId, track));
            });
        }

        static void setVisualFrameStepAttribute(final ProjectedTrack track, final AnimationAttribute attribute) {
            EditorHostThread.dispatch("Cubism animation track visual frame-step write", () -> {
                final EditorTimelineAccessCore core = track.core;
                core.requireWriteAuthorization();
                core.requireCurrent();
                final Object replacement = attribute == null ? null : unwrapIntegerAttribute(core, attribute);
                final GeneratedTimelineTrackCurveCallSites tc = core.handles().trackCurve();
                final GeneratedTimelineParameterGroupCallSites pg =
                        core.handles().parameterGroup();
                final Object visualEffect = tc.trackSourceVisualEffect().invoke(track.trackSource);
                if (visualEffect == null || !pg.effectVisualDefaultClass().isInstance(visualEffect)) {
                    throw new UnsupportedOperationException(
                            "Track does not have a CMvEffect_VisualDefault effect: " + track.guid);
                }
                final AnimationParameterGroupLifecycleEvents events = track.projector.parameterGroupLifecycleEvents();
                final Optional<String> trackGuidOpt =
                        AnimationParameterGroupLifecycleEvents.nonBlankOptional(track.guid);
                final Optional<String> groupIdOpt = Optional.empty();
                final AnimationParameterGroupLifecycleEvent.Operation op =
                        AnimationParameterGroupLifecycleEvent.Operation.SET_VISUAL_FRAME_STEP_ATTRIBUTE;
                AnimationParameterGroupLifecycleEvents.vetoOrThrow(events, op, trackGuidOpt, groupIdOpt);
                DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {
                    if (events != null) {
                        events.before(op, trackGuidOpt, groupIdOpt);
                    }
                    boolean succeeded = false;
                    try {
                        final Object sceneDocument = core.sceneDocument(track.fileContent, track.sceneSource);
                        core.write(
                                sceneDocument,
                                visualEffect,
                                "Turboism: Set Visual Track Frame Step",
                                () -> pg.effectVisualDefaultSetAttrFrameStep().invoke(visualEffect, replacement),
                                () -> pg.effectVisualDefaultAttrFrameStep().invoke(visualEffect) == replacement,
                                events == null
                                        ? null
                                        : () -> events.notifyUndoRedoStateChanged(trackGuidOpt, groupIdOpt));
                        if (events != null) {
                            events.on(op, trackGuidOpt, groupIdOpt);
                        }
                        succeeded = true;
                    } finally {
                        if (events != null) {
                            events.after(op, trackGuidOpt, groupIdOpt, succeeded);
                        }
                    }
                });
                return null;
            });
        }

        static AnimationAttribute projectFrameStepAttribute(
                final EditorTimelineAccessCore core,
                final Object rawAttr,
                final String effectId,
                final ProjectedTrack track) {
            return EditorAnimationTimelineAccess.projectAttribute(
                    core,
                    rawAttr,
                    effectId,
                    false,
                    false,
                    track.trackSource,
                    track.sceneSource,
                    track.fileContent,
                    false);
        }

        static Object unwrapIntegerAttribute(final EditorTimelineAccessCore core, final AnimationAttribute attribute) {
            if (!(attribute instanceof ProjectedAttribute projected)) {
                throw new IllegalArgumentException(
                        "Frame-step attribute must be a host-backed INTEGER AnimationAttribute.");
            }
            if (projected.kind != AnimationAttributeKind.INTEGER) {
                throw new IllegalArgumentException(
                        "Frame-step attribute must have AnimationAttributeKind.INTEGER, not " + projected.kind);
            }
            final Object raw = projected.attribute;
            if (raw == null || !core.handles().parameterGroup().attrIClass().isInstance(raw)) {
                throw new IllegalArgumentException("Frame-step attribute is not backed by a host CMvAttrI instance.");
            }
            return raw;
        }
    }
}
