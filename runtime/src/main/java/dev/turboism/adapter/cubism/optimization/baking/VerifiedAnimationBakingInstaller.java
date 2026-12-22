package dev.turboism.adapter.cubism.optimization.baking;

import dev.turboism.adapter.cubism.optimization.PremainTransformerInstaller;
import java.lang.instrument.Instrumentation;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Premain-only admission and lifecycle for animation baking acceleration.
 *
 * <p>Declines installation when any reviewed animation-baking target class is already loaded in
 * the JVM, publishes the loader-neutral {@link AnimationBakingBridge} slots when installed, and
 * removes the transformer and clears retained state on {@link Installation#close()}.</p>
 */
public final class VerifiedAnimationBakingInstaller {

    private static final Set<String> TARGET_CLASS_NAMES = AnimationBakingTarget.allReviewedTargetClassNames();
    private static final String DIAGNOSTIC_PREFIX = "ANIMATION_BAKING";

    private VerifiedAnimationBakingInstaller() {}

    /** Lifecycle outcome of one premain installation attempt. */
    public enum Status {
        INSTALLED,
        TARGET_ALREADY_LOADED,
        INSTALL_FAILED,
        CLOSED
    }

    /** Handle for an installation attempt; closing it detaches the transformer and unpublishes bridge slots. */
    public static final class Installation implements AutoCloseable {
        private final PremainTransformerInstaller.Handle<AnimationBakingTransformer> handle;
        private final boolean publishedBridge;

        private Installation(
                final PremainTransformerInstaller.Handle<AnimationBakingTransformer> handle,
                final boolean publishedBridge) {
            this.handle = handle;
            this.publishedBridge = publishedBridge;
        }

        /** Current lifecycle status; becomes {@link Status#CLOSED} after {@link #close()}. */
        public Status status() {
            return mapStatus(handle.status());
        }

        /** Outcome of the transformer itself, only meaningful once a target class was defined. */
        public AnimationBakingTransformer.Outcome transformOutcome() {
            final AnimationBakingTransformer transformer = handle.transformer();
            return transformer == null ? AnimationBakingTransformer.Outcome.NONE : transformer.outcome();
        }

        /** Transformer diagnostic detail, or empty string when none was installed. */
        public String diagnostic() {
            final AnimationBakingTransformer transformer = handle.transformer();
            return transformer == null ? "" : transformer.diagnostic();
        }

        /** Number of classes transformed by this installation. */
        public int transformedClasses() {
            final AnimationBakingTransformer transformer = handle.transformer();
            return transformer == null ? 0 : transformer.transformedClasses();
        }

        /** Number of method sites rewritten by this installation. */
        public int transformedSites() {
            final AnimationBakingTransformer transformer = handle.transformer();
            return transformer == null ? 0 : transformer.transformedSites();
        }

        @Override
        public void close() {
            try {
                handle.close();
            } finally {
                if (publishedBridge) {
                    AnimationBakingBridge.unpublish();
                }
            }
        }
    }

    /**
     * Installs the animation baking transformer during JVM premain.
     *
     * @param instrumentation premain instrumentation to register the transformer on
     * @param diagnostic receives one stable outcome code; exceptions are swallowed
     * @return installation handle distinguishing installed from declined
     */
    public static Installation install(final Instrumentation instrumentation, final Consumer<String> diagnostic) {
        return install(instrumentation, TARGET_CLASS_NAMES, diagnostic);
    }

    /**
     * Package-private overload allowing tests to pass a custom target-class name set.
     *
     * @param instrumentation premain instrumentation
     * @param targetClassNames binary class names that must not already be loaded
     * @param diagnostic outcome callback
     * @return installation handle
     */
    static Installation install(
            final Instrumentation instrumentation,
            final Set<String> targetClassNames,
            final Consumer<String> diagnostic) {
        final PremainTransformerInstaller.Handle<AnimationBakingTransformer> handle =
                PremainTransformerInstaller.install(
                        instrumentation,
                        targetClassNames,
                        DIAGNOSTIC_PREFIX,
                        AnimationBakingTransformer::new,
                        diagnostic);
        final boolean installed = handle.status() == PremainTransformerInstaller.LifecycleStatus.INSTALLED;
        if (installed) {
            AnimationBakingBridge.publish(true);
        }
        return new Installation(handle, installed);
    }

    private static Status mapStatus(final PremainTransformerInstaller.LifecycleStatus status) {
        return switch (status) {
            case INSTALLED -> Status.INSTALLED;
            case TARGET_ALREADY_LOADED -> Status.TARGET_ALREADY_LOADED;
            case INSTALL_FAILED -> Status.INSTALL_FAILED;
            case CLOSED -> Status.CLOSED;
        };
    }
}
