package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorArtPathAuthoringSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathBrushCatalogSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathDefaultBrushSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathLineInfoPickSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathSelectorContract;
import dev.turboism.mapping.verification.selector.EditorClipMaskReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.ArtPathBrushPreset;
import dev.turboism.sdk.cubism.model.ArtPathDefaultBrushSetting;
import dev.turboism.sdk.cubism.model.ArtPathLineAlignment;
import dev.turboism.sdk.cubism.model.ArtPathLineInfoPickParam;
import dev.turboism.sdk.cubism.model.ArtPathLineInfoPickResult;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.TexturePixels;
import dev.turboism.sdk.cubism.model.WarpGrid;
import dev.turboism.ui.host.HostReadEpoch;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;

/** Exact-version Editor read projection for ArtMesh, Deformer, and Glue object state. */
final class EditorObjectReadCore {
    private static final String UV_SOURCE = "cubism.editor-model.art-mesh-source.uvs";
    private static final String UV_LABEL = "Editor ArtMesh UVs";
    private static final String ALIAS_RED = "cubism.editor-model.float-color.red";
    private static final String ALIAS_GREEN = "cubism.editor-model.float-color.green";
    private static final String ALIAS_BLUE = "cubism.editor-model.float-color.blue";
    private static final String ALIAS_ALPHA = "cubism.editor-model.float-color.alpha";
    private static final String RED = "red";
    private static final String GREEN = "green";
    private static final String BLUE = "blue";
    private static final String ALPHA = "alpha";

    Color readColor(Object hostColor) {
        return new Color(
                number(resolver.invoke(ALIAS_RED, hostColor), RED),
                number(resolver.invoke(ALIAS_GREEN, hostColor), GREEN),
                number(resolver.invoke(ALIAS_BLUE, hostColor), BLUE),
                number(resolver.invoke(ALIAS_ALPHA, hostColor), ALPHA));
    }

    private static final String DIAGNOSTIC_COMPONENT = "EditorTexturePixels";
    private static final String ART_MESH_TEXTURE_INPUT_EXTENSION_ALIAS =
            "cubism.editor-model.art-mesh-source.texture-input-extension";
    private static final String CURRENT_TEXTURE_INPUT_ALIAS =
            "cubism.editor-model.texture-input-extension.current-texture-input-data";
    private static final String TEXTURE_INPUT_CACHED_IMAGE_ALIAS = "cubism.editor-model.texture-input.cached-image";
    private static final String CACHED_IMAGE_PARAM_COMPANION_ALIAS = "cubism.editor-model.cached-image-param.companion";
    private static final String CACHED_IMAGE_PARAM_DEFAULT_ALIAS = "cubism.editor-model.cached-image-param.default";
    private static final String CACHED_IMAGE_SIZE_ALIAS = "cubism.editor-model.cached-image.size";
    private static final String CACHED_IMAGE_RESOURCE_ALIAS = "cubism.editor-model.cached-image.resource";
    private static final String CACHED_IMAGE_RAW_TO_CACHED_ALIAS = "cubism.editor-model.cached-image.raw01-to-cached01";
    private static final String C_SIZE_WIDTH_ALIAS = "cubism.editor-model.csize.width";
    private static final String C_SIZE_HEIGHT_ALIAS = "cubism.editor-model.csize.height";
    private static final String IMAGE_RESOURCE_IMAGE_ALIAS = "cubism.editor-model.image-resource.image";
    private static final String C_AFFINE_MATRIX_ALIAS = "cubism.editor-model.caffine.matrix";
    private static final String WRITABLE_IMAGE_WIDTH_ALIAS = "cubism.editor-model.writable-image.width";
    private static final String WRITABLE_IMAGE_HEIGHT_ALIAS = "cubism.editor-model.writable-image.height";
    private static final String WRITABLE_IMAGE_INT_BUFFER_ALIAS = "cubism.editor-model.writable-image.int-buffer";
    private static final String WRITABLE_IMAGE_BUFFERED_ALIAS = "cubism.editor-model.writable-image.jbuffered";

    /** Affine components the host's {@code CAffine.getMatrix()} returns, in x/y interleaved order. */
    private static final int AFFINE_COMPONENT_COUNT = 6;

    /** Smallest determinant an invertible raw-01 to cached-01 transform can have. */
    private static final double MINIMUM_INVERTIBLE_DETERMINANT = 1.0e-12;

    private final VerifiedMemberResolver resolver;
    private final EditorObjectReadAccess.CurrentGuard currentGuard;
    private final dev.turboism.adapter.cubism.core.CoreEvaluatedJoin evaluatedJoin;
    private final java.util.function.Function<String, Boolean> lazyPublish;
    private final EditorAuthoringTransactionCoordinator coordinator;
    private final ThreadLocal<ExplicitScope> explicitScope = new ThreadLocal<>();

    /** Thread-confined read-snapshot scope handle closed with try-with-resources. */
    interface ReadSnapshotScope extends dev.turboism.sdk.cubism.model.CubismModel.ReadScope {
        @Override
        void close();
    }

    EditorObjectReadCore(
            final VerifiedMemberResolver resolver,
            final EditorObjectReadAccess.CurrentGuard currentGuard,
            final dev.turboism.adapter.cubism.core.CoreEvaluatedJoin evaluatedJoin) {
        this(resolver, currentGuard, evaluatedJoin, null);
    }

    EditorObjectReadCore(
            final VerifiedMemberResolver resolver,
            final EditorObjectReadAccess.CurrentGuard currentGuard,
            final dev.turboism.adapter.cubism.core.CoreEvaluatedJoin evaluatedJoin,
            final java.util.function.Function<String, Boolean> lazyPublish) {
        this(resolver, currentGuard, evaluatedJoin, lazyPublish, null);
    }

    EditorObjectReadCore(
            final VerifiedMemberResolver resolver,
            final EditorObjectReadAccess.CurrentGuard currentGuard,
            final dev.turboism.adapter.cubism.core.CoreEvaluatedJoin evaluatedJoin,
            final java.util.function.Function<String, Boolean> lazyPublish,
            final EditorAuthoringTransactionCoordinator coordinator) {
        this.coordinator = coordinator;
        this.resolver = resolver;
        this.currentGuard = currentGuard;
        this.evaluatedJoin = evaluatedJoin;
        this.lazyPublish = lazyPublish;
    }

    /**
     * Opens a thread-confined read-snapshot scope for synchronous read projections on the calling
     * thread. Nested scopes stack and close independently; any write invalidates cached snapshots
     * immediately.
     */
    ReadSnapshotScope openReadSnapshotScope() {
        final ExplicitScope parent = explicitScope.get();
        final ExplicitScope frame = new ExplicitScope(parent, HostReadEpoch.writeSequence());
        explicitScope.set(frame);
        return frame;
    }

    /**
     * Clears any active read-snapshot state on the calling thread and notifies {@link HostReadEpoch}
     * that model state is mutating.
     */
    void invalidateReadSnapshot() {
        HostReadEpoch.noteHostWrite();
        for (ExplicitScope frame = explicitScope.get(); frame != null; frame = frame.parent) {
            frame.clear(HostReadEpoch.writeSequence());
        }
    }

    ReadSnapshotState activeReadSnapshot(final String identity, final Object modelSource, final Object model) {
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

    void requireCurrent(final String identity, final Object model) {
        currentGuard.requireCurrent(identity, model);
    }

    boolean sourceBatchActive() {
        return coordinator != null && coordinator.sourceBatchActive();
    }

    void requireAuthorized() {
        if (!resolver.authorizesFeature(
                EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                EditorObjectReadSelectorContract.CAPABILITY_ID,
                EditorObjectReadSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor ArtMesh and Deformer reads require exact verified host evidence.");
        }
    }

    void requireClipMaskReadAuthorized() {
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

    void requireArtPathReadAuthorized() {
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
    Optional<TexturePixels> texturePixels(final Object source) {
        return texturePixels(source, false);
    }

    Optional<TexturePixels> textureThumbnail(final Object source) {
        return texturePixels(source, true);
    }

    private Optional<TexturePixels> texturePixels(final Object source, boolean thumbnail) {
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

    private Optional<TexturePixels> readTexturePixels(final Object source, boolean thumbnail) {
        final Object extension = resolver.invoke(ART_MESH_TEXTURE_INPUT_EXTENSION_ALIAS, source);
        if (extension == null) {
            diagnose("the ArtMesh carries no texture-input extension");
            return Optional.empty();
        }
        final Object input = resolver.invoke(CURRENT_TEXTURE_INPUT_ALIAS, extension);
        if (input == null) {
            diagnose("the texture-input extension carries no current input");
            return Optional.empty();
        }
        // The host declares the default parameter on the Kotlin companion object, so it is an instance call.
        final Object parameter = resolver.invoke(
                CACHED_IMAGE_PARAM_DEFAULT_ALIAS, resolver.readStaticField(CACHED_IMAGE_PARAM_COMPANION_ALIAS));
        final Object cached = resolver.invoke(TEXTURE_INPUT_CACHED_IMAGE_ALIAS, input, parameter);
        if (cached == null) {
            diagnose("the texture input exposes no cached image");
            return Optional.empty();
        }
        final Object size = resolver.invoke(CACHED_IMAGE_SIZE_ALIAS, cached);
        final int rawWidth = integer(resolver.invoke(C_SIZE_WIDTH_ALIAS, size), "texture raw width");
        final int rawHeight = integer(resolver.invoke(C_SIZE_HEIGHT_ALIAS, size), "texture raw height");
        final Object resource = resolver.invoke(CACHED_IMAGE_RESOURCE_ALIAS, cached);
        if (resource == null) {
            diagnose("the cached image holds no image resource");
            return Optional.empty();
        }
        final Object image = resolver.invoke(IMAGE_RESOURCE_IMAGE_ALIAS, resource);
        if (image == null) {
            diagnose("the image resource holds no writable image");
            return Optional.empty();
        }
        final int width = integer(resolver.invoke(WRITABLE_IMAGE_WIDTH_ALIAS, image), "texture pixel width");
        final int height = integer(resolver.invoke(WRITABLE_IMAGE_HEIGHT_ALIAS, image), "texture pixel height");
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
            var uvs = floats(resolver.invoke(UV_SOURCE, source), UV_LABEL);
            var buffer = resolver.invoke(WRITABLE_IMAGE_INT_BUFFER_ALIAS, image);
            if (buffer instanceof int[] pixels && pixels.length >= width * height)
                return TextureThumbnail.sample(width, height, uvs, uvToPixel, (x, y) -> pixels[y * width + x]);
            if (resolver.invoke(WRITABLE_IMAGE_BUFFERED_ALIAS, image) instanceof java.awt.image.BufferedImage surface)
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

    /** Maximum pixels for a single native texture or atlas raster (16384 x 16384). */
    static final long MAX_TEXTURE_PIXELS = 16384L * 16384L;

    /**
     * Checks the raster against the native texture pixel limit so a pathological texture cannot
     * exhaust the heap before the copy starts while still admitting up to 16384x16384 atlases.
     */
    private static boolean withinPixelBudget(final int width, final int height) {
        return width >= 1 && height >= 1 && (long) width * (long) height <= MAX_TEXTURE_PIXELS;
    }

    /** Reads ARGB pixels from a native CImageResource using verified writable-image selectors. */
    static Optional<TexturePixels> readImageResourcePixels(
            final VerifiedMemberResolver resolver, final Object resource) {
        if (resource == null) {
            return Optional.empty();
        }
        final Object image = resolver.invoke(IMAGE_RESOURCE_IMAGE_ALIAS, resource);
        if (image == null) {
            return Optional.empty();
        }
        final int width = integer(resolver.invoke(WRITABLE_IMAGE_WIDTH_ALIAS, image), "texture pixel width");
        final int height = integer(resolver.invoke(WRITABLE_IMAGE_HEIGHT_ALIAS, image), "texture pixel height");
        if (!withinPixelBudget(width, height)) {
            return Optional.empty();
        }
        final int[] argb = readArgbRaster(resolver, image, width, height);
        if (argb == null) {
            return Optional.empty();
        }
        return Optional.of(new TexturePixels(width, height, argb));
    }

    /** Resolves the host's default CachedImageParam instance for read-only cache queries. */
    static Object defaultCachedImageParam(final VerifiedMemberResolver resolver) {
        return resolver.invoke(
                CACHED_IMAGE_PARAM_DEFAULT_ALIAS, resolver.readStaticField(CACHED_IMAGE_PARAM_COMPANION_ALIAS));
    }

    /** Extracts the CImageResource from a CCachedImage using verified selectors. */
    static Object cachedImageResource(final VerifiedMemberResolver resolver, final Object cached) {
        return cached == null ? null : resolver.invoke(CACHED_IMAGE_RESOURCE_ALIAS, cached);
    }

    /**
     * Copies the host raster into a Turboism-owned array. The int buffer is the fast path; the AWT
     * image is the fallback for cached images that only expose a buffered surface.
     */
    private int[] argbRaster(final Object image, final int width, final int height) {
        return readArgbRaster(resolver, image, width, height);
    }

    private static int[] readArgbRaster(
            final VerifiedMemberResolver resolver, final Object image, final int width, final int height) {
        final Object buffer = resolver.invoke(WRITABLE_IMAGE_INT_BUFFER_ALIAS, image);
        if (buffer instanceof int[] raster && (long) raster.length >= (long) width * height) {
            return java.util.Arrays.copyOf(raster, width * height);
        }
        final Object buffered = resolver.invoke(WRITABLE_IMAGE_BUFFERED_ALIAS, image);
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
    private double[] uvToPixelAffine(final Object cached, final int rawWidth, final int rawHeight) {
        try {
            final Object affine = resolver.invoke(CACHED_IMAGE_RAW_TO_CACHED_ALIAS, cached);
            if (affine == null) return null;
            final Object matrix = resolver.invoke(C_AFFINE_MATRIX_ALIAS, affine);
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
    private static void diagnose(final String message) {
        RuntimeDiagnostics.debug(DIAGNOSTIC_COMPONENT, message);
    }

    List<ObjectRef> artMeshes(final String identity, final Object source, final Object model) {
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

    private record BatchMeshes(ArtMeshSnapshot snapshot, List<ObjectRef> objects) {}

    private BatchMeshes batchMeshes(String identity, Object source, Object model) {
        currentGuard.requireCurrent(identity, model);
        return coordinator.sourceBatchMeshIndex(source, BatchMeshes.class, () -> {
            final var snapshot = artMeshSnapshot(identity, source, model);
            return new BatchMeshes(snapshot, projectMeshes(snapshot));
        });
    }

    private List<ObjectRef> projectMeshes(ArtMeshSnapshot snapshot) {
        final ArrayList<ObjectRef> values = new ArrayList<>(snapshot.sources().size());
        final java.util.HashSet<String> ids = new java.util.HashSet<>();
        for (Object objectSource : snapshot.sources()) {
            final String id = objectId(objectSource);
            if (!ids.add(id)) throw unavailable("Editor ArtMesh identifiers are not unique.");
            values.add(new ObjectRef(id, objectSource, snapshot.instance(objectSource)));
        }
        return List.copyOf(values);
    }

    List<DeformerRef> deformerRefs(final String identity, final Object source, final Object model) {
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

    List<GlueRef> glueRefs(final String identity, final Object source, final Object model) {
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

    List<ArtPathRef> artPathRefs(final String identity, final Object source, final Object model) {
        final ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null && scope.artPathRefs != null) {
            currentGuard.requireCurrent(identity, model);
            return scope.artPathRefs;
        }
        final List<?> sources = artPathSnapshot(identity, source, model).sources();
        final ArrayList<ArtPathRef> values = new ArrayList<>(sources.size());
        final java.util.HashSet<String> ids = new java.util.HashSet<>();
        for (Object artPathSource : sources) {
            final String id = objectId(artPathSource);
            if (!ids.add(id)) throw unavailable("Editor ArtPath identifiers are not unique.");
            values.add(new ArtPathRef(id, artPathSource));
        }
        final List<ArtPathRef> projected = List.copyOf(values);
        if (scope != null) {
            scope.artPathRefs = projected;
        }
        return projected;
    }

    ObjectRef currentArtMesh(
            final String identity, final Object modelSource, final Object model, final ObjectRef expected) {
        // Liveness needs the complete source/instance bijection, but not the IDs of
        // unrelated objects. Duplicate IDs on a different source cannot make this
        // handle ambiguous because matching is by source and instance identity. The
        // full artMeshes projection still enforces global ID uniqueness.
        final ArtMeshSnapshot snapshot = coordinator != null && coordinator.sourceBatchActive()
                ? batchMeshes(identity, modelSource, model).snapshot()
                : artMeshSnapshot(identity, modelSource, model);
        if (!snapshot.contains(expected.source()) || snapshot.instance(expected.source()) != expected.instance()) {
            throw stale("ArtMesh", expected.id());
        }
        if (!objectId(expected.source()).equals(expected.id())) throw stale("ArtMesh", expected.id());
        return expected;
    }

    DeformerRef currentDeformer(
            final String identity, final Object modelSource, final Object model, final DeformerRef expected) {
        // As above, validate every binding and kind while resolving only the requested
        // source's ID. The full deformerRefs projection retains global ID uniqueness.
        final DeformerSnapshot snapshot = deformerSnapshot(identity, modelSource, model);
        if (!snapshot.contains(expected.source())
                || snapshot.instance(expected.source()) != expected.instance()
                || snapshot.kind(expected.source()) != expected.kind()
                || !objectId(expected.source()).equals(expected.id())) {
            throw stale("Deformer", expected.id());
        }
        return expected;
    }

    Object replayDeformerSource(
            final String identity, final Object modelSource, final Object model, final DeformerRef expected) {
        // Native Undo/Redo may rebuild evaluated instances before listeners run.
        // Authoring membership belongs to the persistent source, not that instance.
        final Object source = deformerSourceById(identity, modelSource, model, new DeformerId(expected.id()));
        if (source != expected.source()) throw stale("Deformer", expected.id());
        return source;
    }

    GlueRef currentGlue(final String identity, final Object modelSource, final Object model, final GlueRef expected) {
        // Glue has no instance layer, so validate every source type (including duplicate
        // source identities) and resolve only the requested source's ID.
        final GlueSnapshot snapshot = glueSnapshot(identity, modelSource, model);
        if (!snapshot.contains(expected.source())
                || !objectId(expected.source()).equals(expected.id())) {
            throw stale("Glue", expected.id());
        }
        return expected;
    }

    ArtPathRef currentArtPath(
            final String identity, final Object modelSource, final Object model, final ArtPathRef expected) {
        final ArtPathSnapshot snapshot = artPathSnapshot(identity, modelSource, model);
        if (!snapshot.contains(expected.source())
                || !objectId(expected.source()).equals(expected.id())) {
            throw stale("ArtPath", expected.id());
        }
        return expected;
    }

    private ArtMeshSnapshot artMeshSnapshot(final String identity, final Object source, final Object model) {
        currentGuard.requireCurrent(identity, model);
        final ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null && scope.artMeshSnapshot != null) {
            return scope.artMeshSnapshot;
        }
        final List<?> sources = list(
                resolver.invoke("cubism.editor-model.model-source.all-art-meshes", source),
                "Editor ArtMesh source collection");
        final List<?> instances = list(
                resolver.invoke("cubism.editor-model.model.all-art-meshes", model),
                "Editor ArtMesh instance collection");
        // Snapshot-local identity membership avoids a source scan per instance. Do not
        // retain this index across native updates: source/instance bindings can change.
        final IdentityHashMap<Object, Boolean> sourceIdentities = new IdentityHashMap<>();
        for (Object objectSource : sources) sourceIdentities.put(objectSource, Boolean.TRUE);
        final IdentityHashMap<Object, Object> instancesBySource = new IdentityHashMap<>();
        for (Object instance : instances) {
            if (!resolver.isInstance("cubism.editor-model.art-mesh.class", instance)) {
                throw unavailable("Editor ArtMesh instance type is invalid.");
            }
            final Object objectSource = resolver.invoke("cubism.editor-model.art-mesh.source", instance);
            if (!sourceIdentities.containsKey(objectSource)
                    || !resolver.isInstance("cubism.editor-model.art-mesh-source.class", objectSource)
                    || instancesBySource.put(objectSource, instance) != null) {
                throw unavailable("Editor ArtMesh source/instance binding is invalid.");
            }
        }
        final IdentityHashMap<Object, Boolean> seenSources = new IdentityHashMap<>();
        for (Object objectSource : sources) {
            if (!resolver.isInstance("cubism.editor-model.art-mesh-source.class", objectSource)) {
                throw unavailable("Editor ArtMesh source type is invalid.");
            }
            if (!instancesBySource.containsKey(objectSource) || seenSources.put(objectSource, Boolean.TRUE) != null) {
                throw unavailable("Editor ArtMesh source has no active instance.");
            }
        }
        if (instancesBySource.size() != sources.size()) {
            throw unavailable("Editor ArtMesh instance has no source.");
        }
        final ArtMeshSnapshot snapshot = new ArtMeshSnapshot(sources, instancesBySource);
        if (scope != null) {
            scope.artMeshSnapshot = snapshot;
        }
        return snapshot;
    }

    private DeformerSnapshot deformerSnapshot(final String identity, final Object source, final Object model) {
        currentGuard.requireCurrent(identity, model);
        final ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null && scope.deformerSnapshot != null) {
            return scope.deformerSnapshot;
        }
        final List<?> sources = list(
                resolver.invoke("cubism.editor-model.model-source.all-deformers", source),
                "Editor Deformer source collection");
        final List<?> instances = list(
                resolver.invoke("cubism.editor-model.model.all-deformers", model),
                "Editor Deformer instance collection");
        // Match the ArtMesh projection: build a snapshot-local identity index rather
        // than scanning every source again for every deformer instance. No index survives
        // a native update, so source replacement and stale references still fail closed.
        final IdentityHashMap<Object, Boolean> sourceIdentities = new IdentityHashMap<>();
        for (Object objectSource : sources) sourceIdentities.put(objectSource, Boolean.TRUE);
        final IdentityHashMap<Object, Object> instancesBySource = new IdentityHashMap<>();
        for (Object instance : instances) {
            final Object objectSource = resolver.invoke("cubism.editor-model.deformer.source", instance);
            if (!sourceIdentities.containsKey(objectSource) || instancesBySource.put(objectSource, instance) != null) {
                throw unavailable("Editor Deformer source/instance binding is invalid.");
            }
        }
        final IdentityHashMap<Object, Kind> kindsBySource = new IdentityHashMap<>();
        final IdentityHashMap<Object, Boolean> seenSources = new IdentityHashMap<>();
        for (Object objectSource : sources) {
            final Object instance = instancesBySource.get(objectSource);
            if (instance == null || seenSources.put(objectSource, Boolean.TRUE) != null) {
                throw unavailable("Editor Deformer source has no active instance.");
            }
            kindsBySource.put(objectSource, deformerKind(instance, objectSource));
        }
        if (instancesBySource.size() != sources.size()) {
            throw unavailable("Editor Deformer instance has no source.");
        }
        final DeformerSnapshot snapshot = new DeformerSnapshot(sources, instancesBySource, kindsBySource);
        if (scope != null) {
            scope.deformerSnapshot = snapshot;
        }
        return snapshot;
    }

    private GlueSnapshot glueSnapshot(final String identity, final Object source, final Object model) {
        currentGuard.requireCurrent(identity, model);
        final ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null && scope.glueSnapshot != null) {
            return scope.glueSnapshot;
        }
        final List<?> sources = list(
                resolver.invoke("cubism.editor-model.model-source.all-glues", source), "Editor Glue source collection");
        final IdentityHashMap<Object, Boolean> seenSources = new IdentityHashMap<>();
        for (Object glueSource : sources) {
            if (!resolver.isInstance("cubism.editor-model.glue-source.class", glueSource)) {
                throw unavailable("Editor Glue source type is invalid.");
            }
            if (seenSources.put(glueSource, Boolean.TRUE) != null) {
                throw unavailable("Editor Glue identifiers are not unique.");
            }
        }
        final GlueSnapshot snapshot = new GlueSnapshot(sources, seenSources);
        if (scope != null) {
            scope.glueSnapshot = snapshot;
        }
        return snapshot;
    }

    private ArtPathSnapshot artPathSnapshot(final String identity, final Object source, final Object model) {
        currentGuard.requireCurrent(identity, model);
        final ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null && scope.artPathSnapshot != null) {
            return scope.artPathSnapshot;
        }
        final List<?> sources = list(
                resolver.invoke("cubism.editor-model.model-source.all-art-paths", source),
                "Editor ArtPath source collection");
        final IdentityHashMap<Object, Integer> indexBySource = new IdentityHashMap<>();
        for (int index = 0; index < sources.size(); index++) {
            final Object artPathSource = sources.get(index);
            if (!resolver.isInstance("cubism.editor-model.art-path-source.class", artPathSource)) {
                throw unavailable("Editor ArtPath source type is invalid.");
            }
            if (indexBySource.put(artPathSource, index) != null) {
                throw unavailable("Editor ArtPath identifiers are not unique.");
            }
        }
        final ArtPathSnapshot snapshot = new ArtPathSnapshot(sources, indexBySource);
        if (scope != null) {
            scope.artPathSnapshot = snapshot;
        }
        return snapshot;
    }

    int artPathIndex(final String identity, final Object modelSource, final Object model, final Object artPathSource) {
        final Integer index = artPathSnapshot(identity, modelSource, model).index(artPathSource);
        if (index != null) {
            return index;
        }
        throw unavailable("Editor ArtPath is outside the active model.");
    }

    Object artPathForm(final Object model, final Object artPathSource) {
        final Object idObject = resolver.invoke("cubism.editor-model.parameter-controllable-source.id", artPathSource);
        final Object instance = resolver.invoke("cubism.editor-model.model.get-object", model, idObject);
        Object form = null;
        if (instance != null) {
            if (!resolver.isInstance("cubism.editor-model.art-path.class", instance)) {
                throw unavailable("Editor ArtPath instance type is invalid.");
            }
            form = resolver.invoke("cubism.editor-model.art-path.current-keyform", instance);
        }
        if (form == null) {
            form = resolver.invoke("cubism.editor-model.art-path-source.default-key-form", artPathSource);
        }
        if (form == null || !resolver.isInstance("cubism.editor-model.art-path-form.class", form)) {
            throw unavailable("Editor ArtPath form is unavailable.");
        }
        return form;
    }

    Optional<String> artPathBrushGuid(final Object artPathSource) {
        final Object guid = resolver.invoke("cubism.editor-model.art-path-source.brush-guid", artPathSource);
        if (guid == null) return Optional.empty();
        final Object raw = resolver.invoke("cubism.editor-model.guid.value", guid);
        if (!(raw instanceof String value) || value.isBlank()) return Optional.empty();
        return Optional.of(value);
    }

    Optional<String> artPathCurveType(final Object artPathSource) {
        final Object algorithm = resolver.invoke("cubism.editor-model.art-path-source.line-algorithm", artPathSource);
        if (algorithm == null) return Optional.empty();
        final String name = algorithm instanceof Enum<?> enumValue ? enumValue.name() : algorithm.toString();
        return name == null || name.isBlank() ? Optional.empty() : Optional.of(name);
    }

    int artPathControlPointCount(final Object model, final Object artPathSource) {
        final Object form = artPathForm(model, artPathSource);
        final List<?> points = list(
                resolver.invoke("cubism.editor-model.art-path-form.positions", form), "Editor ArtPath control points");
        for (Object point : points) {
            if (!resolver.isInstance("cubism.editor-model.art-path-point.class", point)) {
                throw unavailable("Editor ArtPath control point type is invalid.");
            }
        }
        return points.size();
    }

    void requireArtPathAuthoringAuthorized() {
        requireArtPathReadAuthorized();
        if (!resolver.authorizesFeature(
                EditorArtPathAuthoringSelectorContract.ADAPTER_SLICE_ID,
                EditorArtPathAuthoringSelectorContract.CAPABILITY_ID,
                EditorArtPathAuthoringSelectorContract.REQUIRED_ALIASES)) {
            throw unavailable("Editor ArtPath authoring requires exact verified Cubism 5.0+ host evidence.");
        }
    }

    List<ArtPathPoint> artPathControlPoints(final Object model, final Object artPathSource) {
        requireArtPathAuthoringAuthorized();
        final Object form = artPathForm(model, artPathSource);
        final List<?> points = list(
                resolver.invoke("cubism.editor-model.art-path-form.positions", form), "Editor ArtPath control points");
        final ArrayList<ArtPathPoint> result = new ArrayList<>(points.size());
        for (Object point : points) {
            if (!resolver.isInstance("cubism.editor-model.art-path-point.class", point)) {
                throw unavailable("Editor ArtPath control point type is invalid.");
            }
            final Object rawPointId = resolver.invoke("cubism.editor-model.art-path-point.id", point);
            final Optional<String> pointId = (rawPointId instanceof String text && !text.isBlank())
                    ? Optional.of(text.trim())
                    : Optional.empty();
            final Object curvePos = resolver.invoke("cubism.editor-model.art-path-point.curve-position", point);
            final Object vec = resolver.invoke("cubism.editor-model.spline-curve-point.point", curvePos);
            final float x = number(resolver.invoke("cubism.editor-model.vector.x", vec), "ArtPath point x");
            final float y = number(resolver.invoke("cubism.editor-model.vector.y", vec), "ArtPath point y");
            final float width =
                    number(resolver.invoke("cubism.editor-model.art-path-point.width", point), "ArtPath point width");
            final float opacity = number(
                    resolver.invoke("cubism.editor-model.art-path-point.opacity", point), "ArtPath point opacity");
            final Object nativeColor = resolver.invoke("cubism.editor-model.art-path-point.color", point);
            final Color color = new Color(
                    number(resolver.invoke(ALIAS_RED, nativeColor), RED),
                    number(resolver.invoke(ALIAS_GREEN, nativeColor), GREEN),
                    number(resolver.invoke(ALIAS_BLUE, nativeColor), BLUE),
                    number(resolver.invoke(ALIAS_ALPHA, nativeColor), ALPHA));
            final boolean corner =
                    Boolean.TRUE.equals(resolver.invoke("cubism.editor-model.art-path-point.corner", point));
            result.add(new ArtPathPoint(pointId, new Point2(x, y), width, opacity, color, corner));
        }
        return List.copyOf(result);
    }

    void requireArtPathBrushCatalogAuthorized() {
        if (!EditorReviewedGeneration.admits(resolver)
                || !resolver.authorizesFeature(
                        EditorArtPathBrushCatalogSelectorContract.ADAPTER_SLICE_ID,
                        EditorArtPathBrushCatalogSelectorContract.CAPABILITY_ID,
                        EditorArtPathBrushCatalogSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor ArtPath brush catalog requires exact verified Cubism 5.0+ host evidence.");
        }
    }

    List<ArtPathBrushPreset> artPathBrushes(final Object modelSource) {
        requireArtPathBrushCatalogAuthorized();
        final Object setting =
                resolver.invoke("cubism.editor-model.model-source.art-path-brushes-setting", modelSource);
        if (setting == null) {
            return List.of();
        }
        if (!resolver.isInstance("cubism.editor-model.art-path-brush-setting.class", setting)) {
            throw unavailable("Editor ArtPath brush setting type is invalid.");
        }
        final Object rawBrushes = resolver.invoke("cubism.editor-model.art-path-brush-setting.brushes", setting);
        if (rawBrushes == null) {
            return List.of();
        }
        final List<?> brushes = list(rawBrushes, "Editor ArtPath brush catalog");
        final boolean detailsAuthorized = resolver.authorizesFeature(
                EditorArtPathBrushCatalogSelectorContract.ADAPTER_SLICE_ID,
                EditorArtPathBrushCatalogSelectorContract.CAPABILITY_ID,
                EditorArtPathBrushCatalogSelectorContract.DETAIL_READ_ALIASES);
        final var result = new ArrayList<ArtPathBrushPreset>(brushes.size());
        for (final Object brush : brushes) {
            result.add(readArtPathBrushPreset(brush, detailsAuthorized));
        }
        return List.copyOf(result);
    }

    ArtPathBrushPreset readArtPathBrushPreset(final Object brush, final boolean detailsAuthorized) {
        if (!resolver.isInstance("cubism.editor-model.art-path-brush.class", brush)) {
            throw unavailable("Editor ArtPath brush entry type is invalid.");
        }
        final Object guidObj = resolver.invoke("cubism.editor-model.art-path-brush.guid", brush);
        if (guidObj == null) {
            throw unavailable("Editor ArtPath brush GUID is missing.");
        }
        final String guid =
                string(resolver.invoke("cubism.editor-model.guid.value", guidObj), "Editor ArtPath brush GUID");
        final Object rawIdObj = resolver.invoke("cubism.editor-model.art-path-brush.id", brush);
        Optional<String> id = Optional.empty();
        if (rawIdObj != null) {
            final Object rawId = resolver.invoke("cubism.editor-model.id.value", rawIdObj);
            if (rawId instanceof String text && !text.isBlank()) {
                id = Optional.of(text.trim());
            }
        }
        final Object rawName = resolver.invoke("cubism.editor-model.art-path-brush.name", brush);
        final String name = (rawName instanceof String text && !text.isBlank()) ? text : id.orElse(guid);
        final Object rawCurveType = resolver.invoke("cubism.editor-model.art-path-brush.drawing-curve-type", brush);
        Optional<String> curveType = Optional.empty();
        if (rawCurveType != null) {
            final String curveName =
                    rawCurveType instanceof Enum<?> enumValue ? enumValue.name() : rawCurveType.toString();
            if (curveName != null && !curveName.isBlank()) {
                curveType = Optional.of(curveName);
            }
        }
        final float widthCoefficient = number(
                resolver.invoke("cubism.editor-model.art-path-brush.width-coefficient", brush),
                "Editor ArtPath brush width coefficient");
        if (!detailsAuthorized) {
            return new ArtPathBrushPreset(guid, name, id, curveType, widthCoefficient);
        }
        final Optional<ArtPathBrushPreset.TextureUvData> textureUvData = readBrushTextureUvData(brush);
        final Optional<ArtPathBrushPreset.FixWidthData> fixWidthData = readBrushFixWidthData(brush);
        final Optional<ArtPathBrushPreset.TextureInput> textureInput = readBrushTextureInput(brush);
        final Optional<ArtPathBrushPreset.SpriteData> spriteData = readBrushSpriteData(brush);
        return new ArtPathBrushPreset(
                guid, name, id, curveType, widthCoefficient, textureUvData, fixWidthData, textureInput, spriteData);
    }

    private Optional<ArtPathBrushPreset.TextureUvData> readBrushTextureUvData(final Object brush) {
        final Object uv = resolver.invoke("cubism.editor-model.art-path-brush.texture-uv-data", brush);
        if (uv == null) {
            return Optional.empty();
        }
        if (!resolver.isInstance("cubism.editor-model.art-path-texture-uv-data.class", uv)) {
            throw unavailable("Editor ArtPath brush TextureUvData type is invalid.");
        }
        return Optional.of(new ArtPathBrushPreset.TextureUvData(
                number(resolver.invoke("cubism.editor-model.art-path-texture-uv-data.up", uv), "TextureUvData.up"),
                number(
                        resolver.invoke("cubism.editor-model.art-path-texture-uv-data.up-inter", uv),
                        "TextureUvData.upInter"),
                number(
                        resolver.invoke("cubism.editor-model.art-path-texture-uv-data.center", uv),
                        "TextureUvData.center"),
                number(
                        resolver.invoke("cubism.editor-model.art-path-texture-uv-data.down-inter", uv),
                        "TextureUvData.downInter"),
                number(resolver.invoke("cubism.editor-model.art-path-texture-uv-data.down", uv), "TextureUvData.down"),
                number(
                        resolver.invoke("cubism.editor-model.art-path-texture-uv-data.in-start", uv),
                        "TextureUvData.inStart"),
                number(
                        resolver.invoke("cubism.editor-model.art-path-texture-uv-data.repeat-start", uv),
                        "TextureUvData.repeatStart"),
                number(
                        resolver.invoke("cubism.editor-model.art-path-texture-uv-data.repeat-end", uv),
                        "TextureUvData.repeatEnd"),
                number(
                        resolver.invoke("cubism.editor-model.art-path-texture-uv-data.out-end", uv),
                        "TextureUvData.outEnd")));
    }

    private Optional<ArtPathBrushPreset.FixWidthData> readBrushFixWidthData(final Object brush) {
        final Object fixWidth = resolver.invoke("cubism.editor-model.art-path-brush.fix-width-data", brush);
        if (fixWidth == null) {
            return Optional.empty();
        }
        if (!resolver.isInstance("cubism.editor-model.art-path-fix-width-data.class", fixWidth)) {
            throw unavailable("Editor ArtPath brush FixWidthData type is invalid.");
        }
        return Optional.of(new ArtPathBrushPreset.FixWidthData(
                number(
                        resolver.invoke("cubism.editor-model.art-path-fix-width-data.up-fixed-width", fixWidth),
                        "FixWidthData.upFixedWidth"),
                number(
                        resolver.invoke("cubism.editor-model.art-path-fix-width-data.down-fixed-width", fixWidth),
                        "FixWidthData.downFixedWidth")));
    }

    private Optional<ArtPathBrushPreset.TextureInput> readBrushTextureInput(final Object brush) {
        final Object currentInput = resolver.invoke("cubism.editor-model.art-path-brush.current-texture-input", brush);
        if (currentInput == null) {
            return Optional.empty();
        }
        if (resolver.isInstance("cubism.editor-model.texture-input-model-image.class", currentInput)) {
            final Object guidObj =
                    resolver.invoke("cubism.editor-model.texture-input-model-image.model-image-guid", currentInput);
            if (guidObj == null) {
                return Optional.empty();
            }
            final String guid = string(resolver.invoke("cubism.editor-model.guid.value", guidObj), "ModelImage GUID");
            return Optional.of(
                    new ArtPathBrushPreset.TextureInput(ArtPathBrushPreset.TextureInput.KIND_MODEL_IMAGE, guid));
        }
        if (resolver.isInstance("cubism.editor-model.texture-input-texture-atlas-region.class", currentInput)) {
            final Object guidObj = resolver.invoke(
                    "cubism.editor-model.texture-input-texture-atlas-region.texture-atlas-guid", currentInput);
            if (guidObj == null) {
                return Optional.empty();
            }
            final String guid = string(resolver.invoke("cubism.editor-model.guid.value", guidObj), "TextureAtlas GUID");
            return Optional.of(new ArtPathBrushPreset.TextureInput(
                    ArtPathBrushPreset.TextureInput.KIND_TEXTURE_ATLAS_REGION, guid));
        }
        return Optional.empty();
    }

    Optional<ArtPathBrushPreset.SpriteData> readBrushSpriteData(final Object brush) {
        final Object spriteData = resolver.invoke("cubism.editor-model.art-path-brush.sprite-data", brush);
        if (spriteData == null) {
            return Optional.empty();
        }
        if (!resolver.isInstance("cubism.editor-model.art-path-sprite-data.class", spriteData)) {
            throw unavailable("Editor ArtPath brush SpriteData type is invalid.");
        }
        final float density = number(
                resolver.invoke("cubism.editor-model.art-path-sprite-data.density", spriteData), "SpriteData.density");
        final Object rawAtlasSize =
                resolver.invoke("cubism.editor-model.art-path-sprite-data.atlas-size-info", spriteData);
        final List<Integer> atlasSizeInfo;
        if (rawAtlasSize == null) {
            atlasSizeInfo = List.of();
        } else if (rawAtlasSize instanceof int[] sizes) {
            final ArrayList<Integer> copy = new ArrayList<>(sizes.length);
            for (final int v : sizes) {
                copy.add(Integer.valueOf(v));
            }
            atlasSizeInfo = List.copyOf(copy);
        } else {
            throw unavailable("Editor ArtPath brush SpriteData atlasSizeInfo is invalid.");
        }
        final Object rawAtlasUv = resolver.invoke("cubism.editor-model.art-path-sprite-data.atlas-uv-info", spriteData);
        final List<Float> atlasUvInfo;
        if (rawAtlasUv == null) {
            atlasUvInfo = List.of();
        } else if (rawAtlasUv instanceof float[] uvs) {
            final ArrayList<Float> copy = new ArrayList<>(uvs.length);
            for (final float v : uvs) {
                copy.add(Float.valueOf(v));
            }
            atlasUvInfo = List.copyOf(copy);
        } else {
            throw unavailable("Editor ArtPath brush SpriteData atlasUvInfo is invalid.");
        }
        final float useTextureMagnification = number(
                resolver.invoke("cubism.editor-model.art-path-sprite-data.use-texture-magnification", spriteData),
                "SpriteData.useTextureMagnification");
        return Optional.of(
                new ArtPathBrushPreset.SpriteData(density, atlasSizeInfo, atlasUvInfo, useTextureMagnification));
    }

    dev.turboism.sdk.cubism.model.BlendMode artPathBlendMode(final Object artPathSource) {
        final Object composition =
                resolver.invoke("cubism.editor-model.art-path-source.color-composition", artPathSource);
        if (!(composition instanceof Enum<?> mode)) {
            return dev.turboism.sdk.cubism.model.BlendMode.UNKNOWN;
        }
        return switch (mode.name()) {
            case "NORMAL" -> dev.turboism.sdk.cubism.model.BlendMode.NORMAL;
            case "ADD" -> dev.turboism.sdk.cubism.model.BlendMode.ADDITIVE;
            case "MULTIPLY" -> dev.turboism.sdk.cubism.model.BlendMode.MULTIPLICATIVE;
            default -> dev.turboism.sdk.cubism.model.BlendMode.ADVANCED;
        };
    }

    Color artPathMultiplyColor(final Object model, final Object artPathSource) {
        final Object form = artPathForm(model, artPathSource);
        return readColor(resolver.invoke("cubism.editor-model.drawable-form.multiply-color", form));
    }

    Color artPathScreenColor(final Object model, final Object artPathSource) {
        final Object form = artPathForm(model, artPathSource);
        return readColor(resolver.invoke("cubism.editor-model.drawable-form.screen-color", form));
    }

    String artPathUserData(final Object artPathSource) {
        final Object value = resolver.invoke("cubism.editor-model.art-path-source.user-data", artPathSource);
        return value instanceof String text ? text : "";
    }

    boolean artPathClosed(final Object model, final Object artPathSource) {
        requireArtPathAuthoringAuthorized();
        return Boolean.TRUE.equals(resolver.invoke("cubism.editor-model.art-path-source.closed", artPathSource));
    }

    Optional<ArtPathLineAlignment> artPathLineAlignment(final Object artPathSource) {
        requireArtPathAuthoringAuthorized();
        final Object raw = resolver.invoke("cubism.editor-model.art-path-source.line-alignment", artPathSource);
        if (raw == null) {
            return Optional.empty();
        }
        final String name = raw instanceof Enum<?> e ? e.name() : raw.toString();
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(ArtPathLineAlignment.valueOf(name.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException exception) {
            throw unavailable("Unsupported Editor ArtPath LineAlignment: " + name);
        }
    }

    Object resolveNativeLineAlignment(final ArtPathLineAlignment alignment) {
        Objects.requireNonNull(alignment, "alignment");
        try {
            return resolver.invokeStatic("cubism.editor-model.art-path-line-alignment.value-of", alignment.name());
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("Unsupported ArtPath lineAlignment: " + alignment.name());
        }
    }

    void requireArtPathDefaultBrushReadAuthorized() {
        if (!EditorReviewedGeneration.admits(resolver)
                || !resolver.authorizesFeature(
                        EditorArtPathDefaultBrushSelectorContract.ADAPTER_SLICE_ID,
                        EditorArtPathDefaultBrushSelectorContract.CAPABILITY_ID,
                        EditorArtPathDefaultBrushSelectorContract.READ_REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor ArtPath default brush settings require exact verified Cubism 5.0+ host evidence.");
        }
    }

    Object resolveDefaultBrushSettingNative() {
        final Object holder = resolver.readStaticField("cubism.editor-model.art-path-default-brush-holder.instance");
        if (holder == null || !resolver.isInstance("cubism.editor-model.art-path-default-brush-holder.class", holder)) {
            throw unavailable("Editor ArtPath default brush holder is unavailable.");
        }
        final Object setting = resolver.invoke("cubism.editor-model.art-path-default-brush-holder.setting", holder);
        if (setting == null
                || !resolver.isInstance("cubism.editor-model.art-path-default-brush-setting.class", setting)) {
            throw unavailable("Editor ArtPath default brush setting is unavailable.");
        }
        return setting;
    }

    ArtPathDefaultBrushSetting readDefaultBrushSettingNative(final Object setting) {
        final float width = number(
                resolver.invoke("cubism.editor-model.art-path-default-brush-setting.width", setting),
                "ArtPathDefaultBrushSetting.width");
        final float opacity = number(
                resolver.invoke("cubism.editor-model.art-path-default-brush-setting.opacity", setting),
                "ArtPathDefaultBrushSetting.opacity");
        final Object nativeColor = resolver.invoke("cubism.editor-model.art-path-default-brush-setting.color", setting);
        if (nativeColor == null) {
            throw unavailable("Editor ArtPath default brush color is missing.");
        }
        final Color color = new Color(
                number(resolver.invoke("cubism.editor-model.color.red", nativeColor), RED),
                number(resolver.invoke("cubism.editor-model.color.green", nativeColor), GREEN),
                number(resolver.invoke("cubism.editor-model.color.blue", nativeColor), BLUE),
                number(resolver.invoke("cubism.editor-model.color.alpha", nativeColor), ALPHA));
        final Object nativeGuid =
                resolver.invoke("cubism.editor-model.art-path-default-brush-setting.brush-guid", setting);
        final Optional<String> brushGuid;
        if (nativeGuid == null) {
            brushGuid = Optional.empty();
        } else {
            final Object rawGuid = resolver.invoke("cubism.editor-model.guid.value", nativeGuid);
            brushGuid =
                    (rawGuid instanceof String text && !text.isBlank()) ? Optional.of(text.trim()) : Optional.empty();
        }
        return new ArtPathDefaultBrushSetting(width, opacity, color, brushGuid);
    }

    ArtPathDefaultBrushSetting artPathDefaultBrushSetting() {
        requireArtPathDefaultBrushReadAuthorized();
        return readDefaultBrushSettingNative(resolveDefaultBrushSettingNative());
    }

    void requireArtPathLineInfoPickAuthorized() {
        if (!EditorReviewedGeneration.admits(resolver)
                || !resolver.authorizesFeature(
                        EditorArtPathLineInfoPickSelectorContract.ADAPTER_SLICE_ID,
                        EditorArtPathLineInfoPickSelectorContract.CAPABILITY_ID,
                        EditorArtPathLineInfoPickSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor ArtPath line info picking requires exact verified Cubism 5.0+ host evidence.");
        }
    }

    ArtPathLineInfoPickResult pickArtPathLineInfo(
            final String identity,
            final Object modelSource,
            final Object model,
            final ArtMeshId artMeshId,
            final Point2 startPoint,
            final Point2 endPoint,
            final ArtPathLineInfoPickParam param) {
        Objects.requireNonNull(artMeshId, "artMeshId");
        Objects.requireNonNull(startPoint, "startPoint");
        Objects.requireNonNull(endPoint, "endPoint");
        Objects.requireNonNull(param, "param");
        requireArtPathLineInfoPickAuthorized();
        currentGuard.requireCurrent(identity, model);
        final ObjectRef meshRef = artMeshes(identity, modelSource, model).stream()
                .filter(candidate -> candidate.id().equals(artMeshId.value()))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Cubism ArtMesh is absent: " + artMeshId.value()));
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Object completePack =
                app == null ? null : resolver.invoke("cubism.editor-model.app-controller.complete-pack", app);
        final Object viewContext = completePack == null
                ? null
                : resolver.invoke("cubism.editor-model.complete-pack.current-view-context", completePack);
        final Object actionPack = viewContext == null
                ? null
                : resolver.invoke("cubism.editor-model.view-context.last-action-pack", viewContext);
        if (actionPack == null || !resolver.isInstance("cubism.editor-model.modeling-action-pack.class", actionPack)) {
            throw new IllegalStateException(
                    "Active Cubism modeling view context is unavailable for ArtPath line info picking.");
        }
        final Object handler = resolver.invoke("cubism.editor-model.art-mesh-source.handler", meshRef.source());
        if (handler == null || !resolver.isInstance("cubism.editor-model.art-mesh-handler.class", handler)) {
            throw unavailable("Editor ArtMesh handler is unavailable.");
        }
        final Object startVec = resolver.construct(
                "cubism.editor-model.vector.create", Float.valueOf(startPoint.x()), Float.valueOf(startPoint.y()));
        final Object endVec = resolver.construct(
                "cubism.editor-model.vector.create", Float.valueOf(endPoint.x()), Float.valueOf(endPoint.y()));
        final Object nativeParam = resolver.construct("cubism.editor-model.line-info-pick-param.create");
        if (nativeParam == null
                || !resolver.isInstance("cubism.editor-model.line-info-pick-param.class", nativeParam)) {
            throw unavailable("Editor LineInfoPickParam construction is invalid.");
        }
        resolver.invoke(
                "cubism.editor-model.line-info-pick-param.set-color-diff-threshold",
                nativeParam,
                Float.valueOf(param.colorDiffThreshold()));
        resolver.invoke(
                "cubism.editor-model.line-info-pick-param.set-max-line-width",
                nativeParam,
                Float.valueOf(param.maxLineWidth()));
        resolver.invoke(
                "cubism.editor-model.line-info-pick-param.set-line-step", nativeParam, Float.valueOf(param.lineStep()));
        resolver.invoke(
                "cubism.editor-model.line-info-pick-param.set-alpha-threshold",
                nativeParam,
                Float.valueOf(param.alphaThreshold()));
        resolver.invoke(
                "cubism.editor-model.line-info-pick-param.set-search-range",
                nativeParam,
                Float.valueOf(param.searchRange()));
        resolver.invoke(
                "cubism.editor-model.line-info-pick-param.set-ignore-invisible-point",
                nativeParam,
                Boolean.valueOf(param.ignoreInvisiblePoint()));
        final Object rawWidth = resolver.invoke(
                "cubism.editor-model.art-mesh-handler.pick-line-width",
                handler,
                actionPack,
                startVec,
                endVec,
                nativeParam);
        final Object rawCenter = resolver.invoke(
                "cubism.editor-model.art-mesh-handler.pick-line-center",
                handler,
                actionPack,
                startVec,
                endVec,
                nativeParam);
        final Optional<Float> lineWidth;
        if (rawWidth instanceof Number w && Float.isFinite(w.floatValue())) {
            lineWidth = Optional.of(w.floatValue());
        } else {
            lineWidth = Optional.empty();
        }
        final Optional<Point2> lineCenter;
        if (rawCenter != null) {
            final float cx = number(resolver.invoke("cubism.editor-model.vector.x", rawCenter), "lineCenter.x");
            final float cy = number(resolver.invoke("cubism.editor-model.vector.y", rawCenter), "lineCenter.y");
            lineCenter = Optional.of(new Point2(cx, cy));
        } else {
            lineCenter = Optional.empty();
        }
        return new ArtPathLineInfoPickResult(lineWidth, lineCenter);
    }

    List<ArtMeshId> artPathClippingMaskIds(
            final String identity, final Object modelSource, final Object model, final Object artPathSource) {
        return maskIds(identity, modelSource, model, artPathSource);
    }

    boolean artPathInvertClippingMask(final Object artPathSource) {
        return sourceFlag(
                "cubism.editor-model.art-mesh-source.inverted-mask", artPathSource, "ArtPath inverted-mask state");
    }

    Object buildNativeArtPathPoint(final Object drawableGuid, final ArtPathPoint point) {
        final Object nativePoint = resolver.construct("cubism.editor-model.art-path-point.create", drawableGuid);
        final Object curvePos = resolver.invoke("cubism.editor-model.art-path-point.curve-position", nativePoint);
        final Object vec = resolver.construct(
                "cubism.editor-model.vector.create",
                Float.valueOf(point.position().x()),
                Float.valueOf(point.position().y()));
        resolver.invoke("cubism.editor-model.spline-curve-point.set-point", curvePos, vec);
        resolver.invoke("cubism.editor-model.art-path-point.set-width", nativePoint, Float.valueOf(point.width()));
        resolver.invoke("cubism.editor-model.art-path-point.set-opacity", nativePoint, Float.valueOf(point.opacity()));
        final Object color = resolver.invoke("cubism.editor-model.art-path-point.color", nativePoint);
        resolver.invoke(
                "cubism.editor-model.float-color.set-red",
                color,
                Float.valueOf(point.color().red()));
        resolver.invoke(
                "cubism.editor-model.float-color.set-green",
                color,
                Float.valueOf(point.color().green()));
        resolver.invoke(
                "cubism.editor-model.float-color.set-blue",
                color,
                Float.valueOf(point.color().blue()));
        resolver.invoke(
                "cubism.editor-model.float-color.set-alpha",
                color,
                Float.valueOf(point.color().alpha()));
        resolver.invoke("cubism.editor-model.art-path-point.set-corner", nativePoint, Boolean.valueOf(point.corner()));
        return nativePoint;
    }

    Object resolveNativeLineAlgorithm(final String curveType) {
        final String requested = curveType == null ? "" : curveType.trim();
        if (requested.isEmpty()) {
            throw new IllegalArgumentException("curveType must not be blank");
        }
        final String normalized = requested.toUpperCase(Locale.ROOT);
        try {
            return resolver.invokeStatic("cubism.editor-model.art-path-line-algorithm.value-of", normalized);
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("Unsupported ArtPath curveType: " + requested);
        }
    }

    private Kind deformerKind(final Object instance, final Object objectSource) {
        if (resolver.isInstance("cubism.editor-model.warp.class", instance)
                && resolver.isInstance("cubism.editor-model.warp-source.class", objectSource)) {
            return Kind.WARP;
        }
        if (resolver.isInstance("cubism.editor-model.rotation.class", instance)
                && resolver.isInstance("cubism.editor-model.rotation-source.class", objectSource)) {
            return Kind.ROTATION;
        }
        throw unavailable("Editor Deformer type is unsupported by this verified projection.");
    }

    Optional<PartId> parentPartId(final Object objectSource) {
        final Object parent = parentPartSource(objectSource);
        return parent == null ? Optional.empty() : Optional.of(partId(parent));
    }

    int parentPartIndex(final Object modelSource, final Object objectSource) {
        final Object parent = parentPartSource(objectSource);
        if (parent == null) return -1;
        final List<?> parts = list(
                resolver.invoke("cubism.editor-model.model-source.parts", modelSource),
                "Editor Part source collection");
        for (int index = 0; index < parts.size(); index++) {
            final Object candidate = parts.get(index);
            if (!resolver.isInstance("cubism.editor-model.part-source.class", candidate)) {
                throw unavailable("Editor Part source type is invalid.");
            }
            if (candidate == parent) return index;
        }
        throw unavailable("Editor object parent Part is outside the active model.");
    }

    private Object parentPartSource(final Object objectSource) {
        final Object parent = resolver.invoke("cubism.editor-model.part-source.parent", objectSource);
        if (parent != null && !resolver.isInstance("cubism.editor-model.part-source.class", parent)) {
            throw unavailable("Editor object parent Part is invalid.");
        }
        return parent;
    }

    private PartId partId(final Object partSource) {
        final Object id = resolver.invoke("cubism.editor-model.part-source.id", partSource);
        return new PartId(text(resolver.invoke("cubism.editor-model.part-id.value", id), "Editor Part ID"));
    }

    Optional<DeformerId> parentDeformerId(
            final String identity, final Object modelSource, final Object model, final Object objectSource) {
        final Object target = targetDeformerSource(objectSource);
        if (target == null) return Optional.empty();
        return Optional.of(
                new DeformerId(deformerRef(identity, modelSource, model, target).id()));
    }

    int parentDeformerIndex(
            final String identity, final Object modelSource, final Object model, final Object objectSource) {
        final Object target = targetDeformerSource(objectSource);
        if (target == null) return -1;
        final Integer index = lookupDeformerIndex(identity, modelSource, model, target);
        if (index != null) return index;
        throw unavailable("Editor object target Deformer is outside the active model.");
    }

    Object targetDeformerSource(final Object objectSource) {
        return resolver.invoke(
                "cubism.editor-model.parameter-controllable-source.target-deformer-source", objectSource);
    }

    private DeformerRef deformerRef(
            final String identity, final Object modelSource, final Object model, final Object source) {
        final ReadSnapshotState scope = activeReadSnapshot(identity, modelSource, model);
        if (scope != null) {
            final DeformerRef found = scope.deformerRefBySource(deformerRefs(identity, modelSource, model))
                    .get(source);
            if (found != null) return found;
            throw unavailable("Editor object target Deformer is outside the active model.");
        }
        return deformerRefs(identity, modelSource, model).stream()
                .filter(value -> value.source() == source)
                .findFirst()
                .orElseThrow(() -> unavailable("Editor object target Deformer is outside the active model."));
    }

    List<ArtMeshId> maskIds(
            final String identity, final Object modelSource, final Object model, final Object artMeshSource) {
        currentGuard.requireCurrent(identity, model);
        final List<?> masks = iterable(
                resolver.invoke("cubism.editor-model.art-mesh-source.clip-guid-list", artMeshSource),
                "Editor ArtMesh clipping masks");
        if (masks.isEmpty()) {
            return List.of();
        }
        final Map<String, ArtMeshId> idsByGuid = artMeshIdsByGuid(identity, modelSource, model);
        final ArrayList<ArtMeshId> result = new ArrayList<>(masks.size());
        for (Object mask : masks) {
            final String guid = guidValue(mask);
            final ArtMeshId id = idsByGuid.get(guid);
            if (id == null) throw unavailable("Editor ArtMesh clipping mask is outside the active model.");
            result.add(id);
        }
        return List.copyOf(result);
    }

    private Map<String, ArtMeshId> artMeshIdsByGuid(
            final String identity, final Object modelSource, final Object model) {
        final ReadSnapshotState scope = activeReadSnapshot(identity, modelSource, model);
        if (scope != null && scope.artMeshIdsByGuid != null) {
            return scope.artMeshIdsByGuid;
        }
        final List<ObjectRef> meshes = artMeshes(identity, modelSource, model);
        final HashMap<String, ArtMeshId> idsByGuid = new HashMap<>(meshes.size());
        for (ObjectRef mesh : meshes) {
            final String guid = guidValue(resolver.invoke("cubism.editor-model.art-mesh-source.guid", mesh.source()));
            if (idsByGuid.put(guid, new ArtMeshId(mesh.id())) != null) {
                throw unavailable("Editor ArtMesh GUIDs are not unique.");
            }
        }
        if (scope != null) {
            scope.artMeshIdsByGuid = idsByGuid;
        }
        return idsByGuid;
    }

    String guidValue(final Object guid) {
        return text(resolver.invoke("cubism.editor-model.guid.value", guid), "Editor GUID");
    }

    List<Integer> parameterIndices(final Object model, final List<ParameterId> ids) {
        final Object parameterSet = resolver.invoke("cubism.editor-model.model.parameter-set", model);
        final List<?> parameters = list(
                resolver.invoke("cubism.editor-model.parameter-set.parameters", parameterSet),
                "Editor parameter collection");
        final java.util.HashMap<String, Integer> indices = new java.util.HashMap<>();
        for (int index = 0; index < parameters.size(); index++) {
            final Object parameter = parameters.get(index);
            if (!resolver.isInstance("cubism.editor-model.parameter.class", parameter)) {
                throw unavailable("Editor parameter collection contains an invalid value.");
            }
            final String id = text(
                    resolver.invoke(
                            "cubism.editor-model.id.value",
                            resolver.invoke("cubism.editor-model.parameter.id", parameter)),
                    "Editor parameter ID");
            if (indices.put(id, index) != null) {
                throw unavailable("Editor parameter identifiers are not unique.");
            }
        }
        return ids.stream()
                .map(id -> {
                    final Integer index = indices.get(id.value());
                    if (index == null) throw unavailable("Editor parameter binding targets an absent parameter.");
                    return index;
                })
                .toList();
    }

    int artMeshIndex(final String identity, final Object modelSource, final Object model, final Object source) {
        final ReadSnapshotState scope = activeReadSnapshot(identity, modelSource, model);
        if (scope != null) {
            final Integer index = scope.artMeshIndexBySource(artMeshes(identity, modelSource, model))
                    .get(source);
            if (index != null) return index;
            throw unavailable("Editor ArtMesh is outside the active model.");
        }
        final List<ObjectRef> values = artMeshes(identity, modelSource, model);
        for (int index = 0; index < values.size(); index++) {
            if (values.get(index).source() == source) return index;
        }
        throw unavailable("Editor ArtMesh is outside the active model.");
    }

    int deformerIndex(final String identity, final Object modelSource, final Object model, final Object source) {
        final Integer index = lookupDeformerIndex(identity, modelSource, model, source);
        if (index != null) return index;
        throw unavailable("Editor Deformer is outside the active model.");
    }

    private Integer lookupDeformerIndex(
            final String identity, final Object modelSource, final Object model, final Object source) {
        final ReadSnapshotState scope = activeReadSnapshot(identity, modelSource, model);
        if (scope != null) {
            return scope.deformerIndexBySource(deformerRefs(identity, modelSource, model))
                    .get(source);
        }
        final List<DeformerRef> values = deformerRefs(identity, modelSource, model);
        for (int index = 0; index < values.size(); index++) {
            if (values.get(index).source() == source) return index;
        }
        return null;
    }

    List<Integer> artMeshIndices(
            final String identity, final Object modelSource, final Object model, final List<ArtMeshId> ids) {
        final List<ObjectRef> meshes = artMeshes(identity, modelSource, model);
        final HashMap<String, Integer> indices = new HashMap<>();
        for (int index = 0; index < meshes.size(); index++)
            indices.put(meshes.get(index).id(), index);
        return ids.stream()
                .map(id -> {
                    final Integer index = indices.get(id.value());
                    if (index == null) throw unavailable("Editor ArtMesh relation targets an absent ArtMesh.");
                    return index;
                })
                .toList();
    }

    ObjectRef glueTarget(
            final String identity,
            final Object modelSource,
            final Object model,
            final GlueRef glue,
            final String alias) {
        final Object target = resolver.invoke(alias, glue.source());
        if (target == null) throw unavailable("Editor Glue target ArtMesh is unavailable.");
        final ReadSnapshotState scope = activeReadSnapshot(identity, modelSource, model);
        if (scope != null) {
            final ObjectRef found = scope.artMeshRefBySource(artMeshes(identity, modelSource, model))
                    .get(target);
            if (found != null) return found;
            throw unavailable("Editor Glue target ArtMesh is outside the active model.");
        }
        return artMeshes(identity, modelSource, model).stream()
                .filter(value -> value.source() == target)
                .findFirst()
                .orElseThrow(() -> unavailable("Editor Glue target ArtMesh is outside the active model."));
    }

    String objectId(final Object source) {
        final Object id = resolver.invoke("cubism.editor-model.parameter-controllable-source.id", source);
        return text(resolver.invoke("cubism.editor-model.id.value", id), "Editor object ID");
    }

    String objectName(final Object source, final String id) {
        return localObjectName(source).orElse(id);
    }

    Optional<String> localObjectName(final Object source) {
        final Object value = resolver.invoke("cubism.editor-model.parameter-controllable-source.local-name", source);
        if (value == null) return Optional.empty();
        if (!(value instanceof String name)) throw unavailable("Editor object name is invalid.");
        return name.isBlank() ? Optional.empty() : Optional.of(name);
    }

    boolean sourceFlag(final String alias, final Object source, final String label) {
        return flag(resolver.invoke(alias, source), label);
    }

    Object artMeshForm(final Object instance) {
        final Object form = resolver.invoke("cubism.editor-model.art-mesh.current-keyform", instance);
        if (form == null) throw unavailable("Editor ArtMesh current keyform is unavailable.");
        return form;
    }

    Object deformerForm(final Object instance) {
        final Object form = resolver.invoke("cubism.editor-model.deformer.current-keyform", instance);
        if (form == null) throw unavailable("Editor Deformer current keyform is unavailable.");
        return form;
    }

    ArtMeshGeometry geometry(final Object source, final Object instance) {
        final float[] positions = floats(
                resolver.invoke("cubism.editor-model.art-mesh-form.positions", artMeshForm(instance)),
                "Editor ArtMesh positions");
        final float[] uvs = floats(resolver.invoke(UV_SOURCE, source), UV_LABEL);
        final int[] indices =
                ints(resolver.invoke("cubism.editor-model.art-mesh-source.indices", source), "Editor ArtMesh indices");
        final List<Point2> positionPoints = points(positions, "ArtMesh positions");
        final List<Point2> uvPoints = points(uvs, "ArtMesh UVs");
        if (positionPoints.size() != uvPoints.size()) {
            throw unavailable("Editor ArtMesh positions and UVs have different vertex counts.");
        }
        validateTriangleIndices(indices, positionPoints.size(), "Editor ArtMesh indices");
        return new ArtMeshGeometry(positionPoints, uvPoints, boxed(indices));
    }

    WarpGrid warpGrid(final Object source, final Object instance) {
        final int rows =
                integer(resolver.invoke("cubism.editor-model.warp-source.row", source), "Editor Warp row count");
        final int columns =
                integer(resolver.invoke("cubism.editor-model.warp-source.col", source), "Editor Warp column count");
        final boolean quad = flag(
                resolver.invoke("cubism.editor-model.warp-source.quad-transform", source),
                "Editor Warp quad-transform flag");
        final float[] positions = floats(
                resolver.invoke("cubism.editor-model.warp-form.positions", deformerForm(instance)),
                "Editor Warp control points");
        return new WarpGrid(rows, columns, quad, points(positions, "Warp control points"));
    }

    RotationDeformerForm rotationForm(final Object instance) {
        final Object form = deformerForm(instance);
        return new RotationDeformerForm(
                number(resolver.invoke("cubism.editor-model.rotation-form.angle", form), "Rotation angle"),
                number(resolver.invoke("cubism.editor-model.rotation-form.origin-x", form), "Rotation origin X"),
                number(resolver.invoke("cubism.editor-model.rotation-form.origin-y", form), "Rotation origin Y"),
                number(resolver.invoke("cubism.editor-model.rotation-form.scale", form), "Rotation scale"),
                flag(resolver.invoke("cubism.editor-model.rotation-form.reflect-x", form), "Rotation reflection X"),
                flag(resolver.invoke("cubism.editor-model.rotation-form.reflect-y", form), "Rotation reflection Y"));
    }

    static float[] flattenArray(final List<Point2> points) {
        final float[] values = new float[points.size() * 2];
        for (int index = 0; index < points.size(); index++) {
            values[index * 2] = points.get(index).x();
            values[index * 2 + 1] = points.get(index).y();
        }
        return values;
    }

    static int[] indexArray(final List<Integer> indices) {
        return indices.stream().mapToInt(Integer::intValue).toArray();
    }

    Object deformerSourceById(
            final String identity, final Object modelSource, final Object model, final DeformerId id) {
        currentGuard.requireCurrent(identity, model);
        final List<?> sources = list(
                resolver.invoke("cubism.editor-model.model-source.all-deformers", modelSource),
                "Editor Deformer source collection");
        for (Object source : sources) {
            if (id.value().equals(objectId(source))) {
                return source;
            }
        }
        return null;
    }

    void requireCurrentPartSource(final Object modelSource, final Object partSource) {
        if (partSource == null) return;
        final List<?> parts = list(
                resolver.invoke("cubism.editor-model.model-source.parts", modelSource),
                "Editor Part source collection");
        for (Object candidate : parts) {
            if (candidate == partSource) return;
        }
        throw stale("Part", objectId(partSource));
    }

    void requireCurrentDeformerSource(
            final String identity, final Object modelSource, final Object model, final Object deformerSource) {
        if (deformerSource == null) return;
        if (deformerRefs(identity, modelSource, model).stream().noneMatch(value -> value.source() == deformerSource)) {
            throw stale("Deformer", objectId(deformerSource));
        }
    }

    void requireCurrentArtMeshSource(
            final String identity, final Object modelSource, final Object model, final Object artMeshSource) {
        if (artMeshes(identity, modelSource, model).stream().noneMatch(value -> value.source() == artMeshSource)) {
            throw stale("ArtMesh", objectId(artMeshSource));
        }
    }

    static List<?> list(final Object value, final String label) {
        if (!(value instanceof List<?> list)) throw unavailable(label + " is unavailable.");
        return List.copyOf(list);
    }

    static List<?> iterable(final Object value, final String label) {
        if (!(value instanceof Iterable<?> iterable)) throw unavailable(label + " is unavailable.");
        final ArrayList<Object> copy = new ArrayList<>();
        iterable.forEach(copy::add);
        return List.copyOf(copy);
    }

    static boolean containsIdentity(final List<?> values, final Object expected) {
        for (Object value : values) if (value == expected) return true;
        return false;
    }

    static String text(final Object value, final String label) {
        final String result = string(value, label);
        if (result.isBlank()) throw unavailable(label + " is blank.");
        return result;
    }

    static String string(final Object value, final String label) {
        if (!(value instanceof String result)) throw unavailable(label + " is invalid.");
        return result;
    }

    static boolean flag(final Object value, final String label) {
        if (!(value instanceof Boolean result)) throw unavailable(label + " is invalid.");
        return result;
    }

    static int integer(final Object value, final String label) {
        if (!(value instanceof Integer result)) throw unavailable(label + " is invalid.");
        return result;
    }

    static float number(final Object value, final String label) {
        if (!(value instanceof Float result) || !Float.isFinite(result)) throw unavailable(label + " is invalid.");
        return result;
    }

    static float[] floats(final Object value, final String label) {
        if (!(value instanceof float[] values)) throw unavailable(label + " is invalid.");
        final float[] copy = values.clone();
        for (float item : copy) if (!Float.isFinite(item)) throw unavailable(label + " contains a non-finite value.");
        return copy;
    }

    static int[] ints(final Object value, final String label) {
        if (!(value instanceof int[] values)) throw unavailable(label + " is invalid.");
        return values.clone();
    }

    static List<Point2> points(final float[] values, final String label) {
        if (values.length % 2 != 0) throw unavailable(label + " does not contain XY pairs.");
        final ArrayList<Point2> points = new ArrayList<>(values.length / 2);
        for (int index = 0; index < values.length; index += 2) points.add(new Point2(values[index], values[index + 1]));
        return List.copyOf(points);
    }

    static void validateTriangleIndices(final int[] values, final int vertexCount, final String label) {
        if (values.length % 3 != 0) throw unavailable(label + " does not contain triangle triples.");
        for (int value : values)
            if (value < 0 || value >= vertexCount) throw unavailable(label + " contains an out-of-range vertex index.");
    }

    static List<Integer> boxed(final int[] values) {
        return java.util.Arrays.stream(values).boxed().toList();
    }

    static List<Float> flatten(final List<Point2> points) {
        final ArrayList<Float> values = new ArrayList<>(points.size() * 2);
        for (Point2 point : points) {
            values.add(point.x());
            values.add(point.y());
        }
        return List.copyOf(values);
    }

    static FloatSequence floatSequence(final List<Float> values) {
        final float[] copy = new float[values.size()];
        for (int index = 0; index < copy.length; index++) copy[index] = values.get(index);
        return new FloatSequence() {
            @Override
            public int size() {
                return copy.length;
            }

            @Override
            public float get(final int index) {
                return copy[index];
            }
        };
    }

    static IntSequence intSequence(final List<Integer> values) {
        final int[] copy = values.stream().mapToInt(Integer::intValue).toArray();
        return new IntSequence() {
            @Override
            public int size() {
                return copy.length;
            }

            @Override
            public int get(final int index) {
                return copy[index];
            }
        };
    }

    static UnsupportedOperationException unsupported(final String feature) {
        return new UnsupportedOperationException(feature + " is unavailable without verified Editor semantics.");
    }

    static IllegalStateException unavailable(final String message) {
        return new IllegalStateException(message);
    }

    static IllegalStateException stale(final String kind, final String id) {
        return new IllegalStateException(kind + " reference is stale: " + id);
    }

    dev.turboism.adapter.cubism.core.CoreDrawableDefinition evaluated(final String identity, final String id) {
        if (evaluatedJoin == null) {
            throw new IllegalStateException("Core evaluated data is unavailable: no Core evaluated join is installed.");
        }
        try {
            return evaluatedJoin.evaluated(identity).drawable(id);
        } catch (IllegalStateException unavailable) {
            if (lazyPublish == null || !unavailable.getMessage().contains("No verified active Core model")) {
                throw unavailable;
            }
            if (!lazyPublish.apply(identity)) {
                throw unavailable;
            }
            // Retried once after a successful lazy publish; any further failure propagates.
            return evaluatedJoin.evaluated(identity).drawable(id);
        }
    }

    enum Kind {
        ART_MESH("ArtMesh"),
        WARP("Warp Deformer"),
        ROTATION("Rotation Deformer");
        final String label;

        Kind(final String label) {
            this.label = label;
        }
    }

    record ObjectRef(String id, Object source, Object instance) {}

    record DeformerRef(String id, Object source, Object instance, Kind kind) {}

    record GlueRef(String id, Object source) {}

    record ArtPathRef(String id, Object source) {}

    private record ArtMeshSnapshot(List<?> sources, IdentityHashMap<Object, Object> instancesBySource) {
        boolean contains(final Object source) {
            return instancesBySource.containsKey(source);
        }

        Object instance(final Object source) {
            return instancesBySource.get(source);
        }
    }

    private record DeformerSnapshot(
            List<?> sources,
            IdentityHashMap<Object, Object> instancesBySource,
            IdentityHashMap<Object, Kind> kindsBySource) {
        boolean contains(final Object source) {
            return instancesBySource.containsKey(source);
        }

        Object instance(final Object source) {
            return instancesBySource.get(source);
        }

        Kind kind(final Object source) {
            return kindsBySource.get(source);
        }
    }

    private record GlueSnapshot(List<?> sources, IdentityHashMap<Object, Boolean> sourceIdentities) {
        boolean contains(final Object source) {
            return sourceIdentities.containsKey(source);
        }
    }

    private record ArtPathSnapshot(List<?> sources, IdentityHashMap<Object, Integer> indexBySource) {
        boolean contains(final Object source) {
            return indexBySource.containsKey(source);
        }

        Integer index(final Object source) {
            return indexBySource.get(source);
        }
    }

    private final class ExplicitScope implements ReadSnapshotScope {
        private final ExplicitScope parent;
        private final ReadSnapshotState state = new ReadSnapshotState();
        private long observedWriteSequence;
        private boolean closed;

        private ExplicitScope(final ExplicitScope parent, final long observedWriteSequence) {
            this.parent = parent;
            this.observedWriteSequence = observedWriteSequence;
        }

        private void clear(final long sequence) {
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

    record NamedSource(String id, Object source) {}

    static final class ReadSnapshotState {
        private String boundIdentity;
        private Object boundModelSource;
        private Object boundModel;

        private ArtMeshSnapshot artMeshSnapshot;
        private List<ObjectRef> artMeshes;
        private IdentityHashMap<Object, Integer> artMeshIndexBySource;
        private IdentityHashMap<Object, ObjectRef> artMeshRefBySource;
        private Map<String, ArtMeshId> artMeshIdsByGuid;
        private IdentityHashMap<Object, ArtMeshId> artMeshIdsByGuidObject;
        private Map<String, Object> artMeshSourceById;

        private DeformerSnapshot deformerSnapshot;
        private List<DeformerRef> deformerRefs;
        private IdentityHashMap<Object, DeformerRef> deformerRefBySource;
        private IdentityHashMap<Object, Integer> deformerIndexBySource;
        private Map<String, Object> warpDeformerSourceById;
        private Map<String, Object> rotationDeformerSourceById;

        private GlueSnapshot glueSnapshot;
        private List<GlueRef> glueRefs;
        private Map<String, Object> glueSourceById;

        private ArtPathSnapshot artPathSnapshot;
        private List<ArtPathRef> artPathRefs;
        private Map<String, Object> artPathSourceById;

        private List<NamedSource> partSources;
        private Map<String, Object> partSourceById;
        private List<EditorPartOpacityAccess.PartBinding> partBindings;
        private Map<PartId, EditorPartOpacityAccess.PartBinding> partBindingById;

        private List<NamedSource> aliasSources;
        private Map<String, Object> aliasSourceById;
        private List<EditorAliasAccess.AliasBinding> aliasBindings;
        private IdentityHashMap<Object, EditorAliasAccess.AliasBinding> aliasBindingBySource;
        private Map<AliasId, EditorAliasAccess.AliasBinding> aliasBindingById;

        private Map<ParameterId, List<ParameterBinding>> parameterBindingsByParameterId;

        private ReadSnapshotState forBinding(final String identity, final Object modelSource, final Object model) {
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

        private IdentityHashMap<Object, Integer> artMeshIndexBySource(final List<ObjectRef> meshes) {
            if (artMeshIndexBySource == null) {
                final IdentityHashMap<Object, Integer> map = new IdentityHashMap<>(meshes.size());
                for (int index = 0; index < meshes.size(); index++) {
                    map.put(meshes.get(index).source(), index);
                }
                artMeshIndexBySource = map;
            }
            return artMeshIndexBySource;
        }

        private IdentityHashMap<Object, ObjectRef> artMeshRefBySource(final List<ObjectRef> meshes) {
            if (artMeshRefBySource == null) {
                final IdentityHashMap<Object, ObjectRef> map = new IdentityHashMap<>(meshes.size());
                for (ObjectRef mesh : meshes) {
                    map.put(mesh.source(), mesh);
                }
                artMeshRefBySource = map;
            }
            return artMeshRefBySource;
        }

        private IdentityHashMap<Object, DeformerRef> deformerRefBySource(final List<DeformerRef> refs) {
            if (deformerRefBySource == null) {
                final IdentityHashMap<Object, DeformerRef> map = new IdentityHashMap<>(refs.size());
                for (DeformerRef ref : refs) {
                    map.put(ref.source(), ref);
                }
                deformerRefBySource = map;
            }
            return deformerRefBySource;
        }

        private IdentityHashMap<Object, Integer> deformerIndexBySource(final List<DeformerRef> refs) {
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

        List<EditorPartOpacityAccess.PartBinding> partBindings(
                final java.util.function.Supplier<List<EditorPartOpacityAccess.PartBinding>> supplier) {
            if (partBindings == null) {
                partBindings = supplier.get();
            }
            return partBindings;
        }

        Map<PartId, EditorPartOpacityAccess.PartBinding> partBindingById(
                final java.util.function.Supplier<List<EditorPartOpacityAccess.PartBinding>> supplier) {
            if (partBindingById == null) {
                final List<EditorPartOpacityAccess.PartBinding> bindings = partBindings(supplier);
                final HashMap<PartId, EditorPartOpacityAccess.PartBinding> map =
                        new HashMap<>(Math.max(16, (int) (bindings.size() / 0.75F) + 1));
                for (EditorPartOpacityAccess.PartBinding binding : bindings) {
                    map.putIfAbsent(binding.id(), binding);
                }
                partBindingById = map;
            }
            return partBindingById;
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

        private void clear() {
            boundIdentity = null;
            boundModelSource = null;
            boundModel = null;
            artMeshSnapshot = null;
            artMeshes = null;
            artMeshIndexBySource = null;
            artMeshRefBySource = null;
            artMeshIdsByGuid = null;
            artMeshIdsByGuidObject = null;
            artMeshSourceById = null;
            deformerSnapshot = null;
            deformerRefs = null;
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
            partBindings = null;
            partBindingById = null;
            aliasSources = null;
            aliasSourceById = null;
            aliasBindings = null;
            aliasBindingBySource = null;
            aliasBindingById = null;
            parameterBindingsByParameterId = null;
        }
    }
}
