package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpWriteResults.*;

import dev.turboism.plugin.psd.PsdSources;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.clipmask.ClipMaskReplacement;
import dev.turboism.sdk.cubism.clipmask.PsdClipMaskDocumentSnapshot;
import dev.turboism.sdk.cubism.clipmask.PsdClipMaskDocumentSnapshot.PsdLayerSnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.transaction.*;
import java.util.*;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Session-issued, bounded mask dependency snapshots and conditional native batch replacement. */
final class McpMaskDomain {
    static final String READ = "turboism.authoring.masks.read",
            WRITE = "turboism.authoring.masks.write",
            IMPORT_PSD = "turboism.authoring.masks.import_psd",
            RESULT = "turboism.authoring.masks.result";
    static final int MAX_OBJECTS = 64, MAX_TARGETS = 64, MAX_OPERATIONS = 256;
    static final int MAX_EXPANDED_OBJECTS = 256;
    static final String INCLUDE_DEPENDENCIES = "includeDependencies";
    private static final String DEPENDENCY_LIMIT = "Mask dependencies exceed " + MAX_EXPANDED_OBJECTS
            + " objects. Read with includeDependencies:false and request maskIds in separate batches.";
    private static final String SOURCE_LIMIT = "An ArtMesh has more than " + MAX_EXPANDED_OBJECTS + " mask sources.";
    static final int MAX_IMPORT_PREVIEW_ROWS = McpListQuery.MAX_SIZE;
    static final String DRY_RUN = "dryRun";
    static final String POLICY = "overwritePolicy";
    static final String DOCUMENT = "documentId";
    static final String MODEL = "modelId";
    static final String OFFSET = "layerOffset";
    static final String NEXT = "nextLayerOffset";
    static final String LAYERS = "layerBindings";
    static final String PSD_ID = "psdDocumentId";
    static final String LAYER_ID = "layerId";
    static final String LAYER_NAME = "layerName";
    static final String MESH_ID = "objectId";
    static final String CLIPPED = "clipping";
    private static final int FIRST_BINDING = 0;
    static final String PSD_IDS = "psdDocumentIds", GRANTS = "grantIds";
    static final String SOURCES = "availablePsdDocuments", SOURCE_ID = "documentId", SOURCE_NAME = "fileName";
    private final McpFileGrantDomain grants;
    private static final String POLICY_SKIP_EXISTING = "SKIP_EXISTING";
    private static final String POLICY_OVERWRITE_EXISTING = "OVERWRITE_EXISTING";
    static final long TTL = java.time.Duration.ofMinutes(5).toNanos();
    private final CubismFacade cubism;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> context;
    private final LongSupplier clock;
    private final Map<String, Snapshot> snapshots = new LinkedHashMap<>();
    private final Map<Key, Operation> operations = new HashMap<>();

    McpMaskDomain(
            CubismFacade cubism, McpExecutionBridge execution, Supplier<McpStoredAuthoringDomain.Context> context) {
        this(cubism, execution, context, System::nanoTime);
    }

    McpMaskDomain(
            CubismFacade cubism,
            McpExecutionBridge execution,
            Supplier<McpStoredAuthoringDomain.Context> context,
            LongSupplier clock) {
        this(cubism, execution, context, clock, null);
    }

    McpMaskDomain(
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

    McpToolCatalog tools() {
        var versions = ReviewedVersions.since("5.0.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        McpMaskSchemas.definition(READ),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        execution,
                        this::read),
                McpRegisteredTool.typed(
                        McpMaskSchemas.definition(WRITE),
                        McpOperationEffect.TRANSACTION_CONTROL,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.write",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "clip_mask_batch",
                                        McpOperationEffect.TRANSACTION_CONTROL,
                                        false,
                                        McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                        versions,
                                        "Batched ArtMesh clip-mask replacement or clearing in one Undo transaction."))),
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
            var objects = capture(
                    initial,
                    ids(args.get("objectIds"), MAX_OBJECTS, false),
                    !Boolean.FALSE.equals(args.get(INCLUDE_DEPENDENCIES)));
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
                    case DOCUMENT, MODEL, McpListQuery.CONTAINS, McpListQuery.PAGE, McpListQuery.SIZE -> {}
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
            return envelope(Map.of("ok", false, "error", code(e)));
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
        if (expected != null && !expected.equals(initial.binding())) throw new IllegalStateException();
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
        return envelope(query.finish(out));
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
            final var seenTargets = new HashSet<String>();
            for (Object raw : edits) {
                if (!(raw instanceof Map<?, ?> edit))
                    throw new IllegalArgumentException("replacement must be an object");
                final String objectId = McpDomainSupport.text(edit.get("objectId"), 4096);
                if (!seenTargets.add(objectId)) {
                    throw new IllegalArgumentException("Duplicate mask replacement target: " + objectId);
                }
                final Drawable target = drawableById.get(objectId);
                if (target == null) throw new NoSuchElementException("Unknown ArtMesh: " + objectId);
                final List<String> maskIds = ids(edit.get("maskIds"), MAX_OBJECTS, true);
                if (maskIds.contains(objectId)) {
                    throw new IllegalArgumentException("ArtMesh cannot clip to itself: " + objectId);
                }
                for (String maskId : maskIds) {
                    if (!drawableById.containsKey(maskId)) {
                        throw new NoSuchElementException("Unknown mask ArtMesh: " + maskId);
                    }
                }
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
            for (String targetId : seenTargets) {
                for (String maskId : nextGraph.getOrDefault(targetId, List.of())) {
                    if (!currentGraph.getOrDefault(targetId, List.of()).contains(maskId)
                            && reaches(maskId, targetId, nextGraph, new HashSet<>())) {
                        throw new IllegalArgumentException("New cyclic masks unsupported");
                    }
                }
            }
            final var tx = cubism.authoringTransactions()
                    .execute(AuthoringTransactionOptions.of("MCP ArtMesh masks"), () -> {
                        if (!nonEmptyBatch.isEmpty()) {
                            model.replaceArtMeshClipMasks(nonEmptyBatch);
                        }
                        for (Map.Entry<Drawable, Boolean> clear : clears) {
                            clear.getKey().setClippingMaskIds(List.of());
                            clear.getKey().setInvertedMask(clear.getValue());
                        }
                        return Boolean.TRUE;
                    });
            final var out = new LinkedHashMap<String, Object>();
            out.put("ok", tx.successful());
            out.put("appliedCount", edits.size());
            out.put("transactionOutcome", tx.outcome().name());
            out.put("state", context.get().binding());
            if (!tx.successful()) {
                out.put("error", tx.outcome().name());
                out.put("message", "Mask write did not commit: " + tx.outcome().name());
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
            throw new Stale();
        }
        if (args.containsKey("modelId")
                && !McpDomainSupport.text(args.get("modelId"), 4096)
                        .equals(current.binding().get("modelId"))) {
            throw new Stale();
        }
    }

    private Map<String, Object> result(Map<String, Object> args) {
        fields(args, "operationId");
        String id = McpDomainSupport.text(args.get("operationId"), 128);
        synchronized (operations) {
            var retained = operations.get(new Key(McpRequestRegistry.currentSessionId(), id));
            return envelope(
                    retained == null
                            ? out(id, "OUTCOME_UNKNOWN", "NOT_FOUND", null, null, null, null, false)
                            : retained.output);
        }
    }

    /** Releases every snapshot and retained operation of a closed or expired session. */
    void dropSession(String session) {
        synchronized (snapshots) {
            snapshots.values().removeIf(snapshot -> snapshot.session().equals(session));
        }
        synchronized (operations) {
            operations.keySet().removeIf(key -> key.session().equals(session));
        }
    }

    private void finish(Key key, Map<String, Object> output) {
        synchronized (operations) {
            var old = operations.get(key);
            operations.put(key, new Operation(old.fingerprint, output));
        }
    }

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
            if (masks.size() > MAX_EXPANDED_OBJECTS) throw new Budget(SOURCE_LIMIT);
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
                        if (scope.size() > MAX_EXPANDED_OBJECTS) throw new Budget(DEPENDENCY_LIMIT);
                        pending.add(mask);
                    }
        }
        if (!current.binding().equals(context.get().binding())) throw new Stale();
        return List.copyOf(objects);
    }

    private void verify(State expected, boolean history) {
        var current = context.get();
        if (history ? !expected.binding.equals(current.binding()) : !scopeEquals(expected.binding, current.binding()))
            throw new Stale();
        if (!expected.objects.equals(
                capture(current, expected.objects.stream().map(o -> o.objectId).toList(), false))) throw new Stale();
        var end = context.get();
        if (!current.binding().equals(end.binding())) throw new Stale();
    }

    private static boolean scopeEquals(Map<String, Object> a, Map<String, Object> b) {
        return List.of("documentId", "modelId", "historyGeneration", "historyDocumentBinding", "historyManagerBinding")
                .stream()
                .allMatch(k -> Objects.equals(a.get(k), b.get(k)));
    }

    private static void requireScope(Map<String, Object> args, McpStoredAuthoringDomain.Context context) {
        if (!McpDomainSupport.text(args.get("documentId"), 4096)
                        .equals(context.binding().get("documentId"))
                || !McpDomainSupport.text(args.get("modelId"), 4096)
                        .equals(context.binding().get("modelId"))) throw new Stale();
    }

    private void prune() {
        long now = clock.getAsLong();
        snapshots.values().removeIf(v -> now - v.created >= TTL);
    }

    private static void rejectNewCycles(List<Mask> before, List<Mask> after) {
        var original = new HashMap<String, List<String>>();
        var graph = new HashMap<String, List<String>>();
        before.forEach(o -> original.put(o.objectId, o.maskIds));
        after.forEach(o -> graph.put(o.objectId, o.maskIds));
        for (var object : after)
            for (String mask : object.maskIds)
                if (!original.get(object.objectId).contains(mask)
                        && reaches(mask, object.objectId, graph, new HashSet<>()))
                    throw new IllegalArgumentException("New cyclic masks unsupported");
    }

    private static boolean reaches(String id, String target, Map<String, List<String>> graph, Set<String> seen) {
        if (id.equals(target)) return true;
        if (!seen.add(id)) return false;
        for (String next : graph.getOrDefault(id, List.of())) if (reaches(next, target, graph, seen)) return true;
        return false;
    }

    private static String code(RuntimeException e) {
        if (e instanceof Stale || e instanceof McpStoredAuthoringDomain.Stale) return "STALE_STATE";
        if (e instanceof McpStoredAuthoringDomain.NoModel) return "NO_ACTIVE_MODEL";
        if (e instanceof NoSuchElementException) return "NOT_FOUND";
        if (e instanceof Budget) return "BUDGET_EXCEEDED";
        if (e instanceof SecurityException || e instanceof dev.turboism.sdk.permission.CubismPermissionException)
            return "PERMISSION_DENIED";
        if (e instanceof UnsupportedOperationException) return "UNAVAILABLE";
        if (e instanceof IllegalArgumentException) return "INVALID_ARGUMENT";
        return "READ_OR_PREFLIGHT_FAILED";
    }

    private static Map<String, Object> fields(Object raw, String... keys) {
        if (!(raw instanceof Map<?, ?> m) || !m.keySet().equals(Set.of(keys))) throw new IllegalArgumentException();
        var result = new LinkedHashMap<String, Object>();
        m.forEach((k, v) -> result.put((String) k, v));
        return result;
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

    private record State(Map<String, Object> binding, List<Mask> objects) {
        State {
            binding = Map.copyOf(binding);
            objects = List.copyOf(objects);
        }

        Map<String, Object> json() {
            return Map.of(
                    "state",
                    binding,
                    "objects",
                    objects.stream().map(Mask::json).toList());
        }
    }

    private record Snapshot(String session, State state, long created) {}

    private record Key(String session, String id) {}

    private record Operation(String fingerprint, Map<String, Object> output) {}

    private static final class Stale extends IllegalStateException {}

    private static final class Budget extends IllegalArgumentException {
        private Budget(final String message) {
            super(message);
        }
    }
}
