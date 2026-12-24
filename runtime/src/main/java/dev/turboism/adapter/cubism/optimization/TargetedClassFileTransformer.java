package dev.turboism.adapter.cubism.optimization;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.IllegalClassFormatException;
import java.security.ProtectionDomain;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Optional contract for {@link ClassFileTransformer} implementations that only inspect a fixed set
 * of JVM internal class names (slash-separated, such as {@code "com/live2d/cubism/..."}) and/or
 * slash-terminated internal package prefixes (such as {@code "com/live2d/graphics3d/shader/"}).
 *
 * <p>Multiplexers use {@link #targetInternalNames()} and {@link #targetPackagePrefixes()} to route
 * matching classes in O(1) time without invoking the transformer for unrelated classes. For
 * load-time ({@code canRetransform = false}) exact-only registrations (empty
 * {@link #targetPackagePrefixes()}), once every declared target has been transformed under a loader
 * accepted by {@link #matchesExpectedLoader(ClassLoader)}, the multiplexer can automatically
 * deregister the entry.</p>
 */
public interface TargetedClassFileTransformer extends ClassFileTransformer {

    /**
     * @return set of JVM internal class names this transformer targets; an empty or {@code null}
     *     set falls back to wildcard dispatch only when {@link #targetPackagePrefixes()} is also
     *     empty
     */
    Set<String> targetInternalNames();

    /**
     * @return set of slash-terminated JVM internal package prefixes (such as
     *     {@code "com/live2d/util/"}) this transformer targets, or an empty set when only exact
     *     internal names apply
     */
    default Set<String> targetPackagePrefixes() {
        return Set.of();
    }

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
     * Reports whether all package-prefix targets of this load-time ({@code canRetransform = false})
     * transformer have completed processing under {@code loader}.
     *
     * <p>Defaults to {@code false}, preserving the contract that prefix-routed transformers stay
     * registered unless they explicitly opt into completion-based auto-deregistration. When a
     * load-time transformer declares package prefixes, the multiplexer auto-deregisters it only
     * once every declared exact target in {@link #targetInternalNames()} (if any) has loaded under
     * a loader accepted by {@link #matchesExpectedLoader(ClassLoader)} and this method returns
     * {@code true}.</p>
     *
     * @param loader the defining loader passed to {@code transform} (may be {@code null} for the
     *     bootstrap loader)
     * @return {@code true} when all prefix work for {@code loader} is complete
     */
    default boolean isPrefixWorkComplete(final ClassLoader loader) {
        return false;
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
        return of(delegate, targetInternalNames, Set.of(), null);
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
        return of(delegate, targetInternalNames, Set.of(), expectedLoader);
    }

    /**
     * Wraps {@code delegate} with explicit target internal names and package prefixes if it does
     * not already implement {@link TargetedClassFileTransformer}.
     *
     * @param delegate the underlying transformer
     * @param targetInternalNames set of slash-separated internal class names (may be empty or
     *     {@code null})
     * @param targetPackagePrefixes set of slash-terminated internal package prefixes (may be empty
     *     or {@code null})
     * @return {@code delegate} if it already implements {@link TargetedClassFileTransformer} or if
     *     both target sets are empty; otherwise a lightweight wrapper
     */
    static ClassFileTransformer of(
            final ClassFileTransformer delegate,
            final Set<String> targetInternalNames,
            final Set<String> targetPackagePrefixes) {
        return of(delegate, targetInternalNames, targetPackagePrefixes, null);
    }

    /**
     * Wraps {@code delegate} with explicit target internal names, package prefixes, and an optional
     * expected loader predicate if it does not already implement
     * {@link TargetedClassFileTransformer}.
     *
     * @param delegate the underlying transformer
     * @param targetInternalNames set of slash-separated internal class names (may be empty or
     *     {@code null})
     * @param targetPackagePrefixes set of slash-terminated internal package prefixes (may be empty
     *     or {@code null})
     * @param expectedLoader optional loader predicate for load-time auto-deregistration, or
     *     {@code null} to match any loader
     * @return {@code delegate} if it already implements {@link TargetedClassFileTransformer} or if
     *     both target sets are empty; otherwise a lightweight wrapper
     */
    static ClassFileTransformer of(
            final ClassFileTransformer delegate,
            final Set<String> targetInternalNames,
            final Set<String> targetPackagePrefixes,
            final Predicate<ClassLoader> expectedLoader) {
        Objects.requireNonNull(delegate, "delegate");
        final boolean hasTargets = targetInternalNames != null && !targetInternalNames.isEmpty();
        final boolean hasPrefixes = targetPackagePrefixes != null && !targetPackagePrefixes.isEmpty();
        if (delegate instanceof TargetedClassFileTransformer || (!hasTargets && !hasPrefixes)) {
            return delegate;
        }
        final Set<String> targets = hasTargets ? Set.copyOf(targetInternalNames) : Set.of();
        final Set<String> prefixes = hasPrefixes ? Set.copyOf(targetPackagePrefixes) : Set.of();
        return new TargetedWrapper(delegate, targets, prefixes, expectedLoader);
    }

    /** Lightweight delegating wrapper carrying exact target names and package prefixes without reflective proxies. */
    final class TargetedWrapper implements TargetedClassFileTransformer {
        private final ClassFileTransformer delegate;
        private final Set<String> targets;
        private final Set<String> prefixes;
        private final Predicate<ClassLoader> expectedLoader;

        private TargetedWrapper(
                final ClassFileTransformer delegate,
                final Set<String> targets,
                final Set<String> prefixes,
                final Predicate<ClassLoader> expectedLoader) {
            this.delegate = delegate;
            this.targets = targets;
            this.prefixes = prefixes;
            this.expectedLoader = expectedLoader;
        }

        @Override
        public Set<String> targetInternalNames() {
            return targets;
        }

        @Override
        public Set<String> targetPackagePrefixes() {
            return prefixes;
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
