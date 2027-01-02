package dev.turboism.bootstrap.policy;

import dev.turboism.bootstrap.weave.LoadedBytesCache;
import dev.turboism.bootstrap.weave.VerifiedHookInstallerSupport;
import dev.turboism.bootstrap.weave.WeaveDeferral;

/**
 * Self-describing install-time hook, discovered through the
 * {@code META-INF/turboism/hooks} manifest instead of being wired into the
 * agent by hand.
 *
 * <p>A contributor is a stateless factory descriptor: the agent instantiates
 * it once per start attempt, asks {@link #admitted(HookEnvironment)} whether
 * the hook belongs in this host, and forwards {@link #install(HookEnvironment)}
 * to the verified installer. Install-time state lives in the returned
 * {@link AutoCloseable}, never in the contributor.</p>
 *
 * <p>Known exception: {@link Phase#PREMAIN} transformer hooks whose installer
 * must stay reachable from the agent's runtime-start failure and
 * duplicate-runtime paths keep a {@code CURRENT} static reference on their
 * verified installer ({@link dev.turboism.bootstrap.installer.mesh.VerifiedMeshMirrorHookInstaller#CURRENT},
 * {@link dev.turboism.bootstrap.installer.warp.VerifiedWarpAltMirrorHookInstaller#CURRENT}). Those contributors also carry
 * two identities by design: {@link #id()} is the report label, while the
 * startup-policy toggle lives on the contributor's own {@code HOOK_ID}
 * constant. Adding a hook still means adding a manifest line; this hand-off is
 * the only case where the agent touches contributor internals.</p>
 */
public interface HookContributor {

    /**
     * @return the stable hook identity used in logs and cleanup ordering
     */
    String id();

    /**
     * The point in the bootstrap sequence where {@link #install(HookEnvironment)}
     * runs.
     */
    enum Phase {
        /**
         * Runs in premain/agentmain before the Cubism host class is located.
         * The environment carries no located host and no runtime.
         */
        PREMAIN,

        /**
         * Runs after the host class is located and verified, before the preview
         * runtime starts.
         */
        HOST_RESOLVED,

        /**
         * Runs after host services are prepared, before plugin initialization.
         */
        RUNTIME_STARTED
    }

    /**
     * @return the phase this hook installs in
     */
    Phase phase();

    /**
     * Decides whether the hook should be installed for the current host and
     * policy. Admission is fail-closed: returning {@code false} or throwing
     * from {@link #install(HookEnvironment)} leaves the hook uninstalled.
     *
     * @param environment the resolved bootstrap environment for this phase
     * @return {@code true} when the hook should be installed
     */
    boolean admitted(HookEnvironment environment);

    /**
     * Installs the hook.
     *
     * @param environment the resolved bootstrap environment for this phase
     * @return the handle the agent closes on shutdown; never {@code null}
     * @throws Exception when installation fails closed
     */
    AutoCloseable install(HookEnvironment environment) throws Exception;

    /**
     * The operator-facing hook identifier the startup policy's kill switch
     * ({@code hooks.disabledIds}) matches. It is deliberately separate from
     * {@link #id()}, which is a report label: contributors that already carry a
     * catalog-style policy id ({@code HOOK_ID}/{@code HOOK_POLICY_ID}, or the
     * verified installer's {@code HOOK_ID}) return that id here so a single
     * documented identifier disables the hook.
     *
     * @return the hook id {@code hooks.disabledIds} entries are compared
     *     against; defaults to {@link #id()}
     */
    default String policyId() {
        return id();
    }

    /**
     * Whether this hook must still install while safe mode is active. Safe
     * mode exists to run the host with the smallest possible instrumentation
     * surface, so the default is {@code false}; only lifecycle plumbing whose
     * absence would leave plugin callbacks silent or document-bound state
     * uncleaned (today: project lifecycle) should override this. The explicit
     * {@code hooks.disabledIds} kill switch still applies to required hooks.
     *
     * @return {@code true} when safe mode must not skip this hook
     */
    default boolean requiredInSafeMode() {
        return false;
    }

    /**
     * @return catalog hook contracts this contributor owns; failure or cleanup withdraws
     *     dependent Editor capabilities before subsequent SDK calls
     */
    default java.util.Set<String> runtimeHookIds() {
        return java.util.Set.of();
    }

    /**
     * Binds runtime services into a hook that installed in an earlier phase.
     * Runs during {@link Phase#RUNTIME_STARTED}; hooks that install at
     * {@link Phase#RUNTIME_STARTED} never need this.
     *
     * @param environment the runtime-started environment
     * @throws Exception when binding fails closed; the install handle is still
     *     closed by the agent
     */
    default void bind(HookEnvironment environment) throws Exception {}

    /**
     * Whether this contributor binds without weaving, so the phase may prepare it concurrently and
     * retransform afterwards in declaration order. Only the verified family answers {@code true}: it
     * installs through {@link WeaveDeferral}, which keeps the retransformation on the phase thread.
     *
     * @return {@code true} when a parallel binding pass is safe for this hook
     */
    default boolean defersWeave() {
        return false;
    }

    /**
     * Reports whether this contributor may declare any {@link #precaptureTargets(HookEnvironment)}.
     *
     * <p>The pipeline uses this hint to skip the pre-capture pass with zero executor overhead when
     * no contributor in the phase declares pre-capture targets. Defaults to {@code true} so custom
     * and external contributors that override {@link #precaptureTargets(HookEnvironment)} without
     * overriding this method continue to run without silent skipping.</p>
     *
     * <p>Contributors that never declare pre-capture targets should override this method to return
     * {@code false} so the phase pipeline excludes them before submitting work to the phase
     * executor. Returning {@code true} while {@link #precaptureTargets(HookEnvironment)} returns an
     * empty collection remains safe (the pipeline skips retransformation when the union is empty),
     * at the cost of invoking the contributor during pre-capture collection.</p>
     *
     * @return {@code false} only when {@link #precaptureTargets(HookEnvironment)} is guaranteed empty
     */
    default boolean hasPrecaptureTargets() {
        return true;
    }

    /**
     * Optional read-only declaration of already-loaded classes whose bytecode this contributor
     * intends to observe via {@link VerifiedHookInstallerSupport#captureLoadedBytes}.
     *
     * <p>The phase pipeline unions these targets across all admitted contributors before concurrent
     * binding and warms the phase-scoped {@link LoadedBytesCache} in one batched retransformation.
     * Implementations must resolve class names exclusively from reviewed contracts or target
     * definitions, load with {@code initialize = false}, and never trigger retransformation.</p>
     *
     * @param environment the resolved bootstrap environment for this phase
     * @return classes to pre-capture before binding, or an empty collection when none apply
     */
    default java.util.Collection<Class<?>> precaptureTargets(final HookEnvironment environment) {
        return java.util.List.of();
    }

    /**
     * @return {@code true} when the returned handle also closes on the
     *     process-exit path (before {@code runtime.closeForProcessExit()}),
     *     matching the hooks the pre-registry agent tore down with a
     *     {@code cleanup=COMPLETE phase=...} report line
     */
    default boolean closesOnProcessExit() {
        return false;
    }
}
