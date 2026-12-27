package dev.turboism.plugin.modelimport3d;

import dev.turboism.plugin.ioutils.PluginSha256;

/** Computes lowercase hexadecimal SHA-256 digests for deterministic 3D model import artifacts. */
final class ModelImportDigests {

    private ModelImportDigests() {}

    static String sha256Hex(final byte[] bytes) {
        return PluginSha256.hex(bytes);
    }
}
