package dev.turboism.plugin.ioutils;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.junit.jupiter.api.Test;

final class PluginSha256Test {

    private static final String EMPTY_SHA256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";
    private static final String ABC_SHA256 = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

    @Test
    void hexMatchesKnownVectors() {
        assertEquals(EMPTY_SHA256, PluginSha256.hex(""));
        assertEquals(EMPTY_SHA256, PluginSha256.hex(new byte[0]));
        assertEquals(ABC_SHA256, PluginSha256.hex("abc"));
        assertEquals(ABC_SHA256, PluginSha256.hex("abc".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void incrementalDigestMatchesSingleShot() {
        final MessageDigest digest = PluginSha256.digest();
        digest.update("a".getBytes(StandardCharsets.UTF_8));
        digest.update("bc".getBytes(StandardCharsets.UTF_8));
        assertEquals(ABC_SHA256, PluginSha256.hex(digest));
        assertArrayEquals(PluginSha256.bytes("abc"), PluginSha256.bytes("abc".getBytes(StandardCharsets.UTF_8)));
    }
}
