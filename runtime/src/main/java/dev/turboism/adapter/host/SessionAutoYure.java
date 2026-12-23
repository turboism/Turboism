package dev.turboism.adapter.host;

import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AutoYure;
import dev.turboism.sdk.cubism.model.AutoYureBinding;
import java.util.List;
import java.util.Objects;

final class SessionAutoYure implements AutoYure {

    private final DynamicCubismModelAccess host;
    private final long generation;
    private final AutoYure delegate;

    SessionAutoYure(final DynamicCubismModelAccess host, final long generation, final AutoYure delegate) {
        this.host = Objects.requireNonNull(host, "host");
        this.generation = generation;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public List<AutoYureBinding> bindings() {
        return host.guarded(generation, delegate::bindings);
    }

    @Override
    public void applyBinding(final BindingSpec binding) {
        Objects.requireNonNull(binding, "binding");
        host.guardedVoid(generation, () -> delegate.applyBinding(binding));
    }

    @Override
    public void removeBinding(final DeformerId deformerId, final ParameterId parameterId) {
        Objects.requireNonNull(deformerId, "deformerId");
        Objects.requireNonNull(parameterId, "parameterId");
        host.guardedVoid(generation, () -> delegate.removeBinding(deformerId, parameterId));
    }
}
