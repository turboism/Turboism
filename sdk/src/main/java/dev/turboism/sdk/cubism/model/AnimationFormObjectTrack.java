package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Form Animation keyframes bound to one drawable or deformer object on a Live2D model track.
 *
 * @param objectGuid host-assigned parameter-controllable object GUID
 * @param objectName display or debug name of the target object (may be empty if unavailable)
 * @param scope coordinate scope of the Form Animation override ({@link AnimationFormScope#GLOBAL}
 *     or {@link AnimationFormScope#LOCAL})
 * @param keyframes immutable list of keyframes ordered by frame
 * @param parentDeformerGuid optional parent deformer GUID recorded on the Form Animation object track
 * @param topologyMatched optional topology compatibility check result against the current model object
 */
@CubismEditor
public record AnimationFormObjectTrack(
        String objectGuid,
        String objectName,
        AnimationFormScope scope,
        List<AnimationFormKeyframe> keyframes,
        Optional<String> parentDeformerGuid,
        Optional<Boolean> topologyMatched) {

    /**
     * Validates target object metadata and defensively copies keyframes.
     *
     * @param objectGuid host-assigned parameter-controllable object GUID
     * @param objectName display or debug name of the target object
     * @param scope coordinate scope of the Form Animation override
     * @param keyframes ordered list of keyframes
     * @param parentDeformerGuid optional parent deformer GUID
     * @param topologyMatched optional topology compatibility check result
     */
    public AnimationFormObjectTrack {
        if (objectGuid == null || objectGuid.isBlank()) {
            throw new IllegalArgumentException("objectGuid must be non-blank");
        }
        objectName = Objects.requireNonNull(objectName, "objectName");
        scope = Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(keyframes, "keyframes");
        keyframes = List.copyOf(keyframes);
        for (AnimationFormKeyframe keyframe : keyframes) {
            Objects.requireNonNull(keyframe, "keyframes entry");
        }
        parentDeformerGuid = Objects.requireNonNull(parentDeformerGuid, "parentDeformerGuid");
        if (parentDeformerGuid.isPresent() && parentDeformerGuid.get().isBlank()) {
            throw new IllegalArgumentException("parentDeformerGuid must be non-blank when present");
        }
        topologyMatched = Objects.requireNonNull(topologyMatched, "topologyMatched");
    }

    /**
     * Creates a Form Animation object track without diagnostic parent deformer or topology metadata.
     *
     * @param objectGuid host-assigned parameter-controllable object GUID
     * @param objectName display or debug name of the target object
     * @param scope coordinate scope of the Form Animation override
     * @param keyframes ordered list of keyframes
     */
    public AnimationFormObjectTrack(
            final String objectGuid,
            final String objectName,
            final AnimationFormScope scope,
            final List<AnimationFormKeyframe> keyframes) {
        this(objectGuid, objectName, scope, keyframes, Optional.empty(), Optional.empty());
    }
}
