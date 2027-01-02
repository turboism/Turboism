package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.editor.object.read.EditorObjectReadProjectionOps;
import dev.turboism.adapter.cubism.editor.object.read.GeneratedEditorObjectReadSessionCallSites;
import dev.turboism.mapping.callsite.CallSiteScope;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract;
import dev.turboism.sdk.cubism.model.TexturePixels;
import java.util.Optional;
import java.util.function.IntBinaryOperator;
import java.util.function.Supplier;

/** Limits host pixel reads to one sample per output pixel, regardless of atlas size. */
final class TextureThumbnail {
    private static final int EDGE = 32, STRIDE = 2, X = 0, Y = 3, OFFSET = 2;
    private static final double CENTER = 0.5;
    private static final CallSiteScope<GeneratedEditorObjectImageReadCallSites> IMAGE_READ_CALL_SITES =
            new CallSiteScope<>(
                    GeneratedEditorObjectImageReadCallSites::bind,
                    GeneratedEditorObjectImageReadCallSites::isClosed,
                    GeneratedEditorObjectImageReadCallSites::close);

    private TextureThumbnail() {}

    static Optional<TexturePixels> texturePixels(
            final VerifiedMemberResolver resolver,
            final Supplier<GeneratedEditorObjectReadSessionCallSites> handlesSupplier,
            final Object source,
            final boolean thumbnail) {
        if (!resolver.authorizesFeature(
                EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                EditorObjectReadSelectorContract.TEXTURE_PIXELS_CAPABILITY_ID,
                EditorObjectReadSelectorContract.TEXTURE_PIXELS_ALIASES)) {
            diagnose("the reviewed record does not admit the texture-pixel selectors");
            return Optional.empty();
        }
        try {
            return readTexturePixels(handlesSupplier.get(), source, thumbnail);
        } catch (RuntimeException unavailable) {
            diagnose("the host refused the texture-pixel read: " + unavailable.getMessage());
            return Optional.empty();
        }
    }

    static Optional<TexturePixels> readTexturePixels(
            final GeneratedEditorObjectReadSessionCallSites handles, final Object source, final boolean thumbnail) {
        final Object extension = handles.artMeshSourceTextureInputExtension().invoke(source);
        if (extension == null) {
            diagnose("the ArtMesh carries no texture-input extension");
            return Optional.empty();
        }
        final Object input =
                handles.textureInputExtensionCurrentTextureInputData().invoke(extension);
        if (input == null) {
            diagnose("the texture-input extension carries no current input");
            return Optional.empty();
        }
        final Object parameter = handles.cachedImageParamDefault()
                .invoke(handles.cachedImageParamCompanion().readStatic());
        final Object cached = handles.textureInputCachedImage().invoke(input, parameter);
        if (cached == null) {
            diagnose("the texture input exposes no cached image");
            return Optional.empty();
        }
        final Object size = handles.cachedImageSize().invoke(cached);
        final int rawWidth =
                EditorObjectReadProjectionOps.integer(handles.csizeWidth().invoke(size), "texture raw width");
        final int rawHeight =
                EditorObjectReadProjectionOps.integer(handles.csizeHeight().invoke(size), "texture raw height");
        final Object resource = handles.cachedImageResource().invoke(cached);
        if (resource == null) {
            diagnose("the cached image holds no image resource");
            return Optional.empty();
        }
        final Object image = handles.imageResourceImage().invoke(resource);
        if (image == null) {
            diagnose("the image resource holds no writable image");
            return Optional.empty();
        }
        final int width = EditorObjectReadProjectionOps.integer(
                handles.writableImageWidth().invoke(image), "texture pixel width");
        final int height = EditorObjectReadProjectionOps.integer(
                handles.writableImageHeight().invoke(image), "texture pixel height");
        if (!withinPixelBudget(width, height)) {
            diagnose("the texture raster exceeds the pixel budget: " + width + "x" + height);
            return Optional.empty();
        }
        final double[] uvToPixel = uvToPixelAffine(handles, cached, rawWidth, rawHeight);
        if (uvToPixel == null) {
            diagnose("the cached image has no invertible raw-to-cached transform");
            return Optional.empty();
        }
        if (thumbnail) {
            final float[] uvs = EditorObjectReadProjectionOps.floats(
                    handles.artMeshSourceUvs().invoke(source), EditorObjectReadProjectionOps.UV_LABEL);
            final Object buffer = handles.writableImageIntBuffer().invoke(image);
            if (buffer instanceof int[] pixels && pixels.length >= width * height) {
                return sample(width, height, uvs, uvToPixel, (x, y) -> pixels[y * width + x]);
            }
            if (handles.writableImageJbuffered().invoke(image) instanceof java.awt.image.BufferedImage surface) {
                return sample(width, height, uvs, uvToPixel, surface::getRGB);
            }
            return Optional.empty();
        }
        final int[] argb = readArgbRaster(
                handles.writableImageIntBuffer(), handles.writableImageJbuffered(), image, width, height);
        if (argb == null) {
            diagnose("the writable image exposes no ARGB raster");
            return Optional.empty();
        }
        return Optional.of(new TexturePixels(width, height, argb, uvToPixel));
    }

    static Optional<TexturePixels> readImageResourcePixels(
            final VerifiedMemberResolver resolver, final Object resource) {
        if (resource == null) {
            return Optional.empty();
        }
        return IMAGE_READ_CALL_SITES.withHandles(resolver, sites -> {
            final Object image = sites.imageResourceImage().invoke(resource);
            if (image == null) {
                return Optional.empty();
            }
            final int width = EditorObjectReadProjectionOps.integer(
                    sites.writableImageWidth().invoke(image), "texture pixel width");
            final int height = EditorObjectReadProjectionOps.integer(
                    sites.writableImageHeight().invoke(image), "texture pixel height");
            if (!withinPixelBudget(width, height)) {
                return Optional.empty();
            }
            final int[] argb =
                    readArgbRaster(sites.writableImageIntBuffer(), sites.writableImageBuffered(), image, width, height);
            if (argb == null) {
                return Optional.empty();
            }
            return Optional.of(new TexturePixels(width, height, argb));
        });
    }

    static Object defaultCachedImageParam(final VerifiedMemberResolver resolver) {
        return IMAGE_READ_CALL_SITES.withHandles(resolver, sites -> {
            final Object companion = sites.cachedImageParamCompanion().readStatic();
            return sites.cachedImageParamDefault().invoke(companion);
        });
    }

    static Object cachedImageResource(final VerifiedMemberResolver resolver, final Object cached) {
        if (cached == null) {
            return null;
        }
        return IMAGE_READ_CALL_SITES.withHandles(
                resolver, sites -> sites.cachedImageResource().invoke(cached));
    }

    static void diagnose(final String message) {
        EditorObjectReadProjectionOps.diagnoseTextureRead(message);
    }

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

    static boolean withinPixelBudget(final int width, final int height) {
        return width >= 1
                && height >= 1
                && (long) width * (long) height <= EditorObjectReadProjectionOps.MAX_TEXTURE_PIXELS;
    }

    static int[] readArgbRaster(
            final dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite intBufferSite,
            final dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite jbufferedSite,
            final Object image,
            final int width,
            final int height) {
        final Object buffer = intBufferSite.invoke(image);
        if (buffer instanceof int[] raster && (long) raster.length >= (long) width * height) {
            return java.util.Arrays.copyOf(raster, width * height);
        }
        final Object buffered = jbufferedSite.invoke(image);
        if (buffered instanceof java.awt.image.BufferedImage awt
                && awt.getWidth() >= width
                && awt.getHeight() >= height) {
            return awt.getRGB(0, 0, width, height, null, 0, width);
        }
        return null;
    }

    static double[] uvToPixelAffine(
            final GeneratedEditorObjectReadSessionCallSites handles,
            final Object cached,
            final int rawWidth,
            final int rawHeight) {
        try {
            final Object affine = handles.cachedImageRaw01ToCached01().invoke(cached);
            if (affine == null) return null;
            final Object matrix = handles.caffineMatrix().invoke(affine);
            if (!(matrix instanceof float[] values)
                    || values.length < EditorObjectReadProjectionOps.AFFINE_COMPONENT_COUNT) {
                return null;
            }
            final double m00 = values[0];
            final double m01 = values[1];
            final double m02 = values[2];
            final double m10 = values[3];
            final double m11 = values[4];
            final double m12 = values[5];
            final double determinant = m00 * m11 - m01 * m10;
            if (!Double.isFinite(determinant)
                    || Math.abs(determinant) < EditorObjectReadProjectionOps.MINIMUM_INVERTIBLE_DETERMINANT) {
                return null;
            }
            final double[] result = {
                rawWidth * m11 / determinant,
                -rawWidth * m01 / determinant,
                rawWidth * (m01 * m12 - m11 * m02) / determinant,
                -rawHeight * m10 / determinant,
                rawHeight * m00 / determinant,
                rawHeight * (m10 * m02 - m00 * m12) / determinant
            };
            for (double component : result) {
                if (!Double.isFinite(component)) return null;
            }
            return result;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }
}
