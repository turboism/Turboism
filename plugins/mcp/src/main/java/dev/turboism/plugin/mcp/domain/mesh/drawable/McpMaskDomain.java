package dev.turboism.plugin.mcp.domain.mesh.drawable;

import static dev.turboism.plugin.mcp.support.McpWriteResults.*;

import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpListQuery;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.common.McpTransactionDomain;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionMatrix;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.plugin.psd.PsdSources;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.clipmask.ClipMaskReplacement;
import dev.turboism.sdk.cubism.clipmask.PsdClipMaskDocumentSnapshot;
import dev.turboism.sdk.cubism.clipmask.PsdClipMaskDocumentSnapshot.PsdLayerSnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.transaction.*;
import java.util.*;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Session-issued, bounded mask dependency snapshots and conditional native batch replacement. */
public final class McpMaskDomain {
    /** Cross-package constant or field for result. */
    public static final String READ = "turboism.authoring.masks.read",
            WRITE = "turboism.authoring.masks.write",
            IMPORT_PSD = "turboism.authoring.masks.import_psd",
            RESULT = "turboism.authoring.masks.result";

    /** Constant or field for max operations. */
    /** Constant or field for max targets. */
    /** Constant or field for max objects. */
    public static final int MAX_OBJECTS = 64, MAX_TARGETS = 64, MAX_OPERATIONS = 256;
    /** Constant or field for max expanded objects. */
    public static final int MAX_EXPANDED_OBJECTS = 256;
    /** Constant or field for kind. */
    public static final String KIND = "kind";
    /** Constant or field for kind art mesh. */
    public static final String KIND_ART_MESH = "art_mesh";
    /** Constant or field for kind part. */
    public static final String KIND_PART = "part";
    /** Constant or field for include dependencies. */
    public static final String INCLUDE_DEPENDENCIES = "includeDependencies";

    private static final String DEPENDENCY_LIMIT = "Mask dependencies exceed " + MAX_EXPANDED_OBJECTS
            + " objects. Read with includeDependencies:false and request maskIds in separate batches.";
    private static final String SOURCE_LIMIT = "An ArtMesh has more than " + MAX_EXPANDED_OBJECTS + " mask sources.";
    /** Constant or field for max import preview rows. */
    public static final int MAX_IMPORT_PREVIEW_ROWS = McpListQuery.MAX_SIZE;
    /** Constant or field for dry run. */
    public static final String DRY_RUN = "dryRun";
    /** Constant or field for policy. */
    public static final String POLICY = "overwritePolicy";
    /** Constant or field for document. */
    public static final String DOCUMENT = "documentId";
    /** Constant or field for model. */
    public static final String MODEL = "modelId";
    /** Constant or field for offset. */
    public static final String OFFSET = "layerOffset";
    /** Constant or field for next. */
    public static final String NEXT = "nextLayerOffset";
    /** Constant or field for layers. */
    public static final String LAYERS = "layerBindings";
    /** Constant or field for psd id. */
    public static final String PSD_ID = "psdDocumentId";
    /** Constant or field for layer id. */
    public static final String LAYER_ID = "layerId";
    /** Constant or field for layer name. */
    public static final String LAYER_NAME = "layerName";
    /** Constant or field for mesh id. */
    public static final String MESH_ID = "objectId";
    /** Constant or field for clipped. */
    public static final String CLIPPED = "clipping";

    private static final int FIRST_BINDING = 0;
    /** Constant or field for grants. */
    /** Constant or field for psd ids. */
    public static final String PSD_IDS = "psdDocumentIds", GRANTS = "grantIds";
    /** Constant or field for source name. */
    /** Constant or field for source id. */
    /** Constant or field for sources. */
    public static final String SOURCES = "availablePsdDocuments", SOURCE_ID = "documentId", SOURCE_NAME = "fileName";

    private final McpFileGrantDomain grants;
    private static final String POLICY_SKIP_EXISTING = "SKIP_EXISTING";
    private static final String POLICY_OVERWRITE_EXISTING = "OVERWRITE_EXISTING";
    private final CubismFacade cubism;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> context;
    private final LongSupplier clock;

    /**
     * Creates a new {@code McpMaskDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     * @param context the context
     */
    public McpMaskDomain(
            CubismFacade cubism, McpExecutionBridge execution, Supplier<McpStoredAuthoringDomain.Context> context) {
        this(cubism, execution, context, System::nanoTime);
    }

    /**
     * Creates a new {@code McpMaskDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     * @param context the context
     * @param clock the clock
     */
    public McpMaskDomain(
            CubismFacade cubism,
            McpExecutionBridge execution,
            Supplier<McpStoredAuthoringDomain.Context> context,
            LongSupplier clock) {
        this(cubism, execution, context, clock, null);
    }

    /**
     * Creates a new {@code McpMaskDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     * @param context the context
     * @param clock the clock
     * @param grants the grants
     */
    public McpMaskDomain(
            CubismFacade cubism,
            McpExecutionBridge execution,
            Supplier<McpStoredAuthoringDomain.Context> context,
            LongSupplier clock,
            McpFileGrantDomain grants) {
        this.grants = grants;
        this.cubism = Objects.requireNonNull(cubism);
        this.execution = Objects.requireNonNull(execution);
        this.context = Objects.requireNonNull(context);
        this.clock = Objects.requireNonNull(clock);
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        var versions = ReviewedVersions.since("5.0.00").stream().sorted().toList();
        final List<String> readVersions = McpVersionMatrix.capability("cubism.clipmask.read");
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        McpMaskSchemas.definition(READ),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.clipmask.read",
                                readVersions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "clip_mask_read",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                readVersions,
                                                "Reads ArtMesh/Part clip masks and optional authorized PSD clip-mask metadata"))),
                        execution,
                        this::read),
                McpRegisteredTool.typed(
                        McpMaskSchemas.definition(WRITE),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "clip_mask_batch",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Batched ArtMesh or Part clip-mask replacement or clearing in one Undo transaction or joined outer transaction."))),
                        execution,
                        this::write),
                McpRegisteredTool.typed(
                        McpMaskSchemas.definition(IMPORT_PSD),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "psd_clip_mask_import",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                false,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Imports selected model and authorized external PSD relationships in one Undo batch."))),
                        execution,
                        this::importPsdClipMasks)));
    }

    private Map<String, Object> read(Map<String, Object> args) {
        try {
            var initial = context.get();
            requireOptionalScope(args, initial);
            final String kind = parseKind(args.get(KIND), KIND_ART_MESH);
            final List<String> requestedIds = ids(args.get("objectIds"), MAX_OBJECTS, false);
            var objects = KIND_PART.equals(kind)
                    ? captureParts(initial, requestedIds)
                    : capture(initial, requestedIds, !Boolean.FALSE.equals(args.get(INCLUDE_DEPENDENCIES)));
            return envelope(Map.of(
                    "ok",
                    true,
                    "state",
                    initial.binding(),
                    "objects",
                    objects.stream().map(Mask::json).toList()));
        } catch (RuntimeException e) {
            return envelope(Map.of(
                    "ok", false, "error", code(e), "message", e.getMessage() == null ? code(e) : e.getMessage()));
        }
    }

    /** Plans and applies PSD clipping-mask relationships to bound ArtMeshes in one atomic batch. */
    private Map<String, Object> importPsdClipMasks(Map<String, Object> args) {
        try {
            String policy = POLICY_SKIP_EXISTING;
            final var query = new McpListQuery(args);
            boolean dryRun = false;
            int offset = FIRST_BINDING;
            List<String> documents = List.of(), grantIds = List.of();
            for (var entry : args.entrySet()) {
                switch (entry.getKey()) {
                    case DOCUMENT,
                            MODEL,
                            McpListQuery.CONTAINS,
                            McpListQuery.PAGE,
                            McpListQuery.SIZE,
                            McpListQuery.EXPECTED_STATE -> {}
                    case OFFSET -> offset = McpDomainSupport.integer(entry.getValue());
                    case PSD_IDS -> documents = ids(entry.getValue(), MAX_OBJECTS, false);
                    case GRANTS -> grantIds = ids(entry.getValue(), PsdSources.MAX_FILES, false);
                    case McpMaskDomain.POLICY -> {
                        if (!(entry.getValue() instanceof String s)
                                || (!POLICY_SKIP_EXISTING.equals(s) && !POLICY_OVERWRITE_EXISTING.equals(s))) {
                            throw new IllegalArgumentException();
                        }
                        policy = s;
                    }
                    case McpMaskDomain.DRY_RUN -> {
                        if (!(entry.getValue() instanceof Boolean b)) throw new IllegalArgumentException();
                        dryRun = b;
                    }
                    default -> throw new IllegalArgumentException();
                }
            }
            if (offset < FIRST_BINDING || (!dryRun && args.containsKey(OFFSET))) throw new IllegalArgumentException();
            if (query.paged() && (!dryRun || args.containsKey(OFFSET))) throw new IllegalArgumentException();
            var external = new ArrayList<PsdClipMaskDocumentSnapshot>();
            var expected = grantIds.isEmpty()
                    ? null
                    : execution.ui(() -> {
                        var initial = context.get();
                        requireOptionalScope(args, initial);
                        query.resolveState(initial.binding());
                        return initial.binding();
                    });
            for (var id : grantIds) {
                McpRequestRegistry.throwIfCancelled();
                if (grants == null) throw new IllegalArgumentException();
                external.add(grants.readPsd(id, external.size()));
            }
            var selection = new PsdSources(Set.copyOf(documents), external);
            final String requestedPolicy = policy;
            final boolean previewOnly = dryRun;
            final int start = offset;
            return execution.ui(() -> applyPsd(selection, requestedPolicy, previewOnly, expected, args, start, query));
        } catch (RuntimeException e) {
            final String errorCode = code(e);
            final String message = e.getMessage() == null ? errorCode : e.getMessage();
            return envelope(Map.of("ok", false, "error", errorCode, "message", message));
        }
    }

    /** Unclipped layers and layers with existing masks can still contain shadows and highlights. */
    private static int collectBindings(
            final String document,
            final Collection<PsdLayerSnapshot> layers,
            final Set<ArtMeshId> modelIds,
            int count,
            final int offset,
            final McpListQuery query,
            final List<Map<String, Object>> page) {
        for (var layer : layers) {
            for (var id : layer.artMeshIds()) {
                if (!modelIds.contains(id)) continue;
                if (query.accept(layer.name(), layer.layerId(), id.value())
                        && count >= offset
                        && page.size() < MAX_IMPORT_PREVIEW_ROWS) {
                    page.add(Map.of(
                            PSD_ID,
                            document,
                            LAYER_ID,
                            layer.layerId(),
                            LAYER_NAME,
                            layer.name(),
                            MESH_ID,
                            id.value(),
                            CLIPPED,
                            layer.clipping()));
                }
                count++;
            }
        }
        return count;
    }

    private Map<String, Object> applyPsd(
            PsdSources selection,
            String policy,
            boolean dryRun,
            Map<String, Object> expected,
            Map<String, Object> args,
            int offset,
            McpListQuery query) {
        var initial = context.get();
        requireOptionalScope(args, initial);
        final McpExpectedState.Snapshot snapshot = query.resolveState(initial.binding());
        if (expected != null && !expected.equals(initial.binding())) {
            throw new McpDomainSupport.Stale(
                    "Active model state changed while reading PSD grants. " + McpListQuery.STALE_RECOVERY_HINT);
        }
        var model = initial.model();
        var available = model.psdDocuments();
        final var bindings = new ArrayList<Map<String, Object>>();
        int bindingCount = FIRST_BINDING;
        List<Drawable> drawables = model.drawables().all();
        var psdDocs = selection.resolve(available, drawables);
        var drawableById = new LinkedHashMap<ArtMeshId, Drawable>(drawables.size());
        for (var d : drawables) {
            drawableById.put(d.id(), d);
        }
        var candidateDocs = new LinkedHashMap<ArtMeshId, Set<String>>();
        var mergedMasks = new LinkedHashMap<ArtMeshId, LinkedHashSet<ArtMeshId>>();
        int skippedCount = 0;
        for (var doc : psdDocs) {
            var layersById = new LinkedHashMap<String, PsdLayerSnapshot>();
            indexPsdLayers(doc.layers(), layersById);
            if (dryRun) {
                bindingCount = collectBindings(
                        doc.documentId(),
                        layersById.values(),
                        drawableById.keySet(),
                        bindingCount,
                        offset,
                        query,
                        bindings);
            }
            skippedCount += collectPsdClipCandidates(
                    doc.documentId(), doc.layers(), layersById, drawableById.keySet(), candidateDocs, mergedMasks);
        }
        var replacements = new ArrayList<ClipMaskReplacement>();
        var preview = new ArrayList<Map<String, Object>>();
        int conflictCount = 0;
        int plannedCount = 0;
        boolean overwrite = POLICY_OVERWRITE_EXISTING.equals(policy);
        for (var entry : candidateDocs.entrySet()) {
            ArtMeshId target = entry.getKey();
            if (entry.getValue().size() > 1) {
                skippedCount++;
                continue;
            }
            var masksSet = mergedMasks.get(target);
            if (masksSet == null || masksSet.isEmpty()) continue;
            var planned = List.copyOf(masksSet);
            var drawable = drawableById.get(target);
            var existing = drawable.maskIds();
            boolean existingInverted = drawable.invertedMask();
            if (existing.equals(planned) && !existingInverted) {
                skippedCount++;
                continue;
            }
            boolean isConflict = !existing.isEmpty() || existingInverted;
            if (isConflict) {
                conflictCount++;
                if (!overwrite) continue;
            }
            plannedCount++;
            if (!dryRun) replacements.add(new ClipMaskReplacement(target, existing, existingInverted, planned, false));
            if (preview.size() < MAX_IMPORT_PREVIEW_ROWS
                    && (!query.paged()
                            || bindings.stream().anyMatch(row -> target.value().equals(row.get(MESH_ID))))) {
                preview.add(Map.of(
                        "targetId",
                        target.value(),
                        "maskIds",
                        planned.stream().map(ArtMeshId::value).toList()));
            }
        }
        int appliedCount = 0;
        if (!dryRun && !replacements.isEmpty()) {
            model.replaceArtMeshClipMasks(replacements);
            appliedCount = replacements.size();
        }
        var out = new LinkedHashMap<String, Object>();
        out.put("ok", true);
        out.put(McpMaskDomain.DRY_RUN, dryRun);
        out.put(McpMaskDomain.POLICY, policy);
        out.put("psdDocumentCount", psdDocs.size());
        if (dryRun)
            out.put(
                    SOURCES,
                    available.stream()
                            .map(doc -> Map.of(SOURCE_ID, doc.documentId(), SOURCE_NAME, doc.relativePath()))
                            .toList());
        out.put("appliedCount", appliedCount);
        out.put("plannedCount", plannedCount);
        out.put("conflictCount", conflictCount);
        out.put("skippedCount", skippedCount);
        out.put("assignmentsPreview", preview);
        if (dryRun) {
            out.put(LAYERS, bindings);
            if (!query.paged() && bindingCount > offset + bindings.size()) out.put(NEXT, offset + bindings.size());
        }
        return envelope(query.finish(out, snapshot));
    }

    private static void indexPsdLayers(List<PsdLayerSnapshot> layers, Map<String, PsdLayerSnapshot> byId) {
        for (var layer : layers) {
            byId.putIfAbsent(layer.layerId(), layer);
            indexPsdLayers(layer.children(), byId);
        }
    }

    private static int collectPsdClipCandidates(
            String docId,
            List<PsdLayerSnapshot> layers,
            Map<String, PsdLayerSnapshot> byId,
            Set<ArtMeshId> modelIds,
            Map<ArtMeshId, Set<String>> candidateDocs,
            Map<ArtMeshId, LinkedHashSet<ArtMeshId>> mergedMasks) {
        int skips = 0;
        for (var layer : layers) {
            if (layer.clipping()) {
                if (layer.artMeshIds().isEmpty()) skips++;
                String baseId = layer.clippingBaseLayerId().orElse(null);
                PsdLayerSnapshot baseLayer = baseId == null ? null : byId.get(baseId);
                for (var target : layer.artMeshIds()) {
                    if (!modelIds.contains(target)) {
                        skips++;
                        continue;
                    }
                    candidateDocs
                            .computeIfAbsent(target, ignored -> new LinkedHashSet<>())
                            .add(docId);
                    if (baseLayer == null) {
                        skips++;
                        continue;
                    }
                    var baseMasks = new LinkedHashSet<ArtMeshId>();
                    collectSubtreeMasks(baseLayer, baseMasks);
                    var usable = new ArrayList<ArtMeshId>();
                    boolean missingMask = false;
                    for (var mask : baseMasks) {
                        if (target.equals(mask)) continue;
                        if (!modelIds.contains(mask)) {
                            missingMask = true;
                            break;
                        }
                        usable.add(mask);
                    }
                    if (missingMask || usable.isEmpty()) {
                        skips++;
                        continue;
                    }
                    mergedMasks
                            .computeIfAbsent(target, ignored -> new LinkedHashSet<>())
                            .addAll(usable);
                }
            }
            skips += collectPsdClipCandidates(docId, layer.children(), byId, modelIds, candidateDocs, mergedMasks);
        }
        return skips;
    }

    private static void collectSubtreeMasks(PsdLayerSnapshot layer, Set<ArtMeshId> out) {
        out.addAll(layer.artMeshIds());
        for (var child : layer.children()) {
            collectSubtreeMasks(child, out);
        }
    }

    private Map<String, Object> write(final Map<String, Object> args) {
        try {
            final var initial = context.get();
            requireOptionalScope(args, initial);
            final String defaultKind = parseKind(args.get(KIND), KIND_ART_MESH);
            final var edits = list(args.get("replacements"), MAX_TARGETS, false);
            final var model = initial.model();
            final var allDrawables = model.drawables().all();
            final var drawableById = new LinkedHashMap<String, Drawable>(allDrawables.size());
            final var currentGraph = new HashMap<String, List<String>>(allDrawables.size());
            for (Drawable d : allDrawables) {
                final String dId = d.id().value();
                drawableById.put(dId, d);
                currentGraph.put(dId, d.maskIds().stream().map(ArtMeshId::value).toList());
            }
            final var nextGraph = new HashMap<>(currentGraph);
            final var nonEmptyBatch = new ArrayList<ClipMaskReplacement>();
            final var clears = new ArrayList<Map.Entry<Drawable, Boolean>>();
            final var partEdits = new ArrayList<PartMaskEdit>();
            final var seenKeys = new HashSet<String>();
            final var seenMeshTargets = new HashSet<String>();
            for (Object raw : edits) {
                if (!(raw instanceof Map<?, ?> edit))
                    throw new IllegalArgumentException("replacement must be an object");
                final String targetKind = parseKind(edit.get(KIND), defaultKind);
                final String objectId = McpDomainSupport.text(edit.get("objectId"), 4096);
                if (!seenKeys.add(targetKind + ":" + objectId)) {
                    throw new IllegalArgumentException("Duplicate mask replacement target: " + objectId);
                }
                final List<String> maskIds = ids(edit.get("maskIds"), MAX_OBJECTS, true);
                for (String maskId : maskIds) {
                    if (!drawableById.containsKey(maskId)) {
                        throw new NoSuchElementException("Unknown mask ArtMesh: " + maskId);
                    }
                }
                if (KIND_PART.equals(targetKind)) {
                    final Part target = model.parts().find(new PartId(objectId));
                    final Boolean inverted =
                            edit.containsKey("inverted") ? Boolean.TRUE.equals(edit.get("inverted")) : null;
                    partEdits.add(new PartMaskEdit(
                            target, maskIds.stream().map(ArtMeshId::new).toList(), inverted));
                    continue;
                }
                final Drawable target = drawableById.get(objectId);
                if (target == null) throw new NoSuchElementException("Unknown ArtMesh: " + objectId);
                if (maskIds.contains(objectId)) {
                    throw new IllegalArgumentException("ArtMesh cannot clip to itself: " + objectId);
                }
                seenMeshTargets.add(objectId);
                final boolean inverted = edit.containsKey("inverted")
                        ? Boolean.TRUE.equals(edit.get("inverted"))
                        : target.invertedMask();
                nextGraph.put(objectId, maskIds);
                if (maskIds.isEmpty()) {
                    clears.add(Map.entry(target, inverted));
                } else {
                    nonEmptyBatch.add(new ClipMaskReplacement(
                            target.id(),
                            target.maskIds(),
                            target.invertedMask(),
                            maskIds.stream().map(ArtMeshId::new).toList(),
                            inverted));
                }
            }
            for (String targetId : seenMeshTargets) {
                for (String maskId : nextGraph.getOrDefault(targetId, List.of())) {
                    if (!currentGraph.getOrDefault(targetId, List.of()).contains(maskId)
                            && reaches(maskId, targetId, nextGraph, new HashSet<>())) {
                        throw new IllegalArgumentException("New cyclic masks unsupported");
                    }
                }
            }
            final RuntimeException[] innerFailure = new RuntimeException[1];
            final var tx = McpTransactionDomain.executeOrJoin(
                    cubism.authoringTransactions(), AuthoringTransactionOptions.of("MCP clipping masks"), () -> {
                        try {
                            if (!nonEmptyBatch.isEmpty()) {
                                model.replaceArtMeshClipMasks(nonEmptyBatch);
                            }
                            for (Map.Entry<Drawable, Boolean> clear : clears) {
                                clear.getKey().setClippingMaskIds(List.of());
                                clear.getKey().setInvertedMask(clear.getValue());
                            }
                            for (PartMaskEdit partEdit : partEdits) {
                                partEdit.part().setMaskIds(partEdit.maskIds());
                                if (partEdit.inverted() != null) {
                                    partEdit.part().setInvertClippingMask(partEdit.inverted());
                                }
                            }
                            return Boolean.TRUE;
                        } catch (RuntimeException ex) {
                            innerFailure[0] = ex;
                            throw ex;
                        }
                    });
            final var out = new LinkedHashMap<String, Object>();
            out.put("ok", tx.successful());
            out.put("appliedCount", edits.size());
            out.put("transactionOutcome", tx.outcome().name());
            out.put("state", context.get().binding());
            if (!tx.successful()) {
                out.put("error", tx.outcome().name());
                final String detail = innerFailure[0] != null
                        ? innerFailure[0].getClass().getSimpleName() + ": " + innerFailure[0].getMessage()
                        : tx.outcome().name();
                out.put("message", "Mask write did not commit (" + tx.outcome().name() + "): " + detail);
            }
            return envelope(out);
        } catch (RuntimeException failure) {
            final String code = code(failure);
            return envelope(Map.of(
                    "ok", false, "error", code, "message", failure.getMessage() == null ? code : failure.getMessage()));
        }
    }

    private static void requireOptionalScope(
            final Map<String, Object> args, final McpStoredAuthoringDomain.Context current) {
        if (args.containsKey("documentId")
                && !McpDomainSupport.text(args.get("documentId"), 4096)
                        .equals(current.binding().get("documentId"))) {
            throw new McpDomainSupport.Stale();
        }
        if (args.containsKey("modelId")
                && !McpDomainSupport.text(args.get("modelId"), 4096)
                        .equals(current.binding().get("modelId"))) {
            throw new McpDomainSupport.Stale();
        }
    }

    private List<Mask> captureParts(final McpStoredAuthoringDomain.Context current, final List<String> ids) {
        final var objects = new ArrayList<Mask>(ids.size());
        for (String id : ids) {
            final Part part = current.model().parts().find(new PartId(id));
            final var masks = part.maskIds().stream()
                    .map(v -> McpDomainSupport.text(v.value(), 4096))
                    .toList();
            if (masks.size() > MAX_EXPANDED_OBJECTS) throw new McpDomainSupport.Budget(SOURCE_LIMIT);
            if (new HashSet<>(masks).size() != masks.size()) {
                throw new IllegalArgumentException("Duplicate mask sources for " + id);
            }
            String parentPartId = null;
            try {
                parentPartId = part.parentId()
                        .map(v -> McpDomainSupport.text(v.value(), 4096))
                        .orElse(null);
            } catch (RuntimeException ignored) {
                parentPartId = null;
            }
            objects.add(new Mask(id, id, parentPartId, null, masks, part.invertClippingMask()));
        }
        if (!current.binding().equals(context.get().binding())) throw new McpDomainSupport.Stale();
        return List.copyOf(objects);
    }

    private static String parseKind(final Object raw, final String fallback) {
        if (raw == null) return fallback;
        final String kind = McpDomainSupport.text(raw, 32);
        if (!KIND_ART_MESH.equals(kind) && !KIND_PART.equals(kind)) {
            throw new IllegalArgumentException("Unsupported mask target kind: " + kind);
        }
        return kind;
    }

    private record PartMaskEdit(Part part, List<ArtMeshId> maskIds, Boolean inverted) {}

    private List<Mask> capture(McpStoredAuthoringDomain.Context current, List<String> ids, boolean closure) {
        var scope = new LinkedHashSet<>(ids);
        var pending = new ArrayList<>(ids);
        var objects = new ArrayList<Mask>();
        for (int i = 0; i < pending.size(); i++) {
            var id = pending.get(i);
            var mesh = current.model().drawables().find(new ArtMeshId(id));
            var masks = mesh.maskIds().stream()
                    .map(v -> McpDomainSupport.text(v.value(), 4096))
                    .toList();
            if (masks.size() > MAX_EXPANDED_OBJECTS) throw new McpDomainSupport.Budget(SOURCE_LIMIT);
            if (new HashSet<>(masks).size() != masks.size())
                throw new IllegalArgumentException("Duplicate mask sources for " + id);
            objects.add(new Mask(
                    id,
                    McpDomainSupport.text(mesh.guid(), 4096),
                    mesh.parentPartId()
                            .map(v -> McpDomainSupport.text(v.value(), 4096))
                            .orElse(null),
                    mesh.parentDeformerId()
                            .map(v -> McpDomainSupport.text(v.value(), 4096))
                            .orElse(null),
                    masks,
                    mesh.invertedMask()));
            if (closure)
                for (String mask : masks)
                    if (scope.add(mask)) {
                        if (scope.size() > MAX_EXPANDED_OBJECTS) throw new McpDomainSupport.Budget(DEPENDENCY_LIMIT);
                        pending.add(mask);
                    }
        }
        if (!current.binding().equals(context.get().binding())) throw new McpDomainSupport.Stale();
        return List.copyOf(objects);
    }

    private static boolean reaches(String id, String target, Map<String, List<String>> graph, Set<String> seen) {
        if (id.equals(target)) return true;
        if (!seen.add(id)) return false;
        for (String next : graph.getOrDefault(id, List.of())) if (reaches(next, target, graph, seen)) return true;
        return false;
    }

    private static String code(RuntimeException e) {
        if (e instanceof McpExpectedState.ValidationException validation) return validation.code();
        return McpDomainSupport.errorCode(e, "READ_OR_PREFLIGHT_FAILED");
    }

    private static List<?> list(Object raw, int max, boolean empty) {
        if (!(raw instanceof List<?> l) || l.size() > max || (!empty && l.isEmpty()))
            throw new IllegalArgumentException();
        return l;
    }

    private static List<String> ids(Object raw, int max, boolean empty) {
        var ids = list(raw, max, empty).stream()
                .map(v -> McpDomainSupport.text(v, 4096))
                .toList();
        if (new HashSet<>(ids).size() != ids.size()) throw new IllegalArgumentException();
        return ids;
    }

    private record Mask(
            String objectId,
            String sourceGuid,
            String parentPartId,
            String parentDeformerId,
            List<String> maskIds,
            boolean inverted) {
        Map<String, Object> json() {
            var m = new LinkedHashMap<String, Object>();
            m.put("objectId", objectId);
            m.put("sourceGuid", sourceGuid);
            m.put("parentPartId", parentPartId);
            m.put("parentDeformerId", parentDeformerId);
            m.put("maskIds", maskIds);
            m.put("inverted", inverted);
            return Collections.unmodifiableMap(m);
        }
    }
}
