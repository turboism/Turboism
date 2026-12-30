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
import java.lang.ref.WeakReference;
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
    private final Object cacheLock = new Object();
    private final Map<String, CachedOutline> outlineCache = new HashMap<>();
    private final Runnable captureInvalidationListener = this::invalidateCache;
    private WeakReference<Object> cachedModelSource = new WeakReference<>(null);
    private WeakReference<Object> cachedTextureManager = new WeakReference<>(null);
    private long cacheEpoch;
    private Object directDocument;
    private Object directSource;
    private long directGeneration;

    private boolean projectionReuseEnabled = true;
    private long fullProjectionCount;
    private long outlineExtractionCount;
    private CachedProjection cachedProjection;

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
        this.capture.addInvalidationListener(captureInvalidationListener);
    }

    Optional<TextureAtlasAuthoringState> current() {
        if (!available()) return Optional.empty();
        final Binding binding = binding();
        if (binding == null) return Optional.empty();
        return Optional.of(currentFor(binding, imagesById(binding.textureManager())));
    }

    Optional<PreparedApply> prepareApply() {
        if (!available()) return Optional.empty();
        final Binding binding = binding();
        if (binding == null) return Optional.empty();
        final Map<String, ImageEntry> images = imagesById(binding.textureManager());
        return Optional.of(new PreparedApply(binding, currentFor(binding, images), images));
    }

    ApplyOutcome applyPrepared(final PreparedApply prepared, final TextureAtlasLayoutPlan plan) {
        Objects.requireNonNull(prepared, "prepared");
        Objects.requireNonNull(plan, "plan");
        if (!projectionReuseEnabled) {
            return apply(prepared.state(), plan);
        }
        if (ambientScopeActive.getAsBoolean() && !canJoinAmbientScope()) {
            return ApplyOutcome.REJECTED;
        }
        if (!available()) return ApplyOutcome.REJECTED;
        final Binding liveBinding = binding();
        if (liveBinding == null
                || !sameLiveBinding(prepared.binding(), liveBinding)
                || revisions.getOrDefault(liveBinding.dataModel(), 0L)
                        != prepared.state().revision()) {
            return ApplyOutcome.REJECTED;
        }
        return applyValidated(liveBinding, prepared.state(), plan, prepared.images());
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
        final Map<String, ImageEntry> images = imagesById(binding.textureManager());
        final TextureAtlasAuthoringState current = currentFor(binding, images);
        if (!samePlanningState(expected, current)) return ApplyOutcome.REJECTED;
        return applyValidated(binding, current, plan, images);
    }

    private ApplyOutcome applyValidated(
            final Binding binding,
            final TextureAtlasAuthoringState current,
            final TextureAtlasLayoutPlan plan,
            final Map<String, ImageEntry> images) {
        if (plan.equals(current.currentPlan())) return ApplyOutcome.NO_CHANGE;

        final List<StagedPlacementTransform> placementTransforms = preparePlacementTransforms(plan, current, images);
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
            invalidateProjectionCache();
            pruneOutlineCache(images.keySet());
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
        invalidateProjectionCache();
        pruneOutlineCache(images.keySet());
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
            invalidateCache();
        }
    }

    void deactivate() {
        capture.removeInvalidationListener(captureInvalidationListener);
        invalidateCache();
    }

    void invalidateCache() {
        synchronized (cacheLock) {
            cacheEpoch++;
            cachedProjection = null;
            outlineCache.clear();
            cachedModelSource = new WeakReference<>(null);
            cachedTextureManager = new WeakReference<>(null);
        }
    }

    private void invalidateProjectionCache() {
        synchronized (cacheLock) {
            cachedProjection = null;
        }
    }

    int cachedOutlineCountForTest() {
        synchronized (cacheLock) {
            return outlineCache.size();
        }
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
            invalidateCache();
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
            invalidateCache();
        }
        if (source == null) return null;
        final Object guid = resolver.invoke("cubism.editor-model.model-source.guid", source);
        final String modelId = text(guid == null ? null : resolver.invoke("cubism.editor-model.guid.value", guid));
        final Object manager = resolver.invoke("cubism.texture-atlas.model-source.texture-manager", source);
        if (modelId == null || manager == null) return null;
        return new Binding(
                document, source, source, manager, sessionIdentity + ":active-model:" + directGeneration, modelId);
    }

    private TextureAtlasAuthoringState currentFor(final Binding binding, final Map<String, ImageEntry> images) {
        final long projectionEpoch = prepareCacheForBinding(binding);
        final List<?> atlases = atlases(binding.textureManager());
        final long revision = revisions.getOrDefault(binding.dataModel(), 0L);
        final boolean contourAuthoring = VerifiedTextureAtlasSelectorContract.profileFor(exactVersion)
                .map(profile -> !profile.nativeInvocationAliases().isEmpty())
                .orElse(false);
        final Map<?, ?> drawableUses = contourAuthoring
                ? TextureAtlasAuthoringOutlines.drawableUses(resolver, binding.textureManager())
                : null;

        if (!projectionReuseEnabled) {
            return project(binding, revision, contourAuthoring, atlases, images, drawableUses, null, projectionEpoch)
                    .state();
        }

        final CachedProjection candidate;
        synchronized (cacheLock) {
            candidate = (cacheEpoch == projectionEpoch
                            && cachedProjection != null
                            && cachedProjection.matchesHeader(binding, revision, contourAuthoring))
                    ? cachedProjection
                    : null;
        }
        if (candidate != null) {
            final Map<String, TextureAtlasAuthoringOutlines.OutlineInputs> inspectedInputs =
                    contourAuthoring ? new HashMap<>(images.size() * 2) : null;
            final HostFingerprint fingerprint =
                    computeHostFingerprint(atlases, images, contourAuthoring, drawableUses, inspectedInputs);
            if (candidate.fingerprint().equals(fingerprint)) {
                return candidate.state();
            }
            final ProjectionResult projected = project(
                    binding,
                    revision,
                    contourAuthoring,
                    atlases,
                    images,
                    drawableUses,
                    inspectedInputs,
                    projectionEpoch);
            synchronized (cacheLock) {
                if (cacheEpoch == projectionEpoch) {
                    cachedProjection =
                            new CachedProjection(binding, revision, contourAuthoring, fingerprint, projected.state());
                }
            }
            return projected.state();
        }

        final ProjectionResult projected =
                project(binding, revision, contourAuthoring, atlases, images, drawableUses, null, projectionEpoch);
        synchronized (cacheLock) {
            if (cacheEpoch == projectionEpoch) {
                cachedProjection = new CachedProjection(
                        binding, revision, contourAuthoring, projected.fingerprint(), projected.state());
            }
        }
        return projected.state();
    }

    private ProjectionResult project(
            final Binding binding,
            final long revision,
            final boolean contourAuthoring,
            final List<?> atlases,
            final Map<String, ImageEntry> images,
            final Map<?, ?> drawableUses,
            final Map<String, TextureAtlasAuthoringOutlines.OutlineInputs> inspectedInputs,
            final long projectionEpoch) {
        fullProjectionCount++;
        final boolean computeFingerprint = projectionReuseEnabled && inspectedInputs == null;
        final Hasher h = computeFingerprint ? new Hasher() : null;

        final List<String> sortedIds = new ArrayList<>(images.keySet());
        sortedIds.sort(Comparator.naturalOrder());
        if (h != null) {
            h.mixInt(sortedIds.size());
        }
        final Map<String, TextureAtlasLayoutItem> items = new HashMap<>(images.size() * 2);
        final List<TextureAtlasLayoutItem> orderedItems = new ArrayList<>(sortedIds.size());
        final IdentityHashMap<Object, String> imageIdsByObj = new IdentityHashMap<>(images.size());
        for (String imageId : sortedIds) {
            final ImageEntry entry = images.get(imageId);
            final Object imageObj = entry.image();
            imageIdsByObj.put(imageObj, imageId);
            final TextureAtlasAuthoringOutlines.OutlineInputs preInspected =
                    inspectedInputs != null ? inspectedInputs.get(imageId) : null;
            final int width = preInspected != null
                    ? preInspected.width()
                    : integer(resolver.invoke("cubism.texture-atlas.image.width", imageObj));
            final int height = preInspected != null
                    ? preInspected.height()
                    : integer(resolver.invoke("cubism.texture-atlas.image.height", imageObj));
            final TextureAtlasAuthoringOutlines.OutlineInputs inputs = contourAuthoring
                    ? (inspectedInputs != null
                            ? preInspected
                            : TextureAtlasAuthoringOutlines.inspectWithGuid(
                                    resolver, drawableUses, imageObj, entry.guid(), width, height))
                    : null;
            if (h != null) {
                h.mixString(imageId);
                h.mixInt(System.identityHashCode(imageObj));
                h.mixInt(width);
                h.mixInt(height);
                if (contourAuthoring) {
                    mixOutlineFingerprint(h, inputs);
                }
            }
            final TextureAtlasOutline outline =
                    contourAuthoring ? resolveOutlineFromInputs(imageId, inputs, projectionEpoch) : null;
            final TextureAtlasLayoutItem item = new TextureAtlasLayoutItem(imageId, width, height, outline);
            items.put(imageId, item);
            orderedItems.add(item);
        }
        if (contourAuthoring && projectionReuseEnabled) {
            pruneOutlineCache(images.keySet());
        }

        final List<String> atlasNames = new ArrayList<>(atlases.size());
        final List<dev.turboism.sdk.cubism.textureatlas.TextureAtlasPageSize> pageSizes =
                new ArrayList<>(atlases.size());
        int atlasWidth = 0;
        int atlasHeight = 0;
        final List<TextureAtlasPlacement> placements = new ArrayList<>();
        final List<dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlan> polygonPages =
                new ArrayList<>(atlases.size());
        int totalEntries = 0;
        final double[] matrix = h != null ? new double[6] : null;
        if (h != null) {
            h.mixInt(atlases.size());
        }
        for (int atlasIndex = 0; atlasIndex < atlases.size(); atlasIndex++) {
            final Object atlas = atlases.get(atlasIndex);
            final String atlasName = Objects.requireNonNull(
                    text(resolver.invoke("cubism.texture-atlas.atlas.name", atlas)),
                    "Verified texture atlas name is unavailable.");
            final int pageWidth = integer(resolver.invoke("cubism.texture-atlas.atlas.width", atlas));
            final int pageHeight = integer(resolver.invoke("cubism.texture-atlas.atlas.height", atlas));
            atlasNames.add(atlasName);
            pageSizes.add(new dev.turboism.sdk.cubism.textureatlas.TextureAtlasPageSize(pageWidth, pageHeight));
            if (pageWidth > atlasWidth) atlasWidth = pageWidth;
            if (pageHeight > atlasHeight) atlasHeight = pageHeight;

            final List<?> entries = list(resolver.invoke("cubism.texture-atlas.atlas.entries", atlas));
            if (h != null) {
                h.mixInt(System.identityHashCode(atlas));
                h.mixString(atlasName);
                h.mixInt(pageWidth);
                h.mixInt(pageHeight);
                h.mixInt(entries.size());
            }
            final var polygonPlacements =
                    new ArrayList<dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlacement>(entries.size());
            for (Object entry : entries) {
                if (!resolver.isInstance("cubism.texture-atlas.entry.class", entry)) continue;
                totalEntries++;
                final Object image = resolver.invoke("cubism.texture-atlas.entry.image", entry);
                String id = imageIdsByObj.get(image);
                if (id == null) {
                    id = imageId(image);
                }
                final Object transform = resolver.invoke("cubism.texture-atlas.entry.transform", entry);
                final boolean validAffine = resolver.isInstance("cubism.texture-atlas.affine.class", transform);
                if (h != null) {
                    h.mixInt(System.identityHashCode(image));
                    h.mixString(id);
                    if (validAffine) {
                        ((AffineTransform) transform).getMatrix(matrix);
                        for (double m : matrix) {
                            h.mixLong(Double.doubleToRawLongBits(m));
                        }
                    } else {
                        h.mixInt(System.identityHashCode(transform));
                    }
                }
                final TextureAtlasLayoutItem item = items.get(id);
                if (item == null) continue;
                if (!validAffine) {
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
                    pageWidth,
                    pageHeight,
                    1D,
                    polygonPlacements,
                    List.of(),
                    dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutBackend.AUTO,
                    Map.of()));
        }

        final String atlasId = atlases.isEmpty() ? UNCREATED_ATLAS_ID : String.join("\u001f", atlasNames);
        if (atlases.isEmpty()) {
            atlasWidth = DEFAULT_ATLAS_EDGE;
            atlasHeight = DEFAULT_ATLAS_EDGE;
        }
        // Snapshot plans preserve the issued transforms even when raw image rectangles overlap.
        placements.sort(Comparator.comparing(TextureAtlasPlacement::textureId));
        final TextureAtlasLayoutConstraints constraints =
                new TextureAtlasLayoutConstraints(atlasWidth, atlasHeight, 0, 0, DEFAULT_MAX_ATLAS_COUNT, true, true);
        final TextureAtlasAuthoringState state = new TextureAtlasAuthoringState(
                binding.documentId(),
                binding.modelId(),
                atlasId,
                revision,
                constraints,
                List.copyOf(orderedItems),
                snapshotPlan(atlasWidth, atlasHeight, atlasNames, placements, pageSizes, polygonPages));
        final HostFingerprint fingerprint =
                h != null ? new HostFingerprint(h.a, h.b, atlases.size(), totalEntries, sortedIds.size()) : null;
        return new ProjectionResult(state, fingerprint);
    }

    private HostFingerprint computeHostFingerprint(
            final List<?> atlases,
            final Map<String, ImageEntry> images,
            final boolean contourAuthoring,
            final Map<?, ?> drawableUses,
            final Map<String, TextureAtlasAuthoringOutlines.OutlineInputs> inspectedInputs) {
        final Hasher h = new Hasher();
        final List<String> sortedIds = new ArrayList<>(images.keySet());
        sortedIds.sort(Comparator.naturalOrder());
        h.mixInt(sortedIds.size());
        final IdentityHashMap<Object, String> imageIdsByObj = new IdentityHashMap<>(images.size());
        for (String id : sortedIds) {
            final ImageEntry entry = images.get(id);
            final Object image = entry.image();
            imageIdsByObj.put(image, id);
            final int width = integer(resolver.invoke("cubism.texture-atlas.image.width", image));
            final int height = integer(resolver.invoke("cubism.texture-atlas.image.height", image));
            h.mixString(id);
            h.mixInt(System.identityHashCode(image));
            h.mixInt(width);
            h.mixInt(height);
            if (contourAuthoring) {
                final TextureAtlasAuthoringOutlines.OutlineInputs inputs =
                        TextureAtlasAuthoringOutlines.inspectWithGuid(
                                resolver, drawableUses, image, entry.guid(), width, height);
                if (inputs != null) {
                    inspectedInputs.put(id, inputs);
                }
                mixOutlineFingerprint(h, inputs);
            }
        }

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
                String entryImageId = imageIdsByObj.get(entryImage);
                if (entryImageId == null) {
                    entryImageId = imageId(entryImage);
                }
                h.mixInt(System.identityHashCode(entryImage));
                h.mixString(entryImageId);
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
        return new HostFingerprint(h.a, h.b, atlases.size(), totalEntries, sortedIds.size());
    }

    private static void mixOutlineFingerprint(
            final Hasher h, final TextureAtlasAuthoringOutlines.OutlineInputs inputs) {
        if (inputs != null) {
            final TextureAtlasAuthoringOutlines.OutlineFingerprint fp = inputs.fingerprint();
            h.mixLong(fp.hashA());
            h.mixLong(fp.hashB());
            h.mixInt(fp.sourceCount());
            h.mixLong(fp.totalPositions());
            h.mixLong(fp.totalIndices());
        } else {
            h.mixInt(-1);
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
        final List<String> uniqueNames = deduplicatePageNames(names);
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
                    uniqueNames.size(),
                    uniqueNames,
                    rectangles,
                    1D,
                    sizes.stream().distinct().count() == 1 ? List.of() : sizes);
        } catch (IllegalArgumentException overlappingBounds) {
            return new TextureAtlasLayoutPlan(
                    width, height, uniqueNames.size(), uniqueNames, List.of(), 1D, sizes, polygons);
        }
    }

    /**
     * Disambiguates duplicate native Cubism atlas page names so snapshot projection satisfies
     * {@link TextureAtlasLayoutPlan}'s unique-name contract without rejecting live models.
     */
    static List<String> deduplicatePageNames(final List<String> rawNames) {
        if (rawNames == null || rawNames.isEmpty()) return List.of();
        final List<String> unique = new ArrayList<>(rawNames.size());
        final Set<String> seen = new java.util.HashSet<>(rawNames.size() * 2);
        for (int index = 0; index < rawNames.size(); index++) {
            final String raw = rawNames.get(index);
            final String base = raw == null || raw.isBlank() ? "Atlas " + (index + 1) : raw.strip();
            String candidate = base;
            int suffix = 2;
            while (!seen.add(candidate)) {
                candidate = base + " (" + suffix++ + ")";
            }
            unique.add(candidate);
        }
        return List.copyOf(unique);
    }

    private List<StagedPlacementTransform> preparePlacementTransforms(
            final TextureAtlasLayoutPlan plan,
            final TextureAtlasAuthoringState current,
            final Map<String, ImageEntry> images) {
        final Map<String, TextureAtlasLayoutItem> itemsById =
                new HashMap<>(current.items().size() * 2);
        for (TextureAtlasLayoutItem item : current.items()) {
            itemsById.put(item.textureId(), item);
        }
        final List<StagedPlacementTransform> transforms =
                new ArrayList<>(plan.placements().size());
        for (TextureAtlasPlacement placement : plan.placements()) {
            final ImageEntry imageEntry = images.get(placement.textureId());
            if (imageEntry == null || placement.pageIndex() >= plan.pageCount()) {
                throw new IllegalStateException("Texture atlas plan references an unavailable verified image.");
            }
            final TextureAtlasLayoutItem knownItem = itemsById.get(placement.textureId());
            final int srcWidth = knownItem != null
                    ? knownItem.width()
                    : integer(resolver.invoke("cubism.texture-atlas.image.width", imageEntry.image()));
            final int srcHeight = knownItem != null
                    ? knownItem.height()
                    : integer(resolver.invoke("cubism.texture-atlas.image.height", imageEntry.image()));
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
            transforms.add(new StagedPlacementTransform(placement, imageEntry, transform, translationOnly));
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
            final Map<String, ImageEntry> images,
            final Object modelSource,
            final List<StagedPlacementTransform> placementTransforms) {
        final List<Object> atlases = new ArrayList<>(plan.pageCount());
        final List<Object> atlasEntryLists = new ArrayList<>(plan.pageCount());
        for (int index = 0; index < plan.pageCount(); index++) {
            final Object atlas = resolver.construct(
                    "cubism.texture-atlas.atlas.create",
                    modelSource,
                    pageName(plan, index),
                    plan.pageSize(index).width(),
                    plan.pageSize(index).height());
            atlases.add(atlas);
            atlasEntryLists.add(resolver.invoke("cubism.texture-atlas.atlas.entries", atlas));
        }
        for (int pageIndex = 0; pageIndex < plan.polygonPages().size(); pageIndex++) {
            final Object atlas = atlases.get(pageIndex);
            final Object atlasEntries = atlasEntryLists.get(pageIndex);
            for (var placement : plan.polygonPages().get(pageIndex).placements()) {
                final ImageEntry imageEntry = images.get(placement.textureId());
                if (imageEntry == null) {
                    throw new IllegalStateException("Polygon plan references an unavailable image.");
                }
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
                final Object entry =
                        resolver.construct("cubism.texture-atlas.entry.create", atlas, imageEntry.guid(), affine);
                append(atlasEntries, entry);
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
                    stagedPlacement.imageEntry().guid(),
                    affine);
            append(atlasEntryLists.get(placement.pageIndex()), entry);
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
    private Map<String, ImageEntry> imagesById(final Object textureManager) {
        final List<?> rawImages = list(resolver.invoke("cubism.texture-atlas.texture-manager.images", textureManager));
        final Map<String, ImageEntry> result = new HashMap<>(rawImages.size() * 2);
        for (Object image : rawImages) {
            if (!resolver.isInstance("cubism.texture-atlas.image.class", image)) continue;
            final Object guid = resolver.invoke("cubism.texture-atlas.image.guid", image);
            final String id = text(guid == null ? null : resolver.invoke("cubism.editor-model.guid.value", guid));
            if (id != null) result.put(id, new ImageEntry(image, guid));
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

    private long prepareCacheForBinding(final Binding binding) {
        synchronized (cacheLock) {
            if (cachedModelSource.get() != binding.modelSource()
                    || cachedTextureManager.get() != binding.textureManager()) {
                cacheEpoch++;
                cachedProjection = null;
                outlineCache.clear();
                cachedModelSource = new WeakReference<>(binding.modelSource());
                cachedTextureManager = new WeakReference<>(binding.textureManager());
            }
            return cacheEpoch;
        }
    }

    private TextureAtlasOutline resolveOutlineFromInputs(
            final String imageId,
            final TextureAtlasAuthoringOutlines.OutlineInputs inputs,
            final long projectionEpoch) {
        if (inputs == null) {
            if (projectionReuseEnabled) {
                synchronized (cacheLock) {
                    if (cacheEpoch == projectionEpoch) {
                        outlineCache.remove(imageId);
                    }
                }
            }
            return null;
        }
        final TextureAtlasAuthoringOutlines.OutlineFingerprint fingerprint = inputs.fingerprint();
        if (projectionReuseEnabled) {
            synchronized (cacheLock) {
                if (cacheEpoch == projectionEpoch) {
                    final CachedOutline cached = outlineCache.get(imageId);
                    if (cached != null && cached.fingerprint().equals(fingerprint)) {
                        return cached.outline();
                    }
                }
            }
        }
        outlineExtractionCount++;
        final TextureAtlasOutline computed = TextureAtlasAuthoringOutlines.extract(inputs);
        if (projectionReuseEnabled) {
            synchronized (cacheLock) {
                if (cacheEpoch == projectionEpoch) {
                    outlineCache.put(imageId, new CachedOutline(fingerprint, computed));
                }
            }
        }
        return computed;
    }

    private void pruneOutlineCache(final Set<String> activeImageIds) {
        synchronized (cacheLock) {
            outlineCache.keySet().retainAll(activeImageIds);
        }
    }

    private boolean sameBinding(final TextureAtlasAuthoringState expected, final Binding current) {
        return expected.documentId().equals(current.documentId())
                && expected.modelId().equals(current.modelId());
    }

    private static boolean sameLiveBinding(final Binding prepared, final Binding live) {
        return prepared.document() == live.document()
                && prepared.modelSource() == live.modelSource()
                && prepared.dataModel() == live.dataModel()
                && prepared.textureManager() == live.textureManager()
                && prepared.documentId().equals(live.documentId())
                && prepared.modelId().equals(live.modelId());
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

    private record CachedOutline(
            TextureAtlasAuthoringOutlines.OutlineFingerprint fingerprint, TextureAtlasOutline outline) {}

    private record ImageEntry(Object image, Object guid) {}

    record PreparedApply(Binding binding, TextureAtlasAuthoringState state, Map<String, ImageEntry> images) {}

    private record StagedPlacementTransform(
            TextureAtlasPlacement placement,
            ImageEntry imageEntry,
            AffineTransform transform,
            boolean translationOnly) {}

    record Binding(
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

    private record ProjectionResult(TextureAtlasAuthoringState state, HostFingerprint fingerprint) {}

    private record CachedProjection(
            Binding binding,
            long revision,
            boolean contourAuthoring,
            HostFingerprint fingerprint,
            TextureAtlasAuthoringState state) {
        boolean matchesHeader(
                final Binding currentBinding, final long currentRevision, final boolean currentContourAuthoring) {
            return revision == currentRevision
                    && contourAuthoring == currentContourAuthoring
                    && binding.sameHostObjects(currentBinding);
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
