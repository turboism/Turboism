package dev.turboism.adapter.cubism.editor.ow;

import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService;
import dev.turboism.sdk.ui.UserFileHandle;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletionStage;

/**
 * Package-private {@link MotionSyncService} adapter delegating to a bound
 * {@link NativeMotionSyncServiceBridge}.
 */
final class NativeMotionSyncBoundService implements MotionSyncService {

    private final NativeMotionSyncServiceBridge bridge;

    NativeMotionSyncBoundService(final NativeMotionSyncServiceBridge bridge) {
        this.bridge = bridge;
    }

    @Override
    public PresetCatalog listPresets() {
        return bridge.listPresets();
    }

    @Override
    public Optional<PresetEntry> preset(final String idOrName) {
        return bridge.preset(idOrName);
    }

    @Override
    public PresetEntry createPreset(final CreatePresetRequest request) {
        return bridge.createPreset(request);
    }

    @Override
    public PresetEntry renamePreset(final String presetId, final String newName) {
        return bridge.renamePreset(presetId, newName);
    }

    @Override
    public DeletePresetsResult deletePresets(final List<String> presetIds) {
        return bridge.deletePresets(presetIds);
    }

    @Override
    public byte[] exportPresetsXml() {
        return bridge.exportPresetsXml();
    }

    @Override
    public MotionSyncJsonExportResult exportPresetsJson(final List<MotionSyncSettings.Setting> settings) {
        return bridge.exportPresetsJson(settings);
    }

    @Override
    public void savePresets() {
        bridge.savePresets();
    }

    @Override
    public PresetCatalog resetPresets() {
        return bridge.resetPresets();
    }

    @Override
    public MotionSyncJsonExportResult exportMotionSyncJson() {
        return bridge.exportMotionSyncJson();
    }

    @Override
    public MotionSyncJsonExportResult exportMotionSyncJson(final Path outputPath) {
        return bridge.exportMotionSyncJson(outputPath);
    }

    @Override
    public MotionSyncJsonExportResult exportMotionSyncJson(final UserFileHandle outputFile) {
        throw new UnsupportedOperationException(
                "UserFileHandle export must be invoked through CubismFacade.motionSync().");
    }

    @Override
    public MotionSyncJsonImportResult importMotionSyncJson(final byte[] jsonBytes) {
        return bridge.importMotionSyncJson(jsonBytes);
    }

    @Override
    public MotionSyncJsonImportResult importMotionSyncJson(final Path inputPath) {
        return bridge.importMotionSyncJson(inputPath);
    }

    @Override
    public MotionSyncJsonImportResult importMotionSyncJson(final UserFileHandle inputFile) {
        throw new UnsupportedOperationException(
                "UserFileHandle import must be invoked through CubismFacade.motionSync().");
    }

    @Override
    public OwAudioPreviewState owAudioState() {
        return bridge.owAudioState();
    }

    @Override
    public OwAudioPreviewState loadOwAudio(final Path audioFile) {
        return bridge.loadOwAudio(audioFile);
    }

    @Override
    public OwAudioPreviewState loadOwAudio(final UserFileHandle audioFile) {
        throw new UnsupportedOperationException(
                "UserFileHandle audio loading must be invoked through CubismFacade.motionSync().");
    }

    @Override
    public OwAudioPreviewState controlOwAudio(final OwAudioControlRequest request) {
        return bridge.controlOwAudio(request);
    }

    @Override
    public Optional<OwAnalyzedResult> owAnalyzedResult() {
        return bridge.owAnalyzedResult();
    }

    @Override
    public HeadlessEngineInfo headlessEngineInfo() {
        return bridge.headlessEngineInfo();
    }

    @Override
    public HeadlessAnalysisResult analyzeAudioHeadless(final HeadlessAnalysisRequest request) {
        return bridge.analyzeAudioHeadless(request);
    }

    @Override
    public CompletionStage<HeadlessAnalysisResult> analyzeAudioHeadlessAsync(final HeadlessAnalysisRequest request) {
        return bridge.analyzeAudioHeadlessAsync(request);
    }
}
