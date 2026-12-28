package dev.turboism.adapter.cubism.editor.ow;

import dev.turboism.core.reflect.HostHandleBinder;
import java.lang.reflect.InvocationTargetException;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.WeakHashMap;

/**
 * Package-private {@code OWViewer} bridge facade delegating host member lookup and caching to
 * {@link HostHandleBinder}.
 */
final class OwViewerMemberCache {

    private static final Map<HostHandleBinder.BoundMember, HostMember> WRAPPERS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<List<HostHandleBinder.BoundMember>, List<HostMember>> LIST_WRAPPERS =
            Collections.synchronizedMap(new WeakHashMap<>());

    private OwViewerMemberCache() {}

    private static HostMember wrap(final HostHandleBinder.BoundMember delegate) {
        return WRAPPERS.computeIfAbsent(delegate, HostMember::new);
    }

    /** Search order used when a bridge addresses a host member by name instead of an exact signature. */
    enum Match {

        /** Public members in {@code getMethods()} order; a {@code null} argument matches reference parameters only. */
        PUBLIC(HostHandleBinder.Match.PUBLIC),

        /** Declared members walking superclasses; a {@code null} argument matches reference parameters only. */
        DECLARED(HostHandleBinder.Match.DECLARED),

        /** Declared members walking superclasses; a {@code null} argument matches any parameter. */
        LENIENT(HostHandleBinder.Match.LENIENT);

        private final HostHandleBinder.Match delegate;

        Match(final HostHandleBinder.Match delegate) {
            this.delegate = delegate;
        }
    }

    static Optional<HostMember> zeroArgMember(final Class<?> owner, final String name) {
        return HostHandleBinder.zeroArgMember(owner, name).map(OwViewerMemberCache::wrap);
    }

    static Optional<HostMember> exactMember(final Class<?> owner, final String name, final Class<?>[] parameterTypes) {
        return HostHandleBinder.exactMember(owner, name, parameterTypes).map(OwViewerMemberCache::wrap);
    }

    static Optional<HostMember> singleArgMember(final Class<?> owner, final String name, final Object argument) {
        return HostHandleBinder.singleArgMember(owner, name, argument).map(OwViewerMemberCache::wrap);
    }

    static Optional<HostMember> twoArgMember(
            final Class<?> owner, final String name, final Object first, final Object second) {
        return HostHandleBinder.twoArgMember(owner, name, first, second).map(OwViewerMemberCache::wrap);
    }

    static Optional<HostMember> matchingMember(
            final Class<?> owner, final String name, final Match match, final Object[] args) {
        Objects.requireNonNull(match, "match");
        return HostHandleBinder.matchingMember(owner, name, match.delegate, args)
                .map(OwViewerMemberCache::wrap);
    }

    static Optional<HostMember> nullableSetter(
            final Class<?> owner, final String name, final Class<?> argumentType, final boolean nullArgument) {
        return HostHandleBinder.nullableSetter(owner, name, argumentType, nullArgument)
                .map(OwViewerMemberCache::wrap);
    }

    static List<HostMember> declaredCandidates(final Class<?> owner, final String name, final int parameterCount) {
        final List<HostHandleBinder.BoundMember> delegates =
                HostHandleBinder.declaredCandidates(owner, name, parameterCount);
        return LIST_WRAPPERS.computeIfAbsent(
                delegates, list -> list.stream().map(OwViewerMemberCache::wrap).toList());
    }

    static Optional<HostMember> fieldReader(final Class<?> owner, final String name) {
        return HostHandleBinder.fieldReader(owner, name).map(OwViewerMemberCache::wrap);
    }

    static Optional<HostMember> zeroArgConstructor(final Class<?> owner) {
        return HostHandleBinder.zeroArgConstructor(owner).map(OwViewerMemberCache::wrap);
    }

    static Optional<HostMember> singleArgConstructor(final Class<?> owner, final Object argument) {
        return HostHandleBinder.singleArgConstructor(owner, argument).map(OwViewerMemberCache::wrap);
    }

    static Optional<Class<?>> enumParameterType(final Class<?> owner, final String name) {
        return HostHandleBinder.enumParameterType(owner, name);
    }

    static long coldResolutionCount() {
        return HostHandleBinder.coldResolutionCount();
    }

    /** Resolved host member backed by {@link HostHandleBinder.BoundMember}. */
    static final class HostMember {

        private final HostHandleBinder.BoundMember delegate;

        private HostMember(final HostHandleBinder.BoundMember delegate) {
            this.delegate = delegate;
        }

        Object invoke(final Object receiver, final Object... args) throws InvocationTargetException {
            return delegate.invoke(receiver, args);
        }
    }
}
