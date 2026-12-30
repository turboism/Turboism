package dev.turboism.sdk.cubism.animation;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.AnimationCurveTools;
import dev.turboism.sdk.cubism.model.AnimationScene;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Scene-level request for {@link AnimationScene#planCyclicPhaseOffset(AnimationCyclicPhaseOffsetRequest)}
 * and {@link AnimationScene#applyCyclicPhaseOffset(AnimationCyclicPhaseOffsetRequest)}.
 *
 * <p>Target attributes are processed in the order listed in {@code attributeGuids}; entry {@code i}
 * receives signed offset {@code basePhaseOffsetFrames + i * cascadeStepFrames}.</p>
 *
 * @param loopStartFrame inclusive loop start frame index
 * @param loopEndFrame inclusive loop end frame index
 * @param attributeGuids ordered non-empty list of unique target attribute GUIDs
 * @param basePhaseOffsetFrames signed base phase offset in frames
 * @param cascadeStepFrames signed per-attribute cascade step in frames
 * @param unclosedLoopPolicy policy when a target attribute is not closed across the loop seam
 * @param autoCloseAnchor loop anchor used when {@code unclosedLoopPolicy == AnimationLoopUnclosedPolicy.AUTO_CLOSE}
 */
@CubismEditor
public record AnimationCyclicPhaseOffsetRequest(
        int loopStartFrame,
        int loopEndFrame,
        List<String> attributeGuids,
        int basePhaseOffsetFrames,
        int cascadeStepFrames,
        AnimationLoopUnclosedPolicy unclosedLoopPolicy,
        AnimationCurveTools.LoopAnchor autoCloseAnchor) {

    /**
     * Validates request fields and defensively copies {@code attributeGuids}.
     *
     * @param loopStartFrame loop start frame
     * @param loopEndFrame loop end frame
     * @param attributeGuids ordered unique non-blank attribute GUIDs
     * @param basePhaseOffsetFrames signed base offset
     * @param cascadeStepFrames signed cascade step
     * @param unclosedLoopPolicy non-null unclosed loop policy
     * @param autoCloseAnchor non-null auto-close anchor
     */
    public AnimationCyclicPhaseOffsetRequest {
        Objects.requireNonNull(attributeGuids, "attributeGuids");
        Objects.requireNonNull(unclosedLoopPolicy, "unclosedLoopPolicy");
        Objects.requireNonNull(autoCloseAnchor, "autoCloseAnchor");
        final Set<String> seen = new LinkedHashSet<>();
        for (final String guid : attributeGuids) {
            if (guid == null || guid.isBlank()) {
                throw new IllegalArgumentException("attributeGuids must not contain null or blank entries");
            }
            if (!seen.add(guid)) {
                throw new IllegalArgumentException("Duplicate attributeGuid in cyclic phase offset request: " + guid);
            }
        }
        attributeGuids = List.copyOf(attributeGuids);
    }

    /**
     * Convenience constructor defaulting to {@link AnimationLoopUnclosedPolicy#FAIL} and
     * {@link AnimationCurveTools.LoopAnchor#MATCH_START}.
     *
     * @param loopStartFrame inclusive loop start frame
     * @param loopEndFrame inclusive loop end frame
     * @param attributeGuids ordered unique target attribute GUIDs
     * @param basePhaseOffsetFrames signed base phase offset in frames
     * @param cascadeStepFrames signed per-attribute cascade step in frames
     */
    public AnimationCyclicPhaseOffsetRequest(
            final int loopStartFrame,
            final int loopEndFrame,
            final List<String> attributeGuids,
            final int basePhaseOffsetFrames,
            final int cascadeStepFrames) {
        this(
                loopStartFrame,
                loopEndFrame,
                attributeGuids,
                basePhaseOffsetFrames,
                cascadeStepFrames,
                AnimationLoopUnclosedPolicy.FAIL,
                AnimationCurveTools.LoopAnchor.MATCH_START);
    }
}
