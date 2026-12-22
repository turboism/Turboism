package dev.turboism.adapter.cubism.optimization.baking;

import dev.turboism.core.runtime.work.FatalErrors;
import java.io.InputStream;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Reference-validated retransformation installer and lifecycle handle for animation baking
 * acceleration.
 *
 * <p>Resolves and attests target classes for one version-specific {@link AnimationBakingTarget},
 * publishes the loader-neutral {@link AnimationBakingBridge} slots before registering a
 * retransform-capable {@link AnimationBakingTransformer}, verifies every rewritten class against
 * attested reference bytes, and restores original bytecode and unpublishes bridge slots on
 * {@link Installation#close()}.</p>
 */
public final class VerifiedAnimationBakingInstaller {

    private static final String DIAGNOSTIC_INSTALLED = "ANIMATION_BAKING_INSTALLED";
    private static final String DIAGNOSTIC_REFUSED = "ANIMATION_BAKING_REFUSED";
    private static final String DIAGNOSTIC_INSTALL_FAILED = "ANIMATION_BAKING_INSTALL_FAILED";

    private VerifiedAnimationBakingInstaller() {}

    /** Lifecycle outcome of one reference-validated installation attempt. */
    public enum Status {
        INSTALLED,
        REFUSED,
        INSTALL_FAILED,
        CLOSED
    }

    /** Handle for an installation attempt; closing it detaches, restores bytecode, and unpublishes bridge slots. */
    public static final class Installation implements AutoCloseable {
        private final Instrumentation instrumentation;
        private final AnimationBakingTransformer transformer;
        private final List<Class<?>> rewrittenClasses;
        private final boolean publishedBridge;
        private Status status;
        private boolean restored;

        private Installation(
                final Instrumentation instrumentation,
                final AnimationBakingTransformer transformer,
                final List<Class<?>> rewrittenClasses,
                final boolean publishedBridge,
                final Status status) {
            this.instrumentation = instrumentation;
            this.transformer = transformer;
            this.rewrittenClasses = List.copyOf(rewrittenClasses);
            this.publishedBridge = publishedBridge;
            this.status = status;
        }

        /** Current lifecycle status; becomes {@link Status#CLOSED} after {@link #close()}. */
        public synchronized Status status() {
            return status;
        }

        /** Outcome of the transformer itself. */
        public AnimationBakingTransformer.Outcome transformOutcome() {
            return transformer == null ? AnimationBakingTransformer.Outcome.NONE : transformer.outcome();
        }

        /** Transformer diagnostic detail, or empty string when none was installed. */
        public String diagnostic() {
            if (transformer == null) {
                return "";
            }
            final String failure = transformer.failure();
            return failure != null ? failure : transformer.diagnostic();
        }

        /** Number of classes transformed by this installation. */
        public int transformedClasses() {
            return transformer == null ? 0 : transformer.transformedClasses();
        }

        /** Number of method sites rewritten by this installation. */
        public int transformedSites() {
            return transformer == null ? 0 : transformer.transformedSites();
        }

        /** Whether every rewritten class was restored to its original definition on {@link #close()}. */
        public synchronized boolean restored() {
            return restored;
        }

        @Override
        public synchronized void close() {
            if (status == Status.CLOSED) {
                return;
            }
            boolean removed = true;
            if (instrumentation != null && transformer != null && status == Status.INSTALLED) {
                removed = instrumentation.removeTransformer(transformer);
                if (!rewrittenClasses.isEmpty()) {
                    try {
                        instrumentation.retransformClasses(rewrittenClasses.toArray(Class<?>[]::new));
                        restored = removed;
                    } catch (final Throwable failure) {
                        FatalErrors.rethrowIfFatal(failure);
                        restored = false;
                    }
                } else {
                    restored = removed;
                }
            }
            if (publishedBridge) {
                AnimationBakingBridge.unpublish();
            }
            status = Status.CLOSED;
        }
    }

    /**
     * Installs the reference-validated animation baking transformer by reading reference bytes
     * from the located host artifact JAR.
     *
     * @param instrumentation JVM instrumentation supporting class retransformation
     * @param loader host class loader defining the target classes
     * @param artifact located host artifact JAR path
     * @param target resolved version-specific animation baking target
     * @param diagnostic receives one stable outcome code; exceptions are swallowed
     * @return installation handle distinguishing installed from refused or failed
     */
    public static Installation install(
            final Instrumentation instrumentation,
            final ClassLoader loader,
            final Path artifact,
            final AnimationBakingTarget target,
            final Consumer<String> diagnostic) {
        if (instrumentation == null || loader == null || artifact == null || target == null) {
            notifyDiagnostic(diagnostic, DIAGNOSTIC_REFUSED);
            return new Installation(null, null, List.of(), false, Status.REFUSED);
        }
        try (JarFile jar = new JarFile(artifact.toFile())) {
            final Map<String, byte[]> references = new LinkedHashMap<>();
            for (final String owner : target.targetOwners()) {
                final JarEntry entry = jar.getJarEntry(owner + ".class");
                if (entry == null) {
                    notifyDiagnostic(diagnostic, DIAGNOSTIC_INSTALL_FAILED);
                    return new Installation(instrumentation, null, List.of(), false, Status.INSTALL_FAILED);
                }
                try (InputStream in = jar.getInputStream(entry)) {
                    references.put(owner, in.readAllBytes());
                }
            }
            return install(instrumentation, loader, artifact, references, target, diagnostic);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            notifyDiagnostic(diagnostic, DIAGNOSTIC_INSTALL_FAILED);
            return new Installation(instrumentation, null, List.of(), false, Status.INSTALL_FAILED);
        }
    }

    /**
     * Installs the reference-validated animation baking transformer using attested reference bytes.
     *
     * @param instrumentation JVM instrumentation supporting class retransformation
     * @param loader host class loader defining the target classes
     * @param artifact located host artifact JAR path
     * @param references unmodified reference class bytes keyed by internal class name
     * @param target resolved version-specific animation baking target
     * @param diagnostic receives one stable outcome code; exceptions are swallowed
     * @return installation handle distinguishing installed from refused or failed
     */
    public static Installation install(
            final Instrumentation instrumentation,
            final ClassLoader loader,
            final Path artifact,
            final Map<String, byte[]> references,
            final AnimationBakingTarget target,
            final Consumer<String> diagnostic) {
        if (instrumentation == null
                || loader == null
                || artifact == null
                || references == null
                || target == null
                || !instrumentation.isRetransformClassesSupported()) {
            notifyDiagnostic(diagnostic, DIAGNOSTIC_REFUSED);
            return new Installation(null, null, List.of(), false, Status.REFUSED);
        }

        final AnimationBakingTransformer transformer =
                new AnimationBakingTransformer(loader, artifact, references, target);
        final List<Class<?>> rewrittenClasses = new ArrayList<>();
        final List<String> rewrittenOwners = new ArrayList<>();
        boolean bridgePublished = false;
        boolean transformerAdded = false;
        try {
            for (final String owner : target.targetOwners()) {
                if (transformer.expectedMatchesFor(owner) <= 0) {
                    continue;
                }
                final Class<?> loaded = Class.forName(owner.replace('/', '.'), false, loader);
                if (!instrumentation.isModifiableClass(loaded)) {
                    notifyDiagnostic(diagnostic, DIAGNOSTIC_INSTALL_FAILED);
                    return new Installation(instrumentation, transformer, List.of(), false, Status.INSTALL_FAILED);
                }
                rewrittenClasses.add(loaded);
                rewrittenOwners.add(owner);
            }
            if (rewrittenClasses.isEmpty()) {
                notifyDiagnostic(diagnostic, DIAGNOSTIC_REFUSED);
                return new Installation(instrumentation, transformer, List.of(), false, Status.REFUSED);
            }

            AnimationBakingBridge.publish(true);
            bridgePublished = true;
            instrumentation.addTransformer(transformer, true);
            transformerAdded = true;
            instrumentation.retransformClasses(rewrittenClasses.toArray(Class<?>[]::new));

            if (transformer.failure() != null || !allMatched(transformer, rewrittenOwners)) {
                rollback(instrumentation, transformer, rewrittenClasses, transformerAdded, bridgePublished);
                notifyDiagnostic(diagnostic, DIAGNOSTIC_INSTALL_FAILED);
                return new Installation(instrumentation, transformer, List.of(), false, Status.INSTALL_FAILED);
            }
            notifyDiagnostic(diagnostic, DIAGNOSTIC_INSTALLED);
            return new Installation(instrumentation, transformer, rewrittenClasses, true, Status.INSTALLED);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            rollback(instrumentation, transformer, rewrittenClasses, transformerAdded, bridgePublished);
            notifyDiagnostic(diagnostic, DIAGNOSTIC_INSTALL_FAILED);
            return new Installation(instrumentation, transformer, List.of(), false, Status.INSTALL_FAILED);
        }
    }

    private static boolean allMatched(
            final AnimationBakingTransformer transformer, final List<String> rewrittenOwners) {
        for (final String owner : rewrittenOwners) {
            if (transformer.matchesFor(owner) != transformer.expectedMatchesFor(owner)) {
                return false;
            }
        }
        return transformer.transformedSites() > 0;
    }

    private static void rollback(
            final Instrumentation instrumentation,
            final AnimationBakingTransformer transformer,
            final List<Class<?>> rewrittenClasses,
            final boolean transformerAdded,
            final boolean bridgePublished) {
        try {
            if (transformerAdded) {
                instrumentation.removeTransformer(transformer);
                if (!rewrittenClasses.isEmpty()) {
                    instrumentation.retransformClasses(rewrittenClasses.toArray(Class<?>[]::new));
                }
            }
        } catch (final Throwable suppressed) {
            FatalErrors.rethrowIfFatal(suppressed);
        } finally {
            if (bridgePublished) {
                AnimationBakingBridge.unpublish();
            }
        }
    }

    private static void notifyDiagnostic(final Consumer<String> diagnostic, final String code) {
        if (diagnostic == null) {
            return;
        }
        try {
            diagnostic.accept(Objects.requireNonNull(code, "code"));
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }
}
