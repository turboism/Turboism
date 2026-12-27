package dev.turboism.plugin.ioutils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/**
 * SHA-256 digest and lowercase hexadecimal formatting utilities shared by first-party Turboism
 * plugins.
 */
public final class PluginSha256 {

    private static final String ALGORITHM = "SHA-256";
    private static final String UNAVAILABLE_MESSAGE = "SHA-256 is unavailable";

    private PluginSha256() {}

    /**
     * Returns a fresh SHA-256 {@link MessageDigest} for incremental updates.
     *
     * @return a new SHA-256 digest instance
     * @throws IllegalStateException when the JDK does not provide SHA-256
     */
    public static MessageDigest digest() {
        try {
            return MessageDigest.getInstance(ALGORITHM);
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(UNAVAILABLE_MESSAGE, unavailable);
        }
    }

    /**
     * Computes the raw 32-byte SHA-256 digest of {@code bytes}.
     *
     * @param bytes input bytes to digest
     * @return the 32-byte SHA-256 digest
     */
    public static byte[] bytes(final byte[] bytes) {
        return digest().digest(Objects.requireNonNull(bytes, "bytes"));
    }

    /**
     * Computes the raw 32-byte SHA-256 digest of UTF-8 encoded {@code text}.
     *
     * @param text input text to digest
     * @return the 32-byte SHA-256 digest
     */
    public static byte[] bytes(final String text) {
        return bytes(Objects.requireNonNull(text, "text").getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Computes the lowercase hexadecimal SHA-256 digest of {@code bytes}.
     *
     * @param bytes input bytes to digest
     * @return 64-character lowercase hexadecimal digest
     */
    public static String hex(final byte[] bytes) {
        return HexFormat.of().formatHex(bytes(bytes));
    }

    /**
     * Computes the lowercase hexadecimal SHA-256 digest of UTF-8 encoded {@code text}.
     *
     * @param text input text to digest
     * @return 64-character lowercase hexadecimal digest
     */
    public static String hex(final String text) {
        return hex(Objects.requireNonNull(text, "text").getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Finalizes {@code digest} and returns its lowercase hexadecimal representation.
     *
     * @param digest populated digest instance to finalize
     * @return 64-character lowercase hexadecimal digest
     */
    public static String hex(final MessageDigest digest) {
        return HexFormat.of().formatHex(Objects.requireNonNull(digest, "digest").digest());
    }
}
