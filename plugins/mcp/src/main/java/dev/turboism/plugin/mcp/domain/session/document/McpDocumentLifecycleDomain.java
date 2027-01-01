package dev.turboism.plugin.mcp.domain.session.document;

import static dev.turboism.plugin.mcp.support.McpWriteResults.*;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpParameterStructure;
import dev.turboism.plugin.mcp.support.McpVersionMatrix;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.*;
import dev.turboism.sdk.cubism.command.*;
import java.util.*;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Document identity discovery and guarded NEW_MODEL dispatch; no file or generic UI automation. */
public final class McpDocumentLifecycleDomain {
    /** Cross-package constant or field for result. */
    public static final String READ = "turboism.documents.read",
            CREATE = "turboism.documents.new_model",
            RESULT = "turboism.documents.new_result";

    /** Constant or field for ttl. */
    public static final long TTL = java.time.Duration.ofMinutes(5).toNanos();

    private final CubismFacade cubism;
    private final EditorCommandService commands;
    private final McpExecutionBridge execution;
    private final Supplier<Map<String, Object>> authoring;
    private final LongSupplier clock;
    private final Map<String, Snapshot> snapshots = new LinkedHashMap<>();

    /**
     * Creates a new {@code McpDocumentLifecycleDomain} instance.
     *
     * @param cubism the cubism
     * @param commands the commands
     * @param execution the execution
     * @param authoring the authoring
     */
    public McpDocumentLifecycleDomain(
            CubismFacade cubism,
            EditorCommandService commands,
            McpExecutionBridge execution,
            Supplier<Map<String, Object>> authoring) {
        this(cubism, commands, execution, authoring, System::nanoTime);
    }

    /**
     * Creates a new {@code McpDocumentLifecycleDomain} instance.
     *
     * @param cubism the cubism
     * @param commands the commands
     * @param execution the execution
     * @param authoring the authoring
     * @param clock the clock
     */
    public McpDocumentLifecycleDomain(
            CubismFacade cubism,
            EditorCommandService commands,
            McpExecutionBridge execution,
            Supplier<Map<String, Object>> authoring,
            LongSupplier clock) {
        this.cubism = Objects.requireNonNull(cubism);
        this.commands = Objects.requireNonNull(commands);
        this.execution = Objects.requireNonNull(execution);
        this.authoring = Objects.requireNonNull(authoring);
        this.clock = Objects.requireNonNull(clock);
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        final String capabilityId = "cubism.project.read";
        final List<String> versions = McpVersionMatrix.capability(capabilityId);
        return McpToolCatalog.of(List.of(McpRegisteredTool.typed(
                McpDocumentLifecycleSchemas.definition(READ),
                McpOperationEffect.READ,
                McpExecutionAffinity.UI_THREAD,
                true,
                McpVersionSupport.exact(
                        capabilityId,
                        versions,
                        List.of(McpVersionSupport.OperationSupport.available(
                                "read",
                                McpOperationEffect.READ,
                                true,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                versions,
                                "Reads active project, document inventory, and authoring binding"))),
                execution,
                this::read)));
    }

    private Map<String, Object> read(Map<String, Object> args) {
        try {
            fields(args);
            var state = capture();
            if (!state.equals(capture())) throw new McpDomainSupport.Stale();
            String id = UUID.randomUUID().toString();
            synchronized (snapshots) {
                prune();
                while (snapshots.size() >= 16)
                    snapshots.remove(snapshots.keySet().iterator().next());
                snapshots.put(id, new Snapshot(session(), state, clock.getAsLong()));
            }
            return envelope(Map.of(
                    "ok",
                    true,
                    "snapshotId",
                    id,
                    "state",
                    state,
                    "stateHash",
                    digest(state),
                    "snapshotTtlSeconds",
                    300,
                    "identityScope",
                    "DECLARED_DOCUMENT_METADATA_AND_ACTIVE_AUTHORING_BINDING",
                    "writeAdmission",
                    "NOT_CHECKED"));
        } catch (RuntimeException e) {
            return error(code(e));
        }
    }

    // Document inventory state map stores project metadata as Map<String, Object>.
    @SuppressWarnings("unchecked")
    static void checkCapacity(Map<String, Object> state) {
        if (state.get("project") == null) {
            if (state.get("activeDocument") != null) throw new Rejected("INCOMPLETE_DOCUMENT_INVENTORY");
            return;
        }
        var project = (Map<String, Object>) state.get("project");
        var contents = (List<Map<String, Object>>) project.get("contents");
        if (((List<?>) project.get("documents")).size() >= 128
                || contents.size() >= 128
                || contents.stream()
                                .mapToInt(c -> ((List<?>) c.get("documentIds")).size())
                                .sum()
                        >= 256) throw new McpDomainSupport.Budget();
    }

    /**
     * Resolves a retained session document snapshot by identifier.
     *
     * @param id snapshot identifier
     * @return captured document state map
     */
    public Map<String, Object> expectedSnapshot(String id) {
        synchronized (snapshots) {
            prune();
            var snapshot = snapshots.get(id);
            if (snapshot == null || !snapshot.session.equals(session()))
                throw new IllegalArgumentException("Snapshot unavailable");
            return snapshot.state;
        }
    }

    /**
     * Captures the current bounded document and active model identity state.
     *
     * @return captured document state map
     */
    public Map<String, Object> capture() {
        try {
            return captureNative();
        } catch (NoSuchMethodError | AbstractMethodError e) {
            throw new UnsupportedOperationException("Document metadata reader unavailable", e);
        }
    }

    private Map<String, Object> captureNative() {
        var project = cubism.activeProject();
        var active = cubism.activeDocument();
        var model = cubism.activeModel();
        if (model.isPresent()
                && (active.isEmpty()
                        || !active.get().isModelDocument()
                        || active.get().model().isEmpty()
                        || !model.get()
                                .modelId()
                                .equals(active.get().model().get().modelId()))) throw new McpDomainSupport.Stale();
        if (active.isPresent()
                && active.get().model().isPresent()
                && (model.isEmpty()
                        || !active.get()
                                .model()
                                .get()
                                .modelId()
                                .equals(model.get().modelId()))) throw new McpDomainSupport.Stale();
        Map<String, Object> projectedProject = null;
        if (project.isPresent()) {
            var p = project.get();
            if (p.documents().size() > 128 || p.contents().size() > 128) throw new McpDomainSupport.Budget();
            var ids = new HashSet<String>();
            var models = new HashSet<String>();
            var docs = new ArrayList<Map<String, Object>>();
            for (var d : p.documents()) {
                var row = document(d);
                if (!ids.add(d.documentId())) throw new McpDomainSupport.Stale();
                if (d.model().isPresent() && !models.add(d.model().get().modelId())) throw new McpDomainSupport.Stale();
                docs.add(row);
            }
            if (active.isPresent() && !docs.contains(document(active.get()))) throw new McpDomainSupport.Stale();
            var contents = new ArrayList<Map<String, Object>>();
            ids.clear();
            int associations = 0;
            for (var c : p.contents()) {
                if (!ids.add(c.contentId())) throw new McpDomainSupport.Stale();
                associations += c.documentIds().size();
                if (associations > 256) throw new McpDomainSupport.Budget();
                var docIds = c.documentIds().stream().map(id -> text(id, 4096)).toList();
                if (new HashSet<>(docIds).size() != docIds.size()) throw new McpDomainSupport.Stale();
                contents.add(Map.of(
                        "contentId",
                        text(c.contentId(), 4096),
                        "name",
                        text(c.name(), 4096),
                        "kind",
                        c.kind().name(),
                        "documentIds",
                        docIds));
            }
            projectedProject = Map.of(
                    "projectId",
                    text(p.projectId(), 4096),
                    "name",
                    text(p.name(), 4096),
                    "documents",
                    List.copyOf(docs),
                    "contents",
                    List.copyOf(contents));
        }
        Map<String, Object> binding = null;
        if (model.isPresent())
            try {
                var candidate = Map.copyOf(authoring.get());
                McpParameterStructure.fields(
                        candidate,
                        "documentId",
                        "modelId",
                        "historyDocumentBinding",
                        "historyManagerBinding",
                        "historyGeneration",
                        "historyRevision");
                for (String key : List.of("documentId", "modelId", "historyDocumentBinding", "historyManagerBinding"))
                    text(candidate.get(key), 4096);
                for (String key : List.of("historyGeneration", "historyRevision")) {
                    if (!(candidate.get(key) instanceof Long n) || n < 0) throw new IllegalArgumentException();
                }
                if (!candidate.get("modelId").equals(model.get().modelId())
                        || !candidate
                                .get("documentId")
                                .equals(active.orElseThrow().documentId())) throw new McpDomainSupport.Stale();
                binding = candidate;
            } catch (McpDomainSupport.Stale e) {
                throw e;
            } catch (RuntimeException e) {
                /* Read inventory remains useful when authoring/history is unavailable. */
            }
        var result = new LinkedHashMap<String, Object>();
        result.put("hostObserved", cubism.isHostPresent());
        result.put("project", projectedProject);
        result.put(
                "activeDocument",
                active.map(McpDocumentLifecycleDomain::document).orElse(null));
        result.put("authoringState", binding);
        var frozen = Collections.unmodifiableMap(result);
        if (McpParameterStructure.bytes(frozen) > 192 * 1024) throw new McpDomainSupport.Budget();
        return frozen;
    }

    private static Map<String, Object> document(DocumentSnapshot d) {
        var row = new LinkedHashMap<String, Object>();
        row.put("documentId", text(d.documentId(), 4096));
        row.put("name", text(d.name(), 4096));
        row.put("kind", d.kind().name());
        row.put("contentId", d.contentId().map(v -> text(v, 4096)).orElse(null));
        row.put("modelId", d.model().map(m -> text(m.modelId(), 4096)).orElse(null));
        return Collections.unmodifiableMap(row);
    }

    /**
     * Releases every document snapshot of a closed or expired session.
     *
     * @param session the session
     */
    public void dropSession(String session) {
        synchronized (snapshots) {
            snapshots.values().removeIf(snapshot -> snapshot.session().equals(session));
        }
    }

    private void prune() {
        long now = clock.getAsLong();
        snapshots.values().removeIf(s -> now - s.created >= TTL);
    }

    private static Map<String, Object> error(String code) {
        return envelope(Map.of("ok", false, "error", code));
    }

    private static String code(RuntimeException e) {
        if (e instanceof Rejected r) return r.code;
        if (e instanceof java.util.concurrent.CancellationException) return "CANCELED_BEFORE_HOST";
        return McpDomainSupport.errorCode(e, "READ_OR_ADMISSION_FAILED");
    }

    private static void fields(Map<String, Object> args, String... fields) {
        McpParameterStructure.fields(args, fields);
    }

    private static String text(Object v, int max) {
        return McpDomainSupport.text(v, max);
    }

    private static String session() {
        return McpRequestRegistry.currentSessionId();
    }

    private record Snapshot(String session, Map<String, Object> state, long created) {}

    private static final class Rejected extends IllegalStateException {
        final String code;

        Rejected(String code) {
            this.code = code;
        }
    }
}
