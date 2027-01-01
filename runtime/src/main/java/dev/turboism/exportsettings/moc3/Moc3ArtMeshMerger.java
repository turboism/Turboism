package dev.turboism.exportsettings.moc3;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Conservatively merges adjacent compatible ArtMeshes inside a {@code .moc3} binary while
 * preserving exact painter's-order rendering and full Cubism Core consistency.
 *
 * <p>Two ArtMeshes merge only when they share identical rendering state (texture, flags,
 * advanced blend mode, parent part, parent deformer, clipping mask list, keyform binding,
 * keyform opacities and multiply/screen colors), neither participates in masks/Glue/BlendShapes,
 * and no intervening static or dynamic-draw-order ArtMesh lies between them.</p>
 */
public final class Moc3ArtMeshMerger {

    /** Maximum total vertex count permitted in a single merged ArtMesh. */
    public static final int MAX_MERGED_VERTICES = 16_384;

    private static final float PROPERTY_EPSILON = 1e-6f;
    private static final int INT_BYTES = 4;
    private static final int SHORT_BYTES = 2;
    private static final int RUNTIME_ENTRY_BYTES = 8;
    private static final int FLOATS_PER_VERTEX = 2;

    private Moc3ArtMeshMerger() {}

    /**
     * Provenance of one original ArtMesh slice inside a merged drawable's vertex buffer.
     *
     * @param originalDrawableId original drawable ID before merging
     * @param vertexFloatOffset starting float offset within the merged vertex buffer
     * @param vertexFloatCount number of floats belonging to this original drawable
     */
    public record MergedSlice(String originalDrawableId, int vertexFloatOffset, int vertexFloatCount) {
        /**
         * Validates that {@code originalDrawableId} is non-null.
         *
         * @param originalDrawableId original drawable ID before merging
         * @param vertexFloatOffset starting float offset within the merged vertex buffer
         * @param vertexFloatCount number of floats belonging to this original drawable
         */
        public MergedSlice {
            Objects.requireNonNull(originalDrawableId, "originalDrawableId");
        }
    }

    /**
     * Result of one merge pass, including exact provenance for behavior-oracle verification.
     *
     * @param mocBytes resulting MOC3 binary bytes
     * @param merged whether any ArtMeshes were merged
     * @param originalArtMeshCount ArtMesh count prior to merging
     * @param mergedArtMeshCount ArtMesh count after merging
     * @param provenanceByDrawableId mapping from merged drawable ID to constituent original slices
     */
    public record MergeResult(
            byte[] mocBytes,
            boolean merged,
            int originalArtMeshCount,
            int mergedArtMeshCount,
            Map<String, List<MergedSlice>> provenanceByDrawableId) {}

    /**
     * Attempts conservative ArtMesh merging on {@code moc}. Returns unchanged bytes when no safe
     * merge group exists or when the file carries unsupported extended Cubism 5.3 tail sections.
     *
     * @param moc parsed MOC3 binary to analyze and merge
     * @return merge result containing updated or unchanged MOC3 bytes and provenance
     */
    public static MergeResult merge(final Moc3Binary moc) {
        Objects.requireNonNull(moc, "moc");
        final int meshCount = moc.artMeshCount();
        final List<String> meshIds = moc.artMeshIds();
        if (meshCount <= 1 || moc.hasUnsupportedExtendedTailSections()) {
            return unchanged(moc, meshIds);
        }

        final int dogCount = moc.drawOrderGroupCount();
        final int dogoCount = moc.drawOrderGroupObjectCount();
        if (dogCount <= 0 || dogoCount <= 0) {
            return unchanged(moc, meshIds);
        }

        final int[] bindingIndices = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_KEYFORM_BINDING_INDICES, meshCount);
        final int[] kfBegins = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_KEYFORM_BEGIN_INDICES, meshCount);
        final int[] kfCounts = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_KEYFORM_COUNTS, meshCount);
        final int[] isVisible = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_IS_VISIBLE, meshCount);
        final int[] isEnabled = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_IS_ENABLED, meshCount);
        final int[] parentParts = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_PARENT_PART_INDICES, meshCount);
        final int[] parentDeformers = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_PARENT_DEFORMER_INDICES, meshCount);
        final int[] textureNos = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_TEXTURE_NOS, meshCount);
        final byte[] drawableFlags = moc.readByteSection(Moc3Binary.SEC_ART_MESHES_DRAWABLE_FLAGS, meshCount);
        final int[] vertexCounts = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_VERTEX_COUNTS, meshCount);
        final int[] uvBegins = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_UV_BEGIN_INDICES, meshCount);
        final int[] idxBegins = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_POS_INDEX_BEGIN_INDICES, meshCount);
        final int[] idxCounts = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_POS_INDEX_COUNTS, meshCount);
        final int[] maskBegins = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_MASK_BEGIN_INDICES, meshCount);
        final int[] maskCounts = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_MASK_COUNTS, meshCount);

        final int kfTotal = moc.artMeshKeyformCount();
        final float[] kfOpacities = moc.readFloatSection(Moc3Binary.SEC_ART_MESH_KEYFORMS_OPACITIES, kfTotal);
        final float[] kfDrawOrders = moc.readFloatSection(Moc3Binary.SEC_ART_MESH_KEYFORMS_DRAW_ORDERS, kfTotal);
        final int[] kfPosBegins = moc.readIntSection(Moc3Binary.SEC_ART_MESH_KEYFORMS_POS_BEGIN_INDICES, kfTotal);
        final float[] kfPositions =
                moc.readFloatSection(Moc3Binary.SEC_KEYFORM_POSITIONS, moc.keyformPositionFloatCount());
        final float[] uvs = moc.readFloatSection(Moc3Binary.SEC_UVS, moc.uvFloatCount());
        final int[] vertexIndices = moc.readUnsignedShortSection(Moc3Binary.SEC_VERTEX_INDICES, moc.vertexIndexCount());
        final int[] artMeshMasks = moc.readIntSection(Moc3Binary.SEC_ART_MESH_MASKS, moc.artMeshMaskCount());

        final int[] dogBegins = moc.readIntSection(Moc3Binary.SEC_DRAW_ORDER_GROUPS_BEGIN, dogCount);
        final int[] dogCounts = moc.readIntSection(Moc3Binary.SEC_DRAW_ORDER_GROUPS_COUNTS, dogCount);
        final int[] dogTotalCounts = moc.readIntSection(Moc3Binary.SEC_DRAW_ORDER_GROUPS_TOTAL_COUNTS, dogCount);
        final int[] dogoTypes = moc.readIntSection(Moc3Binary.SEC_DRAW_ORDER_GROUP_OBJECTS_TYPES, dogoCount);
        final int[] dogoIndices = moc.readIntSection(Moc3Binary.SEC_DRAW_ORDER_GROUP_OBJECTS_INDICES, dogoCount);
        final int[] dogoSelfIndices =
                moc.readIntSection(Moc3Binary.SEC_DRAW_ORDER_GROUP_OBJECTS_SELF_INDICES, dogoCount);

        final int glueCount = moc.glueCount();
        final int[] glueA = glueCount > 0 ? moc.readIntSection(Moc3Binary.SEC_GLUE_ART_MESH_A, glueCount) : new int[0];
        final int[] glueB = glueCount > 0 ? moc.readIntSection(Moc3Binary.SEC_GLUE_ART_MESH_B, glueCount) : new int[0];
        final int bsKbCount = moc.blendShapeKeyformBindingCount();
        final int[] bsKbKfBegins = bsKbCount > 0
                ? moc.readIntSection(Moc3Binary.SEC_BLEND_SHAPE_KEYFORM_BINDINGS_KEYFORM_BEGIN, bsKbCount)
                : new int[0];
        final int[] bsKbKfCounts = bsKbCount > 0
                ? moc.readIntSection(Moc3Binary.SEC_BLEND_SHAPE_KEYFORM_BINDINGS_KEYFORM_COUNTS, bsKbCount)
                : new int[0];
        final int bsArtMeshCount = moc.blendShapeArtMeshCount();
        final int[] bsArtMeshTargets = bsArtMeshCount > 0
                ? moc.readIntSection(Moc3Binary.SEC_BLEND_SHAPE_ART_MESH_TARGETS, bsArtMeshCount)
                : new int[0];
        final int[] bsArtMeshBindBegins = bsArtMeshCount > 0
                ? moc.readIntSection(Moc3Binary.SEC_BLEND_SHAPE_ART_MESH_BINDING_BEGIN, bsArtMeshCount)
                : new int[0];
        final int[] bsArtMeshBindCounts = bsArtMeshCount > 0
                ? moc.readIntSection(Moc3Binary.SEC_BLEND_SHAPE_ART_MESH_BINDING_COUNTS, bsArtMeshCount)
                : new int[0];

        final boolean hasColorTables =
                moc.sectionSize(Moc3Binary.SEC_ART_MESHES_KEYFORM_COLOR_BEGIN) >= meshCount * INT_BYTES;
        final int[] meshColorBegins = hasColorTables
                ? moc.readIntSection(Moc3Binary.SEC_ART_MESHES_KEYFORM_COLOR_BEGIN, meshCount)
                : new int[0];
        final boolean hasKeyformColorIndices = moc.sectionSize(Moc3Binary.SEC_ART_MESH_KEYFORMS_MULTIPLY_COLOR_INDICES)
                        >= kfTotal * INT_BYTES
                && moc.sectionSize(Moc3Binary.SEC_ART_MESH_KEYFORMS_SCREEN_COLOR_INDICES) >= kfTotal * INT_BYTES;
        final int[] kfMulIndices = hasKeyformColorIndices
                ? moc.readIntSection(Moc3Binary.SEC_ART_MESH_KEYFORMS_MULTIPLY_COLOR_INDICES, kfTotal)
                : new int[0];
        final int[] kfScrIndices = hasKeyformColorIndices
                ? moc.readIntSection(Moc3Binary.SEC_ART_MESH_KEYFORMS_SCREEN_COLOR_INDICES, kfTotal)
                : new int[0];
        final int mulColorCount = moc.count(Moc3Binary.COUNT_KEYFORM_MULTIPLY_COLORS);
        final int scrColorCount = moc.count(Moc3Binary.COUNT_KEYFORM_SCREEN_COLORS);
        final float[] mulR = mulColorCount > 0
                ? moc.readFloatSection(Moc3Binary.SEC_KEYFORM_MULTIPLY_COLORS_R, mulColorCount)
                : new float[0];
        final float[] mulG = mulColorCount > 0
                ? moc.readFloatSection(Moc3Binary.SEC_KEYFORM_MULTIPLY_COLORS_G, mulColorCount)
                : new float[0];
        final float[] mulB = mulColorCount > 0
                ? moc.readFloatSection(Moc3Binary.SEC_KEYFORM_MULTIPLY_COLORS_B, mulColorCount)
                : new float[0];
        final float[] scrR = scrColorCount > 0
                ? moc.readFloatSection(Moc3Binary.SEC_KEYFORM_SCREEN_COLORS_R, scrColorCount)
                : new float[0];
        final float[] scrG = scrColorCount > 0
                ? moc.readFloatSection(Moc3Binary.SEC_KEYFORM_SCREEN_COLORS_G, scrColorCount)
                : new float[0];
        final float[] scrB = scrColorCount > 0
                ? moc.readFloatSection(Moc3Binary.SEC_KEYFORM_SCREEN_COLORS_B, scrColorCount)
                : new float[0];

        final boolean hasV6BlendModes =
                moc.sectionSize(Moc3Binary.SEC_V6_ART_MESHES_BLEND_MODES) >= meshCount * INT_BYTES;
        final int[] v6BlendModes =
                hasV6BlendModes ? moc.readIntSection(Moc3Binary.SEC_V6_ART_MESHES_BLEND_MODES, meshCount) : new int[0];

        // Identify ArtMeshes excluded from merging due to cross-references.
        final Set<Integer> pinnedMeshes = new HashSet<>();
        for (int maskTarget : artMeshMasks) {
            pinnedMeshes.add(maskTarget);
        }
        for (int meshIndex : glueA) {
            pinnedMeshes.add(meshIndex);
        }
        for (int meshIndex : glueB) {
            pinnedMeshes.add(meshIndex);
        }
        for (int meshIndex : bsArtMeshTargets) {
            pinnedMeshes.add(meshIndex);
        }

        // Map each ArtMesh to its DrawOrderGroup and exact object position inside that group.
        final int[] meshGroup = new int[meshCount];
        final int[] meshGroupPos = new int[meshCount];
        Arrays.fill(meshGroup, -1);
        Arrays.fill(meshGroupPos, -1);
        for (int g = 0; g < dogCount; g++) {
            final int begin = dogBegins[g];
            final int count = dogCounts[g];
            for (int p = 0; p < count; p++) {
                final int objIdx = begin + p;
                if (objIdx >= 0
                        && objIdx < dogoCount
                        && dogoTypes[objIdx] == Moc3Binary.DRAW_ORDER_OBJECT_TYPE_ART_MESH) {
                    final int m = dogoIndices[objIdx];
                    if (m >= 0 && m < meshCount) {
                        if (meshGroup[m] != -1) {
                            pinnedMeshes.add(m);
                        } else {
                            meshGroup[m] = g;
                            meshGroupPos[m] = p;
                        }
                    }
                }
            }
        }

        // Compute draw-order intervals; dynamic draw-order meshes act as barriers.
        final float[] minDraw = new float[meshCount];
        final float[] maxDraw = new float[meshCount];
        final boolean[] constantDraw = new boolean[meshCount];
        final List<float[]> dynamicBarriers = new ArrayList<>();
        for (int m = 0; m < meshCount; m++) {
            final int begin = kfBegins[m];
            final int count = kfCounts[m];
            if (count <= 0) {
                pinnedMeshes.add(m);
                continue;
            }
            float lo = Float.POSITIVE_INFINITY;
            float hi = Float.NEGATIVE_INFINITY;
            for (int k = 0; k < count; k++) {
                final float d = kfDrawOrders[begin + k];
                if (d < lo) {
                    lo = d;
                }
                if (d > hi) {
                    hi = d;
                }
            }
            minDraw[m] = lo;
            maxDraw[m] = hi;
            constantDraw[m] = Math.abs(hi - lo) <= PROPERTY_EPSILON;
            if (!constantDraw[m]) {
                dynamicBarriers.add(new float[] {lo, hi});
                pinnedMeshes.add(m);
            }
        }

        // Order all ArtMeshes by (drawOrderGroup, minDrawOrder, drawOrderGroupPosition).
        final Integer[] renderOrder = new Integer[meshCount];
        for (int m = 0; m < meshCount; m++) {
            renderOrder[m] = m;
        }
        Arrays.sort(
                renderOrder,
                Comparator.comparingInt((Integer m) -> meshGroup[m])
                        .thenComparingDouble(m -> minDraw[m])
                        .thenComparingInt(m -> meshGroupPos[m]));

        // Greedily fuse strictly contiguous compatible meshes along renderOrder.
        final List<List<Integer>> groups = new ArrayList<>();
        int index = 0;
        while (index < meshCount) {
            final int head = renderOrder[index];
            final List<Integer> cluster = new ArrayList<>();
            cluster.add(head);
            int totalVertices = vertexCounts[head];
            if (isMergeCandidate(head, pinnedMeshes, meshGroup, parentDeformers, constantDraw)) {
                int next = index + 1;
                while (next < meshCount) {
                    final int candidate = renderOrder[next];
                    if (!isMergeCandidate(candidate, pinnedMeshes, meshGroup, parentDeformers, constantDraw)) {
                        break;
                    }
                    if (totalVertices + vertexCounts[candidate] > MAX_MERGED_VERTICES) {
                        break;
                    }
                    if (hasBarrierBetween(minDraw[head], minDraw[candidate], dynamicBarriers)) {
                        break;
                    }
                    if (!areCompatible(
                            head,
                            candidate,
                            meshGroup,
                            textureNos,
                            drawableFlags,
                            hasV6BlendModes ? v6BlendModes : null,
                            parentParts,
                            parentDeformers,
                            isVisible,
                            isEnabled,
                            bindingIndices,
                            kfBegins,
                            kfCounts,
                            maskBegins,
                            maskCounts,
                            artMeshMasks,
                            kfOpacities,
                            hasColorTables,
                            meshColorBegins,
                            hasKeyformColorIndices,
                            kfMulIndices,
                            kfScrIndices,
                            mulR,
                            mulG,
                            mulB,
                            scrR,
                            scrG,
                            scrB)) {
                        break;
                    }
                    cluster.add(candidate);
                    totalVertices += vertexCounts[candidate];
                    next++;
                }
                index = next;
            } else {
                index++;
            }
            groups.add(cluster);
        }

        if (groups.size() == meshCount) {
            return unchanged(moc, meshIds);
        }

        // Preserve original index ordering by sorting groups by their first member's original index.
        groups.sort(Comparator.comparingInt(cluster -> cluster.get(0)));

        final int newMeshCount = groups.size();
        final int[] oldToNewMesh = new int[meshCount];
        Arrays.fill(oldToNewMesh, -1);
        for (int newIdx = 0; newIdx < newMeshCount; newIdx++) {
            for (int oldIdx : groups.get(newIdx)) {
                oldToNewMesh[oldIdx] = newIdx;
            }
        }

        // Build new per-ArtMesh, per-ArtMeshKeyform, UVs, VertexIndices, KeyformPositions, Masks.
        final List<String> newMeshIds = new ArrayList<>(newMeshCount);
        final int[] newBindingIndices = new int[newMeshCount];
        final int[] newKfBegins = new int[newMeshCount];
        final int[] newKfCounts = new int[newMeshCount];
        final int[] newIsVisible = new int[newMeshCount];
        final int[] newIsEnabled = new int[newMeshCount];
        final int[] newParentParts = new int[newMeshCount];
        final int[] newParentDeformers = new int[newMeshCount];
        final int[] newTextureNos = new int[newMeshCount];
        final byte[] newDrawableFlags = new byte[newMeshCount];
        final int[] newVertexCounts = new int[newMeshCount];
        final int[] newUvBegins = new int[newMeshCount];
        final int[] newIdxBegins = new int[newMeshCount];
        final int[] newIdxCounts = new int[newMeshCount];
        final int[] newMaskBegins = new int[newMeshCount];
        final int[] newMaskCounts = new int[newMeshCount];
        final int[] newColorBegins = hasColorTables ? new int[newMeshCount] : new int[0];
        final int[] newV6BlendModes = hasV6BlendModes ? new int[newMeshCount] : new int[0];

        final FloatList newKfOpacities = new FloatList();
        final FloatList newKfDrawOrders = new FloatList();
        final IntList newKfPosBegins = new IntList();
        final IntList newKfMulIndices = new IntList();
        final IntList newKfScrIndices = new IntList();
        final FloatList newKfPositions = new FloatList();
        // Preserve any leading WarpDeformer keyform positions stored ahead of ArtMesh keyforms.
        int artMeshPosPrefixEnd = kfPositions.length;
        for (int k = 0; k < kfTotal; k++) {
            if (kfPosBegins[k] >= 0 && kfPosBegins[k] < artMeshPosPrefixEnd) {
                artMeshPosPrefixEnd = kfPosBegins[k];
            }
        }
        if (artMeshPosPrefixEnd > 0 && artMeshPosPrefixEnd < kfPositions.length) {
            final int alignedPrefix = Moc3Binary.alignKeyformFloats(artMeshPosPrefixEnd);
            for (int f = 0; f < artMeshPosPrefixEnd; f++) {
                newKfPositions.add(kfPositions[f]);
            }
            for (int pad = artMeshPosPrefixEnd; pad < alignedPrefix; pad++) {
                newKfPositions.add(0f);
            }
        }
        final FloatList newUvs = new FloatList();
        final IntList newVertexIndices = new IntList();
        final IntList newMasks = new IntList();
        final Map<String, List<MergedSlice>> provenance = new LinkedHashMap<>();

        for (int newIdx = 0; newIdx < newMeshCount; newIdx++) {
            final List<Integer> cluster = groups.get(newIdx);
            final int head = cluster.get(0);
            final String drawableId = meshIds.get(head);
            newMeshIds.add(drawableId);
            newBindingIndices[newIdx] = bindingIndices[head];
            newKfBegins[newIdx] = newKfOpacities.size();
            newKfCounts[newIdx] = kfCounts[head];
            newIsVisible[newIdx] = isVisible[head];
            newIsEnabled[newIdx] = isEnabled[head];
            newParentParts[newIdx] = parentParts[head];
            newParentDeformers[newIdx] = parentDeformers[head];
            newTextureNos[newIdx] = textureNos[head];
            newDrawableFlags[newIdx] = drawableFlags[head];
            if (hasColorTables) {
                newColorBegins[newIdx] = meshColorBegins[head];
            }
            if (hasV6BlendModes) {
                newV6BlendModes[newIdx] = v6BlendModes[head];
            }

            // Copy remapped clip masks from head (identical across cluster).
            newMaskBegins[newIdx] = newMasks.size();
            newMaskCounts[newIdx] = maskCounts[head];
            for (int mi = 0; mi < maskCounts[head]; mi++) {
                final int oldMaskTarget = artMeshMasks[maskBegins[head] + mi];
                newMasks.add(oldToNewMesh[oldMaskTarget]);
            }

            // Concatenate UVs, vertex indices (with vertex offset), and record provenance.
            newUvBegins[newIdx] = newUvs.size();
            newIdxBegins[newIdx] = newVertexIndices.size();
            int vertexOffset = 0;
            final List<MergedSlice> slices = new ArrayList<>(cluster.size());
            for (int member : cluster) {
                final int vc = vertexCounts[member];
                final int memberUvBegin = uvBegins[member];
                for (int f = 0; f < vc * FLOATS_PER_VERTEX; f++) {
                    newUvs.add(uvs[memberUvBegin + f]);
                }
                final int memberIdxBegin = idxBegins[member];
                final int memberIdxCount = idxCounts[member];
                for (int t = 0; t < memberIdxCount; t++) {
                    newVertexIndices.add(vertexIndices[memberIdxBegin + t] + vertexOffset);
                }
                slices.add(
                        new MergedSlice(meshIds.get(member), vertexOffset * FLOATS_PER_VERTEX, vc * FLOATS_PER_VERTEX));
                vertexOffset += vc;
            }
            newVertexCounts[newIdx] = vertexOffset;
            newIdxCounts[newIdx] = newVertexIndices.size() - newIdxBegins[newIdx];
            provenance.put(drawableId, List.copyOf(slices));

            // Concatenate per-keyform vertex positions padded to 16-float SIMD alignment.
            final int keyforms = kfCounts[head];
            for (int k = 0; k < keyforms; k++) {
                final int headKf = kfBegins[head] + k;
                newKfOpacities.add(kfOpacities[headKf]);
                newKfDrawOrders.add(kfDrawOrders[headKf]);
                if (hasKeyformColorIndices) {
                    newKfMulIndices.add(kfMulIndices[headKf]);
                    newKfScrIndices.add(kfScrIndices[headKf]);
                }
                final int posStart = newKfPositions.size();
                newKfPosBegins.add(posStart);
                for (int member : cluster) {
                    final int memberKf = kfBegins[member] + k;
                    final int srcStart = kfPosBegins[memberKf];
                    final int floatCount = vertexCounts[member] * FLOATS_PER_VERTEX;
                    for (int f = 0; f < floatCount; f++) {
                        newKfPositions.add(kfPositions[srcStart + f]);
                    }
                }
                final int written = newKfPositions.size() - posStart;
                final int padded = Moc3Binary.alignKeyformFloats(written);
                for (int pad = written; pad < padded; pad++) {
                    newKfPositions.add(0f);
                }
            }
        }

        // Preserve trailing BlendShape ArtMesh keyforms (pinned meshes keep exact vertex counts) and remap sec[121].
        final int[] remappedBsKbKfBegins = Arrays.copyOf(bsKbKfBegins, bsKbKfBegins.length);
        for (int b = 0; b < bsArtMeshCount; b++) {
            final int targetOldMesh = bsArtMeshTargets[b];
            final int bindBegin = bsArtMeshBindBegins[b];
            final int bindCount = bsArtMeshBindCounts[b];
            final int vc = vertexCounts[targetOldMesh];
            final int floatCount = vc * FLOATS_PER_VERTEX;
            for (int bi = 0; bi < bindCount; bi++) {
                final int kb = bindBegin + bi;
                final int oldBsKfBegin = bsKbKfBegins[kb];
                final int bsKfCount = bsKbKfCounts[kb];
                remappedBsKbKfBegins[kb] = newKfOpacities.size();
                for (int j = 0; j < bsKfCount; j++) {
                    final int oldKf = oldBsKfBegin + j;
                    newKfOpacities.add(kfOpacities[oldKf]);
                    newKfDrawOrders.add(kfDrawOrders[oldKf]);
                    if (hasKeyformColorIndices) {
                        newKfMulIndices.add(kfMulIndices[oldKf]);
                        newKfScrIndices.add(kfScrIndices[oldKf]);
                    }
                    final int posStart = newKfPositions.size();
                    newKfPosBegins.add(posStart);
                    final int srcStart = kfPosBegins[oldKf];
                    for (int f = 0; f < floatCount; f++) {
                        newKfPositions.add(kfPositions[srcStart + f]);
                    }
                    final int padded = Moc3Binary.alignKeyformFloats(floatCount);
                    for (int pad = floatCount; pad < padded; pad++) {
                        newKfPositions.add(0f);
                    }
                }
            }
        }

        // Rebuild DrawOrderGroupObjects keeping only the head entry of each merged cluster so tie-breaking order stays
        // exact.
        final IntList newDogoTypes = new IntList();
        final IntList newDogoIndices = new IntList();
        final IntList newDogoSelfIndices = new IntList();
        final int[] newDogBegins = new int[dogCount];
        final int[] newDogCounts = new int[dogCount];
        final int[] newDogTotalCounts = new int[dogCount];
        final Set<Integer> clusterHeads = new HashSet<>(newMeshCount);
        for (List<Integer> cluster : groups) {
            clusterHeads.add(cluster.get(0));
        }
        for (int g = 0; g < dogCount; g++) {
            newDogBegins[g] = newDogoTypes.size();
            final int oldBegin = dogBegins[g];
            final int oldCount = dogCounts[g];
            int removedInGroup = 0;
            for (int p = 0; p < oldCount; p++) {
                final int objIdx = oldBegin + p;
                final int type = dogoTypes[objIdx];
                final int target = dogoIndices[objIdx];
                final int self = dogoSelfIndices[objIdx];
                if (type == Moc3Binary.DRAW_ORDER_OBJECT_TYPE_ART_MESH) {
                    if (clusterHeads.contains(target)) {
                        newDogoTypes.add(type);
                        newDogoIndices.add(oldToNewMesh[target]);
                        newDogoSelfIndices.add(self);
                    } else {
                        removedInGroup++;
                    }
                } else {
                    newDogoTypes.add(type);
                    newDogoIndices.add(target);
                    newDogoSelfIndices.add(self);
                }
            }
            newDogCounts[g] = newDogoTypes.size() - newDogBegins[g];
            newDogTotalCounts[g] = Math.max(newDogCounts[g], dogTotalCounts[g] - removedInGroup);
        }

        // Remap Glue and BlendShapeArtMeshes targets.
        final int[] remappedGlueA = new int[glueA.length];
        final int[] remappedGlueB = new int[glueB.length];
        for (int i = 0; i < glueA.length; i++) {
            remappedGlueA[i] = oldToNewMesh[glueA[i]];
            remappedGlueB[i] = oldToNewMesh[glueB[i]];
        }
        final int[] remappedBsTargets = new int[bsArtMeshTargets.length];
        for (int i = 0; i < bsArtMeshTargets.length; i++) {
            remappedBsTargets[i] = oldToNewMesh[bsArtMeshTargets[i]];
        }

        // Assemble rebuilt section payload table.
        final ByteOrder order = moc.byteOrder();
        final int[] newCounts = new int[moc.countTableLength()];
        for (int i = 0; i < newCounts.length; i++) {
            newCounts[i] = moc.count(i);
        }
        newCounts[Moc3Binary.COUNT_ART_MESHES] = newMeshCount;
        newCounts[Moc3Binary.COUNT_ART_MESH_KEYFORMS] = newKfOpacities.size();
        newCounts[Moc3Binary.COUNT_KEYFORM_POSITIONS] = newKfPositions.size();
        newCounts[Moc3Binary.COUNT_UVS] = newUvs.size();
        newCounts[Moc3Binary.COUNT_VERTEX_INDICES] = newVertexIndices.size();
        newCounts[Moc3Binary.COUNT_ART_MESH_MASKS] = newMasks.size();
        newCounts[Moc3Binary.COUNT_DRAW_ORDER_GROUP_OBJECTS] = newDogoTypes.size();

        final Map<Integer, byte[]> overrides = new HashMap<>();
        overrides.put(Moc3Binary.SEC_COUNT_INFO, encodeIntsAligned(newCounts, order));
        overrides.put(Moc3Binary.SEC_ART_MESHES_RUNTIME_0, zeroAligned(newMeshCount * RUNTIME_ENTRY_BYTES));
        overrides.put(Moc3Binary.SEC_ART_MESHES_RUNTIME_1, zeroAligned(newMeshCount * RUNTIME_ENTRY_BYTES));
        overrides.put(Moc3Binary.SEC_ART_MESHES_RUNTIME_2, zeroAligned(newMeshCount * RUNTIME_ENTRY_BYTES));
        overrides.put(Moc3Binary.SEC_ART_MESHES_RUNTIME, new byte[newMeshCount * RUNTIME_ENTRY_BYTES]);
        overrides.put(
                Moc3Binary.SEC_ART_MESHES_IDS,
                encodeIdsPairedWithRuntime(newMeshIds, newMeshCount * RUNTIME_ENTRY_BYTES));
        overrides.put(Moc3Binary.SEC_ART_MESHES_KEYFORM_BINDING_INDICES, encodeIntsAligned(newBindingIndices, order));
        overrides.put(Moc3Binary.SEC_ART_MESHES_KEYFORM_BEGIN_INDICES, encodeIntsAligned(newKfBegins, order));
        overrides.put(Moc3Binary.SEC_ART_MESHES_KEYFORM_COUNTS, encodeIntsAligned(newKfCounts, order));
        overrides.put(Moc3Binary.SEC_ART_MESHES_IS_VISIBLE, encodeIntsAligned(newIsVisible, order));
        overrides.put(Moc3Binary.SEC_ART_MESHES_IS_ENABLED, encodeIntsAligned(newIsEnabled, order));
        overrides.put(Moc3Binary.SEC_ART_MESHES_PARENT_PART_INDICES, encodeIntsAligned(newParentParts, order));
        overrides.put(Moc3Binary.SEC_ART_MESHES_PARENT_DEFORMER_INDICES, encodeIntsAligned(newParentDeformers, order));
        overrides.put(Moc3Binary.SEC_ART_MESHES_TEXTURE_NOS, encodeIntsAligned(newTextureNos, order));
        overrides.put(Moc3Binary.SEC_ART_MESHES_DRAWABLE_FLAGS, padBytesAligned(newDrawableFlags));
        overrides.put(Moc3Binary.SEC_ART_MESHES_VERTEX_COUNTS, encodeIntsAligned(newVertexCounts, order));
        overrides.put(Moc3Binary.SEC_ART_MESHES_UV_BEGIN_INDICES, encodeIntsAligned(newUvBegins, order));
        overrides.put(Moc3Binary.SEC_ART_MESHES_POS_INDEX_BEGIN_INDICES, encodeIntsAligned(newIdxBegins, order));
        overrides.put(Moc3Binary.SEC_ART_MESHES_POS_INDEX_COUNTS, encodeIntsAligned(newIdxCounts, order));
        overrides.put(Moc3Binary.SEC_ART_MESHES_MASK_BEGIN_INDICES, encodeIntsAligned(newMaskBegins, order));
        overrides.put(Moc3Binary.SEC_ART_MESHES_MASK_COUNTS, encodeIntsAligned(newMaskCounts, order));
        overrides.put(Moc3Binary.SEC_ART_MESH_KEYFORMS_OPACITIES, encodeFloatsAligned(newKfOpacities.toArray(), order));
        overrides.put(
                Moc3Binary.SEC_ART_MESH_KEYFORMS_DRAW_ORDERS, encodeFloatsAligned(newKfDrawOrders.toArray(), order));
        overrides.put(
                Moc3Binary.SEC_ART_MESH_KEYFORMS_POS_BEGIN_INDICES, encodeIntsAligned(newKfPosBegins.toArray(), order));
        overrides.put(Moc3Binary.SEC_KEYFORM_POSITIONS, encodeFloatsAligned(newKfPositions.toArray(), order));
        overrides.put(Moc3Binary.SEC_UVS, encodeFloatsAligned(newUvs.toArray(), order));
        overrides.put(Moc3Binary.SEC_VERTEX_INDICES, encodeUnsignedShortsAligned(newVertexIndices.toArray(), order));
        overrides.put(Moc3Binary.SEC_ART_MESH_MASKS, encodeIntsAligned(newMasks.toArray(), order));
        overrides.put(Moc3Binary.SEC_DRAW_ORDER_GROUPS_BEGIN, encodeIntsAligned(newDogBegins, order));
        overrides.put(Moc3Binary.SEC_DRAW_ORDER_GROUPS_COUNTS, encodeIntsAligned(newDogCounts, order));
        overrides.put(Moc3Binary.SEC_DRAW_ORDER_GROUPS_TOTAL_COUNTS, encodeIntsAligned(newDogTotalCounts, order));
        overrides.put(Moc3Binary.SEC_DRAW_ORDER_GROUP_OBJECTS_TYPES, encodeIntsAligned(newDogoTypes.toArray(), order));
        overrides.put(
                Moc3Binary.SEC_DRAW_ORDER_GROUP_OBJECTS_INDICES, encodeIntsAligned(newDogoIndices.toArray(), order));
        overrides.put(
                Moc3Binary.SEC_DRAW_ORDER_GROUP_OBJECTS_SELF_INDICES,
                encodeIntsAligned(newDogoSelfIndices.toArray(), order));
        if (glueCount > 0) {
            overrides.put(Moc3Binary.SEC_GLUE_ART_MESH_A, encodeIntsAligned(remappedGlueA, order));
            overrides.put(Moc3Binary.SEC_GLUE_ART_MESH_B, encodeIntsAligned(remappedGlueB, order));
        }
        if (hasColorTables) {
            overrides.put(Moc3Binary.SEC_ART_MESHES_KEYFORM_COLOR_BEGIN, encodeIntsAligned(newColorBegins, order));
        }
        if (bsArtMeshCount > 0) {
            overrides.put(Moc3Binary.SEC_BLEND_SHAPE_ART_MESH_TARGETS, encodeIntsAligned(remappedBsTargets, order));
            if (bsKbCount > 0) {
                overrides.put(
                        Moc3Binary.SEC_BLEND_SHAPE_KEYFORM_BINDINGS_KEYFORM_BEGIN,
                        encodeIntsAligned(remappedBsKbKfBegins, order));
            }
        }
        if (hasKeyformColorIndices) {
            overrides.put(
                    Moc3Binary.SEC_ART_MESH_KEYFORMS_MULTIPLY_COLOR_INDICES,
                    encodeIntsAligned(newKfMulIndices.toArray(), order));
            overrides.put(
                    Moc3Binary.SEC_ART_MESH_KEYFORMS_SCREEN_COLOR_INDICES,
                    encodeIntsAligned(newKfScrIndices.toArray(), order));
        }
        if (hasV6BlendModes) {
            overrides.put(Moc3Binary.SEC_V6_ART_MESHES_BLEND_MODES, encodeIntsAligned(newV6BlendModes, order));
        }

        final byte[] rebuilt = rebuildBinary(moc, overrides);
        return new MergeResult(rebuilt, true, meshCount, newMeshCount, Map.copyOf(provenance));
    }

    private static MergeResult unchanged(final Moc3Binary moc, final List<String> meshIds) {
        final int meshCount = moc.artMeshCount();
        final int[] vertexCounts = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_VERTEX_COUNTS, meshCount);
        final Map<String, List<MergedSlice>> identity = new LinkedHashMap<>();
        for (int i = 0; i < meshCount; i++) {
            final String id = meshIds.get(i);
            identity.put(id, List.of(new MergedSlice(id, 0, vertexCounts[i] * FLOATS_PER_VERTEX)));
        }
        return new MergeResult(moc.toBytes(), false, meshCount, meshCount, Map.copyOf(identity));
    }

    private static boolean isMergeCandidate(
            final int meshIndex,
            final Set<Integer> pinnedMeshes,
            final int[] meshGroup,
            final int[] parentDeformers,
            final boolean[] constantDraw) {
        return !pinnedMeshes.contains(meshIndex)
                && meshGroup[meshIndex] >= 0
                && parentDeformers[meshIndex] == -1
                && constantDraw[meshIndex];
    }

    private static boolean hasBarrierBetween(
            final float lowDrawOrder, final float highDrawOrder, final List<float[]> dynamicBarriers) {
        for (float[] interval : dynamicBarriers) {
            if (interval[1] >= lowDrawOrder - PROPERTY_EPSILON && interval[0] <= highDrawOrder + PROPERTY_EPSILON) {
                return true;
            }
        }
        return false;
    }

    private static boolean areCompatible(
            final int a,
            final int b,
            final int[] meshGroup,
            final int[] textureNos,
            final byte[] drawableFlags,
            final int[] v6BlendModes,
            final int[] parentParts,
            final int[] parentDeformers,
            final int[] isVisible,
            final int[] isEnabled,
            final int[] bindingIndices,
            final int[] kfBegins,
            final int[] kfCounts,
            final int[] maskBegins,
            final int[] maskCounts,
            final int[] artMeshMasks,
            final float[] kfOpacities,
            final boolean hasColorTables,
            final int[] meshColorBegins,
            final boolean hasKeyformColorIndices,
            final int[] kfMulIndices,
            final int[] kfScrIndices,
            final float[] mulR,
            final float[] mulG,
            final float[] mulB,
            final float[] scrR,
            final float[] scrG,
            final float[] scrB) {
        if (meshGroup[a] != meshGroup[b]
                || textureNos[a] != textureNos[b]
                || drawableFlags[a] != drawableFlags[b]
                || parentParts[a] != parentParts[b]
                || parentDeformers[a] != parentDeformers[b]
                || isVisible[a] != isVisible[b]
                || isEnabled[a] != isEnabled[b]
                || bindingIndices[a] != bindingIndices[b]
                || kfCounts[a] != kfCounts[b]
                || maskCounts[a] != maskCounts[b]) {
            return false;
        }
        if (v6BlendModes != null && v6BlendModes[a] != v6BlendModes[b]) {
            return false;
        }
        for (int mi = 0; mi < maskCounts[a]; mi++) {
            if (artMeshMasks[maskBegins[a] + mi] != artMeshMasks[maskBegins[b] + mi]) {
                return false;
            }
        }
        final int keyforms = kfCounts[a];
        for (int k = 0; k < keyforms; k++) {
            final int kfA = kfBegins[a] + k;
            final int kfB = kfBegins[b] + k;
            if (Math.abs(kfOpacities[kfA] - kfOpacities[kfB]) > PROPERTY_EPSILON) {
                return false;
            }
            if (hasKeyformColorIndices) {
                final int mulA = kfMulIndices[kfA];
                final int mulBIdx = kfMulIndices[kfB];
                final int scrA = kfScrIndices[kfA];
                final int scrBIdx = kfScrIndices[kfB];
                if (!sameColor(mulA, mulBIdx, mulR, mulG, mulB) || !sameColor(scrA, scrBIdx, scrR, scrG, scrB)) {
                    return false;
                }
            } else if (hasColorTables) {
                final int colA = meshColorBegins[a] + k;
                final int colB = meshColorBegins[b] + k;
                if (!sameColor(colA, colB, mulR, mulG, mulB) || !sameColor(colA, colB, scrR, scrG, scrB)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean sameColor(
            final int idxA, final int idxB, final float[] r, final float[] g, final float[] b) {
        if (idxA < 0 && idxB < 0) {
            return true;
        }
        if (idxA < 0 || idxB < 0 || idxA >= r.length || idxB >= r.length) {
            return false;
        }
        return Math.abs(r[idxA] - r[idxB]) <= PROPERTY_EPSILON
                && Math.abs(g[idxA] - g[idxB]) <= PROPERTY_EPSILON
                && Math.abs(b[idxA] - b[idxB]) <= PROPERTY_EPSILON;
    }

    private static byte[] rebuildBinary(final Moc3Binary moc, final Map<Integer, byte[]> overrides) {
        final int sectionSlots = moc.sectionSlotCount();
        final int tableBytes = Moc3Binary.HEADER_SIZE_BYTES + sectionSlots * INT_BYTES;
        final ByteArrayOutputStream out = new ByteArrayOutputStream(moc.byteLength());
        moc.writeHeaderTableTo(out, tableBytes);

        final int[] newOffsets = new int[sectionSlots];
        for (int i = 0; i < sectionSlots; i++) {
            final int origOffset = moc.sectionOffset(i);
            if (origOffset == 0) {
                newOffsets[i] = 0;
                continue;
            }
            final byte[] sectionData = overrides.containsKey(i) ? overrides.get(i) : moc.copySectionBytes(i);
            newOffsets[i] = out.size();
            if (sectionData.length > 0) {
                out.write(sectionData, 0, sectionData.length);
            }
        }

        final byte[] rebuilt = out.toByteArray();
        final ByteBuffer header = ByteBuffer.wrap(rebuilt).order(moc.byteOrder());
        for (int i = 0; i < sectionSlots; i++) {
            header.putInt(Moc3Binary.HEADER_SIZE_BYTES + i * INT_BYTES, newOffsets[i]);
        }
        return rebuilt;
    }

    private static byte[] zeroAligned(final int rawBytes) {
        return new byte[Moc3Binary.align64(rawBytes)];
    }

    private static byte[] encodeIntsAligned(final int[] values, final ByteOrder order) {
        if (values.length == 0) {
            return new byte[0];
        }
        final byte[] out = new byte[Moc3Binary.align64(values.length * INT_BYTES)];
        final ByteBuffer buf = ByteBuffer.wrap(out).order(order);
        for (int i = 0; i < values.length; i++) {
            buf.putInt(i * INT_BYTES, values[i]);
        }
        return out;
    }

    private static byte[] encodeFloatsAligned(final float[] values, final ByteOrder order) {
        if (values.length == 0) {
            return new byte[0];
        }
        final byte[] out = new byte[Moc3Binary.align64(values.length * INT_BYTES)];
        final ByteBuffer buf = ByteBuffer.wrap(out).order(order);
        for (int i = 0; i < values.length; i++) {
            buf.putFloat(i * INT_BYTES, values[i]);
        }
        return out;
    }

    private static byte[] encodeUnsignedShortsAligned(final int[] values, final ByteOrder order) {
        if (values.length == 0) {
            return new byte[0];
        }
        final byte[] out = new byte[Moc3Binary.align64(values.length * SHORT_BYTES)];
        final ByteBuffer buf = ByteBuffer.wrap(out).order(order);
        for (int i = 0; i < values.length; i++) {
            buf.putShort(i * SHORT_BYTES, (short) values[i]);
        }
        return out;
    }

    private static byte[] padBytesAligned(final byte[] values) {
        if (values.length == 0) {
            return new byte[0];
        }
        final byte[] out = new byte[Moc3Binary.align64(values.length)];
        System.arraycopy(values, 0, out, 0, values.length);
        return out;
    }

    /** Encodes fixed 64-byte ID slots padded so {@code runtimeBytes + result.length} is 64-byte aligned. */
    private static byte[] encodeIdsPairedWithRuntime(final List<String> ids, final int runtimeBytes) {
        final int rawIdBytes = ids.size() * Moc3Binary.ID_SLOT_BYTES;
        final int totalAligned = Moc3Binary.align64(runtimeBytes + rawIdBytes);
        final byte[] out = new byte[Math.max(0, totalAligned - runtimeBytes)];
        for (int i = 0; i < ids.size(); i++) {
            final byte[] encoded = ids.get(i).getBytes(StandardCharsets.UTF_8);
            final int length = Math.min(encoded.length, Moc3Binary.MAX_ID_UTF8_BYTES);
            System.arraycopy(encoded, 0, out, i * Moc3Binary.ID_SLOT_BYTES, length);
        }
        return out;
    }

    private static final class IntList {
        private static final int INITIAL_CAPACITY = 64;
        private int[] data = new int[INITIAL_CAPACITY];
        private int size;

        void add(final int value) {
            if (size == data.length) {
                data = Arrays.copyOf(data, data.length * 2);
            }
            data[size++] = value;
        }

        int size() {
            return size;
        }

        int[] toArray() {
            return Arrays.copyOf(data, size);
        }
    }

    private static final class FloatList {
        private static final int INITIAL_CAPACITY = 64;
        private float[] data = new float[INITIAL_CAPACITY];
        private int size;

        void add(final float value) {
            if (size == data.length) {
                data = Arrays.copyOf(data, data.length * 2);
            }
            data[size++] = value;
        }

        int size() {
            return size;
        }

        float[] toArray() {
            return Arrays.copyOf(data, size);
        }
    }
}
