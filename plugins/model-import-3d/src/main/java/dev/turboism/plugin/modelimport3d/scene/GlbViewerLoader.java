package dev.turboism.plugin.modelimport3d.scene;

import static dev.turboism.plugin.modelimport3d.scene.GlbBufferCodec.asList;
import static dev.turboism.plugin.modelimport3d.scene.GlbBufferCodec.checkCancelled;
import static dev.turboism.plugin.modelimport3d.scene.GlbBufferCodec.getInt;
import static dev.turboism.plugin.modelimport3d.scene.GlbBufferCodec.getIntLE;
import static dev.turboism.plugin.modelimport3d.scene.GlbBufferCodec.getString;
import static dev.turboism.plugin.modelimport3d.scene.GlbBufferCodec.parseAccessors;
import static dev.turboism.plugin.modelimport3d.scene.GlbBufferCodec.parseBufferViews;
import static dev.turboism.plugin.modelimport3d.scene.GlbBufferCodec.readColorArray;
import static dev.turboism.plugin.modelimport3d.scene.GlbBufferCodec.readFloatArray;
import static dev.turboism.plugin.modelimport3d.scene.GlbBufferCodec.readIntArray;
import static dev.turboism.plugin.modelimport3d.scene.GlbBufferCodec.readTexCoord;
import static dev.turboism.plugin.modelimport3d.scene.GlbNodeSkinTransform.applyNodeTransform;
import static dev.turboism.plugin.modelimport3d.scene.GlbNodeSkinTransform.applySkinning;
import static dev.turboism.plugin.modelimport3d.scene.GlbNodeSkinTransform.computeWorldTransforms;
import static dev.turboism.plugin.modelimport3d.scene.GlbNodeSkinTransform.groupBySourceJoint;
import static dev.turboism.plugin.modelimport3d.scene.GlbNodeSkinTransform.identityMatrix;
import static dev.turboism.plugin.modelimport3d.scene.GlbNodeSkinTransform.parseNodes;
import static dev.turboism.plugin.modelimport3d.scene.GlbNodeSkinTransform.parseSkins;

import dev.turboism.sdk.json.Json;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/**
 * High-performance GLB 2.0 loader for humanoid and 3D scenes.
 *
 * <p>Supports default scene hierarchy, node TRS and matrix transforms,
 * skinning (JOINTS_0, WEIGHTS_0, inverseBindMatrices), morph targets with default weights,
 * base color and emissive textures with respective UV coordinates, COLOR_0,
 * alpha modes (OPAQUE, MASK, BLEND), and material extensions (KHR_materials_unlit,
 * KHR_materials_emissive_strength).
 */
public final class GlbViewerLoader {

    private static final int GLB_MAGIC = 0x46546C67; // "glTF"
    private static final int CHUNK_TYPE_JSON = 0x4E4F534A; // "JSON"
    private static final int CHUNK_TYPE_BIN = 0x004E4942; // "BIN\0"

    private static final long MAX_FILE_SIZE = 256 * 1024 * 1024L; // 256 MiB
    private static final int MAX_VERTICES = 1_000_000;
    private static final int MAX_TRIANGLES = 2_000_000;
    private static final int MAX_NODES = 10_000;

    private static final Set<String> SUPPORTED_EXTENSIONS =
            Set.of("KHR_materials_unlit", "KHR_materials_emissive_strength");

    private GlbViewerLoader() {}

    /**
     * Loads a GLB 2.0 file into a {@link ViewerScene} in default pose.
     *
     * @param glb raw GLB bytes (non-null)
     * @param cancelled cancellation probe, may be null
     * @return fully decoded ViewerScene ready for rendering
     * @throws NullPointerException if {@code glb} is null
     * @throws CancellationException if {@code cancelled} signals true
     * @throws IllegalArgumentException if the GLB is invalid, exceeds budgets, or contains unsupported required features
     */
    public static ViewerScene load(final byte[] glb, final BooleanSupplier cancelled) {
        return load(glb, cancelled, false);
    }

    /**
     * Loads standard glTF position Morph Targets as independent source controls, without external preprocessing.
     *
     * @param glb the glb
     * @param cancelled the cancelled
     * @return the load with source controls
     */
    public static ViewerScene loadWithSourceControls(final byte[] glb, final BooleanSupplier cancelled) {
        return load(glb, cancelled, true);
    }

    /**
     * Routes rigs of any file size to the source-aware native importer.
     *
     * @param glb the glb
     * @return {@code true} if requires native rig import succeeds
     */
    public static boolean requiresNativeRigImport(byte[] glb) {
        if (glb == null || glb.length < 20 || glb.length > MAX_FILE_SIZE || getIntLE(glb, 0) != GLB_MAGIC) return false;
        int size = getIntLE(glb, 12);
        if (size < 0 || 20L + size > glb.length || getIntLE(glb, 16) != CHUNK_TYPE_JSON) return false;
        int end = 20 + size;
        while (end > 20
                && (glb[end - 1] == 0
                        || glb[end - 1] == ' '
                        || glb[end - 1] == '\n'
                        || glb[end - 1] == '\r'
                        || glb[end - 1] == '\t')) end--;
        var root = Json.parseObject(Arrays.copyOfRange(glb, 20, end));
        if (root.get("skins") instanceof List<?> skins && !skins.isEmpty()) return true;
        if (root.get("extras") instanceof Map<?, ?> extra
                && extra.get("turboismControls") instanceof List<?> controls
                && !controls.isEmpty()) return true;
        if (root.get("meshes") instanceof List<?> meshes)
            for (var mesh : meshes)
                if (mesh instanceof Map<?, ?> m && m.get("primitives") instanceof List<?> primitives)
                    for (var primitive : primitives)
                        if (primitive instanceof Map<?, ?> p
                                && p.get("targets") instanceof List<?> targets
                                && !targets.isEmpty()) return true;
        return false;
    }

    private static ViewerScene load(final byte[] glb, final BooleanSupplier cancelled, boolean importSourceControls) {
        Objects.requireNonNull(glb, "glb bytes cannot be null");
        checkCancelled(cancelled);

        if (glb.length < 20) {
            throw new IllegalArgumentException("GLB too short: " + glb.length + " bytes");
        }
        if (glb.length > MAX_FILE_SIZE) {
            throw new IllegalArgumentException(
                    "GLB exceeds maximum budget of " + MAX_FILE_SIZE + " bytes: " + glb.length);
        }

        final int magic = getIntLE(glb, 0);
        if (magic != GLB_MAGIC) {
            throw new IllegalArgumentException("Invalid GLB magic: 0x" + Integer.toHexString(magic));
        }

        final int version = getIntLE(glb, 4);
        if (version != 2) {
            throw new IllegalArgumentException(
                    "Unsupported GLB version: " + version + " (only version 2 is supported)");
        }

        final long declaredLength = getIntLE(glb, 8) & 0xFFFFFFFFL;
        if (declaredLength != glb.length) {
            throw new IllegalArgumentException(
                    "GLB declared length mismatch: declared=" + declaredLength + " actual=" + glb.length);
        }

        final int c0Len = getIntLE(glb, 12);
        final int c0Type = getIntLE(glb, 16);
        if (c0Type != CHUNK_TYPE_JSON) {
            throw new IllegalArgumentException(
                    "First GLB chunk must be JSON (0x4E4F534A), found: 0x" + Integer.toHexString(c0Type));
        }
        if (c0Len < 0 || 20L + c0Len > declaredLength) {
            throw new IllegalArgumentException(
                    "JSON chunk exceeds GLB boundaries: length=" + c0Len + " declaredLength=" + declaredLength);
        }

        checkCancelled(cancelled);

        int jsonEnd = 20 + c0Len;
        while (jsonEnd > 20
                && (glb[jsonEnd - 1] == ' '
                        || glb[jsonEnd - 1] == 0
                        || glb[jsonEnd - 1] == '\r'
                        || glb[jsonEnd - 1] == '\n'
                        || glb[jsonEnd - 1] == '\t')) {
            jsonEnd--;
        }
        final byte[] jsonBytes = Arrays.copyOfRange(glb, 20, jsonEnd);
        final Map<String, ?> root = Json.parseObject(jsonBytes);

        checkCancelled(cancelled);

        byte[] binData = new byte[0];
        int c1HeaderOffset = 20 + c0Len;
        if ((c1HeaderOffset % 4) != 0) {
            c1HeaderOffset += (4 - (c1HeaderOffset % 4));
        }
        if (c1HeaderOffset + 8 <= declaredLength) {
            final int c1Len = getIntLE(glb, c1HeaderOffset);
            final int c1Type = getIntLE(glb, c1HeaderOffset + 4);
            if (c1Type == CHUNK_TYPE_BIN) {
                final int binStart = c1HeaderOffset + 8;
                if (c1Len < 0 || (long) binStart + c1Len > declaredLength) {
                    throw new IllegalArgumentException(
                            "BIN chunk exceeds GLB boundaries: length=" + c1Len + " declaredLength=" + declaredLength);
                }
                binData = Arrays.copyOfRange(glb, binStart, binStart + c1Len);
            }
        }

        validateExtensionsAndBuffers(root);

        final List<GlbBufferCodec.BufferView> bufferViews =
                parseBufferViews(asList(root.get("bufferViews")), binData.length);
        final List<GlbBufferCodec.Accessor> accessors =
                parseAccessors(asList(root.get("accessors")), bufferViews, binData.length);

        checkCancelled(cancelled);

        final List<ViewerScene.Texture> textures =
                GlbMaterialTextureLoader.decodeImages(asList(root.get("images")), bufferViews, binData, cancelled);
        final List<?> texturesJson = asList(root.get("textures"));
        final List<ViewerScene.Material> materials =
                GlbMaterialTextureLoader.parseMaterials(asList(root.get("materials")), texturesJson, textures.size());

        checkCancelled(cancelled);

        final List<?> nodesJson = asList(root.get("nodes"));
        final int nodeCount = nodesJson != null ? nodesJson.size() : 0;
        if (nodeCount > MAX_NODES) {
            throw new IllegalArgumentException("Node count exceeds budget: " + nodeCount + " > " + MAX_NODES);
        }

        final List<GlbNodeSkinTransform.NodeDef> nodes = parseNodes(nodesJson);
        final var controls = new ArrayList<>(parseControls(root));
        final boolean automaticMorphs = importSourceControls && controls.isEmpty();
        long controlSlots = 0;

        final List<?> scenesJson = asList(root.get("scenes"));
        int defaultSceneIdx = getInt(root, "scene", 0);
        if (scenesJson == null || scenesJson.isEmpty()) {
            return new ViewerScene(
                    List.of(),
                    materials,
                    textures,
                    new ViewerScene.Bounds(0, 0, 0, 0, 0, 0),
                    new ViewerScene.Stats(glb.length, 0, 0, materials.size(), textures.size(), 0, 0));
        }
        if (defaultSceneIdx < 0 || defaultSceneIdx >= scenesJson.size()) {
            defaultSceneIdx = 0;
        }

        final Map<?, ?> sceneMap = (Map<?, ?>) scenesJson.get(defaultSceneIdx);
        final List<?> rootNodeIndices = asList(sceneMap.get("nodes"));

        final float[][] worldMatrices = new float[nodeCount][16];
        final boolean[] visited = new boolean[nodeCount];
        final boolean[] visiting = new boolean[nodeCount];

        if (rootNodeIndices != null) {
            final float[] identity = identityMatrix();
            for (Object rObj : rootNodeIndices) {
                if (rObj instanceof Number rNum) {
                    final int rootIdx = rNum.intValue();
                    if (rootIdx >= 0 && rootIdx < nodeCount) {
                        computeWorldTransforms(rootIdx, identity, nodes, worldMatrices, visited, visiting, 0);
                    }
                }
            }
        }

        checkCancelled(cancelled);

        final List<?> skinsJson = asList(root.get("skins"));
        final List<GlbNodeSkinTransform.SkinDef> skins =
                parseSkins(skinsJson, accessors, bufferViews, binData, worldMatrices);

        final List<?> meshesJson = asList(root.get("meshes"));
        final int glbMeshCount = meshesJson != null ? meshesJson.size() : 0;

        int maxMorphTargets = 0;
        if (meshesJson != null) {
            for (Object mObj : meshesJson) {
                if (mObj instanceof Map<?, ?> mMap) {
                    final List<?> prims = asList(mMap.get("primitives"));
                    if (prims != null && !prims.isEmpty() && prims.get(0) instanceof Map<?, ?> pMap) {
                        final List<?> targets = asList(pMap.get("targets"));
                        if (targets != null) {
                            maxMorphTargets = Math.max(maxMorphTargets, targets.size());
                        }
                    }
                }
            }
        }

        checkCancelled(cancelled);

        final List<ViewerScene.Mesh> sceneMeshes = new ArrayList<>();
        int totalTriangles = 0;
        int totalVertices = 0;

        float minX = Float.POSITIVE_INFINITY;
        float minY = Float.POSITIVE_INFINITY;
        float minZ = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY;
        float maxY = Float.NEGATIVE_INFINITY;
        float maxZ = Float.NEGATIVE_INFINITY;

        if (nodesJson != null && meshesJson != null) {
            for (int nIdx = 0; nIdx < nodeCount; nIdx++) {
                if (!visited[nIdx]) {
                    continue;
                }
                final GlbNodeSkinTransform.NodeDef node = nodes.get(nIdx);
                if (node.meshIndex() < 0 || node.meshIndex() >= meshesJson.size()) {
                    continue;
                }

                checkCancelled(cancelled);

                final Map<?, ?> meshJson = (Map<?, ?>) meshesJson.get(node.meshIndex());
                final boolean visible = !hiddenForRender(meshJson) && !hiddenForRender(nodesJson.get(nIdx));
                final String meshName =
                        getString(meshJson, "name", node.name() != null ? node.name() : "mesh_" + node.meshIndex());
                final List<?> primsJson = asList(meshJson.get("primitives"));
                if (primsJson == null || primsJson.isEmpty()) {
                    continue;
                }

                final float[] defaultWeights = resolveDefaultWeights(node, meshJson);
                final GlbNodeSkinTransform.SkinDef skin =
                        (node.skinIndex() >= 0 && node.skinIndex() < skins.size()) ? skins.get(node.skinIndex()) : null;
                final float[] nodeWorldMatrix = worldMatrices[nIdx];

                for (int pIdx = 0; pIdx < primsJson.size(); pIdx++) {
                    checkCancelled(cancelled);

                    final Map<?, ?> primMap = (Map<?, ?>) primsJson.get(pIdx);
                    final Map<?, ?> attrs = (Map<?, ?>) primMap.get("attributes");
                    if (attrs == null || !attrs.containsKey("POSITION")) {
                        continue;
                    }

                    final int posAccIdx = ((Number) attrs.get("POSITION")).intValue();
                    final GlbBufferCodec.Accessor posAcc = accessors.get(posAccIdx);
                    final int vertexCount = posAcc.count();
                    if (vertexCount <= 0) {
                        continue;
                    }

                    totalVertices += vertexCount;
                    if (totalVertices > MAX_VERTICES) {
                        throw new IllegalArgumentException("Vertex count exceeds budget of " + MAX_VERTICES);
                    }

                    final float[] positions = readFloatArray(posAcc, bufferViews, binData);
                    final float[] normals = readNormals(attrs, vertexCount, accessors, bufferViews, binData);

                    final List<?> targets = asList(primMap.get("targets"));
                    applyDefaultMorphTargets(
                            targets, defaultWeights, positions, normals, accessors, bufferViews, binData);

                    final float[] worldPositions = new float[vertexCount * 3];
                    final float[] worldNormals = new float[vertexCount * 3];

                    final boolean hasSkin =
                            skin != null && attrs.containsKey("JOINTS_0") && attrs.containsKey("WEIGHTS_0");
                    if (hasSkin) {
                        final int jointsAccIdx = ((Number) attrs.get("JOINTS_0")).intValue();
                        final int weightsAccIdx = ((Number) attrs.get("WEIGHTS_0")).intValue();
                        final int[] joints = readIntArray(accessors.get(jointsAccIdx), bufferViews, binData);
                        final float[] weights = readFloatArray(accessors.get(weightsAccIdx), bufferViews, binData);
                        applySkinning(
                                positions,
                                normals,
                                joints,
                                weights,
                                skin.jointMatrices(),
                                vertexCount,
                                worldPositions,
                                worldNormals);
                    } else {
                        applyNodeTransform(
                                positions, normals, nodeWorldMatrix, vertexCount, worldPositions, worldNormals);
                    }

                    for (int v = 0; v < vertexCount; v++) {
                        final float px = worldPositions[v * 3];
                        final float py = worldPositions[v * 3 + 1];
                        final float pz = worldPositions[v * 3 + 2];
                        if (Float.isNaN(px)
                                || Float.isInfinite(px)
                                || Float.isNaN(py)
                                || Float.isInfinite(py)
                                || Float.isNaN(pz)
                                || Float.isInfinite(pz)) {
                            throw new IllegalArgumentException(
                                    "NaN or Infinity position encountered during world transform");
                        }
                        if (!visible) continue;
                        if (px < minX) minX = px;
                        if (px > maxX) maxX = px;
                        if (py < minY) minY = py;
                        if (py > maxY) maxY = py;
                        if (pz < minZ) minZ = pz;
                        if (pz > maxZ) maxZ = pz;
                    }

                    final int matIdx =
                            primMap.containsKey("material") ? ((Number) primMap.get("material")).intValue() : -1;
                    int baseColorTexCoord = 0;
                    int emissiveTexCoord = 0;
                    if (matIdx >= 0 && matIdx < materials.size()) {
                        final Map<?, ?> matJson = (Map<?, ?>) ((List<?>) root.get("materials")).get(matIdx);
                        final Map<?, ?> pbr = (Map<?, ?>) matJson.get("pbrMetallicRoughness");
                        if (pbr != null
                                && pbr.containsKey("baseColorTexture")
                                && pbr.get("baseColorTexture") instanceof Map<?, ?> bct) {
                            baseColorTexCoord = getInt(bct, "texCoord", 0);
                        }
                        if (matJson.containsKey("emissiveTexture")
                                && matJson.get("emissiveTexture") instanceof Map<?, ?> emt) {
                            emissiveTexCoord = getInt(emt, "texCoord", 0);
                        }
                    }

                    final float[] uvs =
                            readTexCoord(attrs, baseColorTexCoord, accessors, bufferViews, binData, vertexCount);
                    final float[] emissiveUvs = (emissiveTexCoord == baseColorTexCoord)
                            ? uvs.clone()
                            : readTexCoord(attrs, emissiveTexCoord, accessors, bufferViews, binData, vertexCount);

                    final float[] colors;
                    if (attrs.containsKey("COLOR_0")) {
                        final int colorAccIdx = ((Number) attrs.get("COLOR_0")).intValue();
                        colors = readColorArray(accessors.get(colorAccIdx), bufferViews, binData, vertexCount);
                    } else {
                        colors = new float[vertexCount * 4];
                        Arrays.fill(colors, 1.0f);
                    }

                    final int[] indices = readAndValidateIndices(
                            primMap, vertexCount, totalTriangles, accessors, bufferViews, binData);
                    totalTriangles += indices.length / 3;

                    final var controlSamples = new ArrayList<ViewerScene.ControlSample>();
                    controlSlots = parseExplicitControlSamples(
                            primMap,
                            controls,
                            controlSamples,
                            controlSlots,
                            vertexCount,
                            accessors,
                            bufferViews,
                            binData,
                            cancelled);
                    if (automaticMorphs && visible && targets != null) {
                        controlSlots = parseAutomaticMorphControls(
                                nIdx,
                                meshName,
                                meshJson,
                                targets,
                                defaultWeights,
                                positions,
                                normals,
                                worldPositions,
                                hasSkin,
                                skin,
                                nodeWorldMatrix,
                                attrs,
                                vertexCount,
                                controls,
                                controlSamples,
                                controlSlots,
                                accessors,
                                bufferViews,
                                binData,
                                cancelled);
                    }
                    final var opacityControls =
                            parseOpacityControls((Map<?, ?>) nodesJson.get(nIdx), primMap, controls);
                    final String primName = (primsJson.size() > 1) ? (meshName + "_" + pIdx) : meshName;
                    var sourceMesh = new ViewerScene.Mesh(
                            primName,
                            worldPositions,
                            worldNormals,
                            uvs,
                            emissiveUvs,
                            colors,
                            indices,
                            matIdx,
                            visible,
                            (node.name() != null ? node.name() : meshName) + " [" + nIdx + "]",
                            primitiveBodyPart(primMap),
                            controlSamples,
                            opacityControls);
                    if (importSourceControls
                            && visible
                            && hasSkin
                            && sourceMesh.bodyPart().isBlank()) {
                        var joints = readIntArray(
                                accessors.get(((Number) attrs.get("JOINTS_0")).intValue()), bufferViews, binData);
                        var weights = readFloatArray(
                                accessors.get(((Number) attrs.get("WEIGHTS_0")).intValue()), bufferViews, binData);
                        long originalSamples =
                                (long) vertexCount * sourceMesh.controlSamples().size();
                        var grouped = groupBySourceJoint(
                                sourceMesh,
                                joints,
                                weights,
                                skin,
                                nodes,
                                16_000_000L - controlSlots + originalSamples,
                                MAX_VERTICES - totalVertices + vertexCount);
                        long groupedSamples = grouped.stream()
                                .mapToLong(m -> (long) (m.positions().length / 3)
                                        * m.controlSamples().size())
                                .sum();
                        totalVertices += grouped.stream()
                                        .mapToInt(m -> m.positions().length / 3)
                                        .sum()
                                - vertexCount;
                        controlSlots += groupedSamples - originalSamples;
                        sceneMeshes.addAll(grouped);
                    } else sceneMeshes.add(sourceMesh);
                }
            }
        }

        if (sceneMeshes.isEmpty() || Float.isInfinite(minX)) {
            minX = minY = minZ = maxX = maxY = maxZ = 0.0f;
        }

        final ViewerScene.Bounds bounds = new ViewerScene.Bounds(minX, minY, minZ, maxX, maxY, maxZ);
        final ViewerScene.Stats stats = new ViewerScene.Stats(
                glb.length,
                glbMeshCount,
                totalTriangles,
                materials.size(),
                textures.size(),
                skins.size(),
                maxMorphTargets);

        return new ViewerScene(sceneMeshes, materials, textures, bounds, stats, controls);
    }

    private static void validateExtensionsAndBuffers(final Map<String, ?> root) {
        final List<?> extensionsRequired = asList(root.get("extensionsRequired"));
        if (extensionsRequired != null) {
            for (Object extObj : extensionsRequired) {
                if (extObj instanceof String ext && !SUPPORTED_EXTENSIONS.contains(ext)) {
                    throw new IllegalArgumentException("Unsupported required extension: " + ext);
                }
            }
        }
        final List<?> extensionsUsed = asList(root.get("extensionsUsed"));
        if (extensionsUsed != null) {
            for (Object extObj : extensionsUsed) {
                if (extObj instanceof String ext && (ext.contains("draco") || ext.contains("meshopt"))) {
                    throw new IllegalArgumentException("Unsupported compressed extension: " + ext);
                }
            }
        }
        final List<?> buffersJson = asList(root.get("buffers"));
        if (buffersJson != null) {
            for (Object bufObj : buffersJson) {
                if (bufObj instanceof Map<?, ?> bufMap && bufMap.containsKey("uri")) {
                    throw new IllegalArgumentException("External URI in buffer is not permitted: " + bufMap.get("uri"));
                }
            }
        }
    }

    private static float[] resolveDefaultWeights(final GlbNodeSkinTransform.NodeDef node, final Map<?, ?> meshJson) {
        if (node.weights() != null) {
            return node.weights();
        }
        final List<?> meshWeights = asList(meshJson.get("weights"));
        if (meshWeights == null) {
            return null;
        }
        final float[] defaultWeights = new float[meshWeights.size()];
        for (int w = 0; w < meshWeights.size(); w++) {
            float weightVal = ((Number) meshWeights.get(w)).floatValue();
            if (Float.isNaN(weightVal) || Float.isInfinite(weightVal)) {
                throw new IllegalArgumentException("Invalid morph weight in mesh " + node.meshIndex());
            }
            defaultWeights[w] = weightVal;
        }
        return defaultWeights;
    }

    private static float[] readNormals(
            final Map<?, ?> attrs,
            final int vertexCount,
            final List<GlbBufferCodec.Accessor> accessors,
            final List<GlbBufferCodec.BufferView> bufferViews,
            final byte[] binData) {
        if (attrs.containsKey("NORMAL")) {
            final int normAccIdx = ((Number) attrs.get("NORMAL")).intValue();
            return readFloatArray(accessors.get(normAccIdx), bufferViews, binData);
        }
        final float[] normals = new float[vertexCount * 3];
        for (int v = 0; v < vertexCount; v++) {
            normals[v * 3 + 1] = 1.0f;
        }
        return normals;
    }

    private static void applyDefaultMorphTargets(
            final List<?> targets,
            final float[] defaultWeights,
            final float[] positions,
            final float[] normals,
            final List<GlbBufferCodec.Accessor> accessors,
            final List<GlbBufferCodec.BufferView> bufferViews,
            final byte[] binData) {
        if (targets == null || defaultWeights == null) {
            return;
        }
        for (int tIdx = 0; tIdx < targets.size(); tIdx++) {
            if (tIdx >= defaultWeights.length) {
                break;
            }
            final float weight = defaultWeights[tIdx];
            if (weight == 0.0f) {
                continue;
            }
            if (targets.get(tIdx) instanceof Map<?, ?> targetMap) {
                if (targetMap.containsKey("POSITION")) {
                    final int targetPosAcc = ((Number) targetMap.get("POSITION")).intValue();
                    final float[] deltaPos = readFloatArray(accessors.get(targetPosAcc), bufferViews, binData);
                    for (int i = 0; i < positions.length; i++) {
                        positions[i] += weight * deltaPos[i];
                    }
                }
                if (targetMap.containsKey("NORMAL")) {
                    final int targetNormAcc = ((Number) targetMap.get("NORMAL")).intValue();
                    final float[] deltaNorm = readFloatArray(accessors.get(targetNormAcc), bufferViews, binData);
                    for (int i = 0; i < normals.length; i++) {
                        normals[i] += weight * deltaNorm[i];
                    }
                }
            }
        }
    }

    private static int[] readAndValidateIndices(
            final Map<?, ?> primMap,
            final int vertexCount,
            final int totalTriangles,
            final List<GlbBufferCodec.Accessor> accessors,
            final List<GlbBufferCodec.BufferView> bufferViews,
            final byte[] binData) {
        final GlbBufferCodec.Accessor idxAcc;
        final int primTriangles;
        if (primMap.containsKey("indices")) {
            final int idxAccIdx = ((Number) primMap.get("indices")).intValue();
            if (idxAccIdx < 0 || idxAccIdx >= accessors.size()) {
                throw new IllegalArgumentException("Invalid index accessor index: " + idxAccIdx);
            }
            idxAcc = accessors.get(idxAccIdx);
            if (!"SCALAR".equals(idxAcc.type())) {
                throw new IllegalArgumentException("Index accessor must be SCALAR, got: " + idxAcc.type());
            }
            if (idxAcc.componentType() != 5121 && idxAcc.componentType() != 5123 && idxAcc.componentType() != 5125) {
                throw new IllegalArgumentException(
                        "Index accessor componentType must be unsigned integer (5121, 5123, 5125), got: "
                                + idxAcc.componentType());
            }
            primTriangles = idxAcc.count() / 3;
        } else {
            idxAcc = null;
            primTriangles = vertexCount / 3;
        }

        if ((long) totalTriangles + primTriangles > MAX_TRIANGLES) {
            throw new IllegalArgumentException("Triangle count exceeds budget of " + MAX_TRIANGLES);
        }

        final int[] indices;
        if (idxAcc != null) {
            indices = readIntArray(idxAcc, bufferViews, binData);
        } else {
            indices = new int[vertexCount];
            for (int i = 0; i < vertexCount; i++) {
                indices[i] = i;
            }
        }

        for (int idx : indices) {
            if (idx < 0 || idx >= vertexCount) {
                throw new IllegalArgumentException(
                        "Index out of vertex bounds: " + idx + " (vertexCount=" + vertexCount + ")");
            }
        }
        return indices;
    }

    private static long parseExplicitControlSamples(
            final Map<?, ?> primMap,
            final List<ViewerScene.Control> controls,
            final List<ViewerScene.ControlSample> controlSamples,
            long controlSlots,
            final int vertexCount,
            final List<GlbBufferCodec.Accessor> accessors,
            final List<GlbBufferCodec.BufferView> bufferViews,
            final byte[] binData,
            final BooleanSupplier cancelled) {
        if (!(primMap.get("extras") instanceof Map<?, ?> extra)
                || !(extra.get("turboismControlSamples") instanceof List<?> samples)) {
            return controlSlots;
        }
        for (Object item : samples) {
            checkCancelled(cancelled);
            if (!(item instanceof Map<?, ?> sample)) throw new IllegalArgumentException("invalid control sample");
            String parameter = getString(sample, "parameter", "");
            float key = requiredControlFloat(sample, "key");
            var definition = controls.stream()
                    .filter(c -> c.id().equals(parameter))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("unknown source control"));
            if (key < definition.minimum() || key > definition.maximum() || key == 0)
                throw new IllegalArgumentException("source control key outside range");
            controlSlots += vertexCount;
            if (controlSlots > 16_000_000L) throw new IllegalArgumentException("source control sample budget exceeded");
            int ai = getInt(sample, "deltas", -1);
            if (ai < 0 || ai >= accessors.size()) throw new IllegalArgumentException("invalid control delta accessor");
            var acc = accessors.get(ai);
            if (!"VEC3".equals(acc.type()) || acc.componentType() != 5126)
                throw new IllegalArgumentException("control deltas require float VEC3");
            var compact = readFloatArray(acc, bufferViews, binData);
            float[] deltas;
            if (sample.containsKey("slots")) {
                int si = getInt(sample, "slots", -1);
                if (si < 0 || si >= accessors.size())
                    throw new IllegalArgumentException("invalid sparse control slots");
                var slotsAcc = accessors.get(si);
                if (!"SCALAR".equals(slotsAcc.type())
                        || slotsAcc.componentType() != 5125
                        || slotsAcc.count() != acc.count())
                    throw new IllegalArgumentException("invalid sparse control shape");
                var slots = readIntArray(slotsAcc, bufferViews, binData);
                deltas = new float[vertexCount * 3];
                int prior = -1;
                for (int q = 0; q < slots.length; q++) {
                    int slot = slots[q];
                    if (slot <= prior || slot >= vertexCount)
                        throw new IllegalArgumentException("invalid sparse control index");
                    System.arraycopy(compact, q * 3, deltas, slot * 3, 3);
                    prior = slot;
                }
            } else {
                if (acc.count() != vertexCount) throw new IllegalArgumentException("control vertex count differs");
                deltas = compact;
            }
            for (float value : deltas)
                if (!Float.isFinite(value)) throw new IllegalArgumentException("nonfinite source control");
            if (controlSamples.stream().anyMatch(v -> v.controlId().equals(parameter) && v.key() == key))
                throw new IllegalArgumentException("duplicate source control sample");
            controlSamples.add(new ViewerScene.ControlSample(parameter, key, deltas));
        }
        return controlSlots;
    }

    private static long parseAutomaticMorphControls(
            final int nIdx,
            final String meshName,
            final Map<?, ?> meshJson,
            final List<?> targets,
            final float[] defaultWeights,
            final float[] positions,
            final float[] normals,
            final float[] worldPositions,
            final boolean hasSkin,
            final GlbNodeSkinTransform.SkinDef skin,
            final float[] nodeWorldMatrix,
            final Map<?, ?> attrs,
            final int vertexCount,
            final List<ViewerScene.Control> controls,
            final List<ViewerScene.ControlSample> controlSamples,
            long controlSlots,
            final List<GlbBufferCodec.Accessor> accessors,
            final List<GlbBufferCodec.BufferView> bufferViews,
            final byte[] binData,
            final BooleanSupplier cancelled) {
        var names = meshJson.get("extras") instanceof Map<?, ?> extra ? asList(extra.get("targetNames")) : null;
        for (int t = 0; t < targets.size(); t++) {
            checkCancelled(cancelled);
            if (!(targets.get(t) instanceof Map<?, ?> target) || !(target.get("POSITION") instanceof Number index))
                continue;
            int ai = index.intValue();
            if (ai < 0 || ai >= accessors.size()) throw new IllegalArgumentException("invalid morph position accessor");
            var acc = accessors.get(ai);
            if (!"VEC3".equals(acc.type()) || acc.componentType() != 5126 || acc.count() != vertexCount)
                throw new IllegalArgumentException("morph positions require matching float VEC3");
            float saved = defaultWeights != null && t < defaultWeights.length ? defaultWeights[t] : 0f;
            float minimum = Math.min(0f, saved) - saved, maximum = Math.max(1f, saved) - saved;
            int endpoints = (minimum != 0 ? 1 : 0) + (maximum != 0 ? 1 : 0);
            if (controlSlots + (long) vertexCount * endpoints > 16_000_000L)
                throw new IllegalArgumentException("source control sample budget exceeded");
            var delta = readFloatArray(acc, bufferViews, binData);
            boolean effective = false;
            for (float v : delta) {
                if (!Float.isFinite(v)) throw new IllegalArgumentException("nonfinite morph position");
                if (v != 0f) effective = true;
            }
            if (!effective) continue;
            String id = "gltf.node." + nIdx + ".morph." + t;
            String label = names != null && t < names.size() && names.get(t) instanceof String name && !name.isBlank()
                    ? name
                    : meshName + " / Morph " + (t + 1);
            var definition = new ViewerScene.Control(id, label, minimum, maximum);
            var prior = controls.stream().filter(c -> c.id().equals(id)).findFirst();
            if (prior.isEmpty()) {
                if (controls.size() >= 256) throw new IllegalArgumentException("source control count exceeds 256");
                controls.add(definition);
            } else if (!prior.get().equals(definition))
                throw new IllegalArgumentException("inconsistent morph definition across primitives");
            for (float key : new float[] {minimum, maximum}) {
                if (key == 0f) continue;
                var posed = positions.clone();
                for (int i = 0; i < posed.length; i++) posed[i] += delta[i] * key;
                var world = new float[posed.length];
                var ignoredNormals = new float[normals.length];
                if (hasSkin) {
                    var joints = readIntArray(
                            accessors.get(((Number) attrs.get("JOINTS_0")).intValue()), bufferViews, binData);
                    var weights = readFloatArray(
                            accessors.get(((Number) attrs.get("WEIGHTS_0")).intValue()), bufferViews, binData);
                    applySkinning(
                            posed, normals, joints, weights, skin.jointMatrices(), vertexCount, world, ignoredNormals);
                } else applyNodeTransform(posed, normals, nodeWorldMatrix, vertexCount, world, ignoredNormals);
                for (int i = 0; i < world.length; i++) {
                    world[i] -= worldPositions[i];
                    if (!Float.isFinite(world[i])) throw new IllegalArgumentException("nonfinite transformed morph");
                }
                controlSamples.add(new ViewerScene.ControlSample(id, key, world));
                controlSlots += vertexCount;
            }
        }
        return controlSlots;
    }

    private static String primitiveBodyPart(Map<?, ?> primitive) {
        if (primitive.get("extras") instanceof Map<?, ?> extras
                && extras.get("bodyPart") instanceof String part
                && !part.isBlank()) return part;
        return "";
    }

    private static boolean hiddenForRender(Object value) {
        return value instanceof Map<?, ?> object
                && object.get("extras") instanceof Map<?, ?> extras
                && (Boolean.FALSE.equals(extras.get("defaultVisible"))
                        || Boolean.TRUE.equals(extras.get("hide_render"))
                        || Boolean.TRUE.equals(extras.get("isHelper")));
    }

    private static List<ViewerScene.Control> parseControls(Map<?, ?> root) {
        if (!(root.get("extras") instanceof Map<?, ?> extras)
                || !(extras.get("turboismControls") instanceof List<?> raw)) return List.of();
        if (raw.size() > 256) throw new IllegalArgumentException("too many source controls");
        var result = new ArrayList<ViewerScene.Control>();
        var ids = new HashSet<String>();
        for (Object item : raw) {
            if (!(item instanceof Map<?, ?> map))
                throw new IllegalArgumentException("invalid source control definition");
            String id = getString(map, "id", "");
            if (!ids.add(id)) throw new IllegalArgumentException("duplicate source control definition");
            result.add(new ViewerScene.Control(
                    id,
                    getString(map, "name", ""),
                    requiredControlFloat(map, "minimum"),
                    requiredControlFloat(map, "maximum")));
        }
        return List.copyOf(result);
    }

    private static float requiredControlFloat(Map<?, ?> map, String key) {
        if (map.get(key) instanceof Number n && Float.isFinite(n.floatValue())) return n.floatValue();
        throw new IllegalArgumentException("missing finite control value: " + key);
    }

    private static List<ViewerScene.OpacityControl> parseOpacityControls(
            Map<?, ?> node, Map<?, ?> primitive, List<ViewerScene.Control> controls) {
        var result = new ArrayList<ViewerScene.OpacityControl>();
        var seen = new HashSet<String>();
        for (Map<?, ?> owner : List.of(node, primitive)) {
            if (!(owner.get("extras") instanceof Map<?, ?> extra)
                    || !(extra.get("turboismOpacityControls") instanceof List<?> raw)) continue;
            for (Object item : raw) {
                if (!(item instanceof Map<?, ?> factor)) throw new IllegalArgumentException("invalid opacity factor");
                String id = getString(factor, "parameter", "");
                if (!seen.add(id)
                        || controls.stream()
                                .noneMatch(c -> c.id().equals(id) && c.minimum() == 0f && c.maximum() == 1f))
                    throw new IllegalArgumentException("invalid opacity control definition");
                result.add(new ViewerScene.OpacityControl(
                        id, requiredControlFloat(factor, "base"), requiredControlFloat(factor, "target")));
            }
        }
        return List.copyOf(result);
    }
}
