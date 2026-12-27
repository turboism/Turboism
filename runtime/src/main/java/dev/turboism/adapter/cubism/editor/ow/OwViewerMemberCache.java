package dev.turboism.adapter.cubism.editor.ow;

import dev.turboism.core.reflect.ReflectHandles;
import java.lang.reflect.InvocationTargetException;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.WeakHashMap;

/**
 * Package-private {@code OWViewer} bridge facade delegating host member lookup and caching to
 * {@link ReflectHandles}.
 */
final class OwViewerMemberCache {

    private static final Map<ReflectHandles.BoundMember, HostMember> WRAPPERS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<List<ReflectHandles.BoundMember>, List<HostMember>> LIST_WRAPPERS =
            Collections.synchronizedMap(new WeakHashMap<>());

    private OwViewerMemberCache() {}

    private static HostMember wrap(final ReflectHandles.BoundMember delegate) {
        return WRAPPERS.computeIfAbsent(delegate, HostMember::new);
    }

    /** Search order used when a bridge addresses a host member by name instead of an exact signature. */
    enum Match {

        /** Public members in {@code getMethods()} order; a {@code null} argument matches reference parameters only. */
        PUBLIC(ReflectHandles.Match.PUBLIC),

        /** Declared members walking superclasses; a {@code null} argument matches reference parameters only. */
        DECLARED(ReflectHandles.Match.DECLARED),

        /** Declared members walking superclasses; a {@code null} argument matches any parameter. */
        LENIENT(ReflectHandles.Match.LENIENT);

        private final ReflectHandles.Match delegate;

        Match(final ReflectHandles.Match delegate) {
            this.delegate = delegate;
        }
    }

    static Optional<HostMember> zeroArgMember(final Class<?> owner, final String name) {
        return ReflectHandles.zeroArgMember(owner, name).map(OwViewerMemberCache::wrap);
    }

    static Optional<HostMember> exactMember(final Class<?> owner, final String name, final Class<?>[] parameterTypes) {
        return ReflectHandles.exactMember(owner, name, parameterTypes).map(OwViewerMemberCache::wrap);
    }

    static Optional<HostMember> singleArgMember(final Class<?> owner, final String name, final Object argument) {
        return ReflectHandles.singleArgMember(owner, name, argument).map(OwViewerMemberCache::wrap);
    }

    static Optional<HostMember> twoArgMember(
            final Class<?> owner, final String name, final Object first, final Object second) {
        return ReflectHandles.twoArgMember(owner, name, first, second).map(OwViewerMemberCache::wrap);
    }

    static Optional<HostMember> matchingMember(
            final Class<?> owner, final String name, final Match match, final Object[] args) {
        Objects.requireNonNull(match, "match");
        return ReflectHandles.matchingMember(owner, name, match.delegate, args).map(OwViewerMemberCache::wrap);
    }

    static Optional<HostMember> nullableSetter(
            final Class<?> owner, final String name, final Class<?> argumentType, final boolean nullArgument) {
        return ReflectHandles.nullableSetter(owner, name, argumentType, nullArgument)
                .map(OwViewerMemberCache::wrap);
    }

    static List<HostMember> declaredCandidates(final Class<?> owner, final String name, final int parameterCount) {
        final List<ReflectHandles.BoundMember> delegates =
                ReflectHandles.declaredCandidates(owner, name, parameterCount);
        return LIST_WRAPPERS.computeIfAbsent(
                delegates, list -> list.stream().map(OwViewerMemberCache::wrap).toList());
    }

    static Optional<HostMember> fieldReader(final Class<?> owner, final String name) {
        return ReflectHandles.fieldReader(owner, name).map(OwViewerMemberCache::wrap);
    }

    static Optional<HostMember> zeroArgConstructor(final Class<?> owner) {
        return ReflectHandles.zeroArgConstructor(owner).map(OwViewerMemberCache::wrap);
    }

    static Optional<HostMember> singleArgConstructor(final Class<?> owner, final Object argument) {
        return ReflectHandles.singleArgConstructor(owner, argument).map(OwViewerMemberCache::wrap);
    }

    static Optional<Class<?>> enumParameterType(final Class<?> owner, final String name) {
        return ReflectHandles.enumParameterType(owner, name);
    }

    static long coldResolutionCount() {
        return ReflectHandles.coldResolutionCount();
    }

    /** Resolved host member backed by {@link ReflectHandles.BoundMember}. */
    static final class HostMember {

        private final ReflectHandles.BoundMember delegate;

        private HostMember(final ReflectHandles.BoundMember delegate) {
            this.delegate = delegate;
        }

        Object invoke(final Object receiver, final Object... args) throws InvocationTargetException {
            return delegate.invoke(receiver, args);
        }
    }
}
