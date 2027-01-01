package dev.turboism.ui.host;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/** Thread-safe runtime owner of Editor UI host generation and family readiness. */
public final class RuntimeEditorUiHostLifecycle implements EditorUiHostLifecycle, AutoCloseable {

    /** Catalog hook identity owned by the Editor UI host lifecycle seam. */
    public static final String RUNTIME_HOOK_ID = "editor-ui";

    private static final String INTERNAL_OWNER_ID = "turboism.runtime.editor-ui-host-lifecycle";

    /**
     * Runtime-internal event published synchronously on {@link RuntimeEventBroker} whenever this
     * lifecycle transitions to a new {@link EditorUiHostSnapshot}.
     *
     * @param source the lifecycle instance that published the snapshot
     * @param snapshot the newly published immutable host snapshot
     */
    public record SnapshotEvent(RuntimeEditorUiHostLifecycle source, EditorUiHostSnapshot snapshot)
            implements EventBus.TurboismEvent {
        /**
         * Validates that {@code source} and {@code snapshot} are non-null.
         *
         * @param source the lifecycle instance that published the snapshot
         * @param snapshot the newly published immutable host snapshot
         */
        public SnapshotEvent {
            source = Objects.requireNonNull(source, "source");
            snapshot = Objects.requireNonNull(snapshot, "snapshot");
        }
    }

    /**
     * Runtime-internal event published synchronously on {@link RuntimeEventBroker} whenever the
     * shared host readiness observer detects a readiness surface attachment before target readiness.
     *
     * @param source the lifecycle instance that observed the readiness surface
     */
    public record SurfaceReadinessEvent(RuntimeEditorUiHostLifecycle source) implements EventBus.TurboismEvent {
        /**
         * Validates that {@code source} is non-null.
         *
         * @param source the lifecycle instance that observed the readiness surface
         */
        public SurfaceReadinessEvent {
            source = Objects.requireNonNull(source, "source");
        }
    }

    private static final String HOST_LIFECYCLE_OPERATION_ID = "ui.host.lifecycle";
    private static final String HOST_READINESS_SURFACE_OPERATION_ID = "ui.host.readiness-surface";

    private record ListenerBinding(
            long id, PluginEventOwnerKey owner, Consumer<EditorUiHostSnapshot> listener, Registration registration) {}

    private record ReadinessSurfaceBinding(
            long id, PluginEventOwnerKey owner, Runnable listener, Registration registration) {}

    private final List<ListenerBinding> listenerBindings = new ArrayList<>();
    private final List<ReadinessSurfaceBinding> readinessSurfaceBindings = new ArrayList<>();
    private final Map<Long, Runnable> withdrawalCallbacks = new LinkedHashMap<>();
    private final SharedHostReadinessObserver readinessObserver;
    private RuntimeEventBroker eventBroker = RuntimeEventBroker.synchronousOnly();
    private PluginEventOwnerKey internalOwner = eventBroker.pluginOwner(INTERNAL_OWNER_ID);
    private EditorUiHostSnapshot snapshot = EditorUiHostSnapshot.safeMode();
    private long nextListenerId;
    private long nextReadinessSurfaceId;
    private long nextWithdrawalId;
    private boolean closed;

    /** Creates an Editor UI host lifecycle with no initial withdrawal sink. */
    public RuntimeEditorUiHostLifecycle() {
        this.readinessObserver = new SharedHostReadinessObserver(this::publishReadinessSurfaceObserved);
    }

    RuntimeEditorUiHostLifecycle(final SharedHostReadinessObserver.AwtListenerRegistrar registrar) {
        this.readinessObserver = new SharedHostReadinessObserver(registrar, this::publishReadinessSurfaceObserved);
    }

    RuntimeEditorUiHostLifecycle(
            final SharedHostReadinessObserver.AwtListenerRegistrar registrar,
            final java.util.function.Predicate<java.awt.Component> canvasMatcher,
            final Consumer<Runnable> deferExecutor) {
        this.readinessObserver = new SharedHostReadinessObserver(
                registrar, canvasMatcher, deferExecutor, this::publishReadinessSurfaceObserved);
    }

    /**
     * Attaches the session event broker used to dispatch host lifecycle snapshot notifications.
     * Existing subscriptions are migrated cleanly onto {@code broker}.
     *
     * @param broker session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker target = Objects.requireNonNull(broker, "broker");
        final List<Registration> previousRegistrations = new ArrayList<>();
        synchronized (this) {
            if (closed || eventBroker == target) {
                return;
            }
            final PluginEventOwnerKey owner = target.pluginOwner(INTERNAL_OWNER_ID);
            eventBroker = target;
            internalOwner = owner;
            final List<ListenerBinding> existing = List.copyOf(listenerBindings);
            listenerBindings.clear();
            for (ListenerBinding binding : existing) {
                previousRegistrations.add(binding.registration());
                listenerBindings.add(bindListenerLocked(binding.id(), binding.owner(), binding.listener()));
            }
            final List<ReadinessSurfaceBinding> existingSurface = List.copyOf(readinessSurfaceBindings);
            readinessSurfaceBindings.clear();
            for (ReadinessSurfaceBinding binding : existingSurface) {
                previousRegistrations.add(binding.registration());
                readinessSurfaceBindings.add(
                        bindReadinessSurfaceLocked(binding.id(), binding.owner(), binding.listener()));
            }
        }
        for (Registration previous : previousRegistrations) {
            previous.close();
        }
    }

    /**
     * Creates an Editor UI host lifecycle wired to a runtime hook-withdrawal sink.
     *
     * @param hookWithdrawal invoked with {@link #RUNTIME_HOOK_ID} whenever the host transitions to
     *     {@code ABSENT}, {@code FAILED}, or {@code CLOSED}
     */
    public RuntimeEditorUiHostLifecycle(final Consumer<String> hookWithdrawal) {
        this();
        final Consumer<String> sink = Objects.requireNonNull(hookWithdrawal, "hookWithdrawal");
        registerHookWithdrawal(() -> sink.accept(RUNTIME_HOOK_ID));
    }

    /**
     * Registers an event-driven withdrawal callback invoked immediately whenever the lifecycle
     * transitions to {@code ABSENT}, {@code FAILED}, or {@code CLOSED}. If the lifecycle is already
     * {@code CLOSED}, the callback runs immediately and a no-op registration is returned.
     *
     * @param callback withdrawal action to run on seam loss
     * @return registration handle that unregisters the callback when closed
     */
    public Registration registerHookWithdrawal(final Runnable callback) {
        final Runnable registered = Objects.requireNonNull(callback, "callback");
        final long id;
        final boolean invokeImmediately;
        synchronized (this) {
            if (closed) {
                id = -1L;
                invokeImmediately = true;
            } else {
                id = ++nextWithdrawalId;
                withdrawalCallbacks.put(id, registered);
                invokeImmediately = false;
            }
        }
        if (invokeImmediately) {
            registered.run();
            return () -> {};
        }
        return () -> removeWithdrawalCallback(id);
    }

    /**
     * Binds a verified resolver so all {@code hook:editor-ui} capabilities it holds are withdrawn
     * immediately when this lifecycle transitions to {@code ABSENT}, {@code FAILED}, or
     * {@code CLOSED}.
     *
     * @param resolver verified member resolver to withdraw on seam loss
     * @return registration handle that unbinds the resolver when closed
     */
    public Registration bindResolver(final VerifiedMemberResolver resolver) {
        final VerifiedMemberResolver bound = Objects.requireNonNull(resolver, "resolver");
        return registerHookWithdrawal(() -> bound.disableCapabilitiesRequiringHook(RUNTIME_HOOK_ID));
    }

    @Override
    public synchronized EditorUiHostSnapshot snapshot() {
        return snapshot;
    }

    @Override
    public Registration subscribe(final Consumer<EditorUiHostSnapshot> listener) {
        return subscribeInternal(null, Objects.requireNonNull(listener, "listener"));
    }

    @Override
    public Registration subscribe(
            final PluginEventOwnerKey owner, final Consumer<EditorUiHostSnapshot> listener) {
        return subscribeInternal(
                Objects.requireNonNull(owner, "owner"), Objects.requireNonNull(listener, "listener"));
    }

    private Registration subscribeInternal(
            final PluginEventOwnerKey owner, final Consumer<EditorUiHostSnapshot> registered) {
        final long id;
        final EditorUiHostSnapshot current;
        synchronized (this) {
            requireOpen();
            id = ++nextListenerId;
            listenerBindings.add(bindListenerLocked(id, owner, registered));
            current = snapshot;
        }
        registered.accept(current);
        return () -> removeListener(id);
    }

    @Override
    public Registration subscribeReadinessSurface(
            final PluginEventOwnerKey owner, final Runnable listener) {
        final Runnable registered = Objects.requireNonNull(listener, "listener");
        final long id;
        final EditorUiHostSnapshot current;
        synchronized (this) {
            requireOpen();
            id = ++nextReadinessSurfaceId;
            readinessSurfaceBindings.add(bindReadinessSurfaceLocked(id, owner, registered));
            current = snapshot;
        }
        readinessObserver.onSubscriberAdded(current);
        return () -> removeReadinessSurfaceListener(id);
    }

    boolean isReadinessObserverMounted() {
        return readinessObserver.isMounted();
    }

    /**
     * Opens a new host generation with no families ready yet.
     *
     * @return the published {@code CONNECTING} snapshot, carrying a freshly incremented generation
     */
    public EditorUiHostSnapshot connecting() {
        return transition(EditorUiHostSnapshot.State.CONNECTING, nextGeneration(), Set.of(), Optional.empty());
    }

    /**
     * Records that the host attached but has not yet published any ready family.
     *
     * @param generation generation the caller is reporting for; supplied rather than incremented,
     *     so a stale connect cannot overwrite a newer generation
     * @return the published {@code CONNECTED_NOT_READY} snapshot
     */
    public EditorUiHostSnapshot connected(final long generation) {
        return transition(EditorUiHostSnapshot.State.CONNECTED_NOT_READY, generation, Set.of(), Optional.empty());
    }

    /**
     * Publishes the set of UI families that are ready for a generation. The families are copied
     * defensively, so later mutation of the caller's set does not affect the snapshot.
     *
     * @param generation generation the readiness belongs to
     * @param readyFamilies families now usable; an empty set yields {@code CONNECTED_NOT_READY}
     *     rather than {@code READY}
     * @return the published snapshot
     * @throws NullPointerException if {@code readyFamilies} is null
     */
    public EditorUiHostSnapshot ready(final long generation, final Set<EditorUiFamily> readyFamilies) {
        final Set<EditorUiFamily> families =
                EditorUiHostSnapshot.immutableFamilies(Objects.requireNonNull(readyFamilies, "readyFamilies"));
        return transition(
                families.isEmpty() ? EditorUiHostSnapshot.State.CONNECTED_NOT_READY : EditorUiHostSnapshot.State.READY,
                generation,
                families,
                Optional.empty());
    }

    /**
     * Marks the host as being swapped out: all families stop being ready, but the generation is
     * deliberately kept so the replacement can report against the same one.
     *
     * @return the published {@code REPLACING} snapshot
     */
    public EditorUiHostSnapshot replacing() {
        final EditorUiHostSnapshot current = snapshot();
        return transition(EditorUiHostSnapshot.State.REPLACING, current.generation(), Set.of(), Optional.empty());
    }

    /**
     * Retires the current generation because no host is present, clearing every ready family and
     * recording a {@code HOST_UNAVAILABLE} failure.
     *
     * @return the published {@code ABSENT} snapshot with a freshly incremented generation
     */
    public EditorUiHostSnapshot absent() {
        return transition(
                EditorUiHostSnapshot.State.ABSENT,
                nextGeneration(),
                Set.of(),
                Optional.of(EditorUiHostFailure.host(
                        EditorUiHostFailure.Code.HOST_UNAVAILABLE, "Editor UI host is unavailable.")));
    }

    /**
     * Retires the current generation with a recorded failure, clearing every ready family.
     *
     * @param failure sanitized reason the host failed
     * @return the published {@code FAILED} snapshot with a freshly incremented generation
     * @throws NullPointerException if {@code failure} is null
     */
    public EditorUiHostSnapshot failed(final EditorUiHostFailure failure) {
        return transition(
                EditorUiHostSnapshot.State.FAILED,
                nextGeneration(),
                Set.of(),
                Optional.of(Objects.requireNonNull(failure, "failure")));
    }

    /**
     * Drops one UI family from the ready set without disturbing the others or the generation. The
     * host falls back to {@code CONNECTED_NOT_READY} only when this was the last ready family.
     *
     * @param family family that can no longer be used
     * @param message runtime-authored explanation recorded as a {@code FAMILY_UNAVAILABLE} failure;
     *     must not be blank
     * @return the published snapshot
     * @throws NullPointerException if {@code family} is null
     */
    public EditorUiHostSnapshot markFamilyUnavailable(final EditorUiFamily family, final String message) {
        Objects.requireNonNull(family, "family");
        final EditorUiHostSnapshot current = snapshot();
        final EnumSet<EditorUiFamily> remaining = current.readyFamilies().isEmpty()
                ? EnumSet.noneOf(EditorUiFamily.class)
                : EnumSet.copyOf(current.readyFamilies());
        remaining.remove(family);
        return transition(
                remaining.isEmpty() ? EditorUiHostSnapshot.State.CONNECTED_NOT_READY : EditorUiHostSnapshot.State.READY,
                current.generation(),
                remaining,
                Optional.of(EditorUiHostFailure.family(EditorUiHostFailure.Code.FAMILY_UNAVAILABLE, message, family)));
    }

    @Override
    public void close() {
        final List<Registration> registrationsToClose = new ArrayList<>();
        final List<Runnable> withdrawals;
        final EditorUiHostSnapshot closedSnapshot;
        final RuntimeEventBroker broker;
        synchronized (this) {
            if (closed) {
                return;
            }
            closed = true;
            closedSnapshot = new EditorUiHostSnapshot(
                    EditorUiHostSnapshot.State.CLOSED,
                    snapshot.generation() + 1,
                    Set.of(),
                    Optional.of(EditorUiHostFailure.host(
                            EditorUiHostFailure.Code.CLOSED, "Editor UI host lifecycle is closed.")));
            snapshot = closedSnapshot;
            broker = eventBroker;
            for (ListenerBinding binding : listenerBindings) {
                registrationsToClose.add(binding.registration());
            }
            for (ReadinessSurfaceBinding binding : readinessSurfaceBindings) {
                registrationsToClose.add(binding.registration());
            }
            withdrawals = List.copyOf(withdrawalCallbacks.values());
            listenerBindings.clear();
            readinessSurfaceBindings.clear();
            withdrawalCallbacks.clear();
        }
        readinessObserver.close();
        try {
            invokeWithdrawalsAndPublish(withdrawals, broker, closedSnapshot);
        } finally {
            for (Registration registration : registrationsToClose) {
                registration.close();
            }
        }
    }

    private EditorUiHostSnapshot transition(
            final EditorUiHostSnapshot.State state,
            final long generation,
            final Set<EditorUiFamily> readyFamilies,
            final Optional<EditorUiHostFailure> failure) {
        final List<Runnable> withdrawals;
        final EditorUiHostSnapshot next;
        final RuntimeEventBroker broker;
        synchronized (this) {
            requireOpen();
            if (generation < snapshot.generation()) {
                throw new IllegalArgumentException("generation must not move backwards");
            }
            next = new EditorUiHostSnapshot(state, generation, readyFamilies, failure);
            if (next.equals(snapshot)) {
                return snapshot;
            }
            snapshot = next;
            broker = eventBroker;
            withdrawals = shouldWithdrawOn(state) ? List.copyOf(withdrawalCallbacks.values()) : List.of();
        }
        readinessObserver.onSnapshotChanged(next);
        invokeWithdrawalsAndPublish(withdrawals, broker, next);
        return next;
    }

    private static boolean shouldWithdrawOn(final EditorUiHostSnapshot.State state) {
        return state == EditorUiHostSnapshot.State.ABSENT || state == EditorUiHostSnapshot.State.FAILED;
    }

    private synchronized long nextGeneration() {
        requireOpen();
        return snapshot.generation() + 1;
    }

    private ListenerBinding bindListenerLocked(
            final long id, final PluginEventOwnerKey owner, final Consumer<EditorUiHostSnapshot> listener) {
        final Registration registration;
        if (owner == null) {
            registration = eventBroker.subscribeInternal(
                    internalOwner, SnapshotEvent.class, EventPriority.NORMAL, event -> {
                        if (event.source() == this) {
                            listener.accept(event.snapshot());
                        }
                    });
        } else {
            final PluginEventOwnerKey effectiveOwner = resolveOwnerLocked(owner);
            registration = eventBroker.subscribeInternal(
                    effectiveOwner,
                    SnapshotEvent.class,
                    EventPriority.NORMAL,
                    HOST_LIFECYCLE_OPERATION_ID,
                    event -> {
                        if (event.source() == this) {
                            listener.accept(event.snapshot());
                        }
                    });
        }
        return new ListenerBinding(id, owner, listener, registration);
    }

    private ReadinessSurfaceBinding bindReadinessSurfaceLocked(
            final long id, final PluginEventOwnerKey owner, final Runnable listener) {
        final Registration registration;
        if (owner == null) {
            registration = eventBroker.subscribeInternal(
                    internalOwner, SurfaceReadinessEvent.class, EventPriority.NORMAL, event -> {
                        if (event.source() == this) {
                            listener.run();
                        }
                    });
        } else {
            final PluginEventOwnerKey effectiveOwner = resolveOwnerLocked(owner);
            registration = eventBroker.subscribeInternal(
                    effectiveOwner,
                    SurfaceReadinessEvent.class,
                    EventPriority.NORMAL,
                    HOST_READINESS_SURFACE_OPERATION_ID,
                    event -> {
                        if (event.source() == this) {
                            listener.run();
                        }
                    });
        }
        return new ReadinessSurfaceBinding(id, owner, listener, registration);
    }

    private PluginEventOwnerKey resolveOwnerLocked(final PluginEventOwnerKey owner) {
        if (eventBroker.isSynchronousOnly() && owner.generation() == 0L) {
            return eventBroker.pluginOwner(owner.pluginId());
        }
        return owner;
    }

    private void publishReadinessSurfaceObserved() {
        final RuntimeEventBroker broker;
        synchronized (this) {
            if (closed) {
                return;
            }
            broker = eventBroker;
        }
        broker.publishRuntimeSyncRetained(new SurfaceReadinessEvent(this));
    }

    private void removeListener(final long id) {
        Registration toClose = null;
        synchronized (this) {
            for (int i = 0; i < listenerBindings.size(); i++) {
                if (listenerBindings.get(i).id() == id) {
                    toClose = listenerBindings.remove(i).registration();
                    break;
                }
            }
        }
        if (toClose != null) {
            toClose.close();
        }
    }

    private void removeReadinessSurfaceListener(final long id) {
        Registration toClose = null;
        final EditorUiHostSnapshot current;
        synchronized (this) {
            for (int i = 0; i < readinessSurfaceBindings.size(); i++) {
                if (readinessSurfaceBindings.get(i).id() == id) {
                    toClose = readinessSurfaceBindings.remove(i).registration();
                    break;
                }
            }
            current = snapshot;
        }
        if (toClose != null) {
            toClose.close();
            readinessObserver.onSubscriberRemoved(current);
        }
    }

    private synchronized void removeWithdrawalCallback(final long id) {
        withdrawalCallbacks.remove(id);
    }

    private synchronized void requireOpen() {
        if (closed) {
            throw new IllegalStateException("Editor UI host lifecycle is closed");
        }
    }

    private void invokeWithdrawalsAndPublish(
            final List<Runnable> withdrawals, final RuntimeEventBroker broker, final EditorUiHostSnapshot next) {
        RuntimeException first = null;
        for (Runnable withdrawal : withdrawals) {
            try {
                withdrawal.run();
            } catch (RuntimeException exception) {
                if (first == null) {
                    first = exception;
                } else {
                    first.addSuppressed(exception);
                }
            }
        }
        broker.publishRuntimeSyncRetained(new SnapshotEvent(this, next));
        if (first != null) {
            throw first;
        }
    }
}
