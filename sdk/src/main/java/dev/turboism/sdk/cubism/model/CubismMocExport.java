package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Owned result from the official Editor exporter. Texture order is the MOC texture-index order.
 * No host objects or filesystem destinations escape through this value. Callers choose how to
 * persist the bytes and encode the texture pixels using their own authorized file access.
 * Optional JSON fields carry the official {@code .cdi3.json}, {@code .model3.json},
 * {@code .physics3.json}, and {@code .motionsync3.json} payloads.
 */
@CubismEditor
public record CubismMocExport(
        byte[] moc3,
        List<CubismExportTexture> textures,
        CubismMocExportSettings settings,
        Optional<String> displayInfoJson,
        Optional<String> modelJson,
        Optional<String> physicsJson,
        Optional<String> motionSyncJson) {
    public static final int MAX_MOC_BYTES = 256 * 1024 * 1024;
    public static final int MAX_TEXTURES = 32;
    /** Up to two unscaled 4096-square pages (128 MiB of owned ARGB pixels). */
    public static final long MAX_TOTAL_TEXTURE_PIXELS = 33_554_432L;

    public static final int MAX_DISPLAY_INFO_CHARS = 16 * 1024 * 1024;
    public static final int MAX_MODEL_JSON_CHARS = MAX_DISPLAY_INFO_CHARS;
    public static final int MAX_PHYSICS_JSON_CHARS = MAX_DISPLAY_INFO_CHARS;
    /** Maximum character length for exported {@code .motionsync3.json} payloads. */
    public static final int MAX_MOTION_SYNC_JSON_CHARS = MAX_DISPLAY_INFO_CHARS;

    private static final int MIN_MOC_HEADER_BYTES = 64;
    private static final byte MOC_MAGIC_0 = 'M';
    private static final byte MOC_MAGIC_1 = 'O';
    private static final byte MOC_MAGIC_2 = 'C';
    private static final byte MOC_MAGIC_3 = '3';

    /** Creates a result for export settings that request only MOC3 and textures. */
    public CubismMocExport(
            final byte[] moc3, final List<CubismExportTexture> textures, final CubismMocExportSettings settings) {
        this(moc3, textures, settings, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    /** Creates a result for export settings that request MOC3, textures, and optional display info. */
    public CubismMocExport(
            final byte[] moc3,
            final List<CubismExportTexture> textures,
            final CubismMocExportSettings settings,
            final Optional<String> displayInfoJson) {
        this(moc3, textures, settings, displayInfoJson, Optional.empty(), Optional.empty(), Optional.empty());
    }

    /**
     * Creates a result for export settings without MotionSync JSON.
     *
     * @param moc3 exported MOC3 binary bytes
     * @param textures exported textures in MOC texture-index order
     * @param settings export settings used for this bundle
     * @param displayInfoJson optional {@code .cdi3.json} payload
     * @param modelJson optional {@code .model3.json} payload
     * @param physicsJson optional {@code .physics3.json} payload
     */
    public CubismMocExport(
            final byte[] moc3,
            final List<CubismExportTexture> textures,
            final CubismMocExportSettings settings,
            final Optional<String> displayInfoJson,
            final Optional<String> modelJson,
            final Optional<String> physicsJson) {
        this(moc3, textures, settings, displayInfoJson, modelJson, physicsJson, Optional.empty());
    }

    public CubismMocExport {
        Objects.requireNonNull(moc3, "moc3");
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(displayInfoJson, "displayInfoJson");
        Objects.requireNonNull(modelJson, "modelJson");
        Objects.requireNonNull(physicsJson, "physicsJson");
        Objects.requireNonNull(motionSyncJson, "motionSyncJson");
        if (displayInfoJson.isPresent() != settings.includeArtMeshDisplayInfo()) {
            throw new IllegalArgumentException("Display information must match the export settings.");
        }
        validateJsonPayload(displayInfoJson, MAX_DISPLAY_INFO_CHARS, "display information");
        if (modelJson.isPresent() != settings.includeModelJson()) {
            throw new IllegalArgumentException("Model JSON must match the export settings.");
        }
        validateJsonPayload(modelJson, MAX_MODEL_JSON_CHARS, "model JSON");
        if (!settings.includePhysicsJson() && physicsJson.isPresent()) {
            throw new IllegalArgumentException("Physics JSON must not be present unless requested by export settings.");
        }
        validateJsonPayload(physicsJson, MAX_PHYSICS_JSON_CHARS, "physics JSON");
        if (!settings.includeMotionSyncJson() && motionSyncJson.isPresent()) {
            throw new IllegalArgumentException(
                    "MotionSync JSON must not be present unless requested by export settings.");
        }
        validateJsonPayload(motionSyncJson, MAX_MOTION_SYNC_JSON_CHARS, "MotionSync JSON");
        if (moc3.length < MIN_MOC_HEADER_BYTES
                || moc3.length > MAX_MOC_BYTES
                || moc3[0] != MOC_MAGIC_0
                || moc3[1] != MOC_MAGIC_1
                || moc3[2] != MOC_MAGIC_2
                || moc3[3] != MOC_MAGIC_3) {
            throw new IllegalArgumentException("Official export must contain bounded MOC3 bytes: length=" + moc3.length
                    + ", maximum=" + MAX_MOC_BYTES + ".");
        }
        Objects.requireNonNull(textures, "textures");
        if (textures.size() > MAX_TEXTURES) {
            throw new IllegalArgumentException("Export texture count exceeds the budget.");
        }
        textures = List.copyOf(textures);
        long pixels = 0;
        for (CubismExportTexture texture : textures) {
            pixels += (long) texture.width() * texture.height();
        }
        if (pixels > MAX_TOTAL_TEXTURE_PIXELS) {
            throw new IllegalArgumentException("Export total texture pixel budget exceeded.");
        }
        moc3 = moc3.clone();
    }

    private static void validateJsonPayload(final Optional<String> payload, final int maxChars, final String label) {
        payload.ifPresent(json -> {
            if (json.length() > maxChars || json.isBlank()) {
                throw new IllegalArgumentException("Official export must contain bounded " + label + ".");
            }
        });
    }

    @Override
    public byte[] moc3() {
        return moc3.clone();
    }

    @Override
    public boolean equals(final Object other) {
        return other instanceof CubismMocExport export
                && Arrays.equals(moc3, export.moc3)
                && textures.equals(export.textures)
                && settings.equals(export.settings)
                && displayInfoJson.equals(export.displayInfoJson)
                && modelJson.equals(export.modelJson)
                && physicsJson.equals(export.physicsJson)
                && motionSyncJson.equals(export.motionSyncJson);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                Arrays.hashCode(moc3), textures, settings, displayInfoJson, modelJson, physicsJson, motionSyncJson);
    }

    @Override
    public String toString() {
        return "CubismMocExport[bytes=" + moc3.length + ", textures=" + textures.size() + "]";
    }
}
