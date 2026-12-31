package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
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
        Optional<NizimaBundle> nizimaBundle) {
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
            final NizimaBundle bundle = nizimaBundle.orElseThrow();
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

    /**
     * Immutable companion payload for {@link CubismMocExportType#NIZIMA} dual-resolution
     * three-bundle exports ({@code export.zip}, {@code preview.zip}, and {@code original.zip}).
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
    public record NizimaBundle(
            String modelName,
            List<CubismExportTexture> previewTextures,
            Optional<String> previewModelJson,
            String sourceFileName,
            byte[] sourceCmo3Bytes) {
        /** Maximum permitted {@code .cmo3} source payload length in bytes. */
        public static final int MAX_SOURCE_CMO3_BYTES = MAX_MOC_BYTES;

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
        public NizimaBundle {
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
            if (previewTextures.size() > MAX_TEXTURES) {
                throw new IllegalArgumentException("NIZIMA preview texture count exceeds the budget.");
            }
            previewTextures = List.copyOf(previewTextures);
            long previewPixels = 0;
            for (CubismExportTexture texture : previewTextures) {
                previewPixels += (long) texture.width() * texture.height();
            }
            if (previewPixels > MAX_TOTAL_TEXTURE_PIXELS) {
                throw new IllegalArgumentException("NIZIMA preview texture pixel budget exceeded.");
            }
            previewModelJson.ifPresent(json -> {
                if (json.length() > MAX_MODEL_JSON_CHARS || json.isBlank()) {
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
            return other instanceof NizimaBundle bundle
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
            return "NizimaBundle[modelName=" + modelName + ", previewTextures=" + previewTextures.size()
                    + ", sourceFileName=" + sourceFileName + ", sourceCmo3Bytes=" + sourceCmo3Bytes.length + "]";
        }
    }
}
