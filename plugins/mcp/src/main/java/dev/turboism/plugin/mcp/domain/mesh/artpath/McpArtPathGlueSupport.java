package dev.turboism.plugin.mcp.domain.mesh.artpath;

import static dev.turboism.plugin.mcp.support.McpDomainSupport.envelope;
import static dev.turboism.plugin.mcp.support.McpJsonSupport.safeMessage;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.domain.common.McpListQuery;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.permission.CubismPermissionException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Shared envelope, history, provider, state-token, and JSON Schema helpers parameterized for the
 * exact-version ArtPath and Glue MCP authoring domains.
 */
public final class McpArtPathGlueSupport {

    private final String capabilityId;
    private final List<String> supportedVersions;
    private final String targetKind;
    private final Map<String, Object> itemSchema;
    private final int maxLimit;

    /** Creates a domain support instance parameterized by capability, versions, target kind, and item schema. */
    McpArtPathGlueSupport(
            final String capabilityId,
            final List<String> supportedVersions,
            final String targetKind,
            final Map<String, Object> itemSchema,
            final int maxLimit) {
        this.capabilityId = Objects.requireNonNull(capabilityId, "capabilityId");
        this.supportedVersions = List.copyOf(Objects.requireNonNull(supportedVersions, "supportedVersions"));
        this.targetKind = Objects.requireNonNull(targetKind, "targetKind");
        this.itemSchema = Objects.requireNonNull(itemSchema, "itemSchema");
        this.maxLimit = maxLimit;
    }

    Map<String, Object> target(final Object id) {
        return target(targetKind, id);
    }

    Map<String, Object> target(final String kind, final Object id) {
        if (!(id instanceof String text) || text.isBlank()) return null;
        return immutableMap(entry("kind", Objects.requireNonNull(kind, "kind")), entry("id", text));
    }

    McpVersionSupport readVersionSupport(final String listDescription, final String getDescription) {
        return readVersionSupport(listDescription, getDescription, List.of());
    }

    McpVersionSupport readVersionSupport(
            final String listDescription,
            final String getDescription,
            final List<Map.Entry<String, String>> extraOperations) {
        final ArrayList<McpVersionSupport.OperationSupport> operations = new ArrayList<>(2 + extraOperations.size());
        operations.add(McpVersionSupport.OperationSupport.available(
                "list",
                McpOperationEffect.READ,
                true,
                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                supportedVersions,
                listDescription));
        operations.add(McpVersionSupport.OperationSupport.available(
                "get",
                McpOperationEffect.READ,
                true,
                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                supportedVersions,
                getDescription));
        for (Map.Entry<String, String> extra : extraOperations) {
            operations.add(McpVersionSupport.OperationSupport.available(
                    extra.getKey(),
                    McpOperationEffect.READ,
                    true,
                    McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                    supportedVersions,
                    extra.getValue()));
        }
        return McpVersionSupport.exact("cubism.editor-model.objects.read", supportedVersions, List.copyOf(operations));
    }

    McpVersionSupport writeVersionSupport(final List<String> writeOperations, final String description) {
        final ArrayList<McpVersionSupport.OperationSupport> operations = new ArrayList<>();
        for (String operation : writeOperations) {
            operations.add(McpVersionSupport.OperationSupport.available(
                    operation,
                    McpOperationEffect.UNDOABLE_WRITE,
                    true,
                    McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                    supportedVersions,
                    description));
        }
        return McpVersionSupport.exact(capabilityId, supportedVersions, List.copyOf(operations));
    }

    Map<String, Object> dispatchRead(
            final Map<String, Object> arguments,
            final Supplier<Map<String, Object>> safeStateToken,
            final Function<Map<String, Object>, Map<String, Object>> listOp,
            final Function<Map<String, Object>, Map<String, Object>> getOp,
            final String notFoundCode,
            final String notFoundMessage,
            final String noProviderMessage,
            final Function<RuntimeException, String> fallbackCode) {
        return dispatchRead(
                arguments,
                safeStateToken,
                Map.of("list", listOp, "get", getOp),
                "operation must be list or get",
                notFoundCode,
                notFoundMessage,
                noProviderMessage,
                fallbackCode);
    }

    Map<String, Object> dispatchRead(
            final Map<String, Object> arguments,
            final Supplier<Map<String, Object>> safeStateToken,
            final Map<String, Function<Map<String, Object>, Map<String, Object>>> operations,
            final String invalidOperationMessage,
            final String notFoundCode,
            final String notFoundMessage,
            final String noProviderMessage,
            final Function<RuntimeException, String> fallbackCode) {
        String operation = "unknown";
        try {
            final Map<String, Object> checked = copyObject(arguments, "arguments");
            final Object rawOp = checked.get("operation");
            if (!(rawOp instanceof String text) || text.isBlank()) {
                throw new IllegalArgumentException("operation must be a non-blank string");
            }
            operation = text;
            final Function<Map<String, Object>, Map<String, Object>> handler = operations.get(operation);
            return envelope(
                    handler != null
                            ? handler.apply(checked)
                            : readFailure(
                                    operation,
                                    "AVAILABLE",
                                    "INVALID_ARGUMENT",
                                    invalidOperationMessage,
                                    safeStateToken.get()));
        } catch (NoActiveModel failure) {
            return envelope(
                    readFailure(operation, "UNAVAILABLE", "NO_ACTIVE_MODEL", "No active Cubism model document", null));
        } catch (NoSuchElementException failure) {
            final Map<String, Object> state = safeStateToken.get();
            return envelope(readFailure(
                    operation, state == null ? "UNAVAILABLE" : "AVAILABLE", notFoundCode, notFoundMessage, state));
        } catch (CubismPermissionException | SecurityException failure) {
            return envelope(readFailure(
                    operation,
                    "UNAVAILABLE",
                    "PERMISSION_DENIED",
                    "The MCP plugin is not permitted to read the active Cubism model",
                    null));
        } catch (UnsupportedOperationException failure) {
            return envelope(readFailure(operation, "UNAVAILABLE", "NO_VERIFIED_PROVIDER", noProviderMessage, null));
        } catch (McpDomainSupport.Stale failure) {
            final Map<String, Object> state = safeStateToken.get();
            return envelope(readFailure(
                    operation,
                    state == null ? "UNAVAILABLE" : "AVAILABLE",
                    "STALE_STATE",
                    safeMessage(failure),
                    state));
        } catch (McpExpectedState.ValidationException failure) {
            final Map<String, Object> state = safeStateToken.get();
            return envelope(readFailure(
                    operation,
                    state == null ? "UNAVAILABLE" : "AVAILABLE",
                    failure.code(),
                    safeMessage(failure),
                    state));
        } catch (IllegalArgumentException failure) {
            final Map<String, Object> state = safeStateToken.get();
            return envelope(readFailure(
                    operation,
                    state == null ? "UNAVAILABLE" : "AVAILABLE",
                    "INVALID_ARGUMENT",
                    safeMessage(failure),
                    state));
        } catch (RuntimeException failure) {
            return envelope(
                    readFailure(operation, "UNAVAILABLE", fallbackCode.apply(failure), safeMessage(failure), null));
        }
    }

    static <T> Map<String, Object> page(
            final List<T> all, final int offset, final int limit, final Function<T, Map<String, Object>> projector) {
        final int from = Math.min(offset, all.size());
        final int to = Math.min(all.size(), from + limit);
        final ArrayList<Map<String, Object>> items = new ArrayList<>(to - from);
        for (int index = from; index < to; index++) {
            items.add(projector.apply(all.get(index)));
        }
        final Integer nextOffset = to < all.size() ? to : null;
        return linked(
                entry("items", List.copyOf(items)),
                entry("offset", offset),
                entry("limit", limit),
                entry("total", all.size()),
                entry("nextOffset", nextOffset));
    }

    static <T> Map<String, Object> page(
            final List<T> all,
            final int offset,
            final int limit,
            final StateView context,
            final Function<T, Map<String, Object>> projector) {
        final Map<String, Object> result = page(all, offset, limit, projector);
        final Map<String, Object> snapshot = snapshotState(context);
        result.put(McpListQuery.SNAPSHOT_STATE, snapshot);
        if (snapshot == null) {
            result.put(McpListQuery.SNAPSHOT_STATE_AVAILABILITY, "UNAVAILABLE");
        }
        return result;
    }

    static Map<String, Object> snapshotState(final StateView context) {
        if (context == null || context.history().availability() != HistorySnapshot.Availability.AVAILABLE) {
            return null;
        }
        return new McpExpectedState.Snapshot(
                        context.document().documentId(),
                        context.modelSnapshot().modelId(),
                        context.history().generation(),
                        context.history().revision())
                .toMap();
    }

    void verifyReadExpectedState(final Map<String, Object> arguments, final StateView actual) {
        if (!arguments.containsKey(McpListQuery.EXPECTED_STATE)) return;
        final Map<String, Object> expected = copyObject(arguments.get(McpListQuery.EXPECTED_STATE), "expectedState");
        final boolean fullToken =
                expected.containsKey("historyAvailability") || expected.containsKey("providerVersion");
        final Map<String, Object> core = new LinkedHashMap<>();
        for (String key : List.of("documentId", "modelId", "historyGeneration", "historyRevision")) {
            if (expected.containsKey(key)) core.put(key, expected.get(key));
        }
        if (fullToken) {
            only(
                    expected,
                    "documentId",
                    "modelId",
                    "historyAvailability",
                    "historyGeneration",
                    "historyRevision",
                    "providerVersion");
            if (!(expected.get("historyAvailability") instanceof String avail) || avail.isBlank()) {
                throw new McpExpectedState.ValidationException(
                        "INVALID_ARGUMENT", "expectedState.historyAvailability must be a non-blank string");
            }
            if (!(expected.get("providerVersion") instanceof String version) || version.isBlank()) {
                throw new McpExpectedState.ValidationException(
                        "INVALID_ARGUMENT", "expectedState.providerVersion must be a non-blank string");
            }
        }
        final McpExpectedState.Snapshot parsed = McpExpectedState.parseRequired(fullToken ? core : expected);
        if (actual.history().availability() != HistorySnapshot.Availability.AVAILABLE) {
            throw new McpExpectedState.ValidationException("HISTORY_UNAVAILABLE", "Native Undo history is unavailable");
        }
        if (!actual.document().documentId().equals(parsed.documentId())) {
            throw new McpDomainSupport.Stale(
                    "expectedState does not match current documentId. " + McpListQuery.STALE_RECOVERY_HINT);
        }
        if (!actual.modelSnapshot().modelId().equals(parsed.modelId())) {
            throw new McpDomainSupport.Stale(
                    "expectedState does not match current modelId. " + McpListQuery.STALE_RECOVERY_HINT);
        }
        if (actual.history().generation() != parsed.historyGeneration()) {
            throw new McpDomainSupport.Stale(
                    "expectedState does not match current historyGeneration. " + McpListQuery.STALE_RECOVERY_HINT);
        }
        if (actual.history().revision() != parsed.historyRevision()) {
            throw new McpDomainSupport.Stale(
                    "expectedState does not match current historyRevision. " + McpListQuery.STALE_RECOVERY_HINT);
        }
        if (fullToken) {
            if (!Objects.equals(
                    expected.get("historyAvailability"),
                    actual.history().availability().name())) {
                throw new McpDomainSupport.Stale("expectedState does not match current historyAvailability. "
                        + McpListQuery.STALE_RECOVERY_HINT);
            }
            if (!Objects.equals(expected.get("providerVersion"), actual.providerVersion())) {
                throw new McpDomainSupport.Stale(
                        "expectedState does not match current providerVersion. " + McpListQuery.STALE_RECOVERY_HINT);
            }
        }
    }

    void requireExpectedState(
            final Object expectedValue,
            final DocumentSnapshot document,
            final ModelSnapshot modelSnapshot,
            final HistorySnapshot history,
            final String providerVersion) {
        if (expectedValue == null) return;
        final Map<String, Object> expected = copyObject(expectedValue, "expectedState");
        only(
                expected,
                "documentId",
                "modelId",
                "historyAvailability",
                "historyGeneration",
                "historyRevision",
                "providerVersion");
        final Map<String, Object> current = stateToken(document, modelSnapshot, history, providerVersion);
        for (String field : List.of(
                "documentId",
                "modelId",
                "historyAvailability",
                "historyGeneration",
                "historyRevision",
                "providerVersion")) {
            if (!Objects.equals(expected.get(field), current.get(field))) {
                throw new McpDomainSupport.Stale("expectedState does not match current " + field);
            }
        }
    }

    static void only(final Map<String, Object> values, final String... names) {
        final List<String> allowed = List.of(names);
        for (String key : values.keySet()) {
            if (!allowed.contains(key)) {
                throw new IllegalArgumentException("unsupported argument: " + key);
            }
        }
    }

    static Map<String, Object> copyObject(final Map<String, Object> value, final String label) {
        Objects.requireNonNull(value, label);
        return Collections.unmodifiableMap(new LinkedHashMap<>(value));
    }

    static Map<String, Object> copyObject(final Object value, final String label) {
        if (!(value instanceof Map<?, ?> raw)) {
            throw new IllegalArgumentException(label + " must be an object");
        }
        final LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : raw.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                throw new IllegalArgumentException(label + " contains a non-string key");
            }
            result.put(key, entry.getValue());
        }
        return Collections.unmodifiableMap(result);
    }

    /** Common state-token view shared by ArtPath and Glue execution contexts. */
    interface StateView {
        DocumentSnapshot document();

        ModelSnapshot modelSnapshot();

        HistorySnapshot history();

        String providerVersion();
    }

    /** Signals that no active Cubism model document or model snapshot is available. */
    static final class NoActiveModel extends IllegalStateException {
        NoActiveModel(final String message) {
            super(message);
        }
    }

    Map<String, Object> success(final String operation, final StateView context, final Object result) {
        return success(
                operation,
                context.document(),
                context.modelSnapshot(),
                context.history(),
                context.providerVersion(),
                result);
    }

    Map<String, Object> writeSuccess(
            final String operation,
            final String outcome,
            final Map<String, Object> target,
            final Map<String, Object> before,
            final Map<String, Object> after,
            final StateView beforeContext,
            final StateView afterContext) {
        return writeSuccess(
                operation,
                outcome,
                target,
                before,
                after,
                beforeContext.history(),
                afterContext.document(),
                afterContext.modelSnapshot(),
                afterContext.history(),
                afterContext.providerVersion());
    }

    Map<String, Object> stateToken(final StateView context) {
        return stateToken(context.document(), context.modelSnapshot(), context.history(), context.providerVersion());
    }

    Map<String, Object> safeStateToken(final Supplier<? extends StateView> contextSupplier) {
        try {
            return stateToken(contextSupplier.get());
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    void requireExpectedState(final Object expectedValue, final StateView actual) {
        requireExpectedState(
                expectedValue, actual.document(), actual.modelSnapshot(), actual.history(), actual.providerVersion());
    }

    Map<String, Object> success(
            final String operation,
            final DocumentSnapshot document,
            final ModelSnapshot modelSnapshot,
            final HistorySnapshot history,
            final String providerVersion,
            final Object result) {
        return immutableMap(
                entry("ok", true),
                entry("operation", operation),
                entry("availability", "AVAILABLE"),
                entry("provider", provider(providerVersion)),
                entry("stateToken", stateToken(document, modelSnapshot, history, providerVersion)),
                entry("result", result));
    }

    Map<String, Object> readFailure(
            final String operation,
            final String availability,
            final String code,
            final String message,
            final Map<String, Object> stateToken) {
        return immutableMap(
                entry("ok", false),
                entry("operation", operation),
                entry("availability", availability),
                entry("provider", providerForState(stateToken)),
                entry("stateToken", stateToken),
                entry("error", immutableMap(entry("code", code), entry("message", message))));
    }

    Map<String, Object> writeSuccess(
            final String operation,
            final String outcome,
            final Map<String, Object> target,
            final Map<String, Object> before,
            final Map<String, Object> after,
            final HistorySnapshot beforeHistory,
            final DocumentSnapshot afterDocument,
            final ModelSnapshot afterModelSnapshot,
            final HistorySnapshot afterHistory,
            final String afterProviderVersion) {
        return immutableMap(
                entry("ok", true),
                entry("operation", operation),
                entry("outcome", outcome),
                entry("target", target),
                entry("provider", provider(afterProviderVersion)),
                entry("result", immutableMap(entry("before", before), entry("after", after), entry("readback", after))),
                entry("history", history(beforeHistory, afterHistory)),
                entry("stateToken", stateToken(afterDocument, afterModelSnapshot, afterHistory, afterProviderVersion)));
    }

    Map<String, Object> writeFailure(
            final String operation,
            final String outcome,
            final String code,
            final String message,
            final Map<String, Object> target,
            final Map<String, Object> stateToken) {
        return immutableMap(
                entry("ok", false),
                entry("operation", operation),
                entry("outcome", outcome),
                entry("target", target),
                entry("provider", providerForState(stateToken)),
                entry("stateToken", stateToken),
                entry("error", immutableMap(entry("code", code), entry("message", message))));
    }

    Map<String, Object> provider() {
        return provider(null);
    }

    Map<String, Object> provider(final String activeVersion) {
        return immutableMap(
                entry("capabilityId", capabilityId),
                entry("supportedVersions", supportedVersions),
                entry("activeVersion", activeVersion));
    }

    Map<String, Object> providerForState(final Map<String, Object> stateToken) {
        if (stateToken != null
                && stateToken.get("providerVersion") instanceof String version
                && supportedVersions.contains(version)) {
            return provider(version);
        }
        return provider();
    }

    Map<String, Object> stateToken(
            final DocumentSnapshot document,
            final ModelSnapshot modelSnapshot,
            final HistorySnapshot history,
            final String providerVersion) {
        return immutableMap(
                entry("documentId", document.documentId()),
                entry("modelId", modelSnapshot.modelId()),
                entry("historyAvailability", history.availability().name()),
                entry("historyGeneration", history.generation()),
                entry("historyRevision", history.revision()),
                entry("providerVersion", providerVersion));
    }

    static Map<String, Object> history(final HistorySnapshot before, final HistorySnapshot after) {
        final HistoryEntry appended = newHistoryEntry(before, after);
        final int entriesAdded = appended == null ? 0 : 1;
        final String label = appended == null ? null : appended.label();
        return immutableMap(
                entry("availability", after.availability().name()),
                entry("generation", after.generation()),
                entry("revisionBefore", before.revision()),
                entry("revisionAfter", after.revision()),
                entry("positionBefore", before.position()),
                entry("positionAfter", after.position()),
                entry("entriesAdded", entriesAdded),
                entry(
                        "entryId",
                        appended == null
                                ? null
                                : appended.entryId().map(id -> id.value()).orElse(null)),
                entry(
                        "transactionId",
                        appended == null ? null : appended.transactionId().orElse(null)),
                entry("label", label));
    }

    static HistoryEntry newHistoryEntry(final HistorySnapshot before, final HistorySnapshot after) {
        if (before.availability() != HistorySnapshot.Availability.AVAILABLE
                || after.availability() != HistorySnapshot.Availability.AVAILABLE
                || before.generation() != after.generation()
                || after.revision() <= before.revision()
                || !before.documentBindingId().equals(after.documentBindingId())
                || !before.managerBindingId().equals(after.managerBindingId())) {
            return null;
        }
        if (after.entries().isEmpty() || after.entries().size() != after.position()) return null;
        final int index = after.position() - 1;
        if (index == before.position()) {
            if (!before.entries().subList(0, index).equals(after.entries().subList(0, index))) return null;
        } else if (!isHistoryRollover(before, after)) return null;
        final HistoryEntry appended = after.entries().get(index);
        for (HistoryEntry existing : before.entries()) {
            if (appended.entryId().isPresent()
                    ? appended.entryId().equals(existing.entryId())
                    : appended.equals(existing)) {
                return null; // Moving onto an existing redo entry is not a new commit.
            }
        }
        return appended;
    }

    private static boolean isHistoryRollover(final HistorySnapshot before, final HistorySnapshot after) {
        if (before.position() != before.entries().size() || before.position() != after.position()) return false;
        if (after.entries().get(after.position() - 1).entryId().isEmpty()) return false;
        for (int index = 0; index < after.position() - 1; index++) {
            final HistoryEntry old = before.entries().get(index + 1);
            if (old.entryId().isEmpty()) return false;
            final HistoryEntry shifted = new HistoryEntry(
                    index,
                    old.label(),
                    old.significant(),
                    old.action(),
                    old.entryId(),
                    old.transactionId(),
                    old.detail());
            if (!shifted.equals(after.entries().get(index))) return false;
        }
        return true;
    }

    Map<String, Object> readOutputSchema() {
        return readOutputSchema(List.of());
    }

    Map<String, Object> readOutputSchema(final List<Map.Entry<String, Map<String, Object>>> extraResultSchemas) {
        final ArrayList<Map<String, Object>> alternatives = new ArrayList<>(3 + extraResultSchemas.size());
        alternatives.add(readSuccessSchema("list", pageSchema()));
        alternatives.add(readSuccessSchema("get", itemSchema));
        for (Map.Entry<String, Map<String, Object>> extra : extraResultSchemas) {
            alternatives.add(readSuccessSchema(extra.getKey(), extra.getValue()));
        }
        alternatives.add(failureSchema());
        return immutableMap(
                entry("$schema", "https://json-schema.org/draft/2020-12/schema"),
                entry("oneOf", List.copyOf(alternatives)));
    }

    private Map<String, Object> readSuccessSchema(final String operation, final Map<String, Object> resultSchema) {
        return object(
                linked(
                        entry("ok", constant(true)),
                        entry("operation", constant(operation)),
                        entry("availability", constant("AVAILABLE")),
                        entry("provider", providerSchema()),
                        entry("stateToken", stateTokenSchema()),
                        entry("result", resultSchema)),
                List.of("ok", "operation", "availability", "provider", "stateToken", "result"));
    }

    Map<String, Object> writeOutputSchema(final List<String> writeOperations) {
        return writeOutputSchema(writeOperations, List.of(), null, null);
    }

    record ExtraWriteBranch(List<String> operations, String targetKind, Map<String, Object> itemSchema) {}

    Map<String, Object> writeOutputSchema(
            final List<String> primaryOperations,
            final List<String> secondaryOperations,
            final String secondaryTargetKind,
            final Map<String, Object> secondaryItemSchema) {
        final List<ExtraWriteBranch> extras =
                (!secondaryOperations.isEmpty() && secondaryTargetKind != null && secondaryItemSchema != null)
                        ? List.of(new ExtraWriteBranch(secondaryOperations, secondaryTargetKind, secondaryItemSchema))
                        : List.of();
        return writeOutputSchema(primaryOperations, extras);
    }

    Map<String, Object> writeOutputSchema(
            final List<String> primaryOperations, final List<ExtraWriteBranch> extraBranches) {
        final ArrayList<Map<String, Object>> branches = new ArrayList<>();
        branches.add(writeSuccessBranch(primaryOperations, targetSchema(targetKind), writeResultSchema(itemSchema)));
        final ArrayList<Map<String, Object>> targetSchemas = new ArrayList<>();
        targetSchemas.add(targetSchema(targetKind));
        for (final ExtraWriteBranch extra : extraBranches) {
            final Map<String, Object> extraTarget = targetSchema(extra.targetKind());
            branches.add(writeSuccessBranch(extra.operations(), extraTarget, writeResultSchema(extra.itemSchema())));
            targetSchemas.add(extraTarget);
        }
        final Map<String, Object> failureTargetSchema;
        if (targetSchemas.size() > 1) {
            targetSchemas.add(immutableMap(entry("type", "null")));
            failureTargetSchema = immutableMap(entry("oneOf", List.copyOf(targetSchemas)));
        } else {
            failureTargetSchema = nullable(targetSchema(targetKind));
        }
        branches.add(object(
                linked(
                        entry("ok", constant(false)),
                        entry("operation", stringSchema()),
                        entry(
                                "outcome",
                                enumSchema(List.of(
                                        "NOT_APPLIED",
                                        "REJECTED_STALE",
                                        "UNAVAILABLE",
                                        "ROLLED_BACK",
                                        "RECOVERY_FAILED",
                                        "OUTCOME_UNKNOWN"))),
                        entry("target", failureTargetSchema),
                        entry("provider", providerSchema()),
                        entry("stateToken", nullable(stateTokenSchema())),
                        entry(
                                "error",
                                object(
                                        linked(entry("code", stringSchema()), entry("message", stringSchema())),
                                        List.of("code", "message")))),
                List.of("ok", "operation", "outcome", "target", "provider", "stateToken", "error")));
        return immutableMap(
                entry("$schema", "https://json-schema.org/draft/2020-12/schema"),
                entry("oneOf", List.copyOf(branches)));
    }

    private Map<String, Object> writeSuccessBranch(
            final List<String> operations,
            final Map<String, Object> targetBranchSchema,
            final Map<String, Object> resultBranchSchema) {
        return object(
                linked(
                        entry("ok", constant(true)),
                        entry("operation", enumSchema(operations)),
                        entry("outcome", enumSchema(List.of("APPLIED", "NO_CHANGE"))),
                        entry("target", targetBranchSchema),
                        entry("provider", providerSchema()),
                        entry("result", resultBranchSchema),
                        entry("history", historySchema()),
                        entry("stateToken", stateTokenSchema())),
                List.of("ok", "operation", "outcome", "target", "provider", "result", "history", "stateToken"));
    }

    Map<String, Object> writeResultSchema() {
        return writeResultSchema(itemSchema);
    }

    Map<String, Object> writeResultSchema(final Map<String, Object> entrySchema) {
        return object(
                linked(
                        entry("before", nullable(entrySchema)),
                        entry("after", nullable(entrySchema)),
                        entry("readback", nullable(entrySchema))),
                List.of("before", "after", "readback"));
    }

    Map<String, Object> targetSchema() {
        return targetSchema(targetKind);
    }

    Map<String, Object> targetSchema(final String kind) {
        return object(linked(entry("kind", constant(kind)), entry("id", stringSchema())), List.of("kind", "id"));
    }

    Map<String, Object> pageSchema() {
        return pageSchema(itemSchema);
    }

    Map<String, Object> pageSchema(final Map<String, Object> entrySchema) {
        return object(
                linked(
                        entry("items", array(entrySchema)),
                        entry("offset", nonNegativeInteger()),
                        entry("limit", integer(1, maxLimit)),
                        entry("total", nonNegativeInteger()),
                        entry("nextOffset", nullableNonNegativeInteger()),
                        entry(McpListQuery.SNAPSHOT_STATE, nullable(McpExpectedState.schema())),
                        entry(
                                McpListQuery.SNAPSHOT_STATE_AVAILABILITY,
                                enumSchema(List.of("AVAILABLE", "UNAVAILABLE")))),
                List.of("items", "offset", "limit", "total", "nextOffset", McpListQuery.SNAPSHOT_STATE));
    }

    static Map<String, Object> historySchema() {
        return object(
                linked(
                        entry("availability", enumSchema(List.of("AVAILABLE", "UNAVAILABLE"))),
                        entry("generation", nonNegativeInteger()),
                        entry("revisionBefore", nonNegativeInteger()),
                        entry("revisionAfter", nonNegativeInteger()),
                        entry("positionBefore", nonNegativeInteger()),
                        entry("positionAfter", nonNegativeInteger()),
                        entry("entriesAdded", nonNegativeInteger()),
                        entry("entryId", nullableString()),
                        entry("transactionId", nullableString()),
                        entry("label", nullableString())),
                List.of(
                        "availability",
                        "generation",
                        "revisionBefore",
                        "revisionAfter",
                        "positionBefore",
                        "positionAfter",
                        "entriesAdded",
                        "entryId",
                        "transactionId",
                        "label"));
    }

    Map<String, Object> providerSchema() {
        return object(
                linked(
                        entry("capabilityId", constant(capabilityId)),
                        entry(
                                "supportedVersions",
                                immutableMap(
                                        entry("type", "array"),
                                        entry("items", enumSchema(supportedVersions)),
                                        entry("minItems", supportedVersions.size()),
                                        entry("maxItems", supportedVersions.size()))),
                        entry(
                                "activeVersion",
                                immutableMap(
                                        entry("type", List.of("string", "null")),
                                        entry(
                                                "enum",
                                                Stream.concat(supportedVersions.stream(), Stream.of((String) null))
                                                        .toList())))),
                List.of("capabilityId", "supportedVersions", "activeVersion"));
    }

    Map<String, Object> stateTokenSchema() {
        return object(
                linked(
                        entry("documentId", stringSchema()),
                        entry("modelId", stringSchema()),
                        entry("historyAvailability", enumSchema(List.of("AVAILABLE", "UNAVAILABLE"))),
                        entry("historyGeneration", nonNegativeInteger()),
                        entry("historyRevision", nonNegativeInteger()),
                        entry("providerVersion", enumSchema(supportedVersions))),
                List.of(
                        "documentId",
                        "modelId",
                        "historyAvailability",
                        "historyGeneration",
                        "historyRevision",
                        "providerVersion"));
    }

    Map<String, Object> failureSchema() {
        return object(
                linked(
                        entry("ok", constant(false)),
                        entry("operation", stringSchema()),
                        entry("availability", enumSchema(List.of("AVAILABLE", "UNAVAILABLE"))),
                        entry("provider", providerSchema()),
                        entry("stateToken", nullable(stateTokenSchema())),
                        entry(
                                "error",
                                object(
                                        linked(entry("code", stringSchema()), entry("message", stringSchema())),
                                        List.of("code", "message")))),
                List.of("ok", "operation", "availability", "provider", "stateToken", "error"));
    }
}
