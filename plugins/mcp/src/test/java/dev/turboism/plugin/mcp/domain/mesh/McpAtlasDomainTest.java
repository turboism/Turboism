package dev.turboism.plugin.mcp.domain.mesh;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.common.McpTransactionDomain;
import dev.turboism.plugin.mcp.domain.mesh.atlas.McpAtlasDomain;
import dev.turboism.plugin.mcp.domain.mesh.texture.McpImageBindingDomainTest;
import dev.turboism.plugin.mcp.domain.session.document.McpFileInspectDomainTest;
import dev.turboism.plugin.mcp.geometry.quality.McpAtlasLayout;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.textureatlas.*;
import java.lang.reflect.Proxy;
import java.util.*;
import org.junit.jupiter.api.Test;

public class McpAtlasDomainTest {
    @Test
    void readDefaultsToActiveScopeButRejectsExplicitStaleIdentifiers() {
        var f = new Fixture();
        for (var request : List.<Map<String, Object>>of(
                Map.of(), Map.of("documentId", "doc"), Map.of("documentId", "doc", "modelId", "model"))) {
            var result = f.call(McpAtlasDomain.READ, request);
            assertEquals(true, result.get("ok"), result.toString());
            assertEquals(McpAtlasDomain.DEFAULT_PIXEL_BUDGET, result.get("maxTotalPixels"));
        }
        assertEquals(
                "STALE_STATE",
                f.call(McpAtlasDomain.READ, Map.of("modelId", "other")).get("error"));
        assertEquals(0, f.writes);
    }

    @Test
    void readAndPlanArePureAndApplyUsesOriginalIssuedTargetWithExactReadback() {
        var f = new Fixture();
        var request = f.plan("apply");
        assertEquals(0, f.writes);
        assertEquals("QUEUED", f.call(McpAtlasDomain.APPLY, request).get("phase"));
        f.worker.runNext();
        var result = f.result("apply");
        assertEquals("APPLIED", result.get("outcome"), result.toString());
        assertEquals(true, result.get("readbackVerified"));
        assertEquals(result.get("expectedLayoutHash"), result.get("actualLayoutHash"));
        assertSame(f.issued, f.applied);
        assertEquals(false, result.get("nativeUndoReceiptAvailable"));
        assertEquals(false, result.get("textureBindingsVerified"));
        f.forbidHost = true;
        assertEquals(result, f.result("apply"));
        assertEquals(result, f.call(McpAtlasDomain.APPLY, request));
        assertEquals(1, f.writes);
        var conflict = new LinkedHashMap<>(request);
        conflict.put("snapshotId", "different");
        assertEquals(
                "OPERATION_ID_CONFLICT", f.call(McpAtlasDomain.APPLY, conflict).get("error"));
    }

    @Test
    void rejectsHistoryTabGenerationNativeMetadataAndExpiredSnapshotsBeforeWrite() {
        for (String change : List.of("revision", "generation", "tab", "items", "constraints", "ttl", "session")) {
            var f = new Fixture();
            var request = f.plan(change);
            switch (change) {
                case "revision" -> f.model.revision++;
                case "generation" -> f.model.generation++;
                case "tab" -> f.model.document = "other";
                case "items" -> f.items = List.of(new TextureAtlasLayoutItem("a", 2, 3));
                case "constraints" -> f.constraints = new TextureAtlasLayoutConstraints(16, 16, 2, 1, 4, false, false);
                case "ttl" -> f.now = McpAtlasDomain.TTL;
                case "session" -> f.session = "foreign";
            }
            f.call(McpAtlasDomain.APPLY, request);
            f.worker.runNext();
            assertEquals("NOT_APPLIED", f.result(change).get("outcome"), change);
            assertEquals(0, f.writes);
        }
    }

    @Test
    void nativeFailuresAreConservativeAndSanitized() {
        for (var failure : TextureAtlasLayoutFailureCode.values()) {
            var f = new Fixture();
            var request = f.plan("failure");
            f.failure = failure;
            f.call(McpAtlasDomain.APPLY, request);
            f.worker.runNext();
            var result = f.result("failure");
            assertEquals(
                    Set.of(
                                            TextureAtlasLayoutFailureCode.PROVIDER_FAILED,
                                            TextureAtlasLayoutFailureCode.PROVIDER_REJECTED)
                                    .contains(failure)
                            ? "OUTCOME_UNKNOWN"
                            : "NOT_APPLIED",
                    result.get("outcome"));
            assertEquals(failure.name(), result.get("nativeFailureCode"));
            assertFalse(result.toString().contains("secret"));
        }
    }

    @Test
    void nativeResponseLossIsUnknownAndPostReadbackFailureWarnsWithoutRetry() {
        for (String kind : List.of("throw", "read", "wrongPlan", "changedItems")) {
            var f = new Fixture();
            var request = f.plan(kind);
            f.afterWrite = () -> {
                switch (kind) {
                    case "throw" -> throw new IllegalStateException("secret");
                    case "read" -> f.readFailure = true;
                    case "wrongPlan" -> f.layout = new TextureAtlasLayoutPlan(16, 16, 1, List.of());
                    case "changedItems" -> f.items = List.of();
                }
            };
            f.call(McpAtlasDomain.APPLY, request);
            f.worker.runNext();
            var result = f.result(kind);
            assertEquals(
                    kind.equals("throw") ? "OUTCOME_UNKNOWN" : "APPLIED_WITH_READBACK_WARNING", result.get("outcome"));
            f.forbidHost = true;
            assertEquals(result, f.call(McpAtlasDomain.APPLY, request));
            assertEquals(1, f.writes);
        }
    }

    @Test
    void sessionDropAndClosePreventQueuedWorkButNeverUndoAdmittedWork() {
        for (boolean close : List.of(false, true))
            for (boolean admitted : List.of(false, true)) {
                var f = new Fixture();
                var request = f.plan("close");
                Runnable stop = () -> {
                    if (close) f.domain.close();
                    else f.domain.dropSession("session");
                };
                if (admitted) f.afterWrite = stop;
                f.call(McpAtlasDomain.APPLY, request);
                if (!admitted) stop.run();
                f.worker.runNext();
                assertEquals(admitted ? 1 : 0, f.writes);
                assertEquals(
                        close ? "UNAVAILABLE" : "NOT_FOUND", f.result("close").get("error"));
            }
    }

    @Test
    void busyWorkerFailureRetentionAndUnknownResultsAreBounded() {
        var f = new Fixture();
        var request = f.plan("first");
        f.call(McpAtlasDomain.APPLY, request);
        var other = new LinkedHashMap<>(request);
        other.put("operationId", "other");
        assertEquals("ATLAS_BUSY", f.call(McpAtlasDomain.APPLY, other).get("error"));
        assertEquals("NOT_FOUND", f.result("missing").get("error"));
        f.worker.runNext();
        f.worker.reject = true;
        for (int i = 0; i < 255; i++) {
            other.put("operationId", "reject" + i);
            assertEquals("NOT_APPLIED", f.call(McpAtlasDomain.APPLY, other).get("outcome"));
        }
        other.put("operationId", "full");
        assertEquals("RESULT_STORE_FULL", f.call(McpAtlasDomain.APPLY, other).get("error"));
        // A fresh session keeps an isolated retention budget even before the full session expires.
        other.put("operationId", "fresh-session-op");
        final Map<String, Object> freshSessionResult = McpRequestRegistry.inSession(
                "fresh-session",
                () -> map(f.tools.call(McpAtlasDomain.APPLY, other).get("structuredContent")));
        assertEquals("NOT_APPLIED", freshSessionResult.get("outcome"));
        assertEquals(1, f.writes);
    }

    @Test
    void noChangeUsesReadbackAndUnavailableAndInvalidPlansNeverWrite() {
        var f = new Fixture();
        var request = f.plan("same");
        f.layout = McpAtlasLayout.parse(request.get("layout"));
        request = f.plan("same");
        f.noChange = true;
        f.call(McpAtlasDomain.APPLY, request);
        f.worker.runNext();
        assertEquals("NO_CHANGE", f.result("same").get("outcome"));
        assertEquals(true, f.result("same").get("readbackVerified"));
        var g = new Fixture();
        var bad = g.plan("invalid");
        var layout = new LinkedHashMap<>(map(bad.get("layout")));
        layout.put("placements", List.of());
        bad.put("layout", layout);
        g.call(McpAtlasDomain.APPLY, bad);
        g.worker.runNext();
        assertEquals("INVALID_ARGUMENT", g.result("invalid").get("code"));
        assertEquals(0, g.writes);
        g.available = false;
        assertEquals("UNAVAILABLE", g.read().get("error"));
    }

    @Test
    void snapshotEvictionPreventsStaleAtlasApplyWrite() {
        var g = new Fixture();
        var old = g.plan("evicted");
        for (int i = 0; i < 16; i++) assertEquals(true, g.read().get("ok"));
        g.call(McpAtlasDomain.APPLY, old);
        g.worker.runNext();
        assertEquals("NOT_FOUND", g.result("evicted").get("code"));
        assertEquals(0, g.writes);
    }

    @Test
    void multiplePagesUseHashedNativeIdentityAndAllowExpectedPageRenaming() {
        var f = new Fixture();
        f.items = List.of(new TextureAtlasLayoutItem("a", 14, 14), new TextureAtlasLayoutItem("b", 14, 14));
        var request = f.plan("pages");
        assertEquals(2, map(request.get("layout")).get("pageCount"));
        f.call(McpAtlasDomain.APPLY, request);
        f.worker.runNext();
        assertEquals("APPLIED", f.result("pages").get("outcome"));
        var read = f.read();
        assertEquals(true, read.get("ok"), read.toString());
        var atlas = map(read.get("atlas"));
        assertTrue(atlas.containsKey("atlasIdHash"));
        assertFalse(atlas.containsKey("atlasId"));
    }

    @Test
    void readbackCanonicalizesPlacementOrderAndImplicitUniformPageSizes() {
        var f = new Fixture();
        var request = f.plan("canonical");
        f.afterWrite = () -> {
            var rows = new ArrayList<>(f.layout.placements());
            Collections.reverse(rows);
            f.layout = new TextureAtlasLayoutPlan(
                    f.layout.pageWidth(), f.layout.pageHeight(), f.layout.pageCount(), f.layout.pageNames(), rows);
        };
        f.call(McpAtlasDomain.APPLY, request);
        f.worker.runNext();
        assertEquals("APPLIED", f.result("canonical").get("outcome"));
        assertEquals(true, f.result("canonical").get("readbackVerified"));
    }

    @Test
    void nativeOutlineAndCurrentLayoutAreComparedEvenWithoutHistoryChanges() {
        for (boolean outline : List.of(false, true)) {
            var f = new Fixture();
            f.items = List.of(new TextureAtlasLayoutItem("a", 3, 3, TextureAtlasOutline.rect(2, 2)));
            var request = f.plan("cas");
            if (outline) f.items = List.of(new TextureAtlasLayoutItem("a", 3, 3, TextureAtlasOutline.rect(3, 2)));
            else f.layout = McpAtlasLayout.parse(request.get("layout"));
            f.call(McpAtlasDomain.APPLY, request);
            f.worker.runNext();
            assertEquals("STALE_STATE", f.result("cas").get("code"));
            assertEquals(0, f.writes);
        }
    }

    @Test
    void schemasRejectOpaqueTargetsPathsPoliciesAndInvalidBudgets() {
        var f = new Fixture();
        var request = f.plan("schema");
        request.put("target", "opaque");
        assertThrows(IllegalArgumentException.class, () -> f.call(McpAtlasDomain.APPLY, request));
        assertThrows(
                IllegalArgumentException.class,
                () -> f.call(
                        McpAtlasDomain.READ,
                        Map.of(
                                "documentId",
                                "doc",
                                "modelId",
                                "model",
                                "maxTotalPixels",
                                McpAtlasLayout.MAX_PIXELS + 1L)));
        assertEquals(0, f.writes);
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> map(Object v) {
        return (Map<String, Object>) v;
    }

    public static class Target implements TextureAtlasLayoutTarget {}

    public static class Fixture {
        public final McpImageBindingDomainTest.Fixture model = new McpImageBindingDomainTest.Fixture();
        public final McpFileInspectDomainTest.Worker worker = new McpFileInspectDomainTest.Worker();
        public long now;
        public int writes;
        public String session = "session";
        public boolean forbidHost, available = true, readFailure, noChange;
        public Runnable afterWrite = () -> {}, onAvailable = () -> {};
        public TextureAtlasLayoutFailureCode failure;
        public TextureAtlasLayoutTarget issued, applied;
        public List<TextureAtlasLayoutItem> items =
                List.of(new TextureAtlasLayoutItem("a", 3, 3), new TextureAtlasLayoutItem("b", 4, 4));
        public TextureAtlasLayoutConstraints constraints =
                new TextureAtlasLayoutConstraints(16, 16, 1, 1, 4, false, false);
        public TextureAtlasLayoutPlan layout = new TextureAtlasLayoutPlan(16, 16, 1, List.of());
        public final TextureAtlasLayoutService service = new TextureAtlasLayoutService() {
            public boolean isAvailable() {
                check();
                onAvailable.run();
                return available;
            }

            public Optional<TextureAtlasLayoutSnapshot> current() {
                check();
                if (readFailure) throw new IllegalStateException("secret");
                var target = new Target();
                if (issued == null) issued = target;
                return Optional.of(new TextureAtlasLayoutSnapshot(
                        target, "doc", "model", String.join("\u001f", layout.pageNames()), constraints, items, layout));
            }

            public TextureAtlasLayoutApplyResult apply(TextureAtlasLayoutTarget target, TextureAtlasLayoutPlan plan) {
                check();
                writes++;
                applied = target;
                if (failure != null) return TextureAtlasLayoutApplyResult.failed(failure, "secret");
                layout = plan;
                if (!noChange) model.revision++;
                afterWrite.run();
                return noChange ? TextureAtlasLayoutApplyResult.noChange() : TextureAtlasLayoutApplyResult.applied();
            }
        };
        public TextureAtlasLayoutSelection currentSelection = TextureAtlasLayoutSelection.nativeDefault();
        public final List<TextureAtlasLayoutAlgorithm> registeredAlgorithms = new ArrayList<>();
        public final TextureAtlasLayoutAlgorithmRegistry algorithmRegistry = new TextureAtlasLayoutAlgorithmRegistry() {
            public dev.turboism.sdk.plugin.Registration register(TextureAtlasLayoutAlgorithm algorithm) {
                registeredAlgorithms.add(algorithm);
                return () -> registeredAlgorithms.remove(algorithm);
            }

            public Optional<TextureAtlasLayoutAlgorithm> find(String id) {
                return registeredAlgorithms.stream()
                        .filter(a -> a.id().equals(id))
                        .findFirst();
            }

            public List<TextureAtlasLayoutAlgorithm> algorithms() {
                return List.copyOf(registeredAlgorithms);
            }

            public TextureAtlasLayoutSelection selection() {
                return currentSelection;
            }

            public void select(TextureAtlasLayoutSelection selection) {
                currentSelection = selection;
            }
        };
        public boolean windowOpen = true;
        public boolean failPageEdits = false;
        public int activePage = 0;
        public int autoLayoutRuns = 0;

        public record EditorPageSpec(String name, int width, int height) {}

        public final List<EditorPageSpec> editorPages = new ArrayList<>(
                List.of(new EditorPageSpec("Texture 0", 200, 200), new EditorPageSpec("Texture 1", 200, 200)));
        public List<TextureAtlasEditorItem> editorItems = new ArrayList<>(List.of(
                new TextureAtlasEditorItem("a", "Image A", 0, 100, 100, 0, 0, 0, 1.0, 0, 0, 100, 100),
                new TextureAtlasEditorItem("b", "Image B", 1, 200, 100, 10, 20, 90, 0.5, 10, 20, 50, 100)));
        public final TextureAtlasEditorSession editorSession = new TextureAtlasEditorSession() {
            public Optional<TextureAtlasSummary> summary() {
                return Optional.of(new TextureAtlasSummary(2, 2, List.of(new TextureAtlasSizeBucket(4, 4, 2))));
            }

            public Optional<TextureAtlasSummary> selectedTexture() {
                return Optional.of(new TextureAtlasSummary(1, 1, List.of(new TextureAtlasSizeBucket(4, 4, 1))));
            }

            @Override
            public boolean isWindowOpen() {
                return windowOpen;
            }

            @Override
            public boolean openEditor() {
                windowOpen = true;
                return true;
            }

            @Override
            public List<TextureAtlasEditorPage> pages() {
                final List<TextureAtlasEditorPage> result = new ArrayList<>(editorPages.size());
                for (int i = 0; i < editorPages.size(); i++) {
                    final int idx = i;
                    final var spec = editorPages.get(i);
                    final var itemsOnPage = editorItems.stream()
                            .filter(item -> item.pageIndex() == idx)
                            .toList();
                    result.add(new TextureAtlasEditorPage(
                            idx, spec.name(), spec.width(), spec.height(), activePage == idx, itemsOnPage));
                }
                return List.copyOf(result);
            }

            @Override
            public int selectedPageIndex() {
                return activePage;
            }

            @Override
            public boolean selectPage(int pageIndex) {
                if (pageIndex < 0 || pageIndex >= editorPages.size()) return false;
                activePage = pageIndex;
                return true;
            }

            @Override
            public int addPage(String name, int widthPixels, int heightPixels) {
                if (widthPixels < 1 || heightPixels < 1 || widthPixels > 16384 || heightPixels > 16384) {
                    throw new IllegalArgumentException("Invalid page dimensions");
                }
                if (failPageEdits) return -1;
                final String pageName =
                        (name != null && !name.isBlank()) ? name.strip() : "Texture " + editorPages.size();
                editorPages.add(new EditorPageSpec(pageName, widthPixels, heightPixels));
                return editorPages.size() - 1;
            }

            @Override
            public boolean deletePage(int pageIndex) {
                if (failPageEdits) return false;
                if (pageIndex < 0 || pageIndex >= editorPages.size()) return false;
                editorPages.remove(pageIndex);
                if (activePage >= editorPages.size()) activePage = Math.max(0, editorPages.size() - 1);
                return true;
            }

            @Override
            public boolean resizePage(int pageIndex, int widthPixels, int heightPixels) {
                if (widthPixels < 1 || heightPixels < 1 || widthPixels > 16384 || heightPixels > 16384) {
                    throw new IllegalArgumentException("Invalid page dimensions");
                }
                if (failPageEdits) return false;
                if (pageIndex < 0 || pageIndex >= editorPages.size()) return false;
                final var prev = editorPages.get(pageIndex);
                editorPages.set(pageIndex, new EditorPageSpec(prev.name(), widthPixels, heightPixels));
                return true;
            }

            @Override
            public boolean runAutoLayout(TextureAtlasAutoLayoutOptions options) {
                autoLayoutRuns++;
                return true;
            }

            @Override
            public int transformItems(List<TextureAtlasItemTransform> transforms) {
                int count = 0;
                for (var t : transforms) {
                    for (int i = 0; i < editorItems.size(); i++) {
                        var cur = editorItems.get(i);
                        if (!cur.textureId().equals(t.textureId())) continue;
                        int page = t.targetPageIndex() != null ? t.targetPageIndex() : cur.pageIndex();
                        double x = t.x() != null ? t.x() : cur.x();
                        double y = t.y() != null ? t.y() : cur.y();
                        double rot = t.rotationDegrees() != null ? t.rotationDegrees() : cur.rotationDegrees();
                        double sc = t.scale() != null ? t.scale() : cur.scale();
                        editorItems.set(
                                i,
                                new TextureAtlasEditorItem(
                                        cur.textureId(),
                                        cur.name(),
                                        page,
                                        cur.sourceWidth(),
                                        cur.sourceHeight(),
                                        x,
                                        y,
                                        rot,
                                        sc,
                                        x,
                                        y,
                                        cur.sourceWidth() * sc,
                                        cur.sourceHeight() * sc));
                        count++;
                    }
                }
                return count;
            }

            @Override
            public boolean confirmEditor() {
                windowOpen = false;
                return true;
            }

            @Override
            public boolean cancelEditor() {
                windowOpen = false;
                return true;
            }
        };
        public final CubismFacade facade = (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (p, m, a) -> {
                    check();
                    return switch (m.getName()) {
                        case "textureAtlasLayouts" -> service;
                        case "textureAtlasAlgorithms" -> algorithmRegistry;
                        case "textureAtlasEditorSession" -> editorSession;
                        case "model" -> (dev.turboism.sdk.cubism.model.CubismModelAccess) () -> null;
                        default -> throw new AssertionError(m.getName());
                    };
                });
        public final McpAtlasDomain domain = new McpAtlasDomain(
                facade,
                model.execution,
                () -> {
                    check();
                    return new McpStoredAuthoringDomain.Context(model.model, model.binding());
                },
                () -> now,
                worker);
        public final McpToolCatalog tools = domain.tools();

        public void check() {
            if (forbidHost) throw new AssertionError("Historical replay/result must not read host");
        }

        public Map<String, Object> read() {
            return call(McpAtlasDomain.READ, Map.of("documentId", "doc", "modelId", "model", "maxTotalPixels", 4096));
        }

        public Map<String, Object> plan(String op) {
            var snapshot = read();
            assertEquals(true, snapshot.get("ok"), snapshot.toString());
            var result = call(
                    McpAtlasDomain.PLAN,
                    Map.of(
                            "documentId",
                            "doc",
                            "modelId",
                            "model",
                            "snapshotId",
                            snapshot.get("snapshotId"),
                            "operationId",
                            op,
                            "policy",
                            "SHELF_HEIGHT_DESCENDING"));
            assertEquals(true, result.get("ok"), result.toString());
            return new LinkedHashMap<>(map(result.get("applyRequest")));
        }

        public Map<String, Object> result(String op) {
            return call(McpAtlasDomain.RESULT, Map.of("operationId", op));
        }

        public Map<String, Object> cancel(String op) {
            return call(McpAtlasDomain.CANCEL, Map.of("operationId", op));
        }

        public Map<String, Object> call(String name, Map<String, Object> args) {
            return map(McpRequestRegistry.inSession(session, () -> tools.call(name, args))
                    .get("structuredContent"));
        }
    }

    @Test
    void windowListsNativeAndThirdPartyAlgorithmsAndPersistsSelection() {
        var f = new Fixture();
        f.algorithmRegistry.register(new TextureAtlasLayoutAlgorithm(
                "maxrects",
                "MaxRects BSSF",
                true,
                false,
                (items, c) -> McpAtlasLayout.shelf(f.service.current().orElseThrow(), c, 4096)));

        var status = f.call(McpAtlasDomain.WINDOW, Map.of("action", "status"));
        assertEquals(true, status.get("ok"), status.toString());
        assertEquals(true, status.get("editorSessionAvailable"));
        assertEquals(true, status.get("algorithmRegistryAvailable"));
        var algorithms = (List<?>) status.get("algorithms");
        assertEquals(2, algorithms.size());
        assertEquals("native", ((Map<?, ?>) algorithms.get(0)).get("id"));
        assertEquals("maxrects", ((Map<?, ?>) algorithms.get(1)).get("id"));

        var selected = f.call(
                McpAtlasDomain.WINDOW,
                Map.of("action", "select_algorithm", "algorithmId", "maxrects", "parallel", true));
        assertEquals(true, selected.get("ok"), selected.toString());
        var sel = (Map<?, ?>) selected.get("selection");
        assertEquals("maxrects", sel.get("algorithmId"));
        assertEquals(true, sel.get("parallel"));
        assertEquals(false, sel.get("isNative"));

        var missing =
                f.call(McpAtlasDomain.WINDOW, Map.of("action", "select_algorithm", "algorithmId", "unknown-algo"));
        assertEquals(false, missing.get("ok"));
        assertEquals("NOT_FOUND", missing.get("error"));
    }

    @Test
    void planInvokesRegisteredThirdPartyAlgorithmAndSupportsDirectEdit() {
        var f = new Fixture();
        f.algorithmRegistry.register(new TextureAtlasLayoutAlgorithm(
                "maxrects",
                "MaxRects BSSF",
                true,
                false,
                (items, c) -> new TextureAtlasLayoutPlan(
                        c.pageWidth(),
                        c.pageHeight(),
                        1,
                        List.of(),
                        List.of(
                                new TextureAtlasPlacement("a", 0, c.edgeMargin(), c.edgeMargin(), 3, 3, false),
                                new TextureAtlasPlacement(
                                        "b", 0, c.edgeMargin() + 3 + c.itemPadding(), c.edgeMargin(), 4, 4, false)))));

        var snapshot = f.read();
        var algoPlan = f.call(
                McpAtlasDomain.PLAN,
                Map.of(
                        "documentId", "doc",
                        "modelId", "model",
                        "snapshotId", snapshot.get("snapshotId"),
                        "operationId", "algo-op",
                        "policy", "ALGORITHM",
                        "algorithmId", "maxrects",
                        "parallel", true));
        assertEquals(true, algoPlan.get("ok"), algoPlan.toString());
        var applyReq = map(algoPlan.get("applyRequest"));
        f.call(McpAtlasDomain.APPLY, applyReq);
        f.worker.runNext();
        assertEquals("APPLIED", f.result("algo-op").get("outcome"));

        var snapshot2 = f.read();
        var editPlan = f.call(
                McpAtlasDomain.PLAN,
                Map.of(
                        "documentId", "doc",
                        "modelId", "model",
                        "snapshotId", snapshot2.get("snapshotId"),
                        "operationId", "edit-op",
                        "policy", "EDIT",
                        "pageNames", List.of("Custom Page 1"),
                        "placementUpdates", List.of(Map.of("textureId", "a", "x", 1, "y", 10))));
        assertEquals(true, editPlan.get("ok"), editPlan.toString());
        f.call(McpAtlasDomain.APPLY, map(editPlan.get("applyRequest")));
        f.worker.runNext();
        assertEquals("APPLIED", f.result("edit-op").get("outcome"));
        assertEquals(List.of("Custom Page 1"), f.layout.pageNames());
    }

    @Test
    void readSupportsPolygonPagesAndComputesOccupancy() {
        var f = new Fixture();
        f.items = List.of(new TextureAtlasLayoutItem("a", 100, 100), new TextureAtlasLayoutItem("b", 100, 100));
        f.constraints = new TextureAtlasLayoutConstraints(200, 200, 0, 0, 4, false, false);
        f.layout = new TextureAtlasLayoutPlan(
                200,
                200,
                1,
                List.of("Page 0"),
                List.of(),
                1D,
                List.of(new TextureAtlasPageSize(200, 200)),
                List.of(new TextureAtlasPolygonPlan(
                        200,
                        200,
                        1D,
                        List.of(
                                new TextureAtlasPolygonPlacement("a", 0, 0, 45.0, 1.0),
                                new TextureAtlasPolygonPlacement("b", 50, 50, 90.0, 0.5)),
                        List.of(),
                        TextureAtlasLayoutBackend.AUTO,
                        Map.of())));

        var read =
                f.call(McpAtlasDomain.READ, Map.of("documentId", "doc", "modelId", "model", "maxTotalPixels", 65536));
        assertEquals(true, read.get("ok"), read.toString());
        var atlas = map(read.get("atlas"));
        var pageMetrics = (List<?>) atlas.get("pageMetrics");
        assertEquals(1, pageMetrics.size());
        var page0 = map(pageMetrics.get(0));
        assertEquals(40000L, ((Number) page0.get("area")).longValue());
        // 100*100*1^2 + 100*100*0.5^2 = 12500; 12500 / 40000 = 0.3125
        assertEquals(0.3125, ((Number) page0.get("occupancyRatio")).doubleValue(), 1e-6);
    }

    @Test
    void windowSupportsOpenPageSwitchAutoLayoutTransformAndOccupancy() {
        var f = new Fixture();
        f.windowOpen = false;
        var opened = f.call(McpAtlasDomain.WINDOW, Map.of("action", "open", "includeItems", true));
        assertEquals(true, opened.get("ok"), opened.toString());
        assertEquals(true, opened.get("windowOpen"));
        assertEquals(0, ((Number) opened.get("activePageIndex")).intValue());
        var pages = (List<?>) opened.get("pages");
        assertEquals(2, pages.size());
        // Page 0: 100*100 / (200*200) = 0.25
        assertEquals(0.25, ((Number) map(pages.get(0)).get("occupancyRatio")).doubleValue(), 1e-6);
        // Page 1: 200*100*0.5^2 / (200*200) = 5000 / 40000 = 0.125
        assertEquals(0.125, ((Number) map(pages.get(1)).get("occupancyRatio")).doubleValue(), 1e-6);

        var switched = f.call(McpAtlasDomain.WINDOW, Map.of("action", "select_page", "pageIndex", 1));
        assertEquals(true, switched.get("ok"), switched.toString());
        assertEquals(1, ((Number) switched.get("activePageIndex")).intValue());

        var laidOut = f.call(
                McpAtlasDomain.WINDOW,
                Map.of("action", "run_layout", "algorithmId", "native", "margin", 4, "allowRotation", true));
        assertEquals(true, laidOut.get("ok"), laidOut.toString());
        assertEquals(1, f.autoLayoutRuns);

        var transformed = f.call(
                McpAtlasDomain.WINDOW,
                Map.of(
                        "action",
                        "transform_items",
                        "placements",
                        List.of(Map.of(
                                "textureId",
                                "b",
                                "pageIndex",
                                0,
                                "x",
                                100,
                                "y",
                                0,
                                "rotationDegrees",
                                45,
                                "scale",
                                1.0))));
        assertEquals(true, transformed.get("ok"), transformed.toString());
        assertEquals(1, ((Number) transformed.get("updatedCount")).intValue());
        var pagesAfter = (List<?>) transformed.get("pages");
        // Page 0 now has a (10000) + b (20000) = 30000 / 40000 = 0.75
        assertEquals(0.75, ((Number) map(pagesAfter.get(0)).get("occupancyRatio")).doubleValue(), 1e-6);
        assertEquals(0.0, ((Number) map(pagesAfter.get(1)).get("occupancyRatio")).doubleValue(), 1e-6);

        var confirmed = f.call(McpAtlasDomain.WINDOW, Map.of("action", "confirm"));
        assertEquals(true, confirmed.get("ok"), confirmed.toString());
        assertEquals(false, confirmed.get("windowOpen"));
    }

    @Test
    void polygonReadPlanEditAndApplyPreservesArbitraryRotationAndScale() {
        var f = new Fixture();
        f.items = List.of(
                new TextureAtlasLayoutItem("a", 40, 20, TextureAtlasOutline.rect(40, 20)),
                new TextureAtlasLayoutItem("b", 40, 20, TextureAtlasOutline.rect(40, 20)));
        f.constraints = new TextureAtlasLayoutConstraints(256, 256, 0, 0, 4, true, true);
        f.layout = new TextureAtlasLayoutPlan(
                256,
                256,
                1,
                List.of("Polygon Page 0"),
                List.of(),
                1D,
                List.of(new TextureAtlasPageSize(256, 256)),
                List.of(new TextureAtlasPolygonPlan(
                        256,
                        256,
                        1D,
                        List.of(
                                new TextureAtlasPolygonPlacement("a", 10, 10, 0.0, 1.0),
                                new TextureAtlasPolygonPlacement("b", 120, 10, 0.0, 1.0)),
                        List.of(),
                        TextureAtlasLayoutBackend.AUTO,
                        Map.of())));

        var read =
                f.call(McpAtlasDomain.READ, Map.of("documentId", "doc", "modelId", "model", "maxTotalPixels", 262144));
        assertEquals(true, read.get("ok"), read.toString());
        assertEquals("COMPLETE_POLYGONS", read.get("mode"));
        assertEquals(true, read.get("outlinesUsedForPacking"));

        var editPlan = f.call(
                McpAtlasDomain.PLAN,
                Map.of(
                        "documentId",
                        "doc",
                        "modelId",
                        "model",
                        "snapshotId",
                        read.get("snapshotId"),
                        "operationId",
                        "poly-edit",
                        "policy",
                        "EDIT",
                        "allowRotation",
                        true,
                        "allowScaling",
                        true,
                        "placementUpdates",
                        List.of(Map.of(
                                "textureId", "a", "x", 30.0, "y", 40.0, "rotationDegrees", 45.0, "scale", 0.75))));
        assertEquals(true, editPlan.get("ok"), editPlan.toString());

        var applyReq = map(editPlan.get("applyRequest"));
        assertEquals("QUEUED", f.call(McpAtlasDomain.APPLY, applyReq).get("phase"));
        f.worker.runNext();
        var result = f.result("poly-edit");
        assertEquals("APPLIED", result.get("outcome"), result.toString());
        assertEquals(true, result.get("readbackVerified"));
        assertEquals(1, f.layout.polygonPages().size());
        var placedA = f.layout.polygonPages().get(0).placements().stream()
                .filter(p -> p.textureId().equals("a"))
                .findFirst()
                .orElseThrow();
        assertEquals(45.0, placedA.angleDeg(), 1e-6);
        assertEquals(0.75, placedA.scale(), 1e-6);
    }

    @Test
    void applyInsideTransactionExecutesSynchronouslyAndRollsBackOnSubsequentFailure() {
        var f = new Fixture();
        final var txService = new dev.turboism.sdk.cubism.transaction.AuthoringTransactionService() {
            @Override
            public <T> dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult<T> execute(
                    dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions options,
                    dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork<T> work) {
                final TextureAtlasLayoutPlan savedLayout = f.layout;
                final long savedRevision = f.model.revision;
                final var before = new dev.turboism.sdk.cubism.history.HistorySnapshot(
                        dev.turboism.sdk.cubism.history.HistorySnapshot.Availability.AVAILABLE,
                        1,
                        savedRevision,
                        0,
                        List.of(),
                        false,
                        false,
                        "doc",
                        "model");
                try {
                    final T value = work.run();
                    final var after = new dev.turboism.sdk.cubism.history.HistorySnapshot(
                            dev.turboism.sdk.cubism.history.HistorySnapshot.Availability.AVAILABLE,
                            1,
                            f.model.revision,
                            0,
                            List.of(),
                            false,
                            false,
                            "doc",
                            "model");
                    return dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult.committed(
                            value,
                            new dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt(
                                    "tx-1", options.label(), before, after, Optional.of("e-1")));
                } catch (Throwable failure) {
                    f.layout = savedLayout;
                    f.model.revision = savedRevision;
                    return dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult.rolledBack(
                            new dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt(
                                    "tx-1", options.label(), before, before, Optional.empty()),
                            failure.getMessage());
                }
            }
        };
        final var txTools = new McpTransactionDomain(f.tools, txService).tools(f.model.execution);

        // 1. Successful transactional atlas.apply completes synchronously without polling worker.runNext()
        var applyReq = f.plan("tx-sync-apply");
        var committed = map(McpRequestRegistry.inSession(
                        f.session,
                        () -> txTools.call(
                                McpTransactionDomain.TRANSACTION_EXECUTE,
                                Map.of(
                                        "label",
                                        "Sync Atlas Apply",
                                        "steps",
                                        List.of(Map.of(
                                                "id",
                                                "applyStep",
                                                "tool",
                                                McpAtlasDomain.APPLY,
                                                "arguments",
                                                applyReq)))))
                .get("structuredContent"));
        assertEquals("COMMITTED", committed.get("outcome"), committed.toString());
        assertEquals(1, f.writes, "atlas.apply must have executed synchronously inside transaction");
        var steps = (List<?>) committed.get("steps");
        var step0Output = map(map(steps.get(0)).get("output"));
        assertEquals("APPLIED", step0Output.get("outcome"), step0Output.toString());
        assertEquals(true, step0Output.get("readbackVerified"));

        // 2. Subsequent step failure rolls back the atlas layout atomically
        final TextureAtlasLayoutPlan layoutBeforeRollback = f.layout;
        var applyReq2 = f.plan("tx-rollback-apply");
        var rolledBack = map(McpRequestRegistry.inSession(
                        f.session,
                        () -> txTools.call(
                                McpTransactionDomain.TRANSACTION_EXECUTE,
                                Map.of(
                                        "label",
                                        "Rollback Atlas Apply",
                                        "steps",
                                        List.of(
                                                Map.of(
                                                        "id",
                                                        "applyStep",
                                                        "tool",
                                                        McpAtlasDomain.APPLY,
                                                        "arguments",
                                                        applyReq2),
                                                Map.of(
                                                        "id",
                                                        "failRead",
                                                        "tool",
                                                        McpAtlasDomain.READ,
                                                        "arguments",
                                                        Map.of("modelId", "stale-model"))))))
                .get("structuredContent"));
        assertEquals("ROLLED_BACK", rolledBack.get("outcome"), rolledBack.toString());
        assertSame(layoutBeforeRollback, f.layout, "atlas layout must be restored on transaction rollback");
    }

    @Test
    void windowSupportsAddResizeAndDeletePage() {
        var f = new Fixture();
        var added = f.call(
                McpAtlasDomain.WINDOW,
                Map.of("action", "add_page", "pageName", "Extra Page", "widthPixels", 512, "heightPixels", 1024));
        assertEquals(true, added.get("ok"), added.toString());
        var addedPages = (List<?>) added.get("pages");
        assertEquals(3, addedPages.size());
        var addedPage2 = map(addedPages.get(2));
        assertEquals(2, ((Number) addedPage2.get("pageIndex")).intValue());
        assertEquals("Extra Page", addedPage2.get("name"));
        assertEquals(512, ((Number) addedPage2.get("width")).intValue());
        assertEquals(1024, ((Number) addedPage2.get("height")).intValue());

        var resized = f.call(
                McpAtlasDomain.WINDOW,
                Map.of("action", "resize_page", "pageIndex", 2, "widthPixels", 1024, "heightPixels", 1024));
        assertEquals(true, resized.get("ok"), resized.toString());
        var page2 = map(((List<?>) resized.get("pages")).get(2));
        assertEquals(1024, ((Number) page2.get("width")).intValue());
        assertEquals(1024, ((Number) page2.get("height")).intValue());

        var deleted = f.call(McpAtlasDomain.WINDOW, Map.of("action", "delete_page", "pageIndex", 2));
        assertEquals(true, deleted.get("ok"), deleted.toString());
        assertEquals(2, ((List<?>) deleted.get("pages")).size());
    }

    @Test
    void windowDeletePageRejectsNonEmptyAndLastRemainingPage() {
        var f = new Fixture();
        // Page 0 has item "a" -> PAGE_NOT_EMPTY
        var nonEmpty = f.call(McpAtlasDomain.WINDOW, Map.of("action", "delete_page", "pageIndex", 0));
        assertEquals(false, nonEmpty.get("ok"));
        assertEquals("PAGE_NOT_EMPTY", nonEmpty.get("error"));

        // Clear all items and delete page 1 so only 1 page remains
        f.editorItems.clear();
        var deleted = f.call(McpAtlasDomain.WINDOW, Map.of("action", "delete_page", "pageIndex", 1));
        assertEquals(true, deleted.get("ok"), deleted.toString());
        assertEquals(1, ((List<?>) deleted.get("pages")).size());

        // Attempting to delete the last remaining page -> LAST_PAGE_CANNOT_BE_DELETED
        var lastPage = f.call(McpAtlasDomain.WINDOW, Map.of("action", "delete_page", "pageIndex", 0));
        assertEquals(false, lastPage.get("ok"));
        assertEquals("LAST_PAGE_CANNOT_BE_DELETED", lastPage.get("error"));
    }

    @Test
    void windowPageEditsReturnUnavailableWhenSessionFailsClosed() {
        var f = new Fixture();
        f.editorItems.clear();
        f.failPageEdits = true;

        var added = f.call(
                McpAtlasDomain.WINDOW,
                Map.of("action", "add_page", "pageName", "Blocked", "widthPixels", 512, "heightPixels", 512));
        assertEquals(false, added.get("ok"));
        assertEquals("UNAVAILABLE", added.get("error"));

        var resized = f.call(
                McpAtlasDomain.WINDOW,
                Map.of("action", "resize_page", "pageIndex", 0, "widthPixels", 512, "heightPixels", 512));
        assertEquals(false, resized.get("ok"));
        assertEquals("UNAVAILABLE", resized.get("error"));

        var deleted = f.call(McpAtlasDomain.WINDOW, Map.of("action", "delete_page", "pageIndex", 1));
        assertEquals(false, deleted.get("ok"));
        assertEquals("UNAVAILABLE", deleted.get("error"));
    }

    @Test
    void emptyPlanningCanvasSupportsReadPlanAndApply() {
        var f = new Fixture();
        f.layout = new TextureAtlasLayoutPlan(16, 16, 1, List.of());

        var read = f.read();
        assertEquals(true, read.get("ok"), read.toString());
        assertEquals("COMPLETE_RECTANGLES", read.get("mode"));

        // EDIT policy synthesizes placements from source items even when currentPlan has zero placements
        var editPlan = f.call(
                McpAtlasDomain.PLAN,
                Map.of(
                        "documentId",
                        "doc",
                        "modelId",
                        "model",
                        "snapshotId",
                        read.get("snapshotId"),
                        "operationId",
                        "empty-canvas-edit",
                        "policy",
                        "EDIT",
                        "placementUpdates",
                        List.of(
                                Map.of("textureId", "a", "pageIndex", 0, "x", 1, "y", 1),
                                Map.of("textureId", "b", "pageIndex", 0, "x", 6, "y", 1))));
        assertEquals(true, editPlan.get("ok"), editPlan.toString());
        f.call(McpAtlasDomain.APPLY, map(editPlan.get("applyRequest")));
        f.worker.runNext();
        var result = f.result("empty-canvas-edit");
        assertEquals("APPLIED", result.get("outcome"), result.toString());
        assertEquals(true, result.get("readbackVerified"));
        assertEquals(2, f.layout.placements().size());
    }

    @Test
    void readAndWindowSupportOptionalTexelDensityMetricsAndRejectInvalidReference() {
        var f = new Fixture();

        // Default (includeTexelDensity omitted/false) omits texelDensitySummary or leaves it null
        var defaultRead = f.read();
        assertEquals(true, defaultRead.get("ok"), defaultRead.toString());
        assertNull(defaultRead.get("texelDensitySummary"));

        var defaultWindow = f.call(McpAtlasDomain.WINDOW, Map.of("action", "status"));
        assertEquals(true, defaultWindow.get("ok"), defaultWindow.toString());
        assertNull(defaultWindow.get("texelDensitySummary"));

        // With includeTexelDensity=true, degrades gracefully when test model stub has no drawables
        var densityRead = f.call(
                McpAtlasDomain.READ,
                Map.of(
                        "documentId",
                        "doc",
                        "modelId",
                        "model",
                        "maxTotalPixels",
                        4096,
                        "includeTexelDensity",
                        true,
                        "texelDensityReference",
                        "median"));
        assertEquals(true, densityRead.get("ok"), densityRead.toString());

        var densityWindow = f.call(
                McpAtlasDomain.WINDOW,
                Map.of("action", "status", "includeTexelDensity", true, "texelDensityReference", 1.5));
        assertEquals(true, densityWindow.get("ok"), densityWindow.toString());

        // Invalid texelDensityReference fails closed at schema validation
        assertThrows(
                McpToolCatalog.SchemaMismatch.class,
                () -> f.call(
                        McpAtlasDomain.READ,
                        Map.of(
                                "documentId",
                                "doc",
                                "modelId",
                                "model",
                                "includeTexelDensity",
                                true,
                                "texelDensityReference",
                                "invalid")));

        assertThrows(
                McpToolCatalog.SchemaMismatch.class,
                () -> f.call(
                        McpAtlasDomain.WINDOW,
                        Map.of("action", "status", "includeTexelDensity", true, "texelDensityReference", -2.0)));
    }
}
