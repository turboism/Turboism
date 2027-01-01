package dev.turboism.plugin.mcp.domain.session.parameter;

import static dev.turboism.plugin.mcp.domain.session.parameter.McpParameterDomain.*;
import static dev.turboism.plugin.mcp.domain.session.parameter.McpParameterSupport.*;
import static dev.turboism.plugin.mcp.support.McpJsonSupport.safeMessage;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;

import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.plugin.mcp.support.McpJsonSchema;
import dev.turboism.sdk.cubism.id.ParameterBindingPointId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.ParameterBindingPoint;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.ParameterBindingTransferPlan;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Typed MCP parameter and parameter-binding domain backed only by the public Cubism SDK.
 *
 * <p>Exposes {@value #PARAMETERS_WRITE} and {@value #BINDINGS_WRITE} as transaction-eligible
 * {@link McpOperationEffect#UNDOABLE_WRITE} tools on {@link McpExecutionAffinity#UI_THREAD}, and
 * isolates {@code Parameter#updateDefinition} in {@value #PARAMETERS_UPDATE_DEFINITION} with {@code
 * transactionEligible=false} because {@code AuthoringTransactionService} rejects parameter
 * definition updates inside ambient edits.
 */

/** Parameter binding write handler backing {@link McpParameterDomain}. */
public final class McpParameterBindingWriter {

    private final McpParameterDomain domain;

    McpParameterBindingWriter(final McpParameterDomain domain) {
        this.domain = domain;
    }

    Map<String, Object> writeBindingOnUi(final Map<String, Object> arguments) {
        String opName = "write";
        try {
            final Map<String, Object> checked = copyObject(arguments, "arguments");
            if (checked.get(OP) instanceof String rawOp && !rawOp.isBlank()) {
                opName = rawOp.toLowerCase(Locale.ROOT);
            }
            if (!McpJsonSchema.validates(checked, domain.bindingWriteInputSchema)) {
                final String reason = McpJsonSchema.explain(checked, domain.bindingWriteInputSchema);
                return writeFailure(
                        opName,
                        "NOT_APPLIED",
                        "INVALID_ARGUMENT",
                        "Parameter-binding write arguments must match inputSchema"
                                + (reason == null ? "" : ": " + reason));
            }
            final McpExpectedState.Snapshot before =
                    McpExpectedState.verify(domain.cubism(), checked.get(EXPECTED_STATE));
            final CubismModel model = domain.activeModel();
            final Map<String, Object> operation = new LinkedHashMap<>(checked);
            operation.remove(EXPECTED_STATE);
            final Map<String, Object> result = executeBindingOperation(model, operation);
            return domain.attachPostState(opName, before, result);
        } catch (java.util.concurrent.CancellationException failure) {
            throw failure;
        } catch (McpExpectedState.ValidationException failure) {
            return writeFailure(opName, "NOT_APPLIED", failure.code(), failure.getMessage());
        } catch (WriteOutcomeUnknownException failure) {
            final RuntimeException cause = (RuntimeException) failure.getCause();
            return writeFailure(opName, "OUTCOME_UNKNOWN", "OUTCOME_UNKNOWN", safeMessage(cause));
        } catch (RuntimeException failure) {
            return writeFailure(opName, "NOT_APPLIED", errorCode(failure), safeMessage(failure));
        }
    }

    private Map<String, Object> executeBindingOperation(final CubismModel model, final Map<String, Object> operation) {
        final String name = operationName(operation);
        return switch (name) {
            case "bind" -> {
                only(operation, OP, PARAMETER, "target", "points");
                final ParameterId parameterId = parameterId(operation);
                rejectBlendShapeCrud(model, parameterId);
                final ParameterBindingTarget target = target(requiredObject(operation, "target"));
                final List<ParameterBindingPoint> points = points(required(operation, "points"));
                yield bindingWrite(
                        () -> model.parameterBindings(parameterId).bind(target, points),
                        () -> bindingResult(model, parameterId, target),
                        linked(entry(PARAMETER, parameterId.value()), entry("target", target(target))));
            }
            case "create_point" -> {
                only(operation, OP, PARAMETER, "target", "point");
                final ParameterId parameterId = parameterId(operation);
                rejectBlendShapeCrud(model, parameterId);
                final ParameterBindingTarget target = target(requiredObject(operation, "target"));
                final ParameterBindingPoint point = point(requiredObject(operation, "point"));
                yield bindingWrite(
                        () -> model.parameterBindings(parameterId).createPoint(target, point),
                        () -> bindingResult(model, parameterId, target),
                        linked(entry(PARAMETER, parameterId.value()), entry("target", target(target))));
            }
            case "move_point" -> {
                only(operation, OP, PARAMETER, "target", "pointId", "value");
                final ParameterId parameterId = parameterId(operation);
                rejectBlendShapeCrud(model, parameterId);
                final ParameterBindingTarget target = target(requiredObject(operation, "target"));
                final ParameterBindingPointId pointId = pointId(operation);
                final float value = requiredFloat(operation, "value");
                yield bindingWrite(
                        () -> model.parameterBindings(parameterId).movePoint(target, pointId, value),
                        () -> bindingResult(model, parameterId, target),
                        linked(entry(PARAMETER, parameterId.value()), entry("target", target(target))));
            }
            case "delete_point" -> {
                only(operation, OP, PARAMETER, "target", "pointId");
                final ParameterId parameterId = parameterId(operation);
                rejectBlendShapeCrud(model, parameterId);
                final ParameterBindingTarget target = target(requiredObject(operation, "target"));
                final ParameterBindingPointId pointId = pointId(operation);
                yield bindingWrite(
                        () -> model.parameterBindings(parameterId).deletePoint(target, pointId),
                        () -> bindingResult(model, parameterId, target),
                        linked(entry(PARAMETER, parameterId.value()), entry("target", target(target))));
            }
            case "unbind" -> {
                only(operation, OP, PARAMETER, "target");
                final ParameterId parameterId = parameterId(operation);
                rejectBlendShapeCrud(model, parameterId);
                final ParameterBindingTarget target = target(requiredObject(operation, "target"));
                yield bindingWrite(
                        () -> model.parameterBindings(parameterId).unbind(target),
                        () -> bindingResult(model, parameterId, target),
                        linked(entry(PARAMETER, parameterId.value()), entry("target", target(target))));
            }
            case "invert_all_bindings" -> {
                only(operation, OP, "scope", "targets");
                final List<ParameterBindingTarget> targets = targets(required(operation, "targets"));
                final List<Map<String, Object>> before = allTargetBindings(model, targets);
                final Map<String, Object> identity = linked(
                        entry("scope", "all_target_bindings"),
                        entry(
                                "targets",
                                targets.stream()
                                        .map(McpParameterSupport::target)
                                        .toList()),
                        entry(
                                "affectedParameterIds",
                                before.stream()
                                        .map(binding -> (String) binding.get(PARAMETER))
                                        .distinct()
                                        .toList()));
                yield bindingWrite(
                        () -> model.parameterBindingBatch().invert(targets),
                        () -> {
                            final Map<String, Object> readback = new LinkedHashMap<>(identity);
                            readback.put("affectedBindings", allTargetBindings(model, targets));
                            return readback;
                        },
                        identity);
            }
            case "transfer", "transfer_clamped" -> {
                only(operation, OP, "sourceParameterId", "targetParameterId", "targets", "invertAfterTransfer");
                final ParameterBindingTransferPlan plan = transferPlan(operation);
                yield bindingWrite(
                        () -> {
                            if ("transfer".equals(name)) {
                                model.parameterBindingBatch().transfer(plan);
                            } else {
                                model.parameterBindingBatch().transferClamped(plan);
                            }
                        },
                        () -> {
                            final Map<ParameterBindingTarget, List<ParameterBinding>> snapshot =
                                    targetBindingsSnapshot(model, plan.targets());
                            return linked(
                                    entry("source", bindingResults(plan.sourceParameterId(), plan.targets(), snapshot)),
                                    entry(
                                            "target",
                                            bindingResults(plan.targetParameterId(), plan.targets(), snapshot)));
                        },
                        linked(
                                entry(
                                        "sourceParameterId",
                                        plan.sourceParameterId().value()),
                                entry(
                                        "targetParameterId",
                                        plan.targetParameterId().value()),
                                entry(
                                        "targets",
                                        plan.targets().stream()
                                                .map(McpParameterSupport::target)
                                                .toList())));
            }
            case "transfer_morph_clamped" -> {
                only(operation, OP, "sourceParameterId", "targetParameterId", "targets", "invertAfterTransfer");
                final ParameterBindingTransferPlan plan = transferPlan(operation);
                yield bindingWrite(
                        () -> model.parameterBindingBatch().transferMorphClamped(plan),
                        () -> {
                            final Map<ParameterBindingTarget, List<ParameterBinding>> snapshot =
                                    targetBindingsSnapshot(model, plan.targets());
                            return linked(
                                    entry("source", bindingResults(plan.sourceParameterId(), plan.targets(), snapshot)),
                                    entry(
                                            "target",
                                            bindingResults(plan.targetParameterId(), plan.targets(), snapshot)));
                        },
                        linked(
                                entry(
                                        "sourceParameterId",
                                        plan.sourceParameterId().value()),
                                entry(
                                        "targetParameterId",
                                        plan.targetParameterId().value()),
                                entry(
                                        "targets",
                                        plan.targets().stream()
                                                .map(McpParameterSupport::target)
                                                .toList())));
            }
            default -> throw new InputException("Unknown parameter binding operation: " + name);
        };
    }

    // ---- postState & write envelope helpers ---------------------------------

}
