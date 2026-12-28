package dev.turboism.adapter.cubism.optimization.meshedit;

import dev.turboism.adapter.cubism.optimization.OptimizationMeshHostNames;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import java.awt.geom.Point2D;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;

/**
 * Accelerates hot Auto-Mesh algorithms in {@code com.live2d.graphics.image.polygonMaker2.t}:
 * close-point merging, cyclic duplicate compaction, 2D Manhattan distance propagation, and
 * separable label dilation.
 */
public final class AutoMeshPolygonMakerAccelerator {

    private static final int SMALL_POINT_MERGE_THRESHOLD = 32;
    private static final int MIN_HASH_TABLE_CAPACITY = 64;
    private static final int HASH_LOAD_FACTOR_NUMERATOR = 2;
    private static final int HASH_CELL_X_MIX = 0x9E3779B1;
    private static final int HASH_CELL_Y_MIX = 0x85EBCA77;
    private static final int NEIGHBOR_OFFSET_MIN = -1;
    private static final int NEIGHBOR_OFFSET_MAX = 1;
    private static final int EMPTY_BUCKET = -1;
    private static final int UNSIGNED_BYTE_MASK = 0xFF;
    private static final int UNSIGNED_SHORT_MASK = 0xFFFF;
    private static final int DEFAULT_MAX_DISTANCE = 250;
    private static final int ZERO_DISTANCE = 0;

    private static final String DIST_FLAG_FIELD = OptimizationMeshHostNames.DIST_FLAG_FIELD;
    private static final String DIST_LABELS_FIELD = OptimizationMeshHostNames.DIST_LABELS_FIELD;
    private static final String DIST_VALUES_FIELD = OptimizationMeshHostNames.DIST_VALUES_FIELD;
    private static final String DIST_WIDTH_FIELD = OptimizationMeshHostNames.DIST_WIDTH_FIELD;
    private static final String DIST_HEIGHT_FIELD = OptimizationMeshHostNames.DIST_HEIGHT_FIELD;
    private static final String DIST_MAX_FIELD = OptimizationMeshHostNames.DIST_MAX_FIELD;

    private static final String MAKER_LABEL_MAP_FIELD = OptimizationMeshHostNames.MAKER_LABEL_MAP_FIELD2;
    private static final String LABEL_MAP_DATA_FIELD = OptimizationMeshHostNames.LABEL_MAP_DATA_FIELD;
    private static final String LABEL_MAP_WIDTH_FIELD = OptimizationMeshHostNames.LABEL_MAP_WIDTH_FIELD;
    private static final String LABEL_MAP_HEIGHT_FIELD = OptimizationMeshHostNames.LABEL_MAP_HEIGHT_FIELD;
    private static final String LABEL_MAP_DIRTY_FIELD = OptimizationMeshHostNames.LABEL_MAP_DIRTY_FIELD;

    private static final ReflectCaches.PerClassCache<DistanceMapBindings> DISTANCE_MAP_BINDINGS =
            ReflectCaches.perClass(type -> {
                return resolveDistanceMapBindings(type);
            });

    private static final ReflectCaches.PerClassCache<PolygonMakerBindings> MAKER_BINDINGS =
            ReflectCaches.perClass(type -> {
                return resolvePolygonMakerBindings(type);
            });

    private static final ReflectCaches.PerClassCache<LabelMapBindings> LABEL_MAP_BINDINGS =
            ReflectCaches.perClass(type -> {
                return resolveLabelMapBindings(type);
            });

    private AutoMeshPolygonMakerAccelerator() {}

    /**
     * Merges points within {@code distance} using an exact spatial hash grid in greedy list order.
     *
     * @param points host list of {@link Point2D} instances modified in place
     * @param distance merge radius threshold
     * @return {@code true} if handled, or {@code false} to fall back to host bytecode
     */
    public static boolean tryMergeClosePoints(final ArrayList<?> points, final double distance) {
        if (points == null || !Double.isFinite(distance)) {
            return false;
        }
        final int count = points.size();
        if (count <= 1 || distance == 0.0) {
            return true;
        }
        final double distSq = distance * distance;
        final double absDist = Math.abs(distance);
        if (!Double.isFinite(distSq) || absDist <= 0.0) {
            return false;
        }

        final Point2D[] pts = new Point2D[count];
        final double[] xs = new double[count];
        final double[] ys = new double[count];
        for (int i = 0; i < count; i++) {
            final Object item = points.get(i);
            if (!(item instanceof Point2D point)) {
                return false;
            }
            final double x = point.getX();
            final double y = point.getY();
            if (!Double.isFinite(x) || !Double.isFinite(y)) {
                return false;
            }
            pts[i] = point;
            xs[i] = x;
            ys[i] = y;
        }

        if (count < SMALL_POINT_MERGE_THRESHOLD) {
            mergeSmallPointSet(pts, xs, ys, count, distSq);
            return true;
        }
        return mergeWithSpatialGrid(pts, xs, ys, count, absDist, distSq);
    }

    /**
     * Removes consecutive equal points in linear time while preserving host cyclic wrap-around
     * semantics when the final surviving point equals the first point.
     *
     * @param points host list modified in place
     * @return {@code true} if handled, or {@code false} to fall back to host bytecode
     */
    public static boolean tryCompactAdjacentDuplicates(final ArrayList<?> points) {
        if (points == null) {
            return false;
        }
        final int size = points.size();
        if (size <= 1) {
            return true;
        }
        // Caller verifies points is an ArrayList before narrowing to ArrayList<Object>.
        @SuppressWarnings("unchecked")
        final ArrayList<Object> list = (ArrayList<Object>) points;
        int write = 1;
        Object prev = list.get(0);
        for (int read = 1; read < size; read++) {
            final Object current = list.get(read);
            if (prev == current || !prev.equals(current)) {
                list.set(write++, current);
                prev = current;
            }
        }
        if (write > 1) {
            final Object first = list.get(0);
            final Object last = list.get(write - 1);
            if (last != first && last.equals(first)) {
                for (int i = 1; i < write; i++) {
                    list.set(i - 1, list.get(i));
                }
                write--;
            }
        }
        if (write < size) {
            list.subList(write, size).clear();
        }
        return true;
    }

    /**
     * Computes the 2D Manhattan distance map for {@code polygonMaker2.t.a(z)} using row-major
     * sweeps over the backing primitive arrays.
     *
     * @param distanceMap host {@code polygonMaker2.z} instance
     * @return {@code true} if handled, or {@code false} to fall back to host bytecode
     */
    public static boolean tryComputeDistanceMap(final Object distanceMap) {
        if (distanceMap == null) {
            return false;
        }
        final DistanceMapBindings bindings = DISTANCE_MAP_BINDINGS.get(distanceMap.getClass());
        if (bindings == null) {
            return false;
        }
        try {
            final int width = bindings.widthField.getInt(distanceMap);
            final int height = bindings.heightField.getInt(distanceMap);
            final boolean propagateLabels = bindings.flagField.getBoolean(distanceMap);
            final byte[] distances = (byte[]) bindings.distancesField.get(distanceMap);
            final short[] labels = (short[]) bindings.labelsField.get(distanceMap);
            if (width <= 0 || height <= 0 || distances == null || labels == null) {
                return false;
            }
            final int total = Math.multiplyExact(width, height);
            if (distances.length < total || labels.length < total) {
                return false;
            }
            final int maxDist = bindings.maxDistance;

            for (int y = 0; y < height; y++) {
                final int row = y * width;
                for (int x = 1; x < width; x++) {
                    final int idx = row + x;
                    final boolean nonZero = (labels[idx] & UNSIGNED_SHORT_MASK) != 0;
                    if (nonZero == propagateLabels) {
                        distances[idx] = (byte) ZERO_DISTANCE;
                    }
                }
                for (int x = 1; x < width; x++) {
                    relaxCell(distances, labels, row + x, row + x - 1, propagateLabels, maxDist);
                }
                for (int x = width - 2; x >= 0; x--) {
                    relaxCell(distances, labels, row + x, row + x + 1, propagateLabels, maxDist);
                }
            }

            for (int y = 1; y < height; y++) {
                final int row = y * width;
                final int prevRow = row - width;
                for (int x = 0; x < width; x++) {
                    relaxCell(distances, labels, row + x, prevRow + x, propagateLabels, maxDist);
                }
            }

            for (int y = height - 2; y >= 0; y--) {
                final int row = y * width;
                final int nextRow = row + width;
                for (int x = 0; x < width; x++) {
                    relaxCell(distances, labels, row + x, nextRow + x, propagateLabels, maxDist);
                }
            }
            return true;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    /**
     * Expands non-zero labels across empty pixels up to {@code radius} in horizontal and vertical
     * passes for {@code polygonMaker2.t.b(int, int, int)}.
     *
     * @param polygonMaker host {@code polygonMaker2.t} instance
     * @param width label map width
     * @param height label map height
     * @param radius expansion radius in pixels
     * @return {@code true} if handled, or {@code false} to fall back to host bytecode
     */
    public static boolean tryExpandLabels(
            final Object polygonMaker, final int width, final int height, final int radius) {
        if (polygonMaker == null || width <= 0 || height <= 0) {
            return false;
        }
        final PolygonMakerBindings makerBindings = MAKER_BINDINGS.get(polygonMaker.getClass());
        if (makerBindings == null) {
            return false;
        }
        try {
            final Object labelMap = makerBindings.labelMapField.get(polygonMaker);
            if (labelMap == null) {
                return false;
            }
            final LabelMapBindings mapBindings = LABEL_MAP_BINDINGS.get(labelMap.getClass());
            if (mapBindings == null) {
                return false;
            }
            final int mapWidth = mapBindings.widthField.getInt(labelMap);
            final int mapHeight = mapBindings.heightField.getInt(labelMap);
            final short[] data = (short[]) mapBindings.dataField.get(labelMap);
            if (data == null || width > mapWidth || height > mapHeight) {
                return false;
            }
            if ((long) mapWidth * mapHeight > data.length) {
                return false;
            }

            boolean modified = false;
            for (int y = 0; y < height; y++) {
                final int row = y * mapWidth;
                int carry = data[row] & UNSIGNED_SHORT_MASK;
                int dist = 0;
                for (int x = 1; x < width; x++) {
                    final int idx = row + x;
                    final int cur = data[idx] & UNSIGNED_SHORT_MASK;
                    if (dist > radius) {
                        dist = 0;
                        carry = cur;
                    } else if (cur == 0 && carry != 0) {
                        data[idx] = (short) carry;
                        modified = true;
                    } else {
                        carry = cur;
                        dist = 0;
                    }
                    dist++;
                }

                carry = data[row + width - 1] & UNSIGNED_SHORT_MASK;
                dist = 0;
                for (int x = width - 2; x >= 0; x--) {
                    final int idx = row + x;
                    final int cur = data[idx] & UNSIGNED_SHORT_MASK;
                    if (dist > radius) {
                        dist = 0;
                        carry = cur;
                    } else if (cur == 0 && carry != 0) {
                        data[idx] = (short) carry;
                        modified = true;
                    } else {
                        carry = cur;
                        dist = 0;
                    }
                    dist++;
                }
            }

            final int[] carryCol = new int[width];
            final int[] distCol = new int[width];
            for (int x = 0; x < width; x++) {
                carryCol[x] = data[x] & UNSIGNED_SHORT_MASK;
            }
            for (int y = 1; y < height; y++) {
                final int row = y * mapWidth;
                for (int x = 0; x < width; x++) {
                    final int idx = row + x;
                    final int cur = data[idx] & UNSIGNED_SHORT_MASK;
                    int dist = distCol[x];
                    int carry = carryCol[x];
                    if (dist > radius) {
                        dist = 0;
                        carry = cur;
                    } else if (cur == 0 && carry != 0) {
                        data[idx] = (short) carry;
                        modified = true;
                    } else {
                        carry = cur;
                        dist = 0;
                    }
                    carryCol[x] = carry;
                    distCol[x] = dist + 1;
                }
            }

            final int lastRow = (height - 1) * mapWidth;
            Arrays.fill(distCol, 0);
            for (int x = 0; x < width; x++) {
                carryCol[x] = data[lastRow + x] & UNSIGNED_SHORT_MASK;
            }
            for (int y = height - 2; y >= 0; y--) {
                final int row = y * mapWidth;
                for (int x = 0; x < width; x++) {
                    final int idx = row + x;
                    final int cur = data[idx] & UNSIGNED_SHORT_MASK;
                    int dist = distCol[x];
                    int carry = carryCol[x];
                    if (dist > radius) {
                        dist = 0;
                        carry = cur;
                    } else if (cur == 0 && carry != 0) {
                        data[idx] = (short) carry;
                        modified = true;
                    } else {
                        carry = cur;
                        dist = 0;
                    }
                    carryCol[x] = carry;
                    distCol[x] = dist + 1;
                }
            }

            if (modified) {
                mapBindings.dirtyField.setBoolean(labelMap, true);
            }
            return true;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    private static void mergeSmallPointSet(
            final Point2D[] pts, final double[] xs, final double[] ys, final int count, final double distSq) {
        final boolean[] removed = new boolean[count];
        for (int i = 0; i < count; i++) {
            if (removed[i]) {
                continue;
            }
            final double px = xs[i];
            final double py = ys[i];
            for (int j = i + 1; j < count; j++) {
                if (removed[j]) {
                    continue;
                }
                final double dx = xs[j] - px;
                final double dy = ys[j] - py;
                if (dx * dx + dy * dy < distSq) {
                    removed[j] = true;
                    pts[j].setLocation(px, py);
                }
            }
        }
    }

    private static boolean mergeWithSpatialGrid(
            final Point2D[] pts,
            final double[] xs,
            final double[] ys,
            final int count,
            final double cellSize,
            final double distSq) {
        final double invCell = 1.0 / cellSize;
        if (!Double.isFinite(invCell)) {
            return false;
        }
        final int[] cellXs = new int[count];
        final int[] cellYs = new int[count];
        for (int i = 0; i < count; i++) {
            final double scaledX = Math.floor(xs[i] * invCell);
            final double scaledY = Math.floor(ys[i] * invCell);
            if (!Double.isFinite(scaledX)
                    || !Double.isFinite(scaledY)
                    || scaledX < Integer.MIN_VALUE + 2
                    || scaledX > Integer.MAX_VALUE - 2
                    || scaledY < Integer.MIN_VALUE + 2
                    || scaledY > Integer.MAX_VALUE - 2) {
                return false;
            }
            cellXs[i] = (int) scaledX;
            cellYs[i] = (int) scaledY;
        }

        int tableSize = MIN_HASH_TABLE_CAPACITY;
        final int targetSize = count * HASH_LOAD_FACTOR_NUMERATOR;
        while (tableSize < targetSize && tableSize > 0) {
            tableSize <<= 1;
        }
        if (tableSize <= 0) {
            return false;
        }
        final int mask = tableSize - 1;
        final int[] bucketHead = new int[tableSize];
        Arrays.fill(bucketHead, EMPTY_BUCKET);
        final int[] nextInBucket = new int[count];

        for (int i = count - 1; i >= 0; i--) {
            final int bucket = hashCell(cellXs[i], cellYs[i]) & mask;
            nextInBucket[i] = bucketHead[bucket];
            bucketHead[bucket] = i;
        }

        final boolean[] removed = new boolean[count];
        for (int i = 0; i < count; i++) {
            if (removed[i]) {
                continue;
            }
            final double px = xs[i];
            final double py = ys[i];
            final int cx = cellXs[i];
            final int cy = cellYs[i];
            for (int dyCell = NEIGHBOR_OFFSET_MIN; dyCell <= NEIGHBOR_OFFSET_MAX; dyCell++) {
                final int ny = cy + dyCell;
                for (int dxCell = NEIGHBOR_OFFSET_MIN; dxCell <= NEIGHBOR_OFFSET_MAX; dxCell++) {
                    final int nx = cx + dxCell;
                    int j = bucketHead[hashCell(nx, ny) & mask];
                    while (j != EMPTY_BUCKET) {
                        if (j > i && !removed[j] && cellXs[j] == nx && cellYs[j] == ny) {
                            final double dx = xs[j] - px;
                            final double dy = ys[j] - py;
                            if (dx * dx + dy * dy < distSq) {
                                removed[j] = true;
                                pts[j].setLocation(px, py);
                            }
                        }
                        j = nextInBucket[j];
                    }
                }
            }
        }
        return true;
    }

    private static int hashCell(final int cx, final int cy) {
        final int h = cx * HASH_CELL_X_MIX ^ cy * HASH_CELL_Y_MIX;
        return h ^ (h >>> 16);
    }

    private static void relaxCell(
            final byte[] distances,
            final short[] labels,
            final int idx,
            final int neighborIdx,
            final boolean propagateLabels,
            final int maxDist) {
        final int cur = distances[idx] & UNSIGNED_BYTE_MASK;
        final int nei = distances[neighborIdx] & UNSIGNED_BYTE_MASK;
        final int candidate = nei + 1;
        if (candidate < cur) {
            distances[idx] = (byte) Math.min(candidate, maxDist);
            if (propagateLabels) {
                labels[idx] = labels[neighborIdx];
            }
        }
    }

    private static DistanceMapBindings resolveDistanceMapBindings(final Class<?> type) {
        try {
            final Field flagField = HostHandleBinder.declaredField(type, DIST_FLAG_FIELD);
            final Field labelsField = HostHandleBinder.declaredField(type, DIST_LABELS_FIELD);
            final Field distancesField = HostHandleBinder.declaredField(type, DIST_VALUES_FIELD);
            final Field widthField = HostHandleBinder.declaredField(type, DIST_WIDTH_FIELD);
            final Field heightField = HostHandleBinder.declaredField(type, DIST_HEIGHT_FIELD);
            flagField.setAccessible(true);
            labelsField.setAccessible(true);
            distancesField.setAccessible(true);
            widthField.setAccessible(true);
            heightField.setAccessible(true);
            int maxDist = DEFAULT_MAX_DISTANCE;
            try {
                final Field maxField = HostHandleBinder.declaredField(type, DIST_MAX_FIELD);
                maxField.setAccessible(true);
                maxDist = maxField.getInt(null);
            } catch (final ReflectiveOperationException ignored) {
                // Keep default clamp when the host constant field is absent.
            }
            if (flagField.getType() != boolean.class
                    || labelsField.getType() != short[].class
                    || distancesField.getType() != byte[].class
                    || widthField.getType() != int.class
                    || heightField.getType() != int.class) {
                return null;
            }
            return new DistanceMapBindings(flagField, labelsField, distancesField, widthField, heightField, maxDist);
        } catch (final ReflectiveOperationException failure) {
            return null;
        }
    }

    private static PolygonMakerBindings resolvePolygonMakerBindings(final Class<?> type) {
        try {
            final Field labelMapField = HostHandleBinder.declaredField(type, MAKER_LABEL_MAP_FIELD);
            labelMapField.setAccessible(true);
            return new PolygonMakerBindings(labelMapField);
        } catch (final ReflectiveOperationException failure) {
            return null;
        }
    }

    private static LabelMapBindings resolveLabelMapBindings(final Class<?> type) {
        try {
            final Field dataField = HostHandleBinder.declaredField(type, LABEL_MAP_DATA_FIELD);
            final Field widthField = HostHandleBinder.declaredField(type, LABEL_MAP_WIDTH_FIELD);
            final Field heightField = HostHandleBinder.declaredField(type, LABEL_MAP_HEIGHT_FIELD);
            final Field dirtyField = HostHandleBinder.declaredField(type, LABEL_MAP_DIRTY_FIELD);
            dataField.setAccessible(true);
            widthField.setAccessible(true);
            heightField.setAccessible(true);
            dirtyField.setAccessible(true);
            if (dataField.getType() != short[].class
                    || widthField.getType() != int.class
                    || heightField.getType() != int.class
                    || dirtyField.getType() != boolean.class) {
                return null;
            }
            return new LabelMapBindings(dataField, widthField, heightField, dirtyField);
        } catch (final ReflectiveOperationException failure) {
            return null;
        }
    }

    private record DistanceMapBindings(
            Field flagField,
            Field labelsField,
            Field distancesField,
            Field widthField,
            Field heightField,
            int maxDistance) {}

    private record PolygonMakerBindings(Field labelMapField) {}

    private record LabelMapBindings(Field dataField, Field widthField, Field heightField, Field dirtyField) {}
}
