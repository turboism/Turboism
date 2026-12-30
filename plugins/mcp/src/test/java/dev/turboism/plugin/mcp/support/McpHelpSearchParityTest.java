package dev.turboism.plugin.mcp.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class McpHelpSearchParityTest {

    @Test
    void onlineAndOfflineSearchReturnIdenticalScoresMatchedFieldsSnippetsAndOrder(@TempDir final Path tempDir)
            throws Exception {
        final McpHelpCatalog catalog = McpHelpSnapshotCodec.loadBundled();
        assertFalse(catalog.operations().isEmpty());
        assertFalse(catalog.guides().isEmpty());

        final Path catalogFile = tempDir.resolve("help-catalog.json");
        Files.writeString(catalogFile, McpHelpSnapshotCodec.encode(catalog), StandardCharsets.UTF_8);

        final String exactOpName = catalog.operations().get(0).name();
        final List<String> queries =
                List.of(exactOpName, "blend shape", "warp deformer", "keyform parameter", "workflow");

        for (final String query : queries) {
            assertParity(catalog, catalogFile, query, "all", null, "all", 20);
        }
        assertParity(catalog, catalogFile, "blend shape", "operation", null, "all", 15);
        assertParity(catalog, catalogFile, "blend shape", "guide", null, "all", 15);
        assertParity(
                catalog, catalogFile, "mesh", "all", catalog.operations().get(0).domain(), "all", 15);
        assertParity(catalog, catalogFile, "parameter", "all", null, "read_only", 15);
    }

    @Test
    void tieBreakingMatchesBetweenOnlineAndOfflineSearch(@TempDir final Path tempDir) throws Exception {
        final McpHelpCatalog.OperationEntry opB = new McpHelpCatalog.OperationEntry(
                "turboism.demo.beta",
                "turboism_demo_beta",
                "demo",
                "beta",
                "turboism.family.demo",
                "Alpha Beta",
                "Shared description for alpha token.",
                "READ",
                true,
                List.of("read_only", "modeling"),
                List.of(new McpHelpCatalog.FieldSummary("target", "string", true, "target identifier")),
                List.of(),
                Map.of(),
                null,
                List.of());
        final McpHelpCatalog.OperationEntry opA = new McpHelpCatalog.OperationEntry(
                "turboism.demo.alpha",
                "turboism_demo_alpha",
                "demo",
                "alpha",
                "turboism.family.demo",
                "Alpha Beta",
                "Shared description for alpha token.",
                "READ",
                true,
                List.of("read_only", "modeling"),
                List.of(new McpHelpCatalog.FieldSummary("target", "string", true, "target identifier")),
                List.of(),
                Map.of(),
                null,
                List.of());
        final McpHelpCatalog.GuideSection section = new McpHelpCatalog.GuideSection(
                "shared-sec", "Shared Section", 2, "", 1, 5, "Shared content mentioning target identifier.", List.of());
        final McpHelpCatalog.GuideEntry guide = new McpHelpCatalog.GuideEntry(
                "demo-guide",
                "turboism://guides/demo",
                "Demo Guide",
                "Demo guide summary",
                5,
                List.of(section),
                List.of());
        final McpHelpCatalog catalog = new McpHelpCatalog(
                List.of(new McpHelpCatalog.DomainEntry("demo", 2, 2, 0, List.of("read_only", "modeling"))),
                List.of(opB, opA),
                List.of(guide));

        final Path catalogFile = tempDir.resolve("synthetic-catalog.json");
        Files.writeString(catalogFile, McpHelpSnapshotCodec.encode(catalog), StandardCharsets.UTF_8);

        // Both operations match "target" via input field name with identical score; sortKey breaks tie (alpha before
        // beta)
        // and operations rank before guide_section on equal score.
        final List<HitSnapshot> online = runOnline(catalog, "target", "all", null, "all", 10);
        final List<HitSnapshot> offline = runOffline(catalogFile, "target", "all", null, "all", 10);
        assertEquals(3, online.size());
        assertEquals("turboism.demo.alpha", online.get(0).id());
        assertEquals("turboism.demo.beta", online.get(1).id());
        assertEquals("demo-guide#shared-sec", online.get(2).id());
        assertEquals(online, offline);
    }

    @Test
    void tokenizeGuardsNullBlankAndDeduplicatesAcrossBothEntryPoints() {
        assertEquals(List.of(), McpHelpSearchEngine.tokenize(null));
        assertEquals(List.of(), McpBridgeHelpCodec.tokenize(null));
        assertEquals(List.of(), McpHelpSearchEngine.tokenize("   \t\n "));
        assertEquals(List.of(), McpBridgeHelpCodec.tokenize("   \t\n "));
        assertEquals(List.of("blend", "shape"), McpHelpSearchEngine.tokenize("  blend   shape  blend "));
        assertEquals(List.of("blend", "shape"), McpBridgeHelpCodec.tokenize("  blend   shape  blend "));
    }

    private static void assertParity(
            final McpHelpCatalog catalog,
            final Path catalogFile,
            final String query,
            final String type,
            final String domain,
            final String scope,
            final int limit) {
        final McpHelpSearchEngine.SearchResult onlineResult = McpHelpSearchEngine.search(
                catalog,
                new McpHelpSearchEngine.SearchRequest(
                        query, type, domain, scope, "read_only".equals(scope), false, limit));
        final Map<String, Object> offlineJson = runOfflineJson(catalogFile, query, type, domain, scope, limit);
        assertEquals(
                onlineResult.total(), McpBridgeHelpCodec.intVal(offlineJson.get("total"), -1), "total for " + query);
        assertEquals(
                onlineResult.limit(), McpBridgeHelpCodec.intVal(offlineJson.get("limit"), -1), "limit for " + query);
        final List<HitSnapshot> onlineHits = toOnlineSnapshots(onlineResult.hits());
        final List<HitSnapshot> offlineHits =
                toOfflineSnapshots(McpBridgeHelpCodec.listOfMaps(offlineJson.get("results")));
        assertEquals(onlineHits, offlineHits, "hits mismatch for query='" + query + "'");
        assertTrue(!onlineHits.isEmpty(), "expected at least one hit for query='" + query + "'");
    }

    private static List<HitSnapshot> runOnline(
            final McpHelpCatalog catalog,
            final String query,
            final String type,
            final String domain,
            final String scope,
            final int limit) {
        final McpHelpSearchEngine.SearchResult result = McpHelpSearchEngine.search(
                catalog,
                new McpHelpSearchEngine.SearchRequest(
                        query, type, domain, scope, "read_only".equals(scope), false, limit));
        return toOnlineSnapshots(result.hits());
    }

    private static List<HitSnapshot> runOffline(
            final Path catalogFile,
            final String query,
            final String type,
            final String domain,
            final String scope,
            final int limit) {
        final Map<String, Object> json = runOfflineJson(catalogFile, query, type, domain, scope, limit);
        return toOfflineSnapshots(McpBridgeHelpCodec.listOfMaps(json.get("results")));
    }

    private static Map<String, Object> runOfflineJson(
            final Path catalogFile,
            final String query,
            final String type,
            final String domain,
            final String scope,
            final int limit) {
        final ArrayList<String> args = new ArrayList<>();
        args.add("help");
        args.add("search");
        args.addAll(List.of(query.split("\\s+")));
        args.add("--catalog");
        args.add(catalogFile.toString());
        args.add("--type");
        args.add(type);
        if (domain != null) {
            args.add("--domain");
            args.add(domain);
        }
        args.add("--scope");
        args.add(scope);
        args.add("--limit");
        args.add(Integer.toString(limit));
        args.add("--output");
        args.add("json");

        final ByteArrayOutputStream stdout = new ByteArrayOutputStream();
        final ByteArrayOutputStream stderr = new ByteArrayOutputStream();
        final int exitCode = McpBridgeHelp.run(
                catalogFile.getParent(),
                args.toArray(new String[0]),
                new PrintStream(stdout, true, StandardCharsets.UTF_8),
                new PrintStream(stderr, true, StandardCharsets.UTF_8));
        assertEquals(0, exitCode, "McpBridgeHelp failed: " + stderr.toString(StandardCharsets.UTF_8));
        final Object parsed = McpBridgeHelpCodec.parseJson(
                stdout.toString(StandardCharsets.UTF_8).strip());
        return McpBridgeHelpCodec.asStringMap(assertInstanceOf(Map.class, parsed));
    }

    private static List<HitSnapshot> toOnlineSnapshots(final List<McpHelpSearchEngine.SearchHit> hits) {
        final ArrayList<HitSnapshot> out = new ArrayList<>(hits.size());
        for (final McpHelpSearchEngine.SearchHit hit : hits) {
            out.add(new HitSnapshot(hit.type(), hit.sortKey(), hit.score(), hit.matchedFields(), hit.snippet()));
        }
        return out;
    }

    private static List<HitSnapshot> toOfflineSnapshots(final List<Map<String, Object>> hits) {
        final ArrayList<HitSnapshot> out = new ArrayList<>(hits.size());
        for (final Map<String, Object> hit : hits) {
            final String type = McpBridgeHelpCodec.str(hit.get("type"));
            final String id = "operation".equals(type)
                    ? McpBridgeHelpCodec.str(hit.get("name"))
                    : McpBridgeHelpCodec.str(hit.get("guideId")) + "#" + McpBridgeHelpCodec.str(hit.get("sectionId"));
            out.add(new HitSnapshot(
                    type,
                    id,
                    McpBridgeHelpCodec.intVal(hit.get("score"), -1),
                    McpBridgeHelpCodec.listOfStrings(hit.get("matchedFields")),
                    McpBridgeHelpCodec.str(hit.get("snippet"))));
        }
        return out;
    }

    private record HitSnapshot(String type, String id, int score, List<String> matchedFields, String snippet) {}
}
