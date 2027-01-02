package dev.turboism.core.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class StrictUtf8Test {

    @Test
    void detectsAndRejectsUtf8Bom() throws Exception {
        final byte[] withBom = new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'a'};
        final byte[] withoutBom = "hello".getBytes(StandardCharsets.UTF_8);
        final byte[] shortBytes = new byte[] {(byte) 0xEF, (byte) 0xBB};

        assertTrue(StrictUtf8.hasBom(withBom));
        assertFalse(StrictUtf8.hasBom(withoutBom));
        assertFalse(StrictUtf8.hasBom(shortBytes));

        assertThrows(CharacterCodingException.class, () -> StrictUtf8.rejectBom(withBom));
        assertThrows(
                IllegalArgumentException.class,
                () -> StrictUtf8.rejectBom(withBom, () -> new IllegalArgumentException("no bom")));
        StrictUtf8.rejectBom(withoutBom);
    }

    @Test
    void decodesValidUtf8AndRejectsMalformedBytes() throws Exception {
        final byte[] valid = "Turboism 日本語".getBytes(StandardCharsets.UTF_8);
        assertEquals("Turboism 日本語", StrictUtf8.decodeStrict(valid));
        assertEquals("Turboism 日本語", StrictUtf8.decodeStrictWithoutBom(valid));
        assertEquals("Turboism", StrictUtf8.decodeStrict(valid, 0, 8));

        final byte[] malformed = new byte[] {(byte) 0xC3, (byte) 0x28};
        assertThrows(CharacterCodingException.class, () -> StrictUtf8.decodeStrict(malformed));
        assertThrows(CharacterCodingException.class, () -> StrictUtf8.decodeStrictWithoutBom(malformed));

        final byte[] bomPrefix = new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'o', 'k'};
        assertThrows(CharacterCodingException.class, () -> StrictUtf8.decodeStrictWithoutBom(bomPrefix));
    }
}
