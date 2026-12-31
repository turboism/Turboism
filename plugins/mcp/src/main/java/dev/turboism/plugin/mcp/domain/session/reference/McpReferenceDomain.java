package dev.turboism.plugin.mcp.domain.session.reference;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.session.document.McpDocumentFileDomain;
import dev.turboism.plugin.mcp.domain.session.document.McpDocumentLifecycleDomain;
import dev.turboism.plugin.mcp.domain.session.document.McpSpatialSummaryDomain;
import dev.turboism.plugin.mcp.domain.session.parameter.McpParameterStructureDomain;
import dev.turboism.plugin.mcp.domain.session.parameter.McpParameterStructureSchemas;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionMatrix;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.McpWriteAdmission;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismFacade.ModelTabAction;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Pins one immutable source per session. All sessions share the write exclusion for a pinned document. */
public final class McpReferenceDomain {
    /** Cross-package constant or field for match. */
    public static final String ACTIVATE = "turboism.documents.activate",
            CLOSE = "turboism.documents.close",
            READY = "turboism.documents.wait_ready",
            SET = "turboism.documents.set_reference",
            CLEAR = "turboism.documents.clear_reference",
            ANALYZE = "turboism.reference.analyze",
            COMPARE = "turboism.reference.compare",
            MATCH = "turboism.reference.match_parts";

    private static final String DOC = "documentId",
            MODEL = "modelId",
            EXPECTED = "expectedActiveDocumentId",
            SNAPSHOT = "snapshotId",
            REF = "referenceId",
            ACTIVE = "activeDocument",
            PROJECT = "project",
            DOCUMENTS = "documents",
            PROJECT_ID = "projectId",
            MESHES = "includeArtMeshes",
            BINDINGS = "includeBindings",
            BINDING = "authoringState",
            OK = "ok",
            ERROR = "error",
            STATE = "state",
            STRUCTURE = "structure",
            SPATIAL = "spatial",
            CONTENT = "structuredContent",
            IS_READY = "ready",
            OUTPUT = "outputSchema",
            STALE = "STALE_STATE",
            LOCKED = "REFERENCE_READ_ONLY",
            MISSING = "REFERENCE_NOT_FOUND",
            UNAVAILABLE = "AUTHORING_UNAVAILABLE",
            REFUSED = "TAB_OPERATION_UNCONFIRMED",
            BUDGET = "REFERENCE_LIMIT",
            SESSION = "SESSION_REQUIRED",
            ALREADY = "CLEAR_PREVIOUS_REFERENCE_FIRST",
            SAME = "TARGET_IS_REFERENCE";
    private static final int MAX_BYTES = 2 * 1024 * 1024, MAX_REFERENCES = 8;
    private static final Set<String> SAFE = Set.of(
            ACTIVATE,
            SET,
            CLEAR,
            McpDocumentFileDomain.OPEN,
            McpDocumentFileDomain.IMPORT_PSD,
            McpFileGrantDomain.REQUEST,
            McpFileGrantDomain.REVOKE);
    private static final Map<String, Object> IDENTITY = Map.of(DOC, id(), MODEL, id());
    private static final Map<String, Object> TAB = Map.of(DOC, id(), EXPECTED, id(), SNAPSHOT, shortId());
    private static final Map<String, Object> PIN = Map.of(REF, shortId());
    private static final Map<String, Object> TARGET = Map.of(REF, shortId(), DOC, id(), MODEL, id());
    private static final Map<String, Object> ERROR_SCHEMA = object(Map.of(OK, constant(false), ERROR, shortId()));
    private static final Map<String, Object> ACK = object(Map.of(OK, constant(true), DOC, id()));
    private final CubismFacade cubism;
    private final McpExecutionBridge execution;
    private final McpDocumentLifecycleDomain documents;
    private final McpToolCatalog readers;
    private final Map<String, Reference> pins = new ConcurrentHashMap<>();

    /**
     * Creates a new {@code McpReferenceDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     * @param documents the documents
     * @param readers the readers
     */
    public McpReferenceDomain(
            CubismFacade cubism,
            McpExecutionBridge execution,
            McpDocumentLifecycleDomain documents,
            McpToolCatalog readers) {
        this.cubism = cubism;
        this.execution = execution;
        this.documents = documents;
        this.readers = readers;
    }

    CubismFacade cubism() {
        return cubism;
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        var spatialSchema = readers.registration(McpSpatialSummaryDomain.READ)
                .publicDefinition()
                .get(OUTPUT);
        var analysis = object(Map.of(
                OK,
                constant(true),
                REF,
                shortId(),
                SPATIAL,
                spatialSchema,
                STRUCTURE,
                nullable(McpParameterStructureSchemas.structure())));
        return McpToolCatalog.of(List.of(
                tool(
                        ACTIVATE,
                        "Activate a single-view Cubism 5.3 model tab. Supply a fresh documents.read snapshot and the expected current tab.",
                        TAB,
                        ACK,
                        false),
                tool(
                        CLOSE,
                        "Close only the active saved, clean, single-view model on Cubism 5.3. Never discard changes. Rediscover tabs after failure.",
                        TAB,
                        ACK,
                        false),
                tool(
                        READY,
                        "Poll once for stable active model and authoring identity. Retry later if ready is false. Never blocks the editor.",
                        IDENTITY,
                        object(Map.of(OK, constant(true), IS_READY, booleanSchema())),
                        true),
                tool(
                        SET,
                        "Pin the active model before PSD import. Block MCP writes to this document until all owners release it. Keep the referenceId.",
                        Map.of(DOC, id(), MODEL, id(), SNAPSHOT, shortId()),
                        object(Map.of(OK, constant(true), REF, shortId(), DOC, id())),
                        false),
                tool(
                        CLEAR,
                        "Release this session's reference and its write exclusion. Other sessions retain their own pins.",
                        PIN,
                        ACK,
                        false),
                tool(
                        ANALYZE,
                        "Read frozen source geometry summaries, bindings and parameter structure without switching tabs. Null structure indicates missing parameter data.",
                        PIN,
                        analysis,
                        true),
                tool(
                        MATCH,
                        "Match unique exact part names against the active target. Treat duplicates as ambiguous. Never transfer geometry.",
                        TARGET,
                        McpReferenceComparison.schema(),
                        true),
                tool(
                        COMPARE,
                        "Compare frozen source parts, meshes, deformers and parameter IDs with the active target. Check truncation before interpreting missing items.",
                        TARGET,
                        McpReferenceComparison.schema(),
                        true)));
    }

    private McpRegisteredTool tool(
            String name, String description, Map<String, Object> input, Map<String, Object> output, boolean read) {
        final boolean tabControl = ACTIVATE.equals(name) || CLOSE.equals(name);
        final String capabilityId = tabControl ? "cubism.editor-ui.top-menu" : "cubism.project.read";
        final List<String> versions = tabControl
                ? McpVersionMatrix.operationStep("documents.tab_control")
                : McpVersionMatrix.capability(capabilityId);
        final McpOperationEffect effect = read ? McpOperationEffect.READ : McpOperationEffect.EXTERNAL_SIDE_EFFECT;
        final String operation = name.substring(name.lastIndexOf('.') + 1);
        return McpRegisteredTool.typed(
                Map.of(
                        "name",
                        name,
                        "title",
                        name,
                        "description",
                        description,
                        "inputSchema",
                        object(input),
                        OUTPUT,
                        oneOf(output, ERROR_SCHEMA),
                        "annotations",
                        Map.of("readOnlyHint", read, "destructiveHint", CLOSE.equals(name))),
                effect,
                McpExecutionAffinity.UI_THREAD,
                read,
                McpVersionSupport.exact(
                        capabilityId,
                        versions,
                        List.of(McpVersionSupport.OperationSupport.available(
                                operation,
                                effect,
                                read,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                versions,
                                tabControl
                                        ? "Single-view Cubism model tab control supported from Cubism 5.3.00"
                                        : "Document/reference inspection and session pin operation " + operation))),
                execution,
                args -> run(name, args));
    }

    private Map<String, Object> run(String name, Map<String, Object> args) {
        String session = McpRequestRegistry.currentSessionId();
        if (session.isBlank()) return fail(SESSION);
        try {
            if (READY.equals(name)) {
                var before = documents.capture();
                return envelope(
                        Map.of(OK, true, IS_READY, matches(before, args) && before.equals(documents.capture())));
            }
            if (args.containsKey(SNAPSHOT)) {
                var state = documents.expectedSnapshot((String) args.get(SNAPSHOT));
                if (!state.equals(documents.capture())) return fail(STALE);
                if (SET.equals(name)) return pin(session, args, state);
                return tab(name, args, state);
            }
            var pin = pins.get(session);
            if (pin == null || !pin.id.equals(args.get(REF))) return fail(MISSING);
            if (CLEAR.equals(name)) {
                pins.remove(session, pin);
                return ack(pin.document);
            }
            if (ANALYZE.equals(name))
                return envelope(linked(
                        entry(OK, true),
                        entry(REF, pin.id),
                        entry(SPATIAL, pin.spatial),
                        entry(STRUCTURE, pin.structure)));
            if (pin.document.equals(args.get(DOC))) return fail(SAME);
            var before = documents.capture();
            if (!matches(before, args)) return fail(STALE);
            var target = capture(args, before);
            return McpReferenceComparison.compare(pin, target, MATCH.equals(name));
        } catch (IllegalArgumentException ex) {
            return fail(STALE);
        } catch (RuntimeException ex) {
            return fail(args.containsKey(EXPECTED) ? REFUSED : UNAVAILABLE);
        }
    }

    private Map<String, Object> tab(String name, Map<String, Object> args, Map<String, Object> state) {
        String expected = (String) args.get(EXPECTED), target = (String) args.get(DOC);
        boolean close = CLOSE.equals(name);
        if (!(state.get(ACTIVE) instanceof Map<?, ?> active)
                || !expected.equals(active.get(DOC))
                || !(state.get(PROJECT) instanceof Map<?, ?> project)
                || !(project.get(DOCUMENTS) instanceof List<?> rows)
                || rows.stream()
                        .noneMatch(row ->
                                row instanceof Map<?, ?> doc && target.equals(doc.get(DOC)) && doc.get(MODEL) != null)
                || (close && !target.equals(expected))) return fail(STALE);
        if (close && protectedId(target)) return fail(LOCKED);
        if (!cubism.controlModelTab(expected, target, close ? ModelTabAction.CLOSE_CLEAN : ModelTabAction.ACTIVATE))
            return fail(REFUSED);
        boolean verified = close
                ? cubism.activeProject()
                        .map(p -> p.projectId().equals(project.get(PROJECT_ID))
                                && p.documents().stream().noneMatch(d -> target.equals(d.documentId())))
                        .orElse(false)
                : cubism.activeDocument()
                        .filter(d -> d.isModelDocument() && target.equals(d.documentId()))
                        .isPresent();
        return verified ? ack(target) : fail(REFUSED);
    }

    private Map<String, Object> pin(String session, Map<String, Object> args, Map<String, Object> before) {
        if (!matches(before, args)) return fail(STALE);
        var existing = pins.get(session);
        if (existing != null) {
            if (!existing.document.equals(args.get(DOC))
                    || !existing.spatial.get(STATE).equals(before.get(BINDING))) return fail(ALREADY);
            return envelope(Map.of(OK, true, REF, existing.id, DOC, existing.document));
        }
        if (pins.size() >= MAX_REFERENCES) return fail(BUDGET);
        var pin = capture(args, before);
        if (McpDomainSupport.bytes(pin.spatial) + (pin.structure == null ? 0 : McpDomainSupport.bytes(pin.structure))
                > MAX_BYTES) return fail(BUDGET);
        if (pins.putIfAbsent(session, pin) != null) return fail(ALREADY);
        return envelope(Map.of(OK, true, REF, pin.id, DOC, pin.document));
    }

    private static boolean matches(Map<String, Object> state, Map<String, Object> args) {
        return state.get(BINDING) instanceof Map<?, ?> binding
                && args.get(DOC).equals(binding.get(DOC))
                && args.get(MODEL).equals(binding.get(MODEL));
    }

    private Reference capture(Map<String, Object> args, Map<String, Object> state) {
        var doc = (String) args.get(DOC);
        var model = args.get(MODEL);
        var spatial = read(McpSpatialSummaryDomain.READ, Map.of(DOC, doc, MODEL, model, MESHES, true, BINDINGS, true));
        if (!state.get(BINDING).equals(spatial.get(STATE))) throw new IllegalStateException(UNAVAILABLE);
        var parameters = read(McpParameterStructureDomain.READ, Map.of(DOC, doc, MODEL, model));
        if (!state.equals(documents.capture())) throw new IllegalArgumentException(STALE);
        var structure =
                state.get(BINDING).equals(parameters.get(STATE)) && parameters.get(STRUCTURE) instanceof Map<?, ?> data
                        ? stringMap(data)
                        : null;
        return new Reference(UUID.randomUUID().toString(), doc, spatial, structure);
    }

    // Reader tool invocation always stores structured JSON content as Map<String, Object>.
    @SuppressWarnings("unchecked")
    private Map<String, Object> read(String tool, Map<String, Object> args) {
        var result = readers.registration(tool).invokeRaw(args);
        return (Map<String, Object>) result.get(CONTENT);
    }

    private static Map<String, Object> stringMap(Map<?, ?> data) {
        var copy = new LinkedHashMap<String, Object>();
        data.forEach((key, value) -> copy.put((String) key, value));
        return Collections.unmodifiableMap(copy);
    }

    /**
     * Pinned model reference snapshot combining spatial and parameter structure data.
     *
     * @param id reference identifier
     * @param document source document identifier
     * @param spatial spatial summary payload
     * @param structure optional parameter structure payload
     */
    public record Reference(String id, String document, Map<String, Object> spatial, Map<String, Object> structure) {}

    /**
     * Resolves and validates the pinned source reference for the current session.
     *
     * @param args tool arguments containing reference and target document identifiers
     * @return validated source reference
     */
    public Reference requireSource(Map<String, Object> args) {
        var source = pins.get(McpRequestRegistry.currentSessionId());
        if (source == null || !source.id.equals(args.get(REF))) throw new IllegalArgumentException(MISSING);
        if (source.document.equals(args.get(DOC))) throw new IllegalArgumentException(SAME);
        return source;
    }

    /**
     * Verifies that the target document snapshot matches the current live document before writing.
     *
     * @param source pinned source reference
     * @param args tool arguments containing target snapshot metadata
     */
    public void requireTarget(Reference source, Map<String, Object> args) {
        checkWrite();
        var state = documents.expectedSnapshot((String) args.get(SNAPSHOT));
        if (!source.id.equals(requireSource(args).id) || !matches(state, args) || !state.equals(documents.capture()))
            throw new IllegalArgumentException(STALE);
    }

    /**
     * Handles drop session.
     *
     * @param session the session
     */
    public void dropSession(String session) {
        pins.remove(session);
    }

    /**
     * Handles protect.
     *
     * @param catalog the catalog
     * @return the result
     */
    public McpToolCatalog protect(McpToolCatalog catalog) {
        return McpToolCatalog.of(
                catalog.registrations().stream().map(this::protect).toList());
    }

    private McpRegisteredTool protect(McpRegisteredTool tool) {
        if (tool.effect() == McpOperationEffect.READ || SAFE.contains(tool.name())) return tool;
        return tool.withHandlers(
                args -> McpWriteAdmission.scoped(this::checkWrite, () -> {
                    if (!pins.isEmpty()) execution.ui(() -> Boolean.TRUE);
                    return tool.invokePublic(args);
                }),
                args -> {
                    checkWrite();
                    return tool.invokeRaw(args);
                });
    }

    private boolean protectedId(String document) {
        return pins.values().stream().anyMatch(pin -> pin.document.equals(document));
    }

    private void checkWrite() {
        if (pins.isEmpty()) return;
        var active = cubism.activeDocument();
        if (active.isEmpty() || protectedId(active.get().documentId())) throw new IllegalArgumentException(LOCKED);
    }

    private static Map<String, Object> ack(String doc) {
        return envelope(Map.of(OK, true, DOC, doc));
    }

    private static Map<String, Object> fail(String code) {
        return envelope(Map.of(OK, false, ERROR, code));
    }
}
