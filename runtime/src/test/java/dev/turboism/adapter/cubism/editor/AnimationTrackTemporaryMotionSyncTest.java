package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.CubismFacadeImpl;
import dev.turboism.adapter.cubism.editor.EditorTestFixtures.Id;
import dev.turboism.adapter.cubism.editor.ow.NativeMotionSyncBridge;
import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLayoutCoordinator;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorAnimationTimelineEditSelectorContract;
import dev.turboism.mapping.verification.selector.EditorMotionSyncBakeSelectorContract;
import dev.turboism.mapping.verification.selector.EditorMotionSyncReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorMotionSyncWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorTemporaryMotionSyncReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorTemporaryMotionSyncWriteSelectorContract;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.AnimationTrackMotionSyncState;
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
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.test.Stubs;
import dev.turboism.testkit.RecordingHostSnapshotSource;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies track-level temporary MotionSync state projection, single-Undo writes with rollback,
 * event-driven non-dialog async track baking (for both {@code LIVE2D_MODEL} and {@code MOC3}),
 * and {@code PermissionCheckedAnimationTrack} permission enforcement.
 */
final class AnimationTrackTemporaryMotionSyncTest {

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() {
        AnimationBakingBridge.resetForTesting();
        FakeTempMotionSyncHost.reset();
    }

    @AfterEach
    void tearDown() {
        AnimationBakingBridge.resetForTesting();
        FakeTempMotionSyncHost.reset();
    }

    @Test
    void readsProjectStateForLive2dAndMoc3TracksAndEmptyForNonModelTracks() {
        final FakeTempMotionSyncHost host = new FakeTempMotionSyncHost();
        final VerifiedMemberResolver resolver = host.resolver();
        final EditorTimelineAccessCore core = core(resolver, host);

        final AnimationTrack live2dTrack =
                projectedTrack(core, host, host.live2dTrack, AnimationTrackKind.LIVE2D_MODEL);
        final AnimationTrack moc3Track = projectedTrack(core, host, host.moc3Track, AnimationTrackKind.MOC3);
        final AnimationTrack audioTrack = projectedTrack(core, host, host.audioTrack, AnimationTrackKind.SOUND);

        final Optional<AnimationTrackMotionSyncState> live2dState = live2dTrack.motionSyncState();
        assertTrue(live2dState.isPresent());
        assertFalse(live2dState.get().temporary());
        assertEquals(
                "ModelDefault",
                live2dState.get().accessibleSetting().orElseThrow().id());
        assertEquals(1, live2dState.get().referredSettings().size());
        assertTrue(live2dState.get().temporarySettings().isEmpty());

        final Optional<AnimationTrackMotionSyncState> moc3State = moc3Track.motionSyncState();
        assertTrue(moc3State.isPresent());
        assertFalse(moc3State.get().temporary());
        assertTrue(moc3State.get().accessibleSetting().isEmpty());

        assertTrue(audioTrack.motionSyncState().isEmpty());
    }

    @Test
    void nonModelTracksFailFastWithIllegalArgumentExceptionWithoutMutatingHost() {
        final FakeTempMotionSyncHost host = new FakeTempMotionSyncHost();
        final VerifiedMemberResolver resolver = host.resolver();
        final EditorTimelineAccessCore core = core(resolver, host);
        final AnimationTrack audioTrack = projectedTrack(core, host, host.audioTrack, AnimationTrackKind.SOUND);
        final MotionSyncSettings.Setting override = sampleSetting("TempOverride", "ParamMouthOpenY");

        assertThrows(
                IllegalArgumentException.class, () -> audioTrack.loadTemporaryMotionSyncSettings(List.of(override)));
        assertThrows(IllegalArgumentException.class, () -> audioTrack.selectMotionSyncSetting("TempOverride"));
        assertThrows(IllegalArgumentException.class, audioTrack::clearTemporaryMotionSyncSettings);
        assertThrows(
                IllegalArgumentException.class,
                () -> audioTrack.bakeMotionSyncAsync(
                        tempDir.resolve("voice.wav"), 30.0, 0, MotionSyncSettings.BakeOptions.defaults()));
        assertTrue(host.events.isEmpty(), "Non-model track calls must fail fast before touching host: " + host.events);
    }

    @Test
    void loadSelectClearRunInSingleUndoEnvelopeAndSupportUndoRollback() {
        final FakeTempMotionSyncHost host = new FakeTempMotionSyncHost();
        final VerifiedMemberResolver resolver = host.resolver();
        final EditorTimelineAccessCore core = core(resolver, host);
        final AnimationTrack moc3Track = projectedTrack(core, host, host.moc3Track, AnimationTrackKind.MOC3);

        final MotionSyncSettings.Setting tempA = sampleSetting("TempA", "ParamMouthOpenY");
        final MotionSyncSettings.Setting tempB = sampleSetting("TempB", "ParamMouthForm");

        // 1. Load temporary settings
        final AnimationTrackMotionSyncState afterLoad =
                moc3Track.loadTemporaryMotionSyncSettings(List.of(tempA, tempB));
        assertTrue(afterLoad.temporary());
        assertEquals("TempA", afterLoad.accessibleSetting().orElseThrow().id());
        assertEquals(
                List.of("TempA", "TempB"),
                afterLoad.referredSettings().stream()
                        .map(MotionSyncSettings.Setting::id)
                        .toList());
        assertEquals(
                List.of("TempA", "TempB"),
                afterLoad.temporarySettings().stream()
                        .map(MotionSyncSettings.Setting::id)
                        .toList());
        assertEquals(1, host.editMode.committedEdits.size());
        assertEquals(
                0,
                host.modelSettingsMutatedCount.get(),
                "Track temporary writes must never mutate .cmo3 model settings");
        assertTrue(host.events.contains("tempoInfoListUndo"));
        assertTrue(host.events.contains("updateProject"));
        assertTrue(host.events.contains("repaint:true"));
        assertTrue(host.events.contains("updateModified"));
        assertTrue(host.events.contains("end:false"));

        // 2. Select active target setting
        final String selectedId = moc3Track.selectMotionSyncSetting("TempB");
        assertEquals("TempB", selectedId);
        assertEquals(
                "TempB",
                moc3Track
                        .motionSyncState()
                        .orElseThrow()
                        .accessibleSetting()
                        .orElseThrow()
                        .id());
        assertEquals(2, host.editMode.committedEdits.size());

        // Invalid setting ID fails fast with IllegalArgumentException
        assertThrows(IllegalArgumentException.class, () -> moc3Track.selectMotionSyncSetting("NonExistent"));
        assertEquals(2, host.editMode.committedEdits.size());

        // 3. Clear temporary settings
        final AnimationTrackMotionSyncState afterClear = moc3Track.clearTemporaryMotionSyncSettings();
        assertFalse(afterClear.temporary());
        assertTrue(afterClear.temporarySettings().isEmpty());
        assertEquals(3, host.editMode.committedEdits.size());

        // 4. Undo the clear -> restores temporary settings & TempB active
        host.editMode.committedEdits.get(2).undo();
        final AnimationTrackMotionSyncState afterUndoClear =
                moc3Track.motionSyncState().orElseThrow();
        assertTrue(afterUndoClear.temporary());
        assertEquals("TempB", afterUndoClear.accessibleSetting().orElseThrow().id());

        // 5. Undo the select -> restores TempA active
        host.editMode.committedEdits.get(1).undo();
        assertEquals(
                "TempA",
                moc3Track
                        .motionSyncState()
                        .orElseThrow()
                        .accessibleSetting()
                        .orElseThrow()
                        .id());

        // 6. Undo the load -> restores clean non-temporary state
        host.editMode.committedEdits.get(0).undo();
        assertFalse(moc3Track.motionSyncState().orElseThrow().temporary());
    }

    @Test
    void failedTemporaryWriteRollsBackGroupUndoBeforeAbortingEditMode() {
        final FakeTempMotionSyncHost host = new FakeTempMotionSyncHost();
        host.tempMap.failNextLoad = true;
        final VerifiedMemberResolver resolver = host.resolver();
        final EditorTimelineAccessCore core = core(resolver, host);
        final AnimationTrack moc3Track = projectedTrack(core, host, host.moc3Track, AnimationTrackKind.MOC3);

        assertThrows(
                RuntimeException.class,
                () -> moc3Track.loadTemporaryMotionSyncSettings(List.of(sampleSetting("Broken", "ParamMouthOpenY"))));

        final int rollbackIdx = host.events.indexOf("groupUndo.undo");
        final int abortIdx = host.events.indexOf("end:true");
        assertTrue(
                rollbackIdx >= 0 && abortIdx > rollbackIdx,
                "Expected groupUndo.undo before end:true, got: " + host.events);
        assertFalse(host.events.contains("updateModified"));
        assertFalse(moc3Track.motionSyncState().orElseThrow().temporary());
    }

    @Test
    void asyncTrackBakeRunsOffEdtAndCommitsKeyframesOnEdtWithoutMutatingModelSettings() throws Exception {
        final Path wav = Files.write(tempDir.resolve("dialogue.wav"), new byte[] {1, 2, 3, 4});
        final FakeTempMotionSyncHost host = new FakeTempMotionSyncHost();
        final VerifiedMemberResolver resolver = host.resolver();
        final EditorTimelineAccessCore core = core(resolver, host);

        final AnimationTrack moc3Track = projectedTrack(core, host, host.moc3Track, AnimationTrackKind.MOC3);
        moc3Track.loadTemporaryMotionSyncSettings(List.of(sampleSetting("Moc3Temp", "ParamMouthOpenY")));

        final AtomicReference<Map<ParameterId, Map<Integer, Double>>> committedKeyframes = new AtomicReference<>();
        final AtomicBoolean committedOnEdt = new AtomicBoolean(false);
        final AnimationTrack recordingTrack = new RecordingCommitTrack(moc3Track, (kf, dur) -> {
            committedOnEdt.set(SwingUtilities.isEventDispatchThread());
            committedKeyframes.set(kf);
            return kf.values().stream().mapToInt(Map::size).sum();
        });

        final ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            final CompletableFuture<MotionSyncSettings.BakeResult> future = NativeMotionSyncBridge.bakeTrackAsync(
                    resolver,
                    (id, m) -> {},
                    "model-1",
                    host.model,
                    host.sceneSource,
                    host.moc3Track,
                    recordingTrack,
                    wav,
                    30.0,
                    5,
                    MotionSyncSettings.BakeOptions.defaults(),
                    worker);

            final MotionSyncSettings.BakeResult result = future.get(10, TimeUnit.SECONDS);
            assertEquals("Moc3Temp", result.settingId());
            assertEquals(30.0, result.framesPerSecond());
            assertEquals(5, result.startFrame());
            assertEquals(8, result.frameCount());
            assertTrue(result.keyframesWritten() > 0);
            assertTrue(committedOnEdt.get(), "Bake commit must execute on Swing EDT via invokeLater");
            assertNotNull(committedKeyframes.get());
            assertTrue(committedKeyframes.get().containsKey(new ParameterId("ParamMouthOpenY")));
            assertEquals(0, FakeTempMotionSyncHost.analyzeOnEdtCount.get());
            assertEquals(0, FakeTempMotionSyncHost.resampleOnEdtCount.get());
            assertEquals(0, FakeTempMotionSyncHost.stepOnEdtCount.get());
            assertEquals(0, host.modelSettingsMutatedCount.get());
        } finally {
            worker.shutdownNow();
        }
    }

    @Test
    void asyncTrackBakeHonorsCancellationBeforeCommit() throws Exception {
        final Path wav = Files.write(tempDir.resolve("cancel.wav"), new byte[] {1, 2, 3, 4});
        final FakeTempMotionSyncHost host = new FakeTempMotionSyncHost();
        final VerifiedMemberResolver resolver = host.resolver();
        final EditorTimelineAccessCore core = core(resolver, host);

        final AnimationTrack live2dTrack =
                projectedTrack(core, host, host.live2dTrack, AnimationTrackKind.LIVE2D_MODEL);
        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        FakeTempMotionSyncHost.analyzeLatch = started;
        FakeTempMotionSyncHost.analyzeRelease = release;

        final AtomicInteger commitCount = new AtomicInteger();
        final AnimationTrack recordingTrack = new RecordingCommitTrack(live2dTrack, (kf, dur) -> {
            commitCount.incrementAndGet();
            return 0;
        });

        final ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            final CompletableFuture<MotionSyncSettings.BakeResult> future = NativeMotionSyncBridge.bakeTrackAsync(
                    resolver,
                    (id, m) -> {},
                    "model-1",
                    host.model,
                    host.sceneSource,
                    host.live2dTrack,
                    recordingTrack,
                    wav,
                    30.0,
                    0,
                    MotionSyncSettings.BakeOptions.defaults(),
                    worker);

            assertTrue(started.await(5, TimeUnit.SECONDS));
            assertTrue(future.cancel(true));
            release.countDown();
            worker.shutdown();
            assertTrue(worker.awaitTermination(5, TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(() -> {});
            assertEquals(0, commitCount.get());
        } finally {
            release.countDown();
            worker.shutdownNow();
        }
    }

    @Test
    void permissionCheckedAnimationTrackEnforcesReadWriteAndFileReadPermissions() {
        final FakeTempMotionSyncHost host = new FakeTempMotionSyncHost();
        final VerifiedMemberResolver resolver = host.resolver();
        final EditorTimelineAccessCore core = core(resolver, host);
        final AnimationTrack live2dTrack =
                projectedTrack(core, host, host.live2dTrack, AnimationTrackKind.LIVE2D_MODEL);
        final MotionSyncSettings.Setting override = sampleSetting("PermTest", "ParamMouthOpenY");
        final Path wav = tempDir.resolve("perm.wav");
        final UserFileHandle handle = fakeReadHandle("grant-1", "perm.wav");

        // Read-only -> read allowed, writes denied
        final AnimationTrack readOnlyTrack =
                wrapWithPermissions(live2dTrack, List.of(grant(PermissionIds.TURBOISM_CUBISM_MODEL_READ)));
        assertTrue(readOnlyTrack.motionSyncState().isPresent());
        assertThrows(
                CubismPermissionException.class,
                () -> readOnlyTrack.loadTemporaryMotionSyncSettings(List.of(override)));
        assertThrows(CubismPermissionException.class, () -> readOnlyTrack.selectMotionSyncSetting("ModelDefault"));
        assertThrows(CubismPermissionException.class, readOnlyTrack::clearTemporaryMotionSyncSettings);
        assertThrows(
                CubismPermissionException.class,
                () -> readOnlyTrack.bakeMotionSyncAsync(wav, 30.0, 0, MotionSyncSettings.BakeOptions.defaults()));
        assertThrows(
                CubismPermissionException.class,
                () -> readOnlyTrack.bakeMotionSyncAsync(handle, 30.0, 0, MotionSyncSettings.BakeOptions.defaults()));

        // MODEL_READ + MODEL_WRITE (without FILE_READ) -> temporary writes allowed, UserFileHandle bake denied
        final AnimationTrack writeTrack = wrapWithPermissions(
                live2dTrack,
                List.of(
                        grant(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                        grant(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE)));
        final AnimationTrackMotionSyncState loaded = writeTrack.loadTemporaryMotionSyncSettings(List.of(override));
        assertTrue(loaded.temporary());
        assertThrows(
                CubismPermissionException.class,
                () -> writeTrack.bakeMotionSyncAsync(handle, 30.0, 0, MotionSyncSettings.BakeOptions.defaults()));

        // No permissions -> model access denied before track can even be read
        assertThrows(CubismPermissionException.class, () -> wrapWithPermissions(live2dTrack, List.of()));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static PluginPermission grant(final String permissionId) {
        return Stubs.permission(permissionId, "plugin", "test");
    }

    private static UserFileHandle fakeReadHandle(final String id, final String displayName) {
        return new UserFileHandle() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String displayName() {
                return displayName;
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
    }

    private static EditorTimelineAccessCore core(
            final VerifiedMemberResolver resolver, final FakeTempMotionSyncHost host) {
        return new EditorTimelineAccessCore(resolver, (id, m) -> {}, "model-1", host.model, null);
    }

    private static AnimationTrack projectedTrack(
            final EditorTimelineAccessCore core,
            final FakeTempMotionSyncHost host,
            final FakeTempMotionSyncHost.FakeTrackSource trackSource,
            final AnimationTrackKind kind) {
        return new EditorTimelineProjections.ProjectedTrack(
                core,
                null,
                trackSource,
                host.sceneSource,
                host.fileContent,
                trackSource.guid.id,
                trackSource.name,
                kind,
                0,
                60,
                List.of(),
                true,
                true,
                false,
                false,
                List.of(),
                List.of(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Map.of());
    }

    private static AnimationTrack wrapWithPermissions(final AnimationTrack track, final List<PluginPermission> grants) {
        final AnimationScene scene = new AnimationScene() {
            @Override
            public String name() {
                return "Scene1";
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
                return 60;
            }

            @Override
            public double framesPerSecond() {
                return 30.0;
            }

            @Override
            public int width() {
                return 1280;
            }

            @Override
            public int height() {
                return 720;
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
                return 60;
            }

            @Override
            public List<AnimationTrack> tracks() {
                return List.of(track);
            }
        };
        final AnimationDocument doc = new AnimationDocument() {
            @Override
            public String animationName() {
                return "AnimDoc";
            }

            @Override
            public int sceneCount() {
                return 1;
            }

            @Override
            public Optional<String> currentSceneName() {
                return Optional.of("Scene1");
            }

            @Override
            public List<String> sceneNames() {
                return List.of("Scene1");
            }

            @Override
            public List<AnimationScene> scenes() {
                return List.of(scene);
            }
        };
        final CubismModel stubModel = new CubismModel() {
            @Override
            public ModelId id() {
                return new ModelId("model-1");
            }

            @Override
            public String name() {
                return "Model1";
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
            public Deformers deformers() {
                throw new UnsupportedOperationException();
            }

            @Override
            public Drawables drawables() {
                throw new UnsupportedOperationException();
            }

            @Override
            public Glues glues() {
                throw new UnsupportedOperationException();
            }

            @Override
            public void update() {}

            @Override
            public List<AnimationDocument> animationDocuments() {
                return List.of(doc);
            }
        };
        final CubismFacadeImpl facade = CubismFacadeImpl.builder(
                        RecordingHostSnapshotSource.empty(),
                        new CubismPermissionGate(
                                "test.plugin",
                                grants,
                                ignored -> {},
                                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC)))
                .modelAccess((CubismModelAccess) () -> stubModel)
                .parameterLifecycle(new ParameterLifecycleCoordinator())
                .partLifecycle(new PartLifecycleCoordinator())
                .textureAtlasLayouts(new TextureAtlasLayoutCoordinator())
                .editorObjectLifecycle(new EditorObjectLifecycleCoordinator())
                .activeScope(() -> true)
                .build();
        return facade.model()
                .active()
                .animationDocuments()
                .get(0)
                .scenes()
                .get(0)
                .tracks()
                .get(0);
    }

    private static MotionSyncSettings.Setting sampleSetting(final String id, final String paramId) {
        final ParameterId pid = new ParameterId(paramId);
        return new MotionSyncSettings.Setting(
                id,
                "Label " + id,
                true,
                new MotionSyncSettings.PostProcessing(50f, 2, 44100f),
                new MotionSyncSettings.Mapping(
                        MotionSyncSettings.SyncType.CRI,
                        MotionSyncSettings.UseCaseType.MOUTH,
                        List.of(new MotionSyncSettings.CubismParameter(pid, "Mouth", 0f, 1f, 0.5f, 1)),
                        List.of(),
                        Map.of()));
    }

    // ------------------------------------------------------------------
    // Recording Track Wrapper
    // ------------------------------------------------------------------

    @FunctionalInterface
    private interface KeyframeCommitter {
        int commit(Map<ParameterId, Map<Integer, Double>> keyframes, OptionalInt durationFrames);
    }

    private static final class RecordingCommitTrack implements AnimationTrack {
        private final AnimationTrack delegate;
        private final KeyframeCommitter committer;

        RecordingCommitTrack(final AnimationTrack delegate, final KeyframeCommitter committer) {
            this.delegate = delegate;
            this.committer = committer;
        }

        @Override
        public String guid() {
            return delegate.guid();
        }

        @Override
        public String name() {
            return delegate.name();
        }

        @Override
        public AnimationTrackKind kind() {
            return delegate.kind();
        }

        @Override
        public int startFrame() {
            return delegate.startFrame();
        }

        @Override
        public int durationFrames() {
            return delegate.durationFrames();
        }

        @Override
        public List<Integer> keyframeFrames() {
            return delegate.keyframeFrames();
        }

        @Override
        public boolean visible() {
            return delegate.visible();
        }

        @Override
        public boolean editable() {
            return delegate.editable();
        }

        @Override
        public boolean muted() {
            return delegate.muted();
        }

        @Override
        public boolean repeat() {
            return delegate.repeat();
        }

        @Override
        public List<AnimationTrack> children() {
            return delegate.children();
        }

        @Override
        public List<AnimationAttribute> attributes() {
            return delegate.attributes();
        }

        @Override
        public Optional<String> linkedModelGuid() {
            return delegate.linkedModelGuid();
        }

        @Override
        public Optional<String> linkedSceneGuid() {
            return delegate.linkedSceneGuid();
        }

        @Override
        public int setParameterKeyframes(
                final Map<ParameterId, Map<Integer, Double>> parameterKeyframes, final OptionalInt durationFrames) {
            return committer.commit(parameterKeyframes, durationFrames);
        }
    }

    // ------------------------------------------------------------------
    // Fake Host Objects
    // ------------------------------------------------------------------

    private static final class FakeTempMotionSyncHost {
        static final AtomicInteger analyzeOnEdtCount = new AtomicInteger();
        static final AtomicInteger resampleOnEdtCount = new AtomicInteger();
        static final AtomicInteger stepOnEdtCount = new AtomicInteger();
        static volatile CountDownLatch analyzeLatch;
        static volatile CountDownLatch analyzeRelease;

        static void reset() {
            analyzeOnEdtCount.set(0);
            resampleOnEdtCount.set(0);
            stepOnEdtCount.set(0);
            analyzeLatch = null;
            analyzeRelease = null;
        }

        final List<String> events = new ArrayList<>();
        final AtomicInteger modelSettingsMutatedCount = new AtomicInteger();
        final Object model = new Object();
        final FakeEditMode editMode = new FakeEditMode(events);
        final FakeCompletePack completePack = new FakeCompletePack(events);
        final FakeSceneDocument sceneDoc = new FakeSceneDocument(editMode, completePack, events);
        final FakeTempMap tempMap = new FakeTempMap();
        final FakeSceneSource sceneSource = new FakeSceneSource(tempMap);
        final FakeFileContent fileContent = new FakeFileContent(sceneDoc);
        final FakeTrackSource live2dTrack = new FakeTrackSource("live2d-guid", "Live2DTrack");
        final FakeTrackSource moc3Track = new FakeTrackSource("moc3-guid", "Moc3Track");
        final FakeTrackSource audioTrack = new FakeTrackSource("audio-guid", "AudioTrack");

        FakeTempMotionSyncHost() {
            sceneDoc.sceneSource = sceneSource;
            final FakeSettingSource modelDefault = FakeSettingSource.from("ModelDefault", "ParamMouthOpenY");
            tempMap.modelReferred.put("live2d-guid", new ArrayList<>(List.of(modelDefault)));
            tempMap.activeTargetId.put("live2d-guid", "ModelDefault");
        }

        VerifiedMemberResolver resolver() {
            final List<StaticSelector> selectors = new ArrayList<>();
            // Timeline edit / undo selectors
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.animation-file-content.class", internal(FakeFileContent.class)));
            selectors.add(method(
                    "cubism.editor-model.animation-file-content.scene-docs",
                    FakeFileContent.class,
                    "getSceneDocs",
                    "()Ljava/util/List;"));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.scene-document.class", internal(FakeSceneDocument.class)));
            selectors.add(method(
                    "cubism.editor-model.scene-document.scene-source",
                    FakeSceneDocument.class,
                    "getSceneSource",
                    "()Ljava/lang/Object;"));
            selectors.add(method(
                    "cubism.editor-model.scene-document.current-edit-mode",
                    FakeSceneDocument.class,
                    "getCurrentEditMode",
                    "()Ljava/lang/Object;"));
            selectors.add(method(
                    "cubism.editor-model.scene-document.complete-pack",
                    FakeSceneDocument.class,
                    "getCompletePack",
                    "()Ljava/lang/Object;"));
            selectors.add(method(
                    "cubism.editor-model.scene-document.update-modified",
                    FakeSceneDocument.class,
                    "updateModified",
                    "()V"));
            selectors.add(method(
                    "cubism.editor-model.edit-mode-base.begin",
                    FakeEditMode.class,
                    "begin",
                    "(Ljava/lang/String;)Ljava/lang/Object;"));
            selectors.add(method(
                    "cubism.editor-model.edit-mode-base.end",
                    FakeEditMode.class,
                    "end",
                    "(Ljava/lang/Boolean;Ljava/lang/Object;)V"));
            selectors.add(StaticSelector.constructor(
                    "cubism.editor-model.simple-undo.create",
                    internal(FakeSimpleUndo.class),
                    "(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(method(
                    "cubism.editor-model.undo.add",
                    FakeGroupUndo.class,
                    "add",
                    "(Ljava/lang/Object;Ljava/lang/Boolean;)Ljava/lang/Boolean;"));
            selectors.add(method(
                    "cubism.editor-model.undo.add-listener",
                    FakeGroupUndo.class,
                    "addListener",
                    "(Ljava/lang/Object;)Ljava/lang/Boolean;"));
            selectors.add(method("cubism.editor-model.undo.group-undo", FakeGroupUndo.class, "undo", "()V"));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.undo-listener.class", internal(FakeUndoListener.class)));
            selectors.add(method(
                    "cubism.editor-model.complete-pack.update-project",
                    FakeCompletePack.class,
                    "updateProject",
                    "()V"));
            selectors.add(method(
                    "cubism.editor-model.complete-pack.repaint-canvas",
                    FakeCompletePack.class,
                    "repaintCanvas",
                    "(Ljava/lang/Boolean;)V"));
            selectors.add(method(
                    "cubism.editor-model.track-source.guid", FakeTrackSource.class, "getGuid", "()Ljava/lang/Object;"));

            // Temporary MotionSync selectors
            selectors.add(method(
                    "cubism.editor-model.scene-source.temporary-motion-sync-setting-map",
                    FakeSceneSource.class,
                    "getTemporaryMotionSyncSettingMap",
                    "()Ljava/lang/Object;"));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.temp-motion-sync-map.class", internal(FakeTempMap.class)));
            selectors.add(method(
                    "cubism.editor-model.temp-motion-sync-map.accessible-source",
                    FakeTempMap.class,
                    "getAccessibleSource",
                    "(Ljava/lang/Object;)Ljava/lang/Object;"));
            selectors.add(method(
                    "cubism.editor-model.temp-motion-sync-map.referred-sources",
                    FakeTempMap.class,
                    "getReferredSources",
                    "(Ljava/lang/Object;)Ljava/util/List;"));
            selectors.add(method(
                    "cubism.editor-model.temp-motion-sync-map.current-temporary-setting",
                    FakeTempMap.class,
                    "getCurrentTemporarySetting",
                    "(Ljava/lang/Object;)Ljava/lang/Object;"));
            selectors.add(method(
                    "cubism.editor-model.temp-motion-sync-map.is-temporary",
                    FakeTempMap.class,
                    "isTemporary",
                    "(Ljava/lang/Object;)Z"));
            selectors.add(method(
                    "cubism.editor-model.temp-motion-sync-map.load-sources",
                    FakeTempMap.class,
                    "loadSourcesToTemporarySetting",
                    "(Ljava/lang/Object;Ljava/util/List;)V"));
            selectors.add(method(
                    "cubism.editor-model.temp-motion-sync-map.reset-source-list-and-update-target-id",
                    FakeTempMap.class,
                    "resetSourceListAndUpdateTargetId",
                    "(Ljava/lang/Object;Ljava/lang/Object;Ljava/util/List;)Ljava/lang/String;"));
            selectors.add(method(
                    "cubism.editor-model.temp-motion-sync-map.remove-all-temporary-sources",
                    FakeTempMap.class,
                    "removeAllTemporarySources",
                    "()V"));
            selectors.add(method(
                    "cubism.editor-model.temp-motion-sync-map.tempo-info-list-undo",
                    FakeTempMap.class,
                    "getTempoInfoListUndo",
                    "()Ljava/lang/Object;"));

            // MotionSync read/write selectors (matching NativeMotionSyncBridge)
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.motion-sync-set.class", internal(FakeSettingSet.class)));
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

            // Bake selectors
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

            // Add placeholder aliases for unused required aliases so authorizesFeature passes
            for (final java.util.Collection<String> aliasGroup : List.of(
                    EditorAnimationTimelineEditSelectorContract.WRITE_REQUIRED_ALIASES,
                    EditorMotionSyncReadSelectorContract.REQUIRED_ALIASES,
                    EditorMotionSyncWriteSelectorContract.REQUIRED_ALIASES,
                    EditorMotionSyncBakeSelectorContract.REQUIRED_ALIASES,
                    EditorTemporaryMotionSyncReadSelectorContract.REQUIRED_ALIASES,
                    EditorTemporaryMotionSyncWriteSelectorContract.REQUIRED_ALIASES)) {
                for (final String alias : aliasGroup) {
                    if (selectors.stream().noneMatch(s -> s.alias().equals(alias))) {
                        selectors.add(StaticSelector.classSelector(alias, internal(Object.class)));
                    }
                }
            }

            return TestVerifiedResolvers.create(
                    "5.3.05",
                    EditorTemporaryMotionSyncWriteSelectorContract.ADAPTER_SLICE_ID,
                    Set.of(
                            EditorAnimationTimelineEditSelectorContract.WRITE_CAPABILITY_ID,
                            EditorMotionSyncReadSelectorContract.CAPABILITY_ID,
                            EditorMotionSyncWriteSelectorContract.CAPABILITY_ID,
                            EditorMotionSyncBakeSelectorContract.CAPABILITY_ID,
                            EditorTemporaryMotionSyncReadSelectorContract.CAPABILITY_ID,
                            EditorTemporaryMotionSyncWriteSelectorContract.CAPABILITY_ID),
                    selectors,
                    FakeTempMotionSyncHost.class.getClassLoader());
        }

        public interface FakeUndoListener {
            void onUndo(Object arg);
        }

        public static final class FakeTrackGuid {
            final String id;

            FakeTrackGuid(final String id) {
                this.id = id;
            }
        }

        public static final class FakeTrackSource {
            final FakeTrackGuid guid;
            final String name;

            FakeTrackSource(final String id, final String name) {
                this.guid = new FakeTrackGuid(id);
                this.name = name;
            }

            public Object getGuid() {
                return guid;
            }
        }

        public static final class FakeFileContent {
            final FakeSceneDocument sceneDoc;

            FakeFileContent(final FakeSceneDocument sceneDoc) {
                this.sceneDoc = sceneDoc;
            }

            public List<Object> getSceneDocs() {
                return List.of(sceneDoc);
            }
        }

        public static final class FakeSceneDocument {
            final FakeEditMode editMode;
            final FakeCompletePack completePack;
            final List<String> events;
            FakeSceneSource sceneSource;

            FakeSceneDocument(
                    final FakeEditMode editMode, final FakeCompletePack completePack, final List<String> events) {
                this.editMode = editMode;
                this.completePack = completePack;
                this.events = events;
            }

            public Object getSceneSource() {
                return sceneSource;
            }

            public Object getCurrentEditMode() {
                return editMode;
            }

            public Object getCompletePack() {
                return completePack;
            }

            public void updateModified() {
                events.add("updateModified");
            }
        }

        public static final class FakeCompletePack {
            final List<String> events;

            FakeCompletePack(final List<String> events) {
                this.events = events;
            }

            public void updateProject() {
                events.add("updateProject");
            }

            public void repaintCanvas(final Boolean immediate) {
                events.add("repaint:" + immediate);
            }
        }

        public static final class FakeEditMode {
            final List<String> events;
            final List<FakeGroupUndo> committedEdits = new ArrayList<>();
            FakeGroupUndo active;

            FakeEditMode(final List<String> events) {
                this.events = events;
            }

            public Object begin(final String label) {
                events.add("begin:" + label);
                active = new FakeGroupUndo(events);
                return active;
            }

            public void end(final Boolean abort, final Object ignored) {
                events.add("end:" + abort);
                if (!Boolean.TRUE.equals(abort) && active != null) {
                    committedEdits.add(active);
                }
                active = null;
            }
        }

        public interface FakeUndoable {
            void undo();
        }

        public static final class FakeGroupUndo {
            final List<String> events;
            final List<FakeUndoable> children = new ArrayList<>();

            FakeGroupUndo(final List<String> events) {
                this.events = events;
            }

            public Boolean add(final Object entry, final Boolean merge) {
                events.add("undo.add");
                if (entry instanceof FakeUndoable u) {
                    children.add(u);
                }
                return Boolean.TRUE;
            }

            public Boolean addListener(final Object listener) {
                events.add("undo.addListener");
                return Boolean.TRUE;
            }

            public void undo() {
                events.add("groupUndo.undo");
                for (int i = children.size() - 1; i >= 0; i--) {
                    children.get(i).undo();
                }
            }
        }

        public static final class FakeSimpleUndo implements FakeUndoable {
            final Runnable undoAction;

            public FakeSimpleUndo(final String label, final Object target, final Object ignored) {
                if (target instanceof FakeTempMap map) {
                    final Map<String, List<FakeSettingSource>> tempCopy = map.snapshotTemp();
                    final Map<String, String> activeCopy = new HashMap<>(map.activeTargetId);
                    this.undoAction = () -> map.restoreSnapshot(tempCopy, activeCopy);
                } else if (target instanceof FakeSettingSet set) {
                    final List<FakeSettingSource> copy = new ArrayList<>(set.sources);
                    this.undoAction = () -> {
                        set.sources.clear();
                        set.sources.addAll(copy);
                    };
                } else {
                    this.undoAction = () -> {};
                }
            }

            @Override
            public void undo() {
                undoAction.run();
            }
        }

        public static final class FakeSceneSource {
            final FakeTempMap tempMap;

            FakeSceneSource(final FakeTempMap tempMap) {
                this.tempMap = tempMap;
            }

            public Object getTemporaryMotionSyncSettingMap() {
                return tempMap;
            }
        }

        public static final class FakeSettingSet {
            final List<FakeSettingSource> sources;

            FakeSettingSet(final List<FakeSettingSource> sources) {
                this.sources = new ArrayList<>(sources);
            }

            public List<FakeSettingSource> sources() {
                return sources;
            }
        }

        public final class FakeTempMap {
            final Map<String, List<FakeSettingSource>> modelReferred = new HashMap<>();
            final Map<String, FakeSettingSet> tempSets = new HashMap<>();
            final Map<String, String> activeTargetId = new HashMap<>();
            boolean failNextLoad;

            Map<String, List<FakeSettingSource>> snapshotTemp() {
                final Map<String, List<FakeSettingSource>> out = new HashMap<>();
                for (final var e : tempSets.entrySet()) {
                    out.put(e.getKey(), new ArrayList<>(e.getValue().sources));
                }
                return out;
            }

            void restoreSnapshot(
                    final Map<String, List<FakeSettingSource>> tempCopy, final Map<String, String> activeCopy) {
                tempSets.clear();
                for (final var e : tempCopy.entrySet()) {
                    tempSets.put(e.getKey(), new FakeSettingSet(e.getValue()));
                }
                activeTargetId.clear();
                activeTargetId.putAll(activeCopy);
            }

            public Object getAccessibleSource(final Object guidObj) {
                final String id = ((FakeTrackGuid) guidObj).id;
                final List<FakeSettingSource> list = referredFor(id);
                if (list.isEmpty()) {
                    return null;
                }
                final String target = activeTargetId.get(id);
                if (target != null) {
                    for (final FakeSettingSource src : list) {
                        if (target.equals(src.id.value())) {
                            return src;
                        }
                    }
                }
                return list.get(0);
            }

            public List<FakeSettingSource> getReferredSources(final Object guidObj) {
                return new ArrayList<>(referredFor(((FakeTrackGuid) guidObj).id));
            }

            public Object getCurrentTemporarySetting(final Object guidObj) {
                return tempSets.get(((FakeTrackGuid) guidObj).id);
            }

            public boolean isTemporary(final Object guidObj) {
                final FakeSettingSet set = tempSets.get(((FakeTrackGuid) guidObj).id);
                return set != null && !set.sources.isEmpty();
            }

            @SuppressWarnings("unchecked")
            public void loadSourcesToTemporarySetting(final Object guidObj, final List<?> sources) {
                if (failNextLoad) {
                    failNextLoad = false;
                    final String id = ((FakeTrackGuid) guidObj).id;
                    tempSets.put(id, new FakeSettingSet((List<FakeSettingSource>) sources));
                    throw new IllegalStateException("Simulated host failure during temporary load");
                }
                final String id = ((FakeTrackGuid) guidObj).id;
                final List<FakeSettingSource> typed = new ArrayList<>();
                for (final Object o : sources) {
                    typed.add((FakeSettingSource) o);
                }
                tempSets.put(id, new FakeSettingSet(typed));
                if (!typed.isEmpty()) {
                    activeTargetId.put(id, typed.get(0).id.value());
                }
            }

            public String resetSourceListAndUpdateTargetId(
                    final Object guidObj, final Object selectedObj, final List<?> referredList) {
                final String id = ((FakeTrackGuid) guidObj).id;
                final FakeSettingSource selected = (FakeSettingSource) selectedObj;
                activeTargetId.put(id, selected.id.value());
                return selected.id.value();
            }

            public void removeAllTemporarySources() {
                tempSets.clear();
                for (final String key : new ArrayList<>(activeTargetId.keySet())) {
                    final List<FakeSettingSource> fallback = modelReferred.get(key);
                    if (fallback != null && !fallback.isEmpty()) {
                        activeTargetId.put(key, fallback.get(0).id.value());
                    } else {
                        activeTargetId.remove(key);
                    }
                }
            }

            public Object getTempoInfoListUndo() {
                events.add("tempoInfoListUndo");
                final Map<String, List<FakeSettingSource>> tempCopy = snapshotTemp();
                final Map<String, String> activeCopy = new HashMap<>(activeTargetId);
                return (FakeUndoable) () -> restoreSnapshot(tempCopy, activeCopy);
            }

            private List<FakeSettingSource> referredFor(final String id) {
                final FakeSettingSet set = tempSets.get(id);
                if (set != null && !set.sources.isEmpty()) {
                    return set.sources;
                }
                return modelReferred.getOrDefault(id, List.of());
            }
        }

        public enum FakeSyncType {
            CRI
        }

        public enum FakeUseCase {
            MOUTH,
            COMMON
        }

        public static final class FakePostProc {
            float blend = 50f;
            int smooth = 2;
            float sampleRate = 44100f;

            public FakePostProc() {}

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

        public static final class FakeCubismParam {
            final String parameterId;
            final float min;
            final float max;
            final String name;
            final float damper;
            final int smooth;

            public FakeCubismParam(
                    final String parameterId,
                    final float min,
                    final float max,
                    final String name,
                    final float damper,
                    final int smooth) {
                this.parameterId = parameterId;
                this.min = min;
                this.max = max;
                this.name = name;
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
            final List<Object> cubismParams = new ArrayList<>();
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

            public void setUseCase(final FakeUseCase v) {
                this.useCase = v;
            }

            public List<Object> cubismParams() {
                return cubismParams;
            }

            public List<Object> audioParams() {
                return audioParams;
            }

            public Map<Object, Object> mappingMap() {
                return mappingMap;
            }
        }

        public static final class FakeSettingSource {
            final Id id;
            String name;
            final FakeMapping mapping;
            final FakePostProc postProc;

            public FakeSettingSource(final Id id, final FakeMapping mapping, final FakePostProc postProc) {
                this.id = id;
                this.name = id.value();
                this.mapping = mapping;
                this.postProc = postProc;
            }

            static FakeSettingSource from(final String id, final String paramId) {
                final FakeMapping mapping = new FakeMapping(FakeSyncType.CRI);
                mapping.cubismParams.add(new FakeCubismParam(paramId, 0f, 1f, "Mouth", 0.5f, 1));
                return new FakeSettingSource(new Id(id), mapping, new FakePostProc());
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

        public static final class FakeBakeSetting {
            public FakeBakeSetting() {}

            public void setMakingCurve(final boolean v) {}

            public void setAdjustLen(final boolean v) {}

            public void setLevelLimit(final float v) {}

            public void setMicInput(final boolean v) {}

            public void setEffectRatio(final float v) {}
        }

        public static final class FakeAnalyzer {
            final FakeSettingSource setting;

            public FakeAnalyzer(final FakeSettingSource setting) {
                this.setting = setting;
            }

            public float[][] analyze(final File file, final FakeBakeSetting bakeSetting, final double fps) {
                if (SwingUtilities.isEventDispatchThread()) {
                    analyzeOnEdtCount.incrementAndGet();
                }
                final CountDownLatch started = analyzeLatch;
                final CountDownLatch release = analyzeRelease;
                if (started != null) {
                    started.countDown();
                }
                if (release != null) {
                    try {
                        release.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
                return new float[8][4];
            }

            public Map<String, Float> initialParams() {
                final Map<String, Float> out = new LinkedHashMap<>();
                for (final Object p : setting.mapping.cubismParams) {
                    out.put(((FakeCubismParam) p).parameterId, 0f);
                }
                return out;
            }

            public Map<String, Float> stepFrame(
                    final float[] audioFrame,
                    final int frameIndex,
                    final Map<String, Float> prev,
                    final Map<String, Float> cur) {
                if (SwingUtilities.isEventDispatchThread()) {
                    stepOnEdtCount.incrementAndGet();
                }
                final Map<String, Float> out = new LinkedHashMap<>();
                for (final Object p : setting.mapping.cubismParams) {
                    out.put(((FakeCubismParam) p).parameterId, (frameIndex + 1) * 0.1f);
                }
                return out;
            }
        }

        public static final class FakeResampler {
            public static final FakeResampler INSTANCE = new FakeResampler();

            public float[][] resample(final float[][] data, final double sourceFps, final double targetFps) {
                if (SwingUtilities.isEventDispatchThread()) {
                    resampleOnEdtCount.incrementAndGet();
                }
                return data;
            }
        }
    }
}
