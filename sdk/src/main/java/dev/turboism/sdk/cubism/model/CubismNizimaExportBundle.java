package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable companion payload for {@link CubismMocExportType#NIZIMA} dual-resolution three-bundle
 * exports ({@code export.zip}, {@code preview.zip}, and {@code original.zip}).
 *
 * <p>No host objects or raw filesystem paths escape through this value: {@link #sourceFileName()}
 * contains only the validated {@code .cmo3} leaf filename, and {@link #sourceCmo3Bytes()} returns
 * a defensive copy of the owned source bytes.</p>
 *
 * @param modelName sanitized nizima model base name (never blank)
 * @param previewTextures owned preview-resolution texture pages in MOC texture-index order
 * @param previewModelJson optional {@code .model3.json} payload for {@code preview.zip}
 * @param sourceFileName validated leaf filename of the saved {@code .cmo3} source file (no path separators)
 * @param sourceCmo3Bytes owned {@code .cmo3} source file bytes for {@code original.zip}
 */
@CubismEditor
public record CubismNizimaExportBundle(
        String modelName,
        List<CubismExportTexture> previewTextures,
        Optional<String> previewModelJson,
        String sourceFileName,
        byte[] sourceCmo3Bytes) {
    /** Maximum permitted {@code .cmo3} source payload length in bytes. */
    public static final int MAX_SOURCE_CMO3_BYTES = CubismMocExport.MAX_MOC_BYTES;

    private static final String CMO3_SUFFIX = ".cmo3";

    /**
     * Validates nizima model name, bounded preview textures, optional preview model JSON,
     * leaf-only {@code .cmo3} filename, and bounded {@code .cmo3} bytes.
     *
     * @param modelName sanitized nizima model base name
     * @param previewTextures owned preview-resolution texture pages
     * @param previewModelJson optional preview {@code .model3.json} payload
     * @param sourceFileName leaf filename of the saved {@code .cmo3} file
     * @param sourceCmo3Bytes owned {@code .cmo3} source bytes
     */
    public CubismNizimaExportBundle {
        Objects.requireNonNull(modelName, "modelName");
        Objects.requireNonNull(previewTextures, "previewTextures");
        Objects.requireNonNull(previewModelJson, "previewModelJson");
        Objects.requireNonNull(sourceFileName, "sourceFileName");
        Objects.requireNonNull(sourceCmo3Bytes, "sourceCmo3Bytes");
        modelName = validateLeafToken(modelName, "modelName");
        sourceFileName = validateLeafToken(sourceFileName, "sourceFileName");
        if (!sourceFileName.toLowerCase(Locale.ROOT).endsWith(CMO3_SUFFIX)
                || sourceFileName.length() <= CMO3_SUFFIX.length()) {
            throw new IllegalArgumentException("NIZIMA sourceFileName must be a valid .cmo3 leaf filename.");
        }
        if (previewTextures.size() > CubismMocExport.MAX_TEXTURES) {
            throw new IllegalArgumentException("NIZIMA preview texture count exceeds the budget.");
        }
        previewTextures = List.copyOf(previewTextures);
        long previewPixels = 0;
        for (CubismExportTexture texture : previewTextures) {
            previewPixels += (long) texture.width() * texture.height();
        }
        if (previewPixels > CubismMocExport.MAX_TOTAL_TEXTURE_PIXELS) {
            throw new IllegalArgumentException("NIZIMA preview texture pixel budget exceeded.");
        }
        previewModelJson.ifPresent(json -> {
            if (json.length() > CubismMocExport.MAX_MODEL_JSON_CHARS || json.isBlank()) {
                throw new IllegalArgumentException("NIZIMA preview model JSON must be bounded and non-blank.");
            }
        });
        if (sourceCmo3Bytes.length == 0 || sourceCmo3Bytes.length > MAX_SOURCE_CMO3_BYTES) {
            throw new IllegalArgumentException("NIZIMA source .cmo3 bytes must be non-empty and bounded: length="
                    + sourceCmo3Bytes.length + ", maximum=" + MAX_SOURCE_CMO3_BYTES + ".");
        }
        sourceCmo3Bytes = sourceCmo3Bytes.clone();
    }

    private static String validateLeafToken(final String raw, final String label) {
        final String trimmed = raw.trim();
        if (trimmed.isEmpty()
                || ".".equals(trimmed)
                || "..".equals(trimmed)
                || trimmed.contains("/")
                || trimmed.contains("\\")
                || trimmed.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Invalid NIZIMA " + label + ": must be a safe leaf name.");
        }
        return trimmed;
    }

    /**
     * Returns a defensive copy of the owned {@code .cmo3} source file bytes.
     *
     * @return copied {@code .cmo3} byte array
     */
    @Override
    public byte[] sourceCmo3Bytes() {
        return sourceCmo3Bytes.clone();
    }

    @Override
    public boolean equals(final Object other) {
        return other instanceof CubismNizimaExportBundle bundle
                && modelName.equals(bundle.modelName)
                && previewTextures.equals(bundle.previewTextures)
                && previewModelJson.equals(bundle.previewModelJson)
                && sourceFileName.equals(bundle.sourceFileName)
                && Arrays.equals(sourceCmo3Bytes, bundle.sourceCmo3Bytes);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                modelName, previewTextures, previewModelJson, sourceFileName, Arrays.hashCode(sourceCmo3Bytes));
    }

    @Override
    public String toString() {
        return "CubismNizimaExportBundle[modelName=" + modelName + ", previewTextures=" + previewTextures.size()
                + ", sourceFileName=" + sourceFileName + ", sourceCmo3Bytes=" + sourceCmo3Bytes.length + "]";
    }
}
