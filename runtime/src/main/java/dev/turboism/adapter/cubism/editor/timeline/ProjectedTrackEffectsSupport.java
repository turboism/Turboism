package dev.turboism.adapter.cubism.editor.timeline;

import static dev.turboism.adapter.cubism.editor.timeline.TimelineProjectionValues.*;
import static dev.turboism.adapter.cubism.editor.timeline.TimelineTrackBindingSupport.*;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationEyeBlinkEffect;
import dev.turboism.sdk.cubism.model.AnimationFormEditEffect;
import dev.turboism.sdk.cubism.model.AnimationLipSyncEffect;
import dev.turboism.sdk.cubism.model.AnimationSceneTrackSettings;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** Eye-blink, lip-sync, form-edit, and scene-track effect helpers for {@link ProjectedTrack}. */
final class ProjectedTrackEffectsSupport {

    private final ProjectedTrack track;
    private final EditorTimelineAccessCore core;
    private final Object trackSource;
    private final Object sceneSource;
    private final Object fileContent;
    private final AnimationTrackKind kind;
    private final String guid;
    private final EditorAnimationTimelineAccess projector;

    private ProjectedTrackEffectsSupport(final ProjectedTrack track) {
        this.track = track;
        this.core = track.core;
        this.trackSource = track.trackSource;
        this.sceneSource = track.sceneSource;
        this.fileContent = track.fileContent;
        this.kind = track.kind;
        this.guid = track.guid;
        this.projector = track.projector;
    }

    static Optional<AnimationEyeBlinkEffect> eyeBlinkEffect(final ProjectedTrack track) {
        return new ProjectedTrackEffectsSupport(track).eyeBlinkEffect();
    }

    static void setEyeBlinkEffect(final ProjectedTrack track, final AnimationEyeBlinkEffect effect) {
        new ProjectedTrackEffectsSupport(track).setEyeBlinkEffect(effect);
    }

    static Optional<AnimationLipSyncEffect> lipSyncEffect(final ProjectedTrack track) {
        return new ProjectedTrackEffectsSupport(track).lipSyncEffect();
    }

    static void setLipSyncEffect(final ProjectedTrack track, final AnimationLipSyncEffect effect) {
        new ProjectedTrackEffectsSupport(track).setLipSyncEffect(effect);
    }

    static Optional<AnimationFormEditEffect> formEditEffect(final ProjectedTrack track) {
        return new ProjectedTrackEffectsSupport(track).formEditEffect();
    }

    static void setFormEditEffect(final ProjectedTrack track, final AnimationFormEditEffect effect) {
        new ProjectedTrackEffectsSupport(track).setFormEditEffect(effect);
    }

    static Optional<AnimationSceneTrackSettings> sceneTrackSettings(final ProjectedTrack track) {
        return new ProjectedTrackEffectsSupport(track).sceneTrackSettings();
    }

    static void setWorkAreaReferenced(final ProjectedTrack track, final boolean referenced) {
        new ProjectedTrackEffectsSupport(track).setWorkAreaReferenced(referenced);
    }

    static void setTimeRemapped(final ProjectedTrack track, final boolean enabled) {
        new ProjectedTrackEffectsSupport(track).setTimeRemapped(enabled);
    }

    static void requireTextTrack(final ProjectedTrack track) {
        new ProjectedTrackEffectsSupport(track).requireTextTrack();
    }

    private void editTrack(final String label, final Runnable mutation, final BooleanSupplier verifyApplied) {
        track.editTrack(label, mutation, verifyApplied);
    }

    public Optional<AnimationEyeBlinkEffect> eyeBlinkEffect() {
        return EditorHostThread.dispatch("Cubism animation EyeBlink effect read", () -> {
            core.requireCurrent();
            if (!isMotionExportableTrack()) {
                return Optional.empty();
            }
            final Object effect = core.resolver.invoke("cubism.editor-model.track-model.eye-blink", trackSource);
            if (effect == null) {
                return Optional.empty();
            }
            core.requireInstance(
                    "cubism.editor-model.effect-eye-blink.class",
                    effect,
                    "Editor animation EyeBlink effect is invalid.");
            return Optional.of(readEyeBlinkEffectOnEdt(effect));
        });
    }

    private AnimationEyeBlinkEffect readEyeBlinkEffectOnEdt(final Object effect) {
        final boolean active = core.flag(
                core.resolver.invoke("cubism.editor-model.effect.active", effect),
                "Editor animation EyeBlink active flag");
        final Object rawName = core.resolver.invoke("cubism.editor-model.effect-eye-blink.name", effect);
        final String effectName = rawName instanceof String s ? s : "";
        final List<ParameterId> paramIds = decodeEffectParameterIds(
                core.resolver.invoke("cubism.editor-model.effect-eye-blink.param-attr-ids", effect));
        final boolean invert = core.flag(
                core.resolver.readField("cubism.editor-model.effect-eye-blink.invert", effect),
                "Editor animation EyeBlink invert flag");
        final boolean relative = core.flag(
                core.resolver.readField("cubism.editor-model.effect-eye-blink.relative", effect),
                "Editor animation EyeBlink relative flag");
        return new AnimationEyeBlinkEffect(active, effectName, paramIds, invert, relative);
    }

    void setEyeBlinkEffect(final AnimationEyeBlinkEffect effect) {
        Objects.requireNonNull(effect, "effect");
        EditorHostThread.dispatch("Cubism animation EyeBlink effect write", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            requireMotionExportableTrack();
            final Object nativeEffect = core.resolver.invoke("cubism.editor-model.track-model.eye-blink", trackSource);
            if (nativeEffect == null) {
                throw new IllegalStateException("Motion-exportable track has no EyeBlink effect: " + guid);
            }
            core.requireInstance(
                    "cubism.editor-model.effect-eye-blink.class",
                    nativeEffect,
                    "Editor animation EyeBlink effect is invalid.");
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            final Object attrIdList = encodeEffectParameterIds(effect.targetParameterIds());
            core.write(
                    sceneDocument,
                    nativeEffect,
                    "Turboism: Set EyeBlink Effect",
                    () -> {
                        core.resolver.invoke("cubism.editor-model.effect.set-active", nativeEffect, effect.active());
                        core.resolver.invoke(
                                "cubism.editor-model.effect-eye-blink.set-name", nativeEffect, effect.name());
                        core.resolver.invoke(
                                "cubism.editor-model.effect-eye-blink.set-param-attr-ids", nativeEffect, attrIdList);
                        core.resolver.writeField(
                                "cubism.editor-model.effect-eye-blink.invert", nativeEffect, effect.invert());
                        core.resolver.writeField(
                                "cubism.editor-model.effect-eye-blink.relative", nativeEffect, effect.relative());
                    },
                    () -> effect.equals(readEyeBlinkEffectOnEdt(nativeEffect)));
            return null;
        });
    }

    Optional<AnimationLipSyncEffect> lipSyncEffect() {
        return EditorHostThread.dispatch("Cubism animation LipSync effect read", () -> {
            core.requireCurrent();
            if (!isMotionExportableTrack()) {
                return Optional.empty();
            }
            final Object effect = core.resolver.invoke("cubism.editor-model.track-model.lip-sync", trackSource);
            if (effect == null) {
                return Optional.empty();
            }
            core.requireInstance(
                    "cubism.editor-model.effect-lip-sync.class", effect, "Editor animation LipSync effect is invalid.");
            return Optional.of(readLipSyncEffectOnEdt(effect));
        });
    }

    private AnimationLipSyncEffect readLipSyncEffectOnEdt(final Object effect) {
        final boolean active = core.flag(
                core.resolver.invoke("cubism.editor-model.effect.active", effect),
                "Editor animation LipSync active flag");
        final Object rawName = core.resolver.invoke("cubism.editor-model.effect-lip-sync.name", effect);
        final String effectName = rawName instanceof String s ? s : "";
        final List<ParameterId> paramIds = decodeEffectParameterIds(
                core.resolver.invoke("cubism.editor-model.effect-lip-sync.param-attr-ids", effect));
        final boolean invert = core.flag(
                core.resolver.invoke("cubism.editor-model.effect-lip-sync.invert", effect),
                "Editor animation LipSync invert flag");
        final boolean relative = core.flag(
                core.resolver.invoke("cubism.editor-model.effect-lip-sync.relative", effect),
                "Editor animation LipSync relative flag");
        final Object rawSyncGuid =
                core.resolver.readField("cubism.editor-model.effect-lip-sync.sync-track-guid", effect);
        final Optional<String> syncGuid = rawSyncGuid == null
                ? Optional.empty()
                : Optional.of(core.guidValue(rawSyncGuid, "Editor animation LipSync sync track guid"));
        return new AnimationLipSyncEffect(active, effectName, paramIds, syncGuid, invert, relative);
    }

    void setLipSyncEffect(final AnimationLipSyncEffect effect) {
        Objects.requireNonNull(effect, "effect");
        final UUID syncUuid;
        if (effect.syncTrackGuid().isPresent()) {
            try {
                syncUuid = UUID.fromString(effect.syncTrackGuid().get());
            } catch (final IllegalArgumentException ex) {
                throw new IllegalArgumentException(
                        "LipSync syncTrackGuid must be a valid UUID: "
                                + effect.syncTrackGuid().get(),
                        ex);
            }
        } else {
            syncUuid = null;
        }
        EditorHostThread.dispatch("Cubism animation LipSync effect write", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            requireMotionExportableTrack();
            final Object nativeEffect = core.resolver.invoke("cubism.editor-model.track-model.lip-sync", trackSource);
            if (nativeEffect == null) {
                throw new IllegalStateException("Motion-exportable track has no LipSync effect: " + guid);
            }
            core.requireInstance(
                    "cubism.editor-model.effect-lip-sync.class",
                    nativeEffect,
                    "Editor animation LipSync effect is invalid.");
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            final Object attrIdList = encodeEffectParameterIds(effect.targetParameterIds());
            final Object nativeSyncGuid = syncUuid == null
                    ? null
                    : core.resolver.construct("cubism.editor-model.track-guid.from-uuid", syncUuid);
            core.write(
                    sceneDocument,
                    nativeEffect,
                    "Turboism: Set LipSync Effect",
                    () -> {
                        core.resolver.invoke("cubism.editor-model.effect.set-active", nativeEffect, effect.active());
                        core.resolver.invoke(
                                "cubism.editor-model.effect-lip-sync.set-name", nativeEffect, effect.name());
                        core.resolver.invoke(
                                "cubism.editor-model.effect-lip-sync.set-param-attr-ids", nativeEffect, attrIdList);
                        core.resolver.invoke(
                                "cubism.editor-model.effect-lip-sync.set-invert", nativeEffect, effect.invert());
                        core.resolver.invoke(
                                "cubism.editor-model.effect-lip-sync.set-relative", nativeEffect, effect.relative());
                        core.resolver.writeField(
                                "cubism.editor-model.effect-lip-sync.sync-track-guid", nativeEffect, nativeSyncGuid);
                    },
                    () -> effect.equals(readLipSyncEffectOnEdt(nativeEffect)));
            return null;
        });
    }

    Optional<AnimationFormEditEffect> formEditEffect() {
        return EditorHostThread.dispatch("Cubism animation FormEdit effect read", () -> {
            core.requireCurrent();
            if (!isLive2dModelTrack()) {
                return Optional.empty();
            }
            final Object effect = core.resolver.invoke("cubism.editor-model.track-model.form-edit", trackSource);
            if (effect == null) {
                return Optional.empty();
            }
            core.requireInstance(
                    "cubism.editor-model.effect-form-edit.class",
                    effect,
                    "Editor animation FormEdit effect is invalid.");
            return Optional.of(readFormEditEffectOnEdt(effect));
        });
    }

    private AnimationFormEditEffect readFormEditEffectOnEdt(final Object effect) {
        final boolean applyEditResult = core.flag(
                core.resolver.invoke("cubism.editor-model.effect-form-edit.apply-edit-result", effect),
                "Editor animation FormEdit applyEditResult flag");
        final boolean localFormAnimation = core.flag(
                core.resolver.invoke("cubism.editor-model.effect-form-edit.local-form-animation", effect),
                "Editor animation FormEdit localFormAnimation flag");
        final boolean flattenView = core.flag(
                core.resolver.invoke("cubism.editor-model.effect-form-edit.flatten-view", effect),
                "Editor animation FormEdit flattenView flag");
        return new AnimationFormEditEffect(applyEditResult, localFormAnimation, flattenView);
    }

    void setFormEditEffect(final AnimationFormEditEffect effect) {
        Objects.requireNonNull(effect, "effect");
        EditorHostThread.dispatch("Cubism animation FormEdit effect write", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            requireLive2dModelTrack();
            final Object nativeEffect = core.resolver.invoke("cubism.editor-model.track-model.form-edit", trackSource);
            if (nativeEffect == null) {
                throw new IllegalStateException("Live2D model track has no FormEdit effect: " + guid);
            }
            core.requireInstance(
                    "cubism.editor-model.effect-form-edit.class",
                    nativeEffect,
                    "Editor animation FormEdit effect is invalid.");
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            core.write(
                    sceneDocument,
                    nativeEffect,
                    "Turboism: Set FormEdit Effect",
                    () -> {
                        core.resolver.invoke(
                                "cubism.editor-model.effect-form-edit.set-apply-edit-result",
                                nativeEffect,
                                effect.applyEditResult());
                        core.resolver.invoke(
                                "cubism.editor-model.effect-form-edit.set-local-form-animation",
                                nativeEffect,
                                effect.localFormAnimation());
                        core.resolver.invoke(
                                "cubism.editor-model.effect-form-edit.set-flatten-view",
                                nativeEffect,
                                effect.flattenView());
                        AnimationBakingBridge.invalidateForFormAnimationMutation(trackSource);
                    },
                    () -> effect.equals(readFormEditEffectOnEdt(nativeEffect)));
            return null;
        });
    }

    private boolean isLive2dModelTrack() {
        return kind == AnimationTrackKind.LIVE2D_MODEL
                && core.resolver.isInstance("cubism.editor-model.track-model.class", trackSource);
    }

    private boolean isMotionExportableTrack() {
        return (kind == AnimationTrackKind.LIVE2D_MODEL || kind == AnimationTrackKind.MOC3)
                && core.resolver.isInstance("cubism.editor-model.track-motion-exportable.class", trackSource);
    }

    Optional<AnimationSceneTrackSettings> sceneTrackSettings() {
        if (kind != AnimationTrackKind.SCENE) {
            return Optional.empty();
        }
        return EditorHostThread.dispatch("Cubism animation scene track settings read", () -> {
            core.requireCurrent();
            return projector.sceneTrackSettings(trackSource);
        });
    }

    void setWorkAreaReferenced(final boolean referenced) {
        EditorHostThread.dispatch("Cubism animation scene track work-area write", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            requireSceneTrack();
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            core.write(
                    sceneDocument,
                    trackSource,
                    "Turboism: Set Scene Track Work Area Reference",
                    () -> core.resolver.invoke(
                            "cubism.editor-model.track-scene.set-work-area-referenced", trackSource, referenced),
                    () -> core.flag(
                                    core.resolver.invoke(
                                            "cubism.editor-model.track-scene.work-area-referenced", trackSource),
                                    "Editor animation scene track work-area reference flag")
                            == referenced);
            return null;
        });
    }

    void setTimeRemapped(final boolean enabled) {
        EditorHostThread.dispatch("Cubism animation scene track time remapping write", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            requireSceneTrack();
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            core.write(
                    sceneDocument,
                    trackSource,
                    "Turboism: Set Scene Track Time Remapping",
                    () -> {
                        if (enabled) {
                            core.resolver.invoke(
                                    "cubism.editor-model.track-scene.add-time-remap-effect",
                                    trackSource,
                                    Boolean.FALSE);
                        } else {
                            core.resolver.invoke(
                                    "cubism.editor-model.track-scene.remove-time-remap-effect", trackSource);
                        }
                    },
                    () -> core.flag(
                                    core.resolver.invoke("cubism.editor-model.track-scene.time-remapped", trackSource),
                                    "Editor animation scene track time remapping flag")
                            == enabled);
            return null;
        });
    }

    void requireTextTrack() {
        if (kind != AnimationTrackKind.TEXT
                || !core.resolver.isInstance("cubism.editor-model.track-text.class", trackSource)) {
            throw new IllegalStateException("Track is not a text track: " + guid);
        }
    }

    private void requireSceneTrack() {
        if (kind != AnimationTrackKind.SCENE
                || !core.resolver.isInstance("cubism.editor-model.track-scene.class", trackSource)) {
            throw new IllegalStateException("Track is not a nested scene track: " + guid);
        }
    }

    private void requireLive2dModelTrack() {
        if (!isLive2dModelTrack()) {
            throw new IllegalStateException("Track is not a Live2D model track: " + guid);
        }
    }

    private void requireMotionExportableTrack() {
        if (!isMotionExportableTrack()) {
            throw new IllegalStateException("Track is not a motion-exportable model track: " + guid);
        }
    }

    private List<ParameterId> decodeEffectParameterIds(final Object rawList) {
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
                    core.resolver.invoke("cubism.editor-model.id.value", attrId),
                    "Editor animation effect parameter attribute id");
            final String paramId = raw.startsWith("live2dParam_") ? raw.substring("live2dParam_".length()) : raw;
            if (!paramId.isBlank()) {
                result.add(new ParameterId(paramId));
            }
        }
        return List.copyOf(result);
    }

    private Object encodeEffectParameterIds(final List<ParameterId> parameterIds) {
        final List<Object> list = newNativeList(core, "Editor animation effect parameter attribute ids");
        for (final ParameterId parameterId : parameterIds) {
            final Object attrId =
                    core.resolver.construct("cubism.editor-model.attr-id.create", "live2dParam_" + parameterId.value());
            list.add(attrId);
        }
        return list;
    }
}
