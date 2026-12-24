package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/**
 * One ArtMesh draw-order update in a batch {@link CubismModel#shiftDrawOrders(List)} call.
 *
 * <p>Resulting draw orders are clamped to Cubism's valid {@code [0, 1000]} range when applied.</p>
 *
 * @param artMeshId target ArtMesh identity
 * @param mode whether {@code value} is a relative delta or an absolute draw order
 * @param value delta or absolute draw-order value
 */
@CubismEditor(from = "5.0.00")
public record DrawOrderShift(ArtMeshId artMeshId, Mode mode, int value) {

    /** Minimum valid Cubism draw order. */
    public static final int MIN_DRAW_ORDER = 0;

    /** Maximum valid Cubism draw order. */
    public static final int MAX_DRAW_ORDER = 1000;

    /** Draw-order update mode. */
    @CubismEditor(from = "5.0.00")
    public enum Mode {
        /** Adds {@code value} to the ArtMesh's current draw order, clamped to {@code [0, 1000]}. */
        RELATIVE_DELTA,
        /** Sets the ArtMesh's draw order to {@code value}, clamped to {@code [0, 1000]}. */
        ABSOLUTE
    }

    /**
     * Validates a {@code DrawOrderShift} entry.
     *
     * @param artMeshId target ArtMesh identity
     * @param mode relative-delta or absolute mode
     * @param value signed delta or target draw order
     */
    public DrawOrderShift {
        artMeshId = Objects.requireNonNull(artMeshId, "artMeshId");
        mode = Objects.requireNonNull(mode, "mode");
    }

    /**
     * Creates a relative-delta draw-order shift for one ArtMesh.
     *
     * @param artMeshId target ArtMesh identity
     * @param delta relative offset to add to the current draw order
     * @return a relative draw-order shift
     */
    public static DrawOrderShift relative(final ArtMeshId artMeshId, final int delta) {
        return new DrawOrderShift(artMeshId, Mode.RELATIVE_DELTA, delta);
    }

    /**
     * Creates an absolute draw-order assignment for one ArtMesh.
     *
     * @param artMeshId target ArtMesh identity
     * @param drawOrder target draw order (clamped to {@code [0, 1000]} when applied)
     * @return an absolute draw-order shift
     */
    public static DrawOrderShift absolute(final ArtMeshId artMeshId, final int drawOrder) {
        return new DrawOrderShift(artMeshId, Mode.ABSOLUTE, drawOrder);
    }

    /**
     * Computes the clamped target draw order for a given current draw order.
     *
     * @param currentDrawOrder the ArtMesh's current draw order
     * @return the clamped draw order in {@code [0, 1000]}
     */
    public int resolve(final int currentDrawOrder) {
        final long raw = mode == Mode.RELATIVE_DELTA ? (long) currentDrawOrder + value : value;
        if (raw < MIN_DRAW_ORDER) {
            return MIN_DRAW_ORDER;
        }
        if (raw > MAX_DRAW_ORDER) {
            return MAX_DRAW_ORDER;
        }
        return (int) raw;
    }

    /**
     * Rejects a batch that names one ArtMesh twice.
     *
     * @param shifts the batch to validate
     * @return the same list, defensively copied
     * @throws IllegalArgumentException when an ArtMesh appears more than once
     */
    public static List<DrawOrderShift> requireUnique(final List<DrawOrderShift> shifts) {
        final List<DrawOrderShift> batch = List.copyOf(Objects.requireNonNull(shifts, "shifts"));
        final HashSet<ArtMeshId> seen = new HashSet<>();
        for (DrawOrderShift shift : batch) {
            if (!seen.add(shift.artMeshId())) {
                throw new IllegalArgumentException("shifts must not repeat an ArtMesh: "
                        + shift.artMeshId().value());
            }
        }
        return batch;
    }
}
