package dev.turboism.sdk.cubism.physics;

import dev.turboism.sdk.CubismEditor;

/**
 * Preview workflow contribution for the native Physics Settings group list.
 *
 * @deprecated use {@link dev.turboism.sdk.ui.table.HostTableSurfaceService} to customize host
 *     table headers and batch-update rows from plugin code. Retained for binary compatibility with
 *     existing third-party plugins.
 * @param headerSelectAll the header select all
 * @param retainEnabledGroupsOnReopen the retain enabled groups on reopen
 */
@Deprecated(since = "0.70.19")
@CubismEditor
public record PhysicsEditorContribution(boolean headerSelectAll, boolean retainEnabledGroupsOnReopen) {
    /**
     * Creates a new {@code PhysicsEditorContribution} instance.
     *
     * @param headerSelectAll the header select all
     * @param retainEnabledGroupsOnReopen the retain enabled groups on reopen
     */
    public PhysicsEditorContribution {
        if (!headerSelectAll && !retainEnabledGroupsOnReopen) {
            throw new IllegalArgumentException("physics editor contribution must enable at least one behavior");
        }
    }
}
