package dev.turboism.adapter.cubism.optimization;

import dev.turboism.mapping.verification.ArtifactJarSession;
import java.io.IOException;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Unified event-driven transformer registration, {@link ArtifactJarSession} static verification,
 * and {@link BatchRetransform} lifecycle helper shared across {@code :runtime} installers.
 *
 * <p>All runtime installers register transformers through this class instead of calling
 * {@link Instrumentation#addTransformer(ClassFileTransformer, boolean)} directly so routing,
 * batching, and teardown semantics stay centralized without introducing a reverse dependency on
 * {@code :bootstrap}.</p>
 */
public final class RuntimeTransformerLifecycle {

    private RuntimeTransformerLifecycle() {}

    /**
     * Registers a load-time ({@code canRetransform = false}) transformer on {@code instrumentation}.
     *
     * @param instrumentation active instrumentation handle
     * @param transformer transformer to register (should implement {@link TargetedClassFileTransformer})
     * @param <T> transformer type
     * @return {@code transformer}
     */
    public static <T extends ClassFileTransformer> T register(
            final Instrumentation instrumentation, final T transformer) {
        return register(instrumentation, transformer, false);
    }

    /**
     * Registers {@code transformer} on {@code instrumentation}.
     *
     * @param instrumentation active instrumentation handle
     * @param transformer transformer to register (should implement {@link TargetedClassFileTransformer})
     * @param canRetransform whether the transformer participates in retransformation
     * @param <T> transformer type
     * @return {@code transformer}
     */
    public static <T extends ClassFileTransformer> T register(
            final Instrumentation instrumentation, final T transformer, final boolean canRetransform) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(transformer, "transformer");
        instrumentation.addTransformer(transformer, canRetransform);
        return transformer;
    }

    /**
     * Wraps {@code transformer} with explicit exact target internal names when it does not already
     * implement {@link TargetedClassFileTransformer} and registers the resulting transformer on
     * {@code instrumentation}.
     *
     * @param instrumentation active instrumentation handle
     * @param transformer transformer to register
     * @param canRetransform whether the transformer participates in retransformation
     * @param targetInternalNames exact slash-separated JVM internal class names
     * @return the actual transformer registered with {@code instrumentation} (pass this handle to
     *     {@link #unregister(Instrumentation, ClassFileTransformer)})
     */
    public static ClassFileTransformer registerTargeted(
            final Instrumentation instrumentation,
            final ClassFileTransformer transformer,
            final boolean canRetransform,
            final Set<String> targetInternalNames) {
        return registerTargeted(instrumentation, transformer, canRetransform, targetInternalNames, null);
    }

    /**
     * Wraps {@code transformer} with explicit exact target internal names and an optional expected
     * loader predicate when it does not already implement {@link TargetedClassFileTransformer},
     * then registers the resulting transformer on {@code instrumentation}.
     *
     * @param instrumentation active instrumentation handle
     * @param transformer transformer to register
     * @param canRetransform whether the transformer participates in retransformation
     * @param targetInternalNames exact slash-separated JVM internal class names
     * @param expectedLoader optional loader predicate for load-time auto-deregistration
     * @return the actual transformer registered with {@code instrumentation}
     */
    public static ClassFileTransformer registerTargeted(
            final Instrumentation instrumentation,
            final ClassFileTransformer transformer,
            final boolean canRetransform,
            final Set<String> targetInternalNames,
            final Predicate<ClassLoader> expectedLoader) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(transformer, "transformer");
        final ClassFileTransformer registration =
                TargetedClassFileTransformer.of(transformer, targetInternalNames, expectedLoader);
        instrumentation.addTransformer(registration, canRetransform);
        return registration;
    }

    /**
     * Removes {@code transformer} from {@code instrumentation}.
     *
     * @param instrumentation active instrumentation handle
     * @param transformer transformer previously returned by {@code register*}
     * @return {@code true} if the transformer was found and removed
     */
    public static boolean unregister(final Instrumentation instrumentation, final ClassFileTransformer transformer) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        if (transformer == null) {
            return false;
        }
        return instrumentation.removeTransformer(transformer);
    }

    /**
     * Defers {@code participant} into the active {@link BatchRetransform} weave batch, or runs it
     * inline when no weave batch is active on the calling thread.
     *
     * @param participant weave participant
     * @throws Exception when inline execution fails
     */
    public static void deferOrWeave(final BatchRetransform.Participant participant) throws Exception {
        BatchRetransform.deferOrWeave(participant);
    }

    /**
     * Restores {@code targets} via {@link BatchRetransform#restoreOrDefer}.
     *
     * @param instrumentation active instrumentation handle
     * @param targets classes to restore
     * @param onSuccess callback run after restoration succeeds
     * @param failureWrapper optional failure wrapper
     */
    public static void restoreOrDefer(
            final Instrumentation instrumentation,
            final Collection<Class<?>> targets,
            final Runnable onSuccess,
            final Function<Throwable, RuntimeException> failureWrapper) {
        BatchRetransform.restoreOrDefer(instrumentation, targets, onSuccess, failureWrapper);
    }

    /**
     * Restores {@code targets} best-effort via {@link BatchRetransform#restoreBestEffortOrDefer}.
     *
     * @param instrumentation active instrumentation handle
     * @param targets classes to restore
     */
    public static void restoreBestEffortOrDefer(
            final Instrumentation instrumentation, final Collection<Class<?>> targets) {
        BatchRetransform.restoreBestEffortOrDefer(instrumentation, targets);
    }

    /**
     * Checks whether a class entry exists in {@code hostArtifact} (reusing {@link ArtifactJarSession})
     * or as a resource on {@code loader} when no artifact path is supplied.
     *
     * @param hostArtifact optional Cubism JAR path
     * @param loader fallback host class loader when {@code hostArtifact} is {@code null}
     * @param internalName slash-separated JVM internal class name
     * @return {@code true} when the class entry exists
     * @throws IOException when reading {@code hostArtifact} fails
     */
    public static boolean staticTargetExists(
            final Path hostArtifact, final ClassLoader loader, final String internalName) throws IOException {
        Objects.requireNonNull(internalName, "internalName");
        final String entryName = internalName + ".class";
        if (hostArtifact != null) {
            try (ArtifactJarSession.JarHandle handle = ArtifactJarSession.openJar(hostArtifact)) {
                return handle.jar().getJarEntry(entryName) != null;
            }
        }
        return loader != null && loader.getResource(entryName) != null;
    }
}
