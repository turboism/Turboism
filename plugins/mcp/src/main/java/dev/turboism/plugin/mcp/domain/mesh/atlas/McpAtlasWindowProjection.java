package dev.turboism.plugin.mcp.domain.mesh.atlas;

import static dev.turboism.plugin.mcp.domain.mesh.atlas.McpAtlasDomain.*;

import dev.turboism.plugin.mcp.geometry.quality.McpAtlasLayout;
import dev.turboism.plugin.mcp.geometry.quality.McpTexelDensityProjection;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpToolArgParsers;
import dev.turboism.sdk.cubism.textureatlas.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;

/** Atlas editor window projection and parsing helpers extracted from {@link McpAtlasDomain}. */
public final class McpAtlasWindowProjection {
    private McpAtlasWindowProjection() {}

    static String applyAlgorithmSelection(TextureAtlasLayoutAlgorithmRegistry registry, Map<String, Object> args) {
        if (!registry.isAvailable()) return "UNAVAILABLE";
        Object rawId = args.get("algorithmId");
        String algorithmId = rawId == null ? null : McpDomainSupport.text(rawId, 128);
        boolean parallel = Boolean.TRUE.equals(args.get("parallel"));
        if (algorithmId != null && !TextureAtlasLayoutSelection.NATIVE_ALGORITHM_ID.equals(algorithmId)) {
            if (registry.find(algorithmId).isEmpty()) return "NOT_FOUND";
        }
        registry.select(new TextureAtlasLayoutSelection(algorithmId, parallel));
        return null;
    }

    static int resolveTargetPageIndex(TextureAtlasEditorSession editor, Map<String, Object> args) {
        return resolveTargetPageIndex(editor.pages(), args);
    }

    static int resolveTargetPageIndex(List<TextureAtlasEditorPage> pages, Map<String, Object> args) {
        if (args.get("pageIndex") != null) {
            int index = McpAtlasLayout.integer(args.get("pageIndex"));
            return index >= 0 && index < pages.size() ? index : -1;
        }
        if (args.get("pageName") != null) {
            String targetName = McpDomainSupport.text(args.get("pageName"), 256);
            for (var page : pages) {
                if (targetName.equals(page.name())) return page.pageIndex();
            }
            return -1;
        }
        throw new IllegalArgumentException("page operation requires pageIndex or pageName");
    }

    static List<TextureAtlasItemTransform> parseItemTransforms(Object rawPlacements) {
        var list = McpAtlasLayout.list(rawPlacements, McpAtlasLayout.MAX_ITEMS);
        if (list.isEmpty()) throw new IllegalArgumentException("placements must not be empty");
        var result = new ArrayList<TextureAtlasItemTransform>(list.size());
        for (Object entry : list) {
            if (!(entry instanceof Map<?, ?> row)) throw new IllegalArgumentException();
            String textureId = McpDomainSupport.text(row.get("textureId"), 4096);
            Integer pageIndex = row.get("pageIndex") == null ? null : McpAtlasLayout.integer(row.get("pageIndex"));
            Double x = McpToolArgParsers.optionalNullableDouble(row, "x");
            Double y = McpToolArgParsers.optionalNullableDouble(row, "y");
            Double rotationDegrees = McpToolArgParsers.optionalNullableDouble(row, "rotationDegrees");
            Double scale = McpToolArgParsers.optionalNullableDouble(row, "scale");
            result.add(new TextureAtlasItemTransform(textureId, pageIndex, x, y, rotationDegrees, scale));
        }
        return List.copyOf(result);
    }

    static Map<String, Object> windowSnapshot(
            final McpAtlasDomain self,
            String action,
            TextureAtlasLayoutAlgorithmRegistry registry,
            boolean includeItems,
            Integer filterPageIndex,
            Integer updatedCount,
            boolean includeTexelDensity,
            McpTexelDensityProjection.ReferenceOption densityRef) {
        var editor = self.cubism.textureAtlasEditorSession();
        boolean editorAvailable = editor.isAvailable();
        boolean windowOpen = editorAvailable && editor.isWindowOpen();
        Map<String, Object> summary = editorAvailable
                ? editor.summary().map(McpAtlasWindowProjection::projectSummary).orElse(null)
                : null;
        Map<String, Object> selectedTexture = editorAvailable
                ? editor.selectedTexture()
                        .map(McpAtlasWindowProjection::projectSummary)
                        .orElse(null)
                : null;
        List<TextureAtlasEditorPage> livePages = windowOpen ? editor.pages() : List.of();
        int activePageIndex = windowOpen ? editor.selectedPageIndex() : -1;
        var densitySummary = includeTexelDensity
                ? McpTexelDensityProjection.analyzeActiveModelSafe(self.cubism, livePages, densityRef)
                : null;
        var densityByImage = McpTexelDensityProjection.byModelImage(densitySummary);
        var projectedPages = new ArrayList<Map<String, Object>>(livePages.size());
        long totalTextureArea = 0L;
        int totalImages = 0;
        long totalUnscaledArea = 0L;
        double totalScaledArea = 0.0;
        List<Map<String, Object>> projectedItems = includeItems ? new ArrayList<>() : null;
        for (var page : livePages) {
            double ratio = page.occupancyRatio();
            double unscaledRatio = page.unscaledOccupancyRatio();
            var pageMap = new LinkedHashMap<String, Object>();
            pageMap.put("pageIndex", page.pageIndex());
            pageMap.put("name", page.name());
            pageMap.put("width", page.width());
            pageMap.put("height", page.height());
            pageMap.put("area", page.area());
            pageMap.put("selected", page.selected());
            pageMap.put("modelImageCount", page.items().size());
            pageMap.put("unscaledModelImageAreaSum", page.unscaledModelImageAreaSum());
            pageMap.put("scaledModelImageAreaSum", page.scaledModelImageAreaSum());
            pageMap.put("occupancyRatio", ratio);
            pageMap.put("occupancyPercent", ratio * 100.0);
            pageMap.put("unscaledOccupancyRatio", unscaledRatio);
            pageMap.put("unscaledOccupancyPercent", unscaledRatio * 100.0);
            projectedPages.add(Collections.unmodifiableMap(pageMap));
            totalTextureArea += page.area();
            totalImages += page.items().size();
            totalUnscaledArea += page.unscaledModelImageAreaSum();
            totalScaledArea += page.scaledModelImageAreaSum();
            if (includeItems && (filterPageIndex == null || filterPageIndex == page.pageIndex())) {
                for (var item : page.items()) {
                    projectedItems.add(projectEditorItem(item, densityByImage.get(item.textureId())));
                }
            }
        }
        Map<String, Object> occupancySummary = null;
        if (!livePages.isEmpty()) {
            double overallRatio = totalTextureArea > 0L ? totalScaledArea / (double) totalTextureArea : 0.0;
            double overallUnscaledRatio =
                    totalTextureArea > 0L ? (double) totalUnscaledArea / (double) totalTextureArea : 0.0;
            var occ = new LinkedHashMap<String, Object>();
            occ.put("pageCount", livePages.size());
            occ.put("totalTextureArea", totalTextureArea);
            occ.put("totalModelImageCount", totalImages);
            occ.put("totalUnscaledModelImageArea", totalUnscaledArea);
            occ.put("totalScaledModelImageArea", totalScaledArea);
            occ.put("overallOccupancyRatio", overallRatio);
            occ.put("overallOccupancyPercent", overallRatio * 100.0);
            occ.put("overallUnscaledOccupancyRatio", overallUnscaledRatio);
            occ.put("overallUnscaledOccupancyPercent", overallUnscaledRatio * 100.0);
            occupancySummary = Collections.unmodifiableMap(occ);
        }
        boolean registryAvailable = registry.isAvailable();
        var selection = registryAvailable ? registry.selection() : TextureAtlasLayoutSelection.nativeDefault();
        var algorithms = new ArrayList<Map<String, Object>>();
        algorithms.add(Map.of(
                "id", TextureAtlasLayoutSelection.NATIVE_ALGORITHM_ID,
                "displayName", NATIVE_DISPLAY_NAME,
                "isNative", true,
                "supportsParallel", false,
                "supportsPolygonOptions", false,
                "supportsCompleteAtlas", false));
        if (registryAvailable) {
            for (var algorithm : registry.algorithms()) {
                algorithms.add(Map.of(
                        "id", algorithm.id(),
                        "displayName", algorithm.displayName(),
                        "isNative", algorithm.isNative(),
                        "supportsParallel", algorithm.supportsParallel(),
                        "supportsPolygonOptions", algorithm.supportsPolygonOptions(),
                        "supportsCompleteAtlas",
                                !algorithm.isNative()
                                        && algorithm.planner() != null
                                        && algorithm.planner().supportsCompleteAtlas()));
            }
        }
        var selectionMap = new LinkedHashMap<String, Object>();
        selectionMap.put("algorithmId", selection.algorithmId());
        selectionMap.put("isNative", selection.isNative());
        selectionMap.put("parallel", selection.parallel());
        var out = new LinkedHashMap<String, Object>();
        out.put("ok", true);
        out.put("action", action);
        out.put("editorSessionAvailable", editorAvailable);
        out.put("windowOpen", windowOpen);
        out.put("summary", summary);
        out.put("selectedTexture", selectedTexture);
        out.put("activePageIndex", activePageIndex);
        out.put("pages", List.copyOf(projectedPages));
        out.put("occupancySummary", occupancySummary);
        out.put("items", projectedItems == null ? null : List.copyOf(projectedItems));
        out.put("updatedCount", updatedCount);
        out.put("algorithmRegistryAvailable", registryAvailable);
        out.put("selection", Collections.unmodifiableMap(selectionMap));
        out.put("algorithms", List.copyOf(algorithms));
        if (includeTexelDensity) {
            out.put("texelDensitySummary", McpTexelDensityProjection.summaryToMap(densitySummary));
        }
        return Collections.unmodifiableMap(out);
    }

    static Map<String, Object> projectEditorItem(
            TextureAtlasEditorItem item, McpTexelDensityProjection.ModelImageDensity density) {
        var row = new LinkedHashMap<String, Object>();
        row.put("textureId", item.textureId());
        row.put("name", item.name());
        row.put("pageIndex", item.pageIndex());
        row.put("sourceWidth", item.sourceWidth());
        row.put("sourceHeight", item.sourceHeight());
        row.put("sourceArea", item.sourceArea());
        row.put("x", item.x());
        row.put("y", item.y());
        row.put("rotationDegrees", item.rotationDegrees());
        row.put("scale", item.scale());
        row.put("scaledArea", item.scaledArea());
        row.put(
                "bounds",
                Map.of(
                        "minX", item.boundsMinX(),
                        "minY", item.boundsMinY(),
                        "width", item.boundsWidth(),
                        "height", item.boundsHeight()));
        if (density != null) {
            row.put("texelsPerCanvasUnit", density.texelsPerCanvasUnit());
            row.put("heat", density.heat());
            row.put("densityStatus", density.densityStatus().name());
        }
        return Collections.unmodifiableMap(row);
    }

    static Map<String, Object> projectSummary(TextureAtlasSummary summary) {
        var buckets = summary.sizeDistribution().stream()
                .map(bucket -> Map.<String, Object>of(
                        "width", bucket.width(),
                        "height", bucket.height(),
                        "count", bucket.count()))
                .toList();
        return Map.of(
                "modelImageCount", summary.imageCount(),
                "atlasCount", summary.pageCount(),
                "sizeDistribution", buckets);
    }
}
