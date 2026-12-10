package dev.turboism.plugin.mcp;

import dev.turboism.sdk.cubism.textureatlas.*;
import dev.turboism.sdk.json.Json;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Pure bounded complete-atlas rectangle projection, validation and deterministic shelf planning. */
final class McpAtlasLayout {
    static final int MAX_ITEMS = 8192,
            MAX_PAGES = 32,
            MAX_DIMENSION = 16384,
            MAX_VERTICES = 262144,
            MAX_BYTES = 8 * 1024 * 1024;
    static final long MAX_PIXELS = (long) MAX_PAGES * MAX_DIMENSION * MAX_DIMENSION;

    static Map<String, Object> project(TextureAtlasLayoutSnapshot snapshot) {
        var c = snapshot.constraints();
        if (c.singlePageOptions() != null || c.allowRotation() || c.allowScaling()) {
            throw new UnsupportedOperationException();
        }
        if (c.pageWidth() > MAX_DIMENSION
                || c.pageHeight() > MAX_DIMENSION
                || c.maxPages() > MAX_PAGES
                || snapshot.items().size() > MAX_ITEMS) throw new Budget();
        var itemsById = new HashMap<String, TextureAtlasLayoutItem>();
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
            rows.add(Collections.unmodifiableMap(row));
        }
        var currentPlan = project(snapshot.currentPlan(), itemsById);
        var occupancy = computeOccupancy(snapshot.currentPlan(), itemsById);
        var result = new LinkedHashMap<String, Object>();
        result.put("documentId", McpDomainSupport.text(snapshot.documentId(), 4096));
        result.put("modelId", McpDomainSupport.text(snapshot.modelId(), 4096));
        result.put("atlasIdHash", McpWriteResults.digest(Map.of("nativeAtlasId", snapshot.atlasId())));
        result.put(
                "constraints",
                Map.of(
                        "pageWidth",
                        c.pageWidth(),
                        "pageHeight",
                        c.pageHeight(),
                        "edgeMargin",
                        c.edgeMargin(),
                        "itemPadding",
                        c.itemPadding(),
                        "maxPages",
                        c.maxPages()));
        result.put("items", List.copyOf(rows));
        result.put("currentPlan", currentPlan);
        result.put("pageMetrics", occupancy.get("pages"));
        result.put("occupancySummary", occupancy.get("summary"));
        var immutable = Collections.unmodifiableMap(result);
        budget(immutable);
        return immutable;
    }

    static Map<String, Object> project(TextureAtlasLayoutPlan plan) {
        return project(plan, Map.of());
    }

    static Map<String, Object> project(TextureAtlasLayoutPlan plan, Map<String, TextureAtlasLayoutItem> itemsById) {
        if (plan.pageCount() > MAX_PAGES
                || plan.placements().size() > MAX_ITEMS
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
                    double scale = Double.isFinite(p.scale()) && p.scale() > 0.0 ? p.scale() : 1.0;
                    int effW = Math.max(1, Math.min(MAX_DIMENSION, (int) Math.round(srcW * scale)));
                    int effH = Math.max(1, Math.min(MAX_DIMENSION, (int) Math.round(srcH * scale)));
                    int clampedX = Math.max(0, Math.min(MAX_DIMENSION, (int) Math.round(p.x())));
                    int clampedY = Math.max(0, Math.min(MAX_DIMENSION, (int) Math.round(p.y())));
                    var row = new LinkedHashMap<String, Object>();
                    row.put("textureId", McpDomainSupport.text(p.textureId(), 4096));
                    row.put("pageIndex", pageIndex);
                    row.put("x", clampedX);
                    row.put("y", clampedY);
                    row.put("width", effW);
                    row.put("height", effH);
                    row.put("rotated", Math.abs(p.angleDeg()) > 1e-6);
                    row.put("rotationDegrees", p.angleDeg());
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

    static TextureAtlasLayoutPlan parse(Object raw) {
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
        var placements = list(map.get("placements"), MAX_ITEMS).stream()
                .map(v -> {
                    var row = fields(v, "textureId", "pageIndex", "x", "y", "width", "height", "rotated");
                    if (!(row.get("rotated") instanceof Boolean rotation)) throw new IllegalArgumentException();
                    return new TextureAtlasPlacement(
                            McpDomainSupport.text(row.get("textureId"), 4096),
                            integer(row.get("pageIndex")),
                            integer(row.get("x")),
                            integer(row.get("y")),
                            integer(row.get("width")),
                            integer(row.get("height")),
                            rotation);
                })
                .toList();
        return new TextureAtlasLayoutPlan(
                integer(map.get("pageWidth")),
                integer(map.get("pageHeight")),
                integer(map.get("pageCount")),
                names,
                placements,
                1D,
                sizes);
    }

    static void validate(TextureAtlasLayoutSnapshot source, TextureAtlasLayoutPlan plan, long maxPixels) {
        project(source);
        project(plan);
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
        var items = new HashMap<String, TextureAtlasLayoutItem>();
        source.items().forEach(i -> items.put(i.textureId(), i));
        var seen = new HashSet<String>();
        var pages = new HashSet<Integer>();
        for (var placement : plan.placements()) {
            var item = items.get(placement.textureId());
            if (item == null
                    || !seen.add(placement.textureId())
                    || placement.rotated()
                    || placement.width() != item.width()
                    || placement.height() != item.height()) throw new IllegalArgumentException();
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
        budget(project(plan));
    }

    static TextureAtlasLayoutPlan edit(TextureAtlasLayoutSnapshot source, Map<String, Object> args, long maxPixels) {
        project(source);
        var current = source.currentPlan();
        var placementsById = new LinkedHashMap<String, TextureAtlasPlacement>();
        for (var placement : current.placements()) {
            placementsById.put(placement.textureId(), placement);
        }
        if (args.get("placementUpdates") instanceof List<?> updates) {
            for (Object rawUpdate : updates) {
                if (!(rawUpdate instanceof Map<?, ?> row)) throw new IllegalArgumentException();
                String textureId = McpDomainSupport.text(row.get("textureId"), 4096);
                var existing = placementsById.get(textureId);
                if (existing == null) throw new IllegalArgumentException();
                int pageIndex = row.containsKey("pageIndex") ? integer(row.get("pageIndex")) : existing.pageIndex();
                int x = row.containsKey("x") ? integer(row.get("x")) : existing.x();
                int y = row.containsKey("y") ? integer(row.get("y")) : existing.y();
                placementsById.put(
                        textureId,
                        new TextureAtlasPlacement(
                                textureId, pageIndex, x, y, existing.width(), existing.height(), false));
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
        var edited = new TextureAtlasLayoutPlan(
                maxWidth, maxHeight, pageCount, names, List.copyOf(placementsById.values()), 1D, sizes);
        validate(source, edited, maxPixels);
        return edited;
    }

    static TextureAtlasLayoutPlan normalizePlan(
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

    static TextureAtlasLayoutPlan shelf(TextureAtlasLayoutSnapshot source, long maxPixels) {
        return shelf(source, source.constraints(), maxPixels);
    }

    static TextureAtlasLayoutPlan shelf(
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

    static long pixels(TextureAtlasLayoutPlan plan) {
        long sum = 0;
        for (int i = 0; i < plan.pageCount(); i++)
            sum += (long) plan.pageSize(i).width() * plan.pageSize(i).height();
        return sum;
    }

    static int budget(Map<String, ?> value) {
        int size = Json.stringify(value).getBytes(StandardCharsets.UTF_8).length;
        if (size > MAX_BYTES) throw new Budget();
        return size;
    }

    static int integer(Object value) {
        if (!(value instanceof Number n)) throw new IllegalArgumentException();
        return new BigDecimal(n.toString()).intValueExact();
    }

    static Map<?, ?> fields(Object value, String... names) {
        if (!(value instanceof Map<?, ?> map) || !map.keySet().equals(Set.of(names)))
            throw new IllegalArgumentException();
        return map;
    }

    static List<?> list(Object value, int max) {
        if (!(value instanceof List<?> list) || list.size() > max) throw new IllegalArgumentException();
        return list;
    }

    static final class Budget extends RuntimeException {}

    static final class DoesNotFit extends RuntimeException {}
}
