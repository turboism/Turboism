package dev.turboism.plugin.modelimport3d.planner;

import dev.turboism.plugin.modelimport3d.model.EmbeddedBaseColorTexture;
import dev.turboism.plugin.modelimport3d.model.SurfaceProjection;
import dev.turboism.plugin.modelimport3d.reader.GlbSurfaceReader;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;

/** Candidate fixed-index packing of original source triangles. Centroid Z ordering
 * is not an occlusion proof and this plan is not admitted by SurfaceImport.
 * Slots are keyed by source surface/index; numerical position or UV equality never
 * welds seams or instances. Different appearances and native vertex limits split runs.
 */
public final class SurfaceFixedIndexPlan {
    private SurfaceFixedIndexPlan() {}

    /** Slot for 3D model import. */
    public record Slot(int surface, int vertex) {}

    /** Triangle for 3D model import. */
    public record Triangle(int surface, int triangle, double centerZ) {}

    /** Appearance for 3D model import. */
    public record Appearance(
            int material,
            boolean doubleSided,
            boolean reflected,
            List<Double> color,
            EmbeddedBaseColorTexture texture) {
        /**
         * Creates a new {@code Appearance} instance.
         *
         * @param material the material
         * @param doubleSided the double sided
         * @param reflected the reflected
         * @param color the color
         * @param texture the texture
         */
        public Appearance {
            color = List.copyOf(color);
        }
    }

    /** Patch for 3D model import. */
    public record Patch(
            int id,
            Appearance appearance,
            List<Slot> slots,
            List<Triangle> triangles,
            List<SurfaceProjection.Vertex> positions,
            List<Point2> uvs,
            List<Integer> indices) {
        /**
         * Creates a new {@code Patch} instance.
         *
         * @param id the id
         * @param appearance the appearance
         * @param slots the slots
         * @param triangles the triangles
         * @param positions the positions
         * @param uvs the uvs
         * @param indices the indices
         */
        public Patch {
            slots = List.copyOf(slots);
            triangles = List.copyOf(triangles);
            positions = List.copyOf(positions);
            uvs = List.copyOf(uvs);
            indices = List.copyOf(indices);
        }
    }

    /** Plan for 3D model import. */
    public record Plan(List<Patch> patches, long expandedSlots, long indices) {
        /**
         * Creates a new {@code Plan} instance.
         *
         * @param patches the patches
         * @param expandedSlots the expanded slots
         * @param indices the indices
         */
        public Plan {
            patches = List.copyOf(patches);
        }
    }

    /** Budget for 3D model import. */
    public record Budget(int verticesPerPatch, int patches, long expandedSlots, long indices) {
        /**
         * Creates a new {@code Budget} instance.
         *
         * @param verticesPerPatch the vertices per patch
         * @param patches the patches
         * @param expandedSlots the expanded slots
         * @param indices the indices
         */
        public Budget {
            require(
                    verticesPerPatch >= 3
                            && verticesPerPatch <= 65535
                            && patches > 0
                            && patches <= 4096
                            && expandedSlots >= 3
                            && expandedSlots <= 200000
                            && indices >= 3
                            && indices <= 600000,
                    "fixed-index allocation budget");
        }
    }

    /**
     * Returns or handles compile.
     *
     * @param surfaces the surfaces
     * @param budget the budget
     * @return the compile result
     */
    public static Plan compile(List<GlbSurfaceReader.Surface> surfaces, Budget budget) {
        surfaces = List.copyOf(surfaces);
        require(!surfaces.isEmpty(), "nonempty source required");
        var triangles = new ArrayList<Triangle>();
        long totalIndices = 0;
        for (int surface = 0; surface < surfaces.size(); surface++) {
            var source = surfaces.get(surface);
            require(source.indices().size() % 3 == 0, "source triangle indices");
            totalIndices = Math.addExact(totalIndices, source.indices().size());
            require(totalIndices <= budget.indices(), "fixed-index total index budget");
            for (int triangle = 0; triangle < source.indices().size() / 3; triangle++) {
                double z = 0;
                for (int corner = 0; corner < 3; corner++)
                    z += source.positions()
                                    .get(source.indices().get(3 * triangle + corner))
                                    .z()
                            / 3;
                triangles.add(new Triangle(surface, triangle, z));
            }
        }
        require(!triangles.isEmpty(), "source has no triangles");
        triangles.sort(Comparator.comparingDouble(Triangle::centerZ).reversed());
        var patches = new ArrayList<Patch>();
        var slots = new LinkedHashMap<Slot, Integer>();
        var indices = new ArrayList<Integer>();
        var run = new ArrayList<Triangle>();
        Appearance appearance = null;
        long expanded = 0;
        for (var triangle : triangles) {
            var source = surfaces.get(triangle.surface());
            var next = new Appearance(
                    source.material(), source.doubleSided(), source.reflected(), source.baseColor(), source.texture());
            var corners = new ArrayList<Slot>();
            for (int i = 0; i < 3; i++)
                corners.add(new Slot(triangle.surface(), source.indices().get(triangle.triangle() * 3 + i)));
            long additions = corners.stream()
                    .distinct()
                    .filter(c -> !slots.containsKey(c))
                    .count();
            if (!run.isEmpty() && (!next.equals(appearance) || slots.size() + additions > budget.verticesPerPatch())) {
                expanded = flush(surfaces, patches, slots, run, indices, appearance, expanded, budget);
                slots.clear();
                run.clear();
                indices.clear();
            }
            appearance = next;
            run.add(triangle);
            for (var corner : corners) indices.add(slots.computeIfAbsent(corner, key -> slots.size()));
        }
        if (!run.isEmpty()) expanded = flush(surfaces, patches, slots, run, indices, appearance, expanded, budget);
        return new Plan(patches, expanded, totalIndices);
    }

    private static long flush(
            List<GlbSurfaceReader.Surface> surfaces,
            List<Patch> patches,
            LinkedHashMap<Slot, Integer> slots,
            List<Triangle> triangles,
            List<Integer> indices,
            Appearance appearance,
            long expanded,
            Budget budget) {
        expanded = Math.addExact(expanded, slots.size());
        require(expanded <= budget.expandedSlots(), "fixed-index expanded vertex budget");
        require(patches.size() < budget.patches(), "fixed-index patch budget");
        var keys = List.copyOf(slots.keySet());
        patches.add(new Patch(
                patches.size(),
                appearance,
                keys,
                triangles,
                keys.stream()
                        .map(k -> surfaces.get(k.surface()).positions().get(k.vertex()))
                        .toList(),
                keys.stream()
                        .map(k -> surfaces.get(k.surface()).textureUvs().get(k.vertex()))
                        .toList(),
                indices));
        return expanded;
    }

    private static void require(boolean value, String message) {
        if (!value) throw new IllegalArgumentException(message);
    }
}
