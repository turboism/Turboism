package dev.turboism.adapter.host.animation;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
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

/**
 * Generation-guarded live-session wrapper for {@link AnimationAttribute}.
 */
public final class SessionAnimationAttribute
        implements AnimationAttribute, DeferredSemanticLifecycleScope.ConditionalVetoGuarded {
    private final SessionAnimationLease lease;
    private final AnimationAttribute delegate;

    /**
     * Creates a generation-guarded wrapper around {@code delegate}.
     *
     * @param lease active session lease
     * @param delegate underlying animation attribute delegate
     */
    public SessionAnimationAttribute(final SessionAnimationLease lease, final AnimationAttribute delegate) {
        this.lease = Objects.requireNonNull(lease, "lease");
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public boolean isVetoGuarded() {
        return DeferredSemanticLifecycleScope.isVetoGuarded(delegate);
    }

    @Override
    public String id() {
        return lease.guarded(delegate::id);
    }

    @Override
    public String name() {
        return lease.guarded(delegate::name);
    }

    @Override
    public String guid() {
        return lease.guarded(delegate::guid);
    }

    @Override
    public String effectId() {
        return lease.guarded(delegate::effectId);
    }

    @Override
    public Optional<ParameterId> parameterId() {
        return lease.guarded(delegate::parameterId);
    }

    @Override
    public Optional<PartId> partId() {
        return lease.guarded(delegate::partId);
    }

    @Override
    public AnimationAttributeKind kind() {
        return lease.guarded(delegate::kind);
    }

    @Override
    public boolean active() {
        return lease.guarded(delegate::active);
    }

    @Override
    public boolean editable() {
        return lease.guarded(delegate::editable);
    }

    @Override
    public void setActive(final boolean active) {
        lease.guardedVoid(() -> delegate.setActive(active));
    }

    @Override
    public void setEditable(final boolean editable) {
        lease.guardedVoid(() -> delegate.setEditable(editable));
    }

    @Override
    public boolean freezeMode() {
        return lease.guarded(delegate::freezeMode);
    }

    @Override
    public void setFreezeMode(final boolean freezeMode) {
        lease.guardedVoid(() -> delegate.setFreezeMode(freezeMode));
    }

    @Override
    public boolean shyMode() {
        return lease.guarded(delegate::shyMode);
    }

    @Override
    public void setShyMode(final boolean shyMode) {
        lease.guardedVoid(() -> delegate.setShyMode(shyMode));
    }

    @Override
    public AdaptType adaptType() {
        return lease.guarded(delegate::adaptType);
    }

    @Override
    public void setAdaptType(final AdaptType adaptType) {
        lease.guardedVoid(() -> delegate.setAdaptType(adaptType));
    }

    @Override
    public boolean repeat() {
        return lease.guarded(delegate::repeat);
    }

    @Override
    public void setRepeat(final boolean repeat) {
        lease.guardedVoid(() -> delegate.setRepeat(repeat));
    }

    @Override
    public OptionalDouble repeatMin() {
        return lease.guarded(delegate::repeatMin);
    }

    @Override
    public OptionalDouble repeatMax() {
        return lease.guarded(delegate::repeatMax);
    }

    @Override
    public void setRepeatRange(final float min, final float max) {
        lease.guardedVoid(() -> delegate.setRepeatRange(min, max));
    }

    @Override
    public boolean readOnly() {
        return lease.guarded(delegate::readOnly);
    }

    @Override
    public void setReadOnly(final boolean readOnly) {
        lease.guardedVoid(() -> delegate.setReadOnly(readOnly));
    }

    @Override
    public List<AnimationKeyframe> keyframes() {
        return lease.guarded(delegate::keyframes);
    }

    @Override
    public void setKeyframe(final int frame, final double value) {
        lease.guardedVoid(() -> delegate.setKeyframe(frame, value));
    }

    @Override
    public int setKeyframes(final Map<Integer, Double> keyframesByFrame) {
        return lease.guarded(() -> delegate.setKeyframes(keyframesByFrame));
    }

    @Override
    public void setKeyframe(final int frame, final double value, final AnimationCurveType curveType) {
        lease.guardedVoid(() -> delegate.setKeyframe(frame, value, curveType));
    }

    @Override
    public void setKeyframe(final int frame, final float x, final float y) {
        lease.guardedVoid(() -> delegate.setKeyframe(frame, x, y));
    }

    @Override
    public void setKeyframe(final int frame, final float x, final float y, final boolean corner) {
        lease.guardedVoid(() -> delegate.setKeyframe(frame, x, y, corner));
    }

    @Override
    public void removeKeyframe(final int frame) {
        lease.guardedVoid(() -> delegate.removeKeyframe(frame));
    }

    @Override
    public int offsetKeyframes(final int frameDelta) {
        return lease.guarded(() -> delegate.offsetKeyframes(frameDelta));
    }

    @Override
    public int scaleKeyframeTimes(final double factor, final int originFrame) {
        return lease.guarded(() -> delegate.scaleKeyframeTimes(factor, originFrame));
    }

    @Override
    public int quantizeKeyframes(final int stepFrames) {
        return lease.guarded(() -> delegate.quantizeKeyframes(stepFrames));
    }

    @Override
    public int copyKeyframesFrom(final AnimationAttribute source, final boolean replace) {
        Objects.requireNonNull(source, "source");
        final AnimationAttribute unwrapped = unwrap(lease, source);
        return lease.guarded(() -> delegate.copyKeyframesFrom(unwrapped, replace));
    }

    @Override
    public int applyCurveType(final AnimationCurveType curveType) {
        return lease.guarded(() -> delegate.applyCurveType(curveType));
    }

    @Override
    public int applyCurveType(final AnimationCurveType curveType, final int fromFrame, final int toFrame) {
        return lease.guarded(() -> delegate.applyCurveType(curveType, fromFrame, toFrame));
    }

    @Override
    public void recordKeyframe(final int frame, final AnimationCurveType curveType) {
        lease.guardedVoid(() -> delegate.recordKeyframe(frame, curveType));
    }

    @Override
    public int bakeEvaluated(
            final int fromFrame, final int toFrame, final int stepFrames, final AnimationCurveType curveType) {
        return lease.guarded(() -> delegate.bakeEvaluated(fromFrame, toFrame, stepFrames, curveType));
    }

    @Override
    public void setBezierHandles(
            final int frame, final AnimationBezierHandle inHandle, final AnimationBezierHandle outHandle) {
        lease.guardedVoid(() -> delegate.setBezierHandles(frame, inHandle, outHandle));
    }

    @Override
    public void setInHandle(final int frame, final AnimationBezierHandle handle) {
        lease.guardedVoid(() -> delegate.setInHandle(frame, handle));
    }

    @Override
    public void setOutHandle(final int frame, final AnimationBezierHandle handle) {
        lease.guardedVoid(() -> delegate.setOutHandle(frame, handle));
    }

    @Override
    public void setForceFixSmoothHandle(final int frame, final boolean forceFixSmoothHandle) {
        lease.guardedVoid(() -> delegate.setForceFixSmoothHandle(frame, forceFixSmoothHandle));
    }

    @Override
    public void setPointCorner(final int frame, final boolean corner) {
        lease.guardedVoid(() -> delegate.setPointCorner(frame, corner));
    }

    @Override
    public OptionalInt fadeInMillis() {
        return lease.guarded(delegate::fadeInMillis);
    }

    @Override
    public OptionalInt fadeOutMillis() {
        return lease.guarded(delegate::fadeOutMillis);
    }

    @Override
    public void setFadeMillis(final OptionalInt fadeInMillis, final OptionalInt fadeOutMillis) {
        lease.guardedVoid(() -> delegate.setFadeMillis(fadeInMillis, fadeOutMillis));
    }

    @Override
    public void setFadeInMillis(final OptionalInt fadeInMillis) {
        lease.guardedVoid(() -> delegate.setFadeInMillis(fadeInMillis));
    }

    @Override
    public void setFadeOutMillis(final OptionalInt fadeOutMillis) {
        lease.guardedVoid(() -> delegate.setFadeOutMillis(fadeOutMillis));
    }

    @Override
    public AnimationIntervalCapabilities intervalCapabilities() {
        return lease.guarded(delegate::intervalCapabilities);
    }

    @Override
    public AnimationIntervalCapabilities intervalCapabilities(final int startFrame, final int endFrame) {
        return lease.guarded(() -> delegate.intervalCapabilities(startFrame, endFrame));
    }

    static AnimationAttribute unwrap(final SessionAnimationLease expectedLease, final AnimationAttribute value) {
        if (value instanceof SessionAnimationAttribute session && expectedLease.matches(session.lease)) {
            return session.delegate;
        }
        throw expectedLease.staleFailure();
    }
}
