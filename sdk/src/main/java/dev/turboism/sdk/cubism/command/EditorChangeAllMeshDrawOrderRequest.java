package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;

/**
 * Redistributes draw order across all eligible ArtMeshes in the active model in part-tree order
 * without opening a dialog (supported on Cubism Editor 5.2.03 and later).
 *
 * <p>Matches Cubism Editor's native "Change Draw Order (All)" semantics: traverses
 * {@code CModelSource.getRootPart().getChildren()} depth-first, skips sketch parts
 * ({@code CPartSource.isSketch()}) and parts with draw-order groups enabled
 * ({@code CPartSource.getEnableDrawOrderGroup()}) along with their subtrees, computes the centered
 * starting value {@code 500 + (count / 2) * step}, and assigns decreasing values clamped to
 * {@code [0, 1000]} across all keyforms of each ArtMesh.</p>
 *
 * <p>Prefer {@link #autoStep()} or {@link #manualStep(int)} when constructing this request. The
 * legacy component {@code drawOrder} is retained solely for binary and source compatibility and is
 * not used to flatten draw orders to a constant.</p>
 *
 * @param drawOrder legacy base draw order in {@code [0, 1000]} retained for SDK compatibility
 *     (defaults to {@value #DEFAULT_BASE_DRAW_ORDER}; ignored during redistribution)
 * @param stepMode step selection mode ({@link StepMode#AUTO} or {@link StepMode#MANUAL})
 * @param stepValue manual step decrement in {@code [0, 100]} when {@code stepMode} is
 *     {@link StepMode#MANUAL}, or empty when {@code stepMode} is {@link StepMode#AUTO}
 */
@CubismEditor
public record EditorChangeAllMeshDrawOrderRequest(int drawOrder, StepMode stepMode, Optional<Integer> stepValue)
        implements EditorParameterizedRequest {

    /** Minimum valid Cubism draw order value. */
    public static final int MIN_DRAW_ORDER = 0;

    /** Maximum valid Cubism draw order value. */
    public static final int MAX_DRAW_ORDER = 1000;

    /** Native Cubism center base draw order used by {@code 500 + (count / 2) * step}. */
    public static final int DEFAULT_BASE_DRAW_ORDER = 500;

    /** Minimum valid step decrement value. */
    public static final int MIN_STEP_VALUE = 0;

    /** Maximum valid step decrement value matching Cubism's native dialog bound. */
    public static final int MAX_STEP_VALUE = 100;

    /** Step calculation mode for all-mesh draw-order redistribution. */
    @CubismEditor
    public enum StepMode {
        /**
         * Computes the step automatically from the eligible ArtMesh count using Cubism's native
         * piecewise table ({@code <80 -> 10}, {@code <160 -> 5}, {@code <400 -> 2},
         * {@code <800 -> 1}, {@code >=800 -> 0}).
         */
        AUTO,
        /** Uses the caller-supplied {@code stepValue} in {@code [0, 100]}. */
        MANUAL
    }

    /**
     * Validates bounds and mode/step consistency.
     *
     * @param drawOrder legacy base draw order in {@code [0, 1000]}
     * @param stepMode non-null step selection mode
     * @param stepValue optional manual step decrement ({@code null} normalized to
     *     {@link Optional#empty()}); must be empty for {@link StepMode#AUTO} and present in
     *     {@code [0, 100]} for {@link StepMode#MANUAL}
     */
    public EditorChangeAllMeshDrawOrderRequest {
        if (drawOrder < MIN_DRAW_ORDER || drawOrder > MAX_DRAW_ORDER) {
            throw new IllegalArgumentException("drawOrder must be within [0, 1000]");
        }
        stepMode = Objects.requireNonNull(stepMode, "stepMode");
        stepValue = stepValue == null ? Optional.empty() : stepValue;
        if (stepMode == StepMode.AUTO) {
            if (stepValue.isPresent()) {
                throw new IllegalArgumentException("stepValue must be empty when stepMode is AUTO");
            }
        } else {
            if (stepValue.isEmpty()) {
                throw new IllegalArgumentException("stepValue must be present when stepMode is MANUAL");
            }
            final int step = stepValue.get();
            if (step < MIN_STEP_VALUE || step > MAX_STEP_VALUE) {
                throw new IllegalArgumentException("stepValue must be within [0, 100]");
            }
        }
    }

    /**
     * Creates an automatic-step all-mesh draw-order redistribution request.
     */
    public EditorChangeAllMeshDrawOrderRequest() {
        this(DEFAULT_BASE_DRAW_ORDER, StepMode.AUTO, Optional.empty());
    }

    /**
     * Creates a request with an explicit step mode and optional manual step value.
     *
     * @param stepMode non-null step selection mode
     * @param stepValue optional manual step decrement ({@link Optional#empty()} for
     *     {@link StepMode#AUTO}, or a value in {@code [0, 100]} for {@link StepMode#MANUAL})
     */
    public EditorChangeAllMeshDrawOrderRequest(final StepMode stepMode, final Optional<Integer> stepValue) {
        this(DEFAULT_BASE_DRAW_ORDER, stepMode, stepValue);
    }

    /**
     * Legacy single-argument constructor retained for binary and source compatibility.
     *
     * <p>Delegates to {@link StepMode#AUTO} so callers never flatten the entire model to a single
     * constant draw order. Prefer {@link #autoStep()} or {@link #manualStep(int)}.</p>
     *
     * @param drawOrder legacy draw order in {@code [0, 1000]}
     * @deprecated Use {@link #autoStep()} or {@link #manualStep(int)} instead.
     */
    @Deprecated(since = "0.70.20")
    public EditorChangeAllMeshDrawOrderRequest(final int drawOrder) {
        this(drawOrder, StepMode.AUTO, Optional.empty());
    }

    /**
     * Creates a request that redistributes all eligible ArtMeshes using Cubism's automatic
     * piecewise step table.
     *
     * @return automatic-step request
     */
    public static EditorChangeAllMeshDrawOrderRequest autoStep() {
        return new EditorChangeAllMeshDrawOrderRequest(DEFAULT_BASE_DRAW_ORDER, StepMode.AUTO, Optional.empty());
    }

    /**
     * Creates a request that redistributes all eligible ArtMeshes using a manual step decrement.
     *
     * @param stepValue manual step decrement in {@code [0, 100]}
     * @return manual-step request
     */
    public static EditorChangeAllMeshDrawOrderRequest manualStep(final int stepValue) {
        return new EditorChangeAllMeshDrawOrderRequest(
                DEFAULT_BASE_DRAW_ORDER, StepMode.MANUAL, Optional.of(stepValue));
    }

    /**
     * @return {@code true} when this request uses {@link StepMode#AUTO}
     */
    public boolean isAutoStep() {
        return stepMode == StepMode.AUTO;
    }

    /**
     * Computes Cubism's native automatic step decrement for the given eligible ArtMesh count.
     *
     * @param meshCount non-negative count of eligible ArtMeshes
     * @return automatic step value ({@code 10}, {@code 5}, {@code 2}, {@code 1}, or {@code 0})
     */
    public static int resolveAutoStep(final int meshCount) {
        if (meshCount < 0) {
            throw new IllegalArgumentException("meshCount must be non-negative");
        }
        if (meshCount < 80) {
            return 10;
        }
        if (meshCount < 160) {
            return 5;
        }
        if (meshCount < 400) {
            return 2;
        }
        if (meshCount < 800) {
            return 1;
        }
        return 0;
    }

    /**
     * Computes Cubism's native centered starting draw order {@code 500 + (meshCount / 2) * stepValue}.
     *
     * @param meshCount non-negative count of eligible ArtMeshes
     * @param stepValue step decrement in {@code [0, 100]}
     * @return un-clamped starting draw order for the first ArtMesh in part-tree order
     */
    public static int computeCenteredStartValue(final int meshCount, final int stepValue) {
        if (meshCount < 0) {
            throw new IllegalArgumentException("meshCount must be non-negative");
        }
        if (stepValue < MIN_STEP_VALUE || stepValue > MAX_STEP_VALUE) {
            throw new IllegalArgumentException("stepValue must be within [0, 100]");
        }
        return DEFAULT_BASE_DRAW_ORDER + (meshCount / 2) * stepValue;
    }

    /**
     * Resolves the effective step decrement for the given eligible ArtMesh count.
     *
     * @param meshCount non-negative count of eligible ArtMeshes
     * @return resolved step decrement
     */
    public int resolveStepValue(final int meshCount) {
        if (stepMode == StepMode.AUTO) {
            return resolveAutoStep(meshCount);
        }
        if (meshCount < 0) {
            throw new IllegalArgumentException("meshCount must be non-negative");
        }
        return stepValue.orElseThrow();
    }

    /**
     * @return the parameterized command this request drives: change all mesh draw order
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.CHANGE_ALL_MESH_DRAW_ORDER;
    }
}
