package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.sdk.cubism.event.AnimationParameterGroupLifecycleEvent;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationParameterGroup;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Live verified projection of a host {@code CMvParameter_Group} entry owned by a
 * {@code CMvEffect_Live2DParameter} effect.
 *
 * <p>All reads and writes run on the host EDT through prebound {@link GeneratedTimelineParameterGroupCallSites}.
 * Property mutations use {@code SimpleUndo} on the host group; native frame-step mutations
 * construct and register host {@code UndoAddOrRemove_StepFrame} undo entries inside the owning
 * scene's {@code ACEditMode} transaction.</p>
 */
final class ProjectedParameterGroup implements AnimationParameterGroup, DeferredSemanticLifecycleScope.VetoGuarded {

    private final EditorTimelineAccessCore core;
    private final ProjectedTrack track;
    private final Object hostGroup;
    private final String effectId;
    private final String id;
    private final Optional<String> guid;

    ProjectedParameterGroup(
            final EditorTimelineAccessCore core,
            final ProjectedTrack track,
            final Object hostGroup,
            final String effectId,
            final String id,
            final Optional<String> guid) {
        this.core = Objects.requireNonNull(core, "core");
        this.track = Objects.requireNonNull(track, "track");
        this.hostGroup = Objects.requireNonNull(hostGroup, "hostGroup");
        this.effectId = Objects.requireNonNull(effectId, "effectId");
        this.id = Objects.requireNonNull(id, "id");
        this.guid = Objects.requireNonNull(guid, "guid");
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public Optional<String> guid() {
        return guid;
    }

    @Override
    public boolean shyMode() {
        return EditorHostThread.dispatch("Cubism animation parameter group shyMode read", () -> {
            core.requireCurrent();
            return core.flag(
                    core.handles().parameterGroup().mvParameterGroupShyMode().invoke(hostGroup),
                    "Editor animation parameter group shyMode");
        });
    }

    @Override
    public void setShyMode(final boolean shyMode) {
        EditorHostThread.dispatch("Cubism animation parameter group shyMode write", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            final AnimationParameterGroupLifecycleEvents events = track.projector.parameterGroupLifecycleEvents();
            final Optional<String> trackGuidOpt = AnimationParameterGroupLifecycleEvents.nonBlankOptional(track.guid);
            final Optional<String> groupIdOpt = AnimationParameterGroupLifecycleEvents.nonBlankOptional(id);
            final AnimationParameterGroupLifecycleEvent.Operation op =
                    AnimationParameterGroupLifecycleEvent.Operation.SET_SHY_MODE;
            AnimationParameterGroupLifecycleEvents.vetoOrThrow(events, op, trackGuidOpt, groupIdOpt);
            DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {
                if (events != null) {
                    events.before(op, trackGuidOpt, groupIdOpt);
                }
                boolean succeeded = false;
                try {
                    final Object sceneDocument = core.sceneDocument(track.fileContent, track.sceneSource);
                    final GeneratedTimelineParameterGroupCallSites tc =
                            core.handles().parameterGroup();
                    core.write(
                            sceneDocument,
                            hostGroup,
                            "Turboism: Set Parameter Group Shy Mode",
                            () -> tc.mvParameterGroupSetShyMode().invoke(hostGroup, shyMode),
                            () -> core.flag(
                                            tc.mvParameterGroupShyMode().invoke(hostGroup),
                                            "Editor animation parameter group shyMode")
                                    == shyMode,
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

    @Override
    public boolean freezeMode() {
        return EditorHostThread.dispatch("Cubism animation parameter group freezeMode read", () -> {
            core.requireCurrent();
            return core.flag(
                    core.handles().parameterGroup().mvParameterGroupFreezeMode().invoke(hostGroup),
                    "Editor animation parameter group freezeMode");
        });
    }

    @Override
    public void setFreezeMode(final boolean freezeMode) {
        EditorHostThread.dispatch("Cubism animation parameter group freezeMode write", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            final AnimationParameterGroupLifecycleEvents events = track.projector.parameterGroupLifecycleEvents();
            final Optional<String> trackGuidOpt = AnimationParameterGroupLifecycleEvents.nonBlankOptional(track.guid);
            final Optional<String> groupIdOpt = AnimationParameterGroupLifecycleEvents.nonBlankOptional(id);
            final AnimationParameterGroupLifecycleEvent.Operation op =
                    AnimationParameterGroupLifecycleEvent.Operation.SET_FREEZE_MODE;
            AnimationParameterGroupLifecycleEvents.vetoOrThrow(events, op, trackGuidOpt, groupIdOpt);
            DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {
                if (events != null) {
                    events.before(op, trackGuidOpt, groupIdOpt);
                }
                boolean succeeded = false;
                try {
                    final Object sceneDocument = core.sceneDocument(track.fileContent, track.sceneSource);
                    final GeneratedTimelineParameterGroupCallSites tc =
                            core.handles().parameterGroup();
                    core.write(
                            sceneDocument,
                            hostGroup,
                            "Turboism: Set Parameter Group Freeze Mode",
                            () -> tc.mvParameterGroupSetFreezeMode().invoke(hostGroup, freezeMode),
                            () -> core.flag(
                                            tc.mvParameterGroupFreezeMode().invoke(hostGroup),
                                            "Editor animation parameter group freezeMode")
                                    == freezeMode,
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

    @Override
    public Optional<Boolean> expanded() {
        return EditorHostThread.dispatch("Cubism animation parameter group expanded read", () -> {
            core.requireCurrent();
            final Object raw =
                    core.handles().parameterGroup().mvParameterGroupExpanded().invoke(hostGroup);
            return raw == null
                    ? Optional.empty()
                    : Optional.of(core.flag(raw, "Editor animation parameter group expanded"));
        });
    }

    @Override
    public void setExpanded(final Boolean expanded) {
        EditorHostThread.dispatch("Cubism animation parameter group expanded write", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            final AnimationParameterGroupLifecycleEvents events = track.projector.parameterGroupLifecycleEvents();
            final Optional<String> trackGuidOpt = AnimationParameterGroupLifecycleEvents.nonBlankOptional(track.guid);
            final Optional<String> groupIdOpt = AnimationParameterGroupLifecycleEvents.nonBlankOptional(id);
            final AnimationParameterGroupLifecycleEvent.Operation op =
                    AnimationParameterGroupLifecycleEvent.Operation.SET_EXPANDED;
            AnimationParameterGroupLifecycleEvents.vetoOrThrow(events, op, trackGuidOpt, groupIdOpt);
            DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {
                if (events != null) {
                    events.before(op, trackGuidOpt, groupIdOpt);
                }
                boolean succeeded = false;
                try {
                    final Object sceneDocument = core.sceneDocument(track.fileContent, track.sceneSource);
                    final GeneratedTimelineParameterGroupCallSites tc =
                            core.handles().parameterGroup();
                    core.write(
                            sceneDocument,
                            hostGroup,
                            "Turboism: Set Parameter Group Expanded",
                            () -> tc.mvParameterGroupSetExpanded().invoke(hostGroup, expanded),
                            () -> Objects.equals(tc.mvParameterGroupExpanded().invoke(hostGroup), expanded),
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

    @Override
    public Optional<AnimationAttribute> frameStepAttribute() {
        return EditorHostThread.dispatch("Cubism animation parameter group frame-step read", () -> {
            core.requireCurrent();
            final Object rawAttr = core.handles()
                    .parameterGroup()
                    .mvParameterGroupAttrFrameStep()
                    .invoke(hostGroup);
            if (rawAttr == null) {
                return Optional.empty();
            }
            return Optional.of(ProjectedTrackWriteSupport.ParameterGroupSupport.projectFrameStepAttribute(
                    core, rawAttr, effectId, track));
        });
    }

    @Override
    public AnimationAttribute getOrCreateFrameStepAttribute() {
        return EditorHostThread.dispatch("Cubism animation parameter group frame-step create", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            final GeneratedTimelineParameterGroupCallSites tc = core.handles().parameterGroup();
            final Object existing = tc.mvParameterGroupAttrFrameStep().invoke(hostGroup);
            if (existing != null) {
                return ProjectedTrackWriteSupport.ParameterGroupSupport.projectFrameStepAttribute(
                        core, existing, effectId, track);
            }
            final AnimationParameterGroupLifecycleEvents events = track.projector.parameterGroupLifecycleEvents();
            final Optional<String> trackGuidOpt = AnimationParameterGroupLifecycleEvents.nonBlankOptional(track.guid);
            final Optional<String> groupIdOpt = AnimationParameterGroupLifecycleEvents.nonBlankOptional(id);
            final AnimationParameterGroupLifecycleEvent.Operation op =
                    AnimationParameterGroupLifecycleEvent.Operation.CREATE_FRAME_STEP_ATTRIBUTE;
            AnimationParameterGroupLifecycleEvents.vetoOrThrow(events, op, trackGuidOpt, groupIdOpt);
            return DeferredSemanticLifecycleScope.enterIfPresent(
                    () -> {
                        if (events != null) {
                            events.before(op, trackGuidOpt, groupIdOpt);
                        }
                        boolean succeeded = false;
                        try {
                            final Object created = tc.mvParameterGroupGetOrCreateFrameStepAttr()
                                    .invoke(hostGroup, track.trackSource);
                            if (created == null || !tc.attrIClass().isInstance(created)) {
                                throw new IllegalStateException(
                                        "Host getOrCreateFrameStepAttr did not return a valid CMvAttrI instance.");
                            }
                            final Object sceneDocument = core.sceneDocument(track.fileContent, track.sceneSource);
                            core.write(
                                    sceneDocument,
                                    "Turboism: Create Parameter Group Frame Step",
                                    () -> tc.undoAddOrRemoveStepFrameCreate()
                                            .construct(hostGroup, created, Boolean.TRUE),
                                    () -> tc.mvParameterGroupSetFrameStepAttr().invoke(hostGroup, created),
                                    () -> tc.mvParameterGroupAttrFrameStep().invoke(hostGroup) == created,
                                    events == null
                                            ? null
                                            : () -> events.notifyUndoRedoStateChanged(trackGuidOpt, groupIdOpt));
                            if (events != null) {
                                events.on(op, trackGuidOpt, groupIdOpt);
                            }
                            succeeded = true;
                            return ProjectedTrackWriteSupport.ParameterGroupSupport.projectFrameStepAttribute(
                                    core, created, effectId, track);
                        } finally {
                            if (events != null) {
                                events.after(op, trackGuidOpt, groupIdOpt, succeeded);
                            }
                        }
                    },
                    ignored -> true);
        });
    }

    @Override
    public void setFrameStepAttribute(final AnimationAttribute attribute) {
        Objects.requireNonNull(attribute, "frameStepAttribute");
        EditorHostThread.dispatch("Cubism animation parameter group frame-step write", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            final Object replacement =
                    ProjectedTrackWriteSupport.ParameterGroupSupport.unwrapIntegerAttribute(core, attribute);
            final GeneratedTimelineParameterGroupCallSites tc = core.handles().parameterGroup();
            final Object existing = tc.mvParameterGroupAttrFrameStep().invoke(hostGroup);
            if (existing == replacement) {
                return null;
            }
            final AnimationParameterGroupLifecycleEvents events = track.projector.parameterGroupLifecycleEvents();
            final Optional<String> trackGuidOpt = AnimationParameterGroupLifecycleEvents.nonBlankOptional(track.guid);
            final Optional<String> groupIdOpt = AnimationParameterGroupLifecycleEvents.nonBlankOptional(id);
            final AnimationParameterGroupLifecycleEvent.Operation op =
                    AnimationParameterGroupLifecycleEvent.Operation.SET_FRAME_STEP_ATTRIBUTE;
            AnimationParameterGroupLifecycleEvents.vetoOrThrow(events, op, trackGuidOpt, groupIdOpt);
            DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {
                if (events != null) {
                    events.before(op, trackGuidOpt, groupIdOpt);
                }
                boolean succeeded = false;
                try {
                    final List<Supplier<Object>> undoFactories = new ArrayList<>(2);
                    if (existing != null) {
                        undoFactories.add(() ->
                                tc.undoAddOrRemoveStepFrameCreate().construct(hostGroup, existing, Boolean.FALSE));
                    }
                    undoFactories.add(
                            () -> tc.undoAddOrRemoveStepFrameCreate().construct(hostGroup, replacement, Boolean.TRUE));
                    final Object sceneDocument = core.sceneDocument(track.fileContent, track.sceneSource);
                    core.writeWithUndos(
                            sceneDocument,
                            "Turboism: Set Parameter Group Frame Step",
                            undoFactories,
                            () -> tc.mvParameterGroupSetFrameStepAttr().invoke(hostGroup, replacement),
                            () -> tc.mvParameterGroupAttrFrameStep().invoke(hostGroup) == replacement,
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

    @Override
    public boolean deleteFrameStepAttribute() {
        return EditorHostThread.dispatch("Cubism animation parameter group frame-step delete", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            final GeneratedTimelineParameterGroupCallSites tc = core.handles().parameterGroup();
            final Object existing = tc.mvParameterGroupAttrFrameStep().invoke(hostGroup);
            if (existing == null) {
                return Boolean.FALSE;
            }
            final AnimationParameterGroupLifecycleEvents events = track.projector.parameterGroupLifecycleEvents();
            final Optional<String> trackGuidOpt = AnimationParameterGroupLifecycleEvents.nonBlankOptional(track.guid);
            final Optional<String> groupIdOpt = AnimationParameterGroupLifecycleEvents.nonBlankOptional(id);
            final AnimationParameterGroupLifecycleEvent.Operation op =
                    AnimationParameterGroupLifecycleEvent.Operation.DELETE_FRAME_STEP_ATTRIBUTE;
            AnimationParameterGroupLifecycleEvents.vetoOrThrow(events, op, trackGuidOpt, groupIdOpt);
            return DeferredSemanticLifecycleScope.enterIfPresent(
                    () -> {
                        if (events != null) {
                            events.before(op, trackGuidOpt, groupIdOpt);
                        }
                        boolean succeeded = false;
                        try {
                            final Object sceneDocument = core.sceneDocument(track.fileContent, track.sceneSource);
                            core.write(
                                    sceneDocument,
                                    "Turboism: Delete Parameter Group Frame Step",
                                    () -> tc.undoAddOrRemoveStepFrameCreate()
                                            .construct(hostGroup, existing, Boolean.FALSE),
                                    () -> tc.mvParameterGroupDeleteFrameStepAttr()
                                            .invoke(hostGroup),
                                    () -> tc.mvParameterGroupAttrFrameStep().invoke(hostGroup) == null,
                                    events == null
                                            ? null
                                            : () -> events.notifyUndoRedoStateChanged(trackGuidOpt, groupIdOpt));
                            if (events != null) {
                                events.on(op, trackGuidOpt, groupIdOpt);
                            }
                            succeeded = true;
                            return Boolean.TRUE;
                        } finally {
                            if (events != null) {
                                events.after(op, trackGuidOpt, groupIdOpt, succeeded);
                            }
                        }
                    },
                    Boolean::booleanValue);
        });
    }
}
