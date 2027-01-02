package dev.turboism.adapter.cubism.command.batch;

import dev.turboism.sdk.cubism.command.EditorVideoExportOptions;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Pure FFmpeg command-line, audio filter-graph, volume-envelope, and temp-directory helpers for
 * single-scene and multi-scene video exports.
 */
public final class MediaExportFfmpegSupport {

    private static final double FPS_EQUALITY_EPSILON = 1e-9;
    private static final double VOLUME_CONSTANT_EPSILON_DB = 1e-4;
    private static final double VOLUME_ENVELOPE_EPSILON_DB = 1e-3;
    private static final double MILLIS_PER_SECOND = 1000.0;
    private static final int ALOOP_MAX_SIZE_SAMPLES = Integer.MAX_VALUE;
    /** Character-length threshold above which FFmpeg filter graphs are written to a script file. */
    public static final int FILTER_COMPLEX_SCRIPT_THRESHOLD = 4096;

    private static final String FILTER_COMPLEX_SCRIPT_FILE_NAME = "filter_complex.txt";
    private static final String DECIMAL_3_FORMAT = "%.3f";
    private static final String DECIMAL_6_FORMAT = "%.6f";
    private static final String VOLUME_DB_FORMAT = "%.3fdB";
    private static final String UNITY_LINEAR_GAIN_EXPRESSION = "1.0";
    private static final int DB_AMPLITUDE_DIVISOR = 20;

    private MediaExportFfmpegSupport() {}

    /**
     * Breakpoint on a track's piecewise-linear volume envelope relative to trimmed audio start.
     *
     * @param timeSec time offset in seconds
     * @param volumeDb gain in decibels
     */
    public record VolumePoint(double timeSec, double volumeDb) {}

    /**
     * Audio track parameters used to build an FFmpeg audio filter graph.
     *
     * @param sourceFile audio source file path
     * @param startFrame unclipped scene start frame of the audio clip
     * @param clippedStartFrame inclusive effective clipped start frame
     * @param clippedEndFrame inclusive effective clipped end frame
     * @param internalOffsetFrames clip internal start offset in frames
     * @param durationFrames clip duration in frames
     * @param repeat whether the clip loops
     * @param volumeDb constant volume in decibels
     * @param volumeEnvelope piecewise-linear volume envelope breakpoints
     */
    public record AudioTrackSpec(
            Path sourceFile,
            int startFrame,
            int clippedStartFrame,
            int clippedEndFrame,
            int internalOffsetFrames,
            int durationFrames,
            boolean repeat,
            double volumeDb,
            List<VolumePoint> volumeEnvelope) {
        /**
         * Defensively copies {@code volumeEnvelope}.
         *
         * @param sourceFile audio source file path
         * @param startFrame unclipped scene start frame of the audio clip
         * @param clippedStartFrame inclusive effective clipped start frame
         * @param clippedEndFrame inclusive effective clipped end frame
         * @param internalOffsetFrames clip internal start offset in frames
         * @param durationFrames clip duration in frames
         * @param repeat whether the clip loops
         * @param volumeDb constant volume in decibels
         * @param volumeEnvelope piecewise-linear volume envelope breakpoints
         */
        public AudioTrackSpec {
            volumeEnvelope = volumeEnvelope == null ? List.of() : List.copyOf(volumeEnvelope);
        }

        /**
         * Creates an unclipped {@code AudioTrackSpec} spanning from {@code startFrame}.
         *
         * @param sourceFile audio source file path
         * @param startFrame scene start frame of the audio clip
         * @param internalOffsetFrames clip internal start offset in frames
         * @param durationFrames clip duration in frames
         * @param repeat whether the clip loops
         * @param volumeDb constant volume in decibels
         * @param volumeEnvelope piecewise-linear volume envelope breakpoints
         */
        public AudioTrackSpec(
                final Path sourceFile,
                final int startFrame,
                final int internalOffsetFrames,
                final int durationFrames,
                final boolean repeat,
                final double volumeDb,
                final List<VolumePoint> volumeEnvelope) {
            this(
                    sourceFile,
                    startFrame,
                    startFrame,
                    defaultClippedEndFrame(startFrame, durationFrames, repeat),
                    internalOffsetFrames,
                    durationFrames,
                    repeat,
                    volumeDb,
                    volumeEnvelope);
        }
    }

    /**
     * Computes the default inclusive end frame for an unclipped audio track.
     *
     * @param startFrame unclipped scene start frame
     * @param durationFrames clip duration in frames
     * @param repeat whether the clip loops
     * @return inclusive end frame, or {@link Integer#MAX_VALUE} when repeating
     */
    public static int defaultClippedEndFrame(final int startFrame, final int durationFrames, final boolean repeat) {
        return repeat
                ? Integer.MAX_VALUE
                : (int) Math.min(Integer.MAX_VALUE, (long) startFrame + Math.max(1, durationFrames) - 1L);
    }

    private static boolean isSameFps(final double sceneFps, final double outputFps) {
        return Math.abs(outputFps - sceneFps) < FPS_EQUALITY_EPSILON;
    }

    /**
     * Computes the number of output frames for a given scene span and output frame rate.
     *
     * @param sceneTotalFrames total frames in the scene range
     * @param sceneFps native scene FPS
     * @param outputFps target output FPS
     * @return positive output frame count
     */
    public static int computeOutputFrameCount(
            final int sceneTotalFrames, final double sceneFps, final double outputFps) {
        final int clampedSceneFrames = Math.max(1, sceneTotalFrames);
        if (sceneFps <= 0.0 || outputFps <= 0.0 || isSameFps(sceneFps, outputFps)) {
            return clampedSceneFrames;
        }
        final double durationSec = clampedSceneFrames / sceneFps;
        return Math.max(1, (int) Math.ceil(durationSec * outputFps - FPS_EQUALITY_EPSILON));
    }

    /**
     * Maps an output frame index to the corresponding scene frame index.
     *
     * @param outputIndex 0-based output frame index
     * @param startFrame inclusive scene start frame
     * @param endFrame inclusive scene end frame
     * @param sceneFps native scene FPS
     * @param outputFps target output FPS
     * @return clamped scene frame index
     */
    public static int mapOutputFrameToSceneFrame(
            final int outputIndex,
            final int startFrame,
            final int endFrame,
            final double sceneFps,
            final double outputFps) {
        if (sceneFps <= 0.0 || outputFps <= 0.0 || isSameFps(sceneFps, outputFps)) {
            return Math.min(endFrame, startFrame + Math.max(0, outputIndex));
        }
        final double timestampSec = Math.max(0, outputIndex) / outputFps;
        final int offset = Math.max(0, (int) Math.floor(timestampSec * sceneFps + FPS_EQUALITY_EPSILON));
        return Math.min(endFrame, startFrame + offset);
    }

    /**
     * Builds the FFmpeg CLI arguments for encoding staged PNG frames and optional audio tracks.
     *
     * @param tempDir temporary directory holding rendered PNG frames
     * @param outputFile destination video path
     * @param outputFps target output FPS
     * @param sceneFps native scene FPS
     * @param startFrame inclusive scene start frame
     * @param sceneTotalFrames total scene frames spanned
     * @param options video export options
     * @param audioTracks audio track specifications (may be empty or {@code null})
     * @return complete FFmpeg command list
     */
    public static List<String> buildVideoEncodeCommand(
            final Path tempDir,
            final Path outputFile,
            final double outputFps,
            final double sceneFps,
            final int startFrame,
            final int sceneTotalFrames,
            final EditorVideoExportOptions options,
            final List<AudioTrackSpec> audioTracks) {
        final List<String> cmd = new ArrayList<>();
        cmd.add("ffmpeg");
        cmd.add("-y");
        cmd.add("-framerate");
        cmd.add(String.format(Locale.ROOT, DECIMAL_3_FORMAT, outputFps));
        cmd.add("-i");
        cmd.add(tempDir.resolve("frame_%06d.png").toString());

        final boolean hasAudio = audioTracks != null && !audioTracks.isEmpty();
        if (hasAudio) {
            for (final AudioTrackSpec track : audioTracks) {
                cmd.add("-i");
                cmd.add(track.sourceFile().toAbsolutePath().normalize().toString());
            }
            final int outputFrameCount = computeOutputFrameCount(sceneTotalFrames, sceneFps, outputFps);
            final double outputDurationSec = outputFrameCount / outputFps;
            final String filterGraph =
                    buildAudioFilterComplex(audioTracks, sceneFps, startFrame, sceneTotalFrames, outputDurationSec);
            if (filterGraph.length() > FILTER_COMPLEX_SCRIPT_THRESHOLD) {
                final Path scriptFile = tempDir.resolve(FILTER_COMPLEX_SCRIPT_FILE_NAME);
                try {
                    Files.createDirectories(tempDir);
                    Files.writeString(scriptFile, filterGraph, StandardCharsets.UTF_8);
                } catch (IOException ex) {
                    throw new UncheckedIOException(ex);
                }
                cmd.add("-filter_complex_script");
                cmd.add(scriptFile.toString());
            } else {
                cmd.add("-filter_complex");
                cmd.add(filterGraph);
            }
            cmd.add("-map");
            cmd.add("0:v");
            cmd.add("-map");
            cmd.add("[aout]");
        }

        final int crf = Math.max(0, Math.min(51, 51 - (options.quality() * 51) / 100));
        switch (options.format()) {
            case MP4 -> {
                cmd.add("-c:v");
                cmd.add("libx264");
                cmd.add("-pix_fmt");
                cmd.add("yuv420p");
                cmd.add("-crf");
                cmd.add(Integer.toString(crf));
                if (hasAudio) {
                    cmd.add("-c:a");
                    cmd.add("aac");
                    cmd.add("-b:a");
                    cmd.add("192k");
                }
            }
            case MOV -> {
                cmd.add("-c:v");
                cmd.add(options.transparentBackground() ? "qtrle" : "prores_ks");
                cmd.add("-pix_fmt");
                cmd.add(options.transparentBackground() ? "argb" : "yuva444p10le");
                if (hasAudio) {
                    cmd.add("-c:a");
                    cmd.add("aac");
                    cmd.add("-b:a");
                    cmd.add("192k");
                }
            }
            case WEBM -> {
                cmd.add("-c:v");
                cmd.add("libvpx-vp9");
                cmd.add("-pix_fmt");
                cmd.add(options.transparentBackground() ? "yuva420p" : "yuv420p");
                cmd.add("-crf");
                cmd.add(Integer.toString(crf));
                cmd.add("-b:v");
                cmd.add("0");
                if (hasAudio) {
                    cmd.add("-c:a");
                    cmd.add("libopus");
                    cmd.add("-b:a");
                    cmd.add("192k");
                }
            }
        }
        cmd.add(outputFile.toString());
        return cmd;
    }

    /**
     * Builds the FFmpeg {@code -filter_complex} audio mixing graph.
     *
     * @param audioTracks audio track specifications
     * @param fps scene frame rate
     * @param exportStartFrame inclusive export start frame
     * @param totalFrames total scene frames
     * @param outputDurationSec target output duration in seconds
     * @return FFmpeg filter-complex string
     */
    public static String buildAudioFilterComplex(
            final List<AudioTrackSpec> audioTracks,
            final double fps,
            final int exportStartFrame,
            final int totalFrames,
            final double outputDurationSec) {
        final String totalDurationFormatted = formatSeconds(outputDurationSec);
        final StringBuilder graph = new StringBuilder();
        final int exportEndFrame = exportStartFrame + Math.max(1, totalFrames) - 1;
        for (int i = 0; i < audioTracks.size(); i++) {
            final AudioTrackSpec track = audioTracks.get(i);
            final int inputIdx = i + 1;
            final int offsetFrames = Math.max(0, track.internalOffsetFrames());
            final int clipFrames = Math.max(1, track.durationFrames());
            final int windowStartFrame = Math.max(track.startFrame(), track.clippedStartFrame());
            final int activeStartFrame = Math.max(exportStartFrame, windowStartFrame);
            final int maxEndFrame = track.repeat()
                    ? track.clippedEndFrame()
                    : (int) Math.min(
                            track.clippedEndFrame(),
                            Math.min(Integer.MAX_VALUE, (long) track.startFrame() + clipFrames - 1L));
            final int activeEndFrame = Math.min(exportEndFrame, maxEndFrame);
            final int relStartFrames = Math.max(0, activeStartFrame - exportStartFrame);
            final long delayMs = relStartFrames > 0 ? Math.round((relStartFrames / fps) * MILLIS_PER_SECOND) : 0L;
            final int preRollFrames = Math.max(0, activeStartFrame - track.startFrame());
            final int playFrames = Math.max(1, activeEndFrame - activeStartFrame + 1);

            graph.append('[').append(inputIdx).append(":a]");
            if (track.repeat()) {
                final double offsetSec = offsetFrames / fps;
                final double clipSec = clipFrames / fps;
                final double playSec = playFrames / fps;
                graph.append("atrim=start=")
                        .append(formatSeconds(offsetSec))
                        .append(":duration=")
                        .append(formatSeconds(clipSec))
                        .append(",asetpts=PTS-STARTPTS,aloop=loop=-1:size=")
                        .append(ALOOP_MAX_SIZE_SAMPLES);
                final int loopPreRollFrames = preRollFrames > 0 ? Math.floorMod(preRollFrames, clipFrames) : 0;
                if (loopPreRollFrames > 0) {
                    final double preRollSec = loopPreRollFrames / fps;
                    graph.append(",atrim=start=")
                            .append(formatSeconds(preRollSec))
                            .append(":duration=")
                            .append(formatSeconds(playSec))
                            .append(",asetpts=PTS-STARTPTS");
                } else {
                    graph.append(",atrim=duration=")
                            .append(formatSeconds(playSec))
                            .append(",asetpts=PTS-STARTPTS");
                }
            } else {
                final double trimStartSec = (offsetFrames + preRollFrames) / fps;
                final double trimDurationSec = playFrames / fps;
                graph.append("atrim=start=")
                        .append(formatSeconds(trimStartSec))
                        .append(":duration=")
                        .append(formatSeconds(trimDurationSec))
                        .append(",asetpts=PTS-STARTPTS");
            }
            if (track.volumeEnvelope().size() >= 2) {
                graph.append(",volume=eval=frame:volume='")
                        .append(buildPiecewiseVolumeExpression(track.volumeEnvelope()))
                        .append('\'');
            } else {
                graph.append(",volume=").append(String.format(Locale.ROOT, VOLUME_DB_FORMAT, track.volumeDb()));
            }
            if (delayMs > 0L) {
                graph.append(",adelay=").append(delayMs).append(":all=1");
            }
            graph.append("[a").append(i).append("];");
        }
        if (audioTracks.size() == 1) {
            graph.append("[a0]apad=whole_dur=")
                    .append(totalDurationFormatted)
                    .append(",atrim=duration=")
                    .append(totalDurationFormatted)
                    .append(",asetpts=PTS-STARTPTS[aout]");
        } else {
            for (int i = 0; i < audioTracks.size(); i++) {
                graph.append("[a").append(i).append(']');
            }
            graph.append("amix=inputs=")
                    .append(audioTracks.size())
                    .append(":duration=longest:dropout_transition=0:normalize=0,apad=whole_dur=")
                    .append(totalDurationFormatted)
                    .append(",atrim=duration=")
                    .append(totalDurationFormatted)
                    .append(",asetpts=PTS-STARTPTS[aout]");
        }
        return graph.toString();
    }

    /**
     * Builds an FFmpeg piecewise-linear volume expression from decibel breakpoints.
     *
     * @param points ordered volume envelope breakpoints
     * @return FFmpeg linear gain expression
     */
    public static String buildPiecewiseVolumeExpression(final List<VolumePoint> points) {
        if (points.isEmpty()) {
            return UNITY_LINEAR_GAIN_EXPRESSION;
        }
        if (points.size() == 1) {
            return "pow(10,("
                    + String.format(Locale.ROOT, DECIMAL_3_FORMAT, points.get(0).volumeDb()) + ")/"
                    + DB_AMPLITUDE_DIVISOR + ")";
        }
        final StringBuilder dbExpr = new StringBuilder();
        final int segmentCount = points.size() - 1;
        for (int i = 0; i < segmentCount; i++) {
            final VolumePoint p0 = points.get(i);
            final VolumePoint p1 = points.get(i + 1);
            dbExpr.append("if(lt(t,").append(formatSeconds(p1.timeSec())).append("),");
            final double dt = p1.timeSec() - p0.timeSec();
            final double dDb = p1.volumeDb() - p0.volumeDb();
            if (dt <= 0.0 || Math.abs(dDb) <= VOLUME_CONSTANT_EPSILON_DB) {
                dbExpr.append(String.format(Locale.ROOT, DECIMAL_3_FORMAT, p0.volumeDb()));
            } else {
                final double slope = dDb / dt;
                dbExpr.append(String.format(Locale.ROOT, DECIMAL_3_FORMAT, p0.volumeDb()));
                if (slope >= 0.0) {
                    dbExpr.append('+').append(String.format(Locale.ROOT, DECIMAL_6_FORMAT, slope));
                } else {
                    dbExpr.append(String.format(Locale.ROOT, DECIMAL_6_FORMAT, slope));
                }
                dbExpr.append("*(t-").append(formatSeconds(p0.timeSec())).append(')');
            }
            dbExpr.append(',');
        }
        dbExpr.append(String.format(
                Locale.ROOT, DECIMAL_3_FORMAT, points.get(points.size() - 1).volumeDb()));
        for (int i = 0; i < segmentCount; i++) {
            dbExpr.append(')');
        }
        return "pow(10,(" + dbExpr + ")/" + DB_AMPLITUDE_DIVISOR + ")";
    }

    /**
     * Compresses sampled per-frame decibel values into a collinear piecewise-linear envelope.
     *
     * @param samples per-frame volume samples in decibels
     * @param sceneFps native scene FPS
     * @return immutable list of kept breakpoints
     */
    public static List<VolumePoint> compressCollinearEnvelope(final double[] samples, final double sceneFps) {
        if (samples.length == 0) {
            return List.of();
        }
        if (samples.length == 1) {
            return List.of(new VolumePoint(0.0, samples[0]));
        }
        final List<Integer> keptIndices = new ArrayList<>();
        keptIndices.add(0);
        int anchorIndex = 0;
        for (int i = 1; i < samples.length - 1; i++) {
            final double y0 = samples[anchorIndex];
            final double yNext = samples[i + 1];
            final double expected = y0 + (yNext - y0) * ((double) (i - anchorIndex) / (double) ((i + 1) - anchorIndex));
            if (Math.abs(samples[i] - expected) > VOLUME_ENVELOPE_EPSILON_DB) {
                keptIndices.add(i);
                anchorIndex = i;
            }
        }
        keptIndices.add(samples.length - 1);
        final List<VolumePoint> points = new ArrayList<>(keptIndices.size());
        for (final int index : keptIndices) {
            points.add(new VolumePoint(index / sceneFps, samples[index]));
        }
        return List.copyOf(points);
    }

    /** Outcome of launching and waiting for an FFmpeg subprocess. */
    public enum FfmpegRunStatus {
        /** FFmpeg exited with status code {@code 0}. */
        EXECUTED,
        /** FFmpeg binary could not be launched. */
        UNAVAILABLE,
        /** FFmpeg timed out, was interrupted, or exited with a non-zero status. */
        FAILED
    }

    /**
     * Executes an FFmpeg command with bounded timeout and discarded output.
     *
     * @param ffmpegCmd argv list for {@link ProcessBuilder}
     * @param timeoutSeconds maximum seconds to wait before forcibly destroying the process
     * @return execution outcome status
     */
    public static FfmpegRunStatus runFfmpegEncode(final List<String> ffmpegCmd, final long timeoutSeconds) {
        try {
            final Process process;
            try {
                process = new ProcessBuilder(ffmpegCmd)
                        .redirectErrorStream(true)
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .start();
            } catch (IOException launchFailure) {
                return FfmpegRunStatus.UNAVAILABLE;
            }
            final boolean finished = process.waitFor(timeoutSeconds, java.util.concurrent.TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return FfmpegRunStatus.FAILED;
            }
            return process.exitValue() == 0 ? FfmpegRunStatus.EXECUTED : FfmpegRunStatus.FAILED;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return FfmpegRunStatus.FAILED;
        } catch (RuntimeException failure) {
            return FfmpegRunStatus.FAILED;
        }
    }

    /**
     * Deletes a temporary directory tree on a best-effort basis without throwing.
     *
     * @param directory directory to delete recursively
     */
    public static void deleteDirectoryQuietly(final Path directory) {
        try (var stream = Files.walk(directory)) {
            stream.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // best-effort temp cleanup
                }
            });
        } catch (IOException ignored) {
            // best-effort temp cleanup
        }
    }

    /**
     * Resolved constant volume and optional piecewise volume envelope for an audio track.
     *
     * @param constantDb constant or initial volume in dB
     * @param envelope compressed volume envelope points (empty when constant)
     */
    public record ResolvedTrackVolume(double constantDb, List<VolumePoint> envelope) {
        /**
         * Defensively copies {@code envelope}.
         *
         * @param constantDb constant or initial volume in dB
         * @param envelope compressed volume envelope points
         */
        public ResolvedTrackVolume {
            envelope = envelope == null ? List.of() : List.copyOf(envelope);
        }
    }

    /**
     * Clamps a volume value in decibels to the supported FFmpeg audio filter range {@code [-96, 24]}.
     *
     * @param volumeDb raw volume in dB
     * @return clamped volume in dB
     */
    public static double clampVolumeDb(final double volumeDb) {
        return Math.max(-96.0, Math.min(24.0, volumeDb));
    }

    /**
     * Samples a keyframed audio volume attribute across {@code [activeStartFrame, activeEndFrame]}
     * and compresses collinear segments when the volume varies beyond the constant-volume epsilon.
     *
     * @param keyFrames host volume keyframe indices (may be {@code null})
     * @param activeStartFrame inclusive active start frame
     * @param activeEndFrame inclusive active end frame
     * @param nestedFrameShift frame shift from nested scene tracks
     * @param sceneFps native scene FPS
     * @param frameVolumeEvaluator evaluates clamped volume in dB for a given frame index
     * @return resolved constant volume and optional envelope
     */
    public static ResolvedTrackVolume resolveTrackVolume(
            final int[] keyFrames,
            final int activeStartFrame,
            final int activeEndFrame,
            final int nestedFrameShift,
            final double sceneFps,
            final java.util.function.IntToDoubleFunction frameVolumeEvaluator) {
        if (keyFrames != null && keyFrames.length > 1 && activeEndFrame > activeStartFrame) {
            final int sampleCount = activeEndFrame - activeStartFrame + 1;
            final double[] samples = new double[sampleCount];
            double minDb = Double.POSITIVE_INFINITY;
            double maxDb = Double.NEGATIVE_INFINITY;
            for (int offset = 0; offset < sampleCount; offset++) {
                final double value = frameVolumeEvaluator.applyAsDouble((activeStartFrame + offset) - nestedFrameShift);
                samples[offset] = value;
                if (value < minDb) minDb = value;
                if (value > maxDb) maxDb = value;
            }
            if (maxDb - minDb > 1e-4) {
                return new ResolvedTrackVolume(samples[0], compressCollinearEnvelope(samples, sceneFps));
            }
            return new ResolvedTrackVolume(samples[0], List.of());
        }
        return new ResolvedTrackVolume(
                frameVolumeEvaluator.applyAsDouble(activeStartFrame - nestedFrameShift), List.of());
    }

    private static String formatSeconds(final double seconds) {
        return String.format(Locale.ROOT, DECIMAL_6_FORMAT, Math.max(0.0, seconds));
    }
}
