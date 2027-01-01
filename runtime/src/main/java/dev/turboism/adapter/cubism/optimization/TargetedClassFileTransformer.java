package dev.turboism.adapter.cubism.optimization;

import java.lang.instrument.ClassFileTransformer;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Compatibility subinterface of {@link dev.turboism.adapter.bytecode.TargetedClassFileTransformer}
 * retained for optimization transformers in {@code dev.turboism.adapter.cubism.optimization.*}.
 */
public interface TargetedClassFileTransformer extends dev.turboism.adapter.bytecode.TargetedClassFileTransformer {

    /**
     * Wraps {@code delegate} with an explicit set of target internal names if it does not already
     * implement {@link dev.turboism.adapter.bytecode.TargetedClassFileTransformer}.
     *
     * @param delegate the underlying transformer
     * @param targetInternalNames non-empty set of slash-separated internal class names
     * @return {@code delegate} if it already implements {@link dev.turboism.adapter.bytecode.TargetedClassFileTransformer}
     *     or if {@code targetInternalNames} is empty; otherwise a lightweight wrapper
     */
    static ClassFileTransformer of(final ClassFileTransformer delegate, final Set<String> targetInternalNames) {
        return dev.turboism.adapter.bytecode.TargetedClassFileTransformer.of(delegate, targetInternalNames);
    }

    /**
     * Wraps {@code delegate} with an explicit set of target internal names and an optional expected
     * loader predicate if it does not already implement
     * {@link dev.turboism.adapter.bytecode.TargetedClassFileTransformer}.
     *
     * @param delegate the underlying transformer
     * @param targetInternalNames non-empty set of slash-separated internal class names
     * @param expectedLoader optional loader predicate for load-time auto-deregistration, or
     *     {@code null} to match any loader
     * @return {@code delegate} if it already implements {@link dev.turboism.adapter.bytecode.TargetedClassFileTransformer}
     *     or if {@code targetInternalNames} is empty; otherwise a lightweight wrapper
     */
    static ClassFileTransformer of(
            final ClassFileTransformer delegate,
            final Set<String> targetInternalNames,
            final Predicate<ClassLoader> expectedLoader) {
        return dev.turboism.adapter.bytecode.TargetedClassFileTransformer.of(
                delegate, targetInternalNames, expectedLoader);
    }

    /**
     * Wraps {@code delegate} with explicit target internal names and package prefixes if it does
     * not already implement {@link dev.turboism.adapter.bytecode.TargetedClassFileTransformer}.
     *
     * @param delegate the underlying transformer
     * @param targetInternalNames set of slash-separated internal class names (may be empty or
     *     {@code null})
     * @param targetPackagePrefixes set of slash-terminated internal package prefixes (may be empty
     *     or {@code null})
     * @return {@code delegate} if it already implements {@link dev.turboism.adapter.bytecode.TargetedClassFileTransformer}
     *     or if both target sets are empty; otherwise a lightweight wrapper
     */
    static ClassFileTransformer of(
            final ClassFileTransformer delegate,
            final Set<String> targetInternalNames,
            final Set<String> targetPackagePrefixes) {
        return dev.turboism.adapter.bytecode.TargetedClassFileTransformer.of(
                delegate, targetInternalNames, targetPackagePrefixes);
    }

    /**
     * Wraps {@code delegate} with explicit target internal names, package prefixes, and an optional
     * expected loader predicate if it does not already implement
     * {@link dev.turboism.adapter.bytecode.TargetedClassFileTransformer}.
     *
     * @param delegate the underlying transformer
     * @param targetInternalNames set of slash-separated internal class names (may be empty or
     *     {@code null})
     * @param targetPackagePrefixes set of slash-terminated internal package prefixes (may be empty
     *     or {@code null})
     * @param expectedLoader optional loader predicate for load-time auto-deregistration, or
     *     {@code null} to match any loader
     * @return {@code delegate} if it already implements {@link dev.turboism.adapter.bytecode.TargetedClassFileTransformer}
     *     or if both target sets are empty; otherwise a lightweight wrapper
     */
    static ClassFileTransformer of(
            final ClassFileTransformer delegate,
            final Set<String> targetInternalNames,
            final Set<String> targetPackagePrefixes,
            final Predicate<ClassLoader> expectedLoader) {
        return dev.turboism.adapter.bytecode.TargetedClassFileTransformer.of(
                delegate, targetInternalNames, targetPackagePrefixes, expectedLoader);
    }
}
