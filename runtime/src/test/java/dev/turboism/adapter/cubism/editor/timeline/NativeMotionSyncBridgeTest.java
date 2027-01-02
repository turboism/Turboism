package dev.turboism.adapter.cubism.editor.timeline;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.CubismFacadeImpl;
import dev.turboism.adapter.cubism.editor.EditorTestFixtures.Id;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.ow.NativeMotionSyncBridge;
import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLayoutCoordinator;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorAnimationTimelineEditSelectorContract;
import dev.turboism.mapping.verification.selector.EditorMotionSyncBakeSelectorContract;
import dev.turboism.mapping.verification.selector.EditorMotionSyncReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorMotionSyncWriteSelectorContract;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.sdk.ui.UserFileRequest;
import dev.turboism.task.RuntimePluginTaskScheduler;
import dev.turboism.test.Stubs;
import dev.turboism.testkit.RecordingHostSnapshotSource;
import dev.turboism.userfile.RuntimeUserFileAccessService;
import dev.turboism.userfile.UserFileGrantSource;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class NativeMotionSyncBridgeTest {

    private static final List<String> SIX_PARAMS = List.of(
            "ParamMouthOpenY", "ParamMouthForm", "ParamAngleX", "ParamAngleY", "ParamAngleZ", "ParamBodyAngleX");

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() {
        AnimationBakingBridge.resetForTesting();
        FakeMotionSyncHost.reset();
    }

    @AfterEach
    void tearDown() {
        AnimationBakingBridge.resetForTesting();
        FakeMotionSyncHost.reset();
    }

    @Test
    void replaceFailsClosedWithoutAuthoringRuntime() {
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeMotionSyncBridge.replace(
                        null,
                        (id, m) -> {},
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        new MotionSyncSettings.DocumentSpec(List.of())));
    }

    @Test
    void bakeRejectsMissingAudioFileBeforeDispatch() {
        final MotionSyncSettings.BakeRequest request = new MotionSyncSettings.BakeRequest(
                "Default",
                Path.of("/nonexistent/turboism-test-audio.wav"),
                30.0,
                0,
                MotionSyncSettings.BakeOptions.defaults(),
                Optional.empty());
        assertThrows(
                IllegalArgumentException.class,
                () -> NativeMotionSyncBridge.bake(
                        null, (id, m) -> {}, "model-1", new Object(), new Object(), null, request));
    }

    @Test
    void animationBakingBridgeTracksMotionSyncSessionLifecycle() {
        assertFalse(AnimationBakingBridge.isBakingActive());
        final AnimationBakingBridge.SessionToken token =
                AnimationBakingBridge.enterBakeSession("motionsync-test", AnimationBakingBridge.BakeKind.MOTION_SYNC);
        try {
            assertTrue(AnimationBakingBridge.isBakingActive());
            assertEquals(AnimationBakingBridge.BakeKind.MOTION_SYNC, token.kind());
        } finally {
            AnimationBakingBridge.exitBakeSession(token);
        }
        assertFalse(AnimationBakingBridge.isBakingActive());
    }

    @Test
    void documentSpecAndMappingItemsPreserveOrderAndValidate() {
        final ParameterId mouth = new ParameterId("ParamMouthOpenY");
        final var setting = new MotionSyncSettings.Setting(
                "Default",
                "Mouth",
                true,
                new MotionSyncSettings.PostProcessing(50f, 2, 44100f),
                new MotionSyncSettings.Mapping(
                        MotionSyncSettings.SyncType.CRI,
                        MotionSyncSettings.UseCaseType.MOUTH,
                        List.of(new MotionSyncSettings.CubismParameter(mouth, "Mouth", 0f, 1f, 0.5f, 1)),
                        List.of(new MotionSyncSettings.AudioParameter(
                                "MouthOpen", "Mouth Open", Optional.empty(), Optional.empty(), 1f, true)),
                        Map.of(
                                "MouthOpen",
                                new MotionSyncSettings.MappingItem(
                                        "MouthOpen",
                                        MotionSyncSettings.MappingType.INFLUENCY,
                                        Map.of(
                                                mouth,
                                                new MotionSyncSettings.InfluencyDetail("MouthOpen", 1f, 1f, false))))));
        final var doc = new MotionSyncSettings.DocumentSpec(List.of(setting));
        assertEquals(1, doc.settings().size());
        assertEquals("Default", doc.settings().get(0).id());
    }

    @Test
    void bakeRunsAnalysisResamplingAndSteppingOffEdtWithDetachedSettingCopy() throws Exception {
        final Path wav = Files.write(tempDir.resolve("speech.wav"), new byte[] {1, 2, 3, 4});
        final FakeMotionSyncHost host = new FakeMotionSyncHost(SIX_PARAMS, 60.0f, 40, 20);
        final VerifiedMemberResolver resolver = host.resolver(true);

        final MotionSyncSettings.BakeRequest request = new MotionSyncSettings.BakeRequest(
                "Default",
                wav,
                30.0,
                0,
                new MotionSyncSettings.BakeOptions(true, true, 0.0f, 1.0f),
                Optional.of(new MotionSyncSettings.BakeTarget("AnimA", "scene-1", "track-1")));

        assertFalse(SwingUtilities.isEventDispatchThread());
        final MotionSyncSettings.BakeResult result = NativeMotionSyncBridge.bake(
                resolver, (id, m) -> {}, "model-1", host.modelSource, host.model, host.sdkModel(resolver), request);

        assertEquals(20, result.frameCount());
        assertTrue(result.keyframesWritten() > 0);
        assertEquals(0, FakeMotionSyncHost.analyzeOnEdtCount.get());
        assertEquals(0, FakeMotionSyncHost.resampleOnEdtCount.get());
        assertEquals(0, FakeMotionSyncHost.stepOnEdtCount.get());
        assertTrue(FakeMotionSyncHost.analyzeCallCount.get() == 1);
        assertTrue(FakeMotionSyncHost.resampleCallCount.get() == 1);
        assertTrue(FakeMotionSyncHost.stepCallCount.get() == 19);
        assertFalse(FakeMotionSyncHost.bakingActiveDuringStage2.get());
        assertNotSame(host.liveSetting, FakeMotionSyncHost.analyzerSettingArg.get());
        assertFalse(AnimationBakingBridge.isBakingActive());
    }

    @Test
    void bakeAsyncFromEdtOffloadsStage2AndCommitsStage3OnEdt() throws Exception {
        final Path wav = Files.write(tempDir.resolve("async.wav"), new byte[] {5, 6, 7, 8});
        final FakeMotionSyncHost host = new FakeMotionSyncHost(SIX_PARAMS, 60.0f, 30, 15);
        final VerifiedMemberResolver resolver = host.resolver(true);

        final MotionSyncSettings.BakeRequest request = new MotionSyncSettings.BakeRequest(
                "Default",
                wav,
                30.0,
                0,
                new MotionSyncSettings.BakeOptions(true, true, 0.0f, 1.0f),
                Optional.of(new MotionSyncSettings.BakeTarget("AnimA", "scene-1", "track-1")));

        final AtomicReference<CompletableFuture<MotionSyncSettings.BakeResult>> futureRef = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> futureRef.set(NativeMotionSyncBridge.bakeAsync(
                resolver, (id, m) -> {}, "model-1", host.modelSource, host.model, host.sdkModel(resolver), request)));

        final MotionSyncSettings.BakeResult result = futureRef.get().get(10, TimeUnit.SECONDS);
        assertEquals(15, result.frameCount());
        assertTrue(result.keyframesWritten() > 0);
        assertEquals(0, FakeMotionSyncHost.analyzeOnEdtCount.get());
        assertEquals(0, FakeMotionSyncHost.resampleOnEdtCount.get());
        assertEquals(0, FakeMotionSyncHost.stepOnEdtCount.get());
        assertEquals(1, host.editMode.beginCount);
        assertEquals(1, host.editMode.endCount);
        assertFalse(AnimationBakingBridge.isBakingActive());
    }

    @Test
    void bakeAndBakeAsyncResolveAnalyzerOwnedPrivateResamplerMapping() throws Exception {
        final Path wav = Files.write(tempDir.resolve("speech-50.wav"), new byte[] {1, 2, 3, 4});
        final FakeMotionSyncHost host = new FakeMotionSyncHost(SIX_PARAMS, 60.0f, 40, 20);
        final VerifiedMemberResolver resolver = host.resolver(true, true);

        final MotionSyncSettings.BakeRequest request = new MotionSyncSettings.BakeRequest(
                "Default",
                wav,
                30.0,
                0,
                new MotionSyncSettings.BakeOptions(true, true, 0.0f, 1.0f),
                Optional.of(new MotionSyncSettings.BakeTarget("AnimA", "scene-1", "track-1")));

        final MotionSyncSettings.BakeResult syncResult = NativeMotionSyncBridge.bake(
                resolver, (id, m) -> {}, "model-1", host.modelSource, host.model, host.sdkModel(resolver), request);

        assertEquals(20, syncResult.frameCount());
        assertTrue(syncResult.keyframesWritten() > 0);
        assertEquals(1, FakeMotionSyncHost.analyzerResampleCallCount.get());
        assertEquals(0, FakeMotionSyncHost.resampleCallCount.get());
        assertEquals(0, FakeMotionSyncHost.resampleOnEdtCount.get());

        final AtomicReference<CompletableFuture<MotionSyncSettings.BakeResult>> futureRef = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> futureRef.set(NativeMotionSyncBridge.bakeAsync(
                resolver, (id, m) -> {}, "model-1", host.modelSource, host.model, host.sdkModel(resolver), request)));

        final MotionSyncSettings.BakeResult asyncResult = futureRef.get().get(10, TimeUnit.SECONDS);
        assertEquals(20, asyncResult.frameCount());
        assertTrue(asyncResult.keyframesWritten() > 0);
        assertEquals(2, FakeMotionSyncHost.analyzerResampleCallCount.get());
        assertEquals(0, FakeMotionSyncHost.resampleCallCount.get());
        assertEquals(0, FakeMotionSyncHost.resampleOnEdtCount.get());
        assertFalse(AnimationBakingBridge.isBakingActive());
    }

    @Test
    void readOnlyAnalysisSkipsStage3AndTimelineWrites() throws Exception {
        final Path wav = Files.write(tempDir.resolve("readonly.wav"), new byte[] {1, 2});
        final FakeMotionSyncHost host = new FakeMotionSyncHost(SIX_PARAMS, 30.0f, 12, 12);
        final VerifiedMemberResolver resolver = host.resolver(true);

        final MotionSyncSettings.BakeRequest request = new MotionSyncSettings.BakeRequest(
                "Default", wav, 30.0, 0, MotionSyncSettings.BakeOptions.defaults(), Optional.empty());

        final MotionSyncSettings.BakeResult result = NativeMotionSyncBridge.bake(
                resolver, (id, m) -> {}, "model-1", host.modelSource, host.model, host.sdkModel(resolver), request);

        assertEquals(12, result.frameCount());
        assertEquals(0, result.keyframesWritten());
        assertEquals(SIX_PARAMS.size(), result.parameterKeyframes().size());
        assertEquals(0, host.editMode.beginCount);
        assertEquals(0, host.completePack.projectUpdates);
        assertEquals(0, host.completePack.repaints);
        assertEquals(0L, AnimationBakingBridge.snapshot().get("sessionsEntered"));
    }

    @Test
    void sixParametersBy300FramesUsesSingleTransactionSingleRepaintAndAtMostPPlusOneSimpleUndos() throws Exception {
        final Path wav = Files.write(tempDir.resolve("ten-seconds.wav"), new byte[] {9, 9, 9});
        final FakeMotionSyncHost host = new FakeMotionSyncHost(SIX_PARAMS, 30.0f, 300, 300);
        host.trackSource.duration = 60; // shorter than 300 so duration is extended too
        final VerifiedMemberResolver resolver = host.resolver(true);

        final MotionSyncSettings.BakeRequest request = new MotionSyncSettings.BakeRequest(
                "Default",
                wav,
                30.0,
                0,
                new MotionSyncSettings.BakeOptions(true, true, 0.0f, 1.0f),
                Optional.of(new MotionSyncSettings.BakeTarget("AnimA", "scene-1", "track-1")));

        final MotionSyncSettings.BakeResult result = NativeMotionSyncBridge.bake(
                resolver, (id, m) -> {}, "model-1", host.modelSource, host.model, host.sdkModel(resolver), request);

        assertEquals(300, result.frameCount());
        // offsetFrames = (int) (0.14f * 30.0) = 4; frame 0 + frames 1..295 => 296 keyframes per parameter
        assertEquals(SIX_PARAMS.size() * 296, result.keyframesWritten());
        assertEquals(300, host.trackSource.duration);
        assertEquals(1, host.editMode.beginCount);
        assertEquals(1, host.editMode.endCount);
        assertFalse(host.editMode.lastCancelled);
        assertEquals(SIX_PARAMS.size() + 1, FakeMotionSyncHost.simpleUndoCount.get());
        assertEquals(1, host.editMode.lastGroup.listeners.size());
        assertEquals(1, host.completePack.projectUpdates);
        assertEquals(1, host.completePack.repaints);
        assertEquals(1, host.sceneDocument.modifiedUpdates);
    }

    @Test
    void permissionCheckedUserFileBakeResolvesGrantAndRejectsInvalidGrantsBeforeBaking() throws Exception {
        final Path wav = Files.write(tempDir.resolve("grant-speech.wav"), new byte[] {1, 2, 3, 4});
        final FakeMotionSyncHost host = new FakeMotionSyncHost(SIX_PARAMS, 60.0f, 20, 10);
        final VerifiedMemberResolver resolver = host.resolver(true);
        final CubismModel baseSdkModel = host.sdkModel(resolver);
        final CubismModel delegateModel = new CubismModel() {
            @Override
            public ModelId id() {
                return baseSdkModel.id();
            }

            @Override
            public String name() {
                return baseSdkModel.name();
            }

            @Override
            public Parameters parameters() {
                return baseSdkModel.parameters();
            }

            @Override
            public Parts parts() {
                return baseSdkModel.parts();
            }

            @Override
            public Drawables drawables() {
                return baseSdkModel.drawables();
            }

            @Override
            public Deformers deformers() {
                return baseSdkModel.deformers();
            }

            @Override
            public Glues glues() {
                return baseSdkModel.glues();
            }

            @Override
            public List<AnimationDocument> animationDocuments() {
                return baseSdkModel.animationDocuments();
            }

            @Override
            public void update() {
                baseSdkModel.update();
            }

            @Override
            public MotionSyncSettings.BakeResult bakeMotionSync(final MotionSyncSettings.BakeRequest request) {
                return NativeMotionSyncBridge.bake(
                        resolver, (id, m) -> {}, "model-1", host.modelSource, host.model, baseSdkModel, request);
            }
        };

        final DisposableScope scope = new DisposableScope();
        final RuntimeScheduler scheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(1, 32, ignored -> {}, Clock.systemUTC()),
                ignored -> {});
        try {
            final RuntimeUserFileAccessService ownerFiles = new RuntimeUserFileAccessService(
                    "plugin.owner",
                    Set.of(
                            PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST,
                            PermissionIds.TURBOISM_FILE_READ,
                            PermissionIds.TURBOISM_FILE_WRITE),
                    UserFileGrantSource.fixedSelection(wav),
                    new RuntimePluginTaskScheduler("plugin.owner", scheduler, scope),
                    scope);
            final RuntimeUserFileAccessService otherFiles = new RuntimeUserFileAccessService(
                    "plugin.other",
                    Set.of(
                            PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST,
                            PermissionIds.TURBOISM_FILE_READ,
                            PermissionIds.TURBOISM_FILE_WRITE),
                    UserFileGrantSource.fixedSelection(wav),
                    new RuntimePluginTaskScheduler("plugin.other", scheduler, scope),
                    scope);

            final CubismModel permittedModel = buildPermissionCheckedModel(
                    "plugin.owner",
                    delegateModel,
                    List.of(
                            grant(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            grant(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                            grant(PermissionIds.TURBOISM_FILE_READ)));

            final UserFileHandle activeGrant = ownerFiles
                    .request(new UserFileRequest(
                            "audio", "audio", List.of(), UserFileMode.READ, UserFileLifetime.UNTIL_DISABLE))
                    .toCompletableFuture()
                    .get(5, TimeUnit.SECONDS)
                    .handle()
                    .orElseThrow();

            final MotionSyncSettings.UserFileBakeRequest validRequest = new MotionSyncSettings.UserFileBakeRequest(
                    "Default", activeGrant, 30.0, 0, MotionSyncSettings.BakeOptions.defaults(), Optional.empty());
            final MotionSyncSettings.BakeResult result = permittedModel.bakeMotionSync(validRequest);
            assertEquals(10, result.frameCount());
            assertEquals(1, FakeMotionSyncHost.analyzeCallCount.get());

            // Revoked grant must be rejected before invoking NativeMotionSyncBridge.bake
            activeGrant.revoke();
            assertThrows(IllegalArgumentException.class, () -> permittedModel.bakeMotionSync(validRequest));
            assertEquals(1, FakeMotionSyncHost.analyzeCallCount.get());

            // Closed grant must be rejected before invoking NativeMotionSyncBridge.bake
            final UserFileHandle closedGrant = ownerFiles
                    .request(new UserFileRequest(
                            "audio2", "audio2", List.of(), UserFileMode.READ, UserFileLifetime.UNTIL_DISABLE))
                    .toCompletableFuture()
                    .get(5, TimeUnit.SECONDS)
                    .handle()
                    .orElseThrow();
            final MotionSyncSettings.UserFileBakeRequest closedRequest = new MotionSyncSettings.UserFileBakeRequest(
                    "Default", closedGrant, 30.0, 0, MotionSyncSettings.BakeOptions.defaults(), Optional.empty());
            closedGrant.close();
            assertThrows(IllegalArgumentException.class, () -> permittedModel.bakeMotionSync(closedRequest));
            assertEquals(1, FakeMotionSyncHost.analyzeCallCount.get());

            // Forged UserFileHandle implementation must be rejected before baking
            final UserFileHandle forgedHandle = new UserFileHandle() {
                @Override
                public String id() {
                    return "forged";
                }

                @Override
                public String displayName() {
                    return "forged.wav";
                }

                @Override
                public UserFileMode mode() {
                    return UserFileMode.READ;
                }

                @Override
                public UserFileLifetime lifetime() {
                    return UserFileLifetime.UNTIL_DISABLE;
                }

                @Override
                public UserFileHandleState state() {
                    return UserFileHandleState.ACTIVE;
                }

                @Override
                public void revoke() {}

                @Override
                public void close() {}
            };
            final MotionSyncSettings.UserFileBakeRequest forgedRequest = new MotionSyncSettings.UserFileBakeRequest(
                    "Default", forgedHandle, 30.0, 0, MotionSyncSettings.BakeOptions.defaults(), Optional.empty());
            assertThrows(IllegalArgumentException.class, () -> permittedModel.bakeMotionSync(forgedRequest));
            assertEquals(1, FakeMotionSyncHost.analyzeCallCount.get());

            // Cross-plugin grant must be rejected before baking
            final UserFileHandle otherPluginGrant = otherFiles
                    .request(new UserFileRequest(
                            "other", "other", List.of(), UserFileMode.READ, UserFileLifetime.UNTIL_DISABLE))
                    .toCompletableFuture()
                    .get(5, TimeUnit.SECONDS)
                    .handle()
                    .orElseThrow();
            final MotionSyncSettings.UserFileBakeRequest crossPluginRequest =
                    new MotionSyncSettings.UserFileBakeRequest(
                            "Default",
                            otherPluginGrant,
                            30.0,
                            0,
                            MotionSyncSettings.BakeOptions.defaults(),
                            Optional.empty());
            assertThrows(IllegalArgumentException.class, () -> permittedModel.bakeMotionSync(crossPluginRequest));
            assertEquals(1, FakeMotionSyncHost.analyzeCallCount.get());

            // Missing TURBOISM_FILE_READ permission must be rejected before baking
            final UserFileHandle freshGrant = ownerFiles
                    .request(new UserFileRequest(
                            "audio3", "audio3", List.of(), UserFileMode.READ, UserFileLifetime.UNTIL_DISABLE))
                    .toCompletableFuture()
                    .get(5, TimeUnit.SECONDS)
                    .handle()
                    .orElseThrow();
            final MotionSyncSettings.UserFileBakeRequest freshRequest = new MotionSyncSettings.UserFileBakeRequest(
                    "Default", freshGrant, 30.0, 0, MotionSyncSettings.BakeOptions.defaults(), Optional.empty());
            final CubismModel noFileReadModel = buildPermissionCheckedModel(
                    "plugin.owner",
                    delegateModel,
                    List.of(
                            grant(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            grant(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE)));
            assertThrows(CubismPermissionException.class, () -> noFileReadModel.bakeMotionSync(freshRequest));
            assertEquals(1, FakeMotionSyncHost.analyzeCallCount.get());

            // Missing TURBOISM_CUBISM_MODEL_WRITE permission must be rejected before baking
            final CubismModel noModelWriteModel = buildPermissionCheckedModel(
                    "plugin.owner",
                    delegateModel,
                    List.of(grant(PermissionIds.TURBOISM_CUBISM_MODEL_READ), grant(PermissionIds.TURBOISM_FILE_READ)));
            assertThrows(CubismPermissionException.class, () -> noModelWriteModel.bakeMotionSync(freshRequest));
            assertEquals(1, FakeMotionSyncHost.analyzeCallCount.get());
        } finally {
            scope.close();
            if (!scheduler.isClosed()) {
                scheduler.shutdown();
            }
        }
    }

    private static dev.turboism.sdk.permission.PluginPermission grant(final String permissionId) {
        return Stubs.permission(permissionId, "plugin", "test");
    }

    private static CubismModel buildPermissionCheckedModel(
            final String pluginId,
            final CubismModel delegate,
            final List<dev.turboism.sdk.permission.PluginPermission> grants) {
        final CubismFacadeImpl facade = CubismFacadeImpl.builder(
                        RecordingHostSnapshotSource.empty(),
                        new CubismPermissionGate(
                                pluginId,
                                grants,
                                ignored -> {},
                                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC)))
                .modelAccess((CubismModelAccess) () -> delegate)
                .parameterLifecycle(new ParameterLifecycleCoordinator())
                .partLifecycle(new PartLifecycleCoordinator())
                .textureAtlasLayouts(new TextureAtlasLayoutCoordinator())
                .editorObjectLifecycle(new EditorObjectLifecycleCoordinator())
                .activeScope(() -> true)
                .build();
        return facade.model().active();
    }

    @Test
    void singleNativeUndoRestoresTrackDurationAndAllModifiedParametersCleanly() throws Exception {
        final Path wav = Files.write(tempDir.resolve("undo-test.wav"), new byte[] {4, 3, 2, 1});
        final FakeMotionSyncHost host = new FakeMotionSyncHost(SIX_PARAMS, 30.0f, 40, 40);
        host.trackSource.duration = 20;
        // Seed pre-existing keyframes on two parameters to verify exact restoration.
        host.attributes.get(0).values.put(0, 0.25);
        host.attributes.get(0).values.put(5, 0.75);
        host.attributes.get(2).values.put(10, -0.5);
        final VerifiedMemberResolver resolver = host.resolver(true);

        final MotionSyncSettings.BakeRequest request = new MotionSyncSettings.BakeRequest(
                "Default",
                wav,
                30.0,
                0,
                new MotionSyncSettings.BakeOptions(true, true, 0.0f, 1.0f),
                Optional.of(new MotionSyncSettings.BakeTarget("AnimA", "scene-1", "track-1")));

        NativeMotionSyncBridge.bake(
                resolver, (id, m) -> {}, "model-1", host.modelSource, host.model, host.sdkModel(resolver), request);

        assertEquals(40, host.trackSource.duration);
        for (final FakeAttr attr : host.attributes) {
            assertTrue(attr.values.size() > 10);
        }

        // Single native Undo reverts track duration and all 6 parameters together.
        host.editMode.lastGroup.undo();
        assertEquals(20, host.trackSource.duration);
        assertEquals(Map.of(0, 0.25, 5, 0.75), host.attributes.get(0).values);
        assertEquals(Map.of(), host.attributes.get(1).values);
        assertEquals(Map.of(10, -0.5), host.attributes.get(2).values);
        assertEquals(Map.of(), host.attributes.get(3).values);
        assertEquals(Map.of(), host.attributes.get(4).values);
        assertEquals(Map.of(), host.attributes.get(5).values);
        // Group listener fired once on undo.
        assertEquals(2, host.completePack.projectUpdates);
        assertEquals(2, host.completePack.repaints);
    }

    @Test
    void staleModelStateInStage3FailsFastWithoutPartialWrites() throws Exception {
        final Path wav = Files.write(tempDir.resolve("stale.wav"), new byte[] {7, 7});
        final FakeMotionSyncHost host = new FakeMotionSyncHost(SIX_PARAMS, 30.0f, 25, 25);
        host.trackSource.duration = 15;
        final VerifiedMemberResolver resolver = host.resolver(true);
        final AtomicBoolean stale = new AtomicBoolean(false);
        FakeMotionSyncHost.onAnalyzeHook = () -> stale.set(true);

        final EditorModelGuard guard = (id, m) -> {
            if (stale.get()) {
                throw new IllegalStateException("Active model changed during background analysis.");
            }
        };

        final MotionSyncSettings.BakeRequest request = new MotionSyncSettings.BakeRequest(
                "Default",
                wav,
                30.0,
                0,
                new MotionSyncSettings.BakeOptions(true, true, 0.0f, 1.0f),
                Optional.of(new MotionSyncSettings.BakeTarget("AnimA", "scene-1", "track-1")));

        assertThrows(
                IllegalStateException.class,
                () -> NativeMotionSyncBridge.bake(
                        resolver, guard, "model-1", host.modelSource, host.model, host.sdkModel(resolver), request));

        assertEquals(15, host.trackSource.duration);
        assertEquals(0, host.editMode.beginCount);
        for (final FakeAttr attr : host.attributes) {
            assertTrue(attr.values.isEmpty());
        }
        assertFalse(AnimationBakingBridge.isBakingActive());
    }

    @Test
    void writeToAnimationTargetUsesBatchApiAndNeverCallsPerKeyframeSetKeyframe() {
        final AtomicInteger batchCalls = new AtomicInteger(0);
        final AtomicReference<OptionalInt> capturedDuration = new AtomicReference<>();
        final AnimationAttribute forbiddingAttr = new AnimationAttribute() {
            @Override
            public String id() {
                return "live2dParam_ParamMouthOpenY";
            }

            @Override
            public String name() {
                return "Mouth";
            }

            @Override
            public String guid() {
                return "attr-1";
            }

            @Override
            public String effectId() {
                return "effect-1";
            }

            @Override
            public Optional<ParameterId> parameterId() {
                return Optional.of(new ParameterId("ParamMouthOpenY"));
            }

            @Override
            public AnimationAttributeKind kind() {
                return AnimationAttributeKind.FLOAT;
            }

            @Override
            public boolean active() {
                return true;
            }

            @Override
            public boolean editable() {
                return true;
            }

            @Override
            public List<AnimationKeyframe> keyframes() {
                return List.of();
            }

            @Override
            public void setKeyframe(final int frame, final double value) {
                throw new AssertionError("Regression: writeToAnimationTarget must not call attr.setKeyframe()");
            }
        };
        final AnimationTrack recordingTrack = new AnimationTrack() {
            @Override
            public String guid() {
                return "track-1";
            }

            @Override
            public String name() {
                return "Model";
            }

            @Override
            public AnimationTrackKind kind() {
                return AnimationTrackKind.LIVE2D_MODEL;
            }

            @Override
            public int startFrame() {
                return 0;
            }

            @Override
            public int durationFrames() {
                return 10;
            }

            @Override
            public List<Integer> keyframeFrames() {
                return List.of();
            }

            @Override
            public boolean visible() {
                return true;
            }

            @Override
            public boolean editable() {
                return true;
            }

            @Override
            public boolean muted() {
                return false;
            }

            @Override
            public boolean repeat() {
                return false;
            }

            @Override
            public List<AnimationTrack> children() {
                return List.of();
            }

            @Override
            public List<AnimationAttribute> attributes() {
                return List.of(forbiddingAttr);
            }

            @Override
            public Optional<String> linkedModelGuid() {
                return Optional.empty();
            }

            @Override
            public Optional<String> linkedSceneGuid() {
                return Optional.empty();
            }

            @Override
            public void setDurationFrames(final int durationFrames) {
                throw new AssertionError("Regression: writeToAnimationTarget must batch duration update");
            }

            @Override
            public int setParameterKeyframes(
                    final Map<ParameterId, Map<Integer, Double>> parameterKeyframes, final OptionalInt durationFrames) {
                batchCalls.incrementAndGet();
                capturedDuration.set(durationFrames);
                return parameterKeyframes.values().stream().mapToInt(Map::size).sum();
            }
        };

        final ParameterId mouth = new ParameterId("ParamMouthOpenY");
        final int written = NativeMotionSyncBridge.writeToAnimationTarget(
                recordingTrack,
                Map.of(
                        mouth,
                        List.of(
                                new MotionSyncSettings.BakedKeyframe(0, 0.1f),
                                new MotionSyncSettings.BakedKeyframe(1, 0.5f),
                                new MotionSyncSettings.BakedKeyframe(2, 0.9f))),
                0,
                30,
                new MotionSyncSettings.BakeOptions(true, true, 0.0f, 1.0f));

        assertEquals(3, written);
        assertEquals(1, batchCalls.get());
        assertEquals(OptionalInt.of(30), capturedDuration.get());
    }

    @Test
    void writeToAnimationTargetFallbackMovesStartFrameEarlierWhenAdjustTrackLengthEnabled() {
        final AtomicInteger startFrame = new AtomicInteger(20);
        final AtomicReference<OptionalInt> capturedDuration = new AtomicReference<>();
        final AnimationAttribute attr = new AnimationAttribute() {
            @Override
            public String id() {
                return "live2dParam_ParamMouthOpenY";
            }

            @Override
            public String name() {
                return "Mouth";
            }

            @Override
            public String guid() {
                return "attr-1";
            }

            @Override
            public String effectId() {
                return "effect-1";
            }

            @Override
            public Optional<ParameterId> parameterId() {
                return Optional.of(new ParameterId("ParamMouthOpenY"));
            }

            @Override
            public AnimationAttributeKind kind() {
                return AnimationAttributeKind.FLOAT;
            }

            @Override
            public boolean active() {
                return true;
            }

            @Override
            public boolean editable() {
                return true;
            }

            @Override
            public List<AnimationKeyframe> keyframes() {
                return List.of();
            }
        };
        final AnimationTrack track = new AnimationTrack() {
            @Override
            public String guid() {
                return "track-1";
            }

            @Override
            public String name() {
                return "Model";
            }

            @Override
            public AnimationTrackKind kind() {
                return AnimationTrackKind.LIVE2D_MODEL;
            }

            @Override
            public int startFrame() {
                return startFrame.get();
            }

            @Override
            public int durationFrames() {
                return 30;
            }

            @Override
            public List<Integer> keyframeFrames() {
                return List.of();
            }

            @Override
            public boolean visible() {
                return true;
            }

            @Override
            public boolean editable() {
                return true;
            }

            @Override
            public boolean muted() {
                return false;
            }

            @Override
            public boolean repeat() {
                return false;
            }

            @Override
            public List<AnimationTrack> children() {
                return List.of();
            }

            @Override
            public List<AnimationAttribute> attributes() {
                return List.of(attr);
            }

            @Override
            public Optional<String> linkedModelGuid() {
                return Optional.empty();
            }

            @Override
            public Optional<String> linkedSceneGuid() {
                return Optional.empty();
            }

            @Override
            public void setStartFrame(final int newStartFrame) {
                startFrame.set(newStartFrame);
            }

            @Override
            public int setParameterKeyframes(
                    final Map<ParameterId, Map<Integer, Double>> parameterKeyframes, final OptionalInt durationFrames) {
                capturedDuration.set(durationFrames);
                return parameterKeyframes.values().stream().mapToInt(Map::size).sum();
            }
        };

        final int written = NativeMotionSyncBridge.writeToAnimationTarget(
                track,
                Map.of(
                        new ParameterId("ParamMouthOpenY"),
                        List.of(
                                new MotionSyncSettings.BakedKeyframe(5, 0.2f),
                                new MotionSyncSettings.BakedKeyframe(15, 0.8f))),
                5,
                60,
                new MotionSyncSettings.BakeOptions(true, true, 0.0f, 1.0f));

        assertEquals(2, written);
        assertEquals(5, startFrame.get());
        // Required end = 5 + 60 = 65; existing end = 20 + 30 = 50 -> duration = 65 - 5 = 60
        assertEquals(OptionalInt.of(60), capturedDuration.get());
    }

    @Test
    void bakeMakingCurveTrueRunsNativeCurveOptimizationAndReportsReducedKeyframes() throws Exception {
        final Path wav = Files.write(tempDir.resolve("curve-fit.wav"), new byte[] {1, 2, 3, 4});
        final FakeMotionSyncHost host = new FakeMotionSyncHost(SIX_PARAMS, 30.0f, 40, 40);
        final VerifiedMemberResolver resolver = host.resolver(true, false, true);

        final MotionSyncSettings.BakeRequest request = new MotionSyncSettings.BakeRequest(
                "Default",
                wav,
                30.0,
                0,
                new MotionSyncSettings.BakeOptions(true, false, 0.0f, 1.0f),
                Optional.of(new MotionSyncSettings.BakeTarget("AnimA", "scene-1", "track-1")));

        final MotionSyncSettings.BakeResult result = NativeMotionSyncBridge.bake(
                resolver, (id, m) -> {}, "model-1", host.modelSource, host.model, host.sdkModel(resolver), request);

        assertEquals(40, result.frameCount());
        assertEquals(SIX_PARAMS.size(), FakeMotionSyncHost.optimizeCurveCallCount.get());
        assertEquals(0, FakeMotionSyncHost.tempSequenceCreateCount.get());
        assertEquals(0, FakeMotionSyncHost.simplifyCurveCallCount.get());
        assertEquals(0, FakeMotionSyncHost.setValueDataCallCount.get());
        assertEquals(SIX_PARAMS.size(), FakeMotionSyncHost.forceUpdateCallCount.get());
        // Dense output has 36 frames per parameter (40 - offset 4), curve fitting reduces monotonic ramp to endpoints
        final int denseTotal = SIX_PARAMS.size() * 36;
        assertTrue(
                result.keyframesWritten() < denseTotal,
                "Curve fitting should reduce persisted keyframes below dense count " + denseTotal + ", got "
                        + result.keyframesWritten());
        assertEquals(SIX_PARAMS.size() * 2, result.keyframesWritten());
        for (final FakeAttr attr : host.attributes) {
            assertEquals(2, attr.values.size());
            assertTrue(attr.values.containsKey(0));
            assertTrue(attr.values.containsKey(35));
        }
    }

    @Test
    void bakeMakingCurveFalseWritesRangeScopedFramesWithoutReplacingSequence() throws Exception {
        final Path wav = Files.write(tempDir.resolve("linear-raw.wav"), new byte[] {1, 2, 3, 4});
        final FakeMotionSyncHost host = new FakeMotionSyncHost(SIX_PARAMS, 30.0f, 40, 40);
        final VerifiedMemberResolver resolver = host.resolver(true, false, true);

        final MotionSyncSettings.BakeRequest request = new MotionSyncSettings.BakeRequest(
                "Default",
                wav,
                30.0,
                0,
                new MotionSyncSettings.BakeOptions(false, false, 0.0f, 1.0f),
                Optional.of(new MotionSyncSettings.BakeTarget("AnimA", "scene-1", "track-1")));

        final MotionSyncSettings.BakeResult result = NativeMotionSyncBridge.bake(
                resolver, (id, m) -> {}, "model-1", host.modelSource, host.model, host.sdkModel(resolver), request);

        assertEquals(40, result.frameCount());
        assertEquals(0, FakeMotionSyncHost.optimizeCurveCallCount.get());
        assertEquals(0, FakeMotionSyncHost.simplifyCurveCallCount.get());
        assertEquals(0, FakeMotionSyncHost.setValueDataCallCount.get());
        assertEquals(SIX_PARAMS.size(), FakeMotionSyncHost.forceUpdateCallCount.get());
        // Dense output has 36 frames per parameter (40 - offset 4), written directly without attrFSetValueData
        assertEquals(SIX_PARAMS.size() * 36, result.keyframesWritten());
        for (final FakeAttr attr : host.attributes) {
            assertEquals(36, attr.values.size());
            assertTrue(attr.values.containsKey(0));
            assertTrue(attr.values.containsKey(1));
            assertTrue(attr.values.containsKey(35));
        }
    }

    @Test
    void bakeMakingCurveTruePreservesOutOfRangeBezierAndStepCurvesAndClearsStaleInRangeKeys() throws Exception {
        final Path wav = Files.write(tempDir.resolve("partial-curve-fit.wav"), new byte[] {1, 2, 3, 4});
        // 40 resampled frames minus 4-frame offset -> baked range [60, 95]
        final FakeMotionSyncHost host = new FakeMotionSyncHost(SIX_PARAMS, 30.0f, 40, 40);
        for (final FakeAttr attr : host.attributes) {
            // Out-of-range before [60, 95]: manual Bezier at 10 -> 40 -> 60
            attr.sequence.setDoubleValueAuto(10, 0.15);
            attr.sequence.setCurveType(10, FakeCurveType.BEZIER);
            attr.sequence.point(10).next().setPos(18.5F);
            attr.sequence.point(10).next().setValue(0.22);
            attr.sequence.point(10).next().setCorner(true);

            attr.sequence.setDoubleValueAuto(40, 0.45);
            attr.sequence.setCurveType(40, FakeCurveType.BEZIER);
            attr.sequence.point(40).prev().setPos(32.0F);
            attr.sequence.point(40).prev().setValue(0.38);
            attr.sequence.point(40).next().setPos(48.0F);
            attr.sequence.point(40).next().setValue(0.51);

            // Boundary frame at bakeStart (60) with custom exterior incoming handle
            attr.sequence.setDoubleValueAuto(60, 0.25);
            attr.sequence.point(60).prev().setPos(54.25F);
            attr.sequence.point(60).prev().setValue(0.19);
            attr.sequence.point(60).prev().setCorner(true);

            // Stale interior keyframes that must be cleared
            attr.sequence.setDoubleValueAuto(70, 0.99);
            attr.sequence.setDoubleValueAuto(80, 0.88);

            // Boundary frame at bakeEnd (95) with custom exterior outgoing handle and STEP curveType
            attr.sequence.setDoubleValueAuto(95, 0.35);
            attr.sequence.setCurveType(95, FakeCurveType.STEP);
            attr.sequence.point(95).next().setPos(103.5F);
            attr.sequence.point(95).next().setValue(0.74);
            attr.sequence.point(95).next().setCorner(true);

            // Out-of-range after [60, 95]: STEP segment at 150 -> 190
            attr.sequence.setDoubleValueAuto(150, 0.77);
            attr.sequence.setCurveType(150, FakeCurveType.STEP);
            attr.sequence.point(150).prev().setPos(142.0F);
            attr.sequence.point(150).prev().setValue(0.66);
            attr.sequence.setDoubleValueAuto(190, 0.91);
        }
        final VerifiedMemberResolver resolver = host.resolver(true, false, true);

        final MotionSyncSettings.BakeRequest request = new MotionSyncSettings.BakeRequest(
                "Default",
                wav,
                30.0,
                60,
                new MotionSyncSettings.BakeOptions(true, false, 0.0f, 1.0f),
                Optional.of(new MotionSyncSettings.BakeTarget("AnimA", "scene-1", "track-1")));

        final MotionSyncSettings.BakeResult result = NativeMotionSyncBridge.bake(
                resolver, (id, m) -> {}, "model-1", host.modelSource, host.model, host.sdkModel(resolver), request);

        assertEquals(SIX_PARAMS.size(), FakeMotionSyncHost.tempSequenceCreateCount.get());
        assertEquals(SIX_PARAMS.size(), FakeMotionSyncHost.optimizeCurveCallCount.get());
        assertEquals(0, FakeMotionSyncHost.setValueDataCallCount.get());
        assertEquals(SIX_PARAMS.size(), FakeMotionSyncHost.forceUpdateCallCount.get());
        assertEquals(SIX_PARAMS.size() * 2, result.keyframesWritten());

        for (final FakeAttr attr : host.attributes) {
            // Out-of-range keys, curve types, and handles are untouched
            assertEquals(0.15, attr.values.get(10), 1e-6);
            assertEquals(FakeCurveType.BEZIER, attr.sequence.curveType(10));
            assertEquals(18.5F, attr.sequence.point(10).next().pos(), 1e-5F);
            assertEquals(0.22, attr.sequence.point(10).next().value(), 1e-6);
            assertTrue(attr.sequence.point(10).next().corner());

            assertEquals(0.45, attr.values.get(40), 1e-6);
            assertEquals(FakeCurveType.BEZIER, attr.sequence.curveType(40));
            assertEquals(32.0F, attr.sequence.point(40).prev().pos(), 1e-5F);
            assertEquals(0.38, attr.sequence.point(40).prev().value(), 1e-6);

            assertEquals(0.77, attr.values.get(150), 1e-6);
            assertEquals(FakeCurveType.STEP, attr.sequence.curveType(150));
            assertEquals(142.0F, attr.sequence.point(150).prev().pos(), 1e-5F);
            assertEquals(0.66, attr.sequence.point(150).prev().value(), 1e-6);
            assertEquals(0.91, attr.values.get(190), 1e-6);

            // Stale interior keyframes were cleared
            assertFalse(attr.values.containsKey(70));
            assertFalse(attr.values.containsKey(80));

            // Boundary exterior handles and outgoing curveType were restored
            assertTrue(attr.values.containsKey(60));
            assertTrue(attr.values.containsKey(95));
            assertEquals(FakeCurveType.BEZIER, attr.sequence.curveType(60));
            assertEquals(54.25F, attr.sequence.point(60).prev().pos(), 1e-5F);
            assertEquals(0.19, attr.sequence.point(60).prev().value(), 1e-6);
            assertTrue(attr.sequence.point(60).prev().corner());
            assertEquals(FakeCurveType.STEP, attr.sequence.curveType(95));
            assertEquals(103.5F, attr.sequence.point(95).next().pos(), 1e-5F);
            assertEquals(0.74, attr.sequence.point(95).next().value(), 1e-6);
            assertTrue(attr.sequence.point(95).next().corner());
        }

        // Single undo restores all pre-bake stale and boundary state atomically
        host.editMode.lastGroup.undo();
        for (final FakeAttr attr : host.attributes) {
            assertEquals(0.99, attr.values.get(70), 1e-6);
            assertEquals(0.88, attr.values.get(80), 1e-6);
            assertEquals(0.25, attr.values.get(60), 1e-6);
            assertEquals(0.35, attr.values.get(95), 1e-6);
            assertEquals(FakeCurveType.STEP, attr.sequence.curveType(150));
        }
    }

    @Test
    void bakeMakingCurveFalsePreservesOutOfRangeBezierAndStepCurvesAndClearsStaleInRangeKeys() throws Exception {
        final Path wav = Files.write(tempDir.resolve("partial-raw.wav"), new byte[] {1, 2, 3, 4});
        final FakeMotionSyncHost host = new FakeMotionSyncHost(SIX_PARAMS, 30.0f, 40, 40);
        for (final FakeAttr attr : host.attributes) {
            attr.sequence.setDoubleValueAuto(10, 0.15);
            attr.sequence.setCurveType(10, FakeCurveType.BEZIER);
            attr.sequence.point(10).next().setPos(17.5F);
            attr.sequence.point(10).next().setValue(0.21);
            attr.sequence.point(10).next().setCorner(true);

            attr.sequence.setDoubleValueAuto(60, 0.25);
            attr.sequence.point(60).prev().setPos(53.5F);
            attr.sequence.point(60).prev().setValue(0.18);
            attr.sequence.point(60).prev().setCorner(true);

            // Stale interior keyframe
            attr.sequence.setDoubleValueAuto(75, 0.99);

            attr.sequence.setDoubleValueAuto(95, 0.35);
            attr.sequence.setCurveType(95, FakeCurveType.STEP);
            attr.sequence.point(95).next().setPos(104.5F);
            attr.sequence.point(95).next().setValue(0.72);
            attr.sequence.point(95).next().setCorner(true);

            attr.sequence.setDoubleValueAuto(150, 0.77);
            attr.sequence.setCurveType(150, FakeCurveType.STEP);
        }
        final VerifiedMemberResolver resolver = host.resolver(true, false, true);

        final MotionSyncSettings.BakeRequest request = new MotionSyncSettings.BakeRequest(
                "Default",
                wav,
                30.0,
                60,
                new MotionSyncSettings.BakeOptions(false, false, 0.0f, 1.0f),
                Optional.of(new MotionSyncSettings.BakeTarget("AnimA", "scene-1", "track-1")));

        final MotionSyncSettings.BakeResult result = NativeMotionSyncBridge.bake(
                resolver, (id, m) -> {}, "model-1", host.modelSource, host.model, host.sdkModel(resolver), request);

        assertEquals(0, FakeMotionSyncHost.optimizeCurveCallCount.get());
        assertEquals(0, FakeMotionSyncHost.simplifyCurveCallCount.get());
        assertEquals(0, FakeMotionSyncHost.setValueDataCallCount.get());
        assertEquals(SIX_PARAMS.size(), FakeMotionSyncHost.forceUpdateCallCount.get());
        assertEquals(SIX_PARAMS.size() * 36, result.keyframesWritten());

        for (final FakeAttr attr : host.attributes) {
            assertEquals(0.15, attr.values.get(10), 1e-6);
            assertEquals(FakeCurveType.BEZIER, attr.sequence.curveType(10));
            assertEquals(17.5F, attr.sequence.point(10).next().pos(), 1e-5F);
            assertEquals(0.21, attr.sequence.point(10).next().value(), 1e-6);
            assertTrue(attr.sequence.point(10).next().corner());

            assertEquals(0.77, attr.values.get(150), 1e-6);
            assertEquals(FakeCurveType.STEP, attr.sequence.curveType(150));

            // Stale interior key at 75 was overwritten with baked value (not 0.99)
            assertTrue(Math.abs(attr.values.get(75) - 0.99) > 1e-3);

            // Exterior boundary handles and outgoing curveType preserved
            assertEquals(53.5F, attr.sequence.point(60).prev().pos(), 1e-5F);
            assertEquals(0.18, attr.sequence.point(60).prev().value(), 1e-6);
            assertTrue(attr.sequence.point(60).prev().corner());
            assertEquals(FakeCurveType.STEP, attr.sequence.curveType(95));
            assertEquals(104.5F, attr.sequence.point(95).next().pos(), 1e-5F);
            assertEquals(0.72, attr.sequence.point(95).next().value(), 1e-6);
            assertTrue(attr.sequence.point(95).next().corner());
        }

        // Verify sparse in-range stale key clearing via direct ProjectedTrackMotionSyncSupport.commitMotionSyncBake
        final ProjectedTrack projectedTrack = (ProjectedTrack) host.projectedTrack(resolver);
        final FakeAttr firstAttr = host.attributes.get(0);
        firstAttr.sequence.setDoubleValueAuto(65, 0.999);
        final Map<Integer, Double> sparseFrames = new LinkedHashMap<>();
        sparseFrames.put(60, 0.1);
        sparseFrames.put(70, 0.5);
        final int sparseWritten = ProjectedTrackMotionSyncSupport.commitMotionSyncBake(
                projectedTrack,
                Map.of(new ParameterId(firstAttr.paramId), sparseFrames),
                60,
                11,
                new MotionSyncSettings.BakeOptions(false, false, 0.0f, 1.0f));
        assertEquals(2, sparseWritten);
        assertFalse(firstAttr.values.containsKey(65), "Stale in-range key at skipped frame 65 must be cleared");
        assertEquals(0.15, firstAttr.values.get(10), 1e-6);
        assertEquals(0.77, firstAttr.values.get(150), 1e-6);
    }

    @Test
    void bakeWithoutMutableSequenceFallsBackToAttrRemoveAndSetValueAuto() {
        final FakeMotionSyncHost host = new FakeMotionSyncHost(SIX_PARAMS, 30.0f, 20, 20);
        final FakeAttr firstAttr = host.attributes.get(0);
        firstAttr.setValueAuto(5, 0.12);
        firstAttr.setValueAuto(20, 0.99);
        firstAttr.setValueAuto(25, 0.88);
        firstAttr.setValueAuto(50, 0.77);

        // includeCurveAndBounds = false -> no CMutableSequence handle
        final VerifiedMemberResolver resolver = host.resolver(true, false, false);
        final ProjectedTrack track = (ProjectedTrack) host.projectedTrack(resolver);
        final Map<Integer, Double> sparseFrames = new LinkedHashMap<>();
        sparseFrames.put(20, 0.25);
        sparseFrames.put(30, 0.65);

        final int written = ProjectedTrackMotionSyncSupport.commitMotionSyncBake(
                track,
                Map.of(new ParameterId(firstAttr.paramId), sparseFrames),
                20,
                11,
                new MotionSyncSettings.BakeOptions(true, false, 0.0f, 1.0f));

        assertEquals(2, written);
        assertTrue(FakeMotionSyncHost.attrRemoveValueAutoCallCount.get() >= 11);
        assertEquals(0.12, firstAttr.values.get(5), 1e-6);
        assertEquals(0.25, firstAttr.values.get(20), 1e-6);
        assertFalse(firstAttr.values.containsKey(25), "Stale in-range keyframe at 25 must be removed by fallback");
        assertEquals(0.65, firstAttr.values.get(30), 1e-6);
        assertEquals(0.77, firstAttr.values.get(50), 1e-6);
    }

    @Test
    void bakeAdjustTrackLengthTrueSynchronizesTrackSceneAndWorkAreaBoundsAndUndoesAtomically() throws Exception {
        final Path wav = Files.write(tempDir.resolve("bounds-sync.wav"), new byte[] {5, 6, 7, 8});
        final FakeMotionSyncHost host = new FakeMotionSyncHost(SIX_PARAMS, 30.0f, 80, 80);
        host.trackSource.start = 20;
        host.trackSource.duration = 40; // existing track span: [20, 60)
        host.sceneSource.movieInfo.duration = 70;
        host.sceneSource.movieInfo.workspaceStart = 15;
        host.sceneSource.movieInfo.workspaceEnd = 65;
        final VerifiedMemberResolver resolver = host.resolver(true, false, true);

        // Bake starting at frame 5 for 80 frames -> required span [5, 85)
        final MotionSyncSettings.BakeRequest request = new MotionSyncSettings.BakeRequest(
                "Default",
                wav,
                30.0,
                5,
                new MotionSyncSettings.BakeOptions(true, true, 0.0f, 1.0f),
                Optional.of(new MotionSyncSettings.BakeTarget("AnimA", "scene-1", "track-1")));

        final MotionSyncSettings.BakeResult result = NativeMotionSyncBridge.bake(
                resolver, (id, m) -> {}, "model-1", host.modelSource, host.model, host.sdkModel(resolver), request);

        assertEquals(80, result.frameCount());
        assertEquals(5, host.trackSource.start);
        assertEquals(80, host.trackSource.duration); // [5, 85) => duration 80
        assertEquals(85, host.sceneSource.movieInfo.duration);
        assertEquals(5, host.sceneSource.movieInfo.workspaceStart);
        assertEquals(85, host.sceneSource.movieInfo.workspaceEnd);
        assertEquals(1, host.editMode.beginCount);
        assertEquals(1, host.editMode.endCount);
        // 6 attributes + trackSource + movieInfo = 8 SimpleUndos in one transaction
        assertEquals(SIX_PARAMS.size() + 2, FakeMotionSyncHost.simpleUndoCount.get());

        // Single Undo restores track start/duration, scene duration, workspace start/end, and all attributes
        host.editMode.lastGroup.undo();
        assertEquals(20, host.trackSource.start);
        assertEquals(40, host.trackSource.duration);
        assertEquals(70, host.sceneSource.movieInfo.duration);
        assertEquals(15, host.sceneSource.movieInfo.workspaceStart);
        assertEquals(65, host.sceneSource.movieInfo.workspaceEnd);
        for (final FakeAttr attr : host.attributes) {
            assertTrue(attr.values.isEmpty());
        }
    }

    @Test
    void bakeAdjustTrackLengthFalseLeavesTrackSceneAndWorkAreaBoundsUnchanged() throws Exception {
        final Path wav = Files.write(tempDir.resolve("bounds-unchanged.wav"), new byte[] {5, 6, 7, 8});
        final FakeMotionSyncHost host = new FakeMotionSyncHost(SIX_PARAMS, 30.0f, 80, 80);
        host.trackSource.start = 20;
        host.trackSource.duration = 40;
        host.sceneSource.movieInfo.duration = 70;
        host.sceneSource.movieInfo.workspaceStart = 15;
        host.sceneSource.movieInfo.workspaceEnd = 65;
        final VerifiedMemberResolver resolver = host.resolver(true, false, true);

        final MotionSyncSettings.BakeRequest request = new MotionSyncSettings.BakeRequest(
                "Default",
                wav,
                30.0,
                5,
                new MotionSyncSettings.BakeOptions(true, false, 0.0f, 1.0f),
                Optional.of(new MotionSyncSettings.BakeTarget("AnimA", "scene-1", "track-1")));

        NativeMotionSyncBridge.bake(
                resolver, (id, m) -> {}, "model-1", host.modelSource, host.model, host.sdkModel(resolver), request);

        assertEquals(20, host.trackSource.start);
        assertEquals(40, host.trackSource.duration);
        assertEquals(70, host.sceneSource.movieInfo.duration);
        assertEquals(15, host.sceneSource.movieInfo.workspaceStart);
        assertEquals(65, host.sceneSource.movieInfo.workspaceEnd);
        // Only the 6 attributes should have SimpleUndo snapshots
        assertEquals(SIX_PARAMS.size(), FakeMotionSyncHost.simpleUndoCount.get());
    }

    @Test
    void projectedAttributeSetKeyframesWritesMultipleKeysInOneTransaction() {
        final FakeMotionSyncHost host = new FakeMotionSyncHost(SIX_PARAMS, 30.0f, 10, 10);
        final VerifiedMemberResolver resolver = host.resolver(true);
        final AnimationTrack track = host.projectedTrack(resolver);
        final AnimationAttribute attr = track.attributes().get(0);

        final Map<Integer, Double> keys = new LinkedHashMap<>();
        keys.put(0, 0.1);
        keys.put(5, 0.5);
        keys.put(10, 0.9);
        final int written = attr.setKeyframes(keys);

        assertEquals(3, written);
        assertEquals(1, host.editMode.beginCount);
        assertEquals(1, host.editMode.endCount);
        assertEquals(1, FakeMotionSyncHost.simpleUndoCount.get());
        assertEquals(1, host.completePack.projectUpdates);
        assertEquals(1, host.completePack.repaints);
        assertEquals(keys, host.attributes.get(0).values);
    }

    @Test
    void synchronousBakeRejectsSwingEdtInvocation() throws Exception {
        final Path wav = Files.write(tempDir.resolve("edt-sync-reject.wav"), new byte[] {1, 2, 3});
        final FakeMotionSyncHost host = new FakeMotionSyncHost(SIX_PARAMS, 60.0f, 20, 10);
        final VerifiedMemberResolver resolver = host.resolver(true);
        final CubismModel baseSdkModel = host.sdkModel(resolver);
        final MotionSyncSettings.BakeRequest request = new MotionSyncSettings.BakeRequest(
                "Default",
                wav,
                30.0,
                0,
                MotionSyncSettings.BakeOptions.defaults(),
                Optional.of(new MotionSyncSettings.BakeTarget("AnimA", "scene-1", "track-1")));

        final AtomicReference<Throwable> bridgeThrown = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                NativeMotionSyncBridge.bake(
                        resolver, (id, m) -> {}, "model-1", host.modelSource, host.model, baseSdkModel, request);
            } catch (final Throwable t) {
                bridgeThrown.set(t);
            }
        });

        assertTrue(bridgeThrown.get() instanceof IllegalStateException, "Expected IllegalStateException on EDT");
        assertTrue(
                bridgeThrown.get().getMessage().contains("bakeMotionSyncAsync"),
                "Exception message should direct caller to bakeMotionSyncAsync");
        assertEquals(0, FakeMotionSyncHost.analyzeCallCount.get());
        assertEquals(0, host.editMode.beginCount);
        assertFalse(AnimationBakingBridge.isBakingActive());
    }

    @Test
    void permissionCheckedBakeMotionSyncAsyncFromEdtSupportsBakeRequestAndUserFileRequest() throws Exception {
        final Path wav = Files.write(tempDir.resolve("async-edt-chain.wav"), new byte[] {1, 2, 3, 4});
        final FakeMotionSyncHost host = new FakeMotionSyncHost(SIX_PARAMS, 60.0f, 30, 15);
        final VerifiedMemberResolver resolver = host.resolver(true);
        final CubismModel baseSdkModel = host.sdkModel(resolver);
        final CubismModel delegateModel = new CubismModel() {
            @Override
            public ModelId id() {
                return baseSdkModel.id();
            }

            @Override
            public String name() {
                return baseSdkModel.name();
            }

            @Override
            public Parameters parameters() {
                return baseSdkModel.parameters();
            }

            @Override
            public Parts parts() {
                return baseSdkModel.parts();
            }

            @Override
            public Drawables drawables() {
                return baseSdkModel.drawables();
            }

            @Override
            public Deformers deformers() {
                return baseSdkModel.deformers();
            }

            @Override
            public Glues glues() {
                return baseSdkModel.glues();
            }

            @Override
            public List<AnimationDocument> animationDocuments() {
                return baseSdkModel.animationDocuments();
            }

            @Override
            public void update() {
                baseSdkModel.update();
            }

            @Override
            public CompletionStage<MotionSyncSettings.BakeResult> bakeMotionSyncAsync(
                    final MotionSyncSettings.BakeRequest request) {
                return NativeMotionSyncBridge.bakeAsync(
                        resolver, (id, m) -> {}, "model-1", host.modelSource, host.model, baseSdkModel, request);
            }
        };

        final DisposableScope scope = new DisposableScope();
        final RuntimeScheduler scheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(1, 32, ignored -> {}, Clock.systemUTC()),
                ignored -> {});
        try {
            final RuntimeUserFileAccessService ownerFiles = new RuntimeUserFileAccessService(
                    "plugin.owner",
                    Set.of(
                            PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST,
                            PermissionIds.TURBOISM_FILE_READ,
                            PermissionIds.TURBOISM_FILE_WRITE),
                    UserFileGrantSource.fixedSelection(wav),
                    new RuntimePluginTaskScheduler("plugin.owner", scheduler, scope),
                    scope);
            final CubismModel permittedModel = buildPermissionCheckedModel(
                    "plugin.owner",
                    delegateModel,
                    List.of(
                            grant(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            grant(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                            grant(PermissionIds.TURBOISM_FILE_READ)));

            final MotionSyncSettings.BakeRequest bakeRequest = new MotionSyncSettings.BakeRequest(
                    "Default",
                    wav,
                    30.0,
                    0,
                    new MotionSyncSettings.BakeOptions(true, true, 0.0f, 1.0f),
                    Optional.of(new MotionSyncSettings.BakeTarget("AnimA", "scene-1", "track-1")));

            final AtomicReference<CompletionStage<MotionSyncSettings.BakeResult>> stageRef = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> stageRef.set(permittedModel.bakeMotionSyncAsync(bakeRequest)));
            final MotionSyncSettings.BakeResult directResult =
                    stageRef.get().toCompletableFuture().get(10, TimeUnit.SECONDS);

            assertEquals(15, directResult.frameCount());
            assertTrue(directResult.keyframesWritten() > 0);
            assertEquals(0, FakeMotionSyncHost.analyzeOnEdtCount.get());
            assertEquals(0, FakeMotionSyncHost.resampleOnEdtCount.get());
            assertEquals(0, FakeMotionSyncHost.stepOnEdtCount.get());
            assertEquals(1, host.editMode.beginCount);
            assertEquals(1, host.editMode.endCount);

            final UserFileHandle activeGrant = ownerFiles
                    .request(new UserFileRequest(
                            "audio-async", "audio-async", List.of(), UserFileMode.READ, UserFileLifetime.UNTIL_DISABLE))
                    .toCompletableFuture()
                    .get(5, TimeUnit.SECONDS)
                    .handle()
                    .orElseThrow();
            final MotionSyncSettings.UserFileBakeRequest userFileRequest = new MotionSyncSettings.UserFileBakeRequest(
                    "Default",
                    activeGrant,
                    30.0,
                    0,
                    new MotionSyncSettings.BakeOptions(true, true, 0.0f, 1.0f),
                    Optional.of(new MotionSyncSettings.BakeTarget("AnimA", "scene-1", "track-1")));

            final AtomicReference<CompletionStage<MotionSyncSettings.BakeResult>> userStageRef =
                    new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> userStageRef.set(permittedModel.bakeMotionSyncAsync(userFileRequest)));
            final MotionSyncSettings.BakeResult userResult =
                    userStageRef.get().toCompletableFuture().get(10, TimeUnit.SECONDS);

            assertEquals(15, userResult.frameCount());
            assertTrue(userResult.keyframesWritten() > 0);
            assertEquals(0, FakeMotionSyncHost.analyzeOnEdtCount.get());
            assertEquals(0, FakeMotionSyncHost.resampleOnEdtCount.get());
            assertEquals(0, FakeMotionSyncHost.stepOnEdtCount.get());
            assertEquals(2, host.editMode.beginCount);
            assertEquals(2, host.editMode.endCount);
        } finally {
            scope.close();
            if (!scheduler.isClosed()) {
                scheduler.shutdown();
            }
        }
    }

    @Test
    void cancellingBakeAsyncAbortsBackgroundFrameLoopAndSkipsEdtCommit() throws Exception {
        final Path wav = Files.write(tempDir.resolve("cancel-async.wav"), new byte[] {2, 4, 6});
        final FakeMotionSyncHost host = new FakeMotionSyncHost(SIX_PARAMS, 60.0f, 200, 200);
        final VerifiedMemberResolver resolver = host.resolver(true);

        final CountDownLatch enteredStep = new CountDownLatch(1);
        final CountDownLatch releaseStep = new CountDownLatch(1);
        final CountDownLatch workerDone = new CountDownLatch(1);
        FakeMotionSyncHost.onStepHook = () -> {
            if (FakeMotionSyncHost.stepCallCount.get() == 1) {
                enteredStep.countDown();
                try {
                    releaseStep.await(5, TimeUnit.SECONDS);
                } catch (final InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            }
        };

        final MotionSyncSettings.BakeRequest request = new MotionSyncSettings.BakeRequest(
                "Default",
                wav,
                60.0,
                0,
                new MotionSyncSettings.BakeOptions(true, true, 0.0f, 1.0f),
                Optional.of(new MotionSyncSettings.BakeTarget("AnimA", "scene-1", "track-1")));

        final AtomicReference<CompletableFuture<MotionSyncSettings.BakeResult>> futureRef = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> futureRef.set(NativeMotionSyncBridge.bakeAsync(
                resolver,
                (id, m) -> {},
                "model-1",
                host.modelSource,
                host.model,
                host.sdkModel(resolver),
                request,
                runnable -> {
                    final Thread worker = new Thread(
                            () -> {
                                try {
                                    runnable.run();
                                } finally {
                                    workerDone.countDown();
                                }
                            },
                            "motionsync-cancel-test");
                    worker.setDaemon(true);
                    worker.start();
                })));

        assertTrue(enteredStep.await(5, TimeUnit.SECONDS), "Worker should enter first stepFrame");
        assertTrue(futureRef.get().cancel(true), "Outer future should cancel cleanly");
        releaseStep.countDown();
        assertTrue(workerDone.await(5, TimeUnit.SECONDS), "Worker should abort promptly after cancellation");
        SwingUtilities.invokeAndWait(() -> {});

        assertTrue(futureRef.get().isCancelled());
        assertTrue(
                FakeMotionSyncHost.stepCallCount.get() < 5,
                "Expected frame loop to abort early, got " + FakeMotionSyncHost.stepCallCount.get() + " steps");
        assertEquals(0, host.editMode.beginCount);
        for (final FakeAttr attr : host.attributes) {
            assertTrue(attr.values.isEmpty(), "Cancelled bake must not write timeline keyframes");
        }
        assertFalse(AnimationBakingBridge.isBakingActive());
    }

    @Test
    void analyzeOffEdtUsesPreBoundStepCallSiteAndProducesExactMultiFrameKeyframes() throws Exception {
        final Path wav = Files.write(tempDir.resolve("hotloop.wav"), new byte[] {3, 1, 4, 1});
        final List<String> tenParams = List.of(
                "ParamMouthOpenY",
                "ParamMouthForm",
                "ParamAngleX",
                "ParamAngleY",
                "ParamAngleZ",
                "ParamBodyAngleX",
                "ParamBodyAngleY",
                "ParamBodyAngleZ",
                "ParamEyeLOpen",
                "ParamEyeROpen");
        final int totalFrames = 360;
        final double fps = 60.0;
        final FakeMotionSyncHost host = new FakeMotionSyncHost(tenParams, (float) fps, totalFrames, totalFrames);
        final VerifiedMemberResolver resolver = host.resolver(true);

        final MotionSyncSettings.BakeRequest request = new MotionSyncSettings.BakeRequest(
                "Default", wav, fps, 0, MotionSyncSettings.BakeOptions.defaults(), Optional.empty());

        final MotionSyncSettings.BakeResult result = NativeMotionSyncBridge.bake(
                resolver, (id, m) -> {}, "model-1", host.modelSource, host.model, host.sdkModel(resolver), request);

        assertEquals(totalFrames, result.frameCount());
        assertEquals(0, result.keyframesWritten());
        assertEquals(totalFrames - 1, FakeMotionSyncHost.stepCallCount.get());

        // Verify ALIAS_ANALYZER_STEP was executed via pre-bound VerifiedMethodCallSite, not resolver.invoke(...)
        final java.lang.reflect.Field bindingField = VerifiedMemberResolver.class.getDeclaredField("binding");
        bindingField.setAccessible(true);
        final Object bindingSupport = bindingField.get(resolver);
        final java.lang.reflect.Field callSitesField =
                bindingSupport.getClass().getDeclaredField("invocationCallSites");
        callSitesField.setAccessible(true);
        @SuppressWarnings("unchecked")
        final Map<String, ?> invokedAliases = (Map<String, ?>) callSitesField.get(bindingSupport);
        assertFalse(
                invokedAliases.containsKey("cubism.editor-model.motion-sync-cri-analyzer.step-frame"),
                "step-frame must use pre-bound VerifiedMethodCallSite instead of resolver.invoke");

        // Verify exact parameter order, keyframe count, and frame-by-frame numerical equivalence
        final int offsetFrames = (int) (0.14f * fps); // 8
        final int expectedCountPerParam = totalFrames - offsetFrames; // 352
        assertEquals(
                tenParams.stream().map(ParameterId::new).toList(),
                new ArrayList<>(result.parameterKeyframes().keySet()));
        for (int pIdx = 0; pIdx < tenParams.size(); pIdx++) {
            final List<MotionSyncSettings.BakedKeyframe> kfs =
                    result.parameterKeyframes().get(new ParameterId(tenParams.get(pIdx)));
            assertEquals(expectedCountPerParam, kfs.size());
            assertEquals(0, kfs.get(0).frame());
            assertEquals(0.0f, kfs.get(0).value());
            for (int k = 1; k < kfs.size(); k++) {
                final int evalFrame = k + offsetFrames;
                assertEquals(k, kfs.get(k).frame());
                assertEquals(evalFrame * 0.01f + pIdx * 0.1f, kfs.get(k).value(), 1e-6f);
            }
        }
    }

    // ------------------------------------------------------------------
    // Fake Cubism MotionSync + Animation Timeline Host
    // ------------------------------------------------------------------

    static final class FakeMotionSyncHost {
        static final AtomicInteger analyzeCallCount = new AtomicInteger();
        static final AtomicInteger resampleCallCount = new AtomicInteger();
        static final AtomicInteger analyzerResampleCallCount = new AtomicInteger();
        static final AtomicInteger stepCallCount = new AtomicInteger();
        static final AtomicInteger analyzeOnEdtCount = new AtomicInteger();
        static final AtomicInteger resampleOnEdtCount = new AtomicInteger();
        static final AtomicInteger stepOnEdtCount = new AtomicInteger();
        static final AtomicInteger simpleUndoCount = new AtomicInteger();
        static final AtomicInteger optimizeCurveCallCount = new AtomicInteger();
        static final AtomicInteger simplifyCurveCallCount = new AtomicInteger();
        static final AtomicInteger setValueDataCallCount = new AtomicInteger();
        static final AtomicInteger forceUpdateCallCount = new AtomicInteger();
        static final AtomicInteger tempSequenceCreateCount = new AtomicInteger();
        static final AtomicInteger attrRemoveValueAutoCallCount = new AtomicInteger();
        static final AtomicBoolean bakingActiveDuringStage2 = new AtomicBoolean();
        static final AtomicReference<Object> analyzerSettingArg = new AtomicReference<>();
        static volatile Runnable onAnalyzeHook;
        static volatile Runnable onStepHook;
        static volatile int analyzedFrameCount = 10;
        static volatile int resampledFrameCount = 10;
        static volatile List<String> paramNames = List.of();

        final FakeModelSource modelSource;
        final Object model = new Object();
        final FakeSettingSource liveSetting;
        final FakeFileContent fileContent;
        final FakeSceneSource sceneSource;
        final FakeSceneDocument sceneDocument;
        final FakeEditMode editMode = new FakeEditMode();
        final FakeCompletePack completePack = new FakeCompletePack();
        final FakeTrackSource trackSource = new FakeTrackSource();
        final List<FakeAttr> attributes = new ArrayList<>();

        FakeMotionSyncHost(
                final List<String> params,
                final float sampleRate,
                final int analyzedFrames,
                final int resampledFrames) {
            paramNames = List.copyOf(params);
            analyzedFrameCount = analyzedFrames;
            resampledFrameCount = resampledFrames;

            final FakePostProc postProc = new FakePostProc(50f, 2, sampleRate);
            final FakeMapping mapping = new FakeMapping(FakeSyncType.CRI);
            for (final String p : params) {
                mapping.cubismParams.add(new FakeCubismParam(p, p, 0f, 1f, 0.5f, 1));
            }
            this.liveSetting = new FakeSettingSource(new Id("Default"), mapping, postProc);
            this.liveSetting.setName("Default Setting");
            final FakeSettingSet set = new FakeSettingSet(List.of(liveSetting));
            this.modelSource = new FakeModelSource(set);

            this.sceneSource = new FakeSceneSource();
            this.sceneDocument = new FakeSceneDocument(sceneSource, editMode, completePack);
            this.fileContent = new FakeFileContent(List.of(sceneDocument));
            for (final String p : params) {
                this.attributes.add(new FakeAttr(p, trackSource));
            }
        }

        static void reset() {
            analyzeCallCount.set(0);
            resampleCallCount.set(0);
            analyzerResampleCallCount.set(0);
            stepCallCount.set(0);
            analyzeOnEdtCount.set(0);
            resampleOnEdtCount.set(0);
            stepOnEdtCount.set(0);
            simpleUndoCount.set(0);
            optimizeCurveCallCount.set(0);
            simplifyCurveCallCount.set(0);
            setValueDataCallCount.set(0);
            forceUpdateCallCount.set(0);
            tempSequenceCreateCount.set(0);
            attrRemoveValueAutoCallCount.set(0);
            bakingActiveDuringStage2.set(false);
            analyzerSettingArg.set(null);
            onAnalyzeHook = null;
            onStepHook = null;
        }

        AnimationTrack projectedTrack(final VerifiedMemberResolver resolver) {
            final EditorTimelineAccessCore core =
                    new EditorTimelineAccessCore(resolver, (id, m) -> {}, "model-1", model, null);
            final List<AnimationAttribute> projectedAttrs = new ArrayList<>();
            for (final FakeAttr attr : attributes) {
                projectedAttrs.add(new ProjectedAttribute(
                        core,
                        attr,
                        trackSource,
                        sceneSource,
                        fileContent,
                        "live2dParam_" + attr.paramId,
                        attr.paramId,
                        "attr-guid-" + attr.paramId,
                        "effect-1",
                        Optional.of(new ParameterId(attr.paramId)),
                        Optional.empty(),
                        AnimationAttributeKind.FLOAT,
                        true,
                        true,
                        List.of()));
            }
            return new ProjectedTrack(
                    core,
                    null,
                    trackSource,
                    sceneSource,
                    fileContent,
                    "track-1",
                    "Model Track",
                    AnimationTrackKind.LIVE2D_MODEL,
                    trackSource.start,
                    trackSource.duration,
                    List.of(),
                    true,
                    true,
                    false,
                    false,
                    false,
                    List.of(),
                    List.copyOf(projectedAttrs),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Map.of());
        }

        CubismModel sdkModel(final VerifiedMemberResolver resolver) {
            final AnimationTrack track = projectedTrack(resolver);
            final AnimationScene scene = new AnimationScene() {
                @Override
                public String name() {
                    return "Scene 1";
                }

                @Override
                public String guid() {
                    return "scene-1";
                }

                @Override
                public Optional<String> tag() {
                    return Optional.empty();
                }

                @Override
                public Map<Integer, String> markers() {
                    return Map.of();
                }

                @Override
                public int startFrame() {
                    return 0;
                }

                @Override
                public int durationFrames() {
                    return 600;
                }

                @Override
                public double framesPerSecond() {
                    return 30.0;
                }

                @Override
                public int width() {
                    return 1920;
                }

                @Override
                public int height() {
                    return 1080;
                }

                @Override
                public boolean loopMotion() {
                    return false;
                }

                @Override
                public int workspaceStartFrame() {
                    return 0;
                }

                @Override
                public int workspaceEndFrame() {
                    return 600;
                }

                @Override
                public List<AnimationTrack> tracks() {
                    return List.of(track);
                }
            };
            final AnimationDocument doc = new AnimationDocument() {
                @Override
                public String animationName() {
                    return "AnimA";
                }

                @Override
                public int sceneCount() {
                    return 1;
                }

                @Override
                public Optional<String> currentSceneName() {
                    return Optional.of("Scene 1");
                }

                @Override
                public List<String> sceneNames() {
                    return List.of("Scene 1");
                }

                @Override
                public List<AnimationScene> scenes() {
                    return List.of(scene);
                }
            };
            return new CubismModel() {
                @Override
                public ModelId id() {
                    return new ModelId("model-1");
                }

                @Override
                public String name() {
                    return "TestModel";
                }

                @Override
                public Parameters parameters() {
                    throw new UnsupportedOperationException();
                }

                @Override
                public Parts parts() {
                    throw new UnsupportedOperationException();
                }

                @Override
                public Drawables drawables() {
                    throw new UnsupportedOperationException();
                }

                @Override
                public Deformers deformers() {
                    throw new UnsupportedOperationException();
                }

                @Override
                public void update() {}

                @Override
                public Glues glues() {
                    throw new UnsupportedOperationException();
                }

                @Override
                public List<AnimationDocument> animationDocuments() {
                    return List.of(doc);
                }
            };
        }

        VerifiedMemberResolver resolver(final boolean includeReadWrite) {
            return resolver(includeReadWrite, false, false);
        }

        VerifiedMemberResolver resolver(final boolean includeReadWrite, final boolean analyzerOwnedResampler) {
            return resolver(includeReadWrite, analyzerOwnedResampler, false);
        }

        VerifiedMemberResolver resolver(
                final boolean includeReadWrite,
                final boolean analyzerOwnedResampler,
                final boolean includeCurveAndBounds) {
            final List<StaticSelector> selectors = new ArrayList<>();
            // MotionSync selectors
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.motion-sync-set.class", internal(FakeSettingSet.class)));
            selectors.add(method(
                    "cubism.editor-model.model-source.motion-sync-setting-source-set",
                    FakeModelSource.class,
                    "settingSet",
                    "()L" + internal(FakeSettingSet.class) + ";"));
            selectors.add(method(
                    "cubism.editor-model.motion-sync-set.sources",
                    FakeSettingSet.class,
                    "sources",
                    "()Ljava/util/List;"));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.motion-sync-source.class", internal(FakeSettingSource.class)));
            selectors.add(StaticSelector.constructor(
                    "cubism.editor-model.motion-sync-source.create",
                    internal(FakeSettingSource.class),
                    "(L" + internal(Id.class) + ";L" + internal(FakeMapping.class) + ";L" + internal(FakePostProc.class)
                            + ";)V",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(method(
                    "cubism.editor-model.motion-sync-source.id",
                    FakeSettingSource.class,
                    "id",
                    "()L" + internal(Id.class) + ";"));
            selectors.add(method(
                    "cubism.editor-model.motion-sync-source.name",
                    FakeSettingSource.class,
                    "name",
                    "()Ljava/lang/String;"));
            selectors.add(method(
                    "cubism.editor-model.motion-sync-source.set-name",
                    FakeSettingSource.class,
                    "setName",
                    "(Ljava/lang/String;)V"));
            selectors.add(method(
                    "cubism.editor-model.motion-sync-source.post-proc-setting",
                    FakeSettingSource.class,
                    "postProc",
                    "()L" + internal(FakePostProc.class) + ";"));
            selectors.add(method(
                    "cubism.editor-model.motion-sync-source.mapping",
                    FakeSettingSource.class,
                    "mapping",
                    "()L" + internal(FakeMapping.class) + ";"));
            selectors.add(method(
                    "cubism.editor-model.motion-sync-source.check-ready-for-analyze",
                    FakeSettingSource.class,
                    "ready",
                    "()Z"));
            selectors.add(StaticSelector.constructor(
                    "cubism.editor-model.motion-sync-id.create",
                    internal(Id.class),
                    "(Ljava/lang/String;)V",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(method("cubism.editor-model.id.value", Id.class, "value", "()Ljava/lang/String;"));
            selectors.add(StaticSelector.constructor(
                    "cubism.editor-model.motion-sync-post-proc.create",
                    internal(FakePostProc.class),
                    "()V",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(method(
                    "cubism.editor-model.motion-sync-post-proc.blend-percentage", FakePostProc.class, "blend", "()F"));
            selectors.add(method(
                    "cubism.editor-model.motion-sync-post-proc.set-blend-percentage",
                    FakePostProc.class,
                    "setBlend",
                    "(F)V"));
            selectors.add(method(
                    "cubism.editor-model.motion-sync-post-proc.smooth-amount", FakePostProc.class, "smooth", "()I"));
            selectors.add(method(
                    "cubism.editor-model.motion-sync-post-proc.set-smooth-amount",
                    FakePostProc.class,
                    "setSmooth",
                    "(I)V"));
            selectors.add(method(
                    "cubism.editor-model.motion-sync-post-proc.sample-rate", FakePostProc.class, "sampleRate", "()F"));
            selectors.add(method(
                    "cubism.editor-model.motion-sync-post-proc.set-sample-rate",
                    FakePostProc.class,
                    "setSampleRate",
                    "(F)V"));
            selectors.add(StaticSelector.constructor(
                    "cubism.editor-model.motion-sync-mapping.create",
                    internal(FakeMapping.class),
                    "(L" + internal(FakeSyncType.class) + ";)V",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(method(
                    "cubism.editor-model.motion-sync-mapping.sync-type",
                    FakeMapping.class,
                    "syncType",
                    "()L" + internal(FakeSyncType.class) + ";"));
            selectors.add(method(
                    "cubism.editor-model.motion-sync-mapping.use-case",
                    FakeMapping.class,
                    "useCase",
                    "()L" + internal(FakeUseCase.class) + ";"));
            selectors.add(method(
                    "cubism.editor-model.motion-sync-mapping.set-use-case",
                    FakeMapping.class,
                    "setUseCase",
                    "(L" + internal(FakeUseCase.class) + ";)V"));
            selectors.add(method(
                    "cubism.editor-model.motion-sync-mapping.cubism-parameters",
                    FakeMapping.class,
                    "cubismParams",
                    "()Ljava/util/List;"));
            selectors.add(method(
                    "cubism.editor-model.motion-sync-mapping.audio-parameters",
                    FakeMapping.class,
                    "audioParams",
                    "()Ljava/util/List;"));
            selectors.add(method(
                    "cubism.editor-model.motion-sync-mapping.mapping-map",
                    FakeMapping.class,
                    "mappingMap",
                    "()Ljava/util/Map;"));
            selectors.add(StaticSelector.field(
                    "cubism.editor-model.motion-sync-sync-type.cri",
                    internal(FakeSyncType.class),
                    "CRI",
                    "L" + internal(FakeSyncType.class) + ";",
                    StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
            selectors.add(StaticSelector.field(
                    "cubism.editor-model.motion-sync-use-case.mouth",
                    internal(FakeUseCase.class),
                    "MOUTH",
                    "L" + internal(FakeUseCase.class) + ";",
                    StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
            selectors.add(StaticSelector.field(
                    "cubism.editor-model.motion-sync-use-case.common",
                    internal(FakeUseCase.class),
                    "COMMON",
                    "L" + internal(FakeUseCase.class) + ";",
                    StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
            selectors.add(StaticSelector.constructor(
                    "cubism.editor-model.motion-sync-cubism-param.create",
                    internal(FakeCubismParam.class),
                    "(Ljava/lang/String;FFLjava/lang/String;FI)V",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(method(
                    "cubism.editor-model.motion-sync-cubism-param.parameter-id",
                    FakeCubismParam.class,
                    "parameterId",
                    "()Ljava/lang/String;"));
            selectors.add(method(
                    "cubism.editor-model.motion-sync-cubism-param.name",
                    FakeCubismParam.class,
                    "name",
                    "()Ljava/lang/String;"));
            selectors.add(
                    method("cubism.editor-model.motion-sync-cubism-param.min", FakeCubismParam.class, "min", "()F"));
            selectors.add(
                    method("cubism.editor-model.motion-sync-cubism-param.max", FakeCubismParam.class, "max", "()F"));
            selectors.add(method(
                    "cubism.editor-model.motion-sync-cubism-param.damper", FakeCubismParam.class, "damper", "()F"));
            selectors.add(method(
                    "cubism.editor-model.motion-sync-cubism-param.smooth", FakeCubismParam.class, "smooth", "()I"));

            // Bake setting, analyzer, resampler
            selectors.add(StaticSelector.constructor(
                    "cubism.editor-model.motion-sync-bake-setting.create",
                    internal(FakeBakeSetting.class),
                    "()V",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(method(
                    "cubism.editor-model.motion-sync-bake-setting.set-making-curve",
                    FakeBakeSetting.class,
                    "setMakingCurve",
                    "(Z)V"));
            selectors.add(method(
                    "cubism.editor-model.motion-sync-bake-setting.set-adjust-tracks-len",
                    FakeBakeSetting.class,
                    "setAdjustLen",
                    "(Z)V"));
            selectors.add(method(
                    "cubism.editor-model.motion-sync-bake-setting.set-audio-level-limit",
                    FakeBakeSetting.class,
                    "setLevelLimit",
                    "(F)V"));
            selectors.add(method(
                    "cubism.editor-model.motion-sync-bake-setting.set-mic-input",
                    FakeBakeSetting.class,
                    "setMicInput",
                    "(Z)V"));
            selectors.add(method(
                    "cubism.editor-model.motion-sync-bake-setting.set-audio-level-effect-ratio",
                    FakeBakeSetting.class,
                    "setEffectRatio",
                    "(F)V"));
            selectors.add(StaticSelector.constructor(
                    "cubism.editor-model.motion-sync-cri-analyzer.create",
                    internal(FakeAnalyzer.class),
                    "(L" + internal(FakeSettingSource.class) + ";)V",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(method(
                    "cubism.editor-model.motion-sync-cri-analyzer.analyze",
                    FakeAnalyzer.class,
                    "analyze",
                    "(Ljava/io/File;L" + internal(FakeBakeSetting.class) + ";D)[[F"));
            selectors.add(method(
                    "cubism.editor-model.motion-sync-cri-analyzer.initial-params",
                    FakeAnalyzer.class,
                    "initialParams",
                    "()Ljava/util/Map;"));
            selectors.add(method(
                    "cubism.editor-model.motion-sync-cri-analyzer.step-frame",
                    FakeAnalyzer.class,
                    "stepFrame",
                    "([FILjava/util/Map;Ljava/util/Map;)Ljava/util/Map;"));
            if (analyzerOwnedResampler) {
                selectors.add(StaticSelector.field(
                        "cubism.editor-model.motion-sync-resampler.instance",
                        internal(FakeAnalyzer.class),
                        "COMPANION",
                        "L" + internal(FakeAnalyzerCompanion.class) + ";",
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
                selectors.add(StaticSelector.method(
                        "cubism.editor-model.motion-sync-resampler.resample",
                        internal(FakeAnalyzer.class),
                        "resamplePrivate",
                        "([[FDD)[[F",
                        StaticSelector.ACCESS_PRIVATE));
            } else {
                selectors.add(StaticSelector.field(
                        "cubism.editor-model.motion-sync-resampler.instance",
                        internal(FakeResampler.class),
                        "INSTANCE",
                        "L" + internal(FakeResampler.class) + ";",
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
                selectors.add(method(
                        "cubism.editor-model.motion-sync-resampler.resample",
                        FakeResampler.class,
                        "resample",
                        "([[FDD)[[F"));
            }

            // Timeline write selectors
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.animation-file-content.class", internal(FakeFileContent.class)));
            selectors.add(method(
                    "cubism.editor-model.animation-file-content.scene-docs",
                    FakeFileContent.class,
                    "sceneDocs",
                    "()Ljava/util/List;"));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.scene-document.class", internal(FakeSceneDocument.class)));
            selectors.add(method(
                    "cubism.editor-model.scene-document.scene-source",
                    FakeSceneDocument.class,
                    "sceneSource",
                    "()L" + internal(FakeSceneSource.class) + ";"));
            selectors.add(method(
                    "cubism.editor-model.scene-document.current-edit-mode",
                    FakeSceneDocument.class,
                    "currentEditMode",
                    "()L" + internal(FakeEditMode.class) + ";"));
            selectors.add(method(
                    "cubism.editor-model.scene-document.complete-pack",
                    FakeSceneDocument.class,
                    "completePack",
                    "()L" + internal(FakeCompletePack.class) + ";"));
            selectors.add(method(
                    "cubism.editor-model.scene-document.update-modified",
                    FakeSceneDocument.class,
                    "updateModified",
                    "()V"));
            selectors.add(method(
                    "cubism.editor-model.edit-mode-base.begin",
                    FakeEditMode.class,
                    "begin",
                    "(Ljava/lang/String;)L" + internal(FakeGroupUndo.class) + ";"));
            selectors.add(method(
                    "cubism.editor-model.edit-mode-base.end", FakeEditMode.class, "end", "(ZLjava/lang/Object;)Z"));
            selectors.add(StaticSelector.constructor(
                    "cubism.editor-model.simple-undo.create",
                    internal(FakeSimpleUndo.class),
                    "(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(method(
                    "cubism.editor-model.undo.add",
                    FakeGroupUndo.class,
                    "add",
                    "(L" + internal(FakeUndo.class) + ";Z)Z"));
            selectors.add(method("cubism.editor-model.undo.group-undo", FakeGroupUndo.class, "undo", "()V"));
            selectors.add(method(
                    "cubism.editor-model.undo.add-listener",
                    FakeUndo.class,
                    "addListener",
                    "(L" + internal(FakeUndoListener.class) + ";)Z"));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.undo-listener.class", internal(FakeUndoListener.class)));
            selectors.add(method(
                    "cubism.editor-model.complete-pack.update-project",
                    FakeCompletePack.class,
                    "updateProject",
                    "()V"));
            selectors.add(method(
                    "cubism.editor-model.complete-pack.repaint-canvas", FakeCompletePack.class, "repaint", "(Z)V"));
            selectors.add(method(
                    "cubism.editor-model.track-source.set-duration", FakeTrackSource.class, "setDuration", "(I)V"));
            selectors.add(
                    method("cubism.editor-model.track-source.duration", FakeTrackSource.class, "duration", "()I"));
            selectors.add(StaticSelector.classSelector("cubism.editor-model.attr.class", internal(FakeAttr.class)));
            selectors.add(method(
                    "cubism.editor-model.attr.track",
                    FakeAttr.class,
                    "track",
                    "()L" + internal(FakeTrackSource.class) + ";"));
            selectors.add(method("cubism.editor-model.attr.editable", FakeAttr.class, "editable", "()Z"));
            selectors.add(method("cubism.editor-model.attr-f.read-only", FakeAttr.class, "readOnly", "()Z"));
            selectors.add(method("cubism.editor-model.attr.key-frames", FakeAttr.class, "keyFrames", "()[I"));
            selectors.add(method("cubism.editor-model.attr.value", FakeAttr.class, "value", "(I)Ljava/lang/Object;"));
            selectors.add(method(
                    "cubism.editor-model.attr.set-value-auto",
                    FakeAttr.class,
                    "setValueAuto",
                    "(ILjava/lang/Object;)V"));
            selectors.add(
                    method("cubism.editor-model.attr.remove-value-auto", FakeAttr.class, "removeValueAuto", "(I)Z"));

            if (includeCurveAndBounds) {
                selectors.add(method("cubism.editor-model.track-source.start", FakeTrackSource.class, "start", "()I"));
                selectors.add(method(
                        "cubism.editor-model.track-source.set-start", FakeTrackSource.class, "setStart", "(I)V"));
                selectors.add(method(
                        "cubism.editor-model.scene-source.movie-info",
                        FakeSceneSource.class,
                        "movieInfo",
                        "()L" + internal(FakeMovieInfo.class) + ";"));
                selectors.add(
                        method("cubism.editor-model.movie-info.duration", FakeMovieInfo.class, "duration", "()I"));
                selectors.add(method(
                        "cubism.editor-model.movie-info.set-duration", FakeMovieInfo.class, "setDuration", "(I)V"));
                selectors.add(method(
                        "cubism.editor-model.movie-info.workspace-start",
                        FakeMovieInfo.class,
                        "workspaceStart",
                        "()I"));
                selectors.add(method(
                        "cubism.editor-model.movie-info.set-workspace-start",
                        FakeMovieInfo.class,
                        "setWorkspaceStart",
                        "(I)V"));
                selectors.add(method(
                        "cubism.editor-model.movie-info.workspace-end", FakeMovieInfo.class, "workspaceEnd", "()I"));
                selectors.add(method(
                        "cubism.editor-model.movie-info.set-workspace-end",
                        FakeMovieInfo.class,
                        "setWorkspaceEnd",
                        "(I)V"));
                selectors.add(method(
                        "cubism.editor-model.attr-f.value-data",
                        FakeAttr.class,
                        "valueData",
                        "()L" + internal(FakeMutableSequence.class) + ";"));
                selectors.add(method(
                        "cubism.editor-model.attr-f.set-value-data",
                        FakeAttr.class,
                        "setValueData",
                        "(L" + internal(FakeMutableSequence.class) + ";)V"));
                selectors.add(StaticSelector.classSelector(
                        "cubism.editor-model.mutable-sequence.class", internal(FakeMutableSequence.class)));
                selectors.add(StaticSelector.field(
                        "cubism.editor-model.mutable-sequence.companion",
                        internal(FakeMutableSequence.class),
                        "COMPANION",
                        "L" + internal(FakeMutableSequenceCompanion.class) + ";",
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
                selectors.add(method(
                        "cubism.editor-model.mutable-sequence.optimize-curve",
                        FakeMutableSequenceCompanion.class,
                        "optimizeCurve",
                        "(L" + internal(FakeMutableSequence.class) + ";Ljava/lang/Object;)V"));
                selectors.add(method(
                        "cubism.editor-model.mutable-sequence.simplify-curve",
                        FakeMutableSequenceCompanion.class,
                        "simplifyCurve",
                        "(L" + internal(FakeMutableSequence.class) + ";)L" + internal(FakeMutableSequence.class)
                                + ";"));
                selectors.add(method(
                        "cubism.editor-model.mutable-sequence.force-update",
                        FakeMutableSequence.class,
                        "forceUpdate",
                        "()V"));
                selectors.add(StaticSelector.constructor(
                        "cubism.editor-model.mutable-sequence.create",
                        internal(FakeMutableSequence.class),
                        "(Ljava/lang/Object;D)V",
                        StaticSelector.ACCESS_PUBLIC));
                selectors.add(method(
                        "cubism.editor-model.mutable-sequence.clear", FakeMutableSequence.class, "clear", "()V"));
                selectors.add(method(
                        "cubism.editor-model.mutable-sequence.remove-double-value-auto",
                        FakeMutableSequence.class,
                        "removeDoubleValueAuto",
                        "(I)Z"));
                selectors.add(method(
                        "cubism.editor-model.mutable-sequence.set-double-value-auto",
                        FakeMutableSequence.class,
                        "setDoubleValueAuto",
                        "(ID)V"));
                selectors.add(method(
                        "cubism.editor-model.mutable-sequence.points",
                        FakeMutableSequence.class,
                        "points",
                        "()[L" + internal(FakeBezierPoint.class) + ";"));
                selectors.add(method(
                        "cubism.editor-model.mutable-sequence.point",
                        FakeMutableSequence.class,
                        "point",
                        "(I)L" + internal(FakeBezierPoint.class) + ";"));
                selectors.add(method(
                        "cubism.editor-model.mutable-sequence.curve-type",
                        FakeMutableSequence.class,
                        "curveType",
                        "(I)L" + internal(FakeCurveType.class) + ";"));
                selectors.add(method(
                        "cubism.editor-model.mutable-sequence.set-curve-type",
                        FakeMutableSequence.class,
                        "setCurveType",
                        "(IL" + internal(FakeCurveType.class) + ";)V"));
                selectors.add(method("cubism.editor-model.bezier-point.pos", FakeBezierPoint.class, "pos", "()I"));
                selectors.add(method("cubism.editor-model.bezier-point.value", FakeBezierPoint.class, "value", "()D"));
                selectors.add(method(
                        "cubism.editor-model.bezier-point.prev",
                        FakeBezierPoint.class,
                        "prev",
                        "()L" + internal(FakeBezierCtrlPoint.class) + ";"));
                selectors.add(method(
                        "cubism.editor-model.bezier-point.next",
                        FakeBezierPoint.class,
                        "next",
                        "()L" + internal(FakeBezierCtrlPoint.class) + ";"));
                selectors.add(
                        method("cubism.editor-model.bezier-ctrl-point.pos", FakeBezierCtrlPoint.class, "pos", "()F"));
                selectors.add(method(
                        "cubism.editor-model.bezier-ctrl-point.value", FakeBezierCtrlPoint.class, "value", "()D"));
                selectors.add(method(
                        "cubism.editor-model.bezier-ctrl-point.corner", FakeBezierCtrlPoint.class, "corner", "()Z"));
                selectors.add(method(
                        "cubism.editor-model.bezier-ctrl-point.set-pos", FakeBezierCtrlPoint.class, "setPos", "(F)V"));
                selectors.add(method(
                        "cubism.editor-model.bezier-ctrl-point.set-value",
                        FakeBezierCtrlPoint.class,
                        "setValue",
                        "(D)V"));
                selectors.add(method(
                        "cubism.editor-model.bezier-ctrl-point.set-corner",
                        FakeBezierCtrlPoint.class,
                        "setCorner",
                        "(Z)V"));
            }

            final Set<String> capabilities = includeReadWrite
                    ? Set.of(
                            EditorMotionSyncBakeSelectorContract.CAPABILITY_ID,
                            EditorMotionSyncReadSelectorContract.CAPABILITY_ID,
                            EditorMotionSyncWriteSelectorContract.CAPABILITY_ID,
                            EditorAnimationTimelineEditSelectorContract.WRITE_CAPABILITY_ID)
                    : Set.of(
                            EditorMotionSyncBakeSelectorContract.CAPABILITY_ID,
                            EditorAnimationTimelineEditSelectorContract.WRITE_CAPABILITY_ID);

            // Add placeholder aliases for unused read/write details so authorizesFeature passes when includeReadWrite
            if (includeReadWrite) {
                for (final String alias : EditorMotionSyncReadSelectorContract.REQUIRED_ALIASES) {
                    if (selectors.stream().noneMatch(s -> s.alias().equals(alias))) {
                        selectors.add(StaticSelector.classSelector(alias, internal(Object.class)));
                    }
                }
                for (final String alias : EditorMotionSyncWriteSelectorContract.REQUIRED_ALIASES) {
                    if (selectors.stream().noneMatch(s -> s.alias().equals(alias))) {
                        selectors.add(StaticSelector.classSelector(alias, internal(Object.class)));
                    }
                }
            }
            for (final String alias : EditorAnimationTimelineEditSelectorContract.WRITE_REQUIRED_ALIASES) {
                if (selectors.stream().noneMatch(s -> s.alias().equals(alias))) {
                    selectors.add(StaticSelector.classSelector(alias, internal(Object.class)));
                }
            }

            return TestVerifiedResolvers.create(
                    "5.3.02",
                    EditorMotionSyncBakeSelectorContract.ADAPTER_SLICE_ID,
                    capabilities,
                    selectors,
                    FakeMotionSyncHost.class.getClassLoader());
        }
    }

    public static final class FakeModelSource {
        final FakeSettingSet set;

        FakeModelSource(final FakeSettingSet set) {
            this.set = set;
        }

        public FakeSettingSet settingSet() {
            return set;
        }
    }

    public static final class FakeSettingSet {
        final List<FakeSettingSource> sources;

        FakeSettingSet(final List<FakeSettingSource> sources) {
            this.sources = sources;
        }

        public List<FakeSettingSource> sources() {
            return sources;
        }
    }

    public static final class FakeSettingSource {
        final Id id;
        final FakeMapping mapping;
        final FakePostProc postProc;
        String name = "";

        public FakeSettingSource(final Id id, final FakeMapping mapping, final FakePostProc postProc) {
            this.id = id;
            this.mapping = mapping;
            this.postProc = postProc;
        }

        public Id id() {
            return id;
        }

        public String name() {
            return name;
        }

        public void setName(final String name) {
            this.name = name;
        }

        public FakePostProc postProc() {
            return postProc;
        }

        public FakeMapping mapping() {
            return mapping;
        }

        public boolean ready() {
            return true;
        }
    }

    public static final class FakePostProc {
        float blend;
        int smooth;
        float sampleRate;

        public FakePostProc() {}

        FakePostProc(final float blend, final int smooth, final float sampleRate) {
            this.blend = blend;
            this.smooth = smooth;
            this.sampleRate = sampleRate;
        }

        public float blend() {
            return blend;
        }

        public void setBlend(final float v) {
            this.blend = v;
        }

        public int smooth() {
            return smooth;
        }

        public void setSmooth(final int v) {
            this.smooth = v;
        }

        public float sampleRate() {
            return sampleRate;
        }

        public void setSampleRate(final float v) {
            this.sampleRate = v;
        }
    }

    public enum FakeSyncType {
        CRI
    }

    public enum FakeUseCase {
        MOUTH,
        COMMON
    }

    public static final class FakeCubismParam {
        final String parameterId;
        final String name;
        final float min;
        final float max;
        final float damper;
        final int smooth;

        public FakeCubismParam(
                final String parameterId,
                final float min,
                final float max,
                final String name,
                final float damper,
                final int smooth) {
            this(parameterId, name, min, max, damper, smooth);
        }

        FakeCubismParam(
                final String parameterId,
                final String name,
                final float min,
                final float max,
                final float damper,
                final int smooth) {
            this.parameterId = parameterId;
            this.name = name;
            this.min = min;
            this.max = max;
            this.damper = damper;
            this.smooth = smooth;
        }

        public String parameterId() {
            return parameterId;
        }

        public String name() {
            return name;
        }

        public float min() {
            return min;
        }

        public float max() {
            return max;
        }

        public float damper() {
            return damper;
        }

        public int smooth() {
            return smooth;
        }
    }

    public static final class FakeMapping {
        final FakeSyncType syncType;
        FakeUseCase useCase = FakeUseCase.MOUTH;
        final List<FakeCubismParam> cubismParams = new ArrayList<>();
        final List<Object> audioParams = new ArrayList<>();
        final Map<Object, Object> mappingMap = new LinkedHashMap<>();

        public FakeMapping(final FakeSyncType syncType) {
            this.syncType = syncType;
        }

        public FakeSyncType syncType() {
            return syncType;
        }

        public FakeUseCase useCase() {
            return useCase;
        }

        public void setUseCase(final FakeUseCase useCase) {
            this.useCase = useCase;
        }

        public List<FakeCubismParam> cubismParams() {
            return cubismParams;
        }

        public List<Object> audioParams() {
            return audioParams;
        }

        public Map<Object, Object> mappingMap() {
            return mappingMap;
        }
    }

    public static final class FakeBakeSetting {
        public FakeBakeSetting() {}

        public void setMakingCurve(final boolean v) {}

        public void setAdjustLen(final boolean v) {}

        public void setLevelLimit(final float v) {}

        public void setMicInput(final boolean v) {}

        public void setEffectRatio(final float v) {}
    }

    public static final class FakeAnalyzerCompanion {}

    public static final class FakeAnalyzer {
        public static final FakeAnalyzerCompanion COMPANION = new FakeAnalyzerCompanion();

        public FakeAnalyzer(final FakeSettingSource setting) {
            FakeMotionSyncHost.analyzerSettingArg.set(setting);
            if (AnimationBakingBridge.isBakingActive()) {
                FakeMotionSyncHost.bakingActiveDuringStage2.set(true);
            }
        }

        public float[][] analyze(final File file, final FakeBakeSetting bakeSetting, final double sampleRate) {
            FakeMotionSyncHost.analyzeCallCount.incrementAndGet();
            if (SwingUtilities.isEventDispatchThread()) {
                FakeMotionSyncHost.analyzeOnEdtCount.incrementAndGet();
            }
            if (AnimationBakingBridge.isBakingActive()) {
                FakeMotionSyncHost.bakingActiveDuringStage2.set(true);
            }
            final Runnable hook = FakeMotionSyncHost.onAnalyzeHook;
            if (hook != null) {
                hook.run();
            }
            final float[][] frames = new float[FakeMotionSyncHost.analyzedFrameCount][1];
            for (int i = 0; i < frames.length; i++) {
                frames[i][0] = i * 0.01f;
            }
            return frames;
        }

        public Map<String, Float> initialParams() {
            final Map<String, Float> map = new LinkedHashMap<>();
            for (final String p : FakeMotionSyncHost.paramNames) {
                map.put(p, 0.0f);
            }
            return map;
        }

        public Map<String, Float> stepFrame(
                final float[] sample,
                final int evalFrame,
                final Map<String, Float> prev,
                final Map<String, Float> work) {
            FakeMotionSyncHost.stepCallCount.incrementAndGet();
            if (SwingUtilities.isEventDispatchThread()) {
                FakeMotionSyncHost.stepOnEdtCount.incrementAndGet();
            }
            if (AnimationBakingBridge.isBakingActive()) {
                FakeMotionSyncHost.bakingActiveDuringStage2.set(true);
            }
            final Runnable stepHook = FakeMotionSyncHost.onStepHook;
            if (stepHook != null) {
                stepHook.run();
            }
            final Map<String, Float> out = new LinkedHashMap<>();
            int idx = 0;
            for (final String p : FakeMotionSyncHost.paramNames) {
                out.put(p, sample[0] + idx * 0.1f);
                idx++;
            }
            return out;
        }

        private float[][] resamplePrivate(final float[][] analyzed, final double targetFps, final double sourceRate) {
            FakeMotionSyncHost.analyzerResampleCallCount.incrementAndGet();
            if (SwingUtilities.isEventDispatchThread()) {
                FakeMotionSyncHost.resampleOnEdtCount.incrementAndGet();
            }
            if (AnimationBakingBridge.isBakingActive()) {
                FakeMotionSyncHost.bakingActiveDuringStage2.set(true);
            }
            final float[][] out = new float[FakeMotionSyncHost.resampledFrameCount][1];
            for (int i = 0; i < out.length; i++) {
                out[i][0] = i * 0.02f;
            }
            return out;
        }
    }

    public static final class FakeResampler {
        public static final FakeResampler INSTANCE = new FakeResampler();

        public float[][] resample(final float[][] analyzed, final double targetFps, final double sourceRate) {
            FakeMotionSyncHost.resampleCallCount.incrementAndGet();
            if (SwingUtilities.isEventDispatchThread()) {
                FakeMotionSyncHost.resampleOnEdtCount.incrementAndGet();
            }
            if (AnimationBakingBridge.isBakingActive()) {
                FakeMotionSyncHost.bakingActiveDuringStage2.set(true);
            }
            final float[][] out = new float[FakeMotionSyncHost.resampledFrameCount][1];
            for (int i = 0; i < out.length; i++) {
                out[i][0] = i * 0.02f;
            }
            return out;
        }
    }

    public static final class FakeFileContent {
        final List<FakeSceneDocument> docs;

        FakeFileContent(final List<FakeSceneDocument> docs) {
            this.docs = docs;
        }

        public List<FakeSceneDocument> sceneDocs() {
            return docs;
        }
    }

    public static final class FakeSceneSource {
        final FakeMovieInfo movieInfo = new FakeMovieInfo();

        public FakeMovieInfo movieInfo() {
            return movieInfo;
        }
    }

    public static final class FakeMovieInfo {
        int duration = 600;
        int workspaceStart = 0;
        int workspaceEnd = 600;

        public int duration() {
            return duration;
        }

        public void setDuration(final int duration) {
            this.duration = duration;
        }

        public int workspaceStart() {
            return workspaceStart;
        }

        public void setWorkspaceStart(final int workspaceStart) {
            this.workspaceStart = workspaceStart;
        }

        public int workspaceEnd() {
            return workspaceEnd;
        }

        public void setWorkspaceEnd(final int workspaceEnd) {
            this.workspaceEnd = workspaceEnd;
        }
    }

    public static final class FakeSceneDocument {
        final FakeSceneSource sceneSource;
        final FakeEditMode editMode;
        final FakeCompletePack completePack;
        int modifiedUpdates;

        FakeSceneDocument(
                final FakeSceneSource sceneSource, final FakeEditMode editMode, final FakeCompletePack completePack) {
            this.sceneSource = sceneSource;
            this.editMode = editMode;
            this.completePack = completePack;
        }

        public FakeSceneSource sceneSource() {
            return sceneSource;
        }

        public FakeEditMode currentEditMode() {
            return editMode;
        }

        public FakeCompletePack completePack() {
            return completePack;
        }

        public void updateModified() {
            modifiedUpdates++;
        }
    }

    public static final class FakeCompletePack {
        int projectUpdates;
        int repaints;

        public void updateProject() {
            projectUpdates++;
        }

        public void repaint(final boolean all) {
            if (all) {
                repaints++;
            }
        }
    }

    public interface FakeUndoListener {
        void changed(Object event);
    }

    public static class FakeUndo {
        final List<FakeUndoListener> listeners = new ArrayList<>();

        public boolean addListener(final FakeUndoListener listener) {
            return listeners.add(listener);
        }

        public void undo() {
            for (final FakeUndoListener listener : listeners) {
                listener.changed(this);
            }
        }
    }

    public static final class FakeGroupUndo extends FakeUndo {
        final List<FakeUndo> edits = new ArrayList<>();

        public boolean add(final FakeUndo undo, final boolean unused) {
            return edits.add(undo);
        }

        @Override
        public void undo() {
            for (int i = edits.size() - 1; i >= 0; i--) {
                edits.get(i).undo();
            }
            super.undo();
        }
    }

    public static final class FakeSimpleUndo extends FakeUndo {
        final Object target;
        final Object snapshot;

        public FakeSimpleUndo(final String label, final Object target, final Object copier) {
            FakeMotionSyncHost.simpleUndoCount.incrementAndGet();
            this.target = target;
            if (target instanceof FakeAttr attr) {
                this.snapshot = attr.sequence.snapshot();
            } else if (target instanceof FakeTrackSource track) {
                this.snapshot = new int[] {track.start, track.duration};
            } else if (target instanceof FakeMovieInfo info) {
                this.snapshot = new int[] {info.duration, info.workspaceStart, info.workspaceEnd};
            } else {
                this.snapshot = null;
            }
        }

        @Override
        @SuppressWarnings("unchecked")
        public void undo() {
            if (target instanceof FakeAttr attr) {
                attr.sequence.restore(snapshot);
            } else if (target instanceof FakeTrackSource track) {
                final int[] saved = (int[]) snapshot;
                track.start = saved[0];
                track.duration = saved[1];
            } else if (target instanceof FakeMovieInfo info) {
                final int[] saved = (int[]) snapshot;
                info.duration = saved[0];
                info.workspaceStart = saved[1];
                info.workspaceEnd = saved[2];
            }
            super.undo();
        }
    }

    public static final class FakeEditMode {
        int beginCount;
        int endCount;
        boolean lastCancelled;
        FakeGroupUndo current;
        FakeGroupUndo lastGroup;

        public FakeGroupUndo begin(final String label) {
            beginCount++;
            current = new FakeGroupUndo();
            lastGroup = current;
            return current;
        }

        public boolean end(final boolean cancelled, final Object fn) {
            endCount++;
            lastCancelled = cancelled;
            if (cancelled && current != null) {
                current.undo();
            }
            current = null;
            return true;
        }
    }

    public static final class FakeTrackSource {
        int start = 0;
        int duration = 120;

        public int start() {
            return start;
        }

        public void setStart(final int start) {
            this.start = start;
        }

        public int duration() {
            return duration;
        }

        public void setDuration(final int duration) {
            this.duration = duration;
        }
    }

    public static final class FakeMutableSequenceCompanion {
        public void optimizeCurve(final FakeMutableSequence sequence, final Object unusedProgress) {
            FakeMotionSyncHost.optimizeCurveCallCount.incrementAndGet();
            if (sequence.values.size() <= 2) {
                return;
            }
            final List<Map.Entry<Integer, Double>> entries = new ArrayList<>(sequence.values.entrySet());
            final Map<Integer, Double> fitted = new TreeMap<>();
            fitted.put(entries.get(0).getKey(), entries.get(0).getValue());
            for (int i = 1; i < entries.size() - 1; i++) {
                final double prev = entries.get(i - 1).getValue();
                final double curr = entries.get(i).getValue();
                final double next = entries.get(i + 1).getValue();
                final double d1 = curr - prev;
                final double d2 = next - curr;
                if ((d1 > 1e-6 && d2 < -1e-6) || (d1 < -1e-6 && d2 > 1e-6)) {
                    fitted.put(entries.get(i).getKey(), curr);
                }
            }
            fitted.put(
                    entries.get(entries.size() - 1).getKey(),
                    entries.get(entries.size() - 1).getValue());
            sequence.values.clear();
            sequence.points.clear();
            sequence.curveTypes.clear();
            final List<Map.Entry<Integer, Double>> fittedList = new ArrayList<>(fitted.entrySet());
            for (int i = 0; i < fittedList.size(); i++) {
                final int frame = fittedList.get(i).getKey();
                final double value = fittedList.get(i).getValue();
                sequence.values.put(frame, value);
                sequence.points.put(
                        frame,
                        new FakeBezierPoint(
                                frame,
                                value,
                                new FakeBezierCtrlPoint(frame - 1.5F, value - 0.05, false),
                                new FakeBezierCtrlPoint(frame + 1.5F, value + 0.05, false)));
                if (i < fittedList.size() - 1) {
                    sequence.curveTypes.put(frame, FakeCurveType.BEZIER);
                }
            }
        }

        public FakeMutableSequence simplifyCurve(final FakeMutableSequence sequence) {
            FakeMotionSyncHost.simplifyCurveCallCount.incrementAndGet();
            final Map<Integer, Double> simplified = new TreeMap<>();
            if (sequence.values.size() <= 2) {
                simplified.putAll(sequence.values);
                return new FakeMutableSequence(simplified);
            }
            final List<Map.Entry<Integer, Double>> entries = new ArrayList<>(sequence.values.entrySet());
            simplified.put(entries.get(0).getKey(), entries.get(0).getValue());
            for (int i = 1; i < entries.size() - 1; i++) {
                final double f0 = entries.get(i - 1).getKey();
                final double v0 = entries.get(i - 1).getValue();
                final double f1 = entries.get(i).getKey();
                final double v1 = entries.get(i).getValue();
                final double f2 = entries.get(i + 1).getKey();
                final double v2 = entries.get(i + 1).getValue();
                final double slope1 = (v1 - v0) / Math.max(1.0, f1 - f0);
                final double slope2 = (v2 - v1) / Math.max(1.0, f2 - f1);
                if (Math.abs(slope2 - slope1) > 1e-4) {
                    simplified.put(entries.get(i).getKey(), v1);
                }
            }
            simplified.put(
                    entries.get(entries.size() - 1).getKey(),
                    entries.get(entries.size() - 1).getValue());
            return new FakeMutableSequence(simplified);
        }
    }

    public enum FakeCurveType {
        LINEAR,
        BEZIER,
        STEP
    }

    public static final class FakeBezierCtrlPoint {
        float pos;
        double value;
        boolean corner;

        FakeBezierCtrlPoint(final float pos, final double value, final boolean corner) {
            this.pos = pos;
            this.value = value;
            this.corner = corner;
        }

        public float pos() {
            return pos;
        }

        public double value() {
            return value;
        }

        public boolean corner() {
            return corner;
        }

        public void setPos(final float pos) {
            this.pos = pos;
        }

        public void setValue(final double value) {
            this.value = value;
        }

        public void setCorner(final boolean corner) {
            this.corner = corner;
        }

        FakeBezierCtrlPoint copy() {
            return new FakeBezierCtrlPoint(pos, value, corner);
        }
    }

    public static final class FakeBezierPoint {
        int pos;
        double value;
        final FakeBezierCtrlPoint prev;
        final FakeBezierCtrlPoint next;

        FakeBezierPoint(
                final int pos, final double value, final FakeBezierCtrlPoint prev, final FakeBezierCtrlPoint next) {
            this.pos = pos;
            this.value = value;
            this.prev = prev;
            this.next = next;
        }

        public int pos() {
            return pos;
        }

        public double value() {
            return value;
        }

        public FakeBezierCtrlPoint prev() {
            return prev;
        }

        public FakeBezierCtrlPoint next() {
            return next;
        }

        FakeBezierPoint copy() {
            return new FakeBezierPoint(pos, value, prev.copy(), next.copy());
        }
    }

    public static final class FakeMutableSequence {
        public static final FakeMutableSequenceCompanion COMPANION = new FakeMutableSequenceCompanion();
        final Map<Integer, Double> values;
        final Map<Integer, FakeBezierPoint> points = new TreeMap<>();
        final Map<Integer, FakeCurveType> curveTypes = new TreeMap<>();

        public FakeMutableSequence(final Object attr, final double baseValue) {
            FakeMotionSyncHost.tempSequenceCreateCount.incrementAndGet();
            this.values = new TreeMap<>();
        }

        FakeMutableSequence(final Map<Integer, Double> values) {
            this.values = values;
        }

        public void clear() {
            values.clear();
            points.clear();
            curveTypes.clear();
        }

        public void setDoubleValueAuto(final int frame, final double value) {
            values.put(frame, value);
            final FakeBezierPoint existing = points.get(frame);
            if (existing == null) {
                points.put(
                        frame,
                        new FakeBezierPoint(
                                frame,
                                value,
                                new FakeBezierCtrlPoint(frame - 1.0F, value, false),
                                new FakeBezierCtrlPoint(frame + 1.0F, value, false)));
            } else {
                existing.pos = frame;
                existing.value = value;
            }
        }

        public boolean removeDoubleValueAuto(final int frame) {
            points.remove(frame);
            curveTypes.remove(frame);
            return values.remove(frame) != null;
        }

        public FakeBezierPoint[] points() {
            return points.values().toArray(new FakeBezierPoint[0]);
        }

        public FakeBezierPoint point(final int frame) {
            return points.get(frame);
        }

        public FakeCurveType curveType(final int frame) {
            return curveTypes.get(frame);
        }

        public void setCurveType(final int frame, final FakeCurveType type) {
            curveTypes.put(frame, type);
        }

        public void forceUpdate() {
            FakeMotionSyncHost.forceUpdateCallCount.incrementAndGet();
        }

        Object snapshot() {
            final Map<Integer, FakeBezierPoint> pointCopies = new TreeMap<>();
            points.forEach((frame, pt) -> pointCopies.put(frame, pt.copy()));
            return new Object[] {new TreeMap<>(values), pointCopies, new TreeMap<>(curveTypes)};
        }

        @SuppressWarnings("unchecked")
        void restore(final Object snapshot) {
            final Object[] state = (Object[]) snapshot;
            values.clear();
            values.putAll((Map<Integer, Double>) state[0]);
            points.clear();
            ((Map<Integer, FakeBezierPoint>) state[1]).forEach((frame, pt) -> points.put(frame, pt.copy()));
            curveTypes.clear();
            curveTypes.putAll((Map<Integer, FakeCurveType>) state[2]);
        }
    }

    public static final class FakeAttr {
        final String paramId;
        final FakeTrackSource track;
        final Map<Integer, Double> values = new TreeMap<>();
        FakeMutableSequence sequence = new FakeMutableSequence(values);

        FakeAttr(final String paramId, final FakeTrackSource track) {
            this.paramId = paramId;
            this.track = track;
        }

        public FakeTrackSource track() {
            return track;
        }

        public boolean editable() {
            return true;
        }

        public boolean readOnly() {
            return false;
        }

        public int[] keyFrames() {
            return values.keySet().stream().mapToInt(Integer::intValue).toArray();
        }

        public Object value(final int frame) {
            return values.get(frame);
        }

        public void setValueAuto(final int frame, final Object value) {
            sequence.setDoubleValueAuto(frame, ((Number) value).doubleValue());
        }

        public boolean removeValueAuto(final int frame) {
            FakeMotionSyncHost.attrRemoveValueAutoCallCount.incrementAndGet();
            return sequence.removeDoubleValueAuto(frame);
        }

        public FakeMutableSequence valueData() {
            return sequence;
        }

        public void setValueData(final FakeMutableSequence newSequence) {
            FakeMotionSyncHost.setValueDataCallCount.incrementAndGet();
            this.values.clear();
            this.values.putAll(newSequence.values);
            this.sequence = new FakeMutableSequence(this.values);
        }
    }
}
