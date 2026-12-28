package dev.turboism.plugin.frameanimation.service;

import dev.turboism.plugin.frameanimation.domain.DisplayStrategy;
import dev.turboism.plugin.frameanimation.domain.KeyformBindingMode;
import dev.turboism.plugin.frameanimation.domain.ParameterConfig;
import dev.turboism.sdk.cubism.id.ParameterBindingPointId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterBindingPoint;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;

/**
 * Creates parameter definitions and binds frame ArtMeshes to parameter keyforms with opacity values.
 */
public final class FrameKeyformBinder {

    private static final float EPSILON = 0.01f;

    private FrameKeyformBinder() {}

    /**
     * Resolves or creates the Cubism parameter according to {@code config}.
     *
     * @param model the model
     * @param config the config
     * @return the or create parameter
     */
    public static Parameter getOrCreateParameter(final CubismModel model, final ParameterConfig config) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(config, "config");

        return model.parameters().findById(config.id()).orElseGet(() -> {
            return model.parameters().create(config.toDefinition());
        });
    }

    /**
     * Binds each frame mesh to the parameter and sets the keyform opacities according to the strategy.
     *
     * @param model active Cubism model
     * @param parameter target parameter
     * @param meshes ordered list of frame drawables
     * @param strategy step flipbook or smooth crossfade
     * @param bindingMode local neighborhood or full range
     */
    public static void bindFrameOpacities(
            final CubismModel model,
            final Parameter parameter,
            final List<Drawable> meshes,
            final DisplayStrategy strategy,
            final KeyformBindingMode bindingMode) {
        bindFrameOpacities(model, parameter, meshes, strategy, bindingMode, Runnable::run, FrameProgress.NONE);
    }

    static void bindFrameOpacities(
            final CubismModel model,
            final Parameter parameter,
            final List<Drawable> meshes,
            final DisplayStrategy strategy,
            final KeyformBindingMode bindingMode,
            final Consumer<Runnable> batch,
            final FrameProgress progress) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(parameter, "parameter");
        Objects.requireNonNull(meshes, "meshes");
        Objects.requireNonNull(strategy, "strategy");
        Objects.requireNonNull(bindingMode, "bindingMode");

        final int count = meshes.size();
        if (count == 0) return;

        final ParameterId paramId = parameter.id();
        final Map<Float, List<OpacityChange>> changes = new TreeMap<>();

        final float minVal = parameter.getMinimumValue();
        final float maxVal = parameter.getMaximumValue();
        final float defVal = parameter.getDefaultValue();
        final boolean isRepeat = parameter.repeat().orElse(false);

        final var bindings = model.parameterBindings(paramId);
        final boolean stored = StoredFrameOpacity.available(meshes.get(FIRST));
        batch.accept(() -> {
            for (int i = FIRST; i < count; i++) {
                final Map<Float, Float> opacities =
                        calculateOpacitiesForMesh(i, count, minVal, maxVal, defVal, isRepeat, strategy, bindingMode);
                final Drawable mesh = meshes.get(i);
                final var id = mesh.id();
                final List<ParameterBindingPoint> points = new ArrayList<>(opacities.size());
                for (final float val : new TreeSet<>(opacities.keySet())) {
                    final String point = POINT_ID.formatted(id.value(), points.size());
                    points.add(new ParameterBindingPoint(new ParameterBindingPointId(point), val));
                }
                if (stored) mesh.setOpacity(opacities.get(defVal));
                bindings.bind(ParameterBindingTarget.artMesh(id), points);
                final boolean wrote = stored && StoredFrameOpacity.write(mesh, opacities, defVal);
                opacities.forEach((key, opacity) -> {
                    if (!wrote) {
                        changes.computeIfAbsent(key, ignored -> new ArrayList<>())
                                .add(new OpacityChange(mesh, opacity));
                    }
                });
                progress.update(FrameProgress.Stage.KEYS, i + INDEX_TO_COUNT, count);
            }
        });

        for (final var key : changes.entrySet()) {
            parameter.setValue(key.getKey());
            model.update();
            for (final OpacityChange change : key.getValue()) {
                change.mesh().setOpacity(change.opacity());
            }
        }

        if (parameter.getValue() != defVal) {
            parameter.resetToDefault();
            model.update();
        }
    }

    private static final int FIRST = 0;
    private static final int INDEX_TO_COUNT = 1;
    private static final String POINT_ID = "PT_%s_%d";

    private record OpacityChange(Drawable mesh, float opacity) {}

    private static Map<Float, Float> calculateOpacitiesForMesh(
            final int index,
            final int totalFrames,
            final float minValue,
            final float maxValue,
            final float defaultValue,
            final boolean isRepeat,
            final DisplayStrategy strategy,
            final KeyformBindingMode bindingMode) {
        final Map<Float, Float> map = new HashMap<>();

        if (bindingMode == KeyformBindingMode.FULL_RANGE) {
            // Standard clean integer frame keys (0..totalFrames-1)
            for (int k = 0; k < totalFrames; k++) {
                map.put((float) k, (k == index) ? 1.0f : 0.0f);
            }
            if (strategy == DisplayStrategy.STEP_FLIPBOOK) {
                // Add guard keys for discrete steps
                if (index < totalFrames - 1) {
                    map.put((float) index + 1.0f - EPSILON, 1.0f);
                }
                if (index > 0) {
                    map.put((float) index - EPSILON, 0.0f);
                }
            }
        } else {
            // LOCAL_NEIGHBORHOOD
            if (strategy == DisplayStrategy.CROSSFADE) {
                if (index > 0) {
                    map.put((float) (index - 1), 0.0f);
                }
                map.put((float) index, 1.0f);
                if (index < totalFrames - 1) {
                    map.put((float) (index + 1), 0.0f);
                }
            } else {
                // STEP_FLIPBOOK
                final float cur = (float) index;
                final float next = cur + 1.0f;
                final float guardEnd = next - EPSILON;
                final float guardStart = cur - EPSILON;

                if (index > 0) {
                    map.put(guardStart, 0.0f);
                }
                map.put(cur, 1.0f);

                if (index < totalFrames - 1) {
                    map.put(guardEnd, 1.0f);
                    map.put(next, 0.0f);
                }
            }
        }

        // Live2D Cubism requires every bound ArtMesh to include the parameter's default key.
        map.putIfAbsent(defaultValue, (index == 0) ? 1.0f : 0.0f);

        // When a parameter has repeat=true, Live2D's native KeyformGridSource.addKey
        // mandates that both minValue and maxValue must be present in the binding.
        if (isRepeat) {
            map.putIfAbsent(minValue, (index == 0) ? 1.0f : 0.0f);
            map.putIfAbsent(maxValue, (index == totalFrames - 1) ? 1.0f : 0.0f);
        }

        return Collections.unmodifiableMap(map);
    }
}
