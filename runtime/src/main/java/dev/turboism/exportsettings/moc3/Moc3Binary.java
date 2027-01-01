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

    public static final int HEADER_SIZE_BYTES = 64;
    public static final int SECTION_ALIGNMENT_BYTES = 64;
    public static final int KEYFORM_POSITION_FLOAT_ALIGNMENT = 16;
    public static final int ID_SLOT_BYTES = 64;
    public static final int MAX_ID_UTF8_BYTES = 63;
    public static final int MIN_SUPPORTED_VERSION = 3;
    public static final int MAX_SUPPORTED_VERSION = 6;
    public static final int VERSION_MULTIPLY_SCREEN = 4;
    public static final int VERSION_V5 = 5;
    public static final int VERSION_V5_3 = 6;

    public static final int COUNT_PARTS = 0;
    public static final int COUNT_DEFORMERS = 1;
    public static final int COUNT_WARP_DEFORMERS = 2;
    public static final int COUNT_ROTATION_DEFORMERS = 3;
    public static final int COUNT_ART_MESHES = 4;
    public static final int COUNT_PARAMETERS = 5;
    public static final int COUNT_PART_KEYFORMS = 6;
    public static final int COUNT_WARP_DEFORMER_KEYFORMS = 7;
    public static final int COUNT_ROTATION_DEFORMER_KEYFORMS = 8;
    public static final int COUNT_ART_MESH_KEYFORMS = 9;
    public static final int COUNT_KEYFORM_POSITIONS = 10;
    public static final int COUNT_PARAMETER_BINDING_INDICES = 11;
    public static final int COUNT_KEYFORM_BINDINGS = 12;
    public static final int COUNT_PARAMETER_BINDINGS = 13;
    public static final int COUNT_KEYS = 14;
    public static final int COUNT_UVS = 15;
    public static final int COUNT_VERTEX_INDICES = 16;
    public static final int COUNT_ART_MESH_MASKS = 17;
    public static final int COUNT_DRAW_ORDER_GROUPS = 18;
    public static final int COUNT_DRAW_ORDER_GROUP_OBJECTS = 19;
    public static final int COUNT_GLUE = 20;
    public static final int COUNT_GLUE_INFO = 21;
    public static final int COUNT_GLUE_KEYFORMS = 22;
    public static final int COUNT_KEYFORM_MULTIPLY_COLORS = 23;
    public static final int COUNT_KEYFORM_SCREEN_COLORS = 24;
    public static final int COUNT_BLEND_SHAPE_PARAMETER_BINDINGS = 25;
    public static final int COUNT_BLEND_SHAPE_KEYFORM_BINDINGS = 26;
    public static final int COUNT_BLEND_SHAPE_WARP_DEFORMERS = 27;
    public static final int COUNT_BLEND_SHAPE_ART_MESHES = 28;

    public static final int SEC_COUNT_INFO = 0;
    public static final int SEC_CANVAS_INFO = 1;
    public static final int SEC_PARTS_RUNTIME = 2;
    public static final int SEC_PARTS_IDS = 3;
    public static final int SEC_PARTS_KEYFORM_BINDING_INDICES = 4;
    public static final int SEC_PARTS_KEYFORM_BEGIN_INDICES = 5;
    public static final int SEC_PARTS_KEYFORM_COUNTS = 6;
    public static final int SEC_PARTS_IS_VISIBLE = 7;
    public static final int SEC_PARTS_IS_ENABLED = 8;
    public static final int SEC_PARTS_PARENT_PART_INDICES = 9;
    public static final int SEC_DEFORMERS_RUNTIME = 10;
    public static final int SEC_DEFORMERS_IDS = 11;
    public static final int SEC_ART_MESHES_RUNTIME_0 = 29;
    public static final int SEC_ART_MESHES_RUNTIME_1 = 30;
    public static final int SEC_ART_MESHES_RUNTIME_2 = 31;
    public static final int SEC_ART_MESHES_RUNTIME = 32;
    public static final int SEC_ART_MESHES_IDS = 33;
    public static final int SEC_ART_MESHES_KEYFORM_BINDING_INDICES = 34;
    public static final int SEC_ART_MESHES_KEYFORM_BEGIN_INDICES = 35;
    public static final int SEC_ART_MESHES_KEYFORM_COUNTS = 36;
    public static final int SEC_ART_MESHES_IS_VISIBLE = 37;
    public static final int SEC_ART_MESHES_IS_ENABLED = 38;
    public static final int SEC_ART_MESHES_PARENT_PART_INDICES = 39;
    public static final int SEC_ART_MESHES_PARENT_DEFORMER_INDICES = 40;
    public static final int SEC_ART_MESHES_TEXTURE_NOS = 41;
    public static final int SEC_ART_MESHES_DRAWABLE_FLAGS = 42;
    public static final int SEC_ART_MESHES_VERTEX_COUNTS = 43;
    public static final int SEC_ART_MESHES_UV_BEGIN_INDICES = 44;
    public static final int SEC_ART_MESHES_POS_INDEX_BEGIN_INDICES = 45;
    public static final int SEC_ART_MESHES_POS_INDEX_COUNTS = 46;
    public static final int SEC_ART_MESHES_MASK_BEGIN_INDICES = 47;
    public static final int SEC_ART_MESHES_MASK_COUNTS = 48;
    public static final int SEC_PARAMETERS_RUNTIME = 49;
    public static final int SEC_PARAMETERS_IDS = 50;
    public static final int SEC_PARAMETERS_MAX_VALUES = 51;
    public static final int SEC_PARAMETERS_MIN_VALUES = 52;
    public static final int SEC_PARAMETERS_DEFAULT_VALUES = 53;
    public static final int SEC_PART_KEYFORMS_DRAW_ORDERS = 58;
    public static final int SEC_ART_MESH_KEYFORMS_OPACITIES = 68;
    public static final int SEC_ART_MESH_KEYFORMS_DRAW_ORDERS = 69;
    public static final int SEC_ART_MESH_KEYFORMS_POS_BEGIN_INDICES = 70;
    public static final int SEC_KEYFORM_POSITIONS = 71;
    public static final int SEC_UVS = 78;
    public static final int SEC_VERTEX_INDICES = 79;
    public static final int SEC_ART_MESH_MASKS = 80;
    public static final int SEC_DRAW_ORDER_GROUPS_BEGIN = 81;
    public static final int SEC_DRAW_ORDER_GROUPS_COUNTS = 82;
    public static final int SEC_DRAW_ORDER_GROUPS_TOTAL_COUNTS = 83;
    public static final int SEC_DRAW_ORDER_GROUPS_MAX = 84;
    public static final int SEC_DRAW_ORDER_GROUPS_MIN = 85;
    public static final int SEC_DRAW_ORDER_GROUP_OBJECTS_TYPES = 86;
    public static final int SEC_DRAW_ORDER_GROUP_OBJECTS_INDICES = 87;
    public static final int SEC_DRAW_ORDER_GROUP_OBJECTS_SELF_INDICES = 88;
    public static final int SEC_GLUE_RUNTIME = 89;
    public static final int SEC_GLUE_IDS = 90;
    public static final int SEC_GLUE_ART_MESH_A = 94;
    public static final int SEC_GLUE_ART_MESH_B = 95;
    public static final int SEC_ART_MESHES_KEYFORM_COLOR_BEGIN = 107;
    public static final int SEC_KEYFORM_MULTIPLY_COLORS_R = 108;
    public static final int SEC_KEYFORM_MULTIPLY_COLORS_G = 109;
    public static final int SEC_KEYFORM_MULTIPLY_COLORS_B = 110;
    public static final int SEC_KEYFORM_SCREEN_COLORS_R = 111;
    public static final int SEC_KEYFORM_SCREEN_COLORS_G = 112;
    public static final int SEC_KEYFORM_SCREEN_COLORS_B = 113;
    public static final int SEC_BLEND_SHAPE_KEYFORM_BINDINGS_KEYFORM_BEGIN = 121;
    public static final int SEC_BLEND_SHAPE_KEYFORM_BINDINGS_KEYFORM_COUNTS = 122;
    public static final int SEC_BLEND_SHAPE_ART_MESH_TARGETS = 128;
    public static final int SEC_BLEND_SHAPE_ART_MESH_BINDING_BEGIN = 129;
    public static final int SEC_BLEND_SHAPE_ART_MESH_BINDING_COUNTS = 130;
    public static final int SEC_ART_MESH_KEYFORMS_MULTIPLY_COLOR_INDICES = 141;
    public static final int SEC_ART_MESH_KEYFORMS_SCREEN_COLOR_INDICES = 142;
    public static final int SEC_EXTENDED_TAIL_START = 143;
    public static final int SEC_V6_PARTS_OFFSCREEN_INDICES = 152;
    public static final int SEC_V6_ART_MESHES_BLEND_MODES = 153;
    public static final int SEC_V6_PARTS_CLIP_INDICES = 160;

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

    /** Canvas geometry metadata parsed from the MOC3 header table. */
    public record CanvasInfo(float pixelsPerUnit, float originX, float originY, float width, float height) {}

    /** Parses and validates a MOC3 byte payload; throws {@link IllegalArgumentException} when malformed. */
    public static Moc3Binary parse(final byte[] raw) {
        return parseInternal(raw, true);
    }

    /**
     * Parses and validates a caller-owned MOC3 byte payload without cloning.
     *
     * <p>Callers must relinquish all references to {@code owned} after invocation.</p>
     */
    public static Moc3Binary wrapOwned(final byte[] owned) {
        return parseInternal(owned, false);
    }

    /**
     * Parses and validates a MOC3 byte payload without cloning for read-only inspection.
     *
     * <p>Callers must not mutate the returned instance or concurrently mutate {@code raw}.</p>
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

    /** Returns true when {@code raw} begins with the 4-byte {@code MOC3} magic header. */
    public static boolean hasMoc3Magic(final byte[] raw) {
        return raw != null
                && raw.length >= HEADER_VERSION_OFFSET
                && raw[0] == MAGIC_0
                && raw[1] == MAGIC_1
                && raw[2] == MAGIC_2
                && raw[3] == MAGIC_3;
    }

    /** Returns an immutable copy of the current binary bytes. */
    public byte[] toBytes() {
        return bytes.clone();
    }

    /** Returns the binary byte length without cloning the backing array. */
    public int byteLength() {
        return bytes.length;
    }

    /** Returns the lowercase SHA-256 hex digest of the binary bytes without cloning. */
    public String sha256Hex() {
        return Sha256.hex(bytes);
    }

    /** Writes the leading {@code length} header bytes into {@code out} without cloning the whole file. */
    public void writeHeaderTableTo(final ByteArrayOutputStream out, final int length) {
        out.write(bytes, 0, length);
    }

    /** Writes the current binary directly to {@code path} without allocating an intermediate clone. */
    public void writeTo(final Path path) throws IOException {
        Files.write(path, bytes);
    }

    public int version() {
        return version;
    }

    public ByteOrder byteOrder() {
        return byteOrder;
    }

    public int sectionSlotCount() {
        return sectionOffsets.length;
    }

    public int sectionOffset(final int sectionIndex) {
        if (sectionIndex < 0 || sectionIndex >= sectionOffsets.length) {
            return 0;
        }
        return sectionOffsets[sectionIndex];
    }

    public int sectionSize(final int sectionIndex) {
        return sectionSize(sectionOffsets, bytes.length, sectionIndex);
    }

    public int count(final int countIndex) {
        if (countIndex < 0 || countIndex >= counts.length) {
            return 0;
        }
        return counts[countIndex];
    }

    public int countTableLength() {
        return counts.length;
    }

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

    public int partCount() {
        return count(COUNT_PARTS);
    }

    public int deformerCount() {
        return count(COUNT_DEFORMERS);
    }

    public int artMeshCount() {
        return count(COUNT_ART_MESHES);
    }

    public int parameterCount() {
        return count(COUNT_PARAMETERS);
    }

    public int artMeshKeyformCount() {
        return count(COUNT_ART_MESH_KEYFORMS);
    }

    public int keyformPositionFloatCount() {
        return count(COUNT_KEYFORM_POSITIONS);
    }

    public int uvFloatCount() {
        return count(COUNT_UVS);
    }

    public int vertexIndexCount() {
        return count(COUNT_VERTEX_INDICES);
    }

    public int artMeshMaskCount() {
        return count(COUNT_ART_MESH_MASKS);
    }

    public int drawOrderGroupCount() {
        return count(COUNT_DRAW_ORDER_GROUPS);
    }

    public int drawOrderGroupObjectCount() {
        return count(COUNT_DRAW_ORDER_GROUP_OBJECTS);
    }

    public int glueCount() {
        return count(COUNT_GLUE);
    }

    public int blendShapeKeyformBindingCount() {
        return count(COUNT_BLEND_SHAPE_KEYFORM_BINDINGS);
    }

    public int blendShapeArtMeshCount() {
        return count(COUNT_BLEND_SHAPE_ART_MESHES);
    }

    public List<String> partIds() {
        return readIdTable(SEC_PARTS_IDS, partCount());
    }

    public void writePartId(final int index, final String id) {
        writeIdSlot(SEC_PARTS_IDS, partCount(), index, id);
    }

    public List<String> deformerIds() {
        return readIdTable(SEC_DEFORMERS_IDS, deformerCount());
    }

    public void writeDeformerId(final int index, final String id) {
        writeIdSlot(SEC_DEFORMERS_IDS, deformerCount(), index, id);
    }

    public List<String> artMeshIds() {
        return readIdTable(SEC_ART_MESHES_IDS, artMeshCount());
    }

    public void writeArtMeshId(final int index, final String id) {
        writeIdSlot(SEC_ART_MESHES_IDS, artMeshCount(), index, id);
    }

    public List<String> parameterIds() {
        return readIdTable(SEC_PARAMETERS_IDS, parameterCount());
    }

    public void writeParameterId(final int index, final String id) {
        writeIdSlot(SEC_PARAMETERS_IDS, parameterCount(), index, id);
    }

    public List<String> glueIds() {
        return readIdTable(SEC_GLUE_IDS, glueCount());
    }

    public void writeGlueId(final int index, final String id) {
        writeIdSlot(SEC_GLUE_IDS, glueCount(), index, id);
    }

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

    public byte[] readByteSection(final int sectionIndex, final int count) {
        if (count == 0) {
            return new byte[0];
        }
        final int offset = requirePresentSection(sectionIndex, count);
        return Arrays.copyOfRange(bytes, offset, offset + count);
    }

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

    public byte[] copySectionBytes(final int sectionIndex) {
        final int offset = sectionOffset(sectionIndex);
        final int size = sectionSize(sectionIndex);
        if (offset <= 0 || size <= 0) {
            return new byte[0];
        }
        return Arrays.copyOfRange(bytes, offset, offset + size);
    }

    /** Returns true when any Cubism 5.3 offscreen or part-mask extension section holds non-empty data. */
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

    /** Returns true when part {@code partIndex} carries a non-default extended offscreen or clip link. */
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

    /** Rounds {@code size} up to the next multiple of {@link #SECTION_ALIGNMENT_BYTES}. */
    public static int align64(final int size) {
        if (size <= 0) {
            return 0;
        }
        final int remainder = size % SECTION_ALIGNMENT_BYTES;
        return remainder == 0 ? size : size + (SECTION_ALIGNMENT_BYTES - remainder);
    }

    /** Rounds a float count up to the next multiple of {@link #KEYFORM_POSITION_FLOAT_ALIGNMENT}. */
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
