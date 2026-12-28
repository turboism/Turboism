package dev.turboism.adapter.cubism.editor.history.decoder;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.runtime.json.RuntimeJson;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Immutable JSON-driven catalog mapping decoded semantic history facts to {@link CubismOperation}.
 *
 * <p>Loaded once at class initialization from {@code /dev/turboism/adapter/cubism/editor-history-operations.json}
 * and merged with the domain property rules from {@link NativeHistoryDomainCatalog} into O(1) lookup tables.
 * Fails closed to an empty catalog if the resource cannot be parsed so runtime history classification safely
 * falls back to {@link CubismOperation#EXECUTE_EDITOR_COMMAND}.</p>
 */
public final class NativeHistoryOperationCatalog {

    private static final String RESOURCE_PATH = "/dev/turboism/adapter/cubism/editor-history-operations.json";
    private static final NativeHistoryOperationCatalog INSTANCE = load();

    private final boolean loaded;
    private final Map<PropertyOperationKey, CubismOperation> propertyOperations;
    private final Map<TargetOperationKey, CubismOperation> targetOperations;
    private final Map<String, CubismOperation> moveOperations;

    private NativeHistoryOperationCatalog(
            final boolean loaded,
            final Map<PropertyOperationKey, CubismOperation> propertyOperations,
            final Map<TargetOperationKey, CubismOperation> targetOperations,
            final Map<String, CubismOperation> moveOperations) {
        this.loaded = loaded;
        this.propertyOperations = Collections.unmodifiableMap(propertyOperations);
        this.targetOperations = Collections.unmodifiableMap(targetOperations);
        this.moveOperations = Collections.unmodifiableMap(moveOperations);
    }

    /**
     * Returns the singleton operation catalog loaded from the bundled JSON resource.
     *
     * @return the immutable operation catalog instance
     */
    public static NativeHistoryOperationCatalog instance() {
        return INSTANCE;
    }

    /**
     * Reports whether the bundled declarative JSON catalog loaded cleanly.
     *
     * @return {@code true} when the JSON resource was parsed without error
     */
    public boolean isLoaded() {
        return loaded;
    }

    /**
     * Looks up the declared {@link CubismOperation} for a {@code (targetType, changeOperation, property)} triple.
     *
     * @param targetType the projected history target type
     * @param changeOperation the history change operation
     * @param property the canonical history property name
     * @return the mapped {@link CubismOperation}, or empty when unmapped
     */
    public Optional<CubismOperation> operationForProperty(
            final String targetType, final HistoryChange.Operation changeOperation, final String property) {
        return operationForProperty(targetType, changeOperation, property, null);
    }

    /**
     * Looks up the declared {@link CubismOperation} for a {@code (targetType, changeOperation, property, editContextKind)}
     * tuple, falling back to the context-agnostic mapping when no context-specific rule is declared.
     *
     * @param targetType the projected history target type
     * @param changeOperation the history change operation
     * @param property the canonical history property name
     * @param editContextKind the edit context kind, or {@code null} for context-agnostic lookup
     * @return the mapped {@link CubismOperation}, or empty when unmapped
     */
    public Optional<CubismOperation> operationForProperty(
            final String targetType,
            final HistoryChange.Operation changeOperation,
            final String property,
            final HistoryEditContext.Kind editContextKind) {
        if (targetType == null || changeOperation == null || property == null) {
            return Optional.empty();
        }
        if (editContextKind != null) {
            final CubismOperation scoped = propertyOperations.get(
                    new PropertyOperationKey(targetType, changeOperation, property, editContextKind));
            if (scoped != null) {
                return Optional.of(scoped);
            }
        }
        return Optional.ofNullable(
                propertyOperations.get(new PropertyOperationKey(targetType, changeOperation, property, null)));
    }

    /**
     * Looks up the declared {@link CubismOperation} for a target-level {@code ADD} or {@code REMOVE} change.
     *
     * @param targetType the projected history target type
     * @param changeOperation the history change operation
     * @return the mapped {@link CubismOperation}, or empty when unmapped
     */
    public Optional<CubismOperation> operationForTarget(
            final String targetType, final HistoryChange.Operation changeOperation) {
        return operationForTarget(targetType, changeOperation, null);
    }

    /**
     * Looks up the declared {@link CubismOperation} for a target-level {@code ADD} or {@code REMOVE} change,
     * preferring a context-specific rule when declared for {@code editContextKind}.
     *
     * @param targetType the projected history target type
     * @param changeOperation the history change operation
     * @param editContextKind the edit context kind, or {@code null} for context-agnostic lookup
     * @return the mapped {@link CubismOperation}, or empty when unmapped
     */
    public Optional<CubismOperation> operationForTarget(
            final String targetType,
            final HistoryChange.Operation changeOperation,
            final HistoryEditContext.Kind editContextKind) {
        if (targetType == null || changeOperation == null) {
            return Optional.empty();
        }
        if (editContextKind != null) {
            final CubismOperation scoped =
                    targetOperations.get(new TargetOperationKey(targetType, changeOperation, editContextKind));
            if (scoped != null) {
                return Optional.of(scoped);
            }
        }
        return Optional.ofNullable(targetOperations.get(new TargetOperationKey(targetType, changeOperation, null)));
    }

    /**
     * Looks up the declared {@link CubismOperation} for a whole-object {@code MOVE} change on one target type.
     *
     * @param targetType the projected history target type
     * @return the mapped {@link CubismOperation}, or empty when unmapped
     */
    public Optional<CubismOperation> operationForMove(final String targetType) {
        if (targetType == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(moveOperations.get(targetType));
    }

    private static NativeHistoryOperationCatalog load() {
        try (InputStream stream = NativeHistoryOperationCatalog.class.getResourceAsStream(RESOURCE_PATH)) {
            if (stream == null) {
                return empty();
            }
            final JsonNode root = RuntimeJson.strict().readTree(stream);
            final Map<PropertyOperationKey, CubismOperation> propertyOps = new HashMap<>();
            final Map<String, CubismOperation> moveOps = new HashMap<>();
            for (final JsonNode node : root.path("propertyOperations")) {
                final String targetType = text(node, "targetType");
                final HistoryChange.Operation changeOp = HistoryChange.Operation.valueOf(text(node, "changeOperation"));
                final String property = text(node, "property");
                final HistoryEditContext.Kind editContextKind = optionalEditContextKind(node);
                final CubismOperation operation = CubismOperation.valueOf(text(node, "operation"));
                propertyOps.put(new PropertyOperationKey(targetType, changeOp, property, editContextKind), operation);
                if (changeOp == HistoryChange.Operation.MOVE && editContextKind == null) {
                    moveOps.putIfAbsent(targetType, operation);
                }
            }
            for (final NativeHistoryDomainCatalog.PropertyRule rule :
                    NativeHistoryDomainCatalog.instance().properties()) {
                propertyOps.putIfAbsent(
                        new PropertyOperationKey(rule.targetType(), HistoryChange.Operation.SET, rule.property(), null),
                        rule.operation());
            }
            final Map<TargetOperationKey, CubismOperation> targetOps = new HashMap<>();
            for (final JsonNode node : root.path("targetOperations")) {
                final String targetType = text(node, "targetType");
                final HistoryChange.Operation changeOp = HistoryChange.Operation.valueOf(text(node, "changeOperation"));
                final HistoryEditContext.Kind editContextKind = optionalEditContextKind(node);
                final CubismOperation operation = CubismOperation.valueOf(text(node, "operation"));
                targetOps.put(new TargetOperationKey(targetType, changeOp, editContextKind), operation);
            }
            for (final NativeHistoryDomainCatalog.ListTargetRule rule :
                    NativeHistoryDomainCatalog.instance().listTargets()) {
                targetOps.putIfAbsent(
                        new TargetOperationKey(rule.targetType(), HistoryChange.Operation.ADD, null), rule.operation());
                targetOps.putIfAbsent(
                        new TargetOperationKey(rule.targetType(), HistoryChange.Operation.REMOVE, null),
                        rule.operation());
            }
            return new NativeHistoryOperationCatalog(true, propertyOps, targetOps, moveOps);
        } catch (IOException | RuntimeException ignored) {
            return empty();
        }
    }

    private static NativeHistoryOperationCatalog empty() {
        return new NativeHistoryOperationCatalog(false, Map.of(), Map.of(), Map.of());
    }

    private static HistoryEditContext.Kind optionalEditContextKind(final JsonNode node) {
        final JsonNode value = node.path("editContextKind");
        if (value.isMissingNode() || value.isNull()) {
            return null;
        }
        return HistoryEditContext.Kind.valueOf(text(node, "editContextKind"));
    }

    private static String text(final JsonNode node, final String field) {
        final JsonNode value = node.path(field);
        if (!value.isTextual() || value.asText().isBlank()) {
            throw new IllegalArgumentException("Missing required text field: " + field);
        }
        return value.asText();
    }

    private record PropertyOperationKey(
            String targetType,
            HistoryChange.Operation changeOperation,
            String property,
            HistoryEditContext.Kind editContextKind) {}

    private record TargetOperationKey(
            String targetType, HistoryChange.Operation changeOperation, HistoryEditContext.Kind editContextKind) {}
}
