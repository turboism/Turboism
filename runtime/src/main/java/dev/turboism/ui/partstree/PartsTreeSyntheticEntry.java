package dev.turboism.ui.partstree;

import dev.turboism.sdk.ui.partstree.PartsTreeCustomObject;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectType;
import dev.turboism.ui.customtree.CustomTreeSyntheticEntrySupport;
import java.util.Objects;

/**
 * Payload stored as the {@code userObject} of a synthetic Parts tree row node.
 */
public final class PartsTreeSyntheticEntry
        extends CustomTreeSyntheticEntrySupport<PartsTreeCustomObjectType, PartsTreeCustomObject> {

    /**
     * Creates a synthetic row payload and pre-builds its Swing icon when provided.
     *
     * @param pluginId owning plugin identifier
     * @param object immutable custom object snapshot
     * @param type registered custom object type definition
     */
    public PartsTreeSyntheticEntry(
            final String pluginId, final PartsTreeCustomObject object, final PartsTreeCustomObjectType type) {
        super(
                pluginId,
                Objects.requireNonNull(object, "object"),
                Objects.requireNonNull(type, "type"),
                object.displayName(),
                object.statusBadge(),
                object.iconOverride(),
                type.defaultIcon());
    }
}
