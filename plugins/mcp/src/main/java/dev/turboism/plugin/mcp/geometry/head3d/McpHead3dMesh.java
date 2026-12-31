package dev.turboism.plugin.mcp.geometry.head3d;

import dev.turboism.sdk.json.Json;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Canonical 3D anime head-and-neck reference mesh supporting built-in anatomical presets and
 * bounded external {@code .obj}/{@code .glb} meshes in Y-down Cubism orientation.
 */
public final class McpHead3dMesh {

    /** Cross-package constant or field for preset standard. */
    public static final String PRESET_STANDARD = "anime_standard";
    /** Cross-package constant or field for preset chibi. */
    public static final String PRESET_CHIBI = "anime_chibi";
    /** Cross-package constant or field for preset sharp. */
    public static final String PRESET_SHARP = "anime_sharp";

    static final Set<String> PRESETS = Set.of(PRESET_STANDARD, PRESET_CHIBI, PRESET_SHARP);

    static final byte REGION_HEAD = 0;
    static final byte REGION_NECK = 1;
    static final byte REGION_EAR = 2;

    /** Maximum accepted 3D head mesh file size in bytes. */
    public static final int MAX_FILE_BYTES = 16 * 1024 * 1024;

    static final int MAX_VERTICES = 65_536;
    static final int MAX_TRIANGLES = 131_072;

    private static final int GLB_MAGIC = 0x46546C67;
    private static final int GLB_VERSION = 2;
    private static final int GLB_HEADER_BYTES = 12;
    private static final int GLB_CHUNK_HEADER_BYTES = 8;
    private static final int GLB_CHUNK_JSON = 0x4E4F534A;
    private static final int GLB_CHUNK_BIN = 0x004E4942;
    private static final int GLTF_COMP_UNSIGNED_BYTE = 5121;
    private static final int GLTF_COMP_UNSIGNED_SHORT = 5123;
    private static final int GLTF_COMP_UNSIGNED_INT = 5125;
    private static final int GLTF_COMP_FLOAT = 5126;
    private static final int FLOAT_BYTES = 4;
    private static final int VEC3_STRIDE = 12;

    private static final int PRESET_LAT = 36;
    private static final int PRESET_LON = 48;
    private static final int NECK_ROWS = 10;
    private static final int NECK_COLS = 24;
    private static final int EAR_U = 8;
    private static final int EAR_V = 12;
    private static final float CROWN_Y = -1.08F;
    private static final float EYE_Y = 0.02F;
    private static final float MOUTH_Y = 0.56F;
    private static final float NECK_TOP_Y = 0.48F;
    private static final float NECK_BASE_Y = 1.52F;
    private static final float PIVOT_Y = 0.65F;
    private static final float PIVOT_Z = -0.18F;
    private static final float NECK_SKIN_TOP_Y = 0.56F;
    private static final float NECK_SKIN_BOTTOM_Y = 1.45F;
    private static final float CUSTOM_NECK_ASPECT_THRESHOLD = 1.35F;
    private static final double FRONT_FACE_DEPTH = 0.78;
    private static final double BACK_SKULL_DEPTH = 0.98;

    private static final Map<String, McpHead3dMesh> PRESET_CACHE = buildPresetCache();

    private final String sourceLabel;
    private final float[] xyz;
    private final int[] triangles;
    private final byte[] regions;
    private final int[] midlineIndices;
    private final int[] eyeLineIndices;
    private final int[] mouthLineIndices;
    private final float crownY;
    private final float eyeY;
    private final float chinY;
    private final float neckBaseY;
    private final float pivotY;
    private final float pivotZ;
    private final float faceHalfWidth;

    private McpHead3dMesh(
            final String sourceLabel,
            final float[] xyz,
            final int[] triangles,
            final byte[] regions,
            final int[] midlineIndices,
            final int[] eyeLineIndices,
            final int[] mouthLineIndices,
            final float crownY,
            final float eyeY,
            final float chinY,
            final float neckBaseY,
            final float pivotY,
            final float pivotZ,
            final float faceHalfWidth) {
        this.sourceLabel = sourceLabel;
        this.xyz = xyz;
        this.triangles = triangles;
        this.regions = regions;
        this.midlineIndices = midlineIndices;
        this.eyeLineIndices = eyeLineIndices;
        this.mouthLineIndices = mouthLineIndices;
        this.crownY = crownY;
        this.eyeY = eyeY;
        this.chinY = chinY;
        this.neckBaseY = neckBaseY;
        this.pivotY = pivotY;
        this.pivotZ = pivotZ;
        this.faceHalfWidth = faceHalfWidth;
    }

    /**
     * Returns an immutable cached built-in anime head preset.
     *
     * @param name the name
     * @return the result
     */
    public static McpHead3dMesh preset(final String name) {
        final String key =
                (name == null || name.isBlank()) ? PRESET_STANDARD : name.trim().toLowerCase(Locale.ROOT);
        final McpHead3dMesh mesh = PRESET_CACHE.get(key);
        if (mesh == null) {
            throw new IllegalArgumentException("Unknown 3D head preset: " + name + " (allowed: " + PRESETS + ")");
        }
        return mesh;
    }

    /**
     * Handles source label.
     *
     * @return the result
     */
    public String sourceLabel() {
        return sourceLabel;
    }

    /** Returns true when this mesh is one of the built-in stylized anime presets. */
    boolean isBuiltInPreset() {
        return PRESET_STANDARD.equals(sourceLabel)
                || PRESET_CHIBI.equals(sourceLabel)
                || PRESET_SHARP.equals(sourceLabel);
    }

    /**
     * Handles vertex count.
     *
     * @return the result
     */
    public int vertexCount() {
        return xyz.length / 3;
    }

    /**
     * Handles triangle count.
     *
     * @return the result
     */
    public int triangleCount() {
        return triangles.length / 3;
    }

    float vx(final int index) {
        return xyz[index * 3];
    }

    float vy(final int index) {
        return xyz[index * 3 + 1];
    }

    float vz(final int index) {
        return xyz[index * 3 + 2];
    }

    int[] triangles() {
        return triangles;
    }

    byte region(final int index) {
        return regions[index];
    }

    int[] midlineIndices() {
        return midlineIndices;
    }

    int[] eyeLineIndices() {
        return eyeLineIndices;
    }

    int[] mouthLineIndices() {
        return mouthLineIndices;
    }

    /**
     * Handles crown y.
     *
     * @return the result
     */
    public float crownY() {
        return crownY;
    }

    /**
     * Handles eye y.
     *
     * @return the result
     */
    public float eyeY() {
        return eyeY;
    }

    /**
     * Handles chin y.
     *
     * @return the result
     */
    public float chinY() {
        return chinY;
    }

    /**
     * Handles neck base y.
     *
     * @return the result
     */
    public float neckBaseY() {
        return neckBaseY;
    }

    float pivotY() {
        return pivotY;
    }

    float pivotZ() {
        return pivotZ;
    }

    /**
     * Handles face half width.
     *
     * @return the result
     */
    public float faceHalfWidth() {
        return faceHalfWidth;
    }

    /** Computes rotated and perspective-projected canonical coordinates for every mesh vertex. */
    float[] projectVertices(final double yawDeg, final double pitchDeg, final double rollDeg, final double camDist) {
        final int n = vertexCount();
        final float[] out = new float[n * 3];
        for (int i = 0; i < n; i++) {
            final double x = xyz[i * 3];
            final double y = xyz[i * 3 + 1];
            final double z = xyz[i * 3 + 2];
            double w = 1.0;
            if (regions[i] == REGION_NECK) {
                w = 1.0 - smoothstep(NECK_SKIN_TOP_Y, NECK_SKIN_BOTTOM_Y, y);
            }
            projectPoint(x, y, z, pivotY, pivotZ, yawDeg * w, pitchDeg * w, rollDeg * w, camDist, out, i * 3);
        }
        return out;
    }

    /** Rotates one canonical 3D point around the neck-skull joint and applies perspective projection. */
    static void projectPoint(
            final double x,
            final double y,
            final double z,
            final double pivotY,
            final double pivotZ,
            final double yawDeg,
            final double pitchDeg,
            final double rollDeg,
            final double camDist,
            final float[] out,
            final int offset) {
        final double lx = x;
        final double ly = y - pivotY;
        final double lz = z - pivotZ;

        // Yaw: positive turns viewer-right (+Z moves +X).
        final double ry = Math.toRadians(yawDeg);
        final double cy = Math.cos(ry);
        final double sy = Math.sin(ry);
        final double x1 = cy * lx + sy * lz;
        final double z1 = -sy * lx + cy * lz;

        // Pitch: positive tilts head UP (+Z moves -Y in Cubism Y-down coordinates).
        final double rp = Math.toRadians(pitchDeg);
        final double cp = Math.cos(rp);
        final double sp = Math.sin(rp);
        final double y2 = cp * ly - sp * z1;
        final double z2 = sp * ly + cp * z1;

        // Roll: positive tilts clockwise in screen space.
        final double rr = Math.toRadians(rollDeg);
        final double cr = Math.cos(rr);
        final double sr = Math.sin(rr);
        final double x3 = cr * x1 - sr * y2;
        final double y3 = sr * x1 + cr * y2;

        final double wx = x3;
        final double wy = y3 + pivotY;
        final double wz = z2 + pivotZ;
        final double persp = camDist / Math.max(0.5, camDist - wz);
        out[offset] = (float) (wx * persp);
        out[offset + 1] = (float) (wy * persp);
        out[offset + 2] = (float) wz;
    }

    /** Samples approximate front-hemisphere canonical depth Z at normalized face position (x, y). */
    double sampleFrontDepth(final double x, final double y) {
        final double nx = x / Math.max(0.1, faceHalfWidth);
        final double ny;
        if (y < 0.0) {
            ny = y / Math.max(0.1, Math.abs(crownY));
        } else {
            ny = y / Math.max(0.1, chinY);
        }
        final double r2 = nx * nx + ny * ny;
        final double dome = FRONT_FACE_DEPTH * Math.sqrt(Math.max(0.0, 1.0 - Math.min(0.98, r2 * 0.82)));
        final double eyeHollow = -0.045 * gauss(Math.abs(x), 0.38, 0.20) * gauss(y, EYE_Y, 0.14);
        final double cheek = 0.075 * gauss(Math.abs(x), 0.48, 0.22) * gauss(y, 0.34, 0.17);
        final double nose = 0.12 * gauss(x, 0.0, 0.075) * gauss(y, 0.26, 0.085);
        final double chinPad = 0.05 * gauss(x, 0.0, 0.20) * gauss(y, chinY - 0.14, 0.14);
        return Math.max(-0.15, dome + eyeHollow + cheek + nose + chinPad);
    }

    /**
     * Summarizes mesh geometry for MCP responses.
     *
     * @return immutable geometry summary map
     */
    public Map<String, Object> summary() {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("source", sourceLabel);
        out.put("vertexCount", vertexCount());
        out.put("triangleCount", triangleCount());
        out.put("crownY", crownY);
        out.put("eyeY", eyeY);
        out.put("chinY", chinY);
        out.put("neckBaseY", neckBaseY);
        out.put("faceHalfWidth", faceHalfWidth);
        return Map.copyOf(out);
    }

    /**
     * Parses a Wavefront OBJ mesh and normalizes it to the canonical Y-down anime head frame.
     *
     * @param bytes the bytes
     * @param yUp the y up
     * @param yawOffsetDeg the yaw offset deg
     * @return the result
     */
    public static McpHead3dMesh parseObj(final byte[] bytes, final boolean yUp, final double yawOffsetDeg) {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_FILE_BYTES) {
            throw new IllegalArgumentException("OBJ payload is empty or exceeds 16 MiB limit");
        }
        final String text = new String(bytes, StandardCharsets.UTF_8);
        final FloatList verts = new FloatList();
        final IntList tris = new IntList();
        for (final String rawLine : text.split("\\R")) {
            final String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            if (line.startsWith("v ")) {
                final String[] parts = line.split("\\s+");
                if (parts.length < 4) throw new IllegalArgumentException("Malformed OBJ vertex line");
                final float x = parseFiniteFloat(parts[1]);
                final float y = parseFiniteFloat(parts[2]);
                final float z = parseFiniteFloat(parts[3]);
                verts.add(x);
                verts.add(y);
                verts.add(z);
                if (verts.size() / 3 > MAX_VERTICES) {
                    throw new IllegalArgumentException("OBJ vertex count exceeds limit " + MAX_VERTICES);
                }
            } else if (line.startsWith("f ")) {
                final String[] parts = line.split("\\s+");
                if (parts.length < 4) continue;
                final int vCount = verts.size() / 3;
                final int[] poly = new int[parts.length - 1];
                for (int i = 1; i < parts.length; i++) {
                    final String token = parts[i].split("/")[0];
                    final int rawIdx = Integer.parseInt(token);
                    final int idx = rawIdx < 0 ? vCount + rawIdx : rawIdx - 1;
                    if (idx < 0 || idx >= vCount) {
                        throw new IllegalArgumentException("OBJ face vertex index out of range: " + rawIdx);
                    }
                    poly[i - 1] = idx;
                }
                for (int i = 1; i + 1 < poly.length; i++) {
                    tris.add(poly[0]);
                    tris.add(poly[i]);
                    tris.add(poly[i + 1]);
                    if (tris.size() / 3 > MAX_TRIANGLES) {
                        throw new IllegalArgumentException("OBJ triangle count exceeds limit " + MAX_TRIANGLES);
                    }
                }
            }
        }
        if (verts.size() < 9 || tris.size() < 3) {
            throw new IllegalArgumentException("OBJ contains no valid triangle geometry");
        }
        return normalizeCustomMesh("custom_obj", verts.toArray(), tris.toArray(), yUp, yawOffsetDeg);
    }

    /**
     * Parses a binary glTF 2.0 (.glb) mesh and normalizes it to the canonical Y-down head frame.
     *
     * @param bytes the bytes
     * @param yUp the y up
     * @param yawOffsetDeg the yaw offset deg
     * @return the result
     */
    public static McpHead3dMesh parseGlb(final byte[] bytes, final boolean yUp, final double yawOffsetDeg) {
        if (bytes == null || bytes.length < GLB_HEADER_BYTES || bytes.length > MAX_FILE_BYTES) {
            throw new IllegalArgumentException("GLB payload is invalid or exceeds 16 MiB limit");
        }
        final ByteBuffer buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        final int magic = buf.getInt();
        final int version = buf.getInt();
        final int totalLen = buf.getInt();
        if (magic != GLB_MAGIC || version != GLB_VERSION || totalLen > bytes.length) {
            throw new IllegalArgumentException("Invalid GLB 2.0 header");
        }
        byte[] jsonBytes = null;
        byte[] binBytes = null;
        int pos = GLB_HEADER_BYTES;
        while (pos + GLB_CHUNK_HEADER_BYTES <= totalLen) {
            final int chunkLen = buf.getInt(pos);
            final int chunkType = buf.getInt(pos + 4);
            pos += GLB_CHUNK_HEADER_BYTES;
            if (chunkLen < 0 || pos + chunkLen > totalLen) {
                throw new IllegalArgumentException("Truncated GLB chunk");
            }
            if (chunkType == GLB_CHUNK_JSON && jsonBytes == null) {
                jsonBytes = Arrays.copyOfRange(bytes, pos, pos + chunkLen);
            } else if (chunkType == GLB_CHUNK_BIN && binBytes == null) {
                binBytes = Arrays.copyOfRange(bytes, pos, pos + chunkLen);
            }
            pos += chunkLen;
        }
        if (jsonBytes == null || binBytes == null) {
            throw new IllegalArgumentException("GLB must contain both JSON and BIN chunks");
        }
        final Map<String, ?> root = Json.parseObject(jsonBytes);
        final List<?> meshes = asList(root.get("meshes"), "meshes");
        final List<?> accessors = asList(root.get("accessors"), "accessors");
        final List<?> bufferViews = asList(root.get("bufferViews"), "bufferViews");
        final FloatList allVerts = new FloatList();
        final IntList allTris = new IntList();
        final ByteBuffer bin = ByteBuffer.wrap(binBytes).order(ByteOrder.LITTLE_ENDIAN);

        for (Object rawMesh : meshes) {
            if (!(rawMesh instanceof Map<?, ?> meshMap)) continue;
            final List<?> primitives = asList(meshMap.get("primitives"), "primitives");
            for (Object rawPrim : primitives) {
                if (!(rawPrim instanceof Map<?, ?> prim)) continue;
                if (!(prim.get("attributes") instanceof Map<?, ?> attrs)
                        || !(attrs.get("POSITION") instanceof Number posAccIdx)) {
                    continue;
                }
                final int baseVertex = allVerts.size() / 3;
                final int addedVerts =
                        readVec3FloatAccessor(bin, accessors, bufferViews, posAccIdx.intValue(), allVerts);
                if (allVerts.size() / 3 > MAX_VERTICES) {
                    throw new IllegalArgumentException("GLB vertex count exceeds limit " + MAX_VERTICES);
                }
                if (prim.get("indices") instanceof Number idxAccIdx) {
                    readIndicesAccessor(
                            bin, accessors, bufferViews, idxAccIdx.intValue(), baseVertex, addedVerts, allTris);
                } else {
                    for (int i = 0; i + 2 < addedVerts; i += 3) {
                        allTris.add(baseVertex + i);
                        allTris.add(baseVertex + i + 1);
                        allTris.add(baseVertex + i + 2);
                    }
                }
                if (allTris.size() / 3 > MAX_TRIANGLES) {
                    throw new IllegalArgumentException("GLB triangle count exceeds limit " + MAX_TRIANGLES);
                }
            }
        }
        if (allVerts.size() < 9 || allTris.size() < 3) {
            throw new IllegalArgumentException("GLB contains no valid POSITION triangle geometry");
        }
        return normalizeCustomMesh("custom_glb", allVerts.toArray(), allTris.toArray(), yUp, yawOffsetDeg);
    }

    private static int readVec3FloatAccessor(
            final ByteBuffer bin,
            final List<?> accessors,
            final List<?> bufferViews,
            final int accessorIdx,
            final FloatList out) {
        final Map<?, ?> acc = asMap(accessors, accessorIdx, "accessor");
        final int compType = intField(acc, "componentType");
        if (compType != GLTF_COMP_FLOAT || !"VEC3".equals(acc.get("type"))) {
            throw new IllegalArgumentException("GLB POSITION accessor must be VEC3 FLOAT");
        }
        final int count = intField(acc, "count");
        final int bvIdx = intField(acc, "bufferView");
        final int accOffset = optionalInt(acc, "byteOffset", 0);
        final Map<?, ?> bv = asMap(bufferViews, bvIdx, "bufferView");
        final int bvOffset = optionalInt(bv, "byteOffset", 0);
        final int stride = Math.max(VEC3_STRIDE, optionalInt(bv, "byteStride", VEC3_STRIDE));
        final int start = bvOffset + accOffset;
        if (count < 0 || start < 0 || (long) start + (long) (count - 1) * stride + VEC3_STRIDE > bin.capacity()) {
            throw new IllegalArgumentException("GLB POSITION accessor exceeds BIN chunk bounds");
        }
        for (int i = 0; i < count; i++) {
            final int off = start + i * stride;
            final float x = bin.getFloat(off);
            final float y = bin.getFloat(off + FLOAT_BYTES);
            final float z = bin.getFloat(off + FLOAT_BYTES * 2);
            if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z)) {
                throw new IllegalArgumentException("GLB contains non-finite vertex coordinate");
            }
            out.add(x);
            out.add(y);
            out.add(z);
        }
        return count;
    }

    private static void readIndicesAccessor(
            final ByteBuffer bin,
            final List<?> accessors,
            final List<?> bufferViews,
            final int accessorIdx,
            final int baseVertex,
            final int vertexCount,
            final IntList out) {
        final Map<?, ?> acc = asMap(accessors, accessorIdx, "indices accessor");
        final int compType = intField(acc, "componentType");
        final int count = intField(acc, "count");
        final int bvIdx = intField(acc, "bufferView");
        final int accOffset = optionalInt(acc, "byteOffset", 0);
        final Map<?, ?> bv = asMap(bufferViews, bvIdx, "indices bufferView");
        final int bvOffset = optionalInt(bv, "byteOffset", 0);
        final int elemBytes =
                switch (compType) {
                    case GLTF_COMP_UNSIGNED_BYTE -> 1;
                    case GLTF_COMP_UNSIGNED_SHORT -> 2;
                    case GLTF_COMP_UNSIGNED_INT -> 4;
                    default -> throw new IllegalArgumentException("Unsupported GLB index componentType: " + compType);
                };
        final int stride = Math.max(elemBytes, optionalInt(bv, "byteStride", elemBytes));
        final int start = bvOffset + accOffset;
        if (count < 3 || start < 0 || (long) start + (long) (count - 1) * stride + elemBytes > bin.capacity()) {
            throw new IllegalArgumentException("GLB index accessor exceeds BIN chunk bounds");
        }
        final int triCount = count / 3;
        for (int t = 0; t < triCount; t++) {
            for (int k = 0; k < 3; k++) {
                final int off = start + (t * 3 + k) * stride;
                final int local =
                        switch (compType) {
                            case GLTF_COMP_UNSIGNED_BYTE -> bin.get(off) & 0xFF;
                            case GLTF_COMP_UNSIGNED_SHORT -> bin.getShort(off) & 0xFFFF;
                            default -> bin.getInt(off);
                        };
                if (local < 0 || local >= vertexCount) {
                    throw new IllegalArgumentException("GLB triangle index out of bounds: " + local);
                }
                out.add(baseVertex + local);
            }
        }
    }

    private static McpHead3dMesh normalizeCustomMesh(
            final String label,
            final float[] rawVerts,
            final int[] rawTris,
            final boolean yUp,
            final double yawOffsetDeg) {
        final int n = rawVerts.length / 3;
        final float[] verts = new float[rawVerts.length];
        final double ry = Math.toRadians(yawOffsetDeg);
        final double cy = Math.cos(ry);
        final double sy = Math.sin(ry);

        double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < n; i++) {
            final double ox = rawVerts[i * 3];
            final double oy = yUp ? -rawVerts[i * 3 + 1] : rawVerts[i * 3 + 1];
            final double oz = rawVerts[i * 3 + 2];
            final double rx = cy * ox + sy * oz;
            final double rz = -sy * ox + cy * oz;
            verts[i * 3] = (float) rx;
            verts[i * 3 + 1] = (float) oy;
            verts[i * 3 + 2] = (float) rz;
            if (rx < minX) minX = rx;
            if (rx > maxX) maxX = rx;
            if (oy < minY) minY = oy;
            if (oy > maxY) maxY = oy;
            if (rz < minZ) minZ = rz;
            if (rz > maxZ) maxZ = rz;
        }
        final double spanX = Math.max(1e-5, maxX - minX);
        final double spanY = Math.max(1e-5, maxY - minY);
        final double midX = (minX + maxX) * 0.5;
        final double midZ = (minZ + maxZ) * 0.5;
        final boolean hasNeck = (spanY / spanX) > CUSTOM_NECK_ASPECT_THRESHOLD;
        final double targetBottomY = hasNeck ? NECK_BASE_Y : 0.92;
        final double scale = (targetBottomY - CROWN_Y) / spanY;

        final byte[] regions = new byte[n];
        final float chinEst = 0.92F;
        double maxHeadHalfW = 0.0;
        for (int i = 0; i < n; i++) {
            final float nx = (float) ((verts[i * 3] - midX) * scale);
            final float ny = (float) (CROWN_Y + (verts[i * 3 + 1] - minY) * scale);
            final float nz = (float) ((verts[i * 3 + 2] - midZ) * scale);
            verts[i * 3] = nx;
            verts[i * 3 + 1] = ny;
            verts[i * 3 + 2] = nz;
            if (hasNeck && ny > chinEst - 0.08F && Math.abs(nx) < 0.48F) {
                regions[i] = REGION_NECK;
            } else {
                regions[i] = REGION_HEAD;
                if (ny >= -0.45F && ny <= 0.45F && Math.abs(nx) > maxHeadHalfW) {
                    maxHeadHalfW = Math.abs(nx);
                }
            }
        }
        final int[] tris = Arrays.copyOf(rawTris, rawTris.length);
        if (yUp) {
            // Flipping Y mirrors handedness; swap two indices per triangle to preserve front-face winding.
            for (int t = 0; t + 2 < tris.length; t += 3) {
                final int tmp = tris[t + 1];
                tris[t + 1] = tris[t + 2];
                tris[t + 2] = tmp;
            }
        }
        final float halfW = (float) Math.max(0.5, maxHeadHalfW > 0.0 ? maxHeadHalfW : 0.93);
        return new McpHead3dMesh(
                label,
                verts,
                tris,
                regions,
                new int[0],
                new int[0],
                new int[0],
                CROWN_Y,
                EYE_Y,
                chinEst,
                (float) targetBottomY,
                PIVOT_Y,
                PIVOT_Z,
                halfW);
    }

    private static Map<String, McpHead3dMesh> buildPresetCache() {
        final Map<String, McpHead3dMesh> map = new LinkedHashMap<>();
        map.put(PRESET_STANDARD, buildPreset(PRESET_STANDARD, 0.64, 0.038, 0.92, 0.14, 0.93, 0.27));
        map.put(PRESET_CHIBI, buildPreset(PRESET_CHIBI, 0.78, 0.055, 0.84, 0.10, 0.98, 0.26));
        map.put(PRESET_SHARP, buildPreset(PRESET_SHARP, 0.54, 0.025, 0.98, 0.17, 0.90, 0.28));
        return Map.copyOf(map);
    }

    private static McpHead3dMesh buildPreset(
            final String name,
            final double jawTaper,
            final double cheekPad,
            final double chinY,
            final double noseZ,
            final double skullRx,
            final double neckR) {
        final FloatList verts = new FloatList();
        final IntList tris = new IntList();
        final List<Byte> regionList = new ArrayList<>();

        for (int i = 0; i <= PRESET_LAT; i++) {
            final double v = (double) i / PRESET_LAT;
            for (int j = 0; j < PRESET_LON; j++) {
                final double phi = -Math.PI + (2.0 * Math.PI * j) / PRESET_LON;
                final double[] p = evalAnimeHeadPoint(v, phi, jawTaper, cheekPad, chinY, noseZ, skullRx);
                verts.add((float) p[0]);
                verts.add((float) p[1]);
                verts.add((float) p[2]);
                regionList.add(REGION_HEAD);
            }
        }
        for (int i = 0; i < PRESET_LAT; i++) {
            for (int j = 0; j < PRESET_LON; j++) {
                final int jn = (j + 1) % PRESET_LON;
                final int a = i * PRESET_LON + j;
                final int b = i * PRESET_LON + jn;
                final int c = (i + 1) * PRESET_LON + jn;
                final int d = (i + 1) * PRESET_LON + j;
                tris.add(a);
                tris.add(b);
                tris.add(c);
                tris.add(a);
                tris.add(c);
                tris.add(d);
            }
        }

        // Neck cylinder behind the jaw.
        final int neckStart = verts.size() / 3;
        for (int i = 0; i <= NECK_ROWS; i++) {
            final double t = (double) i / NECK_ROWS;
            final double y = NECK_TOP_Y + t * (NECK_BASE_Y - NECK_TOP_Y);
            final double r = neckR * (1.0 + 0.14 * t * t);
            final double cz = -0.18 - 0.04 * t;
            for (int j = 0; j < NECK_COLS; j++) {
                final double phi = -Math.PI + (2.0 * Math.PI * j) / NECK_COLS;
                verts.add((float) (r * Math.sin(phi)));
                verts.add((float) y);
                verts.add((float) (cz + r * Math.cos(phi)));
                regionList.add(REGION_NECK);
            }
        }
        for (int i = 0; i < NECK_ROWS; i++) {
            for (int j = 0; j < NECK_COLS; j++) {
                final int jn = (j + 1) % NECK_COLS;
                final int a = neckStart + i * NECK_COLS + j;
                final int b = neckStart + i * NECK_COLS + jn;
                final int c = neckStart + (i + 1) * NECK_COLS + jn;
                final int d = neckStart + (i + 1) * NECK_COLS + j;
                tris.add(a);
                tris.add(b);
                tris.add(c);
                tris.add(a);
                tris.add(c);
                tris.add(d);
            }
        }

        // Subtle anime ears tucked behind the jaw plane.
        for (double side : new double[] {-1.0, 1.0}) {
            final int earStart = verts.size() / 3;
            for (int i = 0; i <= EAR_U; i++) {
                final double th = ((double) i / EAR_U) * Math.PI;
                for (int j = 0; j < EAR_V; j++) {
                    final double ph = (2.0 * Math.PI * j) / EAR_V;
                    final double ex = side * (skullRx * 0.90 + 0.13 * Math.sin(th) * Math.max(-0.2, Math.cos(ph)));
                    final double ey = 0.20 + 0.22 * Math.cos(th);
                    final double ez = -0.08 + 0.10 * Math.sin(th) * Math.sin(ph);
                    verts.add((float) ex);
                    verts.add((float) ey);
                    verts.add((float) ez);
                    regionList.add(REGION_EAR);
                }
            }
            for (int i = 0; i < EAR_U; i++) {
                for (int j = 0; j < EAR_V; j++) {
                    final int jn = (j + 1) % EAR_V;
                    final int a = earStart + i * EAR_V + j;
                    final int b = earStart + i * EAR_V + jn;
                    final int c = earStart + (i + 1) * EAR_V + jn;
                    final int d = earStart + (i + 1) * EAR_V + j;
                    if (side > 0.0) {
                        tris.add(a);
                        tris.add(b);
                        tris.add(c);
                        tris.add(a);
                        tris.add(c);
                        tris.add(d);
                    } else {
                        tris.add(a);
                        tris.add(c);
                        tris.add(b);
                        tris.add(a);
                        tris.add(d);
                        tris.add(c);
                    }
                }
            }
        }

        final int frontCol = PRESET_LON / 2;
        final int[] midline = new int[PRESET_LAT + 1];
        for (int i = 0; i <= PRESET_LAT; i++) {
            midline[i] = i * PRESET_LON + frontCol;
        }
        final int eyeRow = (int) Math.round((EYE_Y - CROWN_Y) / (chinY - CROWN_Y) * PRESET_LAT);
        final int eyeStart = PRESET_LON / 4;
        final int eyeEnd = (3 * PRESET_LON) / 4;
        final int[] eyeLine = new int[eyeEnd - eyeStart + 1];
        for (int j = eyeStart; j <= eyeEnd; j++) {
            eyeLine[j - eyeStart] = eyeRow * PRESET_LON + j;
        }
        final int mouthRow = (int) Math.round((MOUTH_Y - CROWN_Y) / (chinY - CROWN_Y) * PRESET_LAT);
        final int mouthStart = PRESET_LON / 3;
        final int mouthEnd = (2 * PRESET_LON) / 3;
        final int[] mouthLine = new int[mouthEnd - mouthStart + 1];
        for (int j = mouthStart; j <= mouthEnd; j++) {
            mouthLine[j - mouthStart] = mouthRow * PRESET_LON + j;
        }

        final byte[] regionArray = new byte[regionList.size()];
        for (int i = 0; i < regionList.size(); i++) {
            regionArray[i] = regionList.get(i);
        }
        return new McpHead3dMesh(
                name,
                verts.toArray(),
                tris.toArray(),
                regionArray,
                midline,
                eyeLine,
                mouthLine,
                CROWN_Y,
                EYE_Y,
                (float) chinY,
                NECK_BASE_Y,
                PIVOT_Y,
                PIVOT_Z,
                (float) skullRx);
    }

    private static double[] evalAnimeHeadPoint(
            final double v,
            final double phi,
            final double jawTaper,
            final double cheekPad,
            final double chinY,
            final double noseZ,
            final double skullRx) {
        final double y = CROWN_Y + v * (chinY - CROWN_Y);
        final double c = Math.cos(phi);
        final double s = Math.sin(phi);
        final double frontW = Math.max(0.0, c);
        final double sideW = Math.abs(s);

        final double rx;
        final double rzFront;
        final double rzBack;
        if (y < -0.15) {
            final double tTop = (y - (-0.15)) / (CROWN_Y - (-0.15));
            final double rLat = Math.sqrt(Math.max(0.0, 1.0 - tTop * tTop));
            rx = skullRx * rLat;
            rzFront = FRONT_FACE_DEPTH * rLat;
            rzBack = BACK_SKULL_DEPTH * rLat;
        } else {
            final double tLow = (y - (-0.15)) / (chinY - (-0.15));
            final double upperProfile = 1.0 - 0.12 * smoothstep(0.0, 0.55, tLow);
            final double lowerClose =
                    Math.pow(Math.max(0.0, 1.0 - Math.pow(Math.max(0.0, (tLow - 0.30) / 0.70), 2.05)), 0.58);
            double baseRx = skullRx * upperProfile * lowerClose;
            baseRx *= 1.0 - (1.0 - jawTaper) * 0.25 * smoothstep(0.35, 0.90, tLow) * frontW;
            rx = baseRx;
            final double chinClose = Math.pow(Math.max(0.0, 1.0 - Math.pow(tLow, 3.2)), 0.42);
            rzFront = FRONT_FACE_DEPTH * chinClose * (1.0 - 0.14 * tLow);
            final double occ = Math.pow(Math.max(0.0, 1.0 - Math.pow(Math.min(1.0, tLow * 1.25), 2.2)), 0.55);
            rzBack = BACK_SKULL_DEPTH * occ;
        }
        final double blendFront = smoothstep(-0.30, 0.35, c);
        final double rz = rzBack * (1.0 - blendFront) + rzFront * blendFront;
        final double rxEff = rx * (1.0 - 0.05 * gauss(y, -0.05, 0.25) * sideW);
        final double x = rxEff * s;
        double z = rz * c;

        if (frontW > 0.0) {
            z += 0.035 * gauss(y, -0.22, 0.13) * Math.pow(frontW, 1.5);
            final double eyeSock = gauss(Math.abs(x), 0.38, 0.20) * gauss(y, EYE_Y, 0.14);
            z -= 0.065 * eyeSock * frontW;
            final double cheek = gauss(Math.abs(x), 0.48, 0.22) * gauss(y, 0.34, 0.17);
            z += (0.075 + cheekPad) * cheek * Math.pow(frontW, 0.9);
            final double noseBridge =
                    gauss(x, 0.0, 0.07) * smoothstep(-0.14, 0.08, y) * (1.0 - smoothstep(0.24, 0.35, y));
            final double noseTip = gauss(x, 0.0, 0.065) * gauss(y, 0.26, 0.075);
            z += noseZ * (0.40 * noseBridge + noseTip) * Math.pow(frontW, 2.2);
            z += 0.045 * gauss(x, 0.0, 0.22) * gauss(y, MOUTH_Y, 0.12) * Math.pow(frontW, 1.6);
            z += 0.065 * gauss(x, 0.0, 0.18) * gauss(y, chinY - 0.14, 0.13) * Math.pow(frontW, 1.6);
        }
        return new double[] {x, y, z};
    }

    static double smoothstep(final double edge0, final double edge1, final double x) {
        final double t = Math.max(0.0, Math.min(1.0, (x - edge0) / (edge1 - edge0)));
        return t * t * (3.0 - 2.0 * t);
    }

    private static double gauss(final double x, final double mu, final double sigma) {
        final double d = (x - mu) / sigma;
        return Math.exp(-0.5 * d * d);
    }

    private static float parseFiniteFloat(final String raw) {
        final float v = Float.parseFloat(raw);
        if (!Float.isFinite(v)) throw new IllegalArgumentException("Non-finite coordinate: " + raw);
        return v;
    }

    private static List<?> asList(final Object raw, final String name) {
        if (!(raw instanceof List<?> list)) throw new IllegalArgumentException("GLB missing array: " + name);
        return list;
    }

    private static Map<?, ?> asMap(final List<?> list, final int index, final String name) {
        if (index < 0 || index >= list.size() || !(list.get(index) instanceof Map<?, ?> m)) {
            throw new IllegalArgumentException("GLB invalid " + name + " index: " + index);
        }
        return m;
    }

    private static int intField(final Map<?, ?> map, final String key) {
        if (!(map.get(key) instanceof Number n)) {
            throw new IllegalArgumentException("GLB missing integer field: " + key);
        }
        return n.intValue();
    }

    private static int optionalInt(final Map<?, ?> map, final String key, final int fallback) {
        return map.get(key) instanceof Number n ? n.intValue() : fallback;
    }

    private static final class FloatList {
        private float[] data = new float[256];
        private int count;

        void add(final float v) {
            if (count == data.length) data = Arrays.copyOf(data, data.length * 2);
            data[count++] = v;
        }

        int size() {
            return count;
        }

        float[] toArray() {
            return Arrays.copyOf(data, count);
        }
    }

    private static final class IntList {
        private int[] data = new int[256];
        private int count;

        void add(final int v) {
            if (count == data.length) data = Arrays.copyOf(data, data.length * 2);
            data[count++] = v;
        }

        int size() {
            return count;
        }

        int[] toArray() {
            return Arrays.copyOf(data, count);
        }
    }
}
