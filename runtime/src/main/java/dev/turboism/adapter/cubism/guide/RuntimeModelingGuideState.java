package dev.turboism.adapter.cubism.guide;

import dev.turboism.sdk.cubism.guide.GuideId;
import dev.turboism.sdk.cubism.guide.GuideOrientation;
import dev.turboism.sdk.cubism.guide.ModelingGuide;
import dev.turboism.sdk.plugin.Registration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;

/**
 * Shared runtime state for native modeling-guide angles and direction constraint.
 *
 * <p>The host document stays untouched. This state keeps per-model angle overrides keyed by native
 * guide GUID, composes the active guide snapshot, and exposes the current guide directions to the
 * native drag hook. Plugins own persistence of the overrides.</p>
 */
public final class RuntimeModelingGuideState {

    private static final RuntimeModelingGuideState SHARED = new RuntimeModelingGuideState();

    private final Object lock = new Object();
    private final Map<String, Map<String, Float>> anglesByModel = new HashMap<>();
    private final CopyOnWriteArrayList<Consumer<List<ModelingGuide>>> listeners = new CopyOnWriteArrayList<>();
    private volatile GuideContext current = GuideContext.empty();
    private volatile List<ModelingGuide> snapshot = List.of();
    private volatile List<ModelingGuideGeometry.Point> directions = List.of();
    private volatile boolean constraintEnabled;

    private RuntimeModelingGuideState() {}

    /** Returns the process-wide shared guide state bound by the native hook. */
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

    /** Returns the active model's guide snapshot. */
    public List<ModelingGuide> snapshot() {
        return snapshot;
    }

    /** Returns the active model source GUID, or an empty string when no view is bound. */
    public String currentModelId() {
        return current.modelId();
    }

    /**
     * Finds one guide angle override for a model.
     *
     * @param modelId native model source GUID
     * @param guideId native guide GUID
     * @return the override in degrees, or empty when the guide uses its native angle
     */
    public java.util.Optional<Float> angleOverride(final String modelId, final String guideId) {
        synchronized (lock) {
            final Map<String, Float> modelAngles = anglesByModel.get(modelId);
            return modelAngles == null
                    ? java.util.Optional.empty()
                    : java.util.Optional.ofNullable(modelAngles.get(guideId));
        }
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

    /** Returns the active model's unit guide directions in guide order. */
    public List<ModelingGuideGeometry.Point> directions() {
        return directions;
    }

    /** Clears every runtime angle override while keeping the active guide context. */
    public void clearAngleOverrides() {
        final List<ModelingGuide> changed;
        synchronized (lock) {
            anglesByModel.clear();
            changed = composeLocked(current);
            snapshot = changed;
            directions = composeDirectionsLocked(changed);
        }
        notifyListeners(changed);
    }

    /** Returns whether the direction constraint is enabled. */
    public boolean isConstraintEnabled() {
        return constraintEnabled;
    }

    /** Enables or disables the direction constraint. */
    public void setConstraintEnabled(final boolean enabled) {
        constraintEnabled = enabled;
    }

    /** Registers one guide snapshot listener. */
    public Registration observe(final Consumer<List<ModelingGuide>> listener) {
        final Consumer<List<ModelingGuide>> checked = Objects.requireNonNull(listener, "listener");
        listeners.add(checked);
        return () -> listeners.remove(checked);
    }

    /** Resets all runtime overrides and listeners for a withdrawn native hook. */
    public void resetSession() {
        synchronized (lock) {
            anglesByModel.clear();
            current = GuideContext.empty();
            snapshot = List.of();
            directions = List.of();
            constraintEnabled = false;
        }
        listeners.clear();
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
        if (listeners.isEmpty()) {
            return;
        }
        final List<ModelingGuide> immutable = List.copyOf(guides);
        final Runnable dispatch = () -> {
            for (final Consumer<List<ModelingGuide>> listener : listeners) {
                try {
                    listener.accept(immutable);
                } catch (RuntimeException ignored) {
                    // Listener failures must not reach the host render path.
                }
            }
        };
        if (SwingUtilities.isEventDispatchThread()) {
            dispatch.run();
        } else {
            SwingUtilities.invokeLater(dispatch);
        }
    }

    /** One native guide's model geometry keyed by its native GUID. */
    public record GuideMetadata(String id, GuideOrientation orientation, float position) {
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
