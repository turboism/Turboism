package dev.turboism.plugin.modelimport3d.viewer;

import dev.turboism.plugin.modelimport3d.scene.ViewerScene;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CancellationException;

/**
 * Pure JDK CPU triangle renderer that rasterizes a {@link ViewerScene} into a {@link BufferedImage}.
 *
 * Circumvents native 3D library and Proton dependencies. Supports camera centering on AABB,
 * yaw/pitch rotation, zoom, inverse depth buffering, texture sampling with UVs, vertex RGBA
 * colors, emissive maps, alpha modes (OPAQUE, MASK, BLEND), double-sided geometry, and unlit shading.
 */
public final class SoftwareModelRenderer {

    /** Default background color. */
    public static final int DEFAULT_BACKGROUND_COLOR = 0xFF2B2D30;

    /**
     * Shading inspection mode for the viewer.
     */
    public enum Shading {
        /** Standard rendering using GLB source textures, factors, vertex colors, and emissive. */
        SOURCE_MATERIAL,
        /**
         * Neutral light-gray geometry inspection mode with forced normal lighting and disabled emissive/vertex RGB,
         * preserving original alpha modes, texture alpha cutoffs, double-sidedness, and complete geometry.
         */
        GEOMETRY
    }

    /**
     * Counts submitted, rendered, culled and transparent triangles for one frame.
     *
     * @param totalTriangles the total triangles
     * @param renderedTriangles the rendered triangles
     * @param culledTriangles the culled triangles
     * @param transparentTriangles the transparent triangles
     * @param renderTimeNanos the render time nanos
     * @param width the width
     * @param height the height
     */
    public record RenderStats(
            int totalTriangles,
            int renderedTriangles,
            int culledTriangles,
            int transparentTriangles,
            long renderTimeNanos,
            int width,
            int height) {
        /**
         * Returns frame computation time in milliseconds.
         *
         * @return the render time ms
         */
        public double renderTimeMs() {
            return renderTimeNanos / 1_000_000.0;
        }
    }

    /**
     * Couples the owned frame image with its render statistics.
     *
     * @param image the image
     * @param stats the stats
     */
    public record RenderResult(BufferedImage image, RenderStats stats) {}

    private final int backgroundColor;
    private final ThreadLocal<SoftwareRendererBuffers> workerBuffers =
            ThreadLocal.withInitial(SoftwareRendererBuffers::new);
    private volatile RenderStats lastStats = new RenderStats(0, 0, 0, 0, 0, 0, 0);

    /** Creates a new {@code SoftwareModelRenderer} instance. */
    public SoftwareModelRenderer() {
        this(DEFAULT_BACKGROUND_COLOR);
    }

    /**
     * Creates a new {@code SoftwareModelRenderer} instance.
     *
     * @param backgroundColor the background color
     */
    public SoftwareModelRenderer(int backgroundColor) {
        this.backgroundColor = backgroundColor;
    }

    /**
     * Primary contract method: renders the given scene into a BufferedImage using source materials.
     *
     * @param scene the scene
     * @param width the width
     * @param height the height
     * @param yawRadians the yaw radians
     * @param pitchRadians the pitch radians
     * @param zoom the zoom
     * @return the render
     */
    public BufferedImage render(
            ViewerScene scene, int width, int height, double yawRadians, double pitchRadians, double zoom) {
        return render(scene, width, height, yawRadians, pitchRadians, zoom, Shading.SOURCE_MATERIAL);
    }

    /**
     * Overload supporting selectable shading inspection modes.
     *
     * @param scene the scene
     * @param width the width
     * @param height the height
     * @param yawRadians the yaw radians
     * @param pitchRadians the pitch radians
     * @param zoom the zoom
     * @param shading the shading
     * @return the render
     */
    public BufferedImage render(
            ViewerScene scene,
            int width,
            int height,
            double yawRadians,
            double pitchRadians,
            double zoom,
            Shading shading) {
        return renderWithStats(scene, width, height, yawRadians, pitchRadians, zoom, shading)
                .image();
    }

    /**
     * Returns statistics for the most recently completed render.
     *
     * @return the last render stats
     */
    public RenderStats lastRenderStats() {
        return lastStats;
    }

    /**
     * Renders scene and returns both the image and observable render statistics using source materials.
     *
     * @param scene the scene
     * @param width the width
     * @param height the height
     * @param yawRadians the yaw radians
     * @param pitchRadians the pitch radians
     * @param zoom the zoom
     * @return the render with stats
     */
    public RenderResult renderWithStats(
            ViewerScene scene, int width, int height, double yawRadians, double pitchRadians, double zoom) {
        return renderWithStats(scene, width, height, yawRadians, pitchRadians, zoom, Shading.SOURCE_MATERIAL);
    }

    /**
     * Renders scene with specified shading mode and returns both the image and observable render statistics.
     *
     * @param scene the scene
     * @param width the width
     * @param height the height
     * @param yawRadians the yaw radians
     * @param pitchRadians the pitch radians
     * @param zoom the zoom
     * @param shading the shading
     * @return the render with stats
     */
    public RenderResult renderWithStats(
            ViewerScene scene,
            int width,
            int height,
            double yawRadians,
            double pitchRadians,
            double zoom,
            Shading shading) {
        checkInterrupted();
        int targetWidth = Math.max(1, width);
        int targetHeight = Math.max(1, height);
        BufferedImage image = new BufferedImage(targetWidth, targetHeight, BufferedImage.TYPE_INT_ARGB);
        RenderStats stats = renderToTarget(image, scene, yawRadians, pitchRadians, zoom, shading);
        return new RenderResult(image, stats);
    }

    /**
     * Renders scene into a caller-supplied {@link BufferedImage#TYPE_INT_ARGB} target using source materials.
     *
     * @param target the reusable target image
     * @param scene the scene
     * @param yawRadians the yaw radians
     * @param pitchRadians the pitch radians
     * @param zoom the zoom
     * @return the render statistics for the completed frame
     */
    public RenderStats renderInto(
            BufferedImage target, ViewerScene scene, double yawRadians, double pitchRadians, double zoom) {
        return renderInto(target, scene, yawRadians, pitchRadians, zoom, Shading.SOURCE_MATERIAL);
    }

    /**
     * Renders scene with specified shading mode into a caller-supplied {@link BufferedImage#TYPE_INT_ARGB} target.
     *
     * @param target the reusable target image
     * @param scene the scene
     * @param yawRadians the yaw radians
     * @param pitchRadians the pitch radians
     * @param zoom the zoom
     * @param shading the shading
     * @return the render statistics for the completed frame
     */
    public RenderStats renderInto(
            BufferedImage target,
            ViewerScene scene,
            double yawRadians,
            double pitchRadians,
            double zoom,
            Shading shading) {
        Objects.requireNonNull(target, "target");
        if (target.getType() != BufferedImage.TYPE_INT_ARGB
                || !(target.getRaster().getDataBuffer() instanceof DataBufferInt)) {
            throw new IllegalArgumentException("Target image must be BufferedImage.TYPE_INT_ARGB");
        }
        if (target.getWidth() <= 0 || target.getHeight() <= 0) {
            throw new IllegalArgumentException("Target image dimensions must be positive");
        }
        return renderToTarget(target, scene, yawRadians, pitchRadians, zoom, shading);
    }

    private RenderStats renderToTarget(
            BufferedImage target,
            ViewerScene scene,
            double yawRadians,
            double pitchRadians,
            double zoom,
            Shading shading) {
        checkInterrupted();
        long startTime = System.nanoTime();

        Shading effectiveShading = shading != null ? shading : Shading.SOURCE_MATERIAL;
        boolean isGeomMode = (effectiveShading == Shading.GEOMETRY);

        int targetWidth = target.getWidth();
        int targetHeight = target.getHeight();
        int pixelCount = targetWidth * targetHeight;

        int[] pixels = ((DataBufferInt) target.getRaster().getDataBuffer()).getData();
        Arrays.fill(pixels, 0, pixelCount, backgroundColor);

        if (scene == null || scene.meshes() == null || scene.meshes().isEmpty()) {
            RenderStats stats = new RenderStats(0, 0, 0, 0, System.nanoTime() - startTime, targetWidth, targetHeight);
            this.lastStats = stats;
            return stats;
        }

        // 1. Determine bounding box and camera frame
        BoundingBox bbox = resolveBounds(scene);
        float cx = bbox.cx();
        float cy = bbox.cy();
        float cz = bbox.cz();
        float maxDim = bbox.maxDim();

        // 2. Camera setup
        float distance = maxDim * 2.5f;
        double safeZoom = Math.max(0.001, Math.min(100.0, zoom));
        float minScreen = Math.min(targetWidth, targetHeight);
        float scale = (float) ((minScreen * 0.85 * safeZoom / maxDim) * distance);
        float halfW = targetWidth * 0.5f;
        float halfH = targetHeight * 0.5f;

        float cosY = (float) Math.cos(yawRadians);
        float sinY = (float) Math.sin(yawRadians);
        float cosP = (float) Math.cos(pitchRadians);
        float sinP = (float) Math.sin(pitchRadians);

        // Light direction in view space (from model toward key light: front-top-right)
        float lx = 0.19803f;
        float ly = 0.39606f;
        float lz = 0.89113f;

        // 3. Count total vertices, pre-resolve mesh materials/textures, and prepare worker buffers
        List<ViewerScene.Mesh> meshes = scene.meshes();
        int meshCount = meshes.size();
        SoftwareRendererBuffers buffers = workerBuffers.get();
        buffers.ensureMeshCapacity(meshCount);
        int[] vertexOffsets = buffers.vertexOffsets;
        SoftwareRendererBuffers.PreparedMesh[] preparedMeshes = buffers.preparedMeshes;

        int totalVertices = 0;
        int totalSceneTriangles = 0;

        for (int m = 0; m < meshCount; m++) {
            ViewerScene.Mesh mesh = meshes.get(m);
            vertexOffsets[m] = totalVertices;
            int vCount = (mesh != null && mesh.positions() != null) ? mesh.positions().length / 3 : 0;
            totalVertices += vCount;

            if (mesh != null) {
                int[] indices = mesh.indices();
                int triCount = (indices != null && indices.length >= 3) ? indices.length / 3 : vCount / 3;
                totalSceneTriangles += triCount;
            }
            preparedMeshes[m].prepare(scene, mesh, vertexOffsets[m], isGeomMode);
        }
        vertexOffsets[meshCount] = totalVertices;

        buffers.ensureCapacity(pixelCount, totalVertices);
        // Inverse depth buffer: 0.0f represents infinity (far plane); closer fragments have larger invZ.
        Arrays.fill(buffers.zBuffer, 0, pixelCount, 0.0f);
        buffers.clearTransparent();

        try {
            // 4. Transform all vertices into view & screen space
            for (int m = 0; m < meshCount; m++) {
                checkInterrupted();
                SoftwareRendererBuffers.PreparedMesh pm = preparedMeshes[m];
                if (!pm.active) continue;

                float[] pos = pm.positions;
                int vCount = pm.vertexCount;
                int vOffset = pm.vertexOffset;

                float[] normals = pm.normals;
                boolean hasNormals = pm.hasNormals;
                boolean unlit = pm.unlit;
                boolean doubleSided = pm.doubleSided;

                for (int i = 0; i < vCount; i++) {
                    int globalIdx = vOffset + i;
                    int p3 = 3 * i;
                    float px = pos[p3] - cx;
                    float py = pos[p3 + 1] - cy;
                    float pz = pos[p3 + 2] - cz;

                    // Yaw rotation around Y:
                    float rx = px * cosY + pz * sinY;
                    float ry = py;
                    float rz = -px * sinY + pz * cosY;

                    // Pitch rotation around X:
                    float x2 = rx;
                    float y2 = ry * cosP - rz * sinP;
                    float z2 = ry * sinP + rz * cosP;

                    float zv = distance - z2;
                    if (zv < 0.001f) zv = 0.001f;
                    float invZ = 1.0f / zv;

                    buffers.projX[globalIdx] = x2 * invZ * scale + halfW;
                    buffers.projY[globalIdx] = -y2 * invZ * scale + halfH;
                    buffers.projZ[globalIdx] = zv;
                    buffers.projInvZ[globalIdx] = invZ;

                    if (unlit) {
                        buffers.projLight[globalIdx] = 1.0f;
                    } else if (hasNormals) {
                        float nx = normals[p3];
                        float ny = normals[p3 + 1];
                        float nz = normals[p3 + 2];

                        float nrx = nx * cosY + nz * sinY;
                        float nry = ny;
                        float nrz = -nx * sinY + nz * cosY;

                        float nx2 = nrx;
                        float ny2 = nry * cosP - nrz * sinP;
                        float nz2 = nry * sinP + nrz * cosP;

                        float dot = nx2 * lx + ny2 * ly + nz2 * lz;
                        if (doubleSided) dot = Math.abs(dot);
                        else if (dot < 0f) dot = 0f;

                        buffers.projLight[globalIdx] = 0.35f + 0.65f * dot;
                    } else {
                        buffers.projLight[globalIdx] = 1.0f;
                    }
                }
            }

            int renderedTriangles = 0;
            int culledTriangles = 0;

            // 5. Pass 1: OPAQUE and MASK materials
            for (int m = 0; m < meshCount; m++) {
                SoftwareRendererBuffers.PreparedMesh pm = preparedMeshes[m];
                if (!pm.active) continue;

                boolean isBlend = pm.isBlendPass;
                int vOffset = pm.vertexOffset;
                int vCount = pm.vertexCount;
                int[] indices = pm.indices;
                int triCount = pm.triCount;
                boolean doubleSided = pm.doubleSided;

                for (int t = 0; t < triCount; t++) {
                    if ((t & 0x7F) == 0) {
                        checkInterrupted();
                    }
                    int localI0, localI1, localI2;
                    int base = 3 * t;
                    if (indices != null) {
                        localI0 = indices[base];
                        localI1 = indices[base + 1];
                        localI2 = indices[base + 2];
                    } else {
                        localI0 = base;
                        localI1 = base + 1;
                        localI2 = base + 2;
                    }

                    if (localI0 < 0
                            || localI0 >= vCount
                            || localI1 < 0
                            || localI1 >= vCount
                            || localI2 < 0
                            || localI2 >= vCount) {
                        culledTriangles++;
                        continue;
                    }

                    int g0 = vOffset + localI0;
                    int g1 = vOffset + localI1;
                    int g2 = vOffset + localI2;

                    float x0 = buffers.projX[g0], y0 = buffers.projY[g0];
                    float x1 = buffers.projX[g1], y1 = buffers.projY[g1];
                    float x2 = buffers.projX[g2], y2 = buffers.projY[g2];

                    float cross = (x1 - x0) * (y2 - y0) - (y1 - y0) * (x2 - x0);

                    if (!doubleSided) {
                        if (cross >= -1e-5f) {
                            culledTriangles++;
                            continue;
                        }
                    } else {
                        if (Math.abs(cross) < 1e-5f) {
                            culledTriangles++;
                            continue;
                        }
                    }

                    float minTriX = Math.min(x0, Math.min(x1, x2));
                    float maxTriX = Math.max(x0, Math.max(x1, x2));
                    float minTriY = Math.min(y0, Math.min(y1, y2));
                    float maxTriY = Math.max(y0, Math.max(y1, y2));

                    if (maxTriX < 0f || minTriX >= targetWidth || maxTriY < 0f || minTriY >= targetHeight) {
                        culledTriangles++;
                        continue;
                    }

                    // If cross > 0, swap vertex 1 and 2 to normalize winding
                    int f0 = g0, f1 = g1, f2 = g2;
                    int lf0 = localI0, lf1 = localI1, lf2 = localI2;
                    if (cross > 0f) {
                        f1 = g2;
                        f2 = g1;
                        lf1 = localI2;
                        lf2 = localI1;
                        cross = -cross;
                    }

                    if (isBlend) {
                        float zCentroid = (buffers.projZ[f0] + buffers.projZ[f1] + buffers.projZ[f2]) / 3.0f;
                        buffers.addTransparent(m, f0, f1, f2, lf0, lf1, lf2, zCentroid);
                        continue;
                    }

                    SoftwareTriangleRasterizer.rasterizeTriangle(
                            pm,
                            f0,
                            f1,
                            f2,
                            lf0,
                            lf1,
                            lf2,
                            cross,
                            minTriY,
                            maxTriY,
                            targetWidth,
                            targetHeight,
                            buffers,
                            pixels,
                            false,
                            isGeomMode);
                    renderedTriangles++;
                }
            }

            // 6. Pass 2: Transparent BLEND materials sorted back-to-front via in-place primitive SoA sort
            int transparentCount = buffers.transparentCount;
            if (transparentCount > 0) {
                buffers.sortTransparentBackToFront();

                int[] transOrder = buffers.transOrder;
                int[] transMeshIdx = buffers.transMeshIdx;
                int[] transG0 = buffers.transG0;
                int[] transG1 = buffers.transG1;
                int[] transG2 = buffers.transG2;
                int[] transL0 = buffers.transL0;
                int[] transL1 = buffers.transL1;
                int[] transL2 = buffers.transL2;

                for (int i = 0; i < transparentCount; i++) {
                    if ((i & 0x7F) == 0) {
                        checkInterrupted();
                    }
                    int idx = transOrder[i];
                    SoftwareRendererBuffers.PreparedMesh pm = preparedMeshes[transMeshIdx[idx]];
                    int g0 = transG0[idx];
                    int g1 = transG1[idx];
                    int g2 = transG2[idx];

                    float x0 = buffers.projX[g0], y0 = buffers.projY[g0];
                    float x1 = buffers.projX[g1], y1 = buffers.projY[g1];
                    float x2 = buffers.projX[g2], y2 = buffers.projY[g2];

                    float cross = (x1 - x0) * (y2 - y0) - (y1 - y0) * (x2 - x0);
                    float minTriY = Math.min(y0, Math.min(y1, y2));
                    float maxTriY = Math.max(y0, Math.max(y1, y2));

                    SoftwareTriangleRasterizer.rasterizeTriangle(
                            pm,
                            g0,
                            g1,
                            g2,
                            transL0[idx],
                            transL1[idx],
                            transL2[idx],
                            cross,
                            minTriY,
                            maxTriY,
                            targetWidth,
                            targetHeight,
                            buffers,
                            pixels,
                            true,
                            isGeomMode);
                    renderedTriangles++;
                }
            }

            long duration = System.nanoTime() - startTime;
            RenderStats stats = new RenderStats(
                    totalSceneTriangles,
                    renderedTriangles,
                    culledTriangles,
                    transparentCount,
                    duration,
                    targetWidth,
                    targetHeight);
            this.lastStats = stats;
            return stats;
        } finally {
            buffers.clearPreparedReferences(meshCount);
        }
    }

    private static void checkInterrupted() {
        if (Thread.currentThread().isInterrupted()) {
            throw new CancellationException("Render interrupted");
        }
    }

    private static BoundingBox resolveBounds(ViewerScene scene) {
        ViewerScene.Bounds b = scene.bounds();
        if (b != null
                && b.minX() <= b.maxX()
                && b.minY() <= b.maxY()
                && b.minZ() <= b.maxZ()
                && (b.minX() != 0f
                        || b.maxX() != 0f
                        || b.minY() != 0f
                        || b.maxY() != 0f
                        || b.minZ() != 0f
                        || b.maxZ() != 0f)) {
            float cx = (b.minX() + b.maxX()) * 0.5f;
            float cy = (b.minY() + b.maxY()) * 0.5f;
            float cz = (b.minZ() + b.maxZ()) * 0.5f;
            float maxDim = Math.max(b.maxX() - b.minX(), Math.max(b.maxY() - b.minY(), b.maxZ() - b.minZ()));
            return new BoundingBox(cx, cy, cz, maxDim <= 1e-5f ? 1.0f : maxDim);
        }

        // Compute from mesh positions
        float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;

        if (scene.meshes() != null) {
            for (ViewerScene.Mesh m : scene.meshes()) {
                if (m == null || m.defaultOpacity() <= 0f || m.positions() == null) continue;
                float[] p = m.positions();
                int count = p.length / 3;
                for (int i = 0; i < count; i++) {
                    float x = p[3 * i], y = p[3 * i + 1], z = p[3 * i + 2];
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                    if (z < minZ) minZ = z;
                    if (z > maxZ) maxZ = z;
                }
            }
        }

        if (Float.isInfinite(minX)) {
            return new BoundingBox(0f, 0f, 0f, 1.0f);
        }

        float cx = (minX + maxX) * 0.5f;
        float cy = (minY + maxY) * 0.5f;
        float cz = (minZ + maxZ) * 0.5f;
        float maxDim = Math.max(maxX - minX, Math.max(maxY - minY, maxZ - minZ));
        return new BoundingBox(cx, cy, cz, maxDim <= 1e-5f ? 1.0f : maxDim);
    }

    private record BoundingBox(float cx, float cy, float cz, float maxDim) {}
}
