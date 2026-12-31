package dev.turboism.adapter.cubism.guide;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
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
    private final RuntimeEventBroker eventBroker;
    private final PluginEventOwnerKey pluginEventOwner;

    /** Creates a facade bound to the shared runtime guide state. */
    public RuntimeModelingGuideService() {
        this(RuntimeModelingGuideState.shared(), null, null);
    }

    /**
     * Creates a plugin-scoped facade bound to the shared runtime guide state, routing
     * {@link #observe(Consumer)} directly to {@code pluginEventOwner}'s asynchronous broker
     * mailbox.
     *
     * @param eventBroker session runtime event broker owning {@code pluginEventOwner}
     * @param pluginEventOwner plugin event owner key
     */
    public RuntimeModelingGuideService(
            final RuntimeEventBroker eventBroker, final PluginEventOwnerKey pluginEventOwner) {
        this(
                RuntimeModelingGuideState.shared(),
                eventBroker,
                Objects.requireNonNull(pluginEventOwner, "pluginEventOwner"));
    }

    RuntimeModelingGuideService(final RuntimeModelingGuideState state) {
        this(state, null, null);
    }

    RuntimeModelingGuideService(
            final RuntimeModelingGuideState state,
            final RuntimeEventBroker eventBroker,
            final PluginEventOwnerKey pluginEventOwner) {
        this.state = Objects.requireNonNull(state, "state");
        this.eventBroker = eventBroker;
        this.pluginEventOwner = pluginEventOwner;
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
        if (pluginEventOwner != null) {
            if (eventBroker == null || state.attachedEventBroker() == eventBroker) {
                return state.observe(pluginEventOwner, listener);
            }
            return state.observe(eventBroker, pluginEventOwner, listener);
        }
        return state.observe(listener);
    }

    @Override
    public boolean isAvailable() {
        return NativeModelingGuideBridge.installed();
    }
}
