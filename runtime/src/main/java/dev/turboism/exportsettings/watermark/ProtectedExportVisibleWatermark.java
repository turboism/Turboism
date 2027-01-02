package dev.turboism.exportsettings.watermark;

import dev.turboism.exportsettings.moc3.Moc3Binary;
import dev.turboism.exportsettings.moc3.Moc3UvMaskUtils;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Renders visible gap-adaptive watermark text exclusively inside empty texture-atlas regions
 * outside every ArtMesh UV triangle and its bilinear/mipmap safety margin.
 *
 * <p>Uses an exact Euclidean distance transform to enforce a hard zero-bleed boundary around all
 * ArtMesh UV footprints and opaque pixels, then fills open areas from largest to smallest font
 * tiers in both horizontal and vertical orientations.</p>
 */
final class ProtectedExportVisibleWatermark {

    /** Default visible texture watermark text template. */
    static final String DEFAULT_TEXT = "PROTECTED - %time%";

    /** Default visible watermark hex color (high-contrast crimson red). */
    static final String DEFAULT_COLOR_HEX = "#E02424";

    /** Default visible watermark opacity percentage. */
    static final int DEFAULT_OPACITY_PERCENT = 85;

    /** Minimum allowed opacity percentage. */
    static final int MIN_OPACITY_PERCENT = 1;

    /** Maximum allowed opacity percentage. */
    static final int MAX_OPACITY_PERCENT = 100;

    /** Minimum Euclidean pixel clearance kept around every ArtMesh triangle and opaque pixel. */
    static final int SAFE_MARGIN_PX = 10;

    private static final int SAFE_MARGIN_SQ = SAFE_MARGIN_PX * SAFE_MARGIN_PX;
    private static final int ATLAS_BORDER_MARGIN_PX = 4;
    private static final int COARSE_CELL_PX = 4;
    private static final int MIN_READABLE_FONT_PX = 10;
    private static final int MAX_LARGE_FONT_PX = 96;
    private static final int MIN_LARGE_FONT_PX = 36;
    private static final int MAX_MEDIUM_LARGE_FONT_PX = 60;
    private static final int MIN_MEDIUM_LARGE_FONT_PX = 24;
    private static final int MAX_MEDIUM_FONT_PX = 38;
    private static final int MIN_MEDIUM_FONT_PX = 16;
    private static final int MAX_SMALL_FONT_PX = 24;
    private static final int MIN_SMALL_FONT_PX = 12;
    private static final int DIVISOR_LARGE = 28;
    private static final int DIVISOR_MEDIUM_LARGE = 48;
    private static final int DIVISOR_MEDIUM = 80;
    private static final int DIVISOR_SMALL = 130;
    private static final int MIN_PAD_X_PX = 8;
    private static final int MIN_PAD_Y_PX = 6;
    private static final int PAD_X_FONT_DIVISOR = 2;
    private static final int PAD_Y_FONT_DIVISOR = 3;
    private static final int STAMP_PADDING_PX = 2;
    private static final int ALPHA_SHIFT = 24;
    private static final int RED_SHIFT = 16;
    private static final int GREEN_SHIFT = 8;
    private static final int BYTE_MASK = 0xFF;
    private static final int RGB_MASK = 0x00FFFFFF;
    private static final int MAX_CHANNEL_VALUE = 255;
    private static final int HEX_COLOR_DIGITS = 6;
    private static final int HEX_RADIX = 16;
    private static final int DEFAULT_RGB = 0xE02424;
    private static final int OPAQUE_WHITE_RGB = 0xFFFFFF;
    private static final int PLACEMENT_CAP_PER_PAGE = 4_000;
    private static final long WORKSPACE_FIXED_OVERHEAD_BYTES = 64L * 1024L;
    private static final int DEFAULT_UNLOADED_DIMENSION = 2048;
    private static final long DEFAULT_UNLOADED_PAGE_BYTES =
            estimateWorkspaceBytes(DEFAULT_UNLOADED_DIMENSION, DEFAULT_UNLOADED_DIMENSION);
    private static final String HASH_PREFIX = "#";
    private static final List<String> CJK_FALLBACK_FONTS = List.of(
            "Microsoft YaHei",
            "Microsoft YaHei UI",
            "PingFang SC",
            "Noto Sans CJK SC",
            "Yu Gothic UI",
            "Malgun Gothic",
            Font.DIALOG);

    private ProtectedExportVisibleWatermark() {}

    /** Summary of one visible texture-gutter watermarking pass across staged atlas pages. */
    record ApplyResult(int pagesWatermarked, int totalPlacements, int pagesSkipped) {}

    /**
     * Stamps visible text into unused gutter regions of every texture page referenced by
     * {@code texturePaths} while keeping all ArtMesh UV footprints and safety margins untouched.
     */
    static ApplyResult apply(
            final Moc3Binary moc,
            final List<Path> texturePaths,
            final String text,
            final String hexColor,
            final int opacityPercent)
            throws IOException {
        Objects.requireNonNull(moc, "moc");
        Objects.requireNonNull(texturePaths, "texturePaths");
        final String cleanText = text == null ? "" : text.strip();
        if (cleanText.isEmpty() || texturePaths.isEmpty()) {
            return new ApplyResult(0, 0, texturePaths.size());
        }
        final List<ProtectedExportTexturePage> pages = new ArrayList<>(texturePaths.size());
        for (Path texturePath : texturePaths) {
            pages.add(ProtectedExportTexturePage.fromDisk(texturePath));
        }
        final ApplyResult result = applyToPages(moc, pages, cleanText, hexColor, opacityPercent);
        ProtectedExportTextureEncoder.writeDirtyPages(pages);
        return result;
    }

    /**
     * Stamps visible text in place into unused gutter regions of each in-memory texture page
     * without reading or writing PNGs on disk, marking modified pages dirty for deferred encoding.
     */
    static ApplyResult applyToPages(
            final Moc3Binary moc,
            final List<ProtectedExportTexturePage> texturePages,
            final String text,
            final String hexColor,
            final int opacityPercent)
            throws IOException {
        return applyToPages(
                moc,
                texturePages,
                text,
                hexColor,
                opacityPercent,
                ProtectedExportPageExecutor.defaultBudget(),
                ProtectedExportPageExecutor.defaultWorkerCount());
    }

    /** Test seam accepting explicit byte budget and worker concurrency bounds. */
    static ApplyResult applyToPages(
            final Moc3Binary moc,
            final List<ProtectedExportTexturePage> texturePages,
            final String text,
            final String hexColor,
            final int opacityPercent,
            final ProtectedExportPageExecutor.PageByteBudget budget,
            final int maxWorkers)
            throws IOException {
        Objects.requireNonNull(moc, "moc");
        Objects.requireNonNull(texturePages, "texturePages");
        Objects.requireNonNull(budget, "budget");
        final String cleanText = text == null ? "" : text.strip();
        if (cleanText.isEmpty() || texturePages.isEmpty()) {
            return new ApplyResult(0, 0, texturePages.size());
        }

        final int rgb = parseHexRgb(hexColor, DEFAULT_RGB);
        final int clampedOpacity = Math.max(MIN_OPACITY_PERCENT, Math.min(MAX_OPACITY_PERCENT, opacityPercent));
        final int targetAlpha = Math.round(clampedOpacity * (float) MAX_CHANNEL_VALUE / MAX_OPACITY_PERCENT);

        final int meshCount = moc.artMeshCount();
        final int[] textureNos =
                meshCount > 0 ? moc.readIntSection(Moc3Binary.SEC_ART_MESHES_TEXTURE_NOS, meshCount) : new int[0];
        final int[] uvBegins =
                meshCount > 0 ? moc.readIntSection(Moc3Binary.SEC_ART_MESHES_UV_BEGIN_INDICES, meshCount) : new int[0];
        final int[] idxBegins = meshCount > 0
                ? moc.readIntSection(Moc3Binary.SEC_ART_MESHES_POS_INDEX_BEGIN_INDICES, meshCount)
                : new int[0];
        final int[] idxCounts =
                meshCount > 0 ? moc.readIntSection(Moc3Binary.SEC_ART_MESHES_POS_INDEX_COUNTS, meshCount) : new int[0];
        final float[] uvs = meshCount > 0 ? moc.readFloatSection(Moc3Binary.SEC_UVS, moc.uvFloatCount()) : new float[0];
        final int[] indices = meshCount > 0
                ? moc.readUnsignedShortSection(Moc3Binary.SEC_VERTEX_INDICES, moc.vertexIndexCount())
                : new int[0];

        final Map<Integer, List<Integer>> meshesByPage = new HashMap<>();
        for (int m = 0; m < meshCount; m++) {
            final int page = textureNos[m];
            if (page >= 0 && page < texturePages.size()) {
                meshesByPage.computeIfAbsent(page, ignored -> new ArrayList<>()).add(m);
            }
        }

        final StampCache stampCache = new StampCache(cleanText);
        final List<Integer> placementsPerPage = ProtectedExportPageExecutor.executePages(
                texturePages.size(),
                page -> estimatePageWorkingSetBytes(texturePages.get(page)),
                PageWorkspace::new,
                (page, workspace) -> {
                    final ProtectedExportTexturePage texPage = texturePages.get(page);
                    if (texPage == null || !texPage.ensureLoaded()) {
                        return 0;
                    }
                    final int placements = applyToPagePixels(
                            texPage.argb(),
                            texPage.width(),
                            texPage.height(),
                            meshesByPage.getOrDefault(page, List.of()),
                            uvBegins,
                            idxBegins,
                            idxCounts,
                            uvs,
                            indices,
                            cleanText,
                            rgb,
                            targetAlpha,
                            workspace,
                            stampCache);
                    if (Thread.currentThread().isInterrupted()) {
                        throw new InterruptedIOException("Visible watermarking cancelled on page " + page);
                    }
                    return placements;
                },
                budget,
                maxWorkers);

        int pagesWatermarked = 0;
        int totalPlacements = 0;
        int pagesSkipped = 0;

        for (int page = 0; page < placementsPerPage.size(); page++) {
            final int placements = placementsPerPage.get(page);
            if (placements <= 0) {
                pagesSkipped++;
                continue;
            }
            texturePages.get(page).markDirty();
            pagesWatermarked++;
            totalPlacements += placements;
        }
        return new ApplyResult(pagesWatermarked, totalPlacements, pagesSkipped);
    }

    private static long estimatePageWorkingSetBytes(final ProtectedExportTexturePage texPage) {
        if (texPage == null) {
            return 0L;
        }
        if (texPage.isLoaded()) {
            return estimateWorkspaceBytes(texPage.width(), texPage.height());
        }
        return DEFAULT_UNLOADED_PAGE_BYTES;
    }

    private static long estimateWorkspaceBytes(final int width, final int height) {
        if (width <= 0 || height <= 0) {
            return 0L;
        }
        final long pixels = (long) width * height;
        final long coarseW = (width + COARSE_CELL_PX - 1L) / COARSE_CELL_PX;
        final long coarseH = (height + COARSE_CELL_PX - 1L) / COARSE_CELL_PX;
        // boolean[] forbidden + byte[] distSq
        final long fullPageMaskBytes = pixels * 2L;
        // byte[] occupied + int[] prefix
        final long coarseGridBytes = coarseW * coarseH + (coarseW + 1L) * (coarseH + 1L) * Integer.BYTES;
        // byte[] rowVDist + int[] parabolaV + double[] parabolaZ
        final long distanceTransformScratchBytes =
                (long) width + (long) width * Integer.BYTES + (width + 1L) * Double.BYTES;
        return fullPageMaskBytes + coarseGridBytes + distanceTransformScratchBytes + WORKSPACE_FIXED_OVERHEAD_BYTES;
    }

    /** Normalizes a hex color string to uppercase {@code #RRGGBB}, or returns {@code fallback} when invalid. */
    static String normalizeHexColor(final String raw, final String fallback) {
        final String parsed = parseValidHexOrNull(raw);
        return parsed != null ? parsed : fallback;
    }

    /** Validates and canonicalizes a 6-digit hex color string, returning {@code null} when malformed. */
    static String parseValidHexOrNull(final String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        final String trimmed = raw.strip();
        final String digits = trimmed.startsWith(HASH_PREFIX) ? trimmed.substring(1) : trimmed;
        if (digits.length() != HEX_COLOR_DIGITS) {
            return null;
        }
        for (int i = 0; i < digits.length(); i++) {
            final char c = digits.charAt(i);
            final boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (!hex) {
                return null;
            }
        }
        return HASH_PREFIX + digits.toUpperCase(Locale.ROOT);
    }

    /** Parses a 6-digit hex color into packed 24-bit RGB, falling back to {@code fallbackRgb}. */
    static int parseHexRgb(final String raw, final int fallbackRgb) {
        final String canonical = parseValidHexOrNull(raw);
        if (canonical == null) {
            return fallbackRgb & RGB_MASK;
        }
        return Integer.parseInt(canonical.substring(1), HEX_RADIX) & RGB_MASK;
    }

    /**
     * Computes the forbidden UV+opaque safety mask and stamps gap-adaptive text directly into
     * {@code pixels}. Returns the number of placed labels.
     */
    static int applyToPagePixels(
            final int[] pixels,
            final int width,
            final int height,
            final List<Integer> pageMeshes,
            final int[] uvBegins,
            final int[] idxBegins,
            final int[] idxCounts,
            final float[] uvs,
            final int[] indices,
            final String text,
            final int rgb,
            final int targetAlpha) {
        return applyToPagePixels(
                pixels,
                width,
                height,
                pageMeshes,
                uvBegins,
                idxBegins,
                idxCounts,
                uvs,
                indices,
                text,
                rgb,
                targetAlpha,
                new PageWorkspace(),
                new StampCache(text));
    }

    static int applyToPagePixels(
            final int[] pixels,
            final int width,
            final int height,
            final List<Integer> pageMeshes,
            final int[] uvBegins,
            final int[] idxBegins,
            final int[] idxCounts,
            final float[] uvs,
            final int[] indices,
            final String text,
            final int rgb,
            final int targetAlpha,
            final PageWorkspace workspace,
            final StampCache stampCache) {
        final boolean[] forbidden = buildForbiddenMask(
                pixels, width, height, pageMeshes, uvBegins, idxBegins, idxCounts, uvs, indices, workspace);
        final byte[] distSq = Moc3UvMaskUtils.cappedSquaredDistanceTransform(
                forbidden, width, height, SAFE_MARGIN_SQ, workspace.distanceTransform);

        final int coarseW = width / COARSE_CELL_PX;
        final int coarseH = height / COARSE_CELL_PX;
        if (coarseW <= 0 || coarseH <= 0) {
            return 0;
        }
        final byte[] occupied = buildCoarseOccupancy(distSq, width, height, coarseW, coarseH, workspace);
        final List<Integer> fontTiers = computeFontTiers(Math.min(width, height));

        int placedCount = 0;
        for (int fontSize : fontTiers) {
            if (placedCount >= PLACEMENT_CAP_PER_PAGE || Thread.currentThread().isInterrupted()) {
                break;
            }
            final TextStamp horizontal = stampCache.get(fontSize, false);
            if (horizontal != null) {
                placedCount += fillOrientation(
                        pixels,
                        width,
                        height,
                        distSq,
                        occupied,
                        coarseW,
                        coarseH,
                        horizontal,
                        rgb,
                        targetAlpha,
                        placedCount,
                        workspace);
            }
            if (placedCount >= PLACEMENT_CAP_PER_PAGE || Thread.currentThread().isInterrupted()) {
                break;
            }
            final TextStamp vertical = stampCache.get(fontSize, true);
            if (vertical != null) {
                placedCount += fillOrientation(
                        pixels,
                        width,
                        height,
                        distSq,
                        occupied,
                        coarseW,
                        coarseH,
                        vertical,
                        rgb,
                        targetAlpha,
                        placedCount,
                        workspace);
            }
        }
        return placedCount;
    }

    private static boolean[] buildForbiddenMask(
            final int[] pixels,
            final int width,
            final int height,
            final List<Integer> pageMeshes,
            final int[] uvBegins,
            final int[] idxBegins,
            final int[] idxCounts,
            final float[] uvs,
            final int[] indices,
            final PageWorkspace workspace) {
        final int pixelCount = width * height;
        final boolean[] forbidden = workspace.ensureForbidden(pixelCount);
        for (int i = 0; i < pixelCount; i++) {
            forbidden[i] = ((pixels[i] >>> ALPHA_SHIFT) & BYTE_MASK) > 0;
        }
        for (int meshIndex : pageMeshes) {
            Moc3UvMaskUtils.rasterizeMeshTriangles(
                    forbidden,
                    width,
                    height,
                    0,
                    0,
                    uvBegins[meshIndex],
                    idxBegins[meshIndex],
                    idxCounts[meshIndex],
                    uvs,
                    indices,
                    width,
                    height);
        }
        return forbidden;
    }

    private static byte[] buildCoarseOccupancy(
            final byte[] distSq,
            final int width,
            final int height,
            final int coarseW,
            final int coarseH,
            final PageWorkspace workspace) {
        final byte[] occupied = workspace.ensureOccupied(coarseW * coarseH);
        for (int cy = 0; cy < coarseH; cy++) {
            final int py0 = cy * COARSE_CELL_PX;
            final int py1 = py0 + COARSE_CELL_PX;
            final boolean borderY = py0 < ATLAS_BORDER_MARGIN_PX || py1 > height - ATLAS_BORDER_MARGIN_PX;
            final int coarseRow = cy * coarseW;
            for (int cx = 0; cx < coarseW; cx++) {
                final int px0 = cx * COARSE_CELL_PX;
                final int px1 = px0 + COARSE_CELL_PX;
                if (borderY || px0 < ATLAS_BORDER_MARGIN_PX || px1 > width - ATLAS_BORDER_MARGIN_PX) {
                    occupied[coarseRow + cx] = 1;
                    continue;
                }
                boolean blocked = false;
                for (int y = py0; y < py1 && !blocked; y++) {
                    final int row = y * width;
                    for (int x = px0; x < px1; x++) {
                        if (distSq[row + x] < SAFE_MARGIN_SQ) {
                            blocked = true;
                            break;
                        }
                    }
                }
                occupied[coarseRow + cx] = blocked ? (byte) 1 : (byte) 0;
            }
        }
        return occupied;
    }

    private static List<Integer> computeFontTiers(final int baseDim) {
        final Set<Integer> unique = new LinkedHashSet<>();
        unique.add(clamp(baseDim / DIVISOR_LARGE, MIN_LARGE_FONT_PX, MAX_LARGE_FONT_PX));
        unique.add(clamp(baseDim / DIVISOR_MEDIUM_LARGE, MIN_MEDIUM_LARGE_FONT_PX, MAX_MEDIUM_LARGE_FONT_PX));
        unique.add(clamp(baseDim / DIVISOR_MEDIUM, MIN_MEDIUM_FONT_PX, MAX_MEDIUM_FONT_PX));
        unique.add(clamp(baseDim / DIVISOR_SMALL, MIN_SMALL_FONT_PX, MAX_SMALL_FONT_PX));
        unique.add(MIN_READABLE_FONT_PX);
        final List<Integer> sorted = new ArrayList<>(unique);
        sorted.sort((a, b) -> Integer.compare(b, a));
        return List.copyOf(sorted);
    }

    private static int fillOrientation(
            final int[] pixels,
            final int width,
            final int height,
            final byte[] distSq,
            final byte[] occupied,
            final int coarseW,
            final int coarseH,
            final TextStamp stamp,
            final int rgb,
            final int targetAlpha,
            final int existingPlacements,
            final PageWorkspace workspace) {
        final int padX = Math.max(MIN_PAD_X_PX, stamp.fontSize / PAD_X_FONT_DIVISOR);
        final int padY = Math.max(MIN_PAD_Y_PX, stamp.fontSize / PAD_Y_FONT_DIVISOR);
        final int boxPxW = stamp.width + (stamp.vertical ? padY : padX);
        final int boxPxH = stamp.height + (stamp.vertical ? padX : padY);
        final int boxCellsW = (boxPxW + COARSE_CELL_PX - 1) / COARSE_CELL_PX;
        final int boxCellsH = (boxPxH + COARSE_CELL_PX - 1) / COARSE_CELL_PX;
        if (boxCellsW <= 0 || boxCellsH <= 0 || boxCellsW > coarseW || boxCellsH > coarseH) {
            return 0;
        }

        // Build one summed-area table per pass so blocked regions reject in O(1).
        final int stride = coarseW + 1;
        final int[] prefix = buildPrefixSum(occupied, coarseW, coarseH, workspace);

        int placed = 0;
        final int maxCy = coarseH - boxCellsH;
        final int maxCx = coarseW - boxCellsW;
        for (int cy = 0; cy <= maxCy && existingPlacements + placed < PLACEMENT_CAP_PER_PAGE; cy++) {
            int cx = 0;
            while (cx <= maxCx && existingPlacements + placed < PLACEMENT_CAP_PER_PAGE) {
                if (rectSum(prefix, stride, cx, cy, boxCellsW, boxCellsH) != 0) {
                    cx++;
                    continue;
                }
                final int blockingX = firstOccupiedColumn(occupied, coarseW, cx, cy, boxCellsW, boxCellsH);
                if (blockingX >= 0) {
                    cx = blockingX + 1;
                    continue;
                }

                markOccupied(occupied, coarseW, cx, cy, boxCellsW, boxCellsH);
                final int boxOriginX = cx * COARSE_CELL_PX;
                final int boxOriginY = cy * COARSE_CELL_PX;
                final int drawX = boxOriginX + Math.max(0, (boxCellsW * COARSE_CELL_PX - stamp.width) / 2);
                final int drawY = boxOriginY + Math.max(0, (boxCellsH * COARSE_CELL_PX - stamp.height) / 2);
                blitStamp(pixels, width, height, distSq, stamp, drawX, drawY, rgb, targetAlpha);
                placed++;
                cx += boxCellsW;
            }
        }
        return placed;
    }

    private static int[] buildPrefixSum(
            final byte[] occupied, final int coarseW, final int coarseH, final PageWorkspace workspace) {
        final int stride = coarseW + 1;
        final int[] prefix = workspace.ensurePrefix(stride * (coarseH + 1));
        Arrays.fill(prefix, 0, stride, 0);
        for (int y = 0; y < coarseH; y++) {
            final int occRow = y * coarseW;
            final int prevRow = y * stride;
            final int currRow = (y + 1) * stride;
            prefix[currRow] = 0;
            int rowSum = 0;
            for (int x = 0; x < coarseW; x++) {
                rowSum += occupied[occRow + x];
                prefix[currRow + x + 1] = prefix[prevRow + x + 1] + rowSum;
            }
        }
        return prefix;
    }

    private static int rectSum(
            final int[] prefix, final int stride, final int x, final int y, final int w, final int h) {
        final int r0 = y * stride;
        final int r1 = (y + h) * stride;
        return prefix[r1 + x + w] - prefix[r0 + x + w] - prefix[r1 + x] + prefix[r0 + x];
    }

    private static int firstOccupiedColumn(
            final byte[] occupied, final int coarseW, final int x0, final int y0, final int w, final int h) {
        for (int dy = 0; dy < h; dy++) {
            final int row = (y0 + dy) * coarseW;
            for (int dx = 0; dx < w; dx++) {
                if (occupied[row + x0 + dx] != 0) {
                    return x0 + dx;
                }
            }
        }
        return -1;
    }

    private static void markOccupied(
            final byte[] occupied, final int coarseW, final int x0, final int y0, final int w, final int h) {
        for (int dy = 0; dy < h; dy++) {
            final int row = (y0 + dy) * coarseW;
            for (int dx = 0; dx < w; dx++) {
                occupied[row + x0 + dx] = 1;
            }
        }
    }

    private static TextStamp renderStamp(final String text, final int fontSize, final boolean vertical) {
        final Font font = selectFont(text, fontSize);
        final BufferedImage probe = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D probeG = probe.createGraphics();
        final int rawW;
        final int rawH;
        final int baselineY;
        try {
            applyTextHints(probeG);
            probeG.setFont(font);
            final FontMetrics metrics = probeG.getFontMetrics(font);
            final FontRenderContext frc = probeG.getFontRenderContext();
            final Rectangle2D visualBounds = font.getStringBounds(text, frc);
            final int measuredW = (int) Math.ceil(Math.max(metrics.stringWidth(text), visualBounds.getWidth()));
            final int measuredH =
                    (int) Math.ceil(Math.max(metrics.getAscent() + metrics.getDescent(), visualBounds.getHeight()));
            if (measuredW <= 0 || measuredH <= 0) {
                return null;
            }
            rawW = measuredW + STAMP_PADDING_PX * 2;
            rawH = measuredH + STAMP_PADDING_PX * 2;
            baselineY = STAMP_PADDING_PX + metrics.getAscent();
        } finally {
            probeG.dispose();
        }

        final BufferedImage horizontalImg = new BufferedImage(rawW, rawH, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g = horizontalImg.createGraphics();
        try {
            applyTextHints(g);
            g.setFont(font);
            g.setColor(new Color(OPAQUE_WHITE_RGB));
            g.drawString(text, STAMP_PADDING_PX, baselineY);
        } finally {
            g.dispose();
        }

        final int[] rawPixels = horizontalImg.getRGB(0, 0, rawW, rawH, null, 0, rawW);
        if (!vertical) {
            final byte[] alphaMask = new byte[rawW * rawH];
            for (int i = 0; i < rawPixels.length; i++) {
                alphaMask[i] = (byte) ((rawPixels[i] >>> ALPHA_SHIFT) & BYTE_MASK);
            }
            return new TextStamp(rawW, rawH, fontSize, false, alphaMask);
        }

        // Rotate 90 degrees counter-clockwise so vertical text reads cleanly bottom-to-top.
        final int rotW = rawH;
        final int rotH = rawW;
        final byte[] rotatedAlpha = new byte[rotW * rotH];
        for (int y = 0; y < rawH; y++) {
            final int srcRow = y * rawW;
            for (int x = 0; x < rawW; x++) {
                final int dx = y;
                final int dy = rawW - 1 - x;
                rotatedAlpha[dy * rotW + dx] = (byte) ((rawPixels[srcRow + x] >>> ALPHA_SHIFT) & BYTE_MASK);
            }
        }
        return new TextStamp(rotW, rotH, fontSize, true, rotatedAlpha);
    }

    private static void blitStamp(
            final int[] pixels,
            final int width,
            final int height,
            final byte[] distSq,
            final TextStamp stamp,
            final int drawX,
            final int drawY,
            final int rgb,
            final int targetAlpha) {
        final int r = (rgb >>> RED_SHIFT) & BYTE_MASK;
        final int g = (rgb >>> GREEN_SHIFT) & BYTE_MASK;
        final int b = rgb & BYTE_MASK;
        final int packedRgb = (r << RED_SHIFT) | (g << GREEN_SHIFT) | b;

        for (int sy = 0; sy < stamp.height; sy++) {
            final int dy = drawY + sy;
            if (dy < ATLAS_BORDER_MARGIN_PX || dy >= height - ATLAS_BORDER_MARGIN_PX) {
                continue;
            }
            final int dstRow = dy * width;
            final int srcRow = sy * stamp.width;
            for (int sx = 0; sx < stamp.width; sx++) {
                final int dx = drawX + sx;
                if (dx < ATLAS_BORDER_MARGIN_PX || dx >= width - ATLAS_BORDER_MARGIN_PX) {
                    continue;
                }
                final int glyphAlpha = stamp.alpha[srcRow + sx] & BYTE_MASK;
                if (glyphAlpha == 0) {
                    continue;
                }
                final int dstIdx = dstRow + dx;
                // Enforce the hard zero-bleed invariant at pixel granularity.
                if (distSq[dstIdx] < SAFE_MARGIN_SQ || ((pixels[dstIdx] >>> ALPHA_SHIFT) & BYTE_MASK) != 0) {
                    continue;
                }
                final int effectiveAlpha = (glyphAlpha * targetAlpha + MAX_CHANNEL_VALUE / 2) / MAX_CHANNEL_VALUE;
                if (effectiveAlpha > 0) {
                    pixels[dstIdx] = (effectiveAlpha << ALPHA_SHIFT) | packedRgb;
                }
            }
        }
    }

    private static Font selectFont(final String text, final int fontSize) {
        final Font primary = new Font(Font.SANS_SERIF, Font.BOLD, fontSize);
        if (primary.canDisplayUpTo(text) == -1) {
            return primary;
        }
        for (String family : CJK_FALLBACK_FONTS) {
            final Font candidate = new Font(family, Font.BOLD, fontSize);
            if (candidate.canDisplayUpTo(text) == -1) {
                return candidate;
            }
        }
        return primary;
    }

    private static void applyTextHints(final Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
    }

    private static int clamp(final int value, final int min, final int max) {
        return Math.max(min, Math.min(max, value));
    }

    private record TextStamp(int width, int height, int fontSize, boolean vertical, byte[] alpha) {}

    /** Batch-scoped cache avoiding duplicate Java2D font rasterization across concurrent pages. */
    static final class StampCache {
        private final String text;
        private final Map<Long, TextStamp> stamps = new HashMap<>();

        StampCache(final String text) {
            this.text = text;
        }

        synchronized TextStamp get(final int fontSize, final boolean vertical) {
            final long key = (((long) fontSize) << 1) | (vertical ? 1L : 0L);
            if (stamps.containsKey(key)) {
                return stamps.get(key);
            }
            final TextStamp rendered = renderStamp(text, fontSize, vertical);
            stamps.put(key, rendered);
            return rendered;
        }
    }

    /** Reusable per-worker buffers for full-page forbidden masks, distance transforms, and prefix sums. */
    static final class PageWorkspace {
        private static final boolean[] EMPTY_BOOLEANS = new boolean[0];
        private static final byte[] EMPTY_BYTES = new byte[0];
        private static final int[] EMPTY_INTS = new int[0];

        boolean[] forbidden = EMPTY_BOOLEANS;
        final Moc3UvMaskUtils.DistanceTransformWorkspace distanceTransform =
                new Moc3UvMaskUtils.DistanceTransformWorkspace();
        byte[] occupied = EMPTY_BYTES;
        int[] prefix = EMPTY_INTS;
        private int forbiddenAllocations;

        boolean[] ensureForbidden(final int pixelCount) {
            if (forbidden.length < pixelCount) {
                forbidden = new boolean[pixelCount];
                forbiddenAllocations++;
            }
            return forbidden;
        }

        byte[] ensureOccupied(final int cellCount) {
            if (occupied.length < cellCount) {
                occupied = new byte[cellCount];
            }
            return occupied;
        }

        int[] ensurePrefix(final int prefixSize) {
            if (prefix.length < prefixSize) {
                prefix = new int[prefixSize];
            }
            return prefix;
        }

        int forbiddenAllocations() {
            return forbiddenAllocations;
        }
    }
}
