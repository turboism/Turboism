package dev.turboism.bootstrap.contributor.modeling;

import dev.turboism.adapter.cubism.guide.ModelingGuideHostProfile;
import dev.turboism.adapter.cubism.weaving.ReviewedHostContract;
import dev.turboism.bootstrap.installer.modeling.VerifiedModelingGuideHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.nio.file.Path;

/** Installs the exact native modeling-guide draw, snap and drag hook for reviewed hosts. */
public final class ModelingGuideHookContributor implements HookContributor {

    static final String HOOK_ID = "cubism.modeling.guides";

    @Override
    public String id() {
        return "TURBOISM_MODELING_GUIDE_HOOK";
    }

    @Override
    public Phase phase() {
        return Phase.HOST_RESOLVED;
    }

    @Override
    public boolean hasPrecaptureTargets() {
        return false;
    }

    @Override
    public boolean defersWeave() {
        return true;
    }

    @Override
    public String policyId() {
        return HOOK_ID;
    }

    @Override
    public boolean admitted(final HookEnvironment environment) {
        return environment.hookRuntimeAdmitted() && environment.host().isPresent();
    }

    /**
     * Resolves the reviewed guide profile against the actual host artifact.
     *
     * @param artifact the artifact
     * @return the result
     */
    public static ReviewedHostContract.Resolution<ModelingGuideHostProfile> resolveProfile(final Path artifact) {
        return ReviewedHostContract.resolve(
                artifact,
                ReviewedHostContract.candidatesWithMethods(
                        ModelingGuideHostProfile.targetClasses(),
                        version -> ModelingGuideHostProfile.forReviewedVersion(version)
                                .orElse(null),
                        ModelingGuideHostProfile::requiredMethodsForVersion));
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        final var host = environment.host().orElseThrow();
        final Path artifact = host.artifact();
        final ReviewedHostContract.Resolution<ModelingGuideHostProfile> resolution = resolveProfile(artifact);
        if (!(resolution instanceof ReviewedHostContract.Bound<ModelingGuideHostProfile> bound)
                || !ReviewedHostArtifacts.admitsFullRuntime(bound.sourceVersion())) {
            throw new IllegalStateException("Modeling guide host artifact is not runtime-admitted: "
                    + (resolution instanceof ReviewedHostContract.Refused<ModelingGuideHostProfile> refused
                            ? refused.reason()
                            : "unsupported host"));
        }
        final ModelingGuideHostProfile profile = bound.contract();
        final VerifiedModelingGuideHookInstaller installer = new VerifiedModelingGuideHookInstaller(
                environment.instrumentation(), host.classLoader(), artifact, profile, environment.loadedClasses());
        bound.requireUnchanged(artifact);
        installer.install();
        return installer;
    }
}
