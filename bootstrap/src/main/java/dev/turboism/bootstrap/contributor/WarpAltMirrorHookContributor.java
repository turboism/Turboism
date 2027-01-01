package dev.turboism.bootstrap.contributor;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.warpalt.WarpAltMirrorHostProfile;
import dev.turboism.bootstrap.HookContributor;
import dev.turboism.bootstrap.HookEnvironment;
import dev.turboism.bootstrap.NativeOptimizationHookContributor;
import dev.turboism.bootstrap.installer.VerifiedWarpAltMirrorHookInstaller;
import dev.turboism.core.lifecycle.CapabilityAdmission;
import dev.turboism.core.lifecycle.PluginAdmissionView;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Declarative contributor for the verified warp alt-symmetry mirror hook. The
 * transformer must be installed before the host's point-move and drag-tick
 * classes load, so it installs in {@link Phase#PREMAIN} from the process
 * classpath, then defines its lazy targets and binds the native bridge once
 * the preview runtime has started and a capability-admitted consumer is
 * present.
 */
public final class WarpAltMirrorHookContributor implements HookContributor {

    private static final String LEGACY_STRIP_MOUNT_METHOD = hostSymbol("legacyStripMountMethod");

    private static final String LEGACY_STRIP_LAZY_ACCESSOR = hostSymbol("legacyStripLazyAccessor");
    private static final String MODERN_STRIP_LAZY_ACCESSOR = hostSymbol("modernStripLazyAccessor");
    private static final String KOTLIN_LAZY_ACCESSOR_DESCRIPTOR = "()Lkotlin/Lazy;";
    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.warp.alt-symmetry";
    /** Active premain installer reference. */
    public static final AtomicReference<AutoCloseable> CURRENT = VerifiedWarpAltMirrorHookInstaller.CURRENT;

    private final AtomicReference<VerifiedWarpAltMirrorHookInstaller> installer = new AtomicReference<>();

    /**
     * Executes {@code hookEnabled}.
     *
     * @param policy the policy
     * @return the result
     */
    public static boolean hookEnabled(final dev.turboism.config.RuntimeStartupConfig policy) {
        return policy != null && policy.hookEnabled(HOOK_ID);
    }

    /**
     * Resolves the reviewed warp-alt profile against the actual artifact: the declared
     * version+build picks its own generation's contract when reviewed, otherwise every
     * generation's pinned classes are tried and exactly one distinct contract must
     * match. The whole-artifact digest attests the snapshot without selecting a version.
     * @param artifact the artifact
     * @return the result
     */
    public static ReviewedHostContract.Resolution<WarpAltMirrorHostProfile> resolveProfile(final Path artifact) {
        return ReviewedHostContract.resolve(
                artifact,
                ReviewedHostContract.candidatesWithMethods(
                        WarpAltMirrorHostProfile.targetClasses(),
                        version -> WarpAltMirrorHostProfile.forReviewedVersion(version)
                                .orElse(null),
                        version -> WarpAltMirrorHostProfile.forReviewedVersion(version)
                                .map(profile -> List.of(
                                        new ReviewedHostContract.MethodSignatureSpec(
                                                profile.pointMoveOwner(),
                                                profile.pointMoveMethod(),
                                                profile.pointMoveDescriptor()),
                                        new ReviewedHostContract.MethodSignatureSpec(
                                                profile.dragTickOwner(),
                                                profile.dragTickMethod(),
                                                profile.dragTickDescriptor()),
                                        new ReviewedHostContract.MethodSignatureSpec(
                                                profile.stripOwner(),
                                                profile.stripMountMethod(),
                                                profile.stripMountDescriptor()),
                                        new ReviewedHostContract.MethodSignatureSpec(
                                                profile.stripOwner(),
                                                LEGACY_STRIP_MOUNT_METHOD.equals(profile.stripMountMethod())
                                                        ? LEGACY_STRIP_LAZY_ACCESSOR
                                                        : MODERN_STRIP_LAZY_ACCESSOR,
                                                KOTLIN_LAZY_ACCESSOR_DESCRIPTOR),
                                        new ReviewedHostContract.MethodSignatureSpec(
                                                profile.stripOwner(),
                                                profile.stripLayoutMethod(),
                                                profile.stripLayoutDescriptor()),
                                        new ReviewedHostContract.MethodSignatureSpec(
                                                profile.greenTickOwner(),
                                                profile.greenTickMethod(),
                                                profile.greenTickDescriptor()),
                                        new ReviewedHostContract.MethodSignatureSpec(
                                                profile.actionDispatchOwner(),
                                                profile.actionDispatchMethod(),
                                                profile.actionDispatchDescriptor()),
                                        new ReviewedHostContract.MethodSignatureSpec(
                                                profile.actionDispatchOwner(),
                                                profile.actionClaimMethod(),
                                                profile.actionClaimDescriptor())))
                                .orElse(List.of())));
    }

    /**
     * Admits the shared hooks for a plugin that owns one of the mirror capabilities, or for a
     * plugin that mounts canvas-top control-strip buttons through the same hooks. Both rows are
     * capability rows, so no plugin id is consulted and either branch is satisfied by a plugin
     * declaring its capability and holding the row's permissions.
     */
    private static boolean admitted(final List<? extends PluginAdmissionView> plugins) {
        return isAdmitted(plugins, CapabilityAdmission.WARP_ALT_MIRROR_HOOKS)
                || isAdmitted(plugins, CapabilityAdmission.VIEW_CONTEXT_MENU_MOUNT);
    }

    private static boolean isAdmitted(final List<? extends PluginAdmissionView> plugins, final String hookId) {
        return !CapabilityAdmission.admitted(plugins, hookId).isEmpty();
    }

    /**
     * Executes {@code closeCurrent}.
     *
     * @param candidate the candidate
     */
    public static void closeCurrent(final VerifiedWarpAltMirrorHookInstaller candidate) {
        VerifiedWarpAltMirrorHookInstaller.closeCurrent(candidate);
    }

    @Override
    public String id() {
        return "TURBOISM_WARP_ALT_MIRROR_HOOK";
    }

    @Override
    public String policyId() {
        return HOOK_ID;
    }

    @Override
    public Phase phase() {
        return Phase.PREMAIN;
    }

    @Override
    public boolean hasPrecaptureTargets() {
        return false;
    }

    @Override
    public Set<String> runtimeHookIds() {
        return Set.of("warp-alt-mirror");
    }

    @Override
    public boolean admitted(final HookEnvironment environment) {
        return hookEnabled(environment.startupPolicy());
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        final Optional<Path> artifact = environment.locateHostArtifact();
        if (artifact.isEmpty()) {
            throw new IllegalStateException(
                    "Warp alt mirror hook unavailable because the host artifact was not admitted");
        }
        final Path hostArtifact = artifact.orElseThrow();
        final ReviewedHostContract.Resolution<WarpAltMirrorHostProfile> resolution = resolveProfile(hostArtifact);
        if (!(resolution instanceof ReviewedHostContract.Bound<WarpAltMirrorHostProfile> bound)
                || !ReviewedHostArtifacts.admitsFullRuntime(bound.sourceVersion())) {
            throw new IllegalStateException("Warp alt mirror host artifact is not runtime-admitted: "
                    + (resolution instanceof ReviewedHostContract.Refused<WarpAltMirrorHostProfile> refused
                            ? refused.reason()
                            : "unsupported host"));
        }
        final WarpAltMirrorHostProfile profile = bound.contract();
        final VerifiedWarpAltMirrorHookInstaller candidate = new VerifiedWarpAltMirrorHookInstaller(
                environment.instrumentation(),
                null,
                hostArtifact.toAbsolutePath().normalize(),
                profile,
                java.util.Set.copyOf(WarpAltMirrorHostProfile.targetClasses().get(bound.sourceVersion())),
                code -> RuntimeDiagnostics.info("warp-alt-mirror", code),
                environment.loadedClasses());
        bound.requireUnchanged(hostArtifact);
        candidate.install();
        try {
            if (!CURRENT.compareAndSet(null, candidate)) {
                throw new IllegalStateException("Warp alt mirror hook is already installed");
            }
            installer.set(candidate);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            candidate.close();
            throw failure;
        }
        return () -> {
            final VerifiedWarpAltMirrorHookInstaller current = installer.getAndSet(null);
            if (current != null) {
                CURRENT.compareAndSet(current, null);
                current.close();
            }
        };
    }

    /**
     * Publishes the mirror bridge once the preview runtime and the authorized
     * consumer plugin are present. Every failure path throws so the
     * orchestration can withdraw the {@code warp-alt-mirror} capability; a
     * silent return would expose the feature without its native bridge.
     */
    @Override
    public void bind(final HookEnvironment environment) throws Exception {
        final VerifiedWarpAltMirrorHookInstaller current = installer.get();
        if (current == null) {
            throw new IllegalStateException("Warp alt mirror bind refused: premain installation absent");
        }
        if (environment.runtime().isEmpty()) {
            throw new IllegalStateException("Warp alt mirror bind refused: preview runtime not started");
        }
        if (!environment.runtimeSliceAdmitted(NativeOptimizationHookContributor.HOOK_SLICE)) {
            throw new IllegalStateException("Warp alt mirror bind refused: runtime slice not admitted");
        }
        final var runtime = environment.runtime().orElseThrow();
        current.onClose(() -> runtime.disableEditorCapabilitiesRequiringHook("warp-alt-mirror"));
        if (!admitted(runtime.loadReport().loaded())) {
            current.close();
            installer.compareAndSet(current, null);
            CURRENT.compareAndSet(current, null);
            throw new IllegalStateException("Warp alt mirror bind refused: capability-admitted consumer absent");
        }
        try {
            final var host = environment.host().orElseThrow();
            current.defineLazyTargets(host.classLoader(), host.artifact());
            current.bind();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            current.close();
            installer.compareAndSet(current, null);
            CURRENT.compareAndSet(current, null);
            throw failure;
        }
    }
}
