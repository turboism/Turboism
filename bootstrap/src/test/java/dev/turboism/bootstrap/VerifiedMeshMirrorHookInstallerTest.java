package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.mesh.MeshMirrorHostProfile;
import dev.turboism.adapter.cubism.mesh.NativeMeshMirrorBridge;
import dev.turboism.adapter.cubism.mesh.RuntimeMeshEditUiService;
import dev.turboism.adapter.cubism.mesh.RuntimeMeshMirrorAxisService;
import dev.turboism.adapter.cubism.warpalt.WarpAltMirrorHostProfile;
import dev.turboism.bootstrap.contributor.mesh.MeshMirrorHookContributor;
import dev.turboism.bootstrap.contributor.warp.WarpAltMirrorHookContributor;
import dev.turboism.bootstrap.installer.mesh.VerifiedMeshMirrorHookInstaller;
import dev.turboism.bootstrap.installer.warp.VerifiedWarpAltMirrorHookInstaller;
import dev.turboism.bootstrap.pipeline.HookManifest;
import dev.turboism.bootstrap.pipeline.KernelRuntimeLauncher;
import dev.turboism.bootstrap.policy.OptimizationPlan;
import dev.turboism.bootstrap.weave.AgentOptions;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.sdk.cubism.mesh.MeshEditContributionSurface.MirrorAxisAngleControl;
import dev.turboism.test.Stubs;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class VerifiedMeshMirrorHookInstallerTest {

    @TempDir
    Path temporaryHome;

    @AfterEach
    void clearBridge() {
        NativeMeshMirrorBridge.uninstall();
    }

    @Test
    void earlyInstallLeavesBridgeUnboundUntilTheSingleLaterBind() throws Exception {
        final List<String> calls = new ArrayList<>();
        final Instrumentation instrumentation = instrumentation(calls);
        final MeshMirrorHostProfile profile = profile();
        final RuntimeMeshMirrorAxisService axis = new RuntimeMeshMirrorAxisService();
        final RuntimeMeshEditUiService ui = new RuntimeMeshEditUiService();
        final VerifiedMeshMirrorHookInstaller installer = new VerifiedMeshMirrorHookInstaller(
                instrumentation(calls), getClass().getClassLoader(), axis, ui, profile, calls::add);

        installer.install();
        assertEquals("add:true", calls.get(0));
        final Object original = new Object();
        assertSame(original, NativeMeshMirrorBridge.adjustPoint(original, new Object(), new Object()));

        installer.bind();
        installer.bind();
        assertTrue(installer.isInstalled());
        assertTrue(installer.isBound());
        assertEquals(1, calls.stream().filter(value -> value.equals("add:true")).count());

        installer.close();
    }

    @Test
    void definesEveryLazyOwnedTargetThroughTheAdmittedLoader() throws Exception {
        final List<String> calls = new ArrayList<>();
        final ClassLoader loader = getClass().getClassLoader();
        final int[] enumerations = {0};
        final java.lang.instrument.ClassFileTransformer[] installed = {null};
        final Instrumentation instrumentation = (Instrumentation) Proxy.newProxyInstance(
                loader,
                new Class<?>[] {Instrumentation.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "isRetransformClassesSupported" -> true;
                    case "addTransformer" -> {
                        installed[0] = (java.lang.instrument.ClassFileTransformer) arguments[0];
                        yield null;
                    }
                    case "getAllLoadedClasses" ->
                        enumerations[0]++ == 0
                                ? new Class<?>[0]
                                : new Class<?>[] {TargetMesh.class, TargetWidget.class, TargetDraw.class};
                    case "removeTransformer" -> true;
                    default -> defaultValue(method.getReturnType());
                });
        final VerifiedMeshMirrorHookInstaller installer =
                new VerifiedMeshMirrorHookInstaller(instrumentation, loader, null, null, profile(), calls::add);

        installer.install();
        assertNotNull(installed[0]);
        assertThrows(
                IllegalStateException.class,
                installer::defineLazyTargets,
                "being loaded is not proof that the required targets were transformed");
        assertNotNull(installed[0].transform(
                null,
                loader,
                TargetMesh.class.getName().replace('.', '/'),
                null,
                TargetMesh.class.getProtectionDomain(),
                classBytes(TargetMesh.class)));
        assertThrows(
                IllegalStateException.class,
                installer::defineLazyTargets,
                "one transformed owner cannot stand in for the remaining required targets");
        for (final Class<?> type : List.of(TargetWidget.class, TargetDraw.class)) {
            assertNotNull(installed[0].transform(
                    null,
                    loader,
                    type.getName().replace('.', '/'),
                    null,
                    type.getProtectionDomain(),
                    classBytes(type)));
        }
        assertThrows(
                IllegalStateException.class,
                () -> installer.defineLazyTargets(new ClassLoader(loader) {}),
                "binding must use the same loader as the resolved runtime host");
        installer.defineLazyTargets();
        installer.close();
    }

    @Test
    void refusesLazyDefinitionBeforeTheHostLoaderIsAdmitted() throws Exception {
        final VerifiedMeshMirrorHookInstaller installer =
                new VerifiedMeshMirrorHookInstaller(instrumentation(new ArrayList<>()), null, null, profile());

        installer.install();
        assertThrows(IllegalStateException.class, installer::defineLazyTargets);
        installer.close();
    }

    @Test
    void defaultProductionDiagnosticSinkKeepsNormalMeshStagesOffStderr() throws Exception {
        final java.io.PrintStream original = System.err;
        final java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        System.setErr(new java.io.PrintStream(output));
        try {
            final VerifiedMeshMirrorHookInstaller installer = new VerifiedMeshMirrorHookInstaller(
                    instrumentation(new ArrayList<>()), getClass().getClassLoader(), profile());
            installer.install();
            installer.close();
        } finally {
            System.setErr(original);
        }

        final String stderr = output.toString();
        assertFalse(stderr.contains("MESH_MIRROR_TARGET_TRANSFORMED"));
        assertFalse(stderr.contains("MESH_MIRROR_DIAG"));
    }

    @Test
    void registrationDoesNotClaimTargetTransformationReadiness() throws Exception {
        final List<String> calls = new ArrayList<>();
        final VerifiedMeshMirrorHookInstaller installer = new VerifiedMeshMirrorHookInstaller(
                instrumentation(calls), getClass().getClassLoader(), null, null, profile(), calls::add);
        installer.install();
        assertTrue(installer.isInstalled());
        assertFalse(installer.targetTransformed());
        assertTrue(calls.contains("MESH_MIRROR_DIAG stage=TRANSFORMER_REGISTERED"));
        assertFalse(calls.contains("MESH_MIRROR_DIAG stage=HOOK_INSTALLED"));
        installer.close();
    }

    /**
     * The 5.2.03 linked-deletion action classes are rewritten too, so they must be owned for
     * preload rejection and cleanup restoration exactly like the original mirror targets.
     */
    @Test
    void ownsTheLinkedDeletionActionClassesOnTheBackportedHost() throws Exception {
        final List<String> calls = new ArrayList<>();
        final MeshMirrorHostProfile backported = MeshMirrorHostProfile.forArtifact(ReviewedHostArtifacts.CUBISM_5_2_03)
                .orElseThrow();
        assertNotNull(backported.linkedDeletion());
        assertNotNull(backported.toolEligibility());
        final VerifiedMeshMirrorHookInstaller installer = new VerifiedMeshMirrorHookInstaller(
                instrumentation(calls), getClass().getClassLoader(), null, null, backported, calls::add);

        installer.install();
        assertTrue(installer.isInstalled());
        installer.close();

        // Restoration enumerates loaded classes; the owned set includes movement and deletion actions.
        assertEquals(7, installer.ownedTargetCount());
        // 5.3.02 already deletes mirror counterparts natively and must stay untargeted.
        final MeshMirrorHostProfile nativeHost = MeshMirrorHostProfile.forArtifact(ReviewedHostArtifacts.CUBISM_5_3_02)
                .orElseThrow();
        assertNull(nativeHost.linkedDeletion());
        assertNull(nativeHost.toolEligibility());
    }

    /** Registration, target transformation, and control attachment are three separate facts. */
    @Test
    void registrationAndBindingNeverReportControlAttachment() throws Exception {
        final List<String> calls = new ArrayList<>();
        final VerifiedMeshMirrorHookInstaller installer = new VerifiedMeshMirrorHookInstaller(
                instrumentation(calls),
                getClass().getClassLoader(),
                new RuntimeMeshMirrorAxisService(),
                new RuntimeMeshEditUiService(),
                profile(),
                calls::add);

        installer.install();
        assertTrue(installer.isInstalled());
        assertFalse(installer.targetTransformed());
        assertFalse(installer.controlAttached());

        installer.bind();
        assertTrue(installer.isBound());
        assertFalse(installer.controlAttached());

        installer.close();
    }

    @Test
    void unboundWidgetCallbackPreservesNativeResultAndDoesNotAttach() {
        final Object original = new Object();
        assertSame(original, NativeMeshMirrorBridge.attachControl(original, new Object()));
    }

    @Test
    void closeIsIdempotentForEarlyOnlyAndBoundStates() throws Exception {
        final List<String> earlyCalls = new ArrayList<>();
        final VerifiedMeshMirrorHookInstaller early = new VerifiedMeshMirrorHookInstaller(
                instrumentation(earlyCalls),
                getClass().getClassLoader(),
                new RuntimeMeshMirrorAxisService(),
                new RuntimeMeshEditUiService(),
                profile(),
                earlyCalls::add);
        early.install();
        early.close();
        early.close();
        assertEquals(
                1, earlyCalls.stream().filter(value -> value.equals("remove")).count());

        final List<String> boundCalls = new ArrayList<>();
        final RuntimeMeshEditUiService ui = new RuntimeMeshEditUiService();
        final VerifiedMeshMirrorHookInstaller bound = new VerifiedMeshMirrorHookInstaller(
                instrumentation(boundCalls),
                getClass().getClassLoader(),
                new RuntimeMeshMirrorAxisService(),
                ui,
                profile(),
                boundCalls::add);
        bound.install();
        bound.bind();
        bound.close();
        bound.close();
        assertFalse(bound.isBound());
        assertEquals(
                1, boundCalls.stream().filter(value -> value.equals("remove")).count());
    }

    @Test
    void contributionRemovalRevokesBoundBridgeAndRestoresTargets() throws Exception {
        final List<String> calls = new ArrayList<>();
        final RuntimeMeshMirrorAxisService axis = new RuntimeMeshMirrorAxisService();
        final RuntimeMeshEditUiService ui = new RuntimeMeshEditUiService();
        final VerifiedMeshMirrorHookInstaller installer = new VerifiedMeshMirrorHookInstaller(
                instrumentation(calls), getClass().getClassLoader(), axis, ui, profile(), calls::add);
        installer.install();
        installer.bind();
        final var contribution = ui.contributeMirrorAxisAngleControl(
                new MirrorAxisAngleControl("test-mirror", "Mirror", "Reset", -180.0f, 180.0f, 1.0f, ignored -> {}));
        assertTrue(ui.contribution() != null);

        contribution.close();

        assertFalse(installer.isBound());
        assertFalse(installer.isInstalled());
        assertTrue(calls.contains("remove"));
    }

    @Test
    void closeAfterEarlyInstallationRevokesWithoutBinding() throws Exception {
        final List<String> calls = new ArrayList<>();
        final VerifiedMeshMirrorHookInstaller installer = new VerifiedMeshMirrorHookInstaller(
                instrumentation(calls), getClass().getClassLoader(), null, null, profile(), calls::add);

        installer.install();
        installer.close();

        assertFalse(installer.isInstalled());
        assertFalse(installer.isBound());
        assertEquals(1, calls.stream().filter(value -> value.equals("remove")).count());
    }

    @Test
    void closeMeshMirrorHookIfCurrentClearsAndClosesOnlyTheCurrentInstaller() throws Exception {
        final List<String> calls = new ArrayList<>();
        final VerifiedMeshMirrorHookInstaller installer = new VerifiedMeshMirrorHookInstaller(
                instrumentation(calls), getClass().getClassLoader(), null, null, profile(), calls::add);
        installer.install();
        MeshMirrorHookContributor.CURRENT.set(installer);

        MeshMirrorHookContributor.closeCurrent(installer);

        assertFalse(installer.isInstalled());
        assertFalse(installer.isBound());
        assertTrue(MeshMirrorHookContributor.CURRENT.get() == null);
        assertEquals(1, calls.stream().filter(value -> value.equals("remove")).count());
    }

    @Test
    void previewRuntimeStartFailureClosesCandidateAndPreservesUnrelatedHook() throws Exception {
        final VerifiedMeshMirrorHookInstaller candidate = new VerifiedMeshMirrorHookInstaller(
                instrumentation(new ArrayList<>()), getClass().getClassLoader(), null, null, profile());
        candidate.install();
        MeshMirrorHookContributor.CURRENT.set(candidate);
        try {
            assertThrows(
                    IllegalStateException.class,
                    () -> KernelRuntimeLauncher.startKernelRuntime(candidate, null, () -> {
                        throw new IllegalStateException("preview start failed");
                    }));
            assertFalse(candidate.isInstalled());
            assertNull(MeshMirrorHookContributor.CURRENT.get());

            final VerifiedMeshMirrorHookInstaller prior = new VerifiedMeshMirrorHookInstaller(
                    instrumentation(new ArrayList<>()), getClass().getClassLoader(), null, null, profile());
            final VerifiedMeshMirrorHookInstaller different = new VerifiedMeshMirrorHookInstaller(
                    instrumentation(new ArrayList<>()), getClass().getClassLoader(), null, null, profile());
            prior.install();
            different.install();
            MeshMirrorHookContributor.CURRENT.set(prior);
            try {
                assertThrows(
                        IllegalStateException.class,
                        () -> KernelRuntimeLauncher.startKernelRuntime(different, null, () -> {
                            throw new IllegalStateException("preview start failed");
                        }));
                assertTrue(prior.isInstalled());
                assertTrue(different.isInstalled());
                assertSame(prior, MeshMirrorHookContributor.CURRENT.get());
            } finally {
                MeshMirrorHookContributor.CURRENT.compareAndSet(prior, null);
                prior.close();
                different.close();
            }
        } finally {
            MeshMirrorHookContributor.CURRENT.compareAndSet(candidate, null);
            candidate.close();
        }
    }

    @Test
    void startKernelRuntimeRestoresInterruptFlagWhenInterruptedAndCleanupSucceeds() throws Exception {
        final VerifiedMeshMirrorHookInstaller candidate = new VerifiedMeshMirrorHookInstaller(
                instrumentation(new ArrayList<>()), getClass().getClassLoader(), null, null, profile());
        candidate.install();
        MeshMirrorHookContributor.CURRENT.set(candidate);
        final InterruptedException interrupted = new InterruptedException("startup interrupted");
        try {
            final InterruptedException observed = assertThrows(
                    InterruptedException.class,
                    () -> KernelRuntimeLauncher.startKernelRuntime(candidate, null, () -> {
                        throw interrupted;
                    }));
            assertSame(interrupted, observed);
            assertTrue(Thread.currentThread().isInterrupted());
            assertFalse(candidate.isInstalled());
            assertNull(MeshMirrorHookContributor.CURRENT.get());
        } finally {
            Thread.interrupted();
            MeshMirrorHookContributor.CURRENT.compareAndSet(candidate, null);
            candidate.close();
        }
    }

    @Test
    void hostIdentityRejectionBeforeRuntimeCreationClosesBothPremainMirrors() throws Exception {
        final List<String> calls = new ArrayList<>();
        final VerifiedMeshMirrorHookInstaller mesh = new VerifiedMeshMirrorHookInstaller(
                instrumentation(calls), getClass().getClassLoader(), null, null, profile());
        final VerifiedWarpAltMirrorHookInstaller warp = new VerifiedWarpAltMirrorHookInstaller(
                instrumentation(calls),
                getClass().getClassLoader(),
                null,
                WarpAltMirrorHostProfile.forReviewedVersion("5.3.02").orElseThrow());
        mesh.install();
        warp.install();
        MeshMirrorHookContributor.CURRENT.set(mesh);
        WarpAltMirrorHookContributor.CURRENT.set(warp);
        try {
            // The observed class comes from a test directory, which the real identity
            // resolver must reject before creating any Runtime or loading plugins.
            final AgentOptions options =
                    AgentOptions.parse("hostClass=" + getClass().getName() + ";timeoutSeconds=1", temporaryHome);
            final var start = TurboismAgent.class.getDeclaredMethod(
                    "start",
                    AgentOptions.class,
                    Instrumentation.class,
                    dev.turboism.adapter.cubism.optimization.startup.StartupSuppressionInstaller.AttachmentMode.class,
                    List.class,
                    HookManifest.Parsed.class,
                    List.class,
                    dev.turboism.mapping.verification.jar.ArtifactJarSession.Handoff.class,
                    OptimizationPlan.class,
                    long.class);
            start.setAccessible(true);
            start.invoke(
                    null,
                    options,
                    instrumentation(new ArrayList<>(), getClass()),
                    dev.turboism.adapter.cubism.optimization.startup.StartupSuppressionInstaller.AttachmentMode.PREMAIN,
                    List.of(),
                    null,
                    List.of(),
                    null,
                    null,
                    System.nanoTime());

            assertNull(MeshMirrorHookContributor.CURRENT.get());
            assertNull(WarpAltMirrorHookContributor.CURRENT.get());
            assertFalse(mesh.isInstalled());
            assertFalse(warp.installed());
            assertEquals(2, calls.stream().filter("remove"::equals).count());
        } finally {
            MeshMirrorHookContributor.CURRENT.compareAndSet(mesh, null);
            WarpAltMirrorHookContributor.CURRENT.compareAndSet(warp, null);
            mesh.close();
            warp.close();
        }
    }

    @Test
    void warpCleanupFailureStillClosesMeshAndPreservesTheStartupFailure() throws Exception {
        final VerifiedMeshMirrorHookInstaller mesh = new VerifiedMeshMirrorHookInstaller(
                instrumentation(new ArrayList<>()), getClass().getClassLoader(), null, null, profile());
        final Instrumentation faulty = (Instrumentation) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "isRetransformClassesSupported" -> true;
                    case "getAllLoadedClasses" -> new Class<?>[0];
                    case "addTransformer" -> null;
                    case "removeTransformer" -> throw new IllegalStateException("warp cleanup failed");
                    default -> defaultValue(method.getReturnType());
                });
        final VerifiedWarpAltMirrorHookInstaller warp = new VerifiedWarpAltMirrorHookInstaller(
                faulty,
                getClass().getClassLoader(),
                null,
                WarpAltMirrorHostProfile.forReviewedVersion("5.3.02").orElseThrow());
        mesh.install();
        warp.install();
        MeshMirrorHookContributor.CURRENT.set(mesh);
        WarpAltMirrorHookContributor.CURRENT.set(warp);
        final IllegalArgumentException startupFailure = new IllegalArgumentException("startup rejected");
        try {
            final var observed = assertThrows(
                    IllegalArgumentException.class,
                    () -> KernelRuntimeLauncher.startKernelRuntime(mesh, warp, () -> {
                        throw startupFailure;
                    }));

            assertSame(startupFailure, observed);
            assertEquals(1, observed.getSuppressed().length);
            assertFalse(mesh.isInstalled());
            assertNull(MeshMirrorHookContributor.CURRENT.get());
            assertNull(WarpAltMirrorHookContributor.CURRENT.get());
        } finally {
            MeshMirrorHookContributor.CURRENT.compareAndSet(mesh, null);
            WarpAltMirrorHookContributor.CURRENT.compareAndSet(warp, null);
            mesh.close();
            warp.close();
        }
    }

    @Test
    void duplicateCasCleanupClosesCurrentHookAndRuntime() throws Exception {
        final List<String> calls = new ArrayList<>();
        final VerifiedMeshMirrorHookInstaller candidate = new VerifiedMeshMirrorHookInstaller(
                instrumentation(calls), getClass().getClassLoader(), null, null, profile(), calls::add);
        candidate.install();
        MeshMirrorHookContributor.CURRENT.set(candidate);
        final boolean[] runtimeClosed = {false};

        KernelRuntimeLauncher.closeDuplicateRuntimeAndHooks(() -> runtimeClosed[0] = true, candidate, null);

        assertTrue(runtimeClosed[0]);
        assertFalse(candidate.isInstalled());
        assertNull(MeshMirrorHookContributor.CURRENT.get());
        assertTrue(calls.contains("remove"));
    }

    @Test
    void duplicateCleanupPreservesRuntimeFailureWhenHookCleanupAlsoFails() {
        final List<String> calls = new ArrayList<>();
        final Instrumentation faulty = (Instrumentation) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "isRetransformClassesSupported" -> true;
                    case "getAllLoadedClasses" -> new Class<?>[0];
                    case "addTransformer" -> null;
                    case "removeTransformer" -> {
                        calls.add("remove");
                        throw new IllegalStateException("hook cleanup failed");
                    }
                    default -> defaultValue(method.getReturnType());
                });
        final var warp = new VerifiedWarpAltMirrorHookInstaller(
                faulty,
                getClass().getClassLoader(),
                null,
                WarpAltMirrorHostProfile.forReviewedVersion("5.3.02").orElseThrow());
        warp.install();
        WarpAltMirrorHookContributor.CURRENT.set(warp);
        final IllegalArgumentException runtimeFailure = new IllegalArgumentException("runtime close failed");
        try {
            final var observed = assertThrows(
                    IllegalArgumentException.class,
                    () -> KernelRuntimeLauncher.closeDuplicateRuntimeAndHooks(
                            () -> {
                                throw runtimeFailure;
                            },
                            null,
                            warp));

            assertSame(runtimeFailure, observed);
            assertEquals(1, observed.getSuppressed().length);
            assertEquals(List.of("remove"), calls);
            assertFalse(warp.installed());
            assertNull(WarpAltMirrorHookContributor.CURRENT.get());
        } finally {
            WarpAltMirrorHookContributor.CURRENT.compareAndSet(warp, null);
            warp.close();
        }
    }

    @Test
    void duplicateCasCleanupClosesHookWhenRuntimeCloseThrows() throws Exception {
        final VerifiedMeshMirrorHookInstaller candidate = new VerifiedMeshMirrorHookInstaller(
                instrumentation(new ArrayList<>()), getClass().getClassLoader(), null, null, profile());
        candidate.install();
        MeshMirrorHookContributor.CURRENT.set(candidate);
        try {
            assertThrows(
                    IllegalStateException.class,
                    () -> KernelRuntimeLauncher.closeDuplicateRuntimeAndHooks(
                            () -> {
                                throw new IllegalStateException("runtime close failed");
                            },
                            candidate,
                            null));
            assertFalse(candidate.isInstalled());
            assertNull(MeshMirrorHookContributor.CURRENT.get());
        } finally {
            MeshMirrorHookContributor.CURRENT.compareAndSet(candidate, null);
            candidate.close();
        }
    }

    @Test
    void reportsPartialRestorationFailureAndContinuesRestoringOtherOwners() throws Exception {
        final List<String> calls = new ArrayList<>();
        final List<String> diagnostics = new ArrayList<>();
        final Instrumentation instrumentation = (Instrumentation) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "isRetransformClassesSupported" -> true;
                    case "addTransformer" -> {
                        calls.add("add");
                        yield null;
                    }
                    case "removeTransformer" -> {
                        calls.add("remove");
                        yield true;
                    }
                    case "getAllLoadedClasses" ->
                        calls.contains("remove")
                                ? new Class<?>[] {TargetMesh.class, TargetWidget.class, TargetDraw.class}
                                : new Class<?>[0];
                    case "isModifiableClass" -> true;
                    case "retransformClasses" -> {
                        final Class<?> owner = ((Class<?>[]) arguments[0])[0];
                        if (owner == TargetWidget.class) {
                            throw new IllegalStateException("widget restore failed");
                        }
                        calls.add("restore:" + owner.getSimpleName());
                        yield null;
                    }
                    default -> defaultValue(method.getReturnType());
                });
        final VerifiedMeshMirrorHookInstaller installer = new VerifiedMeshMirrorHookInstaller(
                instrumentation,
                getClass().getClassLoader(),
                new RuntimeMeshMirrorAxisService(),
                new RuntimeMeshEditUiService(),
                profile(),
                diagnostics::add);

        installer.install();
        calls.clear();
        installer.close();

        assertEquals(List.of("remove", "restore:TargetMesh", "restore:TargetDraw"), calls);
        assertTrue(diagnostics.contains("MESH_MIRROR_RESTORE_FAILED owner=" + TargetWidget.class.getName()));
    }

    @Test
    void instrumentationCleanupFailureStillUninstallsBridgeAndResetsRuntimeState() throws Exception {
        final List<String> calls = new ArrayList<>();
        final List<String> diagnostics = new ArrayList<>();
        final Instrumentation instrumentation = (Instrumentation) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "isRetransformClassesSupported" -> true;
                    case "addTransformer" -> null;
                    case "getAllLoadedClasses" -> {
                        if (calls.contains("remove")) throw new IllegalStateException("enumeration failed");
                        yield new Class<?>[0];
                    }
                    case "removeTransformer" -> {
                        calls.add("remove");
                        yield false;
                    }
                    default -> defaultValue(method.getReturnType());
                });
        final RuntimeMeshMirrorAxisService axis = new RuntimeMeshMirrorAxisService();
        axis.setCurrentAngleDegrees(45.0f);
        final RuntimeMeshEditUiService ui = new RuntimeMeshEditUiService();
        ui.contributeMirrorAxisAngleControl(new MirrorAxisAngleControl(
                "mesh.mirror-axis.angle", "Angle", "", -180.0f, 180.0f, 0.1f, ignored -> {}));
        final VerifiedMeshMirrorHookInstaller installer = new VerifiedMeshMirrorHookInstaller(
                instrumentation, getClass().getClassLoader(), axis, ui, profile(), diagnostics::add);

        installer.install();
        installer.bind();
        installer.close();

        assertEquals(0.0f, axis.currentAngleDegrees());
        assertTrue(calls.contains("remove"));
        assertTrue(diagnostics.contains("MESH_MIRROR_TRANSFORMER_REMOVE_FAILED"));
        assertTrue(diagnostics.contains("MESH_MIRROR_RESTORE_ENUMERATION_FAILED"));
        final var observer = ui.observeContribution(ignored -> {});
        assertNotNull(observer);
        observer.close();
        NativeMeshMirrorBridge.install(new RuntimeMeshMirrorAxisService(), new RuntimeMeshEditUiService());
    }

    @Test
    void bindFailureClosesTheObserverWithoutLeakingRuntimeBinding() throws Exception {
        final RuntimeMeshEditUiService ui = new RuntimeMeshEditUiService();
        NativeMeshMirrorBridge.install(new RuntimeMeshMirrorAxisService(), new RuntimeMeshEditUiService());
        final VerifiedMeshMirrorHookInstaller installer = new VerifiedMeshMirrorHookInstaller(
                instrumentation(new ArrayList<>()),
                getClass().getClassLoader(),
                new RuntimeMeshMirrorAxisService(),
                ui,
                profile());

        installer.install();
        assertThrows(IllegalStateException.class, installer::bind);
        assertFalse(installer.isBound());
        final var observer = ui.observeContribution(ignored -> {});
        assertNotNull(observer);
        observer.close();
        installer.close();
        NativeMeshMirrorBridge.install(new RuntimeMeshMirrorAxisService(), new RuntimeMeshEditUiService());
    }

    private static Instrumentation instrumentation(final List<String> calls, final Class<?>... loaded) {
        return (Instrumentation) Proxy.newProxyInstance(
                VerifiedMeshMirrorHookInstallerTest.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "isRetransformClassesSupported" -> true;
                    case "addTransformer" -> {
                        calls.add("add:" + arguments[1]);
                        yield null;
                    }
                    case "getAllLoadedClasses" -> loaded;
                    case "isModifiableClass" -> true;
                    case "retransformClasses" -> {
                        calls.add("retransform:" + ((Class<?>[]) arguments[0])[0].getName());
                        yield null;
                    }
                    case "removeTransformer" -> {
                        calls.add("remove");
                        yield true;
                    }
                    default -> defaultValue(method.getReturnType());
                });
    }

    private static MeshMirrorHostProfile profile() {
        return new MeshMirrorHostProfile(
                TargetMesh.class.getName().replace('.', '/'),
                "a",
                "b",
                "(Ljava/lang/Object;)Ljava/lang/Object;",
                "a",
                "(Ljava/lang/Object;F)Z",
                TargetWidget.class.getName().replace('.', '/'),
                "widget",
                "(Ljava/lang/Object;)Ljava/lang/Object;",
                TargetDraw.class.getName().replace('.', '/'),
                "a",
                "(FZFLjava/lang/Object;)V");
    }

    private static byte[] classBytes(final Class<?> type) throws Exception {
        final String resource = "/" + type.getName().replace('.', '/') + ".class";
        try (var input = type.getResourceAsStream(resource)) {
            if (input == null) throw new IllegalStateException("missing class bytes: " + resource);
            return input.readAllBytes();
        }
    }

    private static Object defaultValue(final Class<?> type) {
        return Stubs.defaultValue(type);
    }

    public static final class TargetMesh {
        public Object a(final Object point) {
            return point;
        }

        public Object b(final Object point) {
            return point;
        }

        public boolean a(final Object point, final float radius) {
            return false;
        }
    }

    public static final class TargetWidget {
        public Object widget(final Object control) {
            return control;
        }
    }

    public static final class TargetDraw {
        public void a(final float width, final boolean selected, final float alpha, final Object context) {}
    }
}
