package dev.turboism.plugin.mcp.domain.session;

import static dev.turboism.plugin.mcp.support.McpJsonSupport.safeMessage;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;
import static dev.turboism.plugin.mcp.support.McpSchemas.properties;

import dev.turboism.plugin.mcp.domain.common.McpDomainConstants;
import dev.turboism.plugin.mcp.domain.common.McpListQuery;
import dev.turboism.plugin.mcp.domain.common.McpResourceCatalog;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.plugin.mcp.support.McpJsonSchema;
import dev.turboism.plugin.mcp.support.McpJsonSupport;
import dev.turboism.plugin.mcp.support.McpLabelStyleSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterBindingPointId;
import dev.turboism.sdk.cubism.id.ParameterGroupId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.ParameterBindingFamily;
import dev.turboism.sdk.cubism.model.ParameterBindingPoint;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.ParameterBindingTransferPlan;
import dev.turboism.sdk.cubism.model.ParameterDefinition;
import dev.turboism.sdk.cubism.model.ParameterGroup;
import dev.turboism.sdk.cubism.model.ParameterMetadata;
import dev.turboism.sdk.cubism.model.ParameterType;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.ui.appearance.NativeLabelColor;
import dev.turboism.sdk.ui.appearance.UiColor;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Typed MCP parameter and parameter-binding domain backed only by the public Cubism SDK.
 *
 * <p>Exposes {@value #PARAMETERS_WRITE} and {@value #BINDINGS_WRITE} as transaction-eligible
 * {@link McpOperationEffect#UNDOABLE_WRITE} tools on {@link McpExecutionAffinity#UI_THREAD}, and
 * isolates {@code Parameter#updateDefinition} in {@value #PARAMETERS_UPDATE_DEFINITION} with {@code
 * transactionEligible=false} because {@code AuthoringTransactionService} rejects parameter
 * definition updates inside ambient edits.
 */
public final class McpParameterDomain {

    /** Cross-package constant or field for parameters write. */
    public static final String PARAMETERS_WRITE = "turboism.parameters.write";
    /** Cross-package constant or field for parameters update definition. */
    public static final String PARAMETERS_UPDATE_DEFINITION = "turboism.parameters.update_definition";
    /** Cross-package constant or field for bindings write. */
    public static final String BINDINGS_WRITE = "turboism.parameter_bindings.write";

    /** Cross-package constant or field for parameters uri. */
    public static final String PARAMETERS_URI = McpDomainConstants.PARAMETERS_URI;

    private static final String PARAMETER_URI_PREFIX = "turboism://active/model/parameters/";
    /** Constant or field for parameter uri template. */
    public static final String PARAMETER_URI_TEMPLATE = "turboism://active/model/parameters/{parameterId}";
    /** Constant or field for bindings uri template. */
    public static final String BINDINGS_URI_TEMPLATE = "turboism://active/model/parameters/{parameterId}/bindings";

    private static final String PARAMETERS_CAPABILITY_ID = "cubism.editor-model.parameters.write";
    private static final String UPDATE_DEFINITION_CAPABILITY_ID = "cubism.editor-model.parameters.update-definition";
    private static final String BINDINGS_CAPABILITY_ID = "cubism.editor-model.parameter-bindings.write";
    private static final List<String> SUPPORTED_VERSIONS =
            ReviewedVersions.since("5.0.00").stream().sorted().toList();

    private static final String CREATE_GROUP = "create_group";
    private static final String GROUP = "groupId";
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
    private static final String EXPECTED_STATE = "expectedState";
    private static final String CONFIRM_DELETE = "confirmDelete";

    private static final List<String> PARAMETER_WRITE_OPERATIONS = List.of(
            "set_value",
            "reset_default",
            "set_decimal_places",
            "set_description",
            "set_group_description",
            CREATE,
            MANY,
            "copy",
            "remove",
            "remove_many",
            CREATE_GROUP,
            "set_group_label_color",
            "set_parameter_label_text_color",
            "rename_group",
            "delete_group",
            "move_to_group",
            "combine",
            "uncombine");

    private static final List<String> BINDING_WRITE_OPERATIONS = List.of(
            "bind",
            "create_point",
            "move_point",
            "delete_point",
            "unbind",
            "invert_all_bindings",
            "transfer",
            "transfer_clamped",
            "transfer_morph_clamped");

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;
    private final McpLabelStyleSupport labelStyles;
    private final Map<String, Object> parameterWriteInputSchema;
    private final Map<String, Object> updateDefinitionInputSchema;
    private final Map<String, Object> bindingWriteInputSchema;

    /**
     * Creates a new {@code McpParameterDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     */
    public McpParameterDomain(final CubismFacade cubism, final McpExecutionBridge execution) {
        this(cubism, execution, new McpLabelStyleSupport());
    }

    /**
     * Creates a new {@code McpParameterDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     * @param labelStyles the label styles
     */
    public McpParameterDomain(
            final CubismFacade cubism, final McpExecutionBridge execution, final McpLabelStyleSupport labelStyles) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.execution = Objects.requireNonNull(execution, "execution");
        this.labelStyles = Objects.requireNonNull(labelStyles, "labelStyles");
        this.parameterWriteInputSchema = parameterWriteInputSchema();
        this.updateDefinitionInputSchema = updateDefinitionInputSchema();
        this.bindingWriteInputSchema = bindingWriteInputSchema();
    }

    /**
     * Handles tool catalog.
     *
     * @return the result
     */
    public McpToolCatalog toolCatalog() {
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        parameterWriteDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        parameterWriteVersionSupport(),
                        execution,
                        arguments -> toolEnvelope(writeParameterOnUi(arguments))),
                McpRegisteredTool.typed(
                        updateDefinitionToolDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        updateDefinitionVersionSupport(),
                        execution,
                        arguments -> toolEnvelope(updateDefinitionOnUi(arguments))),
                McpRegisteredTool.typed(
                        bindingWriteDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        bindingWriteVersionSupport(),
                        execution,
                        arguments -> toolEnvelope(writeBindingOnUi(arguments)))));
    }

    /**
     * Handles resource catalog.
     *
     * @return the result
     */
    public McpResourceCatalog resourceCatalog() {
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

    /**
     * Handles resources.
     *
     * @return result of resources
     */
    public List<Map<String, Object>> resources() {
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

    /**
     * Handles read.
     *
     * @param uri uri
     * @return result of read
     */
    public Map<String, Object> read(final String uri) {
        return execution.execute(() -> readOnUi(uri));
    }

    /**
     * Handles tools.
     *
     * @return result of tools
     */
    public List<Map<String, Object>> tools() {
        return List.of(parameterWriteDefinition(), updateDefinitionToolDefinition(), bindingWriteDefinition());
    }

    Map<String, Object> call(final String name, final Map<String, Object> arguments) {
        final String toolName = Objects.requireNonNull(name, "name");
        final Map<String, Object> checked = copyObject(Objects.requireNonNull(arguments, "arguments"), "arguments");
        return switch (toolName) {
            case PARAMETERS_WRITE -> execution.ui(() -> writeParameterOnUi(checked));
            case PARAMETERS_UPDATE_DEFINITION -> execution.ui(() -> updateDefinitionOnUi(checked));
            case BINDINGS_WRITE -> execution.ui(() -> writeBindingOnUi(checked));
            default ->
                writeFailure(
                        "unknown", "NOT_APPLIED", "INVALID_ARGUMENT", "Unknown MCP parameter-domain tool: " + toolName);
        };
    }

    private Map<String, Object> readOnUi(final String uri) {
        final String checked = requireText(uri, "uri", 512);
        if (PARAMETERS_URI.equals(McpListQuery.base(checked))) {
            final var query = McpListQuery.parse(checked);
            final McpExpectedState.Snapshot snapshot = query.resolveState(cubism);
            return query.finish(linked(entry("parameters", parameters(activeModel(), query))), snapshot);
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

    // ---- turboism.parameters.write ------------------------------------------

    private Map<String, Object> writeParameterOnUi(final Map<String, Object> arguments) {
        String opName = "write";
        try {
            final Map<String, Object> checked = copyObject(arguments, "arguments");
            if (checked.get(OP) instanceof String rawOp && !rawOp.isBlank()) {
                opName = rawOp.toLowerCase(Locale.ROOT);
            }
            if (!McpJsonSchema.validates(checked, parameterWriteInputSchema)) {
                final String reason = McpJsonSchema.explain(checked, parameterWriteInputSchema);
                return writeFailure(
                        opName,
                        "NOT_APPLIED",
                        "INVALID_ARGUMENT",
                        "Parameter write arguments must match inputSchema" + (reason == null ? "" : ": " + reason));
            }
            final McpExpectedState.Snapshot before = McpExpectedState.verify(cubism, checked.get(EXPECTED_STATE));
            final CubismModel model = activeModel();
            final Map<String, Object> operation = new LinkedHashMap<>(checked);
            operation.remove(EXPECTED_STATE);
            final Map<String, Object> result = executeParameterOperation(model, operation);
            return attachPostState(opName, before, result);
        } catch (java.util.concurrent.CancellationException failure) {
            throw failure;
        } catch (McpExpectedState.ValidationException failure) {
            return writeFailure(opName, "NOT_APPLIED", failure.code(), failure.getMessage());
        } catch (ConfirmDeleteRequired failure) {
            return writeFailure(opName, "NOT_APPLIED", "CONFIRM_DELETE_REQUIRED", failure.getMessage());
        } catch (WriteOutcomeUnknownException failure) {
            final RuntimeException cause = (RuntimeException) failure.getCause();
            return writeFailure(opName, "OUTCOME_UNKNOWN", "OUTCOME_UNKNOWN", safeMessage(cause));
        } catch (RuntimeException failure) {
            return writeFailure(opName, "NOT_APPLIED", errorCode(failure), safeMessage(failure));
        }
    }

    private Map<String, Object> executeParameterOperation(
            final CubismModel model, final Map<String, Object> operation) {
        final String name = operationName(operation);
        return switch (name) {
            case "set_value" -> {
                only(operation, OP, PARAMETER, "value");
                final ParameterId id = parameterId(operation);
                final Parameter parameter = model.parameters().find(id);
                final float value = requiredFloat(operation, "value");
                yield parameterWrite(
                        () -> {
                            parameter.setValue(value);
                            return linked(entry(PARAMETER, id.value()));
                        },
                        identity -> linked(entry("parameter", parameter(model, id))));
            }
            case "reset_default" -> {
                only(operation, OP, PARAMETER);
                final ParameterId id = parameterId(operation);
                final Parameter parameter = model.parameters().find(id);
                yield parameterWrite(
                        () -> {
                            parameter.resetToDefault();
                            return linked(entry(PARAMETER, id.value()));
                        },
                        identity -> linked(entry("parameter", parameter(model, id))));
            }
            case "set_decimal_places" -> {
                only(operation, OP, PARAMETER, "decimalPlaces");
                final ParameterId id = parameterId(operation);
                final Parameter parameter = model.parameters().find(id);
                final int decimalPlaces = requiredInteger(operation, "decimalPlaces");
                yield parameterWrite(
                        () -> {
                            parameter.setDecimalPlaces(decimalPlaces);
                            return linked(entry(PARAMETER, id.value()));
                        },
                        identity -> linked(entry("parameter", parameter(model, id))));
            }
            case "set_description" -> {
                only(operation, OP, PARAMETER, "description");
                final ParameterId id = parameterId(operation);
                final Parameter parameter = model.parameters().find(id);
                final String description = requiredAllowEmptyString(operation, "description", 1024);
                yield parameterWrite(
                        () -> {
                            parameter.setDescription(description);
                            return linked(entry(PARAMETER, id.value()));
                        },
                        identity -> linked(entry("parameter", parameter(model, id))));
            }
            case "set_group_description" -> {
                only(operation, OP, GROUP, "description");
                final ParameterGroupId groupId = new ParameterGroupId(requireText(operation.get(GROUP), GROUP, 256));
                final String description = requiredAllowEmptyString(operation, "description", 1024);
                final ParameterGroup group = model.parameterGroups().find(groupId);
                yield parameterWrite(
                        () -> {
                            group.setDescription(description);
                            return linked(entry(GROUP, groupId.value()));
                        },
                        identity -> linked(
                                entry(GROUP, groupId.value()),
                                entry("description", group.description().orElse(description))));
            }
            case CREATE -> {
                final Map<String, Object> fields;
                if (operation.containsKey(DEFINITION)) {
                    only(operation, OP, DEFINITION, GROUP);
                    fields = new LinkedHashMap<>(requiredObject(operation, DEFINITION));
                } else {
                    fields = new LinkedHashMap<>(operation);
                    fields.remove(OP);
                    fields.remove(GROUP);
                }
                final ParameterMetadata metadata = extractOptionalParameterMetadata(fields);
                final ParameterDefinition definition = definition(normalizeDefinitionFields(fields));
                final Optional<ParameterGroupId> groupId = optionalGroupId(operation);
                final boolean hasMetadata = metadata.decimalPlaces().isPresent()
                        || metadata.description().isPresent();
                yield parameterWrite(
                        () -> {
                            final Parameter created;
                            if (hasMetadata) {
                                created = groupId.isPresent()
                                        ? model.parameters().create(definition, groupId, metadata)
                                        : model.parameters().create(definition, metadata);
                            } else {
                                created = groupId.isPresent()
                                        ? model.parameters().create(definition, groupId)
                                        : model.parameters().create(definition);
                            }
                            return linked(entry(PARAMETER, created.id().value()));
                        },
                        identity -> linked(
                                entry(PARAMETER, identity.get(PARAMETER)),
                                entry("parameter", parameter(model, new ParameterId((String)
                                        identity.get(PARAMETER))))));
            }
            case MANY -> {
                only(operation, OP, DEFINITIONS, GROUP);
                final List<ParameterDefinition> definitions = normalizeDefinitions(required(operation, DEFINITIONS));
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
                        identity -> {
                            final List<ParameterId> ids = parameterIds(identity.get("parameterIds"));
                            return linked(
                                    entry(
                                            "parameterIds",
                                            ids.stream().map(ParameterId::value).toList()),
                                    entry(
                                            "created",
                                            ids.stream()
                                                    .map(id -> parameter(model, id))
                                                    .toList()));
                        });
            }
            case "copy" -> {
                only(operation, OP, PARAMETER);
                final ParameterId sourceId = parameterId(operation);
                yield parameterWrite(
                        () -> {
                            final Parameter copied = model.parameters().copy(sourceId);
                            return linked(entry(PARAMETER, copied.id().value()));
                        },
                        identity -> linked(
                                entry(PARAMETER, identity.get(PARAMETER)),
                                entry("parameter", parameter(model, new ParameterId((String)
                                        identity.get(PARAMETER))))));
            }
            case "remove" -> {
                only(operation, OP, PARAMETER, CONFIRM_DELETE);
                requireConfirmDelete(operation);
                final ParameterId id = parameterId(operation);
                yield parameterWrite(
                        () -> {
                            model.parameters().remove(id);
                            return linked(entry(PARAMETER, id.value()), entry("removed", true));
                        },
                        identity -> identity);
            }
            case "remove_many" -> {
                only(operation, OP, "parameterIds", CONFIRM_DELETE);
                requireConfirmDelete(operation);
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
                        OP,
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
                        entry(GROUP, created.id().value()),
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
                receipt.put("outcome", WriteOutcome.APPLIED.name());
                receipt.put("retryable", false);
                yield receipt;
            }
            case "set_group_label_color" -> {
                only(
                        operation,
                        OP,
                        GROUP,
                        McpLabelStyleSupport.FIELD_LABEL_COLOR,
                        McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR);
                final boolean hasLabelColor = operation.containsKey(McpLabelStyleSupport.FIELD_LABEL_COLOR);
                final boolean hasLabelTextColor = operation.containsKey(McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR);
                if (!hasLabelColor && !hasLabelTextColor) {
                    throw new InputException("set_group_label_color requires labelColor or labelTextColor");
                }
                final ParameterGroupId groupId = new ParameterGroupId(requireText(operation.get(GROUP), GROUP, 256));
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
                final LinkedHashMap<String, Object> receipt = linked(entry(GROUP, groupId.value()));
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
                receipt.put("outcome", WriteOutcome.APPLIED.name());
                receipt.put("retryable", false);
                yield receipt;
            }
            case "set_parameter_label_text_color" -> {
                only(operation, OP, PARAMETER, McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR);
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
                        entry(PARAMETER, paramId.value()),
                        entry(
                                McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR,
                                McpLabelStyleSupport.safeReadTextColor(
                                        () -> parameter.ui().parameterPaletteEntry())),
                        entry("outcome", WriteOutcome.APPLIED.name()),
                        entry("retryable", false));
            }
            case "rename_group" -> {
                only(operation, OP, GROUP, "name");
                final ParameterGroupId groupId = new ParameterGroupId(requireText(operation.get(GROUP), GROUP, 256));
                final String groupName = requireText(operation.get("name"), "name", 256);
                model.parameterGroups().find(groupId).rename(groupName);
                yield linked(
                        entry(GROUP, groupId.value()),
                        entry("name", groupName),
                        entry("outcome", WriteOutcome.APPLIED.name()),
                        entry("retryable", false));
            }
            case "delete_group" -> {
                only(operation, OP, GROUP, CONFIRM_DELETE);
                requireConfirmDelete(operation);
                final ParameterGroupId groupId = new ParameterGroupId(requireText(operation.get(GROUP), GROUP, 256));
                model.parameterGroups().removeGroup(groupId);
                yield linked(
                        entry(GROUP, groupId.value()),
                        entry("removed", true),
                        entry("outcome", WriteOutcome.APPLIED.name()),
                        entry("retryable", false));
            }
            case "move_to_group" -> {
                only(operation, OP, PARAMETER, GROUP);
                final ParameterId paramId = parameterId(operation);
                final ParameterGroupId groupId = new ParameterGroupId(requireText(operation.get(GROUP), GROUP, 256));
                model.parameterGroups().moveParameter(paramId, groupId);
                yield linked(
                        entry(PARAMETER, paramId.value()),
                        entry(GROUP, groupId.value()),
                        entry("outcome", WriteOutcome.APPLIED.name()),
                        entry("retryable", false));
            }
            case "combine" -> {
                only(operation, OP, "parameterIdA", "parameterIdB");
                final ParameterId idA = parameterId(requireText(operation.get("parameterIdA"), "parameterIdA", 256));
                final ParameterId idB = parameterId(requireText(operation.get("parameterIdB"), "parameterIdB", 256));
                model.parameters().find(idA).combineWith(idB);
                yield linked(
                        entry("parameterIdA", idA.value()),
                        entry("parameterIdB", idB.value()),
                        entry("combined", true),
                        entry("outcome", WriteOutcome.APPLIED.name()),
                        entry("retryable", false));
            }
            case "uncombine" -> {
                only(operation, OP, PARAMETER);
                final ParameterId paramId = parameterId(operation);
                model.parameters().find(paramId).uncombine();
                yield linked(
                        entry(PARAMETER, paramId.value()),
                        entry("combined", false),
                        entry("outcome", WriteOutcome.APPLIED.name()),
                        entry("retryable", false));
            }
            default -> throw new InputException("Unknown parameter operation: " + name);
        };
    }

    // ---- turboism.parameters.update_definition ------------------------------

    private Map<String, Object> updateDefinitionOnUi(final Map<String, Object> arguments) {
        final String opName = "update_definition";
        try {
            final Map<String, Object> checked = copyObject(arguments, "arguments");
            if (!McpJsonSchema.validates(checked, updateDefinitionInputSchema)) {
                final String reason = McpJsonSchema.explain(checked, updateDefinitionInputSchema);
                return writeFailure(
                        opName,
                        "NOT_APPLIED",
                        "INVALID_ARGUMENT",
                        "update_definition arguments must match inputSchema" + (reason == null ? "" : ": " + reason));
            }
            only(checked, EXPECTED_STATE, PARAMETER, DEFINITION, "decimalPlaces", "description");
            final McpExpectedState.Snapshot before = McpExpectedState.verify(cubism, checked.get(EXPECTED_STATE));
            final CubismModel model = activeModel();
            final ParameterId targetId = parameterId(checked);
            final ParameterDefinition replacement = definition(requiredObject(checked, DEFINITION));
            final ParameterMetadata metadata = optionalParameterMetadata(checked);
            final boolean hasMetadata = metadata.decimalPlaces().isPresent()
                    || metadata.description().isPresent();
            final Parameter parameter = model.parameters().find(targetId);
            final Map<String, Object> result = parameterWrite(
                    () -> {
                        if (hasMetadata) {
                            parameter.updateDefinition(replacement, metadata);
                        } else {
                            parameter.updateDefinition(replacement);
                        }
                        return linked(entry(PARAMETER, replacement.id().value()));
                    },
                    identity -> linked(
                            entry(PARAMETER, replacement.id().value()),
                            entry("parameter", parameter(model, replacement.id()))));
            return attachPostState(opName, before, result);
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

    // ---- turboism.parameter_bindings.write ----------------------------------

    private Map<String, Object> writeBindingOnUi(final Map<String, Object> arguments) {
        String opName = "write";
        try {
            final Map<String, Object> checked = copyObject(arguments, "arguments");
            if (checked.get(OP) instanceof String rawOp && !rawOp.isBlank()) {
                opName = rawOp.toLowerCase(Locale.ROOT);
            }
            if (!McpJsonSchema.validates(checked, bindingWriteInputSchema)) {
                final String reason = McpJsonSchema.explain(checked, bindingWriteInputSchema);
                return writeFailure(
                        opName,
                        "NOT_APPLIED",
                        "INVALID_ARGUMENT",
                        "Parameter-binding write arguments must match inputSchema"
                                + (reason == null ? "" : ": " + reason));
            }
            final McpExpectedState.Snapshot before = McpExpectedState.verify(cubism, checked.get(EXPECTED_STATE));
            final CubismModel model = activeModel();
            final Map<String, Object> operation = new LinkedHashMap<>(checked);
            operation.remove(EXPECTED_STATE);
            final Map<String, Object> result = executeBindingOperation(model, operation);
            return attachPostState(opName, before, result);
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
                                targets.stream().map(McpParameterDomain::target).toList()),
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
                                                .map(McpParameterDomain::target)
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
                                                .map(McpParameterDomain::target)
                                                .toList())));
            }
            default -> throw new InputException("Unknown parameter binding operation: " + name);
        };
    }

    // ---- postState & write envelope helpers ---------------------------------

    private Map<String, Object> attachPostState(
            final String operation, final McpExpectedState.Snapshot before, final Map<String, Object> result) {
        final LinkedHashMap<String, Object> payload = new LinkedHashMap<>();
        payload.put("ok", true);
        payload.put(OP, operation);
        payload.putAll(result);
        payload.putIfAbsent("retryable", false);
        if (WriteOutcome.APPLIED_WITH_READBACK_WARNING.name().equals(payload.get("outcome"))) {
            payload.put("postState", null);
            return payload;
        }
        try {
            final McpExpectedState.Snapshot after = McpExpectedState.capture(cubism);
            if (!after.documentId().equals(before.documentId())
                    || !after.modelId().equals(before.modelId())) {
                throw new IllegalStateException("Active model changed during readback");
            }
            payload.put("outcome", WriteOutcome.APPLIED.name());
            payload.put("postState", after.toMap());
        } catch (RuntimeException readbackFailure) {
            payload.put("outcome", WriteOutcome.APPLIED_WITH_READBACK_WARNING.name());
            payload.put("postState", null);
            payload.put("readbackWarning", error(readbackFailure));
            payload.putIfAbsent("diagnosticId", UUID.randomUUID().toString());
        }
        return payload;
    }

    private static Map<String, Object> writeFailure(
            final String operation, final String outcome, final String code, final String message) {
        final LinkedHashMap<String, Object> output = linked(
                entry("ok", false),
                entry(OP, operation),
                entry("outcome", outcome),
                entry("retryable", false),
                entry("error", linked(entry("code", code), entry("message", message))));
        if ("OUTCOME_UNKNOWN".equals(outcome)) {
            output.put("diagnosticId", UUID.randomUUID().toString());
        }
        return output;
    }

    private static void requireConfirmDelete(final Map<String, Object> arguments) {
        if (!Boolean.TRUE.equals(arguments.get(CONFIRM_DELETE))) {
            throw new ConfirmDeleteRequired("Deletion requires explicit confirmDelete=true");
        }
    }

    private static List<Map<String, Object>> allTargetBindings(
            final CubismModel model, final List<ParameterBindingTarget> targets) {
        final Map<ParameterId, Integer> parameterOrder = new LinkedHashMap<>();
        int index = 0;
        for (Parameter parameter : model.parameters().all()) {
            if (!parameter.isBlendShape()) {
                parameterOrder.putIfAbsent(parameter.id(), index++);
            }
        }
        final List<ParameterBinding> matched = new ArrayList<>();
        for (ParameterBindingTarget target : new LinkedHashSet<>(targets)) {
            for (ParameterBinding binding : targetBindings(model, target)) {
                if (binding.family() == ParameterBindingFamily.KEYFORM_GRID
                        && parameterOrder.containsKey(binding.parameterId())) {
                    matched.add(binding);
                }
            }
        }
        matched.sort(Comparator.comparingInt(binding -> parameterOrder.get(binding.parameterId())));
        return matched.stream().map(McpParameterDomain::binding).toList();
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
            result.put("diagnosticId", UUID.randomUUID().toString());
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
            result.put("diagnosticId", UUID.randomUUID().toString());
        }
        return result;
    }

    private static List<String> canonicalPointIds(final Object value) {
        final LinkedHashSet<String> result = new LinkedHashSet<>();
        collectCanonicalPointIds(value, result);
        return List.copyOf(result);
    }

    private static void collectCanonicalPointIds(final Object value, final Set<String> result) {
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

    private static Map<String, Object> error(final RuntimeException failure) {
        return linked(entry("code", errorCode(failure)), entry("message", safeMessage(failure)));
    }

    private static String errorCode(final RuntimeException failure) {
        if (failure instanceof InputException || failure instanceof IllegalArgumentException) return "INVALID_ARGUMENT";
        if (failure instanceof java.util.NoSuchElementException) return "NOT_FOUND";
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

    // ---- projections --------------------------------------------------------

    private static Map<String, Object> parameter(final CubismModel model, final ParameterId id) {
        return parameter(
                model.parameters().find(id), model.parameterDefinitions().find(id));
    }

    private static Map<String, Object> parameter(final Parameter value, final ParameterDefinition definition) {
        final LinkedHashMap<String, Object> result = linked(
                entry(ID, value.id().value()),
                entry("name", definition.name()),
                entry("value", value.getValue()),
                entry("minimumValue", value.getMinimumValue()),
                entry("defaultValue", value.getDefaultValue()),
                entry("maximumValue", value.getMaximumValue()),
                entry(TYPE, definition.type().name().toLowerCase(Locale.ROOT)),
                entry(REPEAT, definition.repeat()));
        value.decimalPlaces().ifPresent(places -> result.put("decimalPlaces", places));
        value.snapEpsilon().ifPresent(epsilon -> result.put("snapEpsilon", epsilon));
        value.interpolationEpsilon().ifPresent(epsilon -> result.put("interpolationEpsilon", epsilon));
        value.description().ifPresent(description -> result.put("description", description));
        return result;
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

    private static List<ParameterBinding> targetBindings(final CubismModel model, final ParameterBindingTarget target) {
        final List<ParameterBinding> bindings =
                switch (target.type()) {
                    case ART_MESH ->
                        model.drawables().find(new ArtMeshId(target.id())).getParameterBindings();
                    case ART_PATH ->
                        model.artPaths().find(new ArtPathId(target.id())).getParameterBindings();
                    case WARP_DEFORMER, ROTATION_DEFORMER ->
                        model.deformers().find(new DeformerId(target.id())).getParameterBindings();
                    case PART -> model.parts().find(new PartId(target.id())).getParameterBindings();
                    case ALIAS -> model.aliases().find(new AliasId(target.id())).getParameterBindings();
                    case GLUE ->
                        model.parameters().all().stream()
                                .flatMap(parameter -> parameter.getParameterBindings().stream())
                                .toList();
                };
        return bindings.stream()
                .filter(binding -> binding.target().equals(target))
                .toList();
    }

    private static Map<ParameterBindingTarget, List<ParameterBinding>> targetBindingsSnapshot(
            final CubismModel model, final List<ParameterBindingTarget> targets) {
        final Map<ParameterBindingTarget, List<ParameterBinding>> snapshot = new LinkedHashMap<>();
        for (ParameterBindingTarget target : targets) {
            snapshot.computeIfAbsent(target, key -> targetBindings(model, key));
        }
        return snapshot;
    }

    private static Map<String, Object> bindingResult(
            final CubismModel model, final ParameterId parameterId, final ParameterBindingTarget target) {
        return bindingResult(parameterId, target, targetBindings(model, target));
    }

    private static Map<String, Object> bindingResult(
            final ParameterId parameterId, final ParameterBindingTarget target, final List<ParameterBinding> bindings) {
        final Map<String, Object> binding = bindings.stream()
                .filter(value -> value.parameterId().equals(parameterId)
                        && value.target().equals(target))
                .findFirst()
                .map(McpParameterDomain::binding)
                .orElse(null);
        return linked(
                entry(PARAMETER, parameterId.value()),
                entry("target", target(target)),
                entry("bound", binding != null),
                entry("binding", binding));
    }

    private static Map<String, Object> bindingResults(
            final ParameterId parameterId,
            final List<ParameterBindingTarget> targets,
            final Map<ParameterBindingTarget, List<ParameterBinding>> snapshot) {
        return linked(
                entry(PARAMETER, parameterId.value()),
                entry(
                        "bindings",
                        targets.stream()
                                .map(target ->
                                        bindingResult(parameterId, target, snapshot.getOrDefault(target, List.of())))
                                .toList()));
    }

    private static Map<String, Object> binding(final ParameterBinding value) {
        return linked(
                entry(PARAMETER, value.parameterId().value()),
                entry("target", target(value.target())),
                entry("family", value.family().name().toLowerCase(Locale.ROOT)),
                entry(
                        "points",
                        value.points().stream().map(McpParameterDomain::point).toList()));
    }

    private static Map<String, Object> target(final ParameterBindingTarget value) {
        return linked(entry(TYPE, value.type().name().toLowerCase(Locale.ROOT)), entry(ID, value.id()));
    }

    private static Map<String, Object> point(final ParameterBindingPoint value) {
        return linked(entry(ID, value.id().value()), entry("value", value.value()));
    }

    // ---- parsing helpers ----------------------------------------------------

    private static String operationName(final Map<String, Object> operation) {
        return requireText(operation.get(OP), OP, 64).toLowerCase(Locale.ROOT);
    }

    private static ParameterId parameterId(final Map<String, Object> values) {
        return parameterId(requireText(values.get(PARAMETER), PARAMETER, 256));
    }

    private static ParameterId parameterId(final String value) {
        return new ParameterId(requireText(value, PARAMETER, 256));
    }

    private static Optional<ParameterGroupId> optionalGroupId(final Map<String, Object> values) {
        if (!values.containsKey(GROUP) || values.get(GROUP) == null) return Optional.empty();
        return Optional.of(new ParameterGroupId(requireText(values.get(GROUP), GROUP, 256)));
    }

    private static ParameterBindingPointId pointId(final Map<String, Object> values) {
        return new ParameterBindingPointId(requireText(values.get("pointId"), "pointId", 256));
    }

    private static Map<String, Object> normalizeDefinitionFields(final Map<String, Object> raw) {
        final LinkedHashMap<String, Object> fields = new LinkedHashMap<>(raw);
        if (fields.containsKey(PARAMETER)) fields.put(ID, fields.remove(PARAMETER));
        fields.putIfAbsent(TYPE, NORMAL);
        fields.putIfAbsent(REPEAT, false);
        return fields;
    }

    private static List<ParameterDefinition> normalizeDefinitions(final Object value) {
        final List<ParameterDefinition> result = new ArrayList<>();
        final Set<String> seen = new LinkedHashSet<>();
        for (Object item : array(value, DEFINITIONS)) {
            final ParameterDefinition def = definition(normalizeDefinitionFields(copyObject(item, DEFINITION)));
            if (!seen.add(def.id().value())) {
                throw new InputException(
                        "Duplicate parameter ID in create_many: " + def.id().value());
            }
            result.add(def);
        }
        return List.copyOf(result);
    }

    private static ParameterDefinition definition(final Map<String, Object> values) {
        only(values, ID, "name", "minimumValue", "defaultValue", "maximumValue", TYPE, REPEAT);
        final String type = requireText(values.get(TYPE), "definition.type", 64).toLowerCase(Locale.ROOT);
        final ParameterType parameterType =
                switch (type) {
                    case "normal" -> ParameterType.NORMAL;
                    case "blend_shape" -> ParameterType.BLEND_SHAPE;
                    default -> throw new InputException("definition.type must be normal or blend_shape");
                };
        return new ParameterDefinition(
                parameterId(requireText(values.get(ID), "definition.id", 256)),
                requireText(values.get("name"), "definition.name", 256),
                requiredFloat(values, "minimumValue"),
                requiredFloat(values, "defaultValue"),
                requiredFloat(values, "maximumValue"),
                parameterType,
                requiredBoolean(values, REPEAT));
    }

    private static List<ParameterId> parameterIds(final Object value) {
        return array(value, "parameterIds").stream()
                .map(item -> parameterId(requireText(item, "parameterIds[]", 256)))
                .toList();
    }

    private static ParameterBindingTarget target(final Map<String, Object> values) {
        only(values, TYPE, ID);
        final String id = requireText(values.get(ID), "target.id", 256);
        return switch (requireText(values.get(TYPE), "target.type", 64).toLowerCase(Locale.ROOT)) {
            case "art_mesh" -> ParameterBindingTarget.artMesh(new ArtMeshId(id));
            case "art_path" -> ParameterBindingTarget.artPath(new ArtPathId(id));
            case "warp_deformer" -> ParameterBindingTarget.warpDeformer(new DeformerId(id));
            case "rotation_deformer" -> ParameterBindingTarget.rotationDeformer(new DeformerId(id));
            case "part" -> ParameterBindingTarget.part(new PartId(id));
            case "alias" -> ParameterBindingTarget.alias(new AliasId(id));
            case "glue" -> ParameterBindingTarget.glue(new GlueId(id));
            default ->
                throw new InputException(
                        "target.type must be art_mesh, art_path, warp_deformer, rotation_deformer, part, alias, or glue");
        };
    }

    private static List<ParameterBindingTarget> targets(final Object value) {
        return array(value, "targets").stream()
                .map(item -> target(copyObject(item, "target")))
                .toList();
    }

    private static ParameterBindingPoint point(final Map<String, Object> values) {
        only(values, ID, "value");
        final String provisionalId = values.containsKey(ID)
                ? requireText(values.get(ID), "point.id", 256)
                : "provisional:" + UUID.randomUUID();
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

    // ---- version support ----------------------------------------------------

    private static McpVersionSupport parameterWriteVersionSupport() {
        return McpVersionSupport.exact(
                PARAMETERS_CAPABILITY_ID,
                SUPPORTED_VERSIONS,
                PARAMETER_WRITE_OPERATIONS.stream()
                        .map(op -> McpVersionSupport.OperationSupport.available(
                                op,
                                McpOperationEffect.UNDOABLE_WRITE,
                                true,
                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                SUPPORTED_VERSIONS,
                                "Typed undoable parameter write eligible for turboism.transaction.execute."))
                        .toList());
    }

    private static McpVersionSupport updateDefinitionVersionSupport() {
        return McpVersionSupport.exact(
                UPDATE_DEFINITION_CAPABILITY_ID,
                SUPPORTED_VERSIONS,
                List.of(McpVersionSupport.OperationSupport.available(
                        "update_definition",
                        McpOperationEffect.UNDOABLE_WRITE,
                        true,
                        McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                        SUPPORTED_VERSIONS,
                        "Typed undoable Parameter#updateDefinition write eligible for turboism.transaction.execute.")));
    }

    private static McpVersionSupport bindingWriteVersionSupport() {
        return McpVersionSupport.exact(
                BINDINGS_CAPABILITY_ID,
                SUPPORTED_VERSIONS,
                BINDING_WRITE_OPERATIONS.stream()
                        .map(op -> McpVersionSupport.OperationSupport.available(
                                op,
                                McpOperationEffect.UNDOABLE_WRITE,
                                true,
                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                SUPPORTED_VERSIONS,
                                "Typed undoable parameter-binding write eligible for turboism.transaction.execute."))
                        .toList());
    }

    // ---- tool definitions & exact schemas -----------------------------------

    private static Map<String, Object> parameterWriteDefinition() {
        return linked(
                entry("name", PARAMETERS_WRITE),
                entry("title", "Write model parameter"),
                entry(
                        "description",
                        "Applies one typed, undoable parameter or parameter-group write against the active Cubism model. "
                                + "Requires expectedState matching the current document, model, and history revision. "
                                + "Destructive operations (remove, remove_many, delete_group) require confirmDelete=true. "
                                + "Eligible for turboism.transaction.execute. Use turboism.parameters.update_definition "
                                + "for standalone parameter-definition updates."),
                entry("inputSchema", parameterWriteInputSchema()),
                entry("outputSchema", parameterWriteOutputSchema()),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", false,
                                "destructiveHint", true,
                                "idempotentHint", false)));
    }

    private static Map<String, Object> updateDefinitionToolDefinition() {
        return linked(
                entry("name", PARAMETERS_UPDATE_DEFINITION),
                entry("title", "Update parameter definition"),
                entry(
                        "description",
                        "Standalone undoable write that updates a parameter's definition (Parameter#updateDefinition). "
                                + "Requires expectedState matching the current document, model, and history revision. "
                                + "Not eligible for turboism.transaction.execute because AuthoringTransactionService "
                                + "rejects parameter-definition updates inside ambient edits."),
                entry("inputSchema", updateDefinitionInputSchema()),
                entry("outputSchema", parameterWriteOutputSchema()),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", false,
                                "destructiveHint", false,
                                "idempotentHint", true)));
    }

    private static Map<String, Object> bindingWriteDefinition() {
        return linked(
                entry("name", BINDINGS_WRITE),
                entry("title", "Write parameter binding"),
                entry(
                        "description",
                        "Applies one typed, undoable parameter-binding write against the active Cubism model. "
                                + "Requires expectedState matching the current document, model, and history revision. "
                                + "Individual blend_shape binding CRUD is rejected; batch transfer_morph_clamped remains "
                                + "available. Eligible for turboism.transaction.execute."),
                entry("inputSchema", bindingWriteInputSchema()),
                entry("outputSchema", bindingWriteOutputSchema()),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", false,
                                "destructiveHint", true,
                                "idempotentHint", false)));
    }

    private static Map<String, Object> parameterWriteInputSchema() {
        return oneOf(
                typedOperation(
                        "set_value",
                        properties(entry(PARAMETER, stringSchema()), entry("value", Map.of("type", "number"))),
                        List.of(PARAMETER, "value")),
                typedOperation("reset_default", properties(entry(PARAMETER, stringSchema())), List.of(PARAMETER)),
                typedOperation(
                        "set_decimal_places",
                        properties(entry(PARAMETER, stringSchema()), entry("decimalPlaces", decimalPlacesSchema())),
                        List.of(PARAMETER, "decimalPlaces")),
                typedOperation(
                        "set_description",
                        properties(entry(PARAMETER, stringSchema()), entry("description", descriptionSchema())),
                        List.of(PARAMETER, "description")),
                typedOperation(
                        "set_group_description",
                        properties(entry(GROUP, stringSchema()), entry("description", descriptionSchema())),
                        List.of(GROUP, "description")),
                typedOperation(
                        CREATE,
                        properties(entry(DEFINITION, creationSchema()), entry(GROUP, stringSchema())),
                        List.of(DEFINITION)),
                flatCreateVariant(ID),
                flatCreateVariant(PARAMETER),
                typedOperation(
                        MANY,
                        properties(entry(DEFINITIONS, arraySchema(creationSchema(), 1)), entry(GROUP, stringSchema())),
                        List.of(DEFINITIONS)),
                typedOperation("copy", properties(entry(PARAMETER, stringSchema())), List.of(PARAMETER)),
                typedOperation(
                        "remove",
                        properties(entry(PARAMETER, stringSchema()), entry(CONFIRM_DELETE, booleanSchema())),
                        List.of(PARAMETER)),
                typedOperation(
                        "remove_many",
                        properties(
                                entry("parameterIds", arraySchema(stringSchema(), 1)),
                                entry(CONFIRM_DELETE, booleanSchema())),
                        List.of("parameterIds")),
                typedOperation(
                        CREATE_GROUP,
                        properties(
                                entry("name", stringSchema()),
                                entry(
                                        McpLabelStyleSupport.FIELD_LABEL_COLOR,
                                        McpLabelStyleSupport.labelColorInputSchema()),
                                entry(
                                        McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR,
                                        McpLabelStyleSupport.labelTextColorInputSchema())),
                        List.of("name")),
                typedOperation(
                        "set_group_label_color",
                        properties(
                                entry(GROUP, stringSchema()),
                                entry(
                                        McpLabelStyleSupport.FIELD_LABEL_COLOR,
                                        McpLabelStyleSupport.labelColorInputSchema()),
                                entry(
                                        McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR,
                                        McpLabelStyleSupport.labelTextColorInputSchema())),
                        List.of(GROUP)),
                typedOperation(
                        "set_parameter_label_text_color",
                        properties(
                                entry(PARAMETER, stringSchema()),
                                entry(
                                        McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR,
                                        McpLabelStyleSupport.labelTextColorInputSchema())),
                        List.of(PARAMETER, McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR)),
                typedOperation(
                        "rename_group",
                        properties(entry(GROUP, stringSchema()), entry("name", stringSchema())),
                        List.of(GROUP, "name")),
                typedOperation(
                        "delete_group",
                        properties(entry(GROUP, stringSchema()), entry(CONFIRM_DELETE, booleanSchema())),
                        List.of(GROUP)),
                typedOperation(
                        "move_to_group",
                        properties(entry(PARAMETER, stringSchema()), entry(GROUP, stringSchema())),
                        List.of(PARAMETER, GROUP)),
                typedOperation(
                        "combine",
                        properties(entry("parameterIdA", stringSchema()), entry("parameterIdB", stringSchema())),
                        List.of("parameterIdA", "parameterIdB")),
                typedOperation("uncombine", properties(entry(PARAMETER, stringSchema())), List.of(PARAMETER)));
    }

    private static Map<String, Object> updateDefinitionInputSchema() {
        return object(
                properties(
                        entry(EXPECTED_STATE, McpExpectedState.schema()),
                        entry(PARAMETER, stringSchema()),
                        entry(DEFINITION, definitionSchema()),
                        entry("decimalPlaces", decimalPlacesSchema()),
                        entry("description", descriptionSchema())),
                List.of(EXPECTED_STATE, PARAMETER, DEFINITION));
    }

    private static Map<String, Object> bindingWriteInputSchema() {
        return oneOf(
                typedOperation(
                        "bind",
                        properties(
                                entry(PARAMETER, stringSchema()),
                                entry("target", targetSchema()),
                                entry("points", arraySchema(pointSchema(), 1))),
                        List.of(PARAMETER, "target", "points")),
                typedOperation(
                        "create_point",
                        properties(
                                entry(PARAMETER, stringSchema()),
                                entry("target", targetSchema()),
                                entry("point", pointSchema())),
                        List.of(PARAMETER, "target", "point")),
                typedOperation(
                        "move_point",
                        properties(
                                entry(PARAMETER, stringSchema()),
                                entry("target", targetSchema()),
                                entry("pointId", canonicalPointIdSchema()),
                                entry("value", Map.of("type", "number"))),
                        List.of(PARAMETER, "target", "pointId", "value")),
                typedOperation(
                        "delete_point",
                        properties(
                                entry(PARAMETER, stringSchema()),
                                entry("target", targetSchema()),
                                entry("pointId", canonicalPointIdSchema())),
                        List.of(PARAMETER, "target", "pointId")),
                typedOperation(
                        "unbind",
                        properties(entry(PARAMETER, stringSchema()), entry("target", targetSchema())),
                        List.of(PARAMETER, "target")),
                typedOperation(
                        "invert_all_bindings",
                        properties(
                                entry("scope", enumSchema(List.of("all_target_bindings"))),
                                entry("targets", arraySchema(targetSchema(), 1))),
                        List.of("scope", "targets")),
                transferOperation("transfer"),
                transferOperation("transfer_clamped"),
                transferOperation("transfer_morph_clamped"));
    }

    private static Map<String, Object> parameterWriteOutputSchema() {
        final LinkedHashMap<String, Object> commonFields = linked(
                entry("ok", linked(entry("type", "boolean"), entry("const", true))),
                entry(OP, stringSchema()),
                entry("retryable", linked(entry("type", "boolean"), entry("const", false))),
                entry(PARAMETER, stringSchema()),
                entry("parameterIds", arraySchema(stringSchema())),
                entry("parameter", parameterObjectSchema()),
                entry("created", arraySchema(parameterObjectSchema())),
                entry("removed", booleanSchema()),
                entry(GROUP, stringSchema()),
                entry("name", linked(entry("type", "string"))),
                entry("description", nullableStringSchema()),
                entry("parentGroupId", nullableStringSchema()),
                entry(McpLabelStyleSupport.FIELD_LABEL_COLOR, nullableStringSchema()),
                entry(McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR, nullableStringSchema()),
                entry("parameterIdA", stringSchema()),
                entry("parameterIdB", stringSchema()),
                entry("combined", booleanSchema()));
        final LinkedHashMap<String, Object> appliedProps = new LinkedHashMap<>(commonFields);
        appliedProps.put("outcome", linked(entry("type", "string"), entry("const", "APPLIED")));
        appliedProps.put("postState", McpExpectedState.schema());
        final Map<String, Object> applied =
                object(appliedProps, List.of("ok", OP, "outcome", "retryable", "postState"));

        final LinkedHashMap<String, Object> warningProps = new LinkedHashMap<>(commonFields);
        warningProps.put("outcome", linked(entry("type", "string"), entry("const", "APPLIED_WITH_READBACK_WARNING")));
        warningProps.put("postState", linked(entry("type", "null")));
        warningProps.put("readbackWarning", errorObjectSchema());
        warningProps.put("diagnosticId", stringSchema());
        final Map<String, Object> appliedWarning = object(
                warningProps,
                List.of("ok", OP, "outcome", "retryable", "postState", "readbackWarning", "diagnosticId"));

        return linked(
                entry("$schema", "https://json-schema.org/draft/2020-12/schema"),
                entry("oneOf", List.of(applied, appliedWarning, writeFailureOutputSchema())));
    }

    private static Map<String, Object> bindingWriteOutputSchema() {
        final LinkedHashMap<String, Object> commonFields = linked(
                entry("ok", linked(entry("type", "boolean"), entry("const", true))),
                entry(OP, enumSchema(BINDING_WRITE_OPERATIONS)),
                entry("retryable", linked(entry("type", "boolean"), entry("const", false))),
                entry(
                        "canonicalPointIds",
                        linked(entry("oneOf", List.of(arraySchema(stringSchema()), Map.of("type", "null"))))),
                entry(PARAMETER, stringSchema()),
                entry("target", oneOf(targetSchema(), bindingResultsSchema())),
                entry("bound", booleanSchema()),
                entry("binding", oneOf(bindingObjectSchema(), Map.of("type", "null"))),
                entry("scope", enumSchema(List.of("all_target_bindings"))),
                entry("targets", arraySchema(targetSchema())),
                entry("affectedParameterIds", arraySchema(stringSchema())),
                entry("affectedBindings", arraySchema(bindingObjectSchema())),
                entry("sourceParameterId", stringSchema()),
                entry("targetParameterId", stringSchema()),
                entry("source", bindingResultsSchema()));

        final LinkedHashMap<String, Object> appliedProps = new LinkedHashMap<>(commonFields);
        appliedProps.put("outcome", linked(entry("type", "string"), entry("const", "APPLIED")));
        appliedProps.put("postState", McpExpectedState.schema());
        final Map<String, Object> applied =
                object(appliedProps, List.of("ok", OP, "outcome", "retryable", "postState"));

        final LinkedHashMap<String, Object> warningProps = new LinkedHashMap<>(commonFields);
        warningProps.put("outcome", linked(entry("type", "string"), entry("const", "APPLIED_WITH_READBACK_WARNING")));
        warningProps.put("postState", linked(entry("type", "null")));
        warningProps.put("readbackWarning", errorObjectSchema());
        warningProps.put("diagnosticId", stringSchema());
        final Map<String, Object> appliedWarning = object(
                warningProps,
                List.of("ok", OP, "outcome", "retryable", "postState", "readbackWarning", "diagnosticId"));

        return linked(
                entry("$schema", "https://json-schema.org/draft/2020-12/schema"),
                entry("oneOf", List.of(applied, appliedWarning, writeFailureOutputSchema())));
    }

    private static Map<String, Object> writeFailureOutputSchema() {
        return object(
                linked(
                        entry("ok", linked(entry("type", "boolean"), entry("const", false))),
                        entry(OP, stringSchema()),
                        entry("outcome", enumSchema(List.of("NOT_APPLIED", "OUTCOME_UNKNOWN"))),
                        entry("retryable", linked(entry("type", "boolean"), entry("const", false))),
                        entry("diagnosticId", stringSchema()),
                        entry("error", errorObjectSchema())),
                List.of("ok", OP, "outcome", "retryable", "error"));
    }

    private static Map<String, Object> errorObjectSchema() {
        return object(
                linked(
                        entry("code", linked(entry("type", "string"), entry("minLength", 1))),
                        entry("message", linked(entry("type", "string"), entry("minLength", 1)))),
                List.of("code", "message"));
    }

    private static Map<String, Object> parameterObjectSchema() {
        return object(
                linked(
                        entry(ID, stringSchema()),
                        entry("name", linked(entry("type", "string"))),
                        entry("value", Map.of("type", "number")),
                        entry("minimumValue", Map.of("type", "number")),
                        entry("defaultValue", Map.of("type", "number")),
                        entry("maximumValue", Map.of("type", "number")),
                        entry(TYPE, enumSchema(List.of("normal", "blend_shape"))),
                        entry(REPEAT, booleanSchema()),
                        entry("decimalPlaces", linked(entry("type", List.of("integer", "null")))),
                        entry("snapEpsilon", linked(entry("type", List.of("number", "null")))),
                        entry("interpolationEpsilon", linked(entry("type", List.of("number", "null")))),
                        entry("description", nullableStringSchema())),
                List.of(ID, "name", "value", "minimumValue", "defaultValue", "maximumValue", TYPE, REPEAT));
    }

    private static Map<String, Object> bindingPointOutputSchema() {
        return object(
                linked(entry(ID, stringSchema()), entry("value", Map.of("type", "number"))), List.of(ID, "value"));
    }

    private static Map<String, Object> bindingObjectSchema() {
        return object(
                linked(
                        entry(PARAMETER, stringSchema()),
                        entry("target", targetSchema()),
                        entry("family", linked(entry("type", "string"), entry("minLength", 1))),
                        entry("points", arraySchema(bindingPointOutputSchema()))),
                List.of(PARAMETER, "target", "family", "points"));
    }

    private static Map<String, Object> bindingResultEntrySchema() {
        return object(
                linked(
                        entry(PARAMETER, stringSchema()),
                        entry("target", targetSchema()),
                        entry("bound", booleanSchema()),
                        entry("binding", oneOf(bindingObjectSchema(), Map.of("type", "null")))),
                List.of(PARAMETER, "target", "bound", "binding"));
    }

    private static Map<String, Object> bindingResultsSchema() {
        return object(
                linked(entry(PARAMETER, stringSchema()), entry("bindings", arraySchema(bindingResultEntrySchema()))),
                List.of(PARAMETER, "bindings"));
    }

    private static Map<String, Object> typedOperation(
            final String operation, final Map<String, Object> operationProperties, final List<String> required) {
        final LinkedHashMap<String, Object> properties = new LinkedHashMap<>(
                linked(entry(OP, enumSchema(List.of(operation))), entry(EXPECTED_STATE, McpExpectedState.schema())));
        properties.putAll(operationProperties);
        final ArrayList<String> requiredFields = new ArrayList<>();
        requiredFields.add(OP);
        requiredFields.add(EXPECTED_STATE);
        requiredFields.addAll(required);
        return object(properties, List.copyOf(requiredFields));
    }

    private static Map<String, Object> transferOperation(final String operation) {
        return typedOperation(
                operation,
                properties(
                        entry("sourceParameterId", stringSchema()),
                        entry("targetParameterId", stringSchema()),
                        entry("targets", arraySchema(targetSchema(), 1)),
                        entry("invertAfterTransfer", Map.of("type", "boolean"))),
                List.of("sourceParameterId", "targetParameterId", "targets"));
    }

    private static Map<String, Object> creationSchema() {
        return oneOf(creationVariant(ID), creationVariant(PARAMETER));
    }

    private static Map<String, Object> creationVariant(final String key) {
        final Map<String, Object> fields = definitionFields(key);
        fields.put("decimalPlaces", decimalPlacesSchema());
        fields.put("description", descriptionSchema());
        return object(fields, List.of(key, "name", "minimumValue", "defaultValue", "maximumValue"));
    }

    private static Map<String, Object> flatCreateVariant(final String key) {
        final Map<String, Object> fields = definitionFields(key);
        fields.put(GROUP, stringSchema());
        fields.put("decimalPlaces", decimalPlacesSchema());
        fields.put("description", descriptionSchema());
        return typedOperation(CREATE, fields, List.of(key, "name", "minimumValue", "defaultValue", "maximumValue"));
    }

    private static Map<String, Object> definitionSchema() {
        return object(
                definitionFields(ID),
                List.of(ID, "name", "minimumValue", "defaultValue", "maximumValue", TYPE, REPEAT));
    }

    private static Map<String, Object> definitionFields(final String key) {
        return new LinkedHashMap<>(properties(
                entry(key, stringSchema()),
                entry("name", stringSchema()),
                entry("minimumValue", Map.of("type", "number")),
                entry("defaultValue", Map.of("type", "number")),
                entry("maximumValue", Map.of("type", "number")),
                entry(TYPE, enumSchema(List.of("normal", "blend_shape"))),
                entry(REPEAT, Map.of("type", "boolean"))));
    }

    private static Map<String, Object> targetSchema() {
        return object(
                properties(
                        entry(
                                TYPE,
                                enumSchema(List.of(
                                        "art_mesh",
                                        "art_path",
                                        "warp_deformer",
                                        "rotation_deformer",
                                        "part",
                                        "alias",
                                        "glue"))),
                        entry(ID, stringSchema())),
                List.of(TYPE, ID));
    }

    private static Map<String, Object> pointSchema() {
        return object(
                properties(
                        entry(
                                ID,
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

    private static Map<String, Object> decimalPlacesSchema() {
        return linked(
                entry("type", "integer"),
                entry("minimum", ParameterMetadata.MIN_DECIMAL_PLACES),
                entry("maximum", ParameterMetadata.MAX_DECIMAL_PLACES));
    }

    private static Map<String, Object> descriptionSchema() {
        return linked(entry("type", "string"), entry("minLength", 0), entry("maxLength", 1024));
    }

    private static Map<String, Object> nullableStringSchema() {
        return linked(entry("type", List.of("string", "null")));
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

    private static int requiredInteger(final Map<String, Object> values, final String key) {
        final Object value = required(values, key);
        if (!(value instanceof Number number)) throw new InputException(key + " must be an integer");
        final double d = number.doubleValue();
        if (!Double.isFinite(d) || d != Math.rint(d) || d < Integer.MIN_VALUE || d > Integer.MAX_VALUE) {
            throw new InputException(key + " must be an integer");
        }
        return (int) d;
    }

    private static String requiredAllowEmptyString(
            final Map<String, Object> values, final String key, final int maximum) {
        final Object value = required(values, key);
        if (!(value instanceof String text)) throw new InputException(key + " must be a string");
        if (text.length() > maximum) throw new InputException(key + " must not exceed " + maximum + " characters");
        return text;
    }

    private static ParameterMetadata extractOptionalParameterMetadata(final Map<String, Object> fields) {
        final ParameterMetadata metadata = optionalParameterMetadata(fields);
        fields.remove("decimalPlaces");
        fields.remove("description");
        return metadata;
    }

    private static ParameterMetadata optionalParameterMetadata(final Map<String, Object> values) {
        final java.util.OptionalInt decimalPlaces = values.containsKey("decimalPlaces")
                ? java.util.OptionalInt.of(requiredInteger(values, "decimalPlaces"))
                : java.util.OptionalInt.empty();
        final Optional<String> description = values.containsKey("description")
                ? Optional.of(requiredAllowEmptyString(values, "description", 1024))
                : Optional.empty();
        return new ParameterMetadata(decimalPlaces, description);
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
        final Set<String> allowed = Set.of(names);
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

    private static final class ConfirmDeleteRequired extends RuntimeException {
        private ConfirmDeleteRequired(final String message) {
            super(message);
        }
    }

    private static final class InputException extends RuntimeException {
        private InputException(final String message) {
            super(message);
        }
    }
}
