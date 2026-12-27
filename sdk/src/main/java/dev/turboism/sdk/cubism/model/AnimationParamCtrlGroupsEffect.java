package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Snapshot of a timeline Parameter Controller groups effect ({@code CMvEffect_ParamCtrlGroups})
 * attached to a {@link AnimationTrackKind#LIVE2D_MODEL} or {@link AnimationTrackKind#MOC3} track
 * (Cubism Editor 5.2.00+).
 *
 * <p>Exposes the effect's enabled state, display name, Parameter Controller group snapshots (with
 * their Cubism 5.3.00+ blend-weight {@link AnimationAttribute} curves when available), and
 * marker-level timeline attributes.</p>
 *
 * @param active whether the Parameter Controller groups timeline effect is enabled
 * @param name display name of the timeline effect
 * @param groups immutable ordered list of Parameter Controller group snapshots on this track
 * @param markerAttributes immutable ordered list of marker timeline attributes owned by this effect
 */
@CubismEditor(from = "5.2.00")
public record AnimationParamCtrlGroupsEffect(
        boolean active, String name, List<Group> groups, List<AnimationAttribute> markerAttributes) {

    /**
     * Validates and defensively copies the Parameter Controller groups timeline effect fields.
     *
     * @param active whether the Parameter Controller groups timeline effect is enabled
     * @param name display name of the timeline effect
     * @param groups ordered list of Parameter Controller group snapshots
     * @param markerAttributes ordered list of marker timeline attributes
     */
    public AnimationParamCtrlGroupsEffect {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(groups, "groups");
        Objects.requireNonNull(markerAttributes, "markerAttributes");
        groups = List.copyOf(groups);
        markerAttributes = List.copyOf(markerAttributes);
    }

    /**
     * Immutable snapshot of one Parameter Controller group within a
     * {@link AnimationParamCtrlGroupsEffect} (Cubism Editor 5.2.00+).
     *
     * @param headControllerGuid non-blank head controller GUID identifying the group
     * @param controllerGuids immutable ordered list of controller GUIDs belonging to the group
     * @param standAlone whether the group operates in standalone mode
     * @param blendAttribute optional group blend-weight {@link AnimationAttribute} curve projected
     *     from {@code CMvEffect_ParamCtrlGroups.findParamCtrlGroupBlendAttr} on Cubism Editor
     *     5.3.00 or later, or empty on earlier versions or when no blend attribute exists
     */
    @CubismEditor(from = "5.2.00")
    public record Group(
            String headControllerGuid,
            List<String> controllerGuids,
            boolean standAlone,
            Optional<AnimationAttribute> blendAttribute) {

        /**
         * Validates required fields and defensively copies the controller GUID list.
         *
         * @param headControllerGuid non-blank head controller GUID identifying the group
         * @param controllerGuids ordered list of controller GUIDs belonging to the group
         * @param standAlone whether the group operates in standalone mode
         * @param blendAttribute optional group blend-weight attribute curve (Cubism 5.3.00+)
         */
        public Group {
            if (headControllerGuid == null || headControllerGuid.isBlank()) {
                throw new IllegalArgumentException("headControllerGuid must be non-blank");
            }
            Objects.requireNonNull(controllerGuids, "controllerGuids");
            Objects.requireNonNull(blendAttribute, "blendAttribute");
            controllerGuids = List.copyOf(controllerGuids);
        }

        /**
         * Returns the optional group blend-weight {@link AnimationAttribute} curve
         * (Cubism Editor 5.3.00+).
         *
         * @return the blend-weight attribute curve, or empty on Cubism Editor versions earlier than
         *     5.3.00 or when no blend attribute exists for this group
         */
        @Override
        @CubismEditor(from = "5.3.00")
        public Optional<AnimationAttribute> blendAttribute() {
            return blendAttribute;
        }
    }
}
