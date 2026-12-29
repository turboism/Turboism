package dev.turboism.plugin.modelimport3d.model;

import dev.turboism.plugin.ioutils.PluginSha256;

/** Computes lowercase hexadecimal SHA-256 digests for deterministic 3D model import artifacts. */
public final class ModelImportDigests {

    private ModelImportDigests() {}

    /**
     * Returns or handles sha256 hex.
     *
     * @param bytes the bytes
     * @return the sha256 hex result
     */
    public static String sha256Hex(final byte[] bytes) {
        return PluginSha256.hex(bytes);
    }
}
