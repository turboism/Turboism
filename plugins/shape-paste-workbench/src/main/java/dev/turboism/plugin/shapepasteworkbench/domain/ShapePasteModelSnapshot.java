package dev.turboism.plugin.shapepasteworkbench.domain;

import dev.turboism.sdk.cubism.model.Alias;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeObjectKind;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable snapshot of selectable shape-paste objects and version capabilities for the active
 * Cubism model.
 *
 * @param modelId stable active model ID
 * @param modelName display name of the active model
 * @param capabilities version-gated feature capabilities for the active host
 * @param objects ordered list of selectable model objects allowed on this host version
 */
public record ShapePasteModelSnapshot(
        String modelId, String modelName, ShapePasteCapabilities capabilities, List<SelectableObject> objects) {

    /**
     * Creates a validated model snapshot.
     *
     * @param modelId stable active model ID
     * @param modelName display name of the active model
     * @param capabilities version-gated feature capabilities for the active host
     * @param objects ordered list of selectable model objects allowed on this host version
     */
    public ShapePasteModelSnapshot {
        modelId = modelId == null ? "" : modelId.trim();
        modelName = modelName == null ? "" : modelName.trim();
        capabilities = Objects.requireNonNull(capabilities, "capabilities");
        objects = List.copyOf(Objects.requireNonNull(objects, "objects"));
    }

    /**
     * One selectable model object entry eligible for shape copy/paste.
     *
     * @param objectId stable Cubism model object ID
     * @param displayName human-readable display name
     * @param kind shape object kind
     */
    public record SelectableObject(String objectId, String displayName, ShapeObjectKind kind) {

        /**
         * Creates a validated selectable object item.
         *
         * @param objectId stable Cubism model object ID
         * @param displayName human-readable display name
         * @param kind shape object kind
         */
        public SelectableObject {
            Objects.requireNonNull(objectId, "objectId");
            Objects.requireNonNull(kind, "kind");
            if (objectId.isBlank()) {
                throw new IllegalArgumentException("objectId must not be blank");
            }
            displayName = (displayName == null || displayName.isBlank()) ? objectId : displayName.trim();
        }

        /**
         * Formats a concise label showing kind tag, name, and ID.
         *
         * @return display label for lists and combo boxes
         */
        public String displayLabel() {
            final String tag = "[" + kind.name() + "] ";
            return displayName.equals(objectId) ? tag + objectId : tag + displayName + " (" + objectId + ")";
        }
    }

    /**
     * Captures a version-filtered snapshot of all shape-pasteable objects from an active
     * {@link CubismModel}.
     *
     * @param model active Cubism model
     * @param capabilities resolved host capabilities
     * @return immutable model snapshot
     */
    public static ShapePasteModelSnapshot capture(final CubismModel model, final ShapePasteCapabilities capabilities) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(capabilities, "capabilities");

        final Map<String, SelectableObject> byId = new LinkedHashMap<>();
        String modelId = "";
        String modelName = "";
        try (CubismModel.ReadScope ignoredScope = model.openReadScope()) {
            try {
                if (model.id() != null && model.id().value() != null) {
                    modelId = model.id().value();
                }
            } catch (final RuntimeException ignored) {
                modelId = "";
            }
            try {
                final String name = model.name();
                modelName = name == null ? "" : name;
            } catch (final RuntimeException ignored) {
                modelName = modelId;
            }

            if (capabilities.isObjectKindAllowed(ShapeObjectKind.ART_MESH)) {
                collectArtMeshes(model, byId);
            }
            if (capabilities.isObjectKindAllowed(ShapeObjectKind.ART_PATH)) {
                collectArtPaths(model, byId);
            }
            if (capabilities.isObjectKindAllowed(ShapeObjectKind.WARP_DEFORMER)) {
                collectWarpDeformers(model, byId);
            }
            if (capabilities.isObjectKindAllowed(ShapeObjectKind.ROTATION_DEFORMER)) {
                collectRotationDeformers(model, byId);
            }
            if (capabilities.isObjectKindAllowed(ShapeObjectKind.PART)) {
                collectParts(model, byId);
            }
            if (capabilities.isObjectKindAllowed(ShapeObjectKind.ALIAS)) {
                collectAliases(model, byId);
            }
        }
        return new ShapePasteModelSnapshot(modelId, modelName, capabilities, new ArrayList<>(byId.values()));
    }

    /**
     * Returns whether an object ID is present in this snapshot.
     *
     * @param objectId candidate object ID
     * @return {@code true} if present
     */
    public boolean containsObjectId(final String objectId) {
        if (objectId == null || objectId.isBlank()) {
            return false;
        }
        for (final SelectableObject obj : objects) {
            if (obj.objectId().equals(objectId)) {
                return true;
            }
        }
        return false;
    }

    private static void collectArtMeshes(final CubismModel model, final Map<String, SelectableObject> byId) {
        try {
            for (final Drawable drawable : model.drawables().all()) {
                if (drawable == null
                        || drawable.id() == null
                        || drawable.id().value().isBlank()) {
                    continue;
                }
                final String id = drawable.id().value();
                byId.putIfAbsent(id, new SelectableObject(id, safeName(drawable::name, id), ShapeObjectKind.ART_MESH));
            }
        } catch (final RuntimeException ignored) {
            // Optional on partial test backends.
        }
    }

    private static void collectArtPaths(final CubismModel model, final Map<String, SelectableObject> byId) {
        try {
            for (final ArtPath path : model.artPaths().all()) {
                if (path == null || path.id() == null || path.id().value().isBlank()) {
                    continue;
                }
                final String id = path.id().value();
                byId.putIfAbsent(id, new SelectableObject(id, safeName(path::name, id), ShapeObjectKind.ART_PATH));
            }
        } catch (final RuntimeException ignored) {
            // Optional on partial test backends.
        }
    }

    private static void collectWarpDeformers(final CubismModel model, final Map<String, SelectableObject> byId) {
        try {
            for (final WarpDeformer deformer : model.warpDeformers().all()) {
                if (deformer == null
                        || deformer.id() == null
                        || deformer.id().value().isBlank()) {
                    continue;
                }
                final String id = deformer.id().value();
                byId.putIfAbsent(
                        id, new SelectableObject(id, safeName(deformer::name, id), ShapeObjectKind.WARP_DEFORMER));
            }
        } catch (final RuntimeException ignored) {
            // Optional on partial test backends.
        }
    }

    private static void collectRotationDeformers(final CubismModel model, final Map<String, SelectableObject> byId) {
        try {
            for (final RotationDeformer deformer : model.rotationDeformers().all()) {
                if (deformer == null
                        || deformer.id() == null
                        || deformer.id().value().isBlank()) {
                    continue;
                }
                final String id = deformer.id().value();
                byId.putIfAbsent(
                        id, new SelectableObject(id, safeName(deformer::name, id), ShapeObjectKind.ROTATION_DEFORMER));
            }
        } catch (final RuntimeException ignored) {
            // Optional on partial test backends.
        }
    }

    private static void collectParts(final CubismModel model, final Map<String, SelectableObject> byId) {
        try {
            for (final Part part : model.parts().all()) {
                if (part == null || part.id() == null || part.id().value().isBlank()) {
                    continue;
                }
                final String id = part.id().value();
                byId.putIfAbsent(id, new SelectableObject(id, safeName(part::name, id), ShapeObjectKind.PART));
            }
        } catch (final RuntimeException ignored) {
            // Optional on partial test backends.
        }
    }

    private static void collectAliases(final CubismModel model, final Map<String, SelectableObject> byId) {
        try {
            for (final Alias alias : model.aliases().all()) {
                if (alias == null || alias.id() == null || alias.id().value().isBlank()) {
                    continue;
                }
                final String id = alias.id().value();
                byId.putIfAbsent(id, new SelectableObject(id, safeName(alias::name, id), ShapeObjectKind.ALIAS));
            }
        } catch (final RuntimeException ignored) {
            // Optional on partial test backends.
        }
    }

    private static String safeName(final java.util.function.Supplier<String> nameSupplier, final String fallback) {
        try {
            final String name = nameSupplier.get();
            return (name == null || name.isBlank()) ? fallback : name.trim();
        } catch (final RuntimeException ignored) {
            return fallback;
        }
    }
}
