package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpDomainSupport.text;
import static dev.turboism.plugin.mcp.McpParameterStructure.*;
import static dev.turboism.plugin.mcp.McpWriteResults.*;

import java.util.*;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Session-bound parameter organization plans; owns a native authoring transaction. */
final class McpParameterStructureDomain {
    static final String READ = "turboism.parameters.structure.read",
            PLAN = "turboism.parameters.structure.plan",
            APPLY = "turboism.parameters.structure.apply",
            RESULT = "turboism.parameters.structure.result";
    static final long TTL = java.time.Duration.ofMinutes(5).toNanos();
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> context;
    private final LongSupplier clock;
    private final Map<String, Snapshot> snapshots = new LinkedHashMap<>();

    McpParameterStructureDomain(McpExecutionBridge execution, Supplier<McpStoredAuthoringDomain.Context> context) {
        this(execution, context, System::nanoTime);
    }

    McpParameterStructureDomain(
            McpExecutionBridge execution, Supplier<McpStoredAuthoringDomain.Context> context, LongSupplier clock) {
        this.execution = Objects.requireNonNull(execution);
        this.context = Objects.requireNonNull(context);
        this.clock = Objects.requireNonNull(clock);
    }

    McpToolCatalog tools() {
        return McpToolCatalog.of(List.of(McpRegisteredTool.typed(
                McpParameterStructureSchemas.definition(READ),
                McpOperationEffect.READ,
                McpExecutionAffinity.UI_THREAD,
                true,
                execution,
                this::read)));
    }

    private Map<String, Object> read(Map<String, Object> args) {
        try {
            var current = context.get();
            if (args.containsKey("documentId")
                    && !text(args.get("documentId"), 4096)
                            .equals(current.binding().get("documentId"))) {
                throw new Stale();
            }
            if (args.containsKey("modelId")
                    && !text(args.get("modelId"), 4096).equals(current.binding().get("modelId"))) {
                throw new Stale();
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
            throw new Stale();
        var actual = capture(current.model());
        var aliases = new HashMap<String, String>();
        created.forEach((ref, id) -> aliases.put(id, NEW + ref));
        if (!actual.normalize(aliases).equals(expected)
                || !current.binding().equals(context.get().binding())) throw new Stale();
        return actual;
    }

    /** Releases every snapshot of a closed or expired session. */
    void dropSession(String session) {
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
        if (e instanceof Stale || e instanceof McpStoredAuthoringDomain.Stale) return "STALE_STATE";
        if (e instanceof McpStoredAuthoringDomain.NoModel) return "NO_ACTIVE_MODEL";
        if (e instanceof Ambiguous) return "AMBIGUOUS_DISPLAY_ID";
        if (e instanceof InvalidState) return "INVALID_STRUCTURE";
        if (e instanceof Budget) return "BUDGET_EXCEEDED";
        if (e instanceof NoSuchElementException) return "NOT_FOUND";
        if (e instanceof UnsupportedOperationException) return "UNAVAILABLE";
        if (e instanceof SecurityException || e instanceof dev.turboism.sdk.permission.CubismPermissionException)
            return "PERMISSION_DENIED";
        if (e instanceof IllegalArgumentException || e instanceof NullPointerException) return "INVALID_ARGUMENT";
        return "READ_OR_PREFLIGHT_FAILED";
    }

    private record Snapshot(String session, Map<String, Object> binding, State state, long created) {}

    private static final class Stale extends IllegalStateException {}
}
