package dev.turboism.sdk.cubism.mirror;

import dev.turboism.sdk.CubismEditor;
import java.util.List;

/**
 * Callback listener receiving live conflict, health, and auto-mapping updates for a Mirror Relation.
 */
@CubismEditor
public interface MirrorRelationListener {
    /**
     * Notifies the plugin that a simultaneous edit of both mirrored objects was blocked and reverted.
     *
     * @param event conflict details identifying both sides
     */
    default void onSimultaneousEditBlocked(final MirrorConflictEvent event) {}

    /**
     * Notifies the plugin that endpoint presence or topological health changed.
     *
     * @param event health transition details
     */
    default void onHealthChanged(final MirrorRelationHealthEvent event) {}

    /**
     * Notifies the plugin when live synchronization resolved new parameter mapping rules.
     *
     * @param relationId relation identifier
     * @param updatedRules complete updated rule list to persist
     */
    default void onParametersAutoMapped(final String relationId, final List<MirrorParameterRule> updatedRules) {}
}
