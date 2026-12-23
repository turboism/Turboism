package dev.turboism.adapter.host;

import dev.turboism.sdk.cubism.model.ParameterControllerMarker;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import java.util.List;
import java.util.Objects;

final class SessionParameterControllers implements ParameterControllers {

    private final DynamicCubismModelAccess host;
    private final long generation;
    private final ParameterControllers delegate;

    SessionParameterControllers(
            final DynamicCubismModelAccess host, final long generation, final ParameterControllers delegate) {
        this.host = Objects.requireNonNull(host, "host");
        this.generation = generation;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public List<ParameterControllerMarker> controllers() {
        return host.guarded(generation, delegate::controllers);
    }

    @Override
    public void upsertController(final ControllerSpec spec) {
        Objects.requireNonNull(spec, "spec");
        host.guardedVoid(generation, () -> delegate.upsertController(spec));
    }

    @Override
    public void removeController(final String controllerGuid) {
        Objects.requireNonNull(controllerGuid, "controllerGuid");
        host.guardedVoid(generation, () -> delegate.removeController(controllerGuid));
    }

    @Override
    public String exportJson() {
        return host.guarded(generation, delegate::exportJson);
    }

    @Override
    public void importJson(final String json) {
        Objects.requireNonNull(json, "json");
        host.guardedVoid(generation, () -> delegate.importJson(json));
    }
}
