package dev.turboism.adapter.cubism.model;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

/**
 * Shared primitives for Cubism Warp Deformer initialization, Bezier extension Undo capture,
 * Part-tree attachment ownership resolution, and {@code AS_PARENT} canvas bounding-box grid
 * construction.
 *
 * <p>Consumed by both the {@code EditSession} write pipeline ({@code SessionDeformerOps}) and the
 * editor object authoring pipeline ({@code NativeWarpBezierBridge},
 * {@code EditorObjectCreationSupport}, {@code EditorObjectGeometryWriteSupport}) so both paths
 * remain behaviorally identical across all reviewed Cubism Editor versions.</p>
 */
public final class WarpDeformerPrimitives {

    /** Cubism Level-2 Bezier edit level. */
    public static final int EDIT_LEVEL_TWO = 2;

    /** Cubism Level-3 Bezier edit level. */
    public static final int EDIT_LEVEL_THREE = 3;

    /** Conversion-division threshold at or above which Cubism defaults Level-2 Bezier divisions to 3. */
    public static final int HIGH_DETAIL_DIVISION_THRESHOLD = 6;

    /** Default Level-2 Bezier divisions for high-detail warp grids. */
    public static final int HIGH_DETAIL_BEZIER_DIVISIONS = 3;

    /** Default Level-2 Bezier divisions cap for standard warp grids. */
    public static final int DEFAULT_LEVEL_TWO_BEZIER_DIVISIONS = 2;

    /** Default Level-3 Bezier divisions. */
    public static final int DEFAULT_LEVEL_THREE_BEZIER_DIVISIONS = 1;

    /** Append sentinel index matching {@code ACParameterControllableSource.addExtension$default}. */
    public static final int APPEND_EXTENSION_INDEX = -1;

    private static final float DEGENERATE_AXIS_HALF_EXTENT = 0.5f;

    private WarpDeformerPrimitives() {}

    /**
     * Bridge for constructing and attaching {@code CWarpDeformerBezierExtension} instances to a
     * newly created {@code CWarpDeformerSource}.
     */
    public interface BezierExtensionBridge {

        /**
         * Constructs a {@code CWarpDeformerBezierExtension} for {@code warpSource}.
         *
         * @param warpSource host {@code CWarpDeformerSource} instance
         * @param bezierCol horizontal Bezier division count
         * @param bezierRow vertical Bezier division count
         * @param editLevel Bezier edit level ({@code 2} or {@code 3})
         * @return newly constructed {@code CWarpDeformerBezierExtension}
         */
        Object createBezierExtension(Object warpSource, int bezierCol, int bezierRow, int editLevel);

        /**
         * Appends or inserts {@code extension} onto {@code warpSource}.
         *
         * @param warpSource host {@code CWarpDeformerSource} instance
         * @param extension host {@code ACExtension} instance
         * @param index insertion index, or {@link #APPEND_EXTENSION_INDEX} to append
         */
        void addExtension(Object warpSource, Object extension, int index);
    }

    /**
     * Axis-aligned 2D canvas bounding box computed from target objects.
     *
     * @param minX minimum X coordinate
     * @param minY minimum Y coordinate
     * @param maxX maximum X coordinate
     * @param maxY maximum Y coordinate
     */
    public record Bounds2D(float minX, float minY, float maxX, float maxY) {
        /**
         * Validates that all bounds are finite and properly ordered.
         *
         * @param minX minimum X coordinate
         * @param minY minimum Y coordinate
         * @param maxX maximum X coordinate
         * @param maxY maximum Y coordinate
         */
        public Bounds2D {
            if (!Float.isFinite(minX)
                    || !Float.isFinite(minY)
                    || !Float.isFinite(maxX)
                    || !Float.isFinite(maxY)
                    || maxX < minX
                    || maxY < minY) {
                throw new IllegalArgumentException(
                        "Invalid Bounds2D(" + minX + ", " + minY + ", " + maxX + ", " + maxY + ")");
            }
        }
    }

    /**
     * Computes Cubism's default Level-2 Bezier division count for a given conversion division count.
     *
     * @param conversionDivisions warp conversion divisions along one axis
     * @return default Level-2 Bezier division count
     */
    public static int defaultLevelTwoBezierDivisions(final int conversionDivisions) {
        if (conversionDivisions >= HIGH_DETAIL_DIVISION_THRESHOLD) {
            return HIGH_DETAIL_BEZIER_DIVISIONS;
        }
        return Math.max(1, Math.min(conversionDivisions, DEFAULT_LEVEL_TWO_BEZIER_DIVISIONS));
    }

    /**
     * Attaches Cubism's default Level-2 and Level-3 {@code CWarpDeformerBezierExtension} instances
     * to a newly constructed {@code CWarpDeformerSource}.
     *
     * @param bridge verified or reflective host extension bridge
     * @param warpSource host {@code CWarpDeformerSource} instance
     * @param columns horizontal warp conversion divisions
     * @param rows vertical warp conversion divisions
     */
    public static void attachDefaultBezierExtensions(
            final BezierExtensionBridge bridge, final Object warpSource, final int columns, final int rows) {
        Objects.requireNonNull(bridge, "bridge");
        Objects.requireNonNull(warpSource, "warpSource");
        final int levelTwoCols = defaultLevelTwoBezierDivisions(columns);
        final int levelTwoRows = defaultLevelTwoBezierDivisions(rows);
        final Object levelTwo = bridge.createBezierExtension(warpSource, levelTwoCols, levelTwoRows, EDIT_LEVEL_TWO);
        bridge.addExtension(warpSource, levelTwo, APPEND_EXTENSION_INDEX);
        final Object levelThree = bridge.createBezierExtension(
                warpSource,
                DEFAULT_LEVEL_THREE_BEZIER_DIVISIONS,
                DEFAULT_LEVEL_THREE_BEZIER_DIVISIONS,
                EDIT_LEVEL_THREE);
        bridge.addExtension(warpSource, levelThree, APPEND_EXTENSION_INDEX);
    }

    /**
     * Locates the first {@code CWarpDeformerBezierExtension} matching {@code editLevel} in
     * {@code extensions}.
     *
     * @param extensions source extension list (may be null or empty)
     * @param isBezierExtension predicate checking {@code CWarpDeformerBezierExtension} type
     * @param editLevelReader reader returning {@code getEditLevel()} on a matched extension
     * @param editLevel target Bezier edit level (e.g. {@link #EDIT_LEVEL_TWO})
     * @return matching extension, or empty if absent
     */
    public static Optional<Object> findBezierExtension(
            final List<?> extensions,
            final Predicate<Object> isBezierExtension,
            final ToIntFunction<Object> editLevelReader,
            final int editLevel) {
        Objects.requireNonNull(isBezierExtension, "isBezierExtension");
        Objects.requireNonNull(editLevelReader, "editLevelReader");
        if (extensions == null) {
            return Optional.empty();
        }
        for (final Object ext : extensions) {
            if (ext != null && isBezierExtension.test(ext) && editLevelReader.applyAsInt(ext) == editLevel) {
                return Optional.of(ext);
            }
        }
        return Optional.empty();
    }

    /**
     * Creates a {@code SimpleUndo} snapshot for a {@code CWarpDeformerBezierExtension}.
     *
     * <p>Cubism stores Bezier divisions outside {@code WarpDeformerHandler.createUndo_forAllEdit},
     * so any Bezier division mutation must capture a {@code SimpleUndo} directly on the extension
     * instance before mutating {@code bezierCol}/{@code bezierRow}.</p>
     *
     * @param bezierExtension host {@code CWarpDeformerBezierExtension} instance
     * @param label undo entry label
     * @param simpleUndoFactory factory mapping {@code (label, target)} to {@code SimpleUndo}
     * @return created {@code SimpleUndo} instance
     */
    public static Object createBezierExtensionSimpleUndo(
            final Object bezierExtension,
            final String label,
            final BiFunction<String, Object, Object> simpleUndoFactory) {
        Objects.requireNonNull(bezierExtension, "bezierExtension");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(simpleUndoFactory, "simpleUndoFactory");
        return simpleUndoFactory.apply(label, bezierExtension);
    }

    /**
     * Creates and registers a {@code SimpleUndo} snapshot for {@code bezierExtension} prior to
     * mutating Bezier divisions.
     *
     * @param bezierExtension host {@code CWarpDeformerBezierExtension} instance
     * @param label undo entry label
     * @param simpleUndoFactory factory mapping {@code (label, target)} to {@code SimpleUndo}
     * @param undoRegistrar registrar that adds the undo entry to the active edit group
     */
    public static void captureBezierExtensionUndo(
            final Object bezierExtension,
            final String label,
            final BiFunction<String, Object, Object> simpleUndoFactory,
            final Consumer<Object> undoRegistrar) {
        Objects.requireNonNull(undoRegistrar, "undoRegistrar");
        undoRegistrar.accept(createBezierExtensionSimpleUndo(bezierExtension, label, simpleUndoFactory));
    }

    /**
     * Resolves the {@code CPartSource} that should own a newly created deformer.
     *
     * <p>Precedence:
     * <ol>
     *   <li>Explicitly requested {@code explicitPart} when non-null</li>
     *   <li>First target object's owning {@code CPartSource} via {@code targetPartSupplier}</li>
     *   <li>Model root {@code CPartSource} via {@code rootPartSupplier}</li>
     * </ol>
     * Fails closed with {@code missingPartException} when no valid {@code CPartSource} is available.</p>
     *
     * @param explicitPart explicitly requested Part source, or {@code null}
     * @param targetPartSupplier optional supplier returning a target object's Part source, or {@code null}
     * @param rootPartSupplier supplier returning {@code modelSource.rootPart}
     * @param isPartSource predicate validating {@code CPartSource} type
     * @param missingPartException supplier producing the exception when no valid Part is resolved
     * @return resolved {@code CPartSource}
     */
    public static Object resolveAttachmentPart(
            final Object explicitPart,
            final Supplier<Object> targetPartSupplier,
            final Supplier<Object> rootPartSupplier,
            final Predicate<Object> isPartSource,
            final Supplier<? extends RuntimeException> missingPartException) {
        Objects.requireNonNull(rootPartSupplier, "rootPartSupplier");
        Objects.requireNonNull(isPartSource, "isPartSource");
        Objects.requireNonNull(missingPartException, "missingPartException");
        if (explicitPart != null) {
            if (!isPartSource.test(explicitPart)) {
                throw missingPartException.get();
            }
            return explicitPart;
        }
        if (targetPartSupplier != null) {
            final Object targetPart = targetPartSupplier.get();
            if (targetPart != null && isPartSource.test(targetPart)) {
                return targetPart;
            }
        }
        final Object rootPart = rootPartSupplier.get();
        if (rootPart == null || !isPartSource.test(rootPart)) {
            throw missingPartException.get();
        }
        return rootPart;
    }

    /**
     * Computes the union 2D canvas bounding box across a sequence of interleaved XY float arrays.
     *
     * <p>Non-finite coordinate pairs are skipped. If all finite points collapse onto a single X or Y
     * coordinate (for example, a single Rotation Deformer origin), the degenerate axis is expanded
     * symmetrically by {@code 0.5} so the resulting bounding box remains non-degenerate.</p>
     *
     * @param pointArrays iterable of interleaved {@code [x0, y0, x1, y1, ...]} coordinate arrays
     * @return union bounding box, or empty if no finite XY points were supplied
     */
    public static Optional<Bounds2D> computeBounds(final Iterable<float[]> pointArrays) {
        Objects.requireNonNull(pointArrays, "pointArrays");
        float minX = Float.POSITIVE_INFINITY;
        float minY = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY;
        float maxY = Float.NEGATIVE_INFINITY;
        boolean found = false;
        for (final float[] coords : pointArrays) {
            if (coords == null || coords.length < 2) {
                continue;
            }
            final int limit = coords.length - (coords.length % 2);
            for (int i = 0; i < limit; i += 2) {
                final float x = coords[i];
                final float y = coords[i + 1];
                if (!Float.isFinite(x) || !Float.isFinite(y)) {
                    continue;
                }
                if (x < minX) {
                    minX = x;
                }
                if (x > maxX) {
                    maxX = x;
                }
                if (y < minY) {
                    minY = y;
                }
                if (y > maxY) {
                    maxY = y;
                }
                found = true;
            }
        }
        if (!found) {
            return Optional.empty();
        }
        if (minX == maxX) {
            minX -= DEGENERATE_AXIS_HALF_EXTENT;
            maxX += DEGENERATE_AXIS_HALF_EXTENT;
        }
        if (minY == maxY) {
            minY -= DEGENERATE_AXIS_HALF_EXTENT;
            maxY += DEGENERATE_AXIS_HALF_EXTENT;
        }
        return Optional.of(new Bounds2D(minX, minY, maxX, maxY));
    }

    /**
     * Builds an initial row-major XY control-point array for a {@code cols x rows} warp deformer
     * uniformly spanning {@code bounds}, or falling back to {@code [0..1] x [0..1]} when
     * {@code bounds} is empty.
     *
     * @param cols horizontal warp divisions (must be positive)
     * @param rows vertical warp divisions (must be positive)
     * @param bounds optional target canvas bounding box
     * @return interleaved row-major XY float array of length {@code 2 * (cols + 1) * (rows + 1)}
     */
    public static float[] buildInitialWarpPositions(final int cols, final int rows, final Optional<Bounds2D> bounds) {
        if (cols <= 0 || rows <= 0) {
            throw new IllegalArgumentException(
                    "Warp deformer divisions must be positive integers (col=" + cols + ", row=" + rows + ").");
        }
        Objects.requireNonNull(bounds, "bounds");
        final float minX = bounds.map(Bounds2D::minX).orElse(0.0f);
        final float minY = bounds.map(Bounds2D::minY).orElse(0.0f);
        final float maxX = bounds.map(Bounds2D::maxX).orElse(1.0f);
        final float maxY = bounds.map(Bounds2D::maxY).orElse(1.0f);
        final float width = maxX - minX;
        final float height = maxY - minY;
        final int points = (cols + 1) * (rows + 1);
        final float[] positions = new float[points * 2];
        int index = 0;
        for (int row = 0; row <= rows; row++) {
            final float y = minY + height * ((float) row / rows);
            for (int col = 0; col <= cols; col++) {
                positions[index++] = minX + width * ((float) col / cols);
                positions[index++] = y;
            }
        }
        return positions;
    }
}
