package dev.turboism.adapter.cubism.textureatlas;

import dev.turboism.adapter.cubism.editor.transaction.EditorAmbientTransactionRejection;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLayoutProvider.ApplyOutcome;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorEditSessionSelectorContract;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutConstraints;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutItem;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutPlan;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasOutline;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPlacement;
import java.awt.geom.AffineTransform;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** Shared verified texture-atlas projection and transaction engine. */
final class VerifiedTextureAtlasLayoutProviderEngine {

    private static final int DEFAULT_MAX_ATLAS_COUNT = 32;
    private static final int DEFAULT_ATLAS_EDGE = 2048;
    private static final String UNCREATED_ATLAS_ID = "turboism:uncreated-atlas";
    private static final String OPERATION_ID = "cubism.texture-atlas.layout";
    private static final String UNDO_LABEL = "Update TextureAtlas";
    private static final String AMBIENT_ENVELOPE_JOIN_PROPERTY = "turboism.editorAmbientEnvelopeJoin";
    private static final Set<String> GROUP_UNDO_REQUIRED = Set.of("cubism.editor-model.undo.group-undo");
    private static final double MIN_TRANSFORM_DETERMINANT = 9.99999993922529e-9;

    private final VerifiedMemberResolver resolver;
    private final String sessionIdentity;
    private final TextureAtlasDataModelCapture capture;
    private final String exactVersion;
    private final String adapterSliceId;
    private final String capabilityId;
    private final Set<String> requiredAliases;
    /** Reports whether an authoring transaction ambient scope is open on the calling thread. */
    private final BooleanSupplier ambientScopeActive;

    private final EditorAuthoringWriter authoringWriter;

    private final IdentityHashMap<Object, Long> revisions = new IdentityHashMap<>();
    private Object directDocument;
    private Object directSource;
    private long directGeneration;

    private boolean projectionReuseEnabled = true;
    private long fullProjectionCount;
    private long outlineExtractionCount;
    private CachedProjection cachedProjection;
    private Object outlineCacheModelSource;
    private Object outlineCacheTextureManager;
    private final Map<String, CachedImageOutline> outlineCache = new HashMap<>();

    VerifiedTextureAtlasLayoutProviderEngine(
            final VerifiedMemberResolver resolver,
            final String sessionIdentity,
            final TextureAtlasDataModelCapture capture,
            final String exactVersion,
            final String adapterSliceId,
            final String capabilityId,
            final Set<String> requiredAliases,
            final BooleanSupplier ambientScopeActive,
            final EditorAuthoringWriter authoringWriter) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.sessionIdentity = requireText(sessionIdentity, "sessionIdentity");
        this.capture = Objects.requireNonNull(capture, "capture");
        this.exactVersion = requireText(exactVersion, "exactVersion");
        this.adapterSliceId = requireText(adapterSliceId, "adapterSliceId");
        this.capabilityId = requireText(capabilityId, "capabilityId");
        this.requiredAliases = Set.copyOf(requiredAliases);
        this.ambientScopeActive = Objects.requireNonNull(ambientScopeActive, "ambientScopeActive");
        this.authoringWriter = authoringWriter;
    }

    Optional<TextureAtlasAuthoringState> current() {
        if (!available()) return Optional.empty();
        final Binding binding = binding();
        if (binding == null) return Optional.empty();
        return Optional.of(currentFor(binding));
    }

    ApplyOutcome apply(final TextureAtlasAuthoringState expected, final TextureAtlasLayoutPlan plan) {
        return applyInternal(expected, plan);
    }

    ApplyOutcome applyVerified(
            final TextureAtlasAuthoringState expected,
            final TextureAtlasAuthoringState verifiedCurrent,
            final TextureAtlasLayoutPlan plan) {
        Objects.requireNonNull(verifiedCurrent, "verifiedCurrent");
        return applyInternal(expected, plan);
    }

    private ApplyOutcome applyInternal(final TextureAtlasAuthoringState expected, final TextureAtlasLayoutPlan plan) {
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(plan, "plan");
        // Fail closed before any native edit, staging, or image work when an ambient scope is open
        // and this provider cannot join it (no writer, kill switch disabled, or group-undo absent).
        if (ambientScopeActive.getAsBoolean() && !canJoinAmbientScope()) {
            return ApplyOutcome.REJECTED;
        }
        if (!available()) return ApplyOutcome.REJECTED;
        final Binding binding = binding();
        if (binding == null || !sameBinding(expected, binding)) return ApplyOutcome.REJECTED;
        final TextureAtlasAuthoringState current = currentFor(binding);
        if (!samePlanningState(expected, current)) return ApplyOutcome.REJECTED;
        if (plan.equals(current.currentPlan())) return ApplyOutcome.NO_CHANGE;

        final Map<String, Object> images = imagesById(binding.textureManager());
        final List<StagedPlacementTransform> placementTransforms = preparePlacementTransforms(plan, images);
        if (placementTransforms == null) return ApplyOutcome.REJECTED;
        final List<Object> staged = stage(plan, images, binding.modelSource(), placementTransforms);
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Object completePack = resolver.invoke("cubism.editor-model.app-controller.complete-pack", app);
        if (authoringWriter != null) {
            final List<Object> beforeAtlases = List.copyOf(atlases(binding.textureManager()));
            final EditorAuthoringWrite write = EditorAuthoringWrite.of(OPERATION_ID, UNDO_LABEL)
                    .subject("texture-atlas:" + binding.modelId())
                    .refusalLabel(UNDO_LABEL)
                    .admit((edit, transactionLabel) -> {
                        final Object undo = resolver.construct(
                                "cubism.texture-atlas.undo.create",
                                UNDO_LABEL,
                                binding.modelSource(),
                                beforeAtlases,
                                staged);
                        resolver.invoke("cubism.texture-atlas.undo.force-redo", undo);
                        resolver.invoke("cubism.texture-atlas.group-undo.add", edit, undo);
                        registerUndoListener(undo, binding, completePack);
                    })
                    .mutate(() -> relinkTextureInputs(binding.modelSource(), binding.textureManager(), true))
                    .verifyApplied(() -> sameAtlases(atlases(binding.textureManager()), staged))
                    .restored(() -> sameAtlases(atlases(binding.textureManager()), beforeAtlases))
                    .refresh(EnumSet.of(
                            EditorRefreshRequirement.MODEL_INSTANCES,
                            EditorRefreshRequirement.CANVAS,
                            EditorRefreshRequirement.MARK_DIRTY))
                    .build();
            try {
                authoringWriter.apply(write);
            } catch (EditorAmbientTransactionRejection rejected) {
                return ApplyOutcome.REJECTED;
            }
            revisions.put(binding.dataModel(), current.revision() + 1);
            cachedProjection = null;
            return ApplyOutcome.APPLIED;
        }
        final Object editMode = resolver.invoke("cubism.editor-model.modeling-document.edit-mode", binding.document());
        final Object groupUndo = resolver.invoke("cubism.editor-model.edit-mode.begin", editMode, UNDO_LABEL);
        boolean completed = false;
        try {
            final Object undo = resolver.construct(
                    "cubism.texture-atlas.undo.create",
                    UNDO_LABEL,
                    binding.modelSource(),
                    atlases(binding.textureManager()),
                    staged);
            resolver.invoke("cubism.texture-atlas.undo.force-redo", undo);
            resolver.invoke("cubism.texture-atlas.group-undo.add", groupUndo, undo);
            registerUndoListener(undo, binding, completePack);
            relinkTextureInputs(binding.modelSource(), binding.textureManager(), true);
            refresh(binding.modelSource(), completePack);
            resolver.invoke("cubism.editor-model.modeling-document.mark-dirty", binding.document());
            completed = true;
        } finally {
            resolver.invoke("cubism.editor-model.edit-mode.end", editMode, Boolean.valueOf(!completed), null);
        }
        revisions.put(binding.dataModel(), current.revision() + 1);
        cachedProjection = null;
        return ApplyOutcome.APPLIED;
    }

    long fullProjectionCount() {
        return fullProjectionCount;
    }

    long outlineExtractionCount() {
        return outlineExtractionCount;
    }

    void setProjectionReuseEnabled(final boolean enabled) {
        this.projectionReuseEnabled = enabled;
        if (!enabled) {
            invalidateCaches();
        }
    }

    private void invalidateCaches() {
        cachedProjection = null;
        outlineCache.clear();
        outlineCacheModelSource = null;
        outlineCacheTextureManager = null;
    }

    private boolean canJoinAmbientScope() {
        if (authoringWriter == null) return false;
        if ("false".equalsIgnoreCase(System.getProperty(AMBIENT_ENVELOPE_JOIN_PROPERTY))) {
            return false;
        }
        return resolver.authorizesFeature(
                EditorEditSessionSelectorContract.ADAPTER_SLICE_ID,
                EditorEditSessionSelectorContract.EDIT_BEGIN_CAPABILITY_ID,
                GROUP_UNDO_REQUIRED);
    }

    private void registerUndoListener(final Object undo, final Binding binding, final Object completePack) {
        final Object listener = resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
            relinkTextureInputs(binding.modelSource(), binding.textureManager(), false);
            refresh(binding.modelSource(), completePack);
            return null;
        });
        final Object listenerAccepted = resolver.invoke("cubism.editor-model.undo.add-listener", undo, listener);
        if (!(listenerAccepted instanceof Boolean accepted) || !accepted) {
            throw new IllegalStateException("Cubism rejected the texture-atlas Undo/Redo refresh listener.");
        }
    }

    private static boolean sameAtlases(final List<?> actual, final List<?> expected) {
        if (actual.size() != expected.size()) return false;
        for (int index = 0; index < actual.size(); index++) {
            if (actual.get(index) != expected.get(index)) return false;
        }
        return true;
    }

    private boolean available() {
        return resolver.isAdmittedCubismVersion(exactVersion)
                && resolver.authorizesFeature(adapterSliceId, capabilityId, requiredAliases);
    }

    private Binding binding() {
        if (capture.isClosed()) {
            invalidateCaches();
            return null;
        }
        final Object dataModel = capture.current().orElse(null);
        // Atlas authoring before its editor window is opened uses the direct binding route.
        // Use the same verified model transaction; no native UI object is needed.
        if (dataModel == null) return directBinding();
        if (!resolver.isInstance("cubism.texture-atlas.data-model.class", dataModel)) return null;
        final Object document = resolver.invoke("cubism.texture-atlas.data-model.document", dataModel);
        final Object source = resolver.invoke("cubism.texture-atlas.data-model.model-source", dataModel);
        if (!resolver.isInstance("cubism.editor-model.modeling-document.class", document) || source == null) {
            return null;
        }
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Object activeDocument =
                app == null ? null : resolver.invoke("cubism.editor-model.app-controller.current-document", app);
        if (activeDocument != document
                || resolver.invoke("cubism.editor-model.modeling-document.model-source", document) != source) {
            return directBinding();
        }
        final Object guid = resolver.invoke("cubism.editor-model.model-source.guid", source);
        final String modelId = text(guid == null ? null : resolver.invoke("cubism.editor-model.guid.value", guid));
        final Object textureManager = resolver.invoke("cubism.texture-atlas.model-source.texture-manager", source);
        if (modelId == null || textureManager == null) return null;
        return new Binding(document, source, dataModel, textureManager, sessionIdentity, modelId);
    }

    private Binding directBinding() {
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Object document =
                app == null ? null : resolver.invoke("cubism.editor-model.app-controller.current-document", app);
        final Object source = resolver.isInstance("cubism.editor-model.modeling-document.class", document)
                ? resolver.invoke("cubism.editor-model.modeling-document.model-source", document)
                : null;
        if (document != directDocument || source != directSource) {
            directDocument = document;
            directSource = source;
            directGeneration++;
        }
        if (source == null) return null;
        final Object guid = resolver.invoke("cubism.editor-model.model-source.guid", source);
        final String modelId = text(guid == null ? null : resolver.invoke("cubism.editor-model.guid.value", guid));
        final Object manager = resolver.invoke("cubism.texture-atlas.model-source.texture-manager", source);
        if (modelId == null || manager == null) return null;
        return new Binding(
                document, source, source, manager, sessionIdentity + ":active-model:" + directGeneration, modelId);
    }

    private TextureAtlasAuthoringState currentFor(final Binding binding) {
        if (binding.modelSource() != outlineCacheModelSource
                || binding.textureManager() != outlineCacheTextureManager) {
            cachedProjection = null;
            outlineCache.clear();
            outlineCacheModelSource = binding.modelSource();
            outlineCacheTextureManager = binding.textureManager();
        }
        final List<?> atlases = atlases(binding.textureManager());
        final Map<String, Object> images = imagesById(binding.textureManager());
        final long revision = revisions.getOrDefault(binding.dataModel(), 0L);
        final boolean contourAuthoring = VerifiedTextureAtlasSelectorContract.profileFor(exactVersion)
                .map(profile -> !profile.nativeInvocationAliases().isEmpty())
                .orElse(false);
        final Map<?, ?> drawableUses = contourAuthoring
                ? TextureAtlasAuthoringOutlines.resolveDrawableUses(resolver, binding.textureManager())
                : null;

        if (!projectionReuseEnabled) {
            return project(binding, revision, contourAuthoring, atlases, images, drawableUses, null);
        }

        final Map<String, ImageOutlineFingerprint> imageFingerprints = new HashMap<>(images.size() * 2);
        final HostFingerprint fingerprint =
                computeHostFingerprint(atlases, images, contourAuthoring, drawableUses, imageFingerprints);
        if (cachedProjection != null && cachedProjection.matches(binding, revision, contourAuthoring, fingerprint)) {
            return cachedProjection.state();
        }
        final TextureAtlasAuthoringState state =
                project(binding, revision, contourAuthoring, atlases, images, drawableUses, imageFingerprints);
        cachedProjection = new CachedProjection(binding, revision, contourAuthoring, fingerprint, state);
        return state;
    }

    private TextureAtlasAuthoringState project(
            final Binding binding,
            final long revision,
            final boolean contourAuthoring,
            final List<?> atlases,
            final Map<String, Object> images,
            final Map<?, ?> drawableUses,
            final Map<String, ImageOutlineFingerprint> imageFingerprints) {
        fullProjectionCount++;
        final List<String> atlasNames = atlases.stream()
                .map(atlas -> text(resolver.invoke("cubism.texture-atlas.atlas.name", atlas)))
                .map(name -> Objects.requireNonNull(name, "Verified texture atlas name is unavailable."))
                .toList();
        final String atlasId = atlases.isEmpty() ? UNCREATED_ATLAS_ID : String.join("\u001f", atlasNames);
        final var pageSizes = atlases.stream()
                .map(atlas -> new dev.turboism.sdk.cubism.textureatlas.TextureAtlasPageSize(
                        integer(resolver.invoke("cubism.texture-atlas.atlas.width", atlas)),
                        integer(resolver.invoke("cubism.texture-atlas.atlas.height", atlas))))
                .toList();
        final int atlasWidth =
                pageSizes.stream().mapToInt(size -> size.width()).max().orElse(DEFAULT_ATLAS_EDGE);
        final int atlasHeight =
                pageSizes.stream().mapToInt(size -> size.height()).max().orElse(DEFAULT_ATLAS_EDGE);
        final Map<Object, Integer> atlasIndexes = new IdentityHashMap<>();
        for (int index = 0; index < atlases.size(); index++) atlasIndexes.put(atlases.get(index), index);

        final Map<String, TextureAtlasLayoutItem> items = new HashMap<>();
        for (Map.Entry<String, Object> image : images.entrySet()) {
            final String id = image.getKey();
            final Object imageObj = image.getValue();
            final int width = integer(resolver.invoke("cubism.texture-atlas.image.width", imageObj));
            final int height = integer(resolver.invoke("cubism.texture-atlas.image.height", imageObj));
            final TextureAtlasOutline outline = contourAuthoring
                    ? resolveImageOutline(id, imageObj, width, height, drawableUses, imageFingerprints)
                    : null;
            items.put(id, new TextureAtlasLayoutItem(id, width, height, outline));
        }

        final List<TextureAtlasPlacement> placements = new ArrayList<>();
        final List<dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlan> polygonPages = new ArrayList<>();
        for (Object atlas : atlases) {
            final int atlasIndex = atlasIndexes.get(atlas);
            final var polygonPlacements =
                    new ArrayList<dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlacement>();
            for (Object entry : list(resolver.invoke("cubism.texture-atlas.atlas.entries", atlas))) {
                if (!resolver.isInstance("cubism.texture-atlas.entry.class", entry)) continue;
                final Object image = resolver.invoke("cubism.texture-atlas.entry.image", entry);
                final String id = imageId(image);
                final TextureAtlasLayoutItem item = items.get(id);
                if (item == null) continue;
                final Object transform = resolver.invoke("cubism.texture-atlas.entry.transform", entry);
                if (!resolver.isInstance("cubism.texture-atlas.affine.class", transform)) {
                    throw new IllegalStateException("Verified texture atlas transform is unavailable.");
                }
                final AffineTransform affine = (AffineTransform) transform;
                final java.awt.geom.Rectangle2D bounds = affine.createTransformedShape(
                                new java.awt.geom.Rectangle2D.Double(0, 0, item.width(), item.height()))
                        .getBounds2D();
                final double scale = Math.sqrt(Math.abs(affine.getDeterminant()));
                polygonPlacements.add(new dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlacement(
                        id,
                        affine.getTranslateX(),
                        affine.getTranslateY(),
                        Math.toDegrees(Math.atan2(affine.getShearY(), affine.getScaleX())),
                        scale));
                final boolean axisAligned = (Math.abs(affine.getShearX()) < 1e-6 && Math.abs(affine.getShearY()) < 1e-6)
                        || (Math.abs(affine.getScaleX()) < 1e-6 && Math.abs(affine.getScaleY()) < 1e-6);
                if (bounds.getMinX() < 0 || bounds.getMinY() < 0 || !axisAligned) continue;
                placements.add(new TextureAtlasPlacement(
                        id,
                        atlasIndex,
                        rounded(bounds.getMinX()),
                        rounded(bounds.getMinY()),
                        Math.max(1, rounded(bounds.getWidth())),
                        Math.max(1, rounded(bounds.getHeight())),
                        Math.abs(affine.getScaleX()) < 1e-9 && Math.abs(affine.getScaleY()) < 1e-9));
            }
            polygonPages.add(new dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlan(
                    pageSizes.get(atlasIndex).width(),
                    pageSizes.get(atlasIndex).height(),
                    1D,
                    polygonPlacements,
                    List.of(),
                    dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutBackend.AUTO,
                    Map.of()));
        }

        // Snapshot plans preserve the issued transforms even when raw image rectangles overlap.
        placements.sort(Comparator.comparing(TextureAtlasPlacement::textureId));
        final TextureAtlasLayoutConstraints constraints =
                new TextureAtlasLayoutConstraints(atlasWidth, atlasHeight, 0, 0, DEFAULT_MAX_ATLAS_COUNT, true, true);
        return new TextureAtlasAuthoringState(
                binding.documentId(),
                binding.modelId(),
                atlasId,
                revision,
                constraints,
                List.copyOf(items.values()).stream()
                        .sorted(Comparator.comparing(TextureAtlasLayoutItem::textureId))
                        .toList(),
                snapshotPlan(atlasWidth, atlasHeight, atlasNames, placements, pageSizes, polygonPages));
    }

    private TextureAtlasOutline resolveImageOutline(
            final String id,
            final Object image,
            final int width,
            final int height,
            final Map<?, ?> drawableUses,
            final Map<String, ImageOutlineFingerprint> imageFingerprints) {
        final ImageOutlineFingerprint fp = imageFingerprints == null ? null : imageFingerprints.get(id);
        if (projectionReuseEnabled && fp != null) {
            final CachedImageOutline cached = outlineCache.get(id);
            if (cached != null
                    && cached.image() == image
                    && cached.fingerprint().equals(fp)) {
                return cached.outline();
            }
        }
        outlineExtractionCount++;
        final TextureAtlasOutline outline =
                TextureAtlasAuthoringOutlines.read(resolver, drawableUses, image, width, height);
        if (projectionReuseEnabled && fp != null) {
            outlineCache.put(id, new CachedImageOutline(image, fp, outline));
        }
        return outline;
    }

    private HostFingerprint computeHostFingerprint(
            final List<?> atlases,
            final Map<String, Object> images,
            final boolean contourAuthoring,
            final Map<?, ?> drawableUses,
            final Map<String, ImageOutlineFingerprint> imageFingerprints) {
        final Hasher h = new Hasher();
        h.mixInt(atlases.size());
        int totalEntries = 0;
        final double[] matrix = new double[6];
        for (Object atlas : atlases) {
            h.mixInt(System.identityHashCode(atlas));
            final String name = text(resolver.invoke("cubism.texture-atlas.atlas.name", atlas));
            h.mixString(name);
            h.mixInt(integer(resolver.invoke("cubism.texture-atlas.atlas.width", atlas)));
            h.mixInt(integer(resolver.invoke("cubism.texture-atlas.atlas.height", atlas)));
            final List<?> entries = list(resolver.invoke("cubism.texture-atlas.atlas.entries", atlas));
            h.mixInt(entries.size());
            for (Object entry : entries) {
                if (!resolver.isInstance("cubism.texture-atlas.entry.class", entry)) continue;
                totalEntries++;
                final Object entryImage = resolver.invoke("cubism.texture-atlas.entry.image", entry);
                h.mixInt(System.identityHashCode(entryImage));
                h.mixString(imageId(entryImage));
                final Object transform = resolver.invoke("cubism.texture-atlas.entry.transform", entry);
                if (resolver.isInstance("cubism.texture-atlas.affine.class", transform)) {
                    ((AffineTransform) transform).getMatrix(matrix);
                    for (double m : matrix) {
                        h.mixLong(Double.doubleToRawLongBits(m));
                    }
                } else {
                    h.mixInt(System.identityHashCode(transform));
                }
            }
        }

        final List<String> sortedIds = new ArrayList<>(images.keySet());
        sortedIds.sort(Comparator.naturalOrder());
        h.mixInt(sortedIds.size());
        for (String id : sortedIds) {
            final Object image = images.get(id);
            final int width = integer(resolver.invoke("cubism.texture-atlas.image.width", image));
            final int height = integer(resolver.invoke("cubism.texture-atlas.image.height", image));
            h.mixString(id);
            h.mixInt(System.identityHashCode(image));
            h.mixInt(width);
            h.mixInt(height);
            if (contourAuthoring) {
                final ImageOutlineFingerprint imgFp =
                        computeImageOutlineFingerprint(image, width, height, drawableUses, matrix);
                imageFingerprints.put(id, imgFp);
                h.mixLong(imgFp.hashA());
                h.mixLong(imgFp.hashB());
                h.mixInt(imgFp.sourceCount());
            }
        }
        return new HostFingerprint(h.a, h.b, atlases.size(), totalEntries, sortedIds.size());
    }

    private ImageOutlineFingerprint computeImageOutlineFingerprint(
            final Object image,
            final int width,
            final int height,
            final Map<?, ?> drawableUses,
            final double[] matrixScratch) {
        final Hasher h = new Hasher();
        h.mixInt(width);
        h.mixInt(height);
        if (drawableUses == null) {
            h.mixInt(0);
            return new ImageOutlineFingerprint(h.a, h.b, 0, width, height);
        }
        try {
            final Object guid = resolver.invoke("cubism.texture-atlas.image.guid", image);
            final Object rawTransform = resolver.invoke("cubism.texture-atlas.image.local-to-canvas", image);
            if (rawTransform instanceof AffineTransform affine) {
                affine.getMatrix(matrixScratch);
                for (double m : matrixScratch) {
                    h.mixLong(Double.doubleToRawLongBits(m));
                }
            } else {
                h.mixInt(System.identityHashCode(rawTransform));
            }
            if (!(drawableUses.get(guid) instanceof Iterable<?> sources)) {
                h.mixInt(-1);
                return new ImageOutlineFingerprint(h.a, h.b, 0, width, height);
            }
            // Order-independent mix across sources because drawable-uses values are often Sets.
            long sumA = 0L;
            long xorB = 0L;
            int sourceCount = 0;
            for (Object source : sources) {
                sourceCount++;
                final Hasher sh = new Hasher();
                sh.mixInt(System.identityHashCode(source));
                final boolean isArtMesh = resolver.isInstance("cubism.editor-model.art-mesh-source.class", source);
                sh.mixInt(isArtMesh ? 1 : 0);
                if (isArtMesh) {
                    final Object positions = resolver.invoke("cubism.editor-model.art-mesh-source.positions", source);
                    final Object indices = resolver.invoke("cubism.editor-model.art-mesh-source.indices", source);
                    if (positions instanceof float[] xy) {
                        sh.mixInt(xy.length);
                        for (float f : xy) {
                            sh.mixInt(Float.floatToRawIntBits(f));
                        }
                    } else {
                        sh.mixInt(-1);
                    }
                    if (indices instanceof int[] tris) {
                        sh.mixInt(tris.length);
                        for (int idx : tris) {
                            sh.mixInt(idx);
                        }
                    } else {
                        sh.mixInt(-1);
                    }
                }
                sumA += sh.a;
                xorB ^= sh.b;
            }
            h.mixInt(sourceCount);
            h.mixLong(sumA);
            h.mixLong(xorB);
            return new ImageOutlineFingerprint(h.a, h.b, sourceCount, width, height);
        } catch (RuntimeException unavailable) {
            h.mixInt(0x7F1E2D3C);
            return new ImageOutlineFingerprint(h.a, h.b, -1, width, height);
        }
    }

    private static TextureAtlasLayoutPlan snapshotPlan(
            int width,
            int height,
            List<String> names,
            List<TextureAtlasPlacement> rectangles,
            List<dev.turboism.sdk.cubism.textureatlas.TextureAtlasPageSize> sizes,
            List<dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlan> polygons) {
        // The plan contract requires a page even before the model has an atlas. This
        // empty planning canvas is read-only; apply stages the actual output pages in
        // the same Undo transaction as their placements, without native initial packing.
        if (sizes.isEmpty()) return new TextureAtlasLayoutPlan(width, height, 1, List.of());
        try {
            if (rectangles.size()
                    != polygons.stream()
                            .mapToInt(page -> page.placements().size())
                            .sum()) {
                throw new IllegalArgumentException("Image origins extend outside their pages.");
            }
            return new TextureAtlasLayoutPlan(
                    width,
                    height,
                    names.size(),
                    names,
                    rectangles,
                    1D,
                    sizes.stream().distinct().count() == 1 ? List.of() : sizes);
        } catch (IllegalArgumentException overlappingBounds) {
            return new TextureAtlasLayoutPlan(width, height, names.size(), names, List.of(), 1D, sizes, polygons);
        }
    }

    private List<StagedPlacementTransform> preparePlacementTransforms(
            final TextureAtlasLayoutPlan plan, final Map<String, Object> images) {
        final List<StagedPlacementTransform> transforms =
                new ArrayList<>(plan.placements().size());
        for (TextureAtlasPlacement placement : plan.placements()) {
            final Object image = images.get(placement.textureId());
            if (image == null || placement.pageIndex() >= plan.pageCount()) {
                throw new IllegalStateException("Texture atlas plan references an unavailable verified image.");
            }
            final int srcWidth = integer(resolver.invoke("cubism.texture-atlas.image.width", image));
            final int srcHeight = integer(resolver.invoke("cubism.texture-atlas.image.height", image));
            if (srcWidth < 1 || srcHeight < 1) {
                return null;
            }
            final boolean translationOnly =
                    !placement.rotated() && placement.width() == srcWidth && placement.height() == srcHeight;
            final AffineTransform transform = placement.rotated()
                    ? new AffineTransform(
                            0.0,
                            (double) placement.height() / srcWidth,
                            -((double) placement.width() / srcHeight),
                            0.0,
                            (double) placement.x() + placement.width(),
                            placement.y())
                    : new AffineTransform(
                            (double) placement.width() / srcWidth,
                            0.0,
                            0.0,
                            (double) placement.height() / srcHeight,
                            placement.x(),
                            placement.y());
            if (!isValidTransform(transform)) {
                return null;
            }
            transforms.add(new StagedPlacementTransform(placement, image, transform, translationOnly));
        }
        return transforms;
    }

    private static boolean isValidTransform(final AffineTransform transform) {
        final double[] matrix = new double[6];
        transform.getMatrix(matrix);
        for (double component : matrix) {
            if (!Double.isFinite(component)) return false;
        }
        final double determinant = transform.getDeterminant();
        return Double.isFinite(determinant) && determinant > MIN_TRANSFORM_DETERMINANT;
    }

    private List<Object> stage(
            final TextureAtlasLayoutPlan plan,
            final Map<String, Object> images,
            final Object modelSource,
            final List<StagedPlacementTransform> placementTransforms) {
        final List<Object> atlases = new ArrayList<>(plan.pageCount());
        for (int index = 0; index < plan.pageCount(); index++) {
            atlases.add(resolver.construct(
                    "cubism.texture-atlas.atlas.create",
                    modelSource,
                    pageName(plan, index),
                    plan.pageSize(index).width(),
                    plan.pageSize(index).height()));
        }
        for (int pageIndex = 0; pageIndex < plan.polygonPages().size(); pageIndex++) {
            for (var placement : plan.polygonPages().get(pageIndex).placements()) {
                final Object image = images.get(placement.textureId());
                if (image == null) throw new IllegalStateException("Polygon plan references an unavailable image.");
                final Object affine = resolver.construct("cubism.texture-atlas.affine.create");
                resolver.invoke(
                        "cubism.texture-atlas.affine.translate", affine, (float) placement.x(), (float) placement.y());
                if (affine instanceof AffineTransform transform) {
                    if (placement.angleDeg() != 0.0) {
                        transform.rotate(Math.toRadians(placement.angleDeg()));
                    }
                    if (placement.scale() != 1.0) {
                        transform.scale(placement.scale(), placement.scale());
                    }
                }
                final Object atlas = atlases.get(pageIndex);
                final Object entry = resolver.construct(
                        "cubism.texture-atlas.entry.create",
                        atlas,
                        resolver.invoke("cubism.texture-atlas.image.guid", image),
                        affine);
                append(resolver.invoke("cubism.texture-atlas.atlas.entries", atlas), entry);
            }
        }
        for (StagedPlacementTransform stagedPlacement : placementTransforms) {
            final TextureAtlasPlacement placement = stagedPlacement.placement();
            final Object affine = resolver.construct("cubism.texture-atlas.affine.create");
            if (stagedPlacement.translationOnly()) {
                resolver.invoke(
                        "cubism.texture-atlas.affine.translate", affine, (float) placement.x(), (float) placement.y());
            } else {
                if (!(affine instanceof AffineTransform target)) {
                    throw new IllegalStateException("Verified texture atlas transform is unavailable.");
                }
                target.setTransform(stagedPlacement.transform());
            }
            final Object atlas = atlases.get(placement.pageIndex());
            final Object entry = resolver.construct(
                    "cubism.texture-atlas.entry.create",
                    atlas,
                    resolver.invoke("cubism.texture-atlas.image.guid", stagedPlacement.image()),
                    affine);
            append(resolver.invoke("cubism.texture-atlas.atlas.entries", atlas), entry);
        }
        // Native editor confirmation generates the atlas bitmap before registering
        // its Undo. Merely replacing entries leaves a page awaiting confirmation.
        // Generate detached pages first so a failure cannot replace the old atlas.
        for (Object atlas : atlases) {
            resolver.invoke("cubism.texture-atlas.atlas.update-texture", atlas, Boolean.TRUE, Boolean.TRUE, null);
        }
        return List.copyOf(atlases);
    }

    private static String pageName(final TextureAtlasLayoutPlan plan, final int index) {
        return plan.pageNames().isEmpty()
                ? "Turboism Atlas " + (index + 1)
                : plan.pageNames().get(index);
    }

    /**
     * Returns every native texture image. A layout apply replaces the native atlas collection, so
     * omitting an image from the public state would otherwise delete a still-atlased image merely
     * because its drawable-use index is temporarily empty.
     */
    private Map<String, Object> imagesById(final Object textureManager) {
        final Map<String, Object> result = new HashMap<>();
        for (Object image : list(resolver.invoke("cubism.texture-atlas.texture-manager.images", textureManager))) {
            final String id = imageId(image);
            if (id != null) result.put(id, image);
        }
        return result;
    }

    private List<?> atlases(final Object textureManager) {
        return list(resolver.invoke("cubism.texture-atlas.texture-manager.atlases", textureManager));
    }

    private void relinkTextureInputs(final Object modelSource, final Object textureManager, final boolean selectAtlas) {
        final Object helper = resolver.readStaticField("cubism.texture-atlas.texture-input-relink.helper-instance");
        resolver.invoke("cubism.texture-atlas.texture-input-relink.rebuild", helper, modelSource);
        resolver.invokeStatic("cubism.editor-model.model-source.verify", modelSource, Boolean.TRUE, null, 2, null);
        // Undo/Redo must retain a later raw-image display selection. Forcing atlas mode
        // can leave current inputs pointing at removed pages when creation is undone next.
        resolver.invoke(
                !selectAtlas
                        ? "cubism.texture-atlas.texture-manager.reinit-input"
                        : "cubism.texture-atlas.texture-manager.change-input-to-atlas",
                textureManager);
    }

    private void refresh(final Object modelSource, final Object completePack) {
        resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
        resolver.invoke("cubism.editor-model.complete-pack.repaint-canvas", completePack, Boolean.TRUE);
    }

    private String imageId(final Object image) {
        if (!resolver.isInstance("cubism.texture-atlas.image.class", image)) return null;
        final Object guid = resolver.invoke("cubism.texture-atlas.image.guid", image);
        return text(guid == null ? null : resolver.invoke("cubism.editor-model.guid.value", guid));
    }

    private boolean sameBinding(final TextureAtlasAuthoringState expected, final Binding current) {
        return expected.documentId().equals(current.documentId())
                && expected.modelId().equals(current.modelId());
    }

    private static boolean samePlanningState(
            final TextureAtlasAuthoringState expected, final TextureAtlasAuthoringState current) {
        return expected.atlasId().equals(current.atlasId())
                && expected.revision() == current.revision()
                && expected.constraints().equals(current.constraints())
                && expected.items().equals(current.items())
                && expected.currentPlan().equals(current.currentPlan());
    }

    private static int rounded(final double value) {
        if (!Double.isFinite(value) || value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
            throw new IllegalStateException("Texture atlas translation is outside the supported range.");
        }
        return (int) Math.round(value);
    }

    private static int integer(final Object value) {
        if (!(value instanceof Number number))
            throw new IllegalStateException("Verified texture atlas number is unavailable.");
        return number.intValue();
    }

    private static List<?> list(final Object value) {
        if (!(value instanceof List<?> list))
            throw new IllegalStateException("Verified texture atlas list is unavailable.");
        return list;
    }

    private static Map<?, ?> map(final Object value) {
        if (!(value instanceof Map<?, ?> map))
            throw new IllegalStateException("Verified texture atlas usage map is unavailable.");
        return map;
    }

    // instanceof List<?> verifies the host atlas list before appending entry.
    @SuppressWarnings("unchecked")
    private static void append(final Object value, final Object entry) {
        if (!(value instanceof List<?> list)) {
            throw new IllegalStateException("Verified texture atlas list is unavailable.");
        }
        ((List<Object>) list).add(entry);
    }

    private static String text(final Object value) {
        if (!(value instanceof String text)) return null;
        final String normalized = text.strip();
        return normalized.isEmpty() ? null : normalized;
    }

    private static String requireText(final String value, final String name) {
        final String normalized = text(Objects.requireNonNull(value, name));
        if (normalized == null) throw new IllegalArgumentException(name + " must not be blank");
        return normalized;
    }

    private record StagedPlacementTransform(
            TextureAtlasPlacement placement, Object image, AffineTransform transform, boolean translationOnly) {}

    private record Binding(
            Object document,
            Object modelSource,
            Object dataModel,
            Object textureManager,
            String documentId,
            String modelId) {
        boolean sameHostObjects(final Binding other) {
            return document == other.document
                    && modelSource == other.modelSource
                    && dataModel == other.dataModel
                    && textureManager == other.textureManager
                    && documentId.equals(other.documentId)
                    && modelId.equals(other.modelId);
        }
    }

    private record HostFingerprint(long hashA, long hashB, int atlasCount, int totalEntries, int imageCount) {}

    private record ImageOutlineFingerprint(long hashA, long hashB, int sourceCount, int width, int height) {}

    private record CachedImageOutline(Object image, ImageOutlineFingerprint fingerprint, TextureAtlasOutline outline) {}

    private record CachedProjection(
            Binding binding,
            long revision,
            boolean contourAuthoring,
            HostFingerprint fingerprint,
            TextureAtlasAuthoringState state) {
        boolean matches(
                final Binding currentBinding,
                final long currentRevision,
                final boolean currentContourAuthoring,
                final HostFingerprint currentFingerprint) {
            return revision == currentRevision
                    && contourAuthoring == currentContourAuthoring
                    && binding.sameHostObjects(currentBinding)
                    && fingerprint.equals(currentFingerprint);
        }
    }

    private static final class Hasher {
        long a = 0x9E3779B97F4A7C15L;
        long b = 0xBF58476D1CE4E5B9L;

        void mixInt(final int value) {
            a = (a ^ value) * 0x100000001B3L;
            b = Long.rotateLeft(b ^ (value * 0x9E3779B185EBCA87L), 27) * 0x94D049BB133111EBL;
        }

        void mixLong(final long value) {
            a = (a ^ value) * 0x100000001B3L;
            b = Long.rotateLeft(b ^ (value * 0x9E3779B185EBCA87L), 31) * 0x94D049BB133111EBL;
        }

        void mixString(final String value) {
            if (value == null) {
                mixInt(-1);
                return;
            }
            mixInt(value.length());
            for (int i = 0; i < value.length(); i++) {
                mixInt(value.charAt(i));
            }
        }
    }
}
