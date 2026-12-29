package dev.turboism.plugin.mcp.support;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Pure request-driven deterministic multi-token weighted search engine over {@link McpHelpCatalog}.
 *
 * <p>Scoring weights and tie-breaking rules are intentionally simple and mirrored in the
 * standalone {@code TurboismMcpBridge} offline CLI so online MCP and offline CLI searches return
 * identical scores and rankings.</p>
 */
public final class McpHelpSearchEngine {

    /** Default maximum results returned when no explicit limit is specified. */
    public static final int DEFAULT_LIMIT = 15;
    /** Hard upper bound on search results per request. */
    public static final int MAX_LIMIT = 100;

    static final int WEIGHT_OP_EXACT_NAME = 120;
    static final int WEIGHT_OP_NAME_SEGMENT = 40;
    static final int WEIGHT_OP_NAME_SUBSTRING = 28;
    static final int WEIGHT_OP_DOMAIN_EXACT = 30;
    static final int WEIGHT_OP_DOMAIN_SUBSTRING = 18;
    static final int WEIGHT_OP_TITLE = 24;
    static final int WEIGHT_OP_DESCRIPTION = 14;
    static final int WEIGHT_OP_FIELD_NAME = 18;
    static final int WEIGHT_OP_FIELD_DESCRIPTION = 8;
    static final int WEIGHT_OP_RELATED_GUIDE = 6;
    static final int WEIGHT_OP_ALL_TOKENS_BONUS = 30;

    static final int WEIGHT_GUIDE_EXACT = 100;
    static final int WEIGHT_GUIDE_SECTION_HEADING = 32;
    static final int WEIGHT_GUIDE_TITLE_OR_ID = 24;
    static final int WEIGHT_GUIDE_RELATED_OP = 20;
    static final int WEIGHT_GUIDE_BODY_BASE = 10;
    static final int WEIGHT_GUIDE_BODY_EXTRA_STEP = 2;
    static final int WEIGHT_GUIDE_BODY_EXTRA_CAP = 8;
    static final int WEIGHT_GUIDE_ALL_TOKENS_BONUS = 25;

    private static final int SNIPPET_RADIUS = 80;
    private static final int SNIPPET_MAX_LENGTH = 180;

    private static final Comparator<SearchHit> HIT_COMPARATOR = Comparator.comparingInt(SearchHit::score)
            .reversed()
            .thenComparingInt(hit -> "operation".equals(hit.type()) ? 0 : 1)
            .thenComparing(SearchHit::sortKey);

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
        if (normalizedLowerQuery == null || normalizedLowerQuery.isBlank()) {
            return List.of();
        }
        final LinkedHashSet<String> tokens = new LinkedHashSet<>();
        final String[] parts = normalizedLowerQuery.split("\\s+");
        for (final String part : parts) {
            final String clean = part.strip();
            if (!clean.isEmpty()) {
                tokens.add(clean);
            }
        }
        return List.copyOf(tokens);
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
        final String lowerName = op.name().toLowerCase(Locale.ROOT);
        final String lowerPortable = op.portableName().toLowerCase(Locale.ROOT);
        final String lowerDomain = op.domain().toLowerCase(Locale.ROOT);
        final String lowerTitle = op.title().toLowerCase(Locale.ROOT);
        final String lowerDesc = op.description().toLowerCase(Locale.ROOT);
        final Set<String> nameSegments = splitIdentifierSegments(lowerName);

        int score = 0;
        final LinkedHashSet<String> matchedFields = new LinkedHashSet<>();
        if (lowerName.equals(normalizedQuery) || lowerPortable.equals(normalizedQuery)) {
            score += WEIGHT_OP_EXACT_NAME;
            matchedFields.add("name");
        }

        int matchedTokens = 0;
        String firstMatchedToken = null;
        String snippetSource = null;

        for (final String token : tokens) {
            boolean tokenMatched = false;
            if (nameSegments.contains(token)) {
                score += WEIGHT_OP_NAME_SEGMENT;
                matchedFields.add("name");
                tokenMatched = true;
            } else if (lowerName.contains(token) || lowerPortable.contains(token)) {
                score += WEIGHT_OP_NAME_SUBSTRING;
                matchedFields.add("name");
                tokenMatched = true;
            }

            if (lowerDomain.equals(token)) {
                score += WEIGHT_OP_DOMAIN_EXACT;
                matchedFields.add("domain");
                tokenMatched = true;
            } else if (lowerDomain.contains(token)) {
                score += WEIGHT_OP_DOMAIN_SUBSTRING;
                matchedFields.add("domain");
                tokenMatched = true;
            }

            if (lowerTitle.contains(token)) {
                score += WEIGHT_OP_TITLE;
                matchedFields.add("title");
                tokenMatched = true;
                if (snippetSource == null) {
                    snippetSource = op.title();
                    firstMatchedToken = token;
                }
            }

            if (lowerDesc.contains(token)) {
                score += WEIGHT_OP_DESCRIPTION;
                matchedFields.add("description");
                tokenMatched = true;
                if (snippetSource == null) {
                    snippetSource = op.description();
                    firstMatchedToken = token;
                }
            }

            boolean fieldNameHit = false;
            boolean fieldDescHit = false;
            for (final McpHelpCatalog.FieldSummary field : op.inputFields()) {
                if (!fieldNameHit && field.name().toLowerCase(Locale.ROOT).contains(token)) {
                    fieldNameHit = true;
                    if (snippetSource == null) {
                        snippetSource = field.name() + ": " + field.description();
                        firstMatchedToken = token;
                    }
                }
                if (!fieldDescHit
                        && field.description().toLowerCase(Locale.ROOT).contains(token)) {
                    fieldDescHit = true;
                    if (snippetSource == null) {
                        snippetSource = field.name() + ": " + field.description();
                        firstMatchedToken = token;
                    }
                }
            }
            for (final McpHelpCatalog.FieldSummary field : op.outputFields()) {
                if (!fieldNameHit && field.name().toLowerCase(Locale.ROOT).contains(token)) {
                    fieldNameHit = true;
                }
                if (!fieldDescHit
                        && field.description().toLowerCase(Locale.ROOT).contains(token)) {
                    fieldDescHit = true;
                }
            }
            if (fieldNameHit) {
                score += WEIGHT_OP_FIELD_NAME;
                matchedFields.add("schemaFields");
                tokenMatched = true;
            }
            if (fieldDescHit) {
                score += WEIGHT_OP_FIELD_DESCRIPTION;
                matchedFields.add("schemaDescriptions");
                tokenMatched = true;
            }

            for (final McpHelpCatalog.GuideRef ref : op.relatedGuides()) {
                if (ref.sectionHeading().toLowerCase(Locale.ROOT).contains(token)
                        || ref.guideTitle().toLowerCase(Locale.ROOT).contains(token)) {
                    score += WEIGHT_OP_RELATED_GUIDE;
                    matchedFields.add("relatedGuides");
                    tokenMatched = true;
                    break;
                }
            }

            if (tokenMatched) {
                matchedTokens++;
                if (firstMatchedToken == null) {
                    firstMatchedToken = token;
                }
            }
        }

        if (score == 0) {
            return null;
        }
        if (tokens.size() > 1 && matchedTokens == tokens.size()) {
            score += WEIGHT_OP_ALL_TOKENS_BONUS;
        }
        final String snippet = extractSnippet(
                snippetSource != null ? snippetSource : (op.description().isEmpty() ? op.title() : op.description()),
                firstMatchedToken);
        return SearchHit.forOperation(op, score, List.copyOf(matchedFields), snippet, inScope);
    }

    private static SearchHit scoreGuideSection(
            final McpHelpCatalog.GuideEntry guide,
            final McpHelpCatalog.GuideSection section,
            final String normalizedQuery,
            final List<String> tokens) {
        final String lowerGuideId = guide.id().toLowerCase(Locale.ROOT);
        final String lowerGuideTitle = guide.title().toLowerCase(Locale.ROOT);
        final String lowerHeading = section.heading().toLowerCase(Locale.ROOT);
        final String lowerContent = section.content().toLowerCase(Locale.ROOT);

        int score = 0;
        final LinkedHashSet<String> matchedFields = new LinkedHashSet<>();
        if (lowerGuideId.equals(normalizedQuery)
                || lowerHeading.equals(normalizedQuery)
                || section.id().equals(normalizedQuery)) {
            score += WEIGHT_GUIDE_EXACT;
            matchedFields.add("heading");
        }

        int matchedTokens = 0;
        String firstBodyToken = null;
        for (final String token : tokens) {
            boolean tokenMatched = false;
            if (lowerHeading.contains(token)) {
                score += WEIGHT_GUIDE_SECTION_HEADING;
                matchedFields.add("heading");
                tokenMatched = true;
            }
            if (lowerGuideId.contains(token) || lowerGuideTitle.contains(token)) {
                score += WEIGHT_GUIDE_TITLE_OR_ID;
                matchedFields.add("guide");
                tokenMatched = true;
            }
            for (final String relOp : section.relatedOperations()) {
                if (relOp.toLowerCase(Locale.ROOT).contains(token)) {
                    score += WEIGHT_GUIDE_RELATED_OP;
                    matchedFields.add("relatedOperations");
                    tokenMatched = true;
                    break;
                }
            }
            final int occurrences = countOccurrences(lowerContent, token, 5);
            if (occurrences > 0) {
                final int extra =
                        Math.min(WEIGHT_GUIDE_BODY_EXTRA_CAP, (occurrences - 1) * WEIGHT_GUIDE_BODY_EXTRA_STEP);
                score += WEIGHT_GUIDE_BODY_BASE + extra;
                matchedFields.add("content");
                tokenMatched = true;
                if (firstBodyToken == null) {
                    firstBodyToken = token;
                }
            }
            if (tokenMatched) {
                matchedTokens++;
            }
        }

        if (score == 0) {
            return null;
        }
        if (tokens.size() > 1 && matchedTokens == tokens.size()) {
            score += WEIGHT_GUIDE_ALL_TOKENS_BONUS;
        }
        final String snippet =
                extractSnippet(section.content(), firstBodyToken != null ? firstBodyToken : tokens.get(0));
        return SearchHit.forGuideSection(guide, section, score, List.copyOf(matchedFields), snippet);
    }

    private static Set<String> splitIdentifierSegments(final String identifier) {
        final LinkedHashSet<String> segments = new LinkedHashSet<>();
        int start = 0;
        for (int i = 0; i <= identifier.length(); i++) {
            final boolean boundary = i == identifier.length()
                    || identifier.charAt(i) == '.'
                    || identifier.charAt(i) == '_'
                    || identifier.charAt(i) == '-';
            if (boundary) {
                if (i > start) {
                    segments.add(identifier.substring(start, i));
                }
                start = i + 1;
            }
        }
        return segments;
    }

    private static int countOccurrences(final String haystack, final String needle, final int maxCount) {
        if (needle.isEmpty() || haystack.isEmpty()) {
            return 0;
        }
        int count = 0;
        int from = 0;
        while (count < maxCount) {
            final int found = haystack.indexOf(needle, from);
            if (found < 0) {
                break;
            }
            count++;
            from = found + needle.length();
        }
        return count;
    }

    static String extractSnippet(final String rawText, final String token) {
        if (rawText == null || rawText.isBlank()) {
            return "";
        }
        final String collapsed = rawText.replaceAll("\\s+", " ").strip();
        if (collapsed.length() <= SNIPPET_MAX_LENGTH) {
            return collapsed;
        }
        int matchIndex = -1;
        if (token != null && !token.isEmpty()) {
            matchIndex = collapsed.toLowerCase(Locale.ROOT).indexOf(token.toLowerCase(Locale.ROOT));
        }
        final int start = matchIndex <= SNIPPET_RADIUS ? 0 : matchIndex - SNIPPET_RADIUS;
        final int end = Math.min(collapsed.length(), start + SNIPPET_MAX_LENGTH);
        final StringBuilder out = new StringBuilder(SNIPPET_MAX_LENGTH + 8);
        if (start > 0) {
            out.append("...");
        }
        out.append(collapsed, start, end);
        if (end < collapsed.length()) {
            out.append("...");
        }
        return out.toString();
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
