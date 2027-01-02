package dev.turboism.adapter.cubism.editor.ow;

import dev.turboism.adapter.cubism.editor.ow.texture.OwTextureImageSupport;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService;
import java.awt.image.BufferedImage;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Dual-generation runtime bridge for {@link OwModelSettingsService} backed by
 * {@link OwViewerSessionKernel} and {@link OwModelSettingsHostProfile}.
 *
 * <p>On Cubism releases where {@code OWTextureSettingWidget} is absent ({@code 5.0.00..5.0.02}),
 * {@link #capabilities()}, {@link #readTextureSettings()}, and
 * {@link #updateTextureSettings(TextureSettingsUpdateRequest)} return explicit capability
 * degradation ({@code textureSettingsSupported == false}) instead of failing with a reflection
 * error, while all model, part, and physics operations continue working normally.</p>
 */
public final class NativeOwModelSettingsBridge implements OwModelSettingsService {

    private static final String SERVICE_NAME = "owModelSettings";
    private static final String TEXTURE_HOST_BINDINGS = "ow-model-settings-texture";
    private static final String OP_CAPABILITIES = "owModelSettings.capabilities";
    private static final String OP_READ_PHYSICS = "owModelSettings.readPhysics";
    private static final String OP_APPLY_PHYSICS = "owModelSettings.applyPhysics";
    private static final String OP_READ_MODEL = "owModelSettings.readModel";
    private static final String OP_UPDATE_MODEL = "owModelSettings.updateModel";
    private static final String OP_READ_TEXTURE = "owModelSettings.readTexture";
    private static final String OP_UPDATE_TEXTURE = "owModelSettings.updateTexture";
    private static final String OP_EXTEND_TEXTURE_EDGE_COLOR = "owModelSettings.extendTextureEdgeColor";
    private static final String TEXTURE_UNSUPPORTED_REASON =
            "OWTextureSettingWidget is not available in this Cubism Editor release.";
    private static final String EDGE_COLOR_UNSUPPORTED_REASON =
            "Native texture edge-color extension is not available in Cubism 5.0.00..5.0.02.";
    private static final int WRITABLE_IMAGE_LOAD_DEFAULT_MASK = 2;
    private static final int IMAGE_RESOURCE_INIT_DEFAULT_MASK = 6;
    private static final int EDGE_COLOR_EXTEND_DEFAULT_MASK = 4;
    private static final int V1_COPYABLE_DEFAULT_MASK = 1;
    private static final int V1_PHYSICS_STEP_DEFAULT_MASK = (1 << 6) | (1 << 7) | (1 << 9);
    private static final float V1_PHYSICS_PARAM_WEIGHT = 1.0f;

    /**
     * Identity-keyed weak fallback cache of V1 native physics controllers keyed by the live
     * {@code OWData_Physics} asset instance when {@code OWPreviewWidget} or its
     * {@code physicsController} field is unavailable.
     */
    private static final ReferenceQueue<Object> V1_FALLBACK_COLLECTED = new ReferenceQueue<>();

    private static final Map<WeakIdentityKey, Object> V1_FALLBACK_CONTROLLERS = new HashMap<>();

    private final Supplier<NativeOwWindowController.LiveOwSession> sessionSupplier;
    private final OwModelSettingsHostProfile profile;
    private final ClassLoader hostLoader;

    NativeOwModelSettingsBridge(
            final Supplier<NativeOwWindowController.LiveOwSession> sessionSupplier,
            final OwModelSettingsHostProfile profile,
            final ClassLoader hostLoader) {
        this.sessionSupplier = Objects.requireNonNull(sessionSupplier, "sessionSupplier");
        this.profile = Objects.requireNonNull(profile, "profile");
        this.hostLoader = hostLoader;
    }

    /**
     * Creates a live runtime bridge for a reviewed Cubism version and host classloader.
     *
     * @param cubismVersion reviewed Cubism version string
     * @param hostLoader Cubism host classloader
     * @return optional bridge when both session and Model Settings profiles are reviewed
     */
    public static Optional<OwModelSettingsService> createForHost(
            final String cubismVersion, final ClassLoader hostLoader) {
        if (cubismVersion == null || cubismVersion.isBlank()) {
            return Optional.empty();
        }
        final Optional<OwExpressionPoseHostProfile> windowProfile =
                OwExpressionPoseHostProfile.forVersion(cubismVersion);
        final Optional<OwModelSettingsHostProfile> settingsProfile =
                OwModelSettingsHostProfile.forVersion(cubismVersion);
        if (windowProfile.isEmpty() || settingsProfile.isEmpty()) {
            return Optional.empty();
        }
        final OwExpressionPoseHostProfile ow = windowProfile.get();
        return Optional.of(new NativeOwModelSettingsBridge(
                () -> NativeOwWindowController.findLiveSession(ow, hostLoader), settingsProfile.get(), hostLoader));
    }

    /**
     * Creates a live delegating {@link OwModelSettingsService} bound to {@link OwViewerSessionKernel}.
     *
     * @return live delegating Model Settings service
     */
    public static OwModelSettingsService createLiveService() {
        return new LiveDelegatingModelSettingsService();
    }

    /**
     * Invokes path-based texture update on a {@link NativeOwModelSettingsBridge} or its live
     * delegating wrapper after {@code CubismFacadeImpl} has resolved a {@link dev.turboism.sdk.ui.UserFileHandle}.
     *
     * @param target service delegate
     * @param mipmapEnabled optional mipmap flag
     * @param textureIndex optional texture slot index
     * @param replacementTexturePath resolved local texture path
     * @return refreshed texture settings snapshot
     */
    public static TextureSettingsSnapshot updateTextureSettingsResolved(
            final OwModelSettingsService target,
            final Boolean mipmapEnabled,
            final Integer textureIndex,
            final Path replacementTexturePath) {
        if (target instanceof NativeOwModelSettingsBridge bridge) {
            return bridge.updateTextureSettingsWithPath(mipmapEnabled, textureIndex, replacementTexturePath);
        }
        if (target instanceof LiveDelegatingModelSettingsService delegating) {
            final OwModelSettingsService resolved = delegating.resolve();
            if (resolved instanceof NativeOwModelSettingsBridge bridge) {
                return bridge.updateTextureSettingsWithPath(mipmapEnabled, textureIndex, replacementTexturePath);
            }
            return resolved.updateTextureSettings(new TextureSettingsUpdateRequest(mipmapEnabled, textureIndex, null));
        }
        return target.updateTextureSettings(new TextureSettingsUpdateRequest(mipmapEnabled, textureIndex, null));
    }

    private static final class LiveDelegatingModelSettingsService implements OwModelSettingsService {

        private OwModelSettingsService resolve() {
            return createForHost(OwViewerSessionKernel.activeHostVersion(), OwViewerSessionKernel.hostClassLoader())
                    .orElseGet(OwModelSettingsService::unavailable);
        }

        @Override
        public ModelSettingsCapabilities capabilities() {
            return resolve().capabilities();
        }

        @Override
        public PhysicsSettingsSnapshot readPhysics() {
            return resolve().readPhysics();
        }

        @Override
        public PhysicsApplyResult applyPhysicsToModel(final float deltaTimeSeconds) {
            return resolve().applyPhysicsToModel(deltaTimeSeconds);
        }

        @Override
        public ModelSettingsSnapshot readModelSettings() {
            return resolve().readModelSettings();
        }

        @Override
        public ModelSettingsSnapshot updateModelSettings(final ModelSettingsUpdateRequest request) {
            return resolve().updateModelSettings(request);
        }

        @Override
        public TextureSettingsSnapshot readTextureSettings() {
            return resolve().readTextureSettings();
        }

        @Override
        public TextureSettingsSnapshot updateTextureSettings(final TextureSettingsUpdateRequest request) {
            return resolve().updateTextureSettings(request);
        }

        @Override
        public TextureEdgeColorExtendResult extendTextureEdgeColor(final TextureEdgeColorExtendRequest request) {
            return resolve().extendTextureEdgeColor(request);
        }
    }

    @Override
    public ModelSettingsCapabilities capabilities() {
        return OwViewerSessionKernel.onHostThread(OP_CAPABILITIES, () -> {
            OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            final boolean texSupported = profile.textureSettingsSupported();
            final boolean edgeColorSupported = profile.edgeColorExtensionSupported();
            final String reason;
            if (!texSupported) {
                reason = TEXTURE_UNSUPPORTED_REASON;
            } else if (!edgeColorSupported) {
                reason = EDGE_COLOR_UNSUPPORTED_REASON;
            } else {
                reason = "";
            }
            return new ModelSettingsCapabilities(true, true, true, texSupported, reason, edgeColorSupported);
        });
    }

    @Override
    public PhysicsSettingsSnapshot readPhysics() {
        return OwViewerSessionKernel.onHostThread(OP_READ_PHYSICS, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            if (profile.isV2()) {
                return readV2Physics(session.project());
            }
            return readV1Physics(session.project());
        });
    }

    @Override
    public PhysicsApplyResult applyPhysicsToModel(final float deltaTimeSeconds) {
        if (Float.isNaN(deltaTimeSeconds) || Float.isInfinite(deltaTimeSeconds) || deltaTimeSeconds <= 0.0f) {
            throw new IllegalArgumentException("deltaTimeSeconds must be a positive finite number.");
        }
        return OwViewerSessionKernel.onHostThread(OP_APPLY_PHYSICS, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            final Object model = OwViewerSessionKernel.requireLoadedModel(
                    session.project(), profile.projectModelGetter(), SERVICE_NAME);
            if (profile.isV2()) {
                final Object physicsEntry = resolveV2PhysicsEntry(session.project());
                if (physicsEntry == null) {
                    return new PhysicsApplyResult(false, deltaTimeSeconds, null);
                }
                final Object sdkForJavaModel =
                        OwViewerSessionKernel.invokeZeroArgOrNull(model, profile.modelSdkForJavaModelGetter());
                if (sdkForJavaModel == null) {
                    throw new IllegalStateException("OW model SDK wrapper is unavailable for applyPhysicsToModel.");
                }
                OwViewerSessionKernel.invokeTwoArgByName(
                        physicsEntry, profile.physicsEntryApplyMethod(), sdkForJavaModel, deltaTimeSeconds);
                OwViewerSessionKernel.invokeZeroArgOrNull(model, profile.modelUpdateMethod());
                final Integer fps = OwViewerSessionKernel.asInteger(
                        OwViewerSessionKernel.invokeZeroArgOrNull(physicsEntry, profile.physicsEntryFpsGetter()));
                OwViewerSessionKernel.notifyLifecycleWaiters();
                return new PhysicsApplyResult(true, deltaTimeSeconds, fps);
            }
            return applyV1Physics(session, model, deltaTimeSeconds);
        });
    }

    @Override
    public ModelSettingsSnapshot readModelSettings() {
        return OwViewerSessionKernel.onHostThread(OP_READ_MODEL, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            final Object model = OwViewerSessionKernel.requireLoadedModel(
                    session.project(), profile.projectModelGetter(), SERVICE_NAME);
            return snapshotOfModel(model);
        });
    }

    @Override
    public ModelSettingsSnapshot updateModelSettings(final ModelSettingsUpdateRequest request) {
        Objects.requireNonNull(request, "request");
        return OwViewerSessionKernel.onHostThread(OP_UPDATE_MODEL, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            final Object model = OwViewerSessionKernel.requireLoadedModel(
                    session.project(), profile.projectModelGetter(), SERVICE_NAME);
            if (request.useOldBezier() != null) {
                OwViewerSessionKernel.invokeRequired(
                        model, profile.modelUseOldBezierSetter(), new Class<?>[] {boolean.class}, new Object[] {
                            request.useOldBezier()
                        });
            }
            if (request.resetPartsOpacity()) {
                OwViewerSessionKernel.invokeZeroArgOrNull(model, profile.modelResetPartsOpacityMethod());
            }
            for (final PartSettingUpdate update : request.partUpdates()) {
                OwViewerSessionKernel.invokeRequired(
                        model,
                        profile.modelSetPartOpacityMethod(),
                        new Class<?>[] {String.class, float.class},
                        new Object[] {update.partId(), update.opacity()});
            }
            OwViewerSessionKernel.invokeZeroArgOrNull(model, profile.modelUpdateMethod());
            OwViewerSessionKernel.markProjectDirty(session.project(), profile.projectDirtySetter());
            OwViewerSessionKernel.notifyLifecycleWaiters();
            return snapshotOfModel(model);
        });
    }

    @Override
    public TextureSettingsSnapshot readTextureSettings() {
        return OwViewerSessionKernel.onHostThread(OP_READ_TEXTURE, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            final Object model = OwViewerSessionKernel.requireLoadedModel(
                    session.project(), profile.projectModelGetter(), SERVICE_NAME);
            if (!profile.textureSettingsSupported()) {
                return new TextureSettingsSnapshot(false, TEXTURE_UNSUPPORTED_REASON, readTextures(model));
            }
            return new TextureSettingsSnapshot(true, "", readTextures(model));
        });
    }

    @Override
    public TextureSettingsSnapshot updateTextureSettings(final TextureSettingsUpdateRequest request) {
        Objects.requireNonNull(request, "request");
        if (request.replacementTexture() != null) {
            throw new UnsupportedOperationException(
                    "UserFileHandle-based replacementTexture must be invoked through CubismFacade.owModelSettings().");
        }
        return updateTextureSettingsWithPath(request.mipmapEnabled(), request.textureIndex(), null);
    }

    private record EdgeColorPrepareSnapshot(
            boolean supported, Object project, Object model, Object textureEntry, String filePath, Path baseDir) {}

    private record TextureUpdatePrepareSnapshot(
            TextureSettingsSnapshot unsupportedSnapshot,
            Object project,
            Object model,
            Object textureEntry,
            int slot,
            String originalFilePath,
            Path baseDir) {}

    /**
     * Package-private overload invoked by {@code CubismFacadeImpl} after resolving a
     * capability-scoped {@link dev.turboism.sdk.ui.UserFileHandle} to a verified local path.
     *
     * @param mipmapEnabled optional mipmap toggle
     * @param textureIndex optional texture slot index
     * @param replacementTexturePath optional verified texture file path
     * @return refreshed texture settings snapshot
     */
    public TextureSettingsSnapshot updateTextureSettingsWithPath(
            final Boolean mipmapEnabled, final Integer textureIndex, final Path replacementTexturePath) {
        if (replacementTexturePath == null) {
            return OwViewerSessionKernel.onHostThread(OP_UPDATE_TEXTURE, () -> {
                final NativeOwWindowController.LiveOwSession session =
                        OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
                final Object model = OwViewerSessionKernel.requireLoadedModel(
                        session.project(), profile.projectModelGetter(), SERVICE_NAME);
                if (!profile.textureSettingsSupported()) {
                    return new TextureSettingsSnapshot(false, TEXTURE_UNSUPPORTED_REASON, readTextures(model));
                }
                if (mipmapEnabled != null) {
                    OwViewerSessionKernel.invokeOptional(
                            model, profile.modelUpdateMipmapMethod(), new Class<?>[] {boolean.class}, new Object[] {
                                mipmapEnabled
                            });
                }
                OwViewerSessionKernel.invokeZeroArgOrNull(model, profile.modelUpdateMethod());
                OwViewerSessionKernel.markProjectDirty(session.project(), profile.projectDirtySetter());
                OwViewerSessionKernel.notifyLifecycleWaiters();
                return new TextureSettingsSnapshot(true, "", readTextures(model));
            });
        }

        // Phase 1 (EDT): validate session/model/slot and capture consistency snapshot.
        final int requestedSlot = textureIndex == null ? 0 : textureIndex;
        final TextureUpdatePrepareSnapshot prepared = OwViewerSessionKernel.onHostThread(OP_UPDATE_TEXTURE, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            final Object model = OwViewerSessionKernel.requireLoadedModel(
                    session.project(), profile.projectModelGetter(), SERVICE_NAME);
            if (!profile.textureSettingsSupported()) {
                return new TextureUpdatePrepareSnapshot(
                        new TextureSettingsSnapshot(false, TEXTURE_UNSUPPORTED_REASON, readTextures(model)),
                        null,
                        null,
                        null,
                        requestedSlot,
                        "",
                        null);
            }
            final Object tex = resolveTextureEntry(model, requestedSlot);
            final String originalFilePath = OwViewerSessionKernel.asString(
                    OwViewerSessionKernel.invokeZeroArgOrNull(tex, profile.textureFilePathGetter()));
            final Path baseDir = requireProjectBaseDir(session.project());
            return new TextureUpdatePrepareSnapshot(
                    null, session.project(), model, tex, requestedSlot, originalFilePath, baseDir);
        });
        if (prepared.unsupportedSnapshot() != null) {
            return prepared.unsupportedSnapshot();
        }

        // Phase 2 (caller thread — off EDT when invoked from non-EDT; inline if already on EDT):
        // validate replacement file, compute relative path, decode PNG to TYPE_INT_ARGB, and
        // build CWritableImage in memory when host binding is available.
        final Path normalized = replacementTexturePath.toAbsolutePath().normalize();
        if (!Files.isRegularFile(normalized)) {
            throw new IllegalArgumentException("Replacement texture file does not exist: " + normalized);
        }
        final String relativePath = relativizeToBaseDir(prepared.baseDir(), normalized);
        final BufferedImage decodedImage = tryReadImageAsArgb(normalized);
        final Object prebuiltWritableImage = decodedImage != null ? tryCreateWritableImageInMemory(decodedImage) : null;

        // Phase 3 (EDT): re-verify session/model/slot consistency, commit path + GPU upload + model update.
        return OwViewerSessionKernel.onHostThread(OP_UPDATE_TEXTURE, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            final Object model = OwViewerSessionKernel.requireLoadedModel(
                    session.project(), profile.projectModelGetter(), SERVICE_NAME);
            final Object currentTex = verifyTextureSlotUnchanged(
                    session.project(),
                    model,
                    prepared.project(),
                    prepared.model(),
                    prepared.textureEntry(),
                    prepared.slot(),
                    prepared.originalFilePath(),
                    "updating texture settings");
            if (mipmapEnabled != null) {
                OwViewerSessionKernel.invokeOptional(
                        model, profile.modelUpdateMipmapMethod(), new Class<?>[] {boolean.class}, new Object[] {
                            mipmapEnabled
                        });
            }
            OwViewerSessionKernel.invokeRequired(
                    currentTex, profile.textureFilePathSetter(), new Class<?>[] {String.class}, new Object[] {
                        relativePath
                    });
            reloadGpuTextureWithPreparedImage(currentTex, normalized, prebuiltWritableImage);
            OwViewerSessionKernel.invokeZeroArgOrNull(model, profile.modelUpdateMethod());
            OwViewerSessionKernel.markProjectDirty(session.project(), profile.projectDirtySetter());
            OwViewerSessionKernel.notifyLifecycleWaiters();
            return new TextureSettingsSnapshot(true, "", readTextures(model));
        });
    }

    @Override
    public TextureEdgeColorExtendResult extendTextureEdgeColor(final TextureEdgeColorExtendRequest request) {
        Objects.requireNonNull(request, "request");
        final int textureIndex = request.textureIndex();
        final int extendPixels = request.effectiveExtendPixels();

        // Phase 1 (EDT): validate session/capability/slot and capture consistency snapshot.
        final EdgeColorPrepareSnapshot prepared =
                OwViewerSessionKernel.onHostThread(OP_EXTEND_TEXTURE_EDGE_COLOR, () -> {
                    final NativeOwWindowController.LiveOwSession session =
                            OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
                    final Object model = OwViewerSessionKernel.requireLoadedModel(
                            session.project(), profile.projectModelGetter(), SERVICE_NAME);
                    if (!profile.edgeColorExtensionSupported()) {
                        return new EdgeColorPrepareSnapshot(false, null, null, null, "", null);
                    }
                    final Object tex = resolveTextureEntry(model, textureIndex);
                    final String filePath = OwViewerSessionKernel.asString(
                            OwViewerSessionKernel.invokeZeroArgOrNull(tex, profile.textureFilePathGetter()));
                    if (filePath.isBlank()) {
                        throw new IllegalStateException(
                                "OW texture entry at index " + textureIndex + " has no filePath.");
                    }
                    final Path baseDir = requireProjectBaseDir(session.project());
                    return new EdgeColorPrepareSnapshot(true, session.project(), model, tex, filePath, baseDir);
                });
        if (!prepared.supported()) {
            return new TextureEdgeColorExtendResult(
                    false, EDGE_COLOR_UNSUPPORTED_REASON, textureIndex, "", extendPixels, false);
        }

        // Phase 2 (caller thread — off EDT when invoked from non-EDT; inline if already on EDT):
        // verify path under baseDir, decode PNG as TYPE_INT_ARGB, extend edge color, write atomically,
        // and construct CWritableImage in memory.
        final Path targetFile = resolveVerifiedTextureFileUnderBaseDir(prepared.baseDir(), prepared.filePath());
        final BufferedImage argbImage = readPngAsArgb(targetFile);
        invokeNativeEdgeColorExtension(argbImage, extendPixels);
        writePngAtomically(targetFile, argbImage);
        final Object prebuiltWritableImage = tryCreateWritableImageInMemory(argbImage);

        // Phase 3 (EDT): re-verify session/model/slot consistency and atomically upload GPU texture.
        return OwViewerSessionKernel.onHostThread(OP_EXTEND_TEXTURE_EDGE_COLOR, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            final Object model = OwViewerSessionKernel.requireLoadedModel(
                    session.project(), profile.projectModelGetter(), SERVICE_NAME);
            final Object currentTex = verifyTextureSlotUnchanged(
                    session.project(),
                    model,
                    prepared.project(),
                    prepared.model(),
                    prepared.textureEntry(),
                    textureIndex,
                    prepared.filePath(),
                    "extending texture edge color");
            reloadGpuTextureWithPreparedImage(currentTex, targetFile, prebuiltWritableImage);
            OwViewerSessionKernel.invokeZeroArgOrNull(model, profile.modelUpdateMethod());
            OwViewerSessionKernel.markProjectDirty(session.project(), profile.projectDirtySetter());
            OwViewerSessionKernel.notifyLifecycleWaiters();
            return new TextureEdgeColorExtendResult(true, "", textureIndex, prepared.filePath(), extendPixels, true);
        });
    }

    private Object verifyTextureSlotUnchanged(
            final Object currentProject,
            final Object currentModel,
            final Object expectedProject,
            final Object expectedModel,
            final Object expectedTextureEntry,
            final int textureIndex,
            final String expectedFilePath,
            final String operationDescription) {
        if (currentProject != expectedProject || currentModel != expectedModel) {
            throw new IllegalStateException("OWViewer project or model changed while " + operationDescription
                    + " at index " + textureIndex + ".");
        }
        final Object currentTex;
        try {
            currentTex = resolveTextureEntry(currentModel, textureIndex);
        } catch (IllegalArgumentException | IllegalStateException failure) {
            throw new IllegalStateException(
                    "OWViewer texture slot changed while " + operationDescription + " at index " + textureIndex + ".",
                    failure);
        }
        final String currentFilePath = OwViewerSessionKernel.asString(
                OwViewerSessionKernel.invokeZeroArgOrNull(currentTex, profile.textureFilePathGetter()));
        if (currentTex != expectedTextureEntry || !expectedFilePath.equals(currentFilePath)) {
            throw new IllegalStateException(
                    "OWViewer texture slot changed while " + operationDescription + " at index " + textureIndex + ".");
        }
        return currentTex;
    }

    private Object resolveTextureEntry(final Object model, final int slot) {
        final Object rawTextures = OwViewerSessionKernel.invokeZeroArgOrNull(model, profile.modelTexturesGetter());
        if (!(rawTextures instanceof List<?> textures)) {
            throw new IllegalStateException("OW model textures list is unavailable.");
        }
        if (slot < 0 || slot >= textures.size()) {
            throw new IllegalArgumentException(
                    "textureIndex out of range: " + slot + " (available: " + textures.size() + ")");
        }
        final Object tex = textures.get(slot);
        if (tex == null) {
            throw new IllegalStateException("OW texture entry at index " + slot + " is null.");
        }
        return tex;
    }

    private Path requireProjectBaseDir(final Object project) {
        final String rawBaseDir = OwViewerSessionKernel.asString(
                OwViewerSessionKernel.invokeZeroArgOrNull(project, profile.projectBaseDirGetter()));
        if (rawBaseDir.isBlank()) {
            throw new IllegalStateException("OW project baseDir is unavailable.");
        }
        return Path.of(rawBaseDir).toAbsolutePath().normalize();
    }

    static String relativizeToBaseDir(final Path baseDir, final Path targetFile) {
        return OwTextureImageSupport.relativizeToBaseDir(baseDir, targetFile);
    }

    static Path resolveVerifiedTextureFileUnderBaseDir(final Path baseDir, final String textureFilePath) {
        return OwTextureImageSupport.resolveVerifiedTextureFileUnderBaseDir(baseDir, textureFilePath);
    }

    private void reloadGpuTextureWithPreparedImage(
            final Object textureEntry, final Path textureFile, final Object prebuiltWritableImage) {
        final Object writableImage =
                prebuiltWritableImage != null ? prebuiltWritableImage : loadWritableImageFromDisk(textureFile);
        final Object imageResource = createImageResource(writableImage);
        final Object gpuTexture = OwViewerSessionKernel.invokeZeroArgOrNull(textureEntry, profile.textureGpuGetter());
        if (gpuTexture == null) {
            throw new IllegalStateException("OW texture GPU handle (GTexture2D) is unavailable.");
        }
        OwViewerSessionKernel.invokeSingleArgByName(gpuTexture, profile.gpuTextureLoadMethod(), imageResource);
        OwViewerSessionKernel.invokeRequired(
                gpuTexture, profile.gpuTextureReinitMethod(), new Class<?>[0], new Object[0]);
    }

    private Object loadWritableImageFromDisk(final Path textureFile) {
        final Class<?> writableImageClass =
                OwViewerSessionKernel.loadHostClass(hostLoader, profile.writableImageClass());
        final Object companion =
                OwViewerSessionKernel.readStaticField(writableImageClass, profile.writableImageCompanionField());
        if (companion == null) {
            throw new IllegalStateException("CWritableImage companion instance is unavailable.");
        }
        final Class<?> companionClass =
                OwViewerSessionKernel.loadHostClass(hostLoader, profile.writableImageCompanionClass());
        final Object writableImage = OwViewerSessionKernel.invokeStaticMatching(
                companionClass,
                profile.writableImageLoadMethod(),
                companion,
                textureFile.toFile(),
                null,
                WRITABLE_IMAGE_LOAD_DEFAULT_MASK,
                null);
        if (writableImage == null) {
            throw new IllegalStateException("Failed to load CWritableImage from texture file: " + textureFile);
        }
        return writableImage;
    }

    private HostTableHandleBinder textureHostBinder() {
        final ClassLoader loader = hostLoader != null ? hostLoader : NativeOwModelSettingsBridge.class.getClassLoader();
        return profile.version() != null && !profile.version().isBlank()
                ? HostTableHandleBinder.forVersion(TEXTURE_HOST_BINDINGS, profile.version(), loader)
                : HostTableHandleBinder.forLoader(TEXTURE_HOST_BINDINGS, loader);
    }

    private Object tryCreateWritableImageInMemory(final BufferedImage image) {
        final HostTableHandleBinder binder = textureHostBinder();
        final MethodHandle ctor;
        try {
            ctor = binder.construct(
                    "writableImageFromBufferedImage", MethodType.methodType(Object.class, BufferedImage.class));
        } catch (HostHandles.HostMemberRefused refused) {
            return null;
        }
        final BufferedImage intArgb = ensureIntArgb(image);
        try {
            return ctor.invoke(intArgb);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            if (failure instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("Unable to instantiate " + profile.writableImageClass(), failure);
        }
    }

    static BufferedImage ensureIntArgb(final BufferedImage image) {
        return OwTextureImageSupport.ensureIntArgb(image);
    }

    private Object createImageResource(final Object writableImage) {
        final HostTableHandleBinder binder = textureHostBinder();
        try {
            final MethodHandle ctor = binder.construct(
                    "imageResourceInit",
                    MethodType.methodType(
                            Object.class, Object.class, Object.class, boolean.class, int.class, Object.class));
            return ctor.invoke(writableImage, null, false, IMAGE_RESOURCE_INIT_DEFAULT_MASK, null);
        } catch (HostHandles.HostMemberRefused refused) {
            throw new IllegalStateException(
                    "Unable to bind " + profile.imageResourceClass() + ".<init>: " + refused.getMessage(), refused);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            if (failure instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("Unable to instantiate " + profile.imageResourceClass(), failure);
        }
    }

    private void invokeNativeEdgeColorExtension(final BufferedImage image, final int extendPixels) {
        final Class<?> helperClass = OwViewerSessionKernel.loadHostClass(hostLoader, profile.edgeColorHelperClass());
        final Object helperInstance =
                OwViewerSessionKernel.readStaticField(helperClass, profile.edgeColorHelperInstanceField());
        if (helperInstance == null) {
            throw new IllegalStateException("Native edge-color extension helper singleton is unavailable.");
        }
        OwViewerSessionKernel.invokeStaticMatching(
                helperClass,
                profile.edgeColorExtendMethod(),
                helperInstance,
                image,
                extendPixels,
                null,
                EDGE_COLOR_EXTEND_DEFAULT_MASK,
                null);
    }

    static BufferedImage readPngAsArgb(final Path textureFile) {
        return OwTextureImageSupport.readPngAsArgb(textureFile);
    }

    private static BufferedImage tryReadImageAsArgb(final Path textureFile) {
        return OwTextureImageSupport.tryReadImageAsArgb(textureFile);
    }

    static void writePngAtomically(final Path targetFile, final BufferedImage image) {
        OwTextureImageSupport.writePngAtomically(targetFile, image);
    }

    private Object resolveV2PhysicsEntry(final Object project) {
        final Object appProject = OwViewerSessionKernel.resolveAppProject(project, profile.projectAppProjectGetter());
        if (appProject == null) {
            return null;
        }
        final Object holder =
                OwViewerSessionKernel.invokeZeroArgOrNull(appProject, profile.appProjectPhysicsHolderGetter());
        if (holder == null) {
            return null;
        }
        return OwViewerSessionKernel.invokeZeroArgOrNull(holder, profile.physicsHolderEntryGetter());
    }

    private PhysicsSettingsSnapshot readV2Physics(final Object project) {
        final Object entry = resolveV2PhysicsEntry(project);
        if (entry == null) {
            return new PhysicsSettingsSnapshot(false, "", null, 0, List.of());
        }
        final Integer fps = OwViewerSessionKernel.asInteger(
                OwViewerSessionKernel.invokeZeroArgOrNull(entry, profile.physicsEntryFpsGetter()));
        String filePath = "";
        try {
            final Object fileInfo = OwViewerSessionKernel.invokeStaticSingleArg(
                    entry.getClass(), profile.physicsEntryFileInfoGetter(), entry);
            if (fileInfo != null) {
                filePath = OwViewerSessionKernel.asString(
                        OwViewerSessionKernel.invokeZeroArgOrNull(fileInfo, profile.physicsFileInfoPathGetter()));
            }
        } catch (IllegalStateException ignored) {
            filePath = "";
        }
        final List<String> settingIds = new ArrayList<>();
        final Object iteratorObj =
                OwViewerSessionKernel.invokeZeroArgOrNull(entry, profile.physicsEntrySettingIteratorGetter());
        if (iteratorObj instanceof Iterable<?> iterable) {
            for (final Object setting : iterable) {
                if (setting != null) {
                    settingIds.add(OwViewerSessionKernel.asString(
                            OwViewerSessionKernel.invokeZeroArgOrNull(setting, profile.physicsSettingIdGetter())));
                }
            }
        } else if (iteratorObj instanceof java.util.Iterator<?> iterator) {
            while (iterator.hasNext()) {
                final Object setting = iterator.next();
                if (setting != null) {
                    settingIds.add(OwViewerSessionKernel.asString(
                            OwViewerSessionKernel.invokeZeroArgOrNull(setting, profile.physicsSettingIdGetter())));
                }
            }
        }
        return new PhysicsSettingsSnapshot(true, filePath, fps, settingIds.size(), settingIds);
    }

    private PhysicsSettingsSnapshot readV1Physics(final Object project) {
        final Object physics = OwViewerSessionKernel.invokeZeroArgOrNull(project, profile.v1ProjectPhysicsGetter());
        if (physics == null) {
            return new PhysicsSettingsSnapshot(false, "", null, 0, List.of());
        }
        final String filePath = OwViewerSessionKernel.asString(
                OwViewerSessionKernel.invokeZeroArgOrNull(physics, profile.v1PhysicsFilePathGetter()));
        final Object set = OwViewerSessionKernel.invokeZeroArgOrNull(physics, profile.v1PhysicsSetGetter());
        final Integer fps = set == null
                ? null
                : OwViewerSessionKernel.asInteger(
                        OwViewerSessionKernel.invokeZeroArgOrNull(set, profile.v1PhysicsSetFpsGetter()));
        final List<String> settingIds = new ArrayList<>();
        final Object rawSources = set == null
                ? null
                : OwViewerSessionKernel.invokeZeroArgOrNull(set, profile.v1PhysicsSetSourcesGetter());
        if (rawSources instanceof Iterable<?> sources) {
            int idx = 0;
            for (final Object src : sources) {
                if (src != null) {
                    final Object rawId = OwViewerSessionKernel.invokeZeroArgOrNull(src, "getId");
                    settingIds.add(rawId == null ? "PhysicsSetting" + (++idx) : rawId.toString());
                }
            }
        }
        return new PhysicsSettingsSnapshot(true, filePath, fps, settingIds.size(), settingIds);
    }

    private PhysicsApplyResult applyV1Physics(
            final NativeOwWindowController.LiveOwSession session, final Object model, final float deltaTimeSeconds) {
        final Object physics =
                OwViewerSessionKernel.invokeZeroArgOrNull(session.project(), profile.v1ProjectPhysicsGetter());
        if (physics == null) {
            return new PhysicsApplyResult(false, deltaTimeSeconds, null);
        }
        final Object physicsSettingsCopy =
                OwViewerSessionKernel.invokeZeroArgOrNull(model, profile.v1ModelPhysicsSettingCopyGetter());
        final Object physicsSet = OwViewerSessionKernel.invokeZeroArgOrNull(physics, profile.v1PhysicsSetGetter());
        final Object effectiveSettingsCopy = physicsSettingsCopy != null ? physicsSettingsCopy : physicsSet;
        final Object effectivePhysicsSet = physicsSet != null ? physicsSet : physicsSettingsCopy;
        if (effectiveSettingsCopy == null || effectivePhysicsSet == null) {
            return new PhysicsApplyResult(false, deltaTimeSeconds, null);
        }

        final Integer fps = OwViewerSessionKernel.asInteger(
                OwViewerSessionKernel.invokeZeroArgOrNull(effectivePhysicsSet, profile.v1PhysicsSetFpsGetter()));
        final Class<?> controllerClass =
                OwViewerSessionKernel.loadHostClass(hostLoader, profile.v1PhysicsControllerClass());
        final Object controller =
                resolveV1PhysicsController(session, model, physics, effectiveSettingsCopy, controllerClass);

        final Object coreModel = OwViewerSessionKernel.invokeZeroArgOrNull(model, profile.v1ModelCoreGetter());
        if (coreModel == null) {
            throw new IllegalStateException("OW V1 core model is unavailable for applyPhysicsToModel.");
        }
        final Object paramSet =
                OwViewerSessionKernel.invokeZeroArgOrNull(coreModel, profile.v1CoreModelParameterSetGetter());
        if (paramSet == null) {
            throw new IllegalStateException("OW V1 parameter set is unavailable for applyPhysicsToModel.");
        }
        final Class<?> copyableHelperClass =
                OwViewerSessionKernel.loadHostClass(hostLoader, profile.v1CopyableHelperClass());
        final Object copiedParamSet = OwViewerSessionKernel.invokeStaticMatching(
                copyableHelperClass, profile.v1CopyableCopyMethod(), paramSet, null, V1_COPYABLE_DEFAULT_MASK, null);
        if (copiedParamSet == null) {
            throw new IllegalStateException("OW V1 parameter set copy returned null for applyPhysicsToModel.");
        }

        final Object gravity =
                OwViewerSessionKernel.invokeZeroArgOrNull(effectivePhysicsSet, profile.v1PhysicsSetGravityGetter());
        final Object wind =
                OwViewerSessionKernel.invokeZeroArgOrNull(effectivePhysicsSet, profile.v1PhysicsSetWindGetter());
        final Class<?> solverClass = OwViewerSessionKernel.loadHostClass(hostLoader, profile.v1PhysicsSolverClass());
        final Object solver = OwViewerSessionKernel.newInstanceZeroArg(solverClass);
        final HashMap<Object, Object> outputParams = new HashMap<>();

        OwViewerSessionKernel.invokeStaticMatching(
                controllerClass,
                profile.v1PhysicsControllerStepMethod(),
                controller,
                solver,
                effectiveSettingsCopy,
                copiedParamSet,
                gravity,
                wind,
                deltaTimeSeconds,
                null,
                Boolean.FALSE,
                outputParams,
                null,
                V1_PHYSICS_STEP_DEFAULT_MASK,
                null);

        for (final Map.Entry<Object, Object> entry : outputParams.entrySet()) {
            final Object key = entry.getKey();
            final Object value = entry.getValue();
            if (key == null || !(value instanceof Number number)) {
                continue;
            }
            final String paramId = key instanceof String id
                    ? id
                    : OwViewerSessionKernel.asString(
                            OwViewerSessionKernel.invokeZeroArgOrNull(key, profile.v1ParameterIdStringGetter()));
            if (paramId.isBlank()) {
                continue;
            }
            OwViewerSessionKernel.invokeRequired(
                    model,
                    profile.v1ModelSetParamFloatMethod(),
                    new Class<?>[] {String.class, float.class, float.class},
                    new Object[] {paramId, number.floatValue(), V1_PHYSICS_PARAM_WEIGHT});
        }

        OwViewerSessionKernel.invokeZeroArgOrNull(model, profile.modelUpdateMethod());
        OwViewerSessionKernel.notifyLifecycleWaiters();
        return new PhysicsApplyResult(true, deltaTimeSeconds, fps);
    }

    private Object resolveV1PhysicsController(
            final NativeOwWindowController.LiveOwSession session,
            final Object model,
            final Object physics,
            final Object settingsCopy,
            final Class<?> controllerClass) {
        final Object previewWidget = session.previewWidget();
        if (previewWidget != null) {
            final Object previewController = OwViewerSessionKernel.readFieldOrNull(
                    previewWidget, profile.v1PreviewWidgetPhysicsControllerField());
            if (previewController != null) {
                return previewController;
            }
        }
        synchronized (V1_FALLBACK_CONTROLLERS) {
            drainCollectedFallbackControllers();
            final WeakIdentityKey probe = new WeakIdentityKey(physics, null);
            final Object cached = V1_FALLBACK_CONTROLLERS.get(probe);
            if (cached != null) {
                return cached;
            }
            final Object boundModelSource =
                    OwViewerSessionKernel.invokeZeroArgOrNull(settingsCopy, profile.v1PhysicsSetModelSourceGetter());
            if (boundModelSource == null) {
                final Object modelSource =
                        OwViewerSessionKernel.invokeZeroArgOrNull(model, profile.v1ModelSourceGetter());
                if (modelSource != null) {
                    OwViewerSessionKernel.invokeSingleArgByName(
                            settingsCopy, profile.v1PhysicsSetModelSourceSetter(), modelSource);
                }
            }
            final Object created = OwViewerSessionKernel.newInstanceSingleArg(controllerClass, settingsCopy);
            V1_FALLBACK_CONTROLLERS.put(new WeakIdentityKey(physics, V1_FALLBACK_COLLECTED), created);
            return created;
        }
    }

    private static void drainCollectedFallbackControllers() {
        WeakIdentityKey collected;
        while ((collected = (WeakIdentityKey) V1_FALLBACK_COLLECTED.poll()) != null) {
            V1_FALLBACK_CONTROLLERS.remove(collected);
        }
    }

    private static final class WeakIdentityKey extends WeakReference<Object> {
        private final int identityHash;

        private WeakIdentityKey(final Object referent, final ReferenceQueue<Object> queue) {
            super(referent, queue);
            this.identityHash = System.identityHashCode(referent);
        }

        @Override
        public int hashCode() {
            return identityHash;
        }

        @Override
        public boolean equals(final Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof WeakIdentityKey key)) {
                return false;
            }
            final Object referent = get();
            return referent != null && referent == key.get();
        }
    }

    private ModelSettingsSnapshot snapshotOfModel(final Object model) {
        final String filePath = OwViewerSessionKernel.asString(
                OwViewerSessionKernel.invokeZeroArgOrNull(model, profile.modelFilePathGetter()));
        final Integer width = OwViewerSessionKernel.asInteger(
                OwViewerSessionKernel.invokeZeroArgOrNull(model, profile.modelCanvasWidthGetter()));
        final Integer height = OwViewerSessionKernel.asInteger(
                OwViewerSessionKernel.invokeZeroArgOrNull(model, profile.modelCanvasHeightGetter()));
        final boolean oldBezier = OwViewerSessionKernel.asBoolean(
                OwViewerSessionKernel.invokeZeroArgOrNull(model, profile.modelUseOldBezierGetter()));
        final List<PartSettingSnapshot> parts = readParts(model);
        final List<TextureEntrySnapshot> textures = readTextures(model);
        return new ModelSettingsSnapshot(
                filePath,
                width == null ? 0 : width,
                height == null ? 0 : height,
                oldBezier,
                parts,
                textures,
                profile.textureSettingsSupported());
    }

    private List<PartSettingSnapshot> readParts(final Object model) {
        final Object rawParts = OwViewerSessionKernel.invokeZeroArgOrNull(model, profile.modelPartsGetter());
        final List<PartSettingSnapshot> out = new ArrayList<>();
        if (rawParts instanceof Iterable<?> iterable) {
            for (final Object part : iterable) {
                if (part == null) {
                    continue;
                }
                final String partId = OwViewerSessionKernel.asString(
                        OwViewerSessionKernel.invokeZeroArgOrNull(part, profile.partIdGetter()));
                final String name = OwViewerSessionKernel.asString(
                        OwViewerSessionKernel.invokeZeroArgOrNull(part, profile.partNameGetter()));
                final float opacity = OwViewerSessionKernel.asFloat(
                        OwViewerSessionKernel.invokeZeroArgOrNull(part, profile.partOpacityGetter()), 1.0f);
                out.add(new PartSettingSnapshot(partId, name, opacity));
            }
        }
        return List.copyOf(out);
    }

    private List<TextureEntrySnapshot> readTextures(final Object model) {
        final Object rawTextures = OwViewerSessionKernel.invokeZeroArgOrNull(model, profile.modelTexturesGetter());
        final List<TextureEntrySnapshot> out = new ArrayList<>();
        if (rawTextures instanceof Iterable<?> iterable) {
            int index = 0;
            for (final Object tex : iterable) {
                if (tex == null) {
                    continue;
                }
                final String path = OwViewerSessionKernel.asString(
                        OwViewerSessionKernel.invokeZeroArgOrNull(tex, profile.textureFilePathGetter()));
                out.add(new TextureEntrySnapshot(index++, path));
            }
        }
        return List.copyOf(out);
    }
}
