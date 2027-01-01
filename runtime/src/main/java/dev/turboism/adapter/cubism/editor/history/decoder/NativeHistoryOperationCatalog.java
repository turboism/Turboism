package dev.turboism.adapter.cubism.editor.history.decoder;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.runtime.json.RuntimeJson;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Immutable JSON-driven catalog mapping decoded semantic history facts to {@link CubismOperation},
 * together with compiled operation-combination rules shared by native and Swing history pipelines.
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
    private final Map<String, OperationFamily> operationFamilies;
    private final Map<String, CubismOperation> singleTargetPropertyOperations;
    private final Map<String, Set<CubismOperation>> singleTargetPropertyFamilyMembers;
    private final Map<OperationPair, CubismOperation> nativePairCombinations;
    private final Map<OperationPair, CubismOperation> compoundPairCombinations;

    private NativeHistoryOperationCatalog(
            final boolean loaded,
            final Map<PropertyOperationKey, CubismOperation> propertyOperations,
            final Map<TargetOperationKey, CubismOperation> targetOperations,
            final Map<String, CubismOperation> moveOperations,
            final Map<String, OperationFamily> operationFamilies,
            final Map<String, CubismOperation> singleTargetPropertyOperations,
            final Map<String, Set<CubismOperation>> singleTargetPropertyFamilyMembers,
            final Map<OperationPair, CubismOperation> nativePairCombinations,
            final Map<OperationPair, CubismOperation> compoundPairCombinations) {
        this.loaded = loaded;
        this.propertyOperations = Collections.unmodifiableMap(propertyOperations);
        this.targetOperations = Collections.unmodifiableMap(targetOperations);
        this.moveOperations = Collections.unmodifiableMap(moveOperations);
        this.operationFamilies = Collections.unmodifiableMap(operationFamilies);
        this.singleTargetPropertyOperations = Collections.unmodifiableMap(singleTargetPropertyOperations);
        this.singleTargetPropertyFamilyMembers = Collections.unmodifiableMap(singleTargetPropertyFamilyMembers);
        this.nativePairCombinations = Collections.unmodifiableMap(nativePairCombinations);
        this.compoundPairCombinations = Collections.unmodifiableMap(compoundPairCombinations);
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

    /**
     * Combines two proven native history operations within one leaf or uniform group.
     *
     * @param current the accumulated operation so far, or {@code null} for the first change
     * @param next the next operation to fold in
     * @param confirmedSingleTargetType the verified single target type shared by all combined edits
     *     on the same single subject, or {@code null} when not established
     * @return the combined {@link CubismOperation}, or {@code null} when the pair cannot be safely folded
     */
    public CubismOperation combineOperations(
            final CubismOperation current, final CubismOperation next, final String confirmedSingleTargetType) {
        return combine(current, next, confirmedSingleTargetType, nativePairCombinations);
    }

    /**
     * Combines two proven operations within a Swing compound edit, excluding rules marked
     * {@code allowInCompound: false} that depend on native leaf-level guards.
     *
     * @param current the accumulated operation so far, or {@code null} for the first child
     * @param next the next operation to fold in
     * @param confirmedSingleTargetType the verified single target type shared by all combined edits
     *     on the same single subject, or {@code null} when not established
     * @return the combined {@link CubismOperation}, or {@code null} when the pair cannot be safely folded
     */
    public CubismOperation combineCompoundOperations(
            final CubismOperation current, final CubismOperation next, final String confirmedSingleTargetType) {
        return combine(current, next, confirmedSingleTargetType, compoundPairCombinations);
    }

    /**
     * Returns the declared operation families keyed by family name.
     *
     * @return unmodifiable map of declared operation families
     */
    public Map<String, OperationFamily> operationFamilies() {
        return operationFamilies;
    }

    /**
     * Returns the declared mapping from single target type to ordinary property-update operation.
     *
     * @return unmodifiable map of target type to property-update operation
     */
    public Map<String, CubismOperation> singleTargetPropertyOperations() {
        return singleTargetPropertyOperations;
    }

    /**
     * Returns the precompiled mapping from single target type to the full set of property-family
     * operations eligible to fold with a single-target hierarchy parent change.
     *
     * @return unmodifiable map of target type to unmodifiable set of property-family member operations
     */
    public Map<String, Set<CubismOperation>> singleTargetPropertyFamilyMembers() {
        return singleTargetPropertyFamilyMembers;
    }

    private CubismOperation combine(
            final CubismOperation current,
            final CubismOperation next,
            final String confirmedSingleTargetType,
            final Map<OperationPair, CubismOperation> pairTable) {
        if (next == null) {
            return null;
        }
        if (current == null || current == next) {
            return next;
        }
        final CubismOperation direct = pairTable.get(new OperationPair(current, next));
        if (direct != null) {
            return direct;
        }
        if (confirmedSingleTargetType == null) {
            return null;
        }
        final CubismOperation propertyUpdate = singleTargetPropertyOperations.get(confirmedSingleTargetType);
        if (propertyUpdate != null) {
            final Set<CubismOperation> familyMembers = singleTargetPropertyFamilyMembers.get(confirmedSingleTargetType);
            if (matchesHierarchyParentWithFamilyMember(current, next, familyMembers)) {
                return propertyUpdate;
            }
        }
        return null;
    }

    private static boolean matchesHierarchyParentWithFamilyMember(
            final CubismOperation left, final CubismOperation right, final Set<CubismOperation> familyMembers) {
        if (familyMembers == null) {
            return false;
        }
        return (isHierarchyParentOperation(left) && familyMembers.contains(right))
                || (isHierarchyParentOperation(right) && familyMembers.contains(left));
    }

    private static boolean isHierarchyParentOperation(final CubismOperation operation) {
        return operation == CubismOperation.SET_HIERARCHY_PARENT
                || operation == CubismOperation.DETACH_HIERARCHY_PARENT;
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

            final Map<String, OperationFamily> families = parseOperationFamilies(root.path("operationFamilies"));
            final Map<String, CubismOperation> singleTargetPropOps =
                    parseSingleTargetPropertyOperations(root.path("singleTargetPropertyOperations"));
            final Map<String, Set<CubismOperation>> singleTargetPropFamilyMembers =
                    compileSingleTargetPropertyFamilyMembers(families, singleTargetPropOps);
            final Map<OperationPair, CubismOperation> nativePairs = new HashMap<>();
            final Map<OperationPair, CubismOperation> compoundPairs = new HashMap<>();
            compileCombinationTables(families, root.path("combinationRules"), nativePairs, compoundPairs);

            return new NativeHistoryOperationCatalog(
                    true,
                    propertyOps,
                    targetOps,
                    moveOps,
                    families,
                    singleTargetPropOps,
                    singleTargetPropFamilyMembers,
                    nativePairs,
                    compoundPairs);
        } catch (IOException | RuntimeException ignored) {
            return empty();
        }
    }

    private static Map<String, OperationFamily> parseOperationFamilies(final JsonNode familiesNode) {
        if (familiesNode.isMissingNode() || familiesNode.isNull()) {
            return Map.of();
        }
        if (!familiesNode.isArray()) {
            throw new IllegalArgumentException("operationFamilies must be a JSON array");
        }
        final Map<String, OperationFamily> families = new LinkedHashMap<>();
        for (final JsonNode node : familiesNode) {
            final String name = text(node, "name");
            if (families.containsKey(name)) {
                throw new IllegalArgumentException("Duplicate operation family: " + name);
            }
            final Optional<CubismOperation> collapseTo = optionalOperation(node, "collapseTo");
            final JsonNode membersNode = node.path("members");
            if (!membersNode.isArray() || membersNode.isEmpty()) {
                throw new IllegalArgumentException("Operation family must declare non-empty members: " + name);
            }
            final EnumSet<CubismOperation> members = EnumSet.noneOf(CubismOperation.class);
            for (final JsonNode memberNode : membersNode) {
                if (!memberNode.isTextual() || memberNode.asText().isBlank()) {
                    throw new IllegalArgumentException("Operation family member must be a non-blank string: " + name);
                }
                members.add(CubismOperation.valueOf(memberNode.asText()));
            }
            families.put(name, new OperationFamily(name, collapseTo, members));
        }
        return families;
    }

    private static Map<String, CubismOperation> parseSingleTargetPropertyOperations(final JsonNode mappingNode) {
        if (mappingNode.isMissingNode() || mappingNode.isNull()) {
            return Map.of();
        }
        if (!mappingNode.isObject()) {
            throw new IllegalArgumentException("singleTargetPropertyOperations must be a JSON object");
        }
        final Map<String, CubismOperation> result = new LinkedHashMap<>();
        final Iterator<Map.Entry<String, JsonNode>> fields = mappingNode.fields();
        while (fields.hasNext()) {
            final Map.Entry<String, JsonNode> entry = fields.next();
            final String targetType = entry.getKey();
            final JsonNode value = entry.getValue();
            if (targetType == null
                    || targetType.isBlank()
                    || !value.isTextual()
                    || value.asText().isBlank()) {
                throw new IllegalArgumentException("Invalid singleTargetPropertyOperations entry");
            }
            result.put(targetType, CubismOperation.valueOf(value.asText()));
        }
        return result;
    }

    private static Map<String, Set<CubismOperation>> compileSingleTargetPropertyFamilyMembers(
            final Map<String, OperationFamily> families,
            final Map<String, CubismOperation> singleTargetPropertyOperations) {
        if (singleTargetPropertyOperations.isEmpty()) {
            return Map.of();
        }
        final Map<CubismOperation, EnumSet<CubismOperation>> membersByCollapseTarget = new HashMap<>();
        for (final OperationFamily family : families.values()) {
            if (family.collapseTo().isEmpty()) {
                continue;
            }
            final CubismOperation target = family.collapseTo().orElseThrow();
            membersByCollapseTarget
                    .computeIfAbsent(target, ignored -> EnumSet.noneOf(CubismOperation.class))
                    .addAll(family.members());
        }
        final Map<String, Set<CubismOperation>> result = new LinkedHashMap<>();
        for (final Map.Entry<String, CubismOperation> entry : singleTargetPropertyOperations.entrySet()) {
            final CubismOperation propertyUpdate = entry.getValue();
            final EnumSet<CubismOperation> members = EnumSet.of(propertyUpdate);
            final EnumSet<CubismOperation> familyMembers = membersByCollapseTarget.get(propertyUpdate);
            if (familyMembers != null) {
                members.addAll(familyMembers);
            }
            result.put(entry.getKey(), Collections.unmodifiableSet(members));
        }
        return result;
    }

    private static void compileCombinationTables(
            final Map<String, OperationFamily> families,
            final JsonNode rulesNode,
            final Map<OperationPair, CubismOperation> nativePairs,
            final Map<OperationPair, CubismOperation> compoundPairs) {
        // 1. Broadest layer: intra-family collapses
        for (final OperationFamily family : families.values()) {
            if (family.collapseTo().isEmpty()) {
                continue;
            }
            final CubismOperation target = family.collapseTo().orElseThrow();
            for (final CubismOperation first : family.members()) {
                for (final CubismOperation second : family.members()) {
                    if (first == second) {
                        continue;
                    }
                    final OperationPair pair = new OperationPair(first, second);
                    final CubismOperation existing = nativePairs.put(pair, target);
                    if (existing != null && existing != target) {
                        throw new IllegalArgumentException("Conflicting intra-family collapse rule");
                    }
                    compoundPairs.put(pair, target);
                }
            }
        }

        if (rulesNode.isMissingNode() || rulesNode.isNull()) {
            return;
        }
        if (!rulesNode.isArray()) {
            throw new IllegalArgumentException("combinationRules must be a JSON array");
        }

        final List<JsonNode> familyRules = new ArrayList<>();
        final List<JsonNode> pairRules = new ArrayList<>();
        for (final JsonNode node : rulesNode) {
            final String kind = text(node, "kind");
            if ("FAMILY_WITH_OPERATION".equals(kind)) {
                familyRules.add(node);
            } else if ("PAIR".equals(kind)) {
                pairRules.add(node);
            } else {
                throw new IllegalArgumentException("Unknown combination rule kind: " + kind);
            }
        }

        // 2. Middle layer: family + operation rules
        for (final JsonNode node : familyRules) {
            final String familyName = text(node, "family");
            final OperationFamily family = families.get(familyName);
            if (family == null) {
                throw new IllegalArgumentException("Unknown operation family in combination rule: " + familyName);
            }
            final CubismOperation operation = CubismOperation.valueOf(text(node, "operation"));
            final boolean allowInCompound = optionalBoolean(node, "allowInCompound", true);
            final boolean preserveFamilyMember = optionalBoolean(node, "preserveFamilyMember", false);
            final CubismOperation fixedResult =
                    preserveFamilyMember ? null : CubismOperation.valueOf(text(node, "result"));
            for (final CubismOperation member : family.members()) {
                if (member == operation) {
                    continue;
                }
                final CubismOperation resolved = preserveFamilyMember ? member : fixedResult;
                putSymmetricPair(nativePairs, compoundPairs, member, operation, resolved, allowInCompound);
            }
        }

        // 3. Most specific layer: explicit pair rules (may refine broader family collapses)
        final Set<OperationPair> declaredPairs = new HashSet<>();
        for (final JsonNode node : pairRules) {
            final CubismOperation first = CubismOperation.valueOf(text(node, "first"));
            final CubismOperation second = CubismOperation.valueOf(text(node, "second"));
            if (first == second) {
                throw new IllegalArgumentException("Pair combination rule must reference two distinct operations");
            }
            final CubismOperation result = CubismOperation.valueOf(text(node, "result"));
            final boolean allowInCompound = optionalBoolean(node, "allowInCompound", true);
            final OperationPair forward = new OperationPair(first, second);
            final OperationPair reverse = new OperationPair(second, first);
            if (!declaredPairs.add(forward) || !declaredPairs.add(reverse)) {
                throw new IllegalArgumentException("Duplicate explicit pair combination rule");
            }
            putSymmetricPair(nativePairs, compoundPairs, first, second, result, allowInCompound);
        }
    }

    private static void putSymmetricPair(
            final Map<OperationPair, CubismOperation> nativePairs,
            final Map<OperationPair, CubismOperation> compoundPairs,
            final CubismOperation first,
            final CubismOperation second,
            final CubismOperation result,
            final boolean allowInCompound) {
        final OperationPair forward = new OperationPair(first, second);
        final OperationPair reverse = new OperationPair(second, first);
        nativePairs.put(forward, result);
        nativePairs.put(reverse, result);
        if (allowInCompound) {
            compoundPairs.put(forward, result);
            compoundPairs.put(reverse, result);
        } else {
            compoundPairs.remove(forward);
            compoundPairs.remove(reverse);
        }
    }

    private static NativeHistoryOperationCatalog empty() {
        return new NativeHistoryOperationCatalog(
                false, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of());
    }

    private static HistoryEditContext.Kind optionalEditContextKind(final JsonNode node) {
        final JsonNode value = node.path("editContextKind");
        if (value.isMissingNode() || value.isNull()) {
            return null;
        }
        return HistoryEditContext.Kind.valueOf(text(node, "editContextKind"));
    }

    private static Optional<CubismOperation> optionalOperation(final JsonNode node, final String field) {
        final JsonNode value = node.path(field);
        if (value.isMissingNode() || value.isNull()) {
            return Optional.empty();
        }
        return Optional.of(CubismOperation.valueOf(text(node, field)));
    }

    private static boolean optionalBoolean(final JsonNode node, final String field, final boolean defaultValue) {
        final JsonNode value = node.path(field);
        if (value.isMissingNode() || value.isNull()) {
            return defaultValue;
        }
        if (!value.isBoolean()) {
            throw new IllegalArgumentException("Expected boolean field: " + field);
        }
        return value.asBoolean();
    }

    private static String text(final JsonNode node, final String field) {
        final JsonNode value = node.path(field);
        if (!value.isTextual() || value.asText().isBlank()) {
            throw new IllegalArgumentException("Missing required text field: " + field);
        }
        return value.asText();
    }

    /**
     * Declarative operation family loaded from {@code editor-history-operations.json}.
     *
     * @param name unique family identifier
     * @param collapseTo optional intra-family collapse target operation
     * @param members unmodifiable set of member operations
     */
    public record OperationFamily(String name, Optional<CubismOperation> collapseTo, Set<CubismOperation> members) {

        /**
         * Creates an immutable {@code OperationFamily}.
         *
         * @param name unique family identifier
         * @param collapseTo optional intra-family collapse target operation
         * @param members non-empty set of member operations
         */
        public OperationFamily {
            name = Objects.requireNonNull(name, "name");
            collapseTo = Objects.requireNonNull(collapseTo, "collapseTo");
            members = Collections.unmodifiableSet(EnumSet.copyOf(Objects.requireNonNull(members, "members")));
        }
    }

    private record PropertyOperationKey(
            String targetType,
            HistoryChange.Operation changeOperation,
            String property,
            HistoryEditContext.Kind editContextKind) {}

    private record TargetOperationKey(
            String targetType, HistoryChange.Operation changeOperation, HistoryEditContext.Kind editContextKind) {}

    private record OperationPair(CubismOperation first, CubismOperation second) {}
}
