package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpVisualInspectDomain.*;

import dev.turboism.sdk.cubism.model.*;
import java.awt.image.BufferedImage;
import java.util.*;

/** Isolates bound drawable subtrees for geometry inspection without changing model visibility. */
final class McpInterpolationIsolation {
    private static final int MAX_TEXTURE_PIXELS = 16 * 1024 * 1024,
            MAX_TOTAL_COORDINATES = 2 * 1024 * 1024,
            MAX_TARGETS = 128;
    private static final String UNAVAILABLE =
            "Isolated rendering requires bounded drawable bindings and texture pixels. Try affected_region.";
    private final Map<String, TexturePixels> textures = new HashMap<>();
    private final List<List<McpMeshRasterizer.RenderMesh>> frames = new ArrayList<>();

    McpInterpolationIsolation(CubismModel model, Set<ParameterBindingTarget> bindings, int count) {
        if (bindings.size() > MAX_TARGETS) throw new UnsupportedOperationException(UNAVAILABLE);
        var meshes = new HashSet<String>();
        var deformers = new HashSet<String>();
        for (var binding : bindings) {
            if (binding.type() == ParameterBindingTargetType.ART_MESH) meshes.add(binding.id());
            else if (!deformers.contains(binding.id()))
                deformers.addAll(collectDeformerSubtree(model, binding.id(), true));
        }
        long pixels = 0, coordinates = 0;
        for (var d : model.drawables().all()) {
            var id = d.id().value();
            if (!meshes.contains(id)
                    && d.parentDeformerId()
                            .filter(p -> deformers.contains(p.value()))
                            .isEmpty()) continue;
            var texture = d.texturePixels().orElseThrow(() -> new UnsupportedOperationException(UNAVAILABLE));
            pixels += (long) texture.width() * texture.height();
            coordinates += (long) count
                    * (d.vertexPositions().size()
                            + d.vertexUvs().size()
                            + d.indices().size());
            if (pixels > MAX_TEXTURE_PIXELS || coordinates > MAX_TOTAL_COORDINATES || textures.size() >= MAX_TARGETS)
                throw new UnsupportedOperationException(UNAVAILABLE);
            textures.put(id, texture);
        }
        if (textures.isEmpty() || !textures.keySet().containsAll(meshes))
            throw new UnsupportedOperationException(UNAVAILABLE);
    }

    void capture(CubismModel model) {
        var frame = new ArrayList<McpMeshRasterizer.RenderMesh>();
        for (var d : model.drawables().all()) {
            var texture = textures.get(d.id().value());
            if (texture == null) continue;
            frame.add(toRenderMesh(d, frame.size(), texture, toFloatArray(d.vertexUvs()), toIntArray(d.indices())));
        }
        if (frame.size() != textures.size()) throw new IllegalStateException(UNAVAILABLE);
        frame.sort(Comparator.comparingInt(McpMeshRasterizer.RenderMesh::drawOrder)
                .thenComparingInt(McpMeshRasterizer.RenderMesh::stableOrder));
        frames.add(frame);
    }

    List<BufferedImage> render(int dimension, double padding) {
        var viewport = frames.stream().flatMap(List::stream).toList();
        int border = (int) Math.floor(dimension * padding / (1 + 2 * padding));
        return frames.stream()
                .map(frame -> McpMeshRasterizer.rasterizeDeformedMeshes(
                                frame.stream()
                                        .filter(McpMeshRasterizer.RenderMesh::visibleInHierarchy)
                                        .toList(),
                                dimension,
                                border,
                                false,
                                viewport)
                        .image())
                .toList();
    }
}
