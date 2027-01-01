package dev.turboism.adapter.cubism.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Shared coordinator for resampling Cubism Warp Deformer control-point grids across ordinary
 * keyforms, BlendShape morph-target keyforms, and {@code CExtendedInterpolationExtension}
 * keyforms (both normal and morph-target extended keyforms).
 *
 * <p>All host interactions flow through {@link HostBridge}, backed by verified external JSON
 * call-site bundles. Planning pre-validates target divisions and source control-point lengths
 * before any host mutation occurs, ensuring fail-fast behavior with zero partial writes.</p>
 */
public final class WarpDivisionResampler {

    private WarpDivisionResampler() {}

    /**
     * One keyform control-point transition captured for atomic apply, verification, and rollback.
     *
     * @param form host warp keyform instance
     * @param originalPositions cloned pre-mutation control-point coordinates
     * @param nextPositions target control-point coordinates
     * @param extended whether this keyform belongs to {@code CExtendedInterpolationExtension}
     */
    public record FormResize(Object form, float[] originalPositions, float[] nextPositions, boolean extended) {
        /**
         * Validates that the keyform reference and coordinate arrays are non-null.
         *
         * @param form host warp keyform instance
         * @param originalPositions cloned pre-mutation control-point coordinates
         * @param nextPositions target control-point coordinates
         * @param extended whether this keyform belongs to {@code CExtendedInterpolationExtension}
         */
        public FormResize {
            Objects.requireNonNull(form, "form");
            Objects.requireNonNull(originalPositions, "originalPositions");
            Objects.requireNonNull(nextPositions, "nextPositions");
        }
    }

    /**
     * Precomputed warp division resize plan.
     *
     * @param formResizes deduplicated keyform transitions (ordinary, morph, and extended)
     * @param extendedExtensions deduplicated {@code CExtendedInterpolationExtension} instances
     *     whose extended keyforms are modified and therefore require Undo capture
     */
    public record Plan(List<FormResize> formResizes, List<Object> extendedExtensions) {
        /**
         * Defensively copies the resize and extended-extension lists.
         *
         * @param formResizes deduplicated keyform transitions (ordinary, morph, and extended)
         * @param extendedExtensions deduplicated {@code CExtendedInterpolationExtension} instances
         *     whose extended keyforms are modified and therefore require Undo capture
         */
        public Plan {
            formResizes = List.copyOf(Objects.requireNonNull(formResizes, "formResizes"));
            extendedExtensions = List.copyOf(Objects.requireNonNull(extendedExtensions, "extendedExtensions"));
        }
    }

    /**
     * Verified host call-site bridge used by {@link WarpDivisionResampler}.
     */
    public interface HostBridge {

        /**
         * Returns the warp source's stored keyforms (ordinary + BlendShape morph targets).
         *
         * @param source host {@code CWarpDeformerSource} instance
         * @return stored warp keyforms, or an empty list if none are present
         */
        List<?> warpSourceKeyforms(Object source);

        /**
         * Returns the controllable source's extensions, or an empty list if none are available.
         *
         * @param source host {@code CWarpDeformerSource} instance
         * @return source extensions, or an empty list if none are available
         */
        List<?> sourceExtensions(Object source);

        /**
         * Returns whether {@code extension} is a {@code CExtendedInterpolationExtension}.
         *
         * @param extension candidate extension object from the warp source
         * @return {@code true} if {@code extension} is an extended-interpolation extension
         */
        boolean isExtendedInterpolationExtension(Object extension);

        /**
         * Returns whether extended interpolation is currently enabled on {@code extension}.
         *
         * @param extension host {@code CExtendedInterpolationExtension} instance
         * @return {@code true} if extended interpolation is enabled
         */
        boolean isExtendedInterpolationEnabled(Object extension);

        /**
         * Returns normal extended keyforms from {@code CExtendedInterpolationExtension}.
         *
         * @param extension host {@code CExtendedInterpolationExtension} instance
         * @return normal extended warp keyforms, or an empty list if none are present
         */
        List<?> extendedNormalKeyforms(Object extension);

        /**
         * Returns morph-target extended keyforms from {@code CExtendedInterpolationExtension}.
         *
         * @param extension host {@code CExtendedInterpolationExtension} instance
         * @return morph-target extended warp keyforms, or an empty list if none are present
         */
        List<?> extendedMorphKeyforms(Object extension);

        /**
         * Reads the row-major XY control-point array from a warp keyform.
         *
         * @param form host warp keyform instance
         * @return flat row-major XY control-point coordinates, or {@code null} if unavailable
         */
        float[] warpFormPositions(Object form);

        /**
         * Writes the row-major XY control-point array to a warp keyform.
         *
         * @param form host warp keyform instance
         * @param positions flat row-major XY control-point coordinates to assign
         */
        void setWarpFormPositions(Object form, float[] positions);

        /**
         * Marks a warp keyform as updated on the host.
         *
         * @param form host warp keyform instance
         */
        void markFormUpdated(Object form);

        /**
         * Marks the warp deformer source as updated on the host.
         *
         * @param source host {@code CWarpDeformerSource} instance
         */
        void markDeformerSourceUpdated(Object source);

        /** Clears any active control-point sub-selection on the host selector. */
        void clearSubSelection();
    }

    /**
     * Returns the required flat XY coordinate array length for a warp grid of {@code rows x cols}
     * divisions: {@code 2 * (rows + 1) * (cols + 1)}.
     *
     * @param rows division count along the vertical axis
     * @param cols division count along the horizontal axis
     * @return expected coordinate array length
     */
    public static int expectedPositionsLength(final int rows, final int cols) {
        return (rows + 1) * (cols + 1) * 2;
    }

    /**
     * Builds a validated, identity-deduplicated resize plan covering ordinary/morph keyforms from
     * {@code CWarpDeformerSource.getKeyforms()}, extended keyforms from
     * {@code CExtendedInterpolationExtension} (both normal and morph-target lists), and an
     * optional {@code activeForm}.
     *
     * <p>When {@code activeNext} is {@code null}, all collected forms are bilinearly resampled from
     * {@code (oldRows, oldCols)} to {@code (newRows, newCols)}. When {@code activeNext} is
     * non-null, {@code activeForm} (or the sole ordinary keyform when only one exists) receives
     * {@code activeNext}, while all other forms are bilinearly resampled.</p>
     *
     * @param bridge verified host bridge
     * @param source host {@code CWarpDeformerSource}
     * @param activeForm optional active/live warp form
     * @param oldRows current vertical division count
     * @param oldCols current horizontal division count
     * @param newRows target vertical division count
     * @param newCols target horizontal division count
     * @param activeOriginal optional pre-captured positions for {@code activeForm}
     * @param activeNext optional caller-supplied target positions for {@code activeForm}
     * @return precomputed and validated resize plan
     */
    public static Plan planDivisionResample(
            final HostBridge bridge,
            final Object source,
            final Object activeForm,
            final int oldRows,
            final int oldCols,
            final int newRows,
            final int newCols,
            final float[] activeOriginal,
            final float[] activeNext) {
        Objects.requireNonNull(bridge, "bridge");
        Objects.requireNonNull(source, "source");
        if (newRows <= 0 || newCols <= 0) {
            throw new IllegalArgumentException(
                    "Warp deformer divisions must be positive integers (col=" + newCols + ", row=" + newRows + ").");
        }
        if (oldRows <= 0 || oldCols <= 0) {
            throw new IllegalStateException(
                    "Current Warp deformer divisions are invalid (col=" + oldCols + ", row=" + oldRows + ").");
        }
        final int expectedOldLength = expectedPositionsLength(oldRows, oldCols);
        final int expectedNewLength = expectedPositionsLength(newRows, newCols);
        if (activeNext != null && activeNext.length != expectedNewLength) {
            throw new IllegalArgumentException(
                    "Target Warp control-point length does not match target grid dimensions.");
        }

        final List<Object> ordinaryForms = deduplicateIdentity(bridge.warpSourceKeyforms(source));
        final List<Object> seenForms = new ArrayList<>(ordinaryForms);
        final List<FormResize> resizes = new ArrayList<>(ordinaryForms.size() + 4);
        boolean activeIncluded = false;

        for (final Object stored : ordinaryForms) {
            final float[] raw = bridge.warpFormPositions(stored);
            if (raw == null || raw.length != expectedOldLength) {
                throw new IllegalStateException("Stored Warp keyform length does not match source grid dimensions.");
            }
            final float[] oldPos = raw.clone();
            final boolean useCallerNext = activeNext != null && (stored == activeForm || ordinaryForms.size() == 1);
            final float[] nextPos = useCallerNext
                    ? activeNext.clone()
                    : resampleWarpPositions(oldPos, oldRows, oldCols, newRows, newCols);
            resizes.add(new FormResize(stored, oldPos, nextPos, false));
            if (stored == activeForm) {
                activeIncluded = true;
            }
        }

        final List<Object> modifiedExtensions = new ArrayList<>();
        final List<?> extensions = bridge.sourceExtensions(source);
        if (extensions != null) {
            for (final Object ext : extensions) {
                if (ext == null || !bridge.isExtendedInterpolationExtension(ext)) {
                    continue;
                }
                final boolean enabled = bridge.isExtendedInterpolationEnabled(ext);
                boolean extModified = false;
                final List<Object> extCandidates = new ArrayList<>();
                appendNonNull(extCandidates, bridge.extendedNormalKeyforms(ext));
                appendNonNull(extCandidates, bridge.extendedMorphKeyforms(ext));
                for (final Object extForm : extCandidates) {
                    if (containsIdentity(seenForms, extForm)) {
                        continue;
                    }
                    seenForms.add(extForm);
                    final float[] raw = bridge.warpFormPositions(extForm);
                    if (raw == null || raw.length == 0) {
                        if (enabled) {
                            throw new IllegalStateException(
                                    "Extended interpolation Warp keyform length does not match source grid dimensions.");
                        }
                        continue;
                    }
                    if (raw.length != expectedOldLength) {
                        throw new IllegalStateException(
                                "Extended interpolation Warp keyform length does not match source grid dimensions.");
                    }
                    final float[] oldPos = raw.clone();
                    final float[] nextPos = (activeNext != null && extForm == activeForm)
                            ? activeNext.clone()
                            : resampleWarpPositions(oldPos, oldRows, oldCols, newRows, newCols);
                    resizes.add(new FormResize(extForm, oldPos, nextPos, true));
                    extModified = true;
                    if (extForm == activeForm) {
                        activeIncluded = true;
                    }
                }
                if (extModified && !containsIdentity(modifiedExtensions, ext)) {
                    modifiedExtensions.add(ext);
                }
            }
        }

        if (activeForm != null && !activeIncluded) {
            final float[] rawActive = activeOriginal != null ? activeOriginal : bridge.warpFormPositions(activeForm);
            if (rawActive == null || rawActive.length != expectedOldLength) {
                throw new IllegalStateException("Active Warp keyform length does not match source grid dimensions.");
            }
            final float[] orig = rawActive.clone();
            final float[] next = activeNext != null
                    ? activeNext.clone()
                    : resampleWarpPositions(orig, oldRows, oldCols, newRows, newCols);
            resizes.add(new FormResize(activeForm, orig, next, false));
        }

        return new Plan(resizes, modifiedExtensions);
    }

    /**
     * Applies every keyform transition in {@code resizes}, marks each form and the deformer source
     * as updated, and clears sub-selection when requested.
     *
     * @param bridge verified host bridge
     * @param source host {@code CWarpDeformerSource}
     * @param resizes transitions to apply
     * @param useNext {@code true} to write {@link FormResize#nextPositions()}, {@code false} to
     *     restore {@link FormResize#originalPositions()}
     * @param clearSubSelection whether to clear host sub-selection after updating forms
     */
    public static void applyResizes(
            final HostBridge bridge,
            final Object source,
            final List<FormResize> resizes,
            final boolean useNext,
            final boolean clearSubSelection) {
        Objects.requireNonNull(bridge, "bridge");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(resizes, "resizes");
        for (final FormResize entry : resizes) {
            final float[] target = useNext ? entry.nextPositions() : entry.originalPositions();
            bridge.setWarpFormPositions(entry.form(), target.clone());
            bridge.markFormUpdated(entry.form());
        }
        bridge.markDeformerSourceUpdated(source);
        if (clearSubSelection) {
            bridge.clearSubSelection();
        }
    }

    /**
     * Bilinearly resamples row-major Warp control coordinates from one grid resolution to another.
     *
     * @param oldPositions source row-major XY coordinates
     * @param oldRows source vertical division count
     * @param oldCols source horizontal division count
     * @param newRows target vertical division count
     * @param newCols target horizontal division count
     * @return resampled row-major XY coordinates of length {@code 2 * (newRows + 1) * (newCols + 1)}
     */
    public static float[] resampleWarpPositions(
            final float[] oldPositions, final int oldRows, final int oldCols, final int newRows, final int newCols) {
        Objects.requireNonNull(oldPositions, "oldPositions");
        if (oldRows <= 0 || oldCols <= 0 || newRows <= 0 || newCols <= 0) {
            throw new IllegalArgumentException("Warp grid divisions must be positive (old=" + oldCols + "x" + oldRows
                    + ", new=" + newCols + "x" + newRows + ").");
        }
        final int expectedOld = expectedPositionsLength(oldRows, oldCols);
        if (oldPositions.length != expectedOld) {
            throw new IllegalStateException("Warp positions length " + oldPositions.length + " does not match expected "
                    + expectedOld + " for " + oldCols + "x" + oldRows + ".");
        }
        final int oldStride = oldCols + 1;
        final int newStride = newCols + 1;
        final float[] out = new float[(newRows + 1) * newStride * 2];
        for (int r = 0; r <= newRows; r++) {
            final double v = (double) r * oldRows / newRows;
            final int r0 = Math.min(oldRows - 1, Math.max(0, (int) Math.floor(v)));
            final double tv = v - r0;
            for (int c = 0; c <= newCols; c++) {
                final double u = (double) c * oldCols / newCols;
                final int c0 = Math.min(oldCols - 1, Math.max(0, (int) Math.floor(u)));
                final double tu = u - c0;
                final int i00 = (r0 * oldStride + c0) * 2;
                final int i10 = (r0 * oldStride + c0 + 1) * 2;
                final int i01 = ((r0 + 1) * oldStride + c0) * 2;
                final int i11 = ((r0 + 1) * oldStride + c0 + 1) * 2;
                final double x0 = oldPositions[i00] * (1.0 - tu) + oldPositions[i10] * tu;
                final double y0 = oldPositions[i00 + 1] * (1.0 - tu) + oldPositions[i10 + 1] * tu;
                final double x1 = oldPositions[i01] * (1.0 - tu) + oldPositions[i11] * tu;
                final double y1 = oldPositions[i01 + 1] * (1.0 - tu) + oldPositions[i11 + 1] * tu;
                final int dst = (r * newStride + c) * 2;
                out[dst] = (float) (x0 * (1.0 - tv) + x1 * tv);
                out[dst + 1] = (float) (y0 * (1.0 - tv) + y1 * tv);
            }
        }
        return out;
    }

    private static List<Object> deduplicateIdentity(final List<?> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        final List<Object> unique = new ArrayList<>(candidates.size());
        for (final Object candidate : candidates) {
            if (candidate != null && !containsIdentity(unique, candidate)) {
                unique.add(candidate);
            }
        }
        return unique;
    }

    private static void appendNonNull(final List<Object> target, final List<?> source) {
        if (source == null || source.isEmpty()) {
            return;
        }
        for (final Object item : source) {
            if (item != null) {
                target.add(item);
            }
        }
    }

    private static boolean containsIdentity(final List<Object> items, final Object candidate) {
        for (final Object existing : items) {
            if (existing == candidate) {
                return true;
            }
        }
        return false;
    }
}
