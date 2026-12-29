package dev.turboism.plugin.modelimport3d.planner;

import dev.turboism.plugin.modelimport3d.model.EmbeddedBaseColorTexture;
import dev.turboism.plugin.modelimport3d.model.ModelImportDigests;
import dev.turboism.plugin.modelimport3d.model.SurfaceProjection;
import dev.turboism.plugin.modelimport3d.reader.GlbSurfaceReader;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.AuthorizedImageContent;
import dev.turboism.sdk.cubism.model.Point2;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import javax.imageio.ImageIO;

/** Pure shared-image preparation. Source UVs remain in the geometry plan;
 * image-pixel/shader coordinates and default Warp-local positions are separate domains.
 * Uses the existing source material conversion, not a native mesh color edit. */
public final class SurfaceWarpImagePlan {
    private SurfaceWarpImagePlan() {}

    private static final int TILE_WIDTH = 512, TILE_HEIGHT = 256;

    private record MaterialKey(EmbeddedBaseColorTexture texture, List<Double> factor) {
        public MaterialKey {
            factor = List.copyOf(factor);
        }
    }

    /** MeshInput for 3D model import. */
    public record MeshInput(ArtMeshGeometry imageGeometry, List<Point2> defaultLocal) {
        /**
         * Creates a new {@code MeshInput} instance.
         *
         * @param imageGeometry the image geometry
         * @param defaultLocal the default local
         */
        public MeshInput {
            Objects.requireNonNull(imageGeometry);
            defaultLocal = List.copyOf(defaultLocal);
        }
    }

    /** Plan for 3D model import. */
    public static final class Plan {
        /** Width value. */
        public final int width, height;
        /** Source material tiles value. */
        public final List<Integer> sourceMaterialTiles;
        /** Inputs value. */
        public final List<MeshInput> inputs;
        /** Derived value. */
        public final boolean derived;
        /** Mesh images value. */
        public final List<Integer> meshImages;

        private final List<byte[]> pngs;

        private Plan(int width, int height, List<Integer> tiles, List<MeshInput> inputs, byte[] png) {
            this(width, height, tiles, inputs, List.of(png), java.util.Collections.nCopies(inputs.size(), 0), false);
        }

        private Plan(
                int width,
                int height,
                List<Integer> tiles,
                List<MeshInput> inputs,
                List<byte[]> pngs,
                List<Integer> meshImages,
                boolean derived) {
            this.width = width;
            this.height = height;
            sourceMaterialTiles = List.copyOf(tiles);
            this.inputs = List.copyOf(inputs);
            this.pngs = pngs.stream().map(byte[]::clone).toList();
            this.meshImages = List.copyOf(meshImages);
            this.derived = derived;
            if (inputs.size() != meshImages.size()
                    || pngs.isEmpty()
                    || meshImages.stream().anyMatch(i -> i < 0 || i >= pngs.size()))
                throw new IllegalArgumentException("complete per-mesh image mapping required");
        }

        /**
         * Returns or handles image count.
         *
         * @return the image count result
         */
        public int imageCount() {
            return pngs.size();
        }

        /**
         * Returns or handles png.
         *
         * @param image the image
         * @return the png result
         */
        public byte[] png(int image) {
            return pngs.get(image).clone();
        }

        /**
         * Returns or handles png.
         *
         * @return the png result
         */
        public byte[] png() {
            if (pngs.size() != 1) throw new IllegalStateException("per-chart image index required");
            return png(0);
        }

        /**
         * Returns or handles new grant.
         *
         * @param image the image
         * @return the new grant result
         */
        public AuthorizedImageContent newGrant(int image) {
            return AuthorizedImageContent.ofDimensions(
                    pngs.get(image), "GLB original base-color material mapping", width, height);
        }

        /**
         * Returns or handles new grant.
         *
         * @return the new grant result
         */
        public AuthorizedImageContent newGrant() {
            if (pngs.size() != 1) throw new IllegalStateException("per-chart image index required");
            return newGrant(0);
        }
    }

    /**
     * Changes only image colors, retaining image-space geometry and sampling.
     *
     * @param source the source
     * @return the face colors result
     * @throws IOException if PNG encoding fails
     */
    public static Plan faceColors(Plan source) throws IOException {
        var pngs = new ArrayList<byte[]>();
        for (int color : SurfaceBaseColorPlan.FACE_PALETTE) {
            var image = new BufferedImage(source.width, source.height, BufferedImage.TYPE_INT_ARGB);
            int[] row = new int[source.width];
            Arrays.fill(row, color);
            for (int y = 0; y < source.height; y++) image.setRGB(0, y, source.width, 1, row, 0, source.width);
            var out = new ByteArrayOutputStream();
            if (!ImageIO.write(image, "png", out)) throw new IOException("PNG encoder unavailable");
            pngs.add(out.toByteArray());
        }
        var images = new ArrayList<Integer>();
        for (int i = 0; i < source.inputs.size(); i++) images.add(i % pngs.size());
        return new Plan(
                source.width, source.height, source.sourceMaterialTiles, source.inputs, pngs, images, source.derived);
    }

    private record SourceSlot(int surface, int sourceSlot) {}

    private record SourceMesh(List<SourceSlot> slots, List<Integer> indices, List<Point2> defaults) {}

    private record CompiledSource(
            int width, int height, List<Integer> sourceMaterialTiles, List<MeshInput> inputs, int[] argb) {
        Plan toPlan() throws IOException {
            return new Plan(
                    width,
                    height,
                    sourceMaterialTiles,
                    inputs,
                    encodePng(width, height, argb, "png", "source atlas encoder unavailable"));
        }
    }

    /**
     * Returns or handles compile.
     *
     * @param geometry the geometry
     * @return the compile result
     * @throws IOException if PNG encoding fails
     */
    public static Plan compile(SurfaceWarpChartPlan.Plan geometry) throws IOException {
        return compilePixels(geometry).toPlan();
    }

    private static CompiledSource compilePixels(SurfaceWarpChartPlan.Plan geometry) {
        Objects.requireNonNull(geometry);
        var inputs = new ArrayList<SourceMesh>();
        for (var mesh : geometry.meshes()) {
            var slots = new ArrayList<SourceSlot>();
            for (int i = 0; i < mesh.slotIdentities().size(); i++) {
                var slot = mesh.slotIdentities().get(i);
                var source = geometry.sources().get(slot.surface());
                if (!mesh.sourcePositions().get(i).equals(source.positions().get(slot.sourceSlot()))
                        || !mesh.sourceUvs().get(i).equals(source.textureUvs().get(slot.sourceSlot())))
                    throw new IllegalArgumentException("source image geometry/UV provenance differs");
                slots.add(new SourceSlot(slot.surface(), slot.sourceSlot()));
            }
            inputs.add(new SourceMesh(slots, mesh.indices(), mesh.warpLocal()));
        }
        return compileSourcesPixels(geometry.sources(), inputs);
    }
    /**
     * Editable single-chart planes and original-corner texture baking. This
     * preparation is pure; unsupported chart/material coverage fails before mutation.
     *
     * @param geometry the geometry
     * @return the compile derived result
     * @throws IOException if PNG encoding fails
     */
    public static Plan compileDerived(SurfaceWarpChartPlan.Plan geometry) throws IOException {
        var sourcePlan = compilePixels(geometry);
        var inputs = new ArrayList<MeshInput>();
        var images = new ArrayList<byte[]>();
        var mapping = new ArrayList<Integer>();
        var hashes = new LinkedHashMap<String, Integer>();
        for (int i = 0; i < geometry.meshes().size(); i++) {
            var plane = SurfaceDerivedPlanePlan.compile(geometry.meshes().get(i));
            var texture = SurfaceDerivedTexturePlan.bake(
                    plane,
                    sourcePlan.inputs().get(i).imageGeometry(),
                    sourcePlan.argb(),
                    sourcePlan.width(),
                    sourcePlan.height());
            byte[] png = texture.png();
            String hash = ModelImportDigests.sha256Hex(png);
            Integer image = hashes.get(hash);
            if (image == null) {
                image = images.size();
                hashes.put(hash, image);
                images.add(png);
            } else if (!Arrays.equals(images.get(image), png))
                throw new IllegalStateException("material image hash collision");
            if ((long) images.size() * SurfaceDerivedPlanePlan.IMAGE_SIZE * SurfaceDerivedPlanePlan.IMAGE_SIZE
                    > 33_554_432L)
                throw new IllegalArgumentException("derived images exceed two-page export pixel budget");
            mapping.add(image);
            inputs.add(new MeshInput(plane.geometry(), plane.defaultLocal()));
        }
        return new Plan(
                SurfaceDerivedPlanePlan.IMAGE_SIZE,
                SurfaceDerivedPlanePlan.IMAGE_SIZE,
                sourcePlan.sourceMaterialTiles(),
                inputs,
                images,
                mapping,
                true);
    }
    /**
     * Reflect both the editable source plane and its bitmap, keeping the rendered
     * material mapping and original 3D forms unchanged. This does not repair mixed
     * winding or zero-area UV faces: callers must partition those explicitly first.
     *
     * @param original the original
     * @return the reflect vertically result
     * @throws IOException if decoding or encoding reflected PNGs fails
     */
    public static Plan reflectVertically(Plan original) throws IOException {
        Objects.requireNonNull(original);
        var pngs = new ArrayList<byte[]>();
        for (int i = 0; i < original.imageCount(); i++) {
            var image = ImageIO.read(new ByteArrayInputStream(original.png(i)));
            if (image == null || image.getWidth() != original.width || image.getHeight() != original.height)
                throw new IOException("bounded source reflection dimensions");
            try {
                int[] pixels = image.getRGB(0, 0, original.width, original.height, null, 0, original.width);
                int[] flipped = flipVertically(pixels, original.width, original.height);
                pngs.add(encodePng(
                        original.width, original.height, flipped, "PNG", "reflected image encoder unavailable"));
            } finally {
                image.flush();
            }
        }
        var inputs = reflectInputs(original.inputs, original.height);
        return new Plan(
                original.width,
                original.height,
                original.sourceMaterialTiles,
                inputs,
                pngs,
                original.meshImages,
                original.derived);
    }

    private static int[] flipVertically(int[] pixels, int width, int height) {
        int[] flipped = new int[pixels.length];
        for (int y = 0; y < height; y++) System.arraycopy(pixels, y * width, flipped, (height - 1 - y) * width, width);
        return flipped;
    }

    private static List<MeshInput> reflectInputs(List<MeshInput> originalInputs, int height) {
        var inputs = new ArrayList<MeshInput>(originalInputs.size());
        for (var input : originalInputs) {
            var source = input.imageGeometry();
            var positions = source.positions().stream()
                    .map(p -> new Point2(p.x(), height - p.y()))
                    .toList();
            var uvs = source.uvs().stream()
                    .map(p -> new Point2(p.x(), 1f - p.y()))
                    .toList();
            inputs.add(
                    new MeshInput(new ArtMeshGeometry(positions, uvs, source.triangleIndices()), input.defaultLocal()));
        }
        return inputs;
    }

    /** EditableVertex for 3D model import. */
    public record EditableVertex(
            SurfaceVertexPlan.Plan geometry, Plan images, SurfaceNativeSourceWindingPlan.Plan provenance) {}

    /** EditableTopologyVertex for 3D model import. */
    public record EditableTopologyVertex(SurfaceVertexPlan.Plan geometry, Plan images, int nativeQueries) {}

    /** Refine only source planes rejected by the detached native triangulator.
     * Keep every source face/corner and reuse the same material images. No model
     *
     * @param geometry the geometry
     * @param images the images
     * @param limits the limits
     * @param preview the preview
     * @return the refine editable vertex result
     * objects are created here; callers must recompute authoring cost afterwards. */
    public static EditableTopologyVertex refineEditableVertex(
            SurfaceVertexPlan.Plan geometry,
            Plan images,
            SurfaceEditableTopologyPlan.Limits limits,
            java.util.function.Function<ArtMeshGeometry, dev.turboism.sdk.cubism.model.ArtMeshSourceTriangulation>
                    preview) {
        Objects.requireNonNull(geometry);
        Objects.requireNonNull(images);
        Objects.requireNonNull(limits);
        Objects.requireNonNull(preview);
        if (!images.derived || geometry.meshes().size() != images.inputs.size())
            throw new IllegalArgumentException("complete editable source planes required");
        var meshes = new ArrayList<SurfaceVertexPlan.Mesh>();
        var inputs = new ArrayList<MeshInput>();
        var mapping = new ArrayList<Integer>();
        int queries = 0, slots = 0;
        for (int i = 0; i < geometry.meshes().size(); i++) {
            var mesh = geometry.meshes().get(i);
            var input = images.inputs.get(i);
            if (!mesh.indices().equals(input.imageGeometry().triangleIndices())
                    || mesh.positions().size()
                            != input.imageGeometry().positions().size()
                    || mesh.positions().size() != input.defaultLocal().size())
                throw new IllegalArgumentException("editable source corner/face mapping differs");
            if (meshes.size() >= limits.maximumParts()
                    || queries >= limits.maximumQueries()
                    || limits.maximumTotalSlots() - slots < 3)
                throw new IllegalArgumentException("editable topology global budget exceeded");
            var plan = SurfaceEditableTopologyPlan.compile(
                    input.imageGeometry(),
                    new SurfaceEditableTopologyPlan.Limits(
                            limits.maximumParts() - meshes.size(),
                            limits.maximumQueries() - queries,
                            limits.maximumTotalSlots() - slots),
                    preview);
            queries += plan.nativeQueries();
            slots += plan.totalSlots();
            for (var part : plan.parts()) {
                var selected = part.sourceSlots();
                meshes.add(new SurfaceVertexPlan.Mesh(
                        selected.stream().map(mesh.positions()::get).toList(),
                        selected.stream().map(mesh.uvs()::get).toList(),
                        selected.stream().map(mesh.slots()::get).toList(),
                        part.geometry().triangleIndices(),
                        mesh.triangles().subList(part.firstFace(), part.endFace())));
                inputs.add(new MeshInput(
                        part.geometry(),
                        selected.stream().map(input.defaultLocal()::get).toList()));
                mapping.add(images.meshImages.get(i));
            }
        }
        return new EditableTopologyVertex(
                new SurfaceVertexPlan.Plan(geometry.sources(), meshes, slots),
                new Plan(images.width, images.height, images.sourceMaterialTiles, inputs, images.pngs, mapping, true),
                queries);
    }
    /**
     * Native source planes use a positive image-space winding. Original 3D faces
     * and UV corner attributes remain in geometry/provenance, including zero UV
     * area faces whose material mapping needs its own nondegenerate image plane.
     *
     * @param original the original
     * @param camera the camera
     * @param maximumMeshes the maximum meshes
     * @return the compile editable vertex result
     * @throws IOException if encoding editable source PNGs fails
     */
    public static EditableVertex compileEditableVertex(
            SurfaceVertexPlan.Plan original, SurfaceProjection.Camera camera, int maximumMeshes) throws IOException {
        var provenance = SurfaceNativeSourceWindingPlan.compile(original, maximumMeshes);
        var geometry = new SurfaceVertexPlan.Plan(
                provenance.sources(),
                provenance.groups().stream()
                        .map(SurfaceNativeSourceWindingPlan.Group::mesh)
                        .toList(),
                provenance.repeatedSlots());
        var shared = compileVertexPixels(geometry, camera);
        long derived = provenance.groups().stream()
                .filter(g -> g.plane() == SurfaceNativeSourceWindingPlan.Plane.NEEDS_DERIVED_PLANE)
                .count();
        if ((2L + derived) * shared.width() * shared.height() > 33_554_432L)
            throw new IllegalArgumentException("editable source images exceed decoded pixel budget");
        var reflectedInputs = reflectInputs(shared.inputs(), shared.height());
        var pngs = new ArrayList<byte[]>();
        pngs.add(encodePng(shared.width(), shared.height(), shared.argb(), "png", "source atlas encoder unavailable"));
        pngs.add(encodePng(
                shared.width(),
                shared.height(),
                flipVertically(shared.argb(), shared.width(), shared.height()),
                "PNG",
                "reflected image encoder unavailable"));
        var mapping = new ArrayList<Integer>();
        var inputs = new ArrayList<MeshInput>();
        for (int i = 0; i < provenance.groups().size(); i++) {
            var group = provenance.groups().get(i);
            var input = shared.inputs().get(i);
            if (group.plane() == SurfaceNativeSourceWindingPlan.Plane.ORIGINAL_IMAGE) {
                inputs.add(input);
                mapping.add(0);
            } else if (group.plane() == SurfaceNativeSourceWindingPlan.Plane.REFLECTED_IMAGE) {
                inputs.add(reflectedInputs.get(i));
                mapping.add(1);
            } else {
                if (group.mesh().indices().size() != 3
                        || input.imageGeometry().positions().size() != 3)
                    throw new IllegalArgumentException("one original triangle with three retained corners required");
                int border = 4;
                float right = shared.width() - border, bottom = shared.height() - border;
                var positions =
                        List.of(new Point2(border, border), new Point2(right, border), new Point2(border, bottom));
                var uvs = positions.stream()
                        .map(v -> new Point2(v.x() / shared.width(), v.y() / shared.height()))
                        .toList();
                inputs.add(new MeshInput(new ArtMeshGeometry(positions, uvs, List.of(0, 1, 2)), input.defaultLocal()));
                mapping.add(pngs.size());
                pngs.add(bakeTriangleSource(
                        shared.argb(),
                        shared.width(),
                        shared.height(),
                        input.imageGeometry().positions(),
                        shared.width(),
                        shared.height(),
                        border));
            }
            var nativePlane = inputs.get(i).imageGeometry();
            if (new java.util.HashSet<>(nativePlane.positions()).size()
                    != nativePlane.positions().size())
                throw new IllegalArgumentException(
                        "editable source plane still aliases original corners; finer source partition required");
            for (int corner = 0; corner < nativePlane.triangleIndices().size(); corner += 3) {
                var pa = nativePlane
                        .positions()
                        .get(nativePlane.triangleIndices().get(corner));
                var pb = nativePlane
                        .positions()
                        .get(nativePlane.triangleIndices().get(corner + 1));
                var pc = nativePlane
                        .positions()
                        .get(nativePlane.triangleIndices().get(corner + 2));
                double area = ((double) pb.x() - pa.x()) * ((double) pc.y() - pa.y())
                        - ((double) pb.y() - pa.y()) * ((double) pc.x() - pa.x());
                if (!(area > 0))
                    throw new IllegalArgumentException(
                            "editable source plane must preserve positive nonzero native face winding");
            }
        }
        return new EditableVertex(
                geometry,
                new Plan(shared.width(), shared.height(), shared.sourceMaterialTiles(), inputs, pngs, mapping, true),
                provenance);
    }

    private static byte[] bakeTriangleSource(
            int[] sourceArgb,
            int sourceWidth,
            int sourceHeight,
            List<Point2> corners,
            int width,
            int height,
            int border)
            throws IOException {
        double c0x = corners.get(0).x(), c0y = corners.get(0).y();
        double c1x = corners.get(1).x(), c1y = corners.get(1).y();
        double c2x = corners.get(2).x(), c2y = corners.get(2).y();
        double spanX = width - 2d * border, spanY = height - 2d * border;
        int maxSrcX = sourceWidth - 1, maxSrcY = sourceHeight - 1;
        int[] outArgb = new int[width * height];
        for (int y = 0; y < height; y++) {
            double rawW = Math.max(0, Math.min(1, (y + .5 - border) / spanY));
            int dstRow = y * width;
            for (int x = 0; x < width; x++) {
                double v = Math.max(0, Math.min(1, (x + .5 - border) / spanX));
                double w = rawW;
                // Unused texels and the gutter sample the nearest triangle edge.
                // The triangle interior keeps the original affine UV mapping.
                if (v + w > 1) {
                    double sum = v + w;
                    v /= sum;
                    w /= sum;
                }
                double u = 1 - v - w;
                double sx = u * c0x + v * c1x + w * c2x;
                double sy = u * c0y + v * c1y + w * c2y;
                double fx = sx - .5, fy = sy - .5;
                int ix = (int) Math.floor(fx), iy = (int) Math.floor(fy);
                double dx = fx - ix, dy = fy - iy;
                double oneMinusX = 1 - dx, oneMinusY = 1 - dy;
                int x0 = Math.max(0, Math.min(maxSrcX, ix));
                int x1 = Math.max(0, Math.min(maxSrcX, ix + 1));
                int y0 = Math.max(0, Math.min(maxSrcY, iy));
                int y1 = Math.max(0, Math.min(maxSrcY, iy + 1));
                int row0 = y0 * sourceWidth, row1 = y1 * sourceWidth;
                int c00 = sourceArgb[row0 + x0];
                int c10 = sourceArgb[row0 + x1];
                int c01 = sourceArgb[row1 + x0];
                int c11 = sourceArgb[row1 + x1];
                int argb = 0;
                for (int channel = 0; channel < 4; channel++) {
                    int shift = 24 - channel * 8;
                    double a = (c00 >>> shift) & 255;
                    double b = (c10 >>> shift) & 255;
                    double c = (c01 >>> shift) & 255;
                    double d = (c11 >>> shift) & 255;
                    double value = (a * oneMinusX + b * dx) * oneMinusY + (c * oneMinusX + d * dx) * dy;
                    argb |= ((int) Math.rint(value)) << shift;
                }
                outArgb[dstRow + x] = argb;
            }
        }
        return encodePng(width, height, outArgb, "PNG", "derived triangle PNG encoder unavailable");
    }

    /**
     * Returns or handles compile vertex.
     *
     * @param geometry the geometry
     * @param camera the camera
     * @return the compile vertex result
     * @throws IOException if PNG encoding fails
     */
    public static Plan compileVertex(SurfaceVertexPlan.Plan geometry, SurfaceProjection.Camera camera)
            throws IOException {
        return compileVertexPixels(geometry, camera).toPlan();
    }

    private static CompiledSource compileVertexPixels(
            SurfaceVertexPlan.Plan geometry, SurfaceProjection.Camera camera) {
        Objects.requireNonNull(geometry);
        var inputs = new ArrayList<SourceMesh>();
        for (var mesh : geometry.meshes()) {
            var slots = new ArrayList<SourceSlot>();
            for (int i = 0; i < mesh.slots().size(); i++) {
                var slot = mesh.slots().get(i);
                var source = geometry.sources().get(slot.surface());
                if (!mesh.positions().get(i).equals(source.positions().get(slot.sourceSlot()))
                        || !mesh.uvs().get(i).equals(source.textureUvs().get(slot.sourceSlot())))
                    throw new IllegalArgumentException("vertex source image provenance differs");
                slots.add(new SourceSlot(slot.surface(), slot.sourceSlot()));
            }
            inputs.add(new SourceMesh(
                    slots,
                    mesh.indices(),
                    SurfaceProjection.project(mesh.positions(), camera, new SurfaceProjection.Pose(0, 0))
                            .positions()));
        }
        return compileSourcesPixels(geometry.sources(), inputs);
    }

    private static CompiledSource compileSourcesPixels(
            List<GlbSurfaceReader.Surface> sources, List<SourceMesh> meshes) {
        var materialIndices = new LinkedHashMap<MaterialKey, Integer>();
        var mapping = new ArrayList<Integer>();
        for (var source : sources) {
            SurfaceBaseColorPlan.argb(source.baseColor());
            var key = new MaterialKey(source.texture(), source.baseColor());
            Integer index = materialIndices.get(key);
            if (index == null) {
                index = materialIndices.size();
                materialIndices.put(key, index);
            }
            mapping.add(index);
        }
        int count = materialIndices.size();
        if (count < 1 || count > 8)
            throw new IllegalArgumentException("shared source materials exceed existing image RGBA budget");
        for (var mesh : meshes)
            for (var slot : mesh.slots()) {
                var uv = sources.get(slot.surface()).textureUvs().get(slot.sourceSlot());
                if (uv.x() < 0 || uv.x() > 1 || uv.y() < 0 || uv.y() > 1)
                    throw new IllegalArgumentException("source image UV outside unit domain");
            }
        var materials = new ArrayList<SurfaceBaseColorPlan.MaterialPixels>();
        int tileWidth = TILE_WIDTH, tileHeight = TILE_HEIGHT;
        for (var key : materialIndices.keySet()) {
            var material = SurfaceBaseColorPlan.sourceMaterialPixels(key.texture(), key.factor());
            materials.add(material);
            tileWidth = Math.max(tileWidth, material.width());
            tileHeight = Math.max(tileHeight, material.height());
        }
        int width = tileWidth;
        while (width < count * tileWidth) width *= 2;
        if ((long) width * tileHeight > AuthorizedImageContent.MAX_RGBA_BYTES / 4L)
            throw new IllegalArgumentException("power-of-two shared source image exceeds RGBA budget");
        int[] atlas = new int[width * tileHeight];
        for (var entry : materialIndices.entrySet()) {
            int tileIndex = entry.getValue();
            var material = materials.get(tileIndex);
            int mw = material.width(), mh = material.height();
            int[] tilePixels = material.pixels();
            int copyWidth = Math.min(tileWidth, mw);
            int tileOffsetX = tileIndex * tileWidth;
            for (int y = 0; y < tileHeight; y++) {
                int sy = Math.min(y, mh - 1);
                int srcRow = sy * mw;
                int dstRow = y * width + tileOffsetX;
                System.arraycopy(tilePixels, srcRow, atlas, dstRow, copyWidth);
                if (copyWidth < tileWidth) {
                    Arrays.fill(atlas, dstRow + copyWidth, dstRow + tileWidth, tilePixels[srcRow + mw - 1]);
                }
            }
        }
        var inputs = new ArrayList<MeshInput>();
        for (var mesh : meshes) {
            var positions = new ArrayList<Point2>();
            var shader = new ArrayList<Point2>();
            for (int i = 0; i < mesh.slots().size(); i++) {
                var slot = mesh.slots().get(i);
                var source = sources.get(slot.surface());
                var uv = source.textureUvs().get(slot.sourceSlot());
                int tile = mapping.get(slot.surface());
                var material = materials.get(tile);
                int sourceWidth =
                        source.texture() == null ? 256 : source.texture().width();
                int sourceHeight =
                        source.texture() == null ? 128 : source.texture().height();
                int border =
                        source.texture() == null || material.width() != sourceWidth || material.height() != sourceHeight
                                ? 1
                                : 0;
                float x = (float) (tile * tileWidth + border + (double) sourceWidth * uv.x()),
                        y = (float) (border + (double) sourceHeight * uv.y());
                positions.add(new Point2(x, y));
                shader.add(new Point2(x / width, y / tileHeight));
            }
            inputs.add(new MeshInput(new ArtMeshGeometry(positions, shader, mesh.indices()), mesh.defaults()));
        }
        return new CompiledSource(width, tileHeight, mapping, inputs, atlas);
    }

    private static byte[] encodePng(int width, int height, int[] pixels, String format, String errorMessage)
            throws IOException {
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        try {
            image.setRGB(0, 0, width, height, pixels, 0, width);
            var bytes = new ByteArrayOutputStream();
            if (!ImageIO.write(image, format, bytes)) throw new IOException(errorMessage);
            return bytes.toByteArray();
        } finally {
            image.flush();
        }
    }
}
