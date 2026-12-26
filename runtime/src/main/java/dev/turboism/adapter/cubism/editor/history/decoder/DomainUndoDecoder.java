package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.lang.reflect.Array;
import java.util.Collection;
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
 * Cubism version (for example, AutoYure or Rotate3D on Cubism 5.0.x, or Parameter Controllers on
 * Cubism 5.0.x–5.1.x). Never invokes {@link Object#toString()} on untrusted host objects.</p>
 */
final class DomainUndoDecoder {

    private static final String GUID_VALUE_ALIAS = "cubism.editor-model.guid.value";
    private static final String ID_VALUE_ALIAS = "cubism.editor-model.id.value";
    private static final String POST_STATE_UNAVAILABLE = "history.detail.post-state-unavailable";

    private DomainUndoDecoder() {}

    /**
     * Attempts to decode a {@code SimpleUndo} payload whose target is a verified Cubism 5 or
     * Animation domain object or basic-data wrapper.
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

        final Map<String, String> sceneBasic = catalog.undoEntry("sceneBasicData");
        if (matchesEntry(
                resolver, target, EditorHistorySemanticSelectorContract.ANIMATION_UNDO_REQUIRED_ALIASES, sceneBasic)) {
            final Object sceneSource = resolver.readField(sceneBasic.get("originalAlias"), target);
            final Optional<HistoryTarget> projected = ModelTargetProjection.resolveDomain(resolver, sceneSource);
            return Optional.of(decodedObjectSet(
                    boundedLabel,
                    projected.orElseGet(() ->
                            new HistoryTarget("ANIMATION_SCENE", Optional.of("animation-scene"), Optional.empty())),
                    "scene",
                    Optional.empty(),
                    Optional.empty()));
        }

        final Map<String, String> trackBasic = catalog.undoEntry("trackBasicData");
        if (matchesEntry(
                resolver, target, EditorHistorySemanticSelectorContract.ANIMATION_UNDO_REQUIRED_ALIASES, trackBasic)) {
            final Object trackSource = resolver.readField(trackBasic.get("originalAlias"), target);
            final Optional<HistoryTarget> projected = ModelTargetProjection.resolveDomain(resolver, trackSource);
            return Optional.of(decodedObjectSet(
                    boundedLabel,
                    projected.orElseGet(() ->
                            new HistoryTarget("ANIMATION_TRACK", Optional.of("animation-track"), Optional.empty())),
                    "track",
                    Optional.empty(),
                    Optional.empty()));
        }

        final Optional<NativeHistoryDomainCatalog.TargetRule> matchedRule = matchDomainRule(resolver, catalog, target);
        if (matchedRule.isEmpty()) {
            return Optional.empty();
        }
        final Optional<HistoryTarget> domainTarget = ModelTargetProjection.resolveDomain(resolver, target);
        if (domainTarget.isEmpty()) {
            return Optional.empty();
        }
        final NativeHistoryDomainCatalog.TargetRule rule = matchedRule.orElseThrow();
        final HistoryTarget projected = domainTarget.orElseThrow();
        final Object afterSnapshot = redo != null ? redo : (context.mayReadLiveTarget(entry) ? target : null);
        final Optional<String> beforeSummary = summarizeSnapshot(resolver, undo, rule);
        final Optional<String> afterSummary = summarizeSnapshot(resolver, afterSnapshot, rule);
        return Optional.of(
                decodedObjectSet(boundedLabel, projected, rule.defaultProperty(), beforeSummary, afterSummary));
    }

    /**
     * Attempts to decode a non-{@code FormFamily} {@code ListUndo} payload whose elements match a
     * verified JSON-configured {@code listTargets} rule.
     */
    static Optional<NativeHistoryDecodeResult> tryDecodeDomainList(
            final VerifiedMemberResolver resolver,
            final String boundedLabel,
            final List<?> undoList,
            final List<?> redoList) {
        if (undoList.isEmpty() && redoList.isEmpty()) {
            return Optional.empty();
        }
        final NativeHistoryDomainCatalog catalog = NativeHistoryDomainCatalog.instance();
        for (final NativeHistoryDomainCatalog.TargetRule rule : catalog.listTargets()) {
            final Set<String> required = NativeHistoryDomainCatalog.requiredAliasesForFeatureGroup(rule.featureGroup());
            if (required.isEmpty() || !NativeHistoryDecoderRegistry.authorized(resolver, required)) {
                continue;
            }
            if (!allMatchRule(resolver, rule, undoList) || !allMatchRule(resolver, rule, redoList)) {
                continue;
            }
            final LinkedHashSet<HistoryTarget> projectedTargets = new LinkedHashSet<>();
            collectListTargets(resolver, rule, undoList, projectedTargets);
            collectListTargets(resolver, rule, redoList, projectedTargets);
            final HistoryTarget target = projectedTargets.size() == 1
                    ? projectedTargets.iterator().next()
                    : new HistoryTarget(rule.targetType(), Optional.of(rule.fallbackId()), Optional.empty());
            final Optional<String> beforeSummary = summarizeList(resolver, undoList, rule);
            final Optional<String> afterSummary = summarizeList(resolver, redoList, rule);
            return Optional.of(
                    decodedObjectSet(boundedLabel, target, rule.defaultProperty(), beforeSummary, afterSummary));
        }
        return Optional.empty();
    }

    /**
     * Preserves resolved domain targets when a {@code ListUndo} entry's historical post state is
     * unavailable.
     */
    static Optional<NativeHistoryDecodeResult> tryDecodeDomainListWithoutPostState(
            final VerifiedMemberResolver resolver, final String boundedLabel, final List<?> undoList) {
        if (undoList.isEmpty()) {
            return Optional.empty();
        }
        final NativeHistoryDomainCatalog catalog = NativeHistoryDomainCatalog.instance();
        for (final NativeHistoryDomainCatalog.TargetRule rule : catalog.listTargets()) {
            final Set<String> required = NativeHistoryDomainCatalog.requiredAliasesForFeatureGroup(rule.featureGroup());
            if (required.isEmpty() || !NativeHistoryDecoderRegistry.authorized(resolver, required)) {
                continue;
            }
            if (!allMatchRule(resolver, rule, undoList)) {
                continue;
            }
            final LinkedHashSet<HistoryTarget> targets = new LinkedHashSet<>();
            collectListTargets(resolver, rule, undoList, targets);
            if (!targets.isEmpty()) {
                return Optional.of(NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                        boundedLabel,
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.copyOf(targets),
                        List.of(),
                        Optional.empty(),
                        Optional.of(POST_STATE_UNAVAILABLE))));
            }
        }
        return Optional.empty();
    }

    private static boolean allMatchRule(
            final VerifiedMemberResolver resolver,
            final NativeHistoryDomainCatalog.TargetRule rule,
            final List<?> items) {
        for (final Object item : items) {
            if (!ModelTargetProjection.matchesRule(resolver, rule, item)) {
                return false;
            }
        }
        return true;
    }

    private static void collectListTargets(
            final VerifiedMemberResolver resolver,
            final NativeHistoryDomainCatalog.TargetRule rule,
            final List<?> items,
            final LinkedHashSet<HistoryTarget> sink) {
        int visited = 0;
        for (final Object item : items) {
            if (visited >= NativeHistoryDecodeContext.MAX_NODES) {
                break;
            }
            visited++;
            final HistoryTarget projected = ModelTargetProjection.projectDomainRule(resolver, item, rule);
            if (projected.id().isPresent()) {
                sink.add(projected);
            }
        }
    }

    private static Optional<String> summarizeList(
            final VerifiedMemberResolver resolver,
            final List<?> items,
            final NativeHistoryDomainCatalog.TargetRule rule) {
        final StringBuilder out = new StringBuilder();
        out.append("count=").append(items.size());
        int visited = 0;
        for (final Object item : items) {
            if (visited >= NativeHistoryDecodeContext.MAX_NODES) {
                break;
            }
            visited++;
            final HistoryTarget projected = ModelTargetProjection.projectDomainRule(resolver, item, rule);
            final Optional<String> itemSummary = summarizeSnapshot(resolver, item, rule);
            final String itemId = projected.id().orElse("#" + visited);
            final String part = itemSummary
                    .map(summary -> "[" + itemId + ": " + summary + "]")
                    .orElse("[" + itemId + "]");
            if (out.length() + 2 + part.length() > NativeHistoryDecodeContext.MAX_STRING_LENGTH) {
                break;
            }
            out.append(", ").append(part);
        }
        return Optional.of(out.toString());
    }

    private static Optional<NativeHistoryDomainCatalog.TargetRule> matchDomainRule(
            final VerifiedMemberResolver resolver, final NativeHistoryDomainCatalog catalog, final Object target) {
        for (final NativeHistoryDomainCatalog.TargetRule rule : catalog.targets()) {
            final Set<String> required = NativeHistoryDomainCatalog.requiredAliasesForFeatureGroup(rule.featureGroup());
            if (required.isEmpty() || !NativeHistoryDecoderRegistry.authorized(resolver, required)) {
                continue;
            }
            if (ModelTargetProjection.matchesRule(resolver, rule, target)) {
                return Optional.of(rule);
            }
        }
        return Optional.empty();
    }

    private static Optional<String> summarizeSnapshot(
            final VerifiedMemberResolver resolver,
            final Object snapshot,
            final NativeHistoryDomainCatalog.TargetRule rule) {
        if (snapshot == null
                || rule.summaryFields().isEmpty()
                || !ModelTargetProjection.matchesRule(resolver, rule, snapshot)) {
            return Optional.empty();
        }
        final StringBuilder out = new StringBuilder();
        int visited = 0;
        for (final NativeHistoryDomainCatalog.SummaryField field : rule.summaryFields()) {
            if (visited >= NativeHistoryDecodeContext.MAX_NODES) {
                break;
            }
            visited++;
            if (!resolver.hasAlias(field.alias())) {
                continue;
            }
            final Object raw;
            try {
                raw = resolver.invoke(field.alias(), snapshot);
            } catch (RuntimeException unavailable) {
                continue;
            }
            final String formatted = formatSafeValue(resolver, raw);
            if (formatted == null) {
                continue;
            }
            final String part = field.label() + "=" + formatted;
            if (!out.isEmpty()) {
                if (out.length() + 2 + part.length() > NativeHistoryDecodeContext.MAX_STRING_LENGTH) {
                    break;
                }
                out.append(", ");
            } else if (part.length() > NativeHistoryDecodeContext.MAX_STRING_LENGTH) {
                out.append(part, 0, NativeHistoryDecodeContext.MAX_STRING_LENGTH);
                break;
            }
            out.append(part);
        }
        return out.isEmpty() ? Optional.empty() : Optional.of(out.toString());
    }

    private static String formatSafeValue(final VerifiedMemberResolver resolver, final Object raw) {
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
            return Boolean.toString(bool);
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
            return "size=" + collection.size();
        }
        if (raw instanceof Map<?, ?> map) {
            return "size=" + map.size();
        }
        if (raw.getClass().isArray()) {
            return "len=" + Array.getLength(raw);
        }
        final String guidValue = tryVerifiedStringAccessor(resolver, GUID_VALUE_ALIAS, raw);
        if (guidValue != null) {
            return guidValue;
        }
        return tryVerifiedStringAccessor(resolver, ID_VALUE_ALIAS, raw);
    }

    private static String tryVerifiedStringAccessor(
            final VerifiedMemberResolver resolver, final String alias, final Object raw) {
        if (!resolver.hasAlias(alias)) {
            return null;
        }
        try {
            final String value = ModelTargetProjection.semanticString(resolver.invoke(alias, raw));
            return value.isEmpty() ? null : value;
        } catch (RuntimeException unavailable) {
            return null;
        }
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

    private static boolean matchesEntry(
            final VerifiedMemberResolver resolver,
            final Object entry,
            final Set<String> requiredAliases,
            final Map<String, String> aliasMap) {
        final String classAlias = aliasMap.get("classAlias");
        return classAlias != null
                && !requiredAliases.isEmpty()
                && NativeHistoryDecoderRegistry.authorized(resolver, requiredAliases)
                && resolver.isExactInstance(classAlias, entry);
    }
}
