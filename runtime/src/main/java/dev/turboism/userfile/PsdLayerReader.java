package dev.turboism.userfile;

import dev.turboism.sdk.cubism.clipmask.PsdClipMaskDocumentSnapshot.PsdLayerSnapshot;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Reads the 8-bit PSD layer table without decoding pixel channels. */
final class PsdLayerReader {
    private static final int SIGNATURE = 0x38425053, VERSION = 1, DEPTH = 8;
    private static final int DEPTH_OFFSET = 22, HEADER_SIZE = 26;
    private static final int BOUNDS_BYTES = 16, CHANNEL_BYTES = 6, BLEND_KEY_AND_OPACITY = 5;
    private static final int TAG_HEADER = Integer.BYTES * 3;
    private static final int BLEND_SIGNATURE = 0x3842494d, HIDDEN = 2;
    private static final int NAME = 0x6c756e69, SECTION = 0x6c736374, NESTED = 0x6c73646b;
    private static final int LEAF = 0, OPEN = 1, CLOSED = 2, END = 3;
    private static final int MAX_DEPTH = 128, MAX_NAME = 4096, WORD = 2, ALIGNMENT = 4;
    private static final String INVALID = "Invalid or unsupported PSD layer metadata";
    private static final String UNNAMED = "<unnamed>";

    private PsdLayerReader() {}

    static List<PsdLayerSnapshot> read(FileChannel channel, long size) throws IOException {
        var file = new Cursor(channel);
        if (file.int32() != SIGNATURE || file.int16() != VERSION) throw new IOException(INVALID);
        file.seek(DEPTH_OFFSET);
        if (file.int16() != DEPTH) throw new IOException(INVALID);
        file.seek(HEADER_SIZE);
        file.seek(file.blockEnd(size));
        file.seek(file.blockEnd(size));
        long section = file.blockEnd(size);
        if (file.position == section) return List.of();
        long table = file.blockEnd(section);
        if (file.position == table) return List.of();
        int count = Math.abs((int) file.int16());
        if (file.position > table) throw new IOException(INVALID);
        var stack = new ArrayDeque<Folder>();
        stack.push(new Folder());
        // PSD stores siblings from bottom to top. Each folder has its own clipping base.
        for (int index = 0; index < count; index++) {
            if (Thread.currentThread().isInterrupted()) throw new IOException(INVALID);
            file.skip(BOUNDS_BYTES);
            file.skip(CHANNEL_BYTES * Short.toUnsignedInt(file.int16()));
            if (file.int32() != BLEND_SIGNATURE) throw new IOException(INVALID);
            file.skip(BLEND_KEY_AND_OPACITY);
            boolean clipping = file.octet() != 0;
            boolean visible = (file.octet() & HIDDEN) == 0;
            file.octet();
            long extra = file.blockEnd(table);
            file.seek(file.blockEnd(extra));
            file.seek(file.blockEnd(extra));
            int length = file.octet();
            String name = file.text(length, StandardCharsets.US_ASCII);
            file.skip(Math.floorMod(-length - Byte.BYTES, ALIGNMENT));
            int kind = LEAF;
            while (extra - file.position >= TAG_HEADER) {
                if (file.int32() != BLEND_SIGNATURE) throw new IOException(INVALID);
                int key = file.int32();
                long end = file.blockEnd(extra);
                long padding = (end - file.position) % WORD;
                if (key == NAME) {
                    int chars = file.int32();
                    if (chars < 0 || chars > MAX_NAME) throw new IllegalArgumentException(INVALID);
                    name = file.text(chars * Character.BYTES, StandardCharsets.UTF_16BE)
                            .replace("\u0000", "");
                } else if (key == SECTION || key == NESTED) {
                    kind = file.int32();
                }
                file.seek(end);
                file.skip(padding);
            }
            file.seek(extra);
            if (kind == END) {
                if (stack.size() >= MAX_DEPTH) throw new IllegalArgumentException(INVALID);
                stack.push(new Folder());
                continue;
            }
            var children =
                    switch (kind) {
                        case OPEN, CLOSED -> stack.pop().layers();
                        case LEAF -> List.<PsdLayerSnapshot>of();
                        default -> throw new IllegalArgumentException(INVALID);
                    };
            if (stack.isEmpty()) throw new IllegalArgumentException(INVALID);
            var parent = stack.element();
            String id = Integer.toString(index);
            parent.items.addFirst(new PsdLayerSnapshot(
                    id,
                    name.isBlank() ? UNNAMED : name,
                    visible,
                    clipping,
                    List.of(),
                    clipping ? Optional.ofNullable(parent.base) : Optional.empty(),
                    children));
            if (!clipping) parent.base = id;
        }
        if (stack.size() != 1) throw new IllegalArgumentException(INVALID);
        return stack.pop().layers();
    }

    /** Keeps PSD section offsets independent of the buffered stream's read-ahead position. */
    private static final class Cursor {
        private final DataInputStream input;
        private long position;

        Cursor(FileChannel channel) {
            input = new DataInputStream(new BufferedInputStream(Channels.newInputStream(channel)));
        }

        int int32() throws IOException {
            position += Integer.BYTES;
            return input.readInt();
        }

        short int16() throws IOException {
            position += Short.BYTES;
            return input.readShort();
        }

        int octet() throws IOException {
            position += Byte.BYTES;
            return input.readUnsignedByte();
        }

        long blockEnd(long parentEnd) throws IOException {
            long length = Integer.toUnsignedLong(int32());
            long end = position + length;
            if (end > parentEnd) throw new IOException(INVALID);
            return end;
        }

        String text(int length, Charset charset) throws IOException {
            byte[] bytes = new byte[length];
            input.readFully(bytes);
            position += length;
            return new String(bytes, charset);
        }

        void seek(long end) throws IOException {
            skip(end - position);
        }

        void skip(long length) throws IOException {
            if (length < 0) throw new IOException(INVALID);
            input.skipNBytes(length);
            position += length;
        }
    }

    private static final class Folder {
        private final Deque<PsdLayerSnapshot> items = new ArrayDeque<>();
        private String base;

        List<PsdLayerSnapshot> layers() {
            return List.copyOf(items);
        }
    }
}
