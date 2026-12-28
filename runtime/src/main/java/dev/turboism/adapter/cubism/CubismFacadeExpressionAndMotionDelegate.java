package dev.turboism.adapter.cubism;

import dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator;
import dev.turboism.adapter.cubism.permission.EditorTrackAssetGrantBridge;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Package-private delegate for expression/pose, MotionSync, OW hit-area, and shape copy/paste services. */
final class CubismFacadeExpressionAndMotionDelegate {

    private static final String EXPRESSION_POSE_WINDOW_STATE = "expressionPose.window.state";
    private static final String EXPRESSION_POSE_WINDOW_LIFECYCLE = "expressionPose.window.lifecycle";
    private static final String EXPRESSION_POSE_PROJECT_OPEN = "expressionPose.project.open";
    private static final String EXPRESSION_POSE_PROJECT_SAVE = "expressionPose.project.save";
    private static final String EXPRESSION_POSE_LIST = "expressionPose.expressions.list";
    private static final String EXPRESSION_POSE_READ = "expressionPose.expressions.read";
    private static final String EXPRESSION_POSE_CREATE = "expressionPose.expressions.create";
    private static final String EXPRESSION_POSE_IMPORT = "expressionPose.expressions.import";
    private static final String EXPRESSION_POSE_DELETE = "expressionPose.expressions.delete";
    private static final String EXPRESSION_POSE_UPDATE = "expressionPose.expressions.update";
    private static final String EXPRESSION_POSE_SAVE = "expressionPose.expressions.save";
    private static final String EXPRESSION_POSE_POSE_READ = "expressionPose.pose.read";
    private static final String EXPRESSION_POSE_POSE_CREATE = "expressionPose.pose.create";
    private static final String EXPRESSION_POSE_POSE_IMPORT = "expressionPose.pose.import";
    private static final String EXPRESSION_POSE_POSE_DELETE = "expressionPose.pose.delete";
    private static final String EXPRESSION_POSE_POSE_UPDATE = "expressionPose.pose.update";
    private static final String EXPRESSION_POSE_POSE_SAVE = "expressionPose.pose.save";
    private static final String EXPRESSION_POSE_PREVIEW = "expressionPose.preview";
    private static final String MOTION_SYNC_PRESETS_READ = "motionSync.presets.read";
    private static final String MOTION_SYNC_PRESETS_WRITE = "motionSync.presets.write";
    private static final String MOTION_SYNC_PRESETS_EXPORT_XML = "motionSync.presets.exportXml";
    private static final String MOTION_SYNC_PRESETS_EXPORT_JSON = "motionSync.presets.exportJson";
    private static final String MOTION_SYNC_IO_EXPORT = "motionSync.io.export";
    private static final String MOTION_SYNC_IO_IMPORT = "motionSync.io.import";
    private static final String MOTION_SYNC_OW_READ = "motionSync.ow.read";
    private static final String MOTION_SYNC_OW_WRITE = "motionSync.ow.write";
    private static final String OW_HIT_AREAS_READ = "owHitAreas.read";
    private static final String OW_HIT_AREAS_WRITE = "owHitAreas.write";
    private static final String SHAPE_COPY_PASTE_READ = "shapeCopyPaste.read";
    private static final String SHAPE_COPY_PASTE_WRITE = "shapeCopyPaste.write";

    private final CubismFacadeImpl facade;

    CubismFacadeExpressionAndMotionDelegate(final CubismFacadeImpl facade) {
        this.facade = facade;
    }

    dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService expressionPose() {
        return expressionPose(facade.editorBridgeServices.expressionPose());
    }

    dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService expressionPose(
            final dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService live) {
        facade.requireActiveScope();
        Objects.requireNonNull(live, "live");
        final dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService unavailable =
                dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.unavailable();
        return new dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService() {
            @Override
            public ViewerWindowState windowState() {
                facade.requireModelRead(EXPRESSION_POSE_WINDOW_STATE);
                if (!facade.source.isHostPresent()) return unavailable.windowState();
                return live.windowState();
            }

            @Override
            public ViewerWindowState openWindow() {
                requireExpressionPoseWrite(EXPRESSION_POSE_WINDOW_LIFECYCLE);
                if (!facade.source.isHostPresent()) return unavailable.openWindow();
                return live.openWindow();
            }

            @Override
            public ViewerWindowState closeWindow() {
                requireExpressionPoseWrite(EXPRESSION_POSE_WINDOW_LIFECYCLE);
                if (!facade.source.isHostPresent()) return unavailable.closeWindow();
                return live.closeWindow();
            }

            @Override
            public ViewerWindowState openProject(final java.nio.file.Path model3JsonFile) {
                requireExpressionPoseWrite(EXPRESSION_POSE_PROJECT_OPEN);
                if (!facade.source.isHostPresent()) return unavailable.openProject(model3JsonFile);
                return live.openProject(model3JsonFile);
            }

            @Override
            public ViewerWindowState openProject(final dev.turboism.sdk.ui.UserFileHandle model3JsonFile) {
                requireExpressionPoseWrite(EXPRESSION_POSE_PROJECT_OPEN);
                facade.requireFileRead(EXPRESSION_POSE_PROJECT_OPEN);
                Objects.requireNonNull(model3JsonFile, "model3JsonFile");
                if (!facade.source.isHostPresent()) return unavailable.openProject(model3JsonFile);
                final java.nio.file.Path resolvedSource = resolveExpressionPoseReadSource(model3JsonFile);
                return live.openProject(resolvedSource);
            }

            @Override
            public ViewerWindowState saveProject() {
                requireExpressionPoseWrite(EXPRESSION_POSE_PROJECT_SAVE);
                if (!facade.source.isHostPresent()) return unavailable.saveProject();
                return live.saveProject();
            }

            @Override
            public ViewerWindowState saveProjectAs(final java.nio.file.Path targetFile) {
                requireExpressionPoseWrite(EXPRESSION_POSE_PROJECT_SAVE);
                if (!facade.source.isHostPresent()) return unavailable.saveProjectAs(targetFile);
                return facade.runProgrammaticExport(
                        ExportLifecycleEvent.Kind.OW_MODEL_PROJECT,
                        null,
                        ExportLifecycleCoordinator.sanitizeTargetName(targetFile),
                        EXPRESSION_POSE_PROJECT_SAVE,
                        () -> live.saveProjectAs(targetFile),
                        Objects::nonNull);
            }

            @Override
            public ViewerWindowState saveProjectAs(final dev.turboism.sdk.ui.UserFileHandle targetFile) {
                requireExpressionPoseWrite(EXPRESSION_POSE_PROJECT_SAVE);
                facade.requireFileWrite(EXPRESSION_POSE_PROJECT_SAVE);
                Objects.requireNonNull(targetFile, "targetFile");
                if (!facade.source.isHostPresent()) return unavailable.saveProjectAs(targetFile);
                final java.nio.file.Path resolvedTarget = resolveExpressionPoseWriteTarget(targetFile);
                return facade.runProgrammaticExport(
                        ExportLifecycleEvent.Kind.OW_MODEL_PROJECT,
                        null,
                        ExportLifecycleCoordinator.sanitizeTargetName(resolvedTarget),
                        EXPRESSION_POSE_PROJECT_SAVE,
                        () -> live.saveProjectAs(resolvedTarget),
                        Objects::nonNull);
            }

            @Override
            public ExpressionSnapshot createExpression(final String expressionName, final String fileName) {
                requireExpressionPoseWrite(EXPRESSION_POSE_CREATE);
                if (!facade.source.isHostPresent()) return unavailable.createExpression(expressionName, fileName);
                return live.createExpression(expressionName, fileName);
            }

            @Override
            public ExpressionSnapshot importExpression(
                    final String expressionName, final java.nio.file.Path sourceFile) {
                requireExpressionPoseWrite(EXPRESSION_POSE_IMPORT);
                if (!facade.source.isHostPresent()) return unavailable.importExpression(expressionName, sourceFile);
                return live.importExpression(expressionName, sourceFile);
            }

            @Override
            public ExpressionSnapshot importExpression(
                    final String expressionName, final dev.turboism.sdk.ui.UserFileHandle sourceFile) {
                requireExpressionPoseWrite(EXPRESSION_POSE_IMPORT);
                facade.requireFileRead(EXPRESSION_POSE_IMPORT);
                Objects.requireNonNull(expressionName, "expressionName");
                if (expressionName.isBlank()) {
                    throw new IllegalArgumentException("expressionName must not be blank.");
                }
                Objects.requireNonNull(sourceFile, "sourceFile");
                if (!facade.source.isHostPresent()) return unavailable.importExpression(expressionName, sourceFile);
                final java.nio.file.Path resolvedSource = resolveExpressionPoseReadSource(sourceFile);
                return live.importExpression(expressionName, resolvedSource);
            }

            @Override
            public ViewerWindowState deleteExpression(final String expressionName) {
                requireExpressionPoseWrite(EXPRESSION_POSE_DELETE);
                if (!facade.source.isHostPresent()) return unavailable.deleteExpression(expressionName);
                return live.deleteExpression(expressionName);
            }

            @Override
            public PoseSnapshot createPose(final String fileName) {
                requireExpressionPoseWrite(EXPRESSION_POSE_POSE_CREATE);
                if (!facade.source.isHostPresent()) return unavailable.createPose(fileName);
                return live.createPose(fileName);
            }

            @Override
            public PoseSnapshot importPose(final java.nio.file.Path sourceFile) {
                requireExpressionPoseWrite(EXPRESSION_POSE_POSE_IMPORT);
                if (!facade.source.isHostPresent()) return unavailable.importPose(sourceFile);
                return live.importPose(sourceFile);
            }

            @Override
            public PoseSnapshot importPose(final dev.turboism.sdk.ui.UserFileHandle sourceFile) {
                requireExpressionPoseWrite(EXPRESSION_POSE_POSE_IMPORT);
                facade.requireFileRead(EXPRESSION_POSE_POSE_IMPORT);
                Objects.requireNonNull(sourceFile, "sourceFile");
                if (!facade.source.isHostPresent()) return unavailable.importPose(sourceFile);
                final java.nio.file.Path resolvedSource = resolveExpressionPoseReadSource(sourceFile);
                return live.importPose(resolvedSource);
            }

            @Override
            public ViewerWindowState deletePose() {
                requireExpressionPoseWrite(EXPRESSION_POSE_POSE_DELETE);
                if (!facade.source.isHostPresent()) return unavailable.deletePose();
                return live.deletePose();
            }

            @Override
            public List<ExpressionSnapshot> listExpressions() {
                facade.requireModelRead(EXPRESSION_POSE_LIST);
                if (!facade.source.isHostPresent()) return unavailable.listExpressions();
                return live.listExpressions();
            }

            @Override
            public ExpressionSnapshot expression(final String expressionName) {
                facade.requireModelRead(EXPRESSION_POSE_READ);
                if (!facade.source.isHostPresent()) return unavailable.expression(expressionName);
                return live.expression(expressionName);
            }

            @Override
            public ExpressionSnapshot updateExpression(final ExpressionUpdateRequest request) {
                requireExpressionPoseWrite(EXPRESSION_POSE_UPDATE);
                if (!facade.source.isHostPresent()) return unavailable.updateExpression(request);
                return live.updateExpression(request);
            }

            @Override
            public ExpressionSnapshot saveExpression(final String expressionName) {
                requireExpressionPoseWrite(EXPRESSION_POSE_SAVE);
                if (!facade.source.isHostPresent()) return unavailable.saveExpression(expressionName);
                return live.saveExpression(expressionName);
            }

            @Override
            public ExpressionSnapshot saveExpressionTo(
                    final String expressionName, final java.nio.file.Path targetFile) {
                requireExpressionPoseWrite(EXPRESSION_POSE_SAVE);
                if (!facade.source.isHostPresent()) return unavailable.saveExpressionTo(expressionName, targetFile);
                return facade.runProgrammaticExport(
                        ExportLifecycleEvent.Kind.EXPRESSION,
                        null,
                        ExportLifecycleCoordinator.sanitizeTargetName(targetFile),
                        EXPRESSION_POSE_SAVE,
                        () -> live.saveExpressionTo(expressionName, targetFile),
                        Objects::nonNull);
            }

            @Override
            public ExpressionSnapshot saveExpressionTo(
                    final String expressionName, final dev.turboism.sdk.ui.UserFileHandle targetFile) {
                requireExpressionPoseWrite(EXPRESSION_POSE_SAVE);
                facade.requireFileWrite(EXPRESSION_POSE_SAVE);
                Objects.requireNonNull(expressionName, "expressionName");
                if (expressionName.isBlank()) {
                    throw new IllegalArgumentException("expressionName must not be blank.");
                }
                Objects.requireNonNull(targetFile, "targetFile");
                if (!facade.source.isHostPresent()) return unavailable.saveExpressionTo(expressionName, targetFile);
                final java.nio.file.Path resolvedTarget = resolveExpressionPoseWriteTarget(targetFile);
                return facade.runProgrammaticExport(
                        ExportLifecycleEvent.Kind.EXPRESSION,
                        null,
                        ExportLifecycleCoordinator.sanitizeTargetName(resolvedTarget),
                        EXPRESSION_POSE_SAVE,
                        () -> live.saveExpressionTo(expressionName, resolvedTarget),
                        Objects::nonNull);
            }

            @Override
            public PoseSnapshot pose() {
                facade.requireModelRead(EXPRESSION_POSE_POSE_READ);
                if (!facade.source.isHostPresent()) return unavailable.pose();
                return live.pose();
            }

            @Override
            public PoseSnapshot updatePose(final PoseUpdateRequest request) {
                requireExpressionPoseWrite(EXPRESSION_POSE_POSE_UPDATE);
                if (!facade.source.isHostPresent()) return unavailable.updatePose(request);
                return live.updatePose(request);
            }

            @Override
            public PoseSnapshot savePose() {
                requireExpressionPoseWrite(EXPRESSION_POSE_POSE_SAVE);
                if (!facade.source.isHostPresent()) return unavailable.savePose();
                return live.savePose();
            }

            @Override
            public PoseSnapshot savePoseTo(final java.nio.file.Path targetFile) {
                requireExpressionPoseWrite(EXPRESSION_POSE_POSE_SAVE);
                if (!facade.source.isHostPresent()) return unavailable.savePoseTo(targetFile);
                return facade.runProgrammaticExport(
                        ExportLifecycleEvent.Kind.POSE,
                        null,
                        ExportLifecycleCoordinator.sanitizeTargetName(targetFile),
                        EXPRESSION_POSE_POSE_SAVE,
                        () -> live.savePoseTo(targetFile),
                        result -> result != null && result.available());
            }

            @Override
            public PoseSnapshot savePoseTo(final dev.turboism.sdk.ui.UserFileHandle targetFile) {
                requireExpressionPoseWrite(EXPRESSION_POSE_POSE_SAVE);
                facade.requireFileWrite(EXPRESSION_POSE_POSE_SAVE);
                Objects.requireNonNull(targetFile, "targetFile");
                if (!facade.source.isHostPresent()) return unavailable.savePoseTo(targetFile);
                final java.nio.file.Path resolvedTarget = resolveExpressionPoseWriteTarget(targetFile);
                return facade.runProgrammaticExport(
                        ExportLifecycleEvent.Kind.POSE,
                        null,
                        ExportLifecycleCoordinator.sanitizeTargetName(resolvedTarget),
                        EXPRESSION_POSE_POSE_SAVE,
                        () -> live.savePoseTo(resolvedTarget),
                        result -> result != null && result.available());
            }

            @Override
            public ViewerWindowState previewExpression(final String expressionName) {
                requireExpressionPoseWrite(EXPRESSION_POSE_PREVIEW);
                if (!facade.source.isHostPresent()) return unavailable.previewExpression(expressionName);
                return live.previewExpression(expressionName);
            }

            @Override
            public ViewerWindowState syncPosePreview() {
                requireExpressionPoseWrite(EXPRESSION_POSE_PREVIEW);
                if (!facade.source.isHostPresent()) return unavailable.syncPosePreview();
                return live.syncPosePreview();
            }

            private void requireExpressionPoseWrite(final String operation) {
                facade.requireModelRead(operation);
                facade.requireModelWrite(operation);
            }

            private java.nio.file.Path resolveExpressionPoseReadSource(
                    final dev.turboism.sdk.ui.UserFileHandle sourceFile) {
                final java.nio.file.Path resolved = EditorTrackAssetGrantBridge.withCallerPlugin(
                        facade.pluginId(), () -> EditorTrackAssetGrantBridge.resolveReadFile(sourceFile));
                if (resolved == null) {
                    throw new IllegalArgumentException(
                            "Source file grant is invalid, revoked, wrong mode, or not a readable file.");
                }
                return resolved;
            }

            private java.nio.file.Path resolveExpressionPoseWriteTarget(
                    final dev.turboism.sdk.ui.UserFileHandle targetFile) {
                final java.nio.file.Path resolved = EditorTrackAssetGrantBridge.withCallerPlugin(
                        facade.pluginId(), () -> EditorTrackAssetGrantBridge.resolveWriteFile(targetFile));
                if (resolved == null) {
                    throw new IllegalArgumentException(
                            "Target file grant is invalid, revoked, wrong mode, or not a writable target path.");
                }
                return resolved;
            }
        };
    }

    dev.turboism.sdk.cubism.motionsync.MotionSyncService motionSync() {
        return motionSync(
                facade.editorBridgeServices.motionSync(() -> facade.model().active()));
    }

    dev.turboism.sdk.cubism.motionsync.MotionSyncService motionSync(
            final dev.turboism.sdk.cubism.motionsync.MotionSyncService live) {
        facade.requireActiveScope();
        Objects.requireNonNull(live, "live");
        final dev.turboism.sdk.cubism.motionsync.MotionSyncService unavailable =
                dev.turboism.sdk.cubism.motionsync.MotionSyncService.unavailable();
        return new dev.turboism.sdk.cubism.motionsync.MotionSyncService() {
            @Override
            public PresetCatalog listPresets() {
                facade.requireModelRead(MOTION_SYNC_PRESETS_READ);
                if (!facade.source.isHostPresent()) return unavailable.listPresets();
                return live.listPresets();
            }

            @Override
            public Optional<PresetEntry> preset(final String idOrName) {
                facade.requireModelRead(MOTION_SYNC_PRESETS_READ);
                if (!facade.source.isHostPresent()) return unavailable.preset(idOrName);
                return live.preset(idOrName);
            }

            @Override
            public PresetEntry createPreset(final CreatePresetRequest request) {
                requireMotionSyncWrite(MOTION_SYNC_PRESETS_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.createPreset(request);
                return live.createPreset(request);
            }

            @Override
            public PresetEntry renamePreset(final String presetId, final String newName) {
                requireMotionSyncWrite(MOTION_SYNC_PRESETS_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.renamePreset(presetId, newName);
                return live.renamePreset(presetId, newName);
            }

            @Override
            public DeletePresetsResult deletePresets(final List<String> presetIds) {
                requireMotionSyncWrite(MOTION_SYNC_PRESETS_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.deletePresets(presetIds);
                return live.deletePresets(presetIds);
            }

            @Override
            public byte[] exportPresetsXml() {
                facade.requireModelRead(MOTION_SYNC_PRESETS_READ);
                if (!facade.source.isHostPresent()) return unavailable.exportPresetsXml();
                return facade.runProgrammaticExport(
                        ExportLifecycleEvent.Kind.MOTION_SYNC_SETTINGS,
                        null,
                        Optional.empty(),
                        MOTION_SYNC_PRESETS_EXPORT_XML,
                        live::exportPresetsXml,
                        result -> result != null && result.length > 0);
            }

            @Override
            public MotionSyncJsonExportResult exportPresetsJson(
                    final List<dev.turboism.sdk.cubism.model.MotionSyncSettings.Setting> settings) {
                facade.requireModelRead(MOTION_SYNC_PRESETS_READ);
                if (!facade.source.isHostPresent()) return unavailable.exportPresetsJson(settings);
                return facade.runProgrammaticExport(
                        ExportLifecycleEvent.Kind.MOTION_SYNC_SETTINGS,
                        null,
                        Optional.empty(),
                        MOTION_SYNC_PRESETS_EXPORT_JSON,
                        () -> live.exportPresetsJson(settings),
                        result -> result != null && result.available());
            }

            @Override
            public void savePresets() {
                requireMotionSyncWrite(MOTION_SYNC_PRESETS_WRITE);
                if (!facade.source.isHostPresent()) {
                    unavailable.savePresets();
                    return;
                }
                live.savePresets();
            }

            @Override
            public PresetCatalog resetPresets() {
                requireMotionSyncWrite(MOTION_SYNC_PRESETS_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.resetPresets();
                return live.resetPresets();
            }

            @Override
            public MotionSyncJsonExportResult exportMotionSyncJson() {
                facade.requireModelRead(MOTION_SYNC_IO_EXPORT);
                if (!facade.source.isHostPresent()) return unavailable.exportMotionSyncJson();
                return facade.runProgrammaticExport(
                        ExportLifecycleEvent.Kind.MOTION_SYNC_SETTINGS,
                        null,
                        Optional.empty(),
                        MOTION_SYNC_IO_EXPORT,
                        live::exportMotionSyncJson,
                        result -> result != null && result.available());
            }

            @Override
            public MotionSyncJsonExportResult exportMotionSyncJson(final java.nio.file.Path outputPath) {
                facade.requireModelRead(MOTION_SYNC_IO_EXPORT);
                if (!facade.source.isHostPresent()) return unavailable.exportMotionSyncJson(outputPath);
                return facade.runProgrammaticExport(
                        ExportLifecycleEvent.Kind.MOTION_SYNC_SETTINGS,
                        null,
                        ExportLifecycleCoordinator.sanitizeTargetName(outputPath),
                        MOTION_SYNC_IO_EXPORT,
                        () -> live.exportMotionSyncJson(outputPath),
                        result -> result != null && result.available());
            }

            @Override
            public MotionSyncJsonExportResult exportMotionSyncJson(
                    final dev.turboism.sdk.ui.UserFileHandle outputFile) {
                facade.requireModelRead(MOTION_SYNC_IO_EXPORT);
                facade.requireFileWrite(MOTION_SYNC_IO_EXPORT);
                Objects.requireNonNull(outputFile, "outputFile");
                if (!facade.source.isHostPresent()) return unavailable.exportMotionSyncJson(outputFile);
                final java.nio.file.Path resolvedTarget = resolveMotionSyncWriteTarget(outputFile);
                return facade.runProgrammaticExport(
                        ExportLifecycleEvent.Kind.MOTION_SYNC_SETTINGS,
                        null,
                        ExportLifecycleCoordinator.sanitizeTargetName(resolvedTarget),
                        MOTION_SYNC_IO_EXPORT,
                        () -> live.exportMotionSyncJson(resolvedTarget),
                        result -> result != null && result.available());
            }

            @Override
            public MotionSyncJsonImportResult importMotionSyncJson(final byte[] jsonBytes) {
                requireMotionSyncWrite(MOTION_SYNC_IO_IMPORT);
                if (!facade.source.isHostPresent()) return unavailable.importMotionSyncJson(jsonBytes);
                return live.importMotionSyncJson(jsonBytes);
            }

            @Override
            public MotionSyncJsonImportResult importMotionSyncJson(final java.nio.file.Path inputPath) {
                requireMotionSyncWrite(MOTION_SYNC_IO_IMPORT);
                if (!facade.source.isHostPresent()) return unavailable.importMotionSyncJson(inputPath);
                return live.importMotionSyncJson(inputPath);
            }

            @Override
            public MotionSyncJsonImportResult importMotionSyncJson(final dev.turboism.sdk.ui.UserFileHandle inputFile) {
                requireMotionSyncWrite(MOTION_SYNC_IO_IMPORT);
                facade.requireFileRead(MOTION_SYNC_IO_IMPORT);
                Objects.requireNonNull(inputFile, "inputFile");
                if (!facade.source.isHostPresent()) return unavailable.importMotionSyncJson(inputFile);
                final java.nio.file.Path resolvedSource = resolveMotionSyncReadSource(inputFile);
                return live.importMotionSyncJson(resolvedSource);
            }

            @Override
            public OwAudioPreviewState owAudioState() {
                facade.requireModelRead(MOTION_SYNC_OW_READ);
                if (!facade.source.isHostPresent()) return unavailable.owAudioState();
                return live.owAudioState();
            }

            @Override
            public OwAudioPreviewState loadOwAudio(final java.nio.file.Path audioFile) {
                requireMotionSyncWrite(MOTION_SYNC_OW_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.loadOwAudio(audioFile);
                return live.loadOwAudio(audioFile);
            }

            @Override
            public OwAudioPreviewState loadOwAudio(final dev.turboism.sdk.ui.UserFileHandle audioFile) {
                requireMotionSyncWrite(MOTION_SYNC_OW_WRITE);
                facade.requireFileRead(MOTION_SYNC_OW_WRITE);
                Objects.requireNonNull(audioFile, "audioFile");
                if (!facade.source.isHostPresent()) return unavailable.loadOwAudio(audioFile);
                final java.nio.file.Path resolvedAudio = resolveMotionSyncReadSource(audioFile);
                return live.loadOwAudio(resolvedAudio);
            }

            @Override
            public OwAudioPreviewState controlOwAudio(final OwAudioControlRequest request) {
                requireMotionSyncWrite(MOTION_SYNC_OW_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.controlOwAudio(request);
                return live.controlOwAudio(request);
            }

            @Override
            public Optional<OwAnalyzedResult> owAnalyzedResult() {
                facade.requireModelRead(MOTION_SYNC_OW_READ);
                if (!facade.source.isHostPresent()) return unavailable.owAnalyzedResult();
                return live.owAnalyzedResult();
            }

            private void requireMotionSyncWrite(final String operation) {
                facade.requireModelRead(operation);
                facade.requireModelWrite(operation);
            }

            private java.nio.file.Path resolveMotionSyncWriteTarget(
                    final dev.turboism.sdk.ui.UserFileHandle targetFile) {
                final java.nio.file.Path resolved = EditorTrackAssetGrantBridge.withCallerPlugin(
                        facade.pluginId(), () -> EditorTrackAssetGrantBridge.resolveWriteFile(targetFile));
                if (resolved == null) {
                    throw new IllegalArgumentException(
                            "Target file grant is invalid, revoked, wrong mode, or not a writable target path.");
                }
                return resolved;
            }

            private java.nio.file.Path resolveMotionSyncReadSource(
                    final dev.turboism.sdk.ui.UserFileHandle sourceFile) {
                final java.nio.file.Path resolved = EditorTrackAssetGrantBridge.withCallerPlugin(
                        facade.pluginId(), () -> EditorTrackAssetGrantBridge.resolveReadFile(sourceFile));
                if (resolved == null) {
                    throw new IllegalArgumentException(
                            "Source file grant is invalid, revoked, wrong mode, or not a readable file.");
                }
                return resolved;
            }
        };
    }

    dev.turboism.sdk.cubism.owhitarea.OwHitAreaService owHitAreas() {
        return owHitAreas(facade.editorBridgeServices.owHitAreas());
    }

    dev.turboism.sdk.cubism.owhitarea.OwHitAreaService owHitAreas(
            final dev.turboism.sdk.cubism.owhitarea.OwHitAreaService live) {
        facade.requireActiveScope();
        Objects.requireNonNull(live, "live");
        final dev.turboism.sdk.cubism.owhitarea.OwHitAreaService unavailable =
                dev.turboism.sdk.cubism.owhitarea.OwHitAreaService.unavailable();
        return new dev.turboism.sdk.cubism.owhitarea.OwHitAreaService() {
            @Override
            public List<HitAreaSnapshot> listHitAreas() {
                facade.requireModelRead(OW_HIT_AREAS_READ);
                if (!facade.source.isHostPresent()) return unavailable.listHitAreas();
                return live.listHitAreas();
            }

            @Override
            public HitAreaSnapshot hitArea(final String idOrName) {
                facade.requireModelRead(OW_HIT_AREAS_READ);
                if (!facade.source.isHostPresent()) return unavailable.hitArea(idOrName);
                return live.hitArea(idOrName);
            }

            @Override
            public List<String> listAvailableDrawables() {
                facade.requireModelRead(OW_HIT_AREAS_READ);
                if (!facade.source.isHostPresent()) return unavailable.listAvailableDrawables();
                return live.listAvailableDrawables();
            }

            @Override
            public HitAreaSnapshot createHitArea(final String drawableId, final String name) {
                facade.requireOwWrite(OW_HIT_AREAS_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.createHitArea(drawableId, name);
                return live.createHitArea(drawableId, name);
            }

            @Override
            public HitAreaSnapshot renameHitArea(final String idOrName, final String newName) {
                facade.requireOwWrite(OW_HIT_AREAS_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.renameHitArea(idOrName, newName);
                return live.renameHitArea(idOrName, newName);
            }

            @Override
            public HitAreaSnapshot bindHitAreaDrawable(final String idOrName, final String newDrawableId) {
                facade.requireOwWrite(OW_HIT_AREAS_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.bindHitAreaDrawable(idOrName, newDrawableId);
                return live.bindHitAreaDrawable(idOrName, newDrawableId);
            }

            @Override
            public List<HitAreaSnapshot> deleteHitArea(final String idOrName) {
                facade.requireOwWrite(OW_HIT_AREAS_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.deleteHitArea(idOrName);
                return live.deleteHitArea(idOrName);
            }
        };
    }

    dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService shapeCopyPaste() {
        return shapeCopyPaste(facade.shapeCopyPaste);
    }

    dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService shapeCopyPaste(
            final dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService live) {
        facade.requireActiveScope();
        Objects.requireNonNull(live, "live");
        final dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService unavailable =
                dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.unavailable();
        return new dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService() {
            @Override
            public ShapeCopySnapshot copyShapes(final List<String> objectIds) {
                facade.requireModelRead(SHAPE_COPY_PASTE_READ);
                if (!facade.source.isHostPresent()) return unavailable.copyShapes(objectIds);
                return live.copyShapes(objectIds);
            }

            @Override
            public ShapeCopyPasteResult blendPaste(final ShapeBlendPasteRequest request) {
                facade.requireModelWrite(SHAPE_COPY_PASTE_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.blendPaste(request);
                final String subject =
                        request != null && !request.targetObjectIds().isEmpty()
                                ? request.targetObjectIds().get(0)
                                : null;
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        live,
                        dev.turboism.sdk.cubism.event.CubismOperation.BLEND_PASTE_SHAPE,
                        subject,
                        () -> live.blendPaste(request),
                        result -> result != null && result.status() == Status.EXECUTED);
            }

            @Override
            public ShapeCopyPasteResult mappedPaste(final ShapeMappedPasteRequest request) {
                facade.requireModelWrite(SHAPE_COPY_PASTE_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.mappedPaste(request);
                final String subject = request != null && !request.mappings().isEmpty()
                        ? request.mappings().get(0).targetObjectId()
                        : null;
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        live,
                        dev.turboism.sdk.cubism.event.CubismOperation.MAPPED_PASTE_SHAPE,
                        subject,
                        () -> live.mappedPaste(request),
                        result -> result != null && result.status() == Status.EXECUTED);
            }

            @Override
            public ShapeCopyPasteResult constraintPaste(final ShapeConstraintPasteRequest request) {
                facade.requireModelWrite(SHAPE_COPY_PASTE_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.constraintPaste(request);
                final String subject = request == null ? null : request.sourceObjectId();
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        live,
                        dev.turboism.sdk.cubism.event.CubismOperation.CONSTRAINT_PASTE_SHAPE,
                        subject,
                        () -> live.constraintPaste(request),
                        result -> result != null && result.status() == Status.EXECUTED);
            }

            @Override
            public PasteBlendSettingsSnapshot pasteBlendSettings() {
                facade.requireModelRead(SHAPE_COPY_PASTE_READ);
                if (!facade.source.isHostPresent()) return unavailable.pasteBlendSettings();
                return live.pasteBlendSettings();
            }

            @Override
            public PasteBlendSettingsSnapshot updatePasteBlendSettings(
                    final boolean overwriteKeyform, final float blendWeight) {
                facade.requireModelWrite(SHAPE_COPY_PASTE_WRITE);
                if (!facade.source.isHostPresent()) {
                    return unavailable.updatePasteBlendSettings(overwriteKeyform, blendWeight);
                }
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        live,
                        dev.turboism.sdk.cubism.event.CubismOperation.UPDATE_SHAPE_PASTE_BLEND_SETTINGS,
                        null,
                        () -> live.updatePasteBlendSettings(overwriteKeyform, blendWeight),
                        result -> result != null);
            }

            @Override
            public boolean releaseSession(final String sessionId) {
                facade.requireModelRead(SHAPE_COPY_PASTE_READ);
                if (!facade.source.isHostPresent()) return unavailable.releaseSession(sessionId);
                return live.releaseSession(sessionId);
            }
        };
    }
}
