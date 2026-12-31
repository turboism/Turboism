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
 * {@code .physics3.json}, {@code .motionsync3.json}, {@code .userdata3.json}, and
 * {@code .ctc3.json} payloads.
 *
 * @param moc3 owned MOC3 binary payload
 * @param textures owned exported texture pages in MOC texture-index order
 * @param settings export settings used to produce this result
 * @param displayInfoJson optional {@code .cdi3.json} payload
 * @param modelJson optional {@code .model3.json} payload
 * @param physicsJson optional {@code .physics3.json} payload
 * @param motionSyncJson optional {@code .motionsync3.json} payload
 * @param userDataJson optional {@code .userdata3.json} payload
 * @param trackCursorJson optional {@code .ctc3.json} payload
 * @param nizimaBundle optional {@link CubismMocExportType#NIZIMA} dual-resolution three-bundle companion payload
 */
@CubismEditor
public record CubismMocExport(
        byte[] moc3,
        List<CubismExportTexture> textures,
        CubismMocExportSettings settings,
        Optional<String> displayInfoJson,
        Optional<String> modelJson,
        Optional<String> physicsJson,
        Optional<String> motionSyncJson,
        Optional<String> userDataJson,
        Optional<String> trackCursorJson,
        Optional<CubismNizimaExportBundle> nizimaBundle) {
    /** Maximum permitted MOC3 binary payload length in bytes. */
    public static final int MAX_MOC_BYTES = 256 * 1024 * 1024;
    /** Maximum permitted number of exported texture atlas pages. */
    public static final int MAX_TEXTURES = 32;
    /** Up to two unscaled 4096-square pages (128 MiB of owned ARGB pixels). */
    public static final long MAX_TOTAL_TEXTURE_PIXELS = 33_554_432L;

    /** Maximum permitted {@code .cdi3.json} payload length in characters. */
    public static final int MAX_DISPLAY_INFO_CHARS = 16 * 1024 * 1024;
    /** Maximum permitted {@code .model3.json} payload length in characters. */
    public static final int MAX_MODEL_JSON_CHARS = MAX_DISPLAY_INFO_CHARS;
    /** Maximum permitted {@code .physics3.json} payload length in characters. */
    public static final int MAX_PHYSICS_JSON_CHARS = MAX_DISPLAY_INFO_CHARS;
    /** Maximum permitted {@code .motionsync3.json} payload length in characters. */
    public static final int MAX_MOTION_SYNC_JSON_CHARS = MAX_DISPLAY_INFO_CHARS;
    /** Maximum permitted {@code .userdata3.json} payload length in characters. */
    public static final int MAX_USER_DATA_JSON_CHARS = MAX_DISPLAY_INFO_CHARS;
    /** Maximum permitted {@code .ctc3.json} payload length in characters. */
    public static final int MAX_TRACK_CURSOR_JSON_CHARS = MAX_DISPLAY_INFO_CHARS;

    private static final int MIN_MOC_HEADER_BYTES = 64;
    private static final byte MOC_MAGIC_0 = 'M';
    private static final byte MOC_MAGIC_1 = 'O';
    private static final byte MOC_MAGIC_2 = 'C';
    private static final byte MOC_MAGIC_3 = '3';

    /**
     * Creates a result for export settings that request only MOC3 and textures.
     *
     * @param moc3 owned MOC3 binary payload
     * @param textures owned exported texture pages
     * @param settings export settings used to produce this result
     */
    public CubismMocExport(
            final byte[] moc3, final List<CubismExportTexture> textures, final CubismMocExportSettings settings) {
        this(
                moc3,
                textures,
                settings,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
    }

    /**
     * Creates a result for export settings that request MOC3, textures, and optional display info.
     *
     * @param moc3 owned MOC3 binary payload
     * @param textures owned exported texture pages
     * @param settings export settings used to produce this result
     * @param displayInfoJson optional {@code .cdi3.json} payload
     */
    public CubismMocExport(
            final byte[] moc3,
            final List<CubismExportTexture> textures,
            final CubismMocExportSettings settings,
            final Optional<String> displayInfoJson) {
        this(
                moc3,
                textures,
                settings,
                displayInfoJson,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
    }

    /**
     * Creates a result for export settings without MotionSync, UserData, or TrackCursor JSON.
     *
     * @param moc3 owned MOC3 binary payload
     * @param textures owned exported texture pages
     * @param settings export settings used to produce this result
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
        this(
                moc3,
                textures,
                settings,
                displayInfoJson,
                modelJson,
                physicsJson,
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
    }

    /**
     * Creates a result for export settings without UserData or TrackCursor JSON.
     *
     * @param moc3 owned MOC3 binary payload
     * @param textures owned exported texture pages
     * @param settings export settings used to produce this result
     * @param displayInfoJson optional {@code .cdi3.json} payload
     * @param modelJson optional {@code .model3.json} payload
     * @param physicsJson optional {@code .physics3.json} payload
     * @param motionSyncJson optional {@code .motionsync3.json} payload
     */
    public CubismMocExport(
            final byte[] moc3,
            final List<CubismExportTexture> textures,
            final CubismMocExportSettings settings,
            final Optional<String> displayInfoJson,
            final Optional<String> modelJson,
            final Optional<String> physicsJson,
            final Optional<String> motionSyncJson) {
        this(
                moc3,
                textures,
                settings,
                displayInfoJson,
                modelJson,
                physicsJson,
                motionSyncJson,
                Optional.empty(),
                Optional.empty());
    }

    /**
     * Creates a result for export settings without TrackCursor JSON.
     *
     * @param moc3 owned MOC3 binary payload
     * @param textures owned exported texture pages
     * @param settings export settings used to produce this result
     * @param displayInfoJson optional {@code .cdi3.json} payload
     * @param modelJson optional {@code .model3.json} payload
     * @param physicsJson optional {@code .physics3.json} payload
     * @param motionSyncJson optional {@code .motionsync3.json} payload
     * @param userDataJson optional {@code .userdata3.json} payload
     */
    public CubismMocExport(
            final byte[] moc3,
            final List<CubismExportTexture> textures,
            final CubismMocExportSettings settings,
            final Optional<String> displayInfoJson,
            final Optional<String> modelJson,
            final Optional<String> physicsJson,
            final Optional<String> motionSyncJson,
            final Optional<String> userDataJson) {
        this(
                moc3,
                textures,
                settings,
                displayInfoJson,
                modelJson,
                physicsJson,
                motionSyncJson,
                userDataJson,
                Optional.empty());
    }

    /**
     * Creates a result for standard SDK export settings without a NIZIMA companion bundle.
     *
     * @param moc3 owned MOC3 binary payload
     * @param textures owned exported texture pages
     * @param settings export settings used to produce this result
     * @param displayInfoJson optional {@code .cdi3.json} payload
     * @param modelJson optional {@code .model3.json} payload
     * @param physicsJson optional {@code .physics3.json} payload
     * @param motionSyncJson optional {@code .motionsync3.json} payload
     * @param userDataJson optional {@code .userdata3.json} payload
     * @param trackCursorJson optional {@code .ctc3.json} payload
     */
    public CubismMocExport(
            final byte[] moc3,
            final List<CubismExportTexture> textures,
            final CubismMocExportSettings settings,
            final Optional<String> displayInfoJson,
            final Optional<String> modelJson,
            final Optional<String> physicsJson,
            final Optional<String> motionSyncJson,
            final Optional<String> userDataJson,
            final Optional<String> trackCursorJson) {
        this(
                moc3,
                textures,
                settings,
                displayInfoJson,
                modelJson,
                physicsJson,
                motionSyncJson,
                userDataJson,
                trackCursorJson,
                Optional.empty());
    }

    /**
     * Validates payload bounds, MOC3 header, texture budgets, and settings consistency.
     *
     * @param moc3 the MOC 3
     * @param textures the textures
     * @param settings the settings
     * @param displayInfoJson the display info JSON
     * @param modelJson the model JSON
     * @param physicsJson the physics JSON
     * @param motionSyncJson the motion sync JSON
     * @param userDataJson the user data JSON
     * @param trackCursorJson the track cursor JSON
     * @param nizimaBundle optional NIZIMA dual-resolution companion bundle
     */
    public CubismMocExport {
        Objects.requireNonNull(moc3, "moc3");
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(displayInfoJson, "displayInfoJson");
        Objects.requireNonNull(modelJson, "modelJson");
        Objects.requireNonNull(physicsJson, "physicsJson");
        Objects.requireNonNull(motionSyncJson, "motionSyncJson");
        Objects.requireNonNull(userDataJson, "userDataJson");
        Objects.requireNonNull(trackCursorJson, "trackCursorJson");
        Objects.requireNonNull(nizimaBundle, "nizimaBundle");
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
        if (!settings.includeUserDataJson() && userDataJson.isPresent()) {
            throw new IllegalArgumentException(
                    "UserData JSON must not be present unless requested by export settings.");
        }
        validateJsonPayload(userDataJson, MAX_USER_DATA_JSON_CHARS, "user data JSON");
        if (!settings.includeTrackCursorJson() && trackCursorJson.isPresent()) {
            throw new IllegalArgumentException(
                    "TrackCursor JSON must not be present unless requested by export settings.");
        }
        validateJsonPayload(trackCursorJson, MAX_TRACK_CURSOR_JSON_CHARS, "track cursor JSON");
        if (nizimaBundle.isPresent()
                && settings.exportType().orElse(CubismMocExportType.SDK) != CubismMocExportType.NIZIMA) {
            throw new IllegalArgumentException("NIZIMA export bundle must not be present unless exportType is NIZIMA.");
        }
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
        if (nizimaBundle.isPresent()) {
            final CubismNizimaExportBundle bundle = nizimaBundle.orElseThrow();
            if (bundle.previewModelJson().isPresent() != settings.includeModelJson()) {
                throw new IllegalArgumentException("NIZIMA preview model JSON must match the export settings.");
            }
            if (bundle.previewTextures().size() != textures.size()) {
                throw new IllegalArgumentException("NIZIMA preview texture count must match the main texture count.");
            }
            for (CubismExportTexture previewTexture : bundle.previewTextures()) {
                pixels += (long) previewTexture.width() * previewTexture.height();
            }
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

    /**
     * Returns a defensive copy of the exported MOC3 bytes.
     *
     * @return the MOC3 byte array
     */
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
                && motionSyncJson.equals(export.motionSyncJson)
                && userDataJson.equals(export.userDataJson)
                && trackCursorJson.equals(export.trackCursorJson)
                && nizimaBundle.equals(export.nizimaBundle);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                Arrays.hashCode(moc3),
                textures,
                settings,
                displayInfoJson,
                modelJson,
                physicsJson,
                motionSyncJson,
                userDataJson,
                trackCursorJson,
                nizimaBundle);
    }

    @Override
    public String toString() {
        return "CubismMocExport[bytes=" + moc3.length + ", textures=" + textures.size()
                + (nizimaBundle.isPresent() ? ", nizima=true" : "") + "]";
    }
}
