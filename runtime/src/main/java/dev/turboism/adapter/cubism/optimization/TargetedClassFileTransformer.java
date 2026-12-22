package dev.turboism.adapter.cubism.optimization;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.IllegalClassFormatException;
import java.security.ProtectionDomain;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Optional contract for {@link ClassFileTransformer} implementations that only inspect a fixed set
 * of JVM internal class names (slash-separated, such as {@code "com/live2d/cubism/..."}).
 *
 * <p>Multiplexers use {@link #targetInternalNames()} to route matching classes in O(1) time without
 * invoking the transformer for unrelated classes. For load-time ({@code canRetransform = false})
 * registrations, once every declared target has been transformed under a loader accepted by
 * {@link #matchesExpectedLoader(ClassLoader)}, the multiplexer can automatically deregister the
 * entry.</p>
 */
public interface TargetedClassFileTransformer extends ClassFileTransformer {

    /**
     * @return non-empty set of JVM internal class names this transformer targets; an empty or
     *     {@code null} set falls back to wildcard dispatch
     */
    Set<String> targetInternalNames();

    /**
     * Reports whether a load-time ({@code canRetransform = false}) transform invocation for
     * {@code loader} satisfies the expected defining loader for auto-deregistration.
     *
     * <p>Defaults to {@code true}. Load-time transformers that only accept a specific loader (for
     * example, the bootstrap loader or a resolved host loader) should override this so an unrelated
     * loader defining a same-named class does not trigger early deregistration.</p>
     *
     * @param loader the defining loader passed to {@code transform} (may be {@code null} for the
     *     bootstrap loader)
     * @return {@code true} when {@code loader} satisfies the expected loader
     */
    default boolean matchesExpectedLoader(final ClassLoader loader) {
        return true;
    }

    /**
     * Wraps {@code delegate} with an explicit set of target internal names if it does not already
     * implement {@link TargetedClassFileTransformer}.
     *
     * @param delegate the underlying transformer
     * @param targetInternalNames non-empty set of slash-separated internal class names
     * @return {@code delegate} if it already implements {@link TargetedClassFileTransformer} or if
     *     {@code targetInternalNames} is empty; otherwise a lightweight wrapper
     */
    static ClassFileTransformer of(final ClassFileTransformer delegate, final Set<String> targetInternalNames) {
        return of(delegate, targetInternalNames, null);
    }

    /**
     * Wraps {@code delegate} with an explicit set of target internal names and an optional expected
     * loader predicate if it does not already implement {@link TargetedClassFileTransformer}.
     *
     * @param delegate the underlying transformer
     * @param targetInternalNames non-empty set of slash-separated internal class names
     * @param expectedLoader optional loader predicate for load-time auto-deregistration, or
     *     {@code null} to match any loader
     * @return {@code delegate} if it already implements {@link TargetedClassFileTransformer} or if
     *     {@code targetInternalNames} is empty; otherwise a lightweight wrapper
     */
    static ClassFileTransformer of(
            final ClassFileTransformer delegate,
            final Set<String> targetInternalNames,
            final Predicate<ClassLoader> expectedLoader) {
        Objects.requireNonNull(delegate, "delegate");
        if (delegate instanceof TargetedClassFileTransformer
                || targetInternalNames == null
                || targetInternalNames.isEmpty()) {
            return delegate;
        }
        final Set<String> targets = Set.copyOf(targetInternalNames);
        return new TargetedWrapper(delegate, targets, expectedLoader);
    }

    /** Lightweight delegating wrapper carrying exact target names without reflective proxies. */
    final class TargetedWrapper implements TargetedClassFileTransformer {
        private final ClassFileTransformer delegate;
        private final Set<String> targets;
        private final Predicate<ClassLoader> expectedLoader;

        private TargetedWrapper(
                final ClassFileTransformer delegate,
                final Set<String> targets,
                final Predicate<ClassLoader> expectedLoader) {
            this.delegate = delegate;
            this.targets = targets;
            this.expectedLoader = expectedLoader;
        }

        @Override
        public Set<String> targetInternalNames() {
            return targets;
        }

        @Override
        public boolean matchesExpectedLoader(final ClassLoader loader) {
            return expectedLoader == null || expectedLoader.test(loader);
        }

        @Override
        public byte[] transform(
                final ClassLoader loader,
                final String className,
                final Class<?> classBeingRedefined,
                final ProtectionDomain protectionDomain,
                final byte[] classfileBuffer)
                throws IllegalClassFormatException {
            return delegate.transform(loader, className, classBeingRedefined, protectionDomain, classfileBuffer);
        }

        @Override
        public byte[] transform(
                final Module module,
                final ClassLoader loader,
                final String className,
                final Class<?> classBeingRedefined,
                final ProtectionDomain protectionDomain,
                final byte[] classfileBuffer)
                throws IllegalClassFormatException {
            return delegate.transform(
                    module, loader, className, classBeingRedefined, protectionDomain, classfileBuffer);
        }
    }
}
