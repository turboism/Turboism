package dev.turboism.adapter.cubism.customtree;

import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.mapping.verification.compat.CubismVersionAdapter.VersionFacts;
import java.util.List;

/**
 * Common reviewed per-version host profile view shared by custom-object tree palettes.
 */
public interface CustomTreeHostProfile {

    /**
     * Returns the reviewed Cubism Editor host version string.
     *
     * @return reviewed host version string
     */
    String hostVersion();

    /**
     * Returns the internal class name of the palette controller owner.
     *
     * @return palette owner internal name
     */
    String panelOwner();

    /**
     * Returns the internal class-name prefix covering native tree-table renderer classes.
     *
     * @return tree-table package/class prefix
     */
    String treeTablePrefix();

    /**
     * Returns the obfuscated method name that builds the palette tree model.
     *
     * @return tree builder method name
     */
    String buildTreeMethod();

    /**
     * Returns the JVM method descriptor of {@link #buildTreeMethod()}.
     *
     * @return tree builder method descriptor
     */
    String buildTreeDesc();

    /**
     * Returns the obfuscated method name that attaches the palette tree table.
     *
     * @return table attachment method name
     */
    String attachTableMethod();

    /**
     * Returns the JVM method descriptor of {@link #attachTableMethod()}.
     *
     * @return table attachment method descriptor
     */
    String attachTableDesc();

    /**
     * Returns the internal class name of the palette tree cell renderer.
     *
     * @return tree cell renderer internal name
     */
    String treeCellRendererClass();

    /**
     * Returns the internal class name of the shared Cubism tree-node base class.
     *
     * @return tree-node base class internal name
     */
    String treeNodeBaseClass();

    /**
     * Returns the shared tree-node selector view.
     *
     * @return reviewed tree-node selectors
     */
    TreeNodeSelectors treeNodeSelectors();

    /**
     * Validates that the target-class table declares the exact expected owner classes for a version.
     *
     * @param table target-class table name
     * @param facts reviewed version facts
     * @param expectedDeclared expected declared owner internal names in order
     */
    static void validateDeclaredScope(
            final String table, final VersionFacts facts, final List<String> expectedDeclared) {
        final List<String> declared = facts.classes();
        if (!declared.equals(expectedDeclared)) {
            throw new IllegalStateException(table + " scopes " + declared + " for version " + facts.version()
                    + " but names " + expectedDeclared);
        }
    }

    /**
     * Returns the latest reviewed version key present in the target-class table.
     *
     * @param table target-class table name
     * @return latest reviewed version string, or {@code null} if empty
     */
    static String latestVersion(final String table) {
        String latest = null;
        for (final String version : TargetClassTable.load(table).keySet()) {
            latest = version;
        }
        return latest;
    }
}
