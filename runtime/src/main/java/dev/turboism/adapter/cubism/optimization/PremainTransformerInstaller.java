package dev.turboism.adapter.cubism.optimization;

import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Shared premain-only installation lifecycle helper for verified bytecode transformers.
 *
 * <p>Declines installation when any target class is already loaded or loaded-class enumeration
 * fails, and detaches the registered transformer safely on {@link Handle#close()}.</p>
 */
public final class PremainTransformerInstaller {

    private static final String SUFFIX_ALREADY_LOADED = "_TARGET_ALREADY_LOADED";
    private static final String SUFFIX_INSTALLED = "_INSTALLED";
    private static final String SUFFIX_INSTALL_FAILED = "_INSTALL_FAILED";

    private PremainTransformerInstaller() {}

    /** Lifecycle outcome shared by premain-only transformer installations. */
    public enum LifecycleStatus {
        INSTALLED,
        TARGET_ALREADY_LOADED,
        INSTALL_FAILED,
        CLOSED
    }

    /**
     * Registers a premain transformer only when none of {@code targetClassNames} are loaded.
     *
     * @param instrumentation active JVM instrumentation
     * @param targetClassNames fully qualified binary names of target host classes
     * @param diagnosticPrefix prefix for diagnostic outcome codes
     * @param transformerFactory factory creating the transformer when admission succeeds
     * @param diagnostic callback receiving one outcome code
     * @param <T> transformer type
     * @return lifecycle handle owning the registered transformer
     */
    public static <T extends ClassFileTransformer> Handle<T> install(
            final Instrumentation instrumentation,
            final Set<String> targetClassNames,
            final String diagnosticPrefix,
            final Supplier<T> transformerFactory,
            final Consumer<String> diagnostic) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(targetClassNames, "targetClassNames");
        Objects.requireNonNull(diagnosticPrefix, "diagnosticPrefix");
        Objects.requireNonNull(transformerFactory, "transformerFactory");
        Objects.requireNonNull(diagnostic, "diagnostic");

        if (anyTargetLoaded(instrumentation, targetClassNames)) {
            FatalErrors.reportSafely(diagnostic, diagnosticPrefix + SUFFIX_ALREADY_LOADED);
            return new Handle<>(LifecycleStatus.TARGET_ALREADY_LOADED, null, null);
        }

        final T transformer = transformerFactory.get();
        try {
            instrumentation.addTransformer(transformer, false);
            FatalErrors.reportSafely(diagnostic, diagnosticPrefix + SUFFIX_INSTALLED);
            return new Handle<>(LifecycleStatus.INSTALLED, instrumentation, transformer);
        } catch (final RuntimeException failure) {
            FatalErrors.reportSafely(diagnostic, diagnosticPrefix + SUFFIX_INSTALL_FAILED);
            return new Handle<>(LifecycleStatus.INSTALL_FAILED, null, null);
        }
    }

    private static boolean anyTargetLoaded(final Instrumentation instrumentation, final Set<String> targetClassNames) {
        try {
            for (final Class<?> loaded : instrumentation.getAllLoadedClasses()) {
                if (targetClassNames.contains(loaded.getName())) {
                    return true;
                }
            }
            return false;
        } catch (final RuntimeException uncertain) {
            return true;
        }
    }

    /**
     * Thread-safe installation handle managing transformer detachment and lifecycle transitions.
     *
     * @param <T> transformer type
     */
    public static final class Handle<T extends ClassFileTransformer> implements AutoCloseable {
        private final Instrumentation instrumentation;
        private final T transformer;
        private final AtomicReference<LifecycleStatus> current;

        private Handle(final LifecycleStatus initial, final Instrumentation instrumentation, final T transformer) {
            this.instrumentation = instrumentation;
            this.transformer = transformer;
            this.current = new AtomicReference<>(initial);
        }

        /** Returns the current lifecycle status. */
        public LifecycleStatus status() {
            return current.get();
        }

        /** Returns the installed transformer, or {@code null} when installation was declined. */
        public T transformer() {
            return transformer;
        }

        @Override
        public void close() {
            final LifecycleStatus previous = current.getAndSet(LifecycleStatus.CLOSED);
            if (previous != LifecycleStatus.INSTALLED || instrumentation == null || transformer == null) {
                return;
            }
            try {
                instrumentation.removeTransformer(transformer);
            } catch (final RuntimeException ignored) {
                // Removal is best effort during JVM shutdown.
            }
        }
    }
}
