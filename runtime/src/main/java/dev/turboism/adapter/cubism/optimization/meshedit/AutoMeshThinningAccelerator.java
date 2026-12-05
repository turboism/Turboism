package dev.turboism.adapter.cubism.optimization.meshedit;

import dev.turboism.core.runtime.work.FatalErrors;
import java.awt.image.BufferedImage;
import java.awt.image.ComponentSampleModel;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferByte;
import java.awt.image.DataBufferInt;
import java.awt.image.SampleModel;
import java.awt.image.SinglePixelPackedSampleModel;

/**
 * Accelerates Cubism Auto-Mesh Zhang-Suen skeleton thinning with a 1-pixel padded raster,
 * precomputed 8-neighbor lookup tables, and an exact boundary peeling frontier.
 *
 * <p>Visits each deleted pixel and its immediate neighbors rather than rescanning interior regions
 * on every pass, eliminating per-pixel {@link BufferedImage#getRGB}, {@code CColor}, and boxed
 * coordinate allocations while producing bit-identical {@link BufferedImage#TYPE_BYTE_GRAY}
 * output.</p>
 */
public final class AutoMeshThinningAccelerator {

    private static final int WHITE_ARGB = 0xFFFFFFFF;
    private static final byte WHITE_BYTE = (byte) 0xFF;
    private static final byte BLACK_BYTE = 0;
    private static final byte QUEUED_BIT = 2;
    private static final byte WHITE_STATE = 1;

    private static final int NEIGHBOR_COUNT = 8;
    private static final int NEIGHBOR_MASK_TABLE_SIZE = 1 << NEIGHBOR_COUNT;
    private static final int MIN_BLACK_NEIGHBORS = 2;
    private static final int MAX_BLACK_NEIGHBORS = 6;
    private static final int REQUIRED_TRANSITIONS = 1;
    private static final int BIT_NORTH = 1 << 0;
    private static final int BIT_NORTH_EAST = 1 << 1;
    private static final int BIT_EAST = 1 << 2;
    private static final int BIT_SOUTH_EAST = 1 << 3;
    private static final int BIT_SOUTH = 1 << 4;
    private static final int BIT_SOUTH_WEST = 1 << 5;
    private static final int BIT_WEST = 1 << 6;
    private static final int BIT_NORTH_WEST = 1 << 7;
    private static final int ALL_WHITE_MASK = NEIGHBOR_MASK_TABLE_SIZE - 1;

    private static final int BORDER_PADDING = 2;
    private static final int SINGLE_BANK = 1;
    private static final int UNIT_PIXEL_STRIDE = 1;
    private static final int ZERO_OFFSET = 0;

    private static final boolean[] DELETE_PASS_ONE = buildDeleteTable(true);
    private static final boolean[] DELETE_PASS_TWO = buildDeleteTable(false);

    private AutoMeshThinningAccelerator() {}

    /**
     * Executes bit-exact Zhang-Suen thinning for {@code com.live2d.graphics.image.polygonMaker2.w.a}.
     *
     * @param source binary input image whose foreground pixels equal {@code 0xFFFFFFFF}
     * @return thinned {@link BufferedImage#TYPE_BYTE_GRAY} image, or {@code null} to fall back
     */
    public static BufferedImage tryThin(final BufferedImage source) {
        if (source == null) {
            return null;
        }
        try {
            final int width = source.getWidth();
            final int height = source.getHeight();
            if (width <= 0 || height <= 0) {
                return null;
            }
            final int stride = width + BORDER_PADDING;
            final long paddedSizeLong = (long) stride * (height + BORDER_PADDING);
            if (paddedSizeLong > Integer.MAX_VALUE) {
                return null;
            }
            final BufferedImage output = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY);
            final DataBuffer outputBuffer = output.getRaster().getDataBuffer();
            if (!(outputBuffer instanceof DataBufferByte byteBuffer)) {
                return null;
            }
            final byte[] outPixels = byteBuffer.getData();
            final int pixelCount = width * height;
            if (outPixels.length < pixelCount) {
                return null;
            }

            // Use a 1-pixel zero-padded grid so every valid pixel has in-bounds 8-neighbors with
            // zero coordinate division or bounds checks.
            final byte[] grid = new byte[(int) paddedSizeLong];
            final int whiteCount = populatePaddedGrid(source, width, height, stride, grid);
            if (whiteCount == 0) {
                return output;
            }

            int[] frontier = new int[whiteCount];
            int frontierCount = seedInitialBoundary(grid, width, height, stride, frontier);
            if (frontierCount > 0) {
                final int[] toDelete = new int[whiteCount];
                int[] nextFrontier = new int[whiteCount];
                final int[] neighborOffsets = {-stride, -stride + 1, 1, stride + 1, stride, stride - 1, -1, -stride - 1
                };
                boolean changedOne;
                boolean changedTwo;
                do {
                    final int deletedOne =
                            evaluateFrontier(grid, stride, frontier, frontierCount, toDelete, DELETE_PASS_ONE);
                    changedOne = deletedOne > 0;
                    frontierCount = advanceFrontier(
                            grid,
                            stride,
                            frontier,
                            frontierCount,
                            toDelete,
                            deletedOne,
                            nextFrontier,
                            neighborOffsets,
                            DELETE_PASS_TWO);
                    int[] swap = frontier;
                    frontier = nextFrontier;
                    nextFrontier = swap;

                    final int deletedTwo =
                            evaluateFrontier(grid, stride, frontier, frontierCount, toDelete, DELETE_PASS_TWO);
                    changedTwo = deletedTwo > 0;
                    if (changedTwo) {
                        frontierCount = advanceFrontier(
                                grid,
                                stride,
                                frontier,
                                frontierCount,
                                toDelete,
                                deletedTwo,
                                nextFrontier,
                                neighborOffsets,
                                DELETE_PASS_ONE);
                        swap = frontier;
                        frontier = nextFrontier;
                        nextFrontier = swap;
                    } else if (changedOne) {
                        // Keep pixels queued for pass one if pass one still had deletions.
                        frontierCount = advanceFrontier(
                                grid,
                                stride,
                                frontier,
                                frontierCount,
                                toDelete,
                                0,
                                nextFrontier,
                                neighborOffsets,
                                DELETE_PASS_ONE);
                        swap = frontier;
                        frontier = nextFrontier;
                        nextFrontier = swap;
                    }
                } while ((changedOne || changedTwo) && frontierCount > 0);
            }

            writeOutputRaster(grid, width, height, stride, outPixels);
            return output;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static int populatePaddedGrid(
            final BufferedImage source, final int width, final int height, final int stride, final byte[] grid) {
        int whiteCount = 0;
        if (isCompactByteGray(source, width)) {
            final byte[] src = ((DataBufferByte) source.getRaster().getDataBuffer()).getData();
            for (int y = 0; y < height; y++) {
                final int srcRow = y * width;
                final int dstRow = (y + 1) * stride + 1;
                for (int x = 0; x < width; x++) {
                    if (src[srcRow + x] == WHITE_BYTE) {
                        grid[dstRow + x] = WHITE_STATE;
                        whiteCount++;
                    }
                }
            }
            return whiteCount;
        }
        if (isCompactIntArgb(source, width)) {
            final int[] src = ((DataBufferInt) source.getRaster().getDataBuffer()).getData();
            for (int y = 0; y < height; y++) {
                final int srcRow = y * width;
                final int dstRow = (y + 1) * stride + 1;
                for (int x = 0; x < width; x++) {
                    if (src[srcRow + x] == WHITE_ARGB) {
                        grid[dstRow + x] = WHITE_STATE;
                        whiteCount++;
                    }
                }
            }
            return whiteCount;
        }
        final int[] row = new int[width];
        for (int y = 0; y < height; y++) {
            source.getRGB(0, y, width, 1, row, 0, width);
            final int dstRow = (y + 1) * stride + 1;
            for (int x = 0; x < width; x++) {
                if (row[x] == WHITE_ARGB) {
                    grid[dstRow + x] = WHITE_STATE;
                    whiteCount++;
                }
            }
        }
        return whiteCount;
    }

    /** Seeds only pixels that have at least one black 8-neighbor; interior pixels cannot thin yet. */
    private static int seedInitialBoundary(
            final byte[] grid, final int width, final int height, final int stride, final int[] frontier) {
        int count = 0;
        for (int y = 1; y <= height; y++) {
            final int row = y * stride;
            final int end = row + width;
            for (int idx = row + 1; idx <= end; idx++) {
                if (grid[idx] == BLACK_BYTE) {
                    continue;
                }
                final int mask = neighborMask(grid, stride, idx);
                if (mask != ALL_WHITE_MASK) {
                    grid[idx] = WHITE_STATE | QUEUED_BIT;
                    frontier[count++] = idx;
                }
            }
        }
        return count;
    }

    private static int evaluateFrontier(
            final byte[] grid,
            final int stride,
            final int[] frontier,
            final int frontierCount,
            final int[] toDelete,
            final boolean[] deleteLut) {
        int deleteCount = 0;
        for (int i = 0; i < frontierCount; i++) {
            final int idx = frontier[i];
            if ((grid[idx] & WHITE_STATE) == 0) {
                continue;
            }
            if (deleteLut[neighborMask(grid, stride, idx)]) {
                toDelete[deleteCount++] = idx;
            }
        }
        return deleteCount;
    }

    /**
     * Deletes marked pixels and builds the exact candidate frontier for the opposite sub-iteration:
     * surviving pixels that match the opposite pass table plus every surviving 8-neighbor of newly
     * deleted pixels.
     */
    private static int advanceFrontier(
            final byte[] grid,
            final int stride,
            final int[] frontier,
            final int frontierCount,
            final int[] toDelete,
            final int deleteCount,
            final int[] nextFrontier,
            final int[] neighborOffsets,
            final boolean[] oppositeLut) {
        for (int i = 0; i < frontierCount; i++) {
            final int idx = frontier[i];
            grid[idx] &= WHITE_STATE;
        }
        for (int i = 0; i < deleteCount; i++) {
            grid[toDelete[i]] = BLACK_BYTE;
        }
        int nextCount = 0;
        for (int i = 0; i < deleteCount; i++) {
            final int idx = toDelete[i];
            for (int d = 0; d < NEIGHBOR_COUNT; d++) {
                final int nb = idx + neighborOffsets[d];
                if (grid[nb] == WHITE_STATE) {
                    grid[nb] = WHITE_STATE | QUEUED_BIT;
                    nextFrontier[nextCount++] = nb;
                }
            }
        }
        for (int i = 0; i < frontierCount; i++) {
            final int idx = frontier[i];
            if (grid[idx] == WHITE_STATE && oppositeLut[neighborMask(grid, stride, idx)]) {
                grid[idx] = WHITE_STATE | QUEUED_BIT;
                nextFrontier[nextCount++] = idx;
            }
        }
        return nextCount;
    }

    private static int neighborMask(final byte[] grid, final int stride, final int idx) {
        final int northIdx = idx - stride;
        final int southIdx = idx + stride;
        return ((grid[northIdx] & WHITE_STATE) != 0 ? BIT_NORTH : 0)
                | ((grid[northIdx + 1] & WHITE_STATE) != 0 ? BIT_NORTH_EAST : 0)
                | ((grid[idx + 1] & WHITE_STATE) != 0 ? BIT_EAST : 0)
                | ((grid[southIdx + 1] & WHITE_STATE) != 0 ? BIT_SOUTH_EAST : 0)
                | ((grid[southIdx] & WHITE_STATE) != 0 ? BIT_SOUTH : 0)
                | ((grid[southIdx - 1] & WHITE_STATE) != 0 ? BIT_SOUTH_WEST : 0)
                | ((grid[idx - 1] & WHITE_STATE) != 0 ? BIT_WEST : 0)
                | ((grid[northIdx - 1] & WHITE_STATE) != 0 ? BIT_NORTH_WEST : 0);
    }

    private static void writeOutputRaster(
            final byte[] grid, final int width, final int height, final int stride, final byte[] outPixels) {
        for (int y = 0; y < height; y++) {
            final int srcRow = (y + 1) * stride + 1;
            final int dstRow = y * width;
            for (int x = 0; x < width; x++) {
                if ((grid[srcRow + x] & WHITE_STATE) != 0) {
                    outPixels[dstRow + x] = WHITE_BYTE;
                }
            }
        }
    }

    private static boolean isCompactByteGray(final BufferedImage image, final int width) {
        if (image.getType() != BufferedImage.TYPE_BYTE_GRAY) {
            return false;
        }
        final DataBuffer buffer = image.getRaster().getDataBuffer();
        if (!(buffer instanceof DataBufferByte)
                || buffer.getNumBanks() != SINGLE_BANK
                || buffer.getOffset() != ZERO_OFFSET) {
            return false;
        }
        final SampleModel model = image.getRaster().getSampleModel();
        return model instanceof ComponentSampleModel csm
                && csm.getPixelStride() == UNIT_PIXEL_STRIDE
                && csm.getScanlineStride() == width
                && csm.getBandOffsets().length == UNIT_PIXEL_STRIDE
                && csm.getBandOffsets()[0] == ZERO_OFFSET;
    }

    private static boolean isCompactIntArgb(final BufferedImage image, final int width) {
        if (image.getType() != BufferedImage.TYPE_INT_ARGB) {
            return false;
        }
        final DataBuffer buffer = image.getRaster().getDataBuffer();
        if (!(buffer instanceof DataBufferInt)
                || buffer.getNumBanks() != SINGLE_BANK
                || buffer.getOffset() != ZERO_OFFSET) {
            return false;
        }
        final SampleModel model = image.getRaster().getSampleModel();
        return model instanceof SinglePixelPackedSampleModel sppsm && sppsm.getScanlineStride() == width;
    }

    /**
     * Precomputes exact Zhang-Suen deletion flags for all 256 8-neighbor binary configurations.
     */
    private static boolean[] buildDeleteTable(final boolean firstSubIteration) {
        final boolean[] table = new boolean[NEIGHBOR_MASK_TABLE_SIZE];
        for (int mask = 0; mask < NEIGHBOR_MASK_TABLE_SIZE; mask++) {
            final int blackCount = NEIGHBOR_COUNT - Integer.bitCount(mask);
            if (blackCount < MIN_BLACK_NEIGHBORS || blackCount > MAX_BLACK_NEIGHBORS) {
                continue;
            }
            int transitions = 0;
            for (int bit = 0; bit < NEIGHBOR_COUNT; bit++) {
                final boolean currentBlack = (mask & (1 << bit)) == 0;
                final boolean nextWhite = (mask & (1 << ((bit + 1) % NEIGHBOR_COUNT))) != 0;
                if (currentBlack && nextWhite) {
                    transitions++;
                }
            }
            if (transitions != REQUIRED_TRANSITIONS) {
                continue;
            }
            final boolean b0 = (mask & BIT_NORTH) == 0;
            final boolean b2 = (mask & BIT_EAST) == 0;
            final boolean b4 = (mask & BIT_SOUTH) == 0;
            final boolean b6 = (mask & BIT_WEST) == 0;
            if (firstSubIteration) {
                table[mask] = (b0 || b2 || b4) && (b2 || b4 || b6);
            } else {
                table[mask] = (b0 || b2 || b6) && (b0 || b4 || b6);
            }
        }
        return table;
    }
}
