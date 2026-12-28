package dev.turboism.adapter.cubism.optimization.meshedit;

import dev.turboism.adapter.cubism.optimization.OptimizationMeshHostNames;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import java.awt.image.BufferedImage;
import java.awt.image.ComponentSampleModel;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferByte;
import java.awt.image.DataBufferInt;
import java.awt.image.SampleModel;
import java.awt.image.SinglePixelPackedSampleModel;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;

/**
 * Accelerates {@code com.live2d.graphics.image.polygonMaker2.o} Auto-Mesh contour mask creation
 * and white-pixel scanning by reading and writing backing {@link BufferedImage} rasters directly
 * instead of invoking {@code BufferedImage.getRGB}/{@code setRGB} and allocating {@code CColor}
 * objects per pixel.
 */
public final class AutoMeshContourAccelerator {

    private static final int WHITE_ARGB = 0xFFFFFFFF;
    private static final byte WHITE_BYTE = (byte) 0xFF;
    private static final int SINGLE_BANK = 1;
    private static final int UNIT_PIXEL_STRIDE = 1;
    private static final int ZERO_OFFSET = 0;

    private static final String INT_POINT_CLASS = OptimizationMeshHostNames.INT_POINT_CLASS;
    private static final String REGION_WIDTH_METHOD = OptimizationMeshHostNames.REGION_WIDTH_METHOD;
    private static final String REGION_HEIGHT_METHOD = OptimizationMeshHostNames.REGION_HEIGHT_METHOD;
    private static final String REGION_PIXEL_METHOD = OptimizationMeshHostNames.REGION_PIXEL_METHOD;
    private static final String REGION_MAKER_FIELD = OptimizationMeshHostNames.REGION_MAKER_FIELD;
    private static final String MAKER_LABEL_MAP_FIELD = OptimizationMeshHostNames.MAKER_LABEL_MAP_FIELD;
    private static final String LABEL_DATA_FIELD = OptimizationMeshHostNames.LABEL_DATA_FIELD;
    private static final String LABEL_WIDTH_FIELD = OptimizationMeshHostNames.LABEL_WIDTH_FIELD;
    private static final int MAX_UNSIGNED_SHORT = 0xFFFF;

    private static final ReflectCaches.PerClassCache<PointBindings> POINT_BINDINGS =
            ReflectCaches.perClass(hostClass -> {
                return resolvePointBindings(hostClass);
            });

    private static final ReflectCaches.PerClassCache<RegionBindings> REGION_BINDINGS =
            ReflectCaches.perClass(regionClass -> {
                return resolveRegionBindings(regionClass);
            });

    private AutoMeshContourAccelerator() {}

    /**
     * Builds the binary {@link BufferedImage#TYPE_BYTE_GRAY} mask for {@code polygonMaker2.o.c(q, int)}
     * by writing directly into the {@link DataBufferByte} array.
     *
     * @param regionMap host {@code polygonMaker2.q} instance
     * @param regionId target region label
     * @return populated {@link BufferedImage#TYPE_BYTE_GRAY}, or {@code null} to fall back
     */
    public static BufferedImage tryBuildRegionMask(final Object regionMap, final int regionId) {
        if (regionMap == null) {
            return null;
        }
        final RegionBindings bindings = REGION_BINDINGS.get(regionMap.getClass());
        if (bindings == null) {
            return null;
        }
        try {
            final int width = (int) bindings.width.invoke(regionMap);
            final int height = (int) bindings.height.invoke(regionMap);
            if (width <= 0 || height <= 0) {
                return null;
            }
            final BufferedImage mask = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY);
            final DataBuffer buffer = mask.getRaster().getDataBuffer();
            if (!(buffer instanceof DataBufferByte byteBuffer)) {
                return null;
            }
            final byte[] pixels = byteBuffer.getData();
            if (tryFillMaskFromLabelArray(regionMap, bindings, regionId, width, height, pixels)) {
                return mask;
            }
            int rowBase = 0;
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    if ((int) bindings.pixelAt.invoke(regionMap, x, y) == regionId) {
                        pixels[rowBase + x] = WHITE_BYTE;
                    }
                }
                rowBase += width;
            }
            return mask;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    /**
     * Finds the first white ({@code 0xFFFFFFFF}) pixel in row-major order for
     * {@code polygonMaker2.o.a(BufferedImage)}.
     *
     * @param image binary contour image
     * @param hostOwnerClass host {@code polygonMaker2.o} class used to resolve {@code jp.live2d.type_editor.f}
     * @return first white pixel as host {@code jp.live2d.type_editor.f}, or {@code null} if none found
     */
    public static Object findFirstWhitePixel(final BufferedImage image, final Class<?> hostOwnerClass) {
        if (image == null || hostOwnerClass == null) {
            return null;
        }
        final int width = image.getWidth();
        final int height = image.getHeight();
        if (width <= 0 || height <= 0) {
            return null;
        }
        final long packed = findFirstWhitePixelPacked(image, width, height);
        if (packed < 0L) {
            return null;
        }
        final PointBindings bindings = POINT_BINDINGS.get(hostOwnerClass);
        if (bindings == null) {
            return null;
        }
        final int x = (int) (packed >>> 32);
        final int y = (int) packed;
        try {
            return bindings.ctor.invoke(x, y);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    /**
     * Tests whether pixel {@code (x, y)} equals white ({@code 0xFFFFFFFF}) directly from the image
     * backing array when possible, avoiding {@link BufferedImage#getRGB} and {@code CColor}
     * allocation.
     *
     * @param image source image
     * @param x pixel X coordinate
     * @param y pixel Y coordinate
     * @return {@code true} when pixel {@code (x, y)} is opaque white
     */
    public static boolean isWhitePixel(final BufferedImage image, final int x, final int y) {
        final int type = image.getType();
        if (type == BufferedImage.TYPE_BYTE_GRAY) {
            final SampleModel sm = image.getSampleModel();
            final DataBuffer db = image.getRaster().getDataBuffer();
            if (sm instanceof ComponentSampleModel csm
                    && db instanceof DataBufferByte byteDb
                    && byteDb.getNumBanks() == SINGLE_BANK
                    && csm.getPixelStride() == UNIT_PIXEL_STRIDE) {
                final int scanlineStride = csm.getScanlineStride();
                final int baseOffset = byteDb.getOffset() + csm.getBandOffsets()[0];
                return byteDb.getData()[baseOffset + y * scanlineStride + x] == WHITE_BYTE;
            }
        } else if (type == BufferedImage.TYPE_INT_ARGB || type == BufferedImage.TYPE_INT_RGB) {
            final SampleModel sm = image.getSampleModel();
            final DataBuffer db = image.getRaster().getDataBuffer();
            if (sm instanceof SinglePixelPackedSampleModel spm
                    && db instanceof DataBufferInt intDb
                    && intDb.getNumBanks() == SINGLE_BANK) {
                final int pixel = intDb.getData()[intDb.getOffset() + y * spm.getScanlineStride() + x];
                return type == BufferedImage.TYPE_INT_ARGB ? pixel == WHITE_ARGB : (pixel | 0xFF000000) == WHITE_ARGB;
            }
        }
        return image.getRGB(x, y) == WHITE_ARGB;
    }

    /**
     * Scans {@code image} in row-major order and returns {@code ((long) x << 32) | (y & 0xFFFFFFFFL)}
     * for the first white pixel, or {@code -1L} when none exists.
     */
    static long findFirstWhitePixelPacked(final BufferedImage image, final int width, final int height) {
        final int type = image.getType();
        final SampleModel sm = image.getSampleModel();
        final DataBuffer db = image.getRaster().getDataBuffer();
        if (type == BufferedImage.TYPE_BYTE_GRAY
                && sm instanceof ComponentSampleModel csm
                && db instanceof DataBufferByte byteDb
                && byteDb.getNumBanks() == SINGLE_BANK
                && csm.getPixelStride() == UNIT_PIXEL_STRIDE) {
            final byte[] data = byteDb.getData();
            final int scanlineStride = csm.getScanlineStride();
            final int baseOffset = byteDb.getOffset() + csm.getBandOffsets()[0];
            if (scanlineStride == width && baseOffset == ZERO_OFFSET) {
                final int total = width * height;
                for (int i = 0; i < total; i++) {
                    if (data[i] == WHITE_BYTE) {
                        final int y = i / width;
                        final int x = i - y * width;
                        return packCoords(x, y);
                    }
                }
                return -1L;
            }
            for (int y = 0; y < height; y++) {
                final int row = baseOffset + y * scanlineStride;
                for (int x = 0; x < width; x++) {
                    if (data[row + x] == WHITE_BYTE) {
                        return packCoords(x, y);
                    }
                }
            }
            return -1L;
        }
        if ((type == BufferedImage.TYPE_INT_ARGB || type == BufferedImage.TYPE_INT_RGB)
                && sm instanceof SinglePixelPackedSampleModel spm
                && db instanceof DataBufferInt intDb
                && intDb.getNumBanks() == SINGLE_BANK) {
            final int[] data = intDb.getData();
            final int scanlineStride = spm.getScanlineStride();
            final int baseOffset = intDb.getOffset();
            final boolean isArgb = type == BufferedImage.TYPE_INT_ARGB;
            for (int y = 0; y < height; y++) {
                final int row = baseOffset + y * scanlineStride;
                for (int x = 0; x < width; x++) {
                    final int pixel = data[row + x];
                    if (isArgb ? pixel == WHITE_ARGB : (pixel | 0xFF000000) == WHITE_ARGB) {
                        return packCoords(x, y);
                    }
                }
            }
            return -1L;
        }
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if (image.getRGB(x, y) == WHITE_ARGB) {
                    return packCoords(x, y);
                }
            }
        }
        return -1L;
    }

    private static long packCoords(final int x, final int y) {
        return (((long) x) << 32) | (y & 0xFFFFFFFFL);
    }

    private static PointBindings resolvePointBindings(final Class<?> hostClass) {
        try {
            final Class<?> pointClass = HostClassCache.load(hostClass.getClassLoader(), INT_POINT_CLASS, false);
            final MethodHandle ctor = MethodHandles.publicLookup()
                    .findConstructor(pointClass, MethodType.methodType(void.class, int.class, int.class));
            return new PointBindings(ctor);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static boolean tryFillMaskFromLabelArray(
            final Object regionMap,
            final RegionBindings bindings,
            final int regionId,
            final int width,
            final int height,
            final byte[] pixels) {
        if (bindings.makerField == null
                || bindings.labelMapField == null
                || bindings.labelDataField == null
                || bindings.labelWidthField == null) {
            return false;
        }
        try {
            final Object maker = bindings.makerField.get(regionMap);
            if (maker == null) {
                return false;
            }
            final Object labelMap = bindings.labelMapField.get(maker);
            if (labelMap == null) {
                return false;
            }
            final short[] labels = (short[]) bindings.labelDataField.get(labelMap);
            final int labelStride = bindings.labelWidthField.getInt(labelMap);
            if (labels == null || labelStride < width) {
                return false;
            }
            final int required = Math.multiplyExact(labelStride, height);
            if (labels.length < required) {
                return false;
            }
            if (regionId < 0 || regionId > MAX_UNSIGNED_SHORT) {
                return true;
            }
            final short target = (short) regionId;
            if (labelStride == width) {
                final int total = width * height;
                for (int i = 0; i < total; i++) {
                    if (labels[i] == target) {
                        pixels[i] = WHITE_BYTE;
                    }
                }
            } else {
                for (int y = 0; y < height; y++) {
                    final int srcRow = y * labelStride;
                    final int dstRow = y * width;
                    for (int x = 0; x < width; x++) {
                        if (labels[srcRow + x] == target) {
                            pixels[dstRow + x] = WHITE_BYTE;
                        }
                    }
                }
            }
            return true;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    private static RegionBindings resolveRegionBindings(final Class<?> regionClass) {
        try {
            final MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            final MethodHandle width =
                    lookup.findVirtual(regionClass, REGION_WIDTH_METHOD, MethodType.methodType(int.class));
            final MethodHandle height =
                    lookup.findVirtual(regionClass, REGION_HEIGHT_METHOD, MethodType.methodType(int.class));
            final MethodHandle pixelAt = lookup.findVirtual(
                    regionClass, REGION_PIXEL_METHOD, MethodType.methodType(int.class, int.class, int.class));
            Field makerField = null;
            Field labelMapField = null;
            Field labelDataField = null;
            Field labelWidthField = null;
            try {
                final Field candidateMaker = HostHandleBinder.declaredField(regionClass, REGION_MAKER_FIELD);
                candidateMaker.setAccessible(true);
                final Field candidateLabelMap =
                        HostHandleBinder.declaredField(candidateMaker.getType(), MAKER_LABEL_MAP_FIELD);
                candidateLabelMap.setAccessible(true);
                final Field candidateData =
                        HostHandleBinder.declaredField(candidateLabelMap.getType(), LABEL_DATA_FIELD);
                final Field candidateWidth =
                        HostHandleBinder.declaredField(candidateLabelMap.getType(), LABEL_WIDTH_FIELD);
                candidateData.setAccessible(true);
                candidateWidth.setAccessible(true);
                if (candidateData.getType() == short[].class && candidateWidth.getType() == int.class) {
                    makerField = candidateMaker;
                    labelMapField = candidateLabelMap;
                    labelDataField = candidateData;
                    labelWidthField = candidateWidth;
                }
            } catch (final ReflectiveOperationException ignored) {
                // Fall back to virtual pixelAt invocation when host backing fields are absent.
            }
            return new RegionBindings(
                    width, height, pixelAt, makerField, labelMapField, labelDataField, labelWidthField);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private record PointBindings(MethodHandle ctor) {}

    private record RegionBindings(
            MethodHandle width,
            MethodHandle height,
            MethodHandle pixelAt,
            Field makerField,
            Field labelMapField,
            Field labelDataField,
            Field labelWidthField) {}
}
