package dev.turboism.sdk.cubism.owmodelsettings;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.ui.UserFileHandle;
import java.util.List;
import java.util.Objects;

/**
 * Exposes native Cubism Original Workflow ({@code OWViewer}) model, part, physics, and texture
 * configuration read/write and preview controls across reviewed Cubism Editor versions
 * ({@code 5.0.00} through {@code 5.3.05}).
 *
 * <p>On Cubism {@code 5.0.00} through {@code 5.0.02}, {@code OWTextureSettingWidget} does not
 * exist in the host JAR; {@link #capabilities()} reports {@code textureSettingsSupported == false}
 * and texture settings endpoints return explicit capability degradation rather than throwing
 * unexpected reflection errors, while all model, part, and physics operations continue working.</p>
 *
 * <p>All operations fail closed with {@link IllegalStateException} when {@code OWViewer} is
 * closed or no OW project/model is loaded.</p>
 */
@CubismEditor(from = "5.0.00")
public interface OwModelSettingsService {

    /**
     * Queries host capability support for model, part, physics, and texture settings on the
     * active Cubism Editor version.
     *
     * @return capability snapshot including {@code textureSettingsSupported}
     */
    ModelSettingsCapabilities capabilities();

    /**
     * Reads the active Original Workflow physics attachment ({@code OWPhysicsEntry} on v2 or
     * {@code OWData_Physics} on v1).
     *
     * @return immutable physics settings snapshot
     */
    PhysicsSettingsSnapshot readPhysics();

    /**
     * Applies one physics evaluation step to the live Original Workflow model via
     * {@code applyPhysicsToModel} (v2) or physics update (v1) for immediate preview verification.
     *
     * @param deltaTimeSeconds positive frame step duration in seconds (e.g. {@code 1f / 60f})
     * @return immutable physics apply result
     */
    PhysicsApplyResult applyPhysicsToModel(float deltaTimeSeconds);

    /**
     * Reads model metadata, part opacities, and texture entries for the active OW model.
     *
     * @return immutable model settings snapshot
     */
    ModelSettingsSnapshot readModelSettings();

    /**
     * Updates model-level settings (such as {@code modelUseOldBezier}) and/or part opacity values
     * on the active OW model and triggers an immediate model update.
     *
     * @param request model and part settings update request
     * @return refreshed model settings snapshot
     */
    ModelSettingsSnapshot updateModelSettings(ModelSettingsUpdateRequest request);

    /**
     * Reads texture configuration for the active OW model, returning explicit
     * {@code textureSettingsSupported == false} on Cubism {@code 5.0.00} through {@code 5.0.02}.
     *
     * @return immutable texture settings snapshot
     */
    TextureSettingsSnapshot readTextureSettings();

    /**
     * Updates texture configuration (such as mipmap generation or replacing a texture file via
     * {@link UserFileHandle}). On Cubism {@code 5.0.00} through {@code 5.0.02}, returns an
     * explicit unsupported snapshot ({@code textureSettingsSupported == false}) without crashing.
     *
     * @param request texture settings update request
     * @return refreshed texture settings snapshot
     */
    TextureSettingsSnapshot updateTextureSettings(TextureSettingsUpdateRequest request);

    /**
     * Executes native edge-color extension on the target texture PNG (default 8 pixels) and
     * immediately reloads the cached GPU texture in {@code OWViewer}.
     *
     * <p>On Cubism {@code 5.0.00} through {@code 5.0.02}, where native edge-color extension is
     * unavailable, returns an explicit unsupported result ({@code supported == false}) instead of
     * throwing a reflection error.</p>
     *
     * @param request edge-color extension request
     * @return immutable edge-color extension result
     */
    default TextureEdgeColorExtendResult extendTextureEdgeColor(final TextureEdgeColorExtendRequest request) {
        Objects.requireNonNull(request, "request");
        return new TextureEdgeColorExtendResult(
                false,
                "Texture edge-color extension is not supported by this OwModelSettingsService implementation.",
                request.textureIndex(),
                "",
                request.effectiveExtendPixels(),
                false);
    }

    /**
     * Returns a fail-closed unavailable sentinel implementation.
     *
     * @return unavailable service instance
     */
    static OwModelSettingsService unavailable() {
        return UnavailableOwModelSettingsService.INSTANCE;
    }

    /**
     * Capability flags for OWViewer model/part/physics/texture settings on the active host version.
     *
     * @param modelSettingsSupported whether model settings are supported
     * @param partSettingsSupported whether part settings are supported
     * @param physicsSettingsSupported whether physics settings are supported
     * @param textureSettingsSupported whether {@code OWTextureSettingWidget} is present
     * @param unavailableReason human-readable reason when a capability is degraded, or empty string
     * @param edgeColorExtensionSupported whether native texture edge-color extension is supported
     */
    record ModelSettingsCapabilities(
            boolean modelSettingsSupported,
            boolean partSettingsSupported,
            boolean physicsSettingsSupported,
            boolean textureSettingsSupported,
            String unavailableReason,
            boolean edgeColorExtensionSupported) {

        /**
         * Normalizes optional reason string.
         *
         * @param modelSettingsSupported model settings support
         * @param partSettingsSupported part settings support
         * @param physicsSettingsSupported physics settings support
         * @param textureSettingsSupported texture settings support
         * @param unavailableReason degradation reason
         * @param edgeColorExtensionSupported edge-color extension support
         */
        public ModelSettingsCapabilities {
            unavailableReason = unavailableReason == null ? "" : unavailableReason;
        }

        /**
         * Backward-compatible 5-argument constructor deriving {@code edgeColorExtensionSupported}
         * from {@code textureSettingsSupported}.
         *
         * @param modelSettingsSupported model settings support
         * @param partSettingsSupported part settings support
         * @param physicsSettingsSupported physics settings support
         * @param textureSettingsSupported texture settings support
         * @param unavailableReason degradation reason
         */
        public ModelSettingsCapabilities(
                final boolean modelSettingsSupported,
                final boolean partSettingsSupported,
                final boolean physicsSettingsSupported,
                final boolean textureSettingsSupported,
                final String unavailableReason) {
            this(
                    modelSettingsSupported,
                    partSettingsSupported,
                    physicsSettingsSupported,
                    textureSettingsSupported,
                    unavailableReason,
                    textureSettingsSupported);
        }
    }

    /**
     * Immutable snapshot of the active OW physics attachment.
     *
     * @param loaded whether a {@code .physics3.json} asset is attached
     * @param filePath backing physics file path, or empty string
     * @param fps physics evaluation frame rate (nullable when unset)
     * @param settingCount number of physics setting groups
     * @param settingIds ordered identifiers of physics setting groups
     */
    record PhysicsSettingsSnapshot(
            boolean loaded, String filePath, Integer fps, int settingCount, List<String> settingIds) {

        /**
         * Validates and copies physics setting IDs.
         *
         * @param loaded loaded flag
         * @param filePath file path
         * @param fps evaluation FPS
         * @param settingCount group count
         * @param settingIds group IDs
         */
        public PhysicsSettingsSnapshot {
            filePath = filePath == null ? "" : filePath;
            settingIds = settingIds == null ? List.of() : List.copyOf(settingIds);
        }
    }

    /**
     * Immutable result of applying physics to the live OW model.
     *
     * @param applied whether physics was applied to the model
     * @param deltaTimeSeconds delta time step in seconds
     * @param fps physics FPS reported by the host (nullable)
     */
    record PhysicsApplyResult(boolean applied, float deltaTimeSeconds, Integer fps) {}

    /**
     * Immutable snapshot of one OW model part setting ({@code OWPartSettingWidget}).
     *
     * @param partId Cubism part ID
     * @param name display name of the part
     * @param opacity current part opacity in {@code [0, 1]}
     */
    record PartSettingSnapshot(String partId, String name, float opacity) {

        /**
         * Validates non-null part fields.
         *
         * @param partId part ID
         * @param name display name
         * @param opacity part opacity
         */
        public PartSettingSnapshot {
            Objects.requireNonNull(partId, "partId");
            name = name == null ? "" : name;
        }
    }

    /**
     * Requested update for one model part opacity.
     *
     * @param partId target part ID
     * @param opacity target opacity in {@code [0, 1]}
     */
    record PartSettingUpdate(String partId, float opacity) {

        /**
         * Validates part ID and opacity bounds.
         *
         * @param partId target part ID
         * @param opacity target opacity
         */
        public PartSettingUpdate {
            Objects.requireNonNull(partId, "partId");
            if (Float.isNaN(opacity) || opacity < 0.0f || opacity > 1.0f) {
                throw new IllegalArgumentException("Part opacity must be within [0.0, 1.0].");
            }
        }
    }

    /**
     * Immutable snapshot of one OW texture entry ({@code AOWData_Texture}).
     *
     * @param index zero-based texture slot index
     * @param filePath texture image path
     */
    record TextureEntrySnapshot(int index, String filePath) {

        /**
         * Validates non-null path.
         *
         * @param index texture slot index
         * @param filePath texture image path
         */
        public TextureEntrySnapshot {
            filePath = filePath == null ? "" : filePath;
        }
    }

    /**
     * Immutable snapshot of model, part, and texture metadata for the active OW model.
     *
     * @param modelFilePath backing {@code .moc3} file path
     * @param canvasWidth model canvas width in pixels
     * @param canvasHeight model canvas height in pixels
     * @param useOldBezier whether legacy Bezier evaluation is enabled
     * @param parts immutable list of part snapshots
     * @param textures immutable list of texture entries
     * @param textureSettingsSupported whether {@code OWTextureSettingWidget} is supported
     */
    record ModelSettingsSnapshot(
            String modelFilePath,
            int canvasWidth,
            int canvasHeight,
            boolean useOldBezier,
            List<PartSettingSnapshot> parts,
            List<TextureEntrySnapshot> textures,
            boolean textureSettingsSupported) {

        /**
         * Validates and copies snapshot collections.
         *
         * @param modelFilePath model file path
         * @param canvasWidth canvas width
         * @param canvasHeight canvas height
         * @param useOldBezier legacy Bezier flag
         * @param parts part snapshots
         * @param textures texture entries
         * @param textureSettingsSupported texture settings capability flag
         */
        public ModelSettingsSnapshot {
            modelFilePath = modelFilePath == null ? "" : modelFilePath;
            parts = parts == null ? List.of() : List.copyOf(parts);
            textures = textures == null ? List.of() : List.copyOf(textures);
        }
    }

    /**
     * Request to update model and part settings on the active OW model.
     *
     * @param useOldBezier optional legacy Bezier flag (null to leave unchanged)
     * @param resetPartsOpacity when {@code true}, resets all part opacities before applying updates
     * @param partUpdates optional list of part opacity updates
     */
    record ModelSettingsUpdateRequest(
            Boolean useOldBezier, boolean resetPartsOpacity, List<PartSettingUpdate> partUpdates) {

        /**
         * Normalizes part updates list.
         *
         * @param useOldBezier optional legacy Bezier flag
         * @param resetPartsOpacity reset flag
         * @param partUpdates part updates
         */
        public ModelSettingsUpdateRequest {
            partUpdates = partUpdates == null ? List.of() : List.copyOf(partUpdates);
        }
    }

    /**
     * Immutable snapshot of texture settings and host support status.
     *
     * @param textureSettingsSupported whether {@code OWTextureSettingWidget} is supported on this host
     * @param unsupportedReason human-readable explanation when unsupported, or empty string
     * @param textures immutable list of texture entries
     */
    record TextureSettingsSnapshot(
            boolean textureSettingsSupported, String unsupportedReason, List<TextureEntrySnapshot> textures) {

        /**
         * Normalizes fields and copies texture list.
         *
         * @param textureSettingsSupported support flag
         * @param unsupportedReason reason when unsupported
         * @param textures texture entries
         */
        public TextureSettingsSnapshot {
            unsupportedReason = unsupportedReason == null ? "" : unsupportedReason;
            textures = textures == null ? List.of() : List.copyOf(textures);
        }
    }

    /**
     * Request to update texture settings on the active OW model.
     *
     * @param mipmapEnabled optional mipmap toggle (null to leave unchanged)
     * @param textureIndex optional zero-based texture slot to update (null to leave unchanged)
     * @param replacementTexture optional read-mode {@link UserFileHandle} for replacing the texture file
     */
    record TextureSettingsUpdateRequest(
            Boolean mipmapEnabled, Integer textureIndex, UserFileHandle replacementTexture) {

        /**
         * Validates texture index when supplied.
         *
         * @param mipmapEnabled optional mipmap toggle
         * @param textureIndex optional texture slot index
         * @param replacementTexture optional replacement texture handle
         */
        public TextureSettingsUpdateRequest {
            if (textureIndex != null && textureIndex < 0) {
                throw new IllegalArgumentException("textureIndex must be non-negative.");
            }
        }
    }

    /**
     * Request to run native edge-color extension on an OW model texture PNG.
     *
     * @param textureIndex zero-based texture slot index
     * @param extendPixels optional pixel expansion radius in {@code [1, 64]} (defaults to {@value #DEFAULT_EXTEND_PIXELS})
     */
    record TextureEdgeColorExtendRequest(int textureIndex, Integer extendPixels) {

        /** Default edge-color extension width in pixels, matching native Cubism {@code OWTextureSettingWidget}. */
        public static final int DEFAULT_EXTEND_PIXELS = 8;

        /** Maximum allowed edge-color extension width in pixels. */
        public static final int MAX_EXTEND_PIXELS = 64;

        /**
         * Validates texture index and optional extend width.
         *
         * @param textureIndex zero-based texture slot index
         * @param extendPixels optional pixel radius
         */
        public TextureEdgeColorExtendRequest {
            if (textureIndex < 0) {
                throw new IllegalArgumentException("textureIndex must be non-negative.");
            }
            if (extendPixels != null && (extendPixels <= 0 || extendPixels > MAX_EXTEND_PIXELS)) {
                throw new IllegalArgumentException("extendPixels must be within [1, " + MAX_EXTEND_PIXELS + "].");
            }
        }

        /**
         * Creates a request using the default {@value #DEFAULT_EXTEND_PIXELS}-pixel extension width.
         *
         * @param textureIndex zero-based texture slot index
         */
        public TextureEdgeColorExtendRequest(final int textureIndex) {
            this(textureIndex, DEFAULT_EXTEND_PIXELS);
        }

        /**
         * Returns the effective extension width in pixels (defaulting to {@value #DEFAULT_EXTEND_PIXELS}).
         *
         * @return positive pixel width
         */
        public int effectiveExtendPixels() {
            return extendPixels == null ? DEFAULT_EXTEND_PIXELS : extendPixels;
        }
    }

    /**
     * Immutable result of executing native texture edge-color extension.
     *
     * @param supported whether edge-color extension is supported on the active Cubism host version
     * @param unsupportedReason human-readable explanation when unsupported, or empty string
     * @param textureIndex zero-based texture slot index
     * @param filePath model-relative texture file path, or empty string when unsupported
     * @param extendPixels effective pixel expansion width applied (or requested when unsupported)
     * @param reloadedGpuTexture whether the cached {@code GTexture2D} was reloaded on the host thread
     */
    record TextureEdgeColorExtendResult(
            boolean supported,
            String unsupportedReason,
            int textureIndex,
            String filePath,
            int extendPixels,
            boolean reloadedGpuTexture) {

        /**
         * Normalizes optional string fields.
         *
         * @param supported support flag
         * @param unsupportedReason reason when unsupported
         * @param textureIndex texture slot index
         * @param filePath texture file path
         * @param extendPixels pixel width
         * @param reloadedGpuTexture GPU reload flag
         */
        public TextureEdgeColorExtendResult {
            unsupportedReason = unsupportedReason == null ? "" : unsupportedReason;
            filePath = filePath == null ? "" : filePath;
        }
    }
}

enum UnavailableOwModelSettingsService implements OwModelSettingsService {
    INSTANCE;

    private static IllegalStateException unavailableError(final String operation) {
        return new IllegalStateException(
                "Original Workflow Model Settings service is unavailable (no active OWViewer session): " + operation);
    }

    @Override
    public ModelSettingsCapabilities capabilities() {
        throw unavailableError("capabilities");
    }

    @Override
    public PhysicsSettingsSnapshot readPhysics() {
        throw unavailableError("readPhysics");
    }

    @Override
    public PhysicsApplyResult applyPhysicsToModel(final float deltaTimeSeconds) {
        throw unavailableError("applyPhysicsToModel");
    }

    @Override
    public ModelSettingsSnapshot readModelSettings() {
        throw unavailableError("readModelSettings");
    }

    @Override
    public ModelSettingsSnapshot updateModelSettings(final ModelSettingsUpdateRequest request) {
        throw unavailableError("updateModelSettings");
    }

    @Override
    public TextureSettingsSnapshot readTextureSettings() {
        throw unavailableError("readTextureSettings");
    }

    @Override
    public TextureSettingsSnapshot updateTextureSettings(final TextureSettingsUpdateRequest request) {
        throw unavailableError("updateTextureSettings");
    }

    @Override
    public TextureEdgeColorExtendResult extendTextureEdgeColor(final TextureEdgeColorExtendRequest request) {
        throw unavailableError("extendTextureEdgeColor");
    }
}
