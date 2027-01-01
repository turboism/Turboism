package dev.turboism.plugin.mcp.domain.session.parameter;

import static dev.turboism.plugin.mcp.support.McpDomainSupport.text;
import static dev.turboism.plugin.mcp.support.McpParameterStructure.*;
import static dev.turboism.plugin.mcp.support.McpWriteResults.*;

import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionMatrix;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import java.util.*;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Session-bound parameter organization plans; owns a native authoring transaction. */
public final class McpParameterStructureDomain {
    /** Cross-package constant or field for result. */
    public static final String READ = "turboism.parameters.structure.read",
            PLAN = "turboism.parameters.structure.plan",
            APPLY = "turboism.parameters.structure.apply",
            RESULT = "turboism.parameters.structure.result";

    /** Constant or field for ttl. */
    public static final long TTL = java.time.Duration.ofMinutes(5).toNanos();

    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> context;
    private final LongSupplier clock;
    private final Map<String, Snapshot> snapshots = new LinkedHashMap<>();

    /**
     * Creates a new {@code McpParameterStructureDomain} instance.
     *
     * @param execution the execution
     * @param context the context
     */
    public McpParameterStructureDomain(
            McpExecutionBridge execution, Supplier<McpStoredAuthoringDomain.Context> context) {
        this(execution, context, System::nanoTime);
    }

    /**
     * Creates a new {@code McpParameterStructureDomain} instance.
     *
     * @param execution the execution
     * @param context the context
     * @param clock the clock
     */
    public McpParameterStructureDomain(
            McpExecutionBridge execution, Supplier<McpStoredAuthoringDomain.Context> context, LongSupplier clock) {
        this.execution = Objects.requireNonNull(execution);
        this.context = Objects.requireNonNull(context);
        this.clock = Objects.requireNonNull(clock);
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        final String capabilityId = "cubism.editor-model.edit.parameter-structure.get-parameter-structure";
        final List<String> versions = McpVersionMatrix.capability(capabilityId);
        return McpToolCatalog.of(List.of(McpRegisteredTool.typed(
                McpParameterStructureSchemas.definition(READ),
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
                                "Reads active model parameter and parameter-group structure"))),
                execution,
                this::read)));
    }

    private Map<String, Object> read(Map<String, Object> args) {
        try {
            var current = context.get();
            if (args.containsKey("documentId")
                    && !text(args.get("documentId"), 4096)
                            .equals(current.binding().get("documentId"))) {
                throw new McpDomainSupport.Stale();
            }
            if (args.containsKey("modelId")
                    && !text(args.get("modelId"), 4096).equals(current.binding().get("modelId"))) {
                throw new McpDomainSupport.Stale();
            }
            var state = capture(current.model());
            verify(current.binding(), state, true, Map.of());
            var snapshot = new Snapshot(session(), Map.copyOf(current.binding()), state, clock.getAsLong());
            String id = UUID.randomUUID().toString();
            synchronized (snapshots) {
                prune();
                trim(snapshots);
                snapshots.put(id, snapshot);
            }
            return envelope(Map.of(
                    "ok",
                    true,
                    "snapshotId",
                    id,
                    "state",
                    snapshot.binding,
                    "structure",
                    state.json(),
                    "identityScope",
                    "PARAMETER_GUIDS_GROUP_IDS_AND_HISTORY_BINDING",
                    "snapshotTtlSeconds",
                    300));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    private State verify(
            Map<String, Object> binding, State expected, boolean exactHistory, Map<String, String> created) {
        var current = context.get();
        if (exactHistory ? !binding.equals(current.binding()) : !McpDomainSupport.sameScope(binding, current.binding()))
            throw new McpDomainSupport.Stale();
        var actual = capture(current.model());
        var aliases = new HashMap<String, String>();
        created.forEach((ref, id) -> aliases.put(id, NEW + ref));
        if (!actual.normalize(aliases).equals(expected)
                || !current.binding().equals(context.get().binding())) throw new McpDomainSupport.Stale();
        return actual;
    }

    /**
     * Releases every snapshot of a closed or expired session.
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

    private static void trim(Map<String, ?> map) {
        while (map.size() >= 16) map.remove(map.keySet().iterator().next());
    }

    private static String session() {
        return McpRequestRegistry.currentSessionId();
    }

    private static Map<String, Object> error(RuntimeException e) {
        return envelope(Map.of("ok", false, "error", code(e)));
    }

    private static String code(RuntimeException e) {
        if (e instanceof Ambiguous) return "AMBIGUOUS_DISPLAY_ID";
        if (e instanceof InvalidState) return "INVALID_STRUCTURE";
        if (e instanceof Budget) return "BUDGET_EXCEEDED";
        if (e instanceof NullPointerException) return "INVALID_ARGUMENT";
        return McpDomainSupport.errorCode(e, "READ_OR_PREFLIGHT_FAILED");
    }

    private record Snapshot(String session, Map<String, Object> binding, State state, long created) {}
}
