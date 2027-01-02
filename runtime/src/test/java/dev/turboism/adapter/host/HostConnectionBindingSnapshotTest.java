package dev.turboism.adapter.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.HostVerificationEvidence;
import dev.turboism.adapter.RuntimeHostAdapters;
import dev.turboism.kernel.context.BoundaryPolicy;
import dev.turboism.kernel.context.SdkBoundaryProxy;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.SliceContract;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.CubismEditorApiUnavailableException;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.ui.provider.EditorUiProviderInstaller;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

final class HostConnectionBindingSnapshotTest {

    @Test
    void snapshotReadsAreLockFreeAndCacheEffectiveCapabilitiesUntilHookStateChanges() throws Exception {
        final Object monitor = new Object();
        final HostSessionCoordinators coordinators =
                new HostSessionCoordinators(null, Locale::getDefault, ignored -> {});
        final HostConnectionBinding binding = new HostConnectionBinding(coordinators, monitor);

        final VerifiedMemberResolver resolver = TestVerifiedResolvers.createCompatible(
                "5.3.05",
                "5.3.05",
                "adapter.editor-model",
                Set.of("cubism.editor-model.read", "cubism.editor-model.texture.read"),
                Map.of(
                        "cubism.editor-model.read", List.of("structure"),
                        "cubism.editor-model.texture.read", List.of("hook:test-texture-hook")),
                List.of(StaticSelector.classSelector(
                        "fixture.snapshot.class",
                        HostConnectionBindingSnapshotTest.class.getName().replace('.', '/'))),
                HostConnectionBindingSnapshotTest.class.getClassLoader());

        final ClassLoader loader = HostConnectionBindingSnapshotTest.class.getClassLoader();
        final Path artifact = Path.of("host/Live2D_Cubism.jar");
        final SliceContract contract = new SliceContract(
                "editor-model",
                "5.3.05",
                "cubism-5.3.05-editor-model.json",
                "fixture.snapshot.editor-model",
                "adapter.editor-model",
                "5.3.05",
                503050001,
                new HostArtifactDigest(1, "a".repeat(64)),
                true,
                Set.of("cubism.editor-model.read", "cubism.editor-model.texture.read"),
                Map.of());
        final HostInstanceDescriptor base = HostSessionTest.descriptor("snapshot-session");
        final HostVerificationEvidence evidence = HostVerificationEvidence.withEditorModel(
                base.verificationEvidence().projectWorkspace(),
                new HostVerificationEvidence.Slice(
                        base.verificationEvidence().projectWorkspace().reviewedRecord(),
                        artifact,
                        loader,
                        Optional.of(contract)));
        final HostInstanceDescriptor descriptor = new HostInstanceDescriptor("snapshot-session", evidence);
        final HostAdapterConnection connection = HostAdapterConnection.of(
                RuntimeHostAdapters.safeMode(), UnavailableCubismModelAccess.INSTANCE, resolver);
        final EditorUiProviderInstaller.Installation providers = binding.installEditorUiProviders(connection, 1L);

        assertTrue(binding.optionalEditorModelResolver().isEmpty());
        assertTrue(binding.admittedCubismCapabilities().isEmpty());

        binding.commit(descriptor, connection, HostConnectionKey.from(descriptor), providers, 1L);

        // 1. Verify lock-free reads do not block when another thread holds binding's monitor.
        final CountDownLatch monitorLocked = new CountDownLatch(1);
        final CountDownLatch releaseMonitor = new CountDownLatch(1);
        final ExecutorService holder = Executors.newSingleThreadExecutor();
        try {
            final Future<?> lockTask = holder.submit(() -> {
                synchronized (monitor) {
                    monitorLocked.countDown();
                    try {
                        releaseMonitor.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                    }
                }
            });
            assertTrue(monitorLocked.await(5, TimeUnit.SECONDS));

            assertSame(resolver, binding.optionalEditorModelResolver().orElseThrow());
            final Set<String> fullCapabilities = binding.admittedCubismCapabilities();
            assertTrue(fullCapabilities.contains("cubism.editor-model.read"));
            assertTrue(fullCapabilities.contains("cubism.editor-model.texture.read"));
            assertSame(fullCapabilities, binding.admittedCubismCapabilities());

            // 2. Defer a hook so unavailableCapabilities is non-empty: repeated calls must return
            //    the exact same cached immutable Set reference for PolicySnapshot.matches().
            resolver.deferCapabilitiesRequiringHook("test-texture-hook");
            final Set<String> deferredFirst = binding.admittedCubismCapabilities();
            final Set<String> deferredSecond = binding.admittedCubismCapabilities();
            assertTrue(deferredFirst.contains("cubism.editor-model.read"));
            assertFalse(deferredFirst.contains("cubism.editor-model.texture.read"));
            assertSame(
                    deferredFirst,
                    deferredSecond,
                    "admittedCubismCapabilities must return cached Set reference when unavailableCapabilities is unchanged");

            // Verify BoundaryPolicy.AvailabilityPolicy enforces immediately on hook transitions.
            final BoundaryPolicy.AvailabilityPolicy availability = new BoundaryPolicy.AvailabilityPolicy(
                    () -> binding.optionalEditorModelResolver().map(VerifiedMemberResolver::cubismVersion),
                    binding::admittedCubismCapabilities,
                    () -> binding.optionalEditorModelResolver().map(VerifiedMemberResolver::admittedCubismVersion));
            final SdkBoundaryProxy proxy = new SdkBoundaryProxy(BoundaryPolicy.forAvailability(availability));
            final ModelTextures rawTextures = (ModelTextures) Proxy.newProxyInstance(
                    ModelTextures.class.getClassLoader(),
                    new Class<?>[] {ModelTextures.class},
                    (p, method, args) -> "rawImages".equals(method.getName()) ? List.of() : null);
            final ModelTextures guardedTextures = proxy.wrap(rawTextures, ModelTextures.class);

            assertThrows(CubismEditorApiUnavailableException.class, guardedTextures::rawImages);

            // 3. Completing hook binding immediately restores the capability and refreshes the Set.
            resolver.completeHookBinding("test-texture-hook");
            final Set<String> restored = binding.admittedCubismCapabilities();
            assertSame(fullCapabilities, restored);
            assertEquals(List.of(), guardedTextures.rawImages());

            // 4. Permanently disabling hook immediately fails closed and caches the new Set.
            resolver.disableCapabilitiesRequiringHook("test-texture-hook");
            final Set<String> disabledFirst = binding.admittedCubismCapabilities();
            final Set<String> disabledSecond = binding.admittedCubismCapabilities();
            assertTrue(disabledFirst.contains("cubism.editor-model.read"));
            assertFalse(disabledFirst.contains("cubism.editor-model.texture.read"));
            assertNotSame(fullCapabilities, disabledFirst);
            assertSame(disabledFirst, disabledSecond);
            assertThrows(CubismEditorApiUnavailableException.class, guardedTextures::rawImages);

            releaseMonitor.countDown();
            lockTask.get(5, TimeUnit.SECONDS);
        } finally {
            releaseMonitor.countDown();
            holder.shutdownNow();
            holder.awaitTermination(5, TimeUnit.SECONDS);
        }

        // 5. Releasing resets the volatile snapshot to EMPTY (fail-closed).
        assertTrue(binding.release().succeeded());
        assertFalse(binding.optionalEditorModelResolver().isPresent());
        assertTrue(binding.admittedCubismCapabilities().isEmpty());
    }
}
