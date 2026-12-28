package dev.turboism.bootstrap;

import java.lang.instrument.Instrumentation;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * Bootstrap view over the shared {@link dev.turboism.adapter.cubism.optimization.LoadedClassIndex}.
 *
 * <p>Delegates all enumeration and indexing to the shared runtime index so bootstrap and runtime
 * installers share one loaded-class snapshot per install phase.</p>
 */
final class LoadedClassIndex {

    private final dev.turboism.adapter.cubism.optimization.LoadedClassIndex delegate;

    private LoadedClassIndex(final dev.turboism.adapter.cubism.optimization.LoadedClassIndex delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    /**
     * Returns the active phase's shared snapshot when {@code instrumentation} provides one, or
     * captures a fresh enumeration of the JVM's currently loaded classes.
     *
     * @param instrumentation the instrumentation to resolve or enumerate through
     * @return the snapshot for this pass
     */
    static LoadedClassIndex snapshot(final Instrumentation instrumentation) {
        return new LoadedClassIndex(
                dev.turboism.adapter.cubism.optimization.LoadedClassIndex.snapshot(instrumentation));
    }

    /**
     * Unconditionally captures a fresh enumeration of the JVM's currently loaded classes.
     *
     * @param instrumentation the instrumentation to enumerate through
     * @return a newly sampled snapshot
     */
    static LoadedClassIndex captureFresh(final Instrumentation instrumentation) {
        return new LoadedClassIndex(
                dev.turboism.adapter.cubism.optimization.LoadedClassIndex.captureFresh(instrumentation));
    }

    dev.turboism.adapter.cubism.optimization.LoadedClassIndex unwrap() {
        return delegate;
    }

    /**
     * Returns the loaded classes that {@code filter} accepts under {@code loader}.
     *
     * @param loader the defining loader every accepted class must have
     * @param filter additional acceptance test, such as an owner-name check
     * @return the accepted classes in enumeration order
     */
    List<Class<?>> select(final ClassLoader loader, final Predicate<Class<?>> filter) {
        return delegate.select(loader, filter);
    }

    /**
     * Returns the loaded classes whose binary name is in {@code binaryNames} and whose defining
     * loader is {@code loader}, for a caller that must transform each of them.
     *
     * @param binaryNames the binary class names to look for
     * @param loader the defining loader every returned class must have
     * @return the matching classes, in the iteration order of {@code binaryNames}
     */
    List<Class<?>> select(final Collection<String> binaryNames, final ClassLoader loader) {
        return delegate.select(binaryNames, loader);
    }

    /**
     * Reports whether any loaded class has the exact binary name, whatever its loader.
     *
     * @param binaryName the binary class name to look for
     * @return {@code true} when that name is already defined
     */
    boolean containsName(final String binaryName) {
        return delegate.containsName(binaryName);
    }

    /**
     * Reports whether {@code loader} defines a class with the exact binary name.
     *
     * @param binaryName the binary class name to look for
     * @param loader the defining loader to match
     * @return {@code true} when that loader already defined the name
     */
    boolean containsName(final String binaryName, final ClassLoader loader) {
        return delegate.containsName(binaryName, loader);
    }

    /**
     * @param binaryName the binary class name to look for
     * @return every loaded class with that name, in enumeration order
     */
    List<Class<?>> named(final String binaryName) {
        return delegate.named(binaryName);
    }

    /**
     * Incrementally merges any classes from {@code types} that are not yet indexed for their
     * {@code (name, classLoader)} pair.
     *
     * @param types newly loaded classes to add to this snapshot
     * @return {@code true} if at least one missing class was merged
     */
    boolean mergeMissing(final Iterable<Class<?>> types) {
        return delegate.mergeMissing(types);
    }

    /** @return the enumeration size this snapshot was built from */
    int size() {
        return delegate.size();
    }

    /**
     * @return every class of the enumeration, including {@code null} entries the JVM may report
     */
    Class<?>[] all() {
        return delegate.all();
    }
}
