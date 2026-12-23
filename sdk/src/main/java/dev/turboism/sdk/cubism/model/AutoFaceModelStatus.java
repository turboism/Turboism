package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Local ONNX inference asset readiness reported by {@link AutoFace#modelStatus()} without
 * triggering network downloads or initializing {@code OrtEnvironment}.
 *
 * @param ready {@code true} when all required local ONNX files are present on disk
 * @param xyModelPresent {@code true} when {@code data/AI/face_deformer_xy.onnx} exists locally
 * @param fourCornerModelPresent {@code true} when {@code data/AI/face_deformer_4corner.onnx} exists locally
 * @param missingModelFiles relative paths of any missing local ONNX model files
 * @param message human-readable readiness summary
 */
@CubismEditor(from = "5.0.00")
public record AutoFaceModelStatus(
        boolean ready,
        boolean xyModelPresent,
        boolean fourCornerModelPresent,
        List<String> missingModelFiles,
        String message) {

    /**
     * Validates non-null fields and defensively copies {@code missingModelFiles}.
     *
     * @param ready the ready value
     * @param xyModelPresent the xyModelPresent value
     * @param fourCornerModelPresent the fourCornerModelPresent value
     * @param missingModelFiles the missingModelFiles value
     * @param message the message value
     */
    public AutoFaceModelStatus {
        Objects.requireNonNull(missingModelFiles, "missingModelFiles");
        missingModelFiles = List.copyOf(missingModelFiles);
        Objects.requireNonNull(message, "message");
    }
}
