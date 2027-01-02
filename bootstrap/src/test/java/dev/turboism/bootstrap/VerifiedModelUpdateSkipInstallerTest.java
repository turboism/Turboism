package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator;
import dev.turboism.adapter.cubism.optimization.modelupdate.ModelUpdateSkipBridge;
import dev.turboism.bootstrap.installer.modelupdate.VerifiedModelUpdateSkipInstaller;
import dev.turboism.bootstrap.policy.DeclarativeHookContributor;
import dev.turboism.bootstrap.policy.DeclarativeHooks;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.policy.NativeOptimizationPolicy;
import dev.turboism.bootstrap.weave.AgentOptions;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@ReviewedCubismArtifactTest
class VerifiedModelUpdateSkipInstallerTest {
    private static final Path MISSING_ARTIFACT = Path.of("missing-cubism-host.jar");

    @TempDir
    Path home;

    @Test
    void rejectsUnrequestedOldJvmSafeModeDisabledHookAndUnboundArtifact() {
        var normal = new RuntimeStartupConfig(false, false, false, false);
        assertFalse(VerifiedModelUpdateSkipInstaller.admitted(MISSING_ARTIFACT, normal, false, 17));
        assertFalse(VerifiedModelUpdateSkipInstaller.admitted(MISSING_ARTIFACT, normal, true, 16));
        assertFalse(VerifiedModelUpdateSkipInstaller.admitted(
                MISSING_ARTIFACT, new RuntimeStartupConfig(true, false, false, false), true, 17));
        assertFalse(VerifiedModelUpdateSkipInstaller.admitted(
                MISSING_ARTIFACT,
                new RuntimeStartupConfig(
                        false,
                        false,
                        false,
                        false,
                        false,
                        false,
                        false,
                        Set.of(VerifiedModelUpdateSkipInstaller.HOOK_ID)),
                true,
                17));
        assertFalse(
                VerifiedModelUpdateSkipInstaller.admitted(MISSING_ARTIFACT, normal, true, 17),
                "an artifact without a reviewed model-update contract must not admit");
        assertFalse(
                VerifiedModelUpdateSkipInstaller.admitted(MISSING_ARTIFACT, normal, true, 25),
                "newer JVM still requires the reviewed target contract");
    }

    @Test
    void admitsRequestedArtifactWhoseUpdateClassesMatchAReviewedContract() {
        final Path artifact = System.getProperty("turboism.test.cubismEditorJar") == null
                ? null
                : Path.of(System.getProperty("turboism.test.cubismEditorJar"));
        assumeTrue(
                artifact != null && Files.isRegularFile(artifact),
                "no turboism.test.cubismEditorJar evidence supplied");
        assertTrue(VerifiedModelUpdateSkipInstaller.admitted(
                artifact, new RuntimeStartupConfig(false, false, false, false), true, 17));
    }

    @Test
    void installsBeforeRuntimeAndCleansUpOnFailure() throws Exception {
        NativeOptimizationStartupOrder.assertBeforeRuntime();
    }

    @Test
    void persistedLauncherModelUpdateSkipFalseDisablesWithoutSystemProperty() throws Exception {
        final String prior = System.getProperty(ModelUpdateSkipBridge.ENABLE_PROPERTY);
        System.clearProperty(ModelUpdateSkipBridge.ENABLE_PROPERTY);
        try {
            Files.writeString(home.resolve("config.json"), """
                    {"format":"turboism.runtime.config","schemaVersion":1,"worktreeId":"mus-test","launcher":{"modelUpdateSkip":false}}
                    """);
            final HookEnvironment env = HookEnvironment.builder()
                    .options(AgentOptions.parse("home=" + home, home))
                    .fullRuntimeAdmission(true)
                    .build();
            assertFalse(NativeOptimizationPolicy.modelUpdateSkipEnabled(env));
            assertFalse(ModelUpdateSkipBridge.flagEnabled());
            assertNotNull(DeclarativeHookContributor.of(
                            DeclarativeHooks.byKey("verified-model-update-skip").orElseThrow())
                    .install(env));
        } finally {
            ModelUpdateSkipBridge.setConfiguredDefault(true);
            if (prior == null) System.clearProperty(ModelUpdateSkipBridge.ENABLE_PROPERTY);
            else System.setProperty(ModelUpdateSkipBridge.ENABLE_PROPERTY, prior);
        }
    }

    @Test
    void bindHandlesAbsentRuntimeAndAttachesProjectFileLifecycleSafely() throws Exception {
        final HookEnvironment envWithoutRuntime = HookEnvironment.builder()
                .options(AgentOptions.parse("home=" + home, home))
                .build();
        final Instrumentation instrumentation = (Instrumentation) Proxy.newProxyInstance(
                Instrumentation.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> method.getReturnType() == boolean.class ? false : null);
        final InstallContext context = new InstallContext(
                instrumentation,
                MISSING_ARTIFACT,
                VerifiedModelUpdateSkipInstallerTest.class.getClassLoader(),
                new RuntimeStartupConfig(false, false, false, false),
                Runtime.version().feature());
        final VerifiedModelUpdateSkipInstaller installer = new VerifiedModelUpdateSkipInstaller(context);
        try (ProjectFileLifecycleCoordinator lifecycle = new ProjectFileLifecycleCoordinator()) {
            assertDoesNotThrow(() -> installer.bind(null));
            assertDoesNotThrow(() -> installer.bind(envWithoutRuntime));
            assertNull(installer.projectFileLifecycle());
            assertDoesNotThrow(() -> installer.bindProjectFileLifecycle(null));
            assertNull(installer.projectFileLifecycle());
            assertDoesNotThrow(() -> installer.bindProjectFileLifecycle(lifecycle));
            assertSame(lifecycle, installer.projectFileLifecycle());
        } finally {
            installer.close();
        }
    }

    @Test
    void constructorAcceptsPreBoundProjectFileLifecycleAndCloseIsIdempotent() throws Exception {
        final Instrumentation instrumentation = (Instrumentation) Proxy.newProxyInstance(
                Instrumentation.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> method.getReturnType() == boolean.class ? false : null);
        final InstallContext context = new InstallContext(
                instrumentation,
                MISSING_ARTIFACT,
                VerifiedModelUpdateSkipInstallerTest.class.getClassLoader(),
                new RuntimeStartupConfig(false, false, false, false),
                Runtime.version().feature());
        try (ProjectFileLifecycleCoordinator first = new ProjectFileLifecycleCoordinator();
                ProjectFileLifecycleCoordinator second = new ProjectFileLifecycleCoordinator()) {
            final VerifiedModelUpdateSkipInstaller installer = new VerifiedModelUpdateSkipInstaller(context, first);
            assertSame(first, installer.projectFileLifecycle());
            installer.bindProjectFileLifecycle(second);
            assertSame(second, installer.projectFileLifecycle());
            assertDoesNotThrow(installer::close);
            assertDoesNotThrow(installer::close);
        }
    }
}
