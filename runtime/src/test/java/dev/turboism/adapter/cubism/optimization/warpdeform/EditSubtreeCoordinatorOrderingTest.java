package dev.turboism.adapter.cubism.optimization.warpdeform;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import dev.turboism.adapter.cubism.optimization.warpdeform.engine.EditSubtreeCoordinator;
import org.junit.jupiter.api.Test;

/**
 * Offline ordering contract for the dirty-deformer evaluation list.
 *
 * <p>Deformer indices follow the model's palette order, which is draw order. A child deformer
 * whose palette row sits above its parent therefore carries a lower index than the parent, and
 * the sequential scheduler evaluates the list verbatim. Collecting the dirty set in DAG order
 * keeps every parent ahead of its children so a child is never transformed through the parent's
 * previous deformed grid.</p>
 *
 * <p>{@code rootDirty} marks every deformer that changed directly, so a parent and its child can
 * both carry it. Only a deformer whose parent is not dirty may seed the walk.</p>
 */
final class EditSubtreeCoordinatorOrderingTest {

    @Test
    void parentAndChildBothDirtyInInvertedPaletteOrderKeepsTheParentFirst() {
        // Child warp (index 0) listed above its parent warp (index 1); both changed this frame.
        final int[][] children = {{}, {0}};
        final int[] parents = {1, -1};
        final boolean[] roots = {true, true};
        final boolean[] dirty = {true, true};

        assertArrayEquals(
                new int[] {1, 0},
                EditSubtreeCoordinator.collectDirtyIndicesInDagOrder(children, parents, roots, dirty));
    }

    @Test
    void childListedAboveItsParentIsEvaluatedAfterTheParent() {
        final int[][] children = {{}, {0}};
        final int[] parents = {1, -1};
        final boolean[] roots = {false, true};
        final boolean[] dirty = {true, true};

        assertArrayEquals(
                new int[] {1, 0},
                EditSubtreeCoordinator.collectDirtyIndicesInDagOrder(children, parents, roots, dirty));
    }

    @Test
    void deepChainIsEvaluatedRootFirstRegardlessOfIndexOrder() {
        // Palette order descends the hierarchy: 3 is the root, 0 the deepest child.
        final int[][] children = {{}, {0}, {1}, {2}};
        final int[] parents = {1, 2, 3, -1};
        final boolean[] roots = {false, false, false, true};
        final boolean[] dirty = {true, true, true, true};

        assertArrayEquals(
                new int[] {3, 2, 1, 0},
                EditSubtreeCoordinator.collectDirtyIndicesInDagOrder(children, parents, roots, dirty));
    }

    @Test
    void siblingsStayInPaletteOrderUnderTheirParent() {
        // Root 2 has children 0 and 1, so both palette rows sit above the parent.
        final int[][] children = {{}, {}, {0, 1}, {}};
        final int[] parents = {2, 2, -1, -1};
        final boolean[] roots = {false, false, true, false};
        final boolean[] dirty = {true, true, true, false};

        assertArrayEquals(
                new int[] {2, 0, 1},
                EditSubtreeCoordinator.collectDirtyIndicesInDagOrder(children, parents, roots, dirty));
    }

    @Test
    void cleanDeformersAreDropped() {
        final int[][] children = {{}, {0}, {}, {}};
        final int[] parents = {1, -1, -1, -1};
        final boolean[] roots = {false, true, false, false};
        final boolean[] dirty = {true, true, false, false};

        assertArrayEquals(
                new int[] {1, 0},
                EditSubtreeCoordinator.collectDirtyIndicesInDagOrder(children, parents, roots, dirty));
    }

    @Test
    void nothingDirtyYieldsAnEmptyList() {
        final boolean[] roots = new boolean[3];
        final boolean[] dirty = new boolean[3];

        assertArrayEquals(
                new int[0],
                EditSubtreeCoordinator.collectDirtyIndicesInDagOrder(
                        new int[][] {{}, {}, {}}, new int[] {-1, -1, -1}, roots, dirty));
    }

    @Test
    void dirtyDeformerNoRootReachesFallsBackToNative() {
        // Deformer 0 is dirty but its parent is clean and it is not rootDirty: unexplainable.
        final int[][] children = {{}, {}, {}};
        final int[] parents = {1, -1, -1};
        final boolean[] roots = {false, true, false};
        final boolean[] dirty = {true, true, false};

        assertNull(EditSubtreeCoordinator.collectDirtyIndicesInDagOrder(children, parents, roots, dirty));
    }

    @Test
    void duplicateChildEdgeFallsBackToNative() {
        // Deformer 1 is listed as a child of 0 twice; the walk would visit it twice.
        final int[][] children = {{1, 1}, {}};
        final int[] parents = {-1, 0};
        final boolean[] roots = {true, false};
        final boolean[] dirty = {true, true};

        assertNull(EditSubtreeCoordinator.collectDirtyIndicesInDagOrder(children, parents, roots, dirty));
    }
}
