package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpJsonSupport.safeMessage;
import static dev.turboism.plugin.mcp.McpSchemas.*;
import static dev.turboism.plugin.mcp.McpSchemas.entry;
import static dev.turboism.plugin.mcp.McpSchemas.linked;
import static dev.turboism.plugin.mcp.McpSchemas.properties;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterBindingPointId;
import dev.turboism.sdk.cubism.id.ParameterGroupId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.ParameterBindingFamily;
import dev.turboism.sdk.cubism.model.ParameterBindingPoint;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.ParameterBindingTransferPlan;
import dev.turboism.sdk.cubism.model.ParameterDefinition;
import dev.turboism.sdk.cubism.model.ParameterGroup;
import dev.turboism.sdk.cubism.model.ParameterType;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.ui.appearance.NativeLabelColor;
import dev.turboism.sdk.ui.appearance.UiColor;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** MCP parameter and parameter-binding domain backed only by the public Cubism SDK. */
final class McpParameterDomain {

    static final String PARAMETERS_APPLY = "turboism.parameters.apply";
    private static final String CREATE_GROUP = "create_group";
    private static final String GROUP = "groupId";
    private static final String TEMP = "tempId";
    private static final String ID = "id";
    private static final String PARAMETER = "parameterId";
    private static final String CREATE = "create";
    private static final String MANY = "create_many";
    private static final String DEFINITION = "definition";
    private static final String DEFINITIONS = "definitions";
    private static final String TYPE = "type";
    private static final String NORMAL = "normal";
    private static final String REPEAT = "repeat";
    private static final String OP = "operation";
    private static final int ID_LIMIT = 256;
    static final String BINDINGS_APPLY = "turboism.parameter_bindings.apply";
    static final String PARAMETERS_URI = "turboism://active/model/parameters";
    private static final String INCLUDE_PARAMETERS = "includeParameters";
    private static final String PARAMETER_URI_PREFIX = "turboism://active/model/parameters/";
    static final String PARAMETER_URI_TEMPLATE = "turboism://active/model/parameters/{parameterId}";
    static final String BINDINGS_URI_TEMPLATE = "turboism://active/model/parameters/{parameterId}/bindings";

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;
    private final McpLabelStyleSupport labelStyles;

    McpParameterDomain(final CubismFacade cubism, final McpExecutionBridge execution) {
        this(cubism, execution, new McpLabelStyleSupport());
    }

    McpParameterDomain(
            final CubismFacade cubism, final McpExecutionBridge execution, final McpLabelStyleSupport labelStyles) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.execution = Objects.requireNonNull(execution, "execution");
        this.labelStyles = Objects.requireNonNull(labelStyles, "labelStyles");
    }

    McpToolCatalog toolCatalog() {
        return new McpToolCatalog(tools(), (name, arguments) -> toolEnvelope(call(name, arguments)));
    }

    McpResourceCatalog resourceCatalog() {
        return new McpResourceCatalog(resources(), resourceTemplates(), uri -> {
            // Reject foreign URIs before touching activeModel() so downstream catalogs work even with no open model.
            if (uri == null
                    || (!PARAMETERS_URI.equals(McpListQuery.base(uri)) && !uri.startsWith(PARAMETER_URI_PREFIX))) {
                throw new McpResourceCatalog.ResourceNotFound(uri);
            }
            final Map<String, Object> content;
            try {
                content = read(uri);
            } catch (InputException | java.util.NoSuchElementException failure) {
                throw new McpResourceCatalog.ResourceNotFound(uri);
            }
            return List.of(linked(
                    entry("uri", uri),
                    entry("mimeType", "application/json"),
                    entry("text", McpJsonSupport.stringify(content))));
        });
    }

    List<Map<String, Object>> resources() {
        return List.of(linked(
                entry("uri", PARAMETERS_URI),
                entry("name", "Active model parameters"),
                entry("description", "Active model parameters. " + McpListQuery.HELP),
                entry("mimeType", "application/json")));
    }

    List<Map<String, Object>> resourceTemplates() {
        return List.of(
                linked(
                        entry("uriTemplate", PARAMETER_URI_TEMPLATE),
                        entry("name", "Active model parameter"),
                        entry("description", "Actual state for one active-model parameter."),
                        entry("mimeType", "application/json")),
                linked(
                        entry("uriTemplate", BINDINGS_URI_TEMPLATE),
                        entry("name", "Active model parameter bindings"),
                        entry("description", "Actual binding state for one active-model parameter."),
                        entry("mimeType", "application/json")));
    }

    Map<String, Object> read(final String uri) {
        return execution.execute(() -> readOnUi(uri));
    }

    List<Map<String, Object>> tools() {
        return List.of(
                tool(
                        PARAMETERS_APPLY,
                        "Apply parameter operations",
                        "Runs ordered parameter operations against the active Cubism model. Each completed write returns re-read actual state. "
                                + "Set includeParameters=true for a final parameter list. create_many and remove_many retain their native atomic semantics. "
                                + "Use id or parameterId in a flat create or nested definition. Defaults: type=normal, repeat=false. "
                                + "create_group accepts tempId or groupId as a batch alias. Use result.groupId in later calls.",
                        applySchema(parameterOperationSchema(), true),
                        Map.of("readOnlyHint", false, "destructiveHint", true, "idempotentHint", false)),
                tool(
                        BINDINGS_APPLY,
                        "Apply parameter binding operations",
                        "Runs ordered parameter-binding operations against the active Cubism model. Individual blend-shape binding CRUD is rejected; "
                                + "batch transfer_morph_clamped remains available through the native atomic API. "
                                + "invert_all_bindings requires scope=all_target_bindings and reverses every normal keyform binding on the targets, "
                                + "not one parameter. The ambiguous legacy invert operation is rejected.",
                        applySchema(bindingOperationSchema(), false),
                        Map.of("readOnlyHint", false, "destructiveHint", true, "idempotentHint", false)));
    }

    Map<String, Object> call(final String name, final Map<String, Object> arguments) {
        final String toolName = Objects.requireNonNull(name, "name");
        final Map<String, Object> checked = copyObject(Objects.requireNonNull(arguments, "arguments"), "arguments");
        try {
            return switch (toolName) {
                case PARAMETERS_APPLY -> execution.execute(() -> applyParameters(checked));
                case BINDINGS_APPLY -> execution.execute(() -> applyBindings(checked));
                default -> throw new InputException("Unknown MCP parameter-domain tool: " + toolName);
            };
        } catch (java.util.concurrent.CancellationException failure) {
            throw failure;
        } catch (RuntimeException failure) {
            return topLevelFailure(failure);
        }
    }

    private Map<String, Object> readOnUi(final String uri) {
        final String checked = requireText(uri, "uri", 512);
        if (PARAMETERS_URI.equals(McpListQuery.base(checked))) {
            final var query = McpListQuery.parse(checked);
            return query.finish(linked(entry("parameters", parameters(activeModel(), query))));
        }
        if (!checked.startsWith(PARAMETER_URI_PREFIX)) {
            throw new InputException("Unknown MCP parameter resource: " + checked);
        }
        final String suffix = checked.substring(PARAMETER_URI_PREFIX.length());
        final int bindingsMarker = suffix.indexOf("/bindings");
        if (bindingsMarker >= 0) {
            if (!suffix.endsWith("/bindings") || bindingsMarker != suffix.length() - "/bindings".length()) {
                throw new InputException("Invalid parameter bindings resource URI");
            }
            final ParameterId id = parameterId(decodeUriSegment(suffix.substring(0, bindingsMarker)));
            return linked(entry("parameterId", id.value()), entry("bindings", bindings(activeModel(), id)));
        }
        if (suffix.isBlank() || suffix.contains("/")) {
            throw new InputException("Invalid parameter resource URI");
        }
        return parameter(activeModel(), parameterId(decodeUriSegment(suffix)));
    }

    private static String decodeUriSegment(final String value) {
        try {
            final String decoded =
                    java.net.URLDecoder.decode(value.replace("+", "%2B"), java.nio.charset.StandardCharsets.UTF_8);
            if (decoded.contains("/")) throw new InputException("parameterId must be one URI segment");
            return decoded;
        } catch (IllegalArgumentException failure) {
            throw new InputException("parameterId contains invalid percent encoding");
        }
    }

    private Map<String, Object> applyParameters(final Map<String, Object> arguments) {
        validateBatchArguments(arguments, parameterOperationSchema(), true);
        only(arguments, "operations", "stopOnError", INCLUDE_PARAMETERS);
        final boolean includeParameters =
                optionalBoolean(arguments, INCLUDE_PARAMETERS).orElse(false);
        final Map<String, String> aliases = new LinkedHashMap<>();
        final List<Map<String, Object>> operations =
                prepare(array(required(arguments, "operations"), "operations"), aliases);
        final boolean stopOnError = optionalBoolean(arguments, "stopOnError").orElse(false);
        final CubismModel model = activeModel();
        if (!aliases.isEmpty()
                && model.parameterGroups().all().stream()
                        .anyMatch(group -> aliases.containsKey(group.id().value()))) {
            throw new InputException("A group alias conflicts with an existing group ID. Choose a unique alias.");
        }
        final List<Map<String, Object>> results = new ArrayList<>();
        boolean failed = false;
        for (int index = 0; index < operations.size(); index++) {
            if (failed && stopOnError) break;
            final Map<String, Object> operation = operations.get(index);
            try {
                final String alias = (String) operation.remove(TEMP);
                final Object group = operation.get(GROUP);
                if (aliases.containsKey(group)) {
                    final String actual = aliases.get(group);
                    if (actual == null)
                        throw new InputException("The group alias has no successful create_group result");
                    operation.put(GROUP, actual);
                }
                final Map<String, Object> result = applyParameter(model, operation);
                if (alias != null) aliases.put(alias, (String) result.get(GROUP));
                results.add(linked(
                        entry("index", index),
                        entry("operation", operationName(operation)),
                        entry("ok", true),
                        entry("result", result)));
            } catch (java.util.concurrent.CancellationException failure) {
                throw failure;
            } catch (WriteOutcomeUnknownException failure) {
                failed = true;
                results.add(outcomeUnknown(index, operation, failure));
            } catch (RuntimeException failure) {
                failed = true;
                results.add(failure(index, operation, failure));
            }
        }
        final Map<String, Object> output =
                linked(entry("ok", !failed), entry("stopOnError", stopOnError), entry("results", List.copyOf(results)));
        if (!includeParameters) return output;
        // A snapshot failure must preserve completed mutation receipts.
        try {
            output.put("parameters", parameters(model, new McpListQuery(Map.of())));
        } catch (RuntimeException failure) {
            output.put("parameters", null);
            output.put("parameterSnapshotWarning", error(failure));
        }
        return output;
    }

    private Map<String, Object> applyParameter(final CubismModel model, final Map<String, Object> operation) {
        final String name = operationName(operation);
        return switch (name) {
            case "set_value" -> {
                only(operation, "operation", "parameterId", "value");
                final ParameterId id = parameterId(operation);
                final Parameter parameter = model.parameters().find(id);
                final float value = requiredFloat(operation, "value");
                yield parameterWrite(
                        () -> {
                            parameter.setValue(value);
                            return linked(entry("parameterId", id.value()));
                        },
                        identity -> parameter(model, id));
            }
            case "reset_default" -> {
                only(operation, "operation", "parameterId");
                final ParameterId id = parameterId(operation);
                final Parameter parameter = model.parameters().find(id);
                yield parameterWrite(
                        () -> {
                            parameter.resetToDefault();
                            return linked(entry("parameterId", id.value()));
                        },
                        identity -> parameter(model, id));
            }
            case "create" -> {
                only(operation, "operation", "definition", "groupId");
                final ParameterDefinition definition = definition(requiredObject(operation, "definition"));
                final Optional<ParameterGroupId> groupId = optionalGroupId(operation);
                yield parameterWrite(
                        () -> {
                            final Parameter created = groupId.isPresent()
                                    ? model.parameters().create(definition, groupId)
                                    : model.parameters().create(definition);
                            return linked(entry("parameterId", created.id().value()));
                        },
                        identity -> parameter(model, new ParameterId((String) identity.get("parameterId"))));
            }
            case "create_many" -> {
                only(operation, "operation", "definitions", "groupId");
                final List<ParameterDefinition> definitions = definitions(required(operation, "definitions"));
                final Optional<ParameterGroupId> groupId = optionalGroupId(operation);
                yield parameterWrite(
                        () -> {
                            final List<Parameter> created = groupId.isPresent()
                                    ? model.parameters().createMany(definitions, groupId)
                                    : model.parameters().createMany(definitions);
                            return linked(entry(
                                    "parameterIds",
                                    created.stream()
                                            .map(value -> value.id().value())
                                            .toList()));
                        },
                        identity -> linked(entry(
                                "created",
                                parameterIds(identity.get("parameterIds")).stream()
                                        .map(id -> parameter(model, id))
                                        .toList())));
            }
            case "copy" -> {
                only(operation, "operation", "parameterId");
                final ParameterId sourceId = parameterId(operation);
                yield parameterWrite(
                        () -> {
                            final Parameter copied = model.parameters().copy(sourceId);
                            return linked(entry("parameterId", copied.id().value()));
                        },
                        identity -> parameter(model, new ParameterId((String) identity.get("parameterId"))));
            }
            case "update_definition" -> {
                only(operation, "operation", "parameterId", "definition");
                final ParameterId targetId = parameterId(operation);
                final ParameterDefinition definition = definition(requiredObject(operation, "definition"));
                final Parameter parameter = model.parameters().find(targetId);
                yield parameterWrite(
                        () -> {
                            parameter.updateDefinition(definition);
                            return linked(entry("parameterId", definition.id().value()));
                        },
                        identity -> parameter(model, definition.id()));
            }
            case "remove" -> {
                only(operation, "operation", "parameterId");
                final ParameterId id = parameterId(operation);
                yield parameterWrite(
                        () -> {
                            model.parameters().remove(id);
                            return linked(entry("parameterId", id.value()), entry("removed", true));
                        },
                        identity -> identity);
            }
            case "remove_many" -> {
                only(operation, "operation", "parameterIds");
                final List<ParameterId> ids = parameterIds(required(operation, "parameterIds"));
                yield parameterWrite(
                        () -> {
                            model.parameters().removeMany(ids);
                            return linked(
                                    entry(
                                            "parameterIds",
                                            ids.stream().map(ParameterId::value).toList()),
                                    entry("removed", true));
                        },
                        identity -> identity);
            }
            case CREATE_GROUP -> {
                only(
                        operation,
                        "operation",
                        "name",
                        McpLabelStyleSupport.FIELD_LABEL_COLOR,
                        McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR);
                final String groupName = requireText(operation.get("name"), "name", 256);
                final boolean hasLabelColor = operation.containsKey(McpLabelStyleSupport.FIELD_LABEL_COLOR);
                final boolean hasLabelTextColor = operation.containsKey(McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR);
                final NativeLabelColor parsedLabelColor = hasLabelColor
                        ? McpLabelStyleSupport.parseNativeLabelColor(
                                operation.get(McpLabelStyleSupport.FIELD_LABEL_COLOR))
                        : null;
                final Optional<UiColor> parsedTextColor = hasLabelTextColor
                        ? McpLabelStyleSupport.parseOptionalTextColor(
                                operation.get(McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR))
                        : Optional.empty();
                final ParameterGroup created = model.parameterGroups().addGroup(groupName);
                if (hasLabelColor) {
                    created.ui().setNativeLabelColor(parsedLabelColor);
                }
                if (hasLabelTextColor) {
                    labelStyles.applyTextColor(
                            McpLabelStyleSupport.PALETTE_PARAMETER_GROUP,
                            created.id().value(),
                            created.ui().parameterPaletteEntry(),
                            parsedTextColor);
                }
                final LinkedHashMap<String, Object> receipt = linked(
                        entry("groupId", created.id().value()),
                        entry("name", created.name().orElse(groupName)),
                        entry(
                                "parentGroupId",
                                created.parentId().map(ParameterGroupId::value).orElse(null)));
                if (hasLabelColor) {
                    receipt.put(
                            McpLabelStyleSupport.FIELD_LABEL_COLOR,
                            McpLabelStyleSupport.safeReadNativeLabelColor(
                                    () -> created.ui().nativeLabelColor()));
                }
                if (hasLabelTextColor) {
                    receipt.put(
                            McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR,
                            McpLabelStyleSupport.safeReadTextColor(
                                    () -> created.ui().parameterPaletteEntry()));
                }
                receipt.put("outcome", "APPLIED");
                receipt.put("retryable", false);
                yield receipt;
            }
            case "set_group_label_color" -> {
                only(
                        operation,
                        "operation",
                        "groupId",
                        McpLabelStyleSupport.FIELD_LABEL_COLOR,
                        McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR);
                final boolean hasLabelColor = operation.containsKey(McpLabelStyleSupport.FIELD_LABEL_COLOR);
                final boolean hasLabelTextColor = operation.containsKey(McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR);
                if (!hasLabelColor && !hasLabelTextColor) {
                    throw new InputException("set_group_label_color requires labelColor or labelTextColor");
                }
                final ParameterGroupId groupId =
                        new ParameterGroupId(requireText(operation.get("groupId"), "groupId", 256));
                final NativeLabelColor parsedLabelColor = hasLabelColor
                        ? McpLabelStyleSupport.parseNativeLabelColor(
                                operation.get(McpLabelStyleSupport.FIELD_LABEL_COLOR))
                        : null;
                final Optional<UiColor> parsedTextColor = hasLabelTextColor
                        ? McpLabelStyleSupport.parseOptionalTextColor(
                                operation.get(McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR))
                        : Optional.empty();
                final ParameterGroup group = model.parameterGroups().find(groupId);
                if (hasLabelColor) {
                    group.ui().setNativeLabelColor(parsedLabelColor);
                }
                if (hasLabelTextColor) {
                    labelStyles.applyTextColor(
                            McpLabelStyleSupport.PALETTE_PARAMETER_GROUP,
                            groupId.value(),
                            group.ui().parameterPaletteEntry(),
                            parsedTextColor);
                }
                final LinkedHashMap<String, Object> receipt = linked(entry("groupId", groupId.value()));
                if (hasLabelColor) {
                    receipt.put(
                            McpLabelStyleSupport.FIELD_LABEL_COLOR,
                            McpLabelStyleSupport.safeReadNativeLabelColor(
                                    () -> group.ui().nativeLabelColor()));
                }
                if (hasLabelTextColor) {
                    receipt.put(
                            McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR,
                            McpLabelStyleSupport.safeReadTextColor(
                                    () -> group.ui().parameterPaletteEntry()));
                }
                receipt.put("outcome", "APPLIED");
                receipt.put("retryable", false);
                yield receipt;
            }
            case "set_parameter_label_text_color" -> {
                only(operation, "operation", "parameterId", McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR);
                if (!operation.containsKey(McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR)) {
                    throw new InputException("set_parameter_label_text_color requires labelTextColor");
                }
                final ParameterId paramId = parameterId(operation);
                final Optional<UiColor> parsedTextColor = McpLabelStyleSupport.parseOptionalTextColor(
                        operation.get(McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR));
                final Parameter parameter = model.parameters().find(paramId);
                labelStyles.applyTextColor(
                        McpLabelStyleSupport.PALETTE_PARAMETER,
                        paramId.value(),
                        parameter.ui().parameterPaletteEntry(),
                        parsedTextColor);
                yield linked(
                        entry("parameterId", paramId.value()),
                        entry(
                                McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR,
                                McpLabelStyleSupport.safeReadTextColor(
                                        () -> parameter.ui().parameterPaletteEntry())),
                        entry("outcome", "APPLIED"),
                        entry("retryable", false));
            }
            case "rename_group" -> {
                only(operation, "operation", "groupId", "name");
                final ParameterGroupId groupId =
                        new ParameterGroupId(requireText(operation.get("groupId"), "groupId", 256));
                final String groupName = requireText(operation.get("name"), "name", 256);
                model.parameterGroups().find(groupId).rename(groupName);
                yield linked(
                        entry("groupId", groupId.value()),
                        entry("name", groupName),
                        entry("outcome", "APPLIED"),
                        entry("retryable", false));
            }
            case "delete_group" -> {
                only(operation, "operation", "groupId");
                final ParameterGroupId groupId =
                        new ParameterGroupId(requireText(operation.get("groupId"), "groupId", 256));
                model.parameterGroups().removeGroup(groupId);
                yield linked(
                        entry("groupId", groupId.value()),
                        entry("removed", true),
                        entry("outcome", "APPLIED"),
                        entry("retryable", false));
            }
            case "move_to_group" -> {
                only(operation, "operation", "parameterId", "groupId");
                final ParameterId paramId = parameterId(operation);
                final ParameterGroupId groupId =
                        new ParameterGroupId(requireText(operation.get("groupId"), "groupId", 256));
                model.parameterGroups().moveParameter(paramId, groupId);
                yield linked(
                        entry("parameterId", paramId.value()),
                        entry("groupId", groupId.value()),
                        entry("outcome", "APPLIED"),
                        entry("retryable", false));
            }
            case "combine" -> {
                only(operation, "operation", "parameterIdA", "parameterIdB");
                final ParameterId idA = parameterId(requireText(operation.get("parameterIdA"), "parameterIdA", 256));
                final ParameterId idB = parameterId(requireText(operation.get("parameterIdB"), "parameterIdB", 256));
                model.parameters().find(idA).combineWith(idB);
                yield linked(
                        entry("parameterIdA", idA.value()),
                        entry("parameterIdB", idB.value()),
                        entry("combined", true),
                        entry("outcome", "APPLIED"),
                        entry("retryable", false));
            }
            case "uncombine" -> {
                only(operation, "operation", "parameterId");
                final ParameterId paramId = parameterId(operation);
                model.parameters().find(paramId).uncombine();
                yield linked(
                        entry("parameterId", paramId.value()),
                        entry("combined", false),
                        entry("outcome", "APPLIED"),
                        entry("retryable", false));
            }
            default -> throw new InputException("Unknown parameter operation: " + name);
        };
    }

    private Map<String, Object> applyBindings(final Map<String, Object> arguments) {
        validateBatchArguments(arguments, bindingOperationSchema(), false);
        only(arguments, "operations", "stopOnError");
        final List<Object> operations = array(required(arguments, "operations"), "operations");
        final boolean stopOnError = optionalBoolean(arguments, "stopOnError").orElse(false);
        final CubismModel model = activeModel();
        final List<Map<String, Object>> results = new ArrayList<>();
        boolean failed = false;
        for (int index = 0; index < operations.size(); index++) {
            if (failed && stopOnError) break;
            final Map<String, Object> operation = copyObject(operations.get(index), "operations[" + index + "]");
            try {
                results.add(linked(
                        entry("index", index),
                        entry("operation", operationName(operation)),
                        entry("ok", true),
                        entry("result", applyBinding(model, operation))));
            } catch (java.util.concurrent.CancellationException failure) {
                throw failure;
            } catch (WriteOutcomeUnknownException failure) {
                failed = true;
                results.add(outcomeUnknown(index, operation, failure));
            } catch (RuntimeException failure) {
                failed = true;
                results.add(failure(index, operation, failure));
            }
        }
        return linked(entry("ok", !failed), entry("stopOnError", stopOnError), entry("results", List.copyOf(results)));
    }

    private Map<String, Object> applyBinding(final CubismModel model, final Map<String, Object> operation) {
        final String name = operationName(operation);
        return switch (name) {
            case "bind" -> {
                only(operation, "operation", "parameterId", "target", "points");
                final ParameterId parameterId = parameterId(operation);
                rejectBlendShapeCrud(model, parameterId);
                final ParameterBindingTarget target = target(requiredObject(operation, "target"));
                final List<ParameterBindingPoint> points = points(required(operation, "points"));
                yield bindingWrite(
                        () -> model.parameterBindings(parameterId).bind(target, points),
                        () -> bindingResult(model, parameterId, target),
                        linked(entry("parameterId", parameterId.value()), entry("target", target(target))));
            }
            case "create_point" -> {
                only(operation, "operation", "parameterId", "target", "point");
                final ParameterId parameterId = parameterId(operation);
                rejectBlendShapeCrud(model, parameterId);
                final ParameterBindingTarget target = target(requiredObject(operation, "target"));
                final ParameterBindingPoint point = point(requiredObject(operation, "point"));
                yield bindingWrite(
                        () -> model.parameterBindings(parameterId).createPoint(target, point),
                        () -> bindingResult(model, parameterId, target),
                        linked(entry("parameterId", parameterId.value()), entry("target", target(target))));
            }
            case "move_point" -> {
                only(operation, "operation", "parameterId", "target", "pointId", "value");
                final ParameterId parameterId = parameterId(operation);
                rejectBlendShapeCrud(model, parameterId);
                final ParameterBindingTarget target = target(requiredObject(operation, "target"));
                final ParameterBindingPointId pointId = pointId(operation);
                final float value = requiredFloat(operation, "value");
                yield bindingWrite(
                        () -> model.parameterBindings(parameterId).movePoint(target, pointId, value),
                        () -> bindingResult(model, parameterId, target),
                        linked(entry("parameterId", parameterId.value()), entry("target", target(target))));
            }
            case "delete_point" -> {
                only(operation, "operation", "parameterId", "target", "pointId");
                final ParameterId parameterId = parameterId(operation);
                rejectBlendShapeCrud(model, parameterId);
                final ParameterBindingTarget target = target(requiredObject(operation, "target"));
                final ParameterBindingPointId pointId = pointId(operation);
                yield bindingWrite(
                        () -> model.parameterBindings(parameterId).deletePoint(target, pointId),
                        () -> bindingResult(model, parameterId, target),
                        linked(entry("parameterId", parameterId.value()), entry("target", target(target))));
            }
            case "unbind" -> {
                only(operation, "operation", "parameterId", "target");
                final ParameterId parameterId = parameterId(operation);
                rejectBlendShapeCrud(model, parameterId);
                final ParameterBindingTarget target = target(requiredObject(operation, "target"));
                yield bindingWrite(
                        () -> model.parameterBindings(parameterId).unbind(target),
                        () -> bindingResult(model, parameterId, target),
                        linked(entry("parameterId", parameterId.value()), entry("target", target(target))));
            }
            case "invert_all_bindings" -> {
                only(operation, "operation", "scope", "targets");
                final List<ParameterBindingTarget> targets = targets(required(operation, "targets"));
                // Observe the complete normal-keyform scope before submitting the native batch.
                final List<Map<String, Object>> before = allTargetBindings(model, targets);
                final Map<String, Object> identity = linked(
                        entry("scope", "all_target_bindings"),
                        entry(
                                "targets",
                                targets.stream().map(McpParameterDomain::target).toList()),
                        entry(
                                "affectedParameterIds",
                                before.stream()
                                        .map(binding -> (String) binding.get("parameterId"))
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
                only(
                        operation,
                        "operation",
                        "sourceParameterId",
                        "targetParameterId",
                        "targets",
                        "invertAfterTransfer");
                final ParameterBindingTransferPlan plan = transferPlan(operation);
                yield bindingWrite(
                        () -> {
                            if ("transfer".equals(name)) {
                                model.parameterBindingBatch().transfer(plan);
                            } else {
                                model.parameterBindingBatch().transferClamped(plan);
                            }
                        },
                        () -> linked(
                                entry("source", bindingResults(model, plan.sourceParameterId(), plan.targets())),
                                entry("target", bindingResults(model, plan.targetParameterId(), plan.targets()))),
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
                                                .map(McpParameterDomain::target)
                                                .toList())));
            }
            case "transfer_morph_clamped" -> {
                only(
                        operation,
                        "operation",
                        "sourceParameterId",
                        "targetParameterId",
                        "targets",
                        "invertAfterTransfer");
                final ParameterBindingTransferPlan plan = transferPlan(operation);
                yield bindingWrite(
                        () -> model.parameterBindingBatch().transferMorphClamped(plan),
                        () -> linked(
                                entry("source", bindingResults(model, plan.sourceParameterId(), plan.targets())),
                                entry("target", bindingResults(model, plan.targetParameterId(), plan.targets()))),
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
                                                .map(McpParameterDomain::target)
                                                .toList())));
            }
            default -> throw new InputException("Unknown parameter binding operation: " + name);
        };
    }

    private static List<Map<String, Object>> allTargetBindings(
            final CubismModel model, final List<ParameterBindingTarget> targets) {
        final java.util.Set<ParameterBindingTarget> selected = java.util.Set.copyOf(targets);
        final List<Map<String, Object>> bindings = new ArrayList<>();
        for (Parameter parameter : model.parameters().all()) {
            if (parameter.isBlendShape()) continue;
            for (ParameterBinding binding : parameter.getParameterBindings()) {
                if (binding.family() == ParameterBindingFamily.KEYFORM_GRID && selected.contains(binding.target())) {
                    bindings.add(binding(binding));
                }
            }
        }
        return List.copyOf(bindings);
    }

    private static void validateBatchArguments(
            final Map<String, Object> arguments, final Map<String, Object> operationSchema, final boolean parameters) {
        if (!McpJsonSchema.validates(arguments, applySchema(operationSchema, parameters))) {
            throw new InputException(
                    "Batch arguments must match the declared inputSchema before any operation is applied");
        }
    }

    private CubismModel activeModel() {
        return cubism.model().active();
    }

    private static void rejectBlendShapeCrud(final CubismModel model, final ParameterId id) {
        if (model.parameters().find(id).isBlendShape()) {
            throw new InputException(
                    "Individual blend_shape binding CRUD is not supported; use transfer_morph_clamped");
        }
    }

    private static Map<String, Object> toolEnvelope(final Map<String, Object> output) {
        final Map<String, Object> safe = McpJsonSupport.encodable(output);
        final boolean error = !Boolean.TRUE.equals(safe.get("ok"));
        return linked(
                entry("content", List.of(linked(entry("type", "text"), entry("text", Json.stringify(safe))))),
                entry("structuredContent", safe),
                entry("isError", error));
    }

    private static Map<String, Object> parameterWrite(
            final java.util.function.Supplier<Map<String, Object>> write,
            final java.util.function.Function<Map<String, Object>, Map<String, Object>> readback) {
        final Map<String, Object> identity;
        try {
            identity = write.get();
        } catch (java.util.concurrent.CancellationException failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new WriteOutcomeUnknownException(failure);
        }
        try {
            final LinkedHashMap<String, Object> result = new LinkedHashMap<>(readback.apply(identity));
            result.put("outcome", WriteOutcome.APPLIED.name());
            result.put("retryable", false);
            return result;
        } catch (RuntimeException failure) {
            final LinkedHashMap<String, Object> result = new LinkedHashMap<>(identity);
            result.put("outcome", WriteOutcome.APPLIED_WITH_READBACK_WARNING.name());
            result.put("retryable", false);
            result.put("readbackWarning", error(failure));
            result.put("diagnosticId", java.util.UUID.randomUUID().toString());
            return result;
        }
    }

    private static Map<String, Object> bindingWrite(
            final Runnable write,
            final java.util.function.Supplier<Map<String, Object>> readback,
            final Map<String, Object> identity) {
        try {
            write.run();
        } catch (RuntimeException failure) {
            throw new WriteOutcomeUnknownException(failure);
        }
        try {
            return bindingWriteResult(WriteOutcome.APPLIED, readback.get(), null);
        } catch (RuntimeException failure) {
            return bindingWriteResult(WriteOutcome.APPLIED_WITH_READBACK_WARNING, identity, failure);
        }
    }

    private static Map<String, Object> bindingWriteResult(
            final WriteOutcome outcome, final Map<String, Object> readback, final RuntimeException readbackFailure) {
        final LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        result.put("outcome", outcome.name());
        result.put("retryable", false);
        result.put("canonicalPointIds", readbackFailure == null ? canonicalPointIds(readback) : null);
        result.putAll(readback);
        if (readbackFailure != null) {
            result.put("readbackWarning", error(readbackFailure));
            result.put("diagnosticId", java.util.UUID.randomUUID().toString());
        }
        return result;
    }

    private static List<String> canonicalPointIds(final Object value) {
        final java.util.LinkedHashSet<String> result = new java.util.LinkedHashSet<>();
        collectCanonicalPointIds(value, result);
        return List.copyOf(result);
    }

    private static void collectCanonicalPointIds(final Object value, final java.util.Set<String> result) {
        if (value instanceof Map<?, ?> object) {
            final Object points = object.get("points");
            if (points instanceof List<?> list) {
                for (Object point : list) {
                    if (point instanceof Map<?, ?> pointObject && pointObject.get("id") instanceof String id) {
                        result.add(id);
                    }
                }
            }
            for (Object nested : object.values()) collectCanonicalPointIds(nested, result);
        } else if (value instanceof List<?> list) {
            for (Object nested : list) collectCanonicalPointIds(nested, result);
        }
    }

    private static Map<String, Object> outcomeUnknown(
            final int index, final Map<String, Object> operation, final WriteOutcomeUnknownException failure) {
        final RuntimeException cause = (RuntimeException) failure.getCause();
        return linked(
                entry("index", index),
                entry("operation", operation.get("operation")),
                entry("ok", false),
                entry(
                        "error",
                        linked(
                                entry("code", WriteOutcome.OUTCOME_UNKNOWN.name()),
                                entry("message", safeMessage(cause)),
                                entry("outcome", WriteOutcome.OUTCOME_UNKNOWN.name()),
                                entry("retryable", false),
                                entry("canonicalPointIds", null),
                                entry(
                                        "diagnosticId",
                                        java.util.UUID.randomUUID().toString()))));
    }

    private static Map<String, Object> failure(
            final int index, final Map<String, Object> operation, final RuntimeException failure) {
        return linked(
                entry("index", index),
                entry("operation", operation.get("operation")),
                entry("ok", false),
                entry("error", error(failure)));
    }

    private static Map<String, Object> topLevelFailure(final RuntimeException failure) {
        return linked(entry("ok", false), entry("error", error(failure)));
    }

    private static Map<String, Object> error(final RuntimeException failure) {
        return linked(entry("code", errorCode(failure)), entry("message", safeMessage(failure)));
    }

    private static String errorCode(final RuntimeException failure) {
        if (failure instanceof InputException) return "INVALID_ARGUMENT";
        if (failure instanceof CubismPermissionException || failure instanceof SecurityException) {
            return "PERMISSION_DENIED";
        }
        if (failure instanceof UnsupportedOperationException) return "UNAVAILABLE";
        if (failure instanceof McpExecutionBridge.ExecutionFailure
                && safeMessage(failure).toLowerCase(Locale.ROOT).contains("timed out")) {
            return "TIMEOUT";
        }
        return "FAILED";
    }

    private static Map<String, Object> parameter(final CubismModel model, final ParameterId id) {
        return parameter(
                model.parameters().find(id), model.parameterDefinitions().find(id));
    }

    private static Map<String, Object> parameter(final Parameter value, final ParameterDefinition definition) {
        return linked(
                entry("id", value.id().value()),
                entry("name", definition.name()),
                entry("value", value.getValue()),
                entry("minimumValue", value.getMinimumValue()),
                entry("defaultValue", value.getDefaultValue()),
                entry("maximumValue", value.getMaximumValue()),
                entry("type", definition.type().name().toLowerCase(Locale.ROOT)),
                entry("repeat", definition.repeat()));
    }

    private static List<Map<String, Object>> parameters(final CubismModel model, final McpListQuery query) {
        final List<Parameter> values = model.parameters().all();
        final Map<ParameterId, ParameterDefinition> definitions = new LinkedHashMap<>();
        for (ParameterDefinition definition : model.parameterDefinitions().all()) {
            definitions.putIfAbsent(definition.id(), definition);
        }
        final Map<ParameterId, Parameter> firstById = new LinkedHashMap<>();
        final List<Map<String, Object>> result = new ArrayList<>();
        for (Parameter value : values) {
            final ParameterId id = value.id();
            final ParameterDefinition definition = definitions.get(id);
            if (definition == null) {
                throw new java.util.NoSuchElementException("Parameter definition is absent: " + id.value());
            }
            // Preserve the existing first-match lookup semantics for duplicate IDs.
            final Parameter first = firstById.computeIfAbsent(id, ignored -> value);
            if (query.accept(id.value(), definition.name())) result.add(parameter(first, definition));
        }
        return List.copyOf(result);
    }

    private static List<Map<String, Object>> bindings(final CubismModel model, final ParameterId id) {
        return model.parameters().find(id).getParameterBindings().stream()
                .map(McpParameterDomain::binding)
                .toList();
    }

    private static Map<String, Object> bindingResult(
            final CubismModel model, final ParameterId parameterId, final ParameterBindingTarget target) {
        final Map<String, Object> binding = model.parameters().find(parameterId).getParameterBindings().stream()
                .filter(value -> value.target().equals(target))
                .findFirst()
                .map(McpParameterDomain::binding)
                .orElse(null);
        return linked(
                entry("parameterId", parameterId.value()),
                entry("target", target(target)),
                entry("bound", binding != null),
                entry("binding", binding));
    }

    private static Map<String, Object> bindingResults(
            final CubismModel model, final ParameterId parameterId, final List<ParameterBindingTarget> targets) {
        return linked(
                entry("parameterId", parameterId.value()),
                entry(
                        "bindings",
                        targets.stream()
                                .map(target -> bindingResult(model, parameterId, target))
                                .toList()));
    }

    private static Map<String, Object> binding(final ParameterBinding value) {
        return linked(
                entry("parameterId", value.parameterId().value()),
                entry("target", target(value.target())),
                entry("family", value.family().name().toLowerCase(Locale.ROOT)),
                entry(
                        "points",
                        value.points().stream().map(McpParameterDomain::point).toList()));
    }

    private static Map<String, Object> target(final ParameterBindingTarget value) {
        return linked(entry("type", value.type().name().toLowerCase(Locale.ROOT)), entry("id", value.id()));
    }

    private static Map<String, Object> point(final ParameterBindingPoint value) {
        return linked(entry("id", value.id().value()), entry("value", value.value()));
    }

    private static String operationName(final Map<String, Object> operation) {
        return requireText(operation.get("operation"), "operation", 64).toLowerCase(Locale.ROOT);
    }

    private static ParameterId parameterId(final Map<String, Object> values) {
        return parameterId(requireText(values.get("parameterId"), "parameterId", 256));
    }

    private static ParameterId parameterId(final String value) {
        return new ParameterId(requireText(value, "parameterId", 256));
    }

    private static Optional<ParameterGroupId> optionalGroupId(final Map<String, Object> values) {
        if (!values.containsKey("groupId") || values.get("groupId") == null) return Optional.empty();
        return Optional.of(new ParameterGroupId(requireText(values.get("groupId"), "groupId", 256)));
    }

    private static ParameterBindingPointId pointId(final Map<String, Object> values) {
        return new ParameterBindingPointId(requireText(values.get("pointId"), "pointId", 256));
    }

    private static List<Map<String, Object>> prepare(final List<Object> input, final Map<String, String> aliases) {
        final List<Map<String, Object>> batch = new ArrayList<>();
        final java.util.Set<String> references = new java.util.HashSet<>();
        final java.util.Set<String> created = new java.util.HashSet<>();
        for (Object item : input) {
            final Map<String, Object> op = copyObject(item, OP);
            try {
                final String action = operationName(op);
                if (CREATE_GROUP.equals(action)) {
                    requireText(op.get("name"), "name", ID_LIMIT);
                    final Object alias = op.containsKey(TEMP) ? op.get(TEMP) : op.remove(GROUP);
                    if (alias != null) {
                        final String key = requireText(alias, TEMP, ID_LIMIT);
                        if (aliases.containsKey(key) || references.contains(key)) {
                            throw new InputException("Declare each group alias once before use");
                        }
                        aliases.put(key, null);
                        op.put(TEMP, key);
                    }
                } else if (op.containsKey(GROUP)) {
                    final String key = requireText(op.get(GROUP), GROUP, ID_LIMIT);
                    references.add(key);
                    op.put(GROUP, key);
                }
                if (op.containsKey(McpLabelStyleSupport.FIELD_LABEL_COLOR)) {
                    McpLabelStyleSupport.parseNativeLabelColor(op.get(McpLabelStyleSupport.FIELD_LABEL_COLOR));
                }
                if (op.containsKey(McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR)) {
                    McpLabelStyleSupport.parseOptionalTextColor(op.get(McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR));
                }
                switch (action) {
                    case CREATE -> {
                        final Map<String, Object> fields;
                        if (op.containsKey(DEFINITION)) {
                            fields = requiredObject(op, DEFINITION);
                        } else {
                            fields = new LinkedHashMap<>(op);
                            fields.remove(OP);
                            fields.remove(GROUP);
                            op.keySet().removeAll(fields.keySet());
                        }
                        op.put(DEFINITION, prepareDefinition(fields, created));
                    }
                    case MANY -> {
                        final List<Map<String, Object>> definitions = new ArrayList<>();
                        for (Object value : array(op.get(DEFINITIONS), DEFINITIONS)) {
                            definitions.add(prepareDefinition(copyObject(value, DEFINITION), created));
                        }
                        op.put(DEFINITIONS, definitions);
                    }
                    case "remove" -> created.remove(op.get(PARAMETER));
                    case "remove_many" -> created.removeAll(array(op.get("parameterIds"), "parameterIds"));
                    case "update_definition" -> {
                        final ParameterDefinition replacement = definition(requiredObject(op, DEFINITION));
                        if (created.remove(op.get(PARAMETER)))
                            created.add(replacement.id().value());
                    }
                }
            } catch (InputException | IllegalArgumentException failure) {
                throw new InputException(
                        "operations[" + batch.size() + "]: " + safeMessage(failure) + ". No operation was submitted.");
            }
            batch.add(op);
        }
        return batch;
    }

    private static Map<String, Object> prepareDefinition(
            final Map<String, Object> fields, final java.util.Set<String> created) {
        if (fields.containsKey(PARAMETER)) fields.put(ID, fields.remove(PARAMETER));
        fields.putIfAbsent(TYPE, NORMAL);
        fields.putIfAbsent(REPEAT, false);
        if (!created.add(definition(fields).id().value()))
            throw new InputException("Duplicate parameter ID in create operations");
        return fields;
    }

    private static ParameterDefinition definition(final Map<String, Object> values) {
        only(values, "id", "name", "minimumValue", "defaultValue", "maximumValue", "type", "repeat");
        final String type =
                requireText(values.get("type"), "definition.type", 64).toLowerCase(Locale.ROOT);
        final ParameterType parameterType =
                switch (type) {
                    case "normal" -> ParameterType.NORMAL;
                    case "blend_shape" -> ParameterType.BLEND_SHAPE;
                    default -> throw new InputException("definition.type must be normal or blend_shape");
                };
        return new ParameterDefinition(
                parameterId(requireText(values.get("id"), "definition.id", 256)),
                requireText(values.get("name"), "definition.name", 256),
                requiredFloat(values, "minimumValue"),
                requiredFloat(values, "defaultValue"),
                requiredFloat(values, "maximumValue"),
                parameterType,
                requiredBoolean(values, "repeat"));
    }

    private static List<ParameterDefinition> definitions(final Object value) {
        return array(value, "definitions").stream()
                .map(item -> definition(copyObject(item, "definition")))
                .toList();
    }

    private static List<ParameterId> parameterIds(final Object value) {
        return array(value, "parameterIds").stream()
                .map(item -> parameterId(requireText(item, "parameterIds[]", 256)))
                .toList();
    }

    private static ParameterBindingTarget target(final Map<String, Object> values) {
        only(values, "type", "id");
        final String id = requireText(values.get("id"), "target.id", 256);
        return switch (requireText(values.get("type"), "target.type", 64).toLowerCase(Locale.ROOT)) {
            case "art_mesh" -> ParameterBindingTarget.artMesh(new ArtMeshId(id));
            case "warp_deformer" -> ParameterBindingTarget.warpDeformer(new DeformerId(id));
            case "rotation_deformer" -> ParameterBindingTarget.rotationDeformer(new DeformerId(id));
            default -> throw new InputException("target.type must be art_mesh, warp_deformer, or rotation_deformer");
        };
    }

    private static List<ParameterBindingTarget> targets(final Object value) {
        return array(value, "targets").stream()
                .map(item -> target(copyObject(item, "target")))
                .toList();
    }

    private static ParameterBindingPoint point(final Map<String, Object> values) {
        only(values, "id", "value");
        final String provisionalId = values.containsKey("id")
                ? requireText(values.get("id"), "point.id", 256)
                : "provisional:" + java.util.UUID.randomUUID();
        return new ParameterBindingPoint(new ParameterBindingPointId(provisionalId), requiredFloat(values, "value"));
    }

    private static List<ParameterBindingPoint> points(final Object value) {
        return array(value, "points").stream()
                .map(item -> point(copyObject(item, "point")))
                .toList();
    }

    private static ParameterBindingTransferPlan transferPlan(final Map<String, Object> values) {
        return new ParameterBindingTransferPlan(
                new ParameterId(requireText(values.get("sourceParameterId"), "sourceParameterId", 256)),
                new ParameterId(requireText(values.get("targetParameterId"), "targetParameterId", 256)),
                targets(required(values, "targets")),
                optionalBoolean(values, "invertAfterTransfer").orElse(false));
    }

    private static Map<String, Object> applySchema(
            final Map<String, Object> operationSchema, final boolean parameters) {
        final var fields = properties(
                entry(
                        "operations",
                        linked(entry("type", "array"), entry("minItems", 1), entry("items", operationSchema))),
                entry("stopOnError", booleanSchema()));
        if (parameters) fields.put(INCLUDE_PARAMETERS, booleanSchema());
        return object(fields, List.of("operations"));
    }

    private static Map<String, Object> parameterOperationSchema() {
        return oneOf(
                parameterOperation(
                        "set_value",
                        properties(entry("parameterId", stringSchema()), entry("value", Map.of("type", "number"))),
                        List.of("parameterId", "value")),
                parameterOperation(
                        "reset_default", properties(entry("parameterId", stringSchema())), List.of("parameterId")),
                parameterOperation(
                        "create",
                        properties(entry(DEFINITION, creationSchema()), entry(GROUP, stringSchema())),
                        List.of("definition")),
                creationVariant(ID, true),
                creationVariant(PARAMETER, true),
                parameterOperation(
                        "create_many",
                        properties(
                                entry(DEFINITIONS, arraySchema(creationSchema(), 1)), entry("groupId", stringSchema())),
                        List.of("definitions")),
                parameterOperation(
                        "copy",
                        properties(
                                entry(
                                        "parameterId",
                                        linked(
                                                entry("type", "string"),
                                                entry("minLength", 1),
                                                entry("maxLength", 256),
                                                entry(
                                                        "description",
                                                        "Source Parameter ID. Cubism generates the copied Parameter ID returned by the service.")))),
                        List.of("parameterId")),
                parameterOperation(
                        "update_definition",
                        properties(entry("parameterId", stringSchema()), entry("definition", definitionSchema())),
                        List.of("parameterId", "definition")),
                parameterOperation("remove", properties(entry("parameterId", stringSchema())), List.of("parameterId")),
                parameterOperation(
                        "remove_many",
                        properties(entry("parameterIds", arraySchema(stringSchema(), 1))),
                        List.of("parameterIds")),
                groupVariant(GROUP, List.of("name")),
                groupVariant(TEMP, List.of("name", TEMP)),
                parameterOperation(
                        "set_group_label_color",
                        properties(
                                entry("groupId", stringSchema()),
                                entry(
                                        McpLabelStyleSupport.FIELD_LABEL_COLOR,
                                        McpLabelStyleSupport.labelColorInputSchema()),
                                entry(
                                        McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR,
                                        McpLabelStyleSupport.labelTextColorInputSchema())),
                        List.of("groupId")),
                parameterOperation(
                        "set_parameter_label_text_color",
                        properties(
                                entry("parameterId", stringSchema()),
                                entry(
                                        McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR,
                                        McpLabelStyleSupport.labelTextColorInputSchema())),
                        List.of("parameterId", McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR)),
                parameterOperation(
                        "rename_group",
                        properties(entry("groupId", stringSchema()), entry("name", stringSchema())),
                        List.of("groupId", "name")),
                parameterOperation("delete_group", properties(entry("groupId", stringSchema())), List.of("groupId")),
                parameterOperation(
                        "move_to_group",
                        properties(entry("parameterId", stringSchema()), entry("groupId", stringSchema())),
                        List.of("parameterId", "groupId")),
                parameterOperation(
                        "combine",
                        properties(entry("parameterIdA", stringSchema()), entry("parameterIdB", stringSchema())),
                        List.of("parameterIdA", "parameterIdB")),
                parameterOperation(
                        "uncombine", properties(entry("parameterId", stringSchema())), List.of("parameterId")));
    }

    private static Map<String, Object> parameterOperation(
            final String operation, final Map<String, Object> operationProperties, final List<String> required) {
        final LinkedHashMap<String, Object> properties =
                new LinkedHashMap<>(linked(entry("operation", enumSchema(List.of(operation)))));
        properties.putAll(operationProperties);
        final ArrayList<String> requiredFields = new ArrayList<>();
        requiredFields.add("operation");
        requiredFields.addAll(required);
        return object(properties, List.copyOf(requiredFields));
    }

    private static Map<String, Object> bindingOperationSchema() {
        return oneOf(
                bindingOperation(
                        "bind",
                        properties(
                                entry("parameterId", stringSchema()),
                                entry("target", targetSchema()),
                                entry("points", arraySchema(pointSchema(), 1))),
                        List.of("parameterId", "target", "points")),
                bindingOperation(
                        "create_point",
                        properties(
                                entry("parameterId", stringSchema()),
                                entry("target", targetSchema()),
                                entry("point", pointSchema())),
                        List.of("parameterId", "target", "point")),
                bindingOperation(
                        "move_point",
                        properties(
                                entry("parameterId", stringSchema()),
                                entry("target", targetSchema()),
                                entry("pointId", canonicalPointIdSchema()),
                                entry("value", Map.of("type", "number"))),
                        List.of("parameterId", "target", "pointId", "value")),
                bindingOperation(
                        "delete_point",
                        properties(
                                entry("parameterId", stringSchema()),
                                entry("target", targetSchema()),
                                entry("pointId", canonicalPointIdSchema())),
                        List.of("parameterId", "target", "pointId")),
                bindingOperation(
                        "unbind",
                        properties(entry("parameterId", stringSchema()), entry("target", targetSchema())),
                        List.of("parameterId", "target")),
                bindingOperation(
                        "invert_all_bindings",
                        properties(
                                entry("scope", enumSchema(List.of("all_target_bindings"))),
                                entry("targets", arraySchema(targetSchema(), 1))),
                        List.of("scope", "targets")),
                transferOperation("transfer"),
                transferOperation("transfer_clamped"),
                transferOperation("transfer_morph_clamped"));
    }

    private static Map<String, Object> bindingOperation(
            final String operation, final Map<String, Object> operationProperties, final List<String> required) {
        return parameterOperation(operation, operationProperties, required);
    }

    private static Map<String, Object> transferOperation(final String operation) {
        return bindingOperation(
                operation,
                properties(
                        entry("sourceParameterId", stringSchema()),
                        entry("targetParameterId", stringSchema()),
                        entry("targets", arraySchema(targetSchema(), 1)),
                        entry("invertAfterTransfer", Map.of("type", "boolean"))),
                List.of("sourceParameterId", "targetParameterId", "targets"));
    }

    private static Map<String, Object> groupVariant(final String alias, final List<String> required) {
        return parameterOperation(
                CREATE_GROUP,
                properties(
                        entry("name", stringSchema()),
                        entry(alias, stringSchema()),
                        entry(McpLabelStyleSupport.FIELD_LABEL_COLOR, McpLabelStyleSupport.labelColorInputSchema()),
                        entry(
                                McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR,
                                McpLabelStyleSupport.labelTextColorInputSchema())),
                required);
    }

    private static Map<String, Object> creationSchema() {
        return oneOf(creationVariant(ID, false), creationVariant(PARAMETER, false));
    }

    private static Map<String, Object> creationVariant(final String key, final boolean flat) {
        final Map<String, Object> fields = definitionFields(key);
        final List<String> required = List.of(key, "name", "minimumValue", "defaultValue", "maximumValue");
        if (!flat) return object(fields, required);
        fields.put(GROUP, stringSchema());
        return parameterOperation(CREATE, fields, required);
    }

    private static Map<String, Object> definitionSchema() {
        return object(
                definitionFields(ID),
                List.of("id", "name", "minimumValue", "defaultValue", "maximumValue", "type", "repeat"));
    }

    private static Map<String, Object> definitionFields(final String key) {
        return new LinkedHashMap<>(properties(
                entry(key, stringSchema()),
                entry("name", stringSchema()),
                entry("minimumValue", Map.of("type", "number")),
                entry("defaultValue", Map.of("type", "number")),
                entry("maximumValue", Map.of("type", "number")),
                entry("type", enumSchema(List.of("normal", "blend_shape"))),
                entry("repeat", Map.of("type", "boolean"))));
    }

    private static Map<String, Object> targetSchema() {
        return object(
                properties(
                        entry("type", enumSchema(List.of("art_mesh", "warp_deformer", "rotation_deformer"))),
                        entry("id", stringSchema())),
                List.of("type", "id"));
    }

    private static Map<String, Object> pointSchema() {
        return object(
                properties(
                        entry(
                                "id",
                                linked(
                                        entry("type", "string"),
                                        entry("minLength", 1),
                                        entry("maxLength", 256),
                                        entry("deprecated", true),
                                        entry(
                                                "description",
                                                "Optional provisional input label. Cubism may replace it; use the canonical ID returned by MCP for move/delete."))),
                        entry("value", Map.of("type", "number"))),
                List.of("value"));
    }

    private static Map<String, Object> canonicalPointIdSchema() {
        return linked(
                entry("type", "string"),
                entry("minLength", 1),
                entry("maxLength", 256),
                entry("description", "Canonical binding point ID returned by the latest binding read/write response."));
    }

    private static Map<String, Object> tool(
            final String name,
            final String title,
            final String description,
            final Map<String, Object> schema,
            final Map<String, Object> annotations) {
        final Map<String, Object> outputSchema =
                PARAMETERS_APPLY.equals(name) ? McpOutputSchemas.parameterBatch() : McpOutputSchemas.bindingBatch();
        return linked(
                entry("name", name),
                entry("title", title),
                entry("description", description),
                entry("inputSchema", schema),
                entry("outputSchema", outputSchema),
                entry("annotations", annotations));
    }

    private static Map<String, Object> arraySchema(final Map<String, Object> items) {
        return linked(entry("type", "array"), entry("items", items));
    }

    private static Map<String, Object> arraySchema(final Map<String, Object> items, final int minimumItems) {
        return linked(entry("type", "array"), entry("minItems", minimumItems), entry("items", items));
    }

    @SafeVarargs
    private static Map<String, Object> oneOf(final Map<String, Object>... alternatives) {
        return linked(entry("oneOf", List.of(alternatives)));
    }

    private static Map<String, Object> stringSchema() {
        return linked(entry("type", "string"), entry("minLength", 1), entry("maxLength", 256));
    }

    private static Map<String, Object> enumSchema(final List<String> values) {
        return linked(entry("type", "string"), entry("enum", values));
    }

    private static Object required(final Map<String, Object> values, final String key) {
        if (!values.containsKey(key) || values.get(key) == null) throw new InputException(key + " is required");
        return values.get(key);
    }

    private static Map<String, Object> requiredObject(final Map<String, Object> values, final String key) {
        return copyObject(required(values, key), key);
    }

    private static String requireText(final Object value, final String label, final int maximum) {
        if (!(value instanceof String text)) throw new InputException(label + " must be a string");
        final String normalized = text.strip();
        if (normalized.isEmpty()) throw new InputException(label + " must not be blank");
        if (normalized.length() > maximum)
            throw new InputException(label + " must not exceed " + maximum + " characters");
        return normalized;
    }

    private static float requiredFloat(final Map<String, Object> values, final String key) {
        final Object value = required(values, key);
        if (!(value instanceof Number number) || !Float.isFinite(number.floatValue()))
            throw new InputException(key + " must be a finite number");
        return number.floatValue();
    }

    private static boolean requiredBoolean(final Map<String, Object> values, final String key) {
        final Object value = required(values, key);
        if (!(value instanceof Boolean result)) throw new InputException(key + " must be a boolean");
        return result;
    }

    private static Optional<Boolean> optionalBoolean(final Map<String, Object> values, final String key) {
        if (!values.containsKey(key) || values.get(key) == null) return Optional.empty();
        return Optional.of(requiredBoolean(values, key));
    }

    private static List<Object> array(final Object value, final String label) {
        if (!(value instanceof List<?> list)) throw new InputException(label + " must be an array");
        return new ArrayList<>(list);
    }

    private static Map<String, Object> copyObject(final Object value, final String label) {
        if (!(value instanceof Map<?, ?> raw)) throw new InputException(label + " must be an object");
        final LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : raw.entrySet()) {
            if (!(entry.getKey() instanceof String key)) throw new InputException(label + " contains a non-string key");
            result.put(key, entry.getValue());
        }
        return result;
    }

    private static void only(final Map<String, Object> values, final String... names) {
        final java.util.Set<String> allowed = java.util.Set.of(names);
        for (String key : values.keySet())
            if (!allowed.contains(key)) throw new InputException("unknown argument: " + key);
    }

    private enum WriteOutcome {
        APPLIED,
        APPLIED_WITH_READBACK_WARNING,
        OUTCOME_UNKNOWN
    }

    private static final class WriteOutcomeUnknownException extends RuntimeException {
        private WriteOutcomeUnknownException(final RuntimeException cause) {
            super(cause);
        }
    }

    private static final class InputException extends RuntimeException {
        private InputException(final String message) {
            super(message);
        }
    }
}
