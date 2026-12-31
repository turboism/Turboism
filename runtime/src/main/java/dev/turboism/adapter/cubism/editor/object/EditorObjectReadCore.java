package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorArtPathSelectorContract;
import dev.turboism.mapping.verification.selector.EditorClipMaskReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.TexturePixels;
import dev.turboism.ui.host.HostReadEpoch;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Exact-version Editor read projection for ArtMesh, Deformer, and Glue object state. */
public final class EditorObjectReadCore extends EditorObjectReadProjectionSupport implements AutoCloseable {

    /**
     * Creates a new editor object read core instance.
     *
     * @param resolver resolver
     * @param currentGuard current guard
     * @param evaluatedJoin evaluated join
     */
    public EditorObjectReadCore(
            final VerifiedMemberResolver resolver,
            final EditorCurrentGuard currentGuard,
            final dev.turboism.adapter.cubism.core.CoreEvaluatedJoin evaluatedJoin) {
        this(resolver, currentGuard, evaluatedJoin, null);
    }

    /**
     * Creates a new editor object read core instance.
     *
     * @param resolver resolver
     * @param currentGuard current guard
     * @param evaluatedJoin evaluated join
     * @param lazyPublish lazy publish
     */
    public EditorObjectReadCore(
            final VerifiedMemberResolver resolver,
            final EditorCurrentGuard currentGuard,
            final dev.turboism.adapter.cubism.core.CoreEvaluatedJoin evaluatedJoin,
            final java.util.function.Function<String, Boolean> lazyPublish) {
        this(resolver, currentGuard, evaluatedJoin, lazyPublish, null);
    }

    /**
     * Creates a new editor object read core instance.
     *
     * @param resolver resolver
     * @param currentGuard current guard
     * @param evaluatedJoin evaluated join
     * @param lazyPublish lazy publish
     * @param coordinator coordinator
     */
    public EditorObjectReadCore(
            final VerifiedMemberResolver resolver,
            final EditorCurrentGuard currentGuard,
            final dev.turboism.adapter.cubism.core.CoreEvaluatedJoin evaluatedJoin,
            final java.util.function.Function<String, Boolean> lazyPublish,
            final EditorAuthoringTransactionCoordinator coordinator) {
        this(resolver, currentGuard, evaluatedJoin, lazyPublish, coordinator, null);
    }

    /**
     * Creates a new editor object read core instance.
     *
     * @param resolver resolver
     * @param currentGuard current guard
     * @param evaluatedJoin evaluated join
     * @param lazyPublish lazy publish
     * @param coordinator coordinator
     * @param sharedObjectCallSites optional shared object call sites owned by the caller
     */
    public EditorObjectReadCore(
            final VerifiedMemberResolver resolver,
            final EditorCurrentGuard currentGuard,
            final dev.turboism.adapter.cubism.core.CoreEvaluatedJoin evaluatedJoin,
            final java.util.function.Function<String, Boolean> lazyPublish,
            final EditorAuthoringTransactionCoordinator coordinator,
            final EditorObjectCallSites sharedObjectCallSites) {
        this.coordinator = coordinator;
        this.resolver = resolver;
        this.currentGuard = currentGuard;
        this.evaluatedJoin = evaluatedJoin;
        this.lazyPublish = lazyPublish;
        this.sharedObjectCallSites = sharedObjectCallSites;
    }

    /** Releases any prebound native call-site handles held by this read core. */
    @Override
    public synchronized void close() {
        closed = true;
        final EditorObjectReadCallSites current = callSites;
        callSites = null;
        if (current != null) {
            current.close();
        }
    }

    @Override
    public Color readColor(Object hostColor) {
        return new Color(
                number(handles().floatColorRed().invoke(hostColor), RED),
                number(handles().floatColorGreen().invoke(hostColor), GREEN),
                number(handles().floatColorBlue().invoke(hostColor), BLUE),
                number(handles().floatColorAlpha().invoke(hostColor), ALPHA));
    }

    /**
     * Transforms a single 2D point through the prebound deformer coordinate transform handle.
     *
     * @param deformerInstance live host deformer instance
     * @param localToCanvas {@code true} for local-to-canvas, {@code false} for canvas-to-local
     * @param src two-element source coordinate array
     * @param dst two-element destination coordinate array
     */
    public void transformDeformerPoint(
            final Object deformerInstance, final boolean localToCanvas, final float[] src, final float[] dst) {
        if (localToCanvas) {
            handles().deformerTransformLocalToCanvas().invoke(deformerInstance, src, dst, 1, 0, 2);
        } else {
            handles().deformerTransformCanvasToLocal().invoke(deformerInstance, src, dst, 1, 0, 2);
        }
    }

    /**
     * Opens a thread-confined read-snapshot scope for synchronous read projections on the calling
     * thread. Nested scopes stack and close independently; any write invalidates cached snapshots
     * immediately.
     * @return open read snapshot scope result
     */
    public ReadSnapshotScope openReadSnapshotScope() {
        final ExplicitScope parent = explicitScope.get();
        final ExplicitScope frame = new ExplicitScope(parent, HostReadEpoch.writeSequence());
        explicitScope.set(frame);
        return frame;
    }

    /**
     * Clears any active read-snapshot state on the calling thread and notifies {@link HostReadEpoch}
     * that model state is mutating.
     */
    public void invalidateReadSnapshot() {
        HostReadEpoch.noteHostWrite();
        for (ExplicitScope frame = explicitScope.get(); frame != null; frame = frame.parent) {
            frame.clear(HostReadEpoch.writeSequence());
        }
    }

    @Override
    public ReadSnapshotState activeReadSnapshot(final String identity, final Object modelSource, final Object model) {
        final ExplicitScope frame = explicitScope.get();
        if (frame != null) {
            final long sequence = HostReadEpoch.writeSequence();
            if (frame.observedWriteSequence != sequence) {
                frame.clear(sequence);
            }
            return frame.state.forBinding(identity, modelSource, model);
        }
        final ReadSnapshotState epochState =
                HostReadEpoch.attachment(this, ReadSnapshotState.class, ReadSnapshotState::new);
        return epochState == null ? null : epochState.forBinding(identity, modelSource, model);
    }

    @Override
    public void requireCurrent(final String identity, final Object model) {
        currentGuard.requireCurrent(identity, model);
    }

    @Override
    public boolean sourceBatchActive() {
        return coordinator != null && coordinator.sourceBatchActive();
    }

    /** Performs require authorized on the active editor adapter. */
    public void requireAuthorized() {
        if (!resolver.authorizesFeature(
                EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                EditorObjectReadSelectorContract.CAPABILITY_ID,
                EditorObjectReadSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor ArtMesh and Deformer reads require exact verified host evidence.");
        }
    }

    /** Performs require clip mask read authorized on the active editor adapter. */
    public void requireClipMaskReadAuthorized() {
        if (!resolver.authorizesFeature(
                        EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                        EditorObjectReadSelectorContract.CAPABILITY_ID,
                        EditorObjectReadSelectorContract.REQUIRED_ALIASES)
                || !resolver.authorizesFeature(
                        EditorClipMaskReadSelectorContract.ADAPTER_SLICE_ID,
                        EditorClipMaskReadSelectorContract.CAPABILITY_ID,
                        EditorClipMaskReadSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor ArtMesh clip-mask reads require independent exact verified host evidence.");
        }
    }

    @Override
    public void requireArtPathReadAuthorized() {
        if (!resolver.authorizesFeature(
                EditorArtPathSelectorContract.ADAPTER_SLICE_ID,
                EditorArtPathSelectorContract.CAPABILITY_ID,
                EditorArtPathSelectorContract.READ_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor ArtPath reads require exact verified Cubism 5.0+ host evidence.");
        }
    }

    /**
     * Reads the ARGB raster of the texture input the ArtMesh samples, with the affine that maps a
     * mesh uv into raster coordinates. The host answers with the model image when the project has
     * no atlas and with the atlas tile otherwise, so the raster matches the drawable's appearance
     * in both cases. Callers degrade to geometry-only planning when this returns empty.
     *
     * @param source the ArtMesh source whose texture input to read
     * @return the raster and uv affine, or empty when the host cannot resolve or decode them
     */
    public Optional<TexturePixels> texturePixels(final Object source) {
        return texturePixels(source, false);
    }

    /**
     * Performs texture thumbnail on the active editor adapter.
     *
     * @param source source
     * @return texture thumbnail result
     */
    public Optional<TexturePixels> textureThumbnail(final Object source) {
        return texturePixels(source, true);
    }

    Optional<TexturePixels> texturePixels(final Object source, boolean thumbnail) {
        if (!resolver.authorizesFeature(
                EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                EditorObjectReadSelectorContract.TEXTURE_PIXELS_CAPABILITY_ID,
                EditorObjectReadSelectorContract.TEXTURE_PIXELS_ALIASES)) {
            diagnose("the reviewed record does not admit the texture-pixel selectors");
            return Optional.empty();
        }
        try {
            return readTexturePixels(source, thumbnail);
        } catch (RuntimeException unavailable) {
            diagnose("the host refused the texture-pixel read: " + unavailable.getMessage());
            return Optional.empty();
        }
    }

    Optional<TexturePixels> readTexturePixels(final Object source, boolean thumbnail) {
        final Object extension = handles().artMeshSourceTextureInputExtension().invoke(source);
        if (extension == null) {
            diagnose("the ArtMesh carries no texture-input extension");
            return Optional.empty();
        }
        final Object input =
                handles().textureInputExtensionCurrentTextureInputData().invoke(extension);
        if (input == null) {
            diagnose("the texture-input extension carries no current input");
            return Optional.empty();
        }
        // The host declares the default parameter on the Kotlin companion object, so it is an instance call.
        final Object parameter = handles()
                .cachedImageParamDefault()
                .invoke(handles().cachedImageParamCompanion().readStatic());
        final Object cached = handles().textureInputCachedImage().invoke(input, parameter);
        if (cached == null) {
            diagnose("the texture input exposes no cached image");
            return Optional.empty();
        }
        final Object size = handles().cachedImageSize().invoke(cached);
        final int rawWidth = integer(handles().csizeWidth().invoke(size), "texture raw width");
        final int rawHeight = integer(handles().csizeHeight().invoke(size), "texture raw height");
        final Object resource = handles().cachedImageResource().invoke(cached);
        if (resource == null) {
            diagnose("the cached image holds no image resource");
            return Optional.empty();
        }
        final Object image = handles().imageResourceImage().invoke(resource);
        if (image == null) {
            diagnose("the image resource holds no writable image");
            return Optional.empty();
        }
        final int width = integer(handles().writableImageWidth().invoke(image), "texture pixel width");
        final int height = integer(handles().writableImageHeight().invoke(image), "texture pixel height");
        if (!withinPixelBudget(width, height)) {
            diagnose("the texture raster exceeds the pixel budget: " + width + "x" + height);
            return Optional.empty();
        }
        final double[] uvToPixel = uvToPixelAffine(cached, rawWidth, rawHeight);
        if (uvToPixel == null) {
            diagnose("the cached image has no invertible raw-to-cached transform");
            return Optional.empty();
        }
        if (thumbnail) {
            var uvs = floats(handles().artMeshSourceUvs().invoke(source), UV_LABEL);
            var buffer = handles().writableImageIntBuffer().invoke(image);
            if (buffer instanceof int[] pixels && pixels.length >= width * height)
                return TextureThumbnail.sample(width, height, uvs, uvToPixel, (x, y) -> pixels[y * width + x]);
            if (handles().writableImageJbuffered().invoke(image) instanceof java.awt.image.BufferedImage surface)
                return TextureThumbnail.sample(width, height, uvs, uvToPixel, surface::getRGB);
            return Optional.empty();
        }
        final int[] argb = argbRaster(image, width, height);
        if (argb == null) {
            diagnose("the writable image exposes no ARGB raster");
            return Optional.empty();
        }
        return Optional.of(new TexturePixels(width, height, argb, uvToPixel));
    }

    /**
     * Checks the raster against the native texture pixel limit so a pathological texture cannot
     * exhaust the heap before the copy starts while still admitting up to 16384x16384 atlases.
     */
    static boolean withinPixelBudget(final int width, final int height) {
        return width >= 1 && height >= 1 && (long) width * (long) height <= MAX_TEXTURE_PIXELS;
    }

    private static final dev.turboism.adapter.cubism.editor.host.EditorCallSiteScope<
                    GeneratedEditorObjectImageReadCallSites>
            IMAGE_READ_CALL_SITES = new dev.turboism.adapter.cubism.editor.host.EditorCallSiteScope<>(
                    GeneratedEditorObjectImageReadCallSites::bind,
                    GeneratedEditorObjectImageReadCallSites::isClosed,
                    GeneratedEditorObjectImageReadCallSites::close);

    /**
     * Reads ARGB pixels from a native CImageResource using verified writable-image selectors.
     *
     * @param resolver resolver
     * @param resource resource
     * @return read image resource pixels result
     */
    public static Optional<TexturePixels> readImageResourcePixels(
            final VerifiedMemberResolver resolver, final Object resource) {
        if (resource == null) {
            return Optional.empty();
        }
        return IMAGE_READ_CALL_SITES.withHandles(resolver, sites -> {
            final Object image = sites.imageResourceImage().invoke(resource);
            if (image == null) {
                return Optional.empty();
            }
            final int width = integer(sites.writableImageWidth().invoke(image), "texture pixel width");
            final int height = integer(sites.writableImageHeight().invoke(image), "texture pixel height");
            if (!withinPixelBudget(width, height)) {
                return Optional.empty();
            }
            final int[] argb =
                    readArgbRaster(sites.writableImageIntBuffer(), sites.writableImageBuffered(), image, width, height);
            if (argb == null) {
                return Optional.empty();
            }
            return Optional.of(new TexturePixels(width, height, argb));
        });
    }

    /**
     * Resolves the host's default CachedImageParam instance for read-only cache queries.
     *
     * @param resolver resolver
     * @return default cached image param result
     */
    public static Object defaultCachedImageParam(final VerifiedMemberResolver resolver) {
        return IMAGE_READ_CALL_SITES.withHandles(resolver, sites -> {
            final Object companion = sites.cachedImageParamCompanion().readStatic();
            return sites.cachedImageParamDefault().invoke(companion);
        });
    }

    /**
     * Extracts the CImageResource from a CCachedImage using verified selectors.
     *
     * @param resolver resolver
     * @param cached cached
     * @return cached image resource result
     */
    public static Object cachedImageResource(final VerifiedMemberResolver resolver, final Object cached) {
        if (cached == null) {
            return null;
        }
        return IMAGE_READ_CALL_SITES.withHandles(
                resolver, sites -> sites.cachedImageResource().invoke(cached));
    }

    /**
     * Copies the host raster into a Turboism-owned array. The int buffer is the fast path; the AWT
     * image is the fallback for cached images that only expose a buffered surface.
     */
    int[] argbRaster(final Object image, final int width, final int height) {
        final EditorObjectReadCallSites h = handles();
        return readArgbRaster(h.writableImageIntBuffer(), h.writableImageJbuffered(), image, width, height);
    }

    static int[] readArgbRaster(
            final dev.turboism.mapping.verification.VerifiedMethodCallSite intBufferSite,
            final dev.turboism.mapping.verification.VerifiedMethodCallSite jbufferedSite,
            final Object image,
            final int width,
            final int height) {
        final Object buffer = intBufferSite.invoke(image);
        if (buffer instanceof int[] raster && (long) raster.length >= (long) width * height) {
            return java.util.Arrays.copyOf(raster, width * height);
        }
        final Object buffered = jbufferedSite.invoke(image);
        if (buffered instanceof java.awt.image.BufferedImage awt
                && awt.getWidth() >= width
                && awt.getHeight() >= height) {
            return awt.getRGB(0, 0, width, height, null, 0, width);
        }
        return null;
    }

    /**
     * Derives the mesh uv to raster pixel affine. The host expresses mesh uvs in the cached-image
     * 0..1 space, which the raw-01 to cached-01 transform maps onto the raw image. Inverting that
     * transform returns raw 0..1 coordinates, and scaling by the raw extent yields raw pixels. Raw
     * pixels equal raster pixels for a 1:1 cached image, so callers clamp the padding remainder.
     */
    double[] uvToPixelAffine(final Object cached, final int rawWidth, final int rawHeight) {
        try {
            final Object affine = handles().cachedImageRaw01ToCached01().invoke(cached);
            if (affine == null) return null;
            final Object matrix = handles().caffineMatrix().invoke(affine);
            if (!(matrix instanceof float[] values) || values.length < AFFINE_COMPONENT_COUNT) return null;
            final double m00 = values[0];
            final double m01 = values[1];
            final double m02 = values[2];
            final double m10 = values[3];
            final double m11 = values[4];
            final double m12 = values[5];
            final double determinant = m00 * m11 - m01 * m10;
            if (!Double.isFinite(determinant) || Math.abs(determinant) < MINIMUM_INVERTIBLE_DETERMINANT) return null;
            final double[] result = {
                rawWidth * m11 / determinant,
                -rawWidth * m01 / determinant,
                rawWidth * (m01 * m12 - m11 * m02) / determinant,
                -rawHeight * m10 / determinant,
                rawHeight * m00 / determinant,
                rawHeight * (m10 * m02 - m00 * m12) / determinant
            };
            for (double component : result) {
                if (!Double.isFinite(component)) return null;
            }
            return result;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /**
     * Reports why the texture-pixel read degraded to empty. Callers receive an empty result either
     * way, so the record must reach the framework log instead of failing the host call.
     */
    static void diagnose(final String message) {
        RuntimeDiagnostics.debug(DIAGNOSTIC_COMPONENT, message);
    }

    @Override
    public List<ObjectRef> artMeshes(final String identity, final Object source, final Object model) {
        if (coordinator != null && coordinator.sourceBatchActive()) {
            return batchMeshes(identity, source, model).objects();
        }
        final ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null && scope.artMeshes != null) {
            currentGuard.requireCurrent(identity, model);
            return scope.artMeshes;
        }
        final List<ObjectRef> projected = projectMeshes(artMeshSnapshot(identity, source, model));
        if (scope != null) {
            scope.artMeshes = projected;
        }
        return projected;
    }

    @Override
    List<ObjectRef> projectMeshes(ArtMeshSnapshot snapshot) {
        final ArrayList<ObjectRef> values = new ArrayList<>(snapshot.sources().size());
        final java.util.HashSet<String> ids = new java.util.HashSet<>();
        for (Object objectSource : snapshot.sources()) {
            final String id = objectId(objectSource);
            if (!ids.add(id)) throw unavailable("Editor ArtMesh identifiers are not unique.");
            values.add(new ObjectRef(id, objectSource, snapshot.instance(objectSource)));
        }
        return List.copyOf(values);
    }

    @Override
    public List<DeformerRef> deformerRefs(final String identity, final Object source, final Object model) {
        final ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null && scope.deformerRefs != null) {
            currentGuard.requireCurrent(identity, model);
            return scope.deformerRefs;
        }
        final DeformerSnapshot snapshot = deformerSnapshot(identity, source, model);
        final ArrayList<DeformerRef> values = new ArrayList<>(snapshot.sources().size());
        final java.util.HashSet<String> ids = new java.util.HashSet<>();
        for (Object objectSource : snapshot.sources()) {
            final String id = objectId(objectSource);
            if (!ids.add(id)) throw unavailable("Editor Deformer identifiers are not unique.");
            values.add(new DeformerRef(id, objectSource, snapshot.instance(objectSource), snapshot.kind(objectSource)));
        }
        final List<DeformerRef> projected = List.copyOf(values);
        if (scope != null) {
            scope.deformerRefs = projected;
        }
        return projected;
    }

    /**
     * Finds a deformer reference by its identifier, using the active read-snapshot hash index when
     * a read scope is open.
     *
     * @param identity document identity
     * @param source model source
     * @param model live host model
     * @param deformerId deformer identifier string
     * @return matching deformer reference, or empty if absent
     */
    public Optional<DeformerRef> findDeformerRefById(
            final String identity, final Object source, final Object model, final String deformerId) {
        Objects.requireNonNull(deformerId, "deformerId");
        final ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null) {
            final List<DeformerRef> refs = deformerRefs(identity, source, model);
            return Optional.ofNullable(scope.deformerRefById(refs).get(deformerId));
        }
        for (DeformerRef ref : deformerRefs(identity, source, model)) {
            if (ref.id().equals(deformerId)) {
                return Optional.of(ref);
            }
        }
        return Optional.empty();
    }

    /**
     * Finds an ArtMesh reference by its identifier, using the active read-snapshot hash index when
     * a read scope is open.
     *
     * @param identity document identity
     * @param source model source
     * @param model live host model
     * @param artMeshId ArtMesh identifier string
     * @return matching ArtMesh reference, or empty if absent
     */
    public Optional<ObjectRef> findArtMeshRefById(
            final String identity, final Object source, final Object model, final String artMeshId) {
        Objects.requireNonNull(artMeshId, "artMeshId");
        final ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null && !sourceBatchActive()) {
            final List<ObjectRef> refs = artMeshes(identity, source, model);
            return Optional.ofNullable(scope.artMeshRefById(refs).get(artMeshId));
        }
        for (ObjectRef ref : artMeshes(identity, source, model)) {
            if (ref.id().equals(artMeshId)) {
                return Optional.of(ref);
            }
        }
        return Optional.empty();
    }

    @Override
    public boolean containsArtMeshSource(
            final String identity, final Object modelSource, final Object model, final Object artMeshSource) {
        if (artMeshSource == null) {
            return false;
        }
        final ReadSnapshotState scope = activeReadSnapshot(identity, modelSource, model);
        if (scope != null && !sourceBatchActive()) {
            final List<ObjectRef> refs = artMeshes(identity, modelSource, model);
            return scope.artMeshRefBySource(refs).containsKey(artMeshSource);
        }
        for (ObjectRef ref : artMeshes(identity, modelSource, model)) {
            if (ref.source() == artMeshSource) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean containsDeformerSource(
            final String identity, final Object modelSource, final Object model, final Object deformerSource) {
        if (deformerSource == null) {
            return false;
        }
        final ReadSnapshotState scope = activeReadSnapshot(identity, modelSource, model);
        if (scope != null) {
            final List<DeformerRef> refs = deformerRefs(identity, modelSource, model);
            return scope.deformerRefBySource(refs).containsKey(deformerSource);
        }
        for (DeformerRef ref : deformerRefs(identity, modelSource, model)) {
            if (ref.source() == deformerSource) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean containsPartSource(
            final String identity, final Object modelSource, final Object model, final Object partSource) {
        if (partSource == null) {
            return false;
        }
        final ReadSnapshotState scope = activeReadSnapshot(identity, modelSource, model);
        if (scope != null) {
            currentGuard.requireCurrent(identity, model);
            return scope.partRefBySource(() -> enumeratePartSources(modelSource))
                    .containsKey(partSource);
        }
        return containsPartSourceUnscoped(modelSource, partSource);
    }

    private List<NamedSource> enumeratePartSources(final Object modelSource) {
        final Object raw = handles().modelSourceParts().invoke(modelSource);
        if (!(raw instanceof List<?> parts)) {
            throw unavailable("Editor Part source collection is unavailable.");
        }
        final ArrayList<NamedSource> values = new ArrayList<>(parts.size());
        for (Object partSource : parts) {
            if (!handles().partSourceClass().isInstance(partSource)) {
                continue;
            }
            values.add(new NamedSource(partId(partSource).value(), partSource));
        }
        return List.copyOf(values);
    }

    /**
     * Performs glue refs on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @return glue refs result
     */
    public List<GlueRef> glueRefs(final String identity, final Object source, final Object model) {
        final ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null && scope.glueRefs != null) {
            currentGuard.requireCurrent(identity, model);
            return scope.glueRefs;
        }
        final List<?> sources = glueSnapshot(identity, source, model).sources();
        final ArrayList<GlueRef> values = new ArrayList<>(sources.size());
        final java.util.HashSet<String> ids = new java.util.HashSet<>();
        for (Object glueSource : sources) {
            final String id = objectId(glueSource);
            if (!ids.add(id)) throw unavailable("Editor Glue identifiers are not unique.");
            values.add(new GlueRef(id, glueSource));
        }
        final List<GlueRef> projected = List.copyOf(values);
        if (scope != null) {
            scope.glueRefs = projected;
        }
        return projected;
    }

    /** Scoped read snapshot handle on the active editor adapter. */
    public interface ReadSnapshotScope extends dev.turboism.sdk.cubism.model.CubismModel.ReadScope {
        @Override
        void close();
    }

    record BatchMeshes(ArtMeshSnapshot snapshot, List<ObjectRef> objects) {}

    /** Object kind handled by the active editor adapter. */
    public enum Kind {
        /** Internal adapter constant for art mesh. */
        ART_MESH("ArtMesh"),
        /** Internal adapter constant for warp. */
        WARP("Warp Deformer"),
        /** Internal adapter constant for rotation. */
        ROTATION("Rotation Deformer");
        final String label;

        Kind(final String label) {
            this.label = label;
        }
    }

    /**
     * Reference to an editor object source and live instance.
     *
     * @param id id
     * @param source source
     * @param instance instance
     */
    public record ObjectRef(String id, Object source, Object instance) {}

    /**
     * Reference to an editor deformer source, live instance, and kind.
     *
     * @param id id
     * @param source source
     * @param instance instance
     * @param kind kind
     */
    public record DeformerRef(String id, Object source, Object instance, Kind kind) {}

    /**
     * Reference to an editor glue source.
     *
     * @param id id
     * @param source source
     */
    public record GlueRef(String id, Object source) {}

    /**
     * Reference to an editor ArtPath source.
     *
     * @param id id
     * @param source source
     */
    public record ArtPathRef(String id, Object source) {}

    final class ExplicitScope implements ReadSnapshotScope {
        final ExplicitScope parent;
        final ReadSnapshotState state = new ReadSnapshotState();
        long observedWriteSequence;
        boolean closed;

        ExplicitScope(final ExplicitScope parent, final long observedWriteSequence) {
            this.parent = parent;
            this.observedWriteSequence = observedWriteSequence;
        }

        void clear(final long sequence) {
            state.clear();
            observedWriteSequence = sequence;
        }

        @Override
        public void close() {
            if (closed) {
                return;
            }
            closed = true;
            state.clear();
            if (parent == null) {
                explicitScope.remove();
            } else {
                explicitScope.set(parent);
            }
        }
    }

    /**
     * Named native source pair on the active editor adapter.
     *
     * @param id id
     * @param source source
     */
    public record NamedSource(String id, Object source) {}

    /** Cached snapshot state for a read scope on the active editor adapter. */
    public static final class ReadSnapshotState {
        String boundIdentity;
        Object boundModelSource;
        Object boundModel;

        ArtMeshSnapshot artMeshSnapshot;
        List<ObjectRef> artMeshes;
        IdentityHashMap<Object, Integer> artMeshIndexBySource;
        IdentityHashMap<Object, ObjectRef> artMeshRefBySource;
        Map<String, ObjectRef> artMeshRefById;
        Map<String, ArtMeshId> artMeshIdsByGuid;
        IdentityHashMap<Object, ArtMeshId> artMeshIdsByGuidObject;
        Map<String, Object> artMeshSourceById;

        DeformerSnapshot deformerSnapshot;
        List<DeformerRef> deformerRefs;
        Map<String, DeformerRef> deformerRefById;
        IdentityHashMap<Object, DeformerRef> deformerRefBySource;
        IdentityHashMap<Object, Integer> deformerIndexBySource;
        Map<String, Object> warpDeformerSourceById;
        Map<String, Object> rotationDeformerSourceById;

        GlueSnapshot glueSnapshot;
        List<GlueRef> glueRefs;
        Map<String, Object> glueSourceById;

        ArtPathSnapshot artPathSnapshot;
        List<ArtPathRef> artPathRefs;
        Map<String, Object> artPathSourceById;

        List<NamedSource> partSources;
        Map<String, Object> partSourceById;
        IdentityHashMap<Object, NamedSource> partRefBySource;
        final Map<Object, Object> customCache = new HashMap<>();

        List<NamedSource> aliasSources;
        Map<String, Object> aliasSourceById;
        List<EditorAliasAccess.AliasBinding> aliasBindings;
        IdentityHashMap<Object, EditorAliasAccess.AliasBinding> aliasBindingBySource;
        Map<AliasId, EditorAliasAccess.AliasBinding> aliasBindingById;

        Map<ParameterId, List<ParameterBinding>> parameterBindingsByParameterId;

        ReadSnapshotState forBinding(final String identity, final Object modelSource, final Object model) {
            if (boundIdentity == null && boundModelSource == null && boundModel == null) {
                boundIdentity = identity;
                boundModelSource = modelSource;
                boundModel = model;
                return this;
            }
            if (Objects.equals(boundIdentity, identity) && boundModelSource == modelSource && boundModel == model) {
                return this;
            }
            return null;
        }

        IdentityHashMap<Object, Integer> artMeshIndexBySource(final List<ObjectRef> meshes) {
            if (artMeshIndexBySource == null) {
                final IdentityHashMap<Object, Integer> map = new IdentityHashMap<>(meshes.size());
                for (int index = 0; index < meshes.size(); index++) {
                    map.put(meshes.get(index).source(), index);
                }
                artMeshIndexBySource = map;
            }
            return artMeshIndexBySource;
        }

        IdentityHashMap<Object, ObjectRef> artMeshRefBySource(final List<ObjectRef> meshes) {
            if (artMeshRefBySource == null) {
                final IdentityHashMap<Object, ObjectRef> map = new IdentityHashMap<>(meshes.size());
                for (ObjectRef mesh : meshes) {
                    map.put(mesh.source(), mesh);
                }
                artMeshRefBySource = map;
            }
            return artMeshRefBySource;
        }

        Map<String, ObjectRef> artMeshRefById(final List<ObjectRef> meshes) {
            if (artMeshRefById == null) {
                final HashMap<String, ObjectRef> map = new HashMap<>(Math.max(16, (int) (meshes.size() / 0.75F) + 1));
                for (ObjectRef mesh : meshes) {
                    map.putIfAbsent(mesh.id(), mesh);
                }
                artMeshRefById = map;
            }
            return artMeshRefById;
        }

        IdentityHashMap<Object, DeformerRef> deformerRefBySource(final List<DeformerRef> refs) {
            if (deformerRefBySource == null) {
                final IdentityHashMap<Object, DeformerRef> map = new IdentityHashMap<>(refs.size());
                for (DeformerRef ref : refs) {
                    map.put(ref.source(), ref);
                }
                deformerRefBySource = map;
            }
            return deformerRefBySource;
        }

        Map<String, DeformerRef> deformerRefById(final List<DeformerRef> refs) {
            if (deformerRefById == null) {
                final HashMap<String, DeformerRef> map = new HashMap<>(Math.max(16, (int) (refs.size() / 0.75F) + 1));
                for (DeformerRef ref : refs) {
                    map.putIfAbsent(ref.id(), ref);
                }
                deformerRefById = map;
            }
            return deformerRefById;
        }

        IdentityHashMap<Object, Integer> deformerIndexBySource(final List<DeformerRef> refs) {
            if (deformerIndexBySource == null) {
                final IdentityHashMap<Object, Integer> map = new IdentityHashMap<>(refs.size());
                for (int index = 0; index < refs.size(); index++) {
                    map.put(refs.get(index).source(), index);
                }
                deformerIndexBySource = map;
            }
            return deformerIndexBySource;
        }

        Map<String, Object> artMeshSourceById(final java.util.function.Supplier<List<ObjectRef>> supplier) {
            if (artMeshSourceById == null) {
                final List<ObjectRef> meshes = supplier.get();
                final HashMap<String, Object> map = new HashMap<>(Math.max(16, (int) (meshes.size() / 0.75F) + 1));
                for (ObjectRef mesh : meshes) {
                    map.putIfAbsent(mesh.id(), mesh.source());
                }
                artMeshSourceById = map;
            }
            return artMeshSourceById;
        }

        Map<String, Object> artPathSourceById(final java.util.function.Supplier<List<ArtPathRef>> supplier) {
            if (artPathSourceById == null) {
                final List<ArtPathRef> paths = supplier.get();
                final HashMap<String, Object> map = new HashMap<>(Math.max(16, (int) (paths.size() / 0.75F) + 1));
                for (ArtPathRef path : paths) {
                    map.putIfAbsent(path.id(), path.source());
                }
                artPathSourceById = map;
            }
            return artPathSourceById;
        }

        Map<String, Object> deformerSourceById(
                final Kind kind, final java.util.function.Supplier<List<DeformerRef>> supplier) {
            if (warpDeformerSourceById == null || rotationDeformerSourceById == null) {
                final List<DeformerRef> refs = supplier.get();
                final HashMap<String, Object> warps = new HashMap<>();
                final HashMap<String, Object> rotations = new HashMap<>();
                for (DeformerRef ref : refs) {
                    if (ref.kind() == Kind.WARP) {
                        warps.putIfAbsent(ref.id(), ref.source());
                    } else if (ref.kind() == Kind.ROTATION) {
                        rotations.putIfAbsent(ref.id(), ref.source());
                    }
                }
                warpDeformerSourceById = warps;
                rotationDeformerSourceById = rotations;
            }
            return kind == Kind.WARP ? warpDeformerSourceById : rotationDeformerSourceById;
        }

        Map<String, Object> glueSourceById(final java.util.function.Supplier<List<GlueRef>> supplier) {
            if (glueSourceById == null) {
                final List<GlueRef> glues = supplier.get();
                final HashMap<String, Object> map = new HashMap<>(Math.max(16, (int) (glues.size() / 0.75F) + 1));
                for (GlueRef glue : glues) {
                    map.putIfAbsent(glue.id(), glue.source());
                }
                glueSourceById = map;
            }
            return glueSourceById;
        }

        List<NamedSource> partSources(final java.util.function.Supplier<List<NamedSource>> supplier) {
            if (partSources == null) {
                partSources = supplier.get();
            }
            return partSources;
        }

        Map<String, Object> partSourceById(final java.util.function.Supplier<List<NamedSource>> supplier) {
            if (partSourceById == null) {
                final List<NamedSource> parts = partSources(supplier);
                final HashMap<String, Object> map = new HashMap<>(Math.max(16, (int) (parts.size() / 0.75F) + 1));
                for (NamedSource part : parts) {
                    map.putIfAbsent(part.id(), part.source());
                }
                partSourceById = map;
            }
            return partSourceById;
        }

        IdentityHashMap<Object, NamedSource> partRefBySource(
                final java.util.function.Supplier<List<NamedSource>> supplier) {
            if (partRefBySource == null) {
                final List<NamedSource> parts = partSources(supplier);
                final IdentityHashMap<Object, NamedSource> map = new IdentityHashMap<>(Math.max(16, parts.size()));
                for (NamedSource part : parts) {
                    map.putIfAbsent(part.source(), part);
                }
                partRefBySource = map;
            }
            return partRefBySource;
        }

        List<NamedSource> aliasSources(final java.util.function.Supplier<List<NamedSource>> supplier) {
            if (aliasSources == null) {
                aliasSources = supplier.get();
            }
            return aliasSources;
        }

        Map<String, Object> aliasSourceById(final java.util.function.Supplier<List<NamedSource>> supplier) {
            if (aliasSourceById == null) {
                final List<NamedSource> aliases = aliasSources(supplier);
                final HashMap<String, Object> map = new HashMap<>(Math.max(16, (int) (aliases.size() / 0.75F) + 1));
                for (NamedSource alias : aliases) {
                    map.putIfAbsent(alias.id(), alias.source());
                }
                aliasSourceById = map;
            }
            return aliasSourceById;
        }

        IdentityHashMap<Object, ArtMeshId> artMeshIdsByGuidObject(
                final java.util.function.Supplier<IdentityHashMap<Object, ArtMeshId>> supplier) {
            if (artMeshIdsByGuidObject == null) {
                artMeshIdsByGuidObject = supplier.get();
            }
            return artMeshIdsByGuidObject;
        }

        /**
         * Performs cached on the active editor adapter.
         *
         * @param <T> cached value type
         * @return cached result
         * @param key key
         * @param supplier supplier
         */
        // Cache entries are keyed per caller-owned type token, so the cast back to T is safe.
        @SuppressWarnings("unchecked")
        public <T> T cached(final Object key, final java.util.function.Supplier<T> supplier) {
            T value = (T) customCache.get(key);
            if (value == null) {
                value = supplier.get();
                customCache.put(key, value);
            }
            return value;
        }

        List<EditorAliasAccess.AliasBinding> aliasBindings(
                final java.util.function.Supplier<List<EditorAliasAccess.AliasBinding>> supplier) {
            if (aliasBindings == null) {
                aliasBindings = supplier.get();
            }
            return aliasBindings;
        }

        IdentityHashMap<Object, EditorAliasAccess.AliasBinding> aliasBindingBySource(
                final java.util.function.Supplier<List<EditorAliasAccess.AliasBinding>> supplier) {
            if (aliasBindingBySource == null) {
                final List<EditorAliasAccess.AliasBinding> bindings = aliasBindings(supplier);
                final IdentityHashMap<Object, EditorAliasAccess.AliasBinding> map =
                        new IdentityHashMap<>(Math.max(16, bindings.size()));
                for (EditorAliasAccess.AliasBinding binding : bindings) {
                    map.putIfAbsent(binding.source(), binding);
                }
                aliasBindingBySource = map;
            }
            return aliasBindingBySource;
        }

        Map<AliasId, EditorAliasAccess.AliasBinding> aliasBindingById(
                final java.util.function.Supplier<List<EditorAliasAccess.AliasBinding>> supplier) {
            if (aliasBindingById == null) {
                final List<EditorAliasAccess.AliasBinding> bindings = aliasBindings(supplier);
                final HashMap<AliasId, EditorAliasAccess.AliasBinding> map =
                        new HashMap<>(Math.max(16, (int) (bindings.size() / 0.75F) + 1));
                for (EditorAliasAccess.AliasBinding binding : bindings) {
                    map.putIfAbsent(binding.id(), binding);
                }
                aliasBindingById = map;
            }
            return aliasBindingById;
        }

        Map<ParameterId, List<ParameterBinding>> parameterBindingsByParameterId() {
            return parameterBindingsByParameterId;
        }

        void setParameterBindingsByParameterId(final Map<ParameterId, List<ParameterBinding>> index) {
            this.parameterBindingsByParameterId = index;
        }

        void clear() {
            boundIdentity = null;
            boundModelSource = null;
            boundModel = null;
            artMeshSnapshot = null;
            artMeshes = null;
            artMeshIndexBySource = null;
            artMeshRefBySource = null;
            artMeshRefById = null;
            artMeshIdsByGuid = null;
            artMeshIdsByGuidObject = null;
            artMeshSourceById = null;
            deformerSnapshot = null;
            deformerRefs = null;
            deformerRefById = null;
            deformerRefBySource = null;
            deformerIndexBySource = null;
            warpDeformerSourceById = null;
            rotationDeformerSourceById = null;
            glueSnapshot = null;
            glueRefs = null;
            glueSourceById = null;
            artPathSnapshot = null;
            artPathRefs = null;
            artPathSourceById = null;
            partSources = null;
            partSourceById = null;
            partRefBySource = null;
            customCache.clear();
            aliasSources = null;
            aliasSourceById = null;
            aliasBindings = null;
            aliasBindingBySource = null;
            aliasBindingById = null;
            parameterBindingsByParameterId = null;
        }
    }
}
