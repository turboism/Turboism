package dev.turboism.exportsettings.dialog;

import dev.turboism.core.runtime.QuiescencePolicy;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.internal.Requirements;
import dev.turboism.sdk.cubism.export.ExportSettingsContribution;
import dev.turboism.sdk.cubism.export.ExportSettingsContributionService;
import dev.turboism.sdk.cubism.export.ExportSettingsDecision;
import dev.turboism.sdk.cubism.export.ProtectedExportContribution;
import dev.turboism.sdk.cubism.export.ProtectedExportPlanner;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.plugin.Registration;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Plugin-scoped inert registry for embedded-model Export Settings contributions.
 *
 * <p>The registry owns one plugin generation. It records contributions keyed by local
 * option id and resolves a host decision without holding its lifecycle lock while plugin
 * code runs. A selected option is deliberately rejected in this foundation slice, even
 * when its callback asks to proceed unchanged.</p>
 */
public final class RuntimeExportSettingsContributionRegistry
        implements ExportSettingsContributionService, AutoCloseable {

    /** Bounded rejection identities surfaced through the runtime decision boundary. */
    static final String STALE_GENERATION_KEY = "export-settings.stale-generation";

    static final String RECURSION_KEY = "export-settings.recursive";
    static final String UNKNOWN_OPTION_KEY = "export-settings.option-unknown";
    static final String CALLBACK_FAILED_KEY = "export-settings.callback-failed";
    static final String PROCEED_UNEXPECTED_KEY = "export-settings.proceed-unexpected";
    static final String CALLBACK_DRAIN_TIMEOUT_KEY = "export-settings.callback-drain-timeout";
    private static final QuiescencePolicy DEFAULT_CLOSE_POLICY = new QuiescencePolicy(Duration.ofSeconds(5));
    static final String CALLBACK_ACTIVE_DURING_SCOPE_CLOSE_KEY = "export-settings.callback-active-during-scope-close";

    private final QuiescencePolicy closePolicy;
    private final String pluginId;
    private final long generation;
    private final Object lifecycleLock = new Object();
    private final Map<String, ContributionEntry> contributions = new LinkedHashMap<>();
    private final ThreadLocal<Integer> callbackDepth = ThreadLocal.withInitial(() -> 0);
    private boolean closed;
    private int activeCallbacks;
    private boolean closeReturnedReentrantly;
    private boolean closeDrainTimedOut;
    private boolean closeDrainInterrupted;

    /**
     * Creates a new {@code RuntimeExportSettingsContributionRegistry} instance.
     *
     * @param pluginId the plugin id
     * @param generation the generation
     */
    public RuntimeExportSettingsContributionRegistry(final String pluginId, final long generation) {
        this(pluginId, generation, DEFAULT_CLOSE_POLICY);
    }

    /**
     * Creates a contribution registry with an explicit callback drain bound.
     *
     * @param pluginId the plugin id
     * @param generation the generation
     * @param closePolicy the close policy
     */
    public RuntimeExportSettingsContributionRegistry(
            final String pluginId, final long generation, final QuiescencePolicy closePolicy) {
        this.closePolicy = Objects.requireNonNull(closePolicy, "closePolicy");
        this.pluginId = Requirements.text(pluginId, "pluginId");
        if (generation < 0L) {
            throw new IllegalArgumentException("generation must not be negative");
        }
        this.generation = generation;
    }

    @Override
    public Registration contribute(final ExportSettingsContribution contribution) {
        return register(Objects.requireNonNull(contribution, "contribution"), null);
    }

    @Override
    public Registration contributeProtectedExport(final ProtectedExportContribution contribution) {
        final ProtectedExportContribution requested = Objects.requireNonNull(contribution, "contribution");
        return register(
                new ExportSettingsContribution(requested.optionId(), requested.labelKey(), requested.callback()),
                requested.planner());
    }

    private Registration register(final ExportSettingsContribution requested, final ProtectedExportPlanner planner) {
        final ContributionEntry entry = new ContributionEntry(requested, planner);
        synchronized (lifecycleLock) {
            if (closed) {
                throw new IllegalStateException("export settings contribution registry is closed");
            }
            if (contributions.putIfAbsent(requested.optionId(), entry) != null) {
                throw new IllegalArgumentException("duplicate export settings option id: " + requested.optionId());
            }
        }
        return new Registration() {
            private final AtomicBoolean registrationClosed = new AtomicBoolean();

            @Override
            public void close() {
                if (!registrationClosed.compareAndSet(false, true)) {
                    return;
                }
                synchronized (lifecycleLock) {
                    contributions.remove(requested.optionId(), entry);
                }
            }
        };
    }

    /**
     * The protected-export planner of one contributed option, or empty when the option was
     * registered as a plain contribution or the registry is closed.
     *
     * <p>The orchestrator resolves the planner here rather than capturing it at plugin load
     * time: only a live, still-registered contribution may plan an armed session.</p>
     */
    Optional<ProtectedExportPlanner> protectedExportPlanner(final String optionId) {
        Objects.requireNonNull(optionId, "optionId");
        synchronized (lifecycleLock) {
            if (closed) {
                return Optional.empty();
            }
            final ContributionEntry entry = contributions.get(optionId);
            return entry == null ? Optional.empty() : Optional.ofNullable(entry.planner());
        }
    }

    /** Returns the exact plugin id owned by this registry. */
    String pluginId() {
        return pluginId;
    }

    /** The generation token captured by the host flow and required by {@link #invoke}. */
    long generation() {
        return generation;
    }

    /**
     * Inert decision invocation for the future host orchestration phase.
     *
     * <p>An unselected option bypasses callbacks and returns {@code PROCEED_UNCHANGED},
     * preserving native passthrough. A selected option obtains a callback execution lease,
     * invokes plugin code outside {@code lifecycleLock}, and rechecks the registration under
     * that lock. Every selected result is still rejected in this slice.</p>
     */
    // Reference equality checks whether the active contribution snapshot changed under lock.
    @SuppressWarnings("ReferenceEquality")
    ExportSettingsDecision invoke(
            final String optionId,
            final boolean selected,
            final String documentId,
            final ModelId modelId,
            final long expectedGeneration) {
        Objects.requireNonNull(optionId, "optionId");
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(modelId, "modelId");

        final ContributionEntry entry;
        final int previousDepth;
        synchronized (lifecycleLock) {
            if (closed || expectedGeneration != generation) {
                return ExportSettingsDecision.reject(STALE_GENERATION_KEY);
            }
            if (!selected) {
                return ExportSettingsDecision.proceedUnchanged();
            }
            previousDepth = callbackDepth.get();
            if (previousDepth > 0) {
                return ExportSettingsDecision.reject(RECURSION_KEY);
            }
            entry = contributions.get(optionId);
            if (entry == null) {
                return ExportSettingsDecision.reject(UNKNOWN_OPTION_KEY);
            }
            callbackDepth.set(previousDepth + 1);
            activeCallbacks++;
        }

        ExportSettingsDecision callbackDecision = null;
        Throwable callbackFailure = null;
        try {
            try {
                callbackDecision = entry.contribution().callback().decide(true, documentId, modelId);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                callbackFailure = failure;
            }
        } finally {
            if (previousDepth == 0) {
                callbackDepth.remove();
            } else {
                callbackDepth.set(previousDepth);
            }
        }

        synchronized (lifecycleLock) {
            final ExportSettingsDecision result;
            if (closed || expectedGeneration != generation || contributions.get(optionId) != entry) {
                result = ExportSettingsDecision.reject(STALE_GENERATION_KEY);
            } else if (callbackFailure != null || callbackDecision == null) {
                result = ExportSettingsDecision.reject(CALLBACK_FAILED_KEY);
            } else if (callbackDecision.outcome() == ExportSettingsDecision.Outcome.PROCEED_UNCHANGED) {
                result = ExportSettingsDecision.reject(PROCEED_UNEXPECTED_KEY);
            } else {
                result = callbackDecision;
            }
            activeCallbacks--;
            lifecycleLock.notifyAll();
            return result;
        }
    }

    /** Immutable ordered snapshot of the currently contributed options. */
    List<ExportSettingsContribution> snapshotContributions() {
        synchronized (lifecycleLock) {
            return contributions.values().stream()
                    .map(ContributionEntry::contribution)
                    .toList();
        }
    }

    /**
     * Runtime-only lifecycle evidence for integration and shutdown diagnostics. The reentrant and
     * drain-failure flags are sticky so a direct callback close is never reported as a quiet
     * successful teardown.
     *
     * @param closed whether closed is enabled
     * @param activeCallbacks the active callbacks
     * @param closeReturnedReentrantly whether close returned reentrantly is enabled
     * @param closeDrainTimedOut whether close drain timed out is enabled
     * @param closeDrainInterrupted whether close drain interrupted is enabled
     */
    public record LifecycleSnapshot(
            boolean closed,
            int activeCallbacks,
            boolean closeReturnedReentrantly,
            boolean closeDrainTimedOut,
            boolean closeDrainInterrupted) {}

    /**
     * Returns a synchronized snapshot without exposing plugin callback state or host objects.
     *
     * @return the lifecycle snapshot
     */
    public LifecycleSnapshot lifecycleSnapshot() {
        synchronized (lifecycleLock) {
            return new LifecycleSnapshot(
                    closed, activeCallbacks, closeReturnedReentrantly, closeDrainTimedOut, closeDrainInterrupted);
        }
    }

    /**
     * Scope closeable for the preview composition. It is registered after every other plugin
     * closeable, so a callback that re-enters unload fails scope disposal before the shutdown
     * stages are allowed to release the plugin classloader.
     *
     * @return the scope close guard
     */
    public AutoCloseable scopeCloseGuard() {
        return () -> {
            close();
            final LifecycleSnapshot snapshot = lifecycleSnapshot();
            if (snapshot.activeCallbacks() > 0 || snapshot.closeReturnedReentrantly()) {
                throw new IllegalStateException(CALLBACK_ACTIVE_DURING_SCOPE_CLOSE_KEY);
            }
            if (snapshot.closeDrainTimedOut() || snapshot.closeDrainInterrupted()) {
                throw new IllegalStateException(CALLBACK_DRAIN_TIMEOUT_KEY);
            }
        };
    }

    /**
     * Plugin scope cleanup. New callbacks are rejected immediately; an already leased
     * callback is allowed to finish, with a bounded drain for a different closing thread.
     * A callback-thread close returns directly and leaves sticky lifecycle evidence for the
     * scope guard and later shutdown diagnostics.
     */
    @Override
    public void close() {
        synchronized (lifecycleLock) {
            if (closed) {
                return;
            }
            closed = true;
            contributions.clear();
            lifecycleLock.notifyAll();
            if (callbackDepth.get() > 0) {
                closeReturnedReentrantly = true;
                return;
            }
            final long deadline = System.nanoTime() + closePolicy.timeout().toNanos();
            while (activeCallbacks > 0) {
                final long remainingNanos = deadline - System.nanoTime();
                if (remainingNanos <= 0L) {
                    closeDrainTimedOut = true;
                    throw new IllegalStateException(CALLBACK_DRAIN_TIMEOUT_KEY);
                }
                try {
                    final long millis = Math.max(1L, remainingNanos / 1_000_000L);
                    // ast-grep-ignore: no-sleep-polling-loop (deadline-bounded callback drain wait on close)
                    lifecycleLock.wait(millis);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    closeDrainInterrupted = true;
                    throw new IllegalStateException(CALLBACK_DRAIN_TIMEOUT_KEY, interrupted);
                }
            }
        }
    }

    private record ContributionEntry(ExportSettingsContribution contribution, ProtectedExportPlanner planner) {
        private ContributionEntry {
            Objects.requireNonNull(contribution, "contribution");
        }
    }
}
