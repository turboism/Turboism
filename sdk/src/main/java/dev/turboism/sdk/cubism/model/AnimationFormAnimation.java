package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Read/write projection of Form Animation overrides attached to a {@link AnimationTrackKind#LIVE2D_MODEL}
 * track.
 *
 * <p>All mutations execute on the Cubism host thread inside a single native Undo envelope and
 * invalidate downstream animation baking caches.</p>
 */
@CubismEditor
public interface AnimationFormAnimation {

    /**
     * Returns all Form Animation object tracks across both {@link AnimationFormScope#GLOBAL} and
     * {@link AnimationFormScope#LOCAL} scopes.
     *
     * @return immutable list of all Form Animation object tracks
     */
    List<AnimationFormObjectTrack> tracks();

    /**
     * Returns all Form Animation object tracks in the requested coordinate {@code scope}.
     *
     * @param scope non-null coordinate scope
     * @return immutable list of object tracks in {@code scope}
     */
    default List<AnimationFormObjectTrack> tracks(final AnimationFormScope scope) {
        Objects.requireNonNull(scope, "scope");
        return tracks().stream().filter(track -> track.scope() == scope).toList();
    }

    /**
     * Looks up the Form Animation object track for {@code objectGuid} in {@code scope}.
     *
     * @param objectGuid non-blank target object GUID
     * @param scope non-null coordinate scope
     * @return matching object track, or empty if none exists
     */
    default Optional<AnimationFormObjectTrack> track(final String objectGuid, final AnimationFormScope scope) {
        if (objectGuid == null || objectGuid.isBlank()) {
            throw new IllegalArgumentException("objectGuid must be non-blank");
        }
        Objects.requireNonNull(scope, "scope");
        return tracks().stream()
                .filter(track -> track.scope() == scope && track.objectGuid().equals(objectGuid))
                .findFirst();
    }

    /**
     * Creates a Form Animation keyframe for {@code objectGuid} at {@code frame} in {@code scope}
     * inside a single native Undo step.
     *
     * @param objectGuid non-blank target drawable or deformer GUID
     * @param scope non-null coordinate scope
     * @param frame timeline frame index
     * @param copyPreviousForm whether to initialize the new keyframe from the current interpolated
     *     form rather than the default base form
     * @return the created keyframe snapshot
     * @throws UnsupportedOperationException when Form Animation writes lack exact verified host evidence
     */
    default AnimationFormKeyframe createKeyframe(
            final String objectGuid, final AnimationFormScope scope, final int frame, final boolean copyPreviousForm) {
        if (objectGuid == null || objectGuid.isBlank()) {
            throw new IllegalArgumentException("objectGuid must be non-blank");
        }
        Objects.requireNonNull(scope, "scope");
        throw new UnsupportedOperationException(
                "Form Animation writes are unavailable without exact verified host evidence.");
    }

    /**
     * Updates the control-point coordinates of an existing Form Animation keyframe for
     * {@code objectGuid} at {@code frame} in {@code scope} inside a single native Undo step.
     *
     * @param objectGuid non-blank target drawable or deformer GUID
     * @param scope non-null coordinate scope
     * @param frame timeline frame index
     * @param points non-empty ordered list of replacement point coordinates matching the keyframe's
     *     point count
     * @throws UnsupportedOperationException when Form Animation writes lack exact verified host evidence
     */
    default void updateKeyframePoints(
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
        throw new UnsupportedOperationException(
                "Form Animation writes are unavailable without exact verified host evidence.");
    }

    /**
     * Applies a sparse channel {@code patch} to an existing Form Animation keyframe for
     * {@code objectGuid} at {@code frame} in {@code scope} inside a single native Undo step.
     *
     * <p>The default fallback delegates points-only patches to {@link #updateKeyframePoints} and
     * throws {@link UnsupportedOperationException} when non-vertex channels are requested without
     * runtime support.</p>
     *
     * @param objectGuid non-blank target drawable or deformer GUID
     * @param scope non-null coordinate scope
     * @param frame timeline frame index
     * @param patch non-null sparse form channel patch
     * @throws IllegalArgumentException if any patched channel is unsupported by the target object
     *     type or violates point-count constraints
     * @throws UnsupportedOperationException when Form Animation writes lack exact verified host evidence
     */
    default void updateKeyframe(
            final String objectGuid, final AnimationFormScope scope, final int frame, final AnimationFormPatch patch) {
        if (objectGuid == null || objectGuid.isBlank()) {
            throw new IllegalArgumentException("objectGuid must be non-blank");
        }
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(patch, "patch");
        if (patch.points().isPresent()
                && patch.drawOrder().isEmpty()
                && patch.opacity().isEmpty()
                && patch.multiplyColor().isEmpty()
                && patch.screenColor().isEmpty()
                && patch.rotation().isEmpty()
                && patch.artPathPoints().isEmpty()) {
            updateKeyframePoints(objectGuid, scope, frame, patch.points().orElseThrow());
            return;
        }
        throw new UnsupportedOperationException(
                "Form Animation channel writes are unavailable without exact verified host evidence.");
    }

    /**
     * Removes the Form Animation keyframe for {@code objectGuid} at {@code frame} in {@code scope}
     * inside a single native Undo step.
     *
     * @param objectGuid non-blank target drawable or deformer GUID
     * @param scope non-null coordinate scope
     * @param frame timeline frame index
     * @throws UnsupportedOperationException when Form Animation writes lack exact verified host evidence
     */
    default void removeKeyframe(final String objectGuid, final AnimationFormScope scope, final int frame) {
        if (objectGuid == null || objectGuid.isBlank()) {
            throw new IllegalArgumentException("objectGuid must be non-blank");
        }
        Objects.requireNonNull(scope, "scope");
        throw new UnsupportedOperationException(
                "Form Animation writes are unavailable without exact verified host evidence.");
    }

    /**
     * Resets the Form Animation keyframe for {@code objectGuid} at {@code frame} in {@code scope}
     * back to its default/original form inside a single native Undo step.
     *
     * @param objectGuid non-blank target drawable or deformer GUID
     * @param scope non-null coordinate scope
     * @param frame timeline frame index
     * @throws UnsupportedOperationException when Form Animation writes lack exact verified host evidence
     */
    default void resetKeyframe(final String objectGuid, final AnimationFormScope scope, final int frame) {
        if (objectGuid == null || objectGuid.isBlank()) {
            throw new IllegalArgumentException("objectGuid must be non-blank");
        }
        Objects.requireNonNull(scope, "scope");
        throw new UnsupportedOperationException(
                "Form Animation writes are unavailable without exact verified host evidence.");
    }

    /**
     * Returns the time-remapping easing curve ({@code CMvAttrF}) for {@code objectGuid} in
     * {@code scope} projected as a standard {@link AnimationAttribute}.
     *
     * @param objectGuid non-blank target drawable or deformer GUID
     * @param scope non-null coordinate scope
     * @return projected time-remapping attribute, or empty if no object track or curve exists
     */
    default Optional<AnimationAttribute> timeRemappingAttribute(
            final String objectGuid, final AnimationFormScope scope) {
        if (objectGuid == null || objectGuid.isBlank()) {
            throw new IllegalArgumentException("objectGuid must be non-blank");
        }
        Objects.requireNonNull(scope, "scope");
        return Optional.empty();
    }

    /**
     * Checks whether the stored Form Animation topology for {@code objectGuid} in {@code scope}
     * still matches the current model object topology.
     *
     * @param objectGuid non-blank target drawable or deformer GUID
     * @param scope non-null coordinate scope
     * @return {@code true} if topology matches, {@code false} if mismatched, or empty if unavailable
     */
    default Optional<Boolean> isSameTopology(final String objectGuid, final AnimationFormScope scope) {
        if (objectGuid == null || objectGuid.isBlank()) {
            throw new IllegalArgumentException("objectGuid must be non-blank");
        }
        Objects.requireNonNull(scope, "scope");
        return track(objectGuid, scope).flatMap(AnimationFormObjectTrack::topologyMatched);
    }

    /**
     * Evaluates the interpolated Form Animation control points for {@code objectGuid} in
     * {@code scope} at {@code frame}.
     *
     * @param objectGuid non-blank target drawable or deformer GUID
     * @param scope non-null coordinate scope
     * @param frame timeline frame index
     * @return immutable list of interpolated control-point positions, or empty if unavailable
     */
    default Optional<List<AnimationFormPoint>> interpolatedForm(
            final String objectGuid, final AnimationFormScope scope, final int frame) {
        if (objectGuid == null || objectGuid.isBlank()) {
            throw new IllegalArgumentException("objectGuid must be non-blank");
        }
        Objects.requireNonNull(scope, "scope");
        return Optional.empty();
    }

    /**
     * Evaluates the full interpolated Form Animation state (2D control points plus all supported
     * non-vertex channels) for {@code objectGuid} in {@code scope} at {@code frame}.
     *
     * <p>The default fallback degrades to wrapping {@link #interpolatedForm} in a points-only
     * {@link AnimationFormState}.</p>
     *
     * @param objectGuid non-blank target drawable or deformer GUID
     * @param scope non-null coordinate scope
     * @param frame timeline frame index
     * @return immutable interpolated form state snapshot, or empty if unavailable
     */
    default Optional<AnimationFormState> interpolatedFormState(
            final String objectGuid, final AnimationFormScope scope, final int frame) {
        if (objectGuid == null || objectGuid.isBlank()) {
            throw new IllegalArgumentException("objectGuid must be non-blank");
        }
        Objects.requireNonNull(scope, "scope");
        return interpolatedForm(objectGuid, scope, frame).map(AnimationFormState::ofPoints);
    }
}
