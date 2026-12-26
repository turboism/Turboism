package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Projects {@code SimpleUndo} payloads targeting verified Cubism 5 and Animation domain objects
 * whose selectors are declared in JSON and verified per feature family via
 * {@link VerifiedMemberResolver#authorizesFeature}.
 *
 * <p>Every family fails closed when its selectors are absent or unauthorized on the connected
 * Cubism version (for example, AutoYure or Rotate3D on Cubism 5.0.x). Never invokes
 * {@link Object#toString()} on untrusted host objects.</p>
 */
final class DomainUndoDecoder {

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
        final HistoryVocabulary vocabulary = HistoryVocabulary.standard();
        final List<String> parts = new ArrayList<>();
        String encoded = null;
        int visited = 0;
        for (final NativeHistoryDomainCatalog.SummaryField field : rule.summaryFields()) {
            if (visited >= NativeHistoryDecodeContext.MAX_NODES) {
                break;
            }
            visited++;
            if (!resolver.hasAlias(field.alias())
                    || vocabulary.valueToken(field.valueToken()).isEmpty()) {
                continue;
            }
            final Object raw;
            try {
                raw = resolver.invoke(field.alias(), snapshot);
            } catch (RuntimeException unavailable) {
                continue;
            }
            final String formatted = formatSafeValue(raw);
            if (formatted == null) {
                continue;
            }
            final String part = encodeFieldToken(field.valueToken(), formatted, raw instanceof String, parts.isEmpty());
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
