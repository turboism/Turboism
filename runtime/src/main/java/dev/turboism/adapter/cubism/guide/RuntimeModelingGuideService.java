package dev.turboism.adapter.cubism.guide;

import dev.turboism.sdk.cubism.guide.GuideId;
import dev.turboism.sdk.cubism.guide.ModelingGuide;
import dev.turboism.sdk.cubism.guide.ModelingGuideService;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.host.EdtDispatch;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/** Plugin-facing facade over the verified native modeling-guide bridge. */
public final class RuntimeModelingGuideService implements ModelingGuideService {

    private static final String SNAPSHOT_LABEL = "modeling guide snapshot";
    private static final String ANGLE_LABEL = "modeling guide angle";

    private final RuntimeModelingGuideState state;

    /** Creates a facade bound to the shared runtime guide state. */
    public RuntimeModelingGuideService() {
        this(RuntimeModelingGuideState.shared());
    }

    RuntimeModelingGuideService(final RuntimeModelingGuideState state) {
        this.state = Objects.requireNonNull(state, "state");
    }

    @Override
    public List<ModelingGuide> guides() {
        if (!isAvailable()) {
            return List.of();
        }
        try {
            return EdtDispatch.call(SNAPSHOT_LABEL, NativeModelingGuideBridge::currentGuides);
        } catch (RuntimeException failure) {
            return List.of();
        }
    }

    @Override
    public boolean setGuideAngle(final GuideId id, final float angleDegrees) {
        Objects.requireNonNull(id, "id");
        final float normalized = ModelingGuide.normalizeAngleDegrees(angleDegrees);
        if (!isAvailable()) {
            return false;
        }
        try {
            return EdtDispatch.call(ANGLE_LABEL, () -> NativeModelingGuideBridge.setGuideAngle(id, normalized));
        } catch (RuntimeException failure) {
            return false;
        }
    }

    @Override
    public void resetGuideAngles() {
        if (!isAvailable()) {
            throw new UnsupportedOperationException("modelingGuideService service is not available");
        }
        try {
            EdtDispatch.call("modeling guide reset", () -> {
                NativeModelingGuideBridge.resetGuideAngles();
                return null;
            });
        } catch (RuntimeException failure) {
            // Fail closed without surfacing a host-thread failure to plugin teardown.
        }
    }

    @Override
    public void setDirectionConstraintEnabled(final boolean enabled) {
        if (!isAvailable()) {
            throw new UnsupportedOperationException("modelingGuideService service is not available");
        }
        NativeModelingGuideBridge.setDirectionConstraintEnabled(enabled);
    }

    @Override
    public boolean isDirectionConstraintEnabled() {
        return isAvailable() && NativeModelingGuideBridge.isDirectionConstraintEnabled();
    }

    @Override
    public Registration observe(final Consumer<List<ModelingGuide>> listener) {
        Objects.requireNonNull(listener, "listener");
        return state.observe(listener);
    }

    @Override
    public boolean isAvailable() {
        return NativeModelingGuideBridge.installed();
    }
}
