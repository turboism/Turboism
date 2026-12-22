package dev.turboism.config;

import dev.turboism.config.optimization.OptimizationCatalog;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Reads the persisted animation baking acceleration preference during premain.
 *
 * <p>The premain transformer decides before host animation baking classes are defined, reading
 * only the validated performance snapshot under the same bounds as
 * {@link RuntimeStartupConfig}.</p>
 */
public final class AnimationBakingPreference {

    /** Config key holding the preference. */
    public static final String KEY = "animationBaking";

    /** Default when nothing is persisted: animation baking acceleration defaults on. */
    public static final boolean DEFAULT_ENABLED = true;

    private AnimationBakingPreference() {}

    /**
     * @param turboismHome Turboism home containing {@code config.json}
     * @return the persisted preference, or {@link #DEFAULT_ENABLED} when absent; invalid files disable the optimization
     */
    public static boolean read(final Path turboismHome) {
        return NativeOptimizationConfig.load(turboismHome, ignored -> {})
                .choice(OptimizationCatalog.ANIMATION_BAKING)
                .enabled();
    }

    /** @return the value to persist for a proposed toggle state */
    public static boolean normalize(final Object proposed) {
        Objects.requireNonNull(proposed, "proposed");
        return proposed instanceof Boolean value ? value : DEFAULT_ENABLED;
    }
}
