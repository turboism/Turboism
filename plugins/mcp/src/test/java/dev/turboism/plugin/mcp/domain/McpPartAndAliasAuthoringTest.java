package dev.turboism.plugin.mcp.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpAuthoringSnapshotStore;
import dev.turboism.plugin.mcp.domain.common.McpKeyformWritePlan;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpStoredSnapshotVerification;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.keyform.McpKeyformWriteDomain;
import dev.turboism.plugin.mcp.domain.keyform.McpKeyformWriteSchemas;
import dev.turboism.plugin.mcp.domain.session.McpProductionDomainCatalog;
import dev.turboism.plugin.mcp.domain.session.McpTools;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpJsonSchema;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Alias;
import dev.turboism.sdk.cubism.model.AliasAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.cubism.model.AliasKeyformValues;
import dev.turboism.sdk.cubism.model.Aliases;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.PartKeyformValues;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.service.clipmask.CubismClipMaskService;
import dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class McpPartAndAliasAuthoringTest {

    private static final Color WHITE = new Color(1f, 1f, 1f, 1f);
    private static final Color BLACK = new Color(0f, 0f, 0f, 1f);
    private static final Color TINT = new Color(0.75f, 0.5f, 0.25f, 1f);
    private static final Color GLOW = new Color(0.1f, 0.2f, 0.3f, 0.5f);
    private static final List<Map<String, Object>> COORD_0 = List.of(Map.of("parameterGuid", "axis-guid", "value", 0));
    private static final List<Map<String, Object>> COORD_1 = List.of(Map.of("parameterGuid", "axis-guid", "value", 1));

    @Test
    void storedAuthoringDomainRegistersPartsAndAliasesWithExact53VersionSupportAndReadsSnapshots() {
        final var harness = new Harness(true);
        final var snapshots = new McpAuthoringSnapshotStore();
        final var domain = new McpStoredAuthoringDomain(harness.cubism, harness.execution, snapshots);
        final McpToolCatalog catalog = domain.tools();

        final McpRegisteredTool partsTool = findTool(catalog, McpStoredAuthoringDomain.PARTS_READ);
        final McpRegisteredTool aliasesTool = findTool(catalog, McpStoredAuthoringDomain.ALIASES_READ);
        assertNotNull(partsTool);
        assertNotNull(aliasesTool);

        final List<String> expected53 =
                ReviewedVersions.since("5.3.00").stream().sorted().toList();
        assertEquals(expected53, partsTool.versionSupport().supportedVersions());
        assertEquals(expected53, aliasesTool.versionSupport().supportedVersions());
        assertTrue(partsTool.versionSupport().supportedVersions().contains("5.3.00"));
        assertTrue(partsTool.versionSupport().supportedVersions().contains("5.3.05"));
        assertFalse(partsTool.versionSupport().supportedVersions().contains("5.2.03"));
        assertFalse(partsTool.versionSupport().supportedVersions().contains("5.0.00"));
        assertTrue(aliasesTool.versionSupport().supportedVersions().contains("5.3.00"));
        assertFalse(aliasesTool.versionSupport().supportedVersions().contains("5.2.03"));

        final Map<String, Object> partRead = callTool(
                catalog,
                McpStoredAuthoringDomain.PARTS_READ,
                Map.of("documentId", "doc-1", "modelId", "model-1", "objectId", "PartA"));
        assertEquals(true, partRead.get("ok"), partRead.toString());
        assertEquals("part", partRead.get("kind"));
        assertEquals("part-src-1", partRead.get("sourceGuid"));
        final List<Map<String, Object>> partRows = rows(partRead);
        assertTrue(partRows.stream()
                .anyMatch(r -> "part_source".equals(r.get("kind")) && Boolean.TRUE.equals(r.get("useOffscreen"))));
        assertEquals(
                3,
                partRows.stream().filter(r -> "part_form".equals(r.get("kind"))).count());
        assertTrue(partRows.stream()
                .anyMatch(r -> "parent_space".equals(r.get("kind")) && "PartRoot".equals(r.get("parentPartId"))));
        assertTrue(
                partRows.stream().anyMatch(r -> "morph_key".equals(r.get("kind")) && "pm0".equals(r.get("formGuid"))));

        final Map<String, Object> aliasRead = callTool(
                catalog,
                McpStoredAuthoringDomain.ALIASES_READ,
                Map.of("documentId", "doc-1", "modelId", "model-1", "objectId", "AliasA"));
        assertEquals(true, aliasRead.get("ok"), aliasRead.toString());
        assertEquals("alias", aliasRead.get("kind"));
        assertEquals("alias-src-1", aliasRead.get("sourceGuid"));
        final List<Map<String, Object>> aliasRows = rows(aliasRead);
        assertTrue(aliasRows.stream()
                .anyMatch(r ->
                        "alias_source".equals(r.get("kind")) && "mesh-guid-1".equals(r.get("referenceObjectGuid"))));
        assertEquals(
                2,
                aliasRows.stream()
                        .filter(r -> "alias_form".equals(r.get("kind")))
                        .count());
        assertTrue(aliasRows.stream()
                .anyMatch(r -> "parent_space".equals(r.get("kind")) && "PartA".equals(r.get("parentPartId"))));

        // Snapshot verification passes when unchanged and rejects when snapshot mutates.
        final var partEntry = snapshots.get((String) partRead.get("snapshotId"), McpRequestRegistry.currentSessionId());
        final var aliasEntry =
                snapshots.get((String) aliasRead.get("snapshotId"), McpRequestRegistry.currentSessionId());
        McpStoredSnapshotVerification.verify(partEntry, domain.context(), domain::context);
        McpStoredSnapshotVerification.verify(aliasEntry, domain.context(), domain::context);

        harness.partParent = Optional.of(new PartId("PartOther"));
        assertThrows(
                McpDomainSupport.Stale.class,
                () -> McpStoredSnapshotVerification.verify(partEntry, domain.context(), domain::context));
    }

    @Test
    void storedAuthoringDomainReturnsUnavailableOnPre53Hosts() {
        final var harness = new Harness(false);
        final var domain = new McpStoredAuthoringDomain(harness.cubism, harness.execution);
        final var catalog = domain.tools();

        final Map<String, Object> partErr = callTool(
                catalog,
                McpStoredAuthoringDomain.PARTS_READ,
                Map.of("documentId", "doc-1", "modelId", "model-1", "objectId", "PartA"));
        assertEquals(false, partErr.get("ok"));
        assertEquals("UNAVAILABLE", ((Map<?, ?>) partErr.get("error")).get("code"));

        final Map<String, Object> aliasErr = callTool(
                catalog,
                McpStoredAuthoringDomain.ALIASES_READ,
                Map.of("documentId", "doc-1", "modelId", "model-1", "objectId", "AliasA"));
        assertEquals(false, aliasErr.get("ok"));
        assertEquals("UNAVAILABLE", ((Map<?, ?>) aliasErr.get("error")).get("code"));
    }

    @Test
    void keyformWritePlanAndSchemasSupportPartAndAliasAndRejectInvalidTargets() {
        final var partSnap = partSnapshot(false);
        final var partEdit = Map.<String, Object>of(
                "formGuid",
                "pf1",
                "coordinates",
                COORD_1,
                "opacity",
                0.4,
                "drawOrder",
                650,
                "multiplyColor",
                Map.of("r", 0.75, "g", 0.5, "b", 0.25, "a", 1.0),
                "screenColor",
                Map.of("r", 0.1, "g", 0.2, "b", 0.3, "a", 0.5));
        final var partPlan = (McpKeyformWritePlan.Part) McpKeyformWritePlan.prepare(partSnap, List.of(partEdit));
        assertEquals(1, partPlan.values().size());
        assertEquals(Optional.of(0.4f), partPlan.values().get(0).opacity());
        assertEquals(Optional.of(650), partPlan.values().get(0).drawOrder());
        assertEquals(Optional.of(TINT), partPlan.values().get(0).multiplyColor());
        assertEquals(Optional.of(GLOW), partPlan.values().get(0).screenColor());
        assertEquals(0.8f, partPlan.before().forms().get(1).opacity());
        assertEquals(Optional.of(550), partPlan.before().forms().get(1).drawOrder());
        assertEquals(Optional.of(WHITE), partPlan.before().forms().get(1).multiplyColor());
        assertEquals(Optional.of(BLACK), partPlan.before().forms().get(1).screenColor());
        assertEquals(0.4f, partPlan.after().forms().get(1).opacity());
        assertEquals(Optional.of(650), partPlan.after().forms().get(1).drawOrder());
        assertEquals(Optional.of(TINT), partPlan.after().forms().get(1).multiplyColor());
        assertEquals(Optional.of(GLOW), partPlan.after().forms().get(1).screenColor());

        // Default Part form rejected.
        assertThrows(
                IllegalArgumentException.class,
                () -> McpKeyformWritePlan.prepare(
                        partSnap, List.of(Map.of("formGuid", "pf0", "coordinates", COORD_0, "opacity", 0.2))));

        // Morph-referenced Part form rejected.
        final var partWithMorph = partSnapshot(true);
        assertThrows(
                IllegalArgumentException.class,
                () -> McpKeyformWritePlan.prepare(
                        partWithMorph, List.of(Map.of("formGuid", "pf1", "coordinates", COORD_1, "opacity", 0.2))));

        // Alias plan.
        final var aliasSnap = aliasSnapshot(false);
        final var aliasEdit = Map.<String, Object>of(
                "formGuid",
                "af1",
                "coordinates",
                COORD_1,
                "opacity",
                0.6,
                "drawOrder",
                700,
                "multiplyColor",
                Map.of("r", 0.75, "g", 0.5, "b", 0.25, "a", 1.0));
        final var aliasPlan = (McpKeyformWritePlan.Alias) McpKeyformWritePlan.prepare(aliasSnap, List.of(aliasEdit));
        assertEquals(Optional.of(0.6f), aliasPlan.values().get(0).opacity());
        assertEquals(Optional.of(700), aliasPlan.values().get(0).drawOrder());
        assertEquals(Optional.of(TINT), aliasPlan.values().get(0).multiplyColor());
        assertEquals(Optional.empty(), aliasPlan.values().get(0).screenColor());
        assertEquals(0.9f, aliasPlan.before().forms().get(1).opacity());
        assertEquals(Optional.of(520), aliasPlan.before().forms().get(1).drawOrder());
        assertEquals(Optional.of(WHITE), aliasPlan.before().forms().get(1).multiplyColor());
        assertEquals(Optional.of(BLACK), aliasPlan.before().forms().get(1).screenColor());
        assertEquals(0.6f, aliasPlan.after().forms().get(1).opacity());
        assertEquals(Optional.of(700), aliasPlan.after().forms().get(1).drawOrder());
        assertEquals(Optional.of(TINT), aliasPlan.after().forms().get(1).multiplyColor());
        assertEquals(Optional.of(BLACK), aliasPlan.after().forms().get(1).screenColor());

        // Default Alias form rejected.
        assertThrows(
                IllegalArgumentException.class,
                () -> McpKeyformWritePlan.prepare(
                        aliasSnap, List.of(Map.of("formGuid", "af0", "coordinates", COORD_0, "opacity", 0.2))));

        // Write input schema accepts part and alias targets.
        final Map<String, Object> schema = McpKeyformWriteSchemas.input();
        assertTrue(McpJsonSchema.validates(
                Map.of(
                        "documentId",
                        "doc-1",
                        "modelId",
                        "model-1",
                        "operationId",
                        "op-1",
                        "targets",
                        List.of(
                                Map.of(
                                        "kind",
                                        "part",
                                        "objectId",
                                        "PartA",
                                        "snapshotId",
                                        "s1",
                                        "edits",
                                        List.of(partEdit)),
                                Map.of(
                                        "kind",
                                        "alias",
                                        "objectId",
                                        "AliasA",
                                        "snapshotId",
                                        "s2",
                                        "edits",
                                        List.of(aliasEdit)))),
                schema));
    }

    @Test
    void keyformManageAdjustsPartAndAliasAndRejectsDefaultKeyformsAndPre53Hosts() {
        final var harness = new Harness(true);
        final var snapshots = new McpAuthoringSnapshotStore();
        final var stored = new McpStoredAuthoringDomain(harness.cubism, harness.execution, snapshots);
        final var writeDomain =
                new McpKeyformWriteDomain(harness.cubism, harness.execution, snapshots, stored::context);
        final McpToolCatalog writeTools = writeDomain.tools();

        // Consecutive adjust_part ops on the same form merge into one SDK call, followed by adjust_alias.
        final Map<String, Object> result = callTool(
                writeTools,
                McpKeyformWriteDomain.MANAGE,
                Map.of(
                        "operations",
                        List.of(
                                Map.of(
                                        "action",
                                        "adjust_part",
                                        "objectKind",
                                        "part",
                                        "objectId",
                                        "PartA",
                                        "coordinates",
                                        Map.of("P", 1),
                                        "opacity",
                                        0.35),
                                Map.of(
                                        "action",
                                        "adjust_part",
                                        "objectKind",
                                        "part",
                                        "objectId",
                                        "PartA",
                                        "coordinates",
                                        Map.of("P", 1),
                                        "drawOrder",
                                        620,
                                        "multiplyColor",
                                        Map.of("r", 0.75, "g", 0.5, "b", 0.25, "a", 1.0)),
                                Map.of(
                                        "action",
                                        "adjust_alias",
                                        "objectKind",
                                        "alias",
                                        "objectId",
                                        "AliasA",
                                        "coordinates",
                                        Map.of("P", 1),
                                        "opacity",
                                        0.55,
                                        "screenColor",
                                        Map.of("r", 0.1, "g", 0.2, "b", 0.3, "a", 0.5)))));
        assertEquals(true, result.get("ok"), result.toString());
        assertEquals(3, result.get("appliedCount"));
        assertEquals(1, harness.partBatchWrites.size());
        assertEquals(1, harness.partBatchWrites.get(0).size());
        final PartKeyformValues partEdit = harness.partBatchWrites.get(0).get(0);
        assertEquals("pf1", partEdit.formGuid());
        assertEquals(Optional.of(0.35f), partEdit.opacity());
        assertEquals(Optional.of(620), partEdit.drawOrder());
        assertEquals(Optional.of(TINT), partEdit.multiplyColor());

        assertEquals(1, harness.aliasBatchWrites.size());
        final AliasKeyformValues aliasEdit = harness.aliasBatchWrites.get(0).get(0);
        assertEquals("af1", aliasEdit.formGuid());
        assertEquals(Optional.of(0.55f), aliasEdit.opacity());
        assertEquals(Optional.of(GLOW), aliasEdit.screenColor());

        // Reject default form in adjust_part and adjust_alias.
        final Map<String, Object> defaultPartErr = callTool(
                writeTools,
                McpKeyformWriteDomain.MANAGE,
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "action",
                                "adjust_part",
                                "objectKind",
                                "part",
                                "objectId",
                                "PartA",
                                "coordinates",
                                Map.of("P", 0),
                                "opacity",
                                0.5))));
        assertEquals(false, defaultPartErr.get("ok"));
        assertEquals("UNAVAILABLE", defaultPartErr.get("error"));

        // Pre-5.3 host returns UNAVAILABLE.
        final var pre53 = new Harness(false);
        final var pre53Stored = new McpStoredAuthoringDomain(pre53.cubism, pre53.execution);
        final var pre53Write = new McpKeyformWriteDomain(
                pre53.cubism, pre53.execution, new McpAuthoringSnapshotStore(), pre53Stored::context);
        final Map<String, Object> pre53Err = callTool(
                pre53Write.tools(),
                McpKeyformWriteDomain.MANAGE,
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "action",
                                "adjust_alias",
                                "objectKind",
                                "alias",
                                "objectId",
                                "AliasA",
                                "coordinates",
                                Map.of("P", 1),
                                "opacity",
                                0.5))));
        assertEquals(false, pre53Err.get("ok"));
        assertEquals("UNAVAILABLE", pre53Err.get("error"));
    }

    @Test
    void modelObjectsWriteCreatesAndDeletesAliasesHandlesCircularErrorAndRejectsPre53() {
        final var harness = new Harness(true);
        final var catalog = harness.productionCatalog();
        final Map<String, Object> state = expectedState();

        // Create alias at root.
        final Map<String, Object> rootCreate = callCatalog(
                catalog,
                McpProductionDomainCatalog.WRITE,
                Map.of(
                        "operation",
                        "create",
                        "expectedState",
                        state,
                        "kind",
                        "alias",
                        "name",
                        "Root Alias",
                        "referenceObject",
                        Map.of("kind", "art_mesh", "id", "Mesh1")));
        assertEquals(true, rootCreate.get("ok"), rootCreate.toString());
        assertEquals("APPLIED", rootCreate.get("outcome"));
        assertEquals("alias", rootCreate.get("kind"));
        assertEquals("AliasNew1", rootCreate.get("createdObjectId"));
        final Map<?, ?> rootObj = (Map<?, ?>) rootCreate.get("object");
        assertEquals("Root Alias", rootObj.get("name"));
        assertNull(rootObj.get("parent"));

        // Create alias under parentPartId.
        final Map<String, Object> parentIdCreate = callCatalog(
                catalog,
                McpProductionDomainCatalog.WRITE,
                Map.of(
                        "operation",
                        "create",
                        "expectedState",
                        state,
                        "kind",
                        "alias",
                        "name",
                        "Child Alias",
                        "parentPartId",
                        "PartA",
                        "referenceObject",
                        Map.of("kind", "part", "id", "PartA")));
        assertEquals(true, parentIdCreate.get("ok"), parentIdCreate.toString());
        assertEquals("AliasNew2", parentIdCreate.get("createdObjectId"));
        final Map<?, ?> childParent = (Map<?, ?>) ((Map<?, ?>) parentIdCreate.get("object")).get("parent");
        assertEquals("part", childParent.get("kind"));
        assertEquals("PartA", childParent.get("id"));

        // Create alias under parent {kind: part, id: PartA}.
        final Map<String, Object> parentObjCreate = callCatalog(
                catalog,
                McpProductionDomainCatalog.WRITE,
                Map.of(
                        "operation",
                        "create",
                        "expectedState",
                        state,
                        "kind",
                        "alias",
                        "name",
                        "Child Alias 2",
                        "parent",
                        Map.of("kind", "part", "id", "PartA"),
                        "referenceObject",
                        Map.of("kind", "part", "id", "PartA")));
        assertEquals(true, parentObjCreate.get("ok"), parentObjCreate.toString());
        assertEquals("AliasNew3", parentObjCreate.get("createdObjectId"));

        // Circular reference IllegalArgumentException converts to INVALID_ARGUMENT.
        final Map<String, Object> circularErr = callCatalog(
                catalog,
                McpProductionDomainCatalog.WRITE,
                Map.of(
                        "operation",
                        "create",
                        "expectedState",
                        state,
                        "kind",
                        "alias",
                        "name",
                        "Circular Alias",
                        "referenceObject",
                        Map.of("kind", "alias", "id", "AliasCycle")));
        assertEquals(false, circularErr.get("ok"));
        assertEquals("NOT_APPLIED", circularErr.get("outcome"));
        assertEquals("INVALID_ARGUMENT", ((Map<?, ?>) circularErr.get("error")).get("code"));

        // Delete alias with confirmDelete=true.
        final Map<String, Object> deleted = callCatalog(
                catalog,
                McpProductionDomainCatalog.WRITE,
                Map.of(
                        "operation",
                        "delete",
                        "expectedState",
                        state,
                        "kind",
                        "alias",
                        "id",
                        "AliasNew1",
                        "confirmDelete",
                        true));
        assertEquals(true, deleted.get("ok"), deleted.toString());
        assertEquals(true, deleted.get("deleted"));
        assertTrue(harness.removedAliases.contains(new AliasId("AliasNew1")));

        // Pre-5.3 host returns UNAVAILABLE for both create and delete.
        final var pre53Catalog = new Harness(false).productionCatalog();
        final Map<String, Object> pre53Create = callCatalog(
                pre53Catalog,
                McpProductionDomainCatalog.WRITE,
                Map.of(
                        "operation",
                        "create",
                        "expectedState",
                        state,
                        "kind",
                        "alias",
                        "name",
                        "Old Host Alias",
                        "referenceObject",
                        Map.of("kind", "art_mesh", "id", "Mesh1")));
        assertEquals(false, pre53Create.get("ok"));
        assertEquals("UNAVAILABLE", ((Map<?, ?>) pre53Create.get("error")).get("code"));

        final Map<String, Object> pre53Delete = callCatalog(
                pre53Catalog,
                McpProductionDomainCatalog.WRITE,
                Map.of(
                        "operation",
                        "delete",
                        "expectedState",
                        state,
                        "kind",
                        "alias",
                        "id",
                        "AliasA",
                        "confirmDelete",
                        true));
        assertEquals(false, pre53Delete.get("ok"));
        assertEquals("UNAVAILABLE", ((Map<?, ?>) pre53Delete.get("error")).get("code"));
    }

    private static PartAuthoringSnapshot partSnapshot(final boolean morphOnPf1) {
        return new PartAuthoringSnapshot(
                new PartId("PartA"),
                "part-src-1",
                true,
                List.of(new PartAuthoringSnapshot.Axis("axis-guid", new ParameterId("P"), -1, 0, 1, List.of(0f, 1f))),
                List.of(
                        new PartAuthoringSnapshot.Cell(
                                "pf0", List.of(new PartAuthoringSnapshot.Coordinate("axis-guid", 0f))),
                        new PartAuthoringSnapshot.Cell(
                                "pf1", List.of(new PartAuthoringSnapshot.Coordinate("axis-guid", 1f)))),
                List.of(
                        new PartAuthoringSnapshot.Form(
                                "pf0", 1.0f, Optional.of(500), Optional.of(WHITE), Optional.of(BLACK)),
                        new PartAuthoringSnapshot.Form(
                                "pf1", 0.8f, Optional.of(550), Optional.of(WHITE), Optional.of(BLACK)),
                        new PartAuthoringSnapshot.Form(
                                "pm0", 0.5f, Optional.of(500), Optional.of(WHITE), Optional.of(BLACK))),
                morphOnPf1
                        ? List.of(new PartAuthoringSnapshot.MorphKey("morph-p", "pf1", Optional.of(1f)))
                        : List.of(new PartAuthoringSnapshot.MorphKey("morph-p", "pm0", Optional.of(1f))));
    }

    private static AliasAuthoringSnapshot aliasSnapshot(final boolean morphOnAf1) {
        return new AliasAuthoringSnapshot(
                new AliasId("AliasA"),
                "alias-src-1",
                Optional.of("mesh-guid-1"),
                true,
                List.of(new AliasAuthoringSnapshot.Axis("axis-guid", new ParameterId("P"), -1, 0, 1, List.of(0f, 1f))),
                List.of(
                        new AliasAuthoringSnapshot.Cell(
                                "af0", List.of(new AliasAuthoringSnapshot.Coordinate("axis-guid", 0f))),
                        new AliasAuthoringSnapshot.Cell(
                                "af1", List.of(new AliasAuthoringSnapshot.Coordinate("axis-guid", 1f)))),
                List.of(
                        new AliasAuthoringSnapshot.Form(
                                "af0", 1.0f, Optional.of(500), Optional.of(WHITE), Optional.of(BLACK)),
                        new AliasAuthoringSnapshot.Form(
                                "af1", 0.9f, Optional.of(520), Optional.of(WHITE), Optional.of(BLACK))),
                morphOnAf1
                        ? List.of(new AliasAuthoringSnapshot.MorphKey("morph-p", "af1", Optional.of(1f)))
                        : List.of());
    }

    private static Map<String, Object> expectedState() {
        return Map.of("documentId", "doc-1", "modelId", "model-1", "historyGeneration", 1L, "historyRevision", 1L);
    }

    private static McpRegisteredTool findTool(final McpToolCatalog catalog, final String name) {
        return catalog.registrations().stream()
                .filter(tool -> name.equals(tool.name()))
                .findFirst()
                .orElse(null);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> callTool(
            final McpToolCatalog catalog, final String name, final Map<String, Object> args) {
        final Map<String, Object> envelope = catalog.call(name, args);
        return (Map<String, Object>) envelope.get("structuredContent");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> callCatalog(
            final McpProductionDomainCatalog catalog, final String name, final Map<String, Object> args) {
        final Map<String, Object> envelope = catalog.call(name, args);
        return (Map<String, Object>) envelope.get("structuredContent");
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> rows(final Map<String, Object> payload) {
        return (List<Map<String, Object>>) payload.get("rows");
    }

    private static final class Harness {
        final boolean supported53;
        final McpExecutionBridge execution = new McpExecutionBridge(new FakeDirectUiScheduler());
        final List<List<PartKeyformValues>> partBatchWrites = new ArrayList<>();
        final List<List<AliasKeyformValues>> aliasBatchWrites = new ArrayList<>();
        final List<AliasId> removedAliases = new ArrayList<>();
        final AtomicInteger aliasSeq = new AtomicInteger();
        final Map<AliasId, Alias> aliasStore = new LinkedHashMap<>();
        Optional<PartId> partParent = Optional.of(new PartId("PartRoot"));
        final CubismFacade cubism;

        Harness(final boolean supported53) {
            this.supported53 = supported53;
            final Part partA = partStub(new PartId("PartA"));
            final Alias aliasA = aliasStub(new AliasId("AliasA"), "Alias A", Optional.of(new PartId("PartA")));
            aliasStore.put(aliasA.id(), aliasA);

            final Parts parts = (Parts) Proxy.newProxyInstance(
                    Parts.class.getClassLoader(), new Class<?>[] {Parts.class}, (p, m, a) -> switch (m.getName()) {
                        case "find" -> {
                            final PartId id = (PartId) a[0];
                            if (id.equals(partA.id())) yield partA;
                            throw new NoSuchElementException("Unknown part: " + id);
                        }
                        case "all" -> List.of(partA);
                        default -> throw new UnsupportedOperationException(m.getName());
                    });

            final Aliases aliases = (Aliases) Proxy.newProxyInstance(
                    Aliases.class.getClassLoader(), new Class<?>[] {Aliases.class}, (p, m, a) -> switch (m.getName()) {
                        case "find" -> {
                            if (!supported53) throw new UnsupportedOperationException("Aliases require Cubism 5.3+");
                            final AliasId id = (AliasId) a[0];
                            final Alias found = aliasStore.get(id);
                            if (found == null) throw new NoSuchElementException("Unknown alias: " + id);
                            yield found;
                        }
                        case "all" -> supported53 ? List.copyOf(aliasStore.values()) : List.of();
                        case "create" -> {
                            if (!supported53) throw new UnsupportedOperationException("Aliases require Cubism 5.3+");
                            final String name = (String) a[0];
                            final Optional<PartId> parentPart;
                            final ModelObjectReference ref;
                            if (a.length == 2) {
                                parentPart = Optional.empty();
                                ref = (ModelObjectReference) a[1];
                            } else {
                                @SuppressWarnings("unchecked")
                                final Optional<PartId> opt = (Optional<PartId>) a[1];
                                parentPart = opt;
                                ref = (ModelObjectReference) a[2];
                            }
                            if ("AliasCycle".equals(ref.id())) {
                                throw new IllegalArgumentException("Circular alias reference detected");
                            }
                            final AliasId newId = new AliasId("AliasNew" + aliasSeq.incrementAndGet());
                            final Alias created = aliasStub(newId, name, parentPart);
                            aliasStore.put(newId, created);
                            yield created;
                        }
                        case "remove" -> {
                            if (!supported53) throw new UnsupportedOperationException("Aliases require Cubism 5.3+");
                            final AliasId id = a[0] instanceof AliasId aid ? aid : ((Alias) a[0]).id();
                            if (aliasStore.remove(id) == null) {
                                throw new NoSuchElementException("Unknown alias: " + id);
                            }
                            removedAliases.add(id);
                            yield null;
                        }
                        default -> throw new UnsupportedOperationException(m.getName());
                    });

            final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                    CubismModel.class.getClassLoader(),
                    new Class<?>[] {CubismModel.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "id" -> new ModelId("model-1");
                        case "parts" -> parts;
                        case "aliases" -> aliases;
                        default -> throw new UnsupportedOperationException(m.getName());
                    });

            final CubismModelAccess modelAccess = () -> model;

            final HistorySnapshot historySnapshot = new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE, 1, 1, 0, List.of(), false, false, "doc-bind", "mgr-bind");
            final CubismHistory historyService = (CubismHistory) Proxy.newProxyInstance(
                    CubismHistory.class.getClassLoader(),
                    new Class<?>[] {CubismHistory.class},
                    (p, m, a) -> "snapshot".equals(m.getName()) ? historySnapshot : null);

            final AuthoringTransactionService txService = new AuthoringTransactionService() {
                @Override
                public <T> AuthoringTransactionResult<T> execute(
                        final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                    try {
                        final T value = work.run();
                        final var receipt = new AuthoringTransactionReceipt(
                                "tx-1", options.label(), historySnapshot, historySnapshot, Optional.of("entry-1"));
                        return AuthoringTransactionResult.committed(value, receipt);
                    } catch (Exception failure) {
                        final var receipt = new AuthoringTransactionReceipt(
                                "tx-1", options.label(), historySnapshot, historySnapshot, Optional.empty());
                        return AuthoringTransactionResult.rolledBack(
                                receipt, failure.getMessage() == null ? "failed" : failure.getMessage());
                    }
                }
            };

            final ModelSnapshot modelSnap =
                    new ModelSnapshot("model-1", "Model 1", List.of(), List.of(), List.of(), List.of());
            final DocumentSnapshot docSnap =
                    new DocumentSnapshot("doc-1", "Doc 1", "doc.cmo3", Optional.empty(), Optional.of(modelSnap));

            this.cubism = (CubismFacade) Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(),
                    new Class<?>[] {CubismFacade.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "activeModelDocument", "activeDocument" -> Optional.of(docSnap);
                        case "activeModel" -> Optional.of(modelSnap);
                        case "model" -> modelAccess;
                        case "history" -> historyService;
                        case "authoringTransactions" -> txService;
                        default -> throw new UnsupportedOperationException(m.getName());
                    });
        }

        McpProductionDomainCatalog productionCatalog() {
            final var service = (dev.turboism.sdk.cubism.model.ModelObjectService) Proxy.newProxyInstance(
                    dev.turboism.sdk.cubism.model.ModelObjectService.class.getClassLoader(),
                    new Class<?>[] {dev.turboism.sdk.cubism.model.ModelObjectService.class},
                    (p, m, a) -> throwUnsupported(m.getName()));
            final var hierarchy = (ModelHierarchyQueryService) Proxy.newProxyInstance(
                    ModelHierarchyQueryService.class.getClassLoader(),
                    new Class<?>[] {ModelHierarchyQueryService.class},
                    (p, m, a) -> throwUnsupported(m.getName()));
            final var selection = (SelectionQueryService) Proxy.newProxyInstance(
                    SelectionQueryService.class.getClassLoader(),
                    new Class<?>[] {SelectionQueryService.class},
                    (p, m, a) -> throwUnsupported(m.getName()));
            final var read = (CubismReadCapabilityService) Proxy.newProxyInstance(
                    CubismReadCapabilityService.class.getClassLoader(),
                    new Class<?>[] {CubismReadCapabilityService.class},
                    (p, m, a) -> throwUnsupported(m.getName()));
            final var clipMasks = (CubismClipMaskService) Proxy.newProxyInstance(
                    CubismClipMaskService.class.getClassLoader(),
                    new Class<?>[] {CubismClipMaskService.class},
                    (p, m, a) -> throwUnsupported(m.getName()));
            final var logger = (PluginLogger) Proxy.newProxyInstance(
                    PluginLogger.class.getClassLoader(), new Class<?>[] {PluginLogger.class}, (p, m, a) -> null);
            final var tools = new McpTools(service, cubism, hierarchy, selection, read, clipMasks, logger, execution);
            return new McpProductionDomainCatalog(tools);
        }

        private static Object throwUnsupported(final String name) {
            throw new UnsupportedOperationException(name);
        }

        private Part partStub(final PartId id) {
            return (Part) Proxy.newProxyInstance(
                    Part.class.getClassLoader(), new Class<?>[] {Part.class}, (p, m, a) -> switch (m.getName()) {
                        case "id" -> id;
                        case "parentId" -> partParent;
                        case "authoringSnapshot" -> {
                            if (!supported53) throw new UnsupportedOperationException("Part snapshot requires 5.3+");
                            yield partSnapshot(false);
                        }
                        case "ordinaryKeyformWriteSupport" -> {
                            if (!supported53)
                                throw new UnsupportedOperationException("Part write support requires 5.3+");
                            yield OrdinaryKeyformWriteSupport.unknown();
                        }
                        case "setOrdinaryKeyformValues" -> {
                            if (!supported53)
                                throw new UnsupportedOperationException("Part keyform write requires 5.3+");
                            @SuppressWarnings("unchecked")
                            final List<PartKeyformValues> edits = (List<PartKeyformValues>) a[1];
                            partBatchWrites.add(List.copyOf(edits));
                            yield null;
                        }
                        default -> throw new UnsupportedOperationException(m.getName());
                    });
        }

        private Alias aliasStub(final AliasId id, final String name, final Optional<PartId> parentPartId) {
            return (Alias) Proxy.newProxyInstance(
                    Alias.class.getClassLoader(), new Class<?>[] {Alias.class}, (p, m, a) -> switch (m.getName()) {
                        case "id" -> id;
                        case "name" -> name;
                        case "parentPartId" -> parentPartId;
                        case "authoringSnapshot" -> {
                            if (!supported53) throw new UnsupportedOperationException("Alias snapshot requires 5.3+");
                            yield aliasSnapshot(false);
                        }
                        case "ordinaryKeyformWriteSupport" -> {
                            if (!supported53)
                                throw new UnsupportedOperationException("Alias write support requires 5.3+");
                            yield OrdinaryKeyformWriteSupport.unknown();
                        }
                        case "setOrdinaryKeyformValues" -> {
                            if (!supported53)
                                throw new UnsupportedOperationException("Alias keyform write requires 5.3+");
                            @SuppressWarnings("unchecked")
                            final List<AliasKeyformValues> edits = (List<AliasKeyformValues>) a[1];
                            aliasBatchWrites.add(List.copyOf(edits));
                            yield null;
                        }
                        default -> throw new UnsupportedOperationException(m.getName());
                    });
        }
    }
}
