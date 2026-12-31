package dev.turboism.adapter.cubism.guide;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.sdk.cubism.guide.GuideId;
import dev.turboism.sdk.cubism.guide.GuideOrientation;
import dev.turboism.sdk.cubism.guide.ModelingGuide;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Shared runtime state for native modeling-guide angles and direction constraint.
 *
 * <p>The host document stays untouched. This state keeps per-model angle overrides keyed by native
 * guide GUID, composes the active guide snapshot, and exposes the current guide directions to the
 * native drag hook. Plugins own persistence of the overrides.</p>
 */
public final class RuntimeModelingGuideState {

    static final String PLUGIN_LISTENER_OPERATION_ID = "cubism.modeling.guide.observe";

    private static final RuntimeEventBroker FALLBACK_BROKER = RuntimeEventBroker.synchronousOnly();
    private static final RuntimeModelingGuideState SHARED = new RuntimeModelingGuideState();

    private final Object lock = new Object();
    private final Map<String, Map<String, Float>> anglesByModel = new HashMap<>();
    private final List<GuideListenerBinding> guideListeners = new ArrayList<>();
    private final AtomicInteger listenerCount = new AtomicInteger();
    private volatile RuntimeEventBroker eventBroker = FALLBACK_BROKER;
    private volatile Map<String, Map<String, Float>> angleSnapshot = Map.of();
    private volatile boolean hasAngleOverrides;
    private volatile GuideContext current = GuideContext.empty();
    private volatile List<ModelingGuide> snapshot = List.of();
    private volatile List<ModelingGuideGeometry.Point> directions = List.of();
    private volatile boolean constraintEnabled;

    private RuntimeModelingGuideState() {}

    /**
     * Returns the process-wide shared guide state bound by the native hook.
     *
     * @return the shared
     */
    public static RuntimeModelingGuideState shared() {
        return SHARED;
    }

    /**
     * Replaces the active model's guide metadata when the model identity or list changed.
     *
     * @param modelId native model source GUID
     * @param guides ordered native guides with their current model geometry
     */
    public void updateGuides(final String modelId, final List<GuideMetadata> guides) {
        final String owner = Objects.requireNonNull(modelId, "modelId");
        final List<GuideMetadata> metadata = List.copyOf(Objects.requireNonNull(guides, "guides"));
        final List<ModelingGuide> changed;
        synchronized (lock) {
            final GuideContext previous = current;
            final GuideContext next = new GuideContext(owner, metadata);
            if (next.equals(previous)) {
                return;
            }
            current = next;
            changed = composeLocked(next);
            snapshot = changed;
            directions = composeDirectionsLocked(changed);
        }
        notifyListeners(changed);
    }

    /** Clears the active model context when no modeling view is active. */
    public void clearActiveContext() {
        final boolean changed;
        synchronized (lock) {
            changed = !current.guides().isEmpty() || !current.modelId().isEmpty();
            current = GuideContext.empty();
            snapshot = List.of();
            directions = List.of();
        }
        if (changed) {
            notifyListeners(List.of());
        }
    }

    /**
     * Returns the active model's guide snapshot.
     *
     * @return the snapshot
     */
    public List<ModelingGuide> snapshot() {
        return snapshot;
    }

    /**
     * Returns the active model source GUID, or an empty string when no view is bound.
     *
     * @return the current model id
     */
    public String currentModelId() {
        return current.modelId();
    }

    /**
     * Reports whether any model currently has at least one angle override.
     *
     * @return whether any model has at least one angle override
     */
    public boolean hasAngleOverrides() {
        return hasAngleOverrides;
    }

    /**
     * Reports whether the specified model currently has at least one angle override.
     *
     * @param modelId native model source GUID
     * @return whether {@code modelId} has any angle override
     */
    public boolean hasAngleOverridesForModel(final String modelId) {
        if (!hasAngleOverrides || modelId == null || modelId.isEmpty()) {
            return false;
        }
        final Map<String, Float> modelAngles = angleSnapshot.get(modelId);
        return modelAngles != null && !modelAngles.isEmpty();
    }

    /**
     * Attaches the live {@link RuntimeEventBroker} for modeling-guide snapshot fanout.
     *
     * @param broker live runtime event broker
     * @return registration restoring the synchronous fallback broker when closed
     */
    public Registration attachEventBroker(final RuntimeEventBroker broker) {
        Objects.requireNonNull(broker, "broker");
        synchronized (lock) {
            eventBroker = broker;
            for (final GuideListenerBinding binding : guideListeners) {
                binding.rebindLocked(broker);
            }
        }
        return () -> {
            synchronized (lock) {
                if (eventBroker == broker) {
                    eventBroker = FALLBACK_BROKER;
                    for (final GuideListenerBinding binding : guideListeners) {
                        binding.rebindLocked(FALLBACK_BROKER);
                    }
                }
            }
        };
    }

    /**
     * Returns the attached session {@link RuntimeEventBroker}, or {@code null} when this state is
     * using the standalone synchronous fallback broker.
     *
     * @return the attached session event broker, or {@code null}
     */
    public RuntimeEventBroker attachedEventBroker() {
        final RuntimeEventBroker currentBroker = eventBroker;
        return currentBroker == FALLBACK_BROKER ? null : currentBroker;
    }

    /**
     * Reports whether at least one guide snapshot listener is registered.
     *
     * @return whether at least one guide snapshot listener is registered
     */
    public boolean hasListeners() {
        return listenerCount.get() > 0 || eventBroker.hasExactObserversFor(GuidesChangedEvent.class);
    }

    /**
     * Returns one guide angle override for a model, or {@code defaultAngle} when unoverridden.
     *
     * @param modelId native model source GUID
     * @param guideId native guide GUID
     * @param defaultAngle fallback angle in degrees
     * @return the override in degrees, or {@code defaultAngle}
     */
    public float angleOverrideOrDefault(final String modelId, final String guideId, final float defaultAngle) {
        if (!hasAngleOverrides || modelId == null || guideId == null) {
            return defaultAngle;
        }
        final Map<String, Float> modelAngles = angleSnapshot.get(modelId);
        if (modelAngles == null) {
            return defaultAngle;
        }
        final Float override = modelAngles.get(guideId);
        return override != null ? override : defaultAngle;
    }

    /**
     * Finds one guide angle override for a model.
     *
     * @param modelId native model source GUID
     * @param guideId native guide GUID
     * @return the override in degrees, or empty when the guide uses its native angle
     */
    public java.util.Optional<Float> angleOverride(final String modelId, final String guideId) {
        if (!hasAngleOverrides || modelId == null || guideId == null) {
            return java.util.Optional.empty();
        }
        final Map<String, Float> modelAngles = angleSnapshot.get(modelId);
        return modelAngles == null
                ? java.util.Optional.empty()
                : java.util.Optional.ofNullable(modelAngles.get(guideId));
    }

    /**
     * Stores or removes one guide angle override.
     *
     * @param modelId native model source GUID
     * @param guideId native guide GUID
     * @param angleDegrees absolute direction angle, or null to return to the native angle
     */
    public void storeAngle(final String modelId, final String guideId, final Float angleDegrees) {
        if (modelId == null || modelId.isBlank() || guideId == null || guideId.isBlank()) {
            return;
        }
        final List<ModelingGuide> changed;
        synchronized (lock) {
            if (angleDegrees == null) {
                final Map<String, Float> modelAngles = anglesByModel.get(modelId);
                if (modelAngles != null) {
                    modelAngles.remove(guideId);
                    if (modelAngles.isEmpty()) {
                        anglesByModel.remove(modelId);
                    }
                }
            } else {
                anglesByModel
                        .computeIfAbsent(modelId, ignored -> new HashMap<>())
                        .put(guideId, ModelingGuide.normalizeAngleDegrees(angleDegrees));
            }
            publishAngleSnapshotLocked();
            changed = composeLocked(current);
            snapshot = changed;
            directions = composeDirectionsLocked(changed);
        }
        notifyListeners(changed);
    }

    /**
     * Applies one angle to the active guide when the guide exists in the active model.
     *
     * @param id guide identity
     * @param angleDegrees absolute direction angle
     * @return whether the active model owns the guide
     */
    public boolean setActiveAngle(final GuideId id, final float angleDegrees) {
        final GuideContext context = current;
        if (context.modelId().isEmpty()
                || context.guides().stream().noneMatch(guide -> guide.id().equals(id.value()))) {
            return false;
        }
        storeAngle(context.modelId(), id.value(), angleDegrees);
        return true;
    }

    /**
     * Returns the active model's unit guide directions in guide order.
     *
     * @return the directions
     */
    public List<ModelingGuideGeometry.Point> directions() {
        return directions;
    }

    /** Clears every runtime angle override while keeping the active guide context. */
    public void clearAngleOverrides() {
        final List<ModelingGuide> changed;
        synchronized (lock) {
            anglesByModel.clear();
            publishAngleSnapshotLocked();
            changed = composeLocked(current);
            snapshot = changed;
            directions = composeDirectionsLocked(changed);
        }
        notifyListeners(changed);
    }

    /**
     * Returns whether the direction constraint is enabled.
     *
     * @return {@code true} if is constraint enabled
     */
    public boolean isConstraintEnabled() {
        return constraintEnabled;
    }

    /**
     * Enables or disables the direction constraint.
     *
     * @param enabled whether enabled is enabled
     */
    public void setConstraintEnabled(final boolean enabled) {
        constraintEnabled = enabled;
    }

    /**
     * Registers one guide snapshot listener.
     *
     * @param listener the listener
     * @return the observe
     */
    public Registration observe(final Consumer<List<ModelingGuide>> listener) {
        final Consumer<List<ModelingGuide>> checked = Objects.requireNonNull(listener, "listener");
        final GuideListenerBinding binding = new GuideListenerBinding(this, checked);
        synchronized (lock) {
            binding.rebindLocked(eventBroker);
            guideListeners.add(binding);
            listenerCount.incrementAndGet();
        }
        return () -> {
            synchronized (lock) {
                if (guideListeners.remove(binding)) {
                    binding.closeLocked();
                    listenerCount.decrementAndGet();
                }
            }
        };
    }

    /**
     * Registers a plugin-owned guide snapshot listener directly on the active
     * {@link RuntimeEventBroker} under {@code owner} with operation id
     * {@code cubism.modeling.guide.observe}. No strong reference to {@code listener} is retained
     * in this state, so closing either the returned {@link Registration} or the broker owner
     * releases all references immediately.
     *
     * @param owner plugin event owner key
     * @param listener plugin callback receiving guide snapshots asynchronously
     * @return registration handle detaching the broker subscription when closed
     */
    public Registration observe(final PluginEventOwnerKey owner, final Consumer<List<ModelingGuide>> listener) {
        return observe(eventBroker, owner, listener);
    }

    /**
     * Registers a plugin-owned guide snapshot listener directly on {@code broker} under
     * {@code owner} with operation id {@code cubism.modeling.guide.observe}. No strong reference
     * to {@code listener} is retained in this state, so closing either the returned
     * {@link Registration} or the broker owner releases all references immediately.
     *
     * @param broker target runtime event broker owning {@code owner}
     * @param owner plugin event owner key
     * @param listener plugin callback receiving guide snapshots asynchronously
     * @return registration handle detaching the broker subscription when closed
     */
    public Registration observe(
            final RuntimeEventBroker broker,
            final PluginEventOwnerKey owner,
            final Consumer<List<ModelingGuide>> listener) {
        final RuntimeEventBroker targetBroker = Objects.requireNonNull(broker, "broker");
        final PluginEventOwnerKey ownerKey = Objects.requireNonNull(owner, "owner");
        final Consumer<List<ModelingGuide>> target = Objects.requireNonNull(listener, "listener");
        // Plugin-owned subscriptions are held solely by the broker's subscription registry so
        // closing either the returned Registration (via DisposableScope) or the broker Owner
        // releases all strong references to the plugin listener immediately.
        return targetBroker.subscribeInternal(
                ownerKey, GuidesChangedEvent.class, EventPriority.NORMAL, PLUGIN_LISTENER_OPERATION_ID, event -> {
                    if (event.source() == this) {
                        target.accept(event.guides());
                    }
                });
    }

    /** Resets all runtime overrides and listeners for a withdrawn native hook. */
    public void resetSession() {
        synchronized (lock) {
            anglesByModel.clear();
            publishAngleSnapshotLocked();
            current = GuideContext.empty();
            snapshot = List.of();
            directions = List.of();
            constraintEnabled = false;
            for (final GuideListenerBinding binding : guideListeners) {
                binding.closeLocked();
            }
            guideListeners.clear();
            listenerCount.set(0);
        }
    }

    private void publishAngleSnapshotLocked() {
        if (anglesByModel.isEmpty()) {
            angleSnapshot = Map.of();
            hasAngleOverrides = false;
            return;
        }
        final Map<String, Map<String, Float>> copy = new HashMap<>(anglesByModel.size());
        for (final Map.Entry<String, Map<String, Float>> entry : anglesByModel.entrySet()) {
            copy.put(entry.getKey(), Map.copyOf(entry.getValue()));
        }
        angleSnapshot = Map.copyOf(copy);
        hasAngleOverrides = true;
    }

    private List<ModelingGuide> composeLocked(final GuideContext context) {
        if (context.modelId().isEmpty() || context.guides().isEmpty()) {
            return List.of();
        }
        final Map<String, Float> overrides = anglesByModel.get(context.modelId());
        final List<ModelingGuide> composed = new ArrayList<>(context.guides().size());
        for (final GuideMetadata guide : context.guides()) {
            final float base = ModelingGuideGeometry.defaultAngleDegrees(guide.orientation());
            final float angle = overrides == null ? base : overrides.getOrDefault(guide.id(), base);
            composed.add(new ModelingGuide(GuideId.of(guide.id()), guide.orientation(), guide.position(), angle));
        }
        return List.copyOf(composed);
    }

    private static List<ModelingGuideGeometry.Point> composeDirectionsLocked(final List<ModelingGuide> guides) {
        if (guides.isEmpty()) {
            return List.of();
        }
        final List<ModelingGuideGeometry.Point> result = new ArrayList<>(guides.size());
        for (final ModelingGuide guide : guides) {
            result.add(ModelingGuideGeometry.direction(guide.angleDegrees()));
        }
        return List.copyOf(result);
    }

    private void notifyListeners(final List<ModelingGuide> guides) {
        final RuntimeEventBroker broker = eventBroker;
        if (listenerCount.get() == 0 && !broker.hasExactObserversFor(GuidesChangedEvent.class)) {
            return;
        }
        broker.publishRuntime(new GuidesChangedEvent(this, List.copyOf(guides)));
    }

    private record GuidesChangedEvent(RuntimeModelingGuideState source, List<ModelingGuide> guides)
            implements dev.turboism.sdk.event.EventBus.TurboismEvent {}

    private static final class GuideListenerBinding {
        private static final String OWNER_ID = "turboism.runtime.modeling-guide-state";
        private final RuntimeModelingGuideState source;
        private final Consumer<List<ModelingGuide>> listener;
        private Registration registration;

        private GuideListenerBinding(
                final RuntimeModelingGuideState source, final Consumer<List<ModelingGuide>> listener) {
            this.source = source;
            this.listener = listener;
        }

        void rebindLocked(final RuntimeEventBroker broker) {
            closeLocked();
            registration = broker.subscribeInternal(
                    broker.pluginOwner(OWNER_ID),
                    GuidesChangedEvent.class,
                    dev.turboism.sdk.event.EventPriority.NORMAL,
                    event -> {
                        if (event.source() == source) {
                            listener.accept(event.guides());
                        }
                    });
        }

        void closeLocked() {
            final Registration current = registration;
            registration = null;
            if (current != null) {
                current.close();
            }
        }
    }

    /**
     * One native guide's model geometry keyed by its native GUID.
     *
     * @param id the id
     * @param orientation the orientation
     * @param position the position
     */
    public record GuideMetadata(String id, GuideOrientation orientation, float position) {
        /**
         * Creates a new {@code GuideMetadata} instance.
         *
         * @param id the id
         * @param orientation the orientation
         * @param position the position
         */
        public GuideMetadata {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(orientation, "orientation");
        }
    }

    private record GuideContext(String modelId, List<GuideMetadata> guides) {
        static GuideContext empty() {
            return new GuideContext("", List.of());
        }
    }
}
