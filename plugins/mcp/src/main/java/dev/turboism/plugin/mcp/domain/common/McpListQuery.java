package dev.turboism.plugin.mcp.domain.common;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.sdk.cubism.CubismFacade;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Keeps list queries independent of write scopes and host object types. */
public final class McpListQuery {
    /** Constant or field for contains. */
    public static final String CONTAINS = "contains";
    /** Constant or field for page. */
    public static final String PAGE = "page";
    /** Constant or field for size. */
    public static final String SIZE = "pageSize";
    /** Constant or field for expected state. */
    public static final String EXPECTED_STATE = "expectedState";
    /** Constant or field for snapshot state. */
    public static final String SNAPSHOT_STATE = "snapshotState";
    /** Constant or field for snapshot state availability. */
    public static final String SNAPSHOT_STATE_AVAILABILITY = "snapshotStateAvailability";
    /** Constant or field for meta. */
    public static final String META = "pagination";
    /** Cross-package constant or field for stale recovery hint. */
    public static final String STALE_RECOVERY_HINT = "Restart pagination from page 1 to obtain a fresh snapshotState.";

    /** Constant or field for help. */
    public static final String HELP =
            "Use contains for case-insensitive ID or name matches, page (from 1) and pageSize (1-64, default 32). "
                    + "Echo snapshotState as expectedState (or documentId, modelId, historyGeneration, historyRevision query params for resources) on subsequent pages.";
    /** Constant or field for max size. */
    public static final int MAX_SIZE = 64;

    private static final int DEFAULT_SIZE = 32;
    private static final int FIRST = 1;
    private static final int MAX_TEXT = 256;
    private static final String QUERY = "?";
    private static final String PAIR = "&";
    private static final String ASSIGN = "=";
    private static final String DOCUMENT_ID = "documentId";
    private static final String MODEL_ID = "modelId";
    private static final String HISTORY_GENERATION = "historyGeneration";
    private static final String HISTORY_REVISION = "historyRevision";
    private static final String TOTAL = "total";
    private static final String PAGES = "totalPages";
    private static final String NEXT = "nextPage";
    private static final String MORE = "hasMore";
    private static final String UNAVAILABLE = "UNAVAILABLE";
    private static final String INVALID = "Invalid list query. " + HELP;

    private final String filter;
    private final int page;
    private final int size;
    private final long start;
    private final boolean paged;
    private final McpExpectedState.Snapshot expectedState;
    private long total;

    /**
     * Each read owns one cursor across all source groups.
     *
     * @param args args
     */
    public McpListQuery(final Map<String, Object> args) {
        this(args, null);
    }

    /**
     * Creates a new {@link McpListQuery} instance.
     *
     * @param args args
     * @param legacyFilter legacy filter
     */
    public McpListQuery(final Map<String, Object> args, final String legacyFilter) {
        if (legacyFilter != null && args.containsKey(CONTAINS)) throw new IllegalArgumentException(INVALID);
        paged = args.containsKey(CONTAINS) || args.containsKey(PAGE) || args.containsKey(SIZE);
        final String term =
                args.containsKey(CONTAINS) ? McpDomainSupport.text(args.get(CONTAINS), MAX_TEXT) : legacyFilter;
        filter = term == null ? null : term.toLowerCase(Locale.ROOT);
        page = McpDomainSupport.integer(args.getOrDefault(PAGE, FIRST));
        size = McpDomainSupport.integer(args.getOrDefault(SIZE, DEFAULT_SIZE));
        if (page < FIRST || size < FIRST || size > MAX_SIZE) throw new IllegalArgumentException(INVALID);
        if (args.containsKey(EXPECTED_STATE)) {
            expectedState = McpExpectedState.parseRequired(args.get(EXPECTED_STATE));
        } else {
            expectedState = null;
        }
        start = (long) (page - FIRST) * size;
    }

    /**
     * Handles base.
     *
     * @param uri the uri
     * @return the result
     */
    public static String base(final String uri) {
        final int index = uri.indexOf(QUERY);
        return index < 0 ? uri : uri.substring(0, index);
    }

    /**
     * Handles parse.
     *
     * @param uri uri
     * @return result of parse
     */
    public static McpListQuery parse(final String uri) {
        final Map<String, Object> args = new LinkedHashMap<>();
        final Map<String, Object> stateParams = new LinkedHashMap<>();
        final int index = uri.indexOf(QUERY);
        if (index < 0) return new McpListQuery(args);
        try {
            for (String field : uri.substring(index + QUERY.length()).split(PAIR, -1)) {
                final int split = field.indexOf(ASSIGN);
                if (split <= 0) throw new IllegalArgumentException(INVALID);
                final String key = field.substring(0, split);
                final String value =
                        URLDecoder.decode(field.substring(split + ASSIGN.length()), StandardCharsets.UTF_8);
                switch (key) {
                    case CONTAINS -> {
                        if (args.putIfAbsent(key, value) != null) throw new IllegalArgumentException(INVALID);
                    }
                    case PAGE, SIZE -> {
                        if (args.putIfAbsent(key, Integer.valueOf(value)) != null)
                            throw new IllegalArgumentException(INVALID);
                    }
                    case DOCUMENT_ID, MODEL_ID -> {
                        if (stateParams.putIfAbsent(key, value) != null) throw new IllegalArgumentException(INVALID);
                    }
                    case HISTORY_GENERATION, HISTORY_REVISION -> {
                        if (stateParams.putIfAbsent(key, Long.valueOf(value)) != null)
                            throw new IllegalArgumentException(INVALID);
                    }
                    default -> throw new IllegalArgumentException(INVALID);
                }
            }
            if (!stateParams.isEmpty()) {
                args.put(EXPECTED_STATE, stateParams);
            }
            return new McpListQuery(args);
        } catch (IllegalArgumentException | McpExpectedState.ValidationException failure) {
            throw new McpResourceCatalog.ResourceFailure(
                    McpResourceCatalog.ResourceFailure.Kind.INVALID_QUERY, INVALID, failure);
        }
    }

    /**
     * Handles paged.
     *
     * @return result of paged
     */
    public boolean paged() {
        return paged;
    }

    /**
     * Handles has expected state.
     *
     * @return result of has expected state
     */
    public boolean hasExpectedState() {
        return expectedState != null;
    }

    /**
     * Handles resolve state.
     *
     * @param cubism cubism
     * @return result of resolve state
     */
    public McpExpectedState.Snapshot resolveState(final CubismFacade cubism) {
        if (expectedState != null) {
            return McpExpectedState.verify(cubism, expectedState, STALE_RECOVERY_HINT);
        }
        return McpExpectedState.captureOptional(cubism);
    }

    /**
     * Handles resolve state.
     *
     * @param binding binding
     * @return result of resolve state
     */
    public McpExpectedState.Snapshot resolveState(final Map<String, Object> binding) {
        if (expectedState != null) {
            return McpExpectedState.verifyBinding(binding, expectedState, STALE_RECOVERY_HINT);
        }
        return McpExpectedState.fromBinding(binding);
    }

    /**
     * Handles accept.
     *
     * @param fields fields
     * @return result of accept
     */
    public boolean accept(final String... fields) {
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

    /**
     * Handles finish.
     *
     * @param result result
     * @return result of finish
     */
    public Map<String, Object> finish(final Map<String, Object> result) {
        return finish(result, null);
    }

    /**
     * Handles finish.
     *
     * @param result result
     * @param snapshot snapshot
     * @return result of finish
     */
    public Map<String, Object> finish(final Map<String, Object> result, final McpExpectedState.Snapshot snapshot) {
        final Map<String, Object> snapshotMap = snapshot == null ? null : snapshot.toMap();
        result.put(SNAPSHOT_STATE, snapshotMap);
        if (snapshotMap == null) {
            result.put(SNAPSHOT_STATE_AVAILABILITY, UNAVAILABLE);
        }
        if (!paged) return result;
        final long pages = (total + size - FIRST) / size;
        final var meta = linked(
                entry(PAGE, page),
                entry(SIZE, size),
                entry(TOTAL, total),
                entry(PAGES, pages),
                entry(MORE, page < pages));
        if (page < pages) meta.put(NEXT, page + FIRST);
        meta.put(SNAPSHOT_STATE, snapshotMap);
        if (snapshotMap == null) {
            meta.put(SNAPSHOT_STATE_AVAILABILITY, UNAVAILABLE);
        }
        result.put(META, meta);
        return result;
    }

    /**
     * Handles inputs.
     *
     * @param fields fields
     * @return result of inputs
     */
    public static Map<String, Object> inputs(final Map<String, Object> fields) {
        fields.put(CONTAINS, text(FIRST, MAX_TEXT));
        fields.put(PAGE, integer(FIRST, Integer.MAX_VALUE));
        fields.put(SIZE, integer(FIRST, MAX_SIZE));
        fields.put(EXPECTED_STATE, McpExpectedState.schema());
        return fields;
    }

    /**
     * Handles metadata schema.
     *
     * @return result of metadata schema
     */
    public static Map<String, Object> metadataSchema() {
        return object(
                properties(
                        entry(PAGE, integer(FIRST, Integer.MAX_VALUE)),
                        entry(SIZE, integer(FIRST, MAX_SIZE)),
                        entry(TOTAL, nonNegativeInteger()),
                        entry(PAGES, nonNegativeInteger()),
                        entry(MORE, booleanSchema()),
                        entry(NEXT, integer(FIRST, Integer.MAX_VALUE)),
                        entry(SNAPSHOT_STATE, nullable(McpExpectedState.schema())),
                        entry(SNAPSHOT_STATE_AVAILABILITY, enumSchema(List.of("AVAILABLE", UNAVAILABLE)))),
                List.of(PAGE, SIZE, TOTAL, PAGES, MORE, SNAPSHOT_STATE));
    }
}
