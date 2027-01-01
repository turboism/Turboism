package dev.turboism.plugin.protectedexport.service;

import dev.turboism.core.archive.ArchivePathPolicy;
import dev.turboism.core.archive.ArchivePaths;
import dev.turboism.core.archive.ArchiveStructureException;
import dev.turboism.core.archive.StrictZipArchive;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;

/**
 * Self-contained read-only forensic watermark inspector for the Protected Export plugin.
 *
 * <p>Implements the exact dual-channel 96-bit authenticated frame format emitted by the runtime
 * hardener without depending on runtime internals, allowing creators to inspect any exported
 * {@code .moc3} or texture {@code .png} file directly inside Cubism Editor.</p>
 */
public final class ProtectedExportWatermarkInspector {

    /** Total number of bits in an authenticated forensic watermark frame. */
    public static final int FRAME_BITS = 96;
    /** Total number of bytes in an authenticated forensic watermark frame. */
    public static final int FRAME_BYTES = 12;
    /** Bit flag indicating authorship metadata was embedded. */
    public static final int FLAG_AUTHORSHIP = 0x01;
    /** Bit flag indicating recipient metadata was embedded. */
    public static final int FLAG_RECIPIENT = 0x02;
    /** File name of the local JSON-lines watermark ledger. */
    public static final String LEDGER_FILE_NAME = "watermark-ledger.jsonl";
    /** Maximum bytes read from the local watermark ledger. */
    public static final int MAX_LEDGER_BYTES = 2 * 1024 * 1024;

    private static final byte MOC3_MAGIC_0 = 'M';
    private static final byte MOC3_MAGIC_1 = 'O';
    private static final byte MOC3_MAGIC_2 = 'C';
    private static final byte MOC3_MAGIC_3 = '3';
    private static final byte ZIP_MAGIC_0 = 'P';
    private static final byte ZIP_MAGIC_1 = 'K';
    private static final byte ZIP_MAGIC_2 = 0x03;
    private static final byte ZIP_MAGIC_3 = 0x04;
    private static final int MAX_ZIP_ENTRIES = 256;
    private static final int MAX_ZIP_ENTRY_BYTES = 64 * 1024 * 1024;
    private static final long MAX_ZIP_TOTAL_BYTES = 128L * 1024L * 1024L;
    private static final ArchivePathPolicy ZIP_PATH_POLICY = new ArchivePathPolicy() {
        @Override
        public void validateEntry(final String name, final boolean directory) throws ArchiveStructureException {
            final String path = directory ? name.substring(0, name.length() - 1) : name;
            if (!ArchivePaths.relativePath(path)) {
                throw new ArchiveStructureException("ARCHIVE_PATH_INVALID", "Invalid archive path", name);
            }
        }

        @Override
        public void validateCollisions(final List<String> names) throws ArchiveStructureException {
            final String collision = ArchivePaths.pathCollision(names);
            if (collision != null) {
                throw new ArchiveStructureException("ARCHIVE_PATH_COLLISION", "Duplicate archive path", collision);
            }
        }

        @Override
        public boolean permitsDefaultDirectoryMetadata() {
            return true;
        }
    };
    private static final String MOC3_EXTENSION = ".moc3";
    private static final String PNG_EXTENSION = ".png";
    /** Reason code emitted when fewer than {@link #FRAME_BITS} bits received votes. */
    public static final String REASON_INCOMPLETE_BITS = "incomplete-bit-coverage";

    private static final int HEADER_SIZE_BYTES = 64;
    private static final int HEADER_VERSION_OFFSET = 4;
    private static final int HEADER_BIG_ENDIAN_OFFSET = 5;
    private static final int MIN_MOC_VERSION = 3;
    private static final int MAX_MOC_VERSION = 6;
    private static final int INT_BYTES = 4;
    private static final int COUNT_ART_MESHES = 4;
    private static final int COUNT_ART_MESH_KEYFORMS = 9;
    private static final int COUNT_KEYFORM_POSITIONS = 10;
    private static final int SEC_CANVAS_INFO = 1;
    private static final int SEC_ART_MESHES_KEYFORM_BEGIN = 35;
    private static final int SEC_ART_MESHES_KEYFORM_COUNTS = 36;
    private static final int SEC_ART_MESHES_PARENT_DEFORMERS = 40;
    private static final int SEC_ART_MESHES_VERTEX_COUNTS = 43;
    private static final int SEC_ART_MESH_KEYFORMS_POS_BEGIN = 70;
    private static final int SEC_KEYFORM_POSITIONS = 71;
    private static final int FLOATS_PER_VERTEX = 2;

    private static final int MAGIC_HI = 0x54;
    private static final int MAGIC_LO = 0x57;
    private static final int TAG_OFFSET = 3;
    private static final int TAG_BYTES = 6;
    private static final int CRC_INPUT_LENGTH = 9;
    private static final int CRC24_POLY = 0x1864CFB;
    private static final int CRC24_INIT = 0xB704CE;
    private static final int CRC24_MASK = 0xFFFFFF;
    private static final int CRC_OVERFLOW_BIT = 0x1000000;
    private static final int BYTE_MASK = 0xFF;
    private static final int ALPHA_SHIFT = 24;
    private static final int OPAQUE_ALPHA = 255;

    private static final double QIM_STEP_PIXELS = 5.5e-4;
    private static final double SPATIAL_CELL_PIXELS = 2.0;
    private static final double CELL_GUARD_PIXELS = 0.05;
    private static final double MAX_MOC_ULP_PIXELS = 1.8e-4;
    private static final double MAX_CANVAS_ULP_PIXELS = 2.5e-4;
    private static final double MIN_CONFIDENCE = 0.65;
    private static final int TEXTURE_TILE_SIZE = 16;
    private static final int TEXTURE_SLOT_STRIDE = 37;
    private static final int TEXTURE_SLOT_OFFSET = 11;
    private static final long HASH_MIX_X = 0x9E3779B97F4A7C15L;
    private static final long HASH_MIX_Y = 0xBF58476D1CE4E5B9L;
    private static final long HASH_MIX_AXIS = 0x94D049BB133111EBL;
    private static final int AXIS_X = 0;
    private static final int AXIS_Y = 1;
    private static final String TAG_DOMAIN = "turboism-watermark-v1:";
    private static final Pattern DYNAMIC_PLACEHOLDER_PATTERN =
            Pattern.compile("%(?:time|date|guid|model|author|recipient|note)%", Pattern.CASE_INSENSITIVE);
    private static final String FIELD_TAG = "tag";
    private static final String FIELD_FLAGS = "flags";
    private static final String FIELD_EXPORTED_AT = "exportedAt";
    private static final String FIELD_MODEL_NAME = "modelName";
    private static final String FIELD_MODEL_GUID = "modelGuid";
    private static final String FIELD_AUTHOR = "author";
    private static final String FIELD_RECIPIENT = "recipient";
    private static final String FIELD_NOTE = "note";
    private static final String FIELD_TEMPLATE = "template";
    private static final String FIELD_RESOLVED_PAYLOAD = "resolvedPayload";
    private static final int UNICODE_ESCAPE_HEX_DIGITS = 4;
    private static final int HEX_RADIX = 16;

    private ProtectedExportWatermarkInspector() {}

    /**
     * Inspection result for a single `.moc3` or `.png` byte payload.
     *
     * @param channel channel name ({@code "moc3"}, {@code "png"}, or {@code "unknown"})
     * @param detected whether a valid CRC-verified watermark frame was decoded
     * @param flags decoded frame flags
     * @param tagHex decoded 48-bit hex tag, or empty string when undetected
     * @param coveredBits count of distinct frame bit slots with at least one vote
     * @param totalVotes total number of bit votes collected
     * @param confidence fraction of winning votes across covered slots
     * @param reason failure or diagnostic reason when undetected
     */
    public record Inspection(
            String channel,
            boolean detected,
            int flags,
            String tagHex,
            int coveredBits,
            int totalVotes,
            double confidence,
            String reason) {

        /**
         * Returns whether this detected watermark matches the expected payload and secret.
         *
         * @param payload candidate watermark payload
         * @param secret candidate watermark secret
         * @return {@code true} if detected and the computed tag matches {@link #tagHex()}
         */
        public boolean matches(final String payload, final String secret) {
            if (!detected || payload == null || payload.isBlank()) {
                return false;
            }
            return tagHex.equalsIgnoreCase(computeTagHex(payload, secret));
        }
    }

    /**
     * Non-secret export metadata matched from the plugin's private local watermark ledger.
     *
     * @param tagHex 48-bit watermark tag hex string
     * @param flags embedded watermark flags
     * @param exportedAt ISO timestamp of the export
     * @param modelName exported model name
     * @param modelGuid exported model GUID
     * @param author author metadata
     * @param recipient recipient metadata
     * @param note note metadata
     * @param template payload template string
     * @param resolvedPayload expanded payload string
     */
    public record LedgerMatch(
            String tagHex,
            int flags,
            String exportedAt,
            String modelName,
            String modelGuid,
            String author,
            String recipient,
            String note,
            String template,
            String resolvedPayload) {}

    /**
     * Inspection result for a single entry inside a packaged runtime `.zip` archive.
     *
     * @param entryName archive entry path
     * @param inspection watermark inspection result for the entry
     */
    public record NamedInspection(String entryName, Inspection inspection) {}

    /**
     * Aggregated dual-channel inspection result for a runtime `.zip` archive.
     *
     * @param entries inspected `.moc3` and `.png` entries
     * @param primaryMatch highest-confidence detected watermark, or {@code null}
     * @param channelsAgree whether all detected entries share the same tag
     * @param failureReason archive-level failure reason, or {@code null}
     */
    public record ArchiveInspection(
            List<NamedInspection> entries, Inspection primaryMatch, boolean channelsAgree, String failureReason) {

        /**
         * Returns whether at least one entry in the archive contained a valid watermark.
         *
         * @return {@code true} when {@link #primaryMatch()} is detected
         */
        public boolean detected() {
            return primaryMatch != null && primaryMatch.detected();
        }
    }

    /**
     * Returns true when {@code bytes} begins with a standard ZIP local-file-header signature.
     *
     * @param bytes raw file bytes
     * @return {@code true} if {@code bytes} starts with the ZIP magic header
     */
    public static boolean isZipArchive(final byte[] bytes) {
        return bytes != null
                && bytes.length >= 4
                && bytes[0] == ZIP_MAGIC_0
                && bytes[1] == ZIP_MAGIC_1
                && bytes[2] == ZIP_MAGIC_2
                && bytes[3] == ZIP_MAGIC_3;
    }

    /**
     * Scans a packaged runtime `.zip` archive in memory under strict entry and byte ceilings,
     * inspecting every `.moc3` and `.png` entry across both watermark channels.
     *
     * @param zipBytes raw ZIP archive bytes
     * @return aggregated archive inspection result
     */
    public static ArchiveInspection inspectZipArchive(final byte[] zipBytes) {
        if (!isZipArchive(zipBytes)) {
            return new ArchiveInspection(List.of(), null, true, "not-a-zip-archive");
        }
        final List<NamedInspection> entries = new ArrayList<>();
        final Set<String> detectedTags = new LinkedHashSet<>();
        Inspection primary = null;
        long totalReadBytes = 0L;
        final StrictZipArchive.Limits limits = new StrictZipArchive.Limits(
                Math.max((long) zipBytes.length, MAX_ZIP_TOTAL_BYTES),
                MAX_ZIP_ENTRY_BYTES,
                MAX_ZIP_TOTAL_BYTES,
                MAX_ZIP_ENTRIES,
                Double.POSITIVE_INFINITY);
        try (StrictZipArchive archive = StrictZipArchive.open(zipBytes, limits, ZIP_PATH_POLICY)) {
            for (StrictZipArchive.Entry entry : archive.entries()) {
                if (entry.directory()) {
                    continue;
                }
                final String name = entry.name();
                final String lower = name.toLowerCase(Locale.ROOT);
                if (!lower.endsWith(MOC3_EXTENSION) && !lower.endsWith(PNG_EXTENSION)) {
                    continue;
                }
                final long remaining = MAX_ZIP_TOTAL_BYTES - totalReadBytes;
                final int effectiveLimit = (int) Math.min(MAX_ZIP_ENTRY_BYTES, remaining);
                if (effectiveLimit <= 0) {
                    return new ArchiveInspection(
                            List.copyOf(entries), primary, detectedTags.size() <= 1, "zip-size-limit");
                }
                final byte[] payload = archive.readBytes(entry, effectiveLimit);
                totalReadBytes += payload.length;
                final Inspection result = lower.endsWith(MOC3_EXTENSION) ? inspectMoc3(payload) : inspectPng(payload);
                entries.add(new NamedInspection(name, result));
                if (result.detected()) {
                    detectedTags.add(result.tagHex().toLowerCase(Locale.ROOT));
                    if (primary == null || result.confidence() > primary.confidence()) {
                        primary = result;
                    }
                }
            }
        } catch (ArchiveStructureException failure) {
            final String reason =
                    switch (failure.code()) {
                        case "ARCHIVE_ENTRY_LIMIT" -> "zip-entry-limit";
                        case "ARCHIVE_ENTRY_TOO_LARGE", "ARCHIVE_TOTAL_TOO_LARGE", "ARCHIVE_COMPRESSION_RATIO" ->
                            "zip-size-limit";
                        default -> "unreadable-zip";
                    };
            return new ArchiveInspection(List.copyOf(entries), primary, detectedTags.size() <= 1, reason);
        } catch (Exception failure) {
            return new ArchiveInspection(List.copyOf(entries), primary, detectedTags.size() <= 1, "unreadable-zip");
        }
        if (entries.isEmpty()) {
            return new ArchiveInspection(List.of(), null, true, "no-moc3-or-png-entries");
        }
        return new ArchiveInspection(List.copyOf(entries), primary, detectedTags.size() <= 1, null);
    }

    /**
     * Returns true when {@code payload} contains a template placeholder expanded at export time.
     *
     * @param payload watermark payload template
     * @return {@code true} if a dynamic placeholder token is present
     */
    public static boolean containsDynamicPlaceholder(final String payload) {
        return payload != null && DYNAMIC_PLACEHOLDER_PATTERN.matcher(payload).find();
    }

    /**
     * Parses JSON-lines ledger text and returns every entry whose {@code tag} matches {@code tagHex}.
     *
     * @param jsonlContent raw JSON-lines ledger content
     * @param tagHex 48-bit hex tag to search for
     * @return immutable list of matching ledger records
     */
    public static List<LedgerMatch> parseLedgerMatches(final String jsonlContent, final String tagHex) {
        if (jsonlContent == null || jsonlContent.isBlank() || tagHex == null || tagHex.isBlank()) {
            return List.of();
        }
        final String target = tagHex.strip().toLowerCase(Locale.ROOT);
        final List<LedgerMatch> matches = new ArrayList<>();
        for (String line : jsonlContent.split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            final LedgerMatch entry = parseLedgerLine(line);
            if (entry != null && target.equalsIgnoreCase(entry.tagHex())) {
                matches.add(entry);
            }
        }
        return List.copyOf(matches);
    }

    /**
     * Auto-detects whether {@code bytes} is a `.moc3` or `.png` payload and inspects its watermark channel.
     *
     * @param bytes raw file bytes
     * @return watermark inspection result
     */
    public static Inspection inspectBytes(final byte[] bytes) {
        if (bytes == null || bytes.length < 8) {
            return notDetected("unknown", "empty-or-truncated");
        }
        if (bytes[0] == MOC3_MAGIC_0
                && bytes[1] == MOC3_MAGIC_1
                && bytes[2] == MOC3_MAGIC_2
                && bytes[3] == MOC3_MAGIC_3) {
            return inspectMoc3(bytes);
        }
        return inspectPng(bytes);
    }

    /**
     * Extracts the geometric spatial-cell QIM watermark from raw `.moc3` bytes.
     *
     * @param bytes raw `.moc3` file bytes
     * @return watermark inspection result
     */
    public static Inspection inspectMoc3(final byte[] bytes) {
        if (bytes.length < HEADER_SIZE_BYTES + INT_BYTES) {
            return notDetected("moc3", "truncated-header");
        }
        final int version = bytes[HEADER_VERSION_OFFSET] & BYTE_MASK;
        if (version < MIN_MOC_VERSION || version > MAX_MOC_VERSION) {
            return notDetected("moc3", "unsupported-version");
        }
        final ByteOrder order = bytes[HEADER_BIG_ENDIAN_OFFSET] != 0 ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN;
        final ByteBuffer view = ByteBuffer.wrap(bytes).order(order);
        final int countInfoOffset = view.getInt(HEADER_SIZE_BYTES);
        if (countInfoOffset <= HEADER_SIZE_BYTES || countInfoOffset > bytes.length) {
            return notDetected("moc3", "invalid-offset-table");
        }
        final int slots = (countInfoOffset - HEADER_SIZE_BYTES) / INT_BYTES;
        if (slots <= SEC_KEYFORM_POSITIONS) {
            return notDetected("moc3", "missing-keyform-section");
        }
        final int canvasOffset = view.getInt(HEADER_SIZE_BYTES + SEC_CANVAS_INFO * INT_BYTES);
        final int kfBeginOffset = view.getInt(HEADER_SIZE_BYTES + SEC_ART_MESHES_KEYFORM_BEGIN * INT_BYTES);
        final int kfCountOffset = view.getInt(HEADER_SIZE_BYTES + SEC_ART_MESHES_KEYFORM_COUNTS * INT_BYTES);
        final int parentDefOffset = view.getInt(HEADER_SIZE_BYTES + SEC_ART_MESHES_PARENT_DEFORMERS * INT_BYTES);
        final int vcOffset = view.getInt(HEADER_SIZE_BYTES + SEC_ART_MESHES_VERTEX_COUNTS * INT_BYTES);
        final int kfPosBeginOffset = view.getInt(HEADER_SIZE_BYTES + SEC_ART_MESH_KEYFORMS_POS_BEGIN * INT_BYTES);
        final int kfPosOffset = view.getInt(HEADER_SIZE_BYTES + SEC_KEYFORM_POSITIONS * INT_BYTES);
        if (canvasOffset <= 0
                || kfBeginOffset <= 0
                || kfCountOffset <= 0
                || parentDefOffset <= 0
                || vcOffset <= 0
                || kfPosBeginOffset <= 0
                || kfPosOffset <= 0
                || canvasOffset + 20 > bytes.length) {
            return notDetected("moc3", "missing-canvas-or-positions");
        }
        final int meshCount = view.getInt(countInfoOffset + COUNT_ART_MESHES * INT_BYTES);
        final int kfTotal = view.getInt(countInfoOffset + COUNT_ART_MESH_KEYFORMS * INT_BYTES);
        final int floatCount = view.getInt(countInfoOffset + COUNT_KEYFORM_POSITIONS * INT_BYTES);
        if (meshCount <= 0
                || kfTotal <= 0
                || floatCount < FLOATS_PER_VERTEX
                || (long) kfBeginOffset + (long) meshCount * INT_BYTES > bytes.length
                || (long) kfCountOffset + (long) meshCount * INT_BYTES > bytes.length
                || (long) parentDefOffset + (long) meshCount * INT_BYTES > bytes.length
                || (long) vcOffset + (long) meshCount * INT_BYTES > bytes.length
                || (long) kfPosBeginOffset + (long) kfTotal * INT_BYTES > bytes.length
                || (long) kfPosOffset + (long) floatCount * INT_BYTES > bytes.length) {
            return notDetected("moc3", "insufficient-geometry");
        }
        final double ppu = view.getFloat(canvasOffset);
        final double originX = view.getFloat(canvasOffset + INT_BYTES);
        final double originY = view.getFloat(canvasOffset + 2 * INT_BYTES);
        if (!Double.isFinite(ppu) || ppu <= 0.0) {
            return notDetected("moc3", "invalid-canvas");
        }

        final int[] votesZero = new int[FRAME_BITS];
        final int[] votesOne = new int[FRAME_BITS];
        for (int m = 0; m < meshCount; m++) {
            if (view.getInt(parentDefOffset + m * INT_BYTES) >= 0) {
                continue;
            }
            final int vc = view.getInt(vcOffset + m * INT_BYTES);
            final int kfBegin = view.getInt(kfBeginOffset + m * INT_BYTES);
            final int kfCount = view.getInt(kfCountOffset + m * INT_BYTES);
            if (vc <= 0 || kfBegin < 0 || kfCount <= 0 || kfBegin + kfCount > kfTotal) {
                continue;
            }
            for (int k = 0; k < kfCount; k++) {
                final int posBegin = view.getInt(kfPosBeginOffset + (kfBegin + k) * INT_BYTES);
                if (posBegin < 0 || posBegin + vc * FLOATS_PER_VERTEX > floatCount) {
                    continue;
                }
                for (int v = 0; v < vc; v++) {
                    final int i = posBegin + v * FLOATS_PER_VERTEX;
                    final float mocX = view.getFloat(kfPosOffset + i * INT_BYTES);
                    final float mocY = view.getFloat(kfPosOffset + (i + 1) * INT_BYTES);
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
        return decodeVotes("moc3", votesZero, votesOne);
    }

    /**
     * Extracts the tiled Blue-LSB texture watermark from raw `.png` bytes.
     *
     * @param bytes raw PNG image bytes
     * @return watermark inspection result
     */
    public static Inspection inspectPng(final byte[] bytes) {
        final BufferedImage image;
        try {
            image = ImageIO.read(new ByteArrayInputStream(bytes));
        } catch (IOException failure) {
            return notDetected("png", "unreadable-image");
        }
        if (image == null || image.getWidth() <= 0 || image.getHeight() <= 0) {
            return notDetected("png", "not-png-or-moc3");
        }
        final int w = image.getWidth();
        final int h = image.getHeight();
        final int[] pixels = image.getRGB(0, 0, w, h, null, 0, w);
        final int[] votesZero = new int[FRAME_BITS];
        final int[] votesOne = new int[FRAME_BITS];
        for (int y = 0; y < h; y++) {
            final int tileY = y % TEXTURE_TILE_SIZE;
            final int row = y * w;
            for (int x = 0; x < w; x++) {
                final int argb = pixels[row + x];
                if (((argb >>> ALPHA_SHIFT) & BYTE_MASK) != OPAQUE_ALPHA) {
                    continue;
                }
                final int slot = ((tileY * TEXTURE_TILE_SIZE + (x % TEXTURE_TILE_SIZE)) * TEXTURE_SLOT_STRIDE
                                + TEXTURE_SLOT_OFFSET)
                        % FRAME_BITS;
                if ((argb & 1) == 0) {
                    votesZero[slot]++;
                } else {
                    votesOne[slot]++;
                }
            }
        }
        return decodeVotes("png", votesZero, votesOne);
    }

    /**
     * Computes the canonical 48-bit tag matching {@code ProtectedExportWatermark.computeTagHex}.
     *
     * @param payload watermark payload string
     * @param secret optional secret string
     * @return lowercase 12-character hex tag
     */
    public static String computeTagHex(final String payload, final String secret) {
        final String cleanPayload = payload == null ? "" : payload.strip();
        final String cleanSecret = secret == null ? "" : secret.strip();
        final byte[] hash = dev.turboism.core.io.Sha256.bytes(TAG_DOMAIN + cleanSecret + ":" + cleanPayload);
        return HexFormat.of().formatHex(hash, 0, TAG_BYTES);
    }

    private static Inspection decodeVotes(final String channel, final int[] votesZero, final int[] votesOne) {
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
                frame[bit >>> 3] |= (byte) (1 << (7 - (bit & 7)));
                winningVotes += o;
            } else {
                winningVotes += z;
            }
        }
        final double confidence = totalVotes == 0 ? 0.0 : (double) winningVotes / totalVotes;
        if (covered < FRAME_BITS) {
            return new Inspection(channel, false, 0, "", covered, totalVotes, confidence, "incomplete-bit-coverage");
        }
        if ((frame[0] & BYTE_MASK) != MAGIC_HI || (frame[1] & BYTE_MASK) != MAGIC_LO) {
            return new Inspection(channel, false, 0, "", covered, totalVotes, confidence, "magic-mismatch");
        }
        final int expectedCrc = crc24(frame, 0, CRC_INPUT_LENGTH);
        final int actualCrc = ((frame[CRC_INPUT_LENGTH] & BYTE_MASK) << 16)
                | ((frame[CRC_INPUT_LENGTH + 1] & BYTE_MASK) << 8)
                | (frame[CRC_INPUT_LENGTH + 2] & BYTE_MASK);
        if (expectedCrc != actualCrc) {
            return new Inspection(channel, false, 0, "", covered, totalVotes, confidence, "crc-mismatch");
        }
        if (confidence < MIN_CONFIDENCE) {
            return new Inspection(channel, false, 0, "", covered, totalVotes, confidence, "low-confidence");
        }
        final int flags = frame[2] & BYTE_MASK;
        final String tagHex = HexFormat.of().formatHex(Arrays.copyOfRange(frame, TAG_OFFSET, TAG_OFFSET + TAG_BYTES));
        return new Inspection(channel, true, flags, tagHex, covered, totalVotes, confidence, null);
    }

    private static boolean isSafeCellCoordinate(final double relPx) {
        final double offset = relPx - Math.floor(relPx / SPATIAL_CELL_PIXELS) * SPATIAL_CELL_PIXELS;
        return offset >= CELL_GUARD_PIXELS && offset <= (SPATIAL_CELL_PIXELS - CELL_GUARD_PIXELS);
    }

    private static boolean isPrecisionSufficient(final float mocCoord, final double canvasPx, final double ppu) {
        final double mocUlpPx = Math.ulp(Math.abs(mocCoord)) * ppu;
        final double canvasUlpPx = Math.ulp((float) Math.abs(canvasPx));
        return mocUlpPx <= MAX_MOC_ULP_PIXELS && canvasUlpPx <= MAX_CANVAS_ULP_PIXELS;
    }

    private static int decodeParity(final double relPx) {
        return (int) (Math.round(relPx / QIM_STEP_PIXELS) & 1L);
    }

    private static int spatialBitSlot(final int cellX, final int cellY, final int axis) {
        long h = ((long) cellX * HASH_MIX_X) ^ ((long) cellY * HASH_MIX_Y) ^ ((long) axis * HASH_MIX_AXIS);
        h ^= (h >>> 30);
        h *= HASH_MIX_Y;
        h ^= (h >>> 27);
        h *= HASH_MIX_AXIS;
        h ^= (h >>> 31);
        return (int) Long.remainderUnsigned(h, FRAME_BITS);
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

    private static Inspection notDetected(final String channel, final String reason) {
        return new Inspection(channel, false, 0, "", 0, 0, 0.0, reason);
    }

    private static LedgerMatch parseLedgerLine(final String line) {
        final Map<String, String> fields = parseFlatJsonObject(line);
        if (fields.isEmpty()) {
            return null;
        }
        final String tag = fields.getOrDefault(FIELD_TAG, "");
        if (tag.isEmpty()) {
            return null;
        }
        int flags = 0;
        final String rawFlags = fields.get(FIELD_FLAGS);
        if (rawFlags != null && !rawFlags.isEmpty()) {
            try {
                flags = Integer.parseInt(rawFlags);
            } catch (NumberFormatException ignored) {
                flags = 0;
            }
        }
        return new LedgerMatch(
                tag.toLowerCase(Locale.ROOT),
                flags,
                fields.getOrDefault(FIELD_EXPORTED_AT, ""),
                fields.getOrDefault(FIELD_MODEL_NAME, ""),
                fields.getOrDefault(FIELD_MODEL_GUID, ""),
                fields.getOrDefault(FIELD_AUTHOR, ""),
                fields.getOrDefault(FIELD_RECIPIENT, ""),
                fields.getOrDefault(FIELD_NOTE, ""),
                fields.getOrDefault(FIELD_TEMPLATE, ""),
                fields.getOrDefault(FIELD_RESOLVED_PAYLOAD, ""));
    }

    private static Map<String, String> parseFlatJsonObject(final String json) {
        final Map<String, String> out = new LinkedHashMap<>();
        final int length = json.length();
        int idx = skipWhitespace(json, 0, length);
        if (idx >= length || json.charAt(idx) != '{') {
            return out;
        }
        idx++;
        while (idx < length) {
            idx = skipWhitespace(json, idx, length);
            if (idx >= length || json.charAt(idx) == '}') {
                break;
            }
            if (json.charAt(idx) == ',') {
                idx++;
                continue;
            }
            if (json.charAt(idx) != '"') {
                return Map.of();
            }
            final StringBuilder keyBuf = new StringBuilder();
            idx = readJsonString(json, idx, length, keyBuf);
            if (idx < 0) {
                return Map.of();
            }
            idx = skipWhitespace(json, idx, length);
            if (idx >= length || json.charAt(idx) != ':') {
                return Map.of();
            }
            idx = skipWhitespace(json, idx + 1, length);
            if (idx >= length) {
                return Map.of();
            }
            final String value;
            if (json.charAt(idx) == '"') {
                final StringBuilder valBuf = new StringBuilder();
                idx = readJsonString(json, idx, length, valBuf);
                if (idx < 0) {
                    return Map.of();
                }
                value = valBuf.toString();
            } else {
                final int start = idx;
                while (idx < length && json.charAt(idx) != ',' && json.charAt(idx) != '}') {
                    idx++;
                }
                value = json.substring(start, idx).strip();
            }
            out.put(keyBuf.toString(), value);
        }
        return out;
    }

    private static int skipWhitespace(final String text, final int start, final int length) {
        int idx = start;
        while (idx < length && Character.isWhitespace(text.charAt(idx))) {
            idx++;
        }
        return idx;
    }

    private static int readJsonString(
            final String text, final int openQuote, final int length, final StringBuilder out) {
        int idx = openQuote + 1;
        while (idx < length) {
            final char c = text.charAt(idx++);
            if (c == '"') {
                return idx;
            }
            if (c == '\\') {
                if (idx >= length) {
                    return -1;
                }
                final char esc = text.charAt(idx++);
                switch (esc) {
                    case '"', '\\', '/' -> out.append(esc);
                    case 'b' -> out.append('\b');
                    case 'f' -> out.append('\f');
                    case 'n' -> out.append('\n');
                    case 'r' -> out.append('\r');
                    case 't' -> out.append('\t');
                    case 'u' -> {
                        if (idx + UNICODE_ESCAPE_HEX_DIGITS > length) {
                            return -1;
                        }
                        try {
                            out.append((char)
                                    Integer.parseInt(text.substring(idx, idx + UNICODE_ESCAPE_HEX_DIGITS), HEX_RADIX));
                            idx += UNICODE_ESCAPE_HEX_DIGITS;
                        } catch (NumberFormatException invalid) {
                            return -1;
                        }
                    }
                    default -> out.append(esc);
                }
            } else {
                out.append(c);
            }
        }
        return -1;
    }
}
