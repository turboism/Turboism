package dev.turboism.plugin.mcp.geometry.quality;

import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpWriteResults;
import dev.turboism.sdk.cubism.textureatlas.*;
import dev.turboism.sdk.json.Json;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Pure bounded complete-atlas rectangle projection, validation and deterministic shelf planning. */
public final class McpAtlasLayout {
    /** Cross-package constant or field for max bytes. */
    public static final int MAX_ITEMS = 8192,
            MAX_PAGES = 32,
            MAX_DIMENSION = 16384,
            MAX_VERTICES = 262144,
            MAX_BYTES = 8 * 1024 * 1024;
    /** Cross-package constant or field for max pixels. */
    public static final long MAX_PIXELS = (long) MAX_PAGES * MAX_DIMENSION * MAX_DIMENSION;

    /**
     * Handles project.
     *
     * @param snapshot the snapshot
     * @return the result
     */
    public static Map<String, Object> project(TextureAtlasLayoutSnapshot snapshot) {
        return project(snapshot, null);
    }

    /**
     * Projects a complete-atlas layout snapshot, optionally attaching texel density metrics.
     *
     * @param snapshot the snapshot
     * @param densitySummary optional texel density summary
     * @return the projected wire map
     */
    public static Map<String, Object> project(TextureAtlasLayoutSnapshot snapshot, TexelDensitySummary densitySummary) {
        var c = snapshot.constraints();
        if (c.singlePageOptions() != null) {
            throw new UnsupportedOperationException();
        }
        if (c.pageWidth() > MAX_DIMENSION
                || c.pageHeight() > MAX_DIMENSION
                || c.maxPages() > MAX_PAGES
                || snapshot.items().size() > MAX_ITEMS) throw new Budget();
        var itemsById = new HashMap<String, TextureAtlasLayoutItem>();
        var densityByImage = McpTexelDensityProjection.byModelImage(densitySummary);
        var rows = new ArrayList<Map<String, Object>>();
        int vertices = 0;
        for (var item : snapshot.items()) {
            McpDomainSupport.text(item.textureId(), 4096);
            if (item.width() > MAX_DIMENSION || item.height() > MAX_DIMENSION) throw new Budget();
            itemsById.put(item.textureId(), item);
            var row = new LinkedHashMap<String, Object>();
            row.put("textureId", item.textureId());
            row.put("width", item.width());
            row.put("height", item.height());
            row.put("area", (long) item.width() * (long) item.height());
            String outlineHash = null;
            int count = 0;
            if (item.outline() != null) {
                var rings = new ArrayList<Object>();
                for (var ring : item.outline().rings()) {
                    count = Math.addExact(count, ring.length);
                    vertices = Math.addExact(vertices, ring.length);
                    if (vertices > MAX_VERTICES) throw new Budget();
                    rings.add(Arrays.stream(ring)
                            .map(point -> List.of(point[0], point[1]))
                            .toList());
                }
                outlineHash = McpWriteResults.digest(rings);
            }
            row.put("outlineHash", outlineHash);
            row.put("outlineVertexCount", count);
            var itemDensity = densityByImage.get(item.textureId());
            if (itemDensity != null) {
                row.put("texelsPerCanvasUnit", itemDensity.texelsPerCanvasUnit());
                row.put("heat", itemDensity.heat());
                row.put("densityStatus", itemDensity.densityStatus().name());
            }
            rows.add(Collections.unmodifiableMap(row));
        }
        var currentPlan = project(snapshot.currentPlan(), itemsById);
        var occupancy = computeOccupancy(snapshot.currentPlan(), itemsById);
        var result = new LinkedHashMap<String, Object>();
        result.put("documentId", McpDomainSupport.text(snapshot.documentId(), 4096));
        result.put("modelId", McpDomainSupport.text(snapshot.modelId(), 4096));
        result.put("atlasIdHash", McpWriteResults.digest(Map.of("nativeAtlasId", snapshot.atlasId())));
        var constraintsMap = new LinkedHashMap<String, Object>();
        constraintsMap.put("pageWidth", c.pageWidth());
        constraintsMap.put("pageHeight", c.pageHeight());
        constraintsMap.put("edgeMargin", c.edgeMargin());
        constraintsMap.put("itemPadding", c.itemPadding());
        constraintsMap.put("maxPages", c.maxPages());
        constraintsMap.put("allowRotation", c.allowRotation());
        constraintsMap.put("allowScaling", c.allowScaling());
        result.put("constraints", Collections.unmodifiableMap(constraintsMap));
        result.put("items", List.copyOf(rows));
        result.put("currentPlan", currentPlan);
        result.put("pageMetrics", occupancy.get("pages"));
        result.put("occupancySummary", occupancy.get("summary"));
        if (densitySummary != null) {
            result.put("texelDensitySummary", McpTexelDensityProjection.summaryToMap(densitySummary));
        }
        var immutable = Collections.unmodifiableMap(result);
        budget(immutable);
        return immutable;
    }

    /**
     * Handles project.
     *
     * @param plan the plan
     * @return the result
     */
    public static Map<String, Object> project(TextureAtlasLayoutPlan plan) {
        return project(plan, Map.of());
    }

    /**
     * Handles project.
     *
     * @param plan the plan
     * @param itemsById the items by id
     * @return the result
     */
    public static Map<String, Object> project(
            TextureAtlasLayoutPlan plan, Map<String, TextureAtlasLayoutItem> itemsById) {
        int totalPlacements = plan.polygonPages().isEmpty()
                ? plan.placements().size()
                : plan.polygonPages().stream()
                        .mapToInt(p -> p.placements().size())
                        .sum();
        if (plan.pageCount() > MAX_PAGES
                || totalPlacements > MAX_ITEMS
                || plan.pageWidth() > MAX_DIMENSION
                || plan.pageHeight() > MAX_DIMENSION) throw new Budget();
        if (plan.scale() != 1D && plan.polygonPages().isEmpty()) throw new UnsupportedOperationException();
        plan.pageNames().forEach(n -> McpDomainSupport.text(n, 128));
        final List<Map<String, Object>> placements;
        if (!plan.polygonPages().isEmpty()) {
            var polyPlacements = new ArrayList<Map<String, Object>>();
            for (int pageIndex = 0; pageIndex < plan.polygonPages().size(); pageIndex++) {
                var page = plan.polygonPages().get(pageIndex);
                for (var p : page.placements()) {
                    var item = itemsById.get(p.textureId());
                    int srcW = item != null ? item.width() : 1;
                    int srcH = item != null ? item.height() : 1;
                    double scale = normalizeDouble(Double.isFinite(p.scale()) && p.scale() > 0.0 ? p.scale() : 1.0);
                    double angleDeg = normalizeDouble(p.angleDeg());
                    double xVal = normalizeDouble(p.x());
                    double yVal = normalizeDouble(p.y());
                    int effW = Math.max(1, Math.min(MAX_DIMENSION, (int) Math.round(srcW * scale)));
                    int effH = Math.max(1, Math.min(MAX_DIMENSION, (int) Math.round(srcH * scale)));
                    var row = new LinkedHashMap<String, Object>();
                    row.put("textureId", McpDomainSupport.text(p.textureId(), 4096));
                    row.put("pageIndex", pageIndex);
                    row.put("x", xVal);
                    row.put("y", yVal);
                    row.put("width", effW);
                    row.put("height", effH);
                    row.put("rotated", Math.abs(angleDeg) > 1e-6);
                    row.put("rotationDegrees", angleDeg);
                    row.put("scale", scale);
                    polyPlacements.add(Collections.unmodifiableMap(row));
                }
            }
            polyPlacements.sort(Comparator.comparing(m -> (String) m.get("textureId")));
            placements = List.copyOf(polyPlacements);
        } else {
            placements = plan.placements().stream()
                    .sorted(Comparator.comparing(TextureAtlasPlacement::textureId))
                    .map(p -> Map.<String, Object>of(
                            "textureId",
                            McpDomainSupport.text(p.textureId(), 4096),
                            "pageIndex",
                            p.pageIndex(),
                            "x",
                            p.x(),
                            "y",
                            p.y(),
                            "width",
                            p.width(),
                            "height",
                            p.height(),
                            "rotated",
                            p.rotated()))
                    .toList();
        }
        return Map.of(
                "pageWidth",
                plan.pageWidth(),
                "pageHeight",
                plan.pageHeight(),
                "pageCount",
                plan.pageCount(),
                "pageNames",
                plan.pageNames(),
                "pageSizes",
                java.util.stream.IntStream.range(0, plan.pageCount())
                        .mapToObj(i -> Map.of(
                                "width",
                                plan.pageSize(i).width(),
                                "height",
                                plan.pageSize(i).height()))
                        .toList(),
                "placements",
                placements,
                "scale",
                1);
    }

    /**
     * Handles items by id.
     *
     * @param snapshot the snapshot
     * @return the result
     */
    public static Map<String, TextureAtlasLayoutItem> itemsById(TextureAtlasLayoutSnapshot snapshot) {
        var map = new HashMap<String, TextureAtlasLayoutItem>();
        for (var item : snapshot.items()) {
            map.put(item.textureId(), item);
        }
        return map;
    }

    /**
     * Handles placement count.
     *
     * @param plan the plan
     * @return the result
     */
    public static int placementCount(TextureAtlasLayoutPlan plan) {
        if (!plan.polygonPages().isEmpty()) {
            return plan.polygonPages().stream()
                    .mapToInt(p -> p.placements().size())
                    .sum();
        }
        return plan.placements().size();
    }

    private static double normalizeDouble(double value) {
        if (!Double.isFinite(value)) return 0.0;
        double rounded = Math.rint(value * 1_000_000.0) / 1_000_000.0;
        return rounded == 0.0 ? 0.0 : rounded;
    }

    private static Map<String, Object> computeOccupancy(
            TextureAtlasLayoutPlan plan, Map<String, TextureAtlasLayoutItem> itemsById) {
        int pageCount = plan.pageCount();
        int[] counts = new int[pageCount];
        long[] unscaledSums = new long[pageCount];
        double[] scaledSums = new double[pageCount];
        if (!plan.polygonPages().isEmpty()) {
            for (int pageIndex = 0;
                    pageIndex < Math.min(pageCount, plan.polygonPages().size());
                    pageIndex++) {
                for (var p : plan.polygonPages().get(pageIndex).placements()) {
                    var item = itemsById.get(p.textureId());
                    long srcArea = item != null ? (long) item.width() * (long) item.height() : 0L;
                    double scale = Double.isFinite(p.scale()) && p.scale() > 0.0 ? p.scale() : 1.0;
                    counts[pageIndex]++;
                    unscaledSums[pageIndex] += srcArea;
                    scaledSums[pageIndex] += (double) srcArea * scale * scale;
                }
            }
        } else {
            for (var p : plan.placements()) {
                if (p.pageIndex() < 0 || p.pageIndex() >= pageCount) continue;
                var item = itemsById.get(p.textureId());
                long srcArea =
                        item != null ? (long) item.width() * (long) item.height() : (long) p.width() * p.height();
                long placedArea = (long) p.width() * (long) p.height();
                counts[p.pageIndex()]++;
                unscaledSums[p.pageIndex()] += srcArea;
                scaledSums[p.pageIndex()] += (double) placedArea;
            }
        }
        var pages = new ArrayList<Map<String, Object>>(pageCount);
        long totalArea = 0L;
        int totalImages = 0;
        long totalUnscaled = 0L;
        double totalScaled = 0.0;
        for (int i = 0; i < pageCount; i++) {
            var size = plan.pageSize(i);
            long pageArea = (long) size.width() * (long) size.height();
            double ratio = pageArea > 0L ? scaledSums[i] / (double) pageArea : 0.0;
            double unscaledRatio = pageArea > 0L ? (double) unscaledSums[i] / (double) pageArea : 0.0;
            String name = i < plan.pageNames().size() ? plan.pageNames().get(i) : "Atlas " + i;
            var row = new LinkedHashMap<String, Object>();
            row.put("pageIndex", i);
            row.put("name", name);
            row.put("width", size.width());
            row.put("height", size.height());
            row.put("area", pageArea);
            row.put("modelImageCount", counts[i]);
            row.put("unscaledModelImageAreaSum", unscaledSums[i]);
            row.put("scaledModelImageAreaSum", scaledSums[i]);
            row.put("occupancyRatio", ratio);
            row.put("occupancyPercent", ratio * 100.0);
            row.put("unscaledOccupancyRatio", unscaledRatio);
            row.put("unscaledOccupancyPercent", unscaledRatio * 100.0);
            pages.add(Collections.unmodifiableMap(row));
            totalArea += pageArea;
            totalImages += counts[i];
            totalUnscaled += unscaledSums[i];
            totalScaled += scaledSums[i];
        }
        double overallRatio = totalArea > 0L ? totalScaled / (double) totalArea : 0.0;
        double overallUnscaledRatio = totalArea > 0L ? (double) totalUnscaled / (double) totalArea : 0.0;
        var summary = new LinkedHashMap<String, Object>();
        summary.put("pageCount", pageCount);
        summary.put("totalTextureArea", totalArea);
        summary.put("totalModelImageCount", totalImages);
        summary.put("totalUnscaledModelImageArea", totalUnscaled);
        summary.put("totalScaledModelImageArea", totalScaled);
        summary.put("overallOccupancyRatio", overallRatio);
        summary.put("overallOccupancyPercent", overallRatio * 100.0);
        summary.put("overallUnscaledOccupancyRatio", overallUnscaledRatio);
        summary.put("overallUnscaledOccupancyPercent", overallUnscaledRatio * 100.0);
        return Map.of("pages", List.copyOf(pages), "summary", Collections.unmodifiableMap(summary));
    }

    /**
     * Handles parse.
     *
     * @param raw the raw
     * @return the result
     */
    public static TextureAtlasLayoutPlan parse(Object raw) {
        var map = fields(raw, "pageWidth", "pageHeight", "pageCount", "pageNames", "pageSizes", "placements", "scale");
        if (!(map.get("scale") instanceof Number n) || new BigDecimal(n.toString()).compareTo(BigDecimal.ONE) != 0)
            throw new IllegalArgumentException();
        var names = list(map.get("pageNames"), MAX_PAGES).stream()
                .map(v -> McpDomainSupport.text(v, 128))
                .toList();
        var sizes = list(map.get("pageSizes"), MAX_PAGES).stream()
                .map(v -> {
                    var row = fields(v, "width", "height");
                    return new TextureAtlasPageSize(integer(row.get("width")), integer(row.get("height")));
                })
                .toList();
        int pageWidth = integer(map.get("pageWidth"));
        int pageHeight = integer(map.get("pageHeight"));
        int pageCount = integer(map.get("pageCount"));
        var rawPlacements = list(map.get("placements"), MAX_ITEMS);
        var requiredKeys = Set.of("textureId", "pageIndex", "x", "y", "width", "height", "rotated");
        var allowedKeys =
                Set.of("textureId", "pageIndex", "x", "y", "width", "height", "rotated", "rotationDegrees", "scale");
        boolean polygonMode = false;
        record ParsedRow(
                String textureId,
                int pageIndex,
                Object rawX,
                Object rawY,
                int width,
                int height,
                boolean rotated,
                Double rotationDegrees,
                Double scale) {}
        var parsedRows = new ArrayList<ParsedRow>(rawPlacements.size());
        for (Object v : rawPlacements) {
            if (!(v instanceof Map<?, ?> row)
                    || !row.keySet().containsAll(requiredKeys)
                    || !allowedKeys.containsAll(row.keySet())) {
                throw new IllegalArgumentException();
            }
            if (!(row.get("rotated") instanceof Boolean rotation)) throw new IllegalArgumentException();
            Double rotDeg = row.get("rotationDegrees") == null ? null : finiteDouble(row.get("rotationDegrees"));
            Double itemScale = row.get("scale") == null ? null : positiveFiniteDouble(row.get("scale"));
            String texId = McpDomainSupport.text(row.get("textureId"), 4096);
            int pIdx = integer(row.get("pageIndex"));
            int w = integer(row.get("width"));
            int h = integer(row.get("height"));
            Object rx = row.get("x");
            Object ry = row.get("y");
            if (!(rx instanceof Number) || !(ry instanceof Number)) throw new IllegalArgumentException();
            if (rotDeg != null || itemScale != null || !isExactInt(rx) || !isExactInt(ry)) {
                polygonMode = true;
            }
            parsedRows.add(new ParsedRow(texId, pIdx, rx, ry, w, h, rotation, rotDeg, itemScale));
        }
        if (polygonMode) {
            if (sizes.size() != pageCount) throw new IllegalArgumentException();
            var perPage = new ArrayList<List<TextureAtlasPolygonPlacement>>(pageCount);
            for (int i = 0; i < pageCount; i++) perPage.add(new ArrayList<>());
            for (var r : parsedRows) {
                if (r.pageIndex() < 0 || r.pageIndex() >= pageCount) throw new IllegalArgumentException();
                double angle = r.rotationDegrees() != null ? r.rotationDegrees() : (r.rotated() ? 90.0 : 0.0);
                double sc = r.scale() != null ? r.scale() : 1.0;
                perPage.get(r.pageIndex())
                        .add(new TextureAtlasPolygonPlacement(
                                r.textureId(), finiteDouble(r.rawX()), finiteDouble(r.rawY()), angle, sc));
            }
            var polygonPages = new ArrayList<TextureAtlasPolygonPlan>(pageCount);
            for (int i = 0; i < pageCount; i++) {
                var size = sizes.get(i);
                polygonPages.add(new TextureAtlasPolygonPlan(
                        size.width(),
                        size.height(),
                        1D,
                        perPage.get(i),
                        List.of(),
                        TextureAtlasLayoutBackend.DALSOO_POLYGON,
                        Map.of()));
            }
            return new TextureAtlasLayoutPlan(
                    pageWidth, pageHeight, pageCount, names, List.of(), 1D, sizes, polygonPages);
        }
        var placements = parsedRows.stream()
                .map(r -> new TextureAtlasPlacement(
                        r.textureId(),
                        r.pageIndex(),
                        integer(r.rawX()),
                        integer(r.rawY()),
                        r.width(),
                        r.height(),
                        r.rotated()))
                .toList();
        return new TextureAtlasLayoutPlan(pageWidth, pageHeight, pageCount, names, placements, 1D, sizes);
    }

    /**
     * Handles validate.
     *
     * @param source the source
     * @param plan the plan
     * @param maxPixels the max pixels
     */
    public static void validate(TextureAtlasLayoutSnapshot source, TextureAtlasLayoutPlan plan, long maxPixels) {
        project(source);
        var items = itemsById(source);
        project(plan, items);
        var c = source.constraints();
        if (plan.pageCount() > c.maxPages()
                || plan.pageNames().size() != plan.pageCount()
                || plan.pageSizes().size() != plan.pageCount()) throw new IllegalArgumentException();
        long pixels = 0;
        int maxWidth = 0, maxHeight = 0;
        for (var size : plan.pageSizes()) {
            if (size.width() > MAX_DIMENSION || size.height() > MAX_DIMENSION) throw new Budget();
            pixels += (long) size.width() * size.height();
            maxWidth = Math.max(maxWidth, size.width());
            maxHeight = Math.max(maxHeight, size.height());
        }
        if (maxWidth != plan.pageWidth() || maxHeight != plan.pageHeight()) throw new IllegalArgumentException();
        if (maxPixels < 1 || maxPixels > MAX_PIXELS || pixels > maxPixels) throw new Budget();
        if (!plan.polygonPages().isEmpty()) {
            validatePolygonPlan(c, items, plan);
            budget(project(plan, items));
            return;
        }
        var seen = new HashSet<String>();
        var pages = new HashSet<Integer>();
        for (var placement : plan.placements()) {
            var item = items.get(placement.textureId());
            if (item == null || !seen.add(placement.textureId())) throw new IllegalArgumentException();
            if (placement.rotated() && !c.allowRotation()) throw new IllegalArgumentException();
            int expectedW = placement.rotated() ? item.height() : item.width();
            int expectedH = placement.rotated() ? item.width() : item.height();
            if (placement.width() != expectedW || placement.height() != expectedH) throw new IllegalArgumentException();
            var page = plan.pageSize(placement.pageIndex());
            if (placement.x() < c.edgeMargin()
                    || placement.y() < c.edgeMargin()
                    || (long) placement.x() + placement.width() + c.edgeMargin() > page.width()
                    || (long) placement.y() + placement.height() + c.edgeMargin() > page.height())
                throw new IllegalArgumentException();
            pages.add(placement.pageIndex());
        }
        if (!seen.equals(items.keySet())
                || (!items.isEmpty() && pages.size() != plan.pageCount())
                || (items.isEmpty() && plan.pageCount() != 1)) throw new IllegalArgumentException();
        for (int i = 0; i < plan.placements().size(); i++)
            for (int j = i + 1; j < plan.placements().size(); j++) {
                var a = plan.placements().get(i);
                var b = plan.placements().get(j);
                long gap = c.itemPadding();
                if (a.pageIndex() == b.pageIndex()
                        && (long) a.x() < (long) b.x() + b.width() + gap
                        && (long) b.x() < (long) a.x() + a.width() + gap
                        && (long) a.y() < (long) b.y() + b.height() + gap
                        && (long) b.y() < (long) a.y() + a.height() + gap) throw new IllegalArgumentException();
            }
        budget(project(plan, items));
    }

    private static void validatePolygonPlan(
            TextureAtlasLayoutConstraints c, Map<String, TextureAtlasLayoutItem> items, TextureAtlasLayoutPlan plan) {
        var seen = new HashSet<String>();
        var pages = new HashSet<Integer>();
        for (int pageIndex = 0; pageIndex < plan.polygonPages().size(); pageIndex++) {
            var polyPage = plan.polygonPages().get(pageIndex);
            var pageSize = plan.pageSize(pageIndex);
            for (var p : polyPage.placements()) {
                var item = items.get(p.textureId());
                if (item == null || !seen.add(p.textureId())) throw new IllegalArgumentException();
                if (!c.allowRotation() && Math.abs(p.angleDeg()) > 1e-6) throw new IllegalArgumentException();
                if (!c.allowScaling() && Math.abs(p.scale() - 1.0) > 1e-9) throw new IllegalArgumentException();
                if (!Double.isFinite(p.x())
                        || !Double.isFinite(p.y())
                        || !Double.isFinite(p.angleDeg())
                        || !Double.isFinite(p.scale())
                        || p.scale() <= 0D) throw new IllegalArgumentException();
                validatePolygonBounds(item, p, pageSize, c.edgeMargin());
                pages.add(pageIndex);
            }
        }
        if (!seen.equals(items.keySet())
                || (!items.isEmpty() && pages.size() != plan.pageCount())
                || (items.isEmpty() && plan.pageCount() != 1)) throw new IllegalArgumentException();
    }

    private static void validatePolygonBounds(
            TextureAtlasLayoutItem item,
            TextureAtlasPolygonPlacement p,
            TextureAtlasPageSize pageSize,
            int edgeMargin) {
        var at = new java.awt.geom.AffineTransform();
        at.translate(p.x(), p.y());
        at.rotate(Math.toRadians(p.angleDeg()));
        at.scale(p.scale(), p.scale());
        double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY;
        double[] pt = new double[2];
        double[] dst = new double[2];
        if (item.outline() != null && !item.outline().rings().isEmpty()) {
            for (double[][] ring : item.outline().rings()) {
                for (double[] v : ring) {
                    pt[0] = v[0];
                    pt[1] = v[1];
                    at.transform(pt, 0, dst, 0, 1);
                    minX = Math.min(minX, dst[0]);
                    maxX = Math.max(maxX, dst[0]);
                    minY = Math.min(minY, dst[1]);
                    maxY = Math.max(maxY, dst[1]);
                }
            }
        } else {
            double[] corners = {0, 0, item.width(), 0, item.width(), item.height(), 0, item.height()};
            double[] out = new double[8];
            at.transform(corners, 0, out, 0, 4);
            for (int i = 0; i < 8; i += 2) {
                minX = Math.min(minX, out[i]);
                maxX = Math.max(maxX, out[i]);
                minY = Math.min(minY, out[i + 1]);
                maxY = Math.max(maxY, out[i + 1]);
            }
        }
        double eps = 1e-4;
        if (minX < edgeMargin - eps
                || minY < edgeMargin - eps
                || maxX > pageSize.width() - edgeMargin + eps
                || maxY > pageSize.height() - edgeMargin + eps) {
            throw new IllegalArgumentException();
        }
    }

    /**
     * Handles edit.
     *
     * @param source the source
     * @param args the args
     * @param maxPixels the max pixels
     * @return the result
     */
    public static TextureAtlasLayoutPlan edit(
            TextureAtlasLayoutSnapshot source, Map<String, Object> args, long maxPixels) {
        project(source);
        var itemsById = itemsById(source);
        var current = source.currentPlan();
        record EditablePlacement(
                String textureId,
                int pageIndex,
                double x,
                double y,
                int width,
                int height,
                boolean rotated,
                double rotationDegrees,
                double scale,
                boolean polygon) {}
        var placementsById = new LinkedHashMap<String, EditablePlacement>();
        boolean polygonMode = !current.polygonPages().isEmpty();
        if (polygonMode) {
            for (int pageIndex = 0; pageIndex < current.polygonPages().size(); pageIndex++) {
                for (var p : current.polygonPages().get(pageIndex).placements()) {
                    var item = itemsById.get(p.textureId());
                    int w = item != null ? item.width() : 1;
                    int h = item != null ? item.height() : 1;
                    placementsById.put(
                            p.textureId(),
                            new EditablePlacement(
                                    p.textureId(),
                                    pageIndex,
                                    p.x(),
                                    p.y(),
                                    w,
                                    h,
                                    Math.abs(p.angleDeg()) > 1e-6,
                                    p.angleDeg(),
                                    p.scale(),
                                    true));
                }
            }
        } else {
            for (var placement : current.placements()) {
                placementsById.put(
                        placement.textureId(),
                        new EditablePlacement(
                                placement.textureId(),
                                placement.pageIndex(),
                                placement.x(),
                                placement.y(),
                                placement.width(),
                                placement.height(),
                                placement.rotated(),
                                placement.rotated() ? 90.0 : 0.0,
                                1.0,
                                false));
            }
        }
        if (args.get("placementUpdates") instanceof List<?> updates) {
            for (Object rawUpdate : updates) {
                if (!(rawUpdate instanceof Map<?, ?> row)) throw new IllegalArgumentException();
                String textureId = McpDomainSupport.text(row.get("textureId"), 4096);
                var existing = placementsById.get(textureId);
                var item = itemsById.get(textureId);
                if (existing == null && item == null) throw new IllegalArgumentException();
                int pageIndex = row.containsKey("pageIndex")
                        ? integer(row.get("pageIndex"))
                        : (existing != null ? existing.pageIndex() : 0);
                boolean hasRotDeg = row.containsKey("rotationDegrees") && row.get("rotationDegrees") != null;
                boolean hasScale = row.containsKey("scale") && row.get("scale") != null;
                boolean nonIntXY = (row.containsKey("x") && !isExactInt(row.get("x")))
                        || (row.containsKey("y") && !isExactInt(row.get("y")));
                double x = row.containsKey("x") ? finiteDouble(row.get("x")) : (existing != null ? existing.x() : 0.0);
                double y = row.containsKey("y") ? finiteDouble(row.get("y")) : (existing != null ? existing.y() : 0.0);
                boolean rotated = row.containsKey("rotated")
                        ? (row.get("rotated") instanceof Boolean b ? b : throwInvalid())
                        : (existing != null && existing.rotated());
                double rotDeg = hasRotDeg
                        ? finiteDouble(row.get("rotationDegrees"))
                        : (row.containsKey("rotated")
                                ? (rotated ? 90.0 : 0.0)
                                : (existing != null ? existing.rotationDegrees() : 0.0));
                double sc =
                        hasScale ? positiveFiniteDouble(row.get("scale")) : (existing != null ? existing.scale() : 1.0);
                boolean isPoly = (existing != null && existing.polygon()) || hasRotDeg || hasScale || nonIntXY;
                if (isPoly) polygonMode = true;
                int baseW = item != null ? item.width() : existing.width();
                int baseH = item != null ? item.height() : existing.height();
                int w = rotated && !isPoly ? baseH : baseW;
                int h = rotated && !isPoly ? baseW : baseH;
                placementsById.put(
                        textureId,
                        new EditablePlacement(
                                textureId,
                                pageIndex,
                                x,
                                y,
                                w,
                                h,
                                rotated || Math.abs(rotDeg) > 1e-6,
                                rotDeg,
                                sc,
                                isPoly));
            }
        }
        List<TextureAtlasPageSize> sizes;
        if (args.get("pageSizes") instanceof List<?> rawSizes) {
            sizes = rawSizes.stream()
                    .map(v -> {
                        var row = fields(v, "width", "height");
                        return new TextureAtlasPageSize(integer(row.get("width")), integer(row.get("height")));
                    })
                    .toList();
        } else {
            sizes = java.util.stream.IntStream.range(0, current.pageCount())
                    .mapToObj(current::pageSize)
                    .toList();
        }
        int pageCount = sizes.size();
        List<String> names;
        if (args.get("pageNames") instanceof List<?> rawNames) {
            names = rawNames.stream().map(v -> McpDomainSupport.text(v, 128)).toList();
        } else if (current.pageNames().size() == pageCount) {
            names = current.pageNames();
        } else {
            names = java.util.stream.IntStream.range(0, pageCount)
                    .mapToObj(i -> "MCP Atlas " + (i + 1))
                    .toList();
        }
        int maxWidth =
                sizes.stream().mapToInt(TextureAtlasPageSize::width).max().orElse(current.pageWidth());
        int maxHeight =
                sizes.stream().mapToInt(TextureAtlasPageSize::height).max().orElse(current.pageHeight());
        final TextureAtlasLayoutPlan edited;
        if (polygonMode) {
            var perPage = new ArrayList<List<TextureAtlasPolygonPlacement>>(pageCount);
            for (int i = 0; i < pageCount; i++) perPage.add(new ArrayList<>());
            for (var p : placementsById.values()) {
                if (p.pageIndex() < 0 || p.pageIndex() >= pageCount) throw new IllegalArgumentException();
                perPage.get(p.pageIndex())
                        .add(new TextureAtlasPolygonPlacement(
                                p.textureId(), p.x(), p.y(), p.rotationDegrees(), p.scale()));
            }
            var polygonPages = new ArrayList<TextureAtlasPolygonPlan>(pageCount);
            for (int i = 0; i < pageCount; i++) {
                var size = sizes.get(i);
                polygonPages.add(new TextureAtlasPolygonPlan(
                        size.width(),
                        size.height(),
                        1D,
                        perPage.get(i),
                        List.of(),
                        TextureAtlasLayoutBackend.DALSOO_POLYGON,
                        Map.of()));
            }
            edited = new TextureAtlasLayoutPlan(
                    maxWidth, maxHeight, pageCount, names, List.of(), 1D, sizes, polygonPages);
        } else {
            var rectPlacements = placementsById.values().stream()
                    .map(p -> new TextureAtlasPlacement(
                            p.textureId(),
                            p.pageIndex(),
                            (int) Math.round(p.x()),
                            (int) Math.round(p.y()),
                            p.width(),
                            p.height(),
                            p.rotated()))
                    .toList();
            edited = new TextureAtlasLayoutPlan(maxWidth, maxHeight, pageCount, names, rectPlacements, 1D, sizes);
        }
        validate(source, edited, maxPixels);
        return edited;
    }

    private static boolean throwInvalid() {
        throw new IllegalArgumentException();
    }

    private static boolean isExactInt(Object value) {
        if (!(value instanceof Number n)) return false;
        try {
            new BigDecimal(n.toString()).intValueExact();
            return true;
        } catch (NumberFormatException | ArithmeticException ex) {
            return false;
        }
    }

    private static double finiteDouble(Object value) {
        if (!(value instanceof Number n)) throw new IllegalArgumentException();
        double d = n.doubleValue();
        if (!Double.isFinite(d)) throw new IllegalArgumentException();
        return d;
    }

    private static double positiveFiniteDouble(Object value) {
        double d = finiteDouble(value);
        if (d <= 0D) throw new IllegalArgumentException();
        return d;
    }

    /**
     * Handles normalize plan.
     *
     * @param plan the plan
     * @param source the source
     * @param maxPixels the max pixels
     * @return the result
     */
    public static TextureAtlasLayoutPlan normalizePlan(
            TextureAtlasLayoutPlan plan, TextureAtlasLayoutSnapshot source, long maxPixels) {
        if (plan == null) throw new DoesNotFit();
        int count = plan.pageCount();
        var names = plan.pageNames().isEmpty()
                ? java.util.stream.IntStream.range(0, count)
                        .mapToObj(i -> "MCP Atlas " + (i + 1))
                        .toList()
                : plan.pageNames();
        var sizes = plan.pageSizes().isEmpty()
                ? Collections.nCopies(count, new TextureAtlasPageSize(plan.pageWidth(), plan.pageHeight()))
                : plan.pageSizes();
        int maxWidth =
                sizes.stream().mapToInt(TextureAtlasPageSize::width).max().orElse(plan.pageWidth());
        int maxHeight =
                sizes.stream().mapToInt(TextureAtlasPageSize::height).max().orElse(plan.pageHeight());
        var normalized = new TextureAtlasLayoutPlan(
                maxWidth, maxHeight, count, names, plan.placements(), plan.scale(), sizes, plan.polygonPages());
        validate(source, normalized, maxPixels);
        return normalized;
    }

    /**
     * Handles shelf.
     *
     * @param source the source
     * @param maxPixels the max pixels
     * @return the result
     */
    public static TextureAtlasLayoutPlan shelf(TextureAtlasLayoutSnapshot source, long maxPixels) {
        return shelf(source, source.constraints(), maxPixels);
    }

    /**
     * Handles shelf.
     *
     * @param source the source
     * @param c the c
     * @param maxPixels the max pixels
     * @return the result
     */
    public static TextureAtlasLayoutPlan shelf(
            TextureAtlasLayoutSnapshot source, TextureAtlasLayoutConstraints c, long maxPixels) {
        project(source);
        var items = new ArrayList<>(source.items());
        items.sort(Comparator.comparingInt(TextureAtlasLayoutItem::height)
                .reversed()
                .thenComparing(
                        Comparator.comparingInt(TextureAtlasLayoutItem::width).reversed())
                .thenComparing(TextureAtlasLayoutItem::textureId));
        var placements = new ArrayList<TextureAtlasPlacement>();
        int page = 0;
        long x = c.edgeMargin(), y = c.edgeMargin(), rowHeight = 0;
        for (var item : items) {
            if ((long) item.width() + 2L * c.edgeMargin() > c.pageWidth()
                    || (long) item.height() + 2L * c.edgeMargin() > c.pageHeight()) throw new DoesNotFit();
            if (x + item.width() + c.edgeMargin() > c.pageWidth()) {
                x = c.edgeMargin();
                y += rowHeight + c.itemPadding();
                rowHeight = 0;
            }
            if (y + item.height() + c.edgeMargin() > c.pageHeight()) {
                page++;
                x = c.edgeMargin();
                y = c.edgeMargin();
                rowHeight = 0;
            }
            if (page >= c.maxPages() || page >= MAX_PAGES) throw new DoesNotFit();
            placements.add(new TextureAtlasPlacement(
                    item.textureId(), page, (int) x, (int) y, item.width(), item.height(), false));
            x += item.width() + (long) c.itemPadding();
            rowHeight = Math.max(rowHeight, item.height());
        }
        int count = page + 1;
        var names = java.util.stream.IntStream.range(0, count)
                .mapToObj(i -> "MCP Atlas " + (i + 1))
                .toList();
        var sizes = Collections.nCopies(count, new TextureAtlasPageSize(c.pageWidth(), c.pageHeight()));
        var result = new TextureAtlasLayoutPlan(c.pageWidth(), c.pageHeight(), count, names, placements, 1D, sizes);
        validate(source, result, maxPixels);
        return result;
    }

    /**
     * Handles pixels.
     *
     * @param plan the plan
     * @return the result
     */
    public static long pixels(TextureAtlasLayoutPlan plan) {
        long sum = 0;
        for (int i = 0; i < plan.pageCount(); i++)
            sum += (long) plan.pageSize(i).width() * plan.pageSize(i).height();
        return sum;
    }

    /**
     * Handles budget.
     *
     * @param value the value
     * @return the result
     */
    public static int budget(Map<String, ?> value) {
        int size = Json.stringify(value).getBytes(StandardCharsets.UTF_8).length;
        if (size > MAX_BYTES) throw new Budget();
        return size;
    }

    /**
     * Handles integer.
     *
     * @param value the value
     * @return the result
     */
    public static int integer(Object value) {
        if (!(value instanceof Number n)) throw new IllegalArgumentException();
        return new BigDecimal(n.toString()).intValueExact();
    }

    static Map<?, ?> fields(Object value, String... names) {
        if (!(value instanceof Map<?, ?> map) || !map.keySet().equals(Set.of(names)))
            throw new IllegalArgumentException();
        return map;
    }

    /**
     * Handles list.
     *
     * @param value the value
     * @param max the max
     * @return the result
     */
    public static List<?> list(Object value, int max) {
        if (!(value instanceof List<?> list) || list.size() > max) throw new IllegalArgumentException();
        return list;
    }

    /** Cross-package type {@code Budget}. */
    public static final class Budget extends RuntimeException {}

    /** Cross-package type {@code DoesNotFit}. */
    public static final class DoesNotFit extends RuntimeException {}
}
