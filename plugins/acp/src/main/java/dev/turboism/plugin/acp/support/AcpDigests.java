package dev.turboism.plugin.acp.support;

import dev.turboism.plugin.ioutils.PluginSha256;

/** Computes lowercase hexadecimal SHA-256 digests for ACP identifiers. */
public final class AcpDigests {

    private AcpDigests() {}

    /**
     * Handles sha256 hex.
     *
     * @param text the text
     * @return the result
     */
    public static String sha256Hex(final String text) {
        return PluginSha256.hex(text);
    }
}
