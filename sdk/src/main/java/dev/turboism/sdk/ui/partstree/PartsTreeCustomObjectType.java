package dev.turboism.sdk.ui.partstree;

import dev.turboism.sdk.ui.resource.UiRasterImage;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Type definition describing one category of custom objects shown in the Cubism Parts tree.
 *
 * @param typeId globally unique type identifier (for example {@code dev.turboism.mirror-relation})
 * @param displayName human-readable category label
 * @param defaultIcon optional default row icon used when an object supplies no override
 * @param actions ordered context-menu actions available on objects of this type
 * @param handler interaction handler invoked for user actions on objects of this type
 */
public record PartsTreeCustomObjectType(
        String typeId,
        String displayName,
        Optional<UiRasterImage> defaultIcon,
        List<PartsTreeCustomObjectAction> actions,
        PartsTreeCustomObjectHandler handler) {

    /**
     * Validates identifiers and makes defensive copies of action lists.
     */
    public PartsTreeCustomObjectType {
        typeId = requireText(typeId, "typeId");
        displayName = requireText(displayName, "displayName");
        defaultIcon = Objects.requireNonNull(defaultIcon, "defaultIcon");
        actions = List.copyOf(Objects.requireNonNull(actions, "actions"));
        handler = Objects.requireNonNull(handler, "handler");
    }

    private static String requireText(final String value, final String fieldName) {
        Objects.requireNonNull(value, fieldName);
        final String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        return trimmed;
    }
}
