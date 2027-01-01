package dev.turboism.mapping.verification.resolver;

import dev.turboism.core.runtime.work.FatalErrors;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * Lifecycle container for prebound host handles ({@link VerifiedMethodCallSite},
 * {@link VerifiedConstructorCallSite}, {@link VerifiedFieldHandle}, {@link VerifiedClassCheck},
 * or nested {@link AutoCloseable} tables).
 *
 * <p>Handles are tracked in registration order and closed in reverse order when the bundle is
 * closed or when construction fails midway, ensuring deterministic release of host classloader
 * references without process-global caches.</p>
 */
public final class VerifiedCallSiteBundle implements AutoCloseable {

    private final VerifiedMemberResolver resolver;
    private final List<AutoCloseable> handles = new ArrayList<>();
    private boolean closed;

    /** Creates an empty lifecycle container for manually registered {@link AutoCloseable} handles. */
    public VerifiedCallSiteBundle() {
        this.resolver = null;
    }

    /**
     * Creates a lifecycle container bound to {@code resolver} for convenience binding and tracking.
     *
     * @param resolver the verified resolver whose handles this bundle tracks
     */
    public VerifiedCallSiteBundle(final VerifiedMemberResolver resolver) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
    }

    /**
     * Creates an empty lifecycle container for manually registered {@link AutoCloseable} handles
     * without retaining a strong reference to a {@link VerifiedMemberResolver}.
     *
     * @return a new empty lifecycle container
     */
    public static VerifiedCallSiteBundle empty() {
        return new VerifiedCallSiteBundle();
    }

    /**
     * Builds a prebound table using a fresh bundle, closing any already-bound handles in reverse
     * order if {@code factory} throws before completing.
     *
     * @param resolver the verified resolver to bind against
     * @param factory table construction callback receiving the bundle
     * @param <T> constructed table type
     * @return the constructed table
     */
    public static <T> T build(
            final VerifiedMemberResolver resolver, final Function<VerifiedCallSiteBundle, T> factory) {
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(factory, "factory");
        final VerifiedCallSiteBundle bundle = new VerifiedCallSiteBundle(resolver);
        try {
            return factory.apply(bundle);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            bundle.closeOnFailure(failure);
            throw failure;
        }
    }

    /**
     * Registers an already-opened handle so it will be closed in reverse order with this bundle.
     *
     * @param handle handle to register
     * @param <T> handle type
     * @return the same {@code handle}
     * @throws IllegalStateException if this bundle has already been closed
     */
    public synchronized <T extends AutoCloseable> T register(final T handle) {
        Objects.requireNonNull(handle, "handle");
        if (closed) {
            throw new IllegalStateException("Verified call-site bundle is closed.");
        }
        handles.add(handle);
        return handle;
    }

    /**
     * Binds and tracks a verified instance method call site.
     *
     * @param alias verified selector alias
     * @return prebound instance method call site
     */
    public VerifiedMethodCallSite bind(final String alias) {
        return register(requireResolver().bind(alias));
    }

    /**
     * Binds and tracks a verified static method call site.
     *
     * @param alias verified selector alias
     * @return prebound static method call site
     */
    public VerifiedMethodCallSite bindStatic(final String alias) {
        return register(requireResolver().bindStatic(alias));
    }

    /**
     * Binds and tracks a verified readable instance field handle.
     *
     * @param alias verified selector alias
     * @return prebound readable instance field handle
     */
    public VerifiedFieldHandle bindField(final String alias) {
        return register(requireResolver().bindField(alias));
    }

    /**
     * Binds and tracks a verified writable instance field handle.
     *
     * @param alias verified selector alias
     * @return prebound writable instance field handle
     */
    public VerifiedFieldHandle bindWritableField(final String alias) {
        return register(requireResolver().bindWritableField(alias));
    }

    /**
     * Binds and tracks a verified static field handle.
     *
     * @param alias verified selector alias
     * @return prebound static field handle
     */
    public VerifiedFieldHandle bindStaticField(final String alias) {
        return register(requireResolver().bindStaticField(alias));
    }

    /**
     * Binds and tracks a verified class check handle.
     *
     * @param alias verified selector alias
     * @return prebound class check handle
     */
    public VerifiedClassCheck bindClass(final String alias) {
        return register(requireResolver().bindClass(alias));
    }

    /**
     * Binds and tracks a verified constructor call site.
     *
     * @param alias verified selector alias
     * @return prebound constructor call site
     */
    public VerifiedConstructorCallSite bindConstructor(final String alias) {
        return register(requireResolver().bindConstructor(alias));
    }

    /**
     * Binds and tracks an instance method call site when {@code alias} resolves as an instance
     * method, or returns {@code null}.
     *
     * @param alias verified selector alias
     * @return prebound instance method call site, or {@code null} when unavailable
     */
    public VerifiedMethodCallSite bindOptional(final String alias) {
        final VerifiedMemberResolver target = requireResolver();
        if (!target.hasAlias(alias)) {
            return null;
        }
        try {
            return register(target.bind(alias));
        } catch (final VerifiedAccessException | TypeNotPresentException | LinkageError unavailable) {
            return null;
        }
    }

    /**
     * Binds and tracks a static method call site when {@code alias} resolves as a static method,
     * or returns {@code null}.
     *
     * @param alias verified selector alias
     * @return prebound static method call site, or {@code null} when unavailable
     */
    public VerifiedMethodCallSite bindStaticOptional(final String alias) {
        final VerifiedMemberResolver target = requireResolver();
        if (!target.hasAlias(alias)) {
            return null;
        }
        try {
            return register(target.bindStatic(alias));
        } catch (final VerifiedAccessException | TypeNotPresentException | LinkageError unavailable) {
            return null;
        }
    }

    /**
     * Binds and tracks an instance field handle when {@code alias} resolves as an instance field,
     * or returns {@code null}.
     *
     * @param alias verified selector alias
     * @return prebound instance field handle, or {@code null} when unavailable
     */
    public VerifiedFieldHandle bindFieldOptional(final String alias) {
        final VerifiedMemberResolver target = requireResolver();
        if (!target.hasAlias(alias)) {
            return null;
        }
        try {
            return register(target.bindField(alias));
        } catch (final VerifiedAccessException | TypeNotPresentException | LinkageError unavailable) {
            return null;
        }
    }

    /**
     * Binds and tracks a writable instance field handle when {@code alias} resolves as a writable
     * instance field, or returns {@code null}.
     *
     * @param alias verified selector alias
     * @return prebound writable instance field handle, or {@code null} when unavailable
     */
    public VerifiedFieldHandle bindWritableFieldOptional(final String alias) {
        final VerifiedMemberResolver target = requireResolver();
        if (!target.hasAlias(alias)) {
            return null;
        }
        try {
            return register(target.bindWritableField(alias));
        } catch (final VerifiedAccessException | TypeNotPresentException | LinkageError unavailable) {
            return null;
        }
    }

    /**
     * Binds and tracks a static field handle when {@code alias} resolves as a static field, or
     * returns {@code null}.
     *
     * @param alias verified selector alias
     * @return prebound static field handle, or {@code null} when unavailable
     */
    public VerifiedFieldHandle bindStaticFieldOptional(final String alias) {
        final VerifiedMemberResolver target = requireResolver();
        if (!target.hasAlias(alias)) {
            return null;
        }
        try {
            return register(target.bindStaticField(alias));
        } catch (final VerifiedAccessException | TypeNotPresentException | LinkageError unavailable) {
            return null;
        }
    }

    /**
     * Binds and tracks a class check handle when {@code alias} resolves as a class selector, or
     * returns {@code null}.
     *
     * @param alias verified selector alias
     * @return prebound class check handle, or {@code null} when unavailable
     */
    public VerifiedClassCheck bindClassOptional(final String alias) {
        final VerifiedMemberResolver target = requireResolver();
        if (!target.hasAlias(alias)) {
            return null;
        }
        try {
            return register(target.bindClass(alias));
        } catch (final VerifiedAccessException | TypeNotPresentException | LinkageError unavailable) {
            return null;
        }
    }

    /**
     * Binds and tracks a constructor call site when {@code alias} resolves as a constructor, or
     * returns {@code null}.
     *
     * @param alias verified selector alias
     * @return prebound constructor call site, or {@code null} when unavailable
     */
    public VerifiedConstructorCallSite bindConstructorOptional(final String alias) {
        final VerifiedMemberResolver target = requireResolver();
        if (!target.hasAlias(alias)) {
            return null;
        }
        try {
            return register(target.bindConstructor(alias));
        } catch (final VerifiedAccessException | TypeNotPresentException | LinkageError unavailable) {
            return null;
        }
    }

    /** @return whether this bundle has been closed */
    public synchronized boolean isClosed() {
        return closed;
    }

    /** @return number of currently tracked handles (0 after close) */
    public synchronized int size() {
        return handles.size();
    }

    /**
     * Closes all registered handles in reverse order after a construction failure, attaching any
     * non-fatal close failures as suppressed exceptions on {@code primaryFailure}.
     *
     * @param primaryFailure the failure that triggered rollback
     */
    public void closeOnFailure(final Throwable primaryFailure) {
        Objects.requireNonNull(primaryFailure, "primaryFailure");
        final List<AutoCloseable> snapshot = drainForClose();
        closeReverse(snapshot, primaryFailure);
    }

    @Override
    public void close() {
        final List<AutoCloseable> snapshot = drainForClose();
        closeReverse(snapshot, null);
    }

    private synchronized VerifiedMemberResolver requireResolver() {
        if (closed) {
            throw new IllegalStateException("Verified call-site bundle is closed.");
        }
        if (resolver == null) {
            throw new IllegalStateException("Verified call-site bundle has no bound resolver.");
        }
        return resolver;
    }

    private synchronized List<AutoCloseable> drainForClose() {
        if (closed) {
            return List.of();
        }
        closed = true;
        final List<AutoCloseable> snapshot = new ArrayList<>(handles);
        handles.clear();
        return snapshot;
    }

    private static void closeReverse(final List<AutoCloseable> snapshot, final Throwable primaryFailure) {
        Throwable failure = primaryFailure;
        for (int index = snapshot.size() - 1; index >= 0; index--) {
            final AutoCloseable handle = snapshot.get(index);
            if (handle == null) {
                continue;
            }
            try {
                handle.close();
            } catch (final Throwable closeFailure) {
                FatalErrors.rethrowIfFatal(closeFailure);
                if (failure == null) {
                    failure = closeFailure;
                } else if (failure != closeFailure) {
                    failure.addSuppressed(closeFailure);
                }
            }
        }
        if (primaryFailure == null && failure != null) {
            if (failure instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new IllegalStateException("Failed to close verified call-site bundle.", failure);
        }
    }
}
