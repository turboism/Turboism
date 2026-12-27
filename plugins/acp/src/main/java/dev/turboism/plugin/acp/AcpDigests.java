package dev.turboism.plugin.acp;

import dev.turboism.plugin.ioutils.PluginSha256;

/** Computes lowercase hexadecimal SHA-256 digests for ACP identifiers. */
final class AcpDigests {

    private AcpDigests() {}

    static String sha256Hex(final String text) {
        return PluginSha256.hex(text);
    }
}
