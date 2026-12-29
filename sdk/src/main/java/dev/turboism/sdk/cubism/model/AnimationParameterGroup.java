package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;

/**
 * Projection of one animation timeline parameter group ({@code CMvParameter_Group}) belonging to a
 * Live2D model track's {@code CMvEffect_Live2DParameter}.
 *
 * <p>Exposes the group's visibility ({@link #shyMode()}), freeze ({@link #freezeMode()}), and
 * timeline disclosure ({@link #expanded()}) states, as well as its native non-destructive
 * frame-step ({@code attrFrameStep}, {@code CMvAttrI}) track. Unlike
 * {@link AnimationKeyframeBatchOperation.ApplyFrameStep}, which destructively resamples a float
 * curve into {@link AnimationCurveType#STEP} keyframes, the native frame-step track leaves all
 * underlying parameter float Bezier curves intact and integrates with Cubism's single-step undo
 * stack via {@code UndoAddOrRemove_StepFrame}.</p>
 */
@CubismEditor(from = "5.0.00")
public interface AnimationParameterGroup {

    /**
     * Parameter group identifier string ({@code CMvParameterGroupId}).
     *
     * @return the parameter group id
     */
    String id();

    /**
     * Optional host-assigned GUID string ({@code Guid}) of this parameter group.
     *
     * @return optional group guid, or empty when unset on the host
     */
    Optional<String> guid();

    /**
     * Whether this parameter group is hidden in timeline shy mode ({@code isShyMode}).
     *
     * @return {@code true} if shy mode is enabled
     */
    boolean shyMode();

    /**
     * Whether this parameter group is frozen/locked from timeline edits ({@code isFreezeMode}).
     *
     * @return {@code true} if freeze mode is enabled
     */
    boolean freezeMode();

    /**
     * Timeline disclosure state ({@code isExpanded}), which may be unset ({@link Optional#empty()})
     * on the host when no explicit user toggle has been recorded.
     *
     * @return optional expanded state
     */
    Optional<Boolean> expanded();

    /**
     * Convenience accessor returning {@code true} when {@link #expanded()} is explicitly
     * {@code true}, or {@code false} otherwise.
     *
     * @return {@code true} if explicitly expanded
     */
    default boolean isExpanded() {
        return expanded().orElse(false);
    }

    /**
     * Updates this parameter group's shy mode ({@code setShyMode}) inside one host EDT undo step.
     *
     * @param shyMode {@code true} to mark this group as shy
     * @throws UnsupportedOperationException when parameter group writes lack exact verified host evidence
     */
    default void setShyMode(final boolean shyMode) {
        throw new UnsupportedOperationException(
                "Animation parameter group writes are unavailable without exact verified host evidence.");
    }

    /**
     * Updates this parameter group's freeze mode ({@code setFreezeMode}) inside one host EDT undo
     * step.
     *
     * @param freezeMode {@code true} to freeze this group
     * @throws UnsupportedOperationException when parameter group writes lack exact verified host evidence
     */
    default void setFreezeMode(final boolean freezeMode) {
        throw new UnsupportedOperationException(
                "Animation parameter group writes are unavailable without exact verified host evidence.");
    }

    /**
     * Updates this parameter group's expanded disclosure state ({@code setExpanded}) inside one
     * host EDT undo step.
     *
     * @param expanded {@code true} to expand, {@code false} to collapse
     * @throws UnsupportedOperationException when parameter group writes lack exact verified host evidence
     */
    default void setExpanded(final boolean expanded) {
        setExpanded(Boolean.valueOf(expanded));
    }

    /**
     * Updates this parameter group's nullable expanded disclosure state ({@code setExpanded})
     * inside one host EDT undo step.
     *
     * @param expanded {@code Boolean.TRUE}, {@code Boolean.FALSE}, or {@code null} to clear explicit state
     * @throws UnsupportedOperationException when parameter group writes lack exact verified host evidence
     */
    default void setExpanded(final Boolean expanded) {
        throw new UnsupportedOperationException(
                "Animation parameter group writes are unavailable without exact verified host evidence.");
    }

    /**
     * Returns this parameter group's native non-destructive frame-step attribute
     * ({@code CMvParameter_Group.getAttrFrameStep()}) projected as an
     * {@link AnimationAttributeKind#INTEGER} {@link AnimationAttribute}, when present.
     *
     * @return optional native frame-step attribute projection
     */
    default Optional<AnimationAttribute> frameStepAttribute() {
        return Optional.empty();
    }

    /**
     * Returns this parameter group's native non-destructive frame-step attribute, creating and
     * attaching one via {@code CMvParameter_Group.getOrCreateFrameStepAttr} and
     * {@code UndoAddOrRemove_StepFrame} inside one host EDT undo step when not yet present.
     *
     * @return the existing or newly created {@link AnimationAttributeKind#INTEGER} frame-step attribute
     * @throws UnsupportedOperationException when parameter group writes lack exact verified host evidence
     */
    default AnimationAttribute getOrCreateFrameStepAttribute() {
        throw new UnsupportedOperationException(
                "Animation parameter group frame-step writes are unavailable without exact verified host evidence.");
    }

    /**
     * Replaces this parameter group's native non-destructive frame-step attribute
     * ({@code CMvParameter_Group.setFrameStepAttr}) inside one host EDT undo step backed by
     * {@code UndoAddOrRemove_StepFrame}.
     *
     * @param frameStepAttribute non-null {@link AnimationAttributeKind#INTEGER} attribute projection
     *     originating from the same animation timeline session
     * @throws NullPointerException when {@code frameStepAttribute} is {@code null}
     * @throws IllegalArgumentException when {@code frameStepAttribute} is not an
     *     {@link AnimationAttributeKind#INTEGER} attribute
     * @throws UnsupportedOperationException when parameter group writes lack exact verified host evidence
     */
    default void setFrameStepAttribute(final AnimationAttribute frameStepAttribute) {
        Objects.requireNonNull(frameStepAttribute, "frameStepAttribute");
        if (frameStepAttribute.kind() != AnimationAttributeKind.INTEGER) {
            throw new IllegalArgumentException(
                    "frameStepAttribute must be an INTEGER attribute, got " + frameStepAttribute.kind());
        }
        throw new UnsupportedOperationException(
                "Animation parameter group frame-step writes are unavailable without exact verified host evidence.");
    }

    /**
     * Removes this parameter group's native non-destructive frame-step attribute
     * ({@code CMvParameter_Group.deleteFrameStepAttr}) inside one host EDT undo step backed by
     * {@code UndoAddOrRemove_StepFrame}, when present.
     *
     * @return {@code true} if a frame-step attribute was present and removed, {@code false} if none
     *     was attached
     * @throws UnsupportedOperationException when parameter group writes lack exact verified host evidence
     */
    default boolean deleteFrameStepAttribute() {
        throw new UnsupportedOperationException(
                "Animation parameter group frame-step writes are unavailable without exact verified host evidence.");
    }
}
