package dev.turboism.adapter.cubism.command.batch;

import java.nio.file.Path;
import java.util.List;

/**
 * Immutable staged frame-render output for a single scene in a multi-scene video batch export.
 *
 * @param <A> audio track snapshot type captured on the Cubism UI thread
 * @param tempDir temporary directory containing rendered PNG frames for this scene
 * @param outputFile validated destination video file inside the authorized bundle root
 * @param sceneFps native timeline frame rate of the scene
 * @param outputFps target output frame rate for encoding
 * @param startFrame first rendered scene frame index
 * @param sceneTotalFrames total number of frames spanned by the export range
 * @param audioTracks immutable list of captured audio track snapshots
 */
public record StagedVideoScene<A>(
        Path tempDir,
        Path outputFile,
        double sceneFps,
        double outputFps,
        int startFrame,
        int sceneTotalFrames,
        List<A> audioTracks) {
    /**
     * Copies the audio track list defensively so the staged scene remains immutable.
     *
     * @param tempDir temporary directory containing rendered PNG frames for this scene
     * @param outputFile validated destination video file inside the authorized bundle root
     * @param sceneFps native timeline frame rate of the scene
     * @param outputFps target output frame rate for encoding
     * @param startFrame first rendered scene frame index
     * @param sceneTotalFrames total number of frames spanned by the export range
     * @param audioTracks captured audio track snapshots
     */
    public StagedVideoScene {
        audioTracks = audioTracks == null ? List.of() : List.copyOf(audioTracks);
    }
}
