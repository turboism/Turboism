package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.sdk.cubism.event.AnimationParameterGroupLifecycleEvent;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationParameterGroup;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Projection and write helpers for {@code CMvEffect_Live2DParameter.getParameterGroupList()} and
 * {@code CMvEffect_VisualDefault.attrFrameStep} on a {@link ProjectedTrack}.
 */
final class ProjectedTrackParameterGroupSupport {

    private ProjectedTrackParameterGroupSupport() {}

    static List<AnimationParameterGroup> parameterGroups(final ProjectedTrack track) {
        return EditorHostThread.dispatch("Cubism animation parameter groups read", () -> {
            final EditorTimelineAccessCore core = track.core;
            core.requireCurrent();
            final GeneratedTimelineTrackCurveCallSites tc = core.handles().trackCurve();
            final GeneratedTimelineParameterGroupCallSites pg = core.handles().parameterGroup();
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
            final GeneratedTimelineParameterGroupCallSites pg = core.handles().parameterGroup();
            final Object visualEffect = tc.trackSourceVisualEffect().invoke(track.trackSource);
            if (visualEffect == null || !pg.effectVisualDefaultClass().isInstance(visualEffect)) {
                return Optional.empty();
            }
            final Object rawAttr = pg.effectVisualDefaultAttrFrameStep().invoke(visualEffect);
            if (rawAttr == null) {
                return Optional.empty();
            }
            final String effectId = core.text(
                    core.handles().sceneMovie().idValue().invoke(tc.effectId().invoke(visualEffect)),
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
            final GeneratedTimelineParameterGroupCallSites pg = core.handles().parameterGroup();
            final Object visualEffect = tc.trackSourceVisualEffect().invoke(track.trackSource);
            if (visualEffect == null || !pg.effectVisualDefaultClass().isInstance(visualEffect)) {
                throw new UnsupportedOperationException(
                        "Track does not have a CMvEffect_VisualDefault effect: " + track.guid);
            }
            final AnimationParameterGroupLifecycleEvents events = track.projector.parameterGroupLifecycleEvents();
            final Optional<String> trackGuidOpt = AnimationParameterGroupLifecycleEvents.nonBlankOptional(track.guid);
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
                            events == null ? null : () -> events.notifyUndoRedoStateChanged(trackGuidOpt, groupIdOpt));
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
                core, rawAttr, effectId, false, false, track.trackSource, track.sceneSource, track.fileContent, false);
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
