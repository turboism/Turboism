package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Projection of a timeline Parameter Controller groups effect ({@code CMvEffect_ParamCtrlGroups})
 * attached to a {@link AnimationTrackKind#LIVE2D_MODEL} or {@link AnimationTrackKind#MOC3} track
 * (Cubism Editor 5.2.00+).
 *
 * <p>Exposes the effect's active state, display name, Parameter Controller group snapshots, and
 * marker timeline attributes. On Cubism Editor 5.3.00+, each group additionally projects its
 * blend-weight curve via {@code CMvEffect_ParamCtrlGroups.findParamCtrlGroupBlendAttr} as an
 * {@link AnimationAttribute} so callers can read and author keyframes with the standard timeline
 * attribute API.</p>
 *
 * @param active whether the Parameter Controller groups timeline effect is enabled
 * @param name display name of the Parameter Controller groups timeline effect
 * @param groups immutable ordered list of Parameter Controller group snapshots on this effect
 * @param markerAttributes immutable ordered list of non-blend marker attributes owned by this effect
 */
@CubismEditor(from = "5.2.00")
public record AnimationParamCtrlGroupsEffect(
        boolean active, String name, List<Group> groups, List<AnimationAttribute> markerAttributes) {

    /**
     * Validates and defensively copies the Parameter Controller groups effect fields.
     *
     * @param active whether the Parameter Controller groups timeline effect is enabled
     * @param name display name of the Parameter Controller groups timeline effect
     * @param groups ordered list of Parameter Controller group snapshots
     * @param markerAttributes ordered list of non-blend marker attributes owned by this effect
     */
    public AnimationParamCtrlGroupsEffect {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(groups, "groups");
        Objects.requireNonNull(markerAttributes, "markerAttributes");
        groups = List.copyOf(groups);
        markerAttributes = List.copyOf(markerAttributes);
    }

    /**
     * Snapshot of one Parameter Controller group entry on {@code CMvEffect_ParamCtrlGroups}.
     *
     * @param headControllerGuid non-blank head Parameter Controller GUID identifying this group
     * @param controllerGuids immutable ordered list of Parameter Controller GUIDs belonging to this group
     * @param expanded whether the group row is expanded in the timeline view
     * @param blendAttribute optional blend-weight curve attribute projected on Cubism Editor 5.3.00+
     *     via {@code CMvEffect_ParamCtrlGroups.findParamCtrlGroupBlendAttr}, or empty on Cubism
     *     5.2.00–5.2.03 or when no blend attribute exists for the group
     */
    @CubismEditor(from = "5.2.00")
    public record Group(
            String headControllerGuid,
            List<String> controllerGuids,
            boolean expanded,
            @CubismEditor(from = "5.3.00") Optional<AnimationAttribute> blendAttribute) {

        /**
         * Validates and defensively copies the Parameter Controller group fields.
         *
         * @param headControllerGuid non-blank head Parameter Controller GUID identifying this group
         * @param controllerGuids ordered list of Parameter Controller GUIDs belonging to this group
         * @param expanded whether the group row is expanded in the timeline view
         * @param blendAttribute optional blend-weight curve attribute (Cubism Editor 5.3.00+)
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
         * Returns the optional blend-weight curve attribute projected on Cubism Editor 5.3.00+ via
         * {@code CMvEffect_ParamCtrlGroups.findParamCtrlGroupBlendAttr}.
         *
         * @return the optional blend-weight curve attribute, or empty on Cubism 5.2.00–5.2.03 or
         *     when no blend attribute exists for the group
         */
        @Override
        @CubismEditor(from = "5.3.00")
        public Optional<AnimationAttribute> blendAttribute() {
            return blendAttribute;
        }
    }
}
