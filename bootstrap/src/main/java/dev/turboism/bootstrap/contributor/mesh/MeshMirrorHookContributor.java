package dev.turboism.bootstrap.contributor.mesh;

import dev.turboism.adapter.cubism.mesh.MeshMirrorHostProfile;
import dev.turboism.adapter.cubism.optimization.startup.StartupSuppressionInstaller;
import dev.turboism.adapter.cubism.weaving.ReviewedHostContract;
import dev.turboism.bootstrap.installer.mesh.VerifiedMeshMirrorHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.policy.NativeOptimizationHookContributor;
import dev.turboism.core.lifecycle.CapabilityAdmission;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Declarative contributor for the verified mesh-mirror hook. The transformer
 * must be installed before the host's mirror classes load, so it installs in
 * {@link Phase#PREMAIN} from the process classpath, then binds runtime
 * services once the preview runtime has started and a capability-admitted
 * consumer is present.
 */
public final class MeshMirrorHookContributor implements HookContributor {

    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.mesh.mirror-axis";
    /** Active premain installer reference. */
    public static final AtomicReference<AutoCloseable> CURRENT = VerifiedMeshMirrorHookInstaller.CURRENT;

    private final AtomicReference<VerifiedMeshMirrorHookInstaller> installer = new AtomicReference<>();

    /**
     * Executes {@code premainOnly}.
     *
     * @param attachmentMode the attachmentMode
     * @return the result
     */
    public static boolean premainOnly(final StartupSuppressionInstaller.AttachmentMode attachmentMode) {
        return attachmentMode == StartupSuppressionInstaller.AttachmentMode.PREMAIN;
    }

    /**
     * Executes {@code hookEnabled}.
     *
     * @param policy the policy
     * @return the result
     */
    public static boolean hookEnabled(final dev.turboism.config.RuntimeStartupConfig policy) {
        return policy != null && policy.hookEnabled(HOOK_ID);
    }

    private static List<ReviewedHostContract.Candidate<MeshMirrorHostProfile>> candidates() {
        return ReviewedHostContract.candidatesWithMethods(
                MeshMirrorHostProfile.targetClasses(),
                version -> MeshMirrorHostProfile.forReviewedVersion(version).orElse(null),
                MeshMirrorHostProfile::requiredMethodsForVersion);
    }

    /**
     * Resolves the reviewed mesh-mirror profile against the actual artifact: the
     * declared version+build picks its own generation's contract when reviewed,
     * otherwise every generation's pinned classes are tried and exactly one distinct
     * contract must match. The whole-artifact digest attests the snapshot without selecting a version.
     * @param artifact the artifact
     * @return the result
     */
    public static ReviewedHostContract.Resolution<MeshMirrorHostProfile> resolveProfile(final Path artifact) {
        return ReviewedHostContract.resolve(artifact, candidates());
    }

    /**
     * Executes {@code closeCurrent}.
     *
     * @param candidate the candidate
     */
    public static void closeCurrent(final VerifiedMeshMirrorHookInstaller candidate) {
        VerifiedMeshMirrorHookInstaller.closeCurrent(candidate);
    }

    @Override
    public String id() {
        return "TURBOISM_MESH_MIRROR_HOOK";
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
    public boolean admitted(final HookEnvironment environment) {
        return hookEnabled(environment.startupPolicy());
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        final Optional<Path> artifact = environment.locateHostArtifact();
        if (artifact.isEmpty()) {
            throw new IllegalStateException("Mesh mirror hook unavailable because the host artifact was not admitted");
        }
        final Path hostArtifact = artifact.orElseThrow();
        final ReviewedHostContract.Resolution<MeshMirrorHostProfile> resolution =
                environment.resolveHostContract(hostArtifact, candidates());
        if (!(resolution instanceof ReviewedHostContract.Bound<MeshMirrorHostProfile> bound)
                || !ReviewedHostArtifacts.admitsFullRuntime(bound.sourceVersion())) {
            throw new IllegalStateException("Mesh mirror host artifact is not runtime-admitted: "
                    + (resolution instanceof ReviewedHostContract.Refused<MeshMirrorHostProfile> refused
                            ? refused.reason()
                            : "unsupported host"));
        }
        final MeshMirrorHostProfile profile = bound.contract();
        final VerifiedMeshMirrorHookInstaller candidate = new VerifiedMeshMirrorHookInstaller(
                environment.instrumentation(),
                null,
                hostArtifact.toAbsolutePath().normalize(),
                null,
                null,
                profile,
                java.util.Set.copyOf(MeshMirrorHostProfile.targetClasses().get(bound.sourceVersion())),
                ignored -> {},
                environment.loadedClasses());
        bound.requireUnchanged(hostArtifact);
        candidate.install();
        try {
            if (!CURRENT.compareAndSet(null, candidate)) {
                throw new IllegalStateException("Mesh mirror hook is already installed");
            }
            installer.set(candidate);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            candidate.close();
            throw failure;
        }
        return () -> {
            final VerifiedMeshMirrorHookInstaller current = installer.getAndSet(null);
            if (current != null) {
                CURRENT.compareAndSet(current, null);
                current.close();
            }
        };
    }

    /**
     * Publishes the mirror bridge once the preview runtime and the authorized
     * consumer plugin are present. Every failure path throws so the
     * orchestration can withdraw the capability; a silent return would expose
     * the feature without its native bridge.
     */
    @Override
    public void bind(final HookEnvironment environment) throws Exception {
        final VerifiedMeshMirrorHookInstaller current = installer.get();
        if (current == null) {
            throw new IllegalStateException("Mesh mirror bind refused: premain installation absent");
        }
        if (environment.runtime().isEmpty()) {
            throw new IllegalStateException("Mesh mirror bind refused: preview runtime not started");
        }
        if (!environment.runtimeSliceAdmitted(NativeOptimizationHookContributor.HOOK_SLICE)) {
            throw new IllegalStateException("Mesh mirror bind refused: runtime slice not admitted");
        }
        final var runtime = environment.runtime().orElseThrow();
        if (CapabilityAdmission.admitted(runtime.loadReport().loaded(), CapabilityAdmission.MESH_MIRROR_HOOKS)
                .isEmpty()) {
            current.close();
            installer.compareAndSet(current, null);
            CURRENT.compareAndSet(current, null);
            throw new IllegalStateException("Mesh mirror bind refused: capability-admitted consumer absent");
        }
        try {
            final var host = environment.host().orElseThrow();
            current.defineLazyTargets(host.classLoader(), host.artifact());
            current.bind(
                    runtime.hostAccess().meshMirrorAxisService(),
                    runtime.hostAccess().meshEditUiService());
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            current.close();
            installer.compareAndSet(current, null);
            CURRENT.compareAndSet(current, null);
            throw failure;
        }
    }
}
