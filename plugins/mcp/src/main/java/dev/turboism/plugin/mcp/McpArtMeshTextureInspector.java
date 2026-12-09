package dev.turboism.plugin.mcp;

import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.TexturePixels;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;

/**
 * Extracts bounded PNG views, coordinate affines, and alpha contours from ArtMesh texture rasters.
 */
final class McpArtMeshTextureInspector {

    static final int MIN_IMAGE_DIMENSION = 64;
    static final int MAX_IMAGE_DIMENSION = 1024;
    static final int DEFAULT_IMAGE_DIMENSION = 512;
    static final int MAX_PADDING_PIXELS = 128;
    static final int DEFAULT_PADDING_PIXELS = 8;
    static final int MIN_ALPHA_THRESHOLD = 1;
    static final int MAX_ALPHA_THRESHOLD = 255;
    static final int DEFAULT_ALPHA_THRESHOLD = 16;
    static final double MIN_CONTOUR_TOLERANCE_PX = 0.5;
    static final double MAX_CONTOUR_TOLERANCE_PX = 32.0;
    static final double DEFAULT_CONTOUR_TOLERANCE_PX = 2.0;
    static final int MAX_CONTOURS = 32;
    static final int MAX_TOTAL_CONTOUR_POINTS = 512;
    static final int MAX_PNG_BYTES = 3 * 1024 * 1024;

    private static final int MIN_BASIS_VERTICES = 3;
    private static final double MIN_AFFINE_DETERMINANT = 1.0e-12;
    private static final int UV_TO_PIXEL_ELEMENTS = 6;
    private static final int ALPHA_SHIFT = 24;
    private static final int BYTE_MASK = 0xFF;
    private static final int TRIANGLE_STRIDE = 3;
    private static final int MIN_LOOP_VERTICES = 3;
    private static final double MIN_CONTOUR_AREA_PX = 4.0;
    private static final double SHOELACE_DIVISOR = 2.0;
    private static final double COLLINEAR_EPSILON = 1.0e-6;
    private static final int COORD_BIT_SHIFT = 16;
    private static final int COORD_BIT_MASK = 0xFFFF;
    private static final float OVERLAY_STROKE_WIDTH = 1.0F;
    private static final int OVERLAY_VERTEX_DIAMETER = 3;
    private static final int OVERLAY_VERTEX_RADIUS = 1;
    private static final Color OVERLAY_EDGE_COLOR = new Color(0, 229, 255, 208);
    private static final Color OVERLAY_VERTEX_COLOR = new Color(255, 235, 59, 255);
    private static final String PNG_FORMAT = "png";
    private static final String CONTOUR_OUTER = "outer";
    private static final String CONTOUR_HOLE = "hole";

    private McpArtMeshTextureInspector() {}

    /** Fits an affine canvas-to-UV mapping from the largest-area triangle in the existing mesh. */
    static Affine2x3 fitCanvasToUv(final ArtMeshGeometry existing) {
        final List<Point2> srcPos = existing.positions();
        final List<Point2> srcUvs = existing.uvs();
        if (srcPos.size() < MIN_BASIS_VERTICES || srcPos.size() != srcUvs.size()) {
            throw new IllegalStateException("Existing ArtMesh geometry lacks valid UV basis");
        }
        final int i0 = 0;
        int i1 = -1;
        int i2 = -1;
        double bestArea = 0.0;
        final Point2 p0 = srcPos.get(i0);
        for (int a = 1; a < srcPos.size(); a++) {
            final double dx1 = srcPos.get(a).x() - p0.x();
            final double dy1 = srcPos.get(a).y() - p0.y();
            for (int b = a + 1; b < srcPos.size(); b++) {
                final double dx2 = srcPos.get(b).x() - p0.x();
                final double dy2 = srcPos.get(b).y() - p0.y();
                final double det = Math.abs(dx1 * dy2 - dy1 * dx2);
                if (det > bestArea) {
                    bestArea = det;
                    i1 = a;
                    i2 = b;
                }
            }
        }
        if (bestArea < MIN_AFFINE_DETERMINANT || i1 < 0 || i2 < 0) {
            throw new IllegalStateException("Existing ArtMesh vertices are collinear; supply explicit uvs");
        }
        final Point2 a = srcPos.get(i0);
        final Point2 b = srcPos.get(i1);
        final Point2 c = srcPos.get(i2);
        final Point2 ua = srcUvs.get(i0);
        final Point2 ub = srcUvs.get(i1);
        final Point2 uc = srcUvs.get(i2);
        final double x1 = b.x() - a.x();
        final double y1 = b.y() - a.y();
        final double x2 = c.x() - a.x();
        final double y2 = c.y() - a.y();
        final double det = x1 * y2 - y1 * x2;
        final double du1 = ub.x() - ua.x();
        final double du2 = uc.x() - ua.x();
        final double dv1 = ub.y() - ua.y();
        final double dv2 = uc.y() - ua.y();
        final double m00 = (du1 * y2 - du2 * y1) / det;
        final double m01 = (x1 * du2 - x2 * du1) / det;
        final double m02 = ua.x() - m00 * a.x() - m01 * a.y();
        final double m10 = (dv1 * y2 - dv2 * y1) / det;
        final double m11 = (x1 * dv2 - x2 * dv1) / det;
        final double m12 = ua.y() - m10 * a.x() - m11 * a.y();
        return new Affine2x3(m00, m01, m02, m10, m11, m12);
    }

    /** Produces a cropped texture PNG, exact coordinate transforms, and optional alpha contours. */
    static InspectionResult inspect(
            final ArtMeshGeometry existing, final TexturePixels texture, final Options options) {
        final int texW = texture.width();
        final int texH = texture.height();
        final Affine2x3 canvasToUv = fitCanvasToUv(existing);
        final Affine2x3 uvToCanvas = canvasToUv.invert();
        final double[] uvMat = texture.uvToPixel();
        if (uvMat.length != UV_TO_PIXEL_ELEMENTS) {
            throw new IllegalStateException("Texture uvToPixel affine must have 6 elements");
        }
        final Affine2x3 uvToSrcPixel = new Affine2x3(uvMat[0], uvMat[1], uvMat[2], uvMat[3], uvMat[4], uvMat[5]);

        final CropRect crop = computeCrop(existing, texture, options.fullTexture(), options.paddingPixels());
        final int longest = Math.max(crop.width(), crop.height());
        final double uniformScale = longest > options.maxDimension() ? (double) options.maxDimension() / longest : 1.0;
        final int imgW = Math.max(1, (int) Math.round(crop.width() * uniformScale));
        final int imgH = Math.max(1, (int) Math.round(crop.height() * uniformScale));
        final double scaleX = (double) imgW / crop.width();
        final double scaleY = (double) imgH / crop.height();

        final Affine2x3 srcToImg = new Affine2x3(scaleX, 0.0, -crop.x() * scaleX, 0.0, scaleY, -crop.y() * scaleY);
        final Affine2x3 canvasToImagePixel = Affine2x3.compose(srcToImg, Affine2x3.compose(uvToSrcPixel, canvasToUv));
        final Affine2x3 imagePixelToCanvas = canvasToImagePixel.invert();

        final BufferedImage rendered = renderCroppedImage(texture, crop, imgW, imgH);
        final boolean[] opaqueMask = extractOpaqueMask(rendered, options.alphaThreshold());
        final Bounds opaqueBoundsImage = computeMaskBounds(opaqueMask, imgW, imgH);
        final Bounds opaqueBoundsCanvas =
                opaqueBoundsImage == null ? null : transformBounds(opaqueBoundsImage, imagePixelToCanvas);
        final Bounds meshBoundsCanvas = computePointBounds(existing.positions());

        final List<Contour> contours = options.includeContours()
                ? extractContours(
                        opaqueMask,
                        imgW,
                        imgH,
                        options.contourTolerancePx() * Math.min(scaleX, scaleY),
                        imagePixelToCanvas)
                : List.of();

        if (options.overlayMesh()) {
            drawMeshOverlay(rendered, existing, Affine2x3.compose(srcToImg, uvToSrcPixel));
        }

        final String pngBase64 = encodePngBase64(rendered);
        return new InspectionResult(
                texW,
                texH,
                imgW,
                imgH,
                crop,
                uniformScale,
                options.overlayMesh(),
                meshBoundsCanvas,
                opaqueBoundsCanvas,
                opaqueBoundsImage,
                imagePixelToCanvas,
                canvasToImagePixel,
                canvasToUv,
                uvToCanvas,
                existing.positions().size(),
                existing.triangleIndices().size() / TRIANGLE_STRIDE,
                contours,
                pngBase64);
    }

    private static CropRect computeCrop(
            final ArtMeshGeometry existing,
            final TexturePixels texture,
            final boolean fullTexture,
            final int paddingPixels) {
        final int texW = texture.width();
        final int texH = texture.height();
        if (fullTexture) {
            return new CropRect(0, 0, texW, texH);
        }
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        final double[] out = new double[2];
        for (Point2 uv : existing.uvs()) {
            texture.uvToPixel(uv.x(), uv.y(), out);
            if (Double.isFinite(out[0]) && Double.isFinite(out[1])) {
                minX = Math.min(minX, out[0]);
                minY = Math.min(minY, out[1]);
                maxX = Math.max(maxX, out[0]);
                maxY = Math.max(maxY, out[1]);
            }
        }
        if (!Double.isFinite(minX) || !Double.isFinite(minY)) {
            return new CropRect(0, 0, texW, texH);
        }
        final int x0 = clampInt((int) Math.floor(minX) - paddingPixels, 0, texW - 1);
        final int y0 = clampInt((int) Math.floor(minY) - paddingPixels, 0, texH - 1);
        final int x1 = clampInt((int) Math.ceil(maxX) + paddingPixels, x0 + 1, texW);
        final int y1 = clampInt((int) Math.ceil(maxY) + paddingPixels, y0 + 1, texH);
        if (x1 <= x0 || y1 <= y0) {
            return new CropRect(0, 0, texW, texH);
        }
        return new CropRect(x0, y0, x1 - x0, y1 - y0);
    }

    private static BufferedImage renderCroppedImage(
            final TexturePixels texture, final CropRect crop, final int imgW, final int imgH) {
        final BufferedImage cropped = new BufferedImage(crop.width(), crop.height(), BufferedImage.TYPE_INT_ARGB);
        cropped.setRGB(
                0,
                0,
                crop.width(),
                crop.height(),
                texture.argb(),
                crop.y() * texture.width() + crop.x(),
                texture.width());
        if (imgW == crop.width() && imgH == crop.height()) {
            return cropped;
        }
        final BufferedImage scaled = new BufferedImage(imgW, imgH, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g = scaled.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(cropped, 0, 0, imgW, imgH, null);
        } finally {
            g.dispose();
            cropped.flush();
        }
        return scaled;
    }

    private static void drawMeshOverlay(
            final BufferedImage image, final ArtMeshGeometry existing, final Affine2x3 uvToImagePixel) {
        final List<Point2> uvs = existing.uvs();
        final List<Integer> indices = existing.triangleIndices();
        final int count = uvs.size();
        final int[] px = new int[count];
        final int[] py = new int[count];
        for (int i = 0; i < count; i++) {
            final Point2 p = uvToImagePixel.map(uvs.get(i).x(), uvs.get(i).y());
            px[i] = Math.round(p.x());
            py[i] = Math.round(p.y());
        }
        final Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setStroke(new BasicStroke(OVERLAY_STROKE_WIDTH));
            g.setColor(OVERLAY_EDGE_COLOR);
            for (int i = 0; i + 2 < indices.size(); i += TRIANGLE_STRIDE) {
                final int a = indices.get(i);
                final int b = indices.get(i + 1);
                final int c = indices.get(i + 2);
                g.drawLine(px[a], py[a], px[b], py[b]);
                g.drawLine(px[b], py[b], px[c], py[c]);
                g.drawLine(px[c], py[c], px[a], py[a]);
            }
            g.setColor(OVERLAY_VERTEX_COLOR);
            for (int i = 0; i < count; i++) {
                g.fillOval(
                        px[i] - OVERLAY_VERTEX_RADIUS,
                        py[i] - OVERLAY_VERTEX_RADIUS,
                        OVERLAY_VERTEX_DIAMETER,
                        OVERLAY_VERTEX_DIAMETER);
            }
        } finally {
            g.dispose();
        }
    }

    private static String encodePngBase64(final BufferedImage image) {
        final ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        try {
            if (!ImageIO.write(image, PNG_FORMAT, encoded)) {
                throw new IllegalStateException("PNG encoder unavailable");
            }
        } catch (IOException failure) {
            throw new IllegalStateException("Failed to encode ArtMesh texture PNG", failure);
        } finally {
            image.flush();
        }
        final byte[] bytes = encoded.toByteArray();
        if (bytes.length > MAX_PNG_BYTES) {
            throw new IllegalStateException("Texture PNG exceeds byte budget; reduce maxDimension");
        }
        return Base64.getEncoder().encodeToString(bytes);
    }

    private static boolean[] extractOpaqueMask(final BufferedImage image, final int alphaThreshold) {
        final int width = image.getWidth();
        final int height = image.getHeight();
        final int[] argb = image.getRGB(0, 0, width, height, null, 0, width);
        final boolean[] mask = new boolean[argb.length];
        for (int i = 0; i < argb.length; i++) {
            mask[i] = ((argb[i] >>> ALPHA_SHIFT) & BYTE_MASK) >= alphaThreshold;
        }
        return mask;
    }

    private static Bounds computeMaskBounds(final boolean[] mask, final int width, final int height) {
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        for (int y = 0; y < height; y++) {
            final int row = y * width;
            for (int x = 0; x < width; x++) {
                if (mask[row + x]) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }
        if (minX > maxX) {
            return null;
        }
        return new Bounds(minX, minY, maxX + 1.0, maxY + 1.0);
    }

    private static Bounds computePointBounds(final List<Point2> points) {
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (Point2 p : points) {
            minX = Math.min(minX, p.x());
            minY = Math.min(minY, p.y());
            maxX = Math.max(maxX, p.x());
            maxY = Math.max(maxY, p.y());
        }
        return new Bounds(minX, minY, maxX, maxY);
    }

    private static Bounds transformBounds(final Bounds bounds, final Affine2x3 affine) {
        final Point2 p0 = affine.map(bounds.minX(), bounds.minY());
        final Point2 p1 = affine.map(bounds.maxX(), bounds.minY());
        final Point2 p2 = affine.map(bounds.maxX(), bounds.maxY());
        final Point2 p3 = affine.map(bounds.minX(), bounds.maxY());
        return computePointBounds(List.of(p0, p1, p2, p3));
    }

    /** Traces closed boundary loops around opaque pixels and simplifies them with Douglas-Peucker. */
    private static List<Contour> extractContours(
            final boolean[] mask,
            final int width,
            final int height,
            final double tolerancePx,
            final Affine2x3 imagePixelToCanvas) {
        final Map<Integer, ArrayDeque<Integer>> outgoing = new HashMap<>();
        for (int y = 0; y < height; y++) {
            final int row = y * width;
            for (int x = 0; x < width; x++) {
                if (!mask[row + x]) {
                    continue;
                }
                if (y == 0 || !mask[(y - 1) * width + x]) {
                    addEdge(outgoing, pack(x, y), pack(x + 1, y));
                }
                if (x + 1 == width || !mask[row + x + 1]) {
                    addEdge(outgoing, pack(x + 1, y), pack(x + 1, y + 1));
                }
                if (y + 1 == height || !mask[(y + 1) * width + x]) {
                    addEdge(outgoing, pack(x + 1, y + 1), pack(x, y + 1));
                }
                if (x == 0 || !mask[row + x - 1]) {
                    addEdge(outgoing, pack(x, y + 1), pack(x, y));
                }
            }
        }
        final List<RawLoop> loops = new ArrayList<>();
        while (!outgoing.isEmpty()) {
            final int start = outgoing.keySet().iterator().next();
            final List<Point2> loop = traceLoop(outgoing, start);
            final List<Point2> simplified = simplifyClosedRing(removeCollinear(loop), Math.max(0.25, tolerancePx));
            if (simplified.size() < MIN_LOOP_VERTICES) {
                continue;
            }
            final double signedArea = signedArea(simplified);
            if (Math.abs(signedArea) < MIN_CONTOUR_AREA_PX) {
                continue;
            }
            loops.add(new RawLoop(signedArea > 0.0 ? CONTOUR_OUTER : CONTOUR_HOLE, Math.abs(signedArea), simplified));
        }
        loops.sort(Comparator.comparingDouble(RawLoop::absArea).reversed());

        final List<Contour> result = new ArrayList<>();
        int totalPoints = 0;
        for (RawLoop raw : loops) {
            if (result.size() >= MAX_CONTOURS || totalPoints + raw.imagePoints().size() > MAX_TOTAL_CONTOUR_POINTS) {
                break;
            }
            final List<Point2> canvasPoints = new ArrayList<>(raw.imagePoints().size());
            for (Point2 pt : raw.imagePoints()) {
                canvasPoints.add(imagePixelToCanvas.map(pt.x(), pt.y()));
            }
            result.add(new Contour(raw.kind(), Collections.unmodifiableList(canvasPoints), raw.imagePoints()));
            totalPoints += raw.imagePoints().size();
        }
        return Collections.unmodifiableList(result);
    }

    private static List<Point2> traceLoop(final Map<Integer, ArrayDeque<Integer>> outgoing, final int start) {
        final List<Point2> points = new ArrayList<>();
        int current = start;
        int prevX = unpackX(start);
        int prevY = unpackY(start);
        boolean hasPrev = false;
        while (true) {
            final ArrayDeque<Integer> edges = outgoing.get(current);
            if (edges == null || edges.isEmpty()) {
                break;
            }
            final int next = pickNextVertex(edges, current, prevX, prevY, hasPrev);
            if (edges.isEmpty()) {
                outgoing.remove(current);
            }
            final int cx = unpackX(current);
            final int cy = unpackY(current);
            points.add(new Point2(cx, cy));
            prevX = cx;
            prevY = cy;
            hasPrev = true;
            current = next;
            if (current == start) {
                break;
            }
        }
        return points;
    }

    /** Resolves 4-way saddle vertices by preferring the rightmost turn to prevent self-crossing loops. */
    private static int pickNextVertex(
            final ArrayDeque<Integer> edges,
            final int current,
            final int prevX,
            final int prevY,
            final boolean hasPrev) {
        if (edges.size() == 1 || !hasPrev) {
            return edges.removeFirst();
        }
        final int cx = unpackX(current);
        final int cy = unpackY(current);
        final int inDx = cx - prevX;
        final int inDy = cy - prevY;
        Integer best = null;
        for (Integer candidate : edges) {
            final int outDx = unpackX(candidate) - cx;
            final int outDy = unpackY(candidate) - cy;
            final int cross = inDx * outDy - inDy * outDx;
            if (cross > 0) {
                best = candidate;
                break;
            }
        }
        if (best != null) {
            edges.remove(best);
            return best;
        }
        return edges.removeFirst();
    }

    private static List<Point2> removeCollinear(final List<Point2> ring) {
        final int n = ring.size();
        if (n < MIN_LOOP_VERTICES) {
            return ring;
        }
        final List<Point2> cleaned = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            final Point2 prev = ring.get((i + n - 1) % n);
            final Point2 cur = ring.get(i);
            final Point2 next = ring.get((i + 1) % n);
            final double cross = (double) (cur.x() - prev.x()) * (next.y() - cur.y())
                    - (double) (cur.y() - prev.y()) * (next.x() - cur.x());
            if (Math.abs(cross) > COLLINEAR_EPSILON) {
                cleaned.add(cur);
            }
        }
        return cleaned;
    }

    private static List<Point2> simplifyClosedRing(final List<Point2> ring, final double tolerance) {
        final int n = ring.size();
        if (n <= MIN_LOOP_VERTICES) {
            return ring;
        }
        int splitIdx = 0;
        double maxDistSq = -1.0;
        final Point2 anchor = ring.get(0);
        for (int i = 1; i < n; i++) {
            final double dx = ring.get(i).x() - anchor.x();
            final double dy = ring.get(i).y() - anchor.y();
            final double dSq = dx * dx + dy * dy;
            if (dSq > maxDistSq) {
                maxDistSq = dSq;
                splitIdx = i;
            }
        }
        if (splitIdx == 0) {
            return ring;
        }
        final List<Point2> firstHalf = new ArrayList<>(splitIdx + 1);
        for (int i = 0; i <= splitIdx; i++) {
            firstHalf.add(ring.get(i));
        }
        final List<Point2> secondHalf = new ArrayList<>(n - splitIdx + 1);
        for (int i = splitIdx; i < n; i++) {
            secondHalf.add(ring.get(i));
        }
        secondHalf.add(anchor);

        final List<Point2> simp1 = rdp(firstHalf, tolerance);
        final List<Point2> simp2 = rdp(secondHalf, tolerance);
        final List<Point2> merged = new ArrayList<>(simp1.size() + simp2.size() - 2);
        merged.addAll(simp1.subList(0, simp1.size() - 1));
        merged.addAll(simp2.subList(0, simp2.size() - 1));
        return Collections.unmodifiableList(merged);
    }

    private static List<Point2> rdp(final List<Point2> points, final double tolerance) {
        final int n = points.size();
        if (n <= 2) {
            return points;
        }
        final Point2 start = points.get(0);
        final Point2 end = points.get(n - 1);
        double maxDist = -1.0;
        int maxIdx = 0;
        for (int i = 1; i < n - 1; i++) {
            final double dist = pointToSegmentDistance(points.get(i), start, end);
            if (dist > maxDist) {
                maxDist = dist;
                maxIdx = i;
            }
        }
        if (maxDist <= tolerance) {
            return List.of(start, end);
        }
        final List<Point2> left = rdp(points.subList(0, maxIdx + 1), tolerance);
        final List<Point2> right = rdp(points.subList(maxIdx, n), tolerance);
        final List<Point2> out = new ArrayList<>(left.size() + right.size() - 1);
        out.addAll(left.subList(0, left.size() - 1));
        out.addAll(right);
        return out;
    }

    private static double pointToSegmentDistance(final Point2 p, final Point2 a, final Point2 b) {
        final double dx = b.x() - a.x();
        final double dy = b.y() - a.y();
        final double lenSq = dx * dx + dy * dy;
        if (lenSq <= COLLINEAR_EPSILON) {
            return Math.hypot(p.x() - a.x(), p.y() - a.y());
        }
        final double t = Math.max(0.0, Math.min(1.0, ((p.x() - a.x()) * dx + (p.y() - a.y()) * dy) / lenSq));
        return Math.hypot(p.x() - (a.x() + t * dx), p.y() - (a.y() + t * dy));
    }

    private static double signedArea(final List<Point2> ring) {
        double sum = 0.0;
        final int n = ring.size();
        for (int i = 0; i < n; i++) {
            final Point2 a = ring.get(i);
            final Point2 b = ring.get((i + 1) % n);
            sum += (double) a.x() * b.y() - (double) b.x() * a.y();
        }
        return sum / SHOELACE_DIVISOR;
    }

    private static void addEdge(final Map<Integer, ArrayDeque<Integer>> outgoing, final int from, final int to) {
        outgoing.computeIfAbsent(from, ignored -> new ArrayDeque<>()).addLast(to);
    }

    private static int pack(final int x, final int y) {
        return ((x & COORD_BIT_MASK) << COORD_BIT_SHIFT) | (y & COORD_BIT_MASK);
    }

    private static int unpackX(final int packed) {
        return (packed >>> COORD_BIT_SHIFT) & COORD_BIT_MASK;
    }

    private static int unpackY(final int packed) {
        return packed & COORD_BIT_MASK;
    }

    private static int clampInt(final int value, final int min, final int max) {
        return Math.max(min, Math.min(max, value));
    }

    record Options(
            int maxDimension,
            int paddingPixels,
            boolean fullTexture,
            boolean overlayMesh,
            boolean includeContours,
            int alphaThreshold,
            double contourTolerancePx) {}

    record CropRect(int x, int y, int width, int height) {
        Map<String, Object> toMap() {
            final var map = new LinkedHashMap<String, Object>();
            map.put("x", x);
            map.put("y", y);
            map.put("width", width);
            map.put("height", height);
            return Collections.unmodifiableMap(map);
        }
    }

    record Bounds(double minX, double minY, double maxX, double maxY) {
        Map<String, Object> toMap() {
            final var map = new LinkedHashMap<String, Object>();
            map.put("minX", minX);
            map.put("minY", minY);
            map.put("maxX", maxX);
            map.put("maxY", maxY);
            return Collections.unmodifiableMap(map);
        }
    }

    record Contour(String kind, List<Point2> canvasPoints, List<Point2> imagePoints) {
        Map<String, Object> toMap() {
            final var map = new LinkedHashMap<String, Object>();
            map.put("kind", kind);
            map.put("canvasPoints", pointsToMaps(canvasPoints));
            map.put("imagePoints", pointsToMaps(imagePoints));
            return Collections.unmodifiableMap(map);
        }

        private static List<Map<String, Object>> pointsToMaps(final List<Point2> points) {
            final var list = new ArrayList<Map<String, Object>>(points.size());
            for (Point2 p : points) {
                list.add(Map.of("x", p.x(), "y", p.y()));
            }
            return Collections.unmodifiableList(list);
        }
    }

    record Affine2x3(double m00, double m01, double m02, double m10, double m11, double m12) {
        Point2 map(final double x, final double y) {
            return new Point2((float) (m00 * x + m01 * y + m02), (float) (m10 * x + m11 * y + m12));
        }

        Affine2x3 invert() {
            final double det = m00 * m11 - m01 * m10;
            if (Math.abs(det) < MIN_AFFINE_DETERMINANT) {
                throw new IllegalStateException("Coordinate transform affine is singular");
            }
            final double i00 = m11 / det;
            final double i01 = -m01 / det;
            final double i10 = -m10 / det;
            final double i11 = m00 / det;
            final double i02 = -(i00 * m02 + i01 * m12);
            final double i12 = -(i10 * m02 + i11 * m12);
            return new Affine2x3(i00, i01, i02, i10, i11, i12);
        }

        static Affine2x3 compose(final Affine2x3 outer, final Affine2x3 inner) {
            return new Affine2x3(
                    outer.m00 * inner.m00 + outer.m01 * inner.m10,
                    outer.m00 * inner.m01 + outer.m01 * inner.m11,
                    outer.m00 * inner.m02 + outer.m01 * inner.m12 + outer.m02,
                    outer.m10 * inner.m00 + outer.m11 * inner.m10,
                    outer.m10 * inner.m01 + outer.m11 * inner.m11,
                    outer.m10 * inner.m02 + outer.m11 * inner.m12 + outer.m12);
        }

        List<Double> asList() {
            return List.of(m00, m01, m02, m10, m11, m12);
        }
    }

    record InspectionResult(
            int textureWidth,
            int textureHeight,
            int imageWidth,
            int imageHeight,
            CropRect crop,
            double scale,
            boolean overlayMesh,
            Bounds meshBoundsCanvas,
            Bounds opaqueBoundsCanvas,
            Bounds opaqueBoundsImage,
            Affine2x3 imagePixelToCanvas,
            Affine2x3 canvasToImagePixel,
            Affine2x3 canvasToUv,
            Affine2x3 uvToCanvas,
            int vertexCount,
            int triangleCount,
            List<Contour> contours,
            String pngBase64) {}

    private record RawLoop(String kind, double absArea, List<Point2> imagePoints) {}
}
