package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.sdk.cubism.model.TexturePixels;
import java.util.Optional;
import java.util.function.IntBinaryOperator;

/** Limits host pixel reads to one sample per output pixel, regardless of atlas size. */
public final class TextureThumbnail {
    private static final int EDGE = 32, STRIDE = 2, X = 0, Y = 3, OFFSET = 2;
    private static final double CENTER = 0.5;

    private TextureThumbnail() {}

    public static Optional<TexturePixels> sample(
            int width, int height, float[] uv, double[] matrix, IntBinaryOperator pixel) {
        double left = width, right = 0, top = height, bottom = 0;
        if (uv.length % STRIDE != 0) return Optional.empty();
        for (int i = 0; i < uv.length; i += STRIDE) {
            double x = coordinate(matrix, X, uv[i], uv[i + 1]);
            double y = coordinate(matrix, Y, uv[i], uv[i + 1]);
            if (!Double.isFinite(x) || !Double.isFinite(y)) return Optional.empty();
            left = Math.min(left, Math.max(0, Math.floor(x)));
            top = Math.min(top, Math.max(0, Math.floor(y)));
            right = Math.max(right, Math.min(width, Math.ceil(x)));
            bottom = Math.max(bottom, Math.min(height, Math.ceil(y)));
        }
        double w = right - left, h = bottom - top;
        if (w <= 0 || h <= 0) return Optional.empty();
        double scale = Math.min(1, EDGE / Math.max(w, h));
        int cols = Math.max(1, (int) Math.round(w * scale));
        int rows = Math.max(1, (int) Math.round(h * scale));
        var argb = new int[cols * rows];
        for (int y = 0; y < rows; y++) {
            int sy = (int) (top + (y + CENTER) * h / rows);
            for (int x = 0; x < cols; x++) {
                int sx = (int) (left + (x + CENTER) * w / cols);
                argb[y * cols + x] = pixel.applyAsInt(sx, sy);
            }
        }
        double[] transform = matrix.clone();
        transform[X + OFFSET] -= left;
        transform[Y + OFFSET] -= top;
        for (int i = 0; i < transform.length; i++) transform[i] *= i < Y ? cols / w : rows / h;
        return Optional.of(new TexturePixels(cols, rows, argb, transform));
    }

    private static double coordinate(double[] matrix, int row, float u, float v) {
        return matrix[row] * u + matrix[row + 1] * v + matrix[row + OFFSET];
    }
}
