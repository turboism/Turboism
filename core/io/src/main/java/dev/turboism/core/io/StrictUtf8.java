package dev.turboism.core.io;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Stateless strict UTF-8 BOM detection and decoding helpers configured with
 * {@link CodingErrorAction#REPORT} for malformed input and unmappable characters.
 */
public final class StrictUtf8 {

    private static final byte BOM_0 = (byte) 0xEF;
    private static final byte BOM_1 = (byte) 0xBB;
    private static final byte BOM_2 = (byte) 0xBF;

    private StrictUtf8() {}

    /**
     * Returns {@code true} if {@code bytes} starts with the UTF-8 BOM ({@code EF BB BF}).
     *
     * @param bytes the bytes
     * @return {@code true} if has bom
     */
    public static boolean hasBom(final byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        return bytes.length >= 3 && bytes[0] == BOM_0 && bytes[1] == BOM_1 && bytes[2] == BOM_2;
    }

    /**
     * Throws {@link CharacterCodingException} if {@code bytes} starts with a UTF-8 BOM.
     *
     * @param bytes the bytes
     * @throws java.nio.charset.CharacterCodingException if an error occurs
     */
    public static void rejectBom(final byte[] bytes) throws CharacterCodingException {
        if (hasBom(bytes)) {
            throw new CharacterCodingException();
        }
    }

    /**
     * Throws the caller-supplied exception if {@code bytes} starts with a UTF-8 BOM.
     *
     * @param <E> the element type
     * @param bytes the bytes
     * @param exceptionSupplier the exception supplier
     * @throws E if an error occurs
     */
    public static <E extends Exception> void rejectBom(final byte[] bytes, final Supplier<E> exceptionSupplier)
            throws E {
        Objects.requireNonNull(exceptionSupplier, "exceptionSupplier");
        if (hasBom(bytes)) {
            throw Objects.requireNonNull(exceptionSupplier.get(), "exception");
        }
    }

    /**
     * Decodes {@code bytes} as strict UTF-8, reporting malformed and unmappable sequences.
     *
     * @param bytes the bytes
     * @return the decode strict
     * @throws java.nio.charset.CharacterCodingException if an error occurs
     */
    public static String decodeStrict(final byte[] bytes) throws CharacterCodingException {
        Objects.requireNonNull(bytes, "bytes");
        return decodeStrict(bytes, 0, bytes.length);
    }

    /**
     * Decodes a slice of {@code bytes} as strict UTF-8, reporting malformed and unmappable sequences.
     *
     * @param bytes the bytes
     * @param offset the offset
     * @param length the length
     * @return the decode strict
     * @throws java.nio.charset.CharacterCodingException if an error occurs
     */
    public static String decodeStrict(final byte[] bytes, final int offset, final int length)
            throws CharacterCodingException {
        Objects.requireNonNull(bytes, "bytes");
        return StandardCharsets.UTF_8
                .newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes, offset, length))
                .toString();
    }

    /**
     * Rejects a leading UTF-8 BOM and decodes {@code bytes} as strict UTF-8.
     *
     * @param bytes the bytes
     * @return the decode strict without bom
     * @throws java.nio.charset.CharacterCodingException if an error occurs
     */
    public static String decodeStrictWithoutBom(final byte[] bytes) throws CharacterCodingException {
        rejectBom(bytes);
        return decodeStrict(bytes);
    }
}
