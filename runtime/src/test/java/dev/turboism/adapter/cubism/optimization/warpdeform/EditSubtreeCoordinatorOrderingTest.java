package dev.turboism.adapter.cubism.optimization.warpdeform;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

/**
 * Offline ordering contract for the dirty-deformer evaluation list.
 *
 * <p>Deformer indices follow the model's palette order, which is draw order. A child deformer
 * whose palette row sits above its parent therefore carries a lower index than the parent, and
 * the sequential scheduler evaluates the list verbatim. Collecting the dirty set in DAG order
 * keeps every parent ahead of its children so a child is never transformed through the parent's
 * previous deformed grid.</p>
 */
final class EditSubtreeCoordinatorOrderingTest {

    /** Child warp (index 0) listed above its parent warp (index 1) in the palette. */
    private static final int[][] CHILD_ABOVE_PARENT = {{}, {0}};

    @Test
    void childListedAboveItsParentIsEvaluatedAfterTheParent() {
        final boolean[] roots = {false, true};
        final boolean[] dirty = {true, true};

        assertArrayEquals(
                new int[] {1, 0},
                EditSubtreeCoordinator.collectDirtyIndicesInDagOrder(CHILD_ABOVE_PARENT, roots, dirty));
    }

    @Test
    void deepChainIsEvaluatedRootFirstRegardlessOfIndexOrder() {
        // Palette order descends the hierarchy: 3 is the root, 0 the deepest child.
        final int[][] children = {{}, {0}, {1}, {2}};
        final boolean[] roots = {false, false, false, true};
        final boolean[] dirty = {true, true, true, true};

        assertArrayEquals(
                new int[] {3, 2, 1, 0}, EditSubtreeCoordinator.collectDirtyIndicesInDagOrder(children, roots, dirty));
    }

    @Test
    void siblingsStayInPaletteOrderUnderTheirParent() {
        // Root 2 has children 0 and 1, so both palette rows sit above the parent.
        final int[][] children = {{}, {}, {0, 1}, {}};
        final boolean[] roots = {false, false, true, false};
        final boolean[] dirty = {true, true, true, false};

        assertArrayEquals(
                new int[] {2, 0, 1}, EditSubtreeCoordinator.collectDirtyIndicesInDagOrder(children, roots, dirty));
    }

    @Test
    void cleanDeformersAreDropped() {
        final int[][] children = {{}, {2, 0}, {}, {}};
        final boolean[] roots = {false, true, false, false};
        final boolean[] dirty = {true, true, false, false};

        assertArrayEquals(
                new int[] {1, 0}, EditSubtreeCoordinator.collectDirtyIndicesInDagOrder(children, roots, dirty));
    }

    @Test
    void nothingDirtyYieldsAnEmptyList() {
        final boolean[] roots = new boolean[3];
        final boolean[] dirty = new boolean[3];

        assertArrayEquals(
                new int[0], EditSubtreeCoordinator.collectDirtyIndicesInDagOrder(CHILD_ABOVE_PARENT, roots, dirty));
    }

    @Test
    void dirtyDeformerOutsideTheDirtyRootsFallsBackToNative() {
        // Deformer 0 is dirty but no dirty root reaches it: the cached DAG is stale.
        final int[][] children = {{}, {}, {}};
        final boolean[] roots = {false, true, false};
        final boolean[] dirty = {true, true, false};

        assertNull(EditSubtreeCoordinator.collectDirtyIndicesInDagOrder(children, roots, dirty));
    }
}
