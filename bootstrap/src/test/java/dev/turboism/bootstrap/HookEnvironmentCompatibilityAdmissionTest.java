package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.animation.AnimationAccelerationTarget;
import dev.turboism.adapter.cubism.optimization.memory.MemoryLeakMitigationTarget;
import dev.turboism.adapter.cubism.optimization.sorting.SortingInfoCacheTarget;
import dev.turboism.adapter.cubism.optimization.warpdeform.WarpDeformEditTarget;
import dev.turboism.automesh.host.AutoMeshHostProfile;
import dev.turboism.bootstrap.contributor.lifecycle.EditApiDispatchHookContributor;
import dev.turboism.bootstrap.contributor.lifecycle.NativeEditBeginHookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.weave.HostClassLocator;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.exportsettings.host.ExportSettingsHostProfile;
import dev.turboism.exportsettings.host.ProtectedExportChooserProfile;
import dev.turboism.mapping.verification.compat.CompatibilityResolution;
import dev.turboism.mapping.verification.compat.HostIdentityProbe;
import dev.turboism.mapping.verification.contract.CubismHostIdentity;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.contract.SliceContract;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HookEnvironmentCompatibilityAdmissionTest {

    @TempDir
    Path temporary;

    @Test
    void missingReviewedProfileCannotAuthorizeRuntimeHooks() throws Exception {
        final var environment =
                HookEnvironment.builder().fullRuntimeAdmission(true).build();

        assertFalse(environment.ordinaryReviewedRuntimeAdmitted());
        assertFalse(environment.runtimeSliceAdmitted("editor-model"));
        assertFalse(environment.hookRuntimeAdmitted());
        assertTrue(environment.admittedRuntimeGeneration().isEmpty());
    }

    @Test
    void independentCoreGenerationDoesNotDisableRepackedEditorsHooks() throws Exception {
        final var environment = environment("5.3.03", 503030001, "5.3.03", true);

        assertFalse(environment.declaredGenerationBound(), "the Core source is intentionally different");
        assertTrue(environment.hookRuntimeAdmitted());
        assertEquals(Optional.of("5.3.03"), environment.admittedRuntimeGeneration());
    }

    @Test
    void unrelatedSliceBindingDoesNotAuthorizeAnUnmatchedEditorGeneration() throws Exception {
        assertFalse(environment("5.3.03", 503030001, "5.3.02", true).hookRuntimeAdmitted());
        assertFalse(environment("5.3.99", 503990001, "5.3.02", true).hookRuntimeAdmitted());
        assertFalse(environment("5.3.03", 503030002, "5.3.03", true).hookRuntimeAdmitted());
        assertFalse(environment("5.3.03", 503030001, "5.3.03", false).hookRuntimeAdmitted());
    }

    @Test
    void targetProvingHooksMayAttemptAMatchedUnknownGeneration() throws Exception {
        final var compatible = environment("5.3.99", 503990001, "5.3.02", true);
        assertTrue(compatible.runtimeSliceAdmitted("editor-model"));
        assertFalse(compatible.runtimeSliceAdmitted("missing-slice"));
        assertFalse(environment("5.3.99", 503990001, "5.3.02", false).runtimeSliceAdmitted("editor-model"));
        assertTrue(new NativeEditBeginHookContributor().admitted(compatible));
        assertTrue(new EditApiDispatchHookContributor().admitted(compatible));
        assertFalse(compatible.hookRuntimeAdmitted(), "unmigrated hooks retain their own gate");
    }

    @Test
    void capabilityAdmissionReadsTheBoundContractOnly() throws Exception {
        final var environment = environment("5.3.03", 503030001, "5.3.03", true);
        assertTrue(environment.capabilityAdmitted("editor-model", "cubism.editor-model.read"));
        assertFalse(environment.capabilityAdmitted("editor-model", "cubism.protected-export.orchestration"));
        assertFalse(environment.capabilityAdmitted("protected-export", "cubism.protected-export.orchestration"));
        assertFalse(HookEnvironment.builder()
                .fullRuntimeAdmission(true)
                .build()
                .capabilityAdmitted("editor-model", "cubism.editor-model.read"));
    }

    @Test
    void repackedHostResolvesTheDigestKeyedProfileOfItsAdmittedGeneration() throws Exception {
        final var environment = environment("5.3.03", 503030001, "5.3.03", true);
        final HostArtifactDigest repacked = new HostArtifactDigest(2, "b".repeat(64));

        final var profile = environment.hostProfile(
                repacked, ExportSettingsHostProfile::forArtifact, ExportSettingsHostProfile::forReviewedVersion);

        assertTrue(profile.isPresent(), "a generation-bound repack must resolve its hooks");
        assertEquals("5.3.03", profile.orElseThrow().hostVersion());
    }

    @Test
    void exactReviewedDigestWinsOverTheAdmittedGeneration() throws Exception {
        final var environment = environment("5.3.03", 503030001, "5.3.02", true);
        final HostArtifactDigest exact = ReviewedHostArtifacts.all().stream()
                .filter(artifact -> ReviewedHostArtifacts.cubismVersionOf(artifact)
                        .filter("5.2.03"::equals)
                        .isPresent())
                .findFirst()
                .orElseThrow();

        final var profile = environment.hostProfile(
                exact, ExportSettingsHostProfile::forArtifact, ExportSettingsHostProfile::forReviewedVersion);

        assertEquals("5.2.03", profile.orElseThrow().hostVersion());
    }

    @Test
    void unreviewedGenerationAndUnboundSessionResolveNothing() throws Exception {
        final HostArtifactDigest repacked = new HostArtifactDigest(3, "c".repeat(64));

        final var unreviewed = environment("5.3.99", 503990001, "5.3.99", true);
        assertTrue(
                unreviewed
                        .hostProfile(
                                repacked, AutoMeshHostProfile::forArtifact, AutoMeshHostProfile::forReviewedVersion)
                        .isEmpty(),
                "an unreviewed declared generation must stay closed");
        assertTrue(unreviewed
                .hostProfile(
                        repacked,
                        ProtectedExportChooserProfile::forArtifact,
                        ProtectedExportChooserProfile::forReviewedVersion)
                .isEmpty());

        final var unbound = HookEnvironment.builder().fullRuntimeAdmission(true).build();
        assertTrue(
                unbound.hostProfile(repacked, AutoMeshHostProfile::forArtifact, AutoMeshHostProfile::forReviewedVersion)
                        .isEmpty(),
                "a session without a resolution must resolve nothing");
    }

    @Test
    void aGenerationTheProfileDoesNotCoverResolvesNothing() throws Exception {
        final var environment = environment("5.3.03", 503030001, "5.0.05", true);
        final HostArtifactDigest repacked = new HostArtifactDigest(4, "d".repeat(64));

        assertTrue(
                environment
                        .hostProfile(
                                repacked,
                                ExportSettingsHostProfile::forArtifact,
                                ExportSettingsHostProfile::forReviewedVersion)
                        .isEmpty(),
                "the export-settings selectors do not exist on 5.0.x, so the family refuses that generation");
    }

    @Test
    void everyMigratedDigestKeyedFamilyResolvesItsAdmittedGeneration() throws Exception {
        final var environment = environment("5.3.03", 503030001, "5.3.03", true);
        final HostArtifactDigest repacked = new HostArtifactDigest(5, "e".repeat(64));
        final HostArtifactDigest reviewed = reviewedArtifact("5.3.03");
        final InstallContext context = installContext(environment);

        assertEquals(
                MemoryLeakMitigationTarget.of(reviewed),
                environment.hostProfile(
                        repacked, MemoryLeakMitigationTarget::of, MemoryLeakMitigationTarget::forReviewedVersion),
                "a digest-keyed table family must answer the bound generation");
        assertEquals(
                MemoryLeakMitigationTarget.of(reviewed),
                context.hostProfile(MemoryLeakMitigationTarget::of, MemoryLeakMitigationTarget::forReviewedVersion),
                "the installer seam must answer the same contract");
        assertEquals(
                AnimationAccelerationTarget.of(reviewed),
                context.hostProfile(AnimationAccelerationTarget::of, AnimationAccelerationTarget::forReviewedVersion),
                "a target-class table family must answer the bound generation");
        assertEquals(
                WarpDeformEditTarget.of(reviewed),
                context.hostProfile(WarpDeformEditTarget::of, WarpDeformEditTarget::forReviewedVersion),
                "a per-generation class table family must answer the bound generation");
    }

    @Test
    void anExactReviewedDigestStillWinsOverTheAdmittedGenerationForMigratedFamilies() throws Exception {
        final var environment = environment("5.3.03", 503030001, "5.3.02", true);
        final HostArtifactDigest exact = reviewedArtifact("5.2.03");

        final var target = environment.hostProfile(
                exact, AnimationAccelerationTarget::of, AnimationAccelerationTarget::forReviewedVersion);

        assertEquals(Optional.of("5.2.03"), target.map(AnimationAccelerationTarget::version));
    }

    @Test
    void anUnreviewedGenerationOrAnUnboundSessionResolvesNoMigratedFamily() throws Exception {
        final HostArtifactDigest repacked = new HostArtifactDigest(6, "f".repeat(64));

        final var unreviewed = environment("5.3.99", 503990001, "5.3.99", true);
        assertTrue(
                unreviewed
                        .hostProfile(repacked, SortingInfoCacheTarget::of, SortingInfoCacheTarget::forReviewedVersion)
                        .isEmpty(),
                "an unreviewed declared generation must stay closed");

        final var unbound = HookEnvironment.builder().fullRuntimeAdmission(true).build();
        assertTrue(
                unbound.hostProfile(repacked, SortingInfoCacheTarget::of, SortingInfoCacheTarget::forReviewedVersion)
                        .isEmpty(),
                "a session without a resolution must resolve nothing");

        final HostArtifactDigest measured = HostArtifactDigest.from(repackedArtifact());
        assertTrue(
                InstallContext.of(
                                instrumentation(),
                                repackedArtifact(),
                                getClass().getClassLoader())
                        .hostProfile(SortingInfoCacheTarget::of, SortingInfoCacheTarget::forReviewedVersion)
                        .isEmpty(),
                "a launch that bound no generation must resolve only exact artifacts");
        assertTrue(
                unreviewed
                        .hostProfile(measured, SortingInfoCacheTarget::of, SortingInfoCacheTarget::forReviewedVersion)
                        .isEmpty(),
                "an unreviewed generation must not reach a measured artifact either");
    }

    private static HostArtifactDigest reviewedArtifact(final String version) {
        return ReviewedHostArtifacts.artifactOf(version).orElseThrow();
    }

    private Path repackedArtifact() throws java.io.IOException {
        final Path artifact = temporary.resolve("repacked-host.jar");
        Files.write(artifact, new byte[] {1, 2, 3});
        return artifact;
    }

    /**
     * @param environment an environment whose host is a repacked artifact no review covers
     * @return the installer seam for that launch, carrying the generation the admission bound
     */
    private static InstallContext installContext(final HookEnvironment environment) {
        return environment.installContext();
    }

    private static Instrumentation instrumentation() {
        return (Instrumentation) Proxy.newProxyInstance(
                HookEnvironmentCompatibilityAdmissionTest.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> null);
    }

    private HookEnvironment environment(
            final String version, final int build, final String editorSource, final boolean baseAdmitted)
            throws java.io.IOException {
        final HostArtifactDigest artifact = new HostArtifactDigest(1, "a".repeat(64));
        final var identity = new CubismHostIdentity(
                "Live2D Cubism Editor", version, Optional.empty(), build, "com/live2d/cubism/h", artifact);
        final var slices = Map.of(
                "editor-model", slice("editor-model", editorSource, identity),
                "core-model-read", slice("core-model-read", "5.3.02", identity));
        final var resolution = CompatibilityResolution.of(
                CompatibilityResolution.Mode.COMPATIBLE,
                new HostIdentityProbe(HostIdentityProbe.Status.DECLARED, Optional.of(identity), "fixture"),
                slices,
                baseAdmitted,
                "fixture");
        return HookEnvironment.builder()
                .instrumentation(instrumentation())
                .host(new HostClassLocator.LocatedHost(String.class, getClass().getClassLoader(), repackedArtifact()))
                .profile(version)
                .hostResolution(resolution)
                .workingDirectory(temporary)
                .build();
    }

    private static CompatibilityResolution.SliceResolution slice(
            final String id, final String source, final CubismHostIdentity identity) {
        return new CompatibilityResolution.SliceResolution(
                id,
                CompatibilityResolution.SliceStatus.ADMITTED,
                Optional.of(new SliceContract(
                        id,
                        source,
                        "record.json",
                        "verification",
                        "adapter",
                        identity.version(),
                        identity.build(),
                        identity.artifact(),
                        true,
                        Set.of("cubism.editor-model.read"),
                        Map.of())),
                List.of(source),
                "fixture");
    }
}
