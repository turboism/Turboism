package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.mesh.MeshMirrorHostProfile;
import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.startup.StartupSuppressionInstaller;
import dev.turboism.core.lifecycle.CapabilityAdmission;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Declarative contributor for the verified mesh-mirror hook. The transformer
 * must be installed before the host's mirror classes load, so it installs in
 * {@link Phase#PREMAIN} from the process classpath, then binds runtime
 * services once the preview runtime has started and a capability-admitted
 * consumer is present.
 */
final class MeshMirrorHookContributor implements HookContributor {

    static final String HOOK_ID = "cubism.mesh.mirror-axis";
    private static final String LEGACY_51_GUIDE_CONTEXT_OWNER = "com/live2d/cubism/view/context/K";
    private static final String LEGACY_51_GUIDE_PREDICATE_METHOD = "E";
    private static final String BOOLEAN_GETTER_DESCRIPTOR = "()Z";
    private static final String NATIVE_DEFORM_BRUSH_GETTER = "getBtn_deform_brush";
    private static final String ICON_BUTTON_GETTER_DESCRIPTOR = "()Lcom/live2d/ui/control/CIconButton;";
    static final AtomicReference<VerifiedMeshMirrorHookInstaller> CURRENT = new AtomicReference<>();

    private final AtomicReference<VerifiedMeshMirrorHookInstaller> installer = new AtomicReference<>();

    static boolean premainOnly(final StartupSuppressionInstaller.AttachmentMode attachmentMode) {
        return attachmentMode == StartupSuppressionInstaller.AttachmentMode.PREMAIN;
    }

    static boolean hookEnabled(final dev.turboism.config.RuntimeStartupConfig policy) {
        return policy != null && policy.hookEnabled(HOOK_ID);
    }

    /**
     * Resolves the reviewed mesh-mirror profile against the actual artifact: the
     * declared version+build picks its own generation's contract when reviewed,
     * otherwise every generation's pinned classes are tried and exactly one distinct
     * contract must match. The whole-artifact digest attests the snapshot without selecting a version.
     */
    static ReviewedHostContract.Resolution<MeshMirrorHostProfile> resolveProfile(final Path artifact) {
        return ReviewedHostContract.resolve(
                artifact,
                ReviewedHostContract.candidatesWithMethods(
                        MeshMirrorHostProfile.targetClasses(),
                        version -> MeshMirrorHostProfile.forReviewedVersion(version)
                                .orElse(null),
                        MeshMirrorHookContributor::requiredMethodsForVersion));
    }

    private static java.util.List<ReviewedHostContract.MethodSignatureSpec> requiredMethodsForVersion(
            final String version) {
        final MeshMirrorHostProfile profile =
                MeshMirrorHostProfile.forReviewedVersion(version).orElse(null);
        if (profile == null) {
            return java.util.List.of();
        }
        final java.util.List<ReviewedHostContract.MethodSignatureSpec> methods = new java.util.ArrayList<>();
        methods.add(new ReviewedHostContract.MethodSignatureSpec(
                profile.meshEditorOwner(), profile.mirrorPointMethod(), profile.mirrorPointDescriptor()));
        methods.add(new ReviewedHostContract.MethodSignatureSpec(
                profile.meshEditorOwner(), profile.mirrorAxisPointMethod(), profile.mirrorPointDescriptor()));
        methods.add(new ReviewedHostContract.MethodSignatureSpec(
                profile.meshEditorOwner(), profile.mirrorHitMethod(), profile.mirrorHitDescriptor()));
        methods.add(new ReviewedHostContract.MethodSignatureSpec(
                profile.mirrorWidgetOwner(), profile.mirrorWidgetMethod(), profile.mirrorWidgetDescriptor()));
        if (profile.legacyAxisDraw() != null) {
            final MeshMirrorHostProfile.LegacyAxisDraw legacy = profile.legacyAxisDraw();
            methods.add(new ReviewedHostContract.MethodSignatureSpec(
                    legacy.enclosingOwner(), legacy.enclosingMethod(), legacy.enclosingDescriptor()));
            if (LEGACY_51_GUIDE_CONTEXT_OWNER.equals(legacy.enclosingOwner())) {
                methods.add(new ReviewedHostContract.MethodSignatureSpec(
                        legacy.enclosingOwner(), LEGACY_51_GUIDE_PREDICATE_METHOD, BOOLEAN_GETTER_DESCRIPTOR));
            }
        } else if (profile.mirrorAxisDrawOwner() != null) {
            methods.add(new ReviewedHostContract.MethodSignatureSpec(
                    profile.mirrorAxisDrawOwner(), profile.mirrorAxisDrawMethod(), profile.mirrorAxisDrawDescriptor()));
        }
        if (profile.toolEligibility() != null) {
            final MeshMirrorHostProfile.ToolEligibility eligibility = profile.toolEligibility();
            methods.add(new ReviewedHostContract.MethodSignatureSpec(
                    profile.meshEditorOwner(), eligibility.method(), eligibility.descriptor()));
        }
        if (profile.selectedPointMove() != null) {
            final MeshMirrorHostProfile.SelectedPointMove move = profile.selectedPointMove();
            methods.add(
                    new ReviewedHostContract.MethodSignatureSpec(move.owner(), move.method(), move.descriptor()));
        }
        if (profile.linkedDeletion() != null) {
            final MeshMirrorHostProfile.LinkedDeletion deletion = profile.linkedDeletion();
            methods.add(new ReviewedHostContract.MethodSignatureSpec(
                    deletion.pointActionOwner(), deletion.pointActionMethod(), deletion.pointActionDescriptor()));
            methods.add(new ReviewedHostContract.MethodSignatureSpec(
                    deletion.edgeActionOwner(), deletion.edgeActionMethod(), deletion.edgeActionDescriptor()));
            methods.add(new ReviewedHostContract.MethodSignatureSpec(
                    deletion.eraserActionOwner(), deletion.eraserActionMethod(), deletion.eraserActionDescriptor()));
        } else {
            methods.add(new ReviewedHostContract.MethodSignatureSpec(
                    profile.mirrorWidgetOwner(), NATIVE_DEFORM_BRUSH_GETTER, ICON_BUTTON_GETTER_DESCRIPTOR));
        }
        return java.util.List.copyOf(methods);
    }

    static void closeCurrent(final VerifiedMeshMirrorHookInstaller candidate) {
        if (candidate == null || !CURRENT.compareAndSet(candidate, null)) {
            return;
        }
        candidate.close();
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
        final ReviewedHostContract.Resolution<MeshMirrorHostProfile> resolution = resolveProfile(hostArtifact);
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
            current.defineLazyTargets(environment.host().orElseThrow().classLoader());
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
