package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;

/**
 * Explicit settings for official MOC3 export; origin and scale use canvas pixels.
 *
 * <p>When {@link #targetFormat()} is empty, the runtime exporter selects the host Editor's highest
 * supported MOC3 format ({@link CubismMocFormat#V5_03_00} on Cubism {@code 5.3.00+} and
 * {@link CubismMocFormat#V5_00_00} on Cubism {@code 5.0.00}–{@code 5.2.03}).</p>
 *
 * @param originX canvas origin X in pixels
 * @param originY canvas origin Y in pixels
 * @param pixelsPerUnit pixels per Cubism unit (positive and finite)
 * @param includeInvisibleParts whether invisible parts are included
 * @param includeSketchParts whether sketch parts are included
 * @param includeInvisibleMeshes whether invisible ArtMeshes are included
 * @param includeInvisibleAliases whether invisible aliases are included
 * @param extendEdgeColors whether texture edge colors are extended
 * @param includeArtMeshDisplayInfo whether {@code .cdi3.json} display info is exported
 * @param targetFormat optional target MOC3 format override
 * @param includeModelJson whether native {@code .model3.json} is exported
 * @param includePhysicsJson whether native {@code .physics3.json} is exported
 * @param includeMotionSyncJson whether native {@code .motionsync3.json} is exported
 * @param includeUserDataJson whether native {@code .userdata3.json} is exported
 * @param includeHitAreas whether {@code HitAreas} entries are populated in {@code .model3.json}
 * @param textureScale positive power-of-two texture downscale divisor ({@code 1} = 100%, {@code 2} = 50%, up to {@link #MAX_TEXTURE_SCALE})
 * @param ignorePhysicsFps whether {@code .physics3.json} export ignores model FPS settings
 * @param includeArtMeshNamesInDisplayInfo whether {@code .cdi3.json} includes ArtMesh display names (defaults to {@code true})
 * @param includeTrackCursorJson whether {@code .ctc3.json} track-cursor configuration is exported
 * @param exportType optional target export layout type override (defaults to {@link CubismMocExportType#SDK} when empty)
 * @param nizimaModelName optional nizima model base name (defaults to {@link #DEFAULT_NIZIMA_MODEL_NAME} when null or blank)
 * @param nizimaPreviewTextureScale positive power-of-two preview texture downscale divisor for {@link CubismMocExportType#NIZIMA} ({@code 1} = 100%, {@code 2} = 50%, up to {@link #MAX_TEXTURE_SCALE})
 */
@CubismEditor
public record CubismMocExportSettings(
        float originX,
        float originY,
        float pixelsPerUnit,
        boolean includeInvisibleParts,
        boolean includeSketchParts,
        boolean includeInvisibleMeshes,
        boolean includeInvisibleAliases,
        boolean extendEdgeColors,
        boolean includeArtMeshDisplayInfo,
        Optional<CubismMocFormat> targetFormat,
        boolean includeModelJson,
        boolean includePhysicsJson,
        boolean includeMotionSyncJson,
        boolean includeUserDataJson,
        boolean includeHitAreas,
        int textureScale,
        boolean ignorePhysicsFps,
        boolean includeArtMeshNamesInDisplayInfo,
        boolean includeTrackCursorJson,
        Optional<CubismMocExportType> exportType,
        String nizimaModelName,
        int nizimaPreviewTextureScale) {
    /** Default texture downscale divisor (1 = 100% original resolution). */
    public static final int DEFAULT_TEXTURE_SCALE = 1;
    /** Maximum permitted power-of-two texture downscale divisor. */
    public static final int MAX_TEXTURE_SCALE = 64;
    /** Default nizima model base name when blank or unspecified. */
    public static final String DEFAULT_NIZIMA_MODEL_NAME = "model";
    /** Default nizima preview texture downscale divisor (1 = 100% original resolution). */
    public static final int DEFAULT_NIZIMA_PREVIEW_TEXTURE_SCALE = DEFAULT_TEXTURE_SCALE;

    /**
     * Creates export settings with the original MOC3 and texture output using the host's highest format.
     *
     * @param originX canvas origin X in pixels
     * @param originY canvas origin Y in pixels
     * @param pixelsPerUnit pixels per Cubism unit
     * @param includeInvisibleParts whether invisible parts are included
     * @param includeSketchParts whether sketch parts are included
     * @param includeInvisibleMeshes whether invisible ArtMeshes are included
     * @param includeInvisibleAliases whether invisible aliases are included
     * @param extendEdgeColors whether texture edge colors are extended
     */
    public CubismMocExportSettings(
            final float originX,
            final float originY,
            final float pixelsPerUnit,
            final boolean includeInvisibleParts,
            final boolean includeSketchParts,
            final boolean includeInvisibleMeshes,
            final boolean includeInvisibleAliases,
            final boolean extendEdgeColors) {
        this(
                originX,
                originY,
                pixelsPerUnit,
                includeInvisibleParts,
                includeSketchParts,
                includeInvisibleMeshes,
                includeInvisibleAliases,
                extendEdgeColors,
                false,
                Optional.empty(),
                false,
                false,
                false,
                false,
                false,
                DEFAULT_TEXTURE_SCALE,
                false,
                true,
                false,
                Optional.empty());
    }

    /**
     * Creates export settings with optional ArtMesh display information using the host's highest format.
     *
     * @param originX canvas origin X in pixels
     * @param originY canvas origin Y in pixels
     * @param pixelsPerUnit pixels per Cubism unit
     * @param includeInvisibleParts whether invisible parts are included
     * @param includeSketchParts whether sketch parts are included
     * @param includeInvisibleMeshes whether invisible ArtMeshes are included
     * @param includeInvisibleAliases whether invisible aliases are included
     * @param extendEdgeColors whether texture edge colors are extended
     * @param includeArtMeshDisplayInfo whether {@code .cdi3.json} display info is exported
     */
    public CubismMocExportSettings(
            final float originX,
            final float originY,
            final float pixelsPerUnit,
            final boolean includeInvisibleParts,
            final boolean includeSketchParts,
            final boolean includeInvisibleMeshes,
            final boolean includeInvisibleAliases,
            final boolean extendEdgeColors,
            final boolean includeArtMeshDisplayInfo) {
        this(
                originX,
                originY,
                pixelsPerUnit,
                includeInvisibleParts,
                includeSketchParts,
                includeInvisibleMeshes,
                includeInvisibleAliases,
                extendEdgeColors,
                includeArtMeshDisplayInfo,
                Optional.empty(),
                false,
                false,
                false,
                false,
                false,
                DEFAULT_TEXTURE_SCALE,
                false,
                true,
                false,
                Optional.empty());
    }

    /**
     * Creates export settings with optional model and physics JSON payloads without MotionSync, UserData, or HitAreas.
     *
     * @param originX canvas origin X in pixels
     * @param originY canvas origin Y in pixels
     * @param pixelsPerUnit pixels per Cubism unit
     * @param includeInvisibleParts whether invisible parts are included
     * @param includeSketchParts whether sketch parts are included
     * @param includeInvisibleMeshes whether invisible ArtMeshes are included
     * @param includeInvisibleAliases whether invisible aliases are included
     * @param extendEdgeColors whether texture edge colors are extended
     * @param includeArtMeshDisplayInfo whether {@code .cdi3.json} display info is exported
     * @param targetFormat optional target MOC3 format override
     * @param includeModelJson whether native {@code .model3.json} is exported
     * @param includePhysicsJson whether native {@code .physics3.json} is exported
     */
    public CubismMocExportSettings(
            final float originX,
            final float originY,
            final float pixelsPerUnit,
            final boolean includeInvisibleParts,
            final boolean includeSketchParts,
            final boolean includeInvisibleMeshes,
            final boolean includeInvisibleAliases,
            final boolean extendEdgeColors,
            final boolean includeArtMeshDisplayInfo,
            final Optional<CubismMocFormat> targetFormat,
            final boolean includeModelJson,
            final boolean includePhysicsJson) {
        this(
                originX,
                originY,
                pixelsPerUnit,
                includeInvisibleParts,
                includeSketchParts,
                includeInvisibleMeshes,
                includeInvisibleAliases,
                extendEdgeColors,
                includeArtMeshDisplayInfo,
                targetFormat,
                includeModelJson,
                includePhysicsJson,
                false,
                false,
                false,
                DEFAULT_TEXTURE_SCALE,
                false,
                true,
                false,
                Optional.empty());
    }

    /**
     * Creates export settings with optional model, physics, and MotionSync JSON without UserData or HitAreas.
     *
     * @param originX canvas origin X in pixels
     * @param originY canvas origin Y in pixels
     * @param pixelsPerUnit pixels per Cubism unit
     * @param includeInvisibleParts whether invisible parts are included
     * @param includeSketchParts whether sketch parts are included
     * @param includeInvisibleMeshes whether invisible ArtMeshes are included
     * @param includeInvisibleAliases whether invisible aliases are included
     * @param extendEdgeColors whether texture edge colors are extended
     * @param includeArtMeshDisplayInfo whether {@code .cdi3.json} display info is exported
     * @param targetFormat optional target MOC3 format override
     * @param includeModelJson whether native {@code .model3.json} is exported
     * @param includePhysicsJson whether native {@code .physics3.json} is exported
     * @param includeMotionSyncJson whether native {@code .motionsync3.json} is exported
     */
    public CubismMocExportSettings(
            final float originX,
            final float originY,
            final float pixelsPerUnit,
            final boolean includeInvisibleParts,
            final boolean includeSketchParts,
            final boolean includeInvisibleMeshes,
            final boolean includeInvisibleAliases,
            final boolean extendEdgeColors,
            final boolean includeArtMeshDisplayInfo,
            final Optional<CubismMocFormat> targetFormat,
            final boolean includeModelJson,
            final boolean includePhysicsJson,
            final boolean includeMotionSyncJson) {
        this(
                originX,
                originY,
                pixelsPerUnit,
                includeInvisibleParts,
                includeSketchParts,
                includeInvisibleMeshes,
                includeInvisibleAliases,
                extendEdgeColors,
                includeArtMeshDisplayInfo,
                targetFormat,
                includeModelJson,
                includePhysicsJson,
                includeMotionSyncJson,
                false,
                false,
                DEFAULT_TEXTURE_SCALE,
                false,
                true,
                false,
                Optional.empty());
    }

    /**
     * Creates export settings with all companion JSON flags and default texture scale, physics FPS,
     * CDI3 ArtMesh name, track-cursor, and export type options.
     *
     * @param originX canvas origin X in pixels
     * @param originY canvas origin Y in pixels
     * @param pixelsPerUnit pixels per Cubism unit
     * @param includeInvisibleParts whether invisible parts are included
     * @param includeSketchParts whether sketch parts are included
     * @param includeInvisibleMeshes whether invisible ArtMeshes are included
     * @param includeInvisibleAliases whether invisible aliases are included
     * @param extendEdgeColors whether texture edge colors are extended
     * @param includeArtMeshDisplayInfo whether {@code .cdi3.json} display info is exported
     * @param targetFormat optional target MOC3 format override
     * @param includeModelJson whether native {@code .model3.json} is exported
     * @param includePhysicsJson whether native {@code .physics3.json} is exported
     * @param includeMotionSyncJson whether native {@code .motionsync3.json} is exported
     * @param includeUserDataJson whether native {@code .userdata3.json} is exported
     * @param includeHitAreas whether {@code HitAreas} entries are populated in {@code .model3.json}
     */
    public CubismMocExportSettings(
            final float originX,
            final float originY,
            final float pixelsPerUnit,
            final boolean includeInvisibleParts,
            final boolean includeSketchParts,
            final boolean includeInvisibleMeshes,
            final boolean includeInvisibleAliases,
            final boolean extendEdgeColors,
            final boolean includeArtMeshDisplayInfo,
            final Optional<CubismMocFormat> targetFormat,
            final boolean includeModelJson,
            final boolean includePhysicsJson,
            final boolean includeMotionSyncJson,
            final boolean includeUserDataJson,
            final boolean includeHitAreas) {
        this(
                originX,
                originY,
                pixelsPerUnit,
                includeInvisibleParts,
                includeSketchParts,
                includeInvisibleMeshes,
                includeInvisibleAliases,
                extendEdgeColors,
                includeArtMeshDisplayInfo,
                targetFormat,
                includeModelJson,
                includePhysicsJson,
                includeMotionSyncJson,
                includeUserDataJson,
                includeHitAreas,
                DEFAULT_TEXTURE_SCALE,
                false,
                true,
                false,
                Optional.empty());
    }

    /**
     * Creates export settings with all standard options and default nizima model name and preview texture scale.
     *
     * @param originX canvas origin X in pixels
     * @param originY canvas origin Y in pixels
     * @param pixelsPerUnit pixels per Cubism unit
     * @param includeInvisibleParts whether invisible parts are included
     * @param includeSketchParts whether sketch parts are included
     * @param includeInvisibleMeshes whether invisible ArtMeshes are included
     * @param includeInvisibleAliases whether invisible aliases are included
     * @param extendEdgeColors whether texture edge colors are extended
     * @param includeArtMeshDisplayInfo whether {@code .cdi3.json} display info is exported
     * @param targetFormat optional target MOC3 format override
     * @param includeModelJson whether native {@code .model3.json} is exported
     * @param includePhysicsJson whether native {@code .physics3.json} is exported
     * @param includeMotionSyncJson whether native {@code .motionsync3.json} is exported
     * @param includeUserDataJson whether native {@code .userdata3.json} is exported
     * @param includeHitAreas whether {@code HitAreas} entries are populated in {@code .model3.json}
     * @param textureScale positive power-of-two texture downscale divisor
     * @param ignorePhysicsFps whether physics export ignores FPS
     * @param includeArtMeshNamesInDisplayInfo whether display info includes ArtMesh names
     * @param includeTrackCursorJson whether track-cursor JSON is exported
     * @param exportType optional target export type
     */
    public CubismMocExportSettings(
            final float originX,
            final float originY,
            final float pixelsPerUnit,
            final boolean includeInvisibleParts,
            final boolean includeSketchParts,
            final boolean includeInvisibleMeshes,
            final boolean includeInvisibleAliases,
            final boolean extendEdgeColors,
            final boolean includeArtMeshDisplayInfo,
            final Optional<CubismMocFormat> targetFormat,
            final boolean includeModelJson,
            final boolean includePhysicsJson,
            final boolean includeMotionSyncJson,
            final boolean includeUserDataJson,
            final boolean includeHitAreas,
            final int textureScale,
            final boolean ignorePhysicsFps,
            final boolean includeArtMeshNamesInDisplayInfo,
            final boolean includeTrackCursorJson,
            final Optional<CubismMocExportType> exportType) {
        this(
                originX,
                originY,
                pixelsPerUnit,
                includeInvisibleParts,
                includeSketchParts,
                includeInvisibleMeshes,
                includeInvisibleAliases,
                extendEdgeColors,
                includeArtMeshDisplayInfo,
                targetFormat,
                includeModelJson,
                includePhysicsJson,
                includeMotionSyncJson,
                includeUserDataJson,
                includeHitAreas,
                textureScale,
                ignorePhysicsFps,
                includeArtMeshNamesInDisplayInfo,
                includeTrackCursorJson,
                exportType,
                DEFAULT_NIZIMA_MODEL_NAME,
                DEFAULT_NIZIMA_PREVIEW_TEXTURE_SCALE);
    }

    /**
     * Validates that origin and scale are finite, {@code pixelsPerUnit} is positive, and
     * {@code textureScale} and {@code nizimaPreviewTextureScale} are power-of-two divisors within
     * {@code [1, MAX_TEXTURE_SCALE]}. Blank or {@code null} {@code nizimaModelName} defaults to
     * {@link #DEFAULT_NIZIMA_MODEL_NAME}.
     *
     * @param originX the origin x
     * @param originY the origin y
     * @param pixelsPerUnit the pixels per unit
     * @param includeInvisibleParts the include invisible parts
     * @param includeSketchParts the include sketch parts
     * @param includeInvisibleMeshes the include invisible meshes
     * @param includeInvisibleAliases the include invisible aliases
     * @param extendEdgeColors the extend edge colors
     * @param includeArtMeshDisplayInfo the include art mesh display info
     * @param targetFormat the target format
     * @param includeModelJson the include model JSON
     * @param includePhysicsJson the include physics JSON
     * @param includeMotionSyncJson the include motion sync JSON
     * @param includeUserDataJson the include user data JSON
     * @param includeHitAreas the include hit areas
     * @param textureScale the texture downscale divisor
     * @param ignorePhysicsFps whether physics export ignores FPS
     * @param includeArtMeshNamesInDisplayInfo whether display info includes ArtMesh names
     * @param includeTrackCursorJson whether track-cursor JSON is exported
     * @param exportType optional target export type
     * @param nizimaModelName optional nizima model base name
     * @param nizimaPreviewTextureScale the nizima preview texture downscale divisor
     */
    public CubismMocExportSettings {
        Objects.requireNonNull(targetFormat, "targetFormat");
        Objects.requireNonNull(exportType, "exportType");
        if (!Float.isFinite(originX)
                || !Float.isFinite(originY)
                || !Float.isFinite(pixelsPerUnit)
                || pixelsPerUnit <= 0) {
            throw new IllegalArgumentException("Export origin must be finite and pixelsPerUnit positive and finite.");
        }
        if (textureScale < 1 || textureScale > MAX_TEXTURE_SCALE || Integer.bitCount(textureScale) != 1) {
            throw new IllegalArgumentException(
                    "Export textureScale must be a power of two between 1 and " + MAX_TEXTURE_SCALE + ".");
        }
        if (nizimaPreviewTextureScale < 1
                || nizimaPreviewTextureScale > MAX_TEXTURE_SCALE
                || Integer.bitCount(nizimaPreviewTextureScale) != 1) {
            throw new IllegalArgumentException(
                    "Export nizimaPreviewTextureScale must be a power of two between 1 and " + MAX_TEXTURE_SCALE + ".");
        }
        nizimaModelName = (nizimaModelName == null || nizimaModelName.isBlank())
                ? DEFAULT_NIZIMA_MODEL_NAME
                : nizimaModelName.trim();
    }

    /**
     * Returns a copy of these settings with the given texture downscale divisor.
     *
     * @param textureScale power-of-two downscale divisor
     * @return updated export settings
     */
    public CubismMocExportSettings withTextureScale(final int textureScale) {
        return toBuilder().textureScale(textureScale).build();
    }

    /**
     * Returns a copy of these settings with the given physics ignore-FPS flag.
     *
     * @param ignorePhysicsFps whether physics export ignores model FPS
     * @return updated export settings
     */
    public CubismMocExportSettings withIgnorePhysicsFps(final boolean ignorePhysicsFps) {
        return toBuilder().ignorePhysicsFps(ignorePhysicsFps).build();
    }

    /**
     * Returns a copy of these settings with the given CDI3 ArtMesh name inclusion flag.
     *
     * @param includeArtMeshNamesInDisplayInfo whether {@code .cdi3.json} includes ArtMesh names
     * @return updated export settings
     */
    public CubismMocExportSettings withIncludeArtMeshNamesInDisplayInfo(
            final boolean includeArtMeshNamesInDisplayInfo) {
        return toBuilder()
                .includeArtMeshNamesInDisplayInfo(includeArtMeshNamesInDisplayInfo)
                .build();
    }

    /**
     * Returns a copy of these settings with the given track-cursor JSON export flag.
     *
     * @param includeTrackCursorJson whether {@code .ctc3.json} is exported
     * @return updated export settings
     */
    public CubismMocExportSettings withIncludeTrackCursorJson(final boolean includeTrackCursorJson) {
        return toBuilder().includeTrackCursorJson(includeTrackCursorJson).build();
    }

    /**
     * Returns a copy of these settings with the given optional target export type.
     *
     * @param exportType optional target export type override
     * @return updated export settings
     */
    public CubismMocExportSettings withExportType(final Optional<CubismMocExportType> exportType) {
        return toBuilder().exportType(exportType).build();
    }

    /**
     * Returns a copy of these settings with the given target export type.
     *
     * @param exportType target export type
     * @return updated export settings
     */
    public CubismMocExportSettings withExportType(final CubismMocExportType exportType) {
        return toBuilder()
                .exportType(Optional.of(Objects.requireNonNull(exportType, "exportType")))
                .build();
    }

    /**
     * Returns a copy of these settings with the given nizima model base name.
     *
     * @param nizimaModelName nizima model base name (defaults to {@link #DEFAULT_NIZIMA_MODEL_NAME} when null or blank)
     * @return updated export settings
     */
    public CubismMocExportSettings withNizimaModelName(final String nizimaModelName) {
        return toBuilder().nizimaModelName(nizimaModelName).build();
    }

    /**
     * Returns a copy of these settings with the given nizima preview texture downscale divisor.
     *
     * @param nizimaPreviewTextureScale power-of-two preview texture downscale divisor
     * @return updated export settings
     */
    public CubismMocExportSettings withNizimaPreviewTextureScale(final int nizimaPreviewTextureScale) {
        return toBuilder().nizimaPreviewTextureScale(nizimaPreviewTextureScale).build();
    }

    /**
     * Creates a mutable builder initialized from these settings.
     *
     * @return builder initialized with this record's values
     */
    public Builder toBuilder() {
        return new Builder(this);
    }

    /**
     * Creates a new builder with the required canvas geometry parameters and safe defaults for all flags.
     *
     * @param originX canvas origin X in pixels
     * @param originY canvas origin Y in pixels
     * @param pixelsPerUnit pixels per Cubism unit (positive and finite)
     * @return new settings builder
     */
    public static Builder builder(final float originX, final float originY, final float pixelsPerUnit) {
        return new Builder(originX, originY, pixelsPerUnit);
    }

    /** Fluent builder for {@link CubismMocExportSettings}. */
    @CubismEditor
    public static final class Builder {
        private float originX;
        private float originY;
        private float pixelsPerUnit;
        private boolean includeInvisibleParts;
        private boolean includeSketchParts;
        private boolean includeInvisibleMeshes;
        private boolean includeInvisibleAliases;
        private boolean extendEdgeColors;
        private boolean includeArtMeshDisplayInfo;
        private Optional<CubismMocFormat> targetFormat = Optional.empty();
        private boolean includeModelJson;
        private boolean includePhysicsJson;
        private boolean includeMotionSyncJson;
        private boolean includeUserDataJson;
        private boolean includeHitAreas;
        private int textureScale = DEFAULT_TEXTURE_SCALE;
        private boolean ignorePhysicsFps;
        private boolean includeArtMeshNamesInDisplayInfo = true;
        private boolean includeTrackCursorJson;
        private Optional<CubismMocExportType> exportType = Optional.empty();
        private String nizimaModelName = DEFAULT_NIZIMA_MODEL_NAME;
        private int nizimaPreviewTextureScale = DEFAULT_NIZIMA_PREVIEW_TEXTURE_SCALE;

        private Builder(final float originX, final float originY, final float pixelsPerUnit) {
            this.originX = originX;
            this.originY = originY;
            this.pixelsPerUnit = pixelsPerUnit;
        }

        private Builder(final CubismMocExportSettings source) {
            this.originX = source.originX;
            this.originY = source.originY;
            this.pixelsPerUnit = source.pixelsPerUnit;
            this.includeInvisibleParts = source.includeInvisibleParts;
            this.includeSketchParts = source.includeSketchParts;
            this.includeInvisibleMeshes = source.includeInvisibleMeshes;
            this.includeInvisibleAliases = source.includeInvisibleAliases;
            this.extendEdgeColors = source.extendEdgeColors;
            this.includeArtMeshDisplayInfo = source.includeArtMeshDisplayInfo;
            this.targetFormat = source.targetFormat;
            this.includeModelJson = source.includeModelJson;
            this.includePhysicsJson = source.includePhysicsJson;
            this.includeMotionSyncJson = source.includeMotionSyncJson;
            this.includeUserDataJson = source.includeUserDataJson;
            this.includeHitAreas = source.includeHitAreas;
            this.textureScale = source.textureScale;
            this.ignorePhysicsFps = source.ignorePhysicsFps;
            this.includeArtMeshNamesInDisplayInfo = source.includeArtMeshNamesInDisplayInfo;
            this.includeTrackCursorJson = source.includeTrackCursorJson;
            this.exportType = source.exportType;
            this.nizimaModelName = source.nizimaModelName;
            this.nizimaPreviewTextureScale = source.nizimaPreviewTextureScale;
        }

        /**
         * Sets {@code originX}.
         *
         * @param originX value to assign
         * @return this builder
         */
        public Builder originX(final float originX) {
            this.originX = originX;
            return this;
        }

        /**
         * Sets {@code originY}.
         *
         * @param originY value to assign
         * @return this builder
         */
        public Builder originY(final float originY) {
            this.originY = originY;
            return this;
        }

        /**
         * Sets {@code pixelsPerUnit}.
         *
         * @param pixelsPerUnit value to assign
         * @return this builder
         */
        public Builder pixelsPerUnit(final float pixelsPerUnit) {
            this.pixelsPerUnit = pixelsPerUnit;
            return this;
        }

        /**
         * Sets {@code includeInvisibleParts}.
         *
         * @param includeInvisibleParts value to assign
         * @return this builder
         */
        public Builder includeInvisibleParts(final boolean includeInvisibleParts) {
            this.includeInvisibleParts = includeInvisibleParts;
            return this;
        }

        /**
         * Sets {@code includeSketchParts}.
         *
         * @param includeSketchParts value to assign
         * @return this builder
         */
        public Builder includeSketchParts(final boolean includeSketchParts) {
            this.includeSketchParts = includeSketchParts;
            return this;
        }

        /**
         * Sets {@code includeInvisibleMeshes}.
         *
         * @param includeInvisibleMeshes value to assign
         * @return this builder
         */
        public Builder includeInvisibleMeshes(final boolean includeInvisibleMeshes) {
            this.includeInvisibleMeshes = includeInvisibleMeshes;
            return this;
        }

        /**
         * Sets {@code includeInvisibleAliases}.
         *
         * @param includeInvisibleAliases value to assign
         * @return this builder
         */
        public Builder includeInvisibleAliases(final boolean includeInvisibleAliases) {
            this.includeInvisibleAliases = includeInvisibleAliases;
            return this;
        }

        /**
         * Sets {@code extendEdgeColors}.
         *
         * @param extendEdgeColors value to assign
         * @return this builder
         */
        public Builder extendEdgeColors(final boolean extendEdgeColors) {
            this.extendEdgeColors = extendEdgeColors;
            return this;
        }

        /**
         * Sets {@code includeArtMeshDisplayInfo}.
         *
         * @param includeArtMeshDisplayInfo value to assign
         * @return this builder
         */
        public Builder includeArtMeshDisplayInfo(final boolean includeArtMeshDisplayInfo) {
            this.includeArtMeshDisplayInfo = includeArtMeshDisplayInfo;
            return this;
        }

        /**
         * Sets {@code targetFormat}.
         *
         * @param targetFormat value to assign
         * @return this builder
         */
        public Builder targetFormat(final Optional<CubismMocFormat> targetFormat) {
            this.targetFormat = Objects.requireNonNull(targetFormat, "targetFormat");
            return this;
        }

        /**
         * Sets {@code targetFormat} to a concrete format.
         *
         * @param targetFormat value to assign
         * @return this builder
         */
        public Builder targetFormat(final CubismMocFormat targetFormat) {
            this.targetFormat = Optional.of(Objects.requireNonNull(targetFormat, "targetFormat"));
            return this;
        }

        /**
         * Sets {@code includeModelJson}.
         *
         * @param includeModelJson value to assign
         * @return this builder
         */
        public Builder includeModelJson(final boolean includeModelJson) {
            this.includeModelJson = includeModelJson;
            return this;
        }

        /**
         * Sets {@code includePhysicsJson}.
         *
         * @param includePhysicsJson value to assign
         * @return this builder
         */
        public Builder includePhysicsJson(final boolean includePhysicsJson) {
            this.includePhysicsJson = includePhysicsJson;
            return this;
        }

        /**
         * Sets {@code includeMotionSyncJson}.
         *
         * @param includeMotionSyncJson value to assign
         * @return this builder
         */
        public Builder includeMotionSyncJson(final boolean includeMotionSyncJson) {
            this.includeMotionSyncJson = includeMotionSyncJson;
            return this;
        }

        /**
         * Sets {@code includeUserDataJson}.
         *
         * @param includeUserDataJson value to assign
         * @return this builder
         */
        public Builder includeUserDataJson(final boolean includeUserDataJson) {
            this.includeUserDataJson = includeUserDataJson;
            return this;
        }

        /**
         * Sets {@code includeHitAreas}.
         *
         * @param includeHitAreas value to assign
         * @return this builder
         */
        public Builder includeHitAreas(final boolean includeHitAreas) {
            this.includeHitAreas = includeHitAreas;
            return this;
        }

        /**
         * Sets {@code textureScale}.
         *
         * @param textureScale value to assign
         * @return this builder
         */
        public Builder textureScale(final int textureScale) {
            this.textureScale = textureScale;
            return this;
        }

        /**
         * Sets {@code ignorePhysicsFps}.
         *
         * @param ignorePhysicsFps value to assign
         * @return this builder
         */
        public Builder ignorePhysicsFps(final boolean ignorePhysicsFps) {
            this.ignorePhysicsFps = ignorePhysicsFps;
            return this;
        }

        /**
         * Sets {@code includeArtMeshNamesInDisplayInfo}.
         *
         * @param includeArtMeshNamesInDisplayInfo value to assign
         * @return this builder
         */
        public Builder includeArtMeshNamesInDisplayInfo(final boolean includeArtMeshNamesInDisplayInfo) {
            this.includeArtMeshNamesInDisplayInfo = includeArtMeshNamesInDisplayInfo;
            return this;
        }

        /**
         * Sets {@code includeTrackCursorJson}.
         *
         * @param includeTrackCursorJson value to assign
         * @return this builder
         */
        public Builder includeTrackCursorJson(final boolean includeTrackCursorJson) {
            this.includeTrackCursorJson = includeTrackCursorJson;
            return this;
        }

        /**
         * Sets {@code exportType}.
         *
         * @param exportType value to assign
         * @return this builder
         */
        public Builder exportType(final Optional<CubismMocExportType> exportType) {
            this.exportType = Objects.requireNonNull(exportType, "exportType");
            return this;
        }

        /**
         * Sets {@code exportType} to a concrete type.
         *
         * @param exportType value to assign
         * @return this builder
         */
        public Builder exportType(final CubismMocExportType exportType) {
            this.exportType = Optional.of(Objects.requireNonNull(exportType, "exportType"));
            return this;
        }

        /**
         * Sets {@code nizimaModelName}.
         *
         * @param nizimaModelName value to assign (defaults to {@link #DEFAULT_NIZIMA_MODEL_NAME} when null or blank)
         * @return this builder
         */
        public Builder nizimaModelName(final String nizimaModelName) {
            this.nizimaModelName = nizimaModelName;
            return this;
        }

        /**
         * Sets {@code nizimaPreviewTextureScale}.
         *
         * @param nizimaPreviewTextureScale power-of-two preview texture downscale divisor
         * @return this builder
         */
        public Builder nizimaPreviewTextureScale(final int nizimaPreviewTextureScale) {
            this.nizimaPreviewTextureScale = nizimaPreviewTextureScale;
            return this;
        }

        /**
         * Builds and validates the immutable {@link CubismMocExportSettings}.
         *
         * @return validated export settings
         */
        public CubismMocExportSettings build() {
            return new CubismMocExportSettings(
                    originX,
                    originY,
                    pixelsPerUnit,
                    includeInvisibleParts,
                    includeSketchParts,
                    includeInvisibleMeshes,
                    includeInvisibleAliases,
                    extendEdgeColors,
                    includeArtMeshDisplayInfo,
                    targetFormat,
                    includeModelJson,
                    includePhysicsJson,
                    includeMotionSyncJson,
                    includeUserDataJson,
                    includeHitAreas,
                    textureScale,
                    ignorePhysicsFps,
                    includeArtMeshNamesInDisplayInfo,
                    includeTrackCursorJson,
                    exportType,
                    nizimaModelName,
                    nizimaPreviewTextureScale);
        }
    }
}
