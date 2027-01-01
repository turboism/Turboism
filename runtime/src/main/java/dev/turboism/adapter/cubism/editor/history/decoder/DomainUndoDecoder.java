package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Projects {@code SimpleUndo} and {@code ListUndo} payloads targeting verified Cubism 5 and
 * Animation domain objects or basic-data wrappers whose selectors are declared in JSON and
 * verified per feature family via {@link VerifiedMemberResolver#authorizesFeature}.
 *
 * <p>Every family fails closed when its selectors are absent or unauthorized on the connected
 * Cubism version (for example, Parameter Controller on Cubism 5.0.x–5.1.x). Never invokes
 * {@link Object#toString()} on untrusted host objects.</p>
 */
final class DomainUndoDecoder {

    private static final String POST_STATE_UNAVAILABLE = "history.detail.post-state-unavailable";

    private DomainUndoDecoder() {}

    /**
     * Attempts to decode a {@code SimpleUndo} payload whose target is a verified Cubism 5 or
     * Animation domain object.
     */
    static Optional<NativeHistoryDecodeResult> tryDecodeSimpleDomain(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        if (target == null) {
            return Optional.empty();
        }
        final VerifiedMemberResolver resolver = context.resolver();
        final NativeHistoryDomainCatalog catalog = NativeHistoryDomainCatalog.instance();
        final String boundedLabel = context.boundedLabel(label);

        final Optional<NativeHistoryDomainCatalog.TargetRule> matchedRule = matchDomainRule(resolver, catalog, target);
        if (matchedRule.isEmpty()) {
            return Optional.empty();
        }
        final NativeHistoryDomainCatalog.TargetRule rule = matchedRule.orElseThrow();
        final HistoryTarget projected = ModelTargetProjection.projectDomainRule(resolver, target, rule);
        final Object afterSnapshot;
        if (redo != null) {
            afterSnapshot = redo;
        } else if (context.mayReadLiveTarget(entry)) {
            afterSnapshot = target;
        } else {
            return Optional.of(NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                    boundedLabel,
                    HistoryAction.DetailLevel.PARTIAL,
                    HistoryOrigin.hostUnattributed(),
                    List.of(projected),
                    List.of(),
                    Optional.empty(),
                    Optional.of(POST_STATE_UNAVAILABLE))));
        }
        final Optional<String> beforeSummary = summarizeSnapshot(resolver, undo, rule);
        final Optional<String> afterSummary = summarizeSnapshot(resolver, afterSnapshot, rule);
        return Optional.of(
                decodedObjectSet(boundedLabel, projected, rule.defaultProperty(), beforeSummary, afterSummary));
    }

    /**
     * Attempts to decode a {@code ListUndo} payload whose elements match one JSON-declared domain
     * {@code listTargets} rule.
     */
    static Optional<NativeHistoryDecodeResult> tryDecodeDomainList(
            final VerifiedMemberResolver resolver,
            final String label,
            final List<?> undoItems,
            final List<?> afterItems) {
        if (undoItems.isEmpty() && afterItems.isEmpty()) {
            return Optional.empty();
        }
        final NativeHistoryDomainCatalog catalog = NativeHistoryDomainCatalog.instance();
        final Optional<NativeHistoryDomainCatalog.ListTargetRule> matched =
                matchListRule(resolver, catalog, undoItems, afterItems);
        if (matched.isEmpty()) {
            return Optional.empty();
        }
        final NativeHistoryDomainCatalog.ListTargetRule listRule = matched.orElseThrow();
        final NativeHistoryDomainCatalog.TargetRule targetRule = listRule.asTargetRule();
        final Map<String, ListElementProjection> beforeById = projectListElements(resolver, undoItems, targetRule);
        final Map<String, ListElementProjection> afterById = projectListElements(resolver, afterItems, targetRule);

        final HistoryEditContext editContext =
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());
        final List<HistoryTarget> targets = new ArrayList<>();
        final List<HistoryChange> changes = new ArrayList<>();
        final Map<HistoryTarget, Integer> targetIndex = new LinkedHashMap<>();

        for (final Map.Entry<String, ListElementProjection> entry : afterById.entrySet()) {
            if (changes.size() >= NativeHistoryDecodeContext.MAX_NODES) {
                break;
            }
            final ListElementProjection after = entry.getValue();
            final ListElementProjection before = beforeById.get(entry.getKey());
            if (before == null) {
                final int idx = registerTarget(targets, targetIndex, after.target());
                changes.add(new HistoryChange(
                        HistoryChange.Operation.ADD,
                        Optional.of(idx),
                        Optional.empty(),
                        Optional.empty(),
                        after.summary(),
                        editContext));
            } else if (!before.summary().equals(after.summary())) {
                final int idx = registerTarget(targets, targetIndex, after.target());
                changes.add(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(idx),
                        Optional.of(listRule.defaultProperty()),
                        before.summary(),
                        after.summary(),
                        editContext));
            }
        }
        for (final Map.Entry<String, ListElementProjection> entry : beforeById.entrySet()) {
            if (changes.size() >= NativeHistoryDecodeContext.MAX_NODES) {
                break;
            }
            if (!afterById.containsKey(entry.getKey())) {
                final ListElementProjection before = entry.getValue();
                final int idx = registerTarget(targets, targetIndex, before.target());
                changes.add(new HistoryChange(
                        HistoryChange.Operation.REMOVE,
                        Optional.of(idx),
                        Optional.empty(),
                        before.summary(),
                        Optional.empty(),
                        editContext));
            }
        }
        if (changes.isEmpty()) {
            final HistoryTarget representative = !afterById.isEmpty()
                    ? afterById.values().iterator().next().target()
                    : (!beforeById.isEmpty()
                            ? beforeById.values().iterator().next().target()
                            : new HistoryTarget(
                                    listRule.targetType(), Optional.of(listRule.fallbackId()), Optional.empty()));
            return Optional.of(decodedObjectSet(
                    label,
                    representative,
                    listRule.defaultProperty(),
                    Optional.of(HistoryVocabulary.encodeValueToken("ITEM_COUNT", Integer.toString(undoItems.size()))),
                    Optional.of(
                            HistoryVocabulary.encodeValueToken("ITEM_COUNT", Integer.toString(afterItems.size())))));
        }
        return Optional.of(NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                label,
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.copyOf(targets),
                List.copyOf(changes),
                Optional.empty(),
                Optional.empty())));
    }

    /**
     * Preserves resolved domain list element identities when a {@code ListUndo} entry's historical
     * post state is unavailable.
     */
    static Optional<NativeHistoryDecodeResult> domainListWithoutPostState(
            final VerifiedMemberResolver resolver, final String label, final List<?> undoItems) {
        if (undoItems.isEmpty()) {
            return Optional.empty();
        }
        final NativeHistoryDomainCatalog catalog = NativeHistoryDomainCatalog.instance();
        final Optional<NativeHistoryDomainCatalog.ListTargetRule> matched =
                matchListRule(resolver, catalog, undoItems, List.of());
        if (matched.isEmpty()) {
            return Optional.empty();
        }
        final NativeHistoryDomainCatalog.TargetRule targetRule =
                matched.orElseThrow().asTargetRule();
        final LinkedHashSet<HistoryTarget> targets = new LinkedHashSet<>();
        for (final Object item : undoItems) {
            if (targets.size() >= NativeHistoryDecodeContext.MAX_NODES) {
                break;
            }
            targets.add(ModelTargetProjection.projectDomainRule(resolver, item, targetRule));
        }
        if (targets.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                label,
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.copyOf(targets),
                List.of(),
                Optional.empty(),
                Optional.of(POST_STATE_UNAVAILABLE))));
    }

    private static int registerTarget(
            final List<HistoryTarget> targets,
            final Map<HistoryTarget, Integer> targetIndex,
            final HistoryTarget target) {
        final Integer existing = targetIndex.get(target);
        if (existing != null) {
            return existing;
        }
        final int idx = targets.size();
        targets.add(target);
        targetIndex.put(target, idx);
        return idx;
    }

    private static Map<String, ListElementProjection> projectListElements(
            final VerifiedMemberResolver resolver,
            final List<?> items,
            final NativeHistoryDomainCatalog.TargetRule rule) {
        final Map<String, ListElementProjection> map = new LinkedHashMap<>();
        int index = 0;
        for (final Object item : items) {
            if (index >= NativeHistoryDecodeContext.MAX_NODES) {
                break;
            }
            final HistoryTarget target = ModelTargetProjection.projectDomainRule(resolver, item, rule);
            final Optional<String> summary = summarizeSnapshot(resolver, item, rule);
            final String baseKey = target.id().orElse(rule.fallbackId());
            String key = baseKey;
            if (map.containsKey(key)) {
                key = baseKey + "#" + index;
            }
            map.put(key, new ListElementProjection(target, summary));
            index++;
        }
        return map;
    }

    private static Optional<NativeHistoryDomainCatalog.ListTargetRule> matchListRule(
            final VerifiedMemberResolver resolver,
            final NativeHistoryDomainCatalog catalog,
            final List<?> first,
            final List<?> second) {
        for (final NativeHistoryDomainCatalog.ListTargetRule rule : catalog.listTargets()) {
            final Set<String> required = NativeHistoryDomainCatalog.requiredAliasesForFeatureGroup(rule.featureGroup());
            if (required.isEmpty() || !NativeHistoryDecoderRegistry.authorized(resolver, required)) {
                continue;
            }
            if (allMatchListRule(resolver, first, rule) && allMatchListRule(resolver, second, rule)) {
                return Optional.of(rule);
            }
        }
        return Optional.empty();
    }

    private static boolean allMatchListRule(
            final VerifiedMemberResolver resolver,
            final List<?> items,
            final NativeHistoryDomainCatalog.ListTargetRule rule) {
        for (final Object item : items) {
            if (!rule.matches(resolver, item)) {
                return false;
            }
        }
        return true;
    }

    private static Optional<NativeHistoryDomainCatalog.TargetRule> matchDomainRule(
            final VerifiedMemberResolver resolver, final NativeHistoryDomainCatalog catalog, final Object target) {
        for (final NativeHistoryDomainCatalog.TargetRule rule : catalog.targets()) {
            final Set<String> required = NativeHistoryDomainCatalog.requiredAliasesForFeatureGroup(rule.featureGroup());
            if (required.isEmpty() || !NativeHistoryDecoderRegistry.authorized(resolver, required)) {
                continue;
            }
            if (rule.matches(resolver, target)) {
                return Optional.of(rule);
            }
        }
        return Optional.empty();
    }

    private static Optional<String> summarizeSnapshot(
            final VerifiedMemberResolver resolver,
            final Object snapshot,
            final NativeHistoryDomainCatalog.TargetRule rule) {
        if (snapshot == null || rule.summaryFields().isEmpty() || !rule.matches(resolver, snapshot)) {
            return Optional.empty();
        }
        return HistoryDecoderRuntime.withHandles(resolver, handles -> {
            final HistoryVocabulary vocabulary = HistoryVocabulary.standard();
            final List<String> parts = new ArrayList<>();
            String encoded = null;
            int visited = 0;
            for (final NativeHistoryDomainCatalog.SummaryField field : rule.summaryFields()) {
                if (visited >= NativeHistoryDecodeContext.MAX_NODES) {
                    break;
                }
                visited++;
                if (!handles.hasMethod(field.alias())
                        || vocabulary.valueToken(field.valueToken()).isEmpty()) {
                    continue;
                }
                Object raw;
                try {
                    raw = handles.catalogMethod(field.alias()).invoke(snapshot);
                    if (raw != null && field.valueAlias().isPresent()) {
                        final String valueAlias = field.valueAlias().orElseThrow();
                        raw = handles.hasMethod(valueAlias)
                                ? handles.catalogMethod(valueAlias).invoke(raw)
                                : null;
                    }
                } catch (RuntimeException unavailable) {
                    continue;
                }
                final String formatted = formatSafeValue(raw);
                if (formatted == null) {
                    continue;
                }
                final String part =
                        encodeFieldToken(field.valueToken(), formatted, raw instanceof String, parts.isEmpty());
                if (part == null) {
                    continue;
                }
                parts.add(part);
                final String candidate = encodeSummaryParts(parts);
                if (candidate.length() > NativeHistoryDecodeContext.MAX_STRING_LENGTH) {
                    parts.remove(parts.size() - 1);
                    if (encoded != null) {
                        break;
                    }
                    continue;
                }
                encoded = candidate;
            }
            return Optional.ofNullable(encoded);
        });
    }

    private static String encodeFieldToken(
            final String valueToken, final String formatted, final boolean isPlainString, final boolean isFirstPart) {
        String candidate = HistoryVocabulary.encodeValueToken(valueToken, formatted);
        if (candidate.length() <= NativeHistoryDecodeContext.MAX_STRING_LENGTH) {
            return candidate;
        }
        if (!isPlainString || !isFirstPart) {
            return null;
        }
        // Trim plain string values so a single long string field still fits cleanly as a valid @hv: token.
        int hi = formatted.length();
        int lo = 0;
        String best = null;
        while (lo <= hi) {
            final int mid = (lo + hi) >>> 1;
            final String trimmed = HistoryVocabulary.encodeValueToken(valueToken, formatted.substring(0, mid));
            if (trimmed.length() <= NativeHistoryDecodeContext.MAX_STRING_LENGTH) {
                best = trimmed;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return best;
    }

    private static String encodeSummaryParts(final List<String> parts) {
        if (parts.size() == 1) {
            return parts.get(0);
        }
        return HistoryVocabulary.encodeValueToken("SUMMARY_LIST", parts);
    }

    private record ListElementProjection(HistoryTarget target, Optional<String> summary) {}

    private static String formatSafeValue(final Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof String text) {
            final String trimmed = text.trim();
            return trimmed.length() <= NativeHistoryDecodeContext.MAX_STRING_LENGTH
                    ? trimmed
                    : trimmed.substring(0, NativeHistoryDecodeContext.MAX_STRING_LENGTH);
        }
        if (raw instanceof Boolean bool) {
            return HistoryVocabulary.encodeBoolean(bool);
        }
        if (raw instanceof Integer || raw instanceof Long || raw instanceof Short || raw instanceof Byte) {
            return Long.toString(((Number) raw).longValue());
        }
        if (raw instanceof Float number) {
            return Float.isFinite(number) ? Float.toString(number) : null;
        }
        if (raw instanceof Double number) {
            return Double.isFinite(number) ? Double.toString(number) : null;
        }
        if (raw instanceof Collection<?> collection) {
            return HistoryVocabulary.encodeValueToken("ITEM_COUNT", Integer.toString(collection.size()));
        }
        if (raw instanceof Map<?, ?> map) {
            return HistoryVocabulary.encodeValueToken("ENTRY_COUNT", Integer.toString(map.size()));
        }
        if (raw.getClass().isArray()) {
            return HistoryVocabulary.encodeValueToken("ITEM_COUNT", Integer.toString(Array.getLength(raw)));
        }
        return null;
    }

    private static NativeHistoryDecodeResult decodedObjectSet(
            final String label,
            final HistoryTarget target,
            final String property,
            final Optional<String> before,
            final Optional<String> after) {
        final HistoryEditContext editContext =
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());
        return NativeHistoryDecodeResult.decoded(SemanticHistoryDetailFactory.set(
                label, HistoryOrigin.hostUnattributed(), target, property, before, after, editContext));
    }
}
