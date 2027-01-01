package dev.turboism.gradle.internal;

import org.gradle.api.services.BuildService;
import org.gradle.api.services.BuildServiceParameters;

/**
 * Shared Gradle {@link BuildService} used as a single-permit mutex for {@code Test} tasks that
 * interact with a shared X11/Xvfb display.
 *
 * <p>Registering this service with {@code maxParallelUsages = 1} prevents concurrent subproject
 * test tasks from competing for window focus, popups, and screen geometry on the same CI display
 * while preserving parallel execution for compilation, static checks, and pure headless tests.
 */
public abstract class X11DisplayLockService implements BuildService<BuildServiceParameters.None> {

    /** Creates a new display lock service instance. */
    public X11DisplayLockService() {}
}
