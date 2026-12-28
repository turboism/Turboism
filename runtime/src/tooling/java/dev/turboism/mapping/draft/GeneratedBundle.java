package dev.turboism.mapping.draft;

import java.nio.file.Path;

/**
 * Exact candidate bytes plus derived review, diff, and diagnostic files.
 *
 * @param candidatePath destination path for the candidate JSON file
 * @param candidateBytes exact serialized candidate JSON bytes
 * @param reviewPath destination path for the pending review JSON file
 * @param reviewBytes serialized review JSON bytes
 * @param diffPath destination path for the diff presentation JSON file
 * @param diffBytes serialized diff JSON bytes
 * @param diagnosticPath destination path for the diagnostic report JSON file
 * @param diagnosticBytes serialized diagnostic report JSON bytes
 */
public record GeneratedBundle(
        Path candidatePath,
        byte[] candidateBytes,
        Path reviewPath,
        byte[] reviewBytes,
        Path diffPath,
        byte[] diffBytes,
        Path diagnosticPath,
        byte[] diagnosticBytes) {
    /**
     * Defensively copies all byte arrays so the bundle remains immutable.
     *
     * @param candidatePath destination path for the candidate JSON file
     * @param candidateBytes exact serialized candidate JSON bytes
     * @param reviewPath destination path for the pending review JSON file
     * @param reviewBytes serialized review JSON bytes
     * @param diffPath destination path for the diff presentation JSON file
     * @param diffBytes serialized diff JSON bytes
     * @param diagnosticPath destination path for the diagnostic report JSON file
     * @param diagnosticBytes serialized diagnostic report JSON bytes
     */
    public GeneratedBundle {
        candidateBytes = candidateBytes.clone();
        reviewBytes = reviewBytes.clone();
        diffBytes = diffBytes.clone();
        diagnosticBytes = diagnosticBytes.clone();
    }

    /**
     * Returns a defensive copy of the serialized candidate JSON bytes.
     *
     * @return copy of candidate JSON bytes
     */
    @Override
    public byte[] candidateBytes() {
        return candidateBytes.clone();
    }

    /**
     * Returns a defensive copy of the serialized review JSON bytes.
     *
     * @return copy of review JSON bytes
     */
    @Override
    public byte[] reviewBytes() {
        return reviewBytes.clone();
    }

    /**
     * Returns a defensive copy of the serialized diff JSON bytes.
     *
     * @return copy of diff JSON bytes
     */
    @Override
    public byte[] diffBytes() {
        return diffBytes.clone();
    }

    /**
     * Returns a defensive copy of the serialized diagnostic report JSON bytes.
     *
     * @return copy of diagnostic report JSON bytes
     */
    @Override
    public byte[] diagnosticBytes() {
        return diagnosticBytes.clone();
    }
}
