package dev.turboism.adapter.host;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.sdk.cubism.model.AutoFace;
import dev.turboism.sdk.cubism.model.AutoFaceDeformerRequest;
import dev.turboism.sdk.cubism.model.AutoFaceModelStatus;
import dev.turboism.sdk.cubism.model.AutoFaceMotionRequest;
import java.util.Objects;

final class SessionAutoFace implements AutoFace, DeferredSemanticLifecycleScope.ConditionalVetoGuarded {

    private final DynamicCubismModelAccess host;
    private final long generation;
    private final AutoFace delegate;

    SessionAutoFace(final DynamicCubismModelAccess host, final long generation, final AutoFace delegate) {
        this.host = Objects.requireNonNull(host, "host");
        this.generation = generation;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public boolean isVetoGuarded() {
        return DeferredSemanticLifecycleScope.isVetoGuarded(delegate);
    }

    @Override
    public AutoFaceModelStatus modelStatus() {
        return host.guarded(generation, delegate::modelStatus);
    }

    @Override
    public void generateDeformers(final AutoFaceDeformerRequest request) {
        Objects.requireNonNull(request, "request");
        host.guardedVoid(generation, () -> delegate.generateDeformers(request));
    }

    @Override
    public void generateMotion(final AutoFaceMotionRequest request) {
        Objects.requireNonNull(request, "request");
        host.guardedVoid(generation, () -> delegate.generateMotion(request));
    }

    @Override
    public AutoFace.MotionSliderState motionSliders() {
        return host.guarded(generation, delegate::motionSliders);
    }

    @Override
    public AutoFace.MotionSliderState adjustMotionSliders(final AutoFace.MotionSliderAdjustmentRequest request) {
        Objects.requireNonNull(request, "request");
        return host.guarded(generation, () -> delegate.adjustMotionSliders(request));
    }
}
