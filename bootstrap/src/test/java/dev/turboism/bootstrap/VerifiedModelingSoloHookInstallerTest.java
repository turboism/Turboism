package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.modeling.ModelingSoloHookTransformer;
import dev.turboism.adapter.cubism.modeling.NativeModelingSoloBridge;
import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.bootstrap.contributor.modeling.ModelingSoloHookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.policy.NativeOptimizationPolicy;
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.mapping.verification.ModelingSoloVerificationManifest;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.modeling.ModelingSoloSliceLoader;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.io.InputStream;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

final class VerifiedModelingSoloHookInstallerTest {

    @Test
    void contributorRespectsStartupPolicyAndFailsClosedWithoutEditorModelSlice() {
        final ModelingSoloHookContributor contributor = new ModelingSoloHookContributor();
        final Instrumentation instrumentation = dummyInstrumentation();

        final HookEnvironment unadmittedEnv = HookEnvironment.builder()
                .instrumentation(instrumentation)
                .fullRuntimeAdmission(false)
                .profile("5.3.05")
                .build();
        assertFalse(contributor.admitted(unadmittedEnv), "missing editor-model slice must fail closed");

        final RuntimeStartupConfig disabledPolicy =
                new RuntimeStartupConfig(false, false, false, false, false, false, false, Set.of(contributor.id()));
        final HookEnvironment disabledEnv = HookEnvironment.builder()
                .instrumentation(instrumentation)
                .startupPolicy(disabledPolicy)
                .build();
        final String disabledRefusal = NativeOptimizationPolicy.startupPolicyRefusal(contributor, disabledEnv);
        assertNotNull(disabledRefusal, "hooks.disabledIds must refuse ModelingSoloHookContributor");
        assertTrue(disabledRefusal.contains(contributor.id()), disabledRefusal);

        final HookEnvironment safeModeEnv = HookEnvironment.builder()
                .instrumentation(instrumentation)
                .safeMode(true)
                .build();
        assertNotNull(
                NativeOptimizationPolicy.startupPolicyRefusal(contributor, safeModeEnv),
                "safe mode must refuse ModelingSoloHookContributor");
    }

    @Test
    @ReviewedCubismArtifactTest
    void staticVerificationWeavesModelingViewAcrossAll21ReviewedReleasesAndGatesDisplayControls() throws Exception {
        final Path refRoot = ReviewedCubismArtifactTestPaths.root();
        Assumptions.assumeTrue(Files.isDirectory(refRoot), () -> "Cubism reference root not present: " + refRoot);

        int verifiedLegacy = 0;
        int verifiedModern = 0;

        for (final HostArtifactDigest artifact : ReviewedHostArtifacts.all()) {
            final String version =
                    ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow();
            final Path jarPath = ReviewedCubismArtifactTestPaths.jar(refRoot, version);
            Assumptions.assumeTrue(jarPath != null, () -> "Missing jar for " + version + " under " + refRoot);

            final String modelingViewInternalName =
                    TargetClassTable.value("modeling-solo", version, "modelingViewInternalName");
            final boolean is53Plus = version.startsWith("5.3.");
            assertEquals(
                    is53Plus,
                    Boolean.parseBoolean(TargetClassTable.value("modeling-solo", version, "supportsDisplayControls")),
                    "supportsDisplayControls boundary mismatch for " + version);

            try (URLClassLoader loader = new URLClassLoader(
                            new URL[] {jarPath.toUri().toURL()},
                            VerifiedModelingSoloHookInstallerTest.class.getClassLoader());
                    JarFile jarFile = new JarFile(jarPath.toFile())) {
                final VerifiedMemberResolver resolver = ModelingSoloSliceLoader.loadForVersion(version, loader)
                        .orElseThrow(() -> new AssertionError("Missing modeling-solo slice for " + version));
                final boolean authorizesDisplayControls = resolver.authorizesFeature(
                        ModelingSoloVerificationManifest.ADAPTER_SLICE_ID,
                        ModelingSoloVerificationManifest.DISPLAY_CONTROLS_CAPABILITY_ID,
                        ModelingSoloVerificationManifest.DISPLAY_CONTROL_ALIASES);
                assertEquals(
                        is53Plus,
                        authorizesDisplayControls,
                        "display-controls capability authorization mismatch for " + version);

                final StaticSelector updateSoloStateSelector =
                        resolver.verifiedSelector("cubism.modeling-solo.modeling-view.update-solo-state");
                final StaticSelector setSoloSelector =
                        resolver.verifiedSelector("cubism.modeling-solo.modeling-view.set-solo");
                final StaticSelector setSoloMaskColorSelector =
                        resolver.verifiedSelector("cubism.modeling-solo.modeling-view.set-solo-mask-color");
                final StaticSelector setApplyOpacitySelector = is53Plus
                        ? resolver.verifiedSelector("cubism.modeling-solo.modeling-view.set-enable-apply-opacity")
                        : null;
                final StaticSelector setApplyColorSelector = is53Plus
                        ? resolver.verifiedSelector("cubism.modeling-solo.modeling-view.set-enable-apply-color")
                        : null;

                final ModelingSoloHookTransformer transformer = new ModelingSoloHookTransformer(
                        loader,
                        updateSoloStateSelector,
                        setSoloSelector,
                        setSoloMaskColorSelector,
                        setApplyOpacitySelector,
                        setApplyColorSelector);
                assertEquals(modelingViewInternalName, updateSoloStateSelector.ownerInternalName());

                final JarEntry entry = jarFile.getJarEntry(modelingViewInternalName + ".class");
                assertNotNull(entry, "Missing modeling view class " + modelingViewInternalName + " in " + version);
                final byte[] originalBytes;
                try (InputStream in = jarFile.getInputStream(entry)) {
                    originalBytes = in.readAllBytes();
                }
                final byte[] wovenBytes =
                        transformer.transform(null, loader, modelingViewInternalName, null, null, originalBytes);
                assertNotNull(wovenBytes, "Transformer refused " + modelingViewInternalName + " in " + version);
                assertFalse(
                        Arrays.equals(originalBytes, wovenBytes),
                        "Woven bytecode must differ from original for " + modelingViewInternalName + " in " + version);

                final String wovenText = new String(wovenBytes, StandardCharsets.ISO_8859_1);
                assertTrue(
                        wovenText.contains(NativeModelingSoloBridge.ON_SOLO_STATE_BEFORE_UPDATE_PROPERTY),
                        "Woven bytecode must include entry baseline bridge slot in " + version);
                assertTrue(
                        wovenText.contains(NativeModelingSoloBridge.ON_SOLO_STATE_UPDATED_PROPERTY),
                        "Woven bytecode must include exit update bridge slot in " + version);
            }

            if (is53Plus) {
                verifiedModern++;
            } else {
                verifiedLegacy++;
            }
        }

        assertEquals(15, verifiedLegacy, "expected all 15 Cubism 5.0.00-5.2.03 releases to be verified");
        assertEquals(6, verifiedModern, "expected all 6 Cubism 5.3.00-5.3.05 releases to be verified");
    }

    private static Instrumentation dummyInstrumentation() {
        return (Instrumentation) Proxy.newProxyInstance(
                Instrumentation.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isRetransformClassesSupported", "isRedefineClassesSupported" -> true;
                    case "getAllLoadedClasses" -> new Class<?>[0];
                    default -> null;
                });
    }
}
