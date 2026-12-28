package dev.turboism.sdk.ui.deformertree;

import dev.turboism.sdk.ui.resource.UiRasterImage;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Type definition describing one category of custom objects shown in the Cubism Deformer tree.
 *
 * @param typeId globally unique type identifier (for example {@code dev.turboism.virtual-bone})
 * @param displayName human-readable category label
 * @param defaultIcon optional default row icon used when an object supplies no override
 * @param actions ordered context-menu actions available on objects of this type
 * @param handler interaction handler invoked for user actions on objects of this type
 */
public record DeformerTreeCustomObjectType(
        String typeId,
        String displayName,
        Optional<UiRasterImage> defaultIcon,
        List<DeformerTreeCustomObjectAction> actions,
        DeformerTreeCustomObjectHandler handler) {

    /**
     * Validates identifiers and makes defensive copies of action lists.
     *
     * @param typeId the type ID
     * @param displayName the display name
     * @param defaultIcon the default icon
     * @param actions the actions
     * @param handler the handler
     */
    public DeformerTreeCustomObjectType {
        typeId = DeformerTreeContracts.requireText(typeId, "typeId");
        displayName = DeformerTreeContracts.requireText(displayName, "displayName");
        defaultIcon = Objects.requireNonNull(defaultIcon, "defaultIcon");
        actions = List.copyOf(Objects.requireNonNull(actions, "actions"));
        handler = Objects.requireNonNull(handler, "handler");
    }
}
