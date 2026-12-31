package dev.turboism.adapter.cubism.editor.ow;

import dev.turboism.core.io.AtomicMoves;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostTableHandleBinder;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService;
import dev.turboism.sdk.io.LosslessPngEncoder;
import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.awt.image.Raster;
import java.awt.image.SinglePixelPackedSampleModel;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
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
import javax.imageio.ImageIO;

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
            if (replacementTexturePath != null) {
                final Path normalized = replacementTexturePath.toAbsolutePath().normalize();
                if (!Files.isRegularFile(normalized)) {
                    throw new IllegalArgumentException("Replacement texture file does not exist: " + normalized);
                }
                final Path baseDir = requireProjectBaseDir(session.project());
                final String relativePath = relativizeToBaseDir(baseDir, normalized);
                final Object tex = resolveTextureEntry(model, textureIndex == null ? 0 : textureIndex);
                OwViewerSessionKernel.invokeRequired(
                        tex, profile.textureFilePathSetter(), new Class<?>[] {String.class}, new Object[] {relativePath
                        });
                reloadGpuTexture(tex, normalized);
            }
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
        return OwViewerSessionKernel.onHostThread(OP_EXTEND_TEXTURE_EDGE_COLOR, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            final Object model = OwViewerSessionKernel.requireLoadedModel(
                    session.project(), profile.projectModelGetter(), SERVICE_NAME);
            if (!profile.edgeColorExtensionSupported()) {
                return new TextureEdgeColorExtendResult(
                        false, EDGE_COLOR_UNSUPPORTED_REASON, textureIndex, "", extendPixels, false);
            }
            final Object tex = resolveTextureEntry(model, textureIndex);
            final String filePath = OwViewerSessionKernel.asString(
                    OwViewerSessionKernel.invokeZeroArgOrNull(tex, profile.textureFilePathGetter()));
            if (filePath.isBlank()) {
                throw new IllegalStateException("OW texture entry at index " + textureIndex + " has no filePath.");
            }
            final Path baseDir = requireProjectBaseDir(session.project());
            final Path targetFile = resolveVerifiedTextureFileUnderBaseDir(baseDir, filePath);
            final BufferedImage argbImage = readPngAsArgb(targetFile);
            invokeNativeEdgeColorExtension(argbImage, extendPixels);
            writePngAtomically(targetFile, argbImage);
            reloadGpuTexture(tex, targetFile, argbImage);
            OwViewerSessionKernel.invokeZeroArgOrNull(model, profile.modelUpdateMethod());
            OwViewerSessionKernel.markProjectDirty(session.project(), profile.projectDirtySetter());
            OwViewerSessionKernel.notifyLifecycleWaiters();
            return new TextureEdgeColorExtendResult(true, "", textureIndex, filePath, extendPixels, true);
        });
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
        Objects.requireNonNull(baseDir, "baseDir");
        Objects.requireNonNull(targetFile, "targetFile");
        final Path normalizedBase = baseDir.toAbsolutePath().normalize();
        final Path normalizedTarget = targetFile.toAbsolutePath().normalize();
        if (!Objects.equals(normalizedBase.getRoot(), normalizedTarget.getRoot())) {
            throw new IllegalArgumentException(
                    "Replacement texture path cannot be relativized against project baseDir (different root): "
                            + normalizedTarget
                            + " (baseDir="
                            + normalizedBase
                            + ")");
        }
        try {
            return normalizedBase.relativize(normalizedTarget).toString().replace('\\', '/');
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException(
                    "Replacement texture path cannot be relativized against project baseDir: "
                            + normalizedTarget
                            + " (baseDir="
                            + normalizedBase
                            + ")",
                    failure);
        }
    }

    static Path resolveVerifiedTextureFileUnderBaseDir(final Path baseDir, final String textureFilePath) {
        Objects.requireNonNull(baseDir, "baseDir");
        if (textureFilePath == null || textureFilePath.isBlank()) {
            throw new IllegalArgumentException("Texture filePath must not be blank.");
        }
        final Path normalizedBase = baseDir.toAbsolutePath().normalize();
        final Path resolved = new File(normalizedBase.toFile(), textureFilePath)
                .toPath()
                .toAbsolutePath()
                .normalize();
        if (!resolved.startsWith(normalizedBase)) {
            throw new IllegalArgumentException("Texture path resolves outside project baseDir: " + textureFilePath);
        }
        if (!Files.isRegularFile(resolved)) {
            throw new IllegalArgumentException("Texture file does not exist or is not a regular file: " + resolved);
        }
        try {
            final Path realBase = normalizedBase.toRealPath();
            final Path realTarget = resolved.toRealPath();
            if (!realTarget.startsWith(realBase)) {
                throw new IllegalArgumentException(
                        "Texture file real path escapes project baseDir: " + textureFilePath);
            }
            return realTarget;
        } catch (IOException failure) {
            throw new IllegalStateException("Failed to verify texture path under baseDir: " + resolved, failure);
        }
    }

    private void reloadGpuTexture(final Object textureEntry, final Path textureFile) {
        reloadGpuTexture(textureEntry, textureFile, null);
    }

    private void reloadGpuTexture(
            final Object textureEntry, final Path textureFile, final BufferedImage inMemoryImage) {
        Object writableImage = inMemoryImage != null ? tryCreateWritableImageInMemory(inMemoryImage) : null;
        if (writableImage == null) {
            writableImage = loadWritableImageFromDisk(textureFile);
        }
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

    private static BufferedImage ensureIntArgb(final BufferedImage image) {
        if (image.getType() == BufferedImage.TYPE_INT_ARGB) {
            return image;
        }
        final BufferedImage argb = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g = argb.createGraphics();
        try {
            g.setComposite(AlphaComposite.Src);
            g.drawImage(image, 0, 0, null);
        } finally {
            g.dispose();
        }
        return argb;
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

    private static BufferedImage readPngAsArgb(final Path textureFile) {
        final BufferedImage decoded;
        try {
            decoded = ImageIO.read(textureFile.toFile());
        } catch (IOException failure) {
            throw new IllegalStateException("Failed to read texture PNG: " + textureFile, failure);
        }
        if (decoded == null) {
            throw new IllegalStateException("Unsupported or unreadable texture image: " + textureFile);
        }
        if (decoded.getType() == BufferedImage.TYPE_INT_ARGB || decoded.getType() == BufferedImage.TYPE_4BYTE_ABGR) {
            return decoded;
        }
        final BufferedImage argb =
                new BufferedImage(decoded.getWidth(), decoded.getHeight(), BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g = argb.createGraphics();
        try {
            g.setComposite(AlphaComposite.Src);
            g.drawImage(decoded, 0, 0, null);
        } finally {
            g.dispose();
        }
        return argb;
    }

    static void writePngAtomically(final Path targetFile, final BufferedImage image) {
        final Path parent = targetFile.getParent();
        if (parent == null) {
            throw new IllegalStateException("Texture target file has no parent directory: " + targetFile);
        }
        Path tempFile = null;
        try {
            tempFile = Files.createTempFile(parent, ".turboism-edge-color-", ".png");
            try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(tempFile))) {
                if (!writeFastPngIfPacked(image, out) && !ImageIO.write(image, "png", out)) {
                    throw new IllegalStateException("No PNG ImageIO writer available for texture write-back.");
                }
            }
            AtomicMoves.move(
                    tempFile,
                    targetFile,
                    AtomicMoves.Atomicity.FALLBACK_NON_ATOMIC,
                    AtomicMoves.ExistingTarget.REPLACE_EXISTING);
            tempFile = null;
        } catch (IOException failure) {
            throw new IllegalStateException("Failed to atomically write extended texture PNG: " + targetFile, failure);
        } finally {
            if (tempFile != null) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException ignored) {
                    // Best-effort cleanup of temp file after failure.
                }
            }
        }
    }

    private static boolean writeFastPngIfPacked(final BufferedImage image, final OutputStream out) throws IOException {
        final int w = image.getWidth();
        final int h = image.getHeight();
        final Raster r = image.getRaster();
        if (w <= 0 || h <= 0 || r.getMinX() != 0 || r.getMinY() != 0 || r.getWidth() != w || r.getHeight() != h) {
            return false;
        }
        if (r.getSampleModelTranslateX() != 0 || r.getSampleModelTranslateY() != 0) {
            return false;
        }
        if (!(r.getDataBuffer() instanceof DataBufferInt buf) || buf.getNumBanks() != 1 || buf.getOffset() != 0) {
            return false;
        }
        if (!(r.getSampleModel() instanceof SinglePixelPackedSampleModel sp) || sp.getScanlineStride() != w) {
            return false;
        }
        final int[] pixels = buf.getData();
        final int[] masks = sp.getBitMasks();
        if ((long) w * h > pixels.length || masks.length < 3) {
            return false;
        }
        if (masks[0] != 0x00FF0000 || masks[1] != 0x0000FF00 || masks[2] != 0x000000FF) {
            return false;
        }
        if (image.getType() == BufferedImage.TYPE_INT_ARGB && masks.length == 4 && masks[3] == 0xFF000000) {
            LosslessPngEncoder.writeArgb(pixels, w, h, out);
            return true;
        }
        if (image.getType() == BufferedImage.TYPE_INT_RGB && masks.length == 3) {
            LosslessPngEncoder.writeRgb(pixels, w, h, out);
            return true;
        }
        return false;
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
