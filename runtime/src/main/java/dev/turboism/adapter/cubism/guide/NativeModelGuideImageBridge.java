package dev.turboism.adapter.cubism.guide;

import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.mapping.verification.ModelGuideImageVerificationManifest;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.guide.GuideImageId;
import dev.turboism.sdk.cubism.guide.ModelGuideImage;
import dev.turboism.sdk.cubism.guide.ModelGuideImageImportRequest;
import dev.turboism.sdk.cubism.guide.ModelGuideImageTransform;
import dev.turboism.sdk.cubism.guide.ModelGuideImageUpdate;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;

/**
 * Verified Cubism host bridge for Model Guide Images gated strictly to Cubism 5.2.00 through 5.3.05.
 *
 * <p>On Cubism 5.0.00 through 5.1.03, the {@code model-guide-image} verification family has no
 * verified records, so {@link #isAvailable()} fails closed with {@code false}. All mutations run
 * inside native Editor Undo transactions via {@link EditorAuthoringWriter} on the Swing EDT and
 * push event-driven snapshots to {@link RuntimeModelGuideImageState} without timers or polling.</p>
 */
public final class NativeModelGuideImageBridge {

    /** Adapter slice identifier for Model Guide Image verification and diagnostics. */
    public static final String ADAPTER_SLICE_ID = "adapter.cubism.model-guide-image";
    /** Capability identifier for reading Model Guide Images. */
    public static final String READ_CAPABILITY_ID = "cubism.model-guide-image.read";
    /** Capability identifier for mutating Model Guide Images. */
    public static final String WRITE_CAPABILITY_ID = "cubism.model-guide-image.write";

    /** Cubism Editor versions that support Model Guide Images (5.2.00 through 5.3.05). */
    public static final Set<String> SUPPORTED_VERSIONS = ModelGuideImageVerificationManifest.reviewedCubismVersions();

    private static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.model-guide-image.app-ctrl.instance",
            "cubism.model-guide-image.app-ctrl.current-document",
            "cubism.model-guide-image.app-ctrl.view-change-listeners",
            "cubism.model-guide-image.modeling-document.class",
            "cubism.model-guide-image.modeling-document.model-source",
            "cubism.model-guide-image.model-source.root-part",
            "cubism.model-guide-image.model-source.handler",
            "cubism.model-guide-image.model-source.current-instance",
            "cubism.model-guide-image.model-handler.remove-objects",
            "cubism.model-guide-image.part-source.class",
            "cubism.model-guide-image.part-source.create",
            "cubism.model-guide-image.part-source.children",
            "cubism.model-guide-image.part-source.is-sketch",
            "cubism.model-guide-image.part-source.set-sketch",
            "cubism.model-guide-image.part-source.id",
            "cubism.model-guide-image.part-source.set-id",
            "cubism.model-guide-image.part-source.set-guid",
            "cubism.model-guide-image.part-source.set-default-order",
            "cubism.model-guide-image.part-source.handler",
            "cubism.model-guide-image.part-source.art-meshes",
            "cubism.model-guide-image.part-source.basic-undo",
            "cubism.model-guide-image.part-handler.add-part-child",
            "cubism.model-guide-image.part-id.create",
            "cubism.model-guide-image.part-guid.create",
            "cubism.model-guide-image.controllable-source.id",
            "cubism.model-guide-image.controllable-source.is-visible",
            "cubism.model-guide-image.controllable-source.set-visible",
            "cubism.model-guide-image.controllable-source.get-local-name",
            "cubism.model-guide-image.controllable-source.set-local-name",
            "cubism.model-guide-image.id.value",
            "cubism.model-guide-image.art-mesh-source.class",
            "cubism.model-guide-image.art-mesh-source.default-keyform",
            "cubism.model-guide-image.art-mesh-source.positions",
            "cubism.model-guide-image.art-mesh-source.set-positions",
            "cubism.model-guide-image.art-mesh-source.texture",
            "cubism.model-guide-image.art-mesh-source.handler",
            "cubism.model-guide-image.art-mesh-handler.keyform-undo",
            "cubism.model-guide-image.art-mesh-form.positions",
            "cubism.model-guide-image.art-mesh-form.set-positions",
            "cubism.model-guide-image.drawable-form.opacity",
            "cubism.model-guide-image.drawable-form.set-opacity",
            "cubism.model-guide-image.texture.width",
            "cubism.model-guide-image.texture.height",
            "cubism.model-guide-image.undo.add",
            "cubism.model-guide-image.undo.add-listener",
            "cubism.model-guide-image.undo-listener.class");

    private static final Set<EditorRefreshRequirement> GUIDE_IMAGE_REFRESH = Set.of(
            EditorRefreshRequirement.MODEL_INSTANCES,
            EditorRefreshRequirement.PART_PALETTE,
            EditorRefreshRequirement.CANVAS,
            EditorRefreshRequirement.MARK_DIRTY);

    /**
     * Binds decoded PNG bytes into Cubism's texture library and creates a textured quad ArtMesh
     * inside a newly created sketch part.
     */
    @FunctionalInterface
    public interface GuideImageAssetBinder {
        /**
         * Creates a child ArtMesh inside {@code sketchPart} with the requested quad transform and
         * opacity, registers {@code pngBytes} in Cubism's texture library, and binds the texture to
         * that ArtMesh inside native Editor Undo.
         *
         * @param modelSource native {@code CModelSource}
         * @param sketchPart native {@code CPartSource} marked as sketch
         * @param name display name of the guide image
         * @param pngBytes validated PNG bytes
         * @param width decoded image width in pixels
         * @param height decoded image height in pixels
         * @param opacity initial opacity in {@code [0, 1]}
         * @param transform initial 2D transform
         * @return the created ArtMesh ID
         */
        String createAndBindGuideArtMesh(
                Object modelSource,
                Object sketchPart,
                String name,
                byte[] pngBytes,
                int width,
                int height,
                float opacity,
                ModelGuideImageTransform transform);
    }

    /** Validated decoded PNG payload and pixel dimensions. */
    public record DecodedGuideImage(byte[] pngBytes, int width, int height) {}

    /** Host backend seam supporting verified Cubism reflection and deterministic unit testing. */
    interface HostBackend {
        boolean isAvailable();

        List<ModelGuideImage> list();

        ModelGuideImage importImage(ModelGuideImageImportRequest request);

        ModelGuideImage setVisible(GuideImageId id, boolean visible);

        ModelGuideImage update(GuideImageId id, ModelGuideImageUpdate update);

        boolean remove(GuideImageId id);

        void attachChangeCallback(Runnable onHostChange);

        default void detachCallbacks() {}
    }

    private final HostBackend backend;
    private final RuntimeModelGuideImageState state;
    private final AtomicBoolean callbacksAttached = new AtomicBoolean(false);

    /**
     * Creates a bridge backed by a verified Cubism host resolver, classloader, authoring writer,
     * and image asset binder.
     *
     * @param hostLoader Cubism host classloader
     * @param resolver verified Cubism member resolver for the {@code model-guide-image} slice
     * @param authoringWriter native Editor Undo authoring writer
     * @param assetBinder binder that creates and textures the child guide ArtMesh (nullable to fail closed on import)
     * @param state event-driven state holder
     */
    public NativeModelGuideImageBridge(
            final ClassLoader hostLoader,
            final VerifiedMemberResolver resolver,
            final EditorAuthoringWriter authoringWriter,
            final GuideImageAssetBinder assetBinder,
            final RuntimeModelGuideImageState state) {
        this(new VerifiedReflectiveBackend(hostLoader, resolver, authoringWriter, assetBinder), state);
    }

    /**
     * Creates a bridge backed by an explicit host backend (for unit testing or custom wiring).
     *
     * @param backend host backend implementation
     * @param state event-driven state holder
     */
    NativeModelGuideImageBridge(final HostBackend backend, final RuntimeModelGuideImageState state) {
        this.backend = Objects.requireNonNull(backend, "backend");
        this.state = Objects.requireNonNull(state, "state");
    }

    /**
     * Returns whether the given Cubism version string is in the supported 5.2.00–5.3.05 range.
     *
     * @param cubismVersion Cubism Editor version string
     * @return {@code true} when supported
     */
    public static boolean isSupportedCubismVersion(final String cubismVersion) {
        return cubismVersion != null && SUPPORTED_VERSIONS.contains(cubismVersion.strip());
    }

    boolean isAvailable() {
        return backend.isAvailable();
    }

    void ensureCallbacksAttached() {
        if (!isAvailable()) {
            return;
        }
        if (callbacksAttached.compareAndSet(false, true)) {
            try {
                backend.attachChangeCallback(this::refreshSnapshot);
            } catch (RuntimeException failure) {
                backend.detachCallbacks();
                callbacksAttached.set(false);
            }
        }
    }

    /** Detaches any injected host listeners and resets cached session state. */
    public void resetSession() {
        if (callbacksAttached.compareAndSet(true, false)) {
            try {
                backend.detachCallbacks();
            } catch (RuntimeException ignored) {
                // Best-effort cleanup during session teardown.
            }
        }
        state.resetSession();
    }

    List<ModelGuideImage> list() {
        if (!isAvailable()) {
            return List.of();
        }
        ensureCallbacksAttached();
        final List<ModelGuideImage> current = List.copyOf(backend.list());
        state.updateSnapshot(current);
        return current;
    }

    ModelGuideImage importImage(final ModelGuideImageImportRequest request) {
        Objects.requireNonNull(request, "request");
        requireAvailable();
        ensureCallbacksAttached();
        final ModelGuideImage created = backend.importImage(request);
        refreshSnapshot();
        return created;
    }

    ModelGuideImage setVisible(final GuideImageId id, final boolean visible) {
        Objects.requireNonNull(id, "id");
        requireAvailable();
        ensureCallbacksAttached();
        final ModelGuideImage updated = backend.setVisible(id, visible);
        refreshSnapshot();
        return updated;
    }

    ModelGuideImage update(final GuideImageId id, final ModelGuideImageUpdate update) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(update, "update");
        requireAvailable();
        ensureCallbacksAttached();
        final ModelGuideImage updated = backend.update(id, update);
        refreshSnapshot();
        return updated;
    }

    boolean remove(final GuideImageId id) {
        Objects.requireNonNull(id, "id");
        requireAvailable();
        ensureCallbacksAttached();
        final boolean removed = backend.remove(id);
        refreshSnapshot();
        return removed;
    }

    /** Refreshes the cached snapshot and notifies event-driven observers when changed. */
    void refreshSnapshot() {
        if (!isAvailable()) {
            return;
        }
        try {
            state.updateSnapshot(backend.list());
        } catch (RuntimeException ignored) {
            // Host refresh failures must not disrupt event callbacks.
        }
    }

    private void requireAvailable() {
        if (!isAvailable()) {
            throw new UnsupportedOperationException("modelGuideImageService is not available");
        }
    }

    /**
     * Decodes image dimensions from encoded PNG/JPEG bytes, failing on invalid image data.
     *
     * @param imageBytes encoded PNG or JPEG bytes
     * @return two-element array {@code [width, height]}
     */
    public static int[] decodeImageDimensions(final byte[] imageBytes) {
        final DecodedGuideImage decoded = decodeAndNormalizePng(imageBytes);
        return new int[] {decoded.width(), decoded.height()};
    }

    /**
     * Decodes PNG/JPEG bytes and normalizes them into valid PNG bytes with verified positive dimensions.
     *
     * @param imageBytes encoded PNG or JPEG bytes
     * @return decoded PNG bytes and pixel dimensions
     */
    public static DecodedGuideImage decodeAndNormalizePng(final byte[] imageBytes) {
        Objects.requireNonNull(imageBytes, "imageBytes");
        if (imageBytes.length == 0) {
            throw new IllegalArgumentException("Guide image bytes must not be empty");
        }
        try {
            final BufferedImage image = ImageIO.read(new ByteArrayInputStream(imageBytes));
            if (image == null || image.getWidth() <= 0 || image.getHeight() <= 0) {
                throw new IllegalArgumentException("Unsupported or unreadable guide image bytes");
            }
            final byte[] pngBytes;
            if (isPng(imageBytes)) {
                pngBytes = imageBytes.clone();
            } else {
                final ByteArrayOutputStream out = new ByteArrayOutputStream();
                if (!ImageIO.write(image, "png", out)) {
                    throw new IllegalArgumentException("Failed encoding guide image as PNG");
                }
                pngBytes = out.toByteArray();
            }
            return new DecodedGuideImage(pngBytes, image.getWidth(), image.getHeight());
        } catch (IOException failure) {
            throw new IllegalArgumentException("Failed decoding guide image bytes", failure);
        }
    }

    private static boolean isPng(final byte[] bytes) {
        return bytes.length >= 8
                && bytes[0] == (byte) 0x89
                && bytes[1] == (byte) 0x50
                && bytes[2] == (byte) 0x4E
                && bytes[3] == (byte) 0x47
                && bytes[4] == (byte) 0x0D
                && bytes[5] == (byte) 0x0A
                && bytes[6] == (byte) 0x1A
                && bytes[7] == (byte) 0x0A;
    }

    /**
     * Builds 4 transformed quad corner positions {@code [x0,y0, x1,y1, x2,y2, x3,y3]} (top-left,
     * top-right, bottom-right, bottom-left) for a guide image of size {@code width x height}.
     *
     * @param width image width in pixels (must be positive)
     * @param height image height in pixels (must be positive)
     * @param transform 2D transform
     * @return 8-float interleaved quad corner array
     */
    public static float[] buildQuadPositions(
            final int width, final int height, final ModelGuideImageTransform transform) {
        final float hw = Math.max(1, width) * 0.5f * transform.scaleX();
        final float hh = Math.max(1, height) * 0.5f * transform.scaleY();
        final double rad = Math.toRadians(transform.rotationDegrees());
        final float cos = (float) Math.cos(rad);
        final float sin = (float) Math.sin(rad);
        final float tx = transform.translateX();
        final float ty = transform.translateY();
        final float[] local = {-hw, -hh, hw, -hh, hw, hh, -hw, hh};
        final float[] out = new float[8];
        for (int i = 0; i < 4; i++) {
            final float lx = local[i * 2];
            final float ly = local[i * 2 + 1];
            out[i * 2] = tx + lx * cos - ly * sin;
            out[i * 2 + 1] = ty + lx * sin + ly * cos;
        }
        return out;
    }

    /**
     * Extracts a {@link ModelGuideImageTransform} from a 4-vertex quad position array.
     *
     * @param positions interleaved {@code [x0,y0, x1,y1, x2,y2, x3,y3]} vertex array
     * @param width reference image width in pixels (or 0 to infer unit scale)
     * @param height reference image height in pixels (or 0 to infer unit scale)
     * @return recovered 2D transform
     */
    public static ModelGuideImageTransform extractTransformFromQuad(
            final float[] positions, final int width, final int height) {
        if (positions == null || positions.length < 8) {
            return ModelGuideImageTransform.identity();
        }
        final float cx = (positions[0] + positions[2] + positions[4] + positions[6]) * 0.25f;
        final float cy = (positions[1] + positions[3] + positions[5] + positions[7]) * 0.25f;
        final float ux = positions[2] - positions[0];
        final float uy = positions[3] - positions[1];
        final float vx = positions[6] - positions[0];
        final float vy = positions[7] - positions[1];
        final float edgeW = (float) Math.hypot(ux, uy);
        final float edgeH = (float) Math.hypot(vx, vy);
        final float scaleX = width > 0 ? edgeW / width : (edgeW > 0.0f ? 1.0f : 1.0f);
        final float scaleY = height > 0 ? edgeH / height : (edgeH > 0.0f ? 1.0f : 1.0f);
        final float rotationDegrees = edgeW > 1e-6f ? (float) Math.toDegrees(Math.atan2(uy, ux)) : 0.0f;
        return new ModelGuideImageTransform(cx, cy, Math.max(1e-4f, scaleX), Math.max(1e-4f, scaleY), rotationDegrees);
    }

    /**
     * Verified reflective backend over Cubism 5.2.00–5.3.05 modeling guide-image (sketch) parts.
     *
     * <p>All host members are accessed strictly through {@link VerifiedMemberResolver}. All write
     * operations execute inside {@link EditorAuthoringWriter} with admitted native Undo entries so
     * they participate in native Editor Undo/Redo history.</p>
     */
    private static final class VerifiedReflectiveBackend implements HostBackend {

        private static final String FUNCTION1 = "kotlin.jvm.functions.Function1";
        private static final String KOTLIN_UNIT = "kotlin.Unit";

        private record AttachedViewListener(List<?> list, Object proxy) {}

        private final ClassLoader hostLoader;
        private final VerifiedMemberResolver resolver;
        private final EditorAuthoringWriter authoringWriter;
        private final GuideImageAssetBinder assetBinder;
        private final AtomicReference<Runnable> changeCallback = new AtomicReference<>();
        private final AtomicReference<AttachedViewListener> viewListener = new AtomicReference<>();

        VerifiedReflectiveBackend(
                final ClassLoader hostLoader,
                final VerifiedMemberResolver resolver,
                final EditorAuthoringWriter authoringWriter,
                final GuideImageAssetBinder assetBinder) {
            this.hostLoader = Objects.requireNonNull(hostLoader, "hostLoader");
            this.resolver = resolver;
            this.authoringWriter = Objects.requireNonNull(authoringWriter, "authoringWriter");
            this.assetBinder = assetBinder;
        }

        @Override
        public boolean isAvailable() {
            return resolver != null
                    && resolver.authorizesFeature(ADAPTER_SLICE_ID, READ_CAPABILITY_ID, REQUIRED_ALIASES)
                    && resolver.authorizesFeature(ADAPTER_SLICE_ID, WRITE_CAPABILITY_ID, REQUIRED_ALIASES);
        }

        @Override
        public List<ModelGuideImage> list() {
            final Object modelSource = activeModelSource();
            if (modelSource == null) {
                return List.of();
            }
            final List<Object> sketchParts = collectSketchParts(modelSource);
            final List<ModelGuideImage> result = new ArrayList<>(sketchParts.size());
            for (final Object part : sketchParts) {
                result.add(projectPart(part));
            }
            return List.copyOf(result);
        }

        @Override
        public ModelGuideImage importImage(final ModelGuideImageImportRequest request) {
            if (assetBinder == null) {
                throw new UnsupportedOperationException(
                        "Model Guide Image import requires a verified texture and ArtMesh binder");
            }
            final DecodedGuideImage decoded = decodeAndNormalizePng(request.imageBytes());
            final Object modelSource = requireActiveModelSource();
            final Object rootPart = invoke(modelSource, "cubism.model-guide-image.model-source.root-part");
            final Object part = createSketchPart(modelSource, request.name(), request.visible());
            final int childIndex = partChildren(rootPart).size();
            final Object rootHandler = invoke(rootPart, "cubism.model-guide-image.part-source.handler");
            final AtomicBoolean attached = new AtomicBoolean(false);
            authoringWriter.apply(EditorAuthoringWrite.of("cubism.model.guide-image.import", "Import Model Guide Image")
                    .subject("model-guide-image:import:" + request.name())
                    .refusalLabel("ModelGuideImage.importImage")
                    .admit((edit, label) -> {
                        final Object addPartUndo = invoke(
                                rootHandler,
                                "cubism.model-guide-image.part-handler.add-part-child",
                                part,
                                Integer.valueOf(childIndex));
                        admitUndo(edit, addPartUndo, "Import Model Guide Image");
                        attached.set(true);
                    })
                    .mutate(() -> {
                        if (!attached.get()) {
                            throw new IllegalStateException("Sketch part Undo admission did not attach part");
                        }
                    })
                    .verifyApplied(() -> findSketchPart(modelSource, GuideImageId.of(readPartId(part)))
                            .isPresent())
                    .compensate(() -> {
                        if (attached.get()) {
                            removePartFromModel(modelSource, part);
                        }
                    })
                    .refresh(GUIDE_IMAGE_REFRESH)
                    .build());

            try {
                assetBinder.createAndBindGuideArtMesh(
                        modelSource,
                        part,
                        request.name(),
                        decoded.pngBytes(),
                        decoded.width(),
                        decoded.height(),
                        request.opacity(),
                        request.transform());
                if (Math.abs(request.opacity() - 1.0f) >= 1e-4f) {
                    update(
                            GuideImageId.of(readPartId(part)),
                            new ModelGuideImageUpdate(
                                    Optional.empty(), Optional.of(request.opacity()), Optional.empty()));
                }
            } catch (RuntimeException failure) {
                try {
                    remove(GuideImageId.of(readPartId(part)));
                } catch (RuntimeException ignored) {
                    // Best-effort rollback of sketch part if texture/ArtMesh binding fails.
                }
                throw failure;
            }
            return projectPart(part);
        }

        @Override
        public ModelGuideImage setVisible(final GuideImageId id, final boolean visible) {
            return update(id, new ModelGuideImageUpdate(Optional.of(visible), Optional.empty(), Optional.empty()));
        }

        @Override
        public ModelGuideImage update(final GuideImageId id, final ModelGuideImageUpdate update) {
            final Object modelSource = requireActiveModelSource();
            final Object part = findSketchPart(modelSource, id)
                    .orElseThrow(() -> new NoSuchElementException("Model guide image not found: " + id.value()));
            final Object artMesh = firstArtMesh(part);
            final boolean previousVisible =
                    Boolean.TRUE.equals(invoke(part, "cubism.model-guide-image.controllable-source.is-visible"));
            final Object defaultForm = artMesh == null
                    ? null
                    : invoke(artMesh, "cubism.model-guide-image.art-mesh-source.default-keyform");
            final float previousOpacity = defaultForm == null
                    ? 1.0f
                    : ((Number) invoke(defaultForm, "cubism.model-guide-image.drawable-form.opacity")).floatValue();
            final float[] previousFormPositions = defaultForm == null
                    ? null
                    : cloneFloatArray(
                            (float[]) invoke(defaultForm, "cubism.model-guide-image.art-mesh-form.positions"));
            final float[] previousSourcePositions = artMesh == null
                    ? null
                    : cloneFloatArray((float[]) invoke(artMesh, "cubism.model-guide-image.art-mesh-source.positions"));
            final int[] refDims = readArtMeshDimensions(artMesh, previousFormPositions);
            final float[] targetPositions = update.transform()
                    .map(t -> buildQuadPositions(refDims[0], refDims[1], t))
                    .orElse(null);

            final boolean mutatesPart = update.visible().isPresent();
            final boolean mutatesMesh =
                    artMesh != null && defaultForm != null && (update.opacity().isPresent() || targetPositions != null);
            if (!mutatesPart && !mutatesMesh) {
                return projectPart(part);
            }

            authoringWriter.apply(EditorAuthoringWrite.of("cubism.model.guide-image.update", "Update Model Guide Image")
                    .subject("model-guide-image:" + id.value())
                    .refusalLabel("ModelGuideImage.update")
                    .admit((edit, label) -> {
                        if (mutatesPart) {
                            final Object basicUndo = invoke(
                                    part,
                                    "cubism.model-guide-image.part-source.basic-undo",
                                    "Update Model Guide Image");
                            admitUndo(edit, basicUndo, "Update Model Guide Image");
                        }
                        if (mutatesMesh) {
                            final Object meshHandler =
                                    invoke(artMesh, "cubism.model-guide-image.art-mesh-source.handler");
                            final Object keyformUndo = invoke(
                                    meshHandler,
                                    "cubism.model-guide-image.art-mesh-handler.keyform-undo",
                                    "Update Model Guide Image");
                            admitUndo(edit, keyformUndo, "Update Model Guide Image");
                        }
                    })
                    .mutate(() -> {
                        update.visible()
                                .ifPresent(v ->
                                        invoke(part, "cubism.model-guide-image.controllable-source.set-visible", v));
                        if (mutatesMesh) {
                            update.opacity()
                                    .ifPresent(o -> invoke(
                                            defaultForm,
                                            "cubism.model-guide-image.drawable-form.set-opacity",
                                            Float.valueOf(o)));
                            if (targetPositions != null) {
                                invoke(
                                        defaultForm,
                                        "cubism.model-guide-image.art-mesh-form.set-positions",
                                        targetPositions.clone());
                                invoke(
                                        artMesh,
                                        "cubism.model-guide-image.art-mesh-source.set-positions",
                                        targetPositions.clone());
                            }
                        }
                    })
                    .verifyApplied(() -> {
                        final boolean visOk = update.visible()
                                .map(v -> Boolean.valueOf(v)
                                        .equals(invoke(
                                                part, "cubism.model-guide-image.controllable-source.is-visible")))
                                .orElse(true);
                        final boolean opacityOk = !mutatesMesh
                                || update.opacity()
                                        .map(o -> Math.abs(((Number)
                                                                        invoke(
                                                                                defaultForm,
                                                                                "cubism.model-guide-image.drawable-form.opacity"))
                                                                .floatValue()
                                                        - o)
                                                < 1e-4f)
                                        .orElse(true);
                        return visOk && opacityOk;
                    })
                    .compensate(() -> {
                        if (mutatesPart) {
                            invoke(part, "cubism.model-guide-image.controllable-source.set-visible", previousVisible);
                        }
                        if (mutatesMesh) {
                            invoke(
                                    defaultForm,
                                    "cubism.model-guide-image.drawable-form.set-opacity",
                                    Float.valueOf(previousOpacity));
                            if (previousFormPositions != null) {
                                invoke(
                                        defaultForm,
                                        "cubism.model-guide-image.art-mesh-form.set-positions",
                                        previousFormPositions.clone());
                            }
                            if (previousSourcePositions != null) {
                                invoke(
                                        artMesh,
                                        "cubism.model-guide-image.art-mesh-source.set-positions",
                                        previousSourcePositions.clone());
                            }
                        }
                    })
                    .refresh(GUIDE_IMAGE_REFRESH)
                    .build());
            return projectPart(part);
        }

        @Override
        public boolean remove(final GuideImageId id) {
            final Object modelSource = requireActiveModelSource();
            final Optional<Object> target = findSketchPart(modelSource, id);
            if (target.isEmpty()) {
                return false;
            }
            final Object part = target.get();
            final Object modelHandler = invoke(modelSource, "cubism.model-guide-image.model-source.handler");
            final Object modelInstance = invoke(modelSource, "cubism.model-guide-image.model-source.current-instance");
            final AtomicBoolean admitted = new AtomicBoolean(false);
            authoringWriter.apply(EditorAuthoringWrite.of("cubism.model.guide-image.remove", "Remove Model Guide Image")
                    .subject("model-guide-image:" + id.value())
                    .refusalLabel("ModelGuideImage.remove")
                    .admit((edit, label) -> {
                        final Object removeUndo = invoke(
                                modelHandler,
                                "cubism.model-guide-image.model-handler.remove-objects",
                                List.of(part),
                                modelInstance,
                                Boolean.FALSE);
                        admitUndo(edit, removeUndo, "Remove Model Guide Image");
                        admitted.set(true);
                    })
                    .mutate(() -> {
                        if (!admitted.get()) {
                            throw new IllegalStateException("Remove Model Guide Image Undo admission failed");
                        }
                    })
                    .verifyApplied(() -> findSketchPart(modelSource, id).isEmpty())
                    .refresh(GUIDE_IMAGE_REFRESH)
                    .build());
            return true;
        }

        @Override
        @SuppressWarnings("unchecked")
        public void attachChangeCallback(final Runnable onHostChange) {
            changeCallback.set(Objects.requireNonNull(onHostChange, "onHostChange"));
            final Object appCtrl = invoke(null, "cubism.model-guide-image.app-ctrl.instance");
            if (appCtrl == null) {
                return;
            }
            final Object listenersObj = invoke(appCtrl, "cubism.model-guide-image.app-ctrl.view-change-listeners");
            if (!(listenersObj instanceof ArrayList arrayList)) {
                return;
            }
            final Class<?> fn1Class = loadHostClass(FUNCTION1);
            final Object unit = kotlinUnit();
            final Object proxy = Proxy.newProxyInstance(hostLoader, new Class<?>[] {fn1Class}, (p, m, args) -> {
                if ("invoke".equals(m.getName())) {
                    notifyHostChange();
                    return unit;
                }
                return null;
            });
            arrayList.add(proxy);
            viewListener.set(new AttachedViewListener(arrayList, proxy));
        }

        @Override
        public void detachCallbacks() {
            changeCallback.set(null);
            final AttachedViewListener attached = viewListener.getAndSet(null);
            if (attached != null) {
                try {
                    attached.list().remove(attached.proxy());
                } catch (RuntimeException ignored) {
                    // Best-effort cleanup during session teardown.
                }
            }
        }

        private void admitUndo(final Object edit, final Object undo, final String actionName) {
            EditorAuthoringWrite.requireUndoAccepted(
                    invoke(edit, "cubism.model-guide-image.undo.add", undo, Boolean.TRUE), actionName);
            final Object listener =
                    resolver.createFunctionalProxy("cubism.model-guide-image.undo-listener.class", ignored -> {
                        notifyHostChange();
                        return null;
                    });
            invoke(undo, "cubism.model-guide-image.undo.add-listener", listener);
        }

        private void notifyHostChange() {
            final Runnable callback = changeCallback.get();
            if (callback != null) {
                callback.run();
            }
        }

        private List<Object> collectSketchParts(final Object modelSource) {
            final Object root = invoke(modelSource, "cubism.model-guide-image.model-source.root-part");
            final List<Object> result = new ArrayList<>();
            if (root != null) {
                walkSketchParts(root, result);
            }
            return result;
        }

        private void walkSketchParts(final Object part, final List<Object> acc) {
            for (final Object child : partChildren(part)) {
                if (!resolver.isInstance("cubism.model-guide-image.part-source.class", child)) {
                    continue;
                }
                if (Boolean.TRUE.equals(invoke(child, "cubism.model-guide-image.part-source.is-sketch"))) {
                    acc.add(child);
                } else {
                    walkSketchParts(child, acc);
                }
            }
        }

        private List<?> partChildren(final Object part) {
            final Object childrenObj = invoke(part, "cubism.model-guide-image.part-source.children");
            return childrenObj instanceof List<?> list ? list : List.of();
        }

        private Optional<Object> findSketchPart(final Object modelSource, final GuideImageId id) {
            for (final Object part : collectSketchParts(modelSource)) {
                if (id.value().equals(readPartId(part))) {
                    return Optional.of(part);
                }
            }
            return Optional.empty();
        }

        private Object firstArtMesh(final Object part) {
            final Object raw = invoke(part, "cubism.model-guide-image.part-source.art-meshes");
            if (!(raw instanceof List<?> meshes)) {
                return null;
            }
            for (final Object candidate : meshes) {
                if (candidate != null
                        && resolver.isInstance("cubism.model-guide-image.art-mesh-source.class", candidate)) {
                    return candidate;
                }
            }
            return null;
        }

        private ModelGuideImage projectPart(final Object part) {
            final String id = readPartId(part);
            final String name =
                    String.valueOf(invoke(part, "cubism.model-guide-image.controllable-source.get-local-name"));
            final boolean visible =
                    Boolean.TRUE.equals(invoke(part, "cubism.model-guide-image.controllable-source.is-visible"));
            final Object artMesh = firstArtMesh(part);
            if (artMesh == null) {
                return new ModelGuideImage(
                        GuideImageId.of(id),
                        name,
                        visible,
                        1.0f,
                        ModelGuideImageTransform.identity(),
                        0,
                        0,
                        Optional.empty());
            }
            final Object meshIdObj = invoke(artMesh, "cubism.model-guide-image.controllable-source.id");
            final Optional<String> artMeshId = meshIdObj == null
                    ? Optional.empty()
                    : Optional.of(String.valueOf(invoke(meshIdObj, "cubism.model-guide-image.id.value")));
            final Object defaultForm = invoke(artMesh, "cubism.model-guide-image.art-mesh-source.default-keyform");
            final float opacity = defaultForm == null
                    ? 1.0f
                    : clampOpacity(((Number) invoke(defaultForm, "cubism.model-guide-image.drawable-form.opacity"))
                            .floatValue());
            final float[] positions = defaultForm != null
                    ? (float[]) invoke(defaultForm, "cubism.model-guide-image.art-mesh-form.positions")
                    : (float[]) invoke(artMesh, "cubism.model-guide-image.art-mesh-source.positions");
            final int[] dims = readArtMeshDimensions(artMesh, positions);
            final ModelGuideImageTransform transform = extractTransformFromQuad(positions, dims[0], dims[1]);
            return new ModelGuideImage(
                    GuideImageId.of(id), name, visible, opacity, transform, dims[0], dims[1], artMeshId);
        }

        private int[] readArtMeshDimensions(final Object artMesh, final float[] positions) {
            if (artMesh != null) {
                final Object texture = invoke(artMesh, "cubism.model-guide-image.art-mesh-source.texture");
                if (texture != null) {
                    final int w = ((Number) invoke(texture, "cubism.model-guide-image.texture.width")).intValue();
                    final int h = ((Number) invoke(texture, "cubism.model-guide-image.texture.height")).intValue();
                    if (w > 0 && h > 0) {
                        return new int[] {w, h};
                    }
                }
            }
            if (positions != null && positions.length >= 8) {
                final int w = Math.max(
                        0, Math.round((float) Math.hypot(positions[2] - positions[0], positions[3] - positions[1])));
                final int h = Math.max(
                        0, Math.round((float) Math.hypot(positions[6] - positions[0], positions[7] - positions[1])));
                return new int[] {w, h};
            }
            return new int[] {0, 0};
        }

        private static float clampOpacity(final float value) {
            return Math.max(0.0f, Math.min(1.0f, value));
        }

        private static float[] cloneFloatArray(final float[] values) {
            return values == null ? null : values.clone();
        }

        private String readPartId(final Object part) {
            final Object idObj = invoke(part, "cubism.model-guide-image.part-source.id");
            if (idObj == null) {
                throw new IllegalStateException("Sketch part has no CPartId");
            }
            return String.valueOf(invoke(idObj, "cubism.model-guide-image.id.value"));
        }

        private Object createSketchPart(final Object modelSource, final String name, final boolean visible) {
            final Object part = resolver.construct("cubism.model-guide-image.part-source.create", modelSource);
            final String uniqueId = "GuideImage_"
                    + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
            final Object partId = resolver.construct("cubism.model-guide-image.part-id.create", uniqueId);
            final Object partGuid = resolver.construct("cubism.model-guide-image.part-guid.create");
            invoke(part, "cubism.model-guide-image.part-source.set-id", partId);
            invoke(part, "cubism.model-guide-image.part-source.set-guid", partGuid);
            invoke(part, "cubism.model-guide-image.part-source.set-default-order", Integer.valueOf(500));
            invoke(part, "cubism.model-guide-image.controllable-source.set-local-name", name);
            invoke(part, "cubism.model-guide-image.controllable-source.set-visible", Boolean.valueOf(visible));
            invoke(part, "cubism.model-guide-image.part-source.set-sketch", Boolean.TRUE);
            return part;
        }

        private void removePartFromModel(final Object modelSource, final Object part) {
            final Object modelHandler = invoke(modelSource, "cubism.model-guide-image.model-source.handler");
            final Object modelInstance = invoke(modelSource, "cubism.model-guide-image.model-source.current-instance");
            invoke(
                    modelHandler,
                    "cubism.model-guide-image.model-handler.remove-objects",
                    List.of(part),
                    modelInstance,
                    Boolean.FALSE);
        }

        private Object requireActiveModelSource() {
            final Object source = activeModelSource();
            if (source == null) {
                throw new IllegalStateException("No active modeling document");
            }
            return source;
        }

        private Object activeModelSource() {
            final Object appCtrl = invoke(null, "cubism.model-guide-image.app-ctrl.instance");
            if (appCtrl == null) {
                return null;
            }
            final Object doc = invoke(appCtrl, "cubism.model-guide-image.app-ctrl.current-document");
            if (doc == null || !resolver.isInstance("cubism.model-guide-image.modeling-document.class", doc)) {
                return null;
            }
            return invoke(doc, "cubism.model-guide-image.modeling-document.model-source");
        }

        private Object kotlinUnit() {
            try {
                final Class<?> unitClass = loadHostClass(KOTLIN_UNIT);
                return unitClass.getField("INSTANCE").get(null);
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException("Unable to load kotlin.Unit.INSTANCE", failure);
            }
        }

        private Class<?> loadHostClass(final String name) {
            try {
                return Class.forName(name, false, hostLoader);
            } catch (ClassNotFoundException failure) {
                throw new IllegalStateException("Missing host class: " + name, failure);
            }
        }

        private Object invoke(final Object target, final String alias, final Object... args) {
            return target == null ? resolver.invokeStatic(alias, args) : resolver.invoke(alias, target, args);
        }
    }
}
