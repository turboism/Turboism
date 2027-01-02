package dev.turboism.bootstrap.weave;

import java.lang.instrument.Instrumentation;

/**
 * The loaded-class snapshot one install phase shares between its hooks.
 *
 * <p>The provider samples lazily: the first hook of a phase that needs the loaded classes pays the
 * one {@link Instrumentation#getAllLoadedClasses()} enumeration, and every later hook of the same
 * phase reuses it. {@link #invalidateUnlessContains(Iterable)} drops the sample when a hook defines
 * a class the sample cannot answer for, so the next reader observes it.</p>
 *
 * <p>A provider is bound to one {@code HookContributor.Phase} pass: the agent creates a new one for
 * every phase, so a snapshot can never leak across {@code PREMAIN}, {@code HOST_RESOLVED} and
 * {@code RUNTIME_STARTED}.</p>
 */
public final class LoadedClassSnapshot {

    private final Instrumentation instrumentation;
    private LoadedClassIndex captured;
    private boolean active = true;

    /**
     * @param instrumentation the instrumentation to enumerate through, or {@code null} for an
     *     environment that never reads the loaded classes, such as an admission-only test fixture
     */
    public LoadedClassSnapshot(final Instrumentation instrumentation) {
        this(instrumentation, null);
    }

    LoadedClassSnapshot(final Instrumentation instrumentation, final LoadedClassIndex preCaptured) {
        this.instrumentation = instrumentation;
        this.captured = preCaptured;
    }

    /**
     * Returns the snapshot of this phase, sampling the JVM on first use.
     *
     * @return the shared snapshot for this phase
     * @throws IllegalStateException when this provider belongs to an environment without
     *     instrumentation
     */
    public synchronized LoadedClassIndex current() {
        if (captured == null) {
            if (instrumentation == null) {
                throw new IllegalStateException("loaded-class snapshot requires instrumentation");
            }
            captured = LoadedClassIndex.captureFresh(instrumentation);
        }
        return captured;
    }

    /**
     * Returns the shared runtime index while this install phase is active, or {@code null} after
     * {@link #endPhase()} or when no instrumentation is bound.
     *
     * @return the active shared index, or {@code null}
     */
    synchronized dev.turboism.adapter.cubism.optimization.LoadedClassIndex sharedIfActive() {
        if (!active || instrumentation == null) {
            return null;
        }
        return current().unwrap();
    }

    /**
     * Ends this install phase and drops the retained snapshot so subsequent calls (such as
     * shutdown restoration) enumerate fresh loaded classes and references can be GC'd.
     */
    public synchronized void endPhase() {
        active = false;
        captured = null;
    }

    /**
     * Drops the active snapshot when any class in {@code types} is not yet present in it, so the
     * next reader performs a full {@link Instrumentation#getAllLoadedClasses()} enumeration and
     * observes all newly loaded target and dependency classes. When every class in {@code types} is
     * already present, the existing snapshot is retained.
     *
     * @param types the classes the calling hook defined or loaded
     */
    public synchronized void invalidateUnlessContains(final Iterable<Class<?>> types) {
        if (!active || captured == null || types == null) {
            return;
        }
        for (final Class<?> type : types) {
            if (type != null && !captured.containsName(type.getName(), type.getClassLoader())) {
                captured = null;
                return;
            }
        }
    }
}
