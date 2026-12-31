package dev.turboism.adapter.host;

import dev.turboism.sdk.cubism.model.AutoFace;
import dev.turboism.sdk.cubism.model.AutoFaceDeformerRequest;
import dev.turboism.sdk.cubism.model.AutoFaceModelStatus;
import dev.turboism.sdk.cubism.model.AutoFaceMotionRequest;
import dev.turboism.sdk.cubism.model.AutoFaceMotionSliderAdjustmentRequest;
import dev.turboism.sdk.cubism.model.AutoFaceMotionSliderState;
import java.util.Objects;

final class SessionAutoFace implements AutoFace {

    private final DynamicCubismModelAccess host;
    private final long generation;
    private final AutoFace delegate;

    SessionAutoFace(final DynamicCubismModelAccess host, final long generation, final AutoFace delegate) {
        this.host = Objects.requireNonNull(host, "host");
        this.generation = generation;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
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
    public AutoFaceMotionSliderState motionSliders() {
        return host.guarded(generation, delegate::motionSliders);
    }

    @Override
    public AutoFaceMotionSliderState adjustMotionSliders(final AutoFaceMotionSliderAdjustmentRequest request) {
        Objects.requireNonNull(request, "request");
        return host.guarded(generation, () -> delegate.adjustMotionSliders(request));
    }
}
