package dev.turboism.exportsettings.moc3;

import dev.turboism.core.io.Sha256;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Spec-compliant binary inspector and in-place mutator for Live2D {@code .moc3} files.
 *
 * <p>Reads the header, dynamic section-offset table, count table, canvas metadata, and
 * fixed-width identifier/index/float sections across MOC3 format versions 3 through 6 without
 * hardcoding version-specific table sizes. In-place mutations never alter section sizes or
 * offsets, so every tail section—including Cubism 5.3 offscreen and blend tables—stays
 * byte-intact.</p>
 */
public final class Moc3Binary {

    /** Fixed MOC3 file header size in bytes. */
    public static final int HEADER_SIZE_BYTES = 64;
    /** Byte alignment boundary for MOC3 sections. */
    public static final int SECTION_ALIGNMENT_BYTES = 64;
    /** Float alignment boundary for keyform position arrays. */
    public static final int KEYFORM_POSITION_FLOAT_ALIGNMENT = 16;
    /** Fixed UTF-8 slot width in bytes for MOC3 identifier tables. */
    public static final int ID_SLOT_BYTES = 64;
    /** Maximum UTF-8 byte length for a null-terminated MOC3 identifier. */
    public static final int MAX_ID_UTF8_BYTES = 63;
    /** Minimum supported MOC3 binary format version. */
    public static final int MIN_SUPPORTED_VERSION = 3;
    /** Maximum supported MOC3 binary format version. */
    public static final int MAX_SUPPORTED_VERSION = 6;
    /** MOC3 version introducing multiply and screen color tables. */
    public static final int VERSION_MULTIPLY_SCREEN = 4;
    /** MOC3 format version 5. */
    public static final int VERSION_V5 = 5;
    /** MOC3 format version 6 (Cubism 5.3). */
    public static final int VERSION_V5_3 = 6;

    /** Count-table index for parts. */
    public static final int COUNT_PARTS = 0;
    /** Count-table index for deformers. */
    public static final int COUNT_DEFORMERS = 1;
    /** Count-table index for warp deformers. */
    public static final int COUNT_WARP_DEFORMERS = 2;
    /** Count-table index for rotation deformers. */
    public static final int COUNT_ROTATION_DEFORMERS = 3;
    /** Count-table index for ArtMeshes. */
    public static final int COUNT_ART_MESHES = 4;
    /** Count-table index for parameters. */
    public static final int COUNT_PARAMETERS = 5;
    /** Count-table index for part keyforms. */
    public static final int COUNT_PART_KEYFORMS = 6;
    /** Count-table index for warp deformer keyforms. */
    public static final int COUNT_WARP_DEFORMER_KEYFORMS = 7;
    /** Count-table index for rotation deformer keyforms. */
    public static final int COUNT_ROTATION_DEFORMER_KEYFORMS = 8;
    /** Count-table index for ArtMesh keyforms. */
    public static final int COUNT_ART_MESH_KEYFORMS = 9;
    /** Count-table index for keyform position floats. */
    public static final int COUNT_KEYFORM_POSITIONS = 10;
    /** Count-table index for parameter binding indices. */
    public static final int COUNT_PARAMETER_BINDING_INDICES = 11;
    /** Count-table index for keyform bindings. */
    public static final int COUNT_KEYFORM_BINDINGS = 12;
    /** Count-table index for parameter bindings. */
    public static final int COUNT_PARAMETER_BINDINGS = 13;
    /** Count-table index for parameter keys. */
    public static final int COUNT_KEYS = 14;
    /** Count-table index for UV floats. */
    public static final int COUNT_UVS = 15;
    /** Count-table index for triangle vertex indices. */
    public static final int COUNT_VERTEX_INDICES = 16;
    /** Count-table index for ArtMesh clipping masks. */
    public static final int COUNT_ART_MESH_MASKS = 17;
    /** Count-table index for draw-order groups. */
    public static final int COUNT_DRAW_ORDER_GROUPS = 18;
    /** Count-table index for draw-order group objects. */
    public static final int COUNT_DRAW_ORDER_GROUP_OBJECTS = 19;
    /** Count-table index for glue entries. */
    public static final int COUNT_GLUE = 20;
    /** Count-table index for glue info entries. */
    public static final int COUNT_GLUE_INFO = 21;
    /** Count-table index for glue keyforms. */
    public static final int COUNT_GLUE_KEYFORMS = 22;
    /** Count-table index for keyform multiply colors. */
    public static final int COUNT_KEYFORM_MULTIPLY_COLORS = 23;
    /** Count-table index for keyform screen colors. */
    public static final int COUNT_KEYFORM_SCREEN_COLORS = 24;
    /** Count-table index for blend-shape parameter bindings. */
    public static final int COUNT_BLEND_SHAPE_PARAMETER_BINDINGS = 25;
    /** Count-table index for blend-shape keyform bindings. */
    public static final int COUNT_BLEND_SHAPE_KEYFORM_BINDINGS = 26;
    /** Count-table index for blend-shape warp deformers. */
    public static final int COUNT_BLEND_SHAPE_WARP_DEFORMERS = 27;
    /** Count-table index for blend-shape ArtMeshes. */
    public static final int COUNT_BLEND_SHAPE_ART_MESHES = 28;

    /** Section index for count info table. */
    public static final int SEC_COUNT_INFO = 0;
    /** Section index for canvas info table. */
    public static final int SEC_CANVAS_INFO = 1;
    /** Section index for part runtime table. */
    public static final int SEC_PARTS_RUNTIME = 2;
    /** Section index for part IDs. */
    public static final int SEC_PARTS_IDS = 3;
    /** Section index for part keyform binding indices. */
    public static final int SEC_PARTS_KEYFORM_BINDING_INDICES = 4;
    /** Section index for part keyform begin indices. */
    public static final int SEC_PARTS_KEYFORM_BEGIN_INDICES = 5;
    /** Section index for part keyform counts. */
    public static final int SEC_PARTS_KEYFORM_COUNTS = 6;
    /** Section index for part visibility flags. */
    public static final int SEC_PARTS_IS_VISIBLE = 7;
    /** Section index for part enabled flags. */
    public static final int SEC_PARTS_IS_ENABLED = 8;
    /** Section index for part parent-part indices. */
    public static final int SEC_PARTS_PARENT_PART_INDICES = 9;
    /** Section index for deformer runtime table. */
    public static final int SEC_DEFORMERS_RUNTIME = 10;
    /** Section index for deformer IDs. */
    public static final int SEC_DEFORMERS_IDS = 11;
    /** Section index for ArtMesh runtime slot 0. */
    public static final int SEC_ART_MESHES_RUNTIME_0 = 29;
    /** Section index for ArtMesh runtime slot 1. */
    public static final int SEC_ART_MESHES_RUNTIME_1 = 30;
    /** Section index for ArtMesh runtime slot 2. */
    public static final int SEC_ART_MESHES_RUNTIME_2 = 31;
    /** Section index for ArtMesh runtime table. */
    public static final int SEC_ART_MESHES_RUNTIME = 32;
    /** Section index for ArtMesh IDs. */
    public static final int SEC_ART_MESHES_IDS = 33;
    /** Section index for ArtMesh keyform binding indices. */
    public static final int SEC_ART_MESHES_KEYFORM_BINDING_INDICES = 34;
    /** Section index for ArtMesh keyform begin indices. */
    public static final int SEC_ART_MESHES_KEYFORM_BEGIN_INDICES = 35;
    /** Section index for ArtMesh keyform counts. */
    public static final int SEC_ART_MESHES_KEYFORM_COUNTS = 36;
    /** Section index for ArtMesh visibility flags. */
    public static final int SEC_ART_MESHES_IS_VISIBLE = 37;
    /** Section index for ArtMesh enabled flags. */
    public static final int SEC_ART_MESHES_IS_ENABLED = 38;
    /** Section index for ArtMesh parent-part indices. */
    public static final int SEC_ART_MESHES_PARENT_PART_INDICES = 39;
    /** Section index for ArtMesh parent-deformer indices. */
    public static final int SEC_ART_MESHES_PARENT_DEFORMER_INDICES = 40;
    /** Section index for ArtMesh texture atlas indices. */
    public static final int SEC_ART_MESHES_TEXTURE_NOS = 41;
    /** Section index for ArtMesh drawable flags. */
    public static final int SEC_ART_MESHES_DRAWABLE_FLAGS = 42;
    /** Section index for ArtMesh vertex counts. */
    public static final int SEC_ART_MESHES_VERTEX_COUNTS = 43;
    /** Section index for ArtMesh UV begin indices. */
    public static final int SEC_ART_MESHES_UV_BEGIN_INDICES = 44;
    /** Section index for ArtMesh position-index begin offsets. */
    public static final int SEC_ART_MESHES_POS_INDEX_BEGIN_INDICES = 45;
    /** Section index for ArtMesh position-index counts. */
    public static final int SEC_ART_MESHES_POS_INDEX_COUNTS = 46;
    /** Section index for ArtMesh clipping mask begin indices. */
    public static final int SEC_ART_MESHES_MASK_BEGIN_INDICES = 47;
    /** Section index for ArtMesh clipping mask counts. */
    public static final int SEC_ART_MESHES_MASK_COUNTS = 48;
    /** Section index for parameter runtime table. */
    public static final int SEC_PARAMETERS_RUNTIME = 49;
    /** Section index for parameter IDs. */
    public static final int SEC_PARAMETERS_IDS = 50;
    /** Section index for parameter maximum values. */
    public static final int SEC_PARAMETERS_MAX_VALUES = 51;
    /** Section index for parameter minimum values. */
    public static final int SEC_PARAMETERS_MIN_VALUES = 52;
    /** Section index for parameter default values. */
    public static final int SEC_PARAMETERS_DEFAULT_VALUES = 53;
    /** Section index for part keyform draw orders. */
    public static final int SEC_PART_KEYFORMS_DRAW_ORDERS = 58;
    /** Section index for ArtMesh keyform opacities. */
    public static final int SEC_ART_MESH_KEYFORMS_OPACITIES = 68;
    /** Section index for ArtMesh keyform draw orders. */
    public static final int SEC_ART_MESH_KEYFORMS_DRAW_ORDERS = 69;
    /** Section index for ArtMesh keyform position begin indices. */
    public static final int SEC_ART_MESH_KEYFORMS_POS_BEGIN_INDICES = 70;
    /** Section index for keyform vertex positions. */
    public static final int SEC_KEYFORM_POSITIONS = 71;
    /** Section index for UV coordinates. */
    public static final int SEC_UVS = 78;
    /** Section index for triangle vertex indices. */
    public static final int SEC_VERTEX_INDICES = 79;
    /** Section index for ArtMesh clipping masks. */
    public static final int SEC_ART_MESH_MASKS = 80;
    /** Section index for draw-order group begin indices. */
    public static final int SEC_DRAW_ORDER_GROUPS_BEGIN = 81;
    /** Section index for draw-order group counts. */
    public static final int SEC_DRAW_ORDER_GROUPS_COUNTS = 82;
    /** Section index for draw-order group total counts. */
    public static final int SEC_DRAW_ORDER_GROUPS_TOTAL_COUNTS = 83;
    /** Section index for draw-order group maximum values. */
    public static final int SEC_DRAW_ORDER_GROUPS_MAX = 84;
    /** Section index for draw-order group minimum values. */
    public static final int SEC_DRAW_ORDER_GROUPS_MIN = 85;
    /** Section index for draw-order group object types. */
    public static final int SEC_DRAW_ORDER_GROUP_OBJECTS_TYPES = 86;
    /** Section index for draw-order group object indices. */
    public static final int SEC_DRAW_ORDER_GROUP_OBJECTS_INDICES = 87;
    /** Section index for draw-order group object self indices. */
    public static final int SEC_DRAW_ORDER_GROUP_OBJECTS_SELF_INDICES = 88;
    /** Section index for glue runtime table. */
    public static final int SEC_GLUE_RUNTIME = 89;
    /** Section index for glue IDs. */
    public static final int SEC_GLUE_IDS = 90;
    /** Section index for glue ArtMesh A indices. */
    public static final int SEC_GLUE_ART_MESH_A = 94;
    /** Section index for glue ArtMesh B indices. */
    public static final int SEC_GLUE_ART_MESH_B = 95;
    /** Section index for ArtMesh keyform color begin indices. */
    public static final int SEC_ART_MESHES_KEYFORM_COLOR_BEGIN = 107;
    /** Section index for keyform multiply color red channel. */
    public static final int SEC_KEYFORM_MULTIPLY_COLORS_R = 108;
    /** Section index for keyform multiply color green channel. */
    public static final int SEC_KEYFORM_MULTIPLY_COLORS_G = 109;
    /** Section index for keyform multiply color blue channel. */
    public static final int SEC_KEYFORM_MULTIPLY_COLORS_B = 110;
    /** Section index for keyform screen color red channel. */
    public static final int SEC_KEYFORM_SCREEN_COLORS_R = 111;
    /** Section index for keyform screen color green channel. */
    public static final int SEC_KEYFORM_SCREEN_COLORS_G = 112;
    /** Section index for keyform screen color blue channel. */
    public static final int SEC_KEYFORM_SCREEN_COLORS_B = 113;
    /** Section index for blend-shape keyform binding begin offsets. */
    public static final int SEC_BLEND_SHAPE_KEYFORM_BINDINGS_KEYFORM_BEGIN = 121;
    /** Section index for blend-shape keyform binding counts. */
    public static final int SEC_BLEND_SHAPE_KEYFORM_BINDINGS_KEYFORM_COUNTS = 122;
    /** Section index for blend-shape ArtMesh target indices. */
    public static final int SEC_BLEND_SHAPE_ART_MESH_TARGETS = 128;
    /** Section index for blend-shape ArtMesh binding begin offsets. */
    public static final int SEC_BLEND_SHAPE_ART_MESH_BINDING_BEGIN = 129;
    /** Section index for blend-shape ArtMesh binding counts. */
    public static final int SEC_BLEND_SHAPE_ART_MESH_BINDING_COUNTS = 130;
    /** Section index for ArtMesh keyform multiply color indices. */
    public static final int SEC_ART_MESH_KEYFORMS_MULTIPLY_COLOR_INDICES = 141;
    /** Section index for ArtMesh keyform screen color indices. */
    public static final int SEC_ART_MESH_KEYFORMS_SCREEN_COLOR_INDICES = 142;
    /** First section index belonging to Cubism 5.3+ extended tail tables. */
    public static final int SEC_EXTENDED_TAIL_START = 143;
    /** Section index for v6 part offscreen indices. */
    public static final int SEC_V6_PARTS_OFFSCREEN_INDICES = 152;
    /** Section index for v6 ArtMesh advanced blend modes. */
    public static final int SEC_V6_ART_MESHES_BLEND_MODES = 153;
    /** Section index for v6 part clip indices. */
    public static final int SEC_V6_PARTS_CLIP_INDICES = 160;

    /** Draw-order group object type identifier for an ArtMesh. */
    public static final int DRAW_ORDER_OBJECT_TYPE_ART_MESH = 0;

    private static final byte MAGIC_0 = 'M';
    private static final byte MAGIC_1 = 'O';
    private static final byte MAGIC_2 = 'C';
    private static final byte MAGIC_3 = '3';
    private static final int HEADER_VERSION_OFFSET = 4;
    private static final int HEADER_BIG_ENDIAN_OFFSET = 5;
    private static final int INT_BYTES = 4;
    private static final int SHORT_BYTES = 2;
    private static final int CANVAS_MIN_BYTES = 20;
    private static final int MIN_BASE_SECTIONS = 101;
    private static final int MIN_BASE_COUNTS = 23;
    private static final int UNSIGNED_SHORT_MASK = 0xFFFF;
    private static final int UNSIGNED_BYTE_MASK = 0xFF;

    private final byte[] bytes;
    private final int version;
    private final ByteOrder byteOrder;
    private final int[] sectionOffsets;
    private final int[] counts;

    private Moc3Binary(
            final byte[] bytes,
            final int version,
            final ByteOrder byteOrder,
            final int[] sectionOffsets,
            final int[] counts) {
        this.bytes = bytes;
        this.version = version;
        this.byteOrder = byteOrder;
        this.sectionOffsets = sectionOffsets;
        this.counts = counts;
    }

    /**
     * Canvas geometry metadata parsed from the MOC3 header table.
     *
     * @param pixelsPerUnit pixels per Cubism unit
     * @param originX canvas origin X coordinate
     * @param originY canvas origin Y coordinate
     * @param width canvas width in pixels
     * @param height canvas height in pixels
     */
    public record CanvasInfo(float pixelsPerUnit, float originX, float originY, float width, float height) {}

    /**
     * Parses and validates a MOC3 byte payload; throws {@link IllegalArgumentException} when malformed.
     *
     * @param raw raw MOC3 bytes (copied defensively)
     * @return parsed {@link Moc3Binary}
     */
    public static Moc3Binary parse(final byte[] raw) {
        return parseInternal(raw, true);
    }

    /**
     * Parses and validates a caller-owned MOC3 byte payload without cloning.
     *
     * <p>Callers must relinquish all references to {@code owned} after invocation.</p>
     *
     * @param owned caller-owned MOC3 byte buffer
     * @return parsed {@link Moc3Binary} wrapping {@code owned}
     */
    public static Moc3Binary wrapOwned(final byte[] owned) {
        return parseInternal(owned, false);
    }

    /**
     * Parses and validates a MOC3 byte payload without cloning for read-only inspection.
     *
     * <p>Callers must not mutate the returned instance or concurrently mutate {@code raw}.</p>
     *
     * @param raw raw MOC3 byte buffer
     * @return read-only {@link Moc3Binary} view
     */
    public static Moc3Binary parseReadOnly(final byte[] raw) {
        return parseInternal(raw, false);
    }

    private static Moc3Binary parseInternal(final byte[] raw, final boolean copy) {
        Objects.requireNonNull(raw, "raw");
        if (raw.length < HEADER_SIZE_BYTES + INT_BYTES) {
            throw new IllegalArgumentException("moc3 payload shorter than header");
        }
        if (raw[0] != MAGIC_0 || raw[1] != MAGIC_1 || raw[2] != MAGIC_2 || raw[3] != MAGIC_3) {
            throw new IllegalArgumentException("moc3 magic header mismatch");
        }
        final int version = raw[HEADER_VERSION_OFFSET] & UNSIGNED_BYTE_MASK;
        if (version < MIN_SUPPORTED_VERSION || version > MAX_SUPPORTED_VERSION) {
            throw new IllegalArgumentException("unsupported moc3 version: " + version);
        }
        final ByteOrder order = raw[HEADER_BIG_ENDIAN_OFFSET] != 0 ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN;
        final ByteBuffer view = ByteBuffer.wrap(raw).order(order);
        final int countInfoOffset = view.getInt(HEADER_SIZE_BYTES);
        if (countInfoOffset <= HEADER_SIZE_BYTES
                || countInfoOffset > raw.length
                || ((countInfoOffset - HEADER_SIZE_BYTES) % INT_BYTES) != 0) {
            throw new IllegalArgumentException("invalid moc3 section table offset: " + countInfoOffset);
        }
        final int sectionSlots = (countInfoOffset - HEADER_SIZE_BYTES) / INT_BYTES;
        if (sectionSlots < MIN_BASE_SECTIONS) {
            throw new IllegalArgumentException("moc3 section table too small: " + sectionSlots);
        }
        final int[] offsets = new int[sectionSlots];
        int previousPositive = HEADER_SIZE_BYTES;
        for (int i = 0; i < sectionSlots; i++) {
            final int offset = view.getInt(HEADER_SIZE_BYTES + i * INT_BYTES);
            if (offset < 0 || offset > raw.length) {
                throw new IllegalArgumentException("moc3 section offset out of bounds at index " + i);
            }
            if (offset > 0) {
                if (offset < previousPositive) {
                    throw new IllegalArgumentException("moc3 section offset is non-monotonic at index " + i);
                }
                previousPositive = offset;
            }
            offsets[i] = offset;
        }
        final int canvasOffset = offsets[SEC_CANVAS_INFO];
        if (canvasOffset <= countInfoOffset || ((canvasOffset - countInfoOffset) % INT_BYTES) != 0) {
            throw new IllegalArgumentException("invalid moc3 count info table span");
        }
        final int countLength = (canvasOffset - countInfoOffset) / INT_BYTES;
        if (countLength < MIN_BASE_COUNTS) {
            throw new IllegalArgumentException("moc3 count table too small: " + countLength);
        }
        final int[] counts = new int[countLength];
        for (int i = 0; i < countLength; i++) {
            final int count = view.getInt(countInfoOffset + i * INT_BYTES);
            if (count < 0) {
                throw new IllegalArgumentException("negative moc3 count at index " + i);
            }
            counts[i] = count;
        }
        if (sectionSize(offsets, raw.length, SEC_CANVAS_INFO) < CANVAS_MIN_BYTES) {
            throw new IllegalArgumentException("moc3 canvas section truncated");
        }
        return new Moc3Binary(copy ? raw.clone() : raw, version, order, offsets, counts);
    }

    /**
     * Returns true when {@code raw} begins with the 4-byte {@code MOC3} magic header.
     * @param raw candidate byte array
     * @return {@code true} if {@code raw} starts with {@code MOC3}
     */
    public static boolean hasMoc3Magic(final byte[] raw) {
        return raw != null
                && raw.length >= HEADER_VERSION_OFFSET
                && raw[0] == MAGIC_0
                && raw[1] == MAGIC_1
                && raw[2] == MAGIC_2
                && raw[3] == MAGIC_3;
    }

    /**
     * Returns an immutable copy of the current binary bytes.
     * @return cloned MOC3 byte array
     */
    public byte[] toBytes() {
        return bytes.clone();
    }

    /**
     * Returns the binary byte length without cloning the backing array.
     * @return binary length in bytes
     */
    public int byteLength() {
        return bytes.length;
    }

    /**
     * Returns the lowercase SHA-256 hex digest of the binary bytes without cloning.
     * @return lowercase SHA-256 hex string
     */
    public String sha256Hex() {
        return Sha256.hex(bytes);
    }

    /**
     * Writes the leading {@code length} header bytes into {@code out} without cloning the whole file.
     * @param out target byte stream
     * @param length number of leading bytes to write
     */
    public void writeHeaderTableTo(final ByteArrayOutputStream out, final int length) {
        out.write(bytes, 0, length);
    }

    /**
     * Writes the current binary directly to {@code path} without allocating an intermediate clone.
     * @param path destination file path
     * @throws IOException if writing fails
     */
    public void writeTo(final Path path) throws IOException {
        Files.write(path, bytes);
    }

    /**
     * Returns the MOC3 binary format version.
     * @return format version
     */
    public int version() {
        return version;
    }

    /**
     * Returns the byte order declared in the MOC3 header.
     * @return header byte order
     */
    public ByteOrder byteOrder() {
        return byteOrder;
    }

    /**
     * Returns the number of section offset slots in the header table.
     * @return section slot count
     */
    public int sectionSlotCount() {
        return sectionOffsets.length;
    }

    /**
     * Returns the byte offset of {@code sectionIndex}, or {@code 0} if absent.
     * @param sectionIndex section table index
     * @return byte offset or {@code 0}
     */
    public int sectionOffset(final int sectionIndex) {
        if (sectionIndex < 0 || sectionIndex >= sectionOffsets.length) {
            return 0;
        }
        return sectionOffsets[sectionIndex];
    }

    /**
     * Returns the byte length of {@code sectionIndex}, or {@code 0} if absent.
     * @param sectionIndex section table index
     * @return section size in bytes
     */
    public int sectionSize(final int sectionIndex) {
        return sectionSize(sectionOffsets, bytes.length, sectionIndex);
    }

    /**
     * Returns the count-table entry at {@code countIndex}, or {@code 0} if out of range.
     * @param countIndex count table index
     * @return entry count
     */
    public int count(final int countIndex) {
        if (countIndex < 0 || countIndex >= counts.length) {
            return 0;
        }
        return counts[countIndex];
    }

    /**
     * Returns the number of entries in the count info table.
     * @return count table length
     */
    public int countTableLength() {
        return counts.length;
    }

    /**
     * Reads canvas geometry metadata from {@link #SEC_CANVAS_INFO}.
     * @return parsed canvas info
     */
    public CanvasInfo canvasInfo() {
        final int base = sectionOffset(SEC_CANVAS_INFO);
        final ByteBuffer view = buffer();
        return new CanvasInfo(
                view.getFloat(base),
                view.getFloat(base + INT_BYTES),
                view.getFloat(base + 2 * INT_BYTES),
                view.getFloat(base + 3 * INT_BYTES),
                view.getFloat(base + 4 * INT_BYTES));
    }

    /**
     * Returns the part count.
     * @return part count
     */
    public int partCount() {
        return count(COUNT_PARTS);
    }

    /**
     * Returns the deformer count.
     * @return deformer count
     */
    public int deformerCount() {
        return count(COUNT_DEFORMERS);
    }

    /**
     * Returns the ArtMesh count.
     * @return ArtMesh count
     */
    public int artMeshCount() {
        return count(COUNT_ART_MESHES);
    }

    /**
     * Returns the parameter count.
     * @return parameter count
     */
    public int parameterCount() {
        return count(COUNT_PARAMETERS);
    }

    /**
     * Returns the ArtMesh keyform count.
     * @return ArtMesh keyform count
     */
    public int artMeshKeyformCount() {
        return count(COUNT_ART_MESH_KEYFORMS);
    }

    /**
     * Returns the keyform position float count.
     * @return keyform position float count
     */
    public int keyformPositionFloatCount() {
        return count(COUNT_KEYFORM_POSITIONS);
    }

    /**
     * Returns the UV float count.
     * @return UV float count
     */
    public int uvFloatCount() {
        return count(COUNT_UVS);
    }

    /**
     * Returns the vertex index count.
     * @return vertex index count
     */
    public int vertexIndexCount() {
        return count(COUNT_VERTEX_INDICES);
    }

    /**
     * Returns the ArtMesh mask count.
     * @return ArtMesh mask count
     */
    public int artMeshMaskCount() {
        return count(COUNT_ART_MESH_MASKS);
    }

    /**
     * Returns the draw-order group count.
     * @return draw-order group count
     */
    public int drawOrderGroupCount() {
        return count(COUNT_DRAW_ORDER_GROUPS);
    }

    /**
     * Returns the draw-order group object count.
     * @return draw-order group object count
     */
    public int drawOrderGroupObjectCount() {
        return count(COUNT_DRAW_ORDER_GROUP_OBJECTS);
    }

    /**
     * Returns the glue count.
     * @return glue count
     */
    public int glueCount() {
        return count(COUNT_GLUE);
    }

    /**
     * Returns the blend-shape keyform binding count.
     * @return blend-shape keyform binding count
     */
    public int blendShapeKeyformBindingCount() {
        return count(COUNT_BLEND_SHAPE_KEYFORM_BINDINGS);
    }

    /**
     * Returns the blend-shape ArtMesh count.
     * @return blend-shape ArtMesh count
     */
    public int blendShapeArtMeshCount() {
        return count(COUNT_BLEND_SHAPE_ART_MESHES);
    }

    /**
     * Reads all part IDs.
     * @return immutable list of part IDs
     */
    public List<String> partIds() {
        return readIdTable(SEC_PARTS_IDS, partCount());
    }

    /**
     * Overwrites the part ID at {@code index} in place.
     * @param index part index
     * @param id replacement identifier
     */
    public void writePartId(final int index, final String id) {
        writeIdSlot(SEC_PARTS_IDS, partCount(), index, id);
    }

    /**
     * Reads all deformer IDs.
     * @return immutable list of deformer IDs
     */
    public List<String> deformerIds() {
        return readIdTable(SEC_DEFORMERS_IDS, deformerCount());
    }

    /**
     * Overwrites the deformer ID at {@code index} in place.
     * @param index deformer index
     * @param id replacement identifier
     */
    public void writeDeformerId(final int index, final String id) {
        writeIdSlot(SEC_DEFORMERS_IDS, deformerCount(), index, id);
    }

    /**
     * Reads all ArtMesh IDs.
     * @return immutable list of ArtMesh IDs
     */
    public List<String> artMeshIds() {
        return readIdTable(SEC_ART_MESHES_IDS, artMeshCount());
    }

    /**
     * Overwrites the ArtMesh ID at {@code index} in place.
     * @param index ArtMesh index
     * @param id replacement identifier
     */
    public void writeArtMeshId(final int index, final String id) {
        writeIdSlot(SEC_ART_MESHES_IDS, artMeshCount(), index, id);
    }

    /**
     * Reads all parameter IDs.
     * @return immutable list of parameter IDs
     */
    public List<String> parameterIds() {
        return readIdTable(SEC_PARAMETERS_IDS, parameterCount());
    }

    /**
     * Overwrites the parameter ID at {@code index} in place.
     * @param index parameter index
     * @param id replacement identifier
     */
    public void writeParameterId(final int index, final String id) {
        writeIdSlot(SEC_PARAMETERS_IDS, parameterCount(), index, id);
    }

    /**
     * Reads all glue IDs.
     * @return immutable list of glue IDs
     */
    public List<String> glueIds() {
        return readIdTable(SEC_GLUE_IDS, glueCount());
    }

    /**
     * Overwrites the glue ID at {@code index} in place.
     * @param index glue index
     * @param id replacement identifier
     */
    public void writeGlueId(final int index, final String id) {
        writeIdSlot(SEC_GLUE_IDS, glueCount(), index, id);
    }

    /**
     * Reads {@code count} 32-bit integers from {@code sectionIndex}.
     * @param sectionIndex section table index
     * @param count number of ints to read
     * @return integer array
     */
    public int[] readIntSection(final int sectionIndex, final int count) {
        if (count == 0) {
            return new int[0];
        }
        final int offset = requirePresentSection(sectionIndex, count * INT_BYTES);
        final ByteBuffer view = buffer();
        final int[] result = new int[count];
        for (int i = 0; i < count; i++) {
            result[i] = view.getInt(offset + i * INT_BYTES);
        }
        return result;
    }

    /**
     * Writes 32-bit integers into {@code sectionIndex} in place.
     * @param sectionIndex section table index
     * @param values integer values to write
     */
    public void writeIntSection(final int sectionIndex, final int[] values) {
        if (values.length == 0) {
            return;
        }
        final int offset = requirePresentSection(sectionIndex, values.length * INT_BYTES);
        final ByteBuffer view = buffer();
        for (int i = 0; i < values.length; i++) {
            view.putInt(offset + i * INT_BYTES, values[i]);
        }
    }

    /**
     * Reads {@code count} raw bytes from {@code sectionIndex}.
     * @param sectionIndex section table index
     * @param count number of bytes to read
     * @return byte array
     */
    public byte[] readByteSection(final int sectionIndex, final int count) {
        if (count == 0) {
            return new byte[0];
        }
        final int offset = requirePresentSection(sectionIndex, count);
        return Arrays.copyOfRange(bytes, offset, offset + count);
    }

    /**
     * Reads {@code count} 32-bit floats from {@code sectionIndex}.
     * @param sectionIndex section table index
     * @param count number of floats to read
     * @return float array
     */
    public float[] readFloatSection(final int sectionIndex, final int count) {
        if (count == 0) {
            return new float[0];
        }
        final int offset = requirePresentSection(sectionIndex, count * INT_BYTES);
        final ByteBuffer view = buffer();
        final float[] result = new float[count];
        for (int i = 0; i < count; i++) {
            result[i] = view.getFloat(offset + i * INT_BYTES);
        }
        return result;
    }

    /**
     * Writes 32-bit floats into {@code sectionIndex} in place.
     * @param sectionIndex section table index
     * @param values float values to write
     */
    public void writeFloatSection(final int sectionIndex, final float[] values) {
        if (values.length == 0) {
            return;
        }
        final int offset = requirePresentSection(sectionIndex, values.length * INT_BYTES);
        final ByteBuffer view = buffer();
        for (int i = 0; i < values.length; i++) {
            view.putFloat(offset + i * INT_BYTES, values[i]);
        }
    }

    /**
     * Reads {@code count} unsigned 16-bit integers from {@code sectionIndex}.
     * @param sectionIndex section table index
     * @param count number of unsigned shorts to read
     * @return int array of zero-extended unsigned 16-bit values
     */
    public int[] readUnsignedShortSection(final int sectionIndex, final int count) {
        if (count == 0) {
            return new int[0];
        }
        final int offset = requirePresentSection(sectionIndex, count * SHORT_BYTES);
        final ByteBuffer view = buffer();
        final int[] result = new int[count];
        for (int i = 0; i < count; i++) {
            result[i] = view.getShort(offset + i * SHORT_BYTES) & UNSIGNED_SHORT_MASK;
        }
        return result;
    }

    /**
     * Copies the raw byte range of {@code sectionIndex}, or returns an empty array if absent.
     * @param sectionIndex section table index
     * @return copied section bytes
     */
    public byte[] copySectionBytes(final int sectionIndex) {
        final int offset = sectionOffset(sectionIndex);
        final int size = sectionSize(sectionIndex);
        if (offset <= 0 || size <= 0) {
            return new byte[0];
        }
        return Arrays.copyOfRange(bytes, offset, offset + size);
    }

    /**
     * Returns true when any Cubism 5.3 offscreen or part-mask extension section holds non-empty data.
     * @return {@code true} if unsupported extended tail sections are present
     */
    public boolean hasUnsupportedExtendedTailSections() {
        for (int i = SEC_EXTENDED_TAIL_START; i < sectionOffsets.length; i++) {
            if (i == SEC_V6_PARTS_OFFSCREEN_INDICES
                    || i == SEC_V6_ART_MESHES_BLEND_MODES
                    || i == SEC_V6_PARTS_CLIP_INDICES) {
                continue;
            }
            if (sectionSize(i) > 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns true when part {@code partIndex} carries a non-default extended offscreen or clip link.
     * @param partIndex part index
     * @return {@code true} if the part uses extended composition
     */
    public boolean partHasExtendedComposition(final int partIndex) {
        if (hasUnsupportedExtendedTailSections()) {
            return true;
        }
        if (sectionSize(SEC_V6_PARTS_OFFSCREEN_INDICES) >= (partIndex + 1) * INT_BYTES) {
            final int value = buffer().getInt(sectionOffset(SEC_V6_PARTS_OFFSCREEN_INDICES) + partIndex * INT_BYTES);
            if (value != -1) {
                return true;
            }
        }
        if (sectionSize(SEC_V6_PARTS_CLIP_INDICES) >= (partIndex + 1) * INT_BYTES) {
            final int value = buffer().getInt(sectionOffset(SEC_V6_PARTS_CLIP_INDICES) + partIndex * INT_BYTES);
            if (value != -1) {
                return true;
            }
        }
        return false;
    }

    /**
     * Rounds {@code size} up to the next multiple of {@link #SECTION_ALIGNMENT_BYTES}.
     * @param size unaligned byte size
     * @return 64-byte aligned size
     */
    public static int align64(final int size) {
        if (size <= 0) {
            return 0;
        }
        final int remainder = size % SECTION_ALIGNMENT_BYTES;
        return remainder == 0 ? size : size + (SECTION_ALIGNMENT_BYTES - remainder);
    }

    /**
     * Rounds a float count up to the next multiple of {@link #KEYFORM_POSITION_FLOAT_ALIGNMENT}.
     * @param floatCount unaligned float count
     * @return aligned float count
     */
    public static int alignKeyformFloats(final int floatCount) {
        if (floatCount <= 0) {
            return 0;
        }
        final int remainder = floatCount % KEYFORM_POSITION_FLOAT_ALIGNMENT;
        return remainder == 0 ? floatCount : floatCount + (KEYFORM_POSITION_FLOAT_ALIGNMENT - remainder);
    }

    private ByteBuffer buffer() {
        return ByteBuffer.wrap(bytes).order(byteOrder);
    }

    private List<String> readIdTable(final int sectionIndex, final int count) {
        if (count == 0) {
            return List.of();
        }
        final int offset = requirePresentSection(sectionIndex, count * ID_SLOT_BYTES);
        final List<String> ids = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            final int slotStart = offset + i * ID_SLOT_BYTES;
            int length = 0;
            while (length < ID_SLOT_BYTES && bytes[slotStart + length] != 0) {
                length++;
            }
            ids.add(new String(bytes, slotStart, length, StandardCharsets.UTF_8));
        }
        return List.copyOf(ids);
    }

    private void writeIdSlot(final int sectionIndex, final int count, final int index, final String id) {
        Objects.requireNonNull(id, "id");
        if (index < 0 || index >= count) {
            throw new IndexOutOfBoundsException("id slot index out of range: " + index + "/" + count);
        }
        final byte[] encoded = id.getBytes(StandardCharsets.UTF_8);
        if (encoded.length == 0 || encoded.length > MAX_ID_UTF8_BYTES) {
            throw new IllegalArgumentException("moc3 id must encode to 1-" + MAX_ID_UTF8_BYTES + " UTF-8 bytes");
        }
        final int offset = requirePresentSection(sectionIndex, count * ID_SLOT_BYTES);
        final int slotStart = offset + index * ID_SLOT_BYTES;
        Arrays.fill(bytes, slotStart, slotStart + ID_SLOT_BYTES, (byte) 0);
        System.arraycopy(encoded, 0, bytes, slotStart, encoded.length);
    }

    private int requirePresentSection(final int sectionIndex, final int requiredBytes) {
        final int offset = sectionOffset(sectionIndex);
        final int available = sectionSize(sectionIndex);
        if (offset <= 0 || available < requiredBytes) {
            throw new IllegalArgumentException(
                    "moc3 section " + sectionIndex + " requires " + requiredBytes + " bytes, available=" + available);
        }
        return offset;
    }

    private static int sectionSize(final int[] offsets, final int fileLength, final int sectionIndex) {
        if (sectionIndex < 0 || sectionIndex >= offsets.length) {
            return 0;
        }
        final int start = offsets[sectionIndex];
        if (start <= 0) {
            return 0;
        }
        for (int next = sectionIndex + 1; next < offsets.length; next++) {
            if (offsets[next] > 0) {
                return offsets[next] - start;
            }
        }
        return fileLength - start;
    }
}
