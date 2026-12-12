package dev.turboism.plugin.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterBindingPointId;
import dev.turboism.sdk.cubism.id.ParameterGroupId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.ParameterBindingBatchOperations;
import dev.turboism.sdk.cubism.model.ParameterBindingFamily;
import dev.turboism.sdk.cubism.model.ParameterBindingOperations;
import dev.turboism.sdk.cubism.model.ParameterBindingPoint;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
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

        final Map<String, Object> created = domain.call(
                McpParameterDomain.PARAMETERS_APPLY,
                Map.of(
                        "operations",
                        List.of(
                                Map.of(
                                        "operation",
                                        "create_group",
                                        "name",
                                        "Skirt-Physics-HorizontalSway",
                                        "labelColor",
                                        "purple",
                                        "labelTextColor",
                                        "#FFE082"),
                                Map.of(
                                        "operation",
                                        "set_group_label_color",
                                        "groupId",
                                        "Group1",
                                        "labelColor",
                                        "#2E7D32",
                                        "labelTextColor",
                                        "yellow"),
                                Map.of(
                                        "operation",
                                        "set_parameter_label_text_color",
                                        "parameterId",
                                        "ParamA",
                                        "labelTextColor",
                                        "blue"))));
        assertEquals(Boolean.TRUE, created.get("ok"), created.toString());
        final List<Object> results = list(created.get("results"));
        assertEquals(3, results.size());

        final Map<String, Object> createResult = object(object(results.get(0)).get("result"));
        assertEquals("Group1", createResult.get("groupId"));
        assertEquals("purple", object(createResult.get("labelColor")).get("preset"));
        assertEquals("#FFE082", object(createResult.get("labelTextColor")).get("hex"));

        final Map<String, Object> updateResult = object(object(results.get(1)).get("result"));
        assertEquals("custom", object(updateResult.get("labelColor")).get("type"));
        assertEquals("#2E7D32", object(updateResult.get("labelColor")).get("hex"));
        assertEquals("#FDD835", object(updateResult.get("labelTextColor")).get("hex"));
        assertEquals(1, model.groups.get("Group1").closedTextRegistrations);

        final Map<String, Object> paramResult = object(object(results.get(2)).get("result"));
        assertEquals("#2196F3", object(paramResult.get("labelTextColor")).get("hex"));

        final Map<String, Object> cleared = domain.call(
                McpParameterDomain.PARAMETERS_APPLY,
                Map.of(
                        "operations",
                        List.of(
                                Map.of(
                                        "operation",
                                        "set_group_label_color",
                                        "groupId",
                                        "Group1",
                                        "labelColor",
                                        "default",
                                        "labelTextColor",
                                        "none"),
                                Map.of(
                                        "operation",
                                        "set_parameter_label_text_color",
                                        "parameterId",
                                        "ParamA",
                                        "labelTextColor",
                                        "none"))));
        assertEquals(Boolean.TRUE, cleared.get("ok"), cleared.toString());
        final List<Object> clearResults = list(cleared.get("results"));
        assertEquals(
                "default",
                object(object(object(clearResults.get(0)).get("result")).get("labelColor"))
                        .get("type"));
        assertEquals(
                Boolean.FALSE,
                object(object(object(clearResults.get(0)).get("result")).get("labelTextColor"))
                        .get("overridden"));
        assertEquals(
                Boolean.FALSE,
                object(object(object(clearResults.get(1)).get("result")).get("labelTextColor"))
                        .get("overridden"));

        labelStyles.close();
    }

    @Test
    void parameterOperationsRunSequentiallyReturnActualStateAndKeepNativeBatchAtomic() {
        final FakeModel model = new FakeModel();
        model.add("ParamA", "A", 1, 0, 10, ParameterType.NORMAL);
        final McpParameterDomain domain = domain(model);

        final Map<String, Object> output = domain.call(
                McpParameterDomain.PARAMETERS_APPLY,
                Map.of(
                        "operations",
                        List.of(
                                Map.of("operation", "set_value", "parameterId", "ParamA", "value", 4.5),
                                Map.of("operation", "reset_default", "parameterId", "ParamA"),
                                Map.of(
                                        "operation",
                                        "create_many",
                                        "definitions",
                                        List.of(
                                                definition("ParamB", "B", "normal"),
                                                definition("ParamC", "C", "normal"))),
                                Map.of("operation", "remove_many", "parameterIds", List.of("ParamB", "ParamC")))));

        assertEquals(Boolean.TRUE, output.get("ok"));
        assertEquals(4, list(output.get("results")).size());
        assertEquals(1, model.createManyCalls);
        assertEquals(1, model.removeManyCalls);
        assertEquals(List.of("ParamA"), model.order);
        assertEquals(0f, model.values.get("ParamA").value);
        assertEquals(3, domain.resources().size() + domain.resourceTemplates().size());
        assertEquals(2, domain.tools().size());

        final Map<String, Object> resource = domain.read(McpParameterDomain.PARAMETERS_URI);
        assertEquals("ParamA", object(list(resource.get("parameters")).get(0)).get("id"));
    }

    @Test
    void updateDefinitionCanReplaceTheStableParameterIdAndReturnsTheReplacement() {
        final FakeModel model = new FakeModel();
        model.add("ParamOld", "Old", 1, 0, 10, ParameterType.NORMAL);
        final McpParameterDomain domain = domain(model);

        final Map<String, Object> output = domain.call(
                McpParameterDomain.PARAMETERS_APPLY,
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "operation", "update_definition",
                                "parameterId", "ParamOld",
                                "definition", definition("ParamNew", "New", "normal")))));

        assertEquals(Boolean.TRUE, output.get("ok"));
        final Map<String, Object> result =
                object(object(list(output.get("results")).get(0)).get("result"));
        assertEquals("ParamNew", result.get("id"));
        assertTrue(model.values.containsKey("ParamNew"));
        assertFalse(model.values.containsKey("ParamOld"));
        assertEquals(List.of("ParamNew"), model.order);
        assertFalse(output.containsKey("parameters"));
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
                McpParameterDomain.PARAMETERS_APPLY,
                Map.of("operations", List.of(Map.of("operation", "set_value", "parameterId", "ParamA", "value", 1))));
        assertFalse((Boolean) deniedOutput.get("ok"));
        assertEquals("PERMISSION_DENIED", object(deniedOutput.get("error")).get("code"));

        final McpParameterDomain unavailable = domain(() -> {
            throw new UnsupportedOperationException("active model unavailable");
        });
        final Map<String, Object> unavailableOutput = unavailable.call(
                McpParameterDomain.BINDINGS_APPLY,
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "operation", "unbind",
                                "parameterId", "ParamA",
                                "target", Map.of("type", "art_mesh", "id", "ArtMesh1")))));
        assertFalse((Boolean) unavailableOutput.get("ok"));
        assertEquals("UNAVAILABLE", object(unavailableOutput.get("error")).get("code"));

        final FakeModel model = new FakeModel();
        model.add("ParamA", "A", 1, 0, 10, ParameterType.NORMAL);
        model.values.get("ParamA").setFailure = new java.util.concurrent.CancellationException();
        final McpParameterDomain cancelled = domain(model);
        try {
            cancelled.call(
                    McpParameterDomain.PARAMETERS_APPLY,
                    Map.of(
                            "operations",
                            List.of(Map.of("operation", "set_value", "parameterId", "ParamA", "value", 2))));
            throw new AssertionError("CancellationException expected");
        } catch (java.util.concurrent.CancellationException expected) {
            // Cancellation is handled by the protocol, not collapsed into a batch failure.
        }
    }

    @Test
    void unbindDoesNotReportFailureWhenSuccessfulReadbackContainsNullBinding() {
        final FakeModel model = new FakeModel();
        model.add("ParamA", "A", 1, 0, 10, ParameterType.NORMAL);
        final McpParameterDomain domain = domain(model);
        final Map<String, Object> target = Map.of("type", "art_mesh", "id", "ArtMesh1");
        domain.call(
                McpParameterDomain.BINDINGS_APPLY,
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "operation",
                                "bind",
                                "parameterId",
                                "ParamA",
                                "target",
                                target,
                                "points",
                                List.of(Map.of("id", "point-1", "value", 2))))));

        final Map<String, Object> output = domain.call(
                McpParameterDomain.BINDINGS_APPLY,
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "operation", "unbind",
                                "parameterId", "ParamA",
                                "target", target))));

        assertEquals(Boolean.TRUE, output.get("ok"));
        final Map<String, Object> result =
                object(object(list(output.get("results")).get(0)).get("result"));
        assertEquals(Boolean.FALSE, result.get("bound"));
        assertEquals(null, result.get("binding"));
        assertEquals(List.of(), model.values.get("ParamA").getParameterBindings());
    }

    @Test
    void repeatedUnbindIsAppliedAndExplicitlyNotRetryable() {
        final FakeModel model = new FakeModel();
        model.add("ParamA", "A", 1, 0, 10, ParameterType.NORMAL);
        final McpParameterDomain domain = domain(model);
        final Map<String, Object> target = Map.of("type", "art_mesh", "id", "ArtMesh1");
        domain.call(
                McpParameterDomain.BINDINGS_APPLY,
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "operation",
                                "bind",
                                "parameterId",
                                "ParamA",
                                "target",
                                target,
                                "points",
                                List.of(Map.of("value", 2))))));

        final Map<String, Object> output = domain.call(
                McpParameterDomain.BINDINGS_APPLY,
                Map.of(
                        "operations",
                        List.of(
                                Map.of("operation", "unbind", "parameterId", "ParamA", "target", target),
                                Map.of("operation", "unbind", "parameterId", "ParamA", "target", target))));

        assertEquals(Boolean.TRUE, output.get("ok"));
        for (Object value : list(output.get("results"))) {
            final Map<String, Object> operation = object(value);
            assertEquals(Boolean.TRUE, operation.get("ok"));
            final Map<String, Object> result = object(operation.get("result"));
            assertEquals("APPLIED", result.get("outcome"));
            assertEquals(Boolean.FALSE, result.get("retryable"));
            assertEquals(List.of(), result.get("canonicalPointIds"));
            assertEquals(Boolean.FALSE, result.get("bound"));
            assertEquals(null, result.get("binding"));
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
                McpParameterDomain.BINDINGS_APPLY,
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "operation",
                                "bind",
                                "parameterId",
                                "ParamA",
                                "target",
                                target,
                                "points",
                                List.of(Map.of("id", "point-1", "value", 2))))));
        model.values.get("ParamA").bindingReadFailure = new IllegalStateException("readback failed");

        final Map<String, Object> output = domain.call(
                McpParameterDomain.BINDINGS_APPLY,
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "operation", "unbind",
                                "parameterId", "ParamA",
                                "target", target))));

        assertEquals(Boolean.TRUE, output.get("ok"));
        final Map<String, Object> operation = object(list(output.get("results")).get(0));
        assertEquals(Boolean.TRUE, operation.get("ok"));
        final Map<String, Object> result = object(operation.get("result"));
        assertEquals("APPLIED_WITH_READBACK_WARNING", result.get("outcome"));
        assertEquals(Boolean.FALSE, result.get("retryable"));
        assertEquals(null, result.get("canonicalPointIds"));
        assertEquals("readback failed", object(result.get("readbackWarning")).get("message"));
        model.values.get("ParamA").bindingReadFailure = null;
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
                    McpParameterDomain.BINDINGS_APPLY,
                    Map.of(
                            "operations",
                            List.of(Map.of(
                                    "operation",
                                    "bind",
                                    "parameterId",
                                    "Source",
                                    "target",
                                    target,
                                    "points",
                                    List.of(Map.of("id", "client-point", "value", 2))))));

            final Map<String, Object> output = domain.call(
                    McpParameterDomain.BINDINGS_APPLY,
                    Map.of(
                            "operations",
                            List.of(Map.of(
                                    "operation",
                                    operationName,
                                    "sourceParameterId",
                                    "Source",
                                    "targetParameterId",
                                    "Target",
                                    "targets",
                                    List.of(target),
                                    "invertAfterTransfer",
                                    false))));

            assertEquals(Boolean.TRUE, output.get("ok"));
            final Map<String, Object> result =
                    object(object(list(output.get("results")).get(0)).get("result"));
            final String canonicalId = "canonical-" + operationName;
            assertEquals("APPLIED", result.get("outcome"));
            assertEquals(Boolean.FALSE, result.get("retryable"));
            assertEquals(List.of(canonicalId), result.get("canonicalPointIds"));
            final Map<String, Object> sourceReadback = object(result.get("source"));
            assertEquals(
                    Boolean.FALSE,
                    object(list(sourceReadback.get("bindings")).get(0)).get("bound"));
            final Map<String, Object> targetReadback = object(result.get("target"));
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
                    McpParameterDomain.BINDINGS_APPLY,
                    Map.of(
                            "operations",
                            List.of(Map.of(
                                    "operation",
                                    "bind",
                                    "parameterId",
                                    "Source",
                                    "target",
                                    target,
                                    "points",
                                    List.of(Map.of("id", "client-point", "value", 2))))));
            model.values.get("Source").bindingReadFailure =
                    new IllegalStateException(operationName + " readback failed");

            final Map<String, Object> output = domain.call(
                    McpParameterDomain.BINDINGS_APPLY,
                    Map.of(
                            "operations",
                            List.of(Map.of(
                                    "operation",
                                    operationName,
                                    "sourceParameterId",
                                    "Source",
                                    "targetParameterId",
                                    "Target",
                                    "targets",
                                    List.of(target)))));

            assertEquals(Boolean.TRUE, output.get("ok"));
            final Map<String, Object> operation =
                    object(list(output.get("results")).get(0));
            assertEquals(Boolean.TRUE, operation.get("ok"));
            final Map<String, Object> result = object(operation.get("result"));
            assertEquals("APPLIED_WITH_READBACK_WARNING", result.get("outcome"));
            assertEquals(Boolean.FALSE, result.get("retryable"));
            assertEquals(null, result.get("canonicalPointIds"));
            assertEquals(
                    operationName + " readback failed",
                    object(result.get("readbackWarning")).get("message"));
            model.values.get("Source").bindingReadFailure = null;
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
                McpParameterDomain.BINDINGS_APPLY,
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "operation",
                                "bind",
                                "parameterId",
                                "ParamA",
                                "target",
                                target,
                                "points",
                                List.of(Map.of("id", "point-1", "value", 2))))));
        unbindModel.unbindFailureAfterWrite = new IllegalStateException("unbind completion unknown");
        assertOutcomeUnknown(
                unbindDomain.call(
                        McpParameterDomain.BINDINGS_APPLY,
                        Map.of(
                                "operations",
                                List.of(Map.of(
                                        "operation", "unbind",
                                        "parameterId", "ParamA",
                                        "target", target)))),
                "unbind completion unknown");
        unbindModel.unbindFailureAfterWrite = null;
        assertEquals(List.of(), unbindModel.values.get("ParamA").getParameterBindings());

        for (String operationName : List.of("transfer", "transfer_clamped")) {
            final FakeModel model = new FakeModel();
            model.add("Source", "Source", 1, 0, 10, ParameterType.NORMAL);
            model.add("Target", "Target", 1, 0, 10, ParameterType.NORMAL);
            final McpParameterDomain domain = domain(model);
            domain.call(
                    McpParameterDomain.BINDINGS_APPLY,
                    Map.of(
                            "operations",
                            List.of(Map.of(
                                    "operation",
                                    "bind",
                                    "parameterId",
                                    "Source",
                                    "target",
                                    target,
                                    "points",
                                    List.of(Map.of("id", "point-1", "value", 2))))));
            model.batchFailureAfterWrite = new IllegalStateException(operationName + " completion unknown");

            assertOutcomeUnknown(
                    domain.call(
                            McpParameterDomain.BINDINGS_APPLY,
                            Map.of(
                                    "operations",
                                    List.of(Map.of(
                                            "operation",
                                            operationName,
                                            "sourceParameterId",
                                            "Source",
                                            "targetParameterId",
                                            "Target",
                                            "targets",
                                            List.of(target))))),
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
                        McpParameterDomain.PARAMETERS_APPLY,
                        Map.of(
                                "operations",
                                List.of(Map.of(
                                        "operation", "copy",
                                        "parameterId", "ParamA"))));

        assertEquals(Boolean.FALSE, envelope.get("isError"));
        final Map<String, Object> output = object(envelope.get("structuredContent"));
        final Map<String, Object> result =
                object(object(list(output.get("results")).get(0)).get("result"));
        assertEquals("ParamACopy", result.get("id"));
        assertEquals("APPLIED", result.get("outcome"));
        assertEquals(Boolean.FALSE, result.get("retryable"));
    }

    @Test
    void applySchemasUseStrictOperationUnionsWithRuntimeRequiredFields() {
        final McpParameterDomain domain = domain(new FakeModel());
        final Map<String, Object> parameterSchema = inputSchema(domain, McpParameterDomain.PARAMETERS_APPLY);
        final List<Object> parameterAlternatives = operationAlternatives(parameterSchema);
        assertEquals(19, parameterAlternatives.size());
        assertStrictAlternatives(parameterAlternatives);
        final Map<String, Object> copy = alternative(parameterAlternatives, "copy");
        assertEquals(List.of("operation", "parameterId"), copy.get("required"));
        assertEquals(
                java.util.Set.of("operation", "parameterId"),
                object(copy.get("properties")).keySet());
        final Map<String, Object> setGroupLabelColor = alternative(parameterAlternatives, "set_group_label_color");
        assertEquals(List.of("operation", "groupId"), setGroupLabelColor.get("required"));
        assertEquals(
                java.util.Set.of("operation", "groupId", "labelColor", "labelTextColor"),
                object(setGroupLabelColor.get("properties")).keySet());
        final Map<String, Object> setParamLabelText =
                alternative(parameterAlternatives, "set_parameter_label_text_color");
        assertEquals(List.of("operation", "parameterId", "labelTextColor"), setParamLabelText.get("required"));

        final Map<String, Object> bindingSchema = inputSchema(domain, McpParameterDomain.BINDINGS_APPLY);
        final List<Object> bindingAlternatives = operationAlternatives(bindingSchema);
        assertEquals(9, bindingAlternatives.size());
        assertStrictAlternatives(bindingAlternatives);
        final Map<String, Object> bind = alternative(bindingAlternatives, "bind");
        assertEquals(List.of("operation", "parameterId", "target", "points"), bind.get("required"));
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
                        McpParameterDomain.BINDINGS_APPLY,
                        Map.of(
                                "operations",
                                List.of(Map.of(
                                        "operation",
                                        "bind",
                                        "parameterId",
                                        "ParamA",
                                        "target",
                                        Map.of("type", "art_mesh", "id", "ArtMesh1"),
                                        "points",
                                        List.of(Map.of("value", 2))))));

        assertEquals(Boolean.FALSE, envelope.get("isError"));
        final Map<String, Object> output = object(envelope.get("structuredContent"));
        final Map<String, Object> result =
                object(object(list(output.get("results")).get(0)).get("result"));
        assertEquals("APPLIED", result.get("outcome"));
        assertEquals(Boolean.FALSE, result.get("retryable"));
        assertEquals(List.of("canonical-bind"), result.get("canonicalPointIds"));
        final Map<String, Object> binding = object(result.get("binding"));
        assertEquals(
                "canonical-bind", object(list(binding.get("points")).get(0)).get("id"));
    }

    @Test
    void bindingOperationsRereadActualStateRejectBlendCrudAndStopOnError() {
        final FakeModel model = new FakeModel();
        model.add("ParamA", "A", 1, 0, 10, ParameterType.NORMAL);
        model.add("Morph", "Morph", 1, 0, 10, ParameterType.BLEND_SHAPE);
        final McpParameterDomain domain = domain(model);
        final Map<String, Object> target = Map.of("type", "art_mesh", "id", "ArtMesh1");

        final Map<String, Object> output = domain.call(
                McpParameterDomain.BINDINGS_APPLY,
                Map.of(
                        "stopOnError",
                        true,
                        "operations",
                        List.of(
                                Map.of(
                                        "operation",
                                        "bind",
                                        "parameterId",
                                        "ParamA",
                                        "target",
                                        target,
                                        "points",
                                        List.of(Map.of("id", "point-1", "value", 2))),
                                Map.of(
                                        "operation",
                                        "create_point",
                                        "parameterId",
                                        "Morph",
                                        "target",
                                        target,
                                        "point",
                                        Map.of("id", "point-2", "value", 3)),
                                Map.of("operation", "unbind", "parameterId", "ParamA", "target", target))));

        assertFalse((Boolean) output.get("ok"));
        assertEquals(2, list(output.get("results")).size());
        final Map<String, Object> first = object(list(output.get("results")).get(0));
        assertTrue((Boolean) first.get("ok"));
        final Map<String, Object> binding = object(object(first.get("result")).get("binding"));
        assertEquals("ArtMesh1", object(binding.get("target")).get("id"));
        assertEquals(
                "INVALID_ARGUMENT",
                object(object(list(output.get("results")).get(1)).get("error")).get("code"));
        assertEquals(1, model.bindCalls);
    }

    @Test
    void resolvesBatchGroupAliasesAndDefaultsBeforeCallingCubism() {
        final FakeModel model = new FakeModel();
        final var catalog = domain(model).toolCatalog();
        final var group =
                Map.of("operation", "create_group", "name", "Head", "groupId", "RigHead", "labelColor", "#697CE4");
        final var pendant = Map.of(
                "operation",
                "create",
                "parameterId",
                "ParamPendant",
                "name",
                "Pendant",
                "minimumValue",
                -1,
                "defaultValue",
                0,
                "maximumValue",
                1,
                "groupId",
                "RigHead");
        final var emotion = Map.of(
                "operation",
                "create",
                "id",
                "ParamEmotion",
                "name",
                "Emotion",
                "minimumValue",
                0,
                "defaultValue",
                0,
                "maximumValue",
                4,
                "groupId",
                "RigHead");
        final var nested = Map.of(
                "operation",
                "create_many",
                "definitions",
                List.of(Map.of(
                        "parameterId",
                        "ParamA",
                        "name",
                        "A",
                        "minimumValue",
                        0,
                        "defaultValue",
                        0,
                        "maximumValue",
                        1)));
        final var result = object(catalog.call(
                        McpParameterDomain.PARAMETERS_APPLY,
                        Map.of("operations", List.of(group, pendant, emotion, nested), "stopOnError", true))
                .get("structuredContent"));
        assertEquals(true, result.get("ok"), result::toString);
        assertEquals(
                "Group1",
                object(object(list(result.get("results")).get(0)).get("result")).get("groupId"));
        assertEquals(List.of("Group1", "Group1"), model.creationGroups);
        assertEquals(
                ParameterType.NORMAL,
                model.values.get("ParamPendant").definition.type());
        assertFalse(model.values.get("ParamEmotion").definition.repeat());
        assertTrue(model.values.containsKey("ParamA"));
    }

    @Test
    void rejectsInvalidCreationAndMixedHelpBeforeTheFirstWrite() {
        final FakeModel model = new FakeModel();
        final var catalog = domain(model).toolCatalog();
        final var group = Map.of("operation", "create_group", "name", "Head", "tempId", "RigHead");
        final var invalid = Map.of(
                "operation",
                "create",
                "parameterId",
                "ParamA",
                "name",
                "A",
                "minimumValue",
                -1,
                "defaultValue",
                2,
                "maximumValue",
                1);
        final var result =
                object(catalog.call(McpParameterDomain.PARAMETERS_APPLY, Map.of("operations", List.of(group, invalid)))
                        .get("structuredContent"));
        assertEquals(false, result.get("ok"));
        assertTrue(result.toString().contains("operations[1]"), result::toString);
        final var ambiguous = new LinkedHashMap<String, Object>(invalid);
        ambiguous.put("id", "ParamB");
        final var error = assertThrows(
                IllegalArgumentException.class,
                () -> catalog.call(
                        McpParameterDomain.PARAMETERS_APPLY, Map.of("operations", List.of(group, ambiguous))));
        assertTrue(
                error.getMessage().contains("operations[1]")
                        && error.getMessage().contains("help"),
                error::getMessage);
        final var help = Map.of("operation", "help");
        assertThrows(
                IllegalArgumentException.class,
                () -> catalog.call(McpParameterDomain.PARAMETERS_APPLY, Map.of("operations", List.of(group, help))));
        assertThrows(
                IllegalArgumentException.class,
                () -> catalog.callRaw(McpParameterDomain.PARAMETERS_APPLY, Map.of("operations", List.of(help))));
        assertTrue(model.groups.isEmpty());
    }

    @Test
    void malformedParameterTailIsRejectedBeforeAnyWrite() {
        final FakeModel model = new FakeModel();
        model.add("ParamA", "A", 1, 0, 10, ParameterType.NORMAL);
        final Map<String, Object> output = domain(model)
                .call(
                        McpParameterDomain.PARAMETERS_APPLY,
                        Map.of(
                                "operations",
                                List.of(Map.of("operation", "set_value", "parameterId", "ParamA", "value", 4), 7)));
        assertEquals(Boolean.FALSE, output.get("ok"));
        assertEquals(1f, model.values.get("ParamA").value);
    }

    @Test
    void malformedBindingTailIsRejectedBeforeAnyWrite() {
        final FakeModel model = new FakeModel();
        model.add("ParamA", "A", 1, 0, 10, ParameterType.NORMAL);
        final Map<String, Object> output = domain(model)
                .call(
                        McpParameterDomain.BINDINGS_APPLY,
                        Map.of(
                                "operations",
                                List.of(
                                        Map.of(
                                                "operation",
                                                "bind",
                                                "parameterId",
                                                "ParamA",
                                                "target",
                                                Map.of("type", "art_mesh", "id", "ArtMesh1"),
                                                "points",
                                                List.of(Map.of("value", 2))),
                                        7)));
        assertEquals(Boolean.FALSE, output.get("ok"));
        assertEquals(0, model.bindCalls);
    }

    @Test
    void emptyBatchesAreRejectedRatherThanSuccessfulNoOps() {
        final FakeModel model = new FakeModel();
        model.add("ParamA", "A", 1, 0, 10, ParameterType.NORMAL);
        for (String name : List.of(McpParameterDomain.PARAMETERS_APPLY, McpParameterDomain.BINDINGS_APPLY)) {
            final Map<String, Object> output = domain(model).call(name, Map.of("operations", List.of()));
            assertEquals(Boolean.FALSE, output.get("ok"));
            assertEquals("INVALID_ARGUMENT", object(output.get("error")).get("code"));
        }
    }

    @Test
    void completedCopyKeepsItsReceiptWhenTheFinalSnapshotFails() {
        final FakeModel model = new FakeModel();
        model.add("ParamA", "A", 1, 0, 10, ParameterType.NORMAL);
        model.parameterListReadFailure = new IllegalStateException("bulk readback failed");
        final Map<String, Object> envelope = domain(model)
                .toolCatalog()
                .call(
                        McpParameterDomain.PARAMETERS_APPLY,
                        Map.of(
                                "includeParameters",
                                true,
                                "operations",
                                List.of(Map.of("operation", "copy", "parameterId", "ParamA"))));
        final Map<String, Object> output = object(envelope.get("structuredContent"));
        assertEquals(Boolean.FALSE, envelope.get("isError"));
        assertEquals(Boolean.TRUE, output.get("ok"));
        assertTrue(model.values.containsKey("ParamACopy"));
        final Map<String, Object> result =
                object(object(list(output.get("results")).get(0)).get("result"));
        assertEquals("ParamACopy", result.get("id"));
        assertEquals("APPLIED", result.get("outcome"));
        assertEquals(Boolean.FALSE, result.get("retryable"));
        assertEquals(null, output.get("parameters"));
        assertEquals(
                "bulk readback failed",
                object(output.get("parameterSnapshotWarning")).get("message"));
    }

    @Test
    void setResetAndDefinitionWritesKeepAppliedIdentityOnDetailReadbackFailure() {
        for (String operation : List.of("set_value", "reset_default", "update_definition")) {
            final FakeModel model = new FakeModel();
            model.add("ParamA", "A", 1, 0, 10, ParameterType.NORMAL);
            model.definitionFindFailure = new IllegalStateException("detail readback failed");
            final Map<String, Object> values = new LinkedHashMap<>();
            values.put("operation", operation);
            values.put("parameterId", "ParamA");
            if ("set_value".equals(operation)) values.put("value", 6);
            if ("update_definition".equals(operation))
                values.put("definition", definition("ParamNew", "New", "normal"));
            final Map<String, Object> envelope = domain(model)
                    .toolCatalog()
                    .call(McpParameterDomain.PARAMETERS_APPLY, Map.of("operations", List.of(values)));
            final Map<String, Object> output = object(envelope.get("structuredContent"));
            assertEquals(Boolean.FALSE, envelope.get("isError"), operation);
            assertEquals(Boolean.TRUE, output.get("ok"), operation);
            final Map<String, Object> result =
                    object(object(list(output.get("results")).get(0)).get("result"));
            assertEquals("APPLIED_WITH_READBACK_WARNING", result.get("outcome"), operation);
            assertEquals(Boolean.FALSE, result.get("retryable"), operation);
            final String actualId = "update_definition".equals(operation) ? "ParamNew" : "ParamA";
            assertEquals(actualId, result.get("parameterId"), operation);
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
                            McpParameterDomain.BINDINGS_APPLY,
                            Map.of(
                                    "operations",
                                    List.of(Map.of(
                                            "operation",
                                            "invert",
                                            "parameterId",
                                            id,
                                            "targets",
                                            List.of(Map.of("type", "art_mesh", "id", "ArtMesh1"))))));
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
                        McpParameterDomain.BINDINGS_APPLY,
                        Map.of(
                                "operations",
                                List.of(Map.of(
                                        "operation",
                                        "invert_all_bindings",
                                        "scope",
                                        "all_target_bindings",
                                        "targets",
                                        List.of(Map.of("type", "art_mesh", "id", "ArtMesh1"))))));
        final Map<String, Object> output = object(envelope.get("structuredContent"));
        assertEquals(Boolean.TRUE, output.get("ok"));
        assertEquals(1, model.invertCalls);
        final Map<String, Object> result =
                object(object(list(output.get("results")).get(0)).get("result"));
        assertEquals("all_target_bindings", result.get("scope"));
        assertEquals(
                List.of("ParamA", "ParamB"),
                list(result.get("affectedBindings")).stream()
                        .map(McpParameterDomainTest::object)
                        .map(binding -> binding.get("parameterId"))
                        .toList());
    }

    @Test
    void validShapeRuntimeFailureRetainsEarlierSuccessfulWrites() {
        final FakeModel model = new FakeModel();
        model.add("ParamA", "A", 1, 0, 10, ParameterType.NORMAL);
        final Map<String, Object> output = domain(model)
                .call(
                        McpParameterDomain.PARAMETERS_APPLY,
                        Map.of(
                                "stopOnError",
                                true,
                                "operations",
                                List.of(
                                        Map.of("operation", "set_value", "parameterId", "ParamA", "value", 4),
                                        Map.of("operation", "set_value", "parameterId", "Missing", "value", 5),
                                        Map.of("operation", "set_value", "parameterId", "ParamA", "value", 6))));
        assertEquals(Boolean.FALSE, output.get("ok"));
        assertEquals(4f, model.values.get("ParamA").value);
        assertEquals(2, list(output.get("results")).size());
        assertEquals(Boolean.TRUE, object(list(output.get("results")).get(0)).get("ok"));
    }

    private static void assertOutcomeUnknown(final Map<String, Object> output, final String message) {
        assertEquals(Boolean.FALSE, output.get("ok"));
        final Map<String, Object> operation = object(list(output.get("results")).get(0));
        assertEquals(Boolean.FALSE, operation.get("ok"));
        final Map<String, Object> error = object(operation.get("error"));
        assertEquals("OUTCOME_UNKNOWN", error.get("code"));
        assertEquals("OUTCOME_UNKNOWN", error.get("outcome"));
        assertEquals(Boolean.FALSE, error.get("retryable"));
        assertEquals(null, error.get("canonicalPointIds"));
        assertEquals(message, error.get("message"));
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
            return Optional.empty();
        }

        @Override
        public Optional<ModelSnapshot> activeModel() {
            return Optional.empty();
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
        private RuntimeException parameterListReadFailure;
        private RuntimeException definitionFindFailure;
        private RuntimeException unbindFailureAfterWrite;
        private RuntimeException batchFailureAfterWrite;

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
            return null;
        }

        @Override
        public Deformers deformers() {
            return null;
        }

        @Override
        public Glues glues() {
            return null;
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
}
