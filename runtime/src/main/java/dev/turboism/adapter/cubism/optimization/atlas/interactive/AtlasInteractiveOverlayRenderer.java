package dev.turboism.adapter.cubism.optimization.atlas.interactive;

import static dev.turboism.adapter.cubism.optimization.atlas.interactive.AtlasInteractiveOverlayGeometry.COORDS_PER_EDGE;
import static dev.turboism.adapter.cubism.optimization.atlas.interactive.AtlasInteractiveOverlayGeometry.EDGE_CHUNK_SEGMENTS;

import dev.turboism.adapter.cubism.optimization.atlas.interactive.AtlasInteractiveOverlayGeometry.CompiledOverlay;
import dev.turboism.adapter.cubism.optimization.atlas.interactive.AtlasInteractiveOverlayGeometry.ShapeEntry;
import dev.turboism.adapter.cubism.optimization.atlas.interactive.AtlasInteractiveRenderSpriteCache.CachedSprite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.geom.AffineTransform;
import java.awt.geom.NoninvertibleTransformException;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.util.List;
import java.util.Objects;

/**
 * Pure rendering, sprite blitting, and viewport/frustum culling helpers for
 * {@link AtlasInteractiveRenderSpriteCache}.
 */
final class AtlasInteractiveOverlayRenderer {

    private static final float STROKE_DIRECT_LINE_MAX_WIDTH = 1.25f;
    private static final int OPAQUE_ALPHA = 255;
    private static final int INITIAL_SLICE_PATH_CAPACITY = 16;
    private static final int MAX_RETAINED_SCRATCH_EDGES = 16_384;
    private static final int DEFAULT_STROKE_WIDTH_BITS = Float.floatToRawIntBits(1.0f);
    private static final double SUBPIXEL_EPSILON = 1.0e-4d;
    static final AffineTransform IDENTITY = new AffineTransform();

    private static final ThreadLocal<AffineTransform> SCRATCH_TRANSLATE_TX =
            ThreadLocal.withInitial(AffineTransform::new);
    private static final ThreadLocal<Path2D.Float> SCRATCH_PATH =
            ThreadLocal.withInitial(() -> new Path2D.Float(Path2D.WIND_NON_ZERO, INITIAL_SLICE_PATH_CAPACITY));

    private AtlasInteractiveOverlayRenderer() {}

    static void blitSprite(final Graphics2D g2d, final CachedSprite sprite, final AffineTransform currentTx) {
        final double curScaleX = currentTx.getScaleX();
        final double curScaleY = currentTx.getScaleY();
        if (!sprite.quantized()
                || (Double.doubleToRawLongBits(curScaleX) == Double.doubleToRawLongBits(sprite.scaleX())
                        && Double.doubleToRawLongBits(curScaleY) == Double.doubleToRawLongBits(sprite.scaleY()))) {
            blitExactSprite(g2d, sprite, currentTx);
            return;
        }
        final double relScaleX = curScaleX / sprite.scaleX();
        final double relScaleY = curScaleY / sprite.scaleY();
        final double drawX = currentTx.getTranslateX() + relScaleX * sprite.originX();
        final double drawY = currentTx.getTranslateY() + relScaleY * sprite.originY();
        final AffineTransform blitTx = SCRATCH_TRANSLATE_TX.get();
        blitTx.setTransform(relScaleX, 0.0d, 0.0d, relScaleY, drawX, drawY);
        final Object prevInterpolation = g2d.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        try {
            g2d.setTransform(blitTx);
            g2d.drawImage(sprite.image(), 0, 0, null);
        } finally {
            g2d.setRenderingHint(
                    RenderingHints.KEY_INTERPOLATION,
                    prevInterpolation != null
                            ? prevInterpolation
                            : RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        }
    }

    private static void blitExactSprite(
            final Graphics2D g2d, final CachedSprite sprite, final AffineTransform currentTx) {
        final double drawX = currentTx.getTranslateX() + sprite.originX();
        final double drawY = currentTx.getTranslateY() + sprite.originY();
        final double fracX = drawX - Math.rint(drawX);
        final double fracY = drawY - Math.rint(drawY);
        if (Math.abs(fracX) <= SUBPIXEL_EPSILON && Math.abs(fracY) <= SUBPIXEL_EPSILON) {
            g2d.setTransform(IDENTITY);
            g2d.drawImage(sprite.image(), (int) Math.rint(drawX), (int) Math.rint(drawY), null);
        } else {
            final AffineTransform translateTx = SCRATCH_TRANSLATE_TX.get();
            translateTx.setToTranslation(drawX, drawY);
            g2d.setTransform(translateTx);
            g2d.drawImage(sprite.image(), 0, 0, null);
        }
    }

    static void drawDirectUnclipped(
            final Graphics2D g2d,
            final CompiledOverlay compiled,
            final AffineTransform tx,
            final Color fillColor,
            final Color strokeColor,
            final float strokeWidth) {
        if (fillColor != null) {
            g2d.setColor(fillColor);
            g2d.setTransform(tx);
            for (int i = 0, n = compiled.shapeEntries.size(); i < n; i++) {
                g2d.fill(compiled.shapeEntries.get(i).shape());
            }
        }
        if (strokeColor != null) {
            g2d.setColor(strokeColor);
            final int totalEdges = compiled.edgeCoords.length / COORDS_PER_EDGE;
            if (strokeColor.getAlpha() < OPAQUE_ALPHA) {
                // Single-pass Path2D stroke prevents translucent SrcOver alpha accumulation on overlapping edges.
                if (totalEdges > 0) {
                    drawTransformedEdges(g2d, compiled.edgeCoords, 0, totalEdges, tx, null);
                }
            } else {
                drawEdgesRange(g2d, compiled, tx, null, strokeWidth, 0, totalEdges);
            }
            if (!compiled.nonSegmentShapes.isEmpty()) {
                drawTransformedNonSegmentShapes(g2d, compiled.nonSegmentShapes, tx);
            }
        }
    }

    static void drawDirectCulled(
            final Graphics2D g2d,
            final CompiledOverlay compiled,
            final AffineTransform tx,
            final Rectangle clipBounds,
            final Color fillColor,
            final Color strokeColor,
            final float strokeWidth,
            final int strokePad) {
        if (clipBounds == null) {
            drawDirectUnclipped(g2d, compiled, tx, fillColor, strokeColor, strokeWidth);
            return;
        }
        final Rectangle2D localClip = inverseExpandedClip(tx, clipBounds, strokePad);
        if (fillColor != null) {
            g2d.setColor(fillColor);
            g2d.setTransform(tx);
            for (int i = 0, n = compiled.shapeEntries.size(); i < n; i++) {
                final ShapeEntry entry = compiled.shapeEntries.get(i);
                if (localClip == null || entry.bounds().intersects(localClip)) {
                    g2d.fill(entry.shape());
                }
            }
        }
        if (strokeColor != null) {
            g2d.setColor(strokeColor);
            if (strokeColor.getAlpha() < OPAQUE_ALPHA) {
                drawTranslucentCulledEdges(g2d, compiled, tx, localClip);
            } else {
                final float[] chunks = compiled.chunkBounds;
                final int totalEdges = compiled.edgeCoords.length / COORDS_PER_EDGE;
                final int chunkCount = chunks.length / COORDS_PER_EDGE;
                for (int c = 0; c < chunkCount; c++) {
                    final int bBase = c * COORDS_PER_EDGE;
                    if (localClip != null
                            && !localClip.intersects(
                                    chunks[bBase],
                                    chunks[bBase + 1],
                                    Math.max(SUBPIXEL_EPSILON, chunks[bBase + 2] - chunks[bBase]),
                                    Math.max(SUBPIXEL_EPSILON, chunks[bBase + 3] - chunks[bBase + 1]))) {
                        continue;
                    }
                    final int start = c * EDGE_CHUNK_SEGMENTS;
                    final int end = Math.min(totalEdges, start + EDGE_CHUNK_SEGMENTS);
                    drawEdgesRange(g2d, compiled, tx, localClip, strokeWidth, start, end);
                }
            }
            if (!compiled.nonSegmentShapes.isEmpty()) {
                drawTransformedNonSegmentShapes(g2d, compiled.nonSegmentShapes, tx);
            }
        }
    }

    /** Strokes all visible edges in one pass so translucent strokes never self-composite across segments or chunks. */
    private static void drawTranslucentCulledEdges(
            final Graphics2D g2d,
            final CompiledOverlay compiled,
            final AffineTransform tx,
            final Rectangle2D localClip) {
        final float[] edges = compiled.edgeCoords;
        final int totalEdges = edges.length / COORDS_PER_EDGE;
        if (totalEdges == 0) {
            return;
        }
        if (localClip == null
                || (compiled.bounds.getMinX() >= localClip.getMinX()
                        && compiled.bounds.getMaxX() <= localClip.getMaxX()
                        && compiled.bounds.getMinY() >= localClip.getMinY()
                        && compiled.bounds.getMaxY() <= localClip.getMaxY())) {
            drawTransformedEdges(g2d, edges, 0, totalEdges, tx, null);
            return;
        }

        final float[] chunks = compiled.chunkBounds;
        final int chunkCount = chunks.length / COORDS_PER_EDGE;
        final double minX = localClip.getMinX();
        final double minY = localClip.getMinY();
        final double maxX = localClip.getMaxX();
        final double maxY = localClip.getMaxY();
        final double m00 = tx.getScaleX();
        final double m01 = tx.getShearX();
        final double m02 = tx.getTranslateX();
        final double m10 = tx.getShearY();
        final double m11 = tx.getScaleY();
        final double m12 = tx.getTranslateY();

        final Path2D.Float scratch = SCRATCH_PATH.get();
        scratch.reset();
        int visibleEdges = 0;
        try {
            for (int c = 0; c < chunkCount; c++) {
                final int bBase = c * COORDS_PER_EDGE;
                if (!localClip.intersects(
                        chunks[bBase],
                        chunks[bBase + 1],
                        Math.max(SUBPIXEL_EPSILON, chunks[bBase + 2] - chunks[bBase]),
                        Math.max(SUBPIXEL_EPSILON, chunks[bBase + 3] - chunks[bBase + 1]))) {
                    continue;
                }
                final int start = c * EDGE_CHUNK_SEGMENTS;
                final int end = Math.min(totalEdges, start + EDGE_CHUNK_SEGMENTS);
                for (int e = start; e < end; e++) {
                    final int base = e * COORDS_PER_EDGE;
                    final float x0 = edges[base];
                    final float y0 = edges[base + 1];
                    final float x1 = edges[base + 2];
                    final float y1 = edges[base + 3];
                    if ((x0 < minX && x1 < minX)
                            || (x0 > maxX && x1 > maxX)
                            || (y0 < minY && y1 < minY)
                            || (y0 > maxY && y1 > maxY)) {
                        continue;
                    }
                    scratch.moveTo((float) (m00 * x0 + m01 * y0 + m02), (float) (m10 * x0 + m11 * y0 + m12));
                    scratch.lineTo((float) (m00 * x1 + m01 * y1 + m02), (float) (m10 * x1 + m11 * y1 + m12));
                    visibleEdges++;
                }
            }
            if (visibleEdges > 0) {
                g2d.setTransform(IDENTITY);
                g2d.draw(scratch);
            }
        } finally {
            resetScratchPath(scratch, visibleEdges);
        }
    }

    private static void drawEdgesRange(
            final Graphics2D g2d,
            final CompiledOverlay compiled,
            final AffineTransform tx,
            final Rectangle2D localClip,
            final float strokeWidth,
            final int startEdge,
            final int endEdge) {
        final float[] edges = compiled.edgeCoords;
        if (strokeWidth <= STROKE_DIRECT_LINE_MAX_WIDTH) {
            g2d.setTransform(IDENTITY);
            final double m00 = tx.getScaleX();
            final double m01 = tx.getShearX();
            final double m02 = tx.getTranslateX();
            final double m10 = tx.getShearY();
            final double m11 = tx.getScaleY();
            final double m12 = tx.getTranslateY();
            final double minX = localClip != null ? localClip.getMinX() : 0.0d;
            final double minY = localClip != null ? localClip.getMinY() : 0.0d;
            final double maxX = localClip != null ? localClip.getMaxX() : 0.0d;
            final double maxY = localClip != null ? localClip.getMaxY() : 0.0d;
            final boolean clip = localClip != null;
            for (int e = startEdge; e < endEdge; e++) {
                final int base = e * COORDS_PER_EDGE;
                final float x0 = edges[base];
                final float y0 = edges[base + 1];
                final float x1 = edges[base + 2];
                final float y1 = edges[base + 3];
                if (clip) {
                    if ((x0 < minX && x1 < minX)
                            || (x0 > maxX && x1 > maxX)
                            || (y0 < minY && y1 < minY)
                            || (y0 > maxY && y1 > maxY)) {
                        continue;
                    }
                }
                final int sx0 = (int) Math.rint(m00 * x0 + m01 * y0 + m02);
                final int sy0 = (int) Math.rint(m10 * x0 + m11 * y0 + m12);
                final int sx1 = (int) Math.rint(m00 * x1 + m01 * y1 + m02);
                final int sy1 = (int) Math.rint(m10 * x1 + m11 * y1 + m12);
                g2d.drawLine(sx0, sy0, sx1, sy1);
            }
            return;
        }
        drawTransformedEdges(g2d, edges, startEdge, endEdge, tx, localClip);
    }

    private static void drawTransformedEdges(
            final Graphics2D g2d,
            final float[] edges,
            final int startEdge,
            final int endEdge,
            final AffineTransform tx,
            final Rectangle2D localClip) {
        if (startEdge >= endEdge) {
            return;
        }
        final double m00 = tx.getScaleX();
        final double m01 = tx.getShearX();
        final double m02 = tx.getTranslateX();
        final double m10 = tx.getShearY();
        final double m11 = tx.getScaleY();
        final double m12 = tx.getTranslateY();
        final boolean clip = localClip != null;
        final double minX = clip ? localClip.getMinX() : 0.0d;
        final double minY = clip ? localClip.getMinY() : 0.0d;
        final double maxX = clip ? localClip.getMaxX() : 0.0d;
        final double maxY = clip ? localClip.getMaxY() : 0.0d;

        final Path2D.Float scratch = SCRATCH_PATH.get();
        scratch.reset();
        int addedEdges = 0;
        try {
            for (int e = startEdge; e < endEdge; e++) {
                final int base = e * COORDS_PER_EDGE;
                final float x0 = edges[base];
                final float y0 = edges[base + 1];
                final float x1 = edges[base + 2];
                final float y1 = edges[base + 3];
                if (clip
                        && ((x0 < minX && x1 < minX)
                                || (x0 > maxX && x1 > maxX)
                                || (y0 < minY && y1 < minY)
                                || (y0 > maxY && y1 > maxY))) {
                    continue;
                }
                scratch.moveTo((float) (m00 * x0 + m01 * y0 + m02), (float) (m10 * x0 + m11 * y0 + m12));
                scratch.lineTo((float) (m00 * x1 + m01 * y1 + m02), (float) (m10 * x1 + m11 * y1 + m12));
                addedEdges++;
            }
            if (addedEdges > 0) {
                g2d.setTransform(IDENTITY);
                g2d.draw(scratch);
            }
        } finally {
            resetScratchPath(scratch, addedEdges);
        }
    }

    private static void drawTransformedNonSegmentShapes(
            final Graphics2D g2d, final List<Shape> nonSegmentShapes, final AffineTransform tx) {
        g2d.setTransform(IDENTITY);
        final Path2D.Float scratch = SCRATCH_PATH.get();
        for (int i = 0, n = nonSegmentShapes.size(); i < n; i++) {
            scratch.reset();
            try {
                scratch.append(nonSegmentShapes.get(i).getPathIterator(tx), false);
                g2d.draw(scratch);
            } finally {
                scratch.reset();
            }
        }
    }

    private static void resetScratchPath(final Path2D.Float scratch, final int edgeCount) {
        scratch.reset();
        if (edgeCount > MAX_RETAINED_SCRATCH_EDGES) {
            SCRATCH_PATH.remove();
        }
    }

    static Rectangle2D transformBounds(final AffineTransform tx, final Rectangle2D bounds) {
        final double x0 = bounds.getMinX();
        final double y0 = bounds.getMinY();
        final double x1 = bounds.getMaxX();
        final double y1 = bounds.getMaxY();

        final double m00 = tx.getScaleX();
        final double m01 = tx.getShearX();
        final double m02 = tx.getTranslateX();
        final double m10 = tx.getShearY();
        final double m11 = tx.getScaleY();
        final double m12 = tx.getTranslateY();

        final double ax = m00 * x0 + m02;
        final double bx = m00 * x1 + m02;
        final double cx = m01 * y0;
        final double dx = m01 * y1;
        final double minX = Math.min(ax, bx) + Math.min(cx, dx);
        final double maxX = Math.max(ax, bx) + Math.max(cx, dx);

        final double ay = m10 * x0 + m12;
        final double by = m10 * x1 + m12;
        final double cy = m11 * y0;
        final double dy = m11 * y1;
        final double minY = Math.min(ay, by) + Math.min(cy, dy);
        final double maxY = Math.max(ay, by) + Math.max(cy, dy);

        return new Rectangle2D.Double(minX, minY, Math.max(0.0d, maxX - minX), Math.max(0.0d, maxY - minY));
    }

    static boolean transformedBoundsIntersectsExpanded(
            final AffineTransform tx, final Rectangle2D bounds, final Rectangle clip, final int pad) {
        return transformedBoundsIntersectsExpanded(
                tx, bounds.getMinX(), bounds.getMinY(), bounds.getMaxX(), bounds.getMaxY(), clip, pad);
    }

    static boolean transformedBoundsIntersectsExpanded(
            final AffineTransform tx,
            final double x0,
            final double y0,
            final double x1,
            final double y1,
            final Rectangle clip,
            final int pad) {
        final double rw = clip.width + pad * 2.0d;
        final double rh = clip.height + pad * 2.0d;
        if (rw <= 0.0d || rh <= 0.0d) {
            return false;
        }
        final double m00 = tx.getScaleX();
        final double m01 = tx.getShearX();
        final double m02 = tx.getTranslateX();
        final double m10 = tx.getShearY();
        final double m11 = tx.getScaleY();
        final double m12 = tx.getTranslateY();

        final double ax = m00 * x0 + m02;
        final double bx = m00 * x1 + m02;
        final double cx = m01 * y0;
        final double dx = m01 * y1;
        final double minX = Math.min(ax, bx) + Math.min(cx, dx);
        final double maxX = Math.max(ax, bx) + Math.max(cx, dx);
        if (maxX <= minX) {
            return false;
        }

        final double ay = m10 * x0 + m12;
        final double by = m10 * x1 + m12;
        final double cy = m11 * y0;
        final double dy = m11 * y1;
        final double minY = Math.min(ay, by) + Math.min(cy, dy);
        final double maxY = Math.max(ay, by) + Math.max(cy, dy);
        if (maxY <= minY) {
            return false;
        }

        final double rx = clip.x - pad;
        final double ry = clip.y - pad;
        return rx + rw > minX && ry + rh > minY && rx < maxX && ry < maxY;
    }

    private static Rectangle2D inverseExpandedClip(
            final AffineTransform tx, final Rectangle clipBounds, final int pad) {
        final AffineTransform inv;
        try {
            inv = tx.createInverse();
        } catch (final NoninvertibleTransformException ignored) {
            return null;
        }
        final Rectangle2D expanded = new Rectangle2D.Double(
                clipBounds.x - pad, clipBounds.y - pad, clipBounds.width + pad * 2.0d, clipBounds.height + pad * 2.0d);
        return transformBounds(inv, expanded);
    }

    static float resolveStrokeWidth(final Stroke stroke) {
        if (stroke instanceof BasicStroke bs) {
            return bs.getLineWidth();
        }
        return Float.intBitsToFloat(DEFAULT_STROKE_WIDTH_BITS);
    }

    static boolean isAntialiased(final Graphics2D g2d) {
        return Objects.equals(g2d.getRenderingHint(RenderingHints.KEY_ANTIALIASING), RenderingHints.VALUE_ANTIALIAS_ON);
    }
}
