package dev.turboism.plugin.mcp.support;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Pure request-driven deterministic multi-token weighted search engine over {@link McpHelpCatalog}.
 *
 * <p>Scoring weights, tokenization, snippet extraction, and tie-breaking rules delegate directly to
 * {@link McpBridgeHelpCodec} so online MCP and standalone {@code TurboismMcpBridge} offline CLI
 * searches always return identical scores and rankings.</p>
 */
public final class McpHelpSearchEngine {

    /** Default maximum results returned when no explicit limit is specified. */
    public static final int DEFAULT_LIMIT = 15;
    /** Hard upper bound on search results per request. */
    public static final int MAX_LIMIT = 100;

    private static final Comparator<SearchHit> HIT_COMPARATOR = (left, right) -> McpBridgeHelpCodec.compareHitOrder(
            left.score(), left.type(), left.sortKey(), right.score(), right.type(), right.sortKey());

    private McpHelpSearchEngine() {}

    /**
     * Executes a synchronous deterministic weighted search across operations and guide sections.
     *
     * @param catalog help catalog to search
     * @param request search parameters and filters
     * @return deterministic sorted search result
     */
    public static SearchResult search(final McpHelpCatalog catalog, final SearchRequest request) {
        Objects.requireNonNull(catalog, "catalog");
        Objects.requireNonNull(request, "request");

        final String normalizedQuery = request.query().strip().toLowerCase(Locale.ROOT);
        final List<String> tokens = tokenize(normalizedQuery);
        if (tokens.isEmpty()) {
            return new SearchResult(request.query(), 0, request.limit(), List.of());
        }

        final String typeFilter = request.type() == null || request.type().isBlank()
                ? "all"
                : request.type().strip().toLowerCase(Locale.ROOT);
        final boolean searchOps = "all".equals(typeFilter) || "operation".equals(typeFilter);
        final boolean searchGuides =
                "all".equals(typeFilter) || "guide".equals(typeFilter) || "guide_section".equals(typeFilter);
        final String domainFilter = request.domain() == null || request.domain().isBlank()
                ? null
                : request.domain().strip().toLowerCase(Locale.ROOT);
        final String scopeFilter = request.scope() == null || request.scope().isBlank()
                ? "all"
                : request.scope().strip().toLowerCase(Locale.ROOT);

        final ArrayList<SearchHit> hits = new ArrayList<>();
        if (searchOps) {
            for (final McpHelpCatalog.OperationEntry op : catalog.operations()) {
                if (request.readOnly() && !op.readOnly()) {
                    continue;
                }
                final boolean inScope = matchesScope(op, scopeFilter);
                if (!inScope && !request.includeOutOfScope()) {
                    continue;
                }
                if (domainFilter != null
                        && !op.domain().toLowerCase(Locale.ROOT).equals(domainFilter)) {
                    continue;
                }
                final SearchHit hit = scoreOperation(op, normalizedQuery, tokens, inScope);
                if (hit != null) {
                    hits.add(hit);
                }
            }
        }
        if (searchGuides && domainFilter == null) {
            for (final McpHelpCatalog.GuideEntry guide : catalog.guides()) {
                for (final McpHelpCatalog.GuideSection section : guide.sections()) {
                    final SearchHit hit = scoreGuideSection(guide, section, normalizedQuery, tokens);
                    if (hit != null) {
                        hits.add(hit);
                    }
                }
            }
        }

        hits.sort(HIT_COMPARATOR);
        final int total = hits.size();
        final int boundedLimit = Math.max(1, Math.min(MAX_LIMIT, request.limit()));
        final List<SearchHit> top =
                total <= boundedLimit ? List.copyOf(hits) : List.copyOf(hits.subList(0, boundedLimit));
        return new SearchResult(request.query(), total, boundedLimit, top);
    }

    /**
     * Splits a query into unique normalized lowercase tokens on whitespace.
     *
     * @param normalizedLowerQuery lowercased, trimmed query
     * @return ordered deduplicated list of tokens
     */
    public static List<String> tokenize(final String normalizedLowerQuery) {
        return McpBridgeHelpCodec.tokenize(normalizedLowerQuery);
    }

    private static boolean matchesScope(final McpHelpCatalog.OperationEntry op, final String scope) {
        if ("all".equals(scope)) {
            return true;
        }
        if ("read_only".equals(scope)) {
            return op.readOnly();
        }
        return op.scopes().contains(scope);
    }

    private static SearchHit scoreOperation(
            final McpHelpCatalog.OperationEntry op,
            final String normalizedQuery,
            final List<String> tokens,
            final boolean inScope) {
        final McpBridgeHelpCodec.OperationScoringInput input = new McpBridgeHelpCodec.OperationScoringInput(
                op.name(),
                op.portableName(),
                op.domain(),
                op.title(),
                op.description(),
                toFieldTexts(op.inputFields()),
                toFieldTexts(op.outputFields()),
                toRelatedGuideTexts(op.relatedGuides()));
        final McpBridgeHelpCodec.ScoreOutcome outcome =
                McpBridgeHelpCodec.scoreOperation(input, normalizedQuery, tokens);
        if (outcome == null) {
            return null;
        }
        return SearchHit.forOperation(op, outcome.score(), outcome.matchedFields(), outcome.snippet(), inScope);
    }

    private static SearchHit scoreGuideSection(
            final McpHelpCatalog.GuideEntry guide,
            final McpHelpCatalog.GuideSection section,
            final String normalizedQuery,
            final List<String> tokens) {
        final McpBridgeHelpCodec.GuideSectionScoringInput input = new McpBridgeHelpCodec.GuideSectionScoringInput(
                guide.id(),
                guide.title(),
                section.id(),
                section.heading(),
                section.content(),
                section.relatedOperations());
        final McpBridgeHelpCodec.ScoreOutcome outcome =
                McpBridgeHelpCodec.scoreGuideSection(input, normalizedQuery, tokens);
        if (outcome == null) {
            return null;
        }
        return SearchHit.forGuideSection(guide, section, outcome.score(), outcome.matchedFields(), outcome.snippet());
    }

    private static List<McpBridgeHelpCodec.FieldText> toFieldTexts(final List<McpHelpCatalog.FieldSummary> fields) {
        if (fields.isEmpty()) {
            return List.of();
        }
        final ArrayList<McpBridgeHelpCodec.FieldText> out = new ArrayList<>(fields.size());
        for (final McpHelpCatalog.FieldSummary field : fields) {
            out.add(new McpBridgeHelpCodec.FieldText(field.name(), field.description()));
        }
        return out;
    }

    private static List<McpBridgeHelpCodec.RelatedGuideText> toRelatedGuideTexts(
            final List<McpHelpCatalog.GuideRef> refs) {
        if (refs.isEmpty()) {
            return List.of();
        }
        final ArrayList<McpBridgeHelpCodec.RelatedGuideText> out = new ArrayList<>(refs.size());
        for (final McpHelpCatalog.GuideRef ref : refs) {
            out.add(new McpBridgeHelpCodec.RelatedGuideText(ref.sectionHeading(), ref.guideTitle()));
        }
        return out;
    }

    /**
     * Request parameters for {@link McpHelpSearchEngine#search}.
     *
     * @param query raw search keywords
     * @param type optional result type filter ({@code all}, {@code operation}, or {@code guide})
     * @param domain optional exact domain filter (restricts results to matching operations)
     * @param scope capability scope wire name ({@code all}, {@code read_only}, {@code modeling}, {@code animation}, {@code authoring})
     * @param readOnly whether only read-only operations are permitted
     * @param includeOutOfScope whether out-of-scope operations may be included
     * @param limit maximum number of hits to return
     */
    public record SearchRequest(
            String query,
            String type,
            String domain,
            String scope,
            boolean readOnly,
            boolean includeOutOfScope,
            int limit) {}

    /**
     * Aggregated deterministic search result.
     *
     * @param query original query string
     * @param total total matching items before {@code limit} truncation
     * @param limit effective result limit applied
     * @param hits top ranked hits
     */
    public record SearchResult(String query, int total, int limit, List<SearchHit> hits) {}

    /**
     * Single ranked search hit representing either an operation or a guide section.
     *
     * @param type {@code "operation"} or {@code "guide_section"}
     * @param score deterministic relevance score
     * @param matchedFields ordered list of field names that matched the query
     * @param snippet concise context excerpt around the match
     * @param inScope for operations, whether the operation is within the active capability scope
     * @param operation non-null when {@code type} is {@code "operation"}
     * @param guide non-null when {@code type} is {@code "guide_section"}
     * @param section non-null when {@code type} is {@code "guide_section"}
     */
    public record SearchHit(
            String type,
            int score,
            List<String> matchedFields,
            String snippet,
            boolean inScope,
            McpHelpCatalog.OperationEntry operation,
            McpHelpCatalog.GuideEntry guide,
            McpHelpCatalog.GuideSection section) {

        static SearchHit forOperation(
                final McpHelpCatalog.OperationEntry operation,
                final int score,
                final List<String> matchedFields,
                final String snippet,
                final boolean inScope) {
            return new SearchHit("operation", score, matchedFields, snippet, inScope, operation, null, null);
        }

        static SearchHit forGuideSection(
                final McpHelpCatalog.GuideEntry guide,
                final McpHelpCatalog.GuideSection section,
                final int score,
                final List<String> matchedFields,
                final String snippet) {
            return new SearchHit("guide_section", score, matchedFields, snippet, true, null, guide, section);
        }

        String sortKey() {
            return operation != null ? operation.name() : guide.id() + "#" + section.id();
        }
    }
}
