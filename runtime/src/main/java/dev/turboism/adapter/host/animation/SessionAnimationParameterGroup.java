package dev.turboism.adapter.host.animation;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationParameterGroup;
import java.util.Objects;
import java.util.Optional;

/**
 * Generation-guarded live-session wrapper for {@link AnimationParameterGroup}.
 */
public final class SessionAnimationParameterGroup
        implements AnimationParameterGroup, DeferredSemanticLifecycleScope.ConditionalVetoGuarded {
    private final SessionAnimationLease lease;
    private final AnimationParameterGroup delegate;

    /**
     * Creates a generation-guarded wrapper around {@code delegate}.
     *
     * @param lease active session lease
     * @param delegate underlying animation parameter group delegate
     */
    public SessionAnimationParameterGroup(final SessionAnimationLease lease, final AnimationParameterGroup delegate) {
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
    public Optional<String> guid() {
        return lease.guarded(delegate::guid);
    }

    @Override
    public boolean shyMode() {
        return lease.guarded(delegate::shyMode);
    }

    @Override
    public boolean freezeMode() {
        return lease.guarded(delegate::freezeMode);
    }

    @Override
    public Optional<Boolean> expanded() {
        return lease.guarded(delegate::expanded);
    }

    @Override
    public boolean isExpanded() {
        return lease.guarded(delegate::isExpanded);
    }

    @Override
    public void setShyMode(final boolean shyMode) {
        lease.guardedVoid(() -> delegate.setShyMode(shyMode));
    }

    @Override
    public void setFreezeMode(final boolean freezeMode) {
        lease.guardedVoid(() -> delegate.setFreezeMode(freezeMode));
    }

    @Override
    public void setExpanded(final boolean expanded) {
        lease.guardedVoid(() -> delegate.setExpanded(expanded));
    }

    @Override
    public void setExpanded(final Boolean expanded) {
        lease.guardedVoid(() -> delegate.setExpanded(expanded));
    }

    @Override
    public Optional<AnimationAttribute> frameStepAttribute() {
        return lease.guarded(delegate::frameStepAttribute).map(attr -> new SessionAnimationAttribute(lease, attr));
    }

    @Override
    public AnimationAttribute getOrCreateFrameStepAttribute() {
        return new SessionAnimationAttribute(lease, lease.guarded(delegate::getOrCreateFrameStepAttribute));
    }

    @Override
    public void setFrameStepAttribute(final AnimationAttribute frameStepAttribute) {
        Objects.requireNonNull(frameStepAttribute, "frameStepAttribute");
        final AnimationAttribute unwrapped = SessionAnimationAttribute.unwrap(lease, frameStepAttribute);
        lease.guardedVoid(() -> delegate.setFrameStepAttribute(unwrapped));
    }

    @Override
    public boolean deleteFrameStepAttribute() {
        return lease.guarded(delegate::deleteFrameStepAttribute);
    }
}
