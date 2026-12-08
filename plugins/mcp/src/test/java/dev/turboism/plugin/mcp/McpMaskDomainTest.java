package dev.turboism.plugin.mcp;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.clipmask.ClipMaskReplacement;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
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

    static Map<String, Object> edit(String id, List<String> masks, boolean invert) {
        return Map.of("objectId", id, "maskIds", masks, "inverted", invert);
    }

    private record ObjectState(String guid, List<String> masks, boolean inverted, String parent) {}

    private static final class Fixture {
        long now, revision = 1;
        String document = "doc";
        int writes, transactions;
        boolean failAfterFirst, unavailable;
        final Map<String, ObjectState> objects = new LinkedHashMap<>();

        @SuppressWarnings("unchecked")
        final CubismModel model = proxy(CubismModel.class, (name, args) -> {
            if (name.equals("drawables"))
                return proxy(Drawables.class, (m, a) -> switch (m) {
                    case "all" -> objects.keySet().stream().map(this::drawable).toList();
                    case "find" -> drawable(((ArtMeshId) a[0]).value());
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

        final AuthoringTransactionService service = new AuthoringTransactionService() {
            public <T> AuthoringTransactionResult<T> execute(
                    AuthoringTransactionOptions options, AuthoringTransactionWork<T> work) {
                transactions++;
                if (unavailable) return AuthoringTransactionResult.unavailable("simulated.unavailable");
                var original = Map.copyOf(objects);
                var start = history();
                T value;
                try {
                    value = work.run();
                } catch (Exception failure) {
                    var receipt =
                            new AuthoringTransactionReceipt("tx", options.label(), start, history(), Optional.empty());
                    objects.clear();
                    objects.putAll(original);
                    return AuthoringTransactionResult.rolledBack(receipt, "simulated.rollback");
                }
                boolean changed = !original.equals(objects);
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
        }

        Map<String, Object> binding() {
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
