package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;

/**
 * Redistributes draw order across all keyforms of the currently selected ArtMeshes in part-tree
 * order without opening a dialog (supported on Cubism Editor 5.2.03 and later).
 *
 * <p>Starting at {@link #startValue()} ({@code drawOrder}), each selected ArtMesh in part-tree
 * depth-first order receives {@code clamp(currentValue, 0, 1000)} across all of its keyforms,
 * followed by {@code currentValue -= stepValue}. Passing {@code stepValue = 0} explicitly aligns
 * all selected ArtMeshes to {@code startValue}.</p>
 *
 * @param drawOrder starting draw order ({@code startValue}) in {@code [0, 1000]}
 * @param stepValue per-mesh decrement in {@code [0, 100]}; {@code 0} aligns all selected meshes to
 *     the same value
 */
@CubismEditor
public record EditorChangeMeshDrawOrderRequest(int drawOrder, int stepValue) implements EditorParameterizedRequest {

    /** Minimum valid Cubism draw order value. */
    public static final int MIN_DRAW_ORDER = 0;

    /** Maximum valid Cubism draw order value. */
    public static final int MAX_DRAW_ORDER = 1000;

    /** Minimum valid step decrement value ({@code 0} aligns selected meshes to the same value). */
    public static final int MIN_STEP_VALUE = 0;

    /** Maximum valid step decrement value matching Cubism's native dialog bound. */
    public static final int MAX_STEP_VALUE = 100;

    /**
     * Validates that the starting draw order is within {@code [0, 1000]} and the step value is
     * within {@code [0, 100]}.
     *
     * @param drawOrder starting draw order in {@code [0, 1000]}
     * @param stepValue per-mesh decrement in {@code [0, 100]}
     */
    public EditorChangeMeshDrawOrderRequest {
        if (drawOrder < MIN_DRAW_ORDER || drawOrder > MAX_DRAW_ORDER) {
            throw new IllegalArgumentException("startValue must be within [0, 1000]");
        }
        if (stepValue < MIN_STEP_VALUE || stepValue > MAX_STEP_VALUE) {
            throw new IllegalArgumentException("stepValue must be within [0, 100]");
        }
    }

    /**
     * Backward-compatible single-argument constructor that aligns all selected ArtMeshes to
     * {@code drawOrder} ({@code stepValue = 0}).
     *
     * @param drawOrder target draw order in {@code [0, 1000]}
     */
    public EditorChangeMeshDrawOrderRequest(final int drawOrder) {
        this(drawOrder, 0);
    }

    /**
     * Creates a request to redistribute the currently selected ArtMeshes starting at
     * {@code startValue} and decrementing by {@code stepValue} per mesh in part-tree order.
     *
     * @param startValue starting draw order in {@code [0, 1000]}
     * @param stepValue per-mesh decrement in {@code [0, 100]}
     * @return validated selected-mesh draw-order request
     */
    public static EditorChangeMeshDrawOrderRequest of(final int startValue, final int stepValue) {
        return new EditorChangeMeshDrawOrderRequest(startValue, stepValue);
    }

    /**
     * @return starting draw order in {@code [0, 1000]} (alias for {@link #drawOrder()})
     */
    public int startValue() {
        return drawOrder;
    }

    /**
     * @return the parameterized command this request drives: change selected mesh draw order
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.CHANGE_MESH_DRAW_ORDER;
    }
}
