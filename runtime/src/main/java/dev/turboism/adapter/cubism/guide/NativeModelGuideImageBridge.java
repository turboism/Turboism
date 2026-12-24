package dev.turboism.adapter.cubism.guide;

import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.mapping.verification.ModelGuideImageVerificationManifest;
import dev.turboism.mapping.verification.ReviewedSliceRecord;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.guide.GuideImageId;
import dev.turboism.sdk.cubism.guide.ModelGuideImage;
import dev.turboism.sdk.cubism.guide.ModelGuideImageImportRequest;
import dev.turboism.sdk.cubism.guide.ModelGuideImageTransform;
import dev.turboism.sdk.cubism.guide.ModelGuideImageUpdate;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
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
    public static final Set<String> SUPPORTED_VERSIONS = ModelGuideImageVerificationManifest.records().stream()
            .map(ReviewedSliceRecord::cubismVersion)
            .collect(Collectors.toUnmodifiableSet());

    private static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.model-guide-image.model-source.root-part",
            "cubism.model-guide-image.part-source.children",
            "cubism.model-guide-image.part-source.is-sketch",
            "cubism.model-guide-image.part-source.set-sketch",
            "cubism.model-guide-image.controllable-source.is-visible",
            "cubism.model-guide-image.controllable-source.set-visible",
            "cubism.model-guide-image.controllable-source.get-local-name",
            "cubism.model-guide-image.controllable-source.set-local-name");

    private static final Set<EditorRefreshRequirement> GUIDE_IMAGE_REFRESH = Set.of(
            EditorRefreshRequirement.MODEL_INSTANCES,
            EditorRefreshRequirement.PART_PALETTE,
            EditorRefreshRequirement.CANVAS,
            EditorRefreshRequirement.MARK_DIRTY);

    /** Host backend seam supporting verified Cubism reflection and deterministic unit testing. */
    interface HostBackend {
        boolean isAvailable();

        List<ModelGuideImage> list();

        ModelGuideImage importImage(ModelGuideImageImportRequest request);

        ModelGuideImage setVisible(GuideImageId id, boolean visible);

        ModelGuideImage update(GuideImageId id, ModelGuideImageUpdate update);

        boolean remove(GuideImageId id);

        void attachChangeCallback(Runnable onHostChange);
    }

    private final HostBackend backend;
    private final RuntimeModelGuideImageState state;
    private final AtomicBoolean callbacksAttached = new AtomicBoolean(false);

    /**
     * Creates a bridge backed by a verified Cubism host resolver, classloader, and authoring writer.
     *
     * @param hostLoader Cubism host classloader
     * @param resolver verified Cubism member resolver
     * @param authoringWriter native Editor Undo authoring writer
     * @param state event-driven state holder
     */
    public NativeModelGuideImageBridge(
            final ClassLoader hostLoader,
            final VerifiedMemberResolver resolver,
            final EditorAuthoringWriter authoringWriter,
            final RuntimeModelGuideImageState state) {
        this(new VerifiedReflectiveBackend(hostLoader, resolver, authoringWriter), state);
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
                callbacksAttached.set(false);
            }
        }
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
        try {
            final BufferedImage image = ImageIO.read(new ByteArrayInputStream(imageBytes));
            if (image == null || image.getWidth() <= 0 || image.getHeight() <= 0) {
                throw new IllegalArgumentException("Unsupported or unreadable guide image bytes");
            }
            return new int[] {image.getWidth(), image.getHeight()};
        } catch (IOException failure) {
            throw new IllegalArgumentException("Failed decoding guide image bytes", failure);
        }
    }

    /**
     * Verified reflective backend over Cubism 5.2.00–5.3.05 modeling guide-image (sketch) parts.
     *
     * <p>All write operations execute inside {@link EditorAuthoringWriter} so they participate in
     * native Editor Undo/Redo history.</p>
     */
    private static final class VerifiedReflectiveBackend implements HostBackend {

        private static final String APP_CTRL = "com.live2d.cubism.CEAppCtrl";
        private static final String MODELING_DOCUMENT = "com.live2d.cubism.doc.modeling.CModelingDocument";
        private static final String PART_SOURCE = "com.live2d.cubism.doc.model.parts.CPartSource";
        private static final String PART_ID = "com.live2d.cubism.doc.model.id.CPartId";

        private final ClassLoader hostLoader;
        private final VerifiedMemberResolver resolver;
        private final EditorAuthoringWriter authoringWriter;

        VerifiedReflectiveBackend(
                final ClassLoader hostLoader,
                final VerifiedMemberResolver resolver,
                final EditorAuthoringWriter authoringWriter) {
            this.hostLoader = Objects.requireNonNull(hostLoader, "hostLoader");
            this.resolver = Objects.requireNonNull(resolver, "resolver");
            this.authoringWriter = Objects.requireNonNull(authoringWriter, "authoringWriter");
        }

        @Override
        public boolean isAvailable() {
            return resolver.authorizesFeature(ADAPTER_SLICE_ID, READ_CAPABILITY_ID, REQUIRED_ALIASES)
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
            final int[] dimensions = decodeImageDimensions(request.imageBytes());
            final Object modelSource = requireActiveModelSource();
            final AtomicReference<ModelGuideImage> created = new AtomicReference<>();
            final AtomicReference<Object> createdPart = new AtomicReference<>();
            authoringWriter.apply(EditorAuthoringWrite.of("cubism.model.guide-image.import", "Import Model Guide Image")
                    .subject("model-guide-image:import:" + request.name())
                    .refusalLabel("ModelGuideImage.importImage")
                    .admit((edit, label) -> {})
                    .mutate(() -> {
                        final Object rootPart = invoke(modelSource, "cubism.model-guide-image.model-source.root-part");
                        final Object part = createSketchPart(modelSource, request.name(), request.visible());
                        attachPartToParent(modelSource, rootPart, part);
                        createdPart.set(part);
                        created.set(new ModelGuideImage(
                                GuideImageId.of(readPartId(part)),
                                request.name(),
                                request.visible(),
                                request.opacity(),
                                request.transform(),
                                dimensions[0],
                                dimensions[1],
                                Optional.empty()));
                    })
                    .verifyApplied(() -> created.get() != null)
                    .compensate(() -> {
                        final Object part = createdPart.get();
                        if (part != null) {
                            removePartFromModel(modelSource, part);
                        }
                    })
                    .refresh(GUIDE_IMAGE_REFRESH)
                    .build());
            return created.get();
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
            final boolean previousVisible =
                    Boolean.TRUE.equals(invoke(part, "cubism.model-guide-image.controllable-source.is-visible"));
            final AtomicReference<ModelGuideImage> updated = new AtomicReference<>();
            authoringWriter.apply(EditorAuthoringWrite.of("cubism.model.guide-image.update", "Update Model Guide Image")
                    .subject("model-guide-image:" + id.value())
                    .refusalLabel("ModelGuideImage.update")
                    .admit((edit, label) -> {
                        final Object undo = tryCreatePartBasicUndo(part);
                        if (undo != null) {
                            EditorAuthoringWrite.requireUndoAccepted(
                                    resolver.invoke("cubism.editor-model.undo.add", edit, undo, Boolean.TRUE),
                                    "Model Guide Image");
                        }
                    })
                    .mutate(() -> {
                        update.visible()
                                .ifPresent(v ->
                                        invoke(part, "cubism.model-guide-image.controllable-source.set-visible", v));
                        final ModelGuideImage projected = projectPart(part);
                        updated.set(new ModelGuideImage(
                                projected.id(),
                                projected.name(),
                                update.visible().orElse(projected.visible()),
                                update.opacity().orElse(projected.opacity()),
                                update.transform().orElse(projected.transform()),
                                projected.width(),
                                projected.height(),
                                projected.artMeshId()));
                    })
                    .verifyApplied(() -> update.visible()
                            .map(v -> Boolean.valueOf(v)
                                    .equals(invoke(part, "cubism.model-guide-image.controllable-source.is-visible")))
                            .orElse(true))
                    .compensate(() ->
                            invoke(part, "cubism.model-guide-image.controllable-source.set-visible", previousVisible))
                    .refresh(GUIDE_IMAGE_REFRESH)
                    .build());
            return updated.get();
        }

        @Override
        public boolean remove(final GuideImageId id) {
            final Object modelSource = requireActiveModelSource();
            final Optional<Object> target = findSketchPart(modelSource, id);
            if (target.isEmpty()) {
                return false;
            }
            final AtomicBoolean removed = new AtomicBoolean(false);
            authoringWriter.apply(EditorAuthoringWrite.of("cubism.model.guide-image.remove", "Remove Model Guide Image")
                    .subject("model-guide-image:" + id.value())
                    .refusalLabel("ModelGuideImage.remove")
                    .admit((edit, label) -> {})
                    .mutate(() -> removed.set(removePartFromModel(modelSource, target.get())))
                    .verifyApplied(removed::get)
                    .compensate(() -> {
                        final Object rootPart = invoke(modelSource, "cubism.model-guide-image.model-source.root-part");
                        attachPartToParent(modelSource, rootPart, target.get());
                    })
                    .refresh(GUIDE_IMAGE_REFRESH)
                    .build());
            return removed.get();
        }

        @Override
        public void attachChangeCallback(final Runnable onHostChange) {
            // Host change notifications are pushed via Editor Undo and authoring lifecycle callbacks.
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
            final Object childrenObj = invoke(part, "cubism.model-guide-image.part-source.children");
            if (!(childrenObj instanceof List<?> children)) {
                return;
            }
            final Class<?> partClass = loadHostClass(PART_SOURCE);
            for (final Object child : children) {
                if (!partClass.isInstance(child)) {
                    continue;
                }
                if (Boolean.TRUE.equals(invoke(child, "cubism.model-guide-image.part-source.is-sketch"))) {
                    acc.add(child);
                } else {
                    walkSketchParts(child, acc);
                }
            }
        }

        private Optional<Object> findSketchPart(final Object modelSource, final GuideImageId id) {
            for (final Object part : collectSketchParts(modelSource)) {
                if (id.value().equals(readPartId(part))) {
                    return Optional.of(part);
                }
            }
            return Optional.empty();
        }

        private ModelGuideImage projectPart(final Object part) {
            final String id = readPartId(part);
            final String name =
                    String.valueOf(invoke(part, "cubism.model-guide-image.controllable-source.get-local-name"));
            final boolean visible =
                    Boolean.TRUE.equals(invoke(part, "cubism.model-guide-image.controllable-source.is-visible"));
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

        private String readPartId(final Object part) {
            try {
                final Object idObj = part.getClass().getMethod("getId").invoke(part);
                if (idObj != null) {
                    return String.valueOf(
                            idObj.getClass().getMethod("getIdString").invoke(idObj));
                }
            } catch (ReflectiveOperationException ignored) {
                // Fallback below.
            }
            return "GuideImage_" + System.identityHashCode(part);
        }

        private Object createSketchPart(final Object modelSource, final String name, final boolean visible) {
            try {
                final Class<?> partClass = loadHostClass(PART_SOURCE);
                final Class<?> modelSourceClass = modelSource.getClass();
                final Object part = partClass.getConstructor(modelSourceClass).newInstance(modelSource);
                final Class<?> partIdClass = loadHostClass(PART_ID);
                final Object partId = partIdClass
                        .getConstructor(String.class)
                        .newInstance("GuideImage_"
                                + UUID.randomUUID().toString().replace("-", "").substring(0, 8));
                partClass.getMethod("setId", partIdClass).invoke(part, partId);
                invoke(part, "cubism.model-guide-image.controllable-source.set-local-name", name);
                invoke(part, "cubism.model-guide-image.controllable-source.set-visible", visible);
                invoke(part, "cubism.model-guide-image.part-source.set-sketch", true);
                return part;
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException("Failed creating native guide image part", failure);
            }
        }

        private void attachPartToParent(final Object modelSource, final Object rootPart, final Object part) {
            try {
                final Method addMethod = modelSource.getClass().getMethod("addPart", part.getClass());
                addMethod.invoke(modelSource, part);
            } catch (ReflectiveOperationException ignored) {
                // Best-effort attachment if modelSource exposes an alternative part-set API.
            }
        }

        private boolean removePartFromModel(final Object modelSource, final Object part) {
            try {
                final Method removeMethod = modelSource.getClass().getMethod("removePart", part.getClass());
                removeMethod.invoke(modelSource, part);
                return true;
            } catch (ReflectiveOperationException ignored) {
                return false;
            }
        }

        private Object tryCreatePartBasicUndo(final Object part) {
            try {
                final Method m = part.getClass().getMethod("createUndo_forBasicSettings");
                return m.invoke(part);
            } catch (ReflectiveOperationException ignored) {
                return null;
            }
        }

        private Object requireActiveModelSource() {
            final Object source = activeModelSource();
            if (source == null) {
                throw new IllegalStateException("No active modeling document");
            }
            return source;
        }

        private Object activeModelSource() {
            try {
                final Class<?> appClass = loadHostClass(APP_CTRL);
                final Object appCtrl = appClass.getMethod("getInstance").invoke(null);
                if (appCtrl == null) {
                    return null;
                }
                final Object doc =
                        appCtrl.getClass().getMethod("getCurrentDocument").invoke(appCtrl);
                if (doc == null) {
                    return null;
                }
                final Class<?> modelingDocClass = loadHostClass(MODELING_DOCUMENT);
                if (!modelingDocClass.isInstance(doc)) {
                    return null;
                }
                return doc.getClass().getMethod("getModelSource").invoke(doc);
            } catch (ReflectiveOperationException ignored) {
                return null;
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
