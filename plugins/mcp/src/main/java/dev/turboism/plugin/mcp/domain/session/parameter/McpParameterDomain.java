package dev.turboism.plugin.mcp.domain.session.parameter;

import static dev.turboism.plugin.mcp.domain.session.parameter.McpParameterSupport.*;
import static dev.turboism.plugin.mcp.support.McpJsonSupport.safeMessage;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;

import dev.turboism.plugin.mcp.domain.common.McpDomainConstants;
import dev.turboism.plugin.mcp.domain.common.McpListQuery;
import dev.turboism.plugin.mcp.domain.common.McpResourceCatalog;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.plugin.mcp.support.McpJsonSchema;
import dev.turboism.plugin.mcp.support.McpJsonSupport;
import dev.turboism.plugin.mcp.support.McpLabelStyleSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.ParameterGroupId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterDefinition;
import dev.turboism.sdk.cubism.model.ParameterGroup;
import dev.turboism.sdk.cubism.model.ParameterMetadata;
import dev.turboism.sdk.ui.appearance.NativeLabelColor;
import dev.turboism.sdk.ui.appearance.UiColor;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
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

    static final String PARAMETER_URI_PREFIX = "turboism://active/model/parameters/";
    /** Constant or field for parameter uri template. */
    public static final String PARAMETER_URI_TEMPLATE = "turboism://active/model/parameters/{parameterId}";
    /** Constant or field for bindings uri template. */
    public static final String BINDINGS_URI_TEMPLATE = "turboism://active/model/parameters/{parameterId}/bindings";

    static final String PARAMETERS_CAPABILITY_ID = "cubism.editor-model.parameters.write";
    static final String UPDATE_DEFINITION_CAPABILITY_ID = "cubism.editor-model.parameters.update-definition";
    static final String BINDINGS_CAPABILITY_ID = "cubism.editor-model.parameter-bindings.write";
    static final List<String> SUPPORTED_VERSIONS =
            ReviewedVersions.since("5.0.00").stream().sorted().toList();

    static final String CREATE_GROUP = "create_group";
    static final String GROUP = "groupId";
    static final String ID = "id";
    static final String PARAMETER = "parameterId";
    static final String CREATE = "create";
    static final String MANY = "create_many";
    static final String DEFINITION = "definition";
    static final String DEFINITIONS = "definitions";
    static final String TYPE = "type";
    static final String NORMAL = "normal";
    static final String REPEAT = "repeat";
    static final String OP = "operation";
    static final String EXPECTED_STATE = "expectedState";
    static final String CONFIRM_DELETE = "confirmDelete";

    static final List<String> PARAMETER_WRITE_OPERATIONS = List.of(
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

    static final List<String> BINDING_WRITE_OPERATIONS = List.of(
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
    private final McpParameterBindingWriter bindingWriter = new McpParameterBindingWriter(this);
    private final McpExecutionBridge execution;
    private final McpLabelStyleSupport labelStyles;
    private final Map<String, Object> parameterWriteInputSchema;
    private final Map<String, Object> updateDefinitionInputSchema;
    final Map<String, Object> bindingWriteInputSchema;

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
        this.parameterWriteInputSchema = McpParameterSchemas.parameterWriteInputSchema();
        this.updateDefinitionInputSchema = McpParameterSchemas.updateDefinitionInputSchema();
        this.bindingWriteInputSchema = McpParameterSchemas.bindingWriteInputSchema();
    }

    /**
     * Handles tool catalog.
     *
     * @return the result
     */
    public McpToolCatalog toolCatalog() {
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        McpParameterSchemas.parameterWriteDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        parameterWriteVersionSupport(),
                        execution,
                        arguments -> toolEnvelope(writeParameterOnUi(arguments))),
                McpRegisteredTool.typed(
                        McpParameterSchemas.updateDefinitionToolDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        updateDefinitionVersionSupport(),
                        execution,
                        arguments -> toolEnvelope(updateDefinitionOnUi(arguments))),
                McpRegisteredTool.typed(
                        McpParameterSchemas.bindingWriteDefinition(),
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
        return List.of(
                McpParameterSchemas.parameterWriteDefinition(),
                McpParameterSchemas.updateDefinitionToolDefinition(),
                McpParameterSchemas.bindingWriteDefinition());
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

    static String decodeUriSegment(final String value) {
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
        return bindingWriter.writeBindingOnUi(arguments);
    }

    Map<String, Object> attachPostState(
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

    CubismModel activeModel() {
        return cubism.model().active();
    }

    CubismFacade cubism() {
        return cubism;
    }
}
