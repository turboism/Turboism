package dev.turboism.plugin.mcp.domain.session.parameter;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.sdk.cubism.*;
import dev.turboism.sdk.cubism.history.*;
import dev.turboism.sdk.cubism.id.*;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.cubism.transaction.*;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.function.BiFunction;
import org.junit.jupiter.api.Test;

public final class McpParameterStructureDomainTest {
    @Test
    void discoversActualMixedOrderAndSupportsOptionalDocumentAndModelIds() {
        var f = new Fixture();
        var read = f.call(McpParameterStructureDomain.READ, Map.of());
        assertEquals(true, read.get("ok"), read.toString());
        assertEquals("PARAMETER_GUIDS_GROUP_IDS_AND_HISTORY_BINDING", read.get("identityScope"));
        var root = (Map<?, ?>) ((List<?>) ((Map<?, ?>) read.get("structure")).get("groups")).get(0);
        assertEquals(
                List.of(
                        Map.of("kind", "PARAMETER", "id", "a"),
                        Map.of("kind", "GROUP", "id", "folder"),
                        Map.of("kind", "PARAMETER", "id", "c")),
                root.get("children"));
        assertEquals(0, f.writes);
        assertEquals(0, f.transactions);
        assertEquals(1, f.tools.definitions().size());
        assertTrue(f.tools.registration(McpParameterStructureDomain.READ).exactOutputSchema());
        assertTrue(f.tools.registration(McpParameterStructureDomain.READ).transactionEligible());
    }

    @Test
    void duplicateNativeParameterGuidAndMissingReaderFailClosed() {
        var f = new Fixture();
        f.params.get("b").guid = f.params.get("a").guid;
        assertEquals(false, f.read().get("ok"));
        assertEquals(0, f.writes);
        var g = new Fixture();
        g.missingGuidApi = true;
        assertEquals("UNAVAILABLE", g.read().get("error"));
        assertEquals(0, g.writes);
    }

    public static final class G {
        public String name, parent;
        public List<String> children;

        G(String name, String parent, List<String> children) {
            this.name = name;
            this.parent = parent;
            this.children = children;
        }

        public G copy() {
            return new G(name, parent, new ArrayList<>(children));
        }

        public boolean equals(Object other) {
            return other instanceof G g
                    && Objects.equals(name, g.name)
                    && Objects.equals(parent, g.parent)
                    && children.equals(g.children);
        }

        public int hashCode() {
            return Objects.hash(name, parent, children);
        }
    }

    public static final class P {
        public String name, partner, guid;
        public Boolean flag = false;
        public float max = 1;
        public ParameterType type = ParameterType.NORMAL;

        P(String name) {
            this.name = name;
            this.guid = UUID.randomUUID().toString();
        }

        public P copy() {
            var p = new P(name);
            p.guid = guid;
            p.partner = partner;
            p.flag = flag;
            p.max = max;
            p.type = type;
            return p;
        }

        public boolean equals(Object other) {
            return other instanceof P p
                    && Objects.equals(guid, p.guid)
                    && Objects.equals(name, p.name)
                    && Objects.equals(partner, p.partner)
                    && Objects.equals(flag, p.flag)
                    && max == p.max
                    && type == p.type;
        }

        public int hashCode() {
            return Objects.hash(name, partner, guid, flag, max, type);
        }
    }

    public record Copy(Map<String, G> groups, Map<String, P> params) {}

    public static final class Fixture {
        public final Map<String, G> groups = new LinkedHashMap<>();
        public final Map<String, P> params = new LinkedHashMap<>();
        public long now, revision, generation = 1;
        public int writes, transactions, reads, nextGroup, failAt;
        public String document = "doc", modelId = "model", hd = "hd", hm = "hm";
        public boolean missingMixedApi, missingIndexedApi, missingGuidApi;
        public boolean duplicateGroup,
                duplicateParameter,
                noReads,
                readFailure,
                recoveryFailed,
                loseResult,
                unavailable;
        public Runnable before = () -> {}, afterWrite = () -> {}, afterCommit = () -> {};
        public final CubismModel model = proxy(CubismModel.class, (name, args) -> switch (name) {
            case "parameterGroups" -> proxy(ParameterGroups.class, this::groupsCall);
            case "parameters" -> proxy(Parameters.class, this::paramsCall);
            default -> throw new AssertionError("Unexpected model call " + name);
        });
        public final AuthoringTransactionService service = new AuthoringTransactionService() {
            public <T> AuthoringTransactionResult<T> execute(
                    AuthoringTransactionOptions options, AuthoringTransactionWork<T> work) {
                transactions++;
                if (unavailable) return AuthoringTransactionResult.unavailable("unavailable");
                var original = copy();
                var start = history();
                T value;
                try {
                    before.run();
                    value = work.run();
                } catch (Exception failure) {
                    var receipt =
                            new AuthoringTransactionReceipt("tx", options.label(), start, history(), Optional.empty());
                    if (recoveryFailed) return AuthoringTransactionResult.recoveryFailed(receipt, "injected");
                    restore(original);
                    return AuthoringTransactionResult.rolledBack(receipt, "injected");
                }
                boolean changed = !original.equals(copy());
                if (changed) revision++;
                var receipt = new AuthoringTransactionReceipt(
                        "tx", options.label(), start, history(), changed ? Optional.of("entry") : Optional.empty());
                afterCommit.run();
                if (loseResult) throw new IllegalStateException("lost");
                return changed
                        ? AuthoringTransactionResult.committed(value, receipt)
                        : AuthoringTransactionResult.noChange(value, receipt);
            }
        };
        public final CubismFacade facade = proxy(CubismFacade.class, (name, args) -> {
            if (name.equals("authoringTransactions")) return service;
            throw new AssertionError(name);
        });
        public final McpExecutionBridge execution =
                new McpExecutionBridge(FakeDirectUiScheduler.immediateWithAssertionLater());
        public final McpToolCatalog tools = new McpParameterStructureDomain(
                        execution, () -> new McpStoredAuthoringDomain.Context(model, binding()), () -> now)
                .tools();

        public Fixture() {
            groups.put("root", new G("Root", null, new ArrayList<>(List.of("p:a", "g:folder", "p:c"))));
            groups.put("folder", new G("Folder", "root", new ArrayList<>(List.of("p:b"))));
            for (String id : List.of("a", "b", "c")) params.put(id, new P(id));
        }

        public void readGuard() {
            if (noReads) throw new AssertionError("host read on result/replay");
            reads++;
            if (readFailure) throw new IllegalStateException("read failure");
        }

        public List<String> order() {
            var out = new ArrayList<String>();
            var todo = new ArrayDeque<String>();
            todo.push("root");
            while (!todo.isEmpty()) {
                String id = todo.pop();
                out.add(id);
                var c = groups.get(id).children;
                for (int i = c.size() - 1; i >= 0; i--)
                    if (c.get(i).startsWith("g:")) todo.push(c.get(i).substring(2));
            }
            return out;
        }

        public Object groupsCall(String name, Object[] args) {
            if (name.equals("addGroup")) {
                String id = "native-" + (++nextGroup);
                groups.put(id, new G((String) args[0], "root", new ArrayList<>()));
                groups.get("root").children.add("g:" + id);
                wrote();
                return groupHandle(id);
            }
            if (name.equals("removeGroup")) {
                String id = ((ParameterGroupId) args[0]).value();
                var deleted = new HashSet<String>();
                var pending = new ArrayDeque<String>();
                pending.add(id);
                while (!pending.isEmpty()) {
                    String g = pending.pop();
                    deleted.add(g);
                    for (String c : groups.get(g).children)
                        if (c.startsWith("g:")) pending.add(c.substring(2));
                        else params.remove(c.substring(2));
                }
                groups.get(groups.get(id).parent).children.remove("g:" + id);
                deleted.forEach(groups::remove);
                wrote();
                return null;
            }
            if (name.equals("moveParameter")) {
                if (missingIndexedApi) throw new NoSuchMethodError("moveParameter");
                String id = ((ParameterId) args[0]).value();
                for (var g : groups.values()) g.children.remove("p:" + id);
                groups.get(((ParameterGroupId) args[1]).value()).children.add((int) args[2], "p:" + id);
                wrote();
                return null;
            }
            readGuard();
            return switch (name) {
                case "all" -> {
                    var list = new ArrayList<>(
                            order().stream().map(this::groupHandle).toList());
                    if (duplicateGroup) list.add(groupHandle("folder"));
                    yield list;
                }
                case "root" -> groupHandle("root");
                case "find" -> groupHandle(((ParameterGroupId) args[0]).value());
                default -> throw new AssertionError(name);
            };
        }

        public ParameterGroup groupHandle(String id) {
            if (!groups.containsKey(id)) throw new NoSuchElementException();
            return proxy(ParameterGroup.class, (name, args) -> {
                if (name.equals("rename")) {
                    groups.get(id).name = (String) args[0];
                    wrote();
                    return null;
                }
                if (name.equals("orderedChildren") && missingMixedApi) throw new NoSuchMethodError("orderedChildren");
                readGuard();
                var g = groups.get(id);
                return switch (name) {
                    case "id" -> new ParameterGroupId(id);
                    case "name" -> Optional.ofNullable(g.name);
                    case "parentId" -> Optional.ofNullable(g.parent).map(ParameterGroupId::new);
                    case "orderedChildren" ->
                        g.children.stream()
                                .map(v -> v.startsWith("g:")
                                        ? ParameterGroupChild.group(new ParameterGroupId(v.substring(2)))
                                        : ParameterGroupChild.parameter(new ParameterId(v.substring(2))))
                                .toList();
                    case "childGroupIds" ->
                        g.children.stream()
                                .filter(v -> v.startsWith("g:"))
                                .map(v -> new ParameterGroupId(v.substring(2)))
                                .toList();
                    case "parameterIds" ->
                        g.children.stream()
                                .filter(v -> v.startsWith("p:"))
                                .map(v -> new ParameterId(v.substring(2)))
                                .toList();
                    default -> throw new AssertionError(name);
                };
            });
        }

        public Object paramsCall(String name, Object[] args) {
            readGuard();
            return switch (name) {
                case "all" -> {
                    var list = new ArrayList<>(
                            params.keySet().stream().map(this::paramHandle).toList());
                    if (duplicateParameter) list.add(paramHandle("a"));
                    yield list;
                }
                case "find" -> paramHandle(((ParameterId) args[0]).value());
                default -> throw new AssertionError(name);
            };
        }

        public Parameter paramHandle(String id) {
            return proxy(Parameter.class, (name, args) -> {
                var p = params.get(id);
                if (p == null) throw new NoSuchElementException();
                if (name.equals("combineWith")) {
                    String other = ((ParameterId) args[0]).value();
                    var group = groups.values().stream()
                            .filter(g -> g.children.contains("p:" + id))
                            .findFirst()
                            .orElseThrow();
                    group.children.remove("p:" + other);
                    group.children.add(group.children.indexOf("p:" + id) + 1, "p:" + other);
                    p.flag = true;
                    p.partner = other;
                    params.get(other).flag = false;
                    params.get(other).partner = id;
                    wrote();
                    return null;
                }
                if (name.equals("uncombine")) {
                    var other = params.get(p.partner);
                    if (other != null) {
                        other.flag = false;
                        other.partner = null;
                    }
                    p.flag = false;
                    p.partner = null;
                    wrote();
                    return null;
                }
                readGuard();
                return switch (name) {
                    case "id" -> new ParameterId(id);
                    case "index" -> new ArrayList<>(params.keySet()).indexOf(id);
                    case "guid" -> {
                        if (missingGuidApi) throw new NoSuchMethodError("guid");
                        yield p.guid;
                    }
                    case "name" -> Optional.of(p.name);
                    case "type" -> p.type;
                    case "repeat" -> Optional.of(false);
                    case "combined" -> Optional.ofNullable(p.flag);
                    case "combinedWith" -> Optional.ofNullable(p.partner).map(ParameterId::new);
                    case "getValue", "getMinimumValue", "getDefaultValue" -> 0f;
                    case "getMaximumValue" -> p.max;
                    default -> throw new AssertionError("Unexpected parameter call " + name);
                };
            });
        }

        public void wrote() {
            writes++;
            afterWrite.run();
            if (failAt == writes) throw new IllegalStateException("injected after write");
        }

        public Copy copy() {
            var gs = new LinkedHashMap<String, G>();
            groups.forEach((k, g) -> gs.put(k, g.copy()));
            var ps = new LinkedHashMap<String, P>();
            params.forEach((k, p) -> ps.put(k, p.copy()));
            return new Copy(gs, ps);
        }

        public void restore(Copy value) {
            groups.clear();
            value.groups.forEach((k, g) -> groups.put(k, g.copy()));
            params.clear();
            value.params.forEach((k, p) -> params.put(k, p.copy()));
        }

        public Map<String, Object> binding() {
            readGuard();
            return Map.of(
                    "documentId",
                    document,
                    "modelId",
                    modelId,
                    "historyGeneration",
                    generation,
                    "historyRevision",
                    revision,
                    "historyDocumentBinding",
                    hd,
                    "historyManagerBinding",
                    hm);
        }

        public HistorySnapshot history() {
            return new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE, generation, revision, 0, List.of(), false, false, hd, hm);
        }

        public Map<String, Object> read() {
            return call(McpParameterStructureDomain.READ, Map.of("documentId", "doc", "modelId", "model"));
        }

        @SuppressWarnings("unchecked")
        public Map<String, Object> call(String name, Map<String, Object> args) {
            return (Map<String, Object>) tools.call(name, args).get("structuredContent");
        }
    }

    @SuppressWarnings("unchecked")
    public static <T> T proxy(Class<T> type, BiFunction<String, Object[], Object> calls) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (p, m, a) -> {
            if (m.getDeclaringClass() == Object.class)
                return switch (m.getName()) {
                    case "equals" -> p == a[0];
                    case "hashCode" -> System.identityHashCode(p);
                    default -> type.getSimpleName();
                };
            return calls.apply(m.getName(), a == null ? new Object[0] : a);
        });
    }
}
