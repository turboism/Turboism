package dev.turboism.adapter.cubism.textureatlas;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutConstraints;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutItem;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutPlan;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasOutlineSource;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPlacement;
import java.awt.geom.AffineTransform;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Exact-version adapter for one temporary Cubism packing invocation. */
final class VerifiedTextureAtlasNativeInvocationAdapter {

    static final String CAPABILITY_ID = "cubism.texture-atlas.native-layout-invocation";
    static final String RECEIVER_CLASS = "cubism.texture-atlas.native.receiver.class";
    static final String RECEIVER_SETTINGS = "cubism.texture-atlas.native.receiver.settings";
    static final String RECEIVER_DATA = "cubism.texture-atlas.native.receiver.data";
    static final String RECEIVER_OVERFLOW = "cubism.texture-atlas.native.receiver.overflow";
    static final String SETTINGS_MARGIN = "cubism.texture-atlas.native.settings.margin";
    static final String SETTINGS_ROTATE = "cubism.texture-atlas.native.settings.rotate";
    static final String SETTINGS_MODEL_IMAGE = "cubism.texture-atlas.native.settings.model-image";
    static final String SETTINGS_SCALE = "cubism.texture-atlas.native.settings.scale";
    static final String DATA_ITEMS = "cubism.texture-atlas.native.data.items";
    static final String DATA_WIDTH = "cubism.texture-atlas.native.data.width";
    static final String DATA_HEIGHT = "cubism.texture-atlas.native.data.height";
    static final String DATA_SCALE = "cubism.texture-atlas.native.data.scale";
    static final String DATA_CURRENT_SCALE = "cubism.texture-atlas.native.data.current-scale";
    static final String DATA_IMPL = "cubism.texture-atlas.native.data.impl";
    static final String IMPL_CONTAINER = "cubism.texture-atlas.native.impl.container";
    static final String CONTAINER_CHILDREN = "cubism.texture-atlas.native.container.children";
    static final String ITEM_SCALE = "cubism.texture-atlas.native.item.scale";
    static final String ITEM_RECT = "cubism.texture-atlas.native.item.rect";
    static final String ITEM_MODEL_RECT = "cubism.texture-atlas.native.item.model-rect";
    static final String ITEM_WIDTH = "cubism.texture-atlas.native.item.width";
    static final String ITEM_HEIGHT = "cubism.texture-atlas.native.item.height";
    static final String ITEM_TRANSFORM = "cubism.texture-atlas.native.item.transform";
    static final String ITEM_EDIT_LAYER = "cubism.texture-atlas.native.item.edit-layer";
    static final String EDIT_LAYER_DRAW_DATA_SHAPES = "cubism.texture-atlas.native.edit-layer.draw-data-shapes";
    static final String ITEM_CURRENT_TRANSFORM = "cubism.texture-atlas.native.item.current-transform";
    static final String RECT_X = "cubism.texture-atlas.native.rect.x";
    static final String RECT_Y = "cubism.texture-atlas.native.rect.y";
    static final String RECT_WIDTH = "cubism.texture-atlas.native.rect.width";
    static final String RECT_HEIGHT = "cubism.texture-atlas.native.rect.height";
    static final String AFFINE_CREATE = "cubism.texture-atlas.native.affine.create";
    static final String LAYER_REF_LAYER = "cubism.texture-atlas.native.layer-ref.layer";
    static final String LAYER_REF_TRANSFORM = "cubism.texture-atlas.native.layer-ref.transform";
    static final String LAYER_REF_SET_TRANSFORM = "cubism.texture-atlas.native.layer-ref.set-transform";
    static final String EDITOR_AFFINE_CREATE = "cubism.texture-atlas.native.editor-affine.create";
    static final String DIALOG_CLASS = "cubism.texture-atlas.dialog.class";
    static final String DIALOG_INIT = "cubism.texture-atlas.dialog.init";
    static final String STATISTICS_VIEW_INIT = "cubism.texture-atlas.statistics.view-init";
    static final String STATISTICS_VIEW_DATA_MODEL = "cubism.texture-atlas.statistics.view-data-model";
    static final String STATISTICS_DATA_MODEL_CURRENT_PAGE = "cubism.texture-atlas.statistics.data-model.current-page";
    static final String STATISTICS_PAGE_STATE_ATLAS = "cubism.texture-atlas.statistics.page-state.atlas";
    private static final String ITEM_ID_PREFIX = "native-item-";
    private static final double SCALE_TOLERANCE = 1e-6;

    private final VerifiedMemberResolver resolver;
    private final TextureAtlasScaleLocks scaleLocks;

    VerifiedTextureAtlasNativeInvocationAdapter(final VerifiedMemberResolver resolver) {
        this(resolver, null);
    }

    VerifiedTextureAtlasNativeInvocationAdapter(
            final VerifiedMemberResolver resolver, final TextureAtlasScaleLocks scaleLocks) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.scaleLocks = scaleLocks;
    }

    boolean hasLockedItems(final Object receiver) {
        final Object data = resolver.readField(RECEIVER_DATA, receiver);
        return !lockedScales(list(resolver.invoke(DATA_ITEMS, data))).isEmpty();
    }

    private Map<String, Double> lockedScales(final List<?> items) {
        if (scaleLocks == null || items.isEmpty()) return Map.of();
        final Object layer = resolver.invoke(ITEM_EDIT_LAYER, items.get(0));
        final Map<String, Double> modelLocks =
                scaleLocks.snapshot(TextureAtlasScaleLockEditor.lockDocument(resolver, layer));
        if (modelLocks.isEmpty()) return Map.of();
        final Map<String, Double> result = new LinkedHashMap<>();
        for (int index = 0; index < items.size(); index++) {
            final Object editLayer = resolver.invoke(ITEM_EDIT_LAYER, items.get(index));
            final Double scale = modelLocks.get(TextureAtlasScaleLockEditor.imageId(resolver, editLayer));
            if (scale != null) result.put(ITEM_ID_PREFIX + index, scale);
        }
        return Map.copyOf(result);
    }

    TextureAtlasNativeInvocationCoordinator.Invocation open(
            final Object ownerToken, final long generation, final Object receiver, final Thread thread) {
        if (!resolver.isInstance(RECEIVER_CLASS, receiver)) {
            throw new IllegalArgumentException("Native texture atlas receiver is unavailable.");
        }
        final Object settings = resolver.readField(RECEIVER_SETTINGS, receiver);
        final Object data = resolver.readField(RECEIVER_DATA, receiver);
        final Object overflowRaw = resolver.readField(RECEIVER_OVERFLOW, receiver);
        final List<?> nativeItems = list(resolver.invoke(DATA_ITEMS, data));
        final boolean modelImage = bool(resolver.invoke(SETTINGS_MODEL_IMAGE, settings));
        final double requestedScale =
                number(resolver.invoke(SETTINGS_SCALE, settings)).doubleValue();
        if (!Double.isFinite(requestedScale)) throw new IllegalArgumentException("Invalid native scale.");
        final boolean allowRotation = bool(resolver.invoke(SETTINGS_ROTATE, settings));
        final int width = integer(resolver.invoke(DATA_WIDTH, data));
        final int height = integer(resolver.invoke(DATA_HEIGHT, data));
        final int margin = integer(resolver.invoke(SETTINGS_MARGIN, settings));
        final LinkedHashMap<String, Object> byId = new LinkedHashMap<>();
        final IdentityHashMap<Object, Object> originalTransforms = new IdentityHashMap<>();
        final LinkedHashMap<String, SourceRect> sourceRects = new LinkedHashMap<>();
        final IdentityHashMap<Object, int[]> imageSizes = new IdentityHashMap<>();
        final IdentityHashMap<Object, Optional<TextureAtlasModelImageOutline.OccupancyGrid>> imageGrids =
                new IdentityHashMap<>();
        int index = 0;
        for (Object item : nativeItems) {
            // Native wrapper.c() is per-item packing scale q, not the old atlas/LayerRef scale.
            // In reviewed Cubism 5.2.03 and 5.3.00–5.3.03, the normal native auto-layout
            // entry creates fresh wrappers whose constructor fixes q to exactly 1; that
            // path does not change q. Automatic/fixed output scale s (e.g. 0.5 or 0.97)
            // and pre-existing LayerRef scaling do NOT make q non-unit.
            // This guard protects against external mutation or a future changed contract,
            // not a known normal UI case in those versions. Native packing reads q, but
            // output matrices do not simply multiply by q. For unsupported q, decline the
            // whole invocation before callbacks/writes; the coordinator returns false so
            // native layout runs with untouched state. Do not extrapolate to future versions.
            final double itemScale = number(resolver.invoke(ITEM_SCALE, item)).doubleValue();
            if (!Double.isFinite(itemScale) || itemScale != 1D) {
                throw new IllegalArgumentException("Unsupported native per-item packing scale (q): " + itemScale);
            }
            final int fullWidth = roundedUp(resolver.invoke(ITEM_WIDTH, item));
            final int fullHeight = roundedUp(resolver.invoke(ITEM_HEIGHT, item));
            imageSizes.put(item, new int[] {fullWidth, fullHeight});
            final Object editLayer = resolver.invoke(ITEM_EDIT_LAYER, item);
            final SourceRect rect =
                    sourceRect(resolver, item, editLayer, modelImage, fullWidth, fullHeight, imageGrids);
            final String id = ITEM_ID_PREFIX + index++;
            byId.put(id, item);
            originalTransforms.put(item, copyTransform(resolver.readField(ITEM_CURRENT_TRANSFORM, item)));
            sourceRects.put(id, rect);
        }
        if (byId.isEmpty()) throw new IllegalArgumentException("Native texture atlas invocation has no items.");
        final List<Object> overflow = mutableList(overflowRaw);
        final double originalScale =
                number(resolver.readField(DATA_CURRENT_SCALE, data)).doubleValue();
        final Object impl = resolver.invoke(DATA_IMPL, data);
        final Object container = resolver.invoke(IMPL_CONTAINER, impl);
        final Object childrenRaw = resolver.invoke(CONTAINER_CHILDREN, container);
        final Object[] children = childrenRaw instanceof Object[] array ? array : new Object[0];
        final IdentityHashMap<Object, Object> originalLayerTransforms = new IdentityHashMap<>();
        for (Object child : children) {
            originalLayerTransforms.put(child, copyTransform(resolver.invoke(LAYER_REF_TRANSFORM, child)));
        }
        final Session session = new Session(
                resolver,
                data,
                modelImage,
                width,
                height,
                margin,
                Math.max(0D, requestedScale),
                allowRotation,
                byId,
                sourceRects,
                imageSizes,
                imageGrids,
                overflow,
                List.copyOf(overflow),
                originalTransforms,
                originalScale,
                children,
                originalLayerTransforms,
                lockedScales(nativeItems));
        return new TextureAtlasNativeInvocationCoordinator.Invocation(
                ownerToken, generation, receiver, thread, session);
    }

    static final class Session {
        private final VerifiedMemberResolver resolver;
        private final Object data;
        private final boolean modelImage;
        private final int width;
        private final int height;
        private final int margin;
        private final double requestedScale;
        private final boolean allowRotation;
        private final LinkedHashMap<String, Object> byId;
        private final Map<String, SourceRect> sourceRects;
        private final List<Object> overflow;
        private final List<Object> originalOverflow;
        private final IdentityHashMap<Object, Object> originalTransforms;
        private final double originalScale;
        private final Map<String, Double> lockedScales;
        private final IdentityHashMap<Object, Object> layerByItem = new IdentityHashMap<>();
        private final java.util.Set<Object> touchedItems = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        private final java.util.Set<Object> touchedLayers =
                java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        private final IdentityHashMap<Object, Object> originalLayerTransforms;
        private final IdentityHashMap<Object, java.util.List<java.awt.Shape>> drawShapesByItem =
                new IdentityHashMap<>();
        private final IdentityHashMap<Object, Object> imageLayers = new IdentityHashMap<>();
        private final IdentityHashMap<Object, int[]> imageSizes;
        private final IdentityHashMap<Object, Optional<TextureAtlasModelImageOutline.OccupancyGrid>> imageGrids;
        private final IdentityHashMap<Object, Optional<TextureAtlasOutlineExtractor.Extraction>> imageOutlines =
                new IdentityHashMap<>();
        private final IdentityHashMap<Object, Optional<CombinedOutline>> combinedOutlines = new IdentityHashMap<>();
        private static final String DRAW_DATA_SHAPES_DIAG = "drawDataShapes";
        private static final String IMAGE_ALPHA_DIAG = "imageAlpha";
        private static final String MESH_AND_IMAGE_ALPHA_DIAG = "meshAndImageAlpha";
        private static final String BOUNDS_FALLBACK_DIAG = "boundsFallback";
        private static final String MIXED_DIAG = "mixed";
        private boolean mutated;

        Session(
                final VerifiedMemberResolver resolver,
                final Object data,
                final boolean modelImage,
                final int width,
                final int height,
                final int margin,
                final double requestedScale,
                final boolean allowRotation,
                final LinkedHashMap<String, Object> byId,
                final Map<String, SourceRect> sourceRects,
                final IdentityHashMap<Object, int[]> imageSizes,
                final IdentityHashMap<Object, Optional<TextureAtlasModelImageOutline.OccupancyGrid>> imageGrids,
                final List<Object> overflow,
                final List<Object> originalOverflow,
                final IdentityHashMap<Object, Object> originalTransforms,
                final double originalScale,
                final Object[] children,
                final IdentityHashMap<Object, Object> originalLayerTransforms,
                final Map<String, Double> lockedScales) {
            this.resolver = resolver;
            this.data = data;
            this.modelImage = modelImage;
            this.width = width;
            this.height = height;
            this.margin = margin;
            this.requestedScale = requestedScale;
            this.allowRotation = allowRotation;
            this.byId = byId;
            this.sourceRects = Map.copyOf(sourceRects);
            this.imageSizes = imageSizes;
            this.imageGrids = imageGrids;
            this.overflow = overflow;
            this.originalOverflow = originalOverflow;
            this.originalTransforms = originalTransforms;
            this.originalScale = originalScale;
            this.lockedScales = lockedScales;
            final IdentityHashMap<Object, Object> refsByLayer = new IdentityHashMap<>();
            for (Object child : children) {
                final Object layer = resolver.invoke(LAYER_REF_LAYER, child);
                if (refsByLayer.put(layer, child) != null)
                    throw new IllegalArgumentException("Ambiguous native layer reference.");
            }
            for (Object item : byId.values()) {
                final Object editLayer = resolver.invoke(ITEM_EDIT_LAYER, item);
                final Object ref = refsByLayer.get(editLayer);
                if (ref == null) throw new IllegalArgumentException("Native item has no visual layer reference.");
                layerByItem.put(item, ref);
                imageLayers.put(item, editLayer);
                extractDrawShapes(editLayer, item);
            }
            this.originalLayerTransforms = originalLayerTransforms;
        }

        /** Captures material-local mesh shapes so stretched meshes never escape the atlas outline. */
        private void extractDrawShapes(final Object editLayer, final Object item) {
            try {
                final Object shapes = resolver.invoke(EDIT_LAYER_DRAW_DATA_SHAPES, editLayer);
                if (shapes instanceof java.util.List<?> list && !list.isEmpty()) {
                    final java.util.ArrayList<java.awt.Shape> copy = new java.util.ArrayList<>(list.size());
                    for (final Object element : list) {
                        if (element instanceof java.awt.Shape shape) {
                            copy.add(shape);
                        }
                    }
                    if (!copy.isEmpty()) {
                        drawShapesByItem.put(item, java.util.Collections.unmodifiableList(copy));
                    }
                }
            } catch (RuntimeException ignored) {
                // outline extraction is additive; absence degrades to bounds fallback
            }
        }

        TextureAtlasAuthoringState state() {
            final List<TextureAtlasLayoutItem> items = new ArrayList<>();
            for (Map.Entry<String, Object> entry : byId.entrySet()) {
                final SourceRect rect = sourceRects.get(entry.getKey());
                final double scale = itemScale(entry.getKey());
                final int itemWidth = roundedUp(rect.width() * scale);
                final int itemHeight = roundedUp(rect.height() * scale);
                items.add(new TextureAtlasLayoutItem(entry.getKey(), itemWidth, itemHeight));
            }
            return new TextureAtlasAuthoringState(
                    "native-invocation",
                    "native-model",
                    "native-atlas",
                    0,
                    TextureAtlasLayoutConstraints.currentPage(width, height, margin, allowRotation, planningScale()),
                    items,
                    new TextureAtlasLayoutPlan(width, height, 1, List.of()));
        }

        /** Planning and validation must use the same combined mesh and image contours within one invocation. */
        PolygonSessionState polygonState() {
            final List<dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonItem> items = new ArrayList<>();
            final List<dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlacement> current = new ArrayList<>();
            boolean anyHolesFilled = false;
            int meshOnlyCount = 0;
            int imageOnlyCount = 0;
            int bothCount = 0;
            for (Map.Entry<String, Object> entry : byId.entrySet()) {
                final Object item = entry.getValue();
                final SourceRect rect = sourceRects.get(entry.getKey());
                final int itemWidth = roundedUp(rect.width());
                final int itemHeight = roundedUp(rect.height());
                final CombinedOutline combined = combinedOutlines
                        .computeIfAbsent(item, this::extractCombinedOutline)
                        .orElse(null);
                final dev.turboism.sdk.cubism.textureatlas.TextureAtlasOutline outline;
                final TextureAtlasOutlineSource source;
                if (combined != null) {
                    outline = combined.extraction().outline();
                    source = modelImage || !combined.hasMesh()
                            ? TextureAtlasOutlineSource.EXPLICIT
                            : TextureAtlasOutlineSource.DRAW_DATA_SHAPES;
                    anyHolesFilled |= combined.extraction().holesFilled();
                    if (combined.hasMesh() && combined.hasImage()) bothCount++;
                    else if (combined.hasMesh()) meshOnlyCount++;
                    else imageOnlyCount++;
                } else {
                    outline = dev.turboism.sdk.cubism.textureatlas.TextureAtlasOutline.rect(itemWidth, itemHeight);
                    source = TextureAtlasOutlineSource.BOUNDS_FALLBACK;
                }
                final double[] matrix = currentMatrix(item);
                final boolean placed = !overflow.contains(item);
                final String id = entry.getKey();
                items.add(new dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonItem(
                        entry.getKey(),
                        itemWidth,
                        itemHeight,
                        outline,
                        new dev.turboism.sdk.cubism.textureatlas.TextureAtlasItemLayoutPolicy(
                                id, true, false, !lockedScales.isEmpty(), false),
                        source,
                        lockedScales.isEmpty() ? matrix : matrixAtScale(matrix, itemScale(id)),
                        placed));
                if (placed && matrix != null) {
                    current.add(new dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlacement(
                            entry.getKey(),
                            matrix[4],
                            matrix[5],
                            Math.toDegrees(Math.atan2(matrix[1], matrix[0])),
                            Math.sqrt(Math.abs(matrix[0] * matrix[3] - matrix[1] * matrix[2]))));
                }
            }
            final java.util.Map<String, String> diagnostics = new java.util.LinkedHashMap<>();
            final int total = items.size();
            final String outlineDiag;
            if (bothCount == total) outlineDiag = MESH_AND_IMAGE_ALPHA_DIAG;
            else if (meshOnlyCount == total) outlineDiag = DRAW_DATA_SHAPES_DIAG;
            else if (imageOnlyCount == total) outlineDiag = IMAGE_ALPHA_DIAG;
            else if (bothCount + meshOnlyCount + imageOnlyCount == 0) outlineDiag = BOUNDS_FALLBACK_DIAG;
            else outlineDiag = MIXED_DIAG;
            diagnostics.put("outlineSource", outlineDiag);
            if (anyHolesFilled) {
                diagnostics.put("holesFilled", "true");
            }
            final dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlan currentPlan =
                    new dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlan(
                            width,
                            height,
                            1.0,
                            List.copyOf(current),
                            List.of(),
                            dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutBackend.HOST_NATIVE,
                            diagnostics);
            // The polygon write-back composes full T·R·S item affines, so once the
            // host dialog grants rotation the issued bound is the write capability:
            // FREE. Callers plan under their own requested mode (stamped on the
            // plan's rotationMode diagnostic) and per-item locks still apply.
            return new PolygonSessionState(
                    new dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonConstraints(
                            width,
                            height,
                            margin,
                            allowRotation
                                    ? dev.turboism.sdk.cubism.textureatlas.TextureAtlasRotationMode.FREE
                                    : dev.turboism.sdk.cubism.textureatlas.TextureAtlasRotationMode.NONE,
                            planningScale(),
                            dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutBackend.AUTO,
                            dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutQuality.BALANCED),
                    items,
                    currentPlan);
        }

        private Optional<CombinedOutline> extractCombinedOutline(final Object item) {
            final List<java.awt.Shape> meshShapes = drawShapesByItem.get(item);
            final boolean hasMeshShapes = meshShapes != null && !meshShapes.isEmpty();
            final TextureAtlasOutlineExtractor.Extraction imageExtraction = imageOutlines
                    .computeIfAbsent(item, ignored -> {
                        final Optional<TextureAtlasModelImageOutline.OccupancyGrid> cachedGrid = imageGrids.get(item);
                        if (cachedGrid != null) {
                            return cachedGrid.map(TextureAtlasModelImageOutline::trace);
                        }
                        final Object layer = imageLayers.get(item);
                        final int[] size = imageSizes.get(item);
                        if (layer == null || size == null) return Optional.empty();
                        return Optional.ofNullable(
                                TextureAtlasModelImageOutline.read(resolver, layer, size[0], size[1]));
                    })
                    .orElse(null);
            if (!hasMeshShapes && imageExtraction == null) return Optional.empty();
            if (!hasMeshShapes) return Optional.of(new CombinedOutline(imageExtraction, false, true));
            if (imageExtraction == null) {
                final var meshOnly = TextureAtlasOutlineExtractor.extract(meshShapes);
                return meshOnly == null ? Optional.empty() : Optional.of(new CombinedOutline(meshOnly, true, false));
            }
            final java.awt.geom.Area meshArea = TextureAtlasOutlineExtractor.union(meshShapes);
            if (meshArea == null || meshArea.isEmpty()) {
                return Optional.of(new CombinedOutline(imageExtraction, false, true));
            }
            final java.awt.geom.Area imageArea = TextureAtlasOutlineExtractor.union(
                    TextureAtlasModelImageOutline.toShapes(imageExtraction.outline()));
            if (imageArea != null && !imageArea.isEmpty()) {
                meshArea.add(imageArea);
            }
            final var merged = TextureAtlasOutlineExtractor.extractFromArea(meshArea);
            if (merged == null) return Optional.of(new CombinedOutline(imageExtraction, false, true));
            final var result = merged.holesFilled() || !imageExtraction.holesFilled()
                    ? merged
                    : new TextureAtlasOutlineExtractor.Extraction(merged.outline(), true, merged.ringCount());
            return Optional.of(new CombinedOutline(result, true, true));
        }

        private double planningScale() {
            return lockedScales.isEmpty() ? requestedScale : TextureAtlasScaleLocks.ORIGINAL_SCALE;
        }

        private double itemScale(final String id) {
            return lockedScales.getOrDefault(id, TextureAtlasScaleLocks.ORIGINAL_SCALE);
        }

        private static double[] matrixAtScale(final double[] matrix, final double scale) {
            final AffineTransform transform = matrix == null ? new AffineTransform() : new AffineTransform(matrix);
            final double factor = scale / TextureAtlasScaleLocks.scale(transform);
            transform.scale(factor, factor);
            final double[] result = new double[6];
            transform.getMatrix(result);
            return result;
        }

        /** Issued item transform as a 2x3 matrix, or {@code null} when unreadable. */
        private double[] currentMatrix(final Object item) {
            try {
                final Object transform = originalLayerTransforms.get(layerByItem.get(item));
                if (transform instanceof AffineTransform affine) {
                    final double[] m = new double[6];
                    affine.getMatrix(m);
                    return m;
                }
            } catch (RuntimeException ignored) {
            }
            return null;
        }

        /**
         * Staged write of a validated polygon plan: each placement becomes the full
         * item affine {@code T(x,y)·R(angle)·S(scale)}; overflow keeps items out of
         * the page. Any failure restores the original state.
         */
        TextureAtlasLayoutProvider.ApplyOutcome applyPolygon(
                final dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlan plan) {
            final Map<String, dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlacement> placements =
                    new LinkedHashMap<>();
            for (dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlacement placement : plan.placements()) {
                placements.put(placement.textureId(), placement);
            }
            if (!byId.keySet().containsAll(placements.keySet())
                    || (!lockedScales.isEmpty() && placements.size() != byId.size())) {
                return TextureAtlasLayoutProvider.ApplyOutcome.REJECTED;
            }
            final IdentityHashMap<Object, Object> staged = new IdentityHashMap<>();
            final List<Object> stagedOverflow = new ArrayList<>();
            for (Map.Entry<String, Object> entry : byId.entrySet()) {
                final var placement = placements.get(entry.getKey());
                if (placement != null) {
                    final double rad = Math.toRadians(placement.angleDeg());
                    final double cos = Math.cos(rad);
                    final double sin = Math.sin(rad);
                    final double s = placement.scale();
                    if (!lockedScales.isEmpty() && Math.abs(s - itemScale(entry.getKey())) > SCALE_TOLERANCE) {
                        return TextureAtlasLayoutProvider.ApplyOutcome.REJECTED;
                    }
                    final AffineTransform transform =
                            new AffineTransform(s * cos, s * sin, -s * sin, s * cos, placement.x(), placement.y());
                    if (!Double.isFinite(transform.getDeterminant())
                            || transform.getDeterminant() <= 9.99999993922529e-9) {
                        return TextureAtlasLayoutProvider.ApplyOutcome.REJECTED;
                    }
                    staged.put(entry.getValue(), resolver.construct(AFFINE_CREATE, transform));
                } else {
                    stagedOverflow.add(entry.getValue());
                }
            }
            try {
                mutated = true;
                for (Map.Entry<Object, Object> entry : staged.entrySet()) {
                    touchedItems.add(entry.getKey());
                    resolver.invoke(ITEM_TRANSFORM, entry.getKey(), entry.getValue());
                    updateLayer(entry.getKey(), entry.getValue());
                }
                overflow.clear();
                overflow.addAll(stagedOverflow);
                resolver.invoke(DATA_SCALE, data, plan.scale());
                return same(staged, stagedOverflow, plan.scale())
                        ? TextureAtlasLayoutProvider.ApplyOutcome.APPLIED
                        : TextureAtlasLayoutProvider.ApplyOutcome.REJECTED;
            } catch (RuntimeException failure) {
                restore();
                return TextureAtlasLayoutProvider.ApplyOutcome.REJECTED;
            }
        }

        TextureAtlasLayoutProvider.ApplyOutcome apply(final TextureAtlasLayoutPlan plan) {
            final Map<String, TextureAtlasPlacement> placements = new LinkedHashMap<>();
            for (TextureAtlasPlacement placement : plan.placements()) placements.put(placement.textureId(), placement);
            if (plan.pageCount() != 1
                    || !byId.keySet().containsAll(placements.keySet())
                    || (!lockedScales.isEmpty() && placements.size() != byId.size())) {
                return TextureAtlasLayoutProvider.ApplyOutcome.REJECTED;
            }
            final IdentityHashMap<Object, Object> staged = new IdentityHashMap<>();
            final List<Object> stagedOverflow = new ArrayList<>();
            for (Map.Entry<String, Object> entry : byId.entrySet()) {
                final TextureAtlasPlacement placement = placements.get(entry.getKey());
                if (placement != null && placement.rotated() && !allowRotation)
                    return TextureAtlasLayoutProvider.ApplyOutcome.REJECTED;
                if (placement != null) {
                    final Object item = entry.getValue();
                    final SourceRect rect = sourceRects.get(entry.getKey());
                    final double sourceX = rect.x();
                    final double sourceY = rect.y();
                    final double sourceHeight = rect.height();
                    final double scale = plan.scale() * itemScale(entry.getKey());
                    final AffineTransform transform = placement.rotated()
                            ? new AffineTransform(
                                    0,
                                    scale,
                                    -scale,
                                    0,
                                    placement.x() + scale * (sourceY + sourceHeight),
                                    placement.y() - scale * sourceX)
                            : new AffineTransform(
                                    scale,
                                    0,
                                    0,
                                    scale,
                                    placement.x() - scale * sourceX,
                                    placement.y() - scale * sourceY);
                    if (!Double.isFinite(transform.getDeterminant())
                            || transform.getDeterminant() <= 9.99999993922529e-9
                            || !sameTransform(transform, transform))
                        return TextureAtlasLayoutProvider.ApplyOutcome.REJECTED;
                    staged.put(item, resolver.construct(AFFINE_CREATE, transform));
                } else {
                    stagedOverflow.add(entry.getValue());
                }
            }
            try {
                mutated = true;
                for (Map.Entry<Object, Object> entry : staged.entrySet()) {
                    touchedItems.add(entry.getKey());
                    resolver.invoke(ITEM_TRANSFORM, entry.getKey(), entry.getValue());
                    updateLayer(entry.getKey(), entry.getValue());
                }
                overflow.clear();
                overflow.addAll(stagedOverflow);
                resolver.invoke(DATA_SCALE, data, plan.scale());
                return same(staged, stagedOverflow, plan.scale())
                        ? TextureAtlasLayoutProvider.ApplyOutcome.APPLIED
                        : TextureAtlasLayoutProvider.ApplyOutcome.REJECTED;
            } catch (RuntimeException failure) {
                restore();
                return TextureAtlasLayoutProvider.ApplyOutcome.REJECTED;
            }
        }

        void restore() {
            if (!mutated) return;
            RuntimeException failure = null;
            for (Map.Entry<Object, Object> entry : originalTransforms.entrySet()) {
                if (!touchedItems.contains(entry.getKey())) continue;
                failure = restoreStep(
                        failure,
                        () -> resolver.invoke(
                                ITEM_TRANSFORM, entry.getKey(), restoredTransform(AFFINE_CREATE, entry.getValue())));
            }
            for (Map.Entry<Object, Object> entry : originalLayerTransforms.entrySet()) {
                if (!touchedLayers.contains(entry.getKey())) continue;
                failure = restoreStep(
                        failure,
                        () -> resolver.invoke(
                                LAYER_REF_SET_TRANSFORM,
                                entry.getKey(),
                                restoredTransform(EDITOR_AFFINE_CREATE, entry.getValue())));
            }
            failure = restoreStep(failure, () -> resolver.invoke(DATA_SCALE, data, originalScale));
            failure = restoreStep(failure, () -> {
                overflow.clear();
                overflow.addAll(originalOverflow);
            });
            // A host setter failure must not prevent restoring the remaining outputs.
            // Keep the mutation marker on failure so coordinator cleanup can retry.
            if (failure != null) throw failure;
            mutated = false;
        }

        private static RuntimeException restoreStep(RuntimeException previous, Runnable restore) {
            try {
                restore.run();
            } catch (RuntimeException failure) {
                if (previous == null) return failure;
                if (previous != failure) previous.addSuppressed(failure);
            }
            return previous;
        }

        private Object restoredTransform(final String constructor, final Object value) {
            return value == null ? null : resolver.construct(constructor, copyTransform(value));
        }

        private void updateLayer(final Object item, final Object affine) {
            final Object child = layerByItem.get(item);
            touchedLayers.add(child);
            resolver.invoke(
                    LAYER_REF_SET_TRANSFORM, child, resolver.construct(EDITOR_AFFINE_CREATE, copyTransform(affine)));
        }

        private boolean same(
                final IdentityHashMap<Object, Object> staged,
                final List<Object> stagedOverflow,
                final double expectedScale) {
            if (!overflow.equals(stagedOverflow)
                    || number(resolver.readField(DATA_CURRENT_SCALE, data)).doubleValue() != expectedScale)
                return false;
            for (Map.Entry<Object, Object> entry : staged.entrySet()) {
                if (!sameTransform(entry.getValue(), resolver.readField(ITEM_CURRENT_TRANSFORM, entry.getKey()))
                        || !sameTransform(
                                entry.getValue(),
                                resolver.invoke(LAYER_REF_TRANSFORM, layerByItem.get(entry.getKey())))) return false;
            }
            return true;
        }
    }

    private static boolean sameTransform(final Object expected, final Object actual) {
        if (!(expected instanceof AffineTransform left) || !(actual instanceof AffineTransform right)) return false;
        final double[] a = new double[6], b = new double[6];
        left.getMatrix(a);
        right.getMatrix(b);
        for (int i = 0; i < a.length; i++) {
            if (!Double.isFinite(a[i])
                    || !Double.isFinite(b[i])
                    || Math.abs(a[i] - b[i]) > 1e-8 + 32D * Math.max(Math.ulp(a[i]), Math.ulp(b[i]))) return false;
        }
        return true;
    }

    private static SourceRect sourceRect(
            VerifiedMemberResolver resolver,
            Object item,
            Object editLayer,
            boolean modelImage,
            int fullWidth,
            int fullHeight,
            IdentityHashMap<Object, Optional<TextureAtlasModelImageOutline.OccupancyGrid>> imageGrids) {
        if (modelImage) {
            // ITEM_MODEL_RECT returns CRect, not GRectF. Union readable mesh bounds so
            // meshes overhanging the image never clip or overlap neighbors.
            final SourceRect imageRect = new SourceRect(0, 0, fullWidth, fullHeight);
            final SourceRect meshRect = readMeshRectSafely(resolver, item);
            return meshRect == null ? imageRect : unionRect(imageRect, meshRect);
        }
        final Object rect = resolver.invoke(ITEM_RECT, item);
        final SourceRect meshRect = new SourceRect(
                number(resolver.invoke(RECT_X, rect)).doubleValue(),
                number(resolver.invoke(RECT_Y, rect)).doubleValue(),
                number(resolver.invoke(RECT_WIDTH, rect)).doubleValue(),
                number(resolver.invoke(RECT_HEIGHT, rect)).doubleValue());
        if (coversImage(meshRect, fullWidth, fullHeight)) {
            return meshRect;
        }
        final TextureAtlasModelImageOutline.OccupancyGrid grid =
                TextureAtlasModelImageOutline.scan(resolver, editLayer, fullWidth, fullHeight);
        imageGrids.put(item, Optional.ofNullable(grid));
        final java.awt.geom.Rectangle2D pixelBounds = grid == null ? null : grid.bounds();
        if (pixelBounds == null) return meshRect;
        return unionRect(
                meshRect,
                new SourceRect(
                        pixelBounds.getX(), pixelBounds.getY(), pixelBounds.getWidth(), pixelBounds.getHeight()));
    }

    private static boolean coversImage(SourceRect rect, int fullWidth, int fullHeight) {
        return rect.x() <= 0.0
                && rect.y() <= 0.0
                && rect.x() + rect.width() >= fullWidth
                && rect.y() + rect.height() >= fullHeight;
    }

    private static SourceRect readMeshRectSafely(VerifiedMemberResolver resolver, Object item) {
        try {
            final Object rect = resolver.invoke(ITEM_RECT, item);
            if (rect == null) return null;
            final double x = number(resolver.invoke(RECT_X, rect)).doubleValue();
            final double y = number(resolver.invoke(RECT_Y, rect)).doubleValue();
            final double w = number(resolver.invoke(RECT_WIDTH, rect)).doubleValue();
            final double h = number(resolver.invoke(RECT_HEIGHT, rect)).doubleValue();
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(w) || !Double.isFinite(h)) return null;
            if (w <= 0 || h <= 0) return null;
            return new SourceRect(x, y, w, h);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private static SourceRect unionRect(SourceRect left, SourceRect right) {
        final double minX = Math.min(left.x(), right.x());
        final double minY = Math.min(left.y(), right.y());
        final double maxX = Math.max(left.x() + left.width(), right.x() + right.width());
        final double maxY = Math.max(left.y() + left.height(), right.y() + right.height());
        return new SourceRect(minX, minY, maxX - minX, maxY - minY);
    }

    private record CombinedOutline(
            TextureAtlasOutlineExtractor.Extraction extraction, boolean hasMesh, boolean hasImage) {}

    private record SourceRect(double x, double y, double width, double height) {
        SourceRect {
            if (!Double.isFinite(x) || !Double.isFinite(y))
                throw new IllegalArgumentException("Invalid native origin.");
            roundedUp(width);
            roundedUp(height);
        }
    }

    private static Object copyTransform(final Object value) {
        return value instanceof AffineTransform transform ? new AffineTransform(transform) : value;
    }

    private static int roundedUp(final Object value) {
        final double number = number(value).doubleValue();
        if (!Double.isFinite(number) || number < 0 || number > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Native texture atlas dimension is invalid.");
        }
        // A mesh can have finite, zero-area bounds (e.g. an empty Path2D).
        // Reserve one pixel on each collapsed axis instead of declining the entire
        // page to native packing. SourceRect retains the raw bounds for transforms.
        return Math.max(1, (int) Math.ceil(number));
    }

    private static int integer(final Object value) {
        return number(value).intValue();
    }

    private static Number number(final Object value) {
        if (!(value instanceof Number number)) throw new IllegalArgumentException("Native number is unavailable.");
        return number;
    }

    private static boolean bool(final Object value) {
        if (!(value instanceof Boolean booleanValue))
            throw new IllegalArgumentException("Native boolean is unavailable.");
        return booleanValue;
    }

    private static List<?> list(final Object value) {
        if (!(value instanceof List<?> list)) throw new IllegalArgumentException("Native list is unavailable.");
        return list;
    }

    // instanceof List<?> verifies the host collection before narrowing to mutable List<Object>.
    @SuppressWarnings("unchecked")
    private static List<Object> mutableList(final Object value) {
        if (!(value instanceof List<?> list)) throw new IllegalArgumentException("Native mutable list is unavailable.");
        return (List<Object>) list;
    }

    /** Polygon-aware session state consumed by the layout service. */
    record PolygonSessionState(
            dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonConstraints constraints,
            List<dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonItem> items,
            dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlan currentPlan) {
        PolygonSessionState {
            constraints = java.util.Objects.requireNonNull(constraints, "constraints");
            items = List.copyOf(java.util.Objects.requireNonNull(items, "items"));
            currentPlan = java.util.Objects.requireNonNull(currentPlan, "currentPlan");
        }
    }
}
