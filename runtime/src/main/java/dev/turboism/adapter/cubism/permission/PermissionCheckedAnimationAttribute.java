package dev.turboism.adapter.cubism.permission;

import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationIntervalCapabilities;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;

/** Permission-checked {@link AnimationAttribute} view bound to one facade's animation graph. */
final class PermissionCheckedAnimationAttribute implements AnimationAttribute {
    private final PermissionCheckedFacadeSupport facade;
    final Object owner;
    final AnimationAttribute delegate;

    PermissionCheckedAnimationAttribute(
            final PermissionCheckedFacadeSupport facade, final AnimationAttribute delegate) {
        this.facade = Objects.requireNonNull(facade, "facade");
        this.owner = facade.animationGraphOwner();
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public String id() {
        facade.requireModelRead("model.animationAttribute.id");
        return delegate.id();
    }

    @Override
    public String name() {
        facade.requireModelRead("model.animationAttribute.name");
        return delegate.name();
    }

    @Override
    public String guid() {
        facade.requireModelRead("model.animationAttribute.guid");
        return delegate.guid();
    }

    @Override
    public String effectId() {
        facade.requireModelRead("model.animationAttribute.effectId");
        return delegate.effectId();
    }

    @Override
    public Optional<ParameterId> parameterId() {
        facade.requireModelRead("model.animationAttribute.parameterId");
        return delegate.parameterId();
    }

    @Override
    public Optional<PartId> partId() {
        facade.requireModelRead("model.animationAttribute.partId");
        return delegate.partId();
    }

    @Override
    public AnimationAttributeKind kind() {
        facade.requireModelRead("model.animationAttribute.kind");
        return delegate.kind();
    }

    @Override
    public boolean active() {
        facade.requireModelRead("model.animationAttribute.active");
        return delegate.active();
    }

    @Override
    public boolean editable() {
        facade.requireModelRead("model.animationAttribute.editable");
        return delegate.editable();
    }

    private String subjectId() {
        final String guid = delegate.guid();
        return guid != null && !guid.isBlank() ? guid : delegate.id();
    }

    @Override
    public void setActive(final boolean active) {
        facade.requireModelWrite("model.animationAttribute.setActive");
        facade.runVetoGuardedSemanticConfirmed(
                delegate, CubismOperation.UPDATE_ANIMATION_ATTRIBUTE, subjectId(), () -> delegate.setActive(active));
    }

    @Override
    public void setEditable(final boolean editable) {
        facade.requireModelWrite("model.animationAttribute.setEditable");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                subjectId(),
                () -> delegate.setEditable(editable));
    }

    @Override
    public boolean freezeMode() {
        facade.requireModelRead("model.animationAttribute.freezeMode");
        return delegate.freezeMode();
    }

    @Override
    public void setFreezeMode(final boolean freezeMode) {
        facade.requireModelWrite("model.animationAttribute.setFreezeMode");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                subjectId(),
                () -> delegate.setFreezeMode(freezeMode));
    }

    @Override
    public boolean shyMode() {
        facade.requireModelRead("model.animationAttribute.shyMode");
        return delegate.shyMode();
    }

    @Override
    public void setShyMode(final boolean shyMode) {
        facade.requireModelWrite("model.animationAttribute.setShyMode");
        facade.runVetoGuardedSemanticConfirmed(
                delegate, CubismOperation.UPDATE_ANIMATION_ATTRIBUTE, subjectId(), () -> delegate.setShyMode(shyMode));
    }

    @Override
    public AdaptType adaptType() {
        facade.requireModelRead("model.animationAttribute.adaptType");
        return delegate.adaptType();
    }

    @Override
    public void setAdaptType(final AdaptType adaptType) {
        facade.requireModelWrite("model.animationAttribute.setAdaptType");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                subjectId(),
                () -> delegate.setAdaptType(adaptType));
    }

    @Override
    public boolean repeat() {
        facade.requireModelRead("model.animationAttribute.repeat");
        return delegate.repeat();
    }

    @Override
    public void setRepeat(final boolean repeat) {
        facade.requireModelWrite("model.animationAttribute.setRepeat");
        facade.runVetoGuardedSemanticConfirmed(
                delegate, CubismOperation.UPDATE_ANIMATION_ATTRIBUTE, subjectId(), () -> delegate.setRepeat(repeat));
    }

    @Override
    public OptionalDouble repeatMin() {
        facade.requireModelRead("model.animationAttribute.repeatMin");
        return delegate.repeatMin();
    }

    @Override
    public OptionalDouble repeatMax() {
        facade.requireModelRead("model.animationAttribute.repeatMax");
        return delegate.repeatMax();
    }

    @Override
    public void setRepeatRange(final float min, final float max) {
        facade.requireModelWrite("model.animationAttribute.setRepeatRange");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                subjectId(),
                () -> delegate.setRepeatRange(min, max));
    }

    @Override
    public boolean readOnly() {
        facade.requireModelRead("model.animationAttribute.readOnly");
        return delegate.readOnly();
    }

    @Override
    public void setReadOnly(final boolean readOnly) {
        facade.requireModelWrite("model.animationAttribute.setReadOnly");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                subjectId(),
                () -> delegate.setReadOnly(readOnly));
    }

    @Override
    public List<AnimationKeyframe> keyframes() {
        facade.requireModelRead("model.animationAttribute.keyframes");
        return delegate.keyframes();
    }

    @Override
    public void setKeyframe(final int frame, final double value) {
        facade.requireModelWrite("model.animationAttribute.setKeyframe");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                subjectId(),
                () -> delegate.setKeyframe(frame, value));
    }

    @Override
    public int setKeyframes(final Map<Integer, Double> keyframesByFrame) {
        facade.requireModelWrite("model.animationAttribute.setKeyframes");
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                subjectId(),
                () -> delegate.setKeyframes(keyframesByFrame),
                count -> count > 0);
    }

    @Override
    public void setKeyframe(final int frame, final double value, final AnimationCurveType curveType) {
        facade.requireModelWrite("model.animationAttribute.setKeyframeCurve");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                subjectId(),
                () -> delegate.setKeyframe(frame, value, curveType));
    }

    @Override
    public void setKeyframe(final int frame, final float x, final float y) {
        facade.requireModelWrite("model.animationAttribute.setKeyframePoint");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                subjectId(),
                () -> delegate.setKeyframe(frame, x, y));
    }

    @Override
    public void setKeyframe(final int frame, final float x, final float y, final boolean corner) {
        facade.requireModelWrite("model.animationAttribute.setKeyframePoint");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                subjectId(),
                () -> delegate.setKeyframe(frame, x, y, corner));
    }

    @Override
    public void removeKeyframe(final int frame) {
        facade.requireModelWrite("model.animationAttribute.removeKeyframe");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                subjectId(),
                () -> delegate.removeKeyframe(frame));
    }

    @Override
    public int offsetKeyframes(final int frameDelta) {
        facade.requireModelWrite("model.animationAttribute.offsetKeyframes");
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                subjectId(),
                () -> delegate.offsetKeyframes(frameDelta),
                count -> count > 0);
    }

    @Override
    public int scaleKeyframeTimes(final double factor, final int originFrame) {
        facade.requireModelWrite("model.animationAttribute.scaleKeyframeTimes");
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                subjectId(),
                () -> delegate.scaleKeyframeTimes(factor, originFrame),
                count -> count > 0);
    }

    @Override
    public int quantizeKeyframes(final int stepFrames) {
        facade.requireModelWrite("model.animationAttribute.quantizeKeyframes");
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                subjectId(),
                () -> delegate.quantizeKeyframes(stepFrames),
                count -> count > 0);
    }

    @Override
    public int copyKeyframesFrom(final AnimationAttribute source, final boolean replace) {
        facade.requireModelWrite("model.animationAttribute.copyKeyframesFrom");
        Objects.requireNonNull(source, "source");
        final AnimationAttribute unwrapped = PermissionCheckedUnwrappers.unwrapAnimationAttribute(owner, source);
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                subjectId(),
                () -> delegate.copyKeyframesFrom(unwrapped, replace),
                count -> count > 0);
    }

    @Override
    public int applyCurveType(final AnimationCurveType curveType) {
        facade.requireModelWrite("model.animationAttribute.applyCurveType");
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                subjectId(),
                () -> delegate.applyCurveType(curveType),
                count -> count > 0);
    }

    @Override
    public int applyCurveType(final AnimationCurveType curveType, final int fromFrame, final int toFrame) {
        facade.requireModelWrite("model.animationAttribute.applyCurveTypeRange");
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                subjectId(),
                () -> delegate.applyCurveType(curveType, fromFrame, toFrame),
                count -> count > 0);
    }

    @Override
    public void recordKeyframe(final int frame, final AnimationCurveType curveType) {
        facade.requireModelWrite("model.animationAttribute.recordKeyframe");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                subjectId(),
                () -> delegate.recordKeyframe(frame, curveType));
    }

    @Override
    public int bakeEvaluated(
            final int fromFrame, final int toFrame, final int stepFrames, final AnimationCurveType curveType) {
        facade.requireModelWrite("model.animationAttribute.bakeEvaluated");
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                subjectId(),
                () -> delegate.bakeEvaluated(fromFrame, toFrame, stepFrames, curveType),
                count -> count > 0);
    }

    @Override
    public void setBezierHandles(
            final int frame, final AnimationBezierHandle inHandle, final AnimationBezierHandle outHandle) {
        facade.requireModelWrite("model.animationAttribute.setBezierHandles");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                subjectId(),
                () -> delegate.setBezierHandles(frame, inHandle, outHandle));
    }

    @Override
    public void setInHandle(final int frame, final AnimationBezierHandle handle) {
        facade.requireModelWrite("model.animationAttribute.setInHandle");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                subjectId(),
                () -> delegate.setInHandle(frame, handle));
    }

    @Override
    public void setOutHandle(final int frame, final AnimationBezierHandle handle) {
        facade.requireModelWrite("model.animationAttribute.setOutHandle");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                subjectId(),
                () -> delegate.setOutHandle(frame, handle));
    }

    @Override
    public void setForceFixSmoothHandle(final int frame, final boolean forceFixSmoothHandle) {
        facade.requireModelWrite("model.animationAttribute.setForceFixSmoothHandle");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                subjectId(),
                () -> delegate.setForceFixSmoothHandle(frame, forceFixSmoothHandle));
    }

    @Override
    public void setPointCorner(final int frame, final boolean corner) {
        facade.requireModelWrite("model.animationAttribute.setPointCorner");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                subjectId(),
                () -> delegate.setPointCorner(frame, corner));
    }

    @Override
    public OptionalInt fadeInMillis() {
        facade.requireModelRead("model.animationAttribute.fadeInMillis");
        return delegate.fadeInMillis();
    }

    @Override
    public OptionalInt fadeOutMillis() {
        facade.requireModelRead("model.animationAttribute.fadeOutMillis");
        return delegate.fadeOutMillis();
    }

    @Override
    public void setFadeMillis(final OptionalInt fadeInMillis, final OptionalInt fadeOutMillis) {
        facade.requireModelWrite("model.animationAttribute.setFadeMillis");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                subjectId(),
                () -> delegate.setFadeMillis(fadeInMillis, fadeOutMillis));
    }

    @Override
    public void setFadeInMillis(final OptionalInt fadeInMillis) {
        facade.requireModelWrite("model.animationAttribute.setFadeInMillis");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                subjectId(),
                () -> delegate.setFadeInMillis(fadeInMillis));
    }

    @Override
    public void setFadeOutMillis(final OptionalInt fadeOutMillis) {
        facade.requireModelWrite("model.animationAttribute.setFadeOutMillis");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                subjectId(),
                () -> delegate.setFadeOutMillis(fadeOutMillis));
    }

    @Override
    public AnimationIntervalCapabilities intervalCapabilities() {
        facade.requireModelRead("model.animationAttribute.intervalCapabilities");
        return delegate.intervalCapabilities();
    }

    @Override
    public AnimationIntervalCapabilities intervalCapabilities(final int startFrame, final int endFrame) {
        facade.requireModelRead("model.animationAttribute.intervalCapabilities");
        return delegate.intervalCapabilities(startFrame, endFrame);
    }
}
