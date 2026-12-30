package dev.turboism.plugin.modelimport3d.scene;

import static dev.turboism.plugin.modelimport3d.scene.GlbBufferCodec.asList;
import static dev.turboism.plugin.modelimport3d.scene.GlbBufferCodec.getFloat;
import static dev.turboism.plugin.modelimport3d.scene.GlbBufferCodec.getInt;
import static dev.turboism.plugin.modelimport3d.scene.GlbBufferCodec.getIntLE;
import static dev.turboism.plugin.modelimport3d.scene.GlbBufferCodec.getString;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Scene node hierarchy, skinning, matrix math, and source-joint grouping for {@link GlbViewerLoader}. */
final class GlbNodeSkinTransform {

    private static final int MAX_NODE_DEPTH = 64;

    private GlbNodeSkinTransform() {}

    record NodeDef(String name, int meshIndex, int skinIndex, int[] children, float[] weights, float[] localMatrix) {}

    record SkinDef(int[] joints, float[][] jointMatrices) {}

    static List<NodeDef> parseNodes(final List<?> nodesJson) {
        if (nodesJson == null) {
            return List.of();
        }
        final List<NodeDef> nodes = new ArrayList<>(nodesJson.size());
        for (int i = 0; i < nodesJson.size(); i++) {
            final Map<?, ?> nodeMap = (Map<?, ?>) nodesJson.get(i);
            final String name = getString(nodeMap, "name", null);
            final int mesh = getInt(nodeMap, "mesh", -1);
            final int skin = getInt(nodeMap, "skin", -1);

            final List<?> childrenList = asList(nodeMap.get("children"));
            final int[] children;
            if (childrenList != null) {
                children = new int[childrenList.size()];
                for (int c = 0; c < childrenList.size(); c++) {
                    children[c] = ((Number) childrenList.get(c)).intValue();
                }
            } else {
                children = new int[0];
            }

            final List<?> weightsList = asList(nodeMap.get("weights"));
            final float[] weights;
            if (weightsList != null) {
                weights = new float[weightsList.size()];
                for (int w = 0; w < weightsList.size(); w++) {
                    float weightVal = ((Number) weightsList.get(w)).floatValue();
                    if (Float.isNaN(weightVal) || Float.isInfinite(weightVal)) {
                        throw new IllegalArgumentException("Invalid morph weight in node " + i);
                    }
                    weights[w] = weightVal;
                }
            } else {
                weights = null;
            }

            final float[] localMatrix;
            final List<?> matList = asList(nodeMap.get("matrix"));
            if (matList != null && matList.size() >= 16) {
                localMatrix = new float[16];
                for (int m = 0; m < 16; m++) {
                    localMatrix[m] = ((Number) matList.get(m)).floatValue();
                    if (Float.isNaN(localMatrix[m]) || Float.isInfinite(localMatrix[m])) {
                        throw new IllegalArgumentException("NaN or Infinity in node matrix: node=" + i);
                    }
                }
            } else {
                final float tx = getFloat(nodeMap, "translation", 0, 0.0f);
                final float ty = getFloat(nodeMap, "translation", 1, 0.0f);
                final float tz = getFloat(nodeMap, "translation", 2, 0.0f);

                final float qx = getFloat(nodeMap, "rotation", 0, 0.0f);
                final float qy = getFloat(nodeMap, "rotation", 1, 0.0f);
                final float qz = getFloat(nodeMap, "rotation", 2, 0.0f);
                final float qw = getFloat(nodeMap, "rotation", 3, 1.0f);

                final float sx = getFloat(nodeMap, "scale", 0, 1.0f);
                final float sy = getFloat(nodeMap, "scale", 1, 1.0f);
                final float sz = getFloat(nodeMap, "scale", 2, 1.0f);

                localMatrix = composeTrs(tx, ty, tz, qx, qy, qz, qw, sx, sy, sz);
            }

            nodes.add(new NodeDef(name, mesh, skin, children, weights, localMatrix));
        }
        return nodes;
    }

    static void computeWorldTransforms(
            final int nodeIdx,
            final float[] parentMatrix,
            final List<NodeDef> nodes,
            final float[][] worldMatrices,
            final boolean[] visited,
            final boolean[] visiting,
            final int depth) {
        if (depth > MAX_NODE_DEPTH) {
            throw new IllegalArgumentException(
                    "Node hierarchy depth exceeds limit of " + MAX_NODE_DEPTH + " at node " + nodeIdx);
        }
        if (visiting[nodeIdx]) {
            throw new IllegalArgumentException("Illegal cycle detected in scene nodes at node " + nodeIdx);
        }
        if (visited[nodeIdx]) {
            return;
        }

        visiting[nodeIdx] = true;
        final NodeDef node = nodes.get(nodeIdx);
        final float[] world = multiplyMatrices(parentMatrix, node.localMatrix);
        worldMatrices[nodeIdx] = world;

        for (int childIdx : node.children) {
            if (childIdx >= 0 && childIdx < nodes.size()) {
                computeWorldTransforms(childIdx, world, nodes, worldMatrices, visited, visiting, depth + 1);
            }
        }

        visiting[nodeIdx] = false;
        visited[nodeIdx] = true;
    }

    static List<SkinDef> parseSkins(
            final List<?> skinsJson,
            final List<GlbBufferCodec.Accessor> accessors,
            final List<GlbBufferCodec.BufferView> bufferViews,
            final byte[] binData,
            final float[][] worldMatrices) {
        if (skinsJson == null || skinsJson.isEmpty()) {
            return List.of();
        }

        final List<SkinDef> skins = new ArrayList<>(skinsJson.size());
        for (int sIdx = 0; sIdx < skinsJson.size(); sIdx++) {
            final Map<?, ?> skinMap = (Map<?, ?>) skinsJson.get(sIdx);
            final List<?> jointsJson = asList(skinMap.get("joints"));
            if (jointsJson == null || jointsJson.isEmpty()) {
                skins.add(new SkinDef(new int[0], new float[0][]));
                continue;
            }

            final int jointCount = jointsJson.size();
            final int[] joints = new int[jointCount];
            for (int j = 0; j < jointCount; j++) {
                joints[j] = ((Number) jointsJson.get(j)).intValue();
            }

            final float[][] ibms = new float[jointCount][16];
            if (skinMap.containsKey("inverseBindMatrices")) {
                final int ibmAccIdx = ((Number) skinMap.get("inverseBindMatrices")).intValue();
                final GlbBufferCodec.Accessor ibmAcc = accessors.get(ibmAccIdx);
                final GlbBufferCodec.BufferView bv = bufferViews.get(ibmAcc.bufferView());
                final int stride = bv.byteStride() != 0 ? bv.byteStride() : 64;
                for (int j = 0; j < jointCount; j++) {
                    final int off = bv.byteOffset() + ibmAcc.byteOffset() + j * stride;
                    for (int m = 0; m < 16; m++) {
                        float val = Float.intBitsToFloat(getIntLE(binData, off + m * 4));
                        if (Float.isNaN(val) || Float.isInfinite(val)) {
                            throw new IllegalArgumentException(
                                    "NaN or Infinity in inverseBindMatrices at skin " + sIdx + " joint " + j);
                        }
                        ibms[j][m] = val;
                    }
                }
            } else {
                for (int j = 0; j < jointCount; j++) {
                    ibms[j] = identityMatrix();
                }
            }

            final float[][] jointMatrices = new float[jointCount][16];
            for (int j = 0; j < jointCount; j++) {
                final int jointNode = joints[j];
                final float[] jw = (jointNode >= 0 && jointNode < worldMatrices.length)
                        ? worldMatrices[jointNode]
                        : identityMatrix();
                jointMatrices[j] = multiplyMatrices(jw, ibms[j]);
            }

            skins.add(new SkinDef(joints, jointMatrices));
        }

        return skins;
    }

    static void applySkinning(
            final float[] srcPos,
            final float[] srcNorm,
            final int[] joints,
            final float[] weights,
            final float[][] jointMatrices,
            final int vertexCount,
            final float[] dstPos,
            final float[] dstNorm) {
        for (int v = 0; v < vertexCount; v++) {
            final int v4 = v * 4;
            final int v3 = v * 3;

            final int j0 = joints[v4];
            final int j1 = joints[v4 + 1];
            final int j2 = joints[v4 + 2];
            final int j3 = joints[v4 + 3];

            float w0 = weights[v4];
            float w1 = weights[v4 + 1];
            float w2 = weights[v4 + 2];
            float w3 = weights[v4 + 3];

            if (Float.isNaN(w0)
                    || Float.isInfinite(w0)
                    || Float.isNaN(w1)
                    || Float.isInfinite(w1)
                    || Float.isNaN(w2)
                    || Float.isInfinite(w2)
                    || Float.isNaN(w3)
                    || Float.isInfinite(w3)) {
                throw new IllegalArgumentException("NaN or Infinity in vertex skin weights at vertex " + v);
            }

            final float sumW = w0 + w1 + w2 + w3;
            if (sumW > 0.0f && Math.abs(sumW - 1.0f) > 1e-4f) {
                final float invW = 1.0f / sumW;
                w0 *= invW;
                w1 *= invW;
                w2 *= invW;
                w3 *= invW;
            }

            final float x = srcPos[v3];
            final float y = srcPos[v3 + 1];
            final float z = srcPos[v3 + 2];

            final float nx = srcNorm[v3];
            final float ny = srcNorm[v3 + 1];
            final float nz = srcNorm[v3 + 2];

            float px = 0, py = 0, pz = 0;
            float rnx = 0, rny = 0, rnz = 0;

            if (w0 > 0 && j0 >= 0 && j0 < jointMatrices.length) {
                final float[] m = jointMatrices[j0];
                px += w0 * (m[0] * x + m[4] * y + m[8] * z + m[12]);
                py += w0 * (m[1] * x + m[5] * y + m[9] * z + m[13]);
                pz += w0 * (m[2] * x + m[6] * y + m[10] * z + m[14]);
                rnx += w0 * (m[0] * nx + m[4] * ny + m[8] * nz);
                rny += w0 * (m[1] * nx + m[5] * ny + m[9] * nz);
                rnz += w0 * (m[2] * nx + m[6] * ny + m[10] * nz);
            }
            if (w1 > 0 && j1 >= 0 && j1 < jointMatrices.length) {
                final float[] m = jointMatrices[j1];
                px += w1 * (m[0] * x + m[4] * y + m[8] * z + m[12]);
                py += w1 * (m[1] * x + m[5] * y + m[9] * z + m[13]);
                pz += w1 * (m[2] * x + m[6] * y + m[10] * z + m[14]);
                rnx += w1 * (m[0] * nx + m[4] * ny + m[8] * nz);
                rny += w1 * (m[1] * nx + m[5] * ny + m[9] * nz);
                rnz += w1 * (m[2] * nx + m[6] * ny + m[10] * nz);
            }
            if (w2 > 0 && j2 >= 0 && j2 < jointMatrices.length) {
                final float[] m = jointMatrices[j2];
                px += w2 * (m[0] * x + m[4] * y + m[8] * z + m[12]);
                py += w2 * (m[1] * x + m[5] * y + m[9] * z + m[13]);
                pz += w2 * (m[2] * x + m[6] * y + m[10] * z + m[14]);
                rnx += w2 * (m[0] * nx + m[4] * ny + m[8] * nz);
                rny += w2 * (m[1] * nx + m[5] * ny + m[9] * nz);
                rnz += w2 * (m[2] * nx + m[6] * ny + m[10] * nz);
            }
            if (w3 > 0 && j3 >= 0 && j3 < jointMatrices.length) {
                final float[] m = jointMatrices[j3];
                px += w3 * (m[0] * x + m[4] * y + m[8] * z + m[12]);
                py += w3 * (m[1] * x + m[5] * y + m[9] * z + m[13]);
                pz += w3 * (m[2] * x + m[6] * y + m[10] * z + m[14]);
                rnx += w3 * (m[0] * nx + m[4] * ny + m[8] * nz);
                rny += w3 * (m[1] * nx + m[5] * ny + m[9] * nz);
                rnz += w3 * (m[2] * nx + m[6] * ny + m[10] * nz);
            }

            dstPos[v3] = px;
            dstPos[v3 + 1] = py;
            dstPos[v3 + 2] = pz;

            final float nLen = (float) Math.sqrt(rnx * rnx + rny * rny + rnz * rnz);
            if (nLen > 1e-6f) {
                final float invN = 1.0f / nLen;
                dstNorm[v3] = rnx * invN;
                dstNorm[v3 + 1] = rny * invN;
                dstNorm[v3 + 2] = rnz * invN;
            } else {
                dstNorm[v3] = 0.0f;
                dstNorm[v3 + 1] = 1.0f;
                dstNorm[v3 + 2] = 0.0f;
            }
        }
    }

    static void applyNodeTransform(
            final float[] srcPos,
            final float[] srcNorm,
            final float[] matrix,
            final int vertexCount,
            final float[] dstPos,
            final float[] dstNorm) {
        final float a00 = matrix[0], a10 = matrix[1], a20 = matrix[2];
        final float a01 = matrix[4], a11 = matrix[5], a21 = matrix[6];
        final float a02 = matrix[8], a12 = matrix[9], a22 = matrix[10];

        final float c00 = a11 * a22 - a12 * a21;
        final float c01 = a12 * a20 - a10 * a22;
        final float c02 = a10 * a21 - a11 * a20;

        final float c10 = a02 * a21 - a01 * a22;
        final float c11 = a00 * a22 - a02 * a20;
        final float c12 = a01 * a20 - a00 * a21;

        final float c20 = a01 * a12 - a02 * a11;
        final float c21 = a02 * a10 - a00 * a12;
        final float c22 = a00 * a11 - a01 * a10;

        for (int v = 0; v < vertexCount; v++) {
            final int v3 = v * 3;
            final float x = srcPos[v3];
            final float y = srcPos[v3 + 1];
            final float z = srcPos[v3 + 2];

            float rx = matrix[0] * x + matrix[4] * y + matrix[8] * z + matrix[12];
            float ry = matrix[1] * x + matrix[5] * y + matrix[9] * z + matrix[13];
            float rz = matrix[2] * x + matrix[6] * y + matrix[10] * z + matrix[14];
            final float rw = matrix[3] * x + matrix[7] * y + matrix[11] * z + matrix[15];
            if (rw != 1.0f && rw != 0.0f) {
                final float invW = 1.0f / rw;
                rx *= invW;
                ry *= invW;
                rz *= invW;
            }

            dstPos[v3] = rx;
            dstPos[v3 + 1] = ry;
            dstPos[v3 + 2] = rz;

            final float nx = srcNorm[v3];
            final float ny = srcNorm[v3 + 1];
            final float nz = srcNorm[v3 + 2];

            final float rnx = c00 * nx + c10 * ny + c20 * nz;
            final float rny = c01 * nx + c11 * ny + c21 * nz;
            final float rnz = c02 * nx + c12 * ny + c22 * nz;

            final float nLen = (float) Math.sqrt(rnx * rnx + rny * rny + rnz * rnz);
            if (nLen > 1e-6f) {
                final float invN = 1.0f / nLen;
                dstNorm[v3] = rnx * invN;
                dstNorm[v3 + 1] = rny * invN;
                dstNorm[v3 + 2] = rnz * invN;
            } else {
                dstNorm[v3] = 0.0f;
                dstNorm[v3 + 1] = 1.0f;
                dstNorm[v3 + 2] = 0.0f;
            }
        }
    }

    /** Uses actual vertex influences. Bone labels are source labels, not anatomical guesses. */
    static List<ViewerScene.Mesh> groupBySourceJoint(
            ViewerScene.Mesh source,
            int[] joints,
            float[] weights,
            SkinDef skin,
            List<NodeDef> nodes,
            long sampleBudget,
            long vertexBudget) {
        var groups = new LinkedHashMap<Integer, List<Integer>>();
        int[] indices = source.indices();
        for (int t = 0; t + 2 < indices.length; t += 3) {
            var votes = new TreeMap<Integer, Double>();
            for (int k = 0; k < 3; k++)
                for (int influence = 0; influence < 4; influence++) {
                    int slot = indices[t + k] * 4 + influence;
                    int joint = joints[slot];
                    float weight = weights[slot];
                    if (weight > 0 && joint >= 0 && joint < skin.joints.length)
                        votes.merge(joint, (double) weight, Double::sum);
                }
            int joint = -1;
            double maximum = 0;
            for (var vote : votes.entrySet())
                if (vote.getValue() > maximum) {
                    joint = vote.getKey();
                    maximum = vote.getValue();
                }
            var triangles = groups.computeIfAbsent(joint, ignored -> new ArrayList<>());
            for (int k = 0; k < 3; k++) triangles.add(indices[t + k]);
        }
        long requiredVertices = groups.values().stream()
                .mapToLong(v -> v.stream().distinct().count())
                .sum();
        if (requiredVertices > vertexBudget
                || requiredVertices * source.controlSamples().size() > sampleBudget)
            throw new IllegalArgumentException("source joint grouping exceeds vertex/control budget");
        var result = new ArrayList<ViewerScene.Mesh>();
        for (var group : groups.entrySet()) {
            var mapping = new LinkedHashMap<Integer, Integer>();
            var compactIndices = new int[group.getValue().size()];
            for (int i = 0; i < compactIndices.length; i++)
                compactIndices[i] = mapping.computeIfAbsent(group.getValue().get(i), ignored -> mapping.size());
            int[] slots = mapping.keySet().stream().mapToInt(Integer::intValue).toArray();
            int joint = group.getKey(), node = joint < 0 ? -1 : skin.joints[joint];
            String label = node >= 0 && node < nodes.size() ? nodes.get(node).name : null;
            String part = node < 0
                    ? source.appearanceGroup()
                    : (label == null || label.isBlank() ? "Joint" : label) + " [node " + node + "]";
            var samples = source.controlSamples().stream()
                    .map(sample -> new ViewerScene.ControlSample(
                            sample.controlId(), sample.key(), compactSlots(sample.deltas(), 3, slots)))
                    .toList();
            result.add(new ViewerScene.Mesh(
                    source.name(),
                    compactSlots(source.positions(), 3, slots),
                    compactSlots(source.normals(), 3, slots),
                    compactSlots(source.uvs(), 2, slots),
                    compactSlots(source.emissiveUvs(), 2, slots),
                    compactSlots(source.colors(), 4, slots),
                    compactIndices,
                    source.materialIndex(),
                    source.visible(),
                    source.appearanceGroup(),
                    part,
                    samples,
                    source.opacityControls()));
        }
        return result;
    }

    private static float[] compactSlots(float[] source, int width, int[] slots) {
        if (source == null) return null;
        var result = new float[slots.length * width];
        for (int i = 0; i < slots.length; i++) System.arraycopy(source, slots[i] * width, result, i * width, width);
        return result;
    }

    static float[] composeTrs(
            final float tx,
            final float ty,
            final float tz,
            float qx,
            float qy,
            float qz,
            float qw,
            final float sx,
            final float sy,
            final float sz) {
        if (Float.isNaN(tx)
                || Float.isInfinite(tx)
                || Float.isNaN(ty)
                || Float.isInfinite(ty)
                || Float.isNaN(tz)
                || Float.isInfinite(tz)
                || Float.isNaN(qx)
                || Float.isInfinite(qx)
                || Float.isNaN(qy)
                || Float.isInfinite(qy)
                || Float.isNaN(qz)
                || Float.isInfinite(qz)
                || Float.isNaN(qw)
                || Float.isInfinite(qw)
                || Float.isNaN(sx)
                || Float.isInfinite(sx)
                || Float.isNaN(sy)
                || Float.isInfinite(sy)
                || Float.isNaN(sz)
                || Float.isInfinite(sz)) {
            throw new IllegalArgumentException("NaN or Infinity in node TRS parameters");
        }

        final float qLen = (float) Math.sqrt(qx * qx + qy * qy + qz * qz + qw * qw);
        if (qLen > 0.0f) {
            final float invQ = 1.0f / qLen;
            qx *= invQ;
            qy *= invQ;
            qz *= invQ;
            qw *= invQ;
        }

        final float xx = qx * qx, yy = qy * qy, zz = qz * qz;
        final float xy = qx * qy, xz = qx * qz, yz = qy * qz;
        final float wx = qw * qx, wy = qw * qy, wz = qw * qz;

        final float[] m = new float[16];
        m[0] = (1.0f - 2.0f * (yy + zz)) * sx;
        m[1] = (2.0f * (xy + wz)) * sx;
        m[2] = (2.0f * (xz - wy)) * sx;
        m[3] = 0.0f;
        m[4] = (2.0f * (xy - wz)) * sy;
        m[5] = (1.0f - 2.0f * (xx + zz)) * sy;
        m[6] = (2.0f * (yz + wx)) * sy;
        m[7] = 0.0f;
        m[8] = (2.0f * (xz + wy)) * sz;
        m[9] = (2.0f * (yz - wx)) * sz;
        m[10] = (1.0f - 2.0f * (xx + yy)) * sz;
        m[11] = 0.0f;
        m[12] = tx;
        m[13] = ty;
        m[14] = tz;
        m[15] = 1.0f;
        return m;
    }

    static float[] multiplyMatrices(final float[] a, final float[] b) {
        final float[] r = new float[16];
        for (int col = 0; col < 4; col++) {
            final int bCol = col * 4;
            for (int row = 0; row < 4; row++) {
                r[bCol + row] = a[row] * b[bCol]
                        + a[4 + row] * b[bCol + 1]
                        + a[8 + row] * b[bCol + 2]
                        + a[12 + row] * b[bCol + 3];
            }
        }
        return r;
    }

    static float[] identityMatrix() {
        return new float[] {
            1, 0, 0, 0,
            0, 1, 0, 0,
            0, 0, 1, 0,
            0, 0, 0, 1
        };
    }
}
