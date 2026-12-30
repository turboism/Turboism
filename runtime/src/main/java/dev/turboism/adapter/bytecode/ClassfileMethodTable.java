package dev.turboism.adapter.bytecode;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Minimal, zero-ASM, fail-closed binary classfile method-table index used to identify which methods
 * changed between an original classfile and an intermediate rewritten classfile.
 */
public final class ClassfileMethodTable {

    private static final int CLASS_MAGIC = 0xCAFEBABE;
    private static final int CONSTANT_POOL_START = 10;

    /**
     * Identity of one method within a parsed classfile.
     *
     * @param name exact JVM method name
     * @param descriptor exact JVM method descriptor
     */
    public record MethodKey(String name, String descriptor) {}

    private record MethodSlice(int accessFlags, boolean hasCode, int codeStart, int exTableEnd, boolean duplicate) {}

    private final String className;
    private final int cpCount;
    private final int cpEnd;
    private final int bsmCount;
    private final int bsmDataStart;
    private final int bsmDataEnd;
    private final Map<MethodKey, MethodSlice> methods;

    private ClassfileMethodTable(
            final String className,
            final int cpCount,
            final int cpEnd,
            final int bsmCount,
            final int bsmDataStart,
            final int bsmDataEnd,
            final Map<MethodKey, MethodSlice> methods) {
        this.className = className;
        this.cpCount = cpCount;
        this.cpEnd = cpEnd;
        this.bsmCount = bsmCount;
        this.bsmDataStart = bsmDataStart;
        this.bsmDataEnd = bsmDataEnd;
        this.methods = methods;
    }

    /**
     * Returns all parsed method keys declared in this classfile.
     *
     * @return unmodifiable set of declared method keys
     */
    public Set<MethodKey> methodKeys() {
        return Set.copyOf(methods.keySet());
    }

    /**
     * Computes the set of methods whose access flags, presence, or {@code Code} +
     * {@code exception_table} bytes differ between {@code orig} and {@code curr}.
     *
     * <p>Returns {@code null} (fail-closed) if either table is {@code null}, if {@code this_class}
     * changed, or if the constant-pool or {@code BootstrapMethods} prefix was not preserved byte
     * for byte.</p>
     *
     * @param originalBytes original classfile bytes
     * @param orig parsed table for {@code originalBytes}, or {@code null}
     * @param currentBytes rewritten classfile bytes
     * @param curr parsed table for {@code currentBytes}, or {@code null}
     * @return set of modified/added/removed/duplicate methods, or {@code null} to force full parse
     */
    public static Set<MethodKey> diffModifiedMethods(
            final byte[] originalBytes,
            final ClassfileMethodTable orig,
            final byte[] currentBytes,
            final ClassfileMethodTable curr) {
        if (orig == null || curr == null) {
            return null;
        }
        if (!orig.className.equals(curr.className)) {
            return null;
        }
        if (curr.cpCount < orig.cpCount || curr.cpEnd < orig.cpEnd) {
            return null;
        }
        if (!Arrays.equals(
                originalBytes, CONSTANT_POOL_START, orig.cpEnd, currentBytes, CONSTANT_POOL_START, orig.cpEnd)) {
            return null;
        }
        if (orig.bsmCount > 0) {
            final int origBsmLen = orig.bsmDataEnd - orig.bsmDataStart;
            if (curr.bsmCount < orig.bsmCount
                    || curr.bsmDataEnd - curr.bsmDataStart < origBsmLen
                    || !Arrays.equals(
                            originalBytes,
                            orig.bsmDataStart,
                            orig.bsmDataEnd,
                            currentBytes,
                            curr.bsmDataStart,
                            curr.bsmDataStart + origBsmLen)) {
                return null;
            }
        }
        final Set<MethodKey> modified = new HashSet<>();
        for (final Map.Entry<MethodKey, MethodSlice> entry : curr.methods.entrySet()) {
            final MethodKey id = entry.getKey();
            final MethodSlice currSlice = entry.getValue();
            final MethodSlice origSlice = orig.methods.get(id);
            if (origSlice == null
                    || currSlice.duplicate
                    || origSlice.duplicate
                    || currSlice.accessFlags != origSlice.accessFlags
                    || currSlice.hasCode != origSlice.hasCode) {
                modified.add(id);
            } else if (currSlice.hasCode
                    && !Arrays.equals(
                            originalBytes,
                            origSlice.codeStart,
                            origSlice.exTableEnd,
                            currentBytes,
                            currSlice.codeStart,
                            currSlice.exTableEnd)) {
                modified.add(id);
            }
        }
        for (final MethodKey id : orig.methods.keySet()) {
            if (!curr.methods.containsKey(id)) {
                modified.add(id);
            }
        }
        return modified;
    }

    /**
     * Parses the constant pool, method table, and {@code BootstrapMethods} slices of a classfile.
     *
     * @param bytes raw classfile bytes
     * @return parsed table, or {@code null} if {@code bytes} is malformed or uses an unknown CP tag
     */
    public static ClassfileMethodTable parse(final byte[] bytes) {
        if (bytes == null || bytes.length < CONSTANT_POOL_START) {
            return null;
        }
        if (readInt(bytes, 0) != CLASS_MAGIC) {
            return null;
        }
        final int cpCount = readU2(bytes, 8);
        if (cpCount < 1) {
            return null;
        }
        final int[] cpOffsets = new int[cpCount];
        final byte[] cpTags = new byte[cpCount];
        int pos = CONSTANT_POOL_START;
        for (int i = 1; i < cpCount; i++) {
            if (pos >= bytes.length) {
                return null;
            }
            final int tag = bytes[pos] & 0xFF;
            cpTags[i] = (byte) tag;
            cpOffsets[i] = pos + 1;
            pos++;
            switch (tag) {
                case 1 -> { // CONSTANT_Utf8
                    if (pos + 2 > bytes.length) return null;
                    final int len = readU2(bytes, pos);
                    pos += 2 + len;
                }
                case 3, 4, 9, 10, 11, 12, 17, 18 -> pos += 4;
                case 5, 6 -> { // CONSTANT_Long, CONSTANT_Double occupy 2 slots
                    pos += 8;
                    i++;
                    if (i >= cpCount) return null;
                }
                case 7, 8, 16, 19, 20 -> pos += 2;
                case 15 -> pos += 3;
                default -> {
                    return null;
                }
            }
            if (pos > bytes.length) {
                return null;
            }
        }
        final int cpEnd = pos;
        if (pos + 8 > bytes.length) {
            return null;
        }
        final int thisClassIndex = readU2(bytes, pos + 2);
        final String className = readClassName(bytes, cpTags, cpOffsets, cpCount, thisClassIndex);
        if (className == null) {
            return null;
        }
        final int interfacesCount = readU2(bytes, pos + 6);
        pos += 8 + interfacesCount * 2;
        if (pos + 2 > bytes.length) {
            return null;
        }
        // Skip fields
        final int fieldsCount = readU2(bytes, pos);
        pos += 2;
        for (int i = 0; i < fieldsCount; i++) {
            if (pos + 8 > bytes.length) return null;
            final int attrCount = readU2(bytes, pos + 6);
            pos += 8;
            pos = skipAttributes(bytes, pos, attrCount);
            if (pos < 0) return null;
        }
        // Parse methods
        if (pos + 2 > bytes.length) {
            return null;
        }
        final int methodsCount = readU2(bytes, pos);
        pos += 2;
        final Map<MethodKey, MethodSlice> methods = new HashMap<>(Math.max(4, methodsCount * 2));
        for (int i = 0; i < methodsCount; i++) {
            if (pos + 8 > bytes.length) return null;
            final int accessFlags = readU2(bytes, pos);
            final int nameIndex = readU2(bytes, pos + 2);
            final int descIndex = readU2(bytes, pos + 4);
            final int attrCount = readU2(bytes, pos + 6);
            pos += 8;
            final String name = readUtf8(bytes, cpTags, cpOffsets, cpCount, nameIndex);
            final String desc = readUtf8(bytes, cpTags, cpOffsets, cpCount, descIndex);
            if (name == null || desc == null) {
                return null;
            }
            boolean hasCode = false;
            int codeStart = 0;
            int exTableEnd = 0;
            for (int a = 0; a < attrCount; a++) {
                if (pos + 6 > bytes.length) return null;
                final int attrNameIndex = readU2(bytes, pos);
                final int attrLength = readInt(bytes, pos + 2);
                pos += 6;
                if (attrLength < 0 || pos + attrLength > bytes.length) return null;
                if (!hasCode && utf8EqualsAscii(bytes, cpTags, cpOffsets, cpCount, attrNameIndex, "Code")) {
                    if (attrLength < 10) return null;
                    final int codeLength = readInt(bytes, pos + 4);
                    if (codeLength < 0 || 8 + codeLength + 2 > attrLength) return null;
                    final int exTableOffset = pos + 8 + codeLength;
                    final int exTableLength = readU2(bytes, exTableOffset);
                    final int exEnd = exTableOffset + 2 + exTableLength * 8;
                    if (exEnd > pos + attrLength) return null;
                    hasCode = true;
                    codeStart = pos + 8;
                    exTableEnd = exEnd;
                }
                pos += attrLength;
            }
            final MethodKey id = new MethodKey(name, desc);
            final MethodSlice existing = methods.get(id);
            methods.put(id, new MethodSlice(accessFlags, hasCode, codeStart, exTableEnd, existing != null));
        }
        // Scan class attributes for BootstrapMethods
        if (pos + 2 > bytes.length) {
            return null;
        }
        final int classAttrCount = readU2(bytes, pos);
        pos += 2;
        int bsmCount = 0;
        int bsmDataStart = 0;
        int bsmDataEnd = 0;
        for (int a = 0; a < classAttrCount; a++) {
            if (pos + 6 > bytes.length) return null;
            final int attrNameIndex = readU2(bytes, pos);
            final int attrLength = readInt(bytes, pos + 2);
            pos += 6;
            if (attrLength < 0 || pos + attrLength > bytes.length) return null;
            if (utf8EqualsAscii(bytes, cpTags, cpOffsets, cpCount, attrNameIndex, "BootstrapMethods")) {
                if (attrLength < 2) return null;
                bsmCount = readU2(bytes, pos);
                bsmDataStart = pos + 2;
                bsmDataEnd = pos + attrLength;
            }
            pos += attrLength;
        }
        return new ClassfileMethodTable(className, cpCount, cpEnd, bsmCount, bsmDataStart, bsmDataEnd, methods);
    }

    private static int skipAttributes(final byte[] bytes, int pos, final int count) {
        for (int i = 0; i < count; i++) {
            if (pos + 6 > bytes.length) return -1;
            final int len = readInt(bytes, pos + 2);
            pos += 6;
            if (len < 0 || pos + len > bytes.length) return -1;
            pos += len;
        }
        return pos;
    }

    private static String readClassName(
            final byte[] bytes, final byte[] cpTags, final int[] cpOffsets, final int cpCount, final int classIndex) {
        if (classIndex <= 0 || classIndex >= cpCount || cpTags[classIndex] != 7) {
            return null;
        }
        final int nameIndex = readU2(bytes, cpOffsets[classIndex]);
        return readUtf8(bytes, cpTags, cpOffsets, cpCount, nameIndex);
    }

    private static boolean utf8EqualsAscii(
            final byte[] bytes,
            final byte[] cpTags,
            final int[] cpOffsets,
            final int cpCount,
            final int index,
            final String ascii) {
        if (index <= 0 || index >= cpCount || cpTags[index] != 1) {
            return false;
        }
        final int off = cpOffsets[index];
        final int len = readU2(bytes, off);
        if (len != ascii.length()) {
            return false;
        }
        final int dataOff = off + 2;
        for (int i = 0; i < len; i++) {
            if ((bytes[dataOff + i] & 0xFF) != ascii.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    private static String readUtf8(
            final byte[] bytes, final byte[] cpTags, final int[] cpOffsets, final int cpCount, final int index) {
        if (index <= 0 || index >= cpCount || cpTags[index] != 1) {
            return null;
        }
        final int off = cpOffsets[index];
        final int len = readU2(bytes, off);
        final int dataOff = off + 2;
        for (int i = 0; i < len; i++) {
            if (bytes[dataOff + i] < 0) {
                try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes, off, 2 + len))) {
                    return in.readUTF();
                } catch (IOException ignored) {
                    return null;
                }
            }
        }
        return new String(bytes, dataOff, len, StandardCharsets.ISO_8859_1);
    }

    private static int readU2(final byte[] bytes, final int offset) {
        return ((bytes[offset] & 0xFF) << 8) | (bytes[offset + 1] & 0xFF);
    }

    private static int readInt(final byte[] bytes, final int offset) {
        return ((bytes[offset] & 0xFF) << 24)
                | ((bytes[offset + 1] & 0xFF) << 16)
                | ((bytes[offset + 2] & 0xFF) << 8)
                | (bytes[offset + 3] & 0xFF);
    }
}
