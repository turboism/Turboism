package dev.turboism.exportsettings.watermark;

import dev.turboism.core.io.Sha256;
import dev.turboism.exportsettings.moc3.Moc3Binary;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Objects;
import javax.imageio.ImageIO;

/**
 * Dual-channel invisible forensic watermarking for protected-export runtime artifacts.
 *
 * <p>Both channels encode an identical 96-bit authenticated frame:
 * {@code [16-bit magic 0x5457 | 8-bit flags | 48-bit SHA-256 tag | 24-bit CRC]}.</p>
 *
 * <ul>
 *   <li><strong>Geometric channel ({@code .moc3})</strong>: spatial-cell Quantization Index
 *       Modulation (QIM) on {@code KeyformPositions} in canvas pixel space. Perturbation is
 *       bounded by {@value #QIM_STEP_PIXELS} pixels (below the behavior-oracle tolerance),
 *       invisible visually, coincident-vertex consistent, and survives {@code .moc3 -> .cmo3}
 *       float32 round-trip, mesh reordering, merging, and partial deletion.</li>
 *   <li><strong>Texture channel ({@code texture_*.png})</strong>: tiled {@code 16x16} Blue-channel
 *       LSB parity modulation over opaque pixels ({@code alpha == 255}), preserving alpha
 *       identically and surviving texture ripping or cropping.</li>
 * </ul>
 */
public final class ProtectedExportWatermark {

    /** Total authenticated frame size in bits (12 bytes). */
    public static final int FRAME_BITS = 96;

    /** Total authenticated frame size in bytes. */
    public static final int FRAME_BYTES = 12;

    /** Flag byte identifying a deterministic model-GUID authorship fingerprint. */
    public static final int FLAG_AUTHORSHIP = 0x01;

    /** Flag byte identifying an explicit recipient or order payload fingerprint. */
    public static final int FLAG_RECIPIENT = 0x02;

    private static final int MAGIC_HI = 0x54;
    private static final int MAGIC_LO = 0x57;
    private static final int TAG_BYTES = 6;
    private static final int CRC24_POLY = 0x1864CFB;
    private static final int CRC24_INIT = 0xB704CE;
    private static final int CRC24_MASK = 0xFFFFFF;
    private static final int BYTE_MASK = 0xFF;
    private static final int ALPHA_SHIFT = 24;
    private static final int OPAQUE_ALPHA = 255;

    /** Quantization step in canvas pixels: max shift stays safely inside the 1e-3 px behavior tolerance. */
    private static final double QIM_STEP_PIXELS = 5.5e-4;

    /** Spatial cell width in canvas pixels used to derive order-independent bit slots. */
    private static final double SPATIAL_CELL_PIXELS = 2.0;

    /** Exclusion margin around spatial-cell boundaries so float32 noise never flips cell index. */
    private static final double CELL_GUARD_PIXELS = 0.05;

    /** Upper bound on moc-space float32 ULP (in canvas pixels) for reliable round-trip QIM decisions. */
    private static final double MAX_MOC_ULP_PIXELS = 1.8e-4;

    /** Upper bound on canvas-space float32 ULP (in canvas pixels), admitting coordinates up to 4096 px. */
    private static final double MAX_CANVAS_ULP_PIXELS = 2.5e-4;

    /** Minimum per-bit vote agreement required to accept an extracted watermark frame. */
    private static final double MIN_CONFIDENCE = 0.65;

    private static final int TEXTURE_TILE_SIZE = 16;
    private static final int TEXTURE_SLOT_STRIDE = 37;
    private static final int TEXTURE_SLOT_OFFSET = 11;
    private static final int TAG_OFFSET = 3;
    private static final int CRC_INPUT_LENGTH = 9;
    private static final int CRC_OVERFLOW_BIT = 0x1000000;
    private static final long HASH_MIX_X = 0x9E3779B97F4A7C15L;
    private static final long HASH_MIX_Y = 0xBF58476D1CE4E5B9L;
    private static final long HASH_MIX_AXIS = 0x94D049BB133111EBL;
    private static final int AXIS_X = 0;
    private static final int AXIS_Y = 1;
    private static final int FLOATS_PER_VERTEX = 2;
    private static final String TAG_DOMAIN = "turboism-watermark-v1:";

    private ProtectedExportWatermark() {}

    /**
     * Extraction outcome from one watermark channel (geometric or texture).
     *
     * @param detected whether detected is enabled
     * @param flags the flags
     * @param tagHex the tag hex
     * @param coveredBits the covered bits
     * @param totalVotes the total votes
     * @param confidence the confidence
     * @param failureReason the failure reason
     */
    public record ExtractionResult(
            boolean detected,
            int flags,
            String tagHex,
            int coveredBits,
            int totalVotes,
            double confidence,
            String failureReason) {

        /**
         * Returns true when this extraction matches the expected {@code payload}, {@code secret}, and {@code flags}.
         *
         * @param payload the payload
         * @param secret the secret
         * @param expectedFlags the expected flags
         * @return {@code true} if matches
         */
        public boolean matches(final String payload, final String secret, final int expectedFlags) {
            return matchesTag(expectedFlags, computeTagHex(payload, secret));
        }

        /**
         * Returns true when this extraction detected a valid frame with {@code expectedFlags} and
         * {@code expectedTagHex}.
         *
         * @param expectedFlags the expected flags
         * @param expectedTagHex the expected 12-hex-char tag
         * @return {@code true} if detected flags and tag match
         */
        public boolean matchesTag(final int expectedFlags, final String expectedTagHex) {
            return detected && flags == expectedFlags && tagHex.equalsIgnoreCase(expectedTagHex);
        }
    }

    /**
     * Summary of one embedding pass over a `.moc3` binary.
     *
     * @param eligibleCoords the eligible coords
     * @param modifiedCoords the modified coords
     * @param coveredBits the covered bits
     */
    public record GeometricEmbedStats(int eligibleCoords, int modifiedCoords, int coveredBits) {}

    /**
     * Summary of one embedding pass over a `.png` texture.
     *
     * @param eligiblePixels the eligible pixels
     * @param modifiedPixels the modified pixels
     * @param coveredBits the covered bits
     */
    public record TextureEmbedStats(int eligiblePixels, int modifiedPixels, int coveredBits) {}

    /**
     * Computes the canonical 48-bit (12-hex-char) watermark tag from payload and optional secret.
     *
     * @param payload the payload
     * @param secret the secret
     * @return the compute tag hex
     */
    public static String computeTagHex(final String payload, final String secret) {
        final String cleanPayload = payload == null ? "" : payload.strip();
        final String cleanSecret = secret == null ? "" : secret.strip();
        final byte[] digest =
                Sha256.bytes((TAG_DOMAIN + cleanSecret + ":" + cleanPayload).getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(digest, 0, TAG_BYTES);
    }

    /**
     * Builds the 12-byte (96-bit) authenticated watermark frame.
     *
     * @param payload the payload
     * @param secret the secret
     * @param flags the flags
     * @return the built frame
     */
    public static byte[] buildFrame(final String payload, final String secret, final int flags) {
        final byte[] frame = new byte[FRAME_BYTES];
        frame[0] = (byte) MAGIC_HI;
        frame[1] = (byte) MAGIC_LO;
        frame[2] = (byte) (flags & BYTE_MASK);
        final byte[] tagBytes = HexFormat.of().parseHex(computeTagHex(payload, secret));
        System.arraycopy(tagBytes, 0, frame, TAG_OFFSET, TAG_BYTES);
        final int crc = crc24(frame, 0, CRC_INPUT_LENGTH);
        frame[CRC_INPUT_LENGTH] = (byte) ((crc >>> 16) & BYTE_MASK);
        frame[CRC_INPUT_LENGTH + 1] = (byte) ((crc >>> 8) & BYTE_MASK);
        frame[CRC_INPUT_LENGTH + 2] = (byte) (crc & BYTE_MASK);
        return frame;
    }

    /** Embeds the 96-bit authenticated frame into {@code moc}'s {@code KeyformPositions} using spatial-cell QIM. */
    static GeometricEmbedStats embedInMoc3(final Moc3Binary moc, final byte[] frame) {
        Objects.requireNonNull(moc, "moc");
        requireFrame(frame);
        final int meshCount = moc.artMeshCount();
        final int kfTotal = moc.artMeshKeyformCount();
        final int floatCount = moc.keyformPositionFloatCount();
        if (meshCount <= 0 || kfTotal <= 0 || floatCount < FLOATS_PER_VERTEX) {
            return new GeometricEmbedStats(0, 0, 0);
        }
        final Moc3Binary.CanvasInfo canvas = moc.canvasInfo();
        final double ppu = canvas.pixelsPerUnit();
        if (!Double.isFinite(ppu) || ppu <= 0.0) {
            return new GeometricEmbedStats(0, 0, 0);
        }
        final double originX = canvas.originX();
        final double originY = canvas.originY();
        final int[] kfBegins = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_KEYFORM_BEGIN_INDICES, meshCount);
        final int[] kfCounts = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_KEYFORM_COUNTS, meshCount);
        final int[] parentDeformers = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_PARENT_DEFORMER_INDICES, meshCount);
        final int[] vertexCounts = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_VERTEX_COUNTS, meshCount);
        final int[] kfPosBegins = moc.readIntSection(Moc3Binary.SEC_ART_MESH_KEYFORMS_POS_BEGIN_INDICES, kfTotal);
        final float[] positions = moc.readFloatSection(Moc3Binary.SEC_KEYFORM_POSITIONS, floatCount);

        final boolean[] covered = new boolean[FRAME_BITS];
        int eligible = 0;
        int modified = 0;

        for (int m = 0; m < meshCount; m++) {
            if (parentDeformers[m] >= 0) {
                continue;
            }
            final int vc = vertexCounts[m];
            final int kfBegin = kfBegins[m];
            final int kfCount = kfCounts[m];
            if (vc <= 0 || kfBegin < 0 || kfCount <= 0 || kfBegin + kfCount > kfTotal) {
                continue;
            }
            for (int k = 0; k < kfCount; k++) {
                final int posBegin = kfPosBegins[kfBegin + k];
                if (posBegin < 0 || posBegin + vc * FLOATS_PER_VERTEX > positions.length) {
                    continue;
                }
                for (int v = 0; v < vc; v++) {
                    final int i = posBegin + v * FLOATS_PER_VERTEX;
                    final float mocX = positions[i];
                    final float mocY = positions[i + 1];
                    if (!Float.isFinite(mocX) || !Float.isFinite(mocY)) {
                        continue;
                    }
                    final double rx = mocX * ppu;
                    final double ry = -mocY * ppu;
                    final double cx = rx + originX;
                    final double cy = ry + originY;
                    if (!isSafeCellCoordinate(rx) || !isSafeCellCoordinate(ry)) {
                        continue;
                    }
                    final int cellX = (int) Math.floor(rx / SPATIAL_CELL_PIXELS);
                    final int cellY = (int) Math.floor(ry / SPATIAL_CELL_PIXELS);

                    if (isPrecisionSufficient(mocX, cx, ppu)) {
                        final int slotX = spatialBitSlot(cellX, cellY, AXIS_X);
                        final int bitX = frameBit(frame, slotX);
                        final float encodedX = (float) (quantizeParity(rx, bitX) / ppu);
                        if (Float.isFinite(encodedX)) {
                            if (encodedX != mocX) {
                                positions[i] = encodedX;
                                modified++;
                            }
                            covered[slotX] = true;
                            eligible++;
                        }
                    }
                    if (isPrecisionSufficient(mocY, cy, ppu)) {
                        final int slotY = spatialBitSlot(cellX, cellY, AXIS_Y);
                        final int bitY = frameBit(frame, slotY);
                        final float encodedY = (float) (-quantizeParity(ry, bitY) / ppu);
                        if (Float.isFinite(encodedY)) {
                            if (encodedY != mocY) {
                                positions[i + 1] = encodedY;
                                modified++;
                            }
                            covered[slotY] = true;
                            eligible++;
                        }
                    }
                }
            }
        }
        if (modified > 0) {
            moc.writeFloatSection(Moc3Binary.SEC_KEYFORM_POSITIONS, positions);
        }
        return new GeometricEmbedStats(eligible, modified, countTrue(covered));
    }

    /**
     * Blindly extracts and authenticates the geometric watermark from raw {@code .moc3} bytes.
     *
     * @param mocBytes the moc bytes
     * @return the extract from moc3
     */
    public static ExtractionResult extractFromMoc3(final byte[] mocBytes) {
        if (!Moc3Binary.hasMoc3Magic(mocBytes)) {
            return notDetected("not-moc3");
        }
        final Moc3Binary moc;
        try {
            moc = Moc3Binary.parseReadOnly(mocBytes);
        } catch (IllegalArgumentException invalid) {
            return notDetected("moc3-parse-failed");
        }
        return extractFromMoc3(moc);
    }

    /**
     * Blindly extracts and authenticates the geometric watermark from an already-parsed
     * {@link Moc3Binary} without copying or reparsing the underlying bytes.
     */
    static ExtractionResult extractFromMoc3(final Moc3Binary moc) {
        Objects.requireNonNull(moc, "moc");
        final int meshCount = moc.artMeshCount();
        final int kfTotal = moc.artMeshKeyformCount();
        final int floatCount = moc.keyformPositionFloatCount();
        if (meshCount <= 0 || kfTotal <= 0 || floatCount < FLOATS_PER_VERTEX) {
            return notDetected("insufficient-geometry");
        }
        final Moc3Binary.CanvasInfo canvas = moc.canvasInfo();
        final double ppu = canvas.pixelsPerUnit();
        if (!Double.isFinite(ppu) || ppu <= 0.0) {
            return notDetected("invalid-canvas");
        }
        final double originX = canvas.originX();
        final double originY = canvas.originY();
        final int[] kfBegins = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_KEYFORM_BEGIN_INDICES, meshCount);
        final int[] kfCounts = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_KEYFORM_COUNTS, meshCount);
        final int[] parentDeformers = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_PARENT_DEFORMER_INDICES, meshCount);
        final int[] vertexCounts = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_VERTEX_COUNTS, meshCount);
        final int[] kfPosBegins = moc.readIntSection(Moc3Binary.SEC_ART_MESH_KEYFORMS_POS_BEGIN_INDICES, kfTotal);
        final float[] positions = moc.readFloatSection(Moc3Binary.SEC_KEYFORM_POSITIONS, floatCount);

        final int[] votesZero = new int[FRAME_BITS];
        final int[] votesOne = new int[FRAME_BITS];
        for (int m = 0; m < meshCount; m++) {
            if (parentDeformers[m] >= 0) {
                continue;
            }
            final int vc = vertexCounts[m];
            final int kfBegin = kfBegins[m];
            final int kfCount = kfCounts[m];
            if (vc <= 0 || kfBegin < 0 || kfCount <= 0 || kfBegin + kfCount > kfTotal) {
                continue;
            }
            for (int k = 0; k < kfCount; k++) {
                final int posBegin = kfPosBegins[kfBegin + k];
                if (posBegin < 0 || posBegin + vc * FLOATS_PER_VERTEX > positions.length) {
                    continue;
                }
                for (int v = 0; v < vc; v++) {
                    final int i = posBegin + v * FLOATS_PER_VERTEX;
                    final float mocX = positions[i];
                    final float mocY = positions[i + 1];
                    if (!Float.isFinite(mocX) || !Float.isFinite(mocY)) {
                        continue;
                    }
                    final double rx = mocX * ppu;
                    final double ry = -mocY * ppu;
                    final double cx = rx + originX;
                    final double cy = ry + originY;
                    if (!isSafeCellCoordinate(rx) || !isSafeCellCoordinate(ry)) {
                        continue;
                    }
                    final int cellX = (int) Math.floor(rx / SPATIAL_CELL_PIXELS);
                    final int cellY = (int) Math.floor(ry / SPATIAL_CELL_PIXELS);

                    if (isPrecisionSufficient(mocX, cx, ppu)) {
                        final int slotX = spatialBitSlot(cellX, cellY, AXIS_X);
                        if (decodeParity(rx) == 0) {
                            votesZero[slotX]++;
                        } else {
                            votesOne[slotX]++;
                        }
                    }
                    if (isPrecisionSufficient(mocY, cy, ppu)) {
                        final int slotY = spatialBitSlot(cellX, cellY, AXIS_Y);
                        if (decodeParity(ry) == 0) {
                            votesZero[slotY]++;
                        } else {
                            votesOne[slotY]++;
                        }
                    }
                }
            }
        }
        return decodeVotes(votesZero, votesOne);
    }

    /**
     * Embeds the 96-bit authenticated frame in place into opaque pixels of an ARGB pixel buffer
     * via tiled Blue-LSB parity modulation.
     *
     * @param pixels the ARGB pixel array to mutate in place
     * @param width image width in pixels
     * @param height image height in pixels
     * @param frame the 12-byte (96-bit) authenticated watermark frame
     * @return embedding statistics including covered bits and modified pixel count
     */
    public static TextureEmbedStats embedInPixels(
            final int[] pixels, final int width, final int height, final byte[] frame) {
        Objects.requireNonNull(pixels, "pixels");
        requireFrame(frame);
        if (width <= 0 || height <= 0) {
            return new TextureEmbedStats(0, 0, 0);
        }
        if ((long) width * height > pixels.length) {
            throw new IllegalArgumentException(
                    "pixel array length " + pixels.length + " is smaller than " + width + "x" + height);
        }
        final boolean[] covered = new boolean[FRAME_BITS];
        int eligible = 0;
        int modified = 0;

        for (int y = 0; y < height; y++) {
            final int tileY = y % TEXTURE_TILE_SIZE;
            final int row = y * width;
            for (int x = 0; x < width; x++) {
                final int argb = pixels[row + x];
                if (((argb >>> ALPHA_SHIFT) & BYTE_MASK) != OPAQUE_ALPHA) {
                    continue;
                }
                final int slot = textureBitSlot(x % TEXTURE_TILE_SIZE, tileY);
                final int desiredBit = frameBit(frame, slot);
                final int currentBit = argb & 1;
                if (currentBit != desiredBit) {
                    pixels[row + x] = (argb & ~1) | desiredBit;
                    modified++;
                }
                covered[slot] = true;
                eligible++;
            }
        }
        return new TextureEmbedStats(eligible, modified, countTrue(covered));
    }

    /**
     * Embeds the 96-bit authenticated frame into opaque pixels of {@code pngPath} via tiled Blue-LSB parity.
     *
     * @param pngPath the png path
     * @param frame the frame
     * @return the embed in png
     * @throws java.io.IOException if an error occurs
     */
    public static TextureEmbedStats embedInPng(final Path pngPath, final byte[] frame) throws IOException {
        Objects.requireNonNull(pngPath, "pngPath");
        requireFrame(frame);
        final DecodedPng decoded = decodePngArgb(pngPath);
        if (decoded == null) {
            return new TextureEmbedStats(0, 0, 0);
        }
        final int w = decoded.width();
        final int h = decoded.height();
        final int[] pixels = decoded.pixels();
        final TextureEmbedStats stats = embedInPixels(pixels, w, h, frame);
        if (stats.modifiedPixels() > 0) {
            ProtectedExportTextureEncoder.FAST_PNG_WRITER.write(pngPath, w, h, pixels);
        }
        return stats;
    }

    /**
     * Blindly extracts and authenticates the tiled Blue-LSB texture watermark from an in-memory
     * ARGB pixel buffer without disk I/O or PNG decoding.
     *
     * @param pixels the packed ARGB pixel buffer
     * @param width image width in pixels
     * @param height image height in pixels
     * @return the extraction result
     */
    public static ExtractionResult extractFromPixels(final int[] pixels, final int width, final int height) {
        Objects.requireNonNull(pixels, "pixels");
        if (width <= 0 || height <= 0) {
            return notDetected("invalid-png");
        }
        if ((long) width * height > pixels.length) {
            throw new IllegalArgumentException(
                    "pixel array length " + pixels.length + " is smaller than " + width + "x" + height);
        }
        final int[] votesZero = new int[FRAME_BITS];
        final int[] votesOne = new int[FRAME_BITS];

        for (int y = 0; y < height; y++) {
            final int tileY = y % TEXTURE_TILE_SIZE;
            final int row = y * width;
            for (int x = 0; x < width; x++) {
                final int argb = pixels[row + x];
                if (((argb >>> ALPHA_SHIFT) & BYTE_MASK) != OPAQUE_ALPHA) {
                    continue;
                }
                final int slot = textureBitSlot(x % TEXTURE_TILE_SIZE, tileY);
                if ((argb & 1) == 0) {
                    votesZero[slot]++;
                } else {
                    votesOne[slot]++;
                }
            }
        }
        return decodeVotes(votesZero, votesOne);
    }

    /**
     * Blindly extracts and authenticates the tiled Blue-LSB texture watermark from {@code pngPath}.
     *
     * @param pngPath the png path
     * @return the extract from png
     * @throws java.io.IOException if an error occurs
     */
    public static ExtractionResult extractFromPng(final Path pngPath) throws IOException {
        Objects.requireNonNull(pngPath, "pngPath");
        if (!Files.isRegularFile(pngPath)) {
            return notDetected("file-missing");
        }
        final DecodedPng decoded = decodePngArgb(pngPath);
        if (decoded == null) {
            return notDetected("invalid-png");
        }
        return extractFromPixels(decoded.pixels(), decoded.width(), decoded.height());
    }

    private record DecodedPng(int width, int height, int[] pixels) {}

    private static DecodedPng decodePngArgb(final Path pngPath) throws IOException {
        final byte[] rawBytes = Files.readAllBytes(pngPath);
        final BufferedImage fastDecoded = ProtectedExportFastPngDecoder.tryDecodeToIntArgb(rawBytes);
        if (fastDecoded != null
                && fastDecoded.getWidth() > 0
                && fastDecoded.getHeight() > 0
                && fastDecoded.getRaster().getDataBuffer() instanceof DataBufferInt dataBuffer) {
            return new DecodedPng(fastDecoded.getWidth(), fastDecoded.getHeight(), dataBuffer.getData());
        }
        final BufferedImage source = ImageIO.read(new ByteArrayInputStream(rawBytes));
        if (source == null || source.getWidth() <= 0 || source.getHeight() <= 0) {
            return null;
        }
        final int w = source.getWidth();
        final int h = source.getHeight();
        return new DecodedPng(w, h, source.getRGB(0, 0, w, h, null, 0, w));
    }

    private static ExtractionResult decodeVotes(final int[] votesZero, final int[] votesOne) {
        final byte[] frame = new byte[FRAME_BYTES];
        int covered = 0;
        int totalVotes = 0;
        int winningVotes = 0;
        for (int bit = 0; bit < FRAME_BITS; bit++) {
            final int z = votesZero[bit];
            final int o = votesOne[bit];
            final int sum = z + o;
            if (sum == 0) {
                continue;
            }
            covered++;
            totalVotes += sum;
            if (o > z) {
                setFrameBit(frame, bit);
                winningVotes += o;
            } else {
                winningVotes += z;
            }
        }
        final double confidence = totalVotes == 0 ? 0.0 : (double) winningVotes / totalVotes;
        if (covered < FRAME_BITS) {
            return new ExtractionResult(false, 0, "", covered, totalVotes, confidence, "incomplete-bit-coverage");
        }
        if ((frame[0] & BYTE_MASK) != MAGIC_HI || (frame[1] & BYTE_MASK) != MAGIC_LO) {
            return new ExtractionResult(false, 0, "", covered, totalVotes, confidence, "magic-mismatch");
        }
        final int expectedCrc = crc24(frame, 0, CRC_INPUT_LENGTH);
        final int actualCrc = ((frame[CRC_INPUT_LENGTH] & BYTE_MASK) << 16)
                | ((frame[CRC_INPUT_LENGTH + 1] & BYTE_MASK) << 8)
                | (frame[CRC_INPUT_LENGTH + 2] & BYTE_MASK);
        if (expectedCrc != actualCrc) {
            return new ExtractionResult(false, 0, "", covered, totalVotes, confidence, "crc-mismatch");
        }
        if (confidence < MIN_CONFIDENCE) {
            return new ExtractionResult(false, 0, "", covered, totalVotes, confidence, "low-confidence");
        }
        final int flags = frame[2] & BYTE_MASK;
        final String tagHex = HexFormat.of().formatHex(Arrays.copyOfRange(frame, TAG_OFFSET, TAG_OFFSET + TAG_BYTES));
        return new ExtractionResult(true, flags, tagHex, covered, totalVotes, confidence, null);
    }

    private static boolean isSafeCellCoordinate(final double relPx) {
        final double cellOffset = relPx - Math.floor(relPx / SPATIAL_CELL_PIXELS) * SPATIAL_CELL_PIXELS;
        return cellOffset >= CELL_GUARD_PIXELS && cellOffset <= (SPATIAL_CELL_PIXELS - CELL_GUARD_PIXELS);
    }

    private static boolean isPrecisionSufficient(final float mocCoord, final double canvasPx, final double ppu) {
        final double mocUlpPx = Math.ulp(Math.abs(mocCoord)) * ppu;
        final double canvasUlpPx = Math.ulp((float) Math.abs(canvasPx));
        return mocUlpPx <= MAX_MOC_ULP_PIXELS && canvasUlpPx <= MAX_CANVAS_ULP_PIXELS;
    }

    private static double quantizeParity(final double relPx, final int targetBit) {
        long qIndex = Math.round(relPx / QIM_STEP_PIXELS);
        if ((qIndex & 1L) != targetBit) {
            final double up = (qIndex + 1L) * QIM_STEP_PIXELS;
            final double down = (qIndex - 1L) * QIM_STEP_PIXELS;
            qIndex = Math.abs(up - relPx) <= Math.abs(relPx - down) ? qIndex + 1L : qIndex - 1L;
        }
        return qIndex * QIM_STEP_PIXELS;
    }

    private static int decodeParity(final double relPx) {
        final long qIndex = Math.round(relPx / QIM_STEP_PIXELS);
        return (int) (qIndex & 1L);
    }

    private static int spatialBitSlot(final int cellX, final int cellY, final int axis) {
        long h = ((long) cellX * HASH_MIX_X) ^ ((long) cellY * HASH_MIX_Y) ^ ((long) axis * HASH_MIX_AXIS);
        h ^= (h >>> 30);
        h *= HASH_MIX_Y;
        h ^= (h >>> 27);
        h *= HASH_MIX_AXIS;
        h ^= (h >>> 31);
        return (int) (Long.remainderUnsigned(h, FRAME_BITS));
    }

    private static int textureBitSlot(final int tileX, final int tileY) {
        final int linear = tileY * TEXTURE_TILE_SIZE + tileX;
        return ((linear * TEXTURE_SLOT_STRIDE) + TEXTURE_SLOT_OFFSET) % FRAME_BITS;
    }

    private static int frameBit(final byte[] frame, final int bitIndex) {
        return (frame[bitIndex >>> 3] >>> (7 - (bitIndex & 7))) & 1;
    }

    private static void setFrameBit(final byte[] frame, final int bitIndex) {
        frame[bitIndex >>> 3] |= (byte) (1 << (7 - (bitIndex & 7)));
    }

    private static int crc24(final byte[] data, final int offset, final int length) {
        int crc = CRC24_INIT;
        for (int i = 0; i < length; i++) {
            crc ^= (data[offset + i] & BYTE_MASK) << 16;
            for (int bit = 0; bit < 8; bit++) {
                crc <<= 1;
                if ((crc & CRC_OVERFLOW_BIT) != 0) {
                    crc ^= CRC24_POLY;
                }
            }
        }
        return crc & CRC24_MASK;
    }

    private static void requireFrame(final byte[] frame) {
        Objects.requireNonNull(frame, "frame");
        if (frame.length != FRAME_BYTES) {
            throw new IllegalArgumentException("watermark frame must be " + FRAME_BYTES + " bytes");
        }
    }

    private static int countTrue(final boolean[] values) {
        int count = 0;
        for (boolean value : values) {
            if (value) {
                count++;
            }
        }
        return count;
    }

    private static ExtractionResult notDetected(final String reason) {
        return new ExtractionResult(false, 0, "", 0, 0, 0.0, reason);
    }
}
