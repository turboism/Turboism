package dev.turboism.bootstrap.policy;

import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.VerifiedInstall;
import dev.turboism.bootstrap.weave.WeaveDeferral;
import dev.turboism.runtime.log.RuntimeDiagnostics;

/**
 * Base for the native optimization hooks that install after the exact host is
 * admitted but before the preview runtime starts, because runtime startup can
 * already open and decode the initial document.
 *
 * <p>Admission is layered exactly as the previous hand-wired agent layered it:
 * {@link #admitted(HookEnvironment)} only carries the full-runtime gate, while
 * {@link #installAdmitted(HookEnvironment)} re-checks the persisted preference
 * and the installer's own verified admission, reporting
 * {@code installation=NOT_ADMITTED} and returning a no-op handle when refused.
 * Installation failures never escape: they are reported as
 * {@code installation=FAILED} and leave the hook uninstalled, so a failed
 * optimization can never stop official startup.</p>
 *
 * <p>The completion flag kept here is per start attempt, matching the
 * premain mesh-mirror contributor precedent; the close handle itself owns no
 * protocol line because these hooks do not close on the process-exit path.</p>
 */
public abstract class NativeOptimizationHookContributor implements ReportedHookContributor {

    private final String protocolId;
    private final String policyId;
    private boolean complete;
    private AutoCloseable installedHandle;
    private String refusalReason = "not-admitted";
    private static final AutoCloseable NOT_INSTALLED = () -> {};

    /** Refusal code a hook reports when its persisted preference is off. */
    static final String REFUSED_PREFERENCE_DISABLED = "preference-disabled";

    /**
     * Creates a native optimization hook contributor whose policy id matches its protocol id.
     *
     * @param protocolId diagnostics and reporting protocol identifier
     */
    protected NativeOptimizationHookContributor(final String protocolId) {
        this(protocolId, protocolId);
    }

    NativeOptimizationHookContributor(final String protocolId, final String policyId) {
        this.protocolId = protocolId;
        this.policyId = policyId;
    }

    @Override
    public final String id() {
        return protocolId;
    }

    @Override
    public final String policyId() {
        return policyId;
    }

    @Override
    public final Phase phase() {
        return Phase.HOST_RESOLVED;
    }

    /**
     * The verified family installs through {@link WeaveDeferral}, so binding its host classes and
     * member handles may run concurrently while the retransformation stays in hook order.
     */
    @Override
    public final boolean defersWeave() {
        return true;
    }

    @Override
    public final boolean admitted(final HookEnvironment environment) {
        final boolean admitted = environment.runtimeSliceAdmitted(HOOK_SLICE);
        if (!admitted) {
            dev.turboism.config.NativeOptimizationDiagnostics.installed(
                    protocolId, "not-installed", "host-not-admitted");
        }
        return admitted;
    }

    @Override
    public final AutoCloseable install(final HookEnvironment environment) {
        complete = false;
        installedHandle = null;
        refusalReason = "not-admitted";
        try {
            final AutoCloseable handle = installAdmitted(environment);
            complete = handle != NOT_INSTALLED;
            installedHandle = complete ? handle : null;
            dev.turboism.config.NativeOptimizationDiagnostics.installed(
                    protocolId, complete ? "installed" : "not-installed", complete ? "verified" : refusalReason);
            if (complete) log(environment, protocolId + " installation=COMPLETE");
            return () -> {
                try {
                    handle.close();
                } finally {
                    complete = false;
                    installedHandle = null;
                    dev.turboism.config.NativeOptimizationDiagnostics.installed(protocolId, "not-installed", "closed");
                }
            };
        } catch (final Throwable failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            dev.turboism.config.NativeOptimizationDiagnostics.installed(
                    protocolId, "failed", failure.getClass().getSimpleName());
            log(
                    environment,
                    protocolId + " installation=FAILED " + failure.getClass().getName() + ": " + failure.getMessage());
            return () -> {};
        }
    }

    @Override
    public final void bind(final HookEnvironment environment) {
        if (complete) {
            if (installedHandle instanceof BindableHandle bindable) {
                bindable.bind(environment);
            }
            log(environment, protocolId + " installation=COMPLETE phase=runtime-ready");
        }
    }

    /**
     * Root-package lifecycle handle SPI for hook installers that optionally bind runtime-owned
     * services once {@code KernelRuntime} has started.
     */
    public interface BindableHandle extends AutoCloseable {

        /**
         * Optionally binds runtime-owned services once {@code KernelRuntime} has started.
         *
         * @param environment the runtime-ready hook environment
         */
        default void bind(final HookEnvironment environment) {}
    }

    /**
     * Root-package SPI for verified installers invoked by {@link DeclarativeHooks.DeclarativeHook#verified}.
     */
    public interface VerifiedHook extends BindableHandle {

        /**
         * Re-runs the installer's own reviewed-contract gate against the launch facts.
         *
         * @param context the launch facts for this attempt
         * @return whether this installer's reviewed contract admits the host
         */
        boolean admits(InstallContext context);

        /**
         * Installs the weave through {@link VerifiedInstall}.
         *
         * @throws Exception when the host is admitted but verification, registration,
         *     retransformation, or a post-check fails
         */
        void install() throws Exception;
    }

    /**
     * Runs the preference and verified-installer admission gates and installs
     * the hook. A refused hook reports {@code installation=NOT_ADMITTED} (where
     * the previous wiring did) and returns a no-op handle.
     *
     * @param environment the resolved host environment
     * @return the verified installer close handle, or a no-op
     * @throws Exception when installation fails
     */
    protected abstract AutoCloseable installAdmitted(final HookEnvironment environment) throws Exception;

    /**
     * Every native optimization contract is recovered against the host's
     * editor-model classes; the slice gate only decides whether a hook may attempt
     * its own target proof — {@code ReviewedHostContract} still resolves the actual
     * target class bytes before any transformation.
     */
    public static final String HOOK_SLICE = "editor-model";

    /**
     * Emits an informational bootstrap log line through the runtime diagnostics bridge when available.
     *
     * @param environment active bootstrap hook environment
     * @param line log message line to emit
     */
    public static void log(final HookEnvironment environment, final String line) {
        final var runtime = environment.runtime();
        if (runtime.isEmpty()) {
            RuntimeDiagnostics.info("bootstrap", line);
        } else {
            runtime.get().info("bootstrap", line);
        }
    }

    static void debug(final HookEnvironment environment, final String line) {
        final var runtime = environment.runtime();
        if (runtime.isEmpty()) {
            RuntimeDiagnostics.debug("bootstrap", line);
        } else {
            runtime.get().debug("bootstrap", line);
        }
    }

    /**
     * Records a deferred weave refusal after concurrent bind so diagnostics and bind state stay consistent.
     *
     * @param reason refusal reason code
     */
    public final void markDeferredRefusal(final String reason) {
        complete = false;
        dev.turboism.config.NativeOptimizationDiagnostics.installed(protocolId, "not-installed", reason);
    }

    /** Refuses installation with a diagnostic reason, without reporting completion. */
    final AutoCloseable refused(final String reason) {
        refusalReason = reason;
        return NOT_INSTALLED;
    }

    /**
     * Returns the shared no-op closeable sentinel used when a hook is not installed.
     *
     * @return no-op closeable sentinel
     */
    protected static AutoCloseable noOp() {
        return NOT_INSTALLED;
    }
}
