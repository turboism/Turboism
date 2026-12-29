package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.archive.DocumentArchiveHostProfile;
import dev.turboism.adapter.cubism.archive.DocumentFormatCheckTransformer;
import dev.turboism.bootstrap.contributor.archive.DocumentFormatCheckHookContributor;
import dev.turboism.bootstrap.installer.archive.VerifiedDocumentFormatCheckHookInstaller;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class VerifiedDocumentFormatCheckHookInstallerTest {

    @TempDir
    Path tempDir;

    @Test
    void contributorMetadataAndSafeModeAdmissionGateWorkCorrectly() throws Exception {
        final DocumentFormatCheckHookContributor contributor = new DocumentFormatCheckHookContributor();
        assertEquals("TURBOISM_DOCUMENT_FORMAT_CHECK_HOOK", contributor.id());
        assertEquals("document-archive-extension", contributor.policyId());
        assertEquals(HookContributor.Phase.HOST_RESOLVED, contributor.phase());
        assertTrue(contributor.defersWeave());
        assertTrue(contributor.closesOnProcessExit());
        assertFalse(contributor.requiredInSafeMode());

        final Path dummyJar = Files.write(tempDir.resolve("Live2D_Cubism.jar"), new byte[] {0x50, 0x4B, 0x05, 0x06});
        final HostClassLocator.LocatedHost host =
                new HostClassLocator.LocatedHost(Object.class, getClass().getClassLoader(), dummyJar);
        final Instrumentation retransformable = fakeInstrumentation(true, new ArrayList<>(), new ArrayList<>());
        final Instrumentation nonRetransformable = fakeInstrumentation(false, new ArrayList<>(), new ArrayList<>());

        final HookEnvironment admittedEnv = HookEnvironment.builder()
                .instrumentation(retransformable)
                .host(host)
                .profile("5.3.05")
                .fullRuntimeAdmission(true)
                .safeMode(false)
                .build();
        assertTrue(contributor.admitted(admittedEnv));

        // Safe mode must refuse admission.
        final HookEnvironment safeModeEnv = HookEnvironment.builder()
                .instrumentation(retransformable)
                .host(host)
                .profile("5.3.05")
                .fullRuntimeAdmission(true)
                .safeMode(true)
                .build();
        assertFalse(contributor.admitted(safeModeEnv));

        // Unadmitted runtime or unreviewed version must refuse admission.
        final HookEnvironment unadmittedEnv = HookEnvironment.builder()
                .instrumentation(retransformable)
                .host(host)
                .profile("5.3.05")
                .fullRuntimeAdmission(false)
                .safeMode(false)
                .build();
        assertFalse(contributor.admitted(unadmittedEnv));

        final HookEnvironment unreviewedVersionEnv = HookEnvironment.builder()
                .instrumentation(retransformable)
                .host(host)
                .profile("9.9.99")
                .fullRuntimeAdmission(true)
                .safeMode(false)
                .build();
        assertFalse(contributor.admitted(unreviewedVersionEnv));

        // Missing retransform capability must refuse admission.
        final HookEnvironment noRetransformEnv = HookEnvironment.builder()
                .instrumentation(nonRetransformable)
                .host(host)
                .profile("5.3.05")
                .fullRuntimeAdmission(true)
                .safeMode(false)
                .build();
        assertFalse(contributor.admitted(noRetransformEnv));
    }

    @Test
    void contributorAndInstallerRegisterAndCleanlyDeactivateTransformer() throws Exception {
        final Path dummyJar = Files.write(tempDir.resolve("Live2D_Cubism.jar"), new byte[] {0x50, 0x4B, 0x05, 0x06});
        final List<ClassFileTransformer> added = new ArrayList<>();
        final List<ClassFileTransformer> removed = new ArrayList<>();
        final Instrumentation instrumentation = fakeInstrumentation(true, added, removed);
        final HostClassLocator.LocatedHost host =
                new HostClassLocator.LocatedHost(Object.class, getClass().getClassLoader(), dummyJar);

        final HookEnvironment env = HookEnvironment.builder()
                .instrumentation(instrumentation)
                .host(host)
                .profile("5.3.05")
                .fullRuntimeAdmission(true)
                .safeMode(false)
                .build();

        final DocumentFormatCheckHookContributor contributor = new DocumentFormatCheckHookContributor();
        try (AutoCloseable handle = contributor.install(env)) {
            assertInstanceOf(VerifiedDocumentFormatCheckHookInstaller.class, handle);
            assertEquals(1, added.size());
            assertInstanceOf(DocumentFormatCheckTransformer.class, added.get(0));
            assertTrue(removed.isEmpty());
        }
        assertEquals(1, removed.size());
        assertEquals(added.get(0), removed.get(0));
    }

    @Test
    void installerCloseIsIdempotent() throws Exception {
        final Path dummyJar = Files.write(tempDir.resolve("Live2D_Cubism.jar"), new byte[] {0x50, 0x4B, 0x05, 0x06});
        final List<ClassFileTransformer> added = new ArrayList<>();
        final List<ClassFileTransformer> removed = new ArrayList<>();
        final Instrumentation instrumentation = fakeInstrumentation(true, added, removed);
        final DocumentArchiveHostProfile profile =
                DocumentArchiveHostProfile.forReviewedVersion("5.0.00").orElseThrow();

        final VerifiedDocumentFormatCheckHookInstaller installer = new VerifiedDocumentFormatCheckHookInstaller(
                instrumentation, dummyJar, getClass().getClassLoader(), profile, null, message -> {});
        installer.install();
        assertEquals(1, added.size());

        installer.close();
        installer.close();
        assertEquals(1, removed.size());
    }

    private static Instrumentation fakeInstrumentation(
            final boolean retransformSupported,
            final List<ClassFileTransformer> added,
            final List<ClassFileTransformer> removed) {
        return (Instrumentation) Proxy.newProxyInstance(
                Instrumentation.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isRetransformClassesSupported" -> retransformSupported;
                    case "addTransformer" -> {
                        added.add((ClassFileTransformer) args[0]);
                        yield null;
                    }
                    case "removeTransformer" -> {
                        removed.add((ClassFileTransformer) args[0]);
                        yield true;
                    }
                    case "getAllLoadedClasses" -> new Class<?>[0];
                    case "isModifiableClass" -> false;
                    case "retransformClasses" -> null;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
