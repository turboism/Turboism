package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpDomainSupport.text;
import static dev.turboism.plugin.mcp.McpParameterStructure.*;
import static dev.turboism.plugin.mcp.McpWriteResults.*;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.*;
import dev.turboism.sdk.cubism.transaction.*;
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
    private final CubismFacade cubism;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> context;
    private final LongSupplier clock;
    private final Map<String, Snapshot> snapshots = new LinkedHashMap<>();
    private final Map<String, Plan> plans = new LinkedHashMap<>();
    private final Map<Key, Operation> operations = new HashMap<>();

    McpParameterStructureDomain(
            CubismFacade cubism, McpExecutionBridge execution, Supplier<McpStoredAuthoringDomain.Context> context) {
        this(cubism, execution, context, System::nanoTime);
    }

    McpParameterStructureDomain(
            CubismFacade cubism,
            McpExecutionBridge execution,
            Supplier<McpStoredAuthoringDomain.Context> context,
            LongSupplier clock) {
        this.cubism = Objects.requireNonNull(cubism);
        this.execution = Objects.requireNonNull(execution);
        this.context = Objects.requireNonNull(context);
        this.clock = Objects.requireNonNull(clock);
    }

    McpToolCatalog tools() {
        return McpToolCatalog.of(List.of(McpRegisteredTool.typed(
                McpParameterStructureSchemas.definition(READ),
                McpOperationEffect.READ,
                McpExecutionAffinity.UI_THREAD,
                false,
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

    private void execute(Map<String, Object> edit, Map<String, String> created, Map<String, Object> binding) {
        var current = context.get();
        if (!McpDomainSupport.sameScope(binding, current.binding())) throw new Stale();
        var model = current.model();
        String kind = (String) edit.get("kind");
        switch (kind) {
            case "create_group" -> {
                String id = text(
                        model.parameterGroups()
                                .addGroup((String) edit.get("name"))
                                .id()
                                .value(),
                        4096);
                if (created.containsValue(id)) throw new Stale();
                created.put((String) edit.get("ref"), id);
            }
            case "rename_group" ->
                model.parameterGroups()
                        .find(new ParameterGroupId(target(edit.get("group"), created)))
                        .rename((String) edit.get("name"));
            case "remove_group" ->
                model.parameterGroups().removeGroup(new ParameterGroupId(target(edit.get("group"), created)));
            case "move_parameter" -> {
                try {
                    model.parameterGroups()
                            .moveParameter(
                                    new ParameterId((String) edit.get("parameterId")),
                                    new ParameterGroupId(target(edit.get("targetGroup"), created)),
                                    ((Number) edit.get("insertIndex")).intValue());
                } catch (NoSuchMethodError | AbstractMethodError unavailable) {
                    throw new UnsupportedOperationException(
                            "Indexed parameter move SDK API is unavailable.", unavailable);
                }
            }
            case "combine" ->
                model.parameters()
                        .find(new ParameterId((String) edit.get("parameterId")))
                        .combineWith(new ParameterId((String) edit.get("partnerId")));
            case "uncombine" ->
                model.parameters()
                        .find(new ParameterId((String) edit.get("parameterId")))
                        .uncombine();
            default -> throw new IllegalArgumentException();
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

    /** Releases every snapshot, prepared plan, and retained operation of a closed or expired session. */
    void dropSession(String session) {
        synchronized (snapshots) {
            snapshots.values().removeIf(snapshot -> snapshot.session().equals(session));
        }
        synchronized (plans) {
            plans.values().removeIf(plan -> plan.snapshot().session().equals(session));
        }
        synchronized (operations) {
            operations.keySet().removeIf(key -> key.session().equals(session));
        }
    }

    private void finish(Key key, Map<String, Object> output) {
        synchronized (operations) {
            var old = operations.get(key);
            operations.put(key, new Operation(old.fingerprint, output));
        }
    }

    private static Map<String, String> createdRefs(List<Step> steps) {
        var map = new LinkedHashMap<String, String>();
        for (var s : steps)
            if (s.edit().get("kind").equals("create_group")) {
                String ref = (String) s.edit().get("ref");
                map.put(ref, NEW + ref);
            }
        return map;
    }

    private static Map<String, Object> output(
            String id,
            String outcome,
            String code,
            Map<String, Object> receipt,
            String diagnostic,
            String before,
            String after,
            boolean verified,
            Map<String, String> created,
            String actual,
            boolean restored) {
        var m = new LinkedHashMap<>(out(id, outcome, code, receipt, diagnostic, before, after, verified));
        m.put(
                "createdGroups",
                created.entrySet().stream()
                        .map(e -> Map.of("ref", e.getKey(), "groupId", e.getValue()))
                        .toList());
        m.put("actualAfterHash", actual);
        m.put("rollbackStateVerified", restored);
        return Collections.unmodifiableMap(m);
    }

    private void prune() {
        long now = clock.getAsLong();
        snapshots.values().removeIf(s -> now - s.created >= TTL);
        plans.values().removeIf(p -> now - p.snapshot.created >= TTL);
    }

    private static void trim(Map<String, ?> map) {
        while (map.size() >= 16) map.remove(map.keySet().iterator().next());
    }

    private static void scope(Map<String, Object> args, Map<String, Object> binding) {
        if (!text(args.get("documentId"), 4096).equals(binding.get("documentId"))
                || !text(args.get("modelId"), 4096).equals(binding.get("modelId"))) throw new Stale();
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

    private record Plan(Snapshot snapshot, List<Map<String, Object>> edits, State after) {}

    private record Key(String session, String id) {}

    private record Operation(String fingerprint, Map<String, Object> output) {}

    private static final class Stale extends IllegalStateException {}
}
