package dev.turboism.adapter.cubism.editor.timeline.loopassist;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Transaction-boundary bridge to Cubism's native loop motion edit assist engine.
 *
 * <p>Dispatches by reviewed Cubism generation declared in
 * {@code target-classes/animation-loop-edit-assist.json}:</p>
 * <ul>
 *   <li>{@code 5.0.00}–{@code 5.1.03} (or unreviewed hosts): no-op; never loads host classes.</li>
 *   <li>{@code 5.2.00}–{@code 5.2.02}: post-mutation sync via {@code afterEdit(CSceneSource)}.</li>
 *   <li>{@code 5.2.03}–{@code 5.3.05}: pre-mutation snapshot via {@code beforeEdit(CSceneSource)},
 *       post-mutation diff/mirror via {@code afterEdit(CSceneSource)}, headless/no-UI fallback to
 *       root-track mirroring when {@code beforeEdit} or UI-dependent diffing throws, and
 *       unconditional {@code finally} cleanup of static snapshot fields.</li>
 * </ul>
 *
 * <p>All calls run serially on the Editor Host Thread (EDT). A re-entrancy guard ensures nested
 * writes never overwrite or prematurely clear an enclosing transaction's native static state.</p>
 */
public class TimelineLoopEditAssistHook {

    private static final MethodType SCENE_SOURCE_CALL_SHAPE =
            MethodType.methodType(void.class, Object.class, Object.class);

    /** Shared no-op session returned when loop edit assist is disabled, unsupported, or re-entrant. */
    public static final Session NOOP_SESSION = new Session() {
        @Override
        public void afterPrimaryMutation() {}

        @Override
        public void close() {}
    };

    /** One transaction-scoped loop edit assist invocation. */
    public interface Session extends AutoCloseable {

        /** Runs the post-mutation native loop mirror inside the active {@code ACEditMode}. */
        void afterPrimaryMutation();

        /** Unconditionally cleans up native static snapshot state and releases re-entrancy lock. */
        @Override
        void close();
    }

    private static final class Binding {
        static final Binding DISABLED =
                new Binding(AnimationLoopEditAssistHostProfile.Mode.NOOP, null, null, null, List.of());

        final AnimationLoopEditAssistHostProfile.Mode mode;
        final Object singleton;
        final MethodHandle beforeEdit;
        final MethodHandle afterEdit;
        final List<Field> cleanupFields;

        private Binding(
                final AnimationLoopEditAssistHostProfile.Mode mode,
                final Object singleton,
                final MethodHandle beforeEdit,
                final MethodHandle afterEdit,
                final List<Field> cleanupFields) {
            this.mode = mode;
            this.singleton = singleton;
            this.beforeEdit = beforeEdit;
            this.afterEdit = afterEdit;
            this.cleanupFields = cleanupFields;
        }
    }

    private final Supplier<Optional<AnimationLoopEditAssistHostProfile>> profileSupplier;
    private final ClassLoader hostClassLoader;
    private final String sceneSourceInternalNameOverride;
    private final Predicate<Object> loopAssistEnabled;
    private volatile Binding cachedBinding;
    private boolean active;

    /**
     * Creates a no-op base hook for subclasses overriding {@link #begin(Object)} in tests.
     */
    protected TimelineLoopEditAssistHook() {
        this(Optional::empty, TimelineLoopEditAssistHook.class.getClassLoader(), null, s -> false);
    }

    TimelineLoopEditAssistHook(
            final Supplier<Optional<AnimationLoopEditAssistHostProfile>> profileSupplier,
            final ClassLoader hostClassLoader,
            final String sceneSourceInternalNameOverride,
            final Predicate<Object> loopAssistEnabled) {
        this.profileSupplier = Objects.requireNonNull(profileSupplier, "profileSupplier");
        this.hostClassLoader = Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        this.sceneSourceInternalNameOverride = sceneSourceInternalNameOverride;
        this.loopAssistEnabled = Objects.requireNonNull(loopAssistEnabled, "loopAssistEnabled");
    }

    /**
     * Creates a loop edit assist hook bound to the admitted host version and classloader of the
     * given resolver.
     *
     * @param resolver verified member resolver supplying the admitted Cubism version and host loader
     * @param loopAssistEnabled predicate checking whether loop motion edit assist is enabled on a
     *     {@code CSceneSource}
     * @return a transaction-boundary loop edit assist hook
     */
    public static TimelineLoopEditAssistHook forResolver(
            final VerifiedMemberResolver resolver, final Predicate<Object> loopAssistEnabled) {
        Objects.requireNonNull(resolver, "resolver");
        return new TimelineLoopEditAssistHook(
                () -> AnimationLoopEditAssistHostProfile.forVersion(resolver.admittedCubismVersion()),
                resolver.hostClassLoader(),
                null,
                loopAssistEnabled);
    }

    static TimelineLoopEditAssistHook forCustomHost(
            final Optional<AnimationLoopEditAssistHostProfile> profile,
            final ClassLoader hostClassLoader,
            final String sceneSourceInternalName,
            final Predicate<Object> loopAssistEnabled) {
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(sceneSourceInternalName, "sceneSourceInternalName");
        return new TimelineLoopEditAssistHook(
                () -> profile, hostClassLoader, sceneSourceInternalName, loopAssistEnabled);
    }

    /**
     * Executes {@code primaryMutationAndVerify} wrapped by native loop edit assist pre/post hooks
     * and unconditional static-state cleanup.
     *
     * @param sceneSource host {@code CSceneSource} instance, or {@code null} to bypass loop assist
     * @param primaryMutationAndVerify primary mutation and postcondition check to execute inside
     *     the active edit transaction
     */
    public void runAroundMutation(final Object sceneSource, final Runnable primaryMutationAndVerify) {
        if (sceneSource == null) {
            primaryMutationAndVerify.run();
            return;
        }
        final Session session = begin(sceneSource);
        Throwable primaryFailure = null;
        try {
            primaryMutationAndVerify.run();
            session.afterPrimaryMutation();
        } catch (Throwable err) {
            primaryFailure = err;
            throw err;
        } finally {
            Throwable cleanupFailure = null;
            try {
                session.close();
            } catch (Throwable err) {
                // @containment-exempt: merge loop assist cleanup failure with primary failure
                cleanupFailure = err;
            }
            if (cleanupFailure != null) {
                if (primaryFailure != null) {
                    final Throwable merged = FatalErrors.mergeForCleanup(primaryFailure, cleanupFailure);
                    if (merged != primaryFailure) {
                        throw FatalErrors.propagate(merged);
                    }
                } else {
                    throw FatalErrors.propagate(cleanupFailure);
                }
            }
        }
    }

    /**
     * Begins a transaction-scoped loop edit assist session for {@code sceneSource}.
     *
     * @param sceneSource host {@code CSceneSource} instance, or {@code null}
     * @return an active session, or {@link #NOOP_SESSION} when disabled, unsupported, or re-entrant
     */
    public Session begin(final Object sceneSource) {
        if (sceneSource == null || active) {
            return NOOP_SESSION;
        }
        if (!loopAssistEnabled.test(sceneSource)) {
            return NOOP_SESSION;
        }
        final Binding binding = resolveBinding();
        if (binding.mode == AnimationLoopEditAssistHostProfile.Mode.NOOP) {
            return NOOP_SESSION;
        }
        active = true;
        boolean preSnapshotCaptured = false;
        if (binding.mode == AnimationLoopEditAssistHostProfile.Mode.BEFORE_AFTER_SNAPSHOT) {
            try {
                invoke(binding.beforeEdit, binding.singleton, sceneSource);
                preSnapshotCaptured = true;
            } catch (Throwable failure) {
                // @containment-exempt: fatal errors are rethrown immediately after static cleanup and lock release
                if (FatalErrors.isFatal(failure)) {
                    Throwable cleanupFailure = null;
                    try {
                        clearStaticState(binding);
                    } catch (Throwable err) {
                        // @containment-exempt: fatal error prioritized after attempting static cleanup
                        cleanupFailure = err;
                    } finally {
                        active = false;
                    }
                    final Throwable merged = FatalErrors.mergeForCleanup(failure, cleanupFailure);
                    throw FatalErrors.propagate(merged);
                }
                // No-UI / headless fallback: clear any partial snapshot state so afterEdit(CSceneSource)
                // skips UI-dependent diffing and mirrors directly from CSceneSource root tracks.
                clearStaticStateBestEffort(binding);
            }
        }
        return new ActiveSession(binding, sceneSource, preSnapshotCaptured);
    }

    private Binding resolveBinding() {
        final Binding existing = cachedBinding;
        if (existing != null) {
            return existing;
        }
        synchronized (this) {
            if (cachedBinding != null) {
                return cachedBinding;
            }
            final Binding resolved = bind();
            cachedBinding = resolved;
            return resolved;
        }
    }

    private Binding bind() {
        final Optional<AnimationLoopEditAssistHostProfile> maybeProfile = profileSupplier.get();
        if (maybeProfile.isEmpty()) {
            return Binding.DISABLED;
        }
        final AnimationLoopEditAssistHostProfile profile = maybeProfile.get();
        if (profile.mode() == AnimationLoopEditAssistHostProfile.Mode.NOOP) {
            return Binding.DISABLED;
        }
        try {
            final Class<?> assistClass =
                    hostClassLoader.loadClass(profile.assistOwner().replace('/', '.'));
            final Object singleton = HostHandleBinder.readStaticField(assistClass, profile.assistInstanceField());
            if (singleton == null) {
                return Binding.DISABLED;
            }
            final String sceneSourceInternal = sceneSourceInternalNameOverride != null
                    ? sceneSourceInternalNameOverride
                    : profile.sceneSourceClass();
            final Class<?> sceneSourceClass = hostClassLoader.loadClass(sceneSourceInternal.replace('/', '.'));
            final MethodHandle beforeEdit =
                    profile.mode() == AnimationLoopEditAssistHostProfile.Mode.BEFORE_AFTER_SNAPSHOT
                            ? bindSceneSourceMethod(assistClass, profile.beforeEditMethod(), sceneSourceClass)
                            : null;
            final MethodHandle afterEdit =
                    bindSceneSourceMethod(assistClass, profile.afterEditMethod(), sceneSourceClass);
            final List<Field> cleanupFields =
                    new ArrayList<>(profile.cleanupFields().size());
            for (final String fieldName : profile.cleanupFields()) {
                final Field cleanupField = HostHandleBinder.findField(assistClass, fieldName);
                if (cleanupField == null) {
                    return Binding.DISABLED;
                }
                cleanupFields.add(cleanupField);
            }
            return new Binding(profile.mode(), singleton, beforeEdit, afterEdit, List.copyOf(cleanupFields));
        } catch (HostHandles.HostMemberRefused refused) {
            return Binding.DISABLED;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return Binding.DISABLED;
        }
    }

    private static MethodHandle bindSceneSourceMethod(
            final Class<?> assistClass, final String methodName, final Class<?> sceneSourceClass)
            throws HostHandles.HostMemberRefused, NoSuchMethodException {
        final Method method = HostHandleBinder.findMethod(assistClass, methodName, sceneSourceClass);
        if (method == null || method.getReturnType() != void.class) {
            throw new NoSuchMethodException(methodName);
        }
        return HostHandleBinder.virtual(method, SCENE_SOURCE_CALL_SHAPE);
    }

    private static void invoke(final MethodHandle handle, final Object singleton, final Object sceneSource)
            throws Throwable {
        handle.invokeExact(singleton, sceneSource);
    }

    private static void clearStaticState(final Binding binding) {
        Throwable failure = null;
        for (final Field field : binding.cleanupFields) {
            try {
                field.set(null, null);
            } catch (Throwable err) {
                // @containment-exempt: every static snapshot field must be cleared before rethrowing
                failure = FatalErrors.mergeForCleanup(failure, err);
            }
        }
        if (failure != null) {
            throw FatalErrors.propagate(failure);
        }
    }

    private static void clearStaticStateBestEffort(final Binding binding) {
        try {
            clearStaticState(binding);
        } catch (Throwable err) {
            FatalErrors.rethrowIfFatal(err);
        }
    }

    private final class ActiveSession implements Session {
        private final Binding binding;
        private final Object sceneSource;
        private boolean preSnapshotCaptured;
        private boolean closed;

        private ActiveSession(final Binding binding, final Object sceneSource, final boolean preSnapshotCaptured) {
            this.binding = binding;
            this.sceneSource = sceneSource;
            this.preSnapshotCaptured = preSnapshotCaptured;
        }

        @Override
        public void afterPrimaryMutation() {
            if (closed) {
                return;
            }
            try {
                invoke(binding.afterEdit, binding.singleton, sceneSource);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                if (binding.mode == AnimationLoopEditAssistHostProfile.Mode.BEFORE_AFTER_SNAPSHOT
                        && preSnapshotCaptured) {
                    // If UI-dependent diffing inside b(CSceneSource) failed, clear snapshot fields and
                    // retry once with empty snapshot so b(CSceneSource) falls back to root-track mirror.
                    preSnapshotCaptured = false;
                    clearStaticStateBestEffort(binding);
                    try {
                        invoke(binding.afterEdit, binding.singleton, sceneSource);
                        return;
                    } catch (Throwable retryFailure) {
                        FatalErrors.rethrowIfFatal(retryFailure);
                        throw FatalErrors.propagate(retryFailure);
                    }
                }
                throw FatalErrors.propagate(failure);
            }
        }

        @Override
        public void close() {
            if (closed) {
                return;
            }
            closed = true;
            try {
                clearStaticState(binding);
            } finally {
                active = false;
            }
        }
    }
}
