package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Keeps list queries independent of write scopes and host object types. */
final class McpListQuery {
    static final String CONTAINS = "contains";
    static final String PAGE = "page";
    static final String SIZE = "pageSize";
    static final String META = "pagination";
    static final String HELP =
            "Use contains for case-insensitive ID or name matches, page (from 1) and pageSize (1-64, default 32).";
    static final int MAX_SIZE = 64;
    private static final int DEFAULT_SIZE = 32;
    private static final int FIRST = 1;
    private static final int MAX_TEXT = 256;
    private static final String QUERY = "?";
    private static final String PAIR = "&";
    private static final String ASSIGN = "=";
    private static final String TOTAL = "total";
    private static final String PAGES = "totalPages";
    private static final String NEXT = "nextPage";
    private static final String MORE = "hasMore";
    private static final String INVALID = "Invalid list query. " + HELP;

    private final String filter;
    private final int page;
    private final int size;
    private final long start;
    private final boolean paged;
    private long total;

    /** Each read owns one cursor across all source groups. */
    McpListQuery(final Map<String, Object> args) {
        this(args, null);
    }

    McpListQuery(final Map<String, Object> args, final String legacyFilter) {
        if (legacyFilter != null && args.containsKey(CONTAINS)) throw new IllegalArgumentException(INVALID);
        paged = args.containsKey(CONTAINS) || args.containsKey(PAGE) || args.containsKey(SIZE);
        final String term =
                args.containsKey(CONTAINS) ? McpDomainSupport.text(args.get(CONTAINS), MAX_TEXT) : legacyFilter;
        filter = term == null ? null : term.toLowerCase(Locale.ROOT);
        page = McpDomainSupport.integer(args.getOrDefault(PAGE, FIRST));
        size = McpDomainSupport.integer(args.getOrDefault(SIZE, DEFAULT_SIZE));
        if (page < FIRST || size < FIRST || size > MAX_SIZE) throw new IllegalArgumentException(INVALID);
        start = (long) (page - FIRST) * size;
    }

    static String base(final String uri) {
        final int index = uri.indexOf(QUERY);
        return index < 0 ? uri : uri.substring(0, index);
    }

    static McpListQuery parse(final String uri) {
        final Map<String, Object> args = new LinkedHashMap<>();
        final int index = uri.indexOf(QUERY);
        if (index < 0) return new McpListQuery(args);
        try {
            for (String field : uri.substring(index + QUERY.length()).split(PAIR, -1)) {
                final int split = field.indexOf(ASSIGN);
                if (split <= 0) throw new IllegalArgumentException(INVALID);
                final String key = field.substring(0, split);
                final String value =
                        URLDecoder.decode(field.substring(split + ASSIGN.length()), StandardCharsets.UTF_8);
                final Object parsed =
                        switch (key) {
                            case CONTAINS -> value;
                            case PAGE, SIZE -> Integer.valueOf(value);
                            default -> throw new IllegalArgumentException(INVALID);
                        };
                if (args.putIfAbsent(key, parsed) != null) throw new IllegalArgumentException(INVALID);
            }
            return new McpListQuery(args);
        } catch (IllegalArgumentException failure) {
            throw new McpResourceCatalog.ResourceFailure(
                    McpResourceCatalog.ResourceFailure.Kind.INVALID_QUERY, INVALID, failure);
        }
    }

    boolean paged() {
        return paged;
    }

    boolean accept(final String... fields) {
        if (!paged && filter == null) return true;
        for (String field : fields) {
            if (filter == null
                    || (field != null && field.toLowerCase(Locale.ROOT).contains(filter))) {
                final long index = total++;
                return !paged || (index >= start && index < start + size);
            }
        }
        return false;
    }

    Map<String, Object> finish(final Map<String, Object> result) {
        if (!paged) return result;
        final long pages = (total + size - FIRST) / size;
        final var meta = linked(
                entry(PAGE, page),
                entry(SIZE, size),
                entry(TOTAL, total),
                entry(PAGES, pages),
                entry(MORE, page < pages));
        if (page < pages) meta.put(NEXT, page + FIRST);
        result.put(META, meta);
        return result;
    }

    static Map<String, Object> inputs(final Map<String, Object> fields) {
        fields.put(CONTAINS, text(FIRST, MAX_TEXT));
        fields.put(PAGE, integer(FIRST, Integer.MAX_VALUE));
        fields.put(SIZE, integer(FIRST, MAX_SIZE));
        return fields;
    }

    static Map<String, Object> metadataSchema() {
        return object(
                properties(
                        entry(PAGE, integer(FIRST, Integer.MAX_VALUE)),
                        entry(SIZE, integer(FIRST, MAX_SIZE)),
                        entry(TOTAL, nonNegativeInteger()),
                        entry(PAGES, nonNegativeInteger()),
                        entry(MORE, booleanSchema()),
                        entry(NEXT, integer(FIRST, Integer.MAX_VALUE))),
                List.of(PAGE, SIZE, TOTAL, PAGES, MORE));
    }
}
