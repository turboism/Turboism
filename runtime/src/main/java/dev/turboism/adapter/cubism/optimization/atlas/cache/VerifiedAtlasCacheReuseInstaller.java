package dev.turboism.adapter.cubism.optimization.atlas.cache;

import dev.turboism.adapter.cubism.optimization.PremainTransformerInstaller;
import java.lang.instrument.Instrumentation;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Premain-only admission and lifecycle for the atlas cache-reuse guard.
 *
 * <p>Declines installation when {@code CTextureAtlas} is already loaded and removes the
 * transformer on {@link Installation#close()}.</p>
 */
public final class VerifiedAtlasCacheReuseInstaller {

    private static final Set<String> TARGET_CLASS_NAMES = targetClassNames();
    private static final String DIAGNOSTIC_PREFIX = "ATLAS_CACHE_REUSE";

    private VerifiedAtlasCacheReuseInstaller() {}

    /** Lifecycle outcome of one installation attempt. */
    public enum Status {
        /** Installed. */
        INSTALLED,
        /** Target already loaded. */
        TARGET_ALREADY_LOADED,
        /** Install failed. */
        INSTALL_FAILED,
        /** Closed. */
        CLOSED
    }

    /** Handle for an installation attempt; closing it detaches an installed transformer. */
    public static final class Installation implements AutoCloseable {
        private final PremainTransformerInstaller.Handle<AtlasCacheReuseTransformer> handle;

        private Installation(final PremainTransformerInstaller.Handle<AtlasCacheReuseTransformer> handle) {
            this.handle = handle;
        }

        /**
         * Current lifecycle status; becomes {@link Status#CLOSED} after {@link #close()}.
         *
         * @return the status
         */
        public Status status() {
            return mapStatus(handle.status());
        }

        /**
         * Outcome of the transform itself, only meaningful once the target was defined.
         *
         * @return the transform outcome
         */
        public AtlasCacheReuseTransformer.Outcome transformOutcome() {
            final AtlasCacheReuseTransformer transformer = handle.transformer();
            return transformer == null ? AtlasCacheReuseTransformer.Outcome.NONE : transformer.outcome();
        }

        /**
         * Transformer diagnostic detail, or the empty string when none was installed.
         *
         * @return the diagnostic
         */
        public String diagnostic() {
            final AtlasCacheReuseTransformer transformer = handle.transformer();
            return transformer == null ? "" : transformer.diagnostic();
        }

        @Override
        public void close() {
            handle.close();
        }
    }

    /**
     * Installs the transformer for a JVM that is still starting.
     *
     * @param instrumentation premain instrumentation to register the transformer on
     * @param diagnostic receives one stable outcome code; exceptions are swallowed
     * @return installation handle distinguishing installed from declined
     */
    public static Installation install(final Instrumentation instrumentation, final Consumer<String> diagnostic) {
        return new Installation(PremainTransformerInstaller.install(
                instrumentation, TARGET_CLASS_NAMES, DIAGNOSTIC_PREFIX, AtlasCacheReuseTransformer::new, diagnostic));
    }

    private static Set<String> targetClassNames() {
        final Set<String> names = new HashSet<>();
        for (final AtlasCacheReuseTarget target : AtlasCacheReuseTarget.REVIEWED) {
            names.add(target.className());
        }
        return Set.copyOf(names);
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
