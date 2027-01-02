package dev.turboism.adapter.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import dev.turboism.adapter.HostVerificationEvidence;
import dev.turboism.adapter.RuntimeHostAdapters;
import dev.turboism.adapter.cubism.HostSnapshotSource;
import dev.turboism.adapter.cubism.NativeLabelColorAuthoring;
import dev.turboism.adapter.cubism.editor.history.NativeEditIngressSessionTest;
import dev.turboism.adapter.cubism.editor.history.NativeUndoIngressObserverTest;
import dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator;
import dev.turboism.adapter.cubism.optimization.paramrow.ParameterRowRepaintArtifactTest;
import dev.turboism.adapter.cubism.workspace.ProjectWorkspaceAdapter;
import dev.turboism.diagnostics.AdapterResult;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.ClipMaskSnapshot;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectFileOperation;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.WorkspaceSnapshot;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.appearance.PaletteEntry;
import dev.turboism.sdk.ui.workspace.WorkspaceId;
import dev.turboism.sdk.ui.workspace.WorkspaceOperationResult;
import dev.turboism.sdk.ui.workspace.WorkspaceStatus;
import dev.turboism.test.concurrent.Await;
import dev.turboism.testkit.RecordingHostSnapshotSource;
import dev.turboism.ui.contribution.EditorUiContributionProvider;
import dev.turboism.ui.surface.StatusToolbarAdapter;
import dev.turboism.ui.workspace.WorkspaceHostProvider;
import java.io.File;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class HostSessionTest {

    @Test
    void adapterAccessReturnsEmptyWhenActiveConnectionHasNoOptionalOverlayResolver() {
        HostSession session =
                new HostSession(() -> Optional.of(descriptor("session-a")), ignored -> new HostAdapterConnection() {
                    @Override
                    public RuntimeHostAdapters adapters() {
                        return HostSessionTest.adapters("session-a");
                    }

                    @Override
                    public void close() {}
                });

        assertEquals(HostSession.State.ACTIVE, session.refresh());
        assertTrue(session.adapterAccess().boundingBoxOverlayResolver().isEmpty());
    }

    @Test
    void attachEventBrokerSubscribesDecoupledCleanupAndDetachesAllSubscribersOnClose() {
        final dev.turboism.core.event.RuntimeEventBroker broker =
                dev.turboism.core.event.RuntimeEventBroker.synchronousOnly();
        final HostSession session = new HostSession(() -> Optional.empty());
        session.attachEventBroker(broker);
        assertTrue(
                broker.hasObserversFor(dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.After.class),
                "HostSession coordinators should self-subscribe on the attached RuntimeEventBroker");

        // Register a throwing observer to verify fault isolation does not break other cleanup subscribers.
        final AtomicInteger survivorInvocations = new AtomicInteger();
        final Registration throwing = broker.subscribeInternal(
                broker.pluginOwner("test-throwing-observer"),
                dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.After.class,
                dev.turboism.sdk.event.EventPriority.HIGHEST,
                event -> {
                    throw new IllegalStateException("simulated observer failure");
                });
        final Registration survivor = broker.subscribeInternal(
                broker.pluginOwner("test-survivor-observer"),
                dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.After.class,
                dev.turboism.sdk.event.EventPriority.LOWEST,
                event -> survivorInvocations.incrementAndGet());
        try {
            final var invocation = session.projectFileLifecycle()
                    .begin(new ProjectFileOperation(
                            ProjectContentKind.MODEL,
                            ProjectFileOperationType.CLOSE,
                            Optional.of("model-1"),
                            "Model",
                            Optional.empty()));
            session.projectFileLifecycle()
                    .complete(
                            invocation,
                            new ProjectContentSnapshot(
                                    "model-1",
                                    "Model",
                                    ProjectContentKind.MODEL,
                                    Optional.empty(),
                                    List.of(),
                                    List.of()),
                            true,
                            null);
            assertEquals(1, survivorInvocations.get());
        } finally {
            throwing.close();
            survivor.close();
        }

        session.close();
        assertFalse(
                broker.hasObserversFor(dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.After.class),
                "All HostSession cleanup subscriptions must detach on session.close()");
    }

    @Test
    void attachEventBrokerWiresWorkspaceCoordinatorToSessionBroker() {
        final dev.turboism.core.event.RuntimeEventBroker broker =
                dev.turboism.core.event.RuntimeEventBroker.synchronousOnly();
        final HostSession session =
                new HostSession(() -> Optional.of(descriptor("ws-session")), ignored -> new HostAdapterConnection() {
                    @Override
                    public RuntimeHostAdapters adapters() {
                        return HostSessionTest.adapters("ws-session");
                    }

                    @Override
                    public WorkspaceHostProvider workspaceProvider() {
                        return availableWorkspaceProvider();
                    }

                    @Override
                    public void close() {}
                });
        session.attachEventBroker(broker);
        assertEquals(HostSession.State.ACTIVE, session.refresh());

        final java.util.List<String> phases = new java.util.concurrent.CopyOnWriteArrayList<>();
        final Registration r1 = broker.subscribeInternal(
                broker.pluginOwner("test-session-ws-veto"),
                dev.turboism.sdk.ui.workspace.event.WorkspaceLifecycleEvent.BeforeVeto.class,
                dev.turboism.sdk.event.EventPriority.NORMAL,
                event -> phases.add("BeforeVeto:" + event.transition().operation()));
        final Registration r2 = broker.subscribeInternal(
                broker.pluginOwner("test-session-ws-before"),
                dev.turboism.sdk.ui.workspace.event.WorkspaceLifecycleEvent.Before.class,
                dev.turboism.sdk.event.EventPriority.NORMAL,
                event -> phases.add("Before:" + event.transition().operation()));
        final Registration r3 = broker.subscribeInternal(
                broker.pluginOwner("test-session-ws-on"),
                dev.turboism.sdk.ui.workspace.event.WorkspaceLifecycleEvent.On.class,
                dev.turboism.sdk.event.EventPriority.NORMAL,
                event -> phases.add("On:" + event.transition().operation()));
        final Registration r4 = broker.subscribeInternal(
                broker.pluginOwner("test-session-ws-after"),
                dev.turboism.sdk.ui.workspace.event.WorkspaceLifecycleEvent.After.class,
                dev.turboism.sdk.event.EventPriority.NORMAL,
                event -> phases.add("After:" + event.transition().operation()));
        try {
            final WorkspaceOperationResult result =
                    session.workspaceCoordinator().switchTo(new WorkspaceId("animation"));
            assertEquals(WorkspaceOperationResult.Outcome.CHANGED, result.outcome());
            assertEquals(List.of("BeforeVeto:SWITCH", "Before:SWITCH", "On:SWITCH", "After:SWITCH"), phases);
        } finally {
            r1.close();
            r2.close();
            r3.close();
            r4.close();
            session.close();
        }
    }

    @Test
    void adapterAccessViewsShareHostOwnedModelAppearanceSource() {
        final HostSession session = new HostSession(() -> Optional.empty());

        final RuntimeHostAdapterAccess firstView = session.adapterAccess();
        final RuntimeHostAdapterAccess secondView = session.adapterAccess();

        assertSame(session.modelAppearanceSource(), firstView.modelAppearanceSource());
        assertSame(firstView.modelAppearanceSource(), secondView.modelAppearanceSource());
        session.close();
    }

    @Test
    void projectCloseListenerRemovesOnlySuccessfulContentAndInvalidateStillClearsAll() {
        final HostSession session = new HostSession(() -> Optional.empty());
        final RecordingHostSnapshotSource source = RecordingHostSnapshotSource.builder()
                .document(openDocument("content-a", "model-a"))
                .model(model("model-a"))
                .hostPresent(true)
                .invalidationToken(1L)
                .build();
        final RuntimeModelAppearanceAccess accessA = RuntimeModelAppearanceAccess.create(
                "plugin-a",
                1L,
                PermissionChecker.allowAll(),
                source,
                session.paletteAppearanceCoordinator(),
                () -> 0L,
                () -> 0L,
                () -> 0L,
                NativeLabelColorAuthoring.unavailable());
        final PaletteEntry aEntry =
                accessA.part("model-a", "PartA", 0L).partPaletteEntry().orElseThrow();
        aEntry.overrideBold(true);

        source.setDocument(openDocument("content-b", "model-b"));
        source.setModel(model("model-b"));
        source.setInvalidationToken(2L);
        final RuntimeModelAppearanceAccess accessB = RuntimeModelAppearanceAccess.create(
                "plugin-b",
                1L,
                PermissionChecker.allowAll(),
                source,
                session.paletteAppearanceCoordinator(),
                () -> 0L,
                () -> 0L,
                () -> 0L,
                NativeLabelColorAuthoring.unavailable());
        final PaletteEntry bEntry =
                accessB.part("model-b", "PartA", 0L).partPaletteEntry().orElseThrow();
        bEntry.overrideBold(false);

        final ProjectFileOperation closeA = new ProjectFileOperation(
                ProjectContentKind.MODEL,
                ProjectFileOperationType.CLOSE,
                Optional.of("content-a"),
                "Model A",
                Optional.empty());
        final ProjectContentSnapshot contentA = new ProjectContentSnapshot(
                "content-a", "Model A", ProjectContentKind.MODEL, Optional.empty(), List.of(), List.of());
        session.projectFileLifecycle().complete(session.projectFileLifecycle().begin(closeA), contentA, true, null);
        session.projectFileLifecycle().awaitIdle();
        assertEquals(Optional.of(false), bEntry.resolved().bold());

        source.setDocument(openDocument("content-a", "model-a"));
        source.setModel(model("model-a"));
        source.setInvalidationToken(3L);
        final RuntimeModelAppearanceAccess afterCloseAccess = RuntimeModelAppearanceAccess.create(
                "plugin-closed",
                1L,
                PermissionChecker.allowAll(),
                source,
                session.paletteAppearanceCoordinator(),
                () -> 0L,
                () -> 0L,
                () -> 0L,
                NativeLabelColorAuthoring.unavailable());
        final PaletteEntry afterCloseEntry =
                afterCloseAccess.part("model-a", "PartA", 0L).partPaletteEntry().orElseThrow();
        assertTrue(afterCloseEntry.resolved().bold().isEmpty());
        final RuntimeModelAppearanceAccess rejectedAccess = RuntimeModelAppearanceAccess.create(
                "plugin-c",
                1L,
                PermissionChecker.allowAll(),
                source,
                session.paletteAppearanceCoordinator(),
                () -> 0L,
                () -> 0L,
                () -> 0L,
                NativeLabelColorAuthoring.unavailable());
        final PaletteEntry rejectedEntry =
                rejectedAccess.part("model-a", "PartA", 0L).partPaletteEntry().orElseThrow();
        rejectedEntry.overrideBold(true);
        final ProjectFileOperation closeRejected = new ProjectFileOperation(
                ProjectContentKind.MODEL,
                ProjectFileOperationType.CLOSE,
                Optional.of("content-a"),
                "Model A",
                Optional.empty());
        session.projectFileLifecycle()
                .complete(session.projectFileLifecycle().begin(closeRejected), contentA, false, null);
        session.projectFileLifecycle()
                .complete(
                        session.projectFileLifecycle().begin(closeRejected),
                        contentA,
                        false,
                        new IllegalStateException("native close failed"));
        assertEquals(Optional.of(true), rejectedEntry.resolved().bold());

        assertEquals(HostSession.State.SAFE_MODE, session.refresh());
        assertTrue(rejectedEntry.resolved().bold().isEmpty());
        session.close();
    }

    private static HostSnapshotSource.HostDocument openDocument(final String contentId, final String modelId) {
        return new HostSnapshotSource.HostDocument(
                "document-" + contentId,
                "Model",
                DocumentKind.MODEL,
                "models/" + contentId + ".cmo3",
                Optional.empty(),
                Optional.of(contentId),
                Optional.of(model(modelId)),
                Optional.empty());
    }

    private static HostSnapshotSource.HostModel model(final String modelId) {
        return new HostSnapshotSource.HostModel(modelId, "Model", List.of(), List.of(), List.of());
    }

    @Test
    void modelContentCloseReleasesTheUnboundBorrowedModelThroughTheSession() {
        final AtomicInteger releases = new AtomicInteger();
        final HostSession session = new HostSession(
                () -> Optional.of(descriptor("session-a")),
                ignored ->
                        HostAdapterConnection.of(RuntimeHostAdapters.safeMode(), new ReleasingModelAccess(releases)));
        assertEquals(HostSession.State.ACTIVE, session.refresh());

        final ProjectFileOperation closeModel = new ProjectFileOperation(
                ProjectContentKind.MODEL,
                ProjectFileOperationType.CLOSE,
                Optional.of("content-a"),
                "Model A",
                Optional.empty());
        final ProjectContentSnapshot modelContent = new ProjectContentSnapshot(
                "content-a", "Model A", ProjectContentKind.MODEL, Optional.empty(), List.of(), List.of());
        session.projectFileLifecycle()
                .complete(session.projectFileLifecycle().begin(closeModel), modelContent, true, null);
        session.projectFileLifecycle().awaitIdle();
        assertEquals(1, releases.get(), "a successful MODEL close requests the release");

        final ProjectFileOperation closeAnimation = new ProjectFileOperation(
                ProjectContentKind.ANIMATION,
                ProjectFileOperationType.CLOSE,
                Optional.of("animation-a"),
                "Scene",
                Optional.empty());
        final ProjectContentSnapshot animationContent = new ProjectContentSnapshot(
                "animation-a", "Scene", ProjectContentKind.ANIMATION, Optional.empty(), List.of(), List.of());
        session.projectFileLifecycle()
                .complete(session.projectFileLifecycle().begin(closeAnimation), animationContent, true, null);
        session.projectFileLifecycle()
                .complete(session.projectFileLifecycle().begin(closeModel), modelContent, false, null);
        session.projectFileLifecycle().awaitIdle();
        assertEquals(1, releases.get(), "non-MODEL and failed closes never request the release");
        session.close();
    }

    @Test
    void modelContentCloseEvictsParameterRowRepaintBridgeOnlyOnSuccessfulModelClose() throws Exception {
        final HostSession session = new HostSession(() -> Optional.empty());
        try (ParameterRowRepaintArtifactTest.SyntheticBridgeSession bridge =
                ParameterRowRepaintArtifactTest.openSyntheticBridge()) {
            assertTrue(bridge.runSelectionUpdate());
            assertEquals(1L, bridge.baselinePasses());
            assertEquals(0L, bridge.incrementalPasses());

            assertTrue(bridge.runSelectionUpdate());
            assertEquals(1L, bridge.baselinePasses());
            assertEquals(1L, bridge.incrementalPasses());

            // Non-MODEL close must not evict the bridge cache.
            final ProjectFileOperation closeAnimation = new ProjectFileOperation(
                    ProjectContentKind.ANIMATION,
                    ProjectFileOperationType.CLOSE,
                    Optional.of("animation-a"),
                    "Scene",
                    Optional.empty());
            final ProjectContentSnapshot animationContent = new ProjectContentSnapshot(
                    "animation-a", "Scene", ProjectContentKind.ANIMATION, Optional.empty(), List.of(), List.of());
            session.projectFileLifecycle()
                    .complete(session.projectFileLifecycle().begin(closeAnimation), animationContent, true, null);
            session.projectFileLifecycle().awaitIdle();

            assertTrue(bridge.runSelectionUpdate());
            assertEquals(1L, bridge.baselinePasses(), "ANIMATION close must not evict parameter-row bridge");
            assertEquals(2L, bridge.incrementalPasses());

            // Failed MODEL close must not evict the bridge cache.
            final ProjectFileOperation closeModel = new ProjectFileOperation(
                    ProjectContentKind.MODEL,
                    ProjectFileOperationType.CLOSE,
                    Optional.of("content-a"),
                    "Model A",
                    Optional.empty());
            final ProjectContentSnapshot modelContent = new ProjectContentSnapshot(
                    "content-a", "Model A", ProjectContentKind.MODEL, Optional.empty(), List.of(), List.of());
            session.projectFileLifecycle()
                    .complete(session.projectFileLifecycle().begin(closeModel), modelContent, false, null);
            session.projectFileLifecycle().awaitIdle();

            assertTrue(bridge.runSelectionUpdate());
            assertEquals(1L, bridge.baselinePasses(), "failed MODEL close must not evict parameter-row bridge");
            assertEquals(3L, bridge.incrementalPasses());

            // Successful MODEL close evicts the bridge cache, forcing the next pass to rebuild cleanly.
            session.projectFileLifecycle()
                    .complete(session.projectFileLifecycle().begin(closeModel), modelContent, true, null);
            session.projectFileLifecycle().awaitIdle();

            assertTrue(bridge.runSelectionUpdate());
            assertEquals(2L, bridge.baselinePasses(), "successful MODEL close must evict parameter-row bridge");
            assertEquals(3L, bridge.incrementalPasses());
        } finally {
            session.close();
        }
    }

    @Test
    void modelContentCloseEvictsAtlasInteractiveRenderBridgeOnlyOnSuccessfulModelClose() throws Exception {
        final HostSession session = new HostSession(() -> Optional.empty());
        try (dev.turboism.adapter.cubism.optimization.atlas.interactive.AtlasInteractiveRenderArtifactTest
                        .SyntheticBridgeSession
                bridge = dev.turboism.adapter.cubism.optimization.atlas.interactive.AtlasInteractiveRenderArtifactTest
                        .openSyntheticBridge()) {
            bridge.renderOverlay();
            assertEquals(1L, bridge.spriteBuilds());
            assertEquals(0L, bridge.spriteHits());
            assertEquals(1, bridge.compiledOverlayCount());
            assertEquals(1, bridge.cachedSpriteCount());
            assertTrue(bridge.estimatedBytes() > 0L);

            bridge.renderOverlay();
            assertEquals(1L, bridge.spriteBuilds());
            assertEquals(1L, bridge.spriteHits());

            // Non-MODEL close must not evict the interactive sprite cache.
            final ProjectFileOperation closeAnimation = new ProjectFileOperation(
                    ProjectContentKind.ANIMATION,
                    ProjectFileOperationType.CLOSE,
                    Optional.of("animation-a"),
                    "Scene",
                    Optional.empty());
            final ProjectContentSnapshot animationContent = new ProjectContentSnapshot(
                    "animation-a", "Scene", ProjectContentKind.ANIMATION, Optional.empty(), List.of(), List.of());
            session.projectFileLifecycle()
                    .complete(session.projectFileLifecycle().begin(closeAnimation), animationContent, true, null);
            session.projectFileLifecycle().awaitIdle();

            assertEquals(1, bridge.compiledOverlayCount(), "ANIMATION close must not clear compiledByList");
            assertEquals(1, bridge.cachedSpriteCount(), "ANIMATION close must not clear spritesByKey");
            assertTrue(bridge.estimatedBytes() > 0L);
            bridge.renderOverlay();
            assertEquals(1L, bridge.spriteBuilds());
            assertEquals(2L, bridge.spriteHits());

            // Failed MODEL close must not evict the interactive sprite cache.
            final ProjectFileOperation closeModel = new ProjectFileOperation(
                    ProjectContentKind.MODEL,
                    ProjectFileOperationType.CLOSE,
                    Optional.of("content-a"),
                    "Model A",
                    Optional.empty());
            final ProjectContentSnapshot modelContent = new ProjectContentSnapshot(
                    "content-a", "Model A", ProjectContentKind.MODEL, Optional.empty(), List.of(), List.of());
            session.projectFileLifecycle()
                    .complete(session.projectFileLifecycle().begin(closeModel), modelContent, false, null);
            session.projectFileLifecycle().awaitIdle();

            assertEquals(1, bridge.compiledOverlayCount(), "failed MODEL close must not clear compiledByList");
            assertEquals(1, bridge.cachedSpriteCount(), "failed MODEL close must not clear spritesByKey");
            assertTrue(bridge.estimatedBytes() > 0L);
            bridge.renderOverlay();
            assertEquals(1L, bridge.spriteBuilds());
            assertEquals(3L, bridge.spriteHits());

            // Successful MODEL close clears compiledByList, spritesByKey, and resets totalEstimatedBytes to zero.
            session.projectFileLifecycle()
                    .complete(session.projectFileLifecycle().begin(closeModel), modelContent, true, null);
            session.projectFileLifecycle().awaitIdle();

            assertEquals(0, bridge.compiledOverlayCount(), "successful MODEL close must clear compiledByList");
            assertEquals(0, bridge.cachedSpriteCount(), "successful MODEL close must clear spritesByKey");
            assertEquals(0L, bridge.estimatedBytes(), "successful MODEL close must reset totalEstimatedBytes to zero");

            bridge.renderOverlay();
            assertEquals(2L, bridge.spriteBuilds(), "next render after MODEL close must rebuild cleanly");
            assertEquals(3L, bridge.spriteHits());
        } finally {
            session.close();
        }
    }

    @Test
    void modelContentCloseEvictsDirectTextureUploadBridgeOnlyOnSuccessfulModelClose() throws Exception {
        final HostSession session = new HostSession(() -> Optional.empty());
        dev.turboism.adapter.cubism.optimization.modelopen.DirectTextureUploadBridge.releaseRetainedState();
        try {
            final java.awt.image.BufferedImage pooledImg =
                    new java.awt.image.BufferedImage(32, 32, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            final java.awt.image.BufferedImage cachedImg =
                    new java.awt.image.BufferedImage(32, 32, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            final int requiredBytes = 32 * 32 * 4;

            // Populate DIRECT_BUFFER_POOL and PREPACK_CACHE.
            dev.turboism.adapter.cubism.optimization.modelopen.DirectTextureUploadBridge.offerPrepackedRgba(
                    pooledImg, 32, 32, false);
            dev.turboism.adapter.cubism.optimization.modelopen.DirectTextureUploadBridge.clearPrepackedCache();
            dev.turboism.adapter.cubism.optimization.modelopen.DirectTextureUploadBridge.offerPrepackedRgba(
                    cachedImg, 32, 32, false);
            // Re-seed pool with a second buffer so both pool and prepack cache are non-empty.
            final java.awt.image.BufferedImage pooledImg2 =
                    new java.awt.image.BufferedImage(32, 32, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            dev.turboism.adapter.cubism.optimization.modelopen.DirectTextureUploadBridge.offerPrepackedRgba(
                    pooledImg2, 32, 32, false);
            dev.turboism.adapter.cubism.optimization.modelopen.DirectTextureUploadBridge.clearPrepackedCache();
            dev.turboism.adapter.cubism.optimization.modelopen.DirectTextureUploadBridge.offerPrepackedRgba(
                    cachedImg, 32, 32, false);

            assertEquals(
                    requiredBytes,
                    dev.turboism.adapter.cubism.optimization.modelopen.DirectTextureUploadParityTest
                            .prepackedCacheBytesForTest());
            assertEquals(
                    1,
                    dev.turboism.adapter.cubism.optimization.modelopen.DirectTextureUploadParityTest
                            .pooledBufferCountForTest());

            // Non-MODEL close must not evict DirectTextureUploadBridge state.
            final ProjectFileOperation closeAnimation = new ProjectFileOperation(
                    ProjectContentKind.ANIMATION,
                    ProjectFileOperationType.CLOSE,
                    Optional.of("animation-a"),
                    "Scene",
                    Optional.empty());
            final ProjectContentSnapshot animationContent = new ProjectContentSnapshot(
                    "animation-a", "Scene", ProjectContentKind.ANIMATION, Optional.empty(), List.of(), List.of());
            session.projectFileLifecycle()
                    .complete(session.projectFileLifecycle().begin(closeAnimation), animationContent, true, null);
            session.projectFileLifecycle().awaitIdle();

            assertEquals(
                    requiredBytes,
                    dev.turboism.adapter.cubism.optimization.modelopen.DirectTextureUploadParityTest
                            .prepackedCacheBytesForTest(),
                    "ANIMATION close must not clear PREPACK_CACHE");
            assertEquals(
                    1,
                    dev.turboism.adapter.cubism.optimization.modelopen.DirectTextureUploadParityTest
                            .pooledBufferCountForTest(),
                    "ANIMATION close must not clear DIRECT_BUFFER_POOL");

            // Failed MODEL close must not evict DirectTextureUploadBridge state.
            final ProjectFileOperation closeModel = new ProjectFileOperation(
                    ProjectContentKind.MODEL,
                    ProjectFileOperationType.CLOSE,
                    Optional.of("content-a"),
                    "Model A",
                    Optional.empty());
            final ProjectContentSnapshot modelContent = new ProjectContentSnapshot(
                    "content-a", "Model A", ProjectContentKind.MODEL, Optional.empty(), List.of(), List.of());
            session.projectFileLifecycle()
                    .complete(session.projectFileLifecycle().begin(closeModel), modelContent, false, null);
            session.projectFileLifecycle().awaitIdle();

            assertEquals(
                    requiredBytes,
                    dev.turboism.adapter.cubism.optimization.modelopen.DirectTextureUploadParityTest
                            .prepackedCacheBytesForTest(),
                    "failed MODEL close must not clear PREPACK_CACHE");
            assertEquals(
                    1,
                    dev.turboism.adapter.cubism.optimization.modelopen.DirectTextureUploadParityTest
                            .pooledBufferCountForTest(),
                    "failed MODEL close must not clear DIRECT_BUFFER_POOL");

            // Successful MODEL close releases PREPACK_CACHE, DIRECT_BUFFER_POOL, and transientFallbackBuffer.
            session.projectFileLifecycle()
                    .complete(session.projectFileLifecycle().begin(closeModel), modelContent, true, null);
            session.projectFileLifecycle().awaitIdle();

            assertEquals(
                    0L,
                    dev.turboism.adapter.cubism.optimization.modelopen.DirectTextureUploadParityTest
                            .prepackedCacheBytesForTest(),
                    "successful MODEL close must clear PREPACK_CACHE");
            assertEquals(
                    0,
                    dev.turboism.adapter.cubism.optimization.modelopen.DirectTextureUploadParityTest
                            .pooledBufferCountForTest(),
                    "successful MODEL close must clear DIRECT_BUFFER_POOL without recycling evicted buffers");
            assertFalse(
                    dev.turboism.adapter.cubism.optimization.modelopen.DirectTextureUploadParityTest
                            .hasTransientFallbackBufferForTest(),
                    "successful MODEL close must clear transientFallbackBuffer");
            assertNull(
                    dev.turboism.adapter.cubism.optimization.modelopen.DirectTextureUploadBridge
                            .tryConsumePrepackedRgba(cachedImg, 32, 32, false));
        } finally {
            dev.turboism.adapter.cubism.optimization.modelopen.DirectTextureUploadBridge.releaseRetainedState();
            session.close();
        }
    }

    private static final class ReleasingModelAccess
            implements CubismModelAccess, dev.turboism.adapter.cubism.BorrowedModelRelease {

        private final AtomicInteger releases;

        private ReleasingModelAccess(final AtomicInteger releases) {
            this.releases = releases;
        }

        @Override
        public CubismModel active() {
            throw new IllegalStateException("No verified active Cubism Core model is available.");
        }

        @Override
        public void releaseUnboundBorrowedModel() {
            releases.incrementAndGet();
        }
    }

    @Test
    void successfulModelOpenAndCreateCompletionsRequestNativeIngressRecovery() throws Exception {
        final NativeUndoIngressObserverTest.Manager opened = new NativeUndoIngressObserverTest.Manager();
        final VerifiedMemberResolver resolver = NativeEditIngressSessionTest.resolverForTest(opened);
        final NativeUndoIngressObserverTest.Manager created = new NativeUndoIngressObserverTest.Manager();
        final HostSession session = nativeHistorySession(resolver);
        try {
            assertEquals(HostSession.State.ACTIVE, session.refresh());
            assertEquals(1, opened.listenerCount());

            new NativeEditIngressSessionTest.App(created);
            completeProjectFile(session, ProjectContentKind.MODEL, ProjectFileOperationType.OPEN, true, null);
            flushEdt();

            assertEquals(0, opened.listenerCount());
            assertEquals(1, created.listenerCount(), "successful MODEL OPEN requests recovery");

            final NativeUndoIngressObserverTest.Manager recreated = new NativeUndoIngressObserverTest.Manager();
            new NativeEditIngressSessionTest.App(recreated);
            completeProjectFile(session, ProjectContentKind.MODEL, ProjectFileOperationType.CREATE, true, null);
            flushEdt();

            assertEquals(0, created.listenerCount());
            assertEquals(1, recreated.listenerCount(), "successful MODEL CREATE requests recovery");

            final NativeUndoIngressObserverTest.Manager animationOpened = new NativeUndoIngressObserverTest.Manager();
            new NativeEditIngressSessionTest.App(animationOpened);
            completeProjectFile(session, ProjectContentKind.ANIMATION, ProjectFileOperationType.OPEN, true, null);
            flushEdt();

            assertEquals(0, recreated.listenerCount());
            assertEquals(1, animationOpened.listenerCount(), "successful ANIMATION OPEN requests recovery");
        } finally {
            session.close();
        }
    }

    @Test
    void failedRejectedAndSaveCompletionsDoNotRequestNativeIngressRecovery() throws Exception {
        final NativeUndoIngressObserverTest.Manager attached = new NativeUndoIngressObserverTest.Manager();
        final VerifiedMemberResolver resolver = NativeEditIngressSessionTest.resolverForTest(attached);
        final NativeUndoIngressObserverTest.Manager failedOpen = new NativeUndoIngressObserverTest.Manager();
        final NativeUndoIngressObserverTest.Manager failedCreate = new NativeUndoIngressObserverTest.Manager();
        final NativeUndoIngressObserverTest.Manager animationSaved = new NativeUndoIngressObserverTest.Manager();
        final NativeUndoIngressObserverTest.Manager saved = new NativeUndoIngressObserverTest.Manager();
        final HostSession session = nativeHistorySession(resolver);
        try {
            assertEquals(HostSession.State.ACTIVE, session.refresh());
            assertEquals(1, attached.listenerCount());

            new NativeEditIngressSessionTest.App(failedOpen);
            completeProjectFile(session, ProjectContentKind.MODEL, ProjectFileOperationType.OPEN, false, null);
            flushEdt();

            new NativeEditIngressSessionTest.App(failedCreate);
            completeProjectFile(
                    session,
                    ProjectContentKind.MODEL,
                    ProjectFileOperationType.CREATE,
                    true,
                    new IllegalStateException("rejected by host"));
            flushEdt();

            new NativeEditIngressSessionTest.App(animationSaved);
            completeProjectFile(session, ProjectContentKind.ANIMATION, ProjectFileOperationType.SAVE, true, null);
            flushEdt();

            new NativeEditIngressSessionTest.App(saved);
            completeProjectFile(session, ProjectContentKind.MODEL, ProjectFileOperationType.SAVE, true, null);
            flushEdt();

            assertEquals(1, attached.listenerCount());
            assertEquals(0, failedOpen.listenerCount());
            assertEquals(0, failedCreate.listenerCount());
            assertEquals(0, animationSaved.listenerCount());
            assertEquals(0, saved.listenerCount());
        } finally {
            session.close();
        }
    }

    @Test
    void editorStartupReadinessTriggersNativeIngressBindingWithoutPolling() throws Exception {
        final NativeUndoIngressObserverTest.Manager manager = new NativeUndoIngressObserverTest.Manager();
        final VerifiedMemberResolver resolver = NativeEditIngressSessionTest.resolverForTest(manager);
        NativeEditIngressSessionTest.App.clearForTest();
        final HostSession session = nativeHistorySession(resolver);
        try {
            assertEquals(HostSession.State.ACTIVE, session.refresh());
            assertEquals(0, manager.listenerCount(), "no listener attaches before the document is ready");

            new NativeEditIngressSessionTest.App(manager);
            session.editorLifecycleEvents().publishStartup("5.3.02");
            flushEdt();

            assertEquals(1, manager.listenerCount(), "startup readiness must trigger native ingress binding");
        } finally {
            session.close();
        }
    }

    @Test
    void editorUiHostReadinessTriggersNativeIngressBindingWithoutPolling() throws Exception {
        final NativeUndoIngressObserverTest.Manager manager = new NativeUndoIngressObserverTest.Manager();
        final VerifiedMemberResolver resolver = NativeEditIngressSessionTest.resolverForTest(manager);
        NativeEditIngressSessionTest.App.clearForTest();
        final HostSession session = nativeHistorySession(resolver);
        try {
            assertEquals(HostSession.State.ACTIVE, session.refresh());
            assertEquals(0, manager.listenerCount(), "no listener attaches before the document is ready");

            final long generation = session.editorUiLifecycle().snapshot().generation();
            new NativeEditIngressSessionTest.App(manager);
            ((dev.turboism.ui.host.RuntimeEditorUiHostLifecycle) session.editorUiLifecycle())
                    .ready(generation, java.util.Set.of(dev.turboism.ui.host.EditorUiFamily.MAIN_TOOLBAR));
            flushEdt();

            assertEquals(1, manager.listenerCount(), "host UI READY transition must trigger native ingress binding");
        } finally {
            session.close();
        }
    }

    @Test
    void dynamicAdaptersFollowConnectDisconnectAndCloseWithoutLeakingOldDelegate() {
        AtomicReference<HostInstanceDescriptor> current = new AtomicReference<>();
        HostInstanceSource source = () -> Optional.ofNullable(current.get());
        HostSession session =
                new HostSession(source, descriptor -> HostAdapterConnection.of(adapters(descriptor.sessionId())));
        RuntimeHostAdapters dynamic = session.adapters();

        assertEquals(HostSession.State.SAFE_MODE, session.state());
        assertFalse(dynamic.projectWorkspace().activeProject().isAvailable());

        current.set(descriptor("session-a"));
        assertEquals(HostSession.State.ACTIVE, session.refresh());
        final long editorUiGeneration = session.editorUiLifecycle().snapshot().generation();
        assertTrue(editorUiGeneration > 0);
        assertEquals(editorUiGeneration, session.paletteAppearanceCoordinator().hostGeneration());
        assertEquals(
                "session-a",
                dynamic.projectWorkspace()
                        .activeProject()
                        .value()
                        .orElseThrow()
                        .orElseThrow()
                        .projectId());
        session.meshMirrorAxisService().setCurrentAngleDegrees(45.0f);

        current.set(descriptor("session-b"));
        assertEquals(HostSession.State.ACTIVE, session.refresh());
        assertEquals(
                "session-b",
                dynamic.projectWorkspace()
                        .activeProject()
                        .value()
                        .orElseThrow()
                        .orElseThrow()
                        .projectId());
        assertEquals(0.0f, session.meshMirrorAxisService().currentAngleDegrees());
        session.meshMirrorAxisService().setCurrentAngleDegrees(30.0f);

        current.set(null);
        assertEquals(HostSession.State.SAFE_MODE, session.refresh());
        assertEquals(0L, session.paletteAppearanceCoordinator().hostGeneration());
        assertFalse(dynamic.projectWorkspace().activeProject().isAvailable());
        assertEquals(0.0f, session.meshMirrorAxisService().currentAngleDegrees());

        session.close();
        session.close();
        assertEquals(HostSession.State.CLOSED, session.state());
        assertFalse(dynamic.projectWorkspace().activeProject().isAvailable());
        assertSame(dynamic, session.adapters());
    }

    @Test
    void sameSessionIdReconnectsWhenVerifiedConnectionMaterialChanges() {
        AtomicReference<HostInstanceDescriptor> current =
                new AtomicReference<>(descriptor("session-a", "host-a.jar", HostSessionTest.class.getClassLoader()));
        AtomicInteger connections = new AtomicInteger();
        HostSession session = new HostSession(() -> Optional.of(current.get()), descriptor -> {
            connections.incrementAndGet();
            return HostAdapterConnection.of(adapters(descriptor
                    .verificationEvidence()
                    .projectWorkspace()
                    .verifiedArtifact()
                    .getFileName()
                    .toString()));
        });

        assertEquals(HostSession.State.ACTIVE, session.refresh());
        assertEquals(
                "host-a.jar",
                session.adapters()
                        .projectWorkspace()
                        .activeProject()
                        .value()
                        .orElseThrow()
                        .orElseThrow()
                        .projectId());

        current.set(descriptor("session-a", "host-b.jar", new ClassLoader() {}));
        assertEquals(HostSession.State.ACTIVE, session.refresh());
        assertEquals(2, connections.get());
        assertEquals(
                "host-b.jar",
                session.adapters()
                        .projectWorkspace()
                        .activeProject()
                        .value()
                        .orElseThrow()
                        .orElseThrow()
                        .projectId());

        session.refresh();
        assertEquals(2, connections.get());
    }

    @Test
    void unchangedConnectionRefreshesPresentationWithoutReconnectingAndKeepsEdtIngressHealthy() throws Exception {
        final AtomicInteger connections = new AtomicInteger();
        final AtomicInteger presentationRefreshes = new AtomicInteger();
        final AtomicInteger offEdtSampling = new AtomicInteger();
        final AtomicInteger edtPresentationRefreshes = new AtomicInteger();
        final HostSession session = new HostSession(() -> Optional.of(descriptor("session-a")), ignored -> {
            connections.incrementAndGet();
            return new HostAdapterConnection() {
                @Override
                public RuntimeHostAdapters adapters() {
                    return HostSessionTest.adapters("session-a");
                }

                @Override
                public void refreshPresentation() {
                    if (SwingUtilities.isEventDispatchThread()) {
                        edtPresentationRefreshes.incrementAndGet();
                    } else {
                        // The concrete connection uses this boundary to protect optional
                        // presentation sampling; HostSession only delegates the refresh.
                        offEdtSampling.incrementAndGet();
                    }
                    presentationRefreshes.incrementAndGet();
                }

                @Override
                public void close() {}
            };
        });

        assertEquals(HostSession.State.ACTIVE, session.refresh());
        assertEquals(HostSession.State.ACTIVE, session.refresh());
        assertEquals(1, connections.get());
        assertEquals(1, presentationRefreshes.get());
        assertEquals(1, offEdtSampling.get());
        assertEquals(0, edtPresentationRefreshes.get());

        final AtomicReference<HostSession.State> edtState = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> edtState.set(session.refresh()));
        assertEquals(HostSession.State.ACTIVE, edtState.get());
        assertEquals(1, connections.get());
        assertEquals(2, presentationRefreshes.get());
        assertEquals(1, offEdtSampling.get(), "EDT ingress must not sample presentation state");
        assertEquals(1, edtPresentationRefreshes.get());
        session.close();
    }

    @Test
    void sameSessionReconnectsForClipEvidencePresenceAndRecordChanges() {
        ClassLoader hostClassLoader = HostSessionTest.class.getClassLoader();
        Path artifact = Path.of("host/Live2D_Cubism.jar");
        AtomicReference<HostInstanceDescriptor> current = new AtomicReference<>(
                descriptor("session-a", projectOnlyEvidence("project-record-a.json", artifact, hostClassLoader)));
        AtomicInteger connections = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        HostSession session = new HostSession(() -> Optional.of(current.get()), ignored -> {
            int marker = connections.incrementAndGet();
            return connection(adapters("connection-" + marker), closes);
        });

        assertEquals(HostSession.State.ACTIVE, session.refresh());
        assertEquals("connection-1", activeProjectId(session));

        current.set(descriptor("session-a", projectOnlyEvidence("project-record-a.json", artifact, hostClassLoader)));
        assertEquals(HostSession.State.ACTIVE, session.refresh());
        assertEquals(1, connections.get(), "unchanged project-only material must retain the connection");
        assertEquals(0, closes.get());

        current.set(descriptor(
                "session-a", clipEvidence("project-record-a.json", "clip-record-a.json", artifact, hostClassLoader)));
        assertEquals(HostSession.State.ACTIVE, session.refresh());
        assertEquals(2, connections.get());
        assertEquals(1, closes.get(), "adding clip evidence must close the old connection once");
        assertEquals("connection-2", activeProjectId(session));

        current.set(descriptor(
                "session-a", clipEvidence("project-record-a.json", "clip-record-b.json", artifact, hostClassLoader)));
        assertEquals(HostSession.State.ACTIVE, session.refresh());
        assertEquals(3, connections.get());
        assertEquals(2, closes.get(), "changing the clip record must replace the complete connection");
        assertEquals("connection-3", activeProjectId(session));

        current.set(descriptor("session-a", projectOnlyEvidence("project-record-a.json", artifact, hostClassLoader)));
        assertEquals(HostSession.State.ACTIVE, session.refresh());
        assertEquals(4, connections.get());
        assertEquals(3, closes.get(), "removing clip evidence must close the old connection once");
        assertEquals("connection-4", activeProjectId(session));

        current.set(descriptor("session-a", projectOnlyEvidence("project-record-b.json", artifact, hostClassLoader)));
        assertEquals(HostSession.State.ACTIVE, session.refresh());
        assertEquals(5, connections.get());
        assertEquals(4, closes.get(), "changing the reviewed record must reconnect");
        assertEquals("connection-5", activeProjectId(session));

        session.close();
        assertEquals(5, closes.get(), "the final active connection must close exactly once");
    }

    @Test
    void sameSessionReconnectsForStatusEvidencePresenceAndRecordChanges() {
        ClassLoader hostClassLoader = HostSessionTest.class.getClassLoader();
        Path artifact = Path.of("host/Live2D_Cubism.jar");
        AtomicReference<HostInstanceDescriptor> current = new AtomicReference<>(descriptor(
                "session-a", clipEvidence("project-record.json", "clip-record.json", artifact, hostClassLoader)));
        AtomicInteger connections = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        HostSession session = new HostSession(() -> Optional.of(current.get()), ignored -> {
            int marker = connections.incrementAndGet();
            return connection(adapters("connection-" + marker), closes);
        });

        assertEquals(HostSession.State.ACTIVE, session.refresh());
        assertEquals(1, connections.get());

        current.set(descriptor(
                "session-a",
                clipEvidence("project-record.json", "clip-record.json", artifact, hostClassLoader)
                        .addingStatusBar(statusBarEvidence("status-record-a.json", artifact, hostClassLoader))));
        assertEquals(HostSession.State.ACTIVE, session.refresh());
        assertEquals(2, connections.get(), "adding status evidence must replace the connection");
        assertEquals(1, closes.get());

        current.set(descriptor(
                "session-a",
                clipEvidence("project-record.json", "clip-record.json", artifact, hostClassLoader)
                        .addingStatusBar(statusBarEvidence("status-record-b.json", artifact, hostClassLoader))));
        assertEquals(HostSession.State.ACTIVE, session.refresh());
        assertEquals(3, connections.get(), "changing the status record must reconnect");
        assertEquals(2, closes.get());

        current.set(descriptor(
                "session-a", clipEvidence("project-record.json", "clip-record.json", artifact, hostClassLoader)));
        assertEquals(HostSession.State.ACTIVE, session.refresh());
        assertEquals(4, connections.get(), "removing status evidence must reconnect");
        assertEquals(3, closes.get());

        session.close();
        assertEquals(4, closes.get(), "the final active connection must close exactly once");
    }

    private static HostVerificationEvidence.Slice statusBarEvidence(
            final String statusRecord, final Path artifact, final ClassLoader classLoader) {
        return new HostVerificationEvidence.Slice(Path.of("records").resolve(statusRecord), artifact, classLoader);
    }

    @Test
    void sameSessionReconnectsForWorkspaceOverlayAndPanelSlicePresenceAndRecordChanges() {
        ClassLoader hostClassLoader = HostSessionTest.class.getClassLoader();
        Path artifact = Path.of("host/Live2D_Cubism.jar");
        AtomicReference<HostInstanceDescriptor> current = new AtomicReference<>(
                descriptor("session-a", projectOnlyEvidence("project-record-a.json", artifact, hostClassLoader)));
        AtomicInteger connections = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        HostSession session = new HostSession(() -> Optional.of(current.get()), ignored -> {
            connections.incrementAndGet();
            return connection(adapters("connection-" + connections.get()), closes);
        });

        assertEquals(HostSession.State.ACTIVE, session.refresh());
        assertEquals(1, connections.get());

        current.set(descriptor(
                "session-a",
                projectOnlyEvidence("project-record-a.json", artifact, hostClassLoader)
                        .addingWorkspaceControl(slice("workspace-a.json", artifact, hostClassLoader))));
        assertEquals(HostSession.State.ACTIVE, session.refresh());
        assertEquals(2, connections.get(), "adding workspace-control evidence must replace the connection");
        assertEquals(1, closes.get());

        current.set(descriptor(
                "session-a",
                projectOnlyEvidence("project-record-a.json", artifact, hostClassLoader)
                        .addingWorkspaceControl(slice("workspace-b.json", artifact, hostClassLoader))));
        assertEquals(HostSession.State.ACTIVE, session.refresh());
        assertEquals(3, connections.get(), "changing the workspace-control record must replace the connection");
        assertEquals(2, closes.get());

        current.set(descriptor(
                "session-a",
                projectOnlyEvidence("project-record-a.json", artifact, hostClassLoader)
                        .addingWorkspaceControl(slice("workspace-b.json", artifact, hostClassLoader))
                        .addingBoundingBoxOverlayButton(slice("overlay-a.json", artifact, hostClassLoader))));
        assertEquals(HostSession.State.ACTIVE, session.refresh());
        assertEquals(4, connections.get(), "adding bounding-box overlay evidence must replace the connection");
        assertEquals(3, closes.get());

        current.set(descriptor(
                "session-a",
                projectOnlyEvidence("project-record-a.json", artifact, hostClassLoader)
                        .addingWorkspaceControl(slice("workspace-b.json", artifact, hostClassLoader))
                        .addingBoundingBoxOverlayButton(slice("overlay-a.json", artifact, hostClassLoader))
                        .addingEmbeddedPanel(slice("panel-a.json", artifact, hostClassLoader))));
        assertEquals(HostSession.State.ACTIVE, session.refresh());
        assertEquals(5, connections.get(), "adding embedded-panel evidence must replace the connection");
        assertEquals(4, closes.get());

        current.set(descriptor(
                "session-a",
                projectOnlyEvidence("project-record-a.json", artifact, hostClassLoader)
                        .addingWorkspaceControl(slice("workspace-b.json", artifact, hostClassLoader))
                        .addingBoundingBoxOverlayButton(slice("overlay-a.json", artifact, hostClassLoader))
                        .addingEmbeddedPanel(slice("panel-a.json", artifact, hostClassLoader))
                        .addingTopMenu(slice("topmenu-a.json", artifact, hostClassLoader))));
        assertEquals(HostSession.State.ACTIVE, session.refresh());
        assertEquals(6, connections.get(), "adding top-menu evidence must replace the connection");
        assertEquals(5, closes.get());

        current.set(descriptor(
                "session-a",
                projectOnlyEvidence("project-record-a.json", artifact, hostClassLoader)
                        .addingBoundingBoxOverlayButton(slice("overlay-a.json", artifact, hostClassLoader))
                        .addingEmbeddedPanel(slice("panel-a.json", artifact, hostClassLoader))
                        .addingTopMenu(slice("topmenu-a.json", artifact, hostClassLoader))));
        assertEquals(HostSession.State.ACTIVE, session.refresh());
        assertEquals(7, connections.get(), "removing workspace-control evidence must replace the connection");
        assertEquals(6, closes.get(), "removing a slice must close the old connection once");

        session.close();
        assertEquals(7, closes.get(), "the final active connection must close exactly once");
    }

    @Test
    void workspaceProviderStaysUnavailableWhileRefreshIsInProgress() throws Exception {
        ClassLoader hostClassLoader = HostSessionTest.class.getClassLoader();
        Path artifact = Path.of("host/Live2D_Cubism.jar");
        AtomicReference<HostInstanceDescriptor> current = new AtomicReference<>(descriptor(
                "session-a",
                projectOnlyEvidence("project-record-a.json", artifact, hostClassLoader)
                        .addingWorkspaceControl(slice("workspace-a.json", artifact, hostClassLoader))));
        CountDownLatch installStarted = new CountDownLatch(1);
        CountDownLatch installRelease = new CountDownLatch(1);
        HostSession session = new HostSession(
                () -> Optional.of(current.get()), ignored -> workspaceConnection(installStarted, installRelease));

        AtomicReference<HostSession.State> refreshResult = new AtomicReference<>();
        Thread refresher = new Thread(() -> refreshResult.set(session.refresh()), "workspace-refresh");
        refresher.start();
        try {
            assertTrue(installStarted.await(5, TimeUnit.SECONDS), "candidate installation must block inside refresh");

            assertEquals(
                    WorkspaceStatus.Availability.UNAVAILABLE,
                    session.workspaceCoordinator().current().availability(),
                    "workspace must remain UNAVAILABLE while refresh is in progress");

            installRelease.countDown();
            refresher.join(TimeUnit.SECONDS.toMillis(5));
            assertEquals(
                    HostSession.State.ACTIVE,
                    refreshResult.get(),
                    "refresh must commit ACTIVE after the installation is released");
            assertEquals(
                    WorkspaceStatus.Availability.AVAILABLE,
                    session.workspaceCoordinator().current().availability(),
                    "workspace becomes AVAILABLE only after refresh returned ACTIVE");
        } finally {
            installRelease.countDown();
            refresher.join(TimeUnit.SECONDS.toMillis(5));
            session.close();
        }
    }

    @Test
    void failedCandidateInstallationNeverPublishesWorkspaceProvider() throws Exception {
        ClassLoader hostClassLoader = HostSessionTest.class.getClassLoader();
        Path artifact = Path.of("host/Live2D_Cubism.jar");
        AtomicReference<HostInstanceDescriptor> current = new AtomicReference<>(descriptor(
                "session-a",
                projectOnlyEvidence("project-record-a.json", artifact, hostClassLoader)
                        .addingWorkspaceControl(slice("workspace-a.json", artifact, hostClassLoader))));
        HostSession session =
                new HostSession(() -> Optional.of(current.get()), ignored -> workspaceConnectionThrowingInstall());

        assertEquals(HostSession.State.FAILED, session.refresh());
        assertEquals(
                HostSessionFailure.Code.CONNECTION_FAILED,
                session.lastFailure().orElseThrow().code());
        assertEquals(
                WorkspaceStatus.Availability.UNAVAILABLE,
                session.workspaceCoordinator().current().availability(),
                "a failed candidate must never leave a workspace provider published");
        session.close();
    }

    @Test
    void activeSessionInvalidSourceEvidenceFailsClosedWithoutHalfBundleOrRepeatedCleanup() {
        ClassLoader hostClassLoader = HostSessionTest.class.getClassLoader();
        Path artifact = Path.of("host/Live2D_Cubism.jar");
        AtomicInteger sourceReads = new AtomicInteger();
        AtomicInteger connections = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        HostInstanceSource source = () -> {
            if (sourceReads.incrementAndGet() == 1) {
                return Optional.of(
                        descriptor("session-a", clipEvidence("project.json", "clip.json", artifact, hostClassLoader)));
            }
            return Optional.of(descriptor(
                    "session-a",
                    HostVerificationEvidence.withClipMask(
                            new HostVerificationEvidence.Slice(
                                    Path.of("records/project.json"), artifact, hostClassLoader),
                            new HostVerificationEvidence.Slice(
                                    Path.of("records/clip.json"), Path.of("host/other.jar"), hostClassLoader))));
        };
        HostSession session = new HostSession(source, ignored -> {
            connections.incrementAndGet();
            return connection(adaptersWithClip("connected"), closes);
        });

        assertEquals(HostSession.State.ACTIVE, session.refresh());
        assertTrue(session.adapters().projectWorkspace().activeProject().isAvailable());
        assertTrue(session.adapters().clipMaskRead().clipMasks().isAvailable());

        assertEquals(HostSession.State.FAILED, session.refresh());
        HostSessionFailure failure = session.lastFailure().orElseThrow();
        assertEquals(HostSessionFailure.Code.SOURCE_FAILED, failure.code());
        assertEquals("Host instance source failed safely.", failure.message());
        assertFalse(failure.message().contains("other.jar"));
        assertEquals(1, connections.get(), "invalid source evidence must fail before connector creation");
        assertEquals(1, closes.get(), "the old complete connection must close exactly once");
        assertFalse(session.adapters().projectWorkspace().activeProject().isAvailable());
        assertFalse(session.adapters().clipMaskRead().clipMasks().isAvailable());

        session.close();
        session.close();
        assertEquals(HostSession.State.CLOSED, session.state());
        assertEquals(1, closes.get(), "closing after source failure must not repeat old cleanup");
    }

    @Test
    void failedReplacementLeavesNoProjectOnlyHalfBundleAndCleansOldConnectionOnce() {
        ClassLoader hostClassLoader = HostSessionTest.class.getClassLoader();
        Path artifact = Path.of("host/Live2D_Cubism.jar");
        AtomicReference<HostInstanceDescriptor> current = new AtomicReference<>(
                descriptor("session-a", projectOnlyEvidence("project-record.json", artifact, hostClassLoader)));
        AtomicInteger connections = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        HostSession session = new HostSession(() -> Optional.of(current.get()), ignored -> {
            if (connections.incrementAndGet() == 2) {
                throw new IllegalStateException("replacement failed");
            }
            return connection(adapters("old-project"), closes);
        });

        assertEquals(HostSession.State.ACTIVE, session.refresh());
        assertEquals("old-project", activeProjectId(session));

        current.set(descriptor(
                "session-a", clipEvidence("project-record.json", "clip-record.json", artifact, hostClassLoader)));
        assertEquals(HostSession.State.FAILED, session.refresh());
        assertEquals(
                HostSessionFailure.Code.CONNECTION_FAILED,
                session.lastFailure().orElseThrow().code());
        assertEquals(2, connections.get());
        assertEquals(1, closes.get(), "the replaced connection must be cleaned exactly once");
        assertFalse(
                session.adapters().projectWorkspace().activeProject().isAvailable(),
                "failed replacement must expose safe mode, not the old project adapter");
        assertFalse(
                session.adapters().clipMaskRead().clipMasks().isAvailable(),
                "failed replacement must not expose a new project-only half bundle");

        session.close();
        assertEquals(1, closes.get(), "failed candidate created no additional closeable connection");
    }

    @Test
    void clearClosesDynamicRegistrationExactlyOnce() {
        AtomicReference<HostInstanceDescriptor> current = new AtomicReference<>(descriptor("session-a"));
        AtomicInteger registrationCloses = new AtomicInteger();
        HostSession session = new HostSession(
                () -> Optional.ofNullable(current.get()),
                descriptor -> HostAdapterConnection.of(adaptersWithStatusRegistration(registrationCloses)));
        session.refresh();
        Registration registration = session.adapters()
                .statusToolbar()
                .notifyStatus(new StatusNotification("status-1", "INFO", "Connected"))
                .value()
                .orElseThrow();

        current.set(null);
        assertEquals(HostSession.State.SAFE_MODE, session.refresh());
        assertEquals(1, registrationCloses.get());

        registration.close();
        session.close();
        assertEquals(1, registrationCloses.get());
    }

    @Test
    void connectionKeyUsesNormalizedStringsAndNeverPathEquals() {
        ThrowingEqualsPath record = new ThrowingEqualsPath(Path.of("records/reviewed.json"));
        ThrowingEqualsPath artifact = new ThrowingEqualsPath(Path.of("host/Live2D_Cubism.jar"));
        HostInstanceDescriptor descriptor = new HostInstanceDescriptor(
                "session-a",
                HostVerificationEvidence.projectOnly(new HostVerificationEvidence.Slice(
                        record, artifact, getClass().getClassLoader())));
        AtomicInteger connections = new AtomicInteger();
        HostSession session = new HostSession(() -> Optional.of(descriptor), ignored -> {
            connections.incrementAndGet();
            return HostAdapterConnection.of(adapters("session-a"));
        });

        assertEquals(HostSession.State.ACTIVE, session.refresh());
        assertEquals(HostSession.State.ACTIVE, session.refresh());
        assertEquals(1, connections.get());
    }

    @Test
    void connectionKeyNullNormalizationFailsClosed() {
        HostInstanceDescriptor descriptor = new HostInstanceDescriptor(
                "broken-path",
                HostVerificationEvidence.projectOnly(new HostVerificationEvidence.Slice(
                        new NullNormalizingPath(Path.of("record.json")),
                        Path.of("host/Live2D_Cubism.jar"),
                        getClass().getClassLoader())));
        HostSession session = new HostSession(() -> Optional.of(descriptor), ignored -> fail("connector must not run"));

        assertEquals(HostSession.State.FAILED, session.refresh());
        assertEquals(
                HostSessionFailure.Code.CONNECTION_FAILED,
                session.lastFailure().orElseThrow().code());
    }

    @Test
    void connectionKeyPathFailureIsSanitizedAndFailsClosed() {
        HostInstanceDescriptor descriptor = new HostInstanceDescriptor(
                "broken-path",
                HostVerificationEvidence.projectOnly(new HostVerificationEvidence.Slice(
                        new ThrowingAbsolutePath(Path.of("record.json")),
                        Path.of("host/Live2D_Cubism.jar"),
                        getClass().getClassLoader())));
        HostSession session = new HostSession(() -> Optional.of(descriptor), ignored -> fail("connector must not run"));

        assertEquals(HostSession.State.FAILED, session.refresh());
        assertEquals(
                HostSessionFailure.Code.CONNECTION_FAILED,
                session.lastFailure().orElseThrow().code());
        assertFalse(session.lastFailure().orElseThrow().message().contains("private-path-detail"));
    }

    static void assertCallbackCanReadState(final HostSession session) {
        Thread callback = new Thread(session::state);
        callback.start();
        join(callback);
    }

    static void captureFailure(final Runnable action, final AtomicReference<Throwable> failure) {
        try {
            action.run();
        } catch (Throwable throwable) {
            failure.set(throwable);
        }
    }

    static void awaitLatch(final CountDownLatch latch) {
        try {
            if (!latch.await(90, TimeUnit.SECONDS)) {
                fail("latch timed out");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }

    static void join(final Thread thread) {
        try {
            thread.join(90_000);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            fail(exception);
        }
        if (thread.isAlive()) {
            fail("thread did not finish");
        }
    }

    static StatusToolbarAdapter statusAdapter(final Registration registration) {
        return new StatusToolbarAdapter() {
            @Override
            public AdapterResult<Registration> notifyStatus(StatusNotification ignored) {
                return AdapterResult.available(registration);
            }
        };
    }

    private static class DelegatingPath implements Path {
        final Path delegate;

        private DelegatingPath(final Path delegate) {
            this.delegate = delegate;
        }

        @Override
        public FileSystem getFileSystem() {
            return delegate.getFileSystem();
        }

        @Override
        public boolean isAbsolute() {
            return delegate.isAbsolute();
        }

        @Override
        public Path getRoot() {
            return delegate.getRoot();
        }

        @Override
        public Path getFileName() {
            return delegate.getFileName();
        }

        @Override
        public Path getParent() {
            return delegate.getParent();
        }

        @Override
        public int getNameCount() {
            return delegate.getNameCount();
        }

        @Override
        public Path getName(int index) {
            return delegate.getName(index);
        }

        @Override
        public Path subpath(int beginIndex, int endIndex) {
            return delegate.subpath(beginIndex, endIndex);
        }

        @Override
        public boolean startsWith(Path other) {
            return delegate.startsWith(other);
        }

        @Override
        public boolean endsWith(Path other) {
            return delegate.endsWith(other);
        }

        @Override
        public Path normalize() {
            return delegate.normalize();
        }

        @Override
        public Path resolve(Path other) {
            return delegate.resolve(other);
        }

        @Override
        public Path relativize(Path other) {
            return delegate.relativize(other);
        }

        @Override
        public URI toUri() {
            return delegate.toUri();
        }

        @Override
        public Path toAbsolutePath() {
            return delegate.toAbsolutePath();
        }

        @Override
        public Path toRealPath(LinkOption... options) throws java.io.IOException {
            return delegate.toRealPath(options);
        }

        @Override
        public File toFile() {
            return delegate.toFile();
        }

        @Override
        public WatchKey register(WatchService watcher, WatchEvent.Kind<?>[] events, WatchEvent.Modifier... modifiers)
                throws java.io.IOException {
            return delegate.register(watcher, events, modifiers);
        }

        @Override
        public int compareTo(Path other) {
            return delegate.compareTo(other);
        }

        @Override
        public Iterator<Path> iterator() {
            return delegate.iterator();
        }

        @Override
        public boolean equals(Object other) {
            return delegate.equals(other);
        }

        @Override
        public int hashCode() {
            return delegate.hashCode();
        }

        @Override
        public String toString() {
            return delegate.toString();
        }
    }

    private static final class ThrowingEqualsPath extends DelegatingPath {
        private ThrowingEqualsPath(final Path delegate) {
            super(delegate);
        }

        @Override
        public Path toAbsolutePath() {
            return this;
        }

        @Override
        public Path normalize() {
            return this;
        }

        @Override
        public boolean equals(Object other) {
            throw new IllegalStateException("path equals called");
        }
    }

    private static final class NullNormalizingPath extends DelegatingPath {
        private NullNormalizingPath(final Path delegate) {
            super(delegate);
        }

        @Override
        public Path toAbsolutePath() {
            return this;
        }

        @Override
        public Path normalize() {
            return null;
        }
    }

    private static final class ThrowingAbsolutePath extends DelegatingPath {
        private ThrowingAbsolutePath(final Path delegate) {
            super(delegate);
        }

        @Override
        public Path toAbsolutePath() {
            throw new IllegalStateException("private-path-detail");
        }
    }

    static void awaitWaiting(final Thread thread) {
        Await.condition(
                "thread did not wait for the in-flight registration close",
                () -> {
                    final Thread.State state = thread.getState();
                    return state == Thread.State.WAITING || state == Thread.State.TIMED_WAITING;
                },
                java.time.Duration.ofSeconds(5));
    }

    static void awaitDeactivated(final HostSession session) {
        Await.condition(
                "session did not deactivate adapters in time",
                () -> !session.acceptingCallsForTest(),
                java.time.Duration.ofSeconds(10));
    }

    private static HostSession nativeHistorySession(final VerifiedMemberResolver resolver) {
        return new HostSession(() -> Optional.of(descriptor("native-history")), ignored -> new HostAdapterConnection() {
            @Override
            public RuntimeHostAdapters adapters() {
                return RuntimeHostAdapters.safeMode();
            }

            @Override
            public VerifiedMemberResolver editorModelResolver() {
                return resolver;
            }

            @Override
            public void close() {}
        });
    }

    private static void completeProjectFile(
            final HostSession session,
            final ProjectContentKind kind,
            final ProjectFileOperationType operationType,
            final boolean succeeded,
            final Throwable failure) {
        final ProjectFileOperation operation =
                new ProjectFileOperation(kind, operationType, Optional.empty(), "Model", Optional.empty());
        final ProjectFileLifecycleCoordinator.Invocation invocation =
                session.projectFileLifecycle().begin(operation);
        session.projectFileLifecycle()
                .complete(
                        invocation,
                        new ProjectContentSnapshot("content", "Content", kind, Optional.empty(), List.of(), List.of()),
                        succeeded,
                        failure);
    }

    private static void flushEdt() throws Exception {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeAndWait(() -> {});
        }
    }

    static HostInstanceDescriptor descriptor(final String sessionId) {
        return descriptor(sessionId, "Live2D_Cubism.jar", HostSessionTest.class.getClassLoader());
    }

    static HostInstanceDescriptor descriptor(final String sessionId, final HostVerificationEvidence evidence) {
        return new HostInstanceDescriptor(sessionId, evidence);
    }

    static HostVerificationEvidence projectOnlyEvidence(
            final String projectRecord, final Path artifact, final ClassLoader classLoader) {
        return HostVerificationEvidence.projectOnly(
                new HostVerificationEvidence.Slice(Path.of("records").resolve(projectRecord), artifact, classLoader));
    }

    static HostVerificationEvidence.Slice slice(
            final String record, final Path artifact, final ClassLoader classLoader) {
        return new HostVerificationEvidence.Slice(Path.of("records").resolve(record), artifact, classLoader);
    }

    static HostVerificationEvidence clipEvidence(
            final String projectRecord, final String clipRecord, final Path artifact, final ClassLoader classLoader) {
        return HostVerificationEvidence.withClipMask(
                new HostVerificationEvidence.Slice(Path.of("records").resolve(projectRecord), artifact, classLoader),
                new HostVerificationEvidence.Slice(Path.of("records").resolve(clipRecord), artifact, classLoader));
    }

    static String activeProjectId(final HostSession session) {
        return session.adapters()
                .projectWorkspace()
                .activeProject()
                .value()
                .orElseThrow()
                .orElseThrow()
                .projectId();
    }

    static HostInstanceDescriptor descriptor(
            final String sessionId, final String artifactName, final ClassLoader classLoader) {
        return new HostInstanceDescriptor(
                sessionId,
                HostVerificationEvidence.projectOnly(new HostVerificationEvidence.Slice(
                        Path.of("records/reviewed.json"), Path.of("host").resolve(artifactName), classLoader)));
    }

    static HostAdapterConnection workspaceConnection(
            final CountDownLatch installStarted, final CountDownLatch installRelease) {
        return new HostAdapterConnection() {
            private final WorkspaceHostProvider provider = availableWorkspaceProvider();

            @Override
            public RuntimeHostAdapters adapters() {
                return RuntimeHostAdapters.safeMode();
            }

            @Override
            public WorkspaceHostProvider workspaceProvider() {
                return provider;
            }

            @Override
            public List<EditorUiContributionProvider> editorUiProviders(final long hostGeneration) {
                installStarted.countDown();
                try {
                    installRelease.await();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                return List.of();
            }

            @Override
            public void close() {}
        };
    }

    static HostAdapterConnection workspaceConnectionThrowingInstall() {
        return new HostAdapterConnection() {
            @Override
            public RuntimeHostAdapters adapters() {
                return RuntimeHostAdapters.safeMode();
            }

            @Override
            public WorkspaceHostProvider workspaceProvider() {
                return availableWorkspaceProvider();
            }

            @Override
            public List<EditorUiContributionProvider> editorUiProviders(final long hostGeneration) {
                throw new IllegalStateException("candidate installation failed");
            }

            @Override
            public void close() {}
        };
    }

    static WorkspaceHostProvider availableWorkspaceProvider() {
        return new WorkspaceHostProvider() {
            @Override
            public WorkspaceStatus readStatus() {
                return new WorkspaceStatus(
                        WorkspaceStatus.Availability.AVAILABLE, Optional.empty(), List.of(), Optional.empty());
            }

            @Override
            public WorkspaceOperationResult.Outcome switchTo(final WorkspaceId workspaceId) {
                return WorkspaceOperationResult.Outcome.CHANGED;
            }

            @Override
            public WorkspaceOperationResult.Outcome updateDefault() {
                return WorkspaceOperationResult.Outcome.CHANGED;
            }

            @Override
            public WorkspaceOperationResult.Outcome resetToDefault() {
                return WorkspaceOperationResult.Outcome.CHANGED;
            }
        };
    }

    static HostAdapterConnection connection(final RuntimeHostAdapters adapters, final AtomicInteger closes) {
        return new HostAdapterConnection() {
            @Override
            public RuntimeHostAdapters adapters() {
                return adapters;
            }

            @Override
            public void close() {
                closes.incrementAndGet();
            }
        };
    }

    static RuntimeHostAdapters adaptersWithFailingStatusRegistration(final AtomicInteger registrationCloses) {
        RuntimeHostAdapters safe = RuntimeHostAdapters.safeMode();
        StatusToolbarAdapter statusToolbar = new StatusToolbarAdapter() {
            @Override
            public AdapterResult<Registration> notifyStatus(StatusNotification notification) {
                return AdapterResult.available(() -> {
                    if (registrationCloses.incrementAndGet() == 1) {
                        throw new IllegalStateException("first-registration-close-failed");
                    }
                });
            }
        };
        return new RuntimeHostAdapters(
                safe.themeStatus(),
                safe.renderStatus(),
                safe.projectWorkspace(),
                safe.clipMaskRead(),
                statusToolbar,
                safe.uiSurface());
    }

    static RuntimeHostAdapters adaptersWithStatusRegistration(final AtomicInteger registrationCloses) {
        RuntimeHostAdapters safe = RuntimeHostAdapters.safeMode();
        StatusToolbarAdapter statusToolbar = new StatusToolbarAdapter() {
            @Override
            public AdapterResult<Registration> notifyStatus(StatusNotification notification) {
                return AdapterResult.available(registrationCloses::incrementAndGet);
            }
        };
        return new RuntimeHostAdapters(
                safe.themeStatus(),
                safe.renderStatus(),
                safe.projectWorkspace(),
                safe.clipMaskRead(),
                statusToolbar,
                safe.uiSurface());
    }

    static RuntimeHostAdapters adaptersWithClip(final String sessionId) {
        RuntimeHostAdapters safe = adapters(sessionId);
        dev.turboism.adapter.cubism.workspace.ClipMaskReadAdapter clipMask =
                dev.turboism.adapter.cubism.workspace.ClipMaskReadAdapter.Impl.connected(
                        new dev.turboism.adapter.cubism.workspace.ClipMaskReadAdapter.HostOperations() {
                            @Override
                            public String hostVersion() {
                                return "5.3.02";
                            }

                            @Override
                            public boolean supportsClipMaskRead() {
                                return true;
                            }

                            @Override
                            public List<ClipMaskSnapshot> clipMasks() {
                                return List.of(new ClipMaskSnapshot("target", List.of("source"), false));
                            }
                        });
        return new RuntimeHostAdapters(
                safe.themeStatus(),
                safe.renderStatus(),
                safe.projectWorkspace(),
                clipMask,
                safe.statusToolbar(),
                safe.uiSurface());
    }

    static RuntimeHostAdapters adapters(final String sessionId) {
        RuntimeHostAdapters safe = RuntimeHostAdapters.safeMode();
        ProjectWorkspaceAdapter projectWorkspace =
                ProjectWorkspaceAdapter.Impl.connected(new ProjectWorkspaceAdapter.HostOperations() {
                    @Override
                    public String hostVersion() {
                        return "5.3.02";
                    }

                    @Override
                    public boolean supportsProjectWorkspaceRead() {
                        return true;
                    }

                    @Override
                    public Optional<ProjectSnapshot> activeProject() {
                        return Optional.of(new ProjectSnapshot(sessionId, "Demo", Optional.empty(), List.of()));
                    }

                    @Override
                    public Optional<WorkspaceSnapshot> workspace() {
                        return Optional.empty();
                    }
                });
        return new RuntimeHostAdapters(
                safe.themeStatus(),
                safe.renderStatus(),
                projectWorkspace,
                safe.clipMaskRead(),
                safe.statusToolbar(),
                safe.uiSurface());
    }
}
