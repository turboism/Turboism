package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.command.EditorAnimatedGifExportOptions;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCreateSceneFromSoundsRequest;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorFileCommandRequest;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorPngSequenceExportOptions;
import dev.turboism.sdk.cubism.command.EditorVideoExportOptions;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.sdk.ui.UserFileRequest;
import dev.turboism.task.RuntimePluginTaskScheduler;
import dev.turboism.test.Stubs;
import dev.turboism.userfile.RuntimeUserFileAccessService;
import dev.turboism.userfile.UserFileGrantSource;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class RuntimeMediaExportAndCreateSceneFromSoundsTest {

    @TempDir
    Path tempDir;

    @Test
    void mediaExportCommandsRequireActiveWriteGrantAndRouteTypedOptions() throws Exception {
        final Path outMp4 = tempDir.resolve("scene.mp4");
        final Path outGif = tempDir.resolve("scene.gif");
        final Path outPng = tempDir.resolve("frame.png");
        final DisposableScope scope = new DisposableScope();
        final RuntimeScheduler scheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(1, 32, ignored -> {}, Clock.systemUTC()),
                ignored -> {});
        try {
            final List<ResolvedEditorFileCommand> executed = new ArrayList<>();
            final EditorCommandAdapter recordingAdapter = recordingAdapter(executed, new ArrayList<>());
            final CubismPermissionGate gate = new CubismPermissionGate(
                    "test.plugin",
                    List.of(
                            Stubs.permission(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, "plugin", "test"),
                            Stubs.permission(PermissionIds.TURBOISM_FILE_READ, "plugin", "test"),
                            Stubs.permission(PermissionIds.TURBOISM_FILE_WRITE, "plugin", "test"),
                            Stubs.permission(PermissionIds.TURBOISM_PROCESS, "plugin", "test")),
                    ignored -> {},
                    Clock.systemUTC());
            final CubismPermissionGate noProcessGate = new CubismPermissionGate(
                    "test.plugin",
                    List.of(
                            Stubs.permission(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, "plugin", "test"),
                            Stubs.permission(PermissionIds.TURBOISM_FILE_READ, "plugin", "test"),
                            Stubs.permission(PermissionIds.TURBOISM_FILE_WRITE, "plugin", "test")),
                    ignored -> {},
                    Clock.systemUTC());

            final RuntimeUserFileAccessService mp4Files = fileService(outMp4, scheduler, scope);
            final UserFileHandle mp4Write = requestGrant(mp4Files, "mp4", UserFileMode.WRITE);
            final RuntimeEditorCommandService deniedVideoService =
                    new RuntimeEditorCommandService(recordingAdapter, noProcessGate, mp4Files);
            assertEquals(
                    EditorCommandResult.Status.PERMISSION_DENIED,
                    deniedVideoService
                            .execute(new EditorFileCommandRequest(
                                    EditorFileCommand.EXPORT_VIDEO,
                                    mp4Write,
                                    EditorOverwritePolicy.REPLACE_EXISTING,
                                    Optional.of(EditorVideoExportOptions.defaults())))
                            .status());
            assertEquals(0, executed.size());

            final RuntimeEditorCommandService mp4Service =
                    new RuntimeEditorCommandService(recordingAdapter, gate, mp4Files);

            final EditorCommandResult videoResult = mp4Service.execute(new EditorFileCommandRequest(
                    EditorFileCommand.EXPORT_VIDEO,
                    mp4Write,
                    EditorOverwritePolicy.REPLACE_EXISTING,
                    Optional.of(EditorVideoExportOptions.defaults())));
            assertEquals(EditorCommandResult.Status.EXECUTED, videoResult.status());
            assertEquals(1, executed.size());
            assertEquals(EditorFileCommand.EXPORT_VIDEO, executed.get(0).command());
            assertTrue(executed.get(0).options().orElseThrow() instanceof EditorVideoExportOptions);

            // READ grant must be rejected for WRITE export command
            Files.writeString(outMp4, "existing");
            final UserFileHandle readGrant = requestGrant(mp4Files, "read", UserFileMode.READ);
            org.junit.jupiter.api.Assertions.assertThrows(
                    IllegalArgumentException.class,
                    () -> new EditorFileCommandRequest(
                            EditorFileCommand.EXPORT_VIDEO,
                            readGrant,
                            EditorOverwritePolicy.REPLACE_EXISTING,
                            Optional.of(EditorVideoExportOptions.defaults())));
            assertEquals(1, executed.size());

            final RuntimeUserFileAccessService gifFiles = fileService(outGif, scheduler, scope);
            final UserFileHandle gifWrite = requestGrant(gifFiles, "gif", UserFileMode.WRITE);
            final RuntimeEditorCommandService gifService =
                    new RuntimeEditorCommandService(recordingAdapter, gate, gifFiles);
            final EditorCommandResult gifResult = gifService.execute(new EditorFileCommandRequest(
                    EditorFileCommand.EXPORT_ANIMATED_GIF,
                    gifWrite,
                    EditorOverwritePolicy.REPLACE_EXISTING,
                    Optional.of(EditorAnimatedGifExportOptions.defaults())));
            assertEquals(EditorCommandResult.Status.EXECUTED, gifResult.status());
            assertEquals(EditorFileCommand.EXPORT_ANIMATED_GIF, executed.get(1).command());

            final RuntimeUserFileAccessService pngFiles = fileService(outPng, scheduler, scope);
            final UserFileHandle singlePngWrite = requestGrant(pngFiles, "png-single", UserFileMode.WRITE);
            org.junit.jupiter.api.Assertions.assertThrows(
                    IllegalArgumentException.class,
                    () -> new EditorFileCommandRequest(
                            EditorFileCommand.EXPORT_PNG_SEQUENCE,
                            singlePngWrite,
                            EditorOverwritePolicy.REPLACE_EXISTING,
                            Optional.of(EditorPngSequenceExportOptions.defaults())));
            final UserFileHandle pngWrite = pngFiles.requestBundleWrite(new UserFileRequest(
                            "png", "png", List.of(), UserFileMode.WRITE, UserFileLifetime.UNTIL_DISABLE))
                    .toCompletableFuture()
                    .get(2, TimeUnit.SECONDS)
                    .handle()
                    .orElseThrow();
            final RuntimeEditorCommandService pngService =
                    new RuntimeEditorCommandService(recordingAdapter, gate, pngFiles);
            final EditorCommandResult pngResult = pngService.execute(new EditorFileCommandRequest(
                    EditorFileCommand.EXPORT_PNG_SEQUENCE,
                    pngWrite,
                    EditorOverwritePolicy.REPLACE_EXISTING,
                    Optional.of(EditorPngSequenceExportOptions.defaults())));
            assertEquals(EditorCommandResult.Status.EXECUTED, pngResult.status());
            assertEquals(EditorFileCommand.EXPORT_PNG_SEQUENCE, executed.get(2).command());
            assertTrue(executed.get(2).bundleScoped());
        } finally {
            scope.close();
            if (!scheduler.isClosed()) {
                scheduler.shutdown();
            }
        }
    }

    @Test
    void createSceneFromSoundsResolvesReadGrantsAndRejectsRevokedHandles() throws Exception {
        final Path wav = tempDir.resolve("voice.wav");
        Files.writeString(wav, "RIFF");
        final DisposableScope scope = new DisposableScope();
        final RuntimeScheduler scheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(1, 32, ignored -> {}, Clock.systemUTC()),
                ignored -> {});
        try {
            final List<List<File>> soundCalls = new ArrayList<>();
            final EditorCommandAdapter recordingAdapter = recordingAdapter(new ArrayList<>(), soundCalls);
            final CubismPermissionGate gate = new CubismPermissionGate(
                    "test.plugin",
                    List.of(
                            Stubs.permission(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, "plugin", "test"),
                            Stubs.permission(PermissionIds.TURBOISM_FILE_READ, "plugin", "test")),
                    ignored -> {},
                    Clock.systemUTC());
            final RuntimeUserFileAccessService files = fileService(wav, scheduler, scope);
            final RuntimeEditorCommandService service = new RuntimeEditorCommandService(recordingAdapter, gate, files);

            final UserFileHandle readGrant = requestGrant(files, "voice", UserFileMode.READ);
            final EditorCreateSceneFromSoundsRequest request =
                    new EditorCreateSceneFromSoundsRequest(List.of(readGrant));
            final EditorCommandResult result = service.execute(request);
            assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
            assertEquals(1, soundCalls.size());
            assertEquals(List.of(wav.toRealPath().toFile()), soundCalls.get(0));

            readGrant.revoke();
            final EditorCommandResult revokedResult = service.execute(request);
            assertNotEquals(EditorCommandResult.Status.EXECUTED, revokedResult.status());
            assertEquals(1, soundCalls.size());
        } finally {
            scope.close();
            if (!scheduler.isClosed()) {
                scheduler.shutdown();
            }
        }
    }

    @Test
    void createSceneFromSoundsThroughVerifiedOperationsPassesLinkedSoundResourcesAndReusesRegisteredOnes()
            throws Exception {
        final Path wav = tempDir.resolve("dialogue.wav");
        Files.writeString(wav, "RIFF");
        final DisposableScope scope = new DisposableScope();
        final RuntimeScheduler scheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(1, 32, ignored -> {}, Clock.systemUTC()),
                ignored -> {});
        try {
            final VerifiedEditorFileCommandOperationsTest.FakeHost host =
                    new VerifiedEditorFileCommandOperationsTest.FakeHost();
            host.app.viewContext = host.sceneView;
            final VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");
            final EditorCommandAdapter verifiedAdapter = new EditorCommandAdapter() {
                @Override
                public Set<EditorCommand> available() {
                    return Set.of();
                }

                @Override
                public EditorCommandResult execute(final EditorCommand command) {
                    return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.id());
                }

                @Override
                public EditorCommandResult execute(final ResolvedEditorFileCommand command) {
                    return ops.execute(command);
                }

                @Override
                public EditorCommandResult execute(final EditorParameterizedRequest command) {
                    return ops.execute(command);
                }

                @Override
                public EditorCommandResult executeCreateSceneFromSounds(
                        final List<File> soundFiles, final Optional<String> targetModelName) {
                    return ops.executeCreateSceneFromSounds(soundFiles, targetModelName);
                }
            };
            final CubismPermissionGate gate = new CubismPermissionGate(
                    "test.plugin",
                    List.of(
                            Stubs.permission(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, "plugin", "test"),
                            Stubs.permission(PermissionIds.TURBOISM_FILE_READ, "plugin", "test")),
                    ignored -> {},
                    Clock.systemUTC());
            final RuntimeUserFileAccessService files = fileService(wav, scheduler, scope);
            final RuntimeEditorCommandService service = new RuntimeEditorCommandService(verifiedAdapter, gate, files);

            final UserFileHandle readGrant = requestGrant(files, "dialogue", UserFileMode.READ);
            final EditorCreateSceneFromSoundsRequest request =
                    new EditorCreateSceneFromSoundsRequest(List.of(readGrant));

            final EditorCommandResult first = service.execute(request);
            assertEquals(EditorCommandResult.Status.EXECUTED, first.status());
            assertEquals(
                    1, VerifiedEditorFileCommandOperationsTest.FakeHost.FakeTimelineHelper.INSTANCE.lastSounds.size());
            final VerifiedEditorFileCommandOperationsTest.FakeHost.FakeLinkedSound firstSound =
                    VerifiedEditorFileCommandOperationsTest.FakeHost.FakeTimelineHelper.INSTANCE.lastSounds.get(0);
            assertEquals(wav.toRealPath().toFile(), firstSound.srcFile);
            assertEquals(1, host.sceneDoc.animation.resourceManager.rootGroup.entries.size());
            assertEquals(-1, host.sceneDoc.animation.resourceManager.rootGroup.lastInsertIndex);

            // Second call with the same audio file must reuse the registered CResource_Linked_Sound
            final EditorCommandResult second = service.execute(request);
            assertEquals(EditorCommandResult.Status.EXECUTED, second.status());
            assertEquals(1, host.sceneDoc.animation.resourceManager.rootGroup.entries.size());
            org.junit.jupiter.api.Assertions.assertSame(
                    firstSound,
                    VerifiedEditorFileCommandOperationsTest.FakeHost.FakeTimelineHelper.INSTANCE.lastSounds.get(0));
        } finally {
            scope.close();
            if (!scheduler.isClosed()) {
                scheduler.shutdown();
            }
        }
    }

    @Test
    void userFileGrantResolverRejectsCrossPluginHandlesAndMissingCaller() throws Exception {
        final Path wav = tempDir.resolve("owned.wav");
        Files.writeString(wav, "RIFF");
        final DisposableScope scope = new DisposableScope();
        final RuntimeScheduler scheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(1, 32, ignored -> {}, Clock.systemUTC()),
                ignored -> {});
        try {
            final RuntimeUserFileAccessService files = fileService(wav, scheduler, scope);
            final UserFileHandle readGrant = requestGrant(files, "owned", UserFileMode.READ);
            assertEquals(
                    wav.toRealPath(),
                    dev.turboism.userfile.UserFileGrantResolver.resolveReadFile("test.plugin", readGrant));
            org.junit.jupiter.api.Assertions.assertNull(
                    dev.turboism.userfile.UserFileGrantResolver.resolveReadFile("other.plugin", readGrant));
            org.junit.jupiter.api.Assertions.assertNull(
                    dev.turboism.userfile.UserFileGrantResolver.resolveReadFile(null, readGrant));
        } finally {
            scope.close();
            if (!scheduler.isClosed()) {
                scheduler.shutdown();
            }
        }
    }

    private static RuntimeUserFileAccessService fileService(
            final Path path, final RuntimeScheduler scheduler, final DisposableScope scope) {
        return new RuntimeUserFileAccessService(
                "test.plugin",
                Set.of(
                        PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST,
                        PermissionIds.TURBOISM_FILE_READ,
                        PermissionIds.TURBOISM_FILE_WRITE),
                UserFileGrantSource.fixedSelection(path),
                new RuntimePluginTaskScheduler("test.plugin", scheduler, scope),
                scope);
    }

    private static UserFileHandle requestGrant(
            final RuntimeUserFileAccessService service, final String purpose, final UserFileMode mode)
            throws Exception {
        return service.request(new UserFileRequest(purpose, purpose, List.of(), mode, UserFileLifetime.UNTIL_DISABLE))
                .toCompletableFuture()
                .get(2, TimeUnit.SECONDS)
                .handle()
                .orElseThrow();
    }

    private static EditorCommandAdapter recordingAdapter(
            final List<ResolvedEditorFileCommand> fileCommands, final List<List<File>> soundCalls) {
        return new EditorCommandAdapter() {
            @Override
            public Set<EditorCommand> available() {
                return Set.of();
            }

            @Override
            public EditorCommandResult execute(final EditorCommand command) {
                return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.id());
            }

            @Override
            public EditorCommandResult execute(final ResolvedEditorFileCommand command) {
                fileCommands.add(command);
                return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.commandId());
            }

            @Override
            public EditorCommandResult execute(final EditorParameterizedRequest command) {
                return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.commandId());
            }

            @Override
            public EditorCommandResult executeCreateSceneFromSounds(
                    final List<File> soundFiles, final Optional<String> targetModelName) {
                soundCalls.add(List.copyOf(soundFiles));
                return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, "createSceneFromSounds");
            }
        };
    }
}
