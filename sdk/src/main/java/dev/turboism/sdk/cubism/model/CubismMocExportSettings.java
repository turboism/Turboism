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
        boolean includeHitAreas) {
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
                false);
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
                false);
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
                false);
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
                false);
    }

    /**
     * Validates that origin and scale are finite and {@code pixelsPerUnit} is positive.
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
     */
    public CubismMocExportSettings {
        Objects.requireNonNull(targetFormat, "targetFormat");
        if (!Float.isFinite(originX)
                || !Float.isFinite(originY)
                || !Float.isFinite(pixelsPerUnit)
                || pixelsPerUnit <= 0) {
            throw new IllegalArgumentException("Export origin must be finite and pixelsPerUnit positive and finite.");
        }
    }
}
