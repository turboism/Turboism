package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationFormAnimation;
import dev.turboism.sdk.cubism.model.AnimationFormKeyframe;
import dev.turboism.sdk.cubism.model.AnimationFormObjectSnapshot;
import dev.turboism.sdk.cubism.model.AnimationFormObjectTrack;
import dev.turboism.sdk.cubism.model.AnimationFormPatch;
import dev.turboism.sdk.cubism.model.AnimationFormPoint;
import dev.turboism.sdk.cubism.model.AnimationFormScope;
import dev.turboism.sdk.cubism.model.AnimationFormState;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

final class ProjectedFormAnimation implements AnimationFormAnimation {

    private final EditorTimelineAccessCore core;
    private final Object trackSource;
    private final Object formAnimationSet;
    private final Object sceneSource;
    private final Object fileContent;

    ProjectedFormAnimation(
            final EditorTimelineAccessCore core,
            final Object trackSource,
            final Object formAnimationSet,
            final Object sceneSource,
            final Object fileContent) {
        this.core = core;
        this.trackSource = trackSource;
        this.formAnimationSet = formAnimationSet;
        this.sceneSource = sceneSource;
        this.fileContent = fileContent;
    }

    @Override
    public List<AnimationFormObjectTrack> tracks() {
        core.requireCurrent();
        final List<AnimationFormObjectTrack> result = new ArrayList<>();
        collectScopeTracks(AnimationFormScope.GLOBAL, result);
        collectScopeTracks(AnimationFormScope.LOCAL, result);
        return List.copyOf(result);
    }

    @Override
    public List<AnimationFormObjectSnapshot> readObjectSnapshots(
            final Optional<AnimationFormScope> scope,
            final Optional<String> objectGuid,
            final Optional<Integer> sampleFrame) {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(objectGuid, "objectGuid");
        if (objectGuid.isPresent() && objectGuid.get().isBlank()) {
            throw new IllegalArgumentException("objectGuid must be non-blank when present");
        }
        Objects.requireNonNull(sampleFrame, "sampleFrame");
        return EditorHostThread.dispatch("Cubism form animation snapshot read", () -> {
            core.requireCurrent();
            final String targetGuid = objectGuid.orElse(null);
            final List<AnimationFormObjectSnapshot> result = new ArrayList<>();
            if (scope.isPresent()) {
                collectScopeSnapshots(scope.get(), targetGuid, sampleFrame, result);
            } else {
                collectScopeSnapshots(AnimationFormScope.GLOBAL, targetGuid, sampleFrame, result);
                collectScopeSnapshots(AnimationFormScope.LOCAL, targetGuid, sampleFrame, result);
            }
            return List.copyOf(result);
        });
    }

    private void collectScopeTracks(final AnimationFormScope scope, final List<AnimationFormObjectTrack> output) {
        final boolean isLocal = scope == AnimationFormScope.LOCAL;
        final Object rawMap =
                core.handles().trackCurve().formAnimationSetFormMap().invoke(formAnimationSet, isLocal);
        if (!(rawMap instanceof Map<?, ?> map)) {
            return;
        }
        for (Object keyForms : map.values()) {
            if (keyForms == null) {
                continue;
            }
            final Object rawObjectGuid =
                    core.handles().trackCurve().formKeyFormsGuid().invoke(keyForms);
            final String objectGuid = core.guidValue(rawObjectGuid, "Form animation object guid");
            output.add(projectObjectTrack(scope, isLocal, keyForms, rawObjectGuid, objectGuid));
        }
    }

    private void collectScopeSnapshots(
            final AnimationFormScope scope,
            final String targetGuid,
            final Optional<Integer> sampleFrame,
            final List<AnimationFormObjectSnapshot> output) {
        final boolean isLocal = scope == AnimationFormScope.LOCAL;
        final Object rawMap =
                core.handles().trackCurve().formAnimationSetFormMap().invoke(formAnimationSet, isLocal);
        if (!(rawMap instanceof Map<?, ?> map)) {
            return;
        }
        for (Object keyForms : map.values()) {
            if (keyForms == null) {
                continue;
            }
            final Object rawObjectGuid =
                    core.handles().trackCurve().formKeyFormsGuid().invoke(keyForms);
            final String objectGuid = core.guidValue(rawObjectGuid, "Form animation object guid");
            if (targetGuid != null && !targetGuid.equals(objectGuid)) {
                continue;
            }
            final AnimationFormObjectTrack track =
                    projectObjectTrack(scope, isLocal, keyForms, rawObjectGuid, objectGuid);
            final Object attr =
                    core.handles().trackCurve().formKeyFormsTimeRemapping().invoke(keyForms);
            final Optional<AnimationAttribute> timeRemapping = attr == null
                    ? Optional.empty()
                    : Optional.of(EditorAnimationTimelineAccess.projectAttribute(
                            core, attr, "FormEdit", false, false, trackSource, sceneSource, fileContent, true));
            final Optional<AnimationFormState> interpolatedState;
            if (sampleFrame.isPresent()) {
                final Object interpolated = core.handles()
                        .trackCurve()
                        .formKeyFormsInterpolatedForm()
                        .invoke(keyForms, sampleFrame.get(), null);
                interpolatedState = readFormState(interpolated);
            } else {
                interpolatedState = Optional.empty();
            }
            output.add(new AnimationFormObjectSnapshot(track, timeRemapping, interpolatedState));
            if (targetGuid != null) {
                break;
            }
        }
    }

    private AnimationFormObjectTrack projectObjectTrack(
            final AnimationFormScope scope,
            final boolean isLocal,
            final Object keyForms,
            final Object rawObjectGuid,
            final String objectGuid) {
        final Object rawName = core.handles().trackCurve().formKeyFormsName().invoke(keyForms);
        final String objectName = rawName instanceof String text ? text : "";
        final Optional<String> parentDeformerGuid = readParentDeformerGuid(keyForms);
        final Optional<Boolean> topologyMatched = readTopologyMatched(rawObjectGuid, isLocal);
        final List<?> frameEntries = core.list(
                core.handles().trackCurve().formKeyFormsKeyframes().invoke(keyForms), "Form animation keyframes");
        final List<AnimationFormKeyframe> keyframes = new ArrayList<>(frameEntries.size());
        for (Object entry : frameEntries) {
            if (entry == null) {
                continue;
            }
            final int frame = core.intValue(
                    core.handles().trackCurve().formFramePos().invoke(entry), "Form animation keyframe pos");
            final Object targetForm =
                    core.handles().trackCurve().formFrameTargetForm().invoke(entry);
            final Object originalForm =
                    core.handles().trackCurve().formFrameOriginalForm().invoke(entry);
            keyframes.add(projectKeyframe(frame, targetForm, originalForm));
        }
        keyframes.sort(Comparator.comparingInt(AnimationFormKeyframe::frame));
        return new AnimationFormObjectTrack(
                objectGuid, objectName, scope, keyframes, parentDeformerGuid, topologyMatched);
    }

    private Optional<String> readParentDeformerGuid(final Object keyForms) {
        final Object rawParentGuid =
                core.handles().trackCurve().formKeyFormsParentDeformerGuid().invoke(keyForms);
        if (rawParentGuid == null) {
            return Optional.empty();
        }
        final String value = core.guidValue(rawParentGuid, "Form animation parent deformer guid");
        return value.isBlank() ? Optional.empty() : Optional.of(value);
    }

    private Optional<Boolean> readTopologyMatched(final Object paramGuid, final boolean isLocal) {
        if (paramGuid == null) {
            return Optional.empty();
        }
        final Object rawResult = core.handles()
                .trackCurve()
                .formAnimationSetIsSameTopology()
                .invoke(formAnimationSet, paramGuid, isLocal);
        return rawResult instanceof Boolean matched ? Optional.of(matched) : Optional.empty();
    }

    private List<AnimationFormPoint> readFormPoints(final Object targetForm) {
        if (targetForm == null) {
            return List.of();
        }
        final List<?> pointRefs = core.list(
                core.handles().trackCurve().formAllPointRef().invoke(targetForm), "Form animation point references");
        final List<AnimationFormPoint> points = new ArrayList<>(pointRefs.size());
        for (Object pointRef : pointRefs) {
            final Object pos = core.handles().trackCurve().pointRefPos().invoke(pointRef);
            core.requireInstance("cubism.editor-model.vector2.class", pos, "Form animation point position is invalid.");
            final float x =
                    core.floatValue(core.handles().sceneMovie().vector2X().invoke(pos), "Form animation point X");
            final float y =
                    core.floatValue(core.handles().sceneMovie().vector2Y().invoke(pos), "Form animation point Y");
            points.add(new AnimationFormPoint(x, y));
        }
        return List.copyOf(points);
    }

    @Override
    public AnimationFormKeyframe createKeyframe(
            final String objectGuid, final AnimationFormScope scope, final int frame, final boolean copyPreviousForm) {
        final UUID uuid = parseObjectGuid(objectGuid);
        Objects.requireNonNull(scope, "scope");
        return EditorHostThread.dispatch("Cubism form animation keyframe creation", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            final Object paramGuid =
                    core.handles().construct("cubism.editor-model.param-controllable-guid.create", uuid);
            final boolean isLocal = scope == AnimationFormScope.LOCAL;
            final Object[] createdForm = new Object[1];
            core.write(
                    sceneDocument,
                    "Turboism: Create Form Animation Keyframe",
                    () -> core.handles()
                            .trackCurve()
                            .formAnimationSetPrepareUndo()
                            .invoke(formAnimationSet),
                    () -> {
                        final Object form = core.handles()
                                .trackCurve()
                                .formAnimationSetCreateKeyframe()
                                .invoke(
                                        formAnimationSet,
                                        paramGuid,
                                        frame,
                                        copyPreviousForm,
                                        isLocal,
                                        Boolean.TRUE,
                                        Boolean.FALSE);
                        if (form == null) {
                            throw new IllegalStateException(
                                    "Cubism did not create a Form Animation keyframe for object: " + objectGuid);
                        }
                        createdForm[0] = form;
                        core.handles()
                                .trackCurve()
                                .formAnimationSetUpdateTrackInstance()
                                .invoke(formAnimationSet, frame, Boolean.TRUE);
                        AnimationBakingBridge.invalidateForFormAnimationMutation(trackSource);
                    },
                    () -> hasFormKeyframe(objectGuid, scope, frame));
            final Object entry = findKeyframeEntry(objectGuid, scope, frame);
            final Object targetForm =
                    core.handles().trackCurve().formFrameTargetForm().invoke(entry);
            final Object originalForm =
                    core.handles().trackCurve().formFrameOriginalForm().invoke(entry);
            return projectKeyframe(frame, targetForm != null ? targetForm : createdForm[0], originalForm);
        });
    }

    @Override
    public void updateKeyframePoints(
            final String objectGuid,
            final AnimationFormScope scope,
            final int frame,
            final List<AnimationFormPoint> points) {
        if (objectGuid == null || objectGuid.isBlank()) {
            throw new IllegalArgumentException("objectGuid must be non-blank");
        }
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(points, "points");
        if (points.isEmpty()) {
            throw new IllegalArgumentException("points must not be empty");
        }
        updateKeyframe(objectGuid, scope, frame, AnimationFormPatch.ofPoints(points));
    }

    @Override
    public void updateKeyframe(
            final String objectGuid, final AnimationFormScope scope, final int frame, final AnimationFormPatch patch) {
        if (objectGuid == null || objectGuid.isBlank()) {
            throw new IllegalArgumentException("objectGuid must be non-blank");
        }
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(patch, "patch");
        EditorHostThread.dispatch("Cubism form animation keyframe update", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            final Object targetForm = findTargetForm(objectGuid, scope, frame);
            final boolean isDrawable =
                    core.handles().trackCurve().drawableFormClass().isInstance(targetForm);
            final boolean isDeformer =
                    core.handles().trackCurve().deformerFormClass().isInstance(targetForm);
            final boolean isRotation =
                    core.handles().trackCurve().rotationFormClass().isInstance(targetForm);
            final boolean isArtPath =
                    core.handles().trackCurve().artPathFormClass().isInstance(targetForm);
            validatePatchCompatibility(patch, isDrawable, isDeformer, isRotation, isArtPath);

            final List<?> pointRefs;
            if (patch.points().isPresent()) {
                pointRefs = core.list(
                        core.handles().trackCurve().formAllPointRef().invoke(targetForm),
                        "Form animation point references");
                final List<AnimationFormPoint> expectedPoints = patch.points().orElseThrow();
                if (pointRefs.size() != expectedPoints.size()) {
                    throw new IllegalArgumentException("Expected " + pointRefs.size() + " points for keyframe at frame "
                            + frame + " but received " + expectedPoints.size());
                }
            } else {
                pointRefs = List.of();
            }

            final List<?> nativeArtPathPoints;
            if (patch.artPathPoints().isPresent()) {
                nativeArtPathPoints = core.list(
                        core.handles().trackCurve().artPathFormPositions().invoke(targetForm),
                        "Form animation ArtPath control points");
                final List<ArtPathPoint> expectedArtPathPoints =
                        patch.artPathPoints().orElseThrow();
                if (nativeArtPathPoints.size() != expectedArtPathPoints.size()) {
                    throw new IllegalArgumentException("Expected " + nativeArtPathPoints.size()
                            + " ArtPath control points for keyframe at frame " + frame + " but received "
                            + expectedArtPathPoints.size());
                }
            } else {
                nativeArtPathPoints = List.of();
            }

            if (patch.points().isPresent() && patch.artPathPoints().isPresent()) {
                validatePointsAndArtPathConsistency(
                        patch.points().orElseThrow(), patch.artPathPoints().orElseThrow());
            }

            core.write(
                    sceneDocument,
                    "Turboism: Update Form Animation Keyframe",
                    () -> core.handles()
                            .trackCurve()
                            .formAnimationSetPrepareUndo()
                            .invoke(formAnimationSet),
                    () -> {
                        if (patch.points().isPresent()) {
                            final List<AnimationFormPoint> targetPoints =
                                    patch.points().orElseThrow();
                            for (int i = 0; i < targetPoints.size(); i++) {
                                final AnimationFormPoint pt = targetPoints.get(i);
                                final Object vector = core.handles()
                                        .construct(
                                                "cubism.editor-model.vector2.create", (float) pt.x(), (float) pt.y());
                                core.handles()
                                        .trackCurve()
                                        .pointRefMoveToLocal()
                                        .invoke(pointRefs.get(i), vector, 1.0f);
                            }
                        }
                        if (patch.drawOrder().isPresent()) {
                            core.handles()
                                    .trackCurve()
                                    .drawableFormSetDrawOrder()
                                    .invoke(targetForm, patch.drawOrder().orElseThrow());
                        }
                        if (patch.opacity().isPresent()) {
                            (isDrawable
                                            ? core.handles().trackCurve().drawableFormSetOpacity()
                                            : core.handles().trackCurve().deformerFormSetOpacity())
                                    .invoke(targetForm, patch.opacity().orElseThrow());
                        }
                        if (patch.multiplyColor().isPresent()) {
                            writeFloatColor(
                                    (isDrawable
                                                    ? core.handles()
                                                            .trackCurve()
                                                            .drawableFormMultiplyColor()
                                                    : core.handles()
                                                            .trackCurve()
                                                            .deformerFormMultiplyColor())
                                            .invoke(targetForm),
                                    patch.multiplyColor().orElseThrow(),
                                    "multiplyColor");
                        }
                        if (patch.screenColor().isPresent()) {
                            writeFloatColor(
                                    (isDrawable
                                                    ? core.handles()
                                                            .trackCurve()
                                                            .drawableFormScreenColor()
                                                    : core.handles()
                                                            .trackCurve()
                                                            .deformerFormScreenColor())
                                            .invoke(targetForm),
                                    patch.screenColor().orElseThrow(),
                                    "screenColor");
                        }
                        if (patch.rotation().isPresent()) {
                            writeRotationForm(targetForm, patch.rotation().orElseThrow());
                        }
                        if (patch.artPathPoints().isPresent()) {
                            writeArtPathPoints(
                                    nativeArtPathPoints, patch.artPathPoints().orElseThrow());
                        }
                        core.handles().trackCurve().formSetUpdated().invoke(targetForm);
                        core.handles()
                                .trackCurve()
                                .formAnimationSetUpdateTrackInstance()
                                .invoke(formAnimationSet, frame, Boolean.TRUE);
                        AnimationBakingBridge.invalidateForFormAnimationMutation(trackSource);
                    },
                    () -> matchesFormPatch(targetForm, patch));
            return null;
        });
    }

    @Override
    public void removeKeyframe(final String objectGuid, final AnimationFormScope scope, final int frame) {
        final UUID uuid = parseObjectGuid(objectGuid);
        Objects.requireNonNull(scope, "scope");
        EditorHostThread.dispatch("Cubism form animation keyframe removal", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            final Object paramGuid =
                    core.handles().construct("cubism.editor-model.param-controllable-guid.create", uuid);
            final boolean isLocal = scope == AnimationFormScope.LOCAL;
            core.write(
                    sceneDocument,
                    "Turboism: Remove Form Animation Keyframe",
                    () -> core.handles()
                            .trackCurve()
                            .formAnimationSetPrepareUndo()
                            .invoke(formAnimationSet),
                    () -> {
                        core.handles()
                                .trackCurve()
                                .formAnimationSetRemoveKeyframe()
                                .invoke(formAnimationSet, paramGuid, frame, isLocal);
                        core.handles()
                                .trackCurve()
                                .formAnimationSetUpdateTrackInstance()
                                .invoke(formAnimationSet, frame, Boolean.TRUE);
                        AnimationBakingBridge.invalidateForFormAnimationMutation(trackSource);
                    },
                    () -> !hasFormKeyframe(objectGuid, scope, frame));
            return null;
        });
    }

    @Override
    public void resetKeyframe(final String objectGuid, final AnimationFormScope scope, final int frame) {
        final UUID uuid = parseObjectGuid(objectGuid);
        Objects.requireNonNull(scope, "scope");
        EditorHostThread.dispatch("Cubism form animation keyframe reset", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            final Object entry = findKeyframeEntry(objectGuid, scope, frame);
            final Object originalForm =
                    core.handles().trackCurve().formFrameOriginalForm().invoke(entry);
            final Optional<AnimationFormState> expectedOriginal = readFormState(originalForm);
            final Object paramGuid =
                    core.handles().construct("cubism.editor-model.param-controllable-guid.create", uuid);
            final boolean isLocal = scope == AnimationFormScope.LOCAL;
            core.write(
                    sceneDocument,
                    "Turboism: Reset Form Animation Keyframe",
                    () -> core.handles()
                            .trackCurve()
                            .formAnimationSetPrepareUndo()
                            .invoke(formAnimationSet),
                    () -> {
                        core.handles()
                                .trackCurve()
                                .formAnimationSetResetKeyframe()
                                .invoke(formAnimationSet, paramGuid, frame, isLocal);
                        core.handles()
                                .trackCurve()
                                .formAnimationSetUpdateTrackInstance()
                                .invoke(formAnimationSet, frame, Boolean.TRUE);
                        AnimationBakingBridge.invalidateForFormAnimationMutation(trackSource);
                    },
                    () -> {
                        if (!hasFormKeyframe(objectGuid, scope, frame)) {
                            return false;
                        }
                        if (expectedOriginal.isEmpty()) {
                            return true;
                        }
                        return matchesFormState(
                                findTargetForm(objectGuid, scope, frame), expectedOriginal.orElseThrow());
                    });
            return null;
        });
    }

    @Override
    public Optional<AnimationAttribute> timeRemappingAttribute(
            final String objectGuid, final AnimationFormScope scope) {
        if (objectGuid == null || objectGuid.isBlank()) {
            throw new IllegalArgumentException("objectGuid must be non-blank");
        }
        Objects.requireNonNull(scope, "scope");
        return EditorHostThread.dispatch("Cubism form animation time remapping read", () -> {
            core.requireCurrent();
            final Object keyForms = findKeyForms(objectGuid, scope);
            if (keyForms == null) {
                return Optional.empty();
            }
            final Object attr =
                    core.handles().trackCurve().formKeyFormsTimeRemapping().invoke(keyForms);
            if (attr == null) {
                return Optional.empty();
            }
            return Optional.of(EditorAnimationTimelineAccess.projectAttribute(
                    core, attr, "FormEdit", false, false, trackSource, sceneSource, fileContent, true));
        });
    }

    @Override
    public Optional<Boolean> isSameTopology(final String objectGuid, final AnimationFormScope scope) {
        final UUID uuid = parseObjectGuid(objectGuid);
        Objects.requireNonNull(scope, "scope");
        return EditorHostThread.dispatch("Cubism form animation topology check", () -> {
            core.requireCurrent();
            final Object paramGuid =
                    core.handles().construct("cubism.editor-model.param-controllable-guid.create", uuid);
            final boolean isLocal = scope == AnimationFormScope.LOCAL;
            return readTopologyMatched(paramGuid, isLocal);
        });
    }

    @Override
    public Optional<List<AnimationFormPoint>> interpolatedForm(
            final String objectGuid, final AnimationFormScope scope, final int frame) {
        if (objectGuid == null || objectGuid.isBlank()) {
            throw new IllegalArgumentException("objectGuid must be non-blank");
        }
        Objects.requireNonNull(scope, "scope");
        return EditorHostThread.dispatch("Cubism form animation interpolated form read", () -> {
            core.requireCurrent();
            final Object keyForms = findKeyForms(objectGuid, scope);
            if (keyForms == null) {
                return Optional.empty();
            }
            final Object interpolated =
                    core.handles().trackCurve().formKeyFormsInterpolatedForm().invoke(keyForms, frame, null);
            if (interpolated == null) {
                return Optional.empty();
            }
            return Optional.of(readFormPoints(interpolated));
        });
    }

    @Override
    public Optional<AnimationFormState> interpolatedFormState(
            final String objectGuid, final AnimationFormScope scope, final int frame) {
        if (objectGuid == null || objectGuid.isBlank()) {
            throw new IllegalArgumentException("objectGuid must be non-blank");
        }
        Objects.requireNonNull(scope, "scope");
        return EditorHostThread.dispatch("Cubism form animation interpolated form state read", () -> {
            core.requireCurrent();
            final Object keyForms = findKeyForms(objectGuid, scope);
            if (keyForms == null) {
                return Optional.empty();
            }
            final Object interpolated =
                    core.handles().trackCurve().formKeyFormsInterpolatedForm().invoke(keyForms, frame, null);
            return readFormState(interpolated);
        });
    }

    private Optional<AnimationFormState> readFormState(final Object form) {
        if (form == null) {
            return Optional.empty();
        }
        final List<AnimationFormPoint> points = readFormPoints(form);
        final boolean isDrawable =
                core.handles().trackCurve().drawableFormClass().isInstance(form);
        final boolean isDeformer =
                core.handles().trackCurve().deformerFormClass().isInstance(form);
        final boolean isRotation =
                core.handles().trackCurve().rotationFormClass().isInstance(form);
        final boolean isArtPath = core.handles().trackCurve().artPathFormClass().isInstance(form);

        final Optional<Integer> drawOrder = isDrawable
                ? Optional.of(core.intValue(
                        core.handles().trackCurve().drawableFormDrawOrder().invoke(form), "Form animation drawOrder"))
                : Optional.empty();

        final Optional<Float> opacity;
        final Optional<Color> multiplyColor;
        final Optional<Color> screenColor;
        if (isDrawable) {
            opacity = Optional.of(clampUnitIfNear(core.floatValue(
                    core.handles().trackCurve().drawableFormOpacity().invoke(form),
                    "Form animation drawable opacity")));
            multiplyColor = readOptionalFloatColor(
                    core.handles().trackCurve().drawableFormMultiplyColor().invoke(form));
            screenColor = readOptionalFloatColor(
                    core.handles().trackCurve().drawableFormScreenColor().invoke(form));
        } else if (isDeformer) {
            opacity = Optional.of(clampUnitIfNear(core.floatValue(
                    core.handles().trackCurve().deformerFormOpacity().invoke(form),
                    "Form animation deformer opacity")));
            multiplyColor = readOptionalFloatColor(
                    core.handles().trackCurve().deformerFormMultiplyColor().invoke(form));
            screenColor = readOptionalFloatColor(
                    core.handles().trackCurve().deformerFormScreenColor().invoke(form));
        } else {
            opacity = Optional.empty();
            multiplyColor = Optional.empty();
            screenColor = Optional.empty();
        }

        final Optional<RotationDeformerForm> rotation =
                isRotation ? Optional.of(readRotationForm(form)) : Optional.empty();
        final Optional<List<ArtPathPoint>> artPathPoints =
                isArtPath ? Optional.of(readArtPathPoints(form)) : Optional.empty();

        return Optional.of(new AnimationFormState(
                points, drawOrder, opacity, multiplyColor, screenColor, rotation, artPathPoints));
    }

    private Optional<Color> readOptionalFloatColor(final Object nativeColor) {
        if (nativeColor == null) {
            return Optional.empty();
        }
        return Optional.of(readFloatColor(nativeColor));
    }

    private Color readFloatColor(final Object nativeColor) {
        final float red = clampUnitIfNear(core.floatValue(
                core.handles().sceneMovie().floatColorRed().invoke(nativeColor), "Form animation color red"));
        final float green = clampUnitIfNear(core.floatValue(
                core.handles().sceneMovie().floatColorGreen().invoke(nativeColor), "Form animation color green"));
        final float blue = clampUnitIfNear(core.floatValue(
                core.handles().sceneMovie().floatColorBlue().invoke(nativeColor), "Form animation color blue"));
        final float alpha = clampUnitIfNear(core.floatValue(
                core.handles().sceneMovie().floatColorAlpha().invoke(nativeColor), "Form animation color alpha"));
        return new Color(red, green, blue, alpha);
    }

    private RotationDeformerForm readRotationForm(final Object form) {
        final float angle = core.floatValue(
                core.handles().trackCurve().rotationFormAngle().invoke(form), "Form animation rotation angle");
        final float originX = core.floatValue(
                core.handles().trackCurve().rotationFormOriginX().invoke(form), "Form animation rotation originX");
        final float originY = core.floatValue(
                core.handles().trackCurve().rotationFormOriginY().invoke(form), "Form animation rotation originY");
        final float scale = core.floatValue(
                core.handles().trackCurve().rotationFormScale().invoke(form), "Form animation rotation scale");
        final boolean reflectedX = Boolean.TRUE.equals(
                core.handles().trackCurve().rotationFormReflectX().invoke(form));
        final boolean reflectedY = Boolean.TRUE.equals(
                core.handles().trackCurve().rotationFormReflectY().invoke(form));
        return new RotationDeformerForm(angle, originX, originY, scale, reflectedX, reflectedY);
    }

    private List<ArtPathPoint> readArtPathPoints(final Object form) {
        final List<?> nativePoints = core.list(
                core.handles().trackCurve().artPathFormPositions().invoke(form),
                "Form animation ArtPath control points");
        final List<ArtPathPoint> result = new ArrayList<>(nativePoints.size());
        for (Object nativePoint : nativePoints) {
            core.requireInstance(
                    "cubism.editor-model.art-path-point.class",
                    nativePoint,
                    "Form animation ArtPath control point type is invalid.");
            final Object rawPointId =
                    core.handles().trackCurve().artPathPointId().invoke(nativePoint);
            final Optional<String> pointId;
            if (rawPointId == null) {
                pointId = Optional.empty();
            } else if (rawPointId instanceof String text) {
                final String trimmed = text.trim();
                pointId = trimmed.isEmpty() ? Optional.empty() : Optional.of(trimmed);
            } else {
                final String extracted = core.guidValue(rawPointId, "Form animation ArtPath point id")
                        .trim();
                pointId = extracted.isEmpty() ? Optional.empty() : Optional.of(extracted);
            }
            final Object curvePos =
                    core.handles().trackCurve().artPathPointCurvePosition().invoke(nativePoint);
            final Object vec =
                    core.handles().trackCurve().splineCurvePointPoint().invoke(curvePos);
            final float x = core.floatValue(
                    core.handles().sceneMovie().vectorX().invoke(vec), "Form animation ArtPath point x");
            final float y = core.floatValue(
                    core.handles().sceneMovie().vectorY().invoke(vec), "Form animation ArtPath point y");
            final float width = Math.max(
                    0.0f,
                    core.floatValue(
                            core.handles().trackCurve().artPathPointWidth().invoke(nativePoint),
                            "Form animation ArtPath point width"));
            final float opacity = clampUnitIfNear(core.floatValue(
                    core.handles().trackCurve().artPathPointOpacity().invoke(nativePoint),
                    "Form animation ArtPath point opacity"));
            final Object nativeColor =
                    core.handles().trackCurve().artPathPointColor().invoke(nativePoint);
            final Color color = readFloatColor(nativeColor);
            final boolean corner = Boolean.TRUE.equals(
                    core.handles().trackCurve().artPathPointCorner().invoke(nativePoint));
            result.add(new ArtPathPoint(pointId, new Point2(x, y), width, opacity, color, corner));
        }
        return List.copyOf(result);
    }

    private void writeFloatColor(final Object nativeColor, final Color color, final String label) {
        if (nativeColor == null) {
            throw new IllegalStateException("Cubism form " + label + " instance is null.");
        }
        core.handles().sceneMovie().floatColorSetRed().invoke(nativeColor, color.red());
        core.handles().sceneMovie().floatColorSetGreen().invoke(nativeColor, color.green());
        core.handles().sceneMovie().floatColorSetBlue().invoke(nativeColor, color.blue());
        core.handles().sceneMovie().floatColorSetAlpha().invoke(nativeColor, color.alpha());
    }

    private void writeRotationForm(final Object targetForm, final RotationDeformerForm rotation) {
        core.handles().trackCurve().rotationFormSetAngle().invoke(targetForm, rotation.angle());
        core.handles().trackCurve().rotationFormSetOriginX().invoke(targetForm, rotation.originX());
        core.handles().trackCurve().rotationFormSetOriginY().invoke(targetForm, rotation.originY());
        core.handles().trackCurve().rotationFormSetScale().invoke(targetForm, rotation.scale());
        core.handles().trackCurve().rotationFormSetReflectX().invoke(targetForm, rotation.reflectedX());
        core.handles().trackCurve().rotationFormSetReflectY().invoke(targetForm, rotation.reflectedY());
    }

    private void writeArtPathPoints(final List<?> nativePoints, final List<ArtPathPoint> artPathPoints) {
        for (int i = 0; i < artPathPoints.size(); i++) {
            final Object nativePoint = nativePoints.get(i);
            final ArtPathPoint point = artPathPoints.get(i);
            final Object curvePos =
                    core.handles().trackCurve().artPathPointCurvePosition().invoke(nativePoint);
            final Object vec = core.handles()
                    .construct(
                            "cubism.editor-model.vector.create",
                            point.position().x(),
                            point.position().y());
            core.handles().trackCurve().splineCurvePointSetPoint().invoke(curvePos, vec);
            core.handles().trackCurve().artPathPointSetWidth().invoke(nativePoint, point.width());
            core.handles().trackCurve().artPathPointSetOpacity().invoke(nativePoint, point.opacity());
            final Object nativeColor =
                    core.handles().trackCurve().artPathPointColor().invoke(nativePoint);
            writeFloatColor(nativeColor, point.color(), "artPathPoint.color");
            core.handles().trackCurve().artPathPointSetCorner().invoke(nativePoint, point.corner());
        }
    }

    private static void validatePatchCompatibility(
            final AnimationFormPatch patch,
            final boolean isDrawable,
            final boolean isDeformer,
            final boolean isRotation,
            final boolean isArtPath) {
        if (patch.drawOrder().isPresent() && !isDrawable) {
            throw new IllegalArgumentException(
                    "drawOrder is only supported on drawable Form Animation targets (ArtMesh/ArtPath).");
        }
        if (patch.opacity().isPresent() && !isDrawable && !isDeformer) {
            throw new IllegalArgumentException(
                    "opacity is only supported on drawable or deformer Form Animation targets.");
        }
        if (patch.multiplyColor().isPresent() && !isDrawable && !isDeformer) {
            throw new IllegalArgumentException(
                    "multiplyColor is only supported on drawable or deformer Form Animation targets.");
        }
        if (patch.screenColor().isPresent() && !isDrawable && !isDeformer) {
            throw new IllegalArgumentException(
                    "screenColor is only supported on drawable or deformer Form Animation targets.");
        }
        if (patch.rotation().isPresent() && !isRotation) {
            throw new IllegalArgumentException(
                    "rotation is only supported on RotationDeformer Form Animation targets.");
        }
        if (patch.artPathPoints().isPresent() && !isArtPath) {
            throw new IllegalArgumentException("artPathPoints is only supported on ArtPath Form Animation targets.");
        }
    }

    public static final float UNIT_CLAMP_EPSILON = 1e-5f;
    static final float FLOAT_CHANNEL_TOLERANCE = 1e-4f;
    static final double POINT_COORDINATE_TOLERANCE = 1e-4;

    private AnimationFormKeyframe projectKeyframe(final int frame, final Object targetForm, final Object originalForm) {
        final Optional<AnimationFormState> targetState = readFormState(targetForm);
        final Optional<AnimationFormState> originalState = readFormState(originalForm);
        final List<AnimationFormPoint> points =
                targetState.map(AnimationFormState::points).orElseGet(List::of);
        final List<AnimationFormPoint> originalPoints =
                originalState.map(AnimationFormState::points).orElseGet(List::of);
        return new AnimationFormKeyframe(frame, points, originalPoints, targetState, originalState);
    }

    private static void validatePointsAndArtPathConsistency(
            final List<AnimationFormPoint> points, final List<ArtPathPoint> artPathPoints) {
        if (points.size() != artPathPoints.size()) {
            throw new IllegalArgumentException("points count (" + points.size()
                    + ") must match artPathPoints count (" + artPathPoints.size()
                    + ") when both are supplied.");
        }
        for (int i = 0; i < points.size(); i++) {
            final AnimationFormPoint point = points.get(i);
            final Point2 artPos = artPathPoints.get(i).position();
            if (Math.abs(point.x() - artPos.x()) > POINT_COORDINATE_TOLERANCE
                    || Math.abs(point.y() - artPos.y()) > POINT_COORDINATE_TOLERANCE) {
                throw new IllegalArgumentException(
                        "points and artPathPoints positions must match when both are supplied (mismatch at index " + i
                                + ").");
            }
        }
    }

    public static float clampUnitIfNear(final float value) {
        if (value < 0.0f && value > -UNIT_CLAMP_EPSILON) {
            return 0.0f;
        }
        if (value > 1.0f && value < 1.0f + UNIT_CLAMP_EPSILON) {
            return 1.0f;
        }
        return value;
    }

    private boolean matchesFormPatch(final Object targetForm, final AnimationFormPatch patch) {
        final Optional<AnimationFormState> actualOpt = readFormState(targetForm);
        if (actualOpt.isEmpty()) {
            return false;
        }
        final AnimationFormState actual = actualOpt.orElseThrow();
        if (patch.points().isPresent()
                && !pointsClose(actual.points(), patch.points().orElseThrow())) {
            return false;
        }
        if (patch.drawOrder().isPresent() && !actual.drawOrder().equals(patch.drawOrder())) {
            return false;
        }
        if (patch.opacity().isPresent()
                && (actual.opacity().isEmpty()
                        || Math.abs(actual.opacity().orElseThrow()
                                        - patch.opacity().orElseThrow())
                                > FLOAT_CHANNEL_TOLERANCE)) {
            return false;
        }
        if (patch.multiplyColor().isPresent()
                && (actual.multiplyColor().isEmpty()
                        || !colorClose(
                                actual.multiplyColor().orElseThrow(),
                                patch.multiplyColor().orElseThrow()))) {
            return false;
        }
        if (patch.screenColor().isPresent()
                && (actual.screenColor().isEmpty()
                        || !colorClose(
                                actual.screenColor().orElseThrow(),
                                patch.screenColor().orElseThrow()))) {
            return false;
        }
        if (patch.rotation().isPresent()
                && (actual.rotation().isEmpty()
                        || !rotationClose(
                                actual.rotation().orElseThrow(),
                                patch.rotation().orElseThrow()))) {
            return false;
        }
        if (patch.artPathPoints().isPresent()
                && (actual.artPathPoints().isEmpty()
                        || !artPathPointsClose(
                                actual.artPathPoints().orElseThrow(),
                                patch.artPathPoints().orElseThrow()))) {
            return false;
        }
        return true;
    }

    private boolean matchesFormState(final Object targetForm, final AnimationFormState expected) {
        final Optional<AnimationFormState> actualOpt = readFormState(targetForm);
        if (actualOpt.isEmpty()) {
            return false;
        }
        final AnimationFormState actual = actualOpt.orElseThrow();
        if (!pointsClose(actual.points(), expected.points())) {
            return false;
        }
        if (!actual.drawOrder().equals(expected.drawOrder())) {
            return false;
        }
        if (!optionalClose(
                actual.opacity(), expected.opacity(), (a, b) -> Math.abs(a - b) <= FLOAT_CHANNEL_TOLERANCE)) {
            return false;
        }
        if (!optionalClose(actual.multiplyColor(), expected.multiplyColor(), ProjectedFormAnimation::colorClose)) {
            return false;
        }
        if (!optionalClose(actual.screenColor(), expected.screenColor(), ProjectedFormAnimation::colorClose)) {
            return false;
        }
        if (!optionalClose(actual.rotation(), expected.rotation(), ProjectedFormAnimation::rotationClose)) {
            return false;
        }
        if (!optionalClose(
                actual.artPathPoints(), expected.artPathPoints(), ProjectedFormAnimation::artPathPointsClose)) {
            return false;
        }
        return true;
    }

    private static <T> boolean optionalClose(
            final Optional<T> actual, final Optional<T> expected, final java.util.function.BiPredicate<T, T> eq) {
        if (actual.isPresent() != expected.isPresent()) {
            return false;
        }
        return actual.isEmpty() || eq.test(actual.orElseThrow(), expected.orElseThrow());
    }

    private static boolean pointsClose(
            final List<AnimationFormPoint> actualPoints, final List<AnimationFormPoint> expectedPoints) {
        if (actualPoints.size() != expectedPoints.size()) {
            return false;
        }
        for (int i = 0; i < expectedPoints.size(); i++) {
            final AnimationFormPoint expected = expectedPoints.get(i);
            final AnimationFormPoint actual = actualPoints.get(i);
            if (Math.abs(actual.x() - expected.x()) > POINT_COORDINATE_TOLERANCE
                    || Math.abs(actual.y() - expected.y()) > POINT_COORDINATE_TOLERANCE) {
                return false;
            }
        }
        return true;
    }

    private static boolean colorClose(final Color actual, final Color expected) {
        return Math.abs(actual.red() - expected.red()) <= FLOAT_CHANNEL_TOLERANCE
                && Math.abs(actual.green() - expected.green()) <= FLOAT_CHANNEL_TOLERANCE
                && Math.abs(actual.blue() - expected.blue()) <= FLOAT_CHANNEL_TOLERANCE
                && Math.abs(actual.alpha() - expected.alpha()) <= FLOAT_CHANNEL_TOLERANCE;
    }

    private static boolean rotationClose(final RotationDeformerForm actual, final RotationDeformerForm expected) {
        return Math.abs(actual.angle() - expected.angle()) <= FLOAT_CHANNEL_TOLERANCE
                && Math.abs(actual.originX() - expected.originX()) <= FLOAT_CHANNEL_TOLERANCE
                && Math.abs(actual.originY() - expected.originY()) <= FLOAT_CHANNEL_TOLERANCE
                && Math.abs(actual.scale() - expected.scale()) <= FLOAT_CHANNEL_TOLERANCE
                && actual.reflectedX() == expected.reflectedX()
                && actual.reflectedY() == expected.reflectedY();
    }

    private static boolean artPathPointsClose(
            final List<ArtPathPoint> actualPoints, final List<ArtPathPoint> expectedPoints) {
        if (actualPoints.size() != expectedPoints.size()) {
            return false;
        }
        for (int i = 0; i < expectedPoints.size(); i++) {
            final ArtPathPoint actual = actualPoints.get(i);
            final ArtPathPoint expected = expectedPoints.get(i);
            if (Math.abs(actual.position().x() - expected.position().x()) > FLOAT_CHANNEL_TOLERANCE
                    || Math.abs(actual.position().y() - expected.position().y()) > FLOAT_CHANNEL_TOLERANCE
                    || Math.abs(actual.width() - expected.width()) > FLOAT_CHANNEL_TOLERANCE
                    || Math.abs(actual.opacity() - expected.opacity()) > FLOAT_CHANNEL_TOLERANCE
                    || !colorClose(actual.color(), expected.color())
                    || actual.corner() != expected.corner()) {
                return false;
            }
        }
        return true;
    }

    private Object findKeyForms(final String objectGuid, final AnimationFormScope scope) {
        final boolean isLocal = scope == AnimationFormScope.LOCAL;
        final Object rawMap =
                core.handles().trackCurve().formAnimationSetFormMap().invoke(formAnimationSet, isLocal);
        if (!(rawMap instanceof Map<?, ?> map)) {
            return null;
        }
        for (Object keyForms : map.values()) {
            if (keyForms == null) {
                continue;
            }
            final String candidateGuid = core.guidValue(
                    core.handles().trackCurve().formKeyFormsGuid().invoke(keyForms), "Form animation object guid");
            if (objectGuid.equals(candidateGuid)) {
                return keyForms;
            }
        }
        return null;
    }

    private Object findKeyframeEntry(final String objectGuid, final AnimationFormScope scope, final int frame) {
        final Object keyForms = findKeyForms(objectGuid, scope);
        if (keyForms != null) {
            for (Object entry : core.list(
                    core.handles().trackCurve().formKeyFormsKeyframes().invoke(keyForms), "Form animation keyframes")) {
                if (entry == null) {
                    continue;
                }
                final int entryFrame = core.intValue(
                        core.handles().trackCurve().formFramePos().invoke(entry), "Form animation keyframe pos");
                if (entryFrame == frame) {
                    return entry;
                }
            }
        }
        throw new IllegalArgumentException(
                "Form animation keyframe not found for object " + objectGuid + " at frame " + frame);
    }

    private boolean hasFormKeyframe(final String objectGuid, final AnimationFormScope scope, final int frame) {
        final boolean isLocal = scope == AnimationFormScope.LOCAL;
        final Object rawMap =
                core.handles().trackCurve().formAnimationSetFormMap().invoke(formAnimationSet, isLocal);
        if (!(rawMap instanceof Map<?, ?> map)) {
            return false;
        }
        for (Object keyForms : map.values()) {
            if (keyForms == null) {
                continue;
            }
            final String candidateGuid = core.guidValue(
                    core.handles().trackCurve().formKeyFormsGuid().invoke(keyForms), "Form animation object guid");
            if (!objectGuid.equals(candidateGuid)) {
                continue;
            }
            for (Object entry : core.list(
                    core.handles().trackCurve().formKeyFormsKeyframes().invoke(keyForms), "Form animation keyframes")) {
                if (entry == null) {
                    continue;
                }
                final int entryFrame = core.intValue(
                        core.handles().trackCurve().formFramePos().invoke(entry), "Form animation keyframe pos");
                if (entryFrame == frame) {
                    return core.handles().trackCurve().formFrameTargetForm().invoke(entry) != null;
                }
            }
        }
        return false;
    }

    private Object findTargetForm(final String objectGuid, final AnimationFormScope scope, final int frame) {
        final boolean isLocal = scope == AnimationFormScope.LOCAL;
        final Object rawMap =
                core.handles().trackCurve().formAnimationSetFormMap().invoke(formAnimationSet, isLocal);
        if (!(rawMap instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(
                    "Form animation keyframe not found for object " + objectGuid + " at frame " + frame);
        }
        for (Object keyForms : map.values()) {
            if (keyForms == null) {
                continue;
            }
            final String candidateGuid = core.guidValue(
                    core.handles().trackCurve().formKeyFormsGuid().invoke(keyForms), "Form animation object guid");
            if (!objectGuid.equals(candidateGuid)) {
                continue;
            }
            for (Object entry : core.list(
                    core.handles().trackCurve().formKeyFormsKeyframes().invoke(keyForms), "Form animation keyframes")) {
                if (entry == null) {
                    continue;
                }
                final int entryFrame = core.intValue(
                        core.handles().trackCurve().formFramePos().invoke(entry), "Form animation keyframe pos");
                if (entryFrame == frame) {
                    final Object targetForm =
                            core.handles().trackCurve().formFrameTargetForm().invoke(entry);
                    if (targetForm == null) {
                        throw core.unavailable("Form animation target form is unavailable.");
                    }
                    return targetForm;
                }
            }
        }
        throw new IllegalArgumentException(
                "Form animation keyframe not found for object " + objectGuid + " at frame " + frame);
    }

    private static UUID parseObjectGuid(final String objectGuid) {
        if (objectGuid == null || objectGuid.isBlank()) {
            throw new IllegalArgumentException("objectGuid must be non-blank");
        }
        try {
            return UUID.fromString(objectGuid);
        } catch (final IllegalArgumentException failure) {
            throw new IllegalArgumentException("objectGuid must be a valid UUID: " + objectGuid, failure);
        }
    }
}
