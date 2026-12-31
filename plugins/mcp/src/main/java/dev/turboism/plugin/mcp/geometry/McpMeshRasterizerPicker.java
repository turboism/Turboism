package dev.turboism.plugin.mcp.geometry;

import static dev.turboism.plugin.mcp.geometry.McpMeshRasterizer.*;
import static dev.turboism.plugin.mcp.geometry.McpRasterInspectTypes.*;
import static dev.turboism.plugin.mcp.geometry.McpRasterPickTypes.*;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Point and rectangle picking and triangle hit-testing helpers for {@link McpMeshRasterizer}. */
public final class McpMeshRasterizerPicker {

    private McpMeshRasterizerPicker() {}

    /**
     * Resolves CPU triangle hit-picking for one or more query points against evaluated ArtMesh
     * geometry, returning ordered top-to-bottom ArtMesh hits with barycentric coordinates, sampled
     * alpha, and parent Deformer/Part chains.
     * @param meshes the meshes
     * @param deformerNodes the deformer nodes
     * @param deformerParents the deformer parents
     * @param partNodes the part nodes
     * @param partParents the part parents
     * @param queryPoints the query points
     * @param transform the transform
     * @param radiusModel the radius model
     * @param includeTransparent the include transparent
     * @param maxHitsPerPoint the max hits per point
     * @return the result
     */
    public static List<PickPointResult> pickPoints(
            final List<PickMesh> meshes,
            final Map<String, ChainNode> deformerNodes,
            final Map<String, String> deformerParents,
            final Map<String, ChainNode> partNodes,
            final Map<String, String> partParents,
            final List<PickQueryPoint> queryPoints,
            final ViewTransform transform,
            final double radiusModel,
            final boolean includeTransparent,
            final int maxHitsPerPoint) {
        return pickPoints(
                meshes,
                Map.of(),
                Set.of(),
                deformerNodes,
                deformerParents,
                partNodes,
                partParents,
                queryPoints,
                transform,
                radiusModel,
                includeTransparent,
                maxHitsPerPoint);
    }

    /**
     * Resolves CPU triangle hit-picking with clipping-mask coverage modulation and optional target
     * ArtMesh filtering.
     * @param meshes the meshes
     * @param extraMaskMeshes the extra mask meshes
     * @param targetArtMeshIds the target art mesh ids
     * @param deformerNodes the deformer nodes
     * @param deformerParents the deformer parents
     * @param partNodes the part nodes
     * @param partParents the part parents
     * @param queryPoints the query points
     * @param transform the transform
     * @param radiusModel the radius model
     * @param includeTransparent the include transparent
     * @param maxHitsPerPoint the max hits per point
     * @return the result
     */
    public static List<PickPointResult> pickPoints(
            final List<PickMesh> meshes,
            final Map<String, PickMesh> extraMaskMeshes,
            final Set<String> targetArtMeshIds,
            final Map<String, ChainNode> deformerNodes,
            final Map<String, String> deformerParents,
            final Map<String, ChainNode> partNodes,
            final Map<String, String> partParents,
            final List<PickQueryPoint> queryPoints,
            final ViewTransform transform,
            final double radiusModel,
            final boolean includeTransparent,
            final int maxHitsPerPoint) {
        final Map<String, PickMesh> maskMeshesById = new HashMap<>(meshes.size() + extraMaskMeshes.size());
        maskMeshesById.putAll(extraMaskMeshes);
        for (PickMesh mesh : meshes) {
            maskMeshesById.putIfAbsent(mesh.id(), mesh);
        }
        final boolean filterTargets = targetArtMeshIds != null && !targetArtMeshIds.isEmpty();
        final List<PickMesh> topToBottom = new ArrayList<>(meshes.size());
        for (PickMesh mesh : meshes) {
            if (!filterTargets || targetArtMeshIds.contains(mesh.id())) {
                topToBottom.add(mesh);
            }
        }
        topToBottom.sort(Comparator.comparingInt(PickMesh::drawOrder)
                .reversed()
                .thenComparing(Comparator.comparingInt(PickMesh::stableOrder).reversed()));

        final double[][] meshAabbs = new double[topToBottom.size()][];
        for (int i = 0; i < topToBottom.size(); i++) {
            final PickMesh mesh = topToBottom.get(i);
            final double[] precomputed = mesh.aabb();
            meshAabbs[i] = (precomputed != null && precomputed.length >= 4)
                    ? precomputed
                    : McpMeshRasterizerViewport.computePositionAabb(mesh.positions());
        }

        final Map<String, List<ChainNode>> deformerChainCache = new HashMap<>();
        final Map<String, List<ChainNode>> partChainCache = new HashMap<>();
        final List<PickPointResult> results = new ArrayList<>(queryPoints.size());
        final double[] texCoord = new double[2];
        final ClosestTriangleScratch closestScratch = new ClosestTriangleScratch();
        final McpClippingMaskBuffer.MaskSpatialIndex maskSpatialIndex = new McpClippingMaskBuffer.MaskSpatialIndex();
        // Un-inverted mask coverage per mask group at the current query point; masks shared by
        // several meshes are then evaluated once per point instead of once per mesh. Cleared per
        // point because a different point means a different coverage.
        final Map<List<String>, Double> maskCoverageCache = new HashMap<>();

        for (PickQueryPoint query : queryPoints) {
            maskCoverageCache.clear();
            final double mx = transform != null ? transform.pixelToModelX(query.x()) : query.x();
            final double my = transform != null ? transform.pixelToModelY(query.y()) : query.y();
            final PickQueryPoint modelPoint = new PickQueryPoint(mx, my);
            final List<PickHit> hits = new ArrayList<>();
            int exactHitCount = 0;

            if (maxHitsPerPoint > 0) {
                for (int mIdx = 0; mIdx < topToBottom.size(); mIdx++) {
                    final double[] aabb = meshAabbs[mIdx];
                    if (aabb == null
                            || mx < aabb[0] - radiusModel
                            || mx > aabb[2] + radiusModel
                            || my < aabb[1] - radiusModel
                            || my > aabb[3] + radiusModel) {
                        continue;
                    }
                    final PickMesh mesh = topToBottom.get(mIdx);
                    final float[] pos = mesh.positions();
                    final float[] uvs = mesh.uvs();
                    final int[] indices = mesh.indices();
                    final int vertexCount = pos.length / 2;
                    final int uvCount = uvs.length / 2;
                    if (vertexCount < 3 || indices.length < 3) {
                        continue;
                    }

                    boolean hasBest = false;
                    int bestTriIndex = -1;
                    int bestI0 = 0;
                    int bestI1 = 0;
                    int bestI2 = 0;
                    double bestW0 = 0.0;
                    double bestW1 = 0.0;
                    double bestW2 = 0.0;
                    double bestHitX = 0.0;
                    double bestHitY = 0.0;
                    double bestDist = Double.POSITIVE_INFINITY;
                    double bestU = 0.0;
                    double bestV = 0.0;
                    boolean bestHasSampledAlpha = false;
                    double bestSampledAlpha = 0.0;
                    double bestEffectiveAlpha = Double.NEGATIVE_INFINITY;
                    double searchLimit = radiusModel;

                    for (int t = 0; t + 2 < indices.length; t += 3) {
                        final int i0 = indices[t];
                        final int i1 = indices[t + 1];
                        final int i2 = indices[t + 2];
                        if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vertexCount || i1 >= vertexCount || i2 >= vertexCount) {
                            continue;
                        }
                        final double x0 = pos[i0 * 2];
                        final double y0 = pos[i0 * 2 + 1];
                        final double x1 = pos[i1 * 2];
                        final double y1 = pos[i1 * 2 + 1];
                        final double x2 = pos[i2 * 2];
                        final double y2 = pos[i2 * 2 + 1];

                        final double triMinX = Math.min(x0, Math.min(x1, x2));
                        final double triMaxX = Math.max(x0, Math.max(x1, x2));
                        final double triMinY = Math.min(y0, Math.min(y1, y2));
                        final double triMaxY = Math.max(y0, Math.max(y1, y2));
                        final double marginX =
                                searchLimit + MIN_EXTENT_EPSILON + (triMaxX - triMinX) * (2.0 * MIN_AREA_EPSILON);
                        final double marginY =
                                searchLimit + MIN_EXTENT_EPSILON + (triMaxY - triMinY) * (2.0 * MIN_AREA_EPSILON);
                        if (mx < triMinX - marginX
                                || mx > triMaxX + marginX
                                || my < triMinY - marginY
                                || my > triMaxY + marginY) {
                            continue;
                        }

                        final double area = McpMeshRasterizerPrimitives.edgeFunction(x0, y0, x1, y1, x2, y2);
                        if (!Double.isFinite(area) || Math.abs(area) < MIN_AREA_EPSILON) {
                            continue;
                        }
                        final double invArea = 1.0 / area;
                        double w0 = McpMeshRasterizerPrimitives.edgeFunction(x1, y1, x2, y2, mx, my) * invArea;
                        double w1 = McpMeshRasterizerPrimitives.edgeFunction(x2, y2, x0, y0, mx, my) * invArea;
                        double w2 = 1.0 - w0 - w1;
                        final double dist;
                        final double hitX;
                        final double hitY;
                        if (w0 >= -MIN_AREA_EPSILON && w1 >= -MIN_AREA_EPSILON && w2 >= -MIN_AREA_EPSILON) {
                            w0 = McpMeshRasterizerPrimitives.clamp01(w0);
                            w1 = McpMeshRasterizerPrimitives.clamp01(w1);
                            w2 = McpMeshRasterizerPrimitives.clamp01(1.0 - w0 - w1);
                            dist = 0.0;
                            hitX = mx;
                            hitY = my;
                        } else if (radiusModel > 0.0) {
                            if (!findClosestPointOnTriangleWithin(
                                    mx, my, x0, y0, x1, y1, x2, y2, searchLimit, radiusModel, closestScratch)) {
                                continue;
                            }
                            dist = closestScratch.distance;
                            hitX = closestScratch.x;
                            hitY = closestScratch.y;
                            w0 = closestScratch.w0;
                            w1 = closestScratch.w1;
                            w2 = closestScratch.w2;
                        } else {
                            continue;
                        }

                        if (hasBest && dist > bestDist + MIN_EXTENT_EPSILON) {
                            continue;
                        }

                        final double u;
                        final double v;
                        if (i0 < uvCount && i1 < uvCount && i2 < uvCount) {
                            u = w0 * uvs[i0 * 2] + w1 * uvs[i1 * 2] + w2 * uvs[i2 * 2];
                            v = w0 * uvs[i0 * 2 + 1] + w1 * uvs[i1 * 2 + 1] + w2 * uvs[i2 * 2 + 1];
                        } else {
                            u = 0.0;
                            v = 0.0;
                        }
                        final boolean hasSampledAlpha;
                        final double sampledAlphaValue;
                        double effectiveAlpha;
                        if (mesh.pixels() != null && i0 < uvCount && i1 < uvCount && i2 < uvCount) {
                            mesh.pixels().uvToPixel(u, v, texCoord);
                            final int sampled =
                                    McpMeshRasterizerPrimitives.sampleBilinear(mesh.pixels(), texCoord[0], texCoord[1]);
                            final double alpha = ((sampled >>> ALPHA_SHIFT) & CHANNEL_MASK) / CHANNEL_SCALE;
                            hasSampledAlpha = true;
                            sampledAlphaValue = alpha;
                            effectiveAlpha = alpha * mesh.opacity();
                        } else {
                            hasSampledAlpha = false;
                            sampledAlphaValue = 0.0;
                            effectiveAlpha = mesh.opacity();
                        }
                        if (!mesh.maskIds().isEmpty()) {
                            final double maskCoverage;
                            if (hitX == mx && hitY == my) {
                                // Exact hit at the query point: the coverage only depends on the
                                // mask group, so several meshes sharing masks reuse one result.
                                final List<String> maskIds = mesh.maskIds();
                                Double rawCoverage = maskCoverageCache.get(maskIds);
                                if (rawCoverage == null) {
                                    rawCoverage = McpClippingMaskBuffer.evaluateModelPointRawCoverage(
                                            mx, my, maskIds, maskMeshesById, maskSpatialIndex, texCoord);
                                    maskCoverageCache.put(maskIds, rawCoverage);
                                }
                                maskCoverage = mesh.invertedMask()
                                        ? McpClippingMaskBuffer.invertCoverage(rawCoverage)
                                        : rawCoverage;
                            } else {
                                // Radius pick landed on another point: evaluate there, and never
                                // store it under the query point.
                                maskCoverage = McpClippingMaskBuffer.evaluateModelPointCoverage(
                                        hitX,
                                        hitY,
                                        mesh.maskIds(),
                                        mesh.invertedMask(),
                                        maskMeshesById,
                                        maskSpatialIndex,
                                        texCoord);
                            }
                            effectiveAlpha *= maskCoverage;
                        }
                        if (!includeTransparent && effectiveAlpha <= MIN_EXTENT_EPSILON) {
                            continue;
                        }
                        if (!hasBest
                                || dist < bestDist - MIN_EXTENT_EPSILON
                                || (Math.abs(dist - bestDist) <= MIN_EXTENT_EPSILON
                                        && effectiveAlpha > bestEffectiveAlpha)) {
                            hasBest = true;
                            bestTriIndex = t / 3;
                            bestI0 = i0;
                            bestI1 = i1;
                            bestI2 = i2;
                            bestW0 = w0;
                            bestW1 = w1;
                            bestW2 = w2;
                            bestHitX = hitX;
                            bestHitY = hitY;
                            bestDist = dist;
                            bestU = u;
                            bestV = v;
                            bestHasSampledAlpha = hasSampledAlpha;
                            bestSampledAlpha = sampledAlphaValue;
                            bestEffectiveAlpha = effectiveAlpha;
                            searchLimit = Math.min(radiusModel, bestDist + MIN_EXTENT_EPSILON);
                            if (bestDist == 0.0
                                    && (mesh.pixels() == null
                                            || bestEffectiveAlpha >= mesh.opacity() - MIN_AREA_EPSILON)) {
                                break;
                            }
                        }
                    }
                    if (hasBest) {
                        final Double distPx = transform != null ? bestDist * transform.scale() : null;
                        final List<ChainNode> deformerChain = resolveChain(
                                mesh.parentDeformerId(), deformerNodes, deformerParents, deformerChainCache);
                        final List<ChainNode> partChain =
                                resolveChain(mesh.parentPartId(), partNodes, partParents, partChainCache);
                        hits.add(new PickHit(
                                mesh.id(),
                                mesh.name(),
                                mesh.drawOrder(),
                                mesh.stableOrder(),
                                mesh.opacity(),
                                mesh.visibleInHierarchy(),
                                bestTriIndex,
                                bestI0,
                                bestI1,
                                bestI2,
                                bestW0,
                                bestW1,
                                bestW2,
                                bestHitX,
                                bestHitY,
                                bestDist,
                                distPx,
                                bestU,
                                bestV,
                                bestHasSampledAlpha ? bestSampledAlpha : null,
                                bestEffectiveAlpha,
                                mesh.parentDeformerId(),
                                deformerChain,
                                mesh.parentPartId(),
                                partChain));
                        if (bestDist <= MIN_EXTENT_EPSILON) {
                            exactHitCount++;
                            if (exactHitCount >= maxHitsPerPoint) {
                                break;
                            }
                        }
                    }
                }
            }

            hits.sort((a, b) -> {
                final boolean aExact = a.distanceModel() <= MIN_EXTENT_EPSILON;
                final boolean bExact = b.distanceModel() <= MIN_EXTENT_EPSILON;
                if (aExact != bExact) {
                    return aExact ? -1 : 1;
                }
                if (!aExact) {
                    final int byDist = Double.compare(a.distanceModel(), b.distanceModel());
                    if (byDist != 0) {
                        return byDist;
                    }
                }
                final int byDraw = Integer.compare(b.drawOrder(), a.drawOrder());
                if (byDraw != 0) {
                    return byDraw;
                }
                return Integer.compare(b.stableOrder(), a.stableOrder());
            });
            final List<PickHit> bounded =
                    hits.size() > maxHitsPerPoint ? List.copyOf(hits.subList(0, maxHitsPerPoint)) : List.copyOf(hits);
            results.add(new PickPointResult(query, modelPoint, bounded));
        }
        return List.copyOf(results);
    }

    private static final class ClosestTriangleScratch {
        double x;
        double y;
        double w0;
        double w1;
        double w2;
        double distance;
    }

    private static List<ChainNode> resolveChain(
            final String startId,
            final Map<String, ChainNode> nodes,
            final Map<String, String> parents,
            final Map<String, List<ChainNode>> cache) {
        if (startId == null) {
            return List.of();
        }
        final List<ChainNode> cached = cache.get(startId);
        if (cached != null) {
            return cached;
        }
        final List<ChainNode> chain = new ArrayList<>();
        final java.util.Set<String> visited = new java.util.HashSet<>();
        String current = startId;
        while (current != null && visited.add(current)) {
            final ChainNode node = nodes.get(current);
            if (node != null) {
                chain.add(node);
            } else {
                chain.add(new ChainNode(current, current, null));
            }
            current = parents.get(current);
        }
        final List<ChainNode> immutable = List.copyOf(chain);
        cache.put(startId, immutable);
        return immutable;
    }

    private static boolean findClosestPointOnTriangleWithin(
            final double px,
            final double py,
            final double ax,
            final double ay,
            final double bx,
            final double by,
            final double cx,
            final double cy,
            final double maxDist,
            final double radiusModel,
            final ClosestTriangleScratch out) {
        final double abx = bx - ax;
        final double aby = by - ay;
        final double abLenSq = abx * abx + aby * aby;
        final double t0 = abLenSq <= MIN_AREA_EPSILON
                ? 0.0
                : McpMeshRasterizerPrimitives.clamp01(((px - ax) * abx + (py - ay) * aby) / abLenSq);
        double bestX = ax + t0 * abx;
        double bestY = ay + t0 * aby;
        final double dx0 = px - bestX;
        final double dy0 = py - bestY;
        double bestDistSq = dx0 * dx0 + dy0 * dy0;
        double bestT = t0;
        int bestEdge = 0;

        final double bcx = cx - bx;
        final double bcy = cy - by;
        final double bcLenSq = bcx * bcx + bcy * bcy;
        final double t1 = bcLenSq <= MIN_AREA_EPSILON
                ? 0.0
                : McpMeshRasterizerPrimitives.clamp01(((px - bx) * bcx + (py - by) * bcy) / bcLenSq);
        final double x1 = bx + t1 * bcx;
        final double y1 = by + t1 * bcy;
        final double dx1 = px - x1;
        final double dy1 = py - y1;
        final double distSq1 = dx1 * dx1 + dy1 * dy1;
        if (distSq1 < bestDistSq) {
            bestX = x1;
            bestY = y1;
            bestDistSq = distSq1;
            bestT = t1;
            bestEdge = 1;
        }

        final double cax = ax - cx;
        final double cay = ay - cy;
        final double caLenSq = cax * cax + cay * cay;
        final double t2 = caLenSq <= MIN_AREA_EPSILON
                ? 0.0
                : McpMeshRasterizerPrimitives.clamp01(((px - cx) * cax + (py - cy) * cay) / caLenSq);
        final double x2 = cx + t2 * cax;
        final double y2 = cy + t2 * cay;
        final double dx2 = px - x2;
        final double dy2 = py - y2;
        final double distSq2 = dx2 * dx2 + dy2 * dy2;
        if (distSq2 < bestDistSq) {
            bestX = x2;
            bestY = y2;
            bestDistSq = distSq2;
            bestT = t2;
            bestEdge = 2;
        }

        final double maxDistSq = Math.nextUp(maxDist * maxDist);
        if (!(bestDistSq <= maxDistSq)) {
            return false;
        }
        final double dist = Math.sqrt(bestDistSq);
        if (!(dist <= radiusModel && dist <= maxDist)) {
            return false;
        }
        out.x = bestX;
        out.y = bestY;
        out.distance = dist;
        if (bestEdge == 0) {
            out.w0 = 1.0 - bestT;
            out.w1 = bestT;
            out.w2 = 0.0;
        } else if (bestEdge == 1) {
            out.w0 = 0.0;
            out.w1 = 1.0 - bestT;
            out.w2 = bestT;
        } else {
            out.w0 = bestT;
            out.w1 = 0.0;
            out.w2 = 1.0 - bestT;
        }
        return true;
    }

    /**
     * Resolves CPU triangle-vs-rectangle hit-picking with clipping-mask coverage modulation and
     * optional target ArtMesh filtering, returning ordered front-to-back ArtMesh hits.
     *
     * @param meshes evaluated ArtMesh snapshots
     * @param extraMaskMeshes hidden referenced mask meshes
     * @param targetArtMeshIds optional target ArtMesh ID filter
     * @param deformerNodes deformer metadata by ID
     * @param deformerParents deformer parent ID map
     * @param partNodes part metadata by ID
     * @param partParents part parent ID map
     * @param queryRects query rectangles in pixel or model space
     * @param transform optional pixel-to-model view transform
     * @param includeTransparent whether zero-alpha hits are included
     * @param maxHitsPerRect maximum hits returned per rectangle
     * @return ordered rectangle hit results
     */
    public static List<PickRectResult> pickRects(
            final List<PickMesh> meshes,
            final Map<String, PickMesh> extraMaskMeshes,
            final Set<String> targetArtMeshIds,
            final Map<String, ChainNode> deformerNodes,
            final Map<String, String> deformerParents,
            final Map<String, ChainNode> partNodes,
            final Map<String, String> partParents,
            final List<PickQueryRect> queryRects,
            final ViewTransform transform,
            final boolean includeTransparent,
            final int maxHitsPerRect) {
        if (queryRects == null || queryRects.isEmpty()) {
            return List.of();
        }
        final Map<String, PickMesh> maskMeshesById = new HashMap<>(meshes.size() + extraMaskMeshes.size());
        maskMeshesById.putAll(extraMaskMeshes);
        for (PickMesh mesh : meshes) {
            maskMeshesById.putIfAbsent(mesh.id(), mesh);
        }
        final boolean filterTargets = targetArtMeshIds != null && !targetArtMeshIds.isEmpty();
        final List<PickMesh> topToBottom = new ArrayList<>(meshes.size());
        for (PickMesh mesh : meshes) {
            if (!filterTargets || targetArtMeshIds.contains(mesh.id())) {
                topToBottom.add(mesh);
            }
        }
        topToBottom.sort(Comparator.comparingInt(PickMesh::drawOrder)
                .reversed()
                .thenComparing(Comparator.comparingInt(PickMesh::stableOrder).reversed()));

        final double[][] meshAabbs = new double[topToBottom.size()][];
        for (int i = 0; i < topToBottom.size(); i++) {
            final PickMesh mesh = topToBottom.get(i);
            final double[] precomputed = mesh.aabb();
            meshAabbs[i] = (precomputed != null && precomputed.length >= 4)
                    ? precomputed
                    : McpMeshRasterizerViewport.computePositionAabb(mesh.positions());
        }

        final Map<String, List<ChainNode>> deformerChainCache = new HashMap<>();
        final Map<String, List<ChainNode>> partChainCache = new HashMap<>();
        final List<PickRectResult> results = new ArrayList<>(queryRects.size());
        final double[] texCoord = new double[2];
        final RectTriHitScratch hitScratch = new RectTriHitScratch();
        final McpClippingMaskBuffer.MaskSpatialIndex maskSpatialIndex = new McpClippingMaskBuffer.MaskSpatialIndex();

        for (PickQueryRect query : queryRects) {
            final double rawMinX = transform != null ? transform.pixelToModelX(query.minX()) : query.minX();
            final double rawMaxX = transform != null ? transform.pixelToModelX(query.maxX()) : query.maxX();
            final double rawMinY = transform != null ? transform.pixelToModelY(query.minY()) : query.minY();
            final double rawMaxY = transform != null ? transform.pixelToModelY(query.maxY()) : query.maxY();
            final double rMinX = Math.min(rawMinX, rawMaxX);
            final double rMaxX = Math.max(rawMinX, rawMaxX);
            final double rMinY = Math.min(rawMinY, rawMaxY);
            final double rMaxY = Math.max(rawMinY, rawMaxY);
            final PickQueryRect modelRect = new PickQueryRect(rMinX, rMinY, rMaxX, rMaxY);
            final List<PickRectHit> hits = new ArrayList<>();

            if (maxHitsPerRect > 0) {
                for (int mIdx = 0; mIdx < topToBottom.size(); mIdx++) {
                    final double[] aabb = meshAabbs[mIdx];
                    if (aabb == null || aabb[2] < rMinX || aabb[0] > rMaxX || aabb[3] < rMinY || aabb[1] > rMaxY) {
                        continue;
                    }
                    final PickMesh mesh = topToBottom.get(mIdx);
                    final float[] pos = mesh.positions();
                    final float[] uvs = mesh.uvs();
                    final int[] indices = mesh.indices();
                    final int vertexCount = pos.length / 2;
                    final int uvCount = uvs.length / 2;
                    if (vertexCount < 3 || indices.length < 3) {
                        continue;
                    }

                    final double meshOpacity = mesh.opacity();
                    final boolean canPruneAtOpacityCeiling = meshOpacity >= 0.0;
                    int intersectingTriangles = 0;
                    boolean hasBest = false;
                    double bestSampleX = 0.0;
                    double bestSampleY = 0.0;
                    boolean bestHasSampledAlpha = false;
                    double bestSampledAlpha = 0.0;
                    double bestEffectiveAlpha = Double.NEGATIVE_INFINITY;

                    for (int t = 0; t + 2 < indices.length; t += 3) {
                        final int i0 = indices[t];
                        final int i1 = indices[t + 1];
                        final int i2 = indices[t + 2];
                        if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vertexCount || i1 >= vertexCount || i2 >= vertexCount) {
                            continue;
                        }
                        final double x0 = pos[i0 * 2];
                        final double y0 = pos[i0 * 2 + 1];
                        final double x1 = pos[i1 * 2];
                        final double y1 = pos[i1 * 2 + 1];
                        final double x2 = pos[i2 * 2];
                        final double y2 = pos[i2 * 2 + 1];

                        final double triMinX = Math.min(x0, Math.min(x1, x2));
                        final double triMaxX = Math.max(x0, Math.max(x1, x2));
                        final double triMinY = Math.min(y0, Math.min(y1, y2));
                        final double triMaxY = Math.max(y0, Math.max(y1, y2));
                        if (triMaxX < rMinX || triMinX > rMaxX || triMaxY < rMinY || triMinY > rMaxY) {
                            continue;
                        }

                        final double area = McpMeshRasterizerPrimitives.edgeFunction(x0, y0, x1, y1, x2, y2);
                        if (!Double.isFinite(area) || Math.abs(area) < MIN_AREA_EPSILON) {
                            continue;
                        }
                        // Level-1 upper-bound pruning: once bestEffectiveAlpha reaches mesh.opacity(),
                        // no later triangle can strictly exceed it; still test intersection to keep
                        // intersectingTriangles exact, but skip barycentric normalization, texture
                        // sampling, and clipping-mask evaluation.
                        final boolean atOpacityCeiling =
                                canPruneAtOpacityCeiling && hasBest && bestEffectiveAlpha >= meshOpacity;
                        if (!intersectTriangleWithRect(
                                x0,
                                y0,
                                x1,
                                y1,
                                x2,
                                y2,
                                area,
                                rMinX,
                                rMinY,
                                rMaxX,
                                rMaxY,
                                atOpacityCeiling ? null : hitScratch)) {
                            continue;
                        }
                        intersectingTriangles++;
                        if (atOpacityCeiling) {
                            continue;
                        }

                        final double u;
                        final double v;
                        if (i0 < uvCount && i1 < uvCount && i2 < uvCount) {
                            u = hitScratch.w0 * uvs[i0 * 2] + hitScratch.w1 * uvs[i1 * 2] + hitScratch.w2 * uvs[i2 * 2];
                            v = hitScratch.w0 * uvs[i0 * 2 + 1]
                                    + hitScratch.w1 * uvs[i1 * 2 + 1]
                                    + hitScratch.w2 * uvs[i2 * 2 + 1];
                        } else {
                            u = 0.0;
                            v = 0.0;
                        }
                        final boolean hasSampledAlpha;
                        final double sampledAlphaValue;
                        double effectiveAlpha;
                        if (mesh.pixels() != null && i0 < uvCount && i1 < uvCount && i2 < uvCount) {
                            mesh.pixels().uvToPixel(u, v, texCoord);
                            final int sampled =
                                    McpMeshRasterizerPrimitives.sampleBilinear(mesh.pixels(), texCoord[0], texCoord[1]);
                            final double alpha = ((sampled >>> ALPHA_SHIFT) & CHANNEL_MASK) / CHANNEL_SCALE;
                            hasSampledAlpha = true;
                            sampledAlphaValue = alpha;
                            effectiveAlpha = alpha * meshOpacity;
                        } else {
                            hasSampledAlpha = false;
                            sampledAlphaValue = 0.0;
                            effectiveAlpha = meshOpacity;
                        }
                        // Level-2 upper-bound pruning: mask coverage is in [0, 1], so a pre-mask
                        // effectiveAlpha <= bestEffectiveAlpha can never strictly beat bestEffectiveAlpha.
                        if (canPruneAtOpacityCeiling && hasBest && effectiveAlpha <= bestEffectiveAlpha) {
                            continue;
                        }
                        if (effectiveAlpha != 0.0 && !mesh.maskIds().isEmpty()) {
                            final double maskCoverage = McpClippingMaskBuffer.evaluateModelPointCoverage(
                                    hitScratch.x,
                                    hitScratch.y,
                                    mesh.maskIds(),
                                    mesh.invertedMask(),
                                    maskMeshesById,
                                    maskSpatialIndex,
                                    texCoord);
                            effectiveAlpha *= maskCoverage;
                        }
                        if (!hasBest || effectiveAlpha > bestEffectiveAlpha) {
                            hasBest = true;
                            bestSampleX = hitScratch.x;
                            bestSampleY = hitScratch.y;
                            bestHasSampledAlpha = hasSampledAlpha;
                            bestSampledAlpha = sampledAlphaValue;
                            bestEffectiveAlpha = effectiveAlpha;
                        }
                    }

                    if (intersectingTriangles > 0
                            && hasBest
                            && (includeTransparent || bestEffectiveAlpha > MIN_EXTENT_EPSILON)) {
                        final PickQueryRect boundsModel = new PickQueryRect(aabb[0], aabb[1], aabb[2], aabb[3]);
                        final PickQueryRect intersectionBounds = new PickQueryRect(
                                Math.max(aabb[0], rMinX),
                                Math.max(aabb[1], rMinY),
                                Math.min(aabb[2], rMaxX),
                                Math.min(aabb[3], rMaxY));
                        final List<ChainNode> deformerChain = resolveChain(
                                mesh.parentDeformerId(), deformerNodes, deformerParents, deformerChainCache);
                        final List<ChainNode> partChain =
                                resolveChain(mesh.parentPartId(), partNodes, partParents, partChainCache);
                        hits.add(new PickRectHit(
                                mesh.id(),
                                mesh.name(),
                                mesh.drawOrder(),
                                mesh.stableOrder(),
                                mesh.opacity(),
                                mesh.visibleInHierarchy(),
                                boundsModel,
                                intersectionBounds,
                                intersectingTriangles,
                                new PickQueryPoint(bestSampleX, bestSampleY),
                                bestHasSampledAlpha ? bestSampledAlpha : null,
                                bestEffectiveAlpha,
                                mesh.parentDeformerId(),
                                deformerChain,
                                mesh.parentPartId(),
                                partChain));
                        if (hits.size() >= maxHitsPerRect) {
                            break;
                        }
                    }
                }
            }

            results.add(new PickRectResult(query, modelRect, List.copyOf(hits)));
        }
        return List.copyOf(results);
    }

    private static final class RectTriHitScratch {
        double x;
        double y;
        double w0;
        double w1;
        double w2;
    }

    private static boolean intersectTriangleWithRect(
            final double x0,
            final double y0,
            final double x1,
            final double y1,
            final double x2,
            final double y2,
            final double area,
            final double rMinX,
            final double rMinY,
            final double rMaxX,
            final double rMaxY,
            final RectTriHitScratch out) {
        if (out == null) {
            // Boolean-only fast path (used when Level-1 opacity pruning only needs
            // intersectingTriangles): test cheap vertex containment before edge functions.
            if ((x0 >= rMinX && x0 <= rMaxX && y0 >= rMinY && y0 <= rMaxY)
                    || (x1 >= rMinX && x1 <= rMaxX && y1 >= rMinY && y1 <= rMaxY)
                    || (x2 >= rMinX && x2 <= rMaxX && y2 >= rMinY && y2 <= rMaxY)) {
                return true;
            }
            final double invArea = 1.0 / area;
            final double cx = 0.5 * (rMinX + rMaxX);
            final double cy = 0.5 * (rMinY + rMaxY);
            if (pointInTriangle(cx, cy, x0, y0, x1, y1, x2, y2, invArea, null)
                    || pointInTriangle(rMinX, rMinY, x0, y0, x1, y1, x2, y2, invArea, null)
                    || pointInTriangle(rMaxX, rMinY, x0, y0, x1, y1, x2, y2, invArea, null)
                    || pointInTriangle(rMaxX, rMaxY, x0, y0, x1, y1, x2, y2, invArea, null)
                    || pointInTriangle(rMinX, rMaxY, x0, y0, x1, y1, x2, y2, invArea, null)) {
                return true;
            }
            return clipSegmentToRect(x0, y0, x1, y1, rMinX, rMinY, rMaxX, rMaxY, null)
                    || clipSegmentToRect(x1, y1, x2, y2, rMinX, rMinY, rMaxX, rMaxY, null)
                    || clipSegmentToRect(x2, y2, x0, y0, rMinX, rMinY, rMaxX, rMaxY, null);
        }
        final double invArea = 1.0 / area;

        // 1. Prefer the rectangle center if it lies inside the triangle.
        final double cx = 0.5 * (rMinX + rMaxX);
        final double cy = 0.5 * (rMinY + rMaxY);
        if (pointInTriangle(cx, cy, x0, y0, x1, y1, x2, y2, invArea, out)) {
            return true;
        }

        // 2. Check if any rectangle corner lies inside the triangle.
        if (pointInTriangle(rMinX, rMinY, x0, y0, x1, y1, x2, y2, invArea, out)
                || pointInTriangle(rMaxX, rMinY, x0, y0, x1, y1, x2, y2, invArea, out)
                || pointInTriangle(rMaxX, rMaxY, x0, y0, x1, y1, x2, y2, invArea, out)
                || pointInTriangle(rMinX, rMaxY, x0, y0, x1, y1, x2, y2, invArea, out)) {
            return true;
        }

        // 3. Check if any triangle vertex lies inside the rectangle.
        if (x0 >= rMinX && x0 <= rMaxX && y0 >= rMinY && y0 <= rMaxY) {
            if (out != null) {
                out.x = x0;
                out.y = y0;
                out.w0 = 1.0;
                out.w1 = 0.0;
                out.w2 = 0.0;
            }
            return true;
        }
        if (x1 >= rMinX && x1 <= rMaxX && y1 >= rMinY && y1 <= rMaxY) {
            if (out != null) {
                out.x = x1;
                out.y = y1;
                out.w0 = 0.0;
                out.w1 = 1.0;
                out.w2 = 0.0;
            }
            return true;
        }
        if (x2 >= rMinX && x2 <= rMaxX && y2 >= rMinY && y2 <= rMaxY) {
            if (out != null) {
                out.x = x2;
                out.y = y2;
                out.w0 = 0.0;
                out.w1 = 0.0;
                out.w2 = 1.0;
            }
            return true;
        }

        // 4. Clip each triangle edge against the rectangle using Liang-Barsky.
        if (clipSegmentToRect(x0, y0, x1, y1, rMinX, rMinY, rMaxX, rMaxY, out)) {
            if (out != null) {
                computeClampedBarycentric(out.x, out.y, x0, y0, x1, y1, x2, y2, invArea, out);
            }
            return true;
        }
        if (clipSegmentToRect(x1, y1, x2, y2, rMinX, rMinY, rMaxX, rMaxY, out)) {
            if (out != null) {
                computeClampedBarycentric(out.x, out.y, x0, y0, x1, y1, x2, y2, invArea, out);
            }
            return true;
        }
        if (clipSegmentToRect(x2, y2, x0, y0, rMinX, rMinY, rMaxX, rMaxY, out)) {
            if (out != null) {
                computeClampedBarycentric(out.x, out.y, x0, y0, x1, y1, x2, y2, invArea, out);
            }
            return true;
        }
        return false;
    }

    private static boolean pointInTriangle(
            final double px,
            final double py,
            final double x0,
            final double y0,
            final double x1,
            final double y1,
            final double x2,
            final double y2,
            final double invArea,
            final RectTriHitScratch out) {
        final double w0 = McpMeshRasterizerPrimitives.edgeFunction(x1, y1, x2, y2, px, py) * invArea;
        final double w1 = McpMeshRasterizerPrimitives.edgeFunction(x2, y2, x0, y0, px, py) * invArea;
        final double w2 = 1.0 - w0 - w1;
        if (w0 >= -MIN_AREA_EPSILON && w1 >= -MIN_AREA_EPSILON && w2 >= -MIN_AREA_EPSILON) {
            if (out != null) {
                out.x = px;
                out.y = py;
                out.w0 = McpMeshRasterizerPrimitives.clamp01(w0);
                out.w1 = McpMeshRasterizerPrimitives.clamp01(w1);
                out.w2 = McpMeshRasterizerPrimitives.clamp01(1.0 - out.w0 - out.w1);
            }
            return true;
        }
        return false;
    }

    private static void computeClampedBarycentric(
            final double px,
            final double py,
            final double x0,
            final double y0,
            final double x1,
            final double y1,
            final double x2,
            final double y2,
            final double invArea,
            final RectTriHitScratch out) {
        final double w0 = McpMeshRasterizerPrimitives.clamp01(
                McpMeshRasterizerPrimitives.edgeFunction(x1, y1, x2, y2, px, py) * invArea);
        final double w1 = McpMeshRasterizerPrimitives.clamp01(
                McpMeshRasterizerPrimitives.edgeFunction(x2, y2, x0, y0, px, py) * invArea);
        final double w2 = McpMeshRasterizerPrimitives.clamp01(1.0 - w0 - w1);
        final double sum = w0 + w1 + w2;
        if (sum > MIN_AREA_EPSILON) {
            out.w0 = w0 / sum;
            out.w1 = w1 / sum;
            out.w2 = w2 / sum;
        } else {
            out.w0 = 1.0;
            out.w1 = 0.0;
            out.w2 = 0.0;
        }
    }

    private static boolean clipSegmentToRect(
            final double ax,
            final double ay,
            final double bx,
            final double by,
            final double rMinX,
            final double rMinY,
            final double rMaxX,
            final double rMaxY,
            final RectTriHitScratch out) {
        final double dx = bx - ax;
        final double dy = by - ay;
        double t0 = 0.0;
        double t1 = 1.0;

        if (Math.abs(dx) < 1.0e-12) {
            if (ax - rMinX < 0.0 || rMaxX - ax < 0.0) {
                return false;
            }
        } else {
            final double tLeft = (ax - rMinX) / (-dx);
            if (dx > 0.0) {
                if (tLeft > t1) {
                    return false;
                }
                if (tLeft > t0) {
                    t0 = tLeft;
                }
            } else {
                if (tLeft < t0) {
                    return false;
                }
                if (tLeft < t1) {
                    t1 = tLeft;
                }
            }
            final double tRight = (rMaxX - ax) / dx;
            if (dx < 0.0) {
                if (tRight > t1) {
                    return false;
                }
                if (tRight > t0) {
                    t0 = tRight;
                }
            } else {
                if (tRight < t0) {
                    return false;
                }
                if (tRight < t1) {
                    t1 = tRight;
                }
            }
        }

        if (Math.abs(dy) < 1.0e-12) {
            if (ay - rMinY < 0.0 || rMaxY - ay < 0.0) {
                return false;
            }
        } else {
            final double tBottom = (ay - rMinY) / (-dy);
            if (dy > 0.0) {
                if (tBottom > t1) {
                    return false;
                }
                if (tBottom > t0) {
                    t0 = tBottom;
                }
            } else {
                if (tBottom < t0) {
                    return false;
                }
                if (tBottom < t1) {
                    t1 = tBottom;
                }
            }
            final double tTop = (rMaxY - ay) / dy;
            if (dy < 0.0) {
                if (tTop > t1) {
                    return false;
                }
                if (tTop > t0) {
                    t0 = tTop;
                }
            } else {
                if (tTop < t0) {
                    return false;
                }
                if (tTop < t1) {
                    t1 = tTop;
                }
            }
        }

        if (t0 > t1) {
            return false;
        }
        if (out != null) {
            final double mid = 0.5 * (t0 + t1);
            out.x = ax + mid * dx;
            out.y = ay + mid * dy;
        }
        return true;
    }
}
