package dev.turboism.plugin.skinningweighttools.domain;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.GeometrySpace;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable UI-ready snapshot of the active Cubism model's ArtMeshes and Glues.
 *
 * @param modelId stable Cubism model ID string
 * @param modelName display name of the model
 * @param artMeshes ordered ArtMesh summaries
 * @param glues ordered Glue summaries
 * @param sourcePositionsByMeshId cached source-space vertex positions keyed by ArtMesh ID
 * @param keyformPositionsByMeshId cached current-keyform vertex positions keyed by ArtMesh ID
 */
public record SkinningModelSnapshot(
        String modelId,
        String modelName,
        List<ArtMeshItem> artMeshes,
        List<GlueItem> glues,
        Map<String, List<Point2>> sourcePositionsByMeshId,
        Map<String, List<Point2>> keyformPositionsByMeshId) {

    /**
     * Summary of one ArtMesh selectable in the workbench.
     *
     * @param id ArtMesh ID
     * @param name display name
     * @param vertexCount vertex count, or {@code -1} if geometry was unavailable
     */
    public record ArtMeshItem(String id, String name, int vertexCount) {
        /**
         * Validates fields and normalizes a blank name to the ArtMesh ID.
         *
         * @param id ArtMesh ID
         * @param name display name
         * @param vertexCount vertex count, or {@code -1} if geometry was unavailable
         */
        public ArtMeshItem {
            id = Objects.requireNonNull(id, "id");
            name = name == null || name.isBlank() ? id : name;
        }

        /**
         * Returns a concise display label combining name, ID, and vertex count.
         *
         * @return formatted display text
         */
        public String displayLabel() {
            final String base = name.equals(id) ? id : name + " (" + id + ")";
            return vertexCount >= 0 ? base + " [" + vertexCount + "v]" : base;
        }
    }

    /**
     * Summary of one Glue relation selectable in the workbench.
     *
     * @param id Glue ID
     * @param name display name
     * @param drawableAId first bound ArtMesh ID, or empty when unavailable
     * @param drawableBId second bound ArtMesh ID, or empty when unavailable
     * @param bindingCount vertex binding count, or {@code -1} when unavailable
     */
    public record GlueItem(String id, String name, String drawableAId, String drawableBId, int bindingCount) {
        /**
         * Validates fields and normalizes null or blank values.
         *
         * @param id Glue ID
         * @param name display name
         * @param drawableAId first bound ArtMesh ID, or empty when unavailable
         * @param drawableBId second bound ArtMesh ID, or empty when unavailable
         * @param bindingCount vertex binding count, or {@code -1} when unavailable
         */
        public GlueItem {
            id = Objects.requireNonNull(id, "id");
            name = name == null || name.isBlank() ? id : name;
            drawableAId = drawableAId == null ? "" : drawableAId;
            drawableBId = drawableBId == null ? "" : drawableBId;
        }

        /**
         * Returns whether this Glue touches the specified ArtMesh ID.
         *
         * @param artMeshId ArtMesh ID to check
         * @return {@code true} if {@code artMeshId} matches drawable A or drawable B
         */
        public boolean touchesArtMesh(final String artMeshId) {
            if (artMeshId == null || artMeshId.isBlank()) {
                return false;
            }
            return artMeshId.equals(drawableAId) || artMeshId.equals(drawableBId);
        }

        /**
         * Returns a concise display label showing Glue name, ID, and binding count.
         *
         * @return formatted display text
         */
        public String displayLabel() {
            final String base = name.equals(id) ? id : name + " (" + id + ")";
            final String endpoints = !drawableAId.isEmpty() && !drawableBId.isEmpty()
                    ? " [" + drawableAId + " <-> " + drawableBId + "]"
                    : "";
            final String bindings = bindingCount >= 0 ? " · " + bindingCount : "";
            return base + endpoints + bindings;
        }
    }

    /**
     * Defensively copies all collections and normalizes a blank model name.
     *
     * @param modelId stable Cubism model ID string
     * @param modelName display name of the model
     * @param artMeshes ordered ArtMesh summaries
     * @param glues ordered Glue summaries
     * @param sourcePositionsByMeshId cached source-space vertex positions keyed by ArtMesh ID
     * @param keyformPositionsByMeshId cached current-keyform vertex positions keyed by ArtMesh ID
     */
    public SkinningModelSnapshot {
        modelId = Objects.requireNonNull(modelId, "modelId");
        modelName = modelName == null || modelName.isBlank() ? modelId : modelName;
        artMeshes = artMeshes == null ? List.of() : List.copyOf(artMeshes);
        glues = glues == null ? List.of() : List.copyOf(glues);
        sourcePositionsByMeshId = copyPositionsMap(sourcePositionsByMeshId);
        keyformPositionsByMeshId = copyPositionsMap(keyformPositionsByMeshId);
    }

    /**
     * Captures an immutable metadata-only snapshot from a live {@link CubismModel} inside a
     * thread-confined {@link CubismModel.ReadScope}.
     *
     * <p>Geometry is intentionally omitted so opening or refreshing the workbench on large models
     * avoids eager per-ArtMesh geometry/keyform decoding; single-target vertex coordinates are
     * resolved lazily on dry-run preview via
     * {@link #readTargetVertexPositions(CubismModel, String, GeometrySpace)}.</p>
     *
     * @param model active Cubism model
     * @return immutable metadata snapshot for UI rendering
     */
    public static SkinningModelSnapshot capture(final CubismModel model) {
        Objects.requireNonNull(model, "model");
        try (CubismModel.ReadScope ignored = model.openReadScope()) {
            final String id = model.id().value();
            final String name = safeString(model::name, id);

            final List<Drawable> drawables = safeDrawables(model);
            final List<ArtMeshItem> meshes = new ArrayList<>(drawables.size());
            for (final Drawable drawable : drawables) {
                final String meshId = drawable.id().value();
                final String meshName = safeString(drawable::name, meshId);
                meshes.add(new ArtMeshItem(meshId, meshName, -1));
            }

            final List<Glue> glues = safeGlues(model);
            final List<GlueItem> glueItems = new ArrayList<>(glues.size());
            for (final Glue glue : glues) {
                final String glueId = glue.id().value();
                final String glueName = safeString(glue::name, glueId);
                final String drawA = safeString(() -> glue.drawableAId().value(), "");
                final String drawB = safeString(() -> glue.drawableBId().value(), "");
                final int bindingCount = safeBindingCount(glue);
                glueItems.add(new GlueItem(glueId, glueName, drawA, drawB, bindingCount));
            }

            return new SkinningModelSnapshot(id, name, meshes, glueItems, Map.of(), Map.of());
        }
    }

    /**
     * Reads vertex positions for a single target ArtMesh in the requested {@link GeometrySpace}
     * inside a thread-confined {@link CubismModel.ReadScope}.
     *
     * <p>Only the requested geometry space is queried: {@link GeometrySpace#SOURCE} reads
     * {@code authoringSnapshot().sourceGeometry().positions()} and
     * {@link GeometrySpace#CURRENT_KEYFORM} reads {@code geometry().positions()}.</p>
     *
     * @param model active Cubism model
     * @param artMeshId target ArtMesh ID
     * @param space requested geometry space (defaults to {@link GeometrySpace#SOURCE} if {@code null})
     * @return immutable vertex positions, or empty list when unavailable
     */
    public static List<Point2> readTargetVertexPositions(
            final CubismModel model, final String artMeshId, final GeometrySpace space) {
        if (model == null || artMeshId == null || artMeshId.isBlank()) {
            return List.of();
        }
        final GeometrySpace effective = space == null ? GeometrySpace.SOURCE : space;
        try (CubismModel.ReadScope ignored = model.openReadScope()) {
            final Drawable drawable = safeFindDrawable(model, artMeshId);
            if (drawable == null) {
                return List.of();
            }
            return effective == GeometrySpace.CURRENT_KEYFORM
                    ? readKeyformPositions(drawable)
                    : readSourcePositions(drawable);
        } catch (final RuntimeException ignored) {
            return List.of();
        }
    }

    /**
     * Returns vertex positions for the specified ArtMesh in the requested geometry space.
     *
     * @param artMeshId ArtMesh ID
     * @param space requested geometry space
     * @return vertex positions, or empty list when unavailable
     */
    public List<Point2> vertexPositions(final String artMeshId, final GeometrySpace space) {
        if (artMeshId == null || artMeshId.isBlank()) {
            return List.of();
        }
        final GeometrySpace effective = space == null ? GeometrySpace.SOURCE : space;
        if (effective == GeometrySpace.CURRENT_KEYFORM) {
            final List<Point2> kf = keyformPositionsByMeshId.get(artMeshId);
            if (kf != null && !kf.isEmpty()) {
                return kf;
            }
            return sourcePositionsByMeshId.getOrDefault(artMeshId, List.of());
        }
        final List<Point2> src = sourcePositionsByMeshId.get(artMeshId);
        if (src != null && !src.isEmpty()) {
            return src;
        }
        return keyformPositionsByMeshId.getOrDefault(artMeshId, List.of());
    }

    /**
     * Returns all Glues associated with the given ArtMesh ID, or all Glues when {@code artMeshId} is blank.
     *
     * @param artMeshId ArtMesh ID to filter by
     * @return matching Glues in model order
     */
    public List<GlueItem> gluesForArtMesh(final String artMeshId) {
        if (artMeshId == null || artMeshId.isBlank()) {
            return glues;
        }
        final List<GlueItem> matched = new ArrayList<>();
        for (final GlueItem glue : glues) {
            if (glue.touchesArtMesh(artMeshId)) {
                matched.add(glue);
            }
        }
        return List.copyOf(matched);
    }

    /**
     * Finds an ArtMesh summary by ID.
     *
     * @param artMeshId ArtMesh ID
     * @return matching ArtMesh item if present
     */
    public Optional<ArtMeshItem> findArtMesh(final String artMeshId) {
        if (artMeshId == null || artMeshId.isBlank()) {
            return Optional.empty();
        }
        for (final ArtMeshItem item : artMeshes) {
            if (item.id().equals(artMeshId)) {
                return Optional.of(item);
            }
        }
        return Optional.empty();
    }

    private static Map<String, List<Point2>> copyPositionsMap(final Map<String, List<Point2>> input) {
        if (input == null || input.isEmpty()) {
            return Map.of();
        }
        final Map<String, List<Point2>> copied = new LinkedHashMap<>();
        for (final Map.Entry<String, List<Point2>> entry : input.entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null) {
                copied.put(entry.getKey(), List.copyOf(entry.getValue()));
            }
        }
        return Map.copyOf(copied);
    }

    private static List<Drawable> safeDrawables(final CubismModel model) {
        try {
            return model.drawables().all();
        } catch (final RuntimeException ignored) {
            return List.of();
        }
    }

    private static List<Glue> safeGlues(final CubismModel model) {
        try {
            return model.glues().all();
        } catch (final RuntimeException ignored) {
            return List.of();
        }
    }

    private static Drawable safeFindDrawable(final CubismModel model, final String artMeshId) {
        try {
            return model.drawables().find(new ArtMeshId(artMeshId));
        } catch (final RuntimeException ignored) {
            return null;
        }
    }

    private static List<Point2> readSourcePositions(final Drawable drawable) {
        try {
            final ArtMeshAuthoringSnapshot authoring = drawable.authoringSnapshot();
            final ArtMeshGeometry geometry = authoring != null ? authoring.sourceGeometry() : null;
            return geometry != null ? List.copyOf(geometry.positions()) : List.of();
        } catch (final RuntimeException ignored) {
            return List.of();
        }
    }

    private static List<Point2> readKeyformPositions(final Drawable drawable) {
        try {
            final ArtMeshGeometry geometry = drawable.geometry();
            return geometry != null ? List.copyOf(geometry.positions()) : List.of();
        } catch (final RuntimeException ignored) {
            return List.of();
        }
    }

    private static int safeBindingCount(final Glue glue) {
        try {
            return glue.vertexBindings().size();
        } catch (final RuntimeException ignored) {
            return -1;
        }
    }

    private static String safeString(final java.util.function.Supplier<String> supplier, final String fallback) {
        try {
            final String value = supplier.get();
            return value == null || value.isBlank() ? fallback : value;
        } catch (final RuntimeException ignored) {
            return fallback;
        }
    }
}
