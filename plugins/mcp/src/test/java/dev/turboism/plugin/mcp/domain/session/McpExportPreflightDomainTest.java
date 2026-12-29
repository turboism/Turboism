package dev.turboism.plugin.mcp.domain.session;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.SelectionSnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterGroupId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import dev.turboism.sdk.cubism.model.*;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class McpExportPreflightDomainTest {

    @Test
    void preflightToolIsReadOnlyRequiresNoGrantAndReturnsReadyForCleanModel() {
        final McpExportPreflightDomain domain = new McpExportPreflightDomain(fakeCubism(true, false), directBridge());
        final McpToolCatalog catalog = domain.tools();
        final McpRegisteredTool tool = catalog.registrations().get(0);

        assertEquals(McpExportPreflightDomain.PREFLIGHT, tool.name());
        assertEquals(McpOperationEffect.READ, tool.effect());
        assertEquals(McpExecutionAffinity.UI_THREAD, tool.affinity());
        assertTrue(tool.transactionEligible());

        final Map<String, Object> result = invoke(catalog, Map.of());
        assertEquals(Boolean.TRUE, result.get("ok"), result.toString());
        assertEquals("ready", result.get("decision"));
        assertEquals("V5_03_00", result.get("targetFormat"));
        assertEquals(0, ((Number) result.get("errorCount")).intValue());
        assertEquals(Boolean.FALSE, result.get("truncated"));
        assertEquals(List.of(), result.get("fidelityLosses"));
        final Map<?, ?> fidelitySummary = (Map<?, ?>) result.get("fidelitySummary");
        assertEquals(Boolean.TRUE, fidelitySummary.get("lossless"));
        assertEquals(0, ((Number) fidelitySummary.get("totalLossCount")).intValue());
        final List<?> stages = (List<?>) result.get("stages");
        assertEquals(10, stages.size());
    }

    @Test
    void preflightToolProjectsFidelityLossesSummaryAndRespectsMaxFindings() {
        final McpExportPreflightDomain domain =
                new McpExportPreflightDomain(fakeCubismWithAdvancedFeatures(), directBridge());
        final McpToolCatalog catalog = domain.tools();

        final Map<String, Object> v53 =
                invoke(catalog, Map.of("targetFormat", "V5_03_00", "stages", List.of("moc3")));
        assertEquals(Boolean.TRUE, v53.get("ok"), v53.toString());
        assertEquals(List.of(), v53.get("fidelityLosses"));
        final Map<?, ?> v53Summary = (Map<?, ?>) v53.get("fidelitySummary");
        assertEquals(Boolean.TRUE, v53Summary.get("lossless"));
        assertEquals(0, ((Number) v53Summary.get("totalLossCount")).intValue());

        final Map<String, Object> v42 =
                invoke(catalog, Map.of("targetFormat", "V4_02_00", "stages", List.of("moc3")));
        assertEquals(Boolean.TRUE, v42.get("ok"), v42.toString());
        final List<?> losses = (List<?>) v42.get("fidelityLosses");
        assertEquals(2, losses.size(), losses.toString());
        final Map<?, ?> v42Summary = (Map<?, ?>) v42.get("fidelitySummary");
        assertEquals(Boolean.FALSE, v42Summary.get("lossless"));
        assertEquals(2, ((Number) v42Summary.get("totalLossCount")).intValue());
        assertEquals(0, ((Number) v42Summary.get("bakedCount")).intValue());
        assertEquals(1, ((Number) v42Summary.get("approximatedCount")).intValue());
        assertEquals(1, ((Number) v42Summary.get("droppedCount")).intValue());
        assertEquals(Boolean.FALSE, v42Summary.get("truncated"));

        final Map<String, Object> truncated =
                invoke(catalog, Map.of("targetFormat", "V4_02_00", "stages", List.of("moc3"), "maxFindings", 1));
        assertEquals(1, ((List<?>) truncated.get("fidelityLosses")).size());
        final Map<?, ?> truncSummary = (Map<?, ?>) truncated.get("fidelitySummary");
        assertEquals(Boolean.TRUE, truncSummary.get("truncated"));
        assertEquals(2, ((Number) truncSummary.get("totalLossCount")).intValue());
        assertEquals(losses.get(0), ((List<?>) truncated.get("fidelityLosses")).get(0));
    }

    @Test
    void preflightToolReportsBlockedIssuesRespectsStageFilterAndMaxFindings() {
        final McpExportPreflightDomain domain = new McpExportPreflightDomain(fakeCubism(true, true), directBridge());
        final McpToolCatalog catalog = domain.tools();

        final Map<String, Object> result =
                invoke(catalog, Map.of("stages", List.of("moc3", "textures"), "maxFindings", 1));
        assertEquals(Boolean.TRUE, result.get("ok"), result.toString());
        assertEquals("blocked", result.get("decision"));
        assertTrue(((Number) result.get("errorCount")).intValue() >= 2);
        assertEquals(1, ((List<?>) result.get("issues")).size());
        assertEquals(Boolean.TRUE, result.get("truncated"));
    }

    @Test
    void preflightToolReturnsNoActiveModelErrorWhenNoModelIsOpen() {
        final McpExportPreflightDomain domain = new McpExportPreflightDomain(fakeCubism(false, false), directBridge());
        final McpToolCatalog catalog = domain.tools();

        final Map<String, Object> result = invoke(catalog, Map.of());
        assertEquals(Boolean.FALSE, result.get("ok"));
        assertEquals("NO_ACTIVE_MODEL", result.get("error"));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> invoke(final McpToolCatalog catalog, final Map<String, Object> args) {
        final Map<String, Object> raw = catalog.call(McpExportPreflightDomain.PREFLIGHT, args);
        final Object structured = raw.get("structuredContent");
        assertInstanceOf(Map.class, structured, "Expected structuredContent in MCP envelope: " + raw);
        return (Map<String, Object>) structured;
    }

    private static McpExecutionBridge directBridge() {
        final dev.turboism.sdk.ui.UiScheduler ui =
                proxy(dev.turboism.sdk.ui.UiScheduler.class, (m, a) -> switch (m.getName()) {
                    case "isUiThread" -> true;
                    case "runOnUiThread", "runUiTeardown" -> {
                        ((Runnable) a[0]).run();
                        yield (dev.turboism.sdk.plugin.Registration) () -> {};
                    }
                    default -> throw new UnsupportedOperationException(m.getName());
                });
        return new McpExecutionBridge(ui);
    }

    private static CubismFacade fakeCubism(final boolean hasModel, final boolean injectErrors) {
        final CubismModel model = hasModel ? fakeModel(injectErrors) : null;
        final CubismModelAccess access = new CubismModelAccess() {
            @Override
            public CubismModel active() {
                if (model == null) {
                    throw new IllegalStateException("no active model");
                }
                return model;
            }
        };
        return new CubismFacade() {
            @Override
            public CubismRuntimeSnapshot runtime() {
                return new CubismRuntimeSnapshot(
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        new SelectionSnapshot(List.of(), Optional.empty(), Optional.empty(), Optional.empty()),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of());
            }

            @Override
            public Optional<ProjectSnapshot> activeProject() {
                return Optional.empty();
            }

            @Override
            public Optional<DocumentSnapshot> activeDocument() {
                return Optional.empty();
            }

            @Override
            public Optional<ModelSnapshot> activeModel() {
                return Optional.empty();
            }

            @Override
            public boolean isHostPresent() {
                return hasModel;
            }

            @Override
            public CubismModelAccess model() {
                return access;
            }
        };
    }

    private static CubismFacade fakeCubismWithAdvancedFeatures() {
        final List<Parameter> params = List.of(proxy(Parameter.class, (m, a) -> switch (m.getName()) {
            case "id" -> new ParameterId("ParamBlendSmile");
            case "name" -> Optional.of("Blend Smile");
            case "getMinimumValue" -> 0.0f;
            case "getMaximumValue" -> 1.0f;
            case "getDefaultValue" -> 0.0f;
            case "type" -> ParameterType.BLEND_SHAPE;
            case "repeat" -> Optional.of(false);
            default -> throw new UnsupportedOperationException(m.getName());
        }));
        final List<Drawable> drawables = List.of(proxy(Drawable.class, (m, a) -> switch (m.getName()) {
            case "id" -> new ArtMeshId("ArtMeshAdv");
            case "name" -> "Advanced Mesh";
            case "blendMode" -> BlendMode.ADVANCED;
            case "multiplyColor" -> new Color(1.0f, 1.0f, 1.0f, 1.0f);
            case "screenColor" -> new Color(0.0f, 0.0f, 0.0f, 1.0f);
            case "invertedMask" -> false;
            case "maskIds" -> List.of();
            case "parameterIds" -> List.of(new ParameterId("ParamBlendSmile"));
            case "userData" -> "";
            case "parentDeformerId" -> Optional.<DeformerId>empty();
            default -> throw new UnsupportedOperationException(m.getName());
        }));
        final Parameters paramsProxy = proxy(Parameters.class, (m, a) -> params);
        final Drawables drawablesProxy = proxy(Drawables.class, (m, a) -> drawables);
        final Deformers deformersProxy = proxy(Deformers.class, (m, a) -> List.of());
        final Parts partsProxy = proxy(Parts.class, (m, a) -> List.of());
        final Glues gluesProxy = proxy(Glues.class, (m, a) -> List.of());
        final Aliases aliasesProxy = proxy(Aliases.class, (m, a) -> List.of());
        final ArtPaths artPathsProxy = proxy(ArtPaths.class, (m, a) -> List.of());
        final ParameterGroups groupsProxy = proxy(ParameterGroups.class, (m, a) -> List.of());
        final ModelTextures texturesProxy = proxy(ModelTextures.class, (m, a) -> switch (m.getName()) {
            case "textureAtlases" -> List.of();
            case "modelImages" -> List.of();
            default -> throw new UnsupportedOperationException(m.getName());
        });
        final CubismModel model = proxy(CubismModel.class, (m, a) -> switch (m.getName()) {
            case "id" -> new ModelId("model-adv");
            case "name" -> "AdvancedModel";
            case "parameters" -> paramsProxy;
            case "drawables" -> drawablesProxy;
            case "deformers" -> deformersProxy;
            case "parts" -> partsProxy;
            case "glues" -> gluesProxy;
            case "aliases" -> aliasesProxy;
            case "artPaths" -> artPathsProxy;
            case "parameterGroups" -> groupsProxy;
            case "textures" -> texturesProxy;
            case "targetVersion" -> Optional.of(ModelTargetVersion.CUBISM_5_3);
            case "animationDocuments" -> List.of();
            case "openReadScope" -> (CubismModel.ReadScope) () -> {};
            default -> throw new UnsupportedOperationException(m.getName());
        });
        final CubismModelAccess access = () -> model;
        return new CubismFacade() {
            @Override
            public CubismRuntimeSnapshot runtime() {
                return new CubismRuntimeSnapshot(
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        new SelectionSnapshot(List.of(), Optional.empty(), Optional.empty(), Optional.empty()),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of());
            }

            @Override
            public Optional<ProjectSnapshot> activeProject() {
                return Optional.empty();
            }

            @Override
            public Optional<DocumentSnapshot> activeDocument() {
                return Optional.empty();
            }

            @Override
            public Optional<ModelSnapshot> activeModel() {
                return Optional.empty();
            }

            @Override
            public boolean isHostPresent() {
                return true;
            }

            @Override
            public CubismModelAccess model() {
                return access;
            }
        };
    }

    private static CubismModel fakeModel(final boolean injectErrors) {
        final List<Parameter> params = List.of(proxy(Parameter.class, (m, a) -> switch (m.getName()) {
            case "id" -> new ParameterId("ParamAngleX");
            case "name" -> "Angle X";
            case "minValue" -> -30.0f;
            case "maxValue" -> 30.0f;
            case "defaultValue" -> 0.0f;
            default -> throw new UnsupportedOperationException(m.getName());
        }));
        final List<Drawable> drawables = new ArrayList<>();
        drawables.add(proxy(Drawable.class, (m, a) -> switch (m.getName()) {
            case "id" -> new ArtMeshId("ArtMesh0");
            case "name" -> "Body";
            case "maskIds" -> List.of();
            case "parameterIds" ->
                injectErrors ? List.of(new ParameterId("MissingParam")) : List.of(new ParameterId("ParamAngleX"));
            case "userData" -> "";
            case "parentDeformerId" -> Optional.<DeformerId>empty();
            default -> throw new UnsupportedOperationException(m.getName());
        }));
        final List<AtlasTexture> atlases = injectErrors
                ? List.of()
                : List.of(proxy(AtlasTexture.class, (m, a) -> switch (m.getName()) {
                    case "id" -> new TextureAtlasId("Atlas_0");
                    case "index" -> 0;
                    case "name" -> "Atlas0";
                    case "width" -> 2048;
                    case "height" -> 2048;
                    case "modelImageCount" -> 1;
                    default -> throw new UnsupportedOperationException(m.getName());
                }));

        final Parameters paramsProxy = proxy(Parameters.class, (m, a) -> List.copyOf(params));
        final Drawables drawablesProxy = proxy(Drawables.class, (m, a) -> List.copyOf(drawables));
        final Deformers deformersProxy = proxy(Deformers.class, (m, a) -> List.of());
        final Parts partsProxy = proxy(Parts.class, (m, a) -> List.of());
        final Glues gluesProxy = proxy(Glues.class, (m, a) -> List.of());
        final Aliases aliasesProxy = proxy(Aliases.class, (m, a) -> List.of());
        final ParameterGroups groupsProxy = proxy(
                ParameterGroups.class,
                (m, a) -> List.of(proxy(ParameterGroup.class, (gm, ga) -> switch (gm.getName()) {
                    case "id" -> new ParameterGroupId("Group0");
                    case "name" -> "Head";
                    case "parameterIds" -> List.of(new ParameterId("ParamAngleX"));
                    default -> throw new UnsupportedOperationException(gm.getName());
                })));
        final ModelTextures texturesProxy = proxy(ModelTextures.class, (m, a) -> switch (m.getName()) {
            case "textureAtlases" -> atlases;
            case "modelImages" -> List.of();
            default -> throw new UnsupportedOperationException(m.getName());
        });
        final EffectParameterGroups effectGroups = new EffectParameterGroups() {
            @Override
            public List<ParameterId> eyeBlinkParameterIds() {
                return List.of(new ParameterId("ParamAngleX"));
            }

            @Override
            public List<ParameterId> lipSyncParameterIds() {
                return List.of();
            }
        };

        return proxy(CubismModel.class, (m, a) -> switch (m.getName()) {
            case "id" -> new ModelId("model-mcp");
            case "name" -> "McpModel";
            case "parameters" -> paramsProxy;
            case "drawables" -> drawablesProxy;
            case "deformers" -> deformersProxy;
            case "parts" -> partsProxy;
            case "glues" -> gluesProxy;
            case "aliases" -> aliasesProxy;
            case "parameterGroups" -> groupsProxy;
            case "textures" -> texturesProxy;
            case "effectParameterGroups" -> effectGroups;
            case "physicsSettings" -> null;
            case "targetVersion" -> ModelTargetVersion.CUBISM_5_3;
            case "animationDocuments" -> List.of();
            case "openReadScope" -> (CubismModel.ReadScope) () -> {};
            default -> throw new UnsupportedOperationException(m.getName());
        });
    }

    @FunctionalInterface
    private interface MethodHandler {
        Object invoke(java.lang.reflect.Method method, Object[] args);
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(final Class<T> iface, final MethodHandler handler) {
        return (T) Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[] {iface}, (p, m, a) -> {
            if (m.getDeclaringClass() == Object.class) {
                return switch (m.getName()) {
                    case "toString" -> iface.getSimpleName() + "@proxy";
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> throw new UnsupportedOperationException(m.getName());
                };
            }
            final Object result = handler.invoke(m, a);
            if (m.getReturnType() == Optional.class && !(result instanceof Optional<?>)) {
                return Optional.ofNullable(result);
            }
            return result;
        });
    }
}
