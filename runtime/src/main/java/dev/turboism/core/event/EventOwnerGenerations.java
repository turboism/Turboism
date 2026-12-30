package dev.turboism.core.event;

import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.contract.PluginTask;
import dev.turboism.core.runtime.contract.RuntimeCancellationToken;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.core.runtime.work.PluginExecutorSet;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventThreadAffinity;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;
import javax.swing.SwingUtilities;

/**
 * Owns the admitted plugin generations of one broker session: their lifecycle state, bounded
 * delivery mailboxes, and the executor-set claims that fence a generation's shutdown.
 *
 * <p>Every mutation of one generation's state happens under that generation's own monitor, so the
 * lifecycle machine and its mailbox can never disagree. The monitor is also the wait/notify
 * rendezvous for {@link #awaitQuiescence}, which is why quiescence is expressed as "no drain
 * scheduled and no delivery running" rather than as a counter the caller could race.
 *
 * <p>Executor claims are tracked independently of the owner map on purpose: a failed load closes
 * the owner before its executor release runs, so a release after {@link #close} must still find
 * the claim and shut the set down.
 */
final class EventOwnerGenerations {

    private static final long NANOS_PER_MILLI = 1_000_000L;
    static final String QUIESCE_LISTENER_EVENT_TYPE = "event.quiesce";

    private final RuntimeScheduler scheduler;
    private final int mailboxCapacity;
    private final EventDeliveryDiagnostics diagnostics;
    private final ConcurrentMap<String, AtomicLong> generations = new ConcurrentHashMap<>();
    private final ConcurrentMap<PluginEventOwnerKey, OwnerMailbox> owners = new ConcurrentHashMap<>();
    private final ConcurrentMap<PluginEventOwnerKey, PluginExecutorSet> executorClaims = new ConcurrentHashMap<>();
    private final Object deliveryStateMonitor = new Object();
    private final ThreadLocal<Boolean> cooperativeEdtDraining = new ThreadLocal<>();
    private long stateVersion;

    EventOwnerGenerations(final RuntimeScheduler scheduler, final int mailboxCapacity) {
        this(scheduler, mailboxCapacity, null);
    }

    EventOwnerGenerations(
            final RuntimeScheduler scheduler, final int mailboxCapacity, final EventDeliveryDiagnostics diagnostics) {
        this.scheduler = scheduler;
        this.mailboxCapacity = mailboxCapacity;
        this.diagnostics = diagnostics;
    }

    /** Allocates the next generation number for one plugin identifier. */
    PluginEventOwnerKey nextGeneration(final String pluginId) {
        return new PluginEventOwnerKey(
                pluginId,
                generations
                        .computeIfAbsent(pluginId, ignored -> new AtomicLong())
                        .incrementAndGet());
    }

    /** Registers an admitted generation; a duplicate key is a programming error, not a retry. */
    OwnerMailbox register(final PluginEventOwnerKey key) {
        final OwnerMailbox mailbox = new OwnerMailbox(
                key,
                mailboxCapacity,
                RuntimeEventBroker.OwnerLifecycle.ADMITTED,
                diagnostics,
                this::signalStateChanged);
        if (owners.putIfAbsent(key, mailbox) != null) {
            throw new IllegalStateException("Plugin event owner generation already exists: " + key);
        }
        return mailbox;
    }

    /** Registers the generation-zero owner as already active, which is how integrations join. */
    OwnerMailbox registerActive(final PluginEventOwnerKey key) {
        return owners.computeIfAbsent(
                key,
                ignored -> new OwnerMailbox(
                        key,
                        mailboxCapacity,
                        RuntimeEventBroker.OwnerLifecycle.ACTIVE,
                        diagnostics,
                        this::signalStateChanged));
    }

    /** Removes one generation registration; a stale mailbox never displaces its successor. */
    void unregister(final PluginEventOwnerKey key, final OwnerMailbox mailbox) {
        owners.remove(key, mailbox);
    }

    /** Returns the registered generation, or {@code null} when it was never admitted or is closed. */
    OwnerMailbox find(final PluginEventOwnerKey owner) {
        return owners.get(Objects.requireNonNull(owner, "owner"));
    }

    OwnerMailbox require(final PluginEventOwnerKey owner) {
        final PluginEventOwnerKey key = Objects.requireNonNull(owner, "owner");
        final OwnerMailbox mailbox = owners.get(key);
        if (mailbox == null) {
            throw new IllegalStateException("Unknown plugin event owner: " + key);
        }
        return mailbox;
    }

    /**
     * Requires a generation that may still accept subscriptions. Staged generations accept routes
     * before they are active so enabling can register subscribers without a second window.
     */
    PluginEventOwnerKey requireSubscribable(final PluginEventOwnerKey owner) {
        final OwnerMailbox mailbox = require(owner);
        synchronized (mailbox.monitor()) {
            requireSubscribable(mailbox);
        }
        return owner;
    }

    /** Requires that {@code mailbox} is in a subscribable lifecycle state; caller must hold {@code mailbox.monitor()}. */
    void requireSubscribable(final OwnerMailbox mailbox) {
        final RuntimeEventBroker.OwnerLifecycle current = mailbox.lifecycle();
        if (current != RuntimeEventBroker.OwnerLifecycle.ADMITTED
                && current != RuntimeEventBroker.OwnerLifecycle.INITIALIZING
                && current != RuntimeEventBroker.OwnerLifecycle.ENABLING
                && current != RuntimeEventBroker.OwnerLifecycle.ACTIVE) {
            throw new IllegalStateException(
                    "Plugin event owner does not accept subscriptions: " + mailbox.key() + " state=" + current);
        }
    }

    /** Requires a generation that may still publish or observe events for the named operation. */
    OwnerMailbox requireActive(final PluginEventOwnerKey owner, final String operation) {
        final OwnerMailbox mailbox = require(owner);
        synchronized (mailbox.monitor()) {
            final RuntimeEventBroker.OwnerLifecycle current = mailbox.lifecycle();
            if (current != RuntimeEventBroker.OwnerLifecycle.ACTIVE
                    && current != RuntimeEventBroker.OwnerLifecycle.ENABLING
                    && current != RuntimeEventBroker.OwnerLifecycle.INITIALIZING) {
                throw new IllegalStateException(
                        "Plugin event owner cannot " + operation + ": " + owner + " state=" + current);
            }
        }
        return mailbox;
    }

    void beginInitializing(final PluginEventOwnerKey owner) {
        final OwnerMailbox mailbox = require(owner);
        synchronized (mailbox.monitor()) {
            if (mailbox.lifecycle() != RuntimeEventBroker.OwnerLifecycle.ADMITTED) {
                throw new IllegalStateException(
                        "Plugin event owner cannot begin initializing: " + owner + " state=" + mailbox.lifecycle());
            }
            mailbox.lifecycle(RuntimeEventBroker.OwnerLifecycle.INITIALIZING);
        }
    }

    void beginEnabling(final PluginEventOwnerKey owner) {
        final OwnerMailbox mailbox = require(owner);
        synchronized (mailbox.monitor()) {
            if (mailbox.lifecycle() != RuntimeEventBroker.OwnerLifecycle.INITIALIZING) {
                throw new IllegalStateException(
                        "Plugin event owner cannot begin enabling: " + owner + " state=" + mailbox.lifecycle());
            }
            mailbox.lifecycle(RuntimeEventBroker.OwnerLifecycle.ENABLING);
        }
    }

    /**
     * Activates a staged generation. {@code activationHook} runs inside the owner monitor before
     * the lifecycle flips, so route activation and the state change stay one atomic step.
     */
    void activate(final PluginEventOwnerKey owner, final Runnable activationHook) {
        final OwnerMailbox mailbox = require(owner);
        synchronized (mailbox.monitor()) {
            final RuntimeEventBroker.OwnerLifecycle current = mailbox.lifecycle();
            if (current != RuntimeEventBroker.OwnerLifecycle.ADMITTED
                    && current != RuntimeEventBroker.OwnerLifecycle.ENABLING) {
                throw new IllegalStateException("Plugin event owner cannot activate: " + owner + " state=" + current);
            }
            activationHook.run();
            mailbox.lifecycle(RuntimeEventBroker.OwnerLifecycle.ACTIVE);
        }
    }

    /**
     * Stops new deliveries and cancels the queued ones.
     *
     * @return {@code true} when this call performed the transition, so the caller removes the
     *     generation's routes exactly once; {@code false} for an unknown or already closing owner
     */
    boolean beginClosing(final PluginEventOwnerKey owner) {
        final OwnerMailbox mailbox = owners.get(Objects.requireNonNull(owner, "owner"));
        if (mailbox == null) {
            return false;
        }
        final List<Runnable> listeners;
        synchronized (mailbox.monitor()) {
            final RuntimeEventBroker.OwnerLifecycle current = mailbox.lifecycle();
            if (current == RuntimeEventBroker.OwnerLifecycle.CLOSING
                    || current == RuntimeEventBroker.OwnerLifecycle.QUIESCED
                    || current == RuntimeEventBroker.OwnerLifecycle.CLOSED) {
                return false;
            }
            mailbox.lifecycle(RuntimeEventBroker.OwnerLifecycle.CLOSING);
            mailbox.cancelPending();
            listeners = mailbox.takeQuiesceListenersIfReady();
        }
        signalStateChanged();
        mailbox.runQuiesceListeners(listeners);
        return true;
    }

    /**
     * Registers a non-blocking callback invoked once the generation is quiescent in
     * {@code CLOSING}, or has entered {@code QUIESCED} / {@code CLOSED}.
     */
    void whenQuiesced(final PluginEventOwnerKey owner, final Runnable callback) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(callback, "callback");
        final OwnerMailbox mailbox = owners.get(owner);
        if (mailbox == null) {
            OwnerMailbox.runQuiesceListeners(owner, diagnostics, List.of(callback));
            return;
        }
        final boolean fireNow;
        synchronized (mailbox.monitor()) {
            if (mailbox.isQuiescedOrClosed()) {
                fireNow = true;
            } else {
                mailbox.addQuiesceListener(callback);
                fireNow = false;
            }
        }
        if (fireNow) {
            mailbox.runQuiesceListeners(List.of(callback));
        }
    }

    /**
     * Registers one {@link dev.turboism.sdk.event.EventThreadAffinity#UI} delivery that has been
     * handed off to the Swing EDT, updating the owner mailbox's pending EDT queue and waking any
     * thread waiting for quiescence or cooperative EDT drain progress.
     */
    PendingEdtDelivery registerEdtDelivery(final OwnerMailbox mailbox, final Runnable deliveryAction) {
        final PendingEdtDelivery pending = new PendingEdtDelivery(
                Objects.requireNonNull(mailbox, "mailbox"), Objects.requireNonNull(deliveryAction, "deliveryAction"));
        mailbox.scheduleEdtDelivery(pending);
        return pending;
    }

    /**
     * Waits until the generation has no scheduled drain and no running delivery. When called on
     * the Swing EDT, cooperatively executes any pending EDT deliveries for {@code owner} inline so
     * plugin unload or deactivation on the EDT cannot self-deadlock.
     *
     * @return {@code false} when the timeout elapsed first; the caller keeps ownership of the
     *     interrupted flag so a timed-out wait never loses an interrupt
     */
    boolean awaitQuiescence(final PluginEventOwnerKey owner, final Duration timeout) {
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must not be negative");
        }
        final OwnerMailbox mailbox = owners.get(Objects.requireNonNull(owner, "owner"));
        if (mailbox == null) {
            return true;
        }
        final long deadline = System.nanoTime() + timeout.toNanos();
        final List<Runnable> fastListeners;
        synchronized (mailbox.monitor()) {
            final RuntimeEventBroker.OwnerLifecycle current = mailbox.lifecycle();
            if (current != RuntimeEventBroker.OwnerLifecycle.CLOSING
                    && current != RuntimeEventBroker.OwnerLifecycle.QUIESCED
                    && current != RuntimeEventBroker.OwnerLifecycle.CLOSED) {
                throw new IllegalStateException("Plugin event owner must begin closing before quiescence: " + owner);
            }
            if (mailbox.quiescent()) {
                fastListeners = completeQuiescenceLocked(mailbox);
            } else {
                fastListeners = null;
            }
        }
        if (fastListeners != null) {
            mailbox.runQuiesceListeners(fastListeners);
            return true;
        }
        if (!awaitUntil(
                deadline, () -> isMailboxQuiescent(mailbox), limit -> drainPendingEdtDeliveries(mailbox, limit))) {
            return false;
        }
        final List<Runnable> listeners;
        synchronized (mailbox.monitor()) {
            if (!mailbox.quiescent()) {
                return false;
            }
            listeners = completeQuiescenceLocked(mailbox);
        }
        mailbox.runQuiesceListeners(listeners);
        return true;
    }

    private static List<Runnable> completeQuiescenceLocked(final OwnerMailbox mailbox) {
        if (mailbox.lifecycle() == RuntimeEventBroker.OwnerLifecycle.CLOSING) {
            mailbox.lifecycle(RuntimeEventBroker.OwnerLifecycle.QUIESCED);
        }
        return mailbox.takeQuiesceListenersIfReady();
    }

    /**
     * Waits up to {@code timeout} for all currently registered owner mailboxes to become quiescent
     * (no queued async deliveries, no active drain, and no pending EDT hand-offs). When called on
     * the Swing EDT, cooperatively drains ready {@link dev.turboism.sdk.event.EventThreadAffinity#UI}
     * deliveries inline across all mailboxes in fair round-robin order while event-driven waiting
     * for background worker drains to complete or hand off additional UI deliveries.
     */
    void awaitPendingDeliveries(final Duration timeout) {
        final long timeoutNanos = Objects.requireNonNull(timeout, "timeout").toNanos();
        if (timeoutNanos <= 0L) {
            return;
        }
        if (SwingUtilities.isEventDispatchThread() && isCooperativeEdtDraining()) {
            return;
        }
        final long deadline = System.nanoTime() + timeoutNanos;
        awaitUntil(deadline, this::allMailboxesQuiescent, this::drainPendingEdtDeliveries);
    }

    private boolean awaitUntil(
            final long deadline, final BooleanSupplier condition, final LongConsumer cooperativeEdtDrain) {
        boolean interrupted = false;
        while (true) {
            final long observedVersion = currentStateVersion();
            if (cooperativeEdtDrain != null && SwingUtilities.isEventDispatchThread() && !isCooperativeEdtDraining()) {
                cooperativeEdtDrain.accept(deadline);
            }
            if (condition.getAsBoolean()) {
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
                return true;
            }
            final long remaining = deadline - System.nanoTime();
            if (remaining <= 0L) {
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
                return false;
            }
            synchronized (deliveryStateMonitor) {
                if (stateVersion != observedVersion) {
                    continue;
                }
                try {
                    // ast-grep-ignore: no-sleep-polling-loop (deadline-bounded quiescence wait)
                    deliveryStateMonitor.wait(remaining / NANOS_PER_MILLI, (int) (remaining % NANOS_PER_MILLI));
                } catch (InterruptedException ignored) {
                    interrupted = true;
                }
            }
        }
    }

    private boolean isCooperativeEdtDraining() {
        return Boolean.TRUE.equals(cooperativeEdtDraining.get());
    }

    private void drainPendingEdtDeliveries(final long deadline) {
        if (deadline - System.nanoTime() <= 0L) {
            return;
        }
        cooperativeEdtDraining.set(Boolean.TRUE);
        try {
            boolean progress;
            do {
                progress = false;
                for (final OwnerMailbox mailbox : owners.values()) {
                    if (deadline - System.nanoTime() <= 0L) {
                        return;
                    }
                    final PendingEdtDelivery pending = mailbox.pollPendingEdtDelivery();
                    if (pending != null) {
                        progress = true;
                        pending.runClaimed();
                    }
                }
            } while (progress);
        } finally {
            cooperativeEdtDraining.remove();
        }
    }

    private void drainPendingEdtDeliveries(final OwnerMailbox mailbox, final long deadline) {
        if (deadline - System.nanoTime() <= 0L) {
            return;
        }
        cooperativeEdtDraining.set(Boolean.TRUE);
        try {
            while (deadline - System.nanoTime() > 0L) {
                final PendingEdtDelivery pending = mailbox.pollPendingEdtDelivery();
                if (pending == null) {
                    return;
                }
                pending.runClaimed();
            }
        } finally {
            cooperativeEdtDraining.remove();
        }
    }

    private boolean allMailboxesQuiescent() {
        for (final OwnerMailbox mailbox : owners.values()) {
            if (!isMailboxQuiescent(mailbox)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isMailboxQuiescent(final OwnerMailbox mailbox) {
        synchronized (mailbox.monitor()) {
            return mailbox.quiescent();
        }
    }

    private long currentStateVersion() {
        synchronized (deliveryStateMonitor) {
            return stateVersion;
        }
    }

    private void signalStateChanged() {
        synchronized (deliveryStateMonitor) {
            stateVersion++;
            deliveryStateMonitor.notifyAll();
        }
    }

    /**
     * Releases one generation registration.
     *
     * @return {@code true} when the generation existed and is now closed, so the caller releases
     *     its routes, permissions, and failure advice
     */
    boolean close(final PluginEventOwnerKey owner) {
        final OwnerMailbox mailbox = owners.get(Objects.requireNonNull(owner, "owner"));
        if (mailbox == null) {
            return false;
        }
        final List<Runnable> listeners;
        synchronized (mailbox.monitor()) {
            final RuntimeEventBroker.OwnerLifecycle current = mailbox.lifecycle();
            if (current != RuntimeEventBroker.OwnerLifecycle.QUIESCED
                    && current != RuntimeEventBroker.OwnerLifecycle.CLOSED) {
                throw new IllegalStateException(
                        "Plugin event owner must quiesce before close: " + owner + " state=" + current);
            }
            mailbox.lifecycle(RuntimeEventBroker.OwnerLifecycle.CLOSED);
            listeners = mailbox.takeQuiesceListenersIfReady();
        }
        mailbox.runQuiesceListeners(listeners);
        owners.remove(owner, mailbox);
        return true;
    }

    RuntimeEventBroker.OwnerLifecycle lifecycle(final PluginEventOwnerKey owner) {
        final OwnerMailbox mailbox = owners.get(Objects.requireNonNull(owner, "owner"));
        if (mailbox == null) {
            return RuntimeEventBroker.OwnerLifecycle.CLOSED;
        }
        synchronized (mailbox.monitor()) {
            return mailbox.lifecycle();
        }
    }

    long droppedDeliveries(final PluginEventOwnerKey owner) {
        final OwnerMailbox mailbox = owners.get(Objects.requireNonNull(owner, "owner"));
        if (mailbox == null) {
            return 0L;
        }
        synchronized (mailbox.monitor()) {
            return mailbox.droppedDeliveries();
        }
    }

    /**
     * Captures the executor set mapped to this generation's plugin id. Idempotent per key: the
     * first claim wins so a re-driven fence never swaps the captured set mid-close.
     */
    void claimExecutors(final PluginEventOwnerKey key) {
        if (scheduler == null) return;
        executorClaims.computeIfAbsent(key, value -> scheduler.claimPluginExecutors(value.pluginId()));
    }

    /**
     * Removes this generation's executor claim and shuts the captured set down through
     * generation-safe compare-and-remove: a set the registry already replaced for a newer
     * generation keeps running, while this generation's own set always dies.
     */
    void releaseExecutors(final PluginEventOwnerKey key) {
        final PluginExecutorSet claimed = executorClaims.remove(key);
        if (claimed != null && scheduler != null) {
            scheduler.releasePluginExecutors(key.pluginId(), claimed);
        }
    }

    /**
     * Removes this generation's executor claim and aborts the captured set without waiting for
     * running work. The owner is already fenced and closed on the failed-load path, so a graceful
     * drain cannot deliver anything and would only delay the caller.
     */
    void discardExecutors(final PluginEventOwnerKey key) {
        final PluginExecutorSet claimed = executorClaims.remove(key);
        if (claimed != null && scheduler != null) {
            scheduler.discardPluginExecutors(key.pluginId(), claimed);
        }
    }

    /** Outcome of admitting one delivery into an owner mailbox. */
    enum EnqueueResult {
        /** The delivery was queued and this call must schedule the drain. */
        SCHEDULE,
        /** The delivery was queued behind an already scheduled drain. */
        QUEUED,
        /** The mailbox was full; the delivery was dropped and counted. */
        SATURATED,
        /** The retained snapshot was already admitted or superseded by a newer sequence. */
        SUPERSEDED,
        /** The owner lifecycle no longer admits deliveries. */
        REJECTED_LIFECYCLE
    }

    /**
     * Idempotent handle for a single {@link dev.turboism.sdk.event.EventThreadAffinity#UI}
     * delivery handed off to the Swing EDT. Ensures the delivery runs at most once regardless of
     * whether {@link SwingUtilities#invokeLater} or a cooperative EDT drain claims it first.
     */
    static final class PendingEdtDelivery {

        private final OwnerMailbox owner;
        private final Runnable deliveryAction;
        private final AtomicBoolean claimed = new AtomicBoolean(false);

        private PendingEdtDelivery(final OwnerMailbox owner, final Runnable deliveryAction) {
            this.owner = owner;
            this.deliveryAction = deliveryAction;
        }

        private boolean markClaimed() {
            return claimed.compareAndSet(false, true);
        }

        /** Executes the delivery if it has not already been claimed by a cooperative EDT drain. */
        void runIfUnclaimed() {
            if (!markClaimed()) {
                return;
            }
            owner.removePendingEdtDelivery(this);
            deliveryAction.run();
        }

        /**
         * Cancels this handle if it has not yet been claimed (used when
         * {@link SwingUtilities#invokeLater} fails to accept the hand-off).
         */
        boolean cancelIfUnclaimed() {
            if (!markClaimed()) {
                return false;
            }
            owner.removePendingEdtDelivery(this);
            return true;
        }

        /** Runs the delivery after the caller has already claimed this handle. */
        void runClaimed() {
            deliveryAction.run();
        }
    }

    /**
     * One generation's bounded mailbox and lifecycle state. All fields are guarded by
     * {@link #monitor}; the accessors that skip the lock are only called while the caller already
     * holds it.
     */
    static final class OwnerMailbox {

        private static final String EVENT_TASK_TYPE = "event.subscribe";
        private static final String DEFAULT_CAPABILITY = "none";
        private static final int DEFAULT_CRITICAL_CAPACITY = 64;

        private final PluginEventOwnerKey key;
        private final PluginTask drainTask;
        private final int mailboxCapacity;
        private final int criticalCapacity;
        private final EventDeliveryDiagnostics diagnostics;
        private final Runnable stateChangeNotifier;
        private final Object monitor = new Object();
        private final ArrayDeque<EventDelivery> criticalMailbox = new ArrayDeque<>();
        private final LinkedHashMap<CoalesceKey, EventDelivery> coalescedMailbox = new LinkedHashMap<>();
        private final ArrayDeque<EventDelivery> normalMailbox = new ArrayDeque<>();
        private final ArrayDeque<PendingEdtDelivery> pendingEdtDeliveries = new ArrayDeque<>();
        private final List<Runnable> quiesceListeners = new ArrayList<>();
        private volatile RuntimeEventBroker.OwnerLifecycle lifecycle;
        private RuntimeCancellationToken drainToken = new RuntimeCancellationToken();
        private boolean drainScheduled;
        private int runningDeliveries;
        private long droppedDeliveries;

        private OwnerMailbox(
                final PluginEventOwnerKey key,
                final int mailboxCapacity,
                final RuntimeEventBroker.OwnerLifecycle lifecycle,
                final EventDeliveryDiagnostics diagnostics,
                final Runnable stateChangeNotifier) {
            this.key = key;
            this.drainTask = new PluginTask(
                    EVENT_TASK_TYPE,
                    key.pluginId(),
                    key.pluginId() + " event generation " + key.generation(),
                    DEFAULT_CAPABILITY);
            this.mailboxCapacity = mailboxCapacity;
            this.criticalCapacity = Math.max(DEFAULT_CRITICAL_CAPACITY, mailboxCapacity);
            this.diagnostics = diagnostics;
            this.stateChangeNotifier = stateChangeNotifier;
            this.lifecycle = lifecycle;
        }

        private record CoalesceKey(
                EventSubscription<? extends EventBus.TurboismEvent> subscription,
                Class<?> concreteEventType,
                RetainedEventKey retentionKey) {}

        PluginEventOwnerKey key() {
            return key;
        }

        PluginTask drainTask() {
            return drainTask;
        }

        Object monitor() {
            return monitor;
        }

        RuntimeEventBroker.OwnerLifecycle lifecycleSnapshot() {
            return lifecycle;
        }

        RuntimeEventBroker.OwnerLifecycle lifecycle() {
            return lifecycle;
        }

        void lifecycle(final RuntimeEventBroker.OwnerLifecycle value) {
            lifecycle = value;
        }

        boolean isDeliverableLifecycle() {
            final RuntimeEventBroker.OwnerLifecycle current = lifecycle;
            return current == RuntimeEventBroker.OwnerLifecycle.ACTIVE
                    || current == RuntimeEventBroker.OwnerLifecycle.ENABLING
                    || current == RuntimeEventBroker.OwnerLifecycle.INITIALIZING;
        }

        /**
         * Admits one delivery into its classified lane under the backpressure contract:
         * critical lifecycle events use an independently reserved lane and dequeue first,
         * coalesced state snapshots overwrite pending copies in O(1) by
         * {@code (subscription, concreteEventType, retentionKey)}, and normal events use the
         * bounded FIFO lane.
         */
        EnqueueResult enqueue(
                final EventDelivery delivery,
                final RuntimeEventContractCatalog.DeliveryLane lane,
                final RetainedEventKey retentionKey,
                final long sequence) {
            return enqueue(delivery, lane, retentionKey, sequence, null);
        }

        EnqueueResult enqueue(
                final EventDelivery delivery,
                final RuntimeEventContractCatalog.DeliveryLane lane,
                final RetainedEventKey retentionKey,
                final long sequence,
                final BooleanSupplier stillRetained) {
            synchronized (monitor) {
                if (!isDeliverableLifecycle()) {
                    return EnqueueResult.REJECTED_LIFECYCLE;
                }
                if (stillRetained != null && !stillRetained.getAsBoolean()) {
                    return EnqueueResult.SUPERSEDED;
                }
                switch (lane) {
                    case CRITICAL -> {
                        if (criticalMailbox.size() >= criticalCapacity) {
                            droppedDeliveries++;
                            return EnqueueResult.SATURATED;
                        }
                        if (isSupersededRetained(delivery, retentionKey, sequence)) {
                            return EnqueueResult.SUPERSEDED;
                        }
                        criticalMailbox.addLast(delivery);
                    }
                    case COALESCED -> {
                        if (isSupersededRetained(delivery, retentionKey, sequence)) {
                            return EnqueueResult.SUPERSEDED;
                        }
                        coalescedMailbox.put(
                                new CoalesceKey(
                                        delivery.subscription(),
                                        delivery.event().getClass(),
                                        retentionKey),
                                delivery);
                    }
                    case NORMAL -> {
                        if (normalMailbox.size() >= mailboxCapacity) {
                            droppedDeliveries++;
                            return EnqueueResult.SATURATED;
                        }
                        if (isSupersededRetained(delivery, retentionKey, sequence)) {
                            return EnqueueResult.SUPERSEDED;
                        }
                        normalMailbox.addLast(delivery);
                    }
                }
                if (drainScheduled) {
                    return EnqueueResult.QUEUED;
                }
                drainScheduled = true;
                drainToken = new RuntimeCancellationToken();
                return EnqueueResult.SCHEDULE;
            }
        }

        /**
         * Clears the claimed retained sequence and drops any queued retained deliveries whose
         * sequence is at most {@code maxEvictedSequence} for {@code (subscription, retentionKey)}
         * under the owner mailbox monitor.
         */
        void evictRetained(
                final EventSubscription<? extends EventBus.TurboismEvent> subscription,
                final RetainedEventKey retentionKey,
                final long maxEvictedSequence) {
            synchronized (monitor) {
                subscription.evictRetainedSequence(retentionKey, maxEvictedSequence);
                criticalMailbox.removeIf(
                        delivery -> delivery.isRetainedReplayFor(subscription, retentionKey, maxEvictedSequence));
                normalMailbox.removeIf(
                        delivery -> delivery.isRetainedReplayFor(subscription, retentionKey, maxEvictedSequence));
                coalescedMailbox
                        .values()
                        .removeIf(delivery -> delivery.isRetainedFor(subscription, retentionKey, maxEvictedSequence));
            }
        }

        private static boolean isSupersededRetained(
                final EventDelivery delivery, final RetainedEventKey retentionKey, final long sequence) {
            return sequence != EventDeliveryPipeline.UNRETAINED_SEQUENCE
                    && !delivery.subscription().claimRetainedSequence(retentionKey, sequence);
        }

        /**
         * Reserves one synchronous delivery slot so quiescence cannot be reported while a
         * transform callback is still running.
         *
         * @return {@code false} when the route does not accept this lifecycle state
         */
        boolean beginSynchronousDeliverySnapshot(
                final EventSubscription<? extends EventBus.TurboismEvent> subscription) {
            return beginSynchronousDeliverySnapshot(
                    subscription, null, EventDeliveryPipeline.UNRETAINED_SEQUENCE, null);
        }

        /**
         * Reserves one synchronous delivery slot and, when {@code sequence} is retained, atomically
         * claims {@code (retentionKey, sequence)} under the owner mailbox monitor so a later
         * activation replay does not duplicate the delivery.
         *
         * @return {@code false} when the route does not accept this lifecycle state or the
         *     retained sequence was already claimed or evicted
         */
        boolean beginSynchronousDeliverySnapshot(
                final EventSubscription<? extends EventBus.TurboismEvent> subscription,
                final RetainedEventKey retentionKey,
                final long sequence,
                final BooleanSupplier stillRetained) {
            synchronized (monitor) {
                if (!subscription.accepts(lifecycle)) {
                    return false;
                }
                if (stillRetained != null && !stillRetained.getAsBoolean()) {
                    return false;
                }
                if (sequence != EventDeliveryPipeline.UNRETAINED_SEQUENCE
                        && !subscription.claimRetainedSequence(retentionKey, sequence)) {
                    return false;
                }
                runningDeliveries++;
                return true;
            }
        }

        RuntimeCancellationToken drainToken() {
            synchronized (monitor) {
                return drainToken;
            }
        }

        /** Takes the next queued delivery in lane priority order, dropping the backlog once closing. */
        EventDelivery nextDelivery() {
            synchronized (monitor) {
                if (!isDeliverableLifecycle()) {
                    dropPending();
                    return null;
                }
                final EventDelivery delivery = pollNextLaneDelivery();
                if (delivery != null) {
                    runningDeliveries++;
                }
                return delivery;
            }
        }

        /**
         * Atomically peeks the next queued delivery in lane priority order and pops it only if its
         * target route has {@link EventThreadAffinity#UI}. Non-UI head deliveries remain untouched
         * so strict lane priority and FIFO ordering are preserved when handing back to a worker.
         */
        EventDelivery nextUiDelivery() {
            synchronized (monitor) {
                if (!isDeliverableLifecycle()) {
                    dropPending();
                    return null;
                }
                final EventDelivery next = peekNextLaneDelivery();
                if (next == null || next.subscription().threadAffinity() != EventThreadAffinity.UI) {
                    return null;
                }
                final EventDelivery delivery = pollNextLaneDelivery();
                if (delivery != null) {
                    runningDeliveries++;
                }
                return delivery;
            }
        }

        private EventDelivery peekNextLaneDelivery() {
            final EventDelivery critical = criticalMailbox.peekFirst();
            if (critical != null) {
                return critical;
            }
            final EventDelivery normal = normalMailbox.peekFirst();
            if (normal != null) {
                return normal;
            }
            final Iterator<EventDelivery> iterator = coalescedMailbox.values().iterator();
            return iterator.hasNext() ? iterator.next() : null;
        }

        private EventDelivery pollNextLaneDelivery() {
            final EventDelivery critical = criticalMailbox.pollFirst();
            if (critical != null) {
                return critical;
            }
            final EventDelivery normal = normalMailbox.pollFirst();
            if (normal != null) {
                return normal;
            }
            final Iterator<Map.Entry<CoalesceKey, EventDelivery>> iterator =
                    coalescedMailbox.entrySet().iterator();
            if (iterator.hasNext()) {
                final EventDelivery coalesced = iterator.next().getValue();
                iterator.remove();
                return coalesced;
            }
            return null;
        }

        private boolean hasPending() {
            return !criticalMailbox.isEmpty() || !normalMailbox.isEmpty() || !coalescedMailbox.isEmpty();
        }

        private void dropPending() {
            droppedDeliveries += criticalMailbox.size() + normalMailbox.size() + coalescedMailbox.size();
            criticalMailbox.clear();
            normalMailbox.clear();
            coalescedMailbox.clear();
        }

        void scheduleEdtDelivery(final PendingEdtDelivery pending) {
            synchronized (monitor) {
                pendingEdtDeliveries.addLast(pending);
                monitor.notifyAll();
            }
            stateChangeNotifier.run();
        }

        void removePendingEdtDelivery(final PendingEdtDelivery pending) {
            synchronized (monitor) {
                pendingEdtDeliveries.remove(pending);
                monitor.notifyAll();
            }
            stateChangeNotifier.run();
        }

        PendingEdtDelivery pollPendingEdtDelivery() {
            synchronized (monitor) {
                while (!pendingEdtDeliveries.isEmpty()) {
                    final PendingEdtDelivery next = pendingEdtDeliveries.pollFirst();
                    if (next.markClaimed()) {
                        return next;
                    }
                }
                return null;
            }
        }

        void deliveryFinished() {
            final List<Runnable> listeners;
            synchronized (monitor) {
                runningDeliveries--;
                monitor.notifyAll();
                listeners = takeQuiesceListenersIfReady();
            }
            stateChangeNotifier.run();
            runQuiesceListeners(listeners);
        }

        /**
         * Ends one drain pass and reschedules when the mailbox refilled while draining, so a
         * delivery enqueued during the last callback is never stranded.
         */
        boolean drainFinished() {
            final List<Runnable> listeners;
            synchronized (monitor) {
                drainScheduled = false;
                if (isDeliverableLifecycle() && hasPending()) {
                    drainScheduled = true;
                    drainToken = new RuntimeCancellationToken();
                    return true;
                }
                monitor.notifyAll();
                listeners = takeQuiesceListenersIfReady();
            }
            stateChangeNotifier.run();
            runQuiesceListeners(listeners);
            return false;
        }

        /** Drops the backlog after the scheduler refused the drain task. */
        void rejectDrain() {
            final List<Runnable> listeners;
            synchronized (monitor) {
                dropPending();
                drainScheduled = false;
                monitor.notifyAll();
                listeners = takeQuiesceListenersIfReady();
            }
            stateChangeNotifier.run();
            runQuiesceListeners(listeners);
        }

        void cancelPending() {
            dropPending();
            drainToken.cancel();
            monitor.notifyAll();
        }

        boolean quiescent() {
            return !drainScheduled && runningDeliveries == 0 && pendingEdtDeliveries.isEmpty();
        }

        boolean isQuiescedOrClosed() {
            return lifecycle == RuntimeEventBroker.OwnerLifecycle.QUIESCED
                    || lifecycle == RuntimeEventBroker.OwnerLifecycle.CLOSED
                    || (lifecycle == RuntimeEventBroker.OwnerLifecycle.CLOSING && quiescent());
        }

        void addQuiesceListener(final Runnable callback) {
            quiesceListeners.add(callback);
        }

        List<Runnable> takeQuiesceListenersIfReady() {
            if (quiesceListeners.isEmpty() || !isQuiescedOrClosed()) {
                return List.of();
            }
            final List<Runnable> snapshot = new ArrayList<>(quiesceListeners);
            quiesceListeners.clear();
            return snapshot;
        }

        void runQuiesceListeners(final List<Runnable> listeners) {
            runQuiesceListeners(key, diagnostics, listeners);
        }

        static void runQuiesceListeners(
                final PluginEventOwnerKey owner,
                final EventDeliveryDiagnostics diagnostics,
                final List<Runnable> listeners) {
            for (Runnable listener : listeners) {
                try {
                    listener.run();
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    if (diagnostics != null) {
                        diagnostics.report(
                                owner,
                                QUIESCE_LISTENER_EVENT_TYPE,
                                RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_FAILED);
                    }
                }
            }
        }

        long droppedDeliveries() {
            return droppedDeliveries;
        }
    }
}
