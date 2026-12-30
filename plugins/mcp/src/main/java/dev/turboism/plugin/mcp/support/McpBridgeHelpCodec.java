package dev.turboism.plugin.mcp.support;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pure US-ASCII {@code java.base}-only JSON codec and weighted search scorer shared by
 * {@link McpBridgeHelp} and {@link McpHelpSearchEngine}.
 *
 * <p>Keeping a single implementation of the scoring weights, tokenization, snippet extraction, and
 * tie-breaking here ensures standalone {@code java TurboismMcpBridge.java help search ...} and
 * online MCP search always return identical scores and rankings.</p>
 */
final class McpBridgeHelpCodec {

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

    static final int SNIPPET_RADIUS = 80;
    static final int SNIPPET_MAX_LENGTH = 180;

    private McpBridgeHelpCodec() {}

    static Object parseJson(final String input) {
        return new JsonParser(input).parseRoot();
    }

    static int compareHitOrder(
            final int leftScore,
            final String leftType,
            final String leftSortKey,
            final int rightScore,
            final String rightType,
            final String rightSortKey) {
        final int byScore = Integer.compare(rightScore, leftScore);
        if (byScore != 0) {
            return byScore;
        }
        final int byType = Integer.compare(typeRank(leftType), typeRank(rightType));
        if (byType != 0) {
            return byType;
        }
        return leftSortKey.compareTo(rightSortKey);
    }

    private static int typeRank(final String type) {
        return "operation".equals(type) ? 0 : 1;
    }

    static ScoreOutcome scoreOperation(
            final OperationScoringInput input, final String normalizedQuery, final List<String> tokens) {
        final String lowerName = input.name().toLowerCase(Locale.ROOT);
        final String lowerPortable = input.portableName().toLowerCase(Locale.ROOT);
        final String lowerDomain = input.domain().toLowerCase(Locale.ROOT);
        final String lowerTitle = input.title().toLowerCase(Locale.ROOT);
        final String lowerDesc = input.description().toLowerCase(Locale.ROOT);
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
                    snippetSource = input.title();
                    firstMatchedToken = token;
                }
            }
            if (lowerDesc.contains(token)) {
                score += WEIGHT_OP_DESCRIPTION;
                matchedFields.add("description");
                tokenMatched = true;
                if (snippetSource == null) {
                    snippetSource = input.description();
                    firstMatchedToken = token;
                }
            }
            boolean fieldNameHit = false;
            boolean fieldDescHit = false;
            for (final FieldText field : input.inputFields()) {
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
            for (final FieldText field : input.outputFields()) {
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
            for (final RelatedGuideText ref : input.relatedGuides()) {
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
        final String fallbackText = input.description().isEmpty() ? input.title() : input.description();
        final String snippet = extractSnippet(snippetSource != null ? snippetSource : fallbackText, firstMatchedToken);
        return new ScoreOutcome(score, List.copyOf(matchedFields), snippet);
    }

    static ScoredHit scoreOperation(
            final Map<String, Object> op, final String normalizedQuery, final List<String> tokens) {
        final String name = str(op.get("name"));
        final String portable = str(op.get("portableName"));
        final String domain = str(op.get("domain"));
        final String title = str(op.get("title"));
        final String desc = str(op.get("description"));
        final List<Map<String, Object>> inputFieldMaps = listOfMaps(op.get("inputFields"));
        final List<Map<String, Object>> outputFieldMaps = listOfMaps(op.get("outputFields"));
        final List<Map<String, Object>> relatedGuides = listOfMaps(op.get("relatedGuides"));

        final OperationScoringInput input = new OperationScoringInput(
                name,
                portable,
                domain,
                title,
                desc,
                toFieldTexts(inputFieldMaps),
                toFieldTexts(outputFieldMaps),
                toRelatedGuideTexts(relatedGuides));
        final ScoreOutcome outcome = scoreOperation(input, normalizedQuery, tokens);
        if (outcome == null) {
            return null;
        }
        final LinkedHashMap<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", "operation");
        payload.put("score", outcome.score());
        payload.put("matchedFields", outcome.matchedFields());
        payload.put("snippet", outcome.snippet());
        payload.put("name", name);
        payload.put("portableName", portable);
        payload.put("domain", domain);
        payload.put("op", str(op.get("op")));
        payload.put("familyTool", str(op.get("familyTool")));
        payload.put("title", title);
        payload.put("description", desc);
        payload.put("effect", str(op.get("effect")));
        payload.put("readOnly", Boolean.TRUE.equals(op.get("readOnly")));
        payload.put("inScope", true);
        payload.put("scopes", listOfStrings(op.get("scopes")));
        payload.put("relatedGuides", relatedGuides);
        return new ScoredHit("operation", outcome.score(), name, payload);
    }

    static ScoreOutcome scoreGuideSection(
            final GuideSectionScoringInput input, final String normalizedQuery, final List<String> tokens) {
        final String lowerGuideId = input.guideId().toLowerCase(Locale.ROOT);
        final String lowerGuideTitle = input.guideTitle().toLowerCase(Locale.ROOT);
        final String lowerHeading = input.heading().toLowerCase(Locale.ROOT);
        final String lowerContent = input.content().toLowerCase(Locale.ROOT);

        int score = 0;
        final LinkedHashSet<String> matchedFields = new LinkedHashSet<>();
        if (lowerGuideId.equals(normalizedQuery)
                || lowerHeading.equals(normalizedQuery)
                || input.sectionId().equals(normalizedQuery)) {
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
            for (final String relOp : input.relatedOperations()) {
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
        final String snippetToken = firstBodyToken != null ? firstBodyToken : (tokens.isEmpty() ? null : tokens.get(0));
        final String snippet = extractSnippet(input.content(), snippetToken);
        return new ScoreOutcome(score, List.copyOf(matchedFields), snippet);
    }

    static ScoredHit scoreGuideSection(
            final Map<String, Object> guide,
            final Map<String, Object> section,
            final String normalizedQuery,
            final List<String> tokens) {
        final String guideId = str(guide.get("id"));
        final String guideTitle = str(guide.get("title"));
        final String secId = str(section.get("id"));
        final String heading = str(section.get("heading"));
        final String content = str(section.get("content"));
        final List<String> relOps = listOfStrings(section.get("relatedOperations"));

        final GuideSectionScoringInput input =
                new GuideSectionScoringInput(guideId, guideTitle, secId, heading, content, relOps);
        final ScoreOutcome outcome = scoreGuideSection(input, normalizedQuery, tokens);
        if (outcome == null) {
            return null;
        }
        final LinkedHashMap<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", "guide_section");
        payload.put("score", outcome.score());
        payload.put("matchedFields", outcome.matchedFields());
        payload.put("snippet", outcome.snippet());
        payload.put("guideId", guideId);
        payload.put("guideUri", str(guide.get("uri")));
        payload.put("guideTitle", guideTitle);
        payload.put("sectionId", secId);
        payload.put("heading", heading);
        payload.put("level", intVal(section.get("level"), 2));
        payload.put("startLine", intVal(section.get("startLine"), 1));
        payload.put("endLine", intVal(section.get("endLine"), 1));
        payload.put("relatedOperations", relOps);
        return new ScoredHit("guide_section", outcome.score(), guideId + "#" + secId, payload);
    }

    private static List<FieldText> toFieldTexts(final List<Map<String, Object>> fields) {
        if (fields.isEmpty()) {
            return List.of();
        }
        final ArrayList<FieldText> out = new ArrayList<>(fields.size());
        for (final Map<String, Object> field : fields) {
            out.add(new FieldText(str(field.get("name")), str(field.get("description"))));
        }
        return out;
    }

    private static List<RelatedGuideText> toRelatedGuideTexts(final List<Map<String, Object>> refs) {
        if (refs.isEmpty()) {
            return List.of();
        }
        final ArrayList<RelatedGuideText> out = new ArrayList<>(refs.size());
        for (final Map<String, Object> ref : refs) {
            out.add(new RelatedGuideText(str(ref.get("sectionHeading")), str(ref.get("guideTitle"))));
        }
        return out;
    }

    static List<String> tokenize(final String lowerQuery) {
        if (lowerQuery == null || lowerQuery.isBlank()) {
            return List.of();
        }
        final LinkedHashSet<String> tokens = new LinkedHashSet<>();
        for (final String part : lowerQuery.split("\\s+")) {
            final String clean = part.strip();
            if (!clean.isEmpty()) {
                tokens.add(clean);
            }
        }
        return List.copyOf(tokens);
    }

    static String slugify(final String heading) {
        final StringBuilder out = new StringBuilder(heading.length());
        boolean lastDash = false;
        for (int i = 0; i < heading.length(); i++) {
            final char c = Character.toLowerCase(heading.charAt(i));
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) {
                out.append(c);
                lastDash = false;
            } else if (!lastDash && out.length() > 0) {
                out.append('-');
                lastDash = true;
            }
        }
        int end = out.length();
        while (end > 0 && out.charAt(end - 1) == '-') {
            end--;
        }
        return end == 0 ? "section" : out.substring(0, end);
    }

    static String str(final Object value) {
        return value instanceof String s ? s : "";
    }

    static int intVal(final Object value, final int fallback) {
        return value instanceof Number n ? n.intValue() : fallback;
    }

    static Map<String, Object> asStringMap(final Map<?, ?> raw) {
        final LinkedHashMap<String, Object> out = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : raw.entrySet()) {
            if (entry.getKey() instanceof String key) {
                out.put(key, entry.getValue());
            }
        }
        return out;
    }

    static List<Map<String, Object>> listOfMaps(final Object raw) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        final ArrayList<Map<String, Object>> out = new ArrayList<>(list.size());
        for (final Object item : list) {
            if (item instanceof Map<?, ?> map) {
                out.add(asStringMap(map));
            }
        }
        return out;
    }

    static List<String> listOfStrings(final Object raw) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        final ArrayList<String> out = new ArrayList<>(list.size());
        for (final Object item : list) {
            if (item instanceof String s) {
                out.add(s);
            }
        }
        return out;
    }

    static String toJson(final Object value) {
        final StringBuilder sb = new StringBuilder(256);
        writeJson(sb, value);
        return sb.toString();
    }

    static Set<String> splitIdentifierSegments(final String identifier) {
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

    static int countOccurrences(final String haystack, final String needle, final int maxCount) {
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

    private static void writeJson(final StringBuilder sb, final Object value) {
        if (value == null) {
            sb.append("null");
        } else if (value instanceof Boolean b) {
            sb.append(b.booleanValue() ? "true" : "false");
        } else if (value instanceof Number n) {
            sb.append(n);
        } else if (value instanceof String s) {
            sb.append('"');
            appendEscapedJson(sb, s);
            sb.append('"');
        } else if (value instanceof Map<?, ?> map) {
            sb.append('{');
            boolean first = true;
            for (final Map.Entry<?, ?> entry : map.entrySet()) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                sb.append('"');
                appendEscapedJson(sb, String.valueOf(entry.getKey()));
                sb.append("\":");
                writeJson(sb, entry.getValue());
            }
            sb.append('}');
        } else if (value instanceof List<?> list) {
            sb.append('[');
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) {
                    sb.append(',');
                }
                writeJson(sb, list.get(i));
            }
            sb.append(']');
        } else {
            sb.append('"');
            appendEscapedJson(sb, String.valueOf(value));
            sb.append('"');
        }
    }

    private static void appendEscapedJson(final StringBuilder sb, final String value) {
        for (int i = 0; i < value.length(); i++) {
            final char c = value.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
    }

    record FieldText(String name, String description) {}

    record RelatedGuideText(String sectionHeading, String guideTitle) {}

    record OperationScoringInput(
            String name,
            String portableName,
            String domain,
            String title,
            String description,
            List<FieldText> inputFields,
            List<FieldText> outputFields,
            List<RelatedGuideText> relatedGuides) {}

    record GuideSectionScoringInput(
            String guideId,
            String guideTitle,
            String sectionId,
            String heading,
            String content,
            List<String> relatedOperations) {}

    record ScoreOutcome(int score, List<String> matchedFields, String snippet) {}

    static final class ScoredHit {
        final String type;
        final int score;
        final String sortKey;
        final Map<String, Object> payload;

        ScoredHit(final String type, final int score, final String sortKey, final Map<String, Object> payload) {
            this.type = type;
            this.score = score;
            this.sortKey = sortKey;
            this.payload = payload;
        }
    }

    /** Minimal RFC 8259 recursive-descent JSON parser using only {@code java.base}. */
    private static final class JsonParser {
        private final String input;
        private int pos;

        JsonParser(final String input) {
            this.input = input;
        }

        Object parseRoot() {
            skipWs();
            final Object value = parseValue();
            skipWs();
            if (pos != input.length()) {
                throw new IllegalArgumentException("Unexpected trailing JSON content at index " + pos);
            }
            return value;
        }

        private Object parseValue() {
            skipWs();
            if (pos >= input.length()) {
                throw new IllegalArgumentException("Unexpected end of JSON");
            }
            final char c = input.charAt(pos);
            return switch (c) {
                case '{' -> parseObject();
                case '[' -> parseArray();
                case '"' -> parseString();
                case 't' -> parseLiteral("true", Boolean.TRUE);
                case 'f' -> parseLiteral("false", Boolean.FALSE);
                case 'n' -> parseLiteral("null", null);
                default -> parseNumber();
            };
        }

        private Map<String, Object> parseObject() {
            pos++;
            skipWs();
            final LinkedHashMap<String, Object> map = new LinkedHashMap<>();
            if (pos < input.length() && input.charAt(pos) == '}') {
                pos++;
                return map;
            }
            while (pos < input.length()) {
                skipWs();
                final String key = parseString();
                skipWs();
                if (pos >= input.length() || input.charAt(pos) != ':') {
                    throw new IllegalArgumentException("Expected ':' at index " + pos);
                }
                pos++;
                map.put(key, parseValue());
                skipWs();
                if (pos >= input.length()) {
                    throw new IllegalArgumentException("Unterminated JSON object");
                }
                final char sep = input.charAt(pos++);
                if (sep == '}') {
                    return map;
                }
                if (sep != ',') {
                    throw new IllegalArgumentException("Expected ',' or '}' at index " + (pos - 1));
                }
            }
            throw new IllegalArgumentException("Unterminated JSON object");
        }

        private List<Object> parseArray() {
            pos++;
            skipWs();
            final ArrayList<Object> list = new ArrayList<>();
            if (pos < input.length() && input.charAt(pos) == ']') {
                pos++;
                return list;
            }
            while (pos < input.length()) {
                list.add(parseValue());
                skipWs();
                if (pos >= input.length()) {
                    throw new IllegalArgumentException("Unterminated JSON array");
                }
                final char sep = input.charAt(pos++);
                if (sep == ']') {
                    return list;
                }
                if (sep != ',') {
                    throw new IllegalArgumentException("Expected ',' or ']' at index " + (pos - 1));
                }
            }
            throw new IllegalArgumentException("Unterminated JSON array");
        }

        private String parseString() {
            if (pos >= input.length() || input.charAt(pos) != '"') {
                throw new IllegalArgumentException("Expected string at index " + pos);
            }
            pos++;
            final StringBuilder sb = new StringBuilder();
            while (pos < input.length()) {
                final char c = input.charAt(pos++);
                if (c == '"') {
                    return sb.toString();
                }
                if (c != '\\') {
                    sb.append(c);
                    continue;
                }
                if (pos >= input.length()) {
                    throw new IllegalArgumentException("Unterminated string escape");
                }
                final char esc = input.charAt(pos++);
                switch (esc) {
                    case '"' -> sb.append('"');
                    case '\\' -> sb.append('\\');
                    case '/' -> sb.append('/');
                    case 'b' -> sb.append('\b');
                    case 'f' -> sb.append('\f');
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case 'u' -> {
                        if (pos + 4 > input.length()) {
                            throw new IllegalArgumentException("Invalid unicode escape");
                        }
                        final int code = Integer.parseInt(input.substring(pos, pos + 4), 16);
                        pos += 4;
                        sb.append((char) code);
                    }
                    default -> throw new IllegalArgumentException("Invalid escape '\\" + esc + "'");
                }
            }
            throw new IllegalArgumentException("Unterminated JSON string");
        }

        private Object parseLiteral(final String literal, final Object result) {
            if (!input.startsWith(literal, pos)) {
                throw new IllegalArgumentException("Invalid literal at index " + pos);
            }
            pos += literal.length();
            return result;
        }

        private Number parseNumber() {
            final int start = pos;
            if (pos < input.length() && input.charAt(pos) == '-') {
                pos++;
            }
            while (pos < input.length() && Character.isDigit(input.charAt(pos))) {
                pos++;
            }
            boolean isFloat = false;
            if (pos < input.length() && input.charAt(pos) == '.') {
                isFloat = true;
                pos++;
                while (pos < input.length() && Character.isDigit(input.charAt(pos))) {
                    pos++;
                }
            }
            if (pos < input.length() && (input.charAt(pos) == 'e' || input.charAt(pos) == 'E')) {
                isFloat = true;
                pos++;
                if (pos < input.length() && (input.charAt(pos) == '+' || input.charAt(pos) == '-')) {
                    pos++;
                }
                while (pos < input.length() && Character.isDigit(input.charAt(pos))) {
                    pos++;
                }
            }
            final String token = input.substring(start, pos);
            if (token.isEmpty()) {
                throw new IllegalArgumentException("Invalid number at index " + start);
            }
            if (isFloat) {
                return Double.parseDouble(token);
            }
            final long val = Long.parseLong(token);
            return val >= Integer.MIN_VALUE && val <= Integer.MAX_VALUE ? (int) val : val;
        }

        private void skipWs() {
            while (pos < input.length()) {
                final char c = input.charAt(pos);
                if (c != ' ' && c != '\t' && c != '\n' && c != '\r') {
                    break;
                }
                pos++;
            }
        }
    }
}
