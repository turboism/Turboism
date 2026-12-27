package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationFormAnimation;
import dev.turboism.sdk.cubism.model.AnimationFormKeyframe;
import dev.turboism.sdk.cubism.model.AnimationFormObjectTrack;
import dev.turboism.sdk.cubism.model.AnimationFormPoint;
import dev.turboism.sdk.cubism.model.AnimationFormScope;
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

    private void collectScopeTracks(final AnimationFormScope scope, final List<AnimationFormObjectTrack> output) {
        final boolean isLocal = scope == AnimationFormScope.LOCAL;
        final Object rawMap =
                core.resolver.invoke("cubism.editor-model.form-animation-set.form-map", formAnimationSet, isLocal);
        if (!(rawMap instanceof Map<?, ?> map)) {
            return;
        }
        for (Object keyForms : map.values()) {
            if (keyForms == null) {
                continue;
            }
            final Object rawObjectGuid = core.resolver.invoke("cubism.editor-model.form-key-forms.guid", keyForms);
            final String objectGuid = core.guidValue(rawObjectGuid, "Form animation object guid");
            final Object rawName = core.resolver.invoke("cubism.editor-model.form-key-forms.name", keyForms);
            final String objectName = rawName instanceof String text ? text : "";
            final Optional<String> parentDeformerGuid = readParentDeformerGuid(keyForms);
            final Optional<Boolean> topologyMatched = readTopologyMatched(rawObjectGuid, isLocal);
            final List<?> frameEntries = core.list(
                    core.resolver.invoke("cubism.editor-model.form-key-forms.keyframes", keyForms),
                    "Form animation keyframes");
            final List<AnimationFormKeyframe> keyframes = new ArrayList<>(frameEntries.size());
            for (Object entry : frameEntries) {
                if (entry == null) {
                    continue;
                }
                final int frame = core.intValue(
                        core.resolver.invoke("cubism.editor-model.form-frame.pos", entry),
                        "Form animation keyframe pos");
                final Object targetForm = core.resolver.invoke("cubism.editor-model.form-frame.target-form", entry);
                final Object originalForm = core.resolver.invoke("cubism.editor-model.form-frame.original-form", entry);
                final List<AnimationFormPoint> points = readFormPoints(targetForm);
                final List<AnimationFormPoint> originalPoints = readFormPoints(originalForm);
                keyframes.add(new AnimationFormKeyframe(frame, points, originalPoints));
            }
            keyframes.sort(Comparator.comparingInt(AnimationFormKeyframe::frame));
            output.add(new AnimationFormObjectTrack(
                    objectGuid, objectName, scope, keyframes, parentDeformerGuid, topologyMatched));
        }
    }

    private Optional<String> readParentDeformerGuid(final Object keyForms) {
        final Object rawParentGuid =
                core.resolver.invoke("cubism.editor-model.form-key-forms.parent-deformer-guid", keyForms);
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
        final Object rawResult = core.resolver.invoke(
                "cubism.editor-model.form-animation-set.is-same-topology", formAnimationSet, paramGuid, isLocal);
        return rawResult instanceof Boolean matched ? Optional.of(matched) : Optional.empty();
    }

    private List<AnimationFormPoint> readFormPoints(final Object targetForm) {
        if (targetForm == null) {
            return List.of();
        }
        final List<?> pointRefs = core.list(
                core.resolver.invoke("cubism.editor-model.form.all-point-ref", targetForm),
                "Form animation point references");
        final List<AnimationFormPoint> points = new ArrayList<>(pointRefs.size());
        for (Object pointRef : pointRefs) {
            final Object pos = core.resolver.invoke("cubism.editor-model.point-ref.pos", pointRef);
            core.requireInstance("cubism.editor-model.vector2.class", pos, "Form animation point position is invalid.");
            final float x = core.floatValue(
                    core.resolver.invoke("cubism.editor-model.vector2.x", pos), "Form animation point X");
            final float y = core.floatValue(
                    core.resolver.invoke("cubism.editor-model.vector2.y", pos), "Form animation point Y");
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
                    core.resolver.construct("cubism.editor-model.param-controllable-guid.create", uuid);
            final boolean isLocal = scope == AnimationFormScope.LOCAL;
            final Object[] createdForm = new Object[1];
            core.write(
                    sceneDocument,
                    "Turboism: Create Form Animation Keyframe",
                    () -> core.resolver.invoke("cubism.editor-model.form-animation-set.prepare-undo", formAnimationSet),
                    () -> {
                        final Object form = core.resolver.invoke(
                                "cubism.editor-model.form-animation-set.create-keyframe",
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
                        core.resolver.invoke(
                                "cubism.editor-model.form-animation-set.update-track-instance",
                                formAnimationSet,
                                frame,
                                Boolean.TRUE);
                        AnimationBakingBridge.invalidateForFormAnimationMutation(trackSource);
                    },
                    () -> hasFormKeyframe(objectGuid, scope, frame));
            return new AnimationFormKeyframe(frame, readFormPoints(createdForm[0]));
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
        final List<AnimationFormPoint> immutablePoints = List.copyOf(points);
        EditorHostThread.dispatch("Cubism form animation keyframe update", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            final Object targetForm = findTargetForm(objectGuid, scope, frame);
            final List<?> pointRefs = core.list(
                    core.resolver.invoke("cubism.editor-model.form.all-point-ref", targetForm),
                    "Form animation point references");
            if (pointRefs.size() != immutablePoints.size()) {
                throw new IllegalArgumentException("Expected " + pointRefs.size() + " points for keyframe at frame "
                        + frame + " but received " + immutablePoints.size());
            }
            core.write(
                    sceneDocument,
                    "Turboism: Update Form Animation Keyframe",
                    () -> core.resolver.invoke("cubism.editor-model.form-animation-set.prepare-undo", formAnimationSet),
                    () -> {
                        for (int i = 0; i < immutablePoints.size(); i++) {
                            final AnimationFormPoint pt = immutablePoints.get(i);
                            final Object vector = core.resolver.construct(
                                    "cubism.editor-model.vector2.create", (float) pt.x(), (float) pt.y());
                            core.resolver.invoke(
                                    "cubism.editor-model.point-ref.move-to-local", pointRefs.get(i), vector, 1.0f);
                        }
                        core.resolver.invoke("cubism.editor-model.form.set-updated", targetForm);
                        core.resolver.invoke(
                                "cubism.editor-model.form-animation-set.update-track-instance",
                                formAnimationSet,
                                frame,
                                Boolean.TRUE);
                        AnimationBakingBridge.invalidateForFormAnimationMutation(trackSource);
                    },
                    () -> matchesFormPoints(targetForm, immutablePoints));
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
                    core.resolver.construct("cubism.editor-model.param-controllable-guid.create", uuid);
            final boolean isLocal = scope == AnimationFormScope.LOCAL;
            core.write(
                    sceneDocument,
                    "Turboism: Remove Form Animation Keyframe",
                    () -> core.resolver.invoke("cubism.editor-model.form-animation-set.prepare-undo", formAnimationSet),
                    () -> {
                        core.resolver.invoke(
                                "cubism.editor-model.form-animation-set.remove-keyframe",
                                formAnimationSet,
                                paramGuid,
                                frame,
                                isLocal);
                        core.resolver.invoke(
                                "cubism.editor-model.form-animation-set.update-track-instance",
                                formAnimationSet,
                                frame,
                                Boolean.TRUE);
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
            final Object originalForm = core.resolver.invoke("cubism.editor-model.form-frame.original-form", entry);
            final List<AnimationFormPoint> expectedOriginal = readFormPoints(originalForm);
            final Object paramGuid =
                    core.resolver.construct("cubism.editor-model.param-controllable-guid.create", uuid);
            final boolean isLocal = scope == AnimationFormScope.LOCAL;
            core.write(
                    sceneDocument,
                    "Turboism: Reset Form Animation Keyframe",
                    () -> core.resolver.invoke("cubism.editor-model.form-animation-set.prepare-undo", formAnimationSet),
                    () -> {
                        core.resolver.invoke(
                                "cubism.editor-model.form-animation-set.reset-keyframe",
                                formAnimationSet,
                                paramGuid,
                                frame,
                                isLocal);
                        core.resolver.invoke(
                                "cubism.editor-model.form-animation-set.update-track-instance",
                                formAnimationSet,
                                frame,
                                Boolean.TRUE);
                        AnimationBakingBridge.invalidateForFormAnimationMutation(trackSource);
                    },
                    () -> {
                        if (!hasFormKeyframe(objectGuid, scope, frame)) {
                            return false;
                        }
                        if (expectedOriginal.isEmpty()) {
                            return true;
                        }
                        return matchesFormPoints(findTargetForm(objectGuid, scope, frame), expectedOriginal);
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
            final Object attr = core.resolver.invoke("cubism.editor-model.form-key-forms.time-remapping", keyForms);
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
                    core.resolver.construct("cubism.editor-model.param-controllable-guid.create", uuid);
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
                    core.resolver.invoke("cubism.editor-model.form-key-forms.interpolated-form", keyForms, frame, null);
            if (interpolated == null) {
                return Optional.empty();
            }
            return Optional.of(readFormPoints(interpolated));
        });
    }

    private Object findKeyForms(final String objectGuid, final AnimationFormScope scope) {
        final boolean isLocal = scope == AnimationFormScope.LOCAL;
        final Object rawMap =
                core.resolver.invoke("cubism.editor-model.form-animation-set.form-map", formAnimationSet, isLocal);
        if (!(rawMap instanceof Map<?, ?> map)) {
            return null;
        }
        for (Object keyForms : map.values()) {
            if (keyForms == null) {
                continue;
            }
            final String candidateGuid = core.guidValue(
                    core.resolver.invoke("cubism.editor-model.form-key-forms.guid", keyForms),
                    "Form animation object guid");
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
                    core.resolver.invoke("cubism.editor-model.form-key-forms.keyframes", keyForms),
                    "Form animation keyframes")) {
                if (entry == null) {
                    continue;
                }
                final int entryFrame = core.intValue(
                        core.resolver.invoke("cubism.editor-model.form-frame.pos", entry),
                        "Form animation keyframe pos");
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
                core.resolver.invoke("cubism.editor-model.form-animation-set.form-map", formAnimationSet, isLocal);
        if (!(rawMap instanceof Map<?, ?> map)) {
            return false;
        }
        for (Object keyForms : map.values()) {
            if (keyForms == null) {
                continue;
            }
            final String candidateGuid = core.guidValue(
                    core.resolver.invoke("cubism.editor-model.form-key-forms.guid", keyForms),
                    "Form animation object guid");
            if (!objectGuid.equals(candidateGuid)) {
                continue;
            }
            for (Object entry : core.list(
                    core.resolver.invoke("cubism.editor-model.form-key-forms.keyframes", keyForms),
                    "Form animation keyframes")) {
                if (entry == null) {
                    continue;
                }
                final int entryFrame = core.intValue(
                        core.resolver.invoke("cubism.editor-model.form-frame.pos", entry),
                        "Form animation keyframe pos");
                if (entryFrame == frame) {
                    return core.resolver.invoke("cubism.editor-model.form-frame.target-form", entry) != null;
                }
            }
        }
        return false;
    }

    private boolean matchesFormPoints(final Object targetForm, final List<AnimationFormPoint> expectedPoints) {
        final List<AnimationFormPoint> actualPoints = readFormPoints(targetForm);
        if (actualPoints.size() != expectedPoints.size()) {
            return false;
        }
        for (int i = 0; i < expectedPoints.size(); i++) {
            final AnimationFormPoint expected = expectedPoints.get(i);
            final AnimationFormPoint actual = actualPoints.get(i);
            if (Math.abs(actual.x() - expected.x()) > 1e-4 || Math.abs(actual.y() - expected.y()) > 1e-4) {
                return false;
            }
        }
        return true;
    }

    private Object findTargetForm(final String objectGuid, final AnimationFormScope scope, final int frame) {
        final boolean isLocal = scope == AnimationFormScope.LOCAL;
        final Object rawMap =
                core.resolver.invoke("cubism.editor-model.form-animation-set.form-map", formAnimationSet, isLocal);
        if (!(rawMap instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(
                    "Form animation keyframe not found for object " + objectGuid + " at frame " + frame);
        }
        for (Object keyForms : map.values()) {
            if (keyForms == null) {
                continue;
            }
            final String candidateGuid = core.guidValue(
                    core.resolver.invoke("cubism.editor-model.form-key-forms.guid", keyForms),
                    "Form animation object guid");
            if (!objectGuid.equals(candidateGuid)) {
                continue;
            }
            for (Object entry : core.list(
                    core.resolver.invoke("cubism.editor-model.form-key-forms.keyframes", keyForms),
                    "Form animation keyframes")) {
                if (entry == null) {
                    continue;
                }
                final int entryFrame = core.intValue(
                        core.resolver.invoke("cubism.editor-model.form-frame.pos", entry),
                        "Form animation keyframe pos");
                if (entryFrame == frame) {
                    final Object targetForm = core.resolver.invoke("cubism.editor-model.form-frame.target-form", entry);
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
