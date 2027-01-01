package dev.turboism.plugin.mcp.domain.mesh;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomainTest;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.mesh.drawable.McpMaskDomain;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.clipmask.ClipMaskReplacement;
import dev.turboism.sdk.cubism.clipmask.PsdClipMaskDocumentSnapshot;
import dev.turboism.sdk.cubism.clipmask.PsdClipMaskDocumentSnapshot.PsdLayerSnapshot;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.function.BiFunction;
import org.junit.jupiter.api.Test;

final class McpMaskDomainTest {
    @Test
    void previewsClippedAndIndependentLayersAndAppliesOnlyMissingMasksInScope() {
        var f = new Fixture();
        var base = new PsdLayerSnapshot(
                "base", "Iris", true, false, List.of(new ArtMeshId("a")), Optional.empty(), List.of());
        var shadow = new PsdLayerSnapshot(
                "shade", "Iris shadow", true, true, List.of(new ArtMeshId("b")), Optional.of("base"), List.of());
        var light = new PsdLayerSnapshot(
                "light", "Lower eye highlight", true, false, List.of(new ArtMeshId("c")), Optional.empty(), List.of());
        f.sources = List.of(new PsdClipMaskDocumentSnapshot("eye", "eye.psd", List.of(base, shadow, light)));
        var preview = f.call(McpMaskDomain.IMPORT_PSD, Map.of("dryRun", true, "layerOffset", 1));
        assertEquals(1, preview.get("plannedCount"), preview::toString);
        assertEquals(List.of(Map.of("targetId", "b", "maskIds", List.of("a"))), preview.get("assignmentsPreview"));
        assertEquals(
                List.of(
                        Map.of(
                                "psdDocumentId",
                                "eye",
                                "layerId",
                                "shade",
                                "layerName",
                                "Iris shadow",
                                "objectId",
                                "b",
                                "clipping",
                                true),
                        Map.of(
                                "psdDocumentId",
                                "eye",
                                "layerId",
                                "light",
                                "layerName",
                                "Lower eye highlight",
                                "objectId",
                                "c",
                                "clipping",
                                false)),
                preview.get("layerBindings"));
        var page =
                f.call(McpMaskDomain.IMPORT_PSD, Map.of("dryRun", true, "contains", "IRIS", "pageSize", 1, "page", 2));
        assertEquals(2L, ((Map<?, ?>) page.get("pagination")).get("total"));
        assertEquals(preview.get("assignmentsPreview"), page.get("assignmentsPreview"));
        assertFalse(page.containsKey("nextLayerOffset"));
        assertEquals(
                List.of(),
                f.call(McpMaskDomain.IMPORT_PSD, Map.of("dryRun", true, "contains", "highlight"))
                        .get("assignmentsPreview"));
        assertEquals(
                false,
                f.call(McpMaskDomain.IMPORT_PSD, Map.of("contains", "iris")).get("ok"));
        assertEquals(
                false,
                f.call(McpMaskDomain.IMPORT_PSD, Map.of("dryRun", true, "page", 1, "layerOffset", 0))
                        .get("ok"));
        assertEquals(
                false,
                f.call(McpMaskDomain.IMPORT_PSD, Map.of("layerOffset", 1)).get("ok"));
        assertEquals(
                "STALE_STATE",
                f.call(McpMaskDomain.IMPORT_PSD, Map.of("modelId", "other")).get("error"));
        assertEquals(0, f.writes);
        var apply = Map.<String, Object>of("documentId", "doc", "modelId", "model", "overwritePolicy", "SKIP_EXISTING");
        assertEquals(1, f.call(McpMaskDomain.IMPORT_PSD, apply).get("appliedCount"));
        assertEquals(List.of("a"), f.objects.get("b").masks());
        f.objects.put("b", new ObjectState("guid-b", List.of("c"), true, null));
        assertEquals(1, f.call(McpMaskDomain.IMPORT_PSD, apply).get("conflictCount"));
        assertEquals(1, f.writes);
        assertTrue(f.objects.get("b").inverted());
    }

    @Test
    void pagesLayerBindingsWithoutRepeatingMaskWrites() {
        var f = new Fixture();
        final int limit = McpMaskDomain.MAX_IMPORT_PREVIEW_ROWS;
        var layers = java.util.stream.IntStream.rangeClosed(0, limit)
                .mapToObj(i -> new PsdLayerSnapshot(
                        "layer" + i,
                        "Light " + i,
                        true,
                        false,
                        List.of(new ArtMeshId("a")),
                        Optional.empty(),
                        List.of()))
                .toList();
        f.sources = List.of(new PsdClipMaskDocumentSnapshot("eye", "eye.psd", layers));
        var first = f.call(McpMaskDomain.IMPORT_PSD, Map.of("dryRun", true));
        assertEquals(limit, first.get("nextLayerOffset"));
        var last =
                f.call(McpMaskDomain.IMPORT_PSD, Map.of("dryRun", true, "layerOffset", first.get("nextLayerOffset")));
        assertEquals(1, ((List<?>) last.get("layerBindings")).size());
        assertFalse(last.containsKey("nextLayerOffset"));
        assertEquals(0, f.writes);
    }

    @Test
    void separatesRequestedMeshesFromExpandedMaskDependencies() {
        var f = new Fixture();
        var ids = java.util.stream.IntStream.range(0, 48)
                .mapToObj(i -> "ArtMesh" + i)
                .toList();
        for (String id : ids) {
            f.objects.put(id, new ObjectState(id, List.of(id + "Base"), false, null));
            f.objects.put(id + "Base", new ObjectState(id + "Base", List.of(), false, null));
        }
        var full = f.call(McpMaskDomain.READ, Map.of("objectIds", ids));
        assertEquals(96, ((List<?>) full.get("objects")).size());
        var direct = f.call(McpMaskDomain.READ, Map.of("objectIds", ids, "includeDependencies", false));
        var rows = (List<?>) direct.get("objects");
        assertEquals(48, rows.size());
        assertEquals(List.of("ArtMesh0Base"), ((Map<?, ?>) rows.get(0)).get("maskIds"));
        for (int i = 0; i < McpMaskDomain.MAX_EXPANDED_OBJECTS; i++) {
            f.objects.put("link" + i, new ObjectState("link" + i, List.of("link" + (i + 1)), false, null));
        }
        var exceeded = f.read("link0");
        assertEquals("BUDGET_EXCEEDED", exceeded.get("error"));
        assertTrue(exceeded.get("message").toString().contains("includeDependencies:false"));
    }

    @Test
    void selectsModelSourcesAndRejectsStaleOrEmptySelections() {
        var f = new Fixture();
        f.sources = List.of(document("first", "b"), document("second", "c"));
        var preview = f.call(McpMaskDomain.IMPORT_PSD, Map.of("dryRun", true));
        assertEquals(
                List.of(
                        Map.of("documentId", "first", "fileName", "first.psd"),
                        Map.of("documentId", "second", "fileName", "second.psd")),
                preview.get("availablePsdDocuments"));
        assertEquals(2, preview.get("plannedCount"));
        assertThrows(
                McpToolCatalog.SchemaMismatch.class,
                () -> f.call(McpMaskDomain.IMPORT_PSD, Map.of("psdDocumentIds", List.of())));
        for (var ids : List.of(List.of("stale"), List.of("first", "first")))
            assertEquals(
                    false,
                    f.call(McpMaskDomain.IMPORT_PSD, Map.of("psdDocumentIds", ids))
                            .get("ok"));
        assertEquals(0, f.writes);
        var result = f.call(McpMaskDomain.IMPORT_PSD, Map.of("psdDocumentIds", List.of("first")));
        assertEquals(1, result.get("appliedCount"), result.toString());
        assertEquals(List.of("a"), f.objects.get("b").masks);
    }

    @Test
    void readsTwoAuthorizedFilesInOneBatchAndRejectsGrantReplay() {
        var f = new Fixture();
        f.sources = List.of(document("first", "b"), document("second", "c"));
        var files = new McpFileGrantDomainTest.Fixture();
        files.layers = document("source", "b").layers();
        var grants = new java.util.ArrayList<String>();
        for (String id : List.of("first", "second")) {
            var request = new LinkedHashMap<>(files.args(id));
            request.put("allowedExtensions", List.of("psd"));
            files.call(McpFileGrantDomain.REQUEST, request);
            files.grant(new McpFileGrantDomainTest.Handle() {
                public String displayName() {
                    return id + ".psd";
                }
            });
            grants.add((String) files.status(id).get("grantId"));
        }
        var tools = new McpMaskDomain(
                        f.facade,
                        f.execution,
                        () -> new McpStoredAuthoringDomain.Context(f.model, f.binding()),
                        () -> f.now,
                        files.domain)
                .tools();
        var args = Map.<String, Object>of("grantIds", grants);
        var result = McpRequestRegistry.inSession(files.session, () -> tools.call(McpMaskDomain.IMPORT_PSD, args));
        var output = (Map<?, ?>) result.get("structuredContent");
        assertEquals(2, output.get("appliedCount"), output.toString());
        assertEquals(1, f.writes);
        var replay = McpRequestRegistry.inSession(files.session, () -> tools.call(McpMaskDomain.IMPORT_PSD, args));
        assertEquals(false, ((Map<?, ?>) replay.get("structuredContent")).get("ok"));
        assertEquals(1, f.writes);
        files.domain.close();
    }

    private static PsdClipMaskDocumentSnapshot document(String id, String target) {
        var base = new PsdLayerSnapshot("base", "a", true, List.of(new ArtMeshId("a")), Optional.empty(), List.of());
        var child = new PsdLayerSnapshot(
                "child", "b", true, List.of(new ArtMeshId(target)), Optional.of("base"), List.of());
        return new PsdClipMaskDocumentSnapshot(id, id + ".psd", List.of(base, child));
    }

    @Test
    void readsWritesAndClearsMasksInSingleTransaction() {
        var f = new Fixture();
        var read = f.read("a", "b");
        assertEquals(true, read.get("ok"), read.toString());
        assertEquals(2, ((List<?>) read.get("objects")).size());

        var write =
                f.write(Map.of("replacements", List.of(edit("a", List.of("b"), false), edit("b", List.of("c"), true))));
        assertEquals(true, write.get("ok"), write.toString());
        assertEquals(2, write.get("appliedCount"));
        assertEquals(1, f.transactions);
        assertEquals(List.of("b"), f.objects.get("a").masks());
        assertEquals(List.of("c"), f.objects.get("b").masks());
        assertTrue(f.objects.get("b").inverted());

        // Clearing via empty maskIds must succeed cleanly.
        var cleared = f.write(Map.of("replacements", List.of(edit("b", List.of(), false))));
        assertEquals(true, cleared.get("ok"), cleared.toString());
        assertEquals(List.of(), f.objects.get("b").masks());
        assertFalse(f.objects.get("b").inverted());
    }

    @Test
    void rejectsSelfReferenceCyclesDuplicatesAndUnknownTargetsBeforeTransaction() {
        var f = new Fixture();
        assertEquals(
                false,
                f.write(Map.of("replacements", List.of(edit("a", List.of("a"), false))))
                        .get("ok"));
        assertEquals(
                false,
                f.write(Map.of("replacements", List.of(edit("a", List.of("b"), false), edit("b", List.of("a"), false))))
                        .get("ok"));
        assertEquals(
                false,
                f.write(Map.of("replacements", List.of(edit("a", List.of("b"), false), edit("a", List.of("c"), false))))
                        .get("ok"));
        assertEquals(
                false,
                f.write(Map.of("replacements", List.of(edit("missing", List.of("b"), false))))
                        .get("ok"));
        assertEquals(0, f.transactions);
    }

    @Test
    void partialFailureRollsBackEntireBatch() {
        var f = new Fixture();
        f.failAfterFirst = true;
        var out =
                f.write(Map.of("replacements", List.of(edit("a", List.of("b"), false), edit("b", List.of("c"), true))));
        assertEquals(false, out.get("ok"));
        assertEquals("ROLLED_BACK", out.get("transactionOutcome"));
        assertEquals(List.of(), f.objects.get("a").masks());
        assertEquals(List.of(), f.objects.get("b").masks());
    }

    @Test
    void rejectsStaleDocumentScope() {
        var f = new Fixture();
        var out = f.write(Map.of("documentId", "other-doc", "replacements", List.of(edit("a", List.of("b"), false))));
        assertEquals(false, out.get("ok"));
        assertEquals("STALE_STATE", out.get("error"));
        assertEquals(0, f.transactions);
    }

    @Test
    void readsAndWritesPartClippingMasksAndFailsClosedWhenPre53() {
        var f = new Fixture();
        var read = f.read(Map.of("kind", "part", "objectIds", List.of("part1")));
        assertEquals(true, read.get("ok"));
        @SuppressWarnings("unchecked")
        var readObjects = (List<Map<String, Object>>) read.get("objects");
        assertEquals(1, readObjects.size());
        assertEquals("part1", readObjects.get(0).get("objectId"));
        assertEquals(List.of(), readObjects.get(0).get("maskIds"));

        // Invalid maskId referencing non-drawable fails preflight before opening transaction
        var bad = f.write(Map.of("kind", "part", "replacements", List.of(edit("part1", List.of("missing"), true))));
        assertEquals(false, bad.get("ok"));
        assertEquals("NOT_FOUND", bad.get("error"));
        assertEquals(0, f.transactions);

        // Valid write updates both maskIds and invertClippingMask inside one transaction
        var write = f.write(Map.of("kind", "part", "replacements", List.of(edit("part1", List.of("a", "b"), true))));
        assertEquals(true, write.get("ok"));
        assertEquals("COMMITTED", write.get("transactionOutcome"));
        assertEquals(1, f.transactions);
        assertEquals(List.of("a", "b"), f.parts.get("part1").masks());
        assertEquals(true, f.parts.get("part1").inverted());

        // Pre-5.3 host fails closed and rolls back without partial writes
        f.part53Supported = false;
        var pre53 = f.write(Map.of("kind", "part", "replacements", List.of(edit("part1", List.of("c"), false))));
        assertEquals(false, pre53.get("ok"));
        assertEquals("ROLLED_BACK", pre53.get("transactionOutcome"));
        assertEquals(List.of("a", "b"), f.parts.get("part1").masks());
        assertEquals(true, f.parts.get("part1").inverted());
    }

    static Map<String, Object> edit(String id, List<String> masks, boolean invert) {
        return Map.of("objectId", id, "maskIds", masks, "inverted", invert);
    }

    private record ObjectState(String guid, List<String> masks, boolean inverted, String parent) {}

    private static final class Fixture {
        long now, revision = 1;
        String document = "doc";
        int writes, transactions;
        boolean failAfterFirst, unavailable;
        boolean part53Supported = true;
        List<PsdClipMaskDocumentSnapshot> sources = List.of();
        final Map<String, ObjectState> objects = new LinkedHashMap<>();
        final Map<String, ObjectState> parts = new LinkedHashMap<>();

        @SuppressWarnings("unchecked")
        final CubismModel model = proxy(CubismModel.class, (name, args) -> {
            if (name.equals("psdDocuments")) return sources;
            if (name.equals("drawables"))
                return proxy(Drawables.class, (m, a) -> switch (m) {
                    case "all" -> objects.keySet().stream().map(this::drawable).toList();
                    case "find" -> drawable(((ArtMeshId) a[0]).value());
                    default -> throw new AssertionError(m);
                });
            if (name.equals("parts"))
                return proxy(Parts.class, (m, a) -> switch (m) {
                    case "find" -> part(((PartId) a[0]).value());
                    default -> throw new AssertionError(m);
                });
            if (name.equals("replaceArtMeshClipMasks")) {
                writes++;
                int count = 0;
                for (var edit : (List<ClipMaskReplacement>) args[0]) {
                    var old = objects.get(edit.targetArtMeshId().value());
                    objects.put(
                            edit.targetArtMeshId().value(),
                            new ObjectState(
                                    old.guid,
                                    edit.replacementMaskArtMeshIds().stream()
                                            .map(ArtMeshId::value)
                                            .toList(),
                                    edit.replacementInverted(),
                                    old.parent));
                    if (failAfterFirst && ++count == 1) throw new IllegalStateException("partial");
                }
                return null;
            }
            throw new AssertionError(name);
        });

        @SuppressWarnings("unchecked")
        private Drawable drawable(String id) {
            if (!objects.containsKey(id)) throw new NoSuchElementException();
            return proxy(Drawable.class, (n, v) -> {
                var state = objects.get(id);
                return switch (n) {
                    case "id" -> new ArtMeshId(id);
                    case "guid" -> state.guid;
                    case "maskIds" -> state.masks.stream().map(ArtMeshId::new).toList();
                    case "invertedMask" -> state.inverted;
                    case "parentPartId" -> Optional.empty();
                    case "parentDeformerId" -> Optional.ofNullable(state.parent).map(DeformerId::new);
                    case "setClippingMaskIds" -> {
                        var ids = ((List<ArtMeshId>) v[0])
                                .stream().map(ArtMeshId::value).toList();
                        objects.put(id, new ObjectState(state.guid, ids, state.inverted, state.parent));
                        yield null;
                    }
                    case "setInvertedMask" -> {
                        objects.put(id, new ObjectState(state.guid, state.masks, (Boolean) v[0], state.parent));
                        yield null;
                    }
                    default -> throw new AssertionError("Unexpected SDK call " + n);
                };
            });
        }

        @SuppressWarnings("unchecked")
        private Part part(String id) {
            if (!parts.containsKey(id)) throw new NoSuchElementException("Unknown Part: " + id);
            return proxy(Part.class, (n, v) -> {
                var state = parts.get(id);
                return switch (n) {
                    case "id" -> new PartId(id);
                    case "parentId" -> Optional.ofNullable(state.parent).map(PartId::new);
                    case "maskIds" -> {
                        if (!part53Supported) throw new UnsupportedOperationException("Cubism 5.3+ required");
                        yield state.masks.stream().map(ArtMeshId::new).toList();
                    }
                    case "invertClippingMask" -> {
                        if (!part53Supported) throw new UnsupportedOperationException("Cubism 5.3+ required");
                        yield state.inverted;
                    }
                    case "setMaskIds" -> {
                        if (!part53Supported) throw new UnsupportedOperationException("Cubism 5.3+ required");
                        var ids = ((List<ArtMeshId>) v[0])
                                .stream().map(ArtMeshId::value).toList();
                        parts.put(id, new ObjectState(state.guid, ids, state.inverted, state.parent));
                        yield null;
                    }
                    case "setInvertClippingMask" -> {
                        if (!part53Supported) throw new UnsupportedOperationException("Cubism 5.3+ required");
                        parts.put(id, new ObjectState(state.guid, state.masks, (Boolean) v[0], state.parent));
                        yield null;
                    }
                    default -> throw new AssertionError("Unexpected Part SDK call " + n);
                };
            });
        }

        public final AuthoringTransactionService service = new AuthoringTransactionService() {
            public <T> AuthoringTransactionResult<T> execute(
                    AuthoringTransactionOptions options, AuthoringTransactionWork<T> work) {
                transactions++;
                if (unavailable) return AuthoringTransactionResult.unavailable("simulated.unavailable");
                var original = Map.copyOf(objects);
                var originalParts = Map.copyOf(parts);
                var start = history();
                T value;
                try {
                    value = work.run();
                } catch (Exception failure) {
                    var receipt =
                            new AuthoringTransactionReceipt("tx", options.label(), start, history(), Optional.empty());
                    objects.clear();
                    objects.putAll(original);
                    parts.clear();
                    parts.putAll(originalParts);
                    return AuthoringTransactionResult.rolledBack(receipt, "simulated.rollback");
                }
                boolean changed = !original.equals(objects) || !originalParts.equals(parts);
                if (changed) revision++;
                var receipt = new AuthoringTransactionReceipt(
                        "tx", options.label(), start, history(), changed ? Optional.of("entry") : Optional.empty());
                return changed
                        ? AuthoringTransactionResult.committed(value, receipt)
                        : AuthoringTransactionResult.noChange(value, receipt);
            }
        };
        final CubismFacade facade = proxy(CubismFacade.class, (name, args) -> {
            if (name.equals("authoringTransactions")) return service;
            throw new AssertionError(name);
        });
        final McpExecutionBridge execution =
                new McpExecutionBridge(FakeDirectUiScheduler.immediateWithAssertionLater());
        final McpToolCatalog tools = new McpMaskDomain(
                        facade, execution, () -> new McpStoredAuthoringDomain.Context(model, binding()), () -> now)
                .tools();

        Fixture() {
            for (String id : List.of("a", "b", "c"))
                objects.put(id, new ObjectState("guid-" + id, List.of(), false, null));
            parts.put("part1", new ObjectState("part1", List.of(), false, null));
        }

        public Map<String, Object> binding() {
            return Map.of(
                    "documentId",
                    document,
                    "modelId",
                    "model",
                    "historyGeneration",
                    1L,
                    "historyRevision",
                    revision,
                    "historyDocumentBinding",
                    "hd",
                    "historyManagerBinding",
                    "hm");
        }

        HistorySnapshot history() {
            return new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE, 1, revision, 0, List.of(), false, false, "hd", "hm");
        }

        Map<String, Object> read(String... ids) {
            return call(McpMaskDomain.READ, Map.of("objectIds", List.of(ids)));
        }

        Map<String, Object> read(Map<String, Object> args) {
            return call(McpMaskDomain.READ, args);
        }

        Map<String, Object> write(Map<String, Object> args) {
            return call(McpMaskDomain.WRITE, args);
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> call(String name, Map<String, Object> args) {
            return (Map<String, Object>) tools.call(name, args).get("structuredContent");
        }
    }

    @SuppressWarnings("unchecked")
    static <T> T proxy(Class<T> type, BiFunction<String, Object[], Object> fn) {
        return (T) Proxy.newProxyInstance(
                type.getClassLoader(), new Class<?>[] {type}, (p, m, a) -> fn.apply(m.getName(), a));
    }
}
