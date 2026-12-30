package dev.turboism.plugin.mcp.domain.animation;

import static dev.turboism.plugin.mcp.domain.animation.McpMotionSyncCodec.parseHeadlessAnalyzeInputs;
import static dev.turboism.plugin.mcp.domain.animation.McpMotionSyncCodec.projectHeadlessAnalysisResult;
import static dev.turboism.plugin.mcp.domain.animation.McpMotionSyncCodec.projectHeadlessEngineInfo;
import static dev.turboism.plugin.mcp.support.McpDomainSupport.requiredText;
import static dev.turboism.plugin.mcp.support.McpDomainSupport.unsupportedError;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.ioutils.PluginAtomicFiles;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService;
import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Package-private collaborator executing {@code turboism.motion_sync.analyze_headless} requests
 * for {@link McpMotionSyncDomain}.
 */
final class McpMotionSyncHeadlessSupport {

    private static final Set<String> ANALYZE_HEADLESS_KEYS = Set.of(
            "operation",
            "audioGrantId",
            "pcmSamples",
            "sampleRate",
            "settingId",
            "setting",
            "mapping",
            "framesPerSecond",
            "startFrame",
            "endFrame",
            "frameStep",
            "audioLevelEffectRatio");

    private McpMotionSyncHeadlessSupport() {}

    static Map<String, Object> analyzeHeadless(
            final Map<String, Object> args,
            final Supplier<MotionSyncService> motionSyncSupplier,
            final Function<String, byte[]> authorizedWavReader) {
        try {
            McpRequestRegistry.throwIfCancelled();
            if (!ANALYZE_HEADLESS_KEYS.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument in motion_sync.analyze_headless");
            }
            final String operation = requiredText(args, "operation");
            if (!McpMotionSyncDomain.HEADLESS_OPERATIONS.contains(operation)) {
                throw new IllegalArgumentException(
                        "operation must be one of " + String.join(", ", McpMotionSyncDomain.HEADLESS_OPERATIONS));
            }
            final MotionSyncService service = motionSyncSupplier.get();
            if (McpMotionSyncDomain.OP_HEADLESS_ENGINE_INFO.equals(operation)) {
                final MotionSyncService.HeadlessEngineInfo info = service.headlessEngineInfo();
                return envelope(projectHeadlessEngineInfo(operation, info));
            }
            final HeadlessAnalyzeInputs inputs = parseHeadlessAnalyzeInputs(args);
            final MotionSyncService.HeadlessAnalysisResult result;
            if (inputs.audioGrantId().isPresent()) {
                final byte[] wavBytes =
                        authorizedWavReader.apply(inputs.audioGrantId().get());
                try {
                    result = PluginAtomicFiles.withTempFile(
                            "turboism-headless-motionsync-", ".wav", wavBytes, stagedAudio -> {
                                final MotionSyncService.HeadlessAnalysisRequest request =
                                        new MotionSyncService.HeadlessAnalysisRequest(
                                                Optional.of(stagedAudio),
                                                Optional.empty(),
                                                Optional.empty(),
                                                inputs.settingId(),
                                                inputs.setting(),
                                                inputs.mapping(),
                                                inputs.framesPerSecond(),
                                                inputs.startFrame(),
                                                inputs.endFrame(),
                                                inputs.frameStep(),
                                                inputs.audioLevelEffectRatio());
                                return service.analyzeAudioHeadless(request);
                            });
                } catch (IOException io) {
                    throw new IllegalStateException(
                            "Failed to stage authorized WAV audio for headless MotionSync analysis", io);
                }
            } else {
                final MotionSyncService.HeadlessAnalysisRequest request = new MotionSyncService.HeadlessAnalysisRequest(
                        Optional.empty(),
                        Optional.empty(),
                        inputs.pcmAudio(),
                        inputs.settingId(),
                        inputs.setting(),
                        inputs.mapping(),
                        inputs.framesPerSecond(),
                        inputs.startFrame(),
                        inputs.endFrame(),
                        inputs.frameStep(),
                        inputs.audioLevelEffectRatio());
                result = service.analyzeAudioHeadless(request);
            }
            return envelope(projectHeadlessAnalysisResult(operation, result));
        } catch (RuntimeException failure) {
            return unsupportedError(failure);
        }
    }

    record HeadlessAnalyzeInputs(
            Optional<String> audioGrantId,
            Optional<MotionSyncService.PcmAudioBuffer> pcmAudio,
            Optional<String> settingId,
            Optional<MotionSyncSettings.Setting> setting,
            Optional<MotionSyncSettings.Mapping> mapping,
            double framesPerSecond,
            int startFrame,
            Optional<Integer> endFrame,
            int frameStep,
            float audioLevelEffectRatio) {}
}
