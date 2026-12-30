package dev.turboism.plugin.modelimport3d.viewer;

import dev.turboism.plugin.modelimport3d.scene.ViewerScene;
import java.util.Arrays;

/**
 * Reusable per-worker scratch buffers, pre-resolved mesh snapshots, and primitive SoA storage
 * for transparent triangles in {@link SoftwareModelRenderer}.
 */
final class SoftwareRendererBuffers {

    private static final int INSERTION_SORT_THRESHOLD = 24;

    private static final ViewerScene.Material DEFAULT_MATERIAL = new ViewerScene.Material(
            "default",
            new float[] {1.0f, 1.0f, 1.0f, 1.0f},
            -1,
            -1,
            new float[] {0.0f, 0.0f, 0.0f},
            "OPAQUE",
            0.5f,
            true,
            false);

    enum AlphaMode {
        OPAQUE,
        MASK,
        BLEND
    }

    float[] zBuffer = new float[0];
    float[] projX = new float[0];
    float[] projY = new float[0];
    float[] projZ = new float[0];
    float[] projInvZ = new float[0];
    float[] projLight = new float[0];

    int[] vertexOffsets = new int[0];
    PreparedMesh[] preparedMeshes = new PreparedMesh[0];

    int transparentCount;
    int[] transMeshIdx = new int[0];
    int[] transG0 = new int[0];
    int[] transG1 = new int[0];
    int[] transG2 = new int[0];
    int[] transL0 = new int[0];
    int[] transL1 = new int[0];
    int[] transL2 = new int[0];
    float[] transDepth = new float[0];
    int[] transOrder = new int[0];

    void ensureMeshCapacity(int meshCount) {
        if (vertexOffsets.length < meshCount + 1) {
            vertexOffsets = new int[meshCount + 1];
        }
        if (preparedMeshes.length < meshCount) {
            int oldLen = preparedMeshes.length;
            preparedMeshes = Arrays.copyOf(preparedMeshes, meshCount);
            for (int i = oldLen; i < meshCount; i++) {
                preparedMeshes[i] = new PreparedMesh();
            }
        }
    }

    void ensureCapacity(int pixelCount, int vertexCount) {
        if (zBuffer.length < pixelCount) {
            zBuffer = new float[pixelCount];
        }
        if (projX.length < vertexCount) {
            projX = new float[vertexCount];
            projY = new float[vertexCount];
            projZ = new float[vertexCount];
            projInvZ = new float[vertexCount];
            projLight = new float[vertexCount];
        }
    }

    void clearTransparent() {
        transparentCount = 0;
    }

    void addTransparent(int meshIdx, int g0, int g1, int g2, int l0, int l1, int l2, float depth) {
        int idx = transparentCount;
        if (idx == transMeshIdx.length) {
            int newCap = Math.max(64, idx * 2);
            transMeshIdx = Arrays.copyOf(transMeshIdx, newCap);
            transG0 = Arrays.copyOf(transG0, newCap);
            transG1 = Arrays.copyOf(transG1, newCap);
            transG2 = Arrays.copyOf(transG2, newCap);
            transL0 = Arrays.copyOf(transL0, newCap);
            transL1 = Arrays.copyOf(transL1, newCap);
            transL2 = Arrays.copyOf(transL2, newCap);
            transDepth = Arrays.copyOf(transDepth, newCap);
            transOrder = new int[newCap];
        }
        transMeshIdx[idx] = meshIdx;
        transG0[idx] = g0;
        transG1[idx] = g1;
        transG2[idx] = g2;
        transL0[idx] = l0;
        transL1[idx] = l1;
        transL2[idx] = l2;
        transDepth[idx] = depth;
        transparentCount = idx + 1;
    }

    void clearPreparedReferences(int meshCount) {
        for (int i = 0; i < meshCount; i++) {
            preparedMeshes[i].clearReferences();
        }
    }

    /**
     * In-place descending Introsort over {@code transOrder[0..transparentCount-1]} by {@code transDepth[idx]}
     * (ties broken by original index ascending for deterministic stability).
     */
    void sortTransparentBackToFront() {
        int count = transparentCount;
        int[] order = transOrder;
        float[] depth = transDepth;
        for (int i = 0; i < count; i++) {
            order[i] = i;
        }
        if (count <= 1) return;
        int maxDepth = 2 * (31 - Integer.numberOfLeadingZeros(count));
        introsortTransparent(order, depth, 0, count - 1, maxDepth);
    }

    private static boolean comesBefore(int idxA, int idxB, float[] depth) {
        int cmp = Float.compare(depth[idxB], depth[idxA]);
        return cmp != 0 ? cmp < 0 : idxA < idxB;
    }

    private static void introsortTransparent(int[] order, float[] depth, int lo, int hi, int depthLimit) {
        while (hi - lo > INSERTION_SORT_THRESHOLD) {
            if (depthLimit == 0) {
                heapsortTransparent(order, depth, lo, hi);
                return;
            }
            depthLimit--;

            int mid = (lo + hi) >>> 1;
            if (comesBefore(order[mid], order[lo], depth)) swap(order, lo, mid);
            if (comesBefore(order[hi], order[lo], depth)) swap(order, lo, hi);
            if (comesBefore(order[hi], order[mid], depth)) swap(order, mid, hi);
            int pivot = order[mid];

            int i = lo - 1;
            int j = hi + 1;
            while (true) {
                do {
                    i++;
                } while (comesBefore(order[i], pivot, depth));
                do {
                    j--;
                } while (comesBefore(pivot, order[j], depth));
                if (i >= j) break;
                swap(order, i, j);
            }

            if (j - lo < hi - j) {
                introsortTransparent(order, depth, lo, j, depthLimit);
                lo = j + 1;
            } else {
                introsortTransparent(order, depth, j + 1, hi, depthLimit);
                hi = j;
            }
        }
        insertionSortTransparent(order, depth, lo, hi);
    }

    private static void insertionSortTransparent(int[] order, float[] depth, int lo, int hi) {
        for (int i = lo + 1; i <= hi; i++) {
            int key = order[i];
            int j = i - 1;
            while (j >= lo && comesBefore(key, order[j], depth)) {
                order[j + 1] = order[j];
                j--;
            }
            order[j + 1] = key;
        }
    }

    private static void heapsortTransparent(int[] order, float[] depth, int lo, int hi) {
        int n = hi - lo + 1;
        for (int i = n / 2 - 1; i >= 0; i--) {
            siftDownTransparent(order, depth, lo, i, n);
        }
        for (int end = n - 1; end > 0; end--) {
            swap(order, lo, lo + end);
            siftDownTransparent(order, depth, lo, 0, end);
        }
    }

    private static void siftDownTransparent(int[] order, float[] depth, int lo, int root, int size) {
        while (true) {
            int left = 2 * root + 1;
            if (left >= size) return;
            int worst = root;
            if (comesBefore(order[lo + worst], order[lo + left], depth)) {
                worst = left;
            }
            int right = left + 1;
            if (right < size && comesBefore(order[lo + worst], order[lo + right], depth)) {
                worst = right;
            }
            if (worst == root) return;
            swap(order, lo + root, lo + worst);
            root = worst;
        }
    }

    private static void swap(int[] arr, int a, int b) {
        int tmp = arr[a];
        arr[a] = arr[b];
        arr[b] = tmp;
    }

    private static AlphaMode parseAlphaMode(String alphaMode) {
        if (alphaMode == null) return AlphaMode.OPAQUE;
        if ("BLEND".equalsIgnoreCase(alphaMode)) return AlphaMode.BLEND;
        if ("MASK".equalsIgnoreCase(alphaMode)) return AlphaMode.MASK;
        return AlphaMode.OPAQUE;
    }

    private static ViewerScene.Material resolveMaterial(ViewerScene scene, int materialIndex) {
        if (scene != null
                && scene.materials() != null
                && materialIndex >= 0
                && materialIndex < scene.materials().size()) {
            ViewerScene.Material m = scene.materials().get(materialIndex);
            if (m != null) return m;
        }
        return DEFAULT_MATERIAL;
    }

    private static ViewerScene.Texture resolveTexture(ViewerScene scene, int textureIndex) {
        if (scene != null
                && scene.textures() != null
                && textureIndex >= 0
                && textureIndex < scene.textures().size()) {
            ViewerScene.Texture t = scene.textures().get(textureIndex);
            if (t != null && t.width() > 0 && t.height() > 0 && t.argb() != null) {
                return t;
            }
        }
        return null;
    }

    static final class PreparedMesh {
        boolean active;
        int vertexOffset;
        int vertexCount;
        int triCount;
        int[] indices;
        float[] positions;
        float[] normals;
        float[] uvs;
        float[] emissiveUvs;
        float[] colors;
        boolean hasNormals;
        boolean hasFullUvs;
        boolean hasAnyUvs;
        boolean hasFullEmissiveUvs;
        boolean hasAnyEmissiveUvs;
        boolean hasFullColors;
        boolean hasAnyColors;

        float defaultOpacity;
        boolean unlit;
        boolean doubleSided;
        boolean isMask;
        boolean useMaterialBlendAlpha;
        boolean isBlendPass;
        float alphaCutoff;

        float bfR;
        float bfG;
        float bfB;
        float bfA;

        float efR;
        float efG;
        float efB;
        boolean hasEmissive;
        boolean hasEmissiveTex;

        ViewerScene.Texture baseTex;
        int[] baseTexArgb;
        int baseTexWidth;
        int baseTexHeight;

        ViewerScene.Texture emissiveTex;
        int[] emissiveTexArgb;
        int emissiveTexWidth;
        int emissiveTexHeight;

        void prepare(ViewerScene scene, ViewerScene.Mesh mesh, int vertexOffset, boolean isGeomMode) {
            if (mesh == null) {
                this.active = false;
                clearReferences();
                return;
            }
            float opacity = mesh.defaultOpacity();
            float[] pos = mesh.positions();
            if (opacity <= 0f || pos == null) {
                this.active = false;
                clearReferences();
                return;
            }

            int vCount = pos.length / 3;
            int[] idx = mesh.indices();
            int[] effectiveIndices = (idx != null && idx.length >= 3) ? idx : null;
            int tris = effectiveIndices != null ? effectiveIndices.length / 3 : vCount / 3;

            ViewerScene.Material mat = resolveMaterial(scene, mesh.materialIndex());
            AlphaMode alphaMode = parseAlphaMode(mat.alphaMode());

            this.active = true;
            this.vertexOffset = vertexOffset;
            this.vertexCount = vCount;
            this.triCount = tris;
            this.indices = effectiveIndices;
            this.positions = pos;
            this.normals = mesh.normals();
            this.hasNormals = this.normals != null && this.normals.length >= pos.length;

            this.uvs = mesh.uvs();
            this.hasFullUvs = this.uvs != null && this.uvs.length >= 2 * vCount;
            this.hasAnyUvs = this.uvs != null && this.uvs.length >= 2;

            this.emissiveUvs = mesh.emissiveUvs();
            this.hasFullEmissiveUvs = this.emissiveUvs != null && this.emissiveUvs.length >= 2 * vCount;
            this.hasAnyEmissiveUvs = this.emissiveUvs != null && this.emissiveUvs.length >= 2;

            this.colors = mesh.colors();
            this.hasFullColors = this.colors != null && this.colors.length >= 4 * vCount;
            this.hasAnyColors = this.colors != null && this.colors.length >= 4;

            this.defaultOpacity = opacity;
            this.unlit = !isGeomMode && mat.unlit();
            this.doubleSided = mat.doubleSided();
            this.isMask = (alphaMode == AlphaMode.MASK);
            this.useMaterialBlendAlpha = (alphaMode == AlphaMode.BLEND);
            this.isBlendPass = (alphaMode == AlphaMode.BLEND) || (opacity < 1.0f);
            this.alphaCutoff = Math.max(0f, mat.alphaCutoff());

            float[] bf = mat.baseColorFactor();
            this.bfR = (bf != null && bf.length > 0) ? bf[0] : 1.0f;
            this.bfG = (bf != null && bf.length > 1) ? bf[1] : 1.0f;
            this.bfB = (bf != null && bf.length > 2) ? bf[2] : 1.0f;
            this.bfA = (bf != null && bf.length > 3) ? bf[3] : 1.0f;

            float[] ef = mat.emissiveFactor();
            this.efR = (ef != null && ef.length > 0) ? ef[0] : 0.0f;
            this.efG = (ef != null && ef.length > 1) ? ef[1] : 0.0f;
            this.efB = (ef != null && ef.length > 2) ? ef[2] : 0.0f;

            ViewerScene.Texture resolvedBase = resolveTexture(scene, mat.baseColorTexture());
            this.baseTex = resolvedBase;
            if (resolvedBase != null) {
                this.baseTexArgb = resolvedBase.argb();
                this.baseTexWidth = resolvedBase.width();
                this.baseTexHeight = resolvedBase.height();
            } else {
                this.baseTexArgb = null;
                this.baseTexWidth = 0;
                this.baseTexHeight = 0;
            }

            ViewerScene.Texture resolvedEmissive = isGeomMode ? null : resolveTexture(scene, mat.emissiveTexture());
            this.emissiveTex = resolvedEmissive;
            this.hasEmissiveTex = resolvedEmissive != null;
            if (resolvedEmissive != null) {
                this.emissiveTexArgb = resolvedEmissive.argb();
                this.emissiveTexWidth = resolvedEmissive.width();
                this.emissiveTexHeight = resolvedEmissive.height();
            } else {
                this.emissiveTexArgb = null;
                this.emissiveTexWidth = 0;
                this.emissiveTexHeight = 0;
            }

            this.hasEmissive = !isGeomMode && (this.hasEmissiveTex || efR > 0f || efG > 0f || efB > 0f);
        }

        boolean hasUvsFor(int l0, int l1, int l2) {
            if (hasFullUvs) return true;
            if (!hasAnyUvs) return false;
            return uvs.length >= 2 * (Math.max(l0, Math.max(l1, l2)) + 1);
        }

        boolean hasEmissiveUvsFor(int l0, int l1, int l2) {
            if (hasFullEmissiveUvs) return true;
            if (!hasAnyEmissiveUvs) return false;
            return emissiveUvs.length >= 2 * (Math.max(l0, Math.max(l1, l2)) + 1);
        }

        boolean hasColorsFor(int l0, int l1, int l2) {
            if (hasFullColors) return true;
            if (!hasAnyColors) return false;
            return colors.length >= 4 * (Math.max(l0, Math.max(l1, l2)) + 1);
        }

        void clearReferences() {
            this.indices = null;
            this.positions = null;
            this.normals = null;
            this.uvs = null;
            this.emissiveUvs = null;
            this.colors = null;
            this.baseTex = null;
            this.baseTexArgb = null;
            this.emissiveTex = null;
            this.emissiveTexArgb = null;
        }
    }
}
