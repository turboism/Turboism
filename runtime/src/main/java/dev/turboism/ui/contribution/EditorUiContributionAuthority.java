package dev.turboism.ui.contribution;

import dev.turboism.core.runtime.Registrations;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.host.EditorUiFamily;
import dev.turboism.ui.host.EditorUiHostLifecycle;
import dev.turboism.ui.host.EditorUiHostSnapshot;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Single runtime authority for persistent plugin-owned Editor UI contributions.
 *
 * <p>The authority owns logical contribution state and family reconciliation. It never receives
 * or exposes native Editor objects.</p>
 */
public final class EditorUiContributionAuthority implements AutoCloseable {

    private static final Comparator<EditorUiContribution<?>> CONTRIBUTION_ORDER = Comparator.comparingInt(
                    (EditorUiContribution<?> contribution) -> contribution.order())
            .thenComparing(EditorUiContribution::identity);

    private final Object monitor = new Object();
    private final EditorUiHostLifecycle hostLifecycle;
    private final Map<EditorUiContributionIdentity, StoredContribution> contributions = new HashMap<>();
    private final Map<EditorUiFamily, EditorUiContributionProvider> providers = new EnumMap<>(EditorUiFamily.class);
    private final Map<EditorUiFamily, Registration> nativeRegistrations = new EnumMap<>(EditorUiFamily.class);
    private final Map<EditorUiFamily, EditorUiContributionFailure> failures = new EnumMap<>(EditorUiFamily.class);
    private final Map<EditorUiFamily, ReconcileState> reconcileStates = new EnumMap<>(EditorUiFamily.class);
    private final Registration lifecycleRegistration;
    /**
     * Deferred-reconcile window depth. While positive, family reconciles only arm a follow-up
     * pass; the outermost scope flushes every armed family once.
     */
    private int deferDepth;

    private final java.util.Set<EditorUiFamily> deferredFamilies = java.util.EnumSet.noneOf(EditorUiFamily.class);
    private boolean closed;

    /**
     * Creates a new {@code EditorUiContributionAuthority} instance.
     *
     * @param hostLifecycle the host lifecycle
     */
    public EditorUiContributionAuthority(final EditorUiHostLifecycle hostLifecycle) {
        this.hostLifecycle = Objects.requireNonNull(hostLifecycle, "hostLifecycle");
        for (EditorUiFamily family : EditorUiFamily.values()) {
            reconcileStates.put(family, new ReconcileState());
        }
        this.lifecycleRegistration = hostLifecycle.subscribe(this::onHostChanged);
    }

    /**
     * Registers a plugin-owned contribution and reconciles its family against the host.
     *
     * <p>A contribution with an identity that is already present replaces the previous one, which
     * the provider's incremental reconcile path applies in place — the host palette and any
     * floating window are not rebuilt. If reconciliation fails, the contribution is rolled back out
     * of the authority before the failure propagates, so a rejected contribution leaves no state
     * behind.
     *
     * <p>Reconciliation is coalesced per family: when another reconcile of the same family is
     * already running, this call only records the contribution and arms a follow-up pass for the
     * active reconciler, so the native realization may complete after this method returns. The
     * logical record is visible through {@link #contributions(EditorUiFamily)} immediately either
     * way; a coalesced failure is reported through {@link #lastFailure(EditorUiFamily)} instead of
     * propagating to this call.
     *
     * @param contribution the logical contribution; never a native Editor object
     * @return a registration whose {@code close()} removes the contribution and reconciles again;
     *     closing twice is a no-op
     * @throws NullPointerException if {@code contribution} is {@code null}
     * @throws IllegalStateException if the authority is closed
     */
    public Registration contribute(final EditorUiContribution<?> contribution) {
        final EditorUiContribution<?> requested = Objects.requireNonNull(contribution, "contribution");
        final StoredContribution stored = new StoredContribution(requested);
        synchronized (monitor) {
            requireOpen();
            // Same identity replaces the previous contribution (content refresh).
            // The provider's incremental reconcile path then updates the attached
            // native content in place, so the host palette and its floating
            // window are never rebuilt and never drop back to the dock.
            contributions.put(requested.identity(), stored);
        }
        try {
            reconcile(requested.identity().family());
        } catch (RuntimeException | Error failure) {
            synchronized (monitor) {
                contributions.remove(requested.identity(), stored);
            }
            throw failure;
        }
        return new ContributionRegistration(requested.identity(), stored);
    }

    /**
     * Installs the single provider responsible for realizing one UI family natively, then
     * reconciles that family.
     *
     * <p>At most one provider may be installed per family; re-installing the identical instance is
     * accepted, a different one is rejected. The provider's self-reported availability must be
     * derived from its admission, and the admission's family must match the provider's — the
     * authority refuses to trust a provider that disagrees with its own admission.
     *
     * @param provider the family's provider
     * @throws NullPointerException if {@code provider} or its admission is {@code null}
     * @throws IllegalArgumentException if the admission family or availability is inconsistent
     * @throws IllegalStateException if the authority is closed, or a different provider is already
     *     installed for that family
     */
    public void installProvider(final EditorUiContributionProvider provider) {
        final EditorUiContributionProvider requested = Objects.requireNonNull(provider, "provider");
        final EditorUiProviderAdmission admission =
                Objects.requireNonNull(requested.admission(), "provider.admission()");
        if (admission.family() != requested.family()) {
            throw new IllegalArgumentException("Editor UI provider admission family does not match");
        }
        if (requested.isAvailable() != admission.isAdmitted()) {
            throw new IllegalArgumentException("Editor UI provider availability must be derived from admission");
        }
        synchronized (monitor) {
            requireOpen();
            final EditorUiContributionProvider previous = providers.putIfAbsent(requested.family(), requested);
            if (previous != null && previous != requested) {
                throw new IllegalStateException("Editor UI provider is already installed for " + requested.family());
            }
        }
        reconcile(requested.family());
    }

    /**
     * Uninstalls a provider, tears down its native registration, and records the family as
     * unavailable.
     *
     * <p>Removal is identity-based: passing a provider that is not the installed one for its family
     * does nothing. Logical contributions are kept — they simply stop being realized until a
     * provider is installed again.
     *
     * @param provider the provider to remove
     * @throws NullPointerException if {@code provider} is {@code null}
     */
    public void removeProvider(final EditorUiContributionProvider provider) {
        final EditorUiContributionProvider requested = Objects.requireNonNull(provider, "provider");
        final boolean removed;
        synchronized (monitor) {
            removed = providers.remove(requested.family(), requested);
        }
        if (removed) {
            closeNative(requested.family());
            recordFailure(new EditorUiContributionFailure(
                    EditorUiContributionFailure.Code.MAPPING_NOT_VERIFIED,
                    requested.family(),
                    "Editor UI contribution provider is unavailable."));
        }
    }

    /**
     * @param family the UI family to list
     * @return an immutable snapshot of that family's contributions in reconcile order — ascending
     *     {@code order()}, ties broken by identity — taken under the authority's lock, so it does
     *     not track later changes
     * @throws NullPointerException if {@code family} is {@code null}
     */
    public List<EditorUiContribution<?>> contributions(final EditorUiFamily family) {
        Objects.requireNonNull(family, "family");
        synchronized (monitor) {
            return contributions.values().stream()
                    .map(StoredContribution::contribution)
                    .filter(value -> value.identity().family() == family)
                    .sorted(CONTRIBUTION_ORDER)
                    .toList();
        }
    }

    /**
     * @param family the UI family to inspect
     * @return the most recent reconciliation failure for that family, or empty when the last
     *     reconcile succeeded — a successful reconcile clears the record, and closing the authority
     *     discards all of them
     * @throws NullPointerException if {@code family} is {@code null}
     */
    public Optional<EditorUiContributionFailure> lastFailure(final EditorUiFamily family) {
        synchronized (monitor) {
            return Optional.ofNullable(failures.get(Objects.requireNonNull(family, "family")));
        }
    }

    /**
     * Returns whether an admitted native provider is currently installed for {@code family} on the
     * active host generation.
     *
     * @param family UI contribution family to query
     * @return {@code true} when a provider is installed and admitted for the current host generation
     */
    public boolean isProviderAdmitted(final EditorUiFamily family) {
        Objects.requireNonNull(family, "family");
        final long generation = hostLifecycle.snapshot().generation();
        synchronized (monitor) {
            if (closed) {
                return false;
            }
            final EditorUiContributionProvider provider = providers.get(family);
            return provider != null && provider.admission().isAdmittedTo(generation);
        }
    }

    /**
     * Subscribes to the underlying {@link EditorUiHostLifecycle} so UI capability services can
     * notify plugins when required host UI families (such as {@link EditorUiFamily#PANEL} and
     * {@link EditorUiFamily#MENU}) become ready. When backed by
     * {@link dev.turboism.ui.host.RuntimeEditorUiHostLifecycle}, transitions are dispatched through
     * the session {@link dev.turboism.core.event.RuntimeEventBroker}.
     *
     * @param listener consumer receiving the current snapshot and subsequent transitions
     * @return a registration whose {@code close()} unsubscribes the listener
     */
    public Registration subscribeHostLifecycle(final java.util.function.Consumer<EditorUiHostSnapshot> listener) {
        Objects.requireNonNull(listener, "listener");
        return hostLifecycle.subscribe(listener);
    }

    /**
     * Subscribes to the underlying {@link EditorUiHostLifecycle} attributed to the calling plugin's
     * {@link dev.turboism.core.event.PluginEventOwnerKey}.
     *
     * @param owner calling plugin event owner key
     * @param listener consumer receiving the current snapshot and subsequent transitions
     * @return a registration whose {@code close()} unsubscribes the listener
     */
    public Registration subscribeHostLifecycle(
            final dev.turboism.core.event.PluginEventOwnerKey owner,
            final java.util.function.Consumer<EditorUiHostSnapshot> listener) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(listener, "listener");
        return hostLifecycle.subscribe(owner, listener);
    }

    /**
     * Subscribes to the shared host readiness surface observer managed by the underlying
     * {@link EditorUiHostLifecycle}.
     *
     * @param owner optional calling plugin event owner key, or {@code null} for runtime-internal attribution
     * @param listener invoked when a host readiness surface is observed before target readiness
     * @return a registration whose {@code close()} unsubscribes the listener
     */
    public Registration subscribeHostReadinessSurface(
            final dev.turboism.core.event.PluginEventOwnerKey owner, final Runnable listener) {
        Objects.requireNonNull(listener, "listener");
        return hostLifecycle.subscribeReadinessSurface(owner, listener);
    }

    /**
     * Owner-scoped handle for host lifecycle and readiness surface subscriptions, keeping
     * {@code dev.turboism.ui} decoupled from {@code dev.turboism.core.event}.
     */
    public interface HostReadinessBinding {

        /**
         * Subscribes to host lifecycle transitions using this binding's owner attribution.
         *
         * @param listener consumer receiving host snapshots
         * @return registration whose {@code close()} unsubscribes
         */
        Registration subscribeLifecycle(java.util.function.Consumer<EditorUiHostSnapshot> listener);

        /**
         * Subscribes to the shared host readiness surface observer using this binding's owner attribution.
         *
         * @param listener callback invoked when a host readiness surface is observed before target readiness
         * @return registration whose {@code close()} unsubscribes
         */
        Registration subscribeReadinessSurface(Runnable listener);
    }

    /**
     * Returns a {@link HostReadinessBinding} scoped to the given optional plugin event owner key.
     *
     * @param owner optional plugin event owner key, or {@code null} for runtime-internal attribution
     * @return a host readiness binding delegating to this authority
     */
    public HostReadinessBinding bindHostReadiness(final dev.turboism.core.event.PluginEventOwnerKey owner) {
        return new HostReadinessBinding() {
            @Override
            public Registration subscribeLifecycle(final java.util.function.Consumer<EditorUiHostSnapshot> listener) {
                return owner != null ? subscribeHostLifecycle(owner, listener) : subscribeHostLifecycle(listener);
            }

            @Override
            public Registration subscribeReadinessSurface(final Runnable listener) {
                return subscribeHostReadinessSurface(owner, listener);
            }
        };
    }

    @Override
    public void close() {
        final List<Registration> registrations;
        synchronized (monitor) {
            if (closed) {
                return;
            }
            closed = true;
            registrations = new ArrayList<>(nativeRegistrations.values());
            nativeRegistrations.clear();
            providers.clear();
            contributions.clear();
            failures.clear();
        }
        RuntimeException first = Registrations.closeReverseReturningFirst(registrations);
        try {
            lifecycleRegistration.close();
        } catch (RuntimeException exception) {
            first = append(first, exception);
        }
        if (first != null) {
            throw first;
        }
    }

    private void onHostChanged(final EditorUiHostSnapshot snapshot) {
        final List<EditorUiFamily> families;
        synchronized (monitor) {
            if (closed) {
                return;
            }
            families = new ArrayList<>(providers.keySet());
        }
        RuntimeException first = null;
        for (EditorUiFamily family : families) {
            try {
                if (snapshot.isReady(family)) {
                    reconcile(family);
                } else {
                    closeNative(family);
                }
            } catch (RuntimeException exception) {
                first = append(first, exception);
            }
        }
        if (first != null) {
            throw first;
        }
    }

    private void reconcile(final EditorUiFamily family) {
        // A deferred window arms families instead of realizing them: the caller has already
        // stated that its contribution only needs to be logically visible now. Startup uses this
        // to collapse one host-EDT round trip per plugin per family into one per family, which is
        // safe by the same contract that lets a coalesced caller return before realization.
        synchronized (monitor) {
            if (deferDepth > 0) {
                deferredFamilies.add(family);
                return;
            }
        }
        reconcileNow(family);
    }

    /**
     * Defers family reconciliation until the returned scope is closed, then flushes every family
     * that was armed.
     *
     * <p>Reconciles arriving inside the window are only recorded and armed; the outermost close
     * realizes them once per family. This is the startup shape: dozens of plugins contribute while
     * the host thread is busy booting, and paying one round trip per plugin per family dominated
     * the load window. Contributions stay visible through {@link #contributions(EditorUiFamily)}
     * immediately, and a family that fails at flush records its failure through
     * {@link #lastFailure(EditorUiFamily)} — exactly the contract a coalesced reconcile already
     * has.</p>
     *
     * @return a scope whose close flushes the armed families; nested scopes flush at the outermost
     *     close
     * @throws IllegalStateException if the authority is closed
     */
    public AutoCloseable deferReconciles() {
        synchronized (monitor) {
            requireOpen();
            deferDepth++;
        }
        return new AutoCloseable() {
            private boolean closed;

            @Override
            public void close() throws Exception {
                if (closed) {
                    return;
                }
                closed = true;
                final List<EditorUiFamily> armed;
                synchronized (monitor) {
                    if (--deferDepth > 0) {
                        return;
                    }
                    armed = new ArrayList<>(deferredFamilies);
                    deferredFamilies.clear();
                }
                RuntimeException first = null;
                for (EditorUiFamily family : armed) {
                    try {
                        reconcileNow(family);
                    } catch (RuntimeException failure) {
                        // A deferred caller has already returned; the authority recorded the
                        // provider failure for lastFailure(family), so the flush keeps going and
                        // reports the first one after every family had its chance.
                        first = append(first, failure);
                    }
                }
                if (first != null) {
                    throw first;
                }
            }
        };
    }

    private void reconcileNow(final EditorUiFamily family) {
        // Reconciles of one family are coalesced, not queued: at most one thread runs the
        // remove -> provider -> put sequence at a time, and any request arriving while a pass
        // is in flight only arms `pending` and returns — the active reconciler folds it into
        // its next pass. Blocking here would deadlock against providers that dispatch to the
        // EDT synchronously (EdtDispatch.call): a calling thread parked on a family lock while
        // waiting for the EDT would deadlock with an EDT-side contribute() for the same
        // family. The state monitor only ever guards the two flags, so no lock is held while
        // provider code runs.
        final ReconcileState state = reconcileStates.get(family);
        synchronized (state) {
            state.pending = true;
            if (state.running) {
                return;
            }
            state.running = true;
        }
        try {
            for (; ; ) {
                synchronized (state) {
                    state.pending = false;
                }
                reconcileLocked(family);
                synchronized (state) {
                    // Checking pending and clearing running in the same monitor section keeps
                    // the handoff atomic: a request either arrives before this section and is
                    // observed here, or after it and finds running == false, so that caller
                    // becomes the reconciler itself. No wakeup can be lost.
                    if (!state.pending) {
                        state.running = false;
                        return;
                    }
                }
            }
        } catch (RuntimeException | Error failure) {
            // Only the active reconciler observes provider failure; it stays responsible for
            // propagating it to its own caller (contribute() then rolls back its own logical
            // record as before). Requests that arrived mid-flight keep their pending flag —
            // running is released with pending still armed, so the next request becomes the
            // reconciler and retries instead of the work being silently dropped. Callers
            // whose request was coalesced observe the outcome via lastFailure(family).
            synchronized (state) {
                state.running = false;
            }
            throw failure;
        }
    }

    private void reconcileLocked(final EditorUiFamily family) {
        final EditorUiContributionProvider provider;
        final EditorUiHostSnapshot snapshot;
        final List<EditorUiContribution<?>> familyContributions;
        final Registration existing;
        synchronized (monitor) {
            requireOpen();
            provider = providers.get(family);
            snapshot = hostLifecycle.snapshot();
            familyContributions = contributions.values().stream()
                    .map(StoredContribution::contribution)
                    .filter(value -> value.identity().family() == family)
                    .sorted(CONTRIBUTION_ORDER)
                    .toList();
            existing = nativeRegistrations.remove(family);
        }
        if (provider == null) {
            closeNativeRegistration(family, existing);
            return;
        }
        final EditorUiProviderAdmission admission =
                Objects.requireNonNull(provider.admission(), "provider.admission()");
        if (admission.family() != family) {
            closeNativeRegistration(family, existing);
            recordFailure(new EditorUiContributionFailure(
                    EditorUiContributionFailure.Code.PROVIDER_FAILED,
                    family,
                    "Editor UI provider admission family does not match."));
            return;
        }
        if (!admission.isAdmitted()) {
            closeNativeRegistration(family, existing);
            recordFailure(new EditorUiContributionFailure(
                    admission.failureCode().orElse(EditorUiContributionFailure.Code.MAPPING_NOT_VERIFIED),
                    family,
                    "Editor UI contribution provider is unavailable."));
            return;
        }
        if (!snapshot.isReady(family)) {
            closeNativeRegistration(family, existing);
            return;
        }
        if (!admission.isAdmittedTo(snapshot.generation())) {
            closeNativeRegistration(family, existing);
            recordFailure(new EditorUiContributionFailure(
                    EditorUiContributionFailure.Code.MAPPING_NOT_VERIFIED,
                    family,
                    "Editor UI provider admission is stale for the current host generation."));
            return;
        }
        final Registration nativeRegistration;
        try {
            if (provider.supportsIncrementalReconcile()) {
                nativeRegistration = provider.reconcile(snapshot.generation(), familyContributions, existing);
            } else {
                closeNativeRegistration(family, existing);
                nativeRegistration = familyContributions.isEmpty()
                        ? null
                        : Objects.requireNonNull(
                                provider.apply(snapshot.generation(), familyContributions), "provider.apply()");
            }
        } catch (RuntimeException | Error failure) {
            recordFailure(new EditorUiContributionFailure(
                    EditorUiContributionFailure.Code.PROVIDER_FAILED,
                    family,
                    "Editor UI contribution provider failed safely."));
            throw failure;
        }
        synchronized (monitor) {
            if (closed
                    || providers.get(family) != provider
                    || !hostLifecycle.snapshot().equals(snapshot)) {
                if (nativeRegistration != null) {
                    nativeRegistration.close();
                }
                return;
            }
            if (nativeRegistration != null) {
                nativeRegistrations.put(family, nativeRegistration);
            }
            failures.remove(family);
        }
    }

    private void closeNative(final EditorUiFamily family) {
        final Registration registration;
        synchronized (monitor) {
            registration = nativeRegistrations.remove(family);
        }
        if (registration == null) {
            return;
        }
        try {
            registration.close();
        } catch (RuntimeException | Error failure) {
            recordFailure(new EditorUiContributionFailure(
                    EditorUiContributionFailure.Code.PROVIDER_CLEANUP_FAILED,
                    family,
                    "Editor UI contribution cleanup failed safely."));
            throw failure;
        }
    }

    private void closeNativeRegistration(final EditorUiFamily family, final Registration registration) {
        if (registration == null) {
            return;
        }
        try {
            registration.close();
        } catch (RuntimeException | Error failure) {
            recordFailure(new EditorUiContributionFailure(
                    EditorUiContributionFailure.Code.PROVIDER_CLEANUP_FAILED,
                    family,
                    "Editor UI contribution cleanup failed safely."));
            throw failure;
        }
    }

    private void recordFailure(final EditorUiContributionFailure failure) {
        synchronized (monitor) {
            if (!closed) {
                failures.put(failure.family(), failure);
            }
        }
    }

    private void requireOpen() {
        if (closed) {
            throw new IllegalStateException("Editor UI contribution authority is closed");
        }
    }

    private static RuntimeException append(final RuntimeException first, final RuntimeException next) {
        if (first == null) {
            return next;
        }
        first.addSuppressed(next);
        return first;
    }

    private final class ContributionRegistration implements Registration {
        private final EditorUiContributionIdentity identity;
        private final StoredContribution stored;
        private boolean closed;

        private ContributionRegistration(final EditorUiContributionIdentity identity, final StoredContribution stored) {
            this.identity = identity;
            this.stored = stored;
        }

        @Override
        public void close() {
            synchronized (monitor) {
                if (closed) {
                    return;
                }
                closed = true;
                contributions.remove(identity, stored);
            }
            reconcile(identity.family());
        }
    }

    private record StoredContribution(EditorUiContribution<?> contribution) {
        private StoredContribution {
            contribution = Objects.requireNonNull(contribution, "contribution");
        }
    }

    /**
     * Coalescing slot for one family's reconcile requests. Both flags are guarded by the
     * instance's own monitor, which is never held across a provider call.
     */
    private static final class ReconcileState {
        private boolean pending;
        private boolean running;
    }
}
