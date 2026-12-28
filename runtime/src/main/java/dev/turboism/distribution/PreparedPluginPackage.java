package dev.turboism.distribution;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Hash-bound staged plugin JAR produced from an accepted strict package plan.
 *
 * @param plan the plan
 * @param stagedJar the staged jar
 */
public record PreparedPluginPackage(PluginInstallPlan plan, Path stagedJar) {
    /**
     * Creates a new {@code PreparedPluginPackage} instance.
     *
     * @param plan the plan
     * @param stagedJar the staged jar
     */
    public PreparedPluginPackage {
        plan = Objects.requireNonNull(plan, "plan");
        stagedJar =
                Objects.requireNonNull(stagedJar, "stagedJar").toAbsolutePath().normalize();
    }
}
