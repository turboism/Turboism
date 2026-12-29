package dev.turboism.adapter.cubism.editor.host;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Thread-local nested scope helper for resolver-scoped editor call-site handle tables.
 *
 * <p>Reuses an already-active open handle table on the calling thread when the resolver matches,
 * otherwise opens a transient handle table for the duration of the callback and always restores
 * the previous scope or removes the {@link ThreadLocal} entry on exit.</p>
 *
 * @param <H> call-site handle table type
 */
public final class EditorCallSiteScope<H> {

    private record ActiveScope<H>(VerifiedMemberResolver resolver, H handles) {}

    @FunctionalInterface
    private interface UncheckedCloseable extends AutoCloseable {
        @Override
        void close();
    }

    private final ThreadLocal<ActiveScope<H>> activeScope = new ThreadLocal<>();
    private final Function<VerifiedMemberResolver, H> opener;
    private final Predicate<H> isClosed;
    private final Consumer<H> closer;

    /**
     * Creates a new thread-local scope manager for a handle table type.
     *
     * @param opener factory opening a new handle table for a resolver
     * @param isClosed predicate checking whether a handle table has been closed
     * @param closer callback closing a transient handle table when a scope ends
     */
    public EditorCallSiteScope(
            final Function<VerifiedMemberResolver, H> opener, final Predicate<H> isClosed, final Consumer<H> closer) {
        this.opener = Objects.requireNonNull(opener, "opener");
        this.isClosed = Objects.requireNonNull(isClosed, "isClosed");
        this.closer = Objects.requireNonNull(closer, "closer");
    }

    /**
     * Runs {@code action} with {@code handles} bound as the active scope for {@code resolver} on
     * the current thread, restoring any previous scope or removing the thread-local binding on
     * exit.
     *
     * @param resolver verified member resolver associated with {@code handles}
     * @param handles open handle table to expose on the current thread
     * @param action callback receiving {@code handles}
     * @param <T> callback result type
     * @return callback result
     */
    public <T> T runWithScope(final VerifiedMemberResolver resolver, final H handles, final Function<H, T> action) {
        Objects.requireNonNull(action, "action");
        final ActiveScope<H> previous = activeScope.get();
        activeScope.set(new ActiveScope<>(resolver, handles));
        try {
            return action.apply(handles);
        } finally {
            if (previous == null) {
                activeScope.remove();
            } else {
                activeScope.set(previous);
            }
        }
    }

    /**
     * Runs {@code action} against the active open handle table for {@code resolver} if one is
     * already scoped on the current thread, or opens and closes a transient handle table
     * otherwise.
     *
     * @param resolver verified member resolver
     * @param action callback receiving an open handle table
     * @param <T> callback result type
     * @return callback result
     */
    public <T> T withHandles(final VerifiedMemberResolver resolver, final Function<H, T> action) {
        Objects.requireNonNull(action, "action");
        final ActiveScope<H> active = activeScope.get();
        if (active != null && active.resolver() == resolver && !isClosed.test(active.handles())) {
            return action.apply(active.handles());
        }
        final H transientHandles = opener.apply(resolver);
        try (UncheckedCloseable ignored = () -> closer.accept(transientHandles)) {
            return runWithScope(resolver, transientHandles, action);
        }
    }
}
