package dev.turboism.plugin.modelimport3d;

import dev.turboism.plugin.modelimport3d.reader.ModelInputNormalizer;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;

/** Test-only independent JVM witness; no filesystem, network or editor access. */
public final class NormalizationProcessWitness {
    public static void main(String[] args) throws Exception {
        byte[] normalized = ModelInputNormalizer.normalize(Base64.getDecoder().decode(args[0]));
        System.out.println(
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(normalized)));
    }
}
