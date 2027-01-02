package dev.turboism.plugin.mcp.domain.session.parameter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpResourceCatalog;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpLabelStyleSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterBindingPointId;
import dev.turboism.sdk.cubism.id.ParameterGroupId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.ParameterBindingBatchOperations;
import dev.turboism.sdk.cubism.model.ParameterBindingFamily;
import dev.turboism.sdk.cubism.model.ParameterBindingOperations;
import dev.turboism.sdk.cubism.model.ParameterBindingPoint;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.ParameterBindingTargetType;
import dev.turboism.sdk.cubism.model.ParameterBindingTransferPlan;
import dev.turboism.sdk.cubism.model.ParameterDefinition;
import dev.turboism.sdk.cubism.model.ParameterDefinitions;
import dev.turboism.sdk.cubism.model.ParameterGroup;
import dev.turboism.sdk.cubism.model.ParameterGroups;
import dev.turboism.sdk.cubism.model.ParameterType;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.appearance.NativeLabelColor;
import dev.turboism.sdk.ui.appearance.NativeLabelColorState;
import dev.turboism.sdk.ui.appearance.PaletteEntry;
import dev.turboism.sdk.ui.appearance.PaletteEntryState;
import dev.turboism.sdk.ui.appearance.UiColor;
import dev.turboism.sdk.ui.appearance.model.ParameterAppearance;
import dev.turboism.sdk.ui.appearance.model.ParameterGroupAppearance;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

final class McpParameterDomainTest {

    @Test
    void createsAndUpdatesParameterGroupLabelColorsAndParameterTextColors() {
        final FakeModel model = new FakeModel();
        model.add("ParamA", "A", 0, -30, 30, ParameterType.NORMAL);
        final McpLabelStyleSupport labelStyles = new McpLabelStyleSupport();
        final McpParameterDomain domain = new McpParameterDomain(
                new FakeFacade(() -> model), new McpExecutionBridge(FakeDirectUiScheduler.direct()), labelStyles);

        final Map<String, Object> createdGroup = domain.call(
                McpParameterDomain.PARAMETERS_WRITE,
                Map.of(
                        "operation",
                        "create_group",
                        "expectedState",
                        expectedState(),
                        "name",
                        "Skirt-Physics-HorizontalSway",
                        "labelColor",
                        "purple",
                        "labelTextColor",
                        "#FFE082"));
        assertEquals(Boolean.TRUE, createdGroup.get("ok"), createdGroup.toString());
        assertEquals("Group1", createdGroup.get("groupId"));
        assertEquals("purple", object(createdGroup.get("labelColor")).get("preset"));
        assertEquals("#FFE082", object(createdGroup.get("labelTextColor")).get("hex"));

        final Map<String, Object> updatedGroup = domain.call(
                McpParameterDomain.PARAMETERS_WRITE,
                Map.of(
                        "operation",
                        "set_group_label_color",
                        "expectedState",
                        expectedState(),
                        "groupId",
                        "Group1",
                        "labelColor",
                        "#2E7D32",
                        "labelTextColor",
                        "yellow"));
        assertEquals(Boolean.TRUE, updatedGroup.get("ok"), updatedGroup.toString());
        assertEquals("custom", object(updatedGroup.get("labelColor")).get("type"));
        assertEquals("#2E7D32", object(updatedGroup.get("labelColor")).get("hex"));
        assertEquals("#FDD835", object(updatedGroup.get("labelTextColor")).get("hex"));
        assertEquals(1, model.groups.get("Group1").closedTextRegistrations);

        final Map<String, Object> updatedParam = domain.call(
                McpParameterDomain.PARAMETERS_WRITE,
                Map.of(
                        "operation",
                        "set_parameter_label_text_color",
                        "expectedState",
                        expectedState(),
                        "parameterId",
                        "ParamA",
                        "labelTextColor",
                        "blue"));
        assertEquals(Boolean.TRUE, updatedParam.get("ok"), updatedParam.toString());
        assertEquals("#2196F3", object(updatedParam.get("labelTextColor")).get("hex"));

        final Map<String, Object> clearedGroup = domain.call(
                McpParameterDomain.PARAMETERS_WRITE,
                Map.of(
                        "operation",
                        "set_group_label_color",
                        "expectedState",
                        expectedState(),
                        "groupId",
                        "Group1",
                        "labelColor",
                        "default",
                        "labelTextColor",
                        "none"));
        assertEquals(Boolean.TRUE, clearedGroup.get("ok"), clearedGroup.toString());
        assertEquals("default", object(clearedGroup.get("labelColor")).get("type"));
        assertEquals(Boolean.FALSE, object(clearedGroup.get("labelTextColor")).get("overridden"));

        final Map<String, Object> clearedParam = domain.call(
                McpParameterDomain.PARAMETERS_WRITE,
                Map.of(
                        "operation",
                        "set_parameter_label_text_color",
                        "expectedState",
                        expectedState(),
                        "parameterId",
                        "ParamA",
                        "labelTextColor",
                        "none"));
        assertEquals(Boolean.TRUE, clearedParam.get("ok"), clearedParam.toString());
        assertEquals(Boolean.FALSE, object(clearedParam.get("labelTextColor")).get("overridden"));

        labelStyles.close();
    }

    @Test
    void parameterOperationsRunSequentiallyReturnActualStateAndKeepNativeBatchAtomic() {
        final FakeModel model = new FakeModel();
        model.add("ParamA", "A", 1, 0, 10, ParameterType.NORMAL);
        final McpParameterDomain domain = domain(model);

        assertEquals(
                Boolean.TRUE,
                domain.call(
                                McpParameterDomain.PARAMETERS_WRITE,
                                Map.of(
                                        "operation",
                                        "set_value",
                                        "expectedState",
                                        expectedState(),
                                        "parameterId",
                                        "ParamA",
                                        "value",
                                        4.5))
                        .get("ok"));
        assertEquals(
                Boolean.TRUE,
                domain.call(
                                McpParameterDomain.PARAMETERS_WRITE,
                                Map.of(
                                        "operation", "reset_default",
                                        "expectedState", expectedState(),
                                        "parameterId", "ParamA"))
                        .get("ok"));
        assertEquals(
                Boolean.TRUE,
                domain.call(
                                McpParameterDomain.PARAMETERS_WRITE,
                                Map.of(
                                        "operation",
                                        "create_many",
                                        "expectedState",
                                        expectedState(),
                                        "definitions",
                                        List.of(
                                                definition("ParamB", "B", "normal"),
                                                definition("ParamC", "C", "normal"))))
                        .get("ok"));
        assertEquals(
                Boolean.TRUE,
                domain.call(
                                McpParameterDomain.PARAMETERS_WRITE,
                                Map.of(
                                        "operation",
                                        "remove_many",
                                        "expectedState",
                                        expectedState(),
                                        "parameterIds",
                                        List.of("ParamB", "ParamC"),
                                        "confirmDelete",
                                        true))
                        .get("ok"));

        assertEquals(1, model.createManyCalls);
        assertEquals(1, model.removeManyCalls);
        assertEquals(List.of("ParamA"), model.order);
        assertEquals(0f, model.values.get("ParamA").value);
        assertEquals(3, domain.resources().size() + domain.resourceTemplates().size());
        assertEquals(3, domain.tools().size());

        final Map<String, Object> resource = domain.read(McpParameterDomain.PARAMETERS_URI);
        assertEquals("ParamA", object(list(resource.get("parameters")).get(0)).get("id"));
    }

    @Test
    void updateDefinitionIsIsolatedAsStandaloneNonJoiningToolAndReplacesStableId() {
        final FakeModel model = new FakeModel();
        model.add("ParamOld", "Old", 1, 0, 10, ParameterType.NORMAL);
        final McpParameterDomain domain = domain(model);

        final McpToolCatalog catalog = domain.toolCatalog();
        assertTrue(catalog.registration(McpParameterDomain.PARAMETERS_WRITE).transactionEligible());
        assertTrue(catalog.registration(McpParameterDomain.BINDINGS_WRITE).transactionEligible());
        assertTrue(catalog.registration(McpParameterDomain.PARAMETERS_UPDATE_DEFINITION)
                .transactionEligible());
        assertEquals(
                McpOperationEffect.UNDOABLE_WRITE,
                catalog.registration(McpParameterDomain.PARAMETERS_UPDATE_DEFINITION)
                        .effect());

        final Map<String, Object> output = domain.call(
                McpParameterDomain.PARAMETERS_UPDATE_DEFINITION,
                Map.of(
                        "expectedState", expectedState(),
                        "parameterId", "ParamOld",
                        "definition", definition("ParamNew", "New", "normal")));

        assertEquals(Boolean.TRUE, output.get("ok"), output.toString());
        assertEquals("ParamNew", output.get("parameterId"));
        assertEquals("ParamNew", object(output.get("parameter")).get("id"));
        assertTrue(model.values.containsKey("ParamNew"));
        assertFalse(model.values.containsKey("ParamOld"));
        assertEquals(List.of("ParamNew"), model.order);
        assertTrue(output.containsKey("postState"));
    }

    @Test
    void fullParameterProjectionUsesBulkCollectionsInsteadOfRepeatedIdLookups() {
        final FakeModel model = new FakeModel();
        for (int i = 0; i < 100; i++) model.add("Param" + i, "P" + i, i, 0, 100, ParameterType.NORMAL);
        final var resource = domain(model).read(McpParameterDomain.PARAMETERS_URI);
        assertEquals(100, list(resource.get("parameters")).size());
        assertEquals("Param99", object(list(resource.get("parameters")).get(99)).get("id"));
        assertEquals(0, model.findCalls, "a full read already has the parameter references");
        assertEquals(1, model.definitionAllCalls, "definitions are joined once per bulk read");
        final var page = domain(model).read(McpParameterDomain.PARAMETERS_URI + "?contains=p9&page=2&pageSize=5");
        assertEquals("Param94", object(list(page.get("parameters")).get(0)).get("id"));
        assertEquals(11L, object(page.get("pagination")).get("total"));
        assertEquals(3, object(page.get("pagination")).get("nextPage"));
        for (String invalid : List.of("?page=0", "?pageSize=65", "?contains=", "?page=1&page=2", "?unknown=q")) {
            org.junit.jupiter.api.Assertions.assertThrows(
                    McpResourceCatalog.ResourceFailure.class,
                    () -> domain(model).read(McpParameterDomain.PARAMETERS_URI + invalid));
        }
    }

    @Test
    void parameterResourceTemplatesReadDetailAndBindingsThroughCatalog() {
        final FakeModel model = new FakeModel();
        model.add("Param A+B", "Encoded", 2, 0, 10, ParameterType.NORMAL);
        final McpParameterDomain domain = domain(model);
        final McpResourceCatalog resources = domain.resourceCatalog();

        assertEquals(2, resources.templates().size());
        model.add("ParamEye", "\u773c+L", 1, 0, 10, ParameterType.NORMAL);
        final var matched = resources.read(McpParameterDomain.PARAMETERS_URI + "?contains=%E7%9C%BC%2Bl");
        final var filtered = Json.parseObject(
                matched.get(0).get("text").toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertEquals("ParamEye", object(list(filtered.get("parameters")).get(0)).get("id"));
        assertFalse(object(filtered.get("pagination")).containsKey("nextPage"));
        final List<Map<String, Object>> detail = resources.read("turboism://active/model/parameters/Param%20A%2BB");
        final Map<String, Object> content = object(detail.get(0));
        final Map<String, Object> payload = object(
                Json.parseObject(((String) content.get("text")).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertEquals("Param A+B", payload.get("id"));

        final List<Map<String, Object>> bindings =
                resources.read("turboism://active/model/parameters/Param%20A%2BB/bindings");
        assertEquals(
                0,
                list(object(Json.parseObject(((String) object(bindings.get(0)).get("text"))
                                        .getBytes(java.nio.charset.StandardCharsets.UTF_8)))
                                .get("bindings"))
                        .size());
    }

    @Test
    void parameterFailuresPreservePermissionUnavailableAndCancellationContracts() {
        final McpParameterDomain denied = domain(() -> {
            throw new CubismPermissionException("model read denied");
        });
        final Map<String, Object> deniedOutput = denied.call(
                McpParameterDomain.PARAMETERS_WRITE,
                Map.of(
                        "operation",
                        "set_value",
                        "expectedState",
                        expectedState(),
                        "parameterId",
                        "ParamA",
                        "value",
                        1));
        assertFalse((Boolean) deniedOutput.get("ok"));
        assertEquals("PERMISSION_DENIED", object(deniedOutput.get("error")).get("code"));

        final McpParameterDomain unavailable = domain(() -> {
            throw new UnsupportedOperationException("active model unavailable");
        });
        final Map<String, Object> unavailableOutput = unavailable.call(
                McpParameterDomain.BINDINGS_WRITE,
                Map.of(
                        "operation",
                        "unbind",
                        "expectedState",
                        expectedState(),
                        "parameterId",
                        "ParamA",
                        "target",
                        Map.of("type", "art_mesh", "id", "ArtMesh1")));
        assertFalse((Boolean) unavailableOutput.get("ok"));
        assertEquals("UNAVAILABLE", object(unavailableOutput.get("error")).get("code"));

        final FakeModel model = new FakeModel();
        model.add("ParamA", "A", 1, 0, 10, ParameterType.NORMAL);
        model.values.get("ParamA").setFailure = new java.util.concurrent.CancellationException();
        final McpParameterDomain cancelled = domain(model);
        try {
            cancelled.call(
                    McpParameterDomain.PARAMETERS_WRITE,
                    Map.of(
                            "operation",
                            "set_value",
                            "expectedState",
                            expectedState(),
                            "parameterId",
                            "ParamA",
                            "value",
                            2));
            throw new AssertionError("CancellationException expected");
        } catch (java.util.concurrent.CancellationException expected) {
            // Cancellation is handled by the protocol, not collapsed into a write failure.
        }
    }

    @Test
    void unbindDoesNotReportFailureWhenSuccessfulReadbackContainsNullBinding() {
        final FakeModel model = new FakeModel();
        model.add("ParamA", "A", 1, 0, 10, ParameterType.NORMAL);
        final McpParameterDomain domain = domain(model);
        final Map<String, Object> target = Map.of("type", "art_mesh", "id", "ArtMesh1");
        domain.call(
                McpParameterDomain.BINDINGS_WRITE,
                Map.of(
                        "operation",
                        "bind",
                        "expectedState",
                        expectedState(),
                        "parameterId",
                        "ParamA",
                        "target",
                        target,
                        "points",
                        List.of(Map.of("id", "point-1", "value", 2))));

        final Map<String, Object> output = domain.call(
                McpParameterDomain.BINDINGS_WRITE,
                Map.of(
                        "operation",
                        "unbind",
                        "expectedState",
                        expectedState(),
                        "parameterId",
                        "ParamA",
                        "target",
                        target));

        assertEquals(Boolean.TRUE, output.get("ok"));
        assertEquals(Boolean.FALSE, output.get("bound"));
        assertEquals(null, output.get("binding"));
        assertEquals(List.of(), model.values.get("ParamA").getParameterBindings());
    }

    @Test
    void bindsAndUnbindsGlueParameterTarget() {
        final FakeModel model = new FakeModel();
        model.add("ParamA", "A", 1, 0, 10, ParameterType.NORMAL);
        final McpParameterDomain domain = domain(model);
        final Map<String, Object> target = Map.of("type", "glue", "id", "GlueSeam1");

        final Map<String, Object> bound = domain.call(
                McpParameterDomain.BINDINGS_WRITE,
                Map.of(
                        "operation",
                        "bind",
                        "expectedState",
                        expectedState(),
                        "parameterId",
                        "ParamA",
                        "target",
                        target,
                        "points",
                        List.of(Map.of("id", "point-1", "value", 0), Map.of("id", "point-2", "value", 10))));
        assertEquals(Boolean.TRUE, bound.get("ok"), bound.toString());
        assertEquals(Boolean.TRUE, bound.get("bound"));
        assertEquals(1, model.values.get("ParamA").getParameterBindings().size());
        assertEquals(
                dev.turboism.sdk.cubism.model.ParameterBindingTargetType.GLUE,
                model.values
                        .get("ParamA")
                        .getParameterBindings()
                        .get(0)
                        .target()
                        .type());
        assertEquals(
                "GlueSeam1",
                model.values
                        .get("ParamA")
                        .getParameterBindings()
                        .get(0)
                        .target()
                        .id());

        final Map<String, Object> unbound = domain.call(
                McpParameterDomain.BINDINGS_WRITE,
                Map.of(
                        "operation",
                        "unbind",
                        "expectedState",
                        expectedState(),
                        "parameterId",
                        "ParamA",
                        "target",
                        target));
        assertEquals(Boolean.TRUE, unbound.get("ok"), unbound.toString());
        assertEquals(Boolean.FALSE, unbound.get("bound"));
        assertEquals(List.of(), model.values.get("ParamA").getParameterBindings());
    }

    @Test
    void glueTargetBindingsUsesDirectGlueLookupWithoutScanningParameters() {
        final FakeModel model = new FakeModel();
        for (int i = 0; i < 60; i++) {
            model.add("Param" + i, "P" + i, 0, -30, 30, ParameterType.NORMAL);
        }
        final ParameterBindingTarget glueTarget = ParameterBindingTarget.glue(new GlueId("GlueSeam1"));
        final ParameterBinding expectedBinding = new ParameterBinding(
                glueTarget,
                new ParameterId("Param0"),
                ParameterBindingFamily.KEYFORM_GRID,
                List.of(
                        new ParameterBindingPoint(new ParameterBindingPointId("pt-1"), -10f),
                        new ParameterBindingPoint(new ParameterBindingPointId("pt-2"), 10f)));
        model.values.get("Param0").bindings.put(glueTarget, expectedBinding);

        model.parameterBindingReadCalls = 0;
        model.glueBindingReadCalls.clear();

        final List<ParameterBinding> direct = McpParameterSupport.targetBindings(model, glueTarget);
        final List<ParameterBinding> fromGlue =
                model.glues().find(new GlueId("GlueSeam1")).getParameterBindings();

        assertEquals(fromGlue, direct);
        assertEquals(List.of(expectedBinding), direct);
        assertEquals(
                0,
                model.parameterBindingReadCalls,
                "GLUE targetBindings must not call Parameter.getParameterBindings()");
        assertEquals(2, model.glueBindingReadCalls.getOrDefault("GlueSeam1", 0));
    }

    @Test
    void repeatedUnbindIsAppliedAndExplicitlyNotRetryable() {
        final FakeModel model = new FakeModel();
        model.add("ParamA", "A", 1, 0, 10, ParameterType.NORMAL);
        final McpParameterDomain domain = domain(model);
        final Map<String, Object> target = Map.of("type", "art_mesh", "id", "ArtMesh1");
        domain.call(
                McpParameterDomain.BINDINGS_WRITE,
                Map.of(
                        "operation",
                        "bind",
                        "expectedState",
                        expectedState(),
                        "parameterId",
                        "ParamA",
                        "target",
                        target,
                        "points",
                        List.of(Map.of("value", 2))));

        for (int i = 0; i < 2; i++) {
            final Map<String, Object> output = domain.call(
                    McpParameterDomain.BINDINGS_WRITE,
                    Map.of(
                            "operation",
                            "unbind",
                            "expectedState",
                            expectedState(),
                            "parameterId",
                            "ParamA",
                            "target",
                            target));
            assertEquals(Boolean.TRUE, output.get("ok"));
            assertEquals("APPLIED", output.get("outcome"));
            assertEquals(Boolean.FALSE, output.get("retryable"));
            assertEquals(List.of(), output.get("canonicalPointIds"));
            assertEquals(Boolean.FALSE, output.get("bound"));
            assertEquals(null, output.get("binding"));
        }
        assertEquals(1, model.unbindCalls);
    }

    @Test
    void unbindReadbackFailureReportsAppliedWarningAndIsNotRetryable() {
        final FakeModel model = new FakeModel();
        model.add("ParamA", "A", 1, 0, 10, ParameterType.NORMAL);
        final McpParameterDomain domain = domain(model);
        final Map<String, Object> target = Map.of("type", "art_mesh", "id", "ArtMesh1");
        domain.call(
                McpParameterDomain.BINDINGS_WRITE,
                Map.of(
                        "operation",
                        "bind",
                        "expectedState",
                        expectedState(),
                        "parameterId",
                        "ParamA",
                        "target",
                        target,
                        "points",
                        List.of(Map.of("id", "point-1", "value", 2))));
        final ParameterBindingTarget artMesh1 = ParameterBindingTarget.artMesh(new ArtMeshId("ArtMesh1"));
        model.targetBindingReadFailures.put(artMesh1, new IllegalStateException("readback failed"));

        final Map<String, Object> output = domain.call(
                McpParameterDomain.BINDINGS_WRITE,
                Map.of(
                        "operation",
                        "unbind",
                        "expectedState",
                        expectedState(),
                        "parameterId",
                        "ParamA",
                        "target",
                        target));

        assertEquals(Boolean.TRUE, output.get("ok"));
        assertEquals("APPLIED_WITH_READBACK_WARNING", output.get("outcome"));
        assertEquals(Boolean.FALSE, output.get("retryable"));
        assertEquals(null, output.get("canonicalPointIds"));
        assertEquals("readback failed", object(output.get("readbackWarning")).get("message"));
        model.targetBindingReadFailures.remove(artMesh1);
        assertEquals(List.of(), model.values.get("ParamA").getParameterBindings());
    }

    @Test
    void transferAndTransferClampedReturnAppliedCanonicalReadbackAndAreNotRetryable() {
        for (String operationName : List.of("transfer", "transfer_clamped")) {
            final FakeModel model = new FakeModel();
            model.add("Source", "Source", 1, 0, 10, ParameterType.NORMAL);
            model.add("Target", "Target", 1, 0, 10, ParameterType.NORMAL);
            final McpParameterDomain domain = domain(model);
            final Map<String, Object> target = Map.of("type", "art_mesh", "id", "ArtMesh1");
            domain.call(
                    McpParameterDomain.BINDINGS_WRITE,
                    Map.of(
                            "operation",
                            "bind",
                            "expectedState",
                            expectedState(),
                            "parameterId",
                            "Source",
                            "target",
                            target,
                            "points",
                            List.of(Map.of("id", "client-point", "value", 2))));

            final Map<String, Object> output = domain.call(
                    McpParameterDomain.BINDINGS_WRITE,
                    Map.of(
                            "operation",
                            operationName,
                            "expectedState",
                            expectedState(),
                            "sourceParameterId",
                            "Source",
                            "targetParameterId",
                            "Target",
                            "targets",
                            List.of(target),
                            "invertAfterTransfer",
                            false));

            assertEquals(Boolean.TRUE, output.get("ok"));
            final String canonicalId = "canonical-" + operationName;
            assertEquals("APPLIED", output.get("outcome"));
            assertEquals(Boolean.FALSE, output.get("retryable"));
            assertEquals(List.of(canonicalId), output.get("canonicalPointIds"));
            final Map<String, Object> sourceReadback = object(output.get("source"));
            assertEquals(
                    Boolean.FALSE,
                    object(list(sourceReadback.get("bindings")).get(0)).get("bound"));
            final Map<String, Object> targetReadback = object(output.get("target"));
            final Map<String, Object> targetBindingResult =
                    object(list(targetReadback.get("bindings")).get(0));
            assertEquals(Boolean.TRUE, targetBindingResult.get("bound"));
            final Map<String, Object> targetBinding = object(targetBindingResult.get("binding"));
            assertEquals(
                    canonicalId,
                    object(list(targetBinding.get("points")).get(0)).get("id"));
        }
    }

    @Test
    void transferReadbackFailureReportsAppliedWarningWithoutInvitingRetry() {
        for (String operationName : List.of("transfer", "transfer_clamped")) {
            final FakeModel model = new FakeModel();
            model.add("Source", "Source", 1, 0, 10, ParameterType.NORMAL);
            model.add("Target", "Target", 1, 0, 10, ParameterType.NORMAL);
            final McpParameterDomain domain = domain(model);
            final Map<String, Object> target = Map.of("type", "art_mesh", "id", "ArtMesh1");
            domain.call(
                    McpParameterDomain.BINDINGS_WRITE,
                    Map.of(
                            "operation",
                            "bind",
                            "expectedState",
                            expectedState(),
                            "parameterId",
                            "Source",
                            "target",
                            target,
                            "points",
                            List.of(Map.of("id", "client-point", "value", 2))));
            final ParameterBindingTarget artMesh1 = ParameterBindingTarget.artMesh(new ArtMeshId("ArtMesh1"));
            model.targetBindingReadFailures.put(
                    artMesh1, new IllegalStateException(operationName + " readback failed"));

            final Map<String, Object> output = domain.call(
                    McpParameterDomain.BINDINGS_WRITE,
                    Map.of(
                            "operation",
                            operationName,
                            "expectedState",
                            expectedState(),
                            "sourceParameterId",
                            "Source",
                            "targetParameterId",
                            "Target",
                            "targets",
                            List.of(target)));

            assertEquals(Boolean.TRUE, output.get("ok"));
            assertEquals("APPLIED_WITH_READBACK_WARNING", output.get("outcome"));
            assertEquals(Boolean.FALSE, output.get("retryable"));
            assertEquals(null, output.get("canonicalPointIds"));
            assertEquals(
                    operationName + " readback failed",
                    object(output.get("readbackWarning")).get("message"));
            model.targetBindingReadFailures.remove(artMesh1);
            assertEquals(List.of(), model.values.get("Source").getParameterBindings());
            assertEquals(
                    "canonical-" + operationName,
                    model.values
                            .get("Target")
                            .getParameterBindings()
                            .get(0)
                            .points()
                            .get(0)
                            .id()
                            .value());
        }
    }

    @Test
    void submittedBindingWritesThatThrowReportUnknownOutcomeAndAreNotRetryable() {
        final Map<String, Object> target = Map.of("type", "art_mesh", "id", "ArtMesh1");

        final FakeModel unbindModel = new FakeModel();
        unbindModel.add("ParamA", "A", 1, 0, 10, ParameterType.NORMAL);
        final McpParameterDomain unbindDomain = domain(unbindModel);
        unbindDomain.call(
                McpParameterDomain.BINDINGS_WRITE,
                Map.of(
                        "operation",
                        "bind",
                        "expectedState",
                        expectedState(),
                        "parameterId",
                        "ParamA",
                        "target",
                        target,
                        "points",
                        List.of(Map.of("id", "point-1", "value", 2))));
        unbindModel.unbindFailureAfterWrite = new IllegalStateException("unbind completion unknown");
        assertOutcomeUnknown(
                unbindDomain.call(
                        McpParameterDomain.BINDINGS_WRITE,
                        Map.of(
                                "operation",
                                "unbind",
                                "expectedState",
                                expectedState(),
                                "parameterId",
                                "ParamA",
                                "target",
                                target)),
                "unbind completion unknown");
        unbindModel.unbindFailureAfterWrite = null;
        assertEquals(List.of(), unbindModel.values.get("ParamA").getParameterBindings());

        for (String operationName : List.of("transfer", "transfer_clamped")) {
            final FakeModel model = new FakeModel();
            model.add("Source", "Source", 1, 0, 10, ParameterType.NORMAL);
            model.add("Target", "Target", 1, 0, 10, ParameterType.NORMAL);
            final McpParameterDomain domain = domain(model);
            domain.call(
                    McpParameterDomain.BINDINGS_WRITE,
                    Map.of(
                            "operation",
                            "bind",
                            "expectedState",
                            expectedState(),
                            "parameterId",
                            "Source",
                            "target",
                            target,
                            "points",
                            List.of(Map.of("id", "point-1", "value", 2))));
            model.batchFailureAfterWrite = new IllegalStateException(operationName + " completion unknown");

            assertOutcomeUnknown(
                    domain.call(
                            McpParameterDomain.BINDINGS_WRITE,
                            Map.of(
                                    "operation",
                                    operationName,
                                    "expectedState",
                                    expectedState(),
                                    "sourceParameterId",
                                    "Source",
                                    "targetParameterId",
                                    "Target",
                                    "targets",
                                    List.of(target))),
                    operationName + " completion unknown");

            model.batchFailureAfterWrite = null;
            assertEquals(List.of(), model.values.get("Source").getParameterBindings());
            assertEquals(1, model.values.get("Target").getParameterBindings().size());
        }
    }

    @Test
    void parameterCopyReturnsGeneratedIdAndRetrySafeOutcomeThroughToolCatalog() {
        final FakeModel model = new FakeModel();
        model.add("ParamA", "A", 1, 0, 10, ParameterType.NORMAL);
        final Map<String, Object> envelope = domain(model)
                .toolCatalog()
                .call(
                        McpParameterDomain.PARAMETERS_WRITE,
                        Map.of(
                                "operation", "copy",
                                "expectedState", expectedState(),
                                "parameterId", "ParamA"));

        assertEquals(Boolean.FALSE, envelope.get("isError"));
        final Map<String, Object> output = object(envelope.get("structuredContent"));
        assertEquals("ParamACopy", output.get("parameterId"));
        assertEquals("ParamACopy", object(output.get("parameter")).get("id"));
        assertEquals("APPLIED", output.get("outcome"));
        assertEquals(Boolean.FALSE, output.get("retryable"));
    }

    @Test
    void writeSchemasUseStrictOperationUnionsWithRuntimeRequiredFields() {
        final McpParameterDomain domain = domain(new FakeModel());
        final Map<String, Object> parameterSchema = inputSchema(domain, McpParameterDomain.PARAMETERS_WRITE);
        final List<Object> parameterAlternatives = list(parameterSchema.get("oneOf"));
        assertEquals(20, parameterAlternatives.size());
        assertStrictAlternatives(parameterAlternatives);
        final Map<String, Object> copy = alternative(parameterAlternatives, "copy");
        assertEquals(List.of("operation", "expectedState", "parameterId"), copy.get("required"));
        assertEquals(
                java.util.Set.of("operation", "expectedState", "parameterId"),
                object(copy.get("properties")).keySet());
        final Map<String, Object> setGroupLabelColor = alternative(parameterAlternatives, "set_group_label_color");
        assertEquals(List.of("operation", "expectedState", "groupId"), setGroupLabelColor.get("required"));
        assertEquals(
                java.util.Set.of("operation", "expectedState", "groupId", "labelColor", "labelTextColor"),
                object(setGroupLabelColor.get("properties")).keySet());
        final Map<String, Object> setParamLabelText =
                alternative(parameterAlternatives, "set_parameter_label_text_color");
        assertEquals(
                List.of("operation", "expectedState", "parameterId", "labelTextColor"),
                setParamLabelText.get("required"));
        final Map<String, Object> remove = alternative(parameterAlternatives, "remove");
        assertTrue(object(remove.get("properties")).containsKey("confirmDelete"));

        final Map<String, Object> updateDefSchema =
                inputSchema(domain, McpParameterDomain.PARAMETERS_UPDATE_DEFINITION);
        assertEquals(Boolean.FALSE, updateDefSchema.get("additionalProperties"));
        assertEquals(List.of("expectedState", "parameterId", "definition"), updateDefSchema.get("required"));

        final Map<String, Object> bindingSchema = inputSchema(domain, McpParameterDomain.BINDINGS_WRITE);
        final List<Object> bindingAlternatives = list(bindingSchema.get("oneOf"));
        assertEquals(9, bindingAlternatives.size());
        assertStrictAlternatives(bindingAlternatives);
        final Map<String, Object> bind = alternative(bindingAlternatives, "bind");
        assertEquals(List.of("operation", "expectedState", "parameterId", "target", "points"), bind.get("required"));
        final Map<String, Object> points = object(object(bind.get("properties")).get("points"));
        assertEquals(1, points.get("minItems"));
        final Map<String, Object> point = object(points.get("items"));
        assertEquals(List.of("value"), point.get("required"));
        assertEquals(
                Boolean.TRUE, object(object(point.get("properties")).get("id")).get("deprecated"));
        for (String operation : List.of("transfer", "transfer_clamped", "transfer_morph_clamped")) {
            final Map<String, Object> transfer = alternative(bindingAlternatives, operation);
            assertEquals(
                    1, object(object(transfer.get("properties")).get("targets")).get("minItems"));
        }
    }

    @Test
    void bindAcceptsValueOnlyPointsAndReturnsCanonicalIdsThroughToolCatalog() {
        final FakeModel model = new FakeModel();
        model.add("ParamA", "A", 1, 0, 10, ParameterType.NORMAL);
        final McpParameterDomain domain = domain(model);

        final Map<String, Object> envelope = domain.toolCatalog()
                .call(
                        McpParameterDomain.BINDINGS_WRITE,
                        Map.of(
                                "operation",
                                "bind",
                                "expectedState",
                                expectedState(),
                                "parameterId",
                                "ParamA",
                                "target",
                                Map.of("type", "art_mesh", "id", "ArtMesh1"),
                                "points",
                                List.of(Map.of("value", 2))));

        assertEquals(Boolean.FALSE, envelope.get("isError"));
        final Map<String, Object> output = object(envelope.get("structuredContent"));
        assertEquals("APPLIED", output.get("outcome"));
        assertEquals(Boolean.FALSE, output.get("retryable"));
        assertEquals(List.of("canonical-bind"), output.get("canonicalPointIds"));
        final Map<String, Object> binding = object(output.get("binding"));
        assertEquals(
                "canonical-bind", object(list(binding.get("points")).get(0)).get("id"));
    }

    @Test
    void bindingOperationsRereadActualStateAndRejectBlendCrud() {
        final FakeModel model = new FakeModel();
        model.add("ParamA", "A", 1, 0, 10, ParameterType.NORMAL);
        model.add("Morph", "Morph", 1, 0, 10, ParameterType.BLEND_SHAPE);
        final McpParameterDomain domain = domain(model);
        final Map<String, Object> target = Map.of("type", "art_mesh", "id", "ArtMesh1");

        final Map<String, Object> bound = domain.call(
                McpParameterDomain.BINDINGS_WRITE,
                Map.of(
                        "operation",
                        "bind",
                        "expectedState",
                        expectedState(),
                        "parameterId",
                        "ParamA",
                        "target",
                        target,
                        "points",
                        List.of(Map.of("id", "point-1", "value", 2))));
        assertTrue((Boolean) bound.get("ok"));
        final Map<String, Object> binding = object(bound.get("binding"));
        assertEquals("ArtMesh1", object(binding.get("target")).get("id"));

        final Map<String, Object> rejected = domain.call(
                McpParameterDomain.BINDINGS_WRITE,
                Map.of(
                        "operation",
                        "create_point",
                        "expectedState",
                        expectedState(),
                        "parameterId",
                        "Morph",
                        "target",
                        target,
                        "point",
                        Map.of("id", "point-2", "value", 3)));
        assertFalse((Boolean) rejected.get("ok"));
        assertEquals("INVALID_ARGUMENT", object(rejected.get("error")).get("code"));
        assertEquals(1, model.bindCalls);
    }

    @Test
    void createsParametersInGroupsAndRejectsStaleExpectedStateAndMissingConfirmDelete() {
        final FakeModel model = new FakeModel();
        final McpParameterDomain domain = domain(model);

        final Map<String, Object> group = domain.call(
                McpParameterDomain.PARAMETERS_WRITE,
                Map.of(
                        "operation", "create_group",
                        "expectedState", expectedState(),
                        "name", "Head",
                        "labelColor", "#697CE4"));
        assertEquals(Boolean.TRUE, group.get("ok"), group.toString());
        final String groupId = (String) group.get("groupId");
        assertEquals("Group1", groupId);

        final Map<String, Object> created = domain.call(
                McpParameterDomain.PARAMETERS_WRITE,
                Map.of(
                        "operation",
                        "create",
                        "expectedState",
                        expectedState(),
                        "definition",
                        definition("ParamPendant", "Pendant", "normal"),
                        "groupId",
                        groupId));
        assertEquals(Boolean.TRUE, created.get("ok"), created.toString());
        assertEquals(List.of("Group1"), model.creationGroups);

        // Stale expectedState must be rejected before any write.
        final Map<String, Object> stale = domain.call(
                McpParameterDomain.PARAMETERS_WRITE,
                Map.of(
                        "operation",
                        "set_value",
                        "expectedState",
                        Map.of(
                                "documentId",
                                "doc-1",
                                "modelId",
                                "model-1",
                                "historyGeneration",
                                1,
                                "historyRevision",
                                99),
                        "parameterId",
                        "ParamPendant",
                        "value",
                        5));
        assertEquals(Boolean.FALSE, stale.get("ok"));
        assertEquals("STALE_STATE", object(stale.get("error")).get("code"));
        assertEquals(0f, model.values.get("ParamPendant").value);

        // Destructive remove without confirmDelete=true must fail closed.
        final Map<String, Object> unconfirmed = domain.call(
                McpParameterDomain.PARAMETERS_WRITE,
                Map.of(
                        "operation", "remove",
                        "expectedState", expectedState(),
                        "parameterId", "ParamPendant"));
        assertEquals(Boolean.FALSE, unconfirmed.get("ok"));
        assertTrue(model.values.containsKey("ParamPendant"));

        final Map<String, Object> confirmed = domain.call(
                McpParameterDomain.PARAMETERS_WRITE,
                Map.of(
                        "operation",
                        "remove",
                        "expectedState",
                        expectedState(),
                        "parameterId",
                        "ParamPendant",
                        "confirmDelete",
                        true));
        assertEquals(Boolean.TRUE, confirmed.get("ok"));
        assertFalse(model.values.containsKey("ParamPendant"));
    }

    @Test
    void setResetAndDefinitionWritesKeepAppliedIdentityOnDetailReadbackFailure() {
        for (String operation : List.of("set_value", "reset_default", "update_definition")) {
            final FakeModel model = new FakeModel();
            model.add("ParamA", "A", 1, 0, 10, ParameterType.NORMAL);
            model.definitionFindFailure = new IllegalStateException("detail readback failed");
            final Map<String, Object> values = new LinkedHashMap<>();
            values.put("expectedState", expectedState());
            values.put("parameterId", "ParamA");
            final String toolName;
            if ("update_definition".equals(operation)) {
                toolName = McpParameterDomain.PARAMETERS_UPDATE_DEFINITION;
                values.put("definition", definition("ParamNew", "New", "normal"));
            } else {
                toolName = McpParameterDomain.PARAMETERS_WRITE;
                values.put("operation", operation);
                if ("set_value".equals(operation)) values.put("value", 6);
            }
            final Map<String, Object> envelope = domain(model).toolCatalog().call(toolName, values);
            final Map<String, Object> output = object(envelope.get("structuredContent"));
            assertEquals(Boolean.FALSE, envelope.get("isError"), operation);
            assertEquals(Boolean.TRUE, output.get("ok"), operation);
            assertEquals("APPLIED_WITH_READBACK_WARNING", output.get("outcome"), operation);
            assertEquals(Boolean.FALSE, output.get("retryable"), operation);
            final String actualId = "update_definition".equals(operation) ? "ParamNew" : "ParamA";
            assertEquals(actualId, output.get("parameterId"), operation);
            assertTrue(model.values.containsKey(actualId));
            if ("set_value".equals(operation)) assertEquals(6f, model.values.get(actualId).value);
            if ("reset_default".equals(operation)) assertEquals(0f, model.values.get(actualId).value);
        }
    }

    @Test
    void ambiguousInversionCannotSubmitEvenForAnExistingParameter() {
        for (String id : List.of("ParamA", "DOES_NOT_EXIST")) {
            final FakeModel model = new FakeModel();
            model.add("ParamA", "A", 1, 0, 10, ParameterType.NORMAL);
            final Map<String, Object> output = domain(model)
                    .call(
                            McpParameterDomain.BINDINGS_WRITE,
                            Map.of(
                                    "operation",
                                    "invert",
                                    "expectedState",
                                    expectedState(),
                                    "parameterId",
                                    id,
                                    "targets",
                                    List.of(Map.of("type", "art_mesh", "id", "ArtMesh1"))));
            assertEquals(Boolean.FALSE, output.get("ok"));
            assertEquals(0, model.invertCalls);
        }
    }

    @Test
    void explicitAllBindingInversionReturnsEveryAffectedNormalParameter() {
        final FakeModel model = new FakeModel();
        model.add("ParamA", "A", 1, 0, 10, ParameterType.NORMAL);
        model.add("ParamB", "B", 1, 0, 10, ParameterType.NORMAL);
        final ParameterBindingTarget target =
                ParameterBindingTarget.artMesh(new dev.turboism.sdk.cubism.id.ArtMeshId("ArtMesh1"));
        for (String id : List.of("ParamA", "ParamB")) {
            model.parameterBindings(new ParameterId(id))
                    .bind(target, List.of(new ParameterBindingPoint(new ParameterBindingPointId("point"), 2)));
        }
        final Map<String, Object> envelope = domain(model)
                .toolCatalog()
                .call(
                        McpParameterDomain.BINDINGS_WRITE,
                        Map.of(
                                "operation",
                                "invert_all_bindings",
                                "expectedState",
                                expectedState(),
                                "scope",
                                "all_target_bindings",
                                "targets",
                                List.of(Map.of("type", "art_mesh", "id", "ArtMesh1"))));
        final Map<String, Object> output = object(envelope.get("structuredContent"));
        assertEquals(Boolean.TRUE, output.get("ok"));
        assertEquals(1, model.invertCalls);
        assertEquals("all_target_bindings", output.get("scope"));
        assertEquals(
                List.of("ParamA", "ParamB"),
                list(output.get("affectedBindings")).stream()
                        .map(McpParameterDomainTest::object)
                        .map(binding -> binding.get("parameterId"))
                        .toList());
    }

    @Test
    void bindingWriteReadbacksUseTargetScopedReadsWithoutParameterWideScans() {
        final FakeModel model = new FakeModel();
        final int parameterCount = 20;
        for (int i = 0; i < parameterCount; i++) {
            model.add("Param" + i, "Param " + i, 0, -10, 10, ParameterType.NORMAL);
        }
        model.add("MorphSource", "Morph Source", 0, 0, 1, ParameterType.BLEND_SHAPE);
        model.add("MorphTarget", "Morph Target", 0, 0, 1, ParameterType.BLEND_SHAPE);

        final McpParameterDomain domain = domain(model);
        final List<Map<String, Object>> targets = List.of(
                Map.of("type", "art_mesh", "id", "ArtMesh1"),
                Map.of("type", "art_mesh", "id", "ArtMesh2"),
                Map.of("type", "art_mesh", "id", "ArtMesh3"),
                Map.of("type", "warp_deformer", "id", "Warp1"),
                Map.of("type", "rotation_deformer", "id", "Rot1"));
        final int uniqueTargetCount = targets.size();

        // 1. bind: 0 parameter-wide scans, 1 target-scoped read
        model.resetBindingReadCounters();
        final Map<String, Object> bindOut = domain.call(
                McpParameterDomain.BINDINGS_WRITE,
                Map.of(
                        "operation",
                        "bind",
                        "expectedState",
                        expectedState(),
                        "parameterId",
                        "Param0",
                        "target",
                        targets.get(0),
                        "points",
                        List.of(Map.of("value", 2))));
        assertEquals(Boolean.TRUE, bindOut.get("ok"));
        assertEquals(0, model.parameterBindingReadCalls, "bind should not call Parameter.getParameterBindings()");
        assertEquals(1, model.totalTargetBindingReadCalls(), "bind should read the target once");

        // Bind remaining targets to Param0 and Param1 for transfer & invert_all_bindings
        for (int i = 1; i < uniqueTargetCount; i++) {
            domain.call(
                    McpParameterDomain.BINDINGS_WRITE,
                    Map.of(
                            "operation",
                            "bind",
                            "expectedState",
                            expectedState(),
                            "parameterId",
                            "Param0",
                            "target",
                            targets.get(i),
                            "points",
                            List.of(Map.of("value", 2))));
        }
        for (Map<String, Object> target : targets) {
            domain.call(
                    McpParameterDomain.BINDINGS_WRITE,
                    Map.of(
                            "operation",
                            "bind",
                            "expectedState",
                            expectedState(),
                            "parameterId",
                            "Param1",
                            "target",
                            target,
                            "points",
                            List.of(Map.of("value", 3))));
        }

        // 2. transfer: 0 parameter-wide scans, T unique target reads
        model.resetBindingReadCounters();
        final Map<String, Object> transferOut = domain.call(
                McpParameterDomain.BINDINGS_WRITE,
                Map.of(
                        "operation",
                        "transfer",
                        "expectedState",
                        expectedState(),
                        "sourceParameterId",
                        "Param0",
                        "targetParameterId",
                        "Param2",
                        "targets",
                        targets,
                        "invertAfterTransfer",
                        false));
        assertEquals(Boolean.TRUE, transferOut.get("ok"), transferOut.toString());
        assertEquals(0, model.parameterBindingReadCalls, "transfer should not call Parameter.getParameterBindings()");
        assertEquals(
                uniqueTargetCount, model.totalTargetBindingReadCalls(), "transfer should read each unique target once");
        assertEquals(
                uniqueTargetCount,
                list(object(transferOut.get("source")).get("bindings")).size(),
                "transfer source readback should preserve request-order target count");
        assertEquals(
                uniqueTargetCount,
                list(object(transferOut.get("target")).get("bindings")).size(),
                "transfer target readback should preserve request-order target count");

        // 3. transfer_clamped: 0 parameter-wide scans, T unique target reads
        model.resetBindingReadCounters();
        final Map<String, Object> transferClampedOut = domain.call(
                McpParameterDomain.BINDINGS_WRITE,
                Map.of(
                        "operation",
                        "transfer_clamped",
                        "expectedState",
                        expectedState(),
                        "sourceParameterId",
                        "Param2",
                        "targetParameterId",
                        "Param3",
                        "targets",
                        targets,
                        "invertAfterTransfer",
                        false));
        assertEquals(Boolean.TRUE, transferClampedOut.get("ok"));
        assertEquals(
                0,
                model.parameterBindingReadCalls,
                "transfer_clamped should not call Parameter.getParameterBindings()");
        assertEquals(
                uniqueTargetCount,
                model.totalTargetBindingReadCalls(),
                "transfer_clamped should read each unique target once");

        // 4. transfer_morph_clamped: 0 parameter-wide scans, T unique target reads, preserves BLEND_SHAPE family
        for (int i = 0; i < uniqueTargetCount; i++) {
            final ParameterBindingTarget bt =
                    switch (i) {
                        case 0 -> ParameterBindingTarget.artMesh(new ArtMeshId("ArtMesh1"));
                        case 1 -> ParameterBindingTarget.artMesh(new ArtMeshId("ArtMesh2"));
                        case 2 -> ParameterBindingTarget.artMesh(new ArtMeshId("ArtMesh3"));
                        case 3 -> ParameterBindingTarget.warpDeformer(new DeformerId("Warp1"));
                        default -> ParameterBindingTarget.rotationDeformer(new DeformerId("Rot1"));
                    };
            model.values
                    .get("MorphSource")
                    .bindings
                    .put(
                            bt,
                            new ParameterBinding(
                                    bt,
                                    new ParameterId("MorphSource"),
                                    ParameterBindingFamily.BLEND_SHAPE,
                                    List.of(new ParameterBindingPoint(new ParameterBindingPointId("morph-pt"), 1f))));
        }
        model.resetBindingReadCounters();
        final Map<String, Object> transferMorphOut = domain.call(
                McpParameterDomain.BINDINGS_WRITE,
                Map.of(
                        "operation",
                        "transfer_morph_clamped",
                        "expectedState",
                        expectedState(),
                        "sourceParameterId",
                        "MorphSource",
                        "targetParameterId",
                        "MorphTarget",
                        "targets",
                        targets,
                        "invertAfterTransfer",
                        false));
        assertEquals(Boolean.TRUE, transferMorphOut.get("ok"));
        assertEquals(
                0,
                model.parameterBindingReadCalls,
                "transfer_morph_clamped should not call Parameter.getParameterBindings()");
        assertEquals(
                uniqueTargetCount,
                model.totalTargetBindingReadCalls(),
                "transfer_morph_clamped should read each unique target once");
        final Map<String, Object> firstMorphTarget = object(
                list(object(transferMorphOut.get("target")).get("bindings")).get(0));
        assertEquals(Boolean.TRUE, firstMorphTarget.get("bound"));
        assertEquals("blend_shape", object(firstMorphTarget.get("binding")).get("family"));

        // 5. invert_all_bindings (with duplicate target & reversed target binding order):
        //    0 parameter-wide scans, 2 * T unique target reads, preserves parameter order and excludes blend shapes
        final List<Map<String, Object>> targetsWithDuplicate = new ArrayList<>(targets);
        targetsWithDuplicate.add(targets.get(0));
        model.reverseTargetBindingOrder = true;
        model.resetBindingReadCounters();
        final Map<String, Object> invertOut = domain.call(
                McpParameterDomain.BINDINGS_WRITE,
                Map.of(
                        "operation",
                        "invert_all_bindings",
                        "expectedState",
                        expectedState(),
                        "scope",
                        "all_target_bindings",
                        "targets",
                        targetsWithDuplicate));
        assertEquals(Boolean.TRUE, invertOut.get("ok"));
        assertEquals(
                0,
                model.parameterBindingReadCalls,
                "invert_all_bindings should not call Parameter.getParameterBindings()");
        assertEquals(
                2 * uniqueTargetCount,
                model.totalTargetBindingReadCalls(),
                "invert_all_bindings should read each unique target once before and once after inversion");
        assertEquals(List.of("Param1", "Param3"), invertOut.get("affectedParameterIds"));
        final List<Object> affectedBindings = list(invertOut.get("affectedBindings"));
        assertEquals(2 * uniqueTargetCount, affectedBindings.size());
        assertEquals(
                List.of("Param1", "Param3"),
                affectedBindings.stream()
                        .map(McpParameterDomainTest::object)
                        .map(binding -> binding.get("parameterId"))
                        .distinct()
                        .toList());
    }

    @Test
    void targetScopedReadbackEnforcesDeformerKindParity() {
        final FakeModel model = new FakeModel();
        model.add("ParamA", "A", 0, -10, 10, ParameterType.NORMAL);
        final ParameterBindingTarget warpTarget = ParameterBindingTarget.warpDeformer(new DeformerId("Deformer1"));
        model.parameterBindings(new ParameterId("ParamA"))
                .bind(warpTarget, List.of(new ParameterBindingPoint(new ParameterBindingPointId("p1"), 1f)));

        final McpParameterDomain domain = domain(model);
        final Map<String, Object> output = domain.call(
                McpParameterDomain.BINDINGS_WRITE,
                Map.of(
                        "operation",
                        "unbind",
                        "expectedState",
                        expectedState(),
                        "parameterId",
                        "ParamA",
                        "target",
                        Map.of("type", "rotation_deformer", "id", "Deformer1")));

        assertEquals(Boolean.TRUE, output.get("ok"));
        assertEquals(Boolean.FALSE, output.get("bound"));
        assertEquals(null, output.get("binding"));
        assertEquals(0, model.parameterBindingReadCalls);
    }

    private static void assertOutcomeUnknown(final Map<String, Object> output, final String message) {
        assertEquals(Boolean.FALSE, output.get("ok"));
        assertEquals("OUTCOME_UNKNOWN", output.get("outcome"));
        assertEquals(Boolean.FALSE, output.get("retryable"));
        final Map<String, Object> error = object(output.get("error"));
        assertEquals("OUTCOME_UNKNOWN", error.get("code"));
        assertEquals(message, error.get("message"));
    }

    private static Map<String, Object> expectedState() {
        return Map.of("documentId", "doc-1", "modelId", "model-1", "historyGeneration", 1, "historyRevision", 0);
    }

    private static Map<String, Object> inputSchema(final McpParameterDomain domain, final String toolName) {
        return object(domain.tools().stream()
                .filter(value -> toolName.equals(value.get("name")))
                .findFirst()
                .orElseThrow()
                .get("inputSchema"));
    }

    private static List<Object> operationAlternatives(final Map<String, Object> applySchema) {
        final Map<String, Object> operations =
                object(object(applySchema.get("properties")).get("operations"));
        assertEquals(1, operations.get("minItems"));
        return list(object(operations.get("items")).get("oneOf"));
    }

    private static void assertStrictAlternatives(final List<Object> alternatives) {
        for (Object value : alternatives) {
            final Map<String, Object> alternative = object(value);
            assertEquals(Boolean.FALSE, alternative.get("additionalProperties"));
            final Map<String, Object> operation =
                    object(object(alternative.get("properties")).get("operation"));
            assertEquals(1, list(operation.get("enum")).size());
            assertTrue(list(alternative.get("required")).contains("operation"));
        }
    }

    private static Map<String, Object> alternative(final List<Object> alternatives, final String operation) {
        return alternatives.stream()
                .map(McpParameterDomainTest::object)
                .filter(value -> list(object(object(value.get("properties")).get("operation"))
                                .get("enum"))
                        .contains(operation))
                .findFirst()
                .orElseThrow();
    }

    private static McpParameterDomain domain(final FakeModel model) {
        return domain(() -> model);
    }

    private static McpParameterDomain domain(final Supplier<CubismModel> model) {
        return new McpParameterDomain(new FakeFacade(model), new McpExecutionBridge(FakeDirectUiScheduler.direct()));
    }

    private static Map<String, Object> definition(final String id, final String name, final String type) {
        return Map.of(
                "id",
                id,
                "name",
                name,
                "minimumValue",
                0,
                "defaultValue",
                0,
                "maximumValue",
                10,
                "type",
                type,
                "repeat",
                false);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> object(final Object value) {
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> list(final Object value) {
        return (List<Object>) value;
    }

    private static final class FakeFacade implements CubismFacade {
        private final Supplier<CubismModel> model;

        private FakeFacade(final Supplier<CubismModel> model) {
            this.model = model;
        }

        @Override
        public CubismRuntimeSnapshot runtime() {
            return null;
        }

        @Override
        public Optional<ProjectSnapshot> activeProject() {
            return Optional.empty();
        }

        @Override
        public Optional<DocumentSnapshot> activeDocument() {
            final ModelSnapshot snapshot =
                    new ModelSnapshot("model-1", "Model 1", List.of(), List.of(), List.of(), List.of());
            return Optional.of(new DocumentSnapshot(
                    "doc-1",
                    "Doc 1",
                    "model.cmo3",
                    Optional.empty(),
                    Optional.of(snapshot),
                    dev.turboism.sdk.cubism.DocumentKind.MODEL,
                    Optional.empty(),
                    Optional.empty()));
        }

        @Override
        public Optional<ModelSnapshot> activeModel() {
            return Optional.of(new ModelSnapshot("model-1", "Model 1", List.of(), List.of(), List.of(), List.of()));
        }

        @Override
        public dev.turboism.sdk.cubism.history.CubismHistory history() {
            final dev.turboism.sdk.cubism.history.HistorySnapshot snapshot =
                    new dev.turboism.sdk.cubism.history.HistorySnapshot(
                            dev.turboism.sdk.cubism.history.HistorySnapshot.Availability.AVAILABLE,
                            1L,
                            0L,
                            0,
                            List.of(),
                            false,
                            false);
            return (dev.turboism.sdk.cubism.history.CubismHistory) java.lang.reflect.Proxy.newProxyInstance(
                    dev.turboism.sdk.cubism.history.CubismHistory.class.getClassLoader(),
                    new Class<?>[] {dev.turboism.sdk.cubism.history.CubismHistory.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "snapshot" -> snapshot;
                        case "toString" -> "FakeHistory";
                        case "hashCode" -> System.identityHashCode(proxy);
                        case "equals" -> proxy == args[0];
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }

        @Override
        public boolean isHostPresent() {
            return true;
        }

        @Override
        public CubismModelAccess model() {
            return model::get;
        }
    }

    private static final class FakeModel implements CubismModel {
        private final LinkedHashMap<String, FakeParameter> values = new LinkedHashMap<>();
        private final LinkedHashMap<String, FakeParameterGroup> groups = new LinkedHashMap<>();
        private final List<String> order = new ArrayList<>();
        private int findCalls;
        private int definitionAllCalls;
        private int createManyCalls;
        private int removeManyCalls;
        private int bindCalls;
        private int unbindCalls;
        private int invertCalls;
        private int parameterBindingReadCalls;
        private final Map<String, Integer> drawableBindingReadCalls = new LinkedHashMap<>();
        private final Map<String, Integer> deformerBindingReadCalls = new LinkedHashMap<>();
        private final Map<ParameterBindingTarget, RuntimeException> targetBindingReadFailures = new LinkedHashMap<>();
        private boolean reverseTargetBindingOrder;
        private RuntimeException parameterListReadFailure;
        private RuntimeException definitionFindFailure;
        private RuntimeException unbindFailureAfterWrite;
        private RuntimeException batchFailureAfterWrite;

        void resetBindingReadCounters() {
            parameterBindingReadCalls = 0;
            drawableBindingReadCalls.clear();
            deformerBindingReadCalls.clear();
        }

        int totalTargetBindingReadCalls() {
            int total = 0;
            for (int count : drawableBindingReadCalls.values()) total += count;
            for (int count : deformerBindingReadCalls.values()) total += count;
            return total;
        }

        void add(
                final String id,
                final String name,
                final float value,
                final float min,
                final float max,
                final ParameterType type) {
            values.put(
                    id,
                    new FakeParameter(
                            this, new ParameterDefinition(new ParameterId(id), name, min, 0, max, type, false), value));
            order.add(id);
        }

        @Override
        public ModelId id() {
            return new ModelId("model");
        }

        private final List<String> creationGroups = new ArrayList<>();

        @Override
        public Parameters parameters() {
            return new Parameters() {
                @Override
                public List<Parameter> all() {
                    if (parameterListReadFailure != null) throw parameterListReadFailure;
                    return order.stream()
                            .map(values::get)
                            .map(value -> (Parameter) value)
                            .toList();
                }

                @Override
                public Parameter find(final ParameterId id) {
                    findCalls++;
                    final FakeParameter result = values.get(id.value());
                    if (result == null) throw new NoSuchElementException(id.value());
                    return result;
                }

                @Override
                public Parameter create(final ParameterDefinition definition) {
                    return createOne(definition);
                }

                @Override
                public Parameter create(final ParameterDefinition definition, final Optional<ParameterGroupId> group) {
                    creationGroups.add(group.orElseThrow().value());
                    return createOne(definition);
                }

                @Override
                public List<Parameter> createMany(final List<ParameterDefinition> definitions) {
                    createManyCalls++;
                    definitions.forEach(FakeModel.this::createOne);
                    return definitions.stream()
                            .map(definition -> find(definition.id()))
                            .toList();
                }

                @Override
                public Parameter copy(final ParameterId id) {
                    final FakeParameter source = (FakeParameter) find(id);
                    final String copyId = id.value() + "Copy";
                    return createOne(new ParameterDefinition(
                            new ParameterId(copyId),
                            source.definition.name(),
                            source.definition.minimumValue(),
                            source.definition.defaultValue(),
                            source.definition.maximumValue(),
                            source.definition.type(),
                            source.definition.repeat()));
                }

                @Override
                public void remove(final ParameterId id) {
                    values.remove(id.value());
                    order.remove(id.value());
                }

                @Override
                public void removeMany(final List<ParameterId> ids) {
                    removeManyCalls++;
                    ids.forEach(this::remove);
                }
            };
        }

        private FakeParameter createOne(final ParameterDefinition definition) {
            if (values.containsKey(definition.id().value())) throw new IllegalArgumentException("duplicate");
            final FakeParameter created = new FakeParameter(this, definition, definition.defaultValue());
            values.put(definition.id().value(), created);
            order.add(definition.id().value());
            return created;
        }

        @Override
        public ParameterDefinitions parameterDefinitions() {
            return new ParameterDefinitions() {
                @Override
                public List<ParameterDefinition> all() {
                    definitionAllCalls++;
                    return order.stream().map(id -> values.get(id).definition).toList();
                }

                @Override
                public ParameterDefinition find(final ParameterId id) {
                    if (definitionFindFailure != null) throw definitionFindFailure;
                    return ((FakeParameter) parameters().find(id)).definition;
                }
            };
        }

        @Override
        public ParameterBindingOperations parameterBindings(final ParameterId parameterId) {
            final FakeParameter parameter = (FakeParameter) parameters().find(parameterId);
            return new ParameterBindingOperations() {
                @Override
                public void bind(final ParameterBindingTarget target, final List<ParameterBindingPoint> points) {
                    bindCalls++;
                    final List<ParameterBindingPoint> canonical = new ArrayList<>();
                    for (int index = 0; index < points.size(); index++) {
                        canonical.add(new ParameterBindingPoint(
                                new ParameterBindingPointId(index == 0 ? "canonical-bind" : "canonical-bind-" + index),
                                points.get(index).value()));
                    }
                    parameter.bindings.put(
                            target,
                            new ParameterBinding(target, parameterId, ParameterBindingFamily.KEYFORM_GRID, canonical));
                }

                @Override
                public void createPoint(final ParameterBindingTarget target, final ParameterBindingPoint point) {
                    final ParameterBinding existing = parameter.bindings.get(target);
                    final List<ParameterBindingPoint> points =
                            new ArrayList<>(existing == null ? List.of() : existing.points());
                    points.add(point);
                    bind(target, points);
                }

                @Override
                public void movePoint(
                        final ParameterBindingTarget target, final ParameterBindingPointId pointId, final float value) {
                    throw new UnsupportedOperationException();
                }

                @Override
                public void deletePoint(final ParameterBindingTarget target, final ParameterBindingPointId pointId) {
                    throw new UnsupportedOperationException();
                }

                @Override
                public void unbind(final ParameterBindingTarget target) {
                    if (parameter.bindings.remove(target) != null) unbindCalls++;
                    if (unbindFailureAfterWrite != null) throw unbindFailureAfterWrite;
                }
            };
        }

        @Override
        public ParameterBindingBatchOperations parameterBindingBatch() {
            return new ParameterBindingBatchOperations() {
                @Override
                public void invert(final List<ParameterBindingTarget> targets) {
                    invertCalls++;
                }

                @Override
                public void transfer(final ParameterBindingTransferPlan plan) {
                    transferBindings(plan, "canonical-transfer");
                    if (batchFailureAfterWrite != null) throw batchFailureAfterWrite;
                }

                @Override
                public void transferClamped(final ParameterBindingTransferPlan plan) {
                    transferBindings(plan, "canonical-transfer_clamped");
                    if (batchFailureAfterWrite != null) throw batchFailureAfterWrite;
                }

                @Override
                public void transferMorphClamped(final ParameterBindingTransferPlan plan) {
                    transferBindings(plan, "canonical-transfer_morph_clamped");
                    if (batchFailureAfterWrite != null) throw batchFailureAfterWrite;
                }
            };
        }

        private void transferBindings(final ParameterBindingTransferPlan plan, final String canonicalPrefix) {
            final FakeParameter source = values.get(plan.sourceParameterId().value());
            final FakeParameter destination =
                    values.get(plan.targetParameterId().value());
            for (ParameterBindingTarget target : plan.targets()) {
                final ParameterBinding binding = source.bindings.remove(target);
                if (binding == null) continue;
                final List<ParameterBindingPoint> canonicalPoints = new ArrayList<>();
                for (int index = 0; index < binding.points().size(); index++) {
                    final String id = index == 0 ? canonicalPrefix : canonicalPrefix + "-" + index;
                    canonicalPoints.add(new ParameterBindingPoint(
                            new ParameterBindingPointId(id),
                            binding.points().get(index).value()));
                }
                destination.bindings.put(
                        target,
                        new ParameterBinding(target, plan.targetParameterId(), binding.family(), canonicalPoints));
            }
        }

        @Override
        public ParameterGroups parameterGroups() {
            return new ParameterGroups() {
                @Override
                public List<ParameterGroup> all() {
                    return List.copyOf(groups.values());
                }

                @Override
                public ParameterGroup root() {
                    return new FakeParameterGroup("Root", "Root");
                }

                @Override
                public ParameterGroup find(final ParameterGroupId id) {
                    final FakeParameterGroup found = groups.get(id.value());
                    if (found == null) throw new NoSuchElementException(id.value());
                    return found;
                }

                @Override
                public ParameterGroup addGroup(final String name) {
                    final String id = "Group" + (groups.size() + 1);
                    final FakeParameterGroup group = new FakeParameterGroup(id, name);
                    groups.put(id, group);
                    return group;
                }
            };
        }

        @Override
        public Parts parts() {
            return null;
        }

        @Override
        public Drawables drawables() {
            return new Drawables() {
                @Override
                public List<Drawable> all() {
                    return List.of();
                }

                @Override
                public Drawable find(final ArtMeshId id) {
                    return new FakeDrawable(FakeModel.this, id);
                }
            };
        }

        @Override
        public Deformers deformers() {
            return new Deformers() {
                @Override
                public List<Deformer> all() {
                    return List.of();
                }

                @Override
                public Deformer find(final DeformerId id) {
                    return new FakeDeformer(FakeModel.this, id);
                }
            };
        }

        private List<ParameterBinding> bindingsForDrawable(final ArtMeshId id) {
            drawableBindingReadCalls.merge(id.value(), 1, Integer::sum);
            final RuntimeException failure = targetBindingReadFailures.get(ParameterBindingTarget.artMesh(id));
            if (failure != null) throw failure;
            final List<ParameterBinding> result = new ArrayList<>();
            for (String paramId : order) {
                for (ParameterBinding binding : values.get(paramId).bindings.values()) {
                    if (binding.target().type() == ParameterBindingTargetType.ART_MESH
                            && binding.target().id().equals(id.value())) {
                        result.add(binding);
                    }
                }
            }
            if (reverseTargetBindingOrder) {
                java.util.Collections.reverse(result);
            }
            return List.copyOf(result);
        }

        private List<ParameterBinding> bindingsForDeformer(final DeformerId id) {
            deformerBindingReadCalls.merge(id.value(), 1, Integer::sum);
            RuntimeException failure = targetBindingReadFailures.get(ParameterBindingTarget.warpDeformer(id));
            if (failure == null) {
                failure = targetBindingReadFailures.get(ParameterBindingTarget.rotationDeformer(id));
            }
            if (failure != null) throw failure;
            final List<ParameterBinding> result = new ArrayList<>();
            for (String paramId : order) {
                for (ParameterBinding binding : values.get(paramId).bindings.values()) {
                    if (binding.target().type() != ParameterBindingTargetType.ART_MESH
                            && binding.target().id().equals(id.value())) {
                        result.add(binding);
                    }
                }
            }
            if (reverseTargetBindingOrder) {
                java.util.Collections.reverse(result);
            }
            return List.copyOf(result);
        }

        private final Map<String, Integer> glueBindingReadCalls = new LinkedHashMap<>();

        @Override
        public Glues glues() {
            return new Glues() {
                @Override
                public List<Glue> all() {
                    return List.of();
                }

                @Override
                public Glue find(final GlueId id) {
                    return new FakeGlue(FakeModel.this, id);
                }
            };
        }

        private List<ParameterBinding> bindingsForGlue(final GlueId id) {
            glueBindingReadCalls.merge(id.value(), 1, Integer::sum);
            final RuntimeException failure = targetBindingReadFailures.get(ParameterBindingTarget.glue(id));
            if (failure != null) throw failure;
            final List<ParameterBinding> result = new ArrayList<>();
            for (String paramId : order) {
                for (ParameterBinding binding : values.get(paramId).bindings.values()) {
                    if (binding.target().type() == ParameterBindingTargetType.GLUE
                            && binding.target().id().equals(id.value())) {
                        result.add(binding);
                    }
                }
            }
            if (reverseTargetBindingOrder) {
                java.util.Collections.reverse(result);
            }
            return List.copyOf(result);
        }

        @Override
        public void update() {}
    }

    private static final class FakeParameter implements Parameter {
        private final FakeModel owner;
        private ParameterDefinition definition;
        private float value;
        private RuntimeException setFailure;
        private RuntimeException bindingReadFailure;
        private final LinkedHashMap<ParameterBindingTarget, ParameterBinding> bindings = new LinkedHashMap<>();
        private Optional<UiColor> textColor = Optional.empty();
        private int closedTextRegistrations;

        private FakeParameter(final FakeModel owner, final ParameterDefinition definition, final float value) {
            this.owner = owner;
            this.definition = definition;
            this.value = value;
        }

        @Override
        public ParameterId id() {
            return definition.id();
        }

        @Override
        public float getValue() {
            return value;
        }

        @Override
        public float getMinimumValue() {
            return definition.minimumValue();
        }

        @Override
        public float getMaximumValue() {
            return definition.maximumValue();
        }

        @Override
        public float getDefaultValue() {
            return definition.defaultValue();
        }

        @Override
        public void setValue(final float value) {
            if (setFailure != null) throw setFailure;
            this.value = value;
        }

        @Override
        public ParameterType type() {
            return definition.type();
        }

        @Override
        public List<ParameterBinding> getParameterBindings() {
            owner.parameterBindingReadCalls++;
            if (bindingReadFailure != null) throw bindingReadFailure;
            return List.copyOf(bindings.values());
        }

        private final FakePaletteEntry paletteEntry =
                new FakePaletteEntry(() -> textColor, next -> textColor = next, () -> closedTextRegistrations++);

        @Override
        public ParameterAppearance ui() {
            return () -> Optional.of(paletteEntry);
        }

        @Override
        public void updateDefinition(final ParameterDefinition definition) {
            final String oldId = this.definition.id().value();
            final String newId = definition.id().value();
            this.definition = definition;
            if (!oldId.equals(newId)) {
                final FakeParameter value = owner.values.remove(oldId);
                final int index = owner.order.indexOf(oldId);
                owner.values.put(newId, value);
                owner.order.set(index, newId);
            }
        }
    }

    private static final class FakeParameterGroup implements ParameterGroup {
        private final ParameterGroupId id;
        private String name;
        private NativeLabelColor labelColor = new NativeLabelColor.Default();
        private Optional<UiColor> textColor = Optional.empty();
        private int closedTextRegistrations;
        private final FakePaletteEntry paletteEntry =
                new FakePaletteEntry(() -> textColor, next -> textColor = next, () -> closedTextRegistrations++);

        private FakeParameterGroup(final String id, final String name) {
            this.id = new ParameterGroupId(id);
            this.name = name;
        }

        @Override
        public ParameterGroupId id() {
            return id;
        }

        @Override
        public Optional<String> name() {
            return Optional.ofNullable(name);
        }

        @Override
        public Optional<ParameterGroupId> parentId() {
            return Optional.empty();
        }

        @Override
        public List<ParameterGroupId> childGroupIds() {
            return List.of();
        }

        @Override
        public List<ParameterId> parameterIds() {
            return List.of();
        }

        @Override
        public void rename(final String next) {
            this.name = next;
        }

        @Override
        public ParameterGroupAppearance ui() {
            return new ParameterGroupAppearance() {
                @Override
                public Optional<PaletteEntry> parameterPaletteEntry() {
                    return Optional.of(paletteEntry);
                }

                @Override
                public Optional<NativeLabelColorState> nativeLabelColor() {
                    return Optional.of(new NativeLabelColorState(labelColor, Optional.empty()));
                }

                @Override
                public void setNativeLabelColor(final NativeLabelColor color) {
                    labelColor = color;
                }
            };
        }
    }

    private static final class FakePaletteEntry implements PaletteEntry {
        private final Supplier<Optional<UiColor>> getter;
        private final java.util.function.Consumer<Optional<UiColor>> setter;
        private final Runnable onClose;
        private Object activeToken;

        private FakePaletteEntry(
                final Supplier<Optional<UiColor>> getter,
                final java.util.function.Consumer<Optional<UiColor>> setter,
                final Runnable onClose) {
            this.getter = getter;
            this.setter = setter;
            this.onClose = onClose;
        }

        @Override
        public Registration overrideFontSize(final float points) {
            return () -> {};
        }

        @Override
        public Registration overrideBold(final boolean bold) {
            return () -> {};
        }

        @Override
        public Registration overrideItalic(final boolean italic) {
            return () -> {};
        }

        @Override
        public Registration overrideTextColor(final UiColor color) {
            final Object token = new Object();
            activeToken = token;
            setter.accept(Optional.of(color));
            return () -> {
                onClose.run();
                if (activeToken == token) {
                    setter.accept(Optional.empty());
                }
            };
        }

        @Override
        public Registration overrideBackgroundColor(final UiColor color) {
            return () -> {};
        }

        @Override
        public PaletteEntryState resolved() {
            return new PaletteEntryState(
                    Optional.empty(), Optional.empty(), Optional.empty(), getter.get(), Optional.empty());
        }

        @Override
        public Optional<PaletteEntryState> actual() {
            return Optional.of(resolved());
        }
    }

    private static final IntSequence EMPTY_INTS = new IntSequence() {
        @Override
        public int size() {
            return 0;
        }

        @Override
        public int get(final int index) {
            throw new IndexOutOfBoundsException(index);
        }
    };

    private static final FloatSequence EMPTY_FLOATS = new FloatSequence() {
        @Override
        public int size() {
            return 0;
        }

        @Override
        public float get(final int index) {
            throw new IndexOutOfBoundsException(index);
        }
    };

    private static final class FakeDrawable implements Drawable {
        private final FakeModel owner;
        private final ArtMeshId id;

        private FakeDrawable(final FakeModel owner, final ArtMeshId id) {
            this.owner = owner;
            this.id = id;
        }

        @Override
        public ArtMeshId id() {
            return id;
        }

        @Override
        public byte constantFlag() {
            return 0;
        }

        @Override
        public byte dynamicFlag() {
            return 0;
        }

        @Override
        public BlendMode blendMode() {
            return BlendMode.NORMAL;
        }

        @Override
        public int textureIndex() {
            return 0;
        }

        @Override
        public int drawOrder() {
            return 0;
        }

        @Override
        public int renderOrder() {
            return 0;
        }

        @Override
        public float getOpacity() {
            return 1f;
        }

        @Override
        public IntSequence masks() {
            return EMPTY_INTS;
        }

        @Override
        public FloatSequence vertexPositions() {
            return EMPTY_FLOATS;
        }

        @Override
        public FloatSequence vertexUvs() {
            return EMPTY_FLOATS;
        }

        @Override
        public IntSequence indices() {
            return EMPTY_INTS;
        }

        @Override
        public Color multiplyColor() {
            return new Color(1f, 1f, 1f, 1f);
        }

        @Override
        public Color screenColor() {
            return new Color(0f, 0f, 0f, 1f);
        }

        @Override
        public int parentPartIndex() {
            return -1;
        }

        @Override
        public int parentDeformerIndex() {
            return -1;
        }

        @Override
        public IntSequence parameters() {
            return EMPTY_INTS;
        }

        @Override
        public List<ParameterBinding> getParameterBindings() {
            return owner.bindingsForDrawable(id);
        }
    }

    private static final class FakeDeformer implements Deformer {
        private final FakeModel owner;
        private final DeformerId id;

        private FakeDeformer(final FakeModel owner, final DeformerId id) {
            this.owner = owner;
            this.id = id;
        }

        @Override
        public DeformerId id() {
            return id;
        }

        @Override
        public int parentDeformerIndex() {
            return -1;
        }

        @Override
        public IntSequence parameters() {
            return EMPTY_INTS;
        }

        @Override
        public List<ParameterBinding> getParameterBindings() {
            return owner.bindingsForDeformer(id);
        }
    }

    private static final class FakeGlue implements Glue {
        private final FakeModel owner;
        private final GlueId id;

        private FakeGlue(final FakeModel owner, final GlueId id) {
            this.owner = owner;
            this.id = id;
        }

        @Override
        public GlueId id() {
            return id;
        }

        @Override
        public int drawableA() {
            return -1;
        }

        @Override
        public int drawableB() {
            return -1;
        }

        @Override
        public IntSequence parameters() {
            return EMPTY_INTS;
        }

        @Override
        public List<ParameterBinding> getParameterBindings() {
            return owner.bindingsForGlue(id);
        }
    }
}
