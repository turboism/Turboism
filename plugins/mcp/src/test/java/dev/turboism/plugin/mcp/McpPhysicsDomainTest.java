package dev.turboism.plugin.mcp;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.*;
import org.junit.jupiter.api.Test;

final class McpPhysicsDomainTest {

    @Test
    void readsUpsertsDeletesAndReplacesPhysicsGroups() {
        var state = new ArrayList<PhysicsSettings.GroupSpec>(List.of(new PhysicsSettings.GroupSpec(
                "PhysicsSetting1",
                "HairFront",
                true,
                -10,
                0,
                10,
                -10,
                0,
                10,
                List.of(new PhysicsSettings.InputBinding(new ParameterId("ParamAngleX"), "X", 60, false, 1, 0, 0)),
                List.of(new PhysicsSettings.OutputBinding(
                        new ParameterId("ParamHairFront"), 1, "Angle", 100, false, 12, 0, 0)),
                List.of(
                        new PhysicsSettings.PendulumVertex(0, 0, 1, 1, 1, 0),
                        new PhysicsSettings.PendulumVertex(0, 10, 0.9F, 0.9F, 1, 10)))));

        final PhysicsSettings physicsView = new PhysicsSettings() {
            @Override
            public float gravityX() {
                return 0F;
            }

            @Override
            public float gravityY() {
                return -1F;
            }

            @Override
            public float windX() {
                return 0F;
            }

            @Override
            public float windY() {
                return 0F;
            }

            @Override
            public Integer settingFps() {
                return 60;
            }

            @Override
            public List<PhysicsSettingsSource> sources() {
                return state.stream()
                        .map(g -> (PhysicsSettingsSource) new PhysicsSettingsSource() {
                            @Override
                            public String id() {
                                return g.id();
                            }

                            @Override
                            public String name() {
                                return g.name();
                            }

                            @Override
                            public boolean enabled() {
                                return g.enabled();
                            }

                            @Override
                            public float totalAngle() {
                                return 0F;
                            }

                            @Override
                            public int inputCount() {
                                return g.inputs().size();
                            }

                            @Override
                            public int outputCount() {
                                return g.outputs().size();
                            }

                            @Override
                            public int vertexCount() {
                                return g.vertices().size();
                            }

                            @Override
                            public List<PhysicsSettings.InputBinding> inputs() {
                                return g.inputs();
                            }

                            @Override
                            public List<PhysicsSettings.OutputBinding> outputs() {
                                return g.outputs();
                            }

                            @Override
                            public List<PhysicsSettings.PendulumVertex> vertices() {
                                return g.vertices();
                            }
                        })
                        .toList();
            }
        };

        final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(),
                new Class<?>[] {CubismModel.class},
                (p, m, a) -> switch (m.getName()) {
                    case "physicsSettings" -> physicsView;
                    case "replacePhysicsSettings" -> {
                        var spec = (PhysicsSettings.DocumentSpec) a[0];
                        state.clear();
                        state.addAll(spec.groups());
                        yield null;
                    }
                    default -> throw new UnsupportedOperationException(m.getName());
                });

        var domain = new McpPhysicsDomain(
                new McpExecutionBridge(FakeDirectUiScheduler.immediateWithUnsupportedLater()),
                () -> new McpStoredAuthoringDomain.Context(
                        model,
                        Map.of(
                                "documentId",
                                "doc",
                                "modelId",
                                "m",
                                "historyGeneration",
                                1L,
                                "historyRevision",
                                0L,
                                "historyDocumentBinding",
                                "hd",
                                "historyManagerBinding",
                                "hm")));
        var tools = domain.tools();

        @SuppressWarnings("unchecked")
        var read = (Map<String, Object>)
                tools.call(McpPhysicsDomain.READ, Map.of()).get("structuredContent");
        assertEquals(true, read.get("ok"), read.toString());
        assertEquals(1, read.get("groupCount"));

        // Upsert adds a second group while keeping the first.
        @SuppressWarnings("unchecked")
        var upserted = (Map<String, Object>) tools.call(
                        McpPhysicsDomain.APPLY,
                        Map.of(
                                "mode",
                                "upsert",
                                "groups",
                                List.of(Map.of(
                                        "id",
                                        "PhysicsSetting2",
                                        "name",
                                        "Skirt",
                                        "inputs",
                                        List.of(Map.of("parameterId", "ParamBodyAngleX", "type", "X", "weight", 80)),
                                        "outputs",
                                        List.of(Map.of(
                                                "parameterId",
                                                "ParamSkirt",
                                                "vertexIndex",
                                                1,
                                                "type",
                                                "ANGLE",
                                                "angleScale",
                                                15,
                                                "weight",
                                                100)),
                                        "vertices",
                                        List.of(
                                                Map.of(
                                                        "x",
                                                        0,
                                                        "y",
                                                        0,
                                                        "acceleration",
                                                        1,
                                                        "mobility",
                                                        0.9,
                                                        "delay",
                                                        1,
                                                        "radius",
                                                        0),
                                                Map.of(
                                                        "x",
                                                        0,
                                                        "y",
                                                        12,
                                                        "acceleration",
                                                        0.8,
                                                        "mobility",
                                                        0.8,
                                                        "delay",
                                                        1,
                                                        "radius",
                                                        12))))))
                .get("structuredContent");
        assertEquals(true, upserted.get("ok"), upserted.toString());
        assertEquals(2, upserted.get("groupCount"));

        // Delete removes by groupIds.
        @SuppressWarnings("unchecked")
        var deleted = (Map<String, Object>)
                tools.call(McpPhysicsDomain.APPLY, Map.of("mode", "delete", "groupIds", List.of("PhysicsSetting1")))
                        .get("structuredContent");
        assertEquals(true, deleted.get("ok"), deleted.toString());
        assertEquals(1, deleted.get("groupCount"));
        assertEquals("PhysicsSetting2", state.get(0).id());
    }
}
