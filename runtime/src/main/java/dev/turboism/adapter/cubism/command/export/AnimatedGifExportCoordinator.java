package dev.turboism.adapter.cubism.command.export;

import dev.turboism.sdk.cubism.command.EditorAnimatedGifExportOptions;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.ui.host.EdtDispatch;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Off-EDT orchestration coordinator for animated GIF exports.
 *
 * <p>Keeps path validation and GIF89a encoding off the Swing EDT while bracketing only host render
 * session setup, per-frame capture, and render-context disposal inside short
 * {@link EdtDispatch#call} blocks.</p>
 */
public final class AnimatedGifExportCoordinator {

    private AnimatedGifExportCoordinator() {}

    /** Snapshot of a render session prepared on the Cubism Swing EDT. */
    public record RenderSession(
            EditorCommandResult immediateResult,
            int width,
            int height,
            double sceneFps,
            double outputFps,
            int startFrame,
            int endFrame,
            Object imageUnpremultiply,
            Object renderCtx,
            Object frameTime) {
        public static RenderSession immediate(final EditorCommandResult result) {
            return new RenderSession(result, 0, 0, 0.0, 0.0, 0, 0, null, null, null);
        }
    }

    /** Per-frame EDT render-and-capture callback. */
    @FunctionalInterface
    public interface FrameRenderer {
        MediaFrameExportPipeline.FrameSnapshot render(
                Object renderCtx, Object frameTime, int sceneFrame, Object imageUnpremultiply);
    }

    public static boolean exportBatchScene(
            final Path outputPath,
            final EditorAnimatedGifExportOptions options,
            final AnimatedGifExportPipeline.Factory pipelineFactory,
            final Supplier<RenderSession> prepareSessionOnEdt,
            final FrameRenderer renderFrameOnEdt,
            final Consumer<Object> disposeRenderContextOnEdt) {
        final RenderSession session =
                EdtDispatch.call("Cubism animated GIF batch export setup", prepareSessionOnEdt::get);
        return session.immediateResult() == null
                && runPipeline(
                        session, outputPath, options, pipelineFactory, renderFrameOnEdt, disposeRenderContextOnEdt);
    }

    public static EditorCommandResult exportSingle(
            final String commandId,
            final Path targetFile,
            final EditorAnimatedGifExportOptions options,
            final AnimatedGifExportPipeline.Factory pipelineFactory,
            final Supplier<RenderSession> prepareSessionOnEdt,
            final FrameRenderer renderFrameOnEdt,
            final Consumer<Object> disposeRenderContextOnEdt) {
        final Path outputPath = targetFile.toAbsolutePath().normalize();
        final Path outputFileName = outputPath.getFileName();
        if (outputFileName == null || !outputFileName.toString().endsWith(".gif") || Files.isDirectory(outputPath)) {
            return new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId);
        }
        final Path parentDir = outputPath.getParent();
        if (parentDir == null || !Files.isDirectory(parentDir) || !Files.isWritable(parentDir)) {
            return new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId);
        }
        if (Thread.currentThread().isInterrupted()) {
            return new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId);
        }
        final RenderSession session = EdtDispatch.call("Cubism animated GIF export setup", prepareSessionOnEdt::get);
        if (session.immediateResult() != null) {
            return session.immediateResult();
        }
        return runPipeline(session, outputPath, options, pipelineFactory, renderFrameOnEdt, disposeRenderContextOnEdt)
                ? new EditorCommandResult(EditorCommandResult.Status.EXECUTED, commandId)
                : new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId);
    }

    public static boolean runPipeline(
            final RenderSession session,
            final Path outputPath,
            final EditorAnimatedGifExportOptions options,
            final AnimatedGifExportPipeline.Factory pipelineFactory,
            final FrameRenderer renderFrameOnEdt,
            final Consumer<Object> disposeRenderContextOnEdt) {
        final int sceneTotalFrames = session.endFrame() - session.startFrame() + 1;
        final int outputFrameCount = computeOutputFrameCount(sceneTotalFrames, session.sceneFps(), session.outputFps());
        final int renderWidth = options.supersampling() ? Math.multiplyExact(session.width(), 2) : session.width();
        final int renderHeight = options.supersampling() ? Math.multiplyExact(session.height(), 2) : session.height();
        final AnimatedGifExportPipeline pipeline = pipelineFactory.create(renderWidth, renderHeight, outputFrameCount);
        boolean succeeded = false;
        try {
            pipeline.runSequence(
                    outputPath,
                    session.width(),
                    session.height(),
                    session.outputFps(),
                    outputFrameCount,
                    options,
                    idx -> mapOutputFrameToSceneFrame(
                            idx, session.startFrame(), session.endFrame(), session.sceneFps(), session.outputFps()),
                    sceneFrame -> EdtDispatch.call(
                            "Cubism animated GIF render frame",
                            () -> renderFrameOnEdt.render(
                                    session.renderCtx(),
                                    session.frameTime(),
                                    sceneFrame,
                                    session.imageUnpremultiply())));
            succeeded = true;
            return true;
        } catch (IOException | RuntimeException failure) {
            pipeline.markAborted(failure);
            return false;
        } finally {
            if (!succeeded) {
                pipeline.abortAndAwaitQuiescence();
            }
            disposeRenderContextOnEdt.accept(session.renderCtx());
        }
    }

    private static int computeOutputFrameCount(
            final int sceneTotalFrames, final double sceneFps, final double outputFps) {
        if (sceneTotalFrames <= 1 || sceneFps <= 0.0 || outputFps <= 0.0 || Math.abs(outputFps - sceneFps) < 1e-6) {
            return Math.max(1, sceneTotalFrames);
        }
        return Math.max(1, (int) Math.round(sceneTotalFrames * (outputFps / sceneFps)));
    }

    private static int mapOutputFrameToSceneFrame(
            final int outputIndex,
            final int startFrame,
            final int endFrame,
            final double sceneFps,
            final double outputFps) {
        if (outputIndex <= 0) return startFrame;
        if (sceneFps <= 0.0 || outputFps <= 0.0 || Math.abs(outputFps - sceneFps) < 1e-6) {
            return Math.min(endFrame, startFrame + outputIndex);
        }
        final int offset = (int) Math.floor(outputIndex * (sceneFps / outputFps) + 1e-9);
        return Math.min(endFrame, Math.max(startFrame, startFrame + offset));
    }
}
