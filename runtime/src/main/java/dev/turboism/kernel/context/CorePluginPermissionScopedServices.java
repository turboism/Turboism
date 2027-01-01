package dev.turboism.kernel.context;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.performance.RuntimePerformanceProbeService;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.permissions.ServiceGateInstaller;
import dev.turboism.sdk.cubism.worktime.ProjectWorkTimeService;
import dev.turboism.sdk.cubism.worktime.ProjectWorkTimeSnapshot;
import dev.turboism.sdk.performance.PerformanceProbeService;
import dev.turboism.sdk.performance.PerformanceSnapshot;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.Registration;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Permission-scoped views of runtime-shared services for one plugin context.
 *
 * <p>A plugin never receives the runtime's shared baseline service directly: every accessor here
 * wraps it behind {@link ServiceGateInstaller} using that plugin's {@link PermissionChecker} and
 * binds its lifecycle to the plugin's {@link DisposableScope}. The wrappers are built lazily
 * because plugins resolve them through {@link dev.turboism.sdk.plugin.PluginServiceDirectory}
 * slots, not through the context's eager construction path.</p>
 */
final class CorePluginPermissionScopedServices {

    private CorePluginPermissionScopedServices() {}

    /**
     * Binds the shared performance probe to one plugin's permission scope, creating a plugin-owned
     * probe when the runtime published no shared baseline.
     *
     * @param dependencies the plugin's production dependencies
     * @return the permission-checked probe bound to this plugin generation
     */
    static PerformanceProbeService performanceProbe(final CorePluginContext.Dependencies dependencies) {
        final PerformanceProbeService shared = dependencies
                .eventBroker()
                .observationBaseline(PerformanceProbeService.class)
                .get();
        final PermissionChecker permissionChecker = PermissionChecker.from(dependencies.permissions());
        final RuntimePerformanceProbeService owned = shared == null
                ? new RuntimePerformanceProbeService(
                        dependencies.descriptor().id(), permissionChecker, dependencies.clock())
                : null;
        final ScopedPerformanceProbe scoped =
                ScopedPerformanceProbe.bind(shared == null ? owned : shared, dependencies.disposableScope(), owned);
        return ServiceGateInstaller.install(
                PerformanceProbeService.class,
                scoped,
                permissionChecker,
                null,
                null,
                ServiceGateInstaller.rowsFor(PerformanceProbeService.class));
    }

    /**
     * Binds the runtime-shared work-time tracker to one plugin's permission scope.
     *
     * @param dependencies the plugin's production dependencies
     * @return the permission-checked tracker, or an unavailable service when the runtime published
     *     no shared tracker
     */
    static ProjectWorkTimeService projectWorkTime(final CorePluginContext.Dependencies dependencies) {
        final ProjectWorkTimeService shared = dependencies
                .eventBroker()
                .observationBaseline(ProjectWorkTimeService.class)
                .get();
        if (shared == null) {
            return ProjectWorkTimeService.unavailable();
        }
        final PermissionChecker permissionChecker = PermissionChecker.from(dependencies.permissions());
        final AtomicBoolean closed = new AtomicBoolean();
        try {
            dependencies.disposableScope().register(() -> closed.set(true));
        } catch (RuntimeException | Error failure) {
            closed.set(true);
            throw failure;
        }
        final ProjectWorkTimeService scoped = new ProjectWorkTimeService() {
            @Override
            public boolean isAvailable() {
                return !closed.get() && shared.isAvailable();
            }

            @Override
            public ProjectWorkTimeSnapshot snapshot() {
                if (closed.get()) {
                    throw new IllegalStateException("Project work-time scope is closed");
                }
                return shared.snapshot();
            }
        };
        return ServiceGateInstaller.install(
                ProjectWorkTimeService.class,
                scoped,
                permissionChecker,
                null,
                null,
                ServiceGateInstaller.rowsFor(ProjectWorkTimeService.class));
    }

    /**
     * Scope-bound lifecycle adapter over a {@link PerformanceProbeService} delegate. Permission
     * enforcement is handled externally by {@link ServiceGateInstaller}.
     */
    private static final class ScopedPerformanceProbe implements PerformanceProbeService, AutoCloseable {

        private final PerformanceProbeService delegate;
        private final AutoCloseable ownedDelegate;
        private final Object lifecycle = new Object();
        private final List<OwnedRegistration> registrations = new ArrayList<>();
        private volatile boolean closed;
        private boolean delegateClosed;

        private ScopedPerformanceProbe(final PerformanceProbeService delegate, final AutoCloseable ownedDelegate) {
            this.delegate = Objects.requireNonNull(delegate, "delegate");
            this.ownedDelegate = ownedDelegate;
        }

        static ScopedPerformanceProbe bind(
                final PerformanceProbeService delegate,
                final DisposableScope scope,
                final AutoCloseable ownedDelegate) {
            Objects.requireNonNull(scope, "scope");
            final ScopedPerformanceProbe service = new ScopedPerformanceProbe(delegate, ownedDelegate);
            try {
                scope.register(service);
                return service;
            } catch (RuntimeException | Error failure) {
                // @containment-exempt: closes service before rethrowing with fatal error prioritized
                Throwable toThrow = failure;
                try {
                    service.close();
                } catch (RuntimeException | Error cleanup) {
                    // @containment-exempt: cleanup failure merged, prioritizing fatal error
                    toThrow = FatalErrors.mergeForCleanup(toThrow, cleanup);
                }
                throw FatalErrors.propagate(toThrow);
            }
        }

        @Override
        public boolean isAvailable() {
            return delegate.isAvailable();
        }

        @Override
        public PerformanceSnapshot snapshot() {
            requireOpen();
            return delegate.snapshot();
        }

        @Override
        public Registration sample(final Duration interval, final Consumer<PerformanceSnapshot> consumer) {
            Objects.requireNonNull(interval, "interval");
            final OwnedRegistration registration = new OwnedRegistration(Objects.requireNonNull(consumer, "consumer"));
            synchronized (lifecycle) {
                requireOpen();
                registrations.add(registration);
            }
            try {
                registration.bind(Objects.requireNonNull(
                        delegate.sample(interval, registration::deliver), "sampling registration"));
                requireOpen();
                return registration;
            } catch (RuntimeException | Error failure) {
                // @containment-exempt: closes registration before rethrowing with fatal error prioritized
                Throwable toThrow = failure;
                try {
                    registration.close();
                } catch (RuntimeException | Error cleanup) {
                    // @containment-exempt: cleanup failure merged, prioritizing fatal error
                    toThrow = FatalErrors.mergeForCleanup(toThrow, cleanup);
                }
                throw FatalErrors.propagate(toThrow);
            }
        }

        @Override
        public void close() {
            final List<OwnedRegistration> pending;
            synchronized (lifecycle) {
                closed = true;
                pending = List.copyOf(registrations);
            }
            Throwable failure = null;
            for (final OwnedRegistration registration : pending) {
                try {
                    registration.close();
                } catch (Throwable cleanup) {
                    FatalErrors.rethrowIfFatal(cleanup);
                    failure = append(failure, cleanup);
                }
            }
            synchronized (lifecycle) {
                if (ownedDelegate != null && !delegateClosed) {
                    try {
                        ownedDelegate.close();
                        delegateClosed = true;
                    } catch (Throwable cleanup) {
                        FatalErrors.rethrowIfFatal(cleanup);
                        failure = append(failure, cleanup);
                    }
                }
            }
            if (failure instanceof Error fatal) {
                throw fatal;
            }
            if (failure != null) {
                throw new IllegalStateException("Performance scope cleanup failed", failure);
            }
        }

        private void requireOpen() {
            if (closed) {
                throw new IllegalStateException("Plugin performance scope is closed");
            }
        }

        private static Throwable append(final Throwable first, final Throwable next) {
            if (first == null) {
                return next;
            }
            if (first == next) {
                return first;
            }
            if (next instanceof Error && !(first instanceof Error)) {
                next.addSuppressed(first);
                return next;
            }
            first.addSuppressed(next);
            return first;
        }

        private final class OwnedRegistration implements Registration {
            private Consumer<PerformanceSnapshot> consumer;
            private Registration handle;
            private boolean cancelled;

            private OwnedRegistration(final Consumer<PerformanceSnapshot> consumer) {
                this.consumer = consumer;
            }

            private void bind(final Registration value) {
                synchronized (this) {
                    if (!cancelled) {
                        handle = value;
                        return;
                    }
                }
                value.close();
            }

            private void deliver(final PerformanceSnapshot snapshot) {
                final Consumer<PerformanceSnapshot> admitted;
                synchronized (this) {
                    admitted = cancelled || closed ? null : consumer;
                }
                if (admitted != null) {
                    admitted.accept(snapshot);
                }
            }

            @Override
            public void close() {
                final Registration toClose;
                synchronized (this) {
                    if (cancelled) {
                        return;
                    }
                    cancelled = true;
                    consumer = null;
                    toClose = handle;
                    handle = null;
                }
                synchronized (lifecycle) {
                    registrations.remove(this);
                }
                if (toClose != null) {
                    toClose.close();
                }
            }
        }
    }
}
