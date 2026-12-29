package dev.turboism.ui.deformertree;

import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObject;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectType;
import dev.turboism.ui.customtree.CustomTreeSyntheticEntrySupport;
import java.util.Objects;

/**
 * Payload stored as the {@code userObject} of a synthetic Deformer tree row node.
 */
public final class DeformerTreeSyntheticEntry
        extends CustomTreeSyntheticEntrySupport<DeformerTreeCustomObjectType, DeformerTreeCustomObject> {

    /**
     * Creates a synthetic row payload and pre-builds its Swing icon when provided.
     *
     * @param pluginId owning plugin identifier
     * @param object immutable custom object snapshot
     * @param type registered custom object type definition
     */
    public DeformerTreeSyntheticEntry(
            final String pluginId, final DeformerTreeCustomObject object, final DeformerTreeCustomObjectType type) {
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
