package dev.turboism.plugin.modelimport3d.viewer;

/**
 * Specialized scanline triangle rasterizers for {@link SoftwareModelRenderer}.
 *
 * Uses inverse-depth culling ({@code curInvZ > zBuffer[pixelIdx]}) prior to reciprocal division
 * and dispatches to lean inner loops that interpolate only active mesh attributes.
 */
final class SoftwareTriangleRasterizer {

    private static final float INV_255 = 1.0f / 255.0f;

    private SoftwareTriangleRasterizer() {}

    static void rasterizeTriangle(
            SoftwareRendererBuffers.PreparedMesh pm,
            int g0,
            int g1,
            int g2,
            int l0,
            int l1,
            int l2,
            float cross,
            float minTriY,
            float maxTriY,
            int width,
            int height,
            SoftwareRendererBuffers buffers,
            int[] pixels,
            boolean isBlendPass,
            boolean isGeomMode) {
        int startY = Math.max(0, (int) Math.ceil(minTriY - 0.5f));
        int endY = Math.min(height - 1, (int) Math.floor(maxTriY - 0.5f));
        if (startY > endY) return;

        boolean hasColors = pm.hasColorsFor(l0, l1, l2);
        if (!isBlendPass && !pm.isMask) {
            if (isGeomMode) {
                rasterizeGeometryOpaqueFast(g0, g1, g2, cross, startY, endY, width, buffers, pixels);
                return;
            }
            if (!hasColors && !pm.hasEmissiveTex) {
                if (pm.baseTex != null) {
                    rasterizeOpaqueTexturedFast(
                            pm, g0, g1, g2, l0, l1, l2, cross, startY, endY, width, buffers, pixels);
                } else {
                    rasterizeOpaqueUntexturedFast(pm, g0, g1, g2, cross, startY, endY, width, buffers, pixels);
                }
                return;
            }
        } else if (isBlendPass && !isGeomMode && !pm.isMask && !hasColors && !pm.hasEmissiveTex) {
            if (pm.baseTex != null) {
                rasterizeBlendTexturedFast(pm, g0, g1, g2, l0, l1, l2, cross, startY, endY, width, buffers, pixels);
            } else {
                rasterizeBlendUntexturedFast(pm, g0, g1, g2, cross, startY, endY, width, buffers, pixels);
            }
            return;
        }

        rasterizeGeneral(
                pm,
                g0,
                g1,
                g2,
                l0,
                l1,
                l2,
                cross,
                startY,
                endY,
                width,
                buffers,
                pixels,
                isBlendPass,
                isGeomMode,
                hasColors);
    }

    private static void rasterizeOpaqueTexturedFast(
            SoftwareRendererBuffers.PreparedMesh pm,
            int g0,
            int g1,
            int g2,
            int l0,
            int l1,
            int l2,
            float cross,
            int startY,
            int endY,
            int width,
            SoftwareRendererBuffers buffers,
            int[] pixels) {
        float x0 = buffers.projX[g0], y0 = buffers.projY[g0];
        float x1 = buffers.projX[g1], y1 = buffers.projY[g1];
        float x2 = buffers.projX[g2], y2 = buffers.projY[g2];

        float invDet = 1.0f / cross;
        float dx10 = x1 - x0, dy10 = y1 - y0;
        float dx20 = x2 - x0, dy20 = y2 - y0;

        float invZ0 = buffers.projInvZ[g0];
        float invZ1 = buffers.projInvZ[g1];
        float invZ2 = buffers.projInvZ[g2];

        float dInvZ_dx = ((invZ1 - invZ0) * dy20 - (invZ2 - invZ0) * dy10) * invDet;
        float dInvZ_dy = ((invZ2 - invZ0) * dx10 - (invZ1 - invZ0) * dx20) * invDet;

        boolean hasUvs = pm.hasUvsFor(l0, l1, l2);
        float[] uvs = pm.uvs;
        float u0 = hasUvs ? uvs[2 * l0] : 0f;
        float v0 = hasUvs ? uvs[2 * l0 + 1] : 0f;
        float u1 = hasUvs ? uvs[2 * l1] : 0f;
        float v1 = hasUvs ? uvs[2 * l1 + 1] : 0f;
        float u2 = hasUvs ? uvs[2 * l2] : 0f;
        float v2 = hasUvs ? uvs[2 * l2 + 1] : 0f;

        float uInvZ0 = u0 * invZ0, uInvZ1 = u1 * invZ1, uInvZ2 = u2 * invZ2;
        float vInvZ0 = v0 * invZ0, vInvZ1 = v1 * invZ1, vInvZ2 = v2 * invZ2;

        float dUInvZ_dx = ((uInvZ1 - uInvZ0) * dy20 - (uInvZ2 - uInvZ0) * dy10) * invDet;
        float dUInvZ_dy = ((uInvZ2 - uInvZ0) * dx10 - (uInvZ1 - uInvZ0) * dx20) * invDet;

        float dVInvZ_dx = ((vInvZ1 - vInvZ0) * dy20 - (vInvZ2 - vInvZ0) * dy10) * invDet;
        float dVInvZ_dy = ((vInvZ2 - vInvZ0) * dx10 - (vInvZ1 - vInvZ0) * dx20) * invDet;

        float lLight0 = buffers.projLight[g0] * invZ0;
        float lLight1 = buffers.projLight[g1] * invZ1;
        float lLight2 = buffers.projLight[g2] * invZ2;

        float dLight_dx = ((lLight1 - lLight0) * dy20 - (lLight2 - lLight0) * dy10) * invDet;
        float dLight_dy = ((lLight2 - lLight0) * dx10 - (lLight1 - lLight0) * dx20) * invDet;

        float bfR = pm.bfR, bfG = pm.bfG, bfB = pm.bfB;
        float emR = pm.hasEmissive ? pm.efR : 0f;
        float emG = pm.hasEmissive ? pm.efG : 0f;
        float emB = pm.hasEmissive ? pm.efB : 0f;
        int[] baseTexArgb = pm.baseTexArgb;
        int baseTexW = pm.baseTexWidth;
        int baseTexH = pm.baseTexHeight;
        float[] zBuffer = buffers.zBuffer;

        for (int y = startY; y <= endY; y++) {
            float yMid = y + 0.5f;
            float xLeft = Float.POSITIVE_INFINITY;
            float xRight = Float.NEGATIVE_INFINITY;

            if ((y0 <= yMid && y1 > yMid) || (y1 <= yMid && y0 > yMid)) {
                float xInt = x0 + (yMid - y0) * dx10 / dy10;
                if (xInt < xLeft) xLeft = xInt;
                if (xInt > xRight) xRight = xInt;
            }
            if ((y1 <= yMid && y2 > yMid) || (y2 <= yMid && y1 > yMid)) {
                float xInt = x1 + (yMid - y1) * (x2 - x1) / (y2 - y1);
                if (xInt < xLeft) xLeft = xInt;
                if (xInt > xRight) xRight = xInt;
            }
            if ((y2 <= yMid && y0 > yMid) || (y0 <= yMid && y2 > yMid)) {
                float xInt = x2 + (yMid - y2) * (-dx20) / (-dy20);
                if (xInt < xLeft) xLeft = xInt;
                if (xInt > xRight) xRight = xInt;
            }

            if (xLeft > xRight) continue;

            int startX = Math.max(0, (int) Math.ceil(xLeft - 0.5f));
            int endX = Math.min(width - 1, (int) Math.floor(xRight - 0.5f));
            if (startX > endX) continue;

            float dx = (startX + 0.5f) - x0;
            float dy = yMid - y0;

            float curInvZ = invZ0 + dInvZ_dx * dx + dInvZ_dy * dy;
            float curUInvZ = uInvZ0 + dUInvZ_dx * dx + dUInvZ_dy * dy;
            float curVInvZ = vInvZ0 + dVInvZ_dx * dx + dVInvZ_dy * dy;
            float curLight = lLight0 + dLight_dx * dx + dLight_dy * dy;

            int pixelIdx = y * width + startX;

            for (int x = startX; x <= endX; x++, pixelIdx++) {
                if (curInvZ > zBuffer[pixelIdx]) {
                    float z = 1.0f / curInvZ;
                    float u = curUInvZ * z;
                    float v = curVInvZ * z;
                    float light = curLight * z;
                    if (light < 0f) light = 0f;
                    else if (light > 1.5f) light = 1.5f;

                    int texPixel = sampleTexture(baseTexArgb, baseTexW, baseTexH, u, v);
                    float texR = ((texPixel >>> 16) & 0xFF) * INV_255;
                    float texG = ((texPixel >>> 8) & 0xFF) * INV_255;
                    float texB = (texPixel & 0xFF) * INV_255;

                    int ir = (int) ((texR * bfR * light + emR) * 255.0f + 0.5f);
                    int ig = (int) ((texG * bfG * light + emG) * 255.0f + 0.5f);
                    int ib = (int) ((texB * bfB * light + emB) * 255.0f + 0.5f);
                    if (ir > 255) ir = 255;
                    else if (ir < 0) ir = 0;
                    if (ig > 255) ig = 255;
                    else if (ig < 0) ig = 0;
                    if (ib > 255) ib = 255;
                    else if (ib < 0) ib = 0;

                    zBuffer[pixelIdx] = curInvZ;
                    pixels[pixelIdx] = 0xFF000000 | (ir << 16) | (ig << 8) | ib;
                }

                curInvZ += dInvZ_dx;
                curUInvZ += dUInvZ_dx;
                curVInvZ += dVInvZ_dx;
                curLight += dLight_dx;
            }
        }
    }

    private static void rasterizeOpaqueUntexturedFast(
            SoftwareRendererBuffers.PreparedMesh pm,
            int g0,
            int g1,
            int g2,
            float cross,
            int startY,
            int endY,
            int width,
            SoftwareRendererBuffers buffers,
            int[] pixels) {
        float x0 = buffers.projX[g0], y0 = buffers.projY[g0];
        float x1 = buffers.projX[g1], y1 = buffers.projY[g1];
        float x2 = buffers.projX[g2], y2 = buffers.projY[g2];

        float invDet = 1.0f / cross;
        float dx10 = x1 - x0, dy10 = y1 - y0;
        float dx20 = x2 - x0, dy20 = y2 - y0;

        float invZ0 = buffers.projInvZ[g0];
        float invZ1 = buffers.projInvZ[g1];
        float invZ2 = buffers.projInvZ[g2];

        float dInvZ_dx = ((invZ1 - invZ0) * dy20 - (invZ2 - invZ0) * dy10) * invDet;
        float dInvZ_dy = ((invZ2 - invZ0) * dx10 - (invZ1 - invZ0) * dx20) * invDet;

        float lLight0 = buffers.projLight[g0] * invZ0;
        float lLight1 = buffers.projLight[g1] * invZ1;
        float lLight2 = buffers.projLight[g2] * invZ2;

        float dLight_dx = ((lLight1 - lLight0) * dy20 - (lLight2 - lLight0) * dy10) * invDet;
        float dLight_dy = ((lLight2 - lLight0) * dx10 - (lLight1 - lLight0) * dx20) * invDet;

        float bfR = pm.bfR, bfG = pm.bfG, bfB = pm.bfB;
        float emR = pm.hasEmissive ? pm.efR : 0f;
        float emG = pm.hasEmissive ? pm.efG : 0f;
        float emB = pm.hasEmissive ? pm.efB : 0f;
        float[] zBuffer = buffers.zBuffer;

        for (int y = startY; y <= endY; y++) {
            float yMid = y + 0.5f;
            float xLeft = Float.POSITIVE_INFINITY;
            float xRight = Float.NEGATIVE_INFINITY;

            if ((y0 <= yMid && y1 > yMid) || (y1 <= yMid && y0 > yMid)) {
                float xInt = x0 + (yMid - y0) * dx10 / dy10;
                if (xInt < xLeft) xLeft = xInt;
                if (xInt > xRight) xRight = xInt;
            }
            if ((y1 <= yMid && y2 > yMid) || (y2 <= yMid && y1 > yMid)) {
                float xInt = x1 + (yMid - y1) * (x2 - x1) / (y2 - y1);
                if (xInt < xLeft) xLeft = xInt;
                if (xInt > xRight) xRight = xInt;
            }
            if ((y2 <= yMid && y0 > yMid) || (y0 <= yMid && y2 > yMid)) {
                float xInt = x2 + (yMid - y2) * (-dx20) / (-dy20);
                if (xInt < xLeft) xLeft = xInt;
                if (xInt > xRight) xRight = xInt;
            }

            if (xLeft > xRight) continue;

            int startX = Math.max(0, (int) Math.ceil(xLeft - 0.5f));
            int endX = Math.min(width - 1, (int) Math.floor(xRight - 0.5f));
            if (startX > endX) continue;

            float dx = (startX + 0.5f) - x0;
            float dy = yMid - y0;

            float curInvZ = invZ0 + dInvZ_dx * dx + dInvZ_dy * dy;
            float curLight = lLight0 + dLight_dx * dx + dLight_dy * dy;

            int pixelIdx = y * width + startX;

            for (int x = startX; x <= endX; x++, pixelIdx++) {
                if (curInvZ > zBuffer[pixelIdx]) {
                    float z = 1.0f / curInvZ;
                    float light = curLight * z;
                    if (light < 0f) light = 0f;
                    else if (light > 1.5f) light = 1.5f;

                    int ir = (int) ((bfR * light + emR) * 255.0f + 0.5f);
                    int ig = (int) ((bfG * light + emG) * 255.0f + 0.5f);
                    int ib = (int) ((bfB * light + emB) * 255.0f + 0.5f);
                    if (ir > 255) ir = 255;
                    else if (ir < 0) ir = 0;
                    if (ig > 255) ig = 255;
                    else if (ig < 0) ig = 0;
                    if (ib > 255) ib = 255;
                    else if (ib < 0) ib = 0;

                    zBuffer[pixelIdx] = curInvZ;
                    pixels[pixelIdx] = 0xFF000000 | (ir << 16) | (ig << 8) | ib;
                }

                curInvZ += dInvZ_dx;
                curLight += dLight_dx;
            }
        }
    }

    private static void rasterizeGeometryOpaqueFast(
            int g0,
            int g1,
            int g2,
            float cross,
            int startY,
            int endY,
            int width,
            SoftwareRendererBuffers buffers,
            int[] pixels) {
        float x0 = buffers.projX[g0], y0 = buffers.projY[g0];
        float x1 = buffers.projX[g1], y1 = buffers.projY[g1];
        float x2 = buffers.projX[g2], y2 = buffers.projY[g2];

        float invDet = 1.0f / cross;
        float dx10 = x1 - x0, dy10 = y1 - y0;
        float dx20 = x2 - x0, dy20 = y2 - y0;

        float invZ0 = buffers.projInvZ[g0];
        float invZ1 = buffers.projInvZ[g1];
        float invZ2 = buffers.projInvZ[g2];

        float dInvZ_dx = ((invZ1 - invZ0) * dy20 - (invZ2 - invZ0) * dy10) * invDet;
        float dInvZ_dy = ((invZ2 - invZ0) * dx10 - (invZ1 - invZ0) * dx20) * invDet;

        float lLight0 = buffers.projLight[g0] * invZ0;
        float lLight1 = buffers.projLight[g1] * invZ1;
        float lLight2 = buffers.projLight[g2] * invZ2;

        float dLight_dx = ((lLight1 - lLight0) * dy20 - (lLight2 - lLight0) * dy10) * invDet;
        float dLight_dy = ((lLight2 - lLight0) * dx10 - (lLight1 - lLight0) * dx20) * invDet;

        float[] zBuffer = buffers.zBuffer;

        for (int y = startY; y <= endY; y++) {
            float yMid = y + 0.5f;
            float xLeft = Float.POSITIVE_INFINITY;
            float xRight = Float.NEGATIVE_INFINITY;

            if ((y0 <= yMid && y1 > yMid) || (y1 <= yMid && y0 > yMid)) {
                float xInt = x0 + (yMid - y0) * dx10 / dy10;
                if (xInt < xLeft) xLeft = xInt;
                if (xInt > xRight) xRight = xInt;
            }
            if ((y1 <= yMid && y2 > yMid) || (y2 <= yMid && y1 > yMid)) {
                float xInt = x1 + (yMid - y1) * (x2 - x1) / (y2 - y1);
                if (xInt < xLeft) xLeft = xInt;
                if (xInt > xRight) xRight = xInt;
            }
            if ((y2 <= yMid && y0 > yMid) || (y0 <= yMid && y2 > yMid)) {
                float xInt = x2 + (yMid - y2) * (-dx20) / (-dy20);
                if (xInt < xLeft) xLeft = xInt;
                if (xInt > xRight) xRight = xInt;
            }

            if (xLeft > xRight) continue;

            int startX = Math.max(0, (int) Math.ceil(xLeft - 0.5f));
            int endX = Math.min(width - 1, (int) Math.floor(xRight - 0.5f));
            if (startX > endX) continue;

            float dx = (startX + 0.5f) - x0;
            float dy = yMid - y0;

            float curInvZ = invZ0 + dInvZ_dx * dx + dInvZ_dy * dy;
            float curLight = lLight0 + dLight_dx * dx + dLight_dy * dy;

            int pixelIdx = y * width + startX;

            for (int x = startX; x <= endX; x++, pixelIdx++) {
                if (curInvZ > zBuffer[pixelIdx]) {
                    float z = 1.0f / curInvZ;
                    float light = curLight * z;
                    if (light < 0f) light = 0f;
                    else if (light > 1.5f) light = 1.5f;

                    int gray = (int) ((0.70f * light) * 255.0f + 0.5f);
                    if (gray > 255) gray = 255;
                    else if (gray < 0) gray = 0;

                    zBuffer[pixelIdx] = curInvZ;
                    pixels[pixelIdx] = 0xFF000000 | (gray << 16) | (gray << 8) | gray;
                }

                curInvZ += dInvZ_dx;
                curLight += dLight_dx;
            }
        }
    }

    private static void rasterizeBlendTexturedFast(
            SoftwareRendererBuffers.PreparedMesh pm,
            int g0,
            int g1,
            int g2,
            int l0,
            int l1,
            int l2,
            float cross,
            int startY,
            int endY,
            int width,
            SoftwareRendererBuffers buffers,
            int[] pixels) {
        float x0 = buffers.projX[g0], y0 = buffers.projY[g0];
        float x1 = buffers.projX[g1], y1 = buffers.projY[g1];
        float x2 = buffers.projX[g2], y2 = buffers.projY[g2];

        float invDet = 1.0f / cross;
        float dx10 = x1 - x0, dy10 = y1 - y0;
        float dx20 = x2 - x0, dy20 = y2 - y0;

        float invZ0 = buffers.projInvZ[g0];
        float invZ1 = buffers.projInvZ[g1];
        float invZ2 = buffers.projInvZ[g2];

        float dInvZ_dx = ((invZ1 - invZ0) * dy20 - (invZ2 - invZ0) * dy10) * invDet;
        float dInvZ_dy = ((invZ2 - invZ0) * dx10 - (invZ1 - invZ0) * dx20) * invDet;

        boolean hasUvs = pm.hasUvsFor(l0, l1, l2);
        float[] uvs = pm.uvs;
        float u0 = hasUvs ? uvs[2 * l0] : 0f;
        float v0 = hasUvs ? uvs[2 * l0 + 1] : 0f;
        float u1 = hasUvs ? uvs[2 * l1] : 0f;
        float v1 = hasUvs ? uvs[2 * l1 + 1] : 0f;
        float u2 = hasUvs ? uvs[2 * l2] : 0f;
        float v2 = hasUvs ? uvs[2 * l2 + 1] : 0f;

        float uInvZ0 = u0 * invZ0, uInvZ1 = u1 * invZ1, uInvZ2 = u2 * invZ2;
        float vInvZ0 = v0 * invZ0, vInvZ1 = v1 * invZ1, vInvZ2 = v2 * invZ2;

        float dUInvZ_dx = ((uInvZ1 - uInvZ0) * dy20 - (uInvZ2 - uInvZ0) * dy10) * invDet;
        float dUInvZ_dy = ((uInvZ2 - uInvZ0) * dx10 - (uInvZ1 - uInvZ0) * dx20) * invDet;

        float dVInvZ_dx = ((vInvZ1 - vInvZ0) * dy20 - (vInvZ2 - vInvZ0) * dy10) * invDet;
        float dVInvZ_dy = ((vInvZ2 - vInvZ0) * dx10 - (vInvZ1 - vInvZ0) * dx20) * invDet;

        float lLight0 = buffers.projLight[g0] * invZ0;
        float lLight1 = buffers.projLight[g1] * invZ1;
        float lLight2 = buffers.projLight[g2] * invZ2;

        float dLight_dx = ((lLight1 - lLight0) * dy20 - (lLight2 - lLight0) * dy10) * invDet;
        float dLight_dy = ((lLight2 - lLight0) * dx10 - (lLight1 - lLight0) * dx20) * invDet;

        float bfR = pm.bfR, bfG = pm.bfG, bfB = pm.bfB, bfA = pm.bfA;
        float emR = pm.hasEmissive ? pm.efR : 0f;
        float emG = pm.hasEmissive ? pm.efG : 0f;
        float emB = pm.hasEmissive ? pm.efB : 0f;
        boolean useMaterialBlendAlpha = pm.useMaterialBlendAlpha;
        float defaultOpacity = pm.defaultOpacity;
        int[] baseTexArgb = pm.baseTexArgb;
        int baseTexW = pm.baseTexWidth;
        int baseTexH = pm.baseTexHeight;
        float[] zBuffer = buffers.zBuffer;

        for (int y = startY; y <= endY; y++) {
            float yMid = y + 0.5f;
            float xLeft = Float.POSITIVE_INFINITY;
            float xRight = Float.NEGATIVE_INFINITY;

            if ((y0 <= yMid && y1 > yMid) || (y1 <= yMid && y0 > yMid)) {
                float xInt = x0 + (yMid - y0) * dx10 / dy10;
                if (xInt < xLeft) xLeft = xInt;
                if (xInt > xRight) xRight = xInt;
            }
            if ((y1 <= yMid && y2 > yMid) || (y2 <= yMid && y1 > yMid)) {
                float xInt = x1 + (yMid - y1) * (x2 - x1) / (y2 - y1);
                if (xInt < xLeft) xLeft = xInt;
                if (xInt > xRight) xRight = xInt;
            }
            if ((y2 <= yMid && y0 > yMid) || (y0 <= yMid && y2 > yMid)) {
                float xInt = x2 + (yMid - y2) * (-dx20) / (-dy20);
                if (xInt < xLeft) xLeft = xInt;
                if (xInt > xRight) xRight = xInt;
            }

            if (xLeft > xRight) continue;

            int startX = Math.max(0, (int) Math.ceil(xLeft - 0.5f));
            int endX = Math.min(width - 1, (int) Math.floor(xRight - 0.5f));
            if (startX > endX) continue;

            float dx = (startX + 0.5f) - x0;
            float dy = yMid - y0;

            float curInvZ = invZ0 + dInvZ_dx * dx + dInvZ_dy * dy;
            float curUInvZ = uInvZ0 + dUInvZ_dx * dx + dUInvZ_dy * dy;
            float curVInvZ = vInvZ0 + dVInvZ_dx * dx + dVInvZ_dy * dy;
            float curLight = lLight0 + dLight_dx * dx + dLight_dy * dy;

            int pixelIdx = y * width + startX;

            for (int x = startX; x <= endX; x++, pixelIdx++) {
                if (curInvZ > zBuffer[pixelIdx]) {
                    float z = 1.0f / curInvZ;
                    float u = curUInvZ * z;
                    float v = curVInvZ * z;
                    int texPixel = sampleTexture(baseTexArgb, baseTexW, baseTexH, u, v);
                    float baseA = useMaterialBlendAlpha
                            ? (((texPixel >>> 24) & 0xFF) * INV_255) * bfA * defaultOpacity
                            : defaultOpacity;
                    if (baseA > 0.001f) {
                        float light = curLight * z;
                        if (light < 0f) light = 0f;
                        else if (light > 1.5f) light = 1.5f;

                        float texR = ((texPixel >>> 16) & 0xFF) * INV_255;
                        float texG = ((texPixel >>> 8) & 0xFF) * INV_255;
                        float texB = (texPixel & 0xFF) * INV_255;

                        int ir = (int) ((texR * bfR * light + emR) * 255.0f + 0.5f);
                        int ig = (int) ((texG * bfG * light + emG) * 255.0f + 0.5f);
                        int ib = (int) ((texB * bfB * light + emB) * 255.0f + 0.5f);
                        if (ir > 255) ir = 255;
                        else if (ir < 0) ir = 0;
                        if (ig > 255) ig = 255;
                        else if (ig < 0) ig = 0;
                        if (ib > 255) ib = 255;
                        else if (ib < 0) ib = 0;

                        float alpha = Math.min(1.0f, baseA);
                        float invAlpha = 1.0f - alpha;
                        int dst = pixels[pixelIdx];
                        int dstR = (dst >>> 16) & 0xFF;
                        int dstG = (dst >>> 8) & 0xFF;
                        int dstB = dst & 0xFF;

                        int outR = (int) (ir * alpha + dstR * invAlpha + 0.5f);
                        int outG = (int) (ig * alpha + dstG * invAlpha + 0.5f);
                        int outB = (int) (ib * alpha + dstB * invAlpha + 0.5f);
                        if (outR > 255) outR = 255;
                        if (outG > 255) outG = 255;
                        if (outB > 255) outB = 255;

                        pixels[pixelIdx] = 0xFF000000 | (outR << 16) | (outG << 8) | outB;
                    }
                }

                curInvZ += dInvZ_dx;
                curUInvZ += dUInvZ_dx;
                curVInvZ += dVInvZ_dx;
                curLight += dLight_dx;
            }
        }
    }

    private static void rasterizeBlendUntexturedFast(
            SoftwareRendererBuffers.PreparedMesh pm,
            int g0,
            int g1,
            int g2,
            float cross,
            int startY,
            int endY,
            int width,
            SoftwareRendererBuffers buffers,
            int[] pixels) {
        float baseA = (pm.useMaterialBlendAlpha ? pm.bfA : 1.0f) * pm.defaultOpacity;
        if (baseA <= 0.001f) return;
        float alpha = Math.min(1.0f, baseA);
        float invAlpha = 1.0f - alpha;

        float x0 = buffers.projX[g0], y0 = buffers.projY[g0];
        float x1 = buffers.projX[g1], y1 = buffers.projY[g1];
        float x2 = buffers.projX[g2], y2 = buffers.projY[g2];

        float invDet = 1.0f / cross;
        float dx10 = x1 - x0, dy10 = y1 - y0;
        float dx20 = x2 - x0, dy20 = y2 - y0;

        float invZ0 = buffers.projInvZ[g0];
        float invZ1 = buffers.projInvZ[g1];
        float invZ2 = buffers.projInvZ[g2];

        float dInvZ_dx = ((invZ1 - invZ0) * dy20 - (invZ2 - invZ0) * dy10) * invDet;
        float dInvZ_dy = ((invZ2 - invZ0) * dx10 - (invZ1 - invZ0) * dx20) * invDet;

        float lLight0 = buffers.projLight[g0] * invZ0;
        float lLight1 = buffers.projLight[g1] * invZ1;
        float lLight2 = buffers.projLight[g2] * invZ2;

        float dLight_dx = ((lLight1 - lLight0) * dy20 - (lLight2 - lLight0) * dy10) * invDet;
        float dLight_dy = ((lLight2 - lLight0) * dx10 - (lLight1 - lLight0) * dx20) * invDet;

        float bfR = pm.bfR, bfG = pm.bfG, bfB = pm.bfB;
        float emR = pm.hasEmissive ? pm.efR : 0f;
        float emG = pm.hasEmissive ? pm.efG : 0f;
        float emB = pm.hasEmissive ? pm.efB : 0f;
        float[] zBuffer = buffers.zBuffer;

        for (int y = startY; y <= endY; y++) {
            float yMid = y + 0.5f;
            float xLeft = Float.POSITIVE_INFINITY;
            float xRight = Float.NEGATIVE_INFINITY;

            if ((y0 <= yMid && y1 > yMid) || (y1 <= yMid && y0 > yMid)) {
                float xInt = x0 + (yMid - y0) * dx10 / dy10;
                if (xInt < xLeft) xLeft = xInt;
                if (xInt > xRight) xRight = xInt;
            }
            if ((y1 <= yMid && y2 > yMid) || (y2 <= yMid && y1 > yMid)) {
                float xInt = x1 + (yMid - y1) * (x2 - x1) / (y2 - y1);
                if (xInt < xLeft) xLeft = xInt;
                if (xInt > xRight) xRight = xInt;
            }
            if ((y2 <= yMid && y0 > yMid) || (y0 <= yMid && y2 > yMid)) {
                float xInt = x2 + (yMid - y2) * (-dx20) / (-dy20);
                if (xInt < xLeft) xLeft = xInt;
                if (xInt > xRight) xRight = xInt;
            }

            if (xLeft > xRight) continue;

            int startX = Math.max(0, (int) Math.ceil(xLeft - 0.5f));
            int endX = Math.min(width - 1, (int) Math.floor(xRight - 0.5f));
            if (startX > endX) continue;

            float dx = (startX + 0.5f) - x0;
            float dy = yMid - y0;

            float curInvZ = invZ0 + dInvZ_dx * dx + dInvZ_dy * dy;
            float curLight = lLight0 + dLight_dx * dx + dLight_dy * dy;

            int pixelIdx = y * width + startX;

            for (int x = startX; x <= endX; x++, pixelIdx++) {
                if (curInvZ > zBuffer[pixelIdx]) {
                    float z = 1.0f / curInvZ;
                    float light = curLight * z;
                    if (light < 0f) light = 0f;
                    else if (light > 1.5f) light = 1.5f;

                    int ir = (int) ((bfR * light + emR) * 255.0f + 0.5f);
                    int ig = (int) ((bfG * light + emG) * 255.0f + 0.5f);
                    int ib = (int) ((bfB * light + emB) * 255.0f + 0.5f);
                    if (ir > 255) ir = 255;
                    else if (ir < 0) ir = 0;
                    if (ig > 255) ig = 255;
                    else if (ig < 0) ig = 0;
                    if (ib > 255) ib = 255;
                    else if (ib < 0) ib = 0;

                    int dst = pixels[pixelIdx];
                    int dstR = (dst >>> 16) & 0xFF;
                    int dstG = (dst >>> 8) & 0xFF;
                    int dstB = dst & 0xFF;

                    int outR = (int) (ir * alpha + dstR * invAlpha + 0.5f);
                    int outG = (int) (ig * alpha + dstG * invAlpha + 0.5f);
                    int outB = (int) (ib * alpha + dstB * invAlpha + 0.5f);
                    if (outR > 255) outR = 255;
                    if (outG > 255) outG = 255;
                    if (outB > 255) outB = 255;

                    pixels[pixelIdx] = 0xFF000000 | (outR << 16) | (outG << 8) | outB;
                }

                curInvZ += dInvZ_dx;
                curLight += dLight_dx;
            }
        }
    }

    private static void rasterizeGeneral(
            SoftwareRendererBuffers.PreparedMesh pm,
            int g0,
            int g1,
            int g2,
            int l0,
            int l1,
            int l2,
            float cross,
            int startY,
            int endY,
            int width,
            SoftwareRendererBuffers buffers,
            int[] pixels,
            boolean isBlendPass,
            boolean isGeomMode,
            boolean hasColors) {
        float x0 = buffers.projX[g0], y0 = buffers.projY[g0];
        float x1 = buffers.projX[g1], y1 = buffers.projY[g1];
        float x2 = buffers.projX[g2], y2 = buffers.projY[g2];

        float invDet = 1.0f / cross;
        float dx10 = x1 - x0, dy10 = y1 - y0;
        float dx20 = x2 - x0, dy20 = y2 - y0;

        float invZ0 = buffers.projInvZ[g0];
        float invZ1 = buffers.projInvZ[g1];
        float invZ2 = buffers.projInvZ[g2];

        float dInvZ_dx = ((invZ1 - invZ0) * dy20 - (invZ2 - invZ0) * dy10) * invDet;
        float dInvZ_dy = ((invZ2 - invZ0) * dx10 - (invZ1 - invZ0) * dx20) * invDet;

        boolean hasBaseTex = pm.baseTex != null;
        boolean hasEmissiveTex = pm.hasEmissiveTex;
        boolean needBaseUvs = hasBaseTex || hasEmissiveTex;

        float uInvZ0 = 0f, dUInvZ_dx = 0f, dUInvZ_dy = 0f;
        float vInvZ0 = 0f, dVInvZ_dx = 0f, dVInvZ_dy = 0f;
        float u0 = 0f, v0 = 0f, u1 = 0f, v1 = 0f, u2 = 0f, v2 = 0f;
        if (needBaseUvs) {
            boolean hasUvs = pm.hasUvsFor(l0, l1, l2);
            if (hasUvs) {
                float[] uvs = pm.uvs;
                u0 = uvs[2 * l0];
                v0 = uvs[2 * l0 + 1];
                u1 = uvs[2 * l1];
                v1 = uvs[2 * l1 + 1];
                u2 = uvs[2 * l2];
                v2 = uvs[2 * l2 + 1];
            }
            uInvZ0 = u0 * invZ0;
            float uInvZ1 = u1 * invZ1;
            float uInvZ2 = u2 * invZ2;
            vInvZ0 = v0 * invZ0;
            float vInvZ1 = v1 * invZ1;
            float vInvZ2 = v2 * invZ2;

            dUInvZ_dx = ((uInvZ1 - uInvZ0) * dy20 - (uInvZ2 - uInvZ0) * dy10) * invDet;
            dUInvZ_dy = ((uInvZ2 - uInvZ0) * dx10 - (uInvZ1 - uInvZ0) * dx20) * invDet;

            dVInvZ_dx = ((vInvZ1 - vInvZ0) * dy20 - (vInvZ2 - vInvZ0) * dy10) * invDet;
            dVInvZ_dy = ((vInvZ2 - vInvZ0) * dx10 - (vInvZ1 - vInvZ0) * dx20) * invDet;
        }

        boolean hasSeparateEmissiveUvs = hasEmissiveTex && pm.hasEmissiveUvsFor(l0, l1, l2);
        float euInvZ0 = 0f, dEUInvZ_dx = 0f, dEUInvZ_dy = 0f;
        float evInvZ0 = 0f, dEVInvZ_dx = 0f, dEVInvZ_dy = 0f;
        if (hasSeparateEmissiveUvs) {
            float[] emissiveUvs = pm.emissiveUvs;
            float eu0 = emissiveUvs[2 * l0];
            float ev0 = emissiveUvs[2 * l0 + 1];
            float eu1 = emissiveUvs[2 * l1];
            float ev1 = emissiveUvs[2 * l1 + 1];
            float eu2 = emissiveUvs[2 * l2];
            float ev2 = emissiveUvs[2 * l2 + 1];

            euInvZ0 = eu0 * invZ0;
            float euInvZ1 = eu1 * invZ1;
            float euInvZ2 = eu2 * invZ2;
            evInvZ0 = ev0 * invZ0;
            float evInvZ1 = ev1 * invZ1;
            float evInvZ2 = ev2 * invZ2;

            dEUInvZ_dx = ((euInvZ1 - euInvZ0) * dy20 - (euInvZ2 - euInvZ0) * dy10) * invDet;
            dEUInvZ_dy = ((euInvZ2 - euInvZ0) * dx10 - (euInvZ1 - euInvZ0) * dx20) * invDet;

            dEVInvZ_dx = ((evInvZ1 - evInvZ0) * dy20 - (evInvZ2 - evInvZ0) * dy10) * invDet;
            dEVInvZ_dy = ((evInvZ2 - evInvZ0) * dx10 - (evInvZ1 - evInvZ0) * dx20) * invDet;
        }

        float lLight0 = buffers.projLight[g0] * invZ0;
        float lLight1 = buffers.projLight[g1] * invZ1;
        float lLight2 = buffers.projLight[g2] * invZ2;

        float dLight_dx = ((lLight1 - lLight0) * dy20 - (lLight2 - lLight0) * dy10) * invDet;
        float dLight_dy = ((lLight2 - lLight0) * dx10 - (lLight1 - lLight0) * dx20) * invDet;

        float cr0 = 0f, cg0 = 0f, cb0 = 0f, ca0 = 0f;
        float dCR_dx = 0f, dCR_dy = 0f;
        float dCG_dx = 0f, dCG_dy = 0f;
        float dCB_dx = 0f, dCB_dy = 0f;
        float dCA_dx = 0f, dCA_dy = 0f;
        if (hasColors) {
            float[] colors = pm.colors;
            cr0 = colors[4 * l0] * invZ0;
            cg0 = colors[4 * l0 + 1] * invZ0;
            cb0 = colors[4 * l0 + 2] * invZ0;
            ca0 = colors[4 * l0 + 3] * invZ0;

            float cr1 = colors[4 * l1] * invZ1;
            float cg1 = colors[4 * l1 + 1] * invZ1;
            float cb1 = colors[4 * l1 + 2] * invZ1;
            float ca1 = colors[4 * l1 + 3] * invZ1;

            float cr2 = colors[4 * l2] * invZ2;
            float cg2 = colors[4 * l2 + 1] * invZ2;
            float cb2 = colors[4 * l2 + 2] * invZ2;
            float ca2 = colors[4 * l2 + 3] * invZ2;

            dCR_dx = ((cr1 - cr0) * dy20 - (cr2 - cr0) * dy10) * invDet;
            dCR_dy = ((cr2 - cr0) * dx10 - (cr1 - cr0) * dx20) * invDet;

            dCG_dx = ((cg1 - cg0) * dy20 - (cg2 - cg0) * dy10) * invDet;
            dCG_dy = ((cg2 - cg0) * dx10 - (cg1 - cg0) * dx20) * invDet;

            dCB_dx = ((cb1 - cb0) * dy20 - (cb2 - cb0) * dy10) * invDet;
            dCB_dy = ((cb2 - cb0) * dx10 - (cb1 - cb0) * dx20) * invDet;

            dCA_dx = ((ca1 - ca0) * dy20 - (ca2 - ca0) * dy10) * invDet;
            dCA_dy = ((ca2 - ca0) * dx10 - (ca1 - ca0) * dx20) * invDet;
        }

        float bfR = pm.bfR, bfG = pm.bfG, bfB = pm.bfB, bfA = pm.bfA;
        float efR = pm.efR, efG = pm.efG, efB = pm.efB;
        boolean hasEmissive = pm.hasEmissive;
        boolean isMask = pm.isMask;
        float alphaCutoff = pm.alphaCutoff;
        boolean useMaterialBlendAlpha = pm.useMaterialBlendAlpha;
        float defaultOpacity = pm.defaultOpacity;

        int[] baseTexArgb = pm.baseTexArgb;
        int baseTexW = pm.baseTexWidth;
        int baseTexH = pm.baseTexHeight;
        int[] emissiveTexArgb = pm.emissiveTexArgb;
        int emissiveTexW = pm.emissiveTexWidth;
        int emissiveTexH = pm.emissiveTexHeight;
        float[] zBuffer = buffers.zBuffer;

        for (int y = startY; y <= endY; y++) {
            float yMid = y + 0.5f;

            float xLeft = Float.POSITIVE_INFINITY;
            float xRight = Float.NEGATIVE_INFINITY;

            if ((y0 <= yMid && y1 > yMid) || (y1 <= yMid && y0 > yMid)) {
                float xInt = x0 + (yMid - y0) * dx10 / dy10;
                if (xInt < xLeft) xLeft = xInt;
                if (xInt > xRight) xRight = xInt;
            }
            if ((y1 <= yMid && y2 > yMid) || (y2 <= yMid && y1 > yMid)) {
                float xInt = x1 + (yMid - y1) * (x2 - x1) / (y2 - y1);
                if (xInt < xLeft) xLeft = xInt;
                if (xInt > xRight) xRight = xInt;
            }
            if ((y2 <= yMid && y0 > yMid) || (y0 <= yMid && y2 > yMid)) {
                float xInt = x2 + (yMid - y2) * (-dx20) / (-dy20);
                if (xInt < xLeft) xLeft = xInt;
                if (xInt > xRight) xRight = xInt;
            }

            if (xLeft > xRight) continue;

            int startX = Math.max(0, (int) Math.ceil(xLeft - 0.5f));
            int endX = Math.min(width - 1, (int) Math.floor(xRight - 0.5f));
            if (startX > endX) continue;

            float dx = (startX + 0.5f) - x0;
            float dy = yMid - y0;

            float curInvZ = invZ0 + dInvZ_dx * dx + dInvZ_dy * dy;
            float curUInvZ = needBaseUvs ? (uInvZ0 + dUInvZ_dx * dx + dUInvZ_dy * dy) : 0f;
            float curVInvZ = needBaseUvs ? (vInvZ0 + dVInvZ_dx * dx + dVInvZ_dy * dy) : 0f;
            float curEUInvZ = hasSeparateEmissiveUvs ? (euInvZ0 + dEUInvZ_dx * dx + dEUInvZ_dy * dy) : 0f;
            float curEVInvZ = hasSeparateEmissiveUvs ? (evInvZ0 + dEVInvZ_dx * dx + dEVInvZ_dy * dy) : 0f;
            float curLight = lLight0 + dLight_dx * dx + dLight_dy * dy;

            float curCR = hasColors ? (cr0 + dCR_dx * dx + dCR_dy * dy) : 0f;
            float curCG = hasColors ? (cg0 + dCG_dx * dx + dCG_dy * dy) : 0f;
            float curCB = hasColors ? (cb0 + dCB_dx * dx + dCB_dy * dy) : 0f;
            float curCA = hasColors ? (ca0 + dCA_dx * dx + dCA_dy * dy) : 0f;

            int pixelIdx = y * width + startX;

            for (int x = startX; x <= endX; x++, pixelIdx++) {
                if (curInvZ > zBuffer[pixelIdx]) {
                    float z = 1.0f / curInvZ;
                    float light = curLight * z;
                    if (light < 0f) light = 0f;
                    else if (light > 1.5f) light = 1.5f;

                    float vertR = 1.0f, vertG = 1.0f, vertB = 1.0f, vertA = 1.0f;
                    if (hasColors) {
                        vertR = Math.max(0f, Math.min(1f, curCR * z));
                        vertG = Math.max(0f, Math.min(1f, curCG * z));
                        vertB = Math.max(0f, Math.min(1f, curCB * z));
                        vertA = Math.max(0f, Math.min(1f, curCA * z));
                    }

                    float u = 0f, v = 0f;
                    if (needBaseUvs) {
                        u = curUInvZ * z;
                        v = curVInvZ * z;
                    }

                    float texR = 1.0f, texG = 1.0f, texB = 1.0f, texA = 1.0f;
                    if (hasBaseTex) {
                        int texPixel = sampleTexture(baseTexArgb, baseTexW, baseTexH, u, v);
                        texA = ((texPixel >>> 24) & 0xFF) * INV_255;
                        texR = ((texPixel >>> 16) & 0xFF) * INV_255;
                        texG = ((texPixel >>> 8) & 0xFF) * INV_255;
                        texB = (texPixel & 0xFF) * INV_255;
                    }

                    float baseA = texA * bfA * vertA;
                    if (!isMask || baseA >= alphaCutoff) {
                        float baseR, baseG, baseB;
                        if (isGeomMode) {
                            baseR = 0.70f;
                            baseG = 0.70f;
                            baseB = 0.70f;
                        } else {
                            baseR = texR * bfR * vertR;
                            baseG = texG * bfG * vertG;
                            baseB = texB * bfB * vertB;
                        }

                        float emR = 0f, emG = 0f, emB = 0f;
                        if (hasEmissive) {
                            if (hasEmissiveTex) {
                                float eu = hasSeparateEmissiveUvs ? (curEUInvZ * z) : u;
                                float ev = hasSeparateEmissiveUvs ? (curEVInvZ * z) : v;
                                int emPixel = sampleTexture(emissiveTexArgb, emissiveTexW, emissiveTexH, eu, ev);
                                emR = efR * (((emPixel >>> 16) & 0xFF) * INV_255);
                                emG = efG * (((emPixel >>> 8) & 0xFF) * INV_255);
                                emB = efB * ((emPixel & 0xFF) * INV_255);
                            } else {
                                emR = efR;
                                emG = efG;
                                emB = efB;
                            }
                        }

                        int ir = (int) ((baseR * light + emR) * 255.0f + 0.5f);
                        int ig = (int) ((baseG * light + emG) * 255.0f + 0.5f);
                        int ib = (int) ((baseB * light + emB) * 255.0f + 0.5f);
                        if (ir > 255) ir = 255;
                        else if (ir < 0) ir = 0;
                        if (ig > 255) ig = 255;
                        else if (ig < 0) ig = 0;
                        if (ib > 255) ib = 255;
                        else if (ib < 0) ib = 0;

                        if (isBlendPass) {
                            float blendA = (useMaterialBlendAlpha ? baseA : 1.0f) * defaultOpacity;
                            if (blendA > 0.001f) {
                                float alpha = Math.min(1.0f, blendA);
                                float invAlpha = 1.0f - alpha;
                                int dst = pixels[pixelIdx];
                                int dstR = (dst >>> 16) & 0xFF;
                                int dstG = (dst >>> 8) & 0xFF;
                                int dstB = dst & 0xFF;

                                int outR = (int) (ir * alpha + dstR * invAlpha + 0.5f);
                                int outG = (int) (ig * alpha + dstG * invAlpha + 0.5f);
                                int outB = (int) (ib * alpha + dstB * invAlpha + 0.5f);
                                if (outR > 255) outR = 255;
                                if (outG > 255) outG = 255;
                                if (outB > 255) outB = 255;

                                pixels[pixelIdx] = 0xFF000000 | (outR << 16) | (outG << 8) | outB;
                            }
                        } else {
                            zBuffer[pixelIdx] = curInvZ;
                            pixels[pixelIdx] = 0xFF000000 | (ir << 16) | (ig << 8) | ib;
                        }
                    }
                }

                curInvZ += dInvZ_dx;
                curLight += dLight_dx;
                if (needBaseUvs) {
                    curUInvZ += dUInvZ_dx;
                    curVInvZ += dVInvZ_dx;
                }
                if (hasSeparateEmissiveUvs) {
                    curEUInvZ += dEUInvZ_dx;
                    curEVInvZ += dEVInvZ_dx;
                }
                if (hasColors) {
                    curCR += dCR_dx;
                    curCG += dCG_dx;
                    curCB += dCB_dx;
                    curCA += dCA_dx;
                }
            }
        }
    }

    private static int sampleTexture(int[] argb, int w, int h, float u, float v) {
        float uWrap = u >= 0f && u < 1f ? u : u - (float) Math.floor(u);
        float vWrap = v >= 0f && v < 1f ? v : v - (float) Math.floor(v);

        int tx = (int) (uWrap * w);
        int ty = (int) (vWrap * h);
        if (tx < 0) tx = 0;
        else if (tx >= w) tx = w - 1;
        if (ty < 0) ty = 0;
        else if (ty >= h) ty = h - 1;

        return argb[ty * w + tx];
    }
}
