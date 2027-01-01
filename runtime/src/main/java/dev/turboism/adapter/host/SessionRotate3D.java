package dev.turboism.adapter.host;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.sdk.cubism.model.Rotate3D;
import dev.turboism.sdk.cubism.model.Rotate3DBinding;
import java.util.List;
import java.util.Objects;

final class SessionRotate3D implements Rotate3D, DeferredSemanticLifecycleScope.ConditionalVetoGuarded {

    private final DynamicCubismModelAccess host;
    private final long generation;
    private final Rotate3D delegate;

    SessionRotate3D(final DynamicCubismModelAccess host, final long generation, final Rotate3D delegate) {
        this.host = Objects.requireNonNull(host, "host");
        this.generation = generation;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public boolean isVetoGuarded() {
        return DeferredSemanticLifecycleScope.isVetoGuarded(delegate);
    }

    @Override
    public List<Rotate3DBinding> bindings() {
        return host.guarded(generation, delegate::bindings);
    }

    @Override
    public void applyBinding(final BindingSpec binding) {
        Objects.requireNonNull(binding, "binding");
        host.guardedVoid(generation, () -> delegate.applyBinding(binding));
    }

    @Override
    public void removeBinding(final String targetId) {
        Objects.requireNonNull(targetId, "targetId");
        host.guardedVoid(generation, () -> delegate.removeBinding(targetId));
    }
}
