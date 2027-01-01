package dev.turboism.plugin.atlasnesting.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.junit.jupiter.api.Test;

class BitMaskTest {
    @Test
    void shiftedWordCollisionAndEverySkippedPositionMatchExhaustiveOracle() {
        final Random random = new Random(5019);
        for (int sample = 0; sample < 90; sample++) {
            final int width = new int[] {63, 64, 65, 127, 128, 129, 257}[sample % 7];
            final BitMask board = new BitMask(width, 18);
            final BitMask item = new BitMask(1 + random.nextInt(Math.min(width, 95)), 1 + random.nextInt(8));
            for (int i = 0; i < 25; i++) {
                final int x = random.nextInt(width);
                board.span(random.nextInt(board.height), x, x + random.nextInt(15));
            }
            for (int i = 0; i < 15; i++) {
                final int x = random.nextInt(item.width);
                item.span(random.nextInt(item.height), x, x + random.nextInt(13));
            }
            item.prepare();
            for (int y = 0; y < board.height; y++) {
                for (int length = 1; length <= Math.min(30, width); length++) {
                    int expectedRun = -1;
                    for (int x = 2; x + length <= width; x++) {
                        boolean clear = true;
                        for (int d = 0; d < length; d++) clear &= !board.get(x + d, y);
                        if (clear) {
                            expectedRun = x;
                            break;
                        }
                    }
                    assertEquals(expectedRun, board.clearRun(y, 2, width - 1, length));
                }
            }
            for (int y = 0; y + item.height <= board.height; y++) {
                for (int x = 0; x + item.width <= board.width; x++) {
                    final int skip = board.collisionSkip(item, x, y);
                    final int filtered = board.filterSkip(item, x, y, board.width - item.width);
                    for (int dx = 0; dx < filtered && x + dx + item.width <= width; dx++) {
                        assertTrue(overlap(board, item, x + dx, y), "filter crossed a feasible position");
                    }
                    assertEquals(overlap(board, item, x, y), skip != 0, "sample=" + sample + " x=" + x);
                    for (int dx = 1; dx < skip && x + dx + item.width <= width; dx++) {
                        assertTrue(overlap(board, item, x + dx, y), "skip crossed a feasible position");
                    }
                }
            }
            final int px = random.nextInt(width - item.width + 1), py = 3;
            final boolean[][] expected = new boolean[board.height][width];
            for (int y = 0; y < board.height; y++) {
                for (int x = 0; x < width; x++) {
                    expected[y][x] = board.get(x, y)
                            || (x >= px
                                    && x < px + item.width
                                    && y >= py
                                    && y < py + item.height
                                    && item.get(x - px, y - py));
                }
            }
            board.add(item, px, py);
            for (int y = 0; y < board.height; y++) {
                for (int x = 0; x < width; x++) assertEquals(expected[y][x], board.get(x, y));
                final int length = 1 + random.nextInt(Math.min(30, width));
                int first = -1;
                for (int x = 0; x + length <= width; x++) {
                    boolean clear = true;
                    for (int dx = 0; dx < length; dx++) clear &= !expected[y][x + dx];
                    if (clear) {
                        first = x;
                        break;
                    }
                }
                assertEquals(first, board.clearRun(y, 0, width - 1, length), "cached row after add");
                int last = y;
                while (last + 1 < board.height && java.util.Arrays.equals(expected[y], expected[last + 1])) last++;
                assertEquals(last, board.sameRowEnd(y), "row group after add");
            }
        }
    }

    @Test
    void copyProducesIndependentBitGrid() {
        final BitMask original = new BitMask(130, 12);
        original.span(0, 3, 17);
        original.span(5, 60, 72);
        original.span(11, 120, 129);

        final BitMask cloned = original.copy();
        for (int y = 0; y < original.height; y++) {
            for (int x = 0; x < original.width; x++) {
                assertEquals(original.get(x, y), cloned.get(x, y));
            }
        }

        final BitMask patch = new BitMask(10, 3);
        patch.span(1, 0, 9);
        cloned.add(patch, 20, 2);
        cloned.span(9, 1, 5);

        for (int x = 20; x < 30; x++) {
            assertTrue(cloned.get(x, 3));
            assertEquals(false, original.get(x, 3));
        }
        assertTrue(cloned.get(2, 9));
        assertEquals(false, original.get(2, 9));
    }

    @Test
    void overlapsMatchesExhaustiveOracleAcrossWidthsAndOffsets() {
        final Random random = new Random(8821);
        final int[] widths = {1, 7, 63, 64, 65, 127, 128, 129};
        for (int sample = 0; sample < 80; sample++) {
            final BitMask a = new BitMask(widths[sample % widths.length], 1 + random.nextInt(10));
            final BitMask b = new BitMask(widths[(sample * 3 + 1) % widths.length], 1 + random.nextInt(10));
            for (int i = 0; i < 6; i++) {
                final int x = random.nextInt(a.width);
                a.span(random.nextInt(a.height), x, x + random.nextInt(8));
            }
            for (int i = 0; i < 6; i++) {
                final int x = random.nextInt(b.width);
                b.span(random.nextInt(b.height), x, x + random.nextInt(8));
            }
            for (int trial = 0; trial < 20; trial++) {
                final int ax = random.nextInt(90) - 20;
                final int ay = random.nextInt(20) - 5;
                final int bx = random.nextInt(90) - 20;
                final int by = random.nextInt(20) - 5;
                final boolean expected = overlapsOracle(a, ax, ay, b, bx, by);
                assertEquals(
                        expected,
                        BitMask.overlaps(a, ax, ay, b, bx, by),
                        "sample=" + sample + " trial=" + trial + " a=(" + ax + "," + ay + ") b=(" + bx + "," + by
                                + ")");
                assertEquals(expected, BitMask.overlaps(b, bx, by, a, ax, ay), "overlaps must be symmetric");
            }
        }
    }

    private static boolean overlapsOracle(
            final BitMask a, final int ax, final int ay, final BitMask b, final int bx, final int by) {
        final int x0 = Math.max(ax, bx);
        final int y0 = Math.max(ay, by);
        final int x1 = Math.min(ax + a.width, bx + b.width);
        final int y1 = Math.min(ay + a.height, by + b.height);
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                if (a.get(x - ax, y - ay) && b.get(x - bx, y - by)) return true;
            }
        }
        return false;
    }

    private static boolean overlap(final BitMask board, final BitMask item, final int x, final int y) {
        for (int iy = 0; iy < item.height; iy++) {
            for (int ix = 0; ix < item.width; ix++) if (item.get(ix, iy) && board.get(x + ix, y + iy)) return true;
        }
        return false;
    }
}
