package dev.turboism.plugin.mcp.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpAuthoringSnapshotStore;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.keyform.McpKeyformWriteSchemas;
import dev.turboism.plugin.mcp.domain.mesh.deformer.McpSourcePropertiesDomain;
import dev.turboism.plugin.mcp.domain.mesh.deformer.McpSourcePropertiesSchemas;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.model.Alias;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.cubism.model.Aliases;
import dev.turboism.sdk.cubism.model.AlphaComposition;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ColorComposition;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class McpPartCompositingAndAliasDomainTest {

    @Test
    void sourcePropertiesReadsAndWritesPartBlendModeAndAliasProperties() {
        final MutablePart part = new MutablePart(new PartId("PartA"));
        final MutableAlias alias = new MutableAlias(new AliasId("AliasA"), "Alias A");
        final McpToolCatalog tools = newTools(part, alias);

        // Read Part blendMode
        final Map<String, Object> partRead =
                call(tools, McpSourcePropertiesDomain.READ, Map.of("kind", "part", "objectId", "PartA"));
        assertEquals(true, partRead.get("ok"), partRead.toString());
        final Map<?, ?> partProps = (Map<?, ?>) partRead.get("properties");
        assertEquals("NORMAL", partProps.get("blendMode"));

        // Write Part colorComposition
        final Map<String, Object> partWrite = call(
                tools,
                McpSourcePropertiesDomain.WRITE,
                Map.of(
                        "targets",
                        List.of(Map.of(
                                "kind",
                                "part",
                                "objectId",
                                "PartA",
                                "properties",
                                Map.of("colorComposition", "MULTIPLY")))));
        assertEquals(true, partWrite.get("ok"), partWrite.toString());
        assertEquals(BlendMode.MULTIPLICATIVE, part.blendMode);

        // Read Alias properties
        final Map<String, Object> aliasRead =
                call(tools, McpSourcePropertiesDomain.READ, Map.of("kind", "alias", "objectId", "AliasA"));
        assertEquals(true, aliasRead.get("ok"), aliasRead.toString());
        final Map<?, ?> aliasProps = (Map<?, ?>) aliasRead.get("properties");
        assertEquals("Alias A", aliasProps.get("name"));
        assertEquals("NORMAL", aliasProps.get("blendMode"));
        assertEquals(false, aliasProps.get("circulated"));
        assertEquals("Mesh1", aliasProps.get("referenceObjectId"));
        assertEquals("art_mesh", aliasProps.get("referenceObjectKind"));

        // Write Alias properties including referenceObjectId + referenceObjectKind + colorComposition
        final Map<String, Object> aliasWrite = call(
                tools,
                McpSourcePropertiesDomain.WRITE,
                Map.of(
                        "targets",
                        List.of(Map.of(
                                "kind",
                                "alias",
                                "objectId",
                                "AliasA",
                                "properties",
                                Map.of(
                                        "opacity",
                                        0.5,
                                        "drawOrder",
                                        720,
                                        "colorComposition",
                                        "ADD",
                                        "referenceObjectId",
                                        "PartA",
                                        "referenceObjectKind",
                                        "part")))));
        assertEquals(true, aliasWrite.get("ok"), aliasWrite.toString());
        assertEquals(0.5f, alias.opacity);
        assertEquals(720, alias.drawOrder);
        assertEquals(BlendMode.ADDITIVE, alias.blendMode);
        assertEquals(new ModelObjectReference(ModelObjectKind.PART, "PartA"), alias.reference);

        // Reject labelTextColor on alias
        final Map<String, Object> badAliasColor = call(
                tools,
                McpSourcePropertiesDomain.WRITE,
                Map.of(
                        "targets",
                        List.of(Map.of(
                                "kind",
                                "alias",
                                "objectId",
                                "AliasA",
                                "properties",
                                Map.of("labelTextColor", "#FF0000")))));
        assertEquals(false, badAliasColor.get("ok"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void keyformManageSchemaAndWireFormatIncludePartAndAlias() {
        final Map<String, Object> manageSchema =
                (Map<String, Object>) McpKeyformWriteSchemas.manageDefinition().get("inputSchema");
        final Map<String, Object> props = (Map<String, Object>) manageSchema.get("properties");
        final Map<String, Object> operations = (Map<String, Object>) props.get("operations");
        final Map<String, Object> opItems = (Map<String, Object>) operations.get("items");
        final Map<String, Object> opProps = (Map<String, Object>) opItems.get("properties");
        final Map<String, Object> objectKind = (Map<String, Object>) opProps.get("objectKind");
        final List<String> allowedKinds = (List<String>) objectKind.get("enum");
        assertTrue(allowedKinds.contains("part"));
        assertTrue(allowedKinds.contains("alias"));

        final Map<String, Object> readSchema = (Map<String, Object>)
                McpSourcePropertiesSchemas.readDefinition().get("inputSchema");
        final Map<String, Object> readProps = (Map<String, Object>) readSchema.get("properties");
        final Map<String, Object> readKind = (Map<String, Object>) readProps.get("kind");
        final List<String> readKinds = (List<String>) readKind.get("enum");
        assertTrue(readKinds.contains("part"));
        assertTrue(readKinds.contains("alias"));
        assertFalse(ModelObjectKind.ALIAS.name().isEmpty());
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> call(
            final McpToolCatalog tools, final String toolName, final Map<String, Object> args) {
        return (Map<String, Object>) tools.call(toolName, args).get("structuredContent");
    }

    private static McpToolCatalog newTools(final MutablePart part, final MutableAlias alias) {
        final Parts parts = new Parts() {
            @Override
            public List<Part> all() {
                return List.of(part);
            }

            @Override
            public Part find(final PartId id) {
                if (part.id().equals(id)) return part;
                throw new IllegalArgumentException("Part not found: " + id);
            }
        };
        final Aliases aliases = new Aliases() {
            @Override
            public List<Alias> all() {
                return List.of(alias);
            }

            @Override
            public Alias find(final AliasId id) {
                if (alias.id().equals(id)) return alias;
                throw new IllegalArgumentException("Alias not found: " + id);
            }
        };
        final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(),
                new Class<?>[] {CubismModel.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "parts" -> parts;
                    case "aliases" -> aliases;
                    case "openReadScope" -> (CubismModel.ReadScope) () -> {};
                    case "toString" -> "FakeModel";
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        final long[] revision = {1L};
        final AuthoringTransactionService tx = new AuthoringTransactionService() {
            @Override
            public <T> AuthoringTransactionResult<T> execute(
                    final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                final HistorySnapshot start = new HistorySnapshot(
                        HistorySnapshot.Availability.AVAILABLE, 1, revision[0], 0, List.of(), false, false, "hd", "hm");
                final T value;
                try {
                    value = work.run();
                } catch (final Exception failure) {
                    final AuthoringTransactionReceipt receipt =
                            new AuthoringTransactionReceipt("tx", options.label(), start, start, Optional.empty());
                    return AuthoringTransactionResult.rolledBack(receipt, failure.getMessage());
                }
                revision[0]++;
                final HistorySnapshot end = new HistorySnapshot(
                        HistorySnapshot.Availability.AVAILABLE, 1, revision[0], 0, List.of(), false, false, "hd", "hm");
                final AuthoringTransactionReceipt receipt =
                        new AuthoringTransactionReceipt("tx", options.label(), start, end, Optional.of("entry"));
                return AuthoringTransactionResult.committed(value, receipt);
            }
        };
        final CubismFacade cubism = (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(),
                new Class<?>[] {CubismFacade.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "authoringTransactions" -> tx;
                    case "toString" -> "FakeCubism";
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        final McpExecutionBridge execution =
                new McpExecutionBridge(FakeDirectUiScheduler.immediateWithAssertionLater());
        return new McpSourcePropertiesDomain(
                        cubism,
                        execution,
                        new McpAuthoringSnapshotStore(),
                        () -> new McpStoredAuthoringDomain.Context(
                                model,
                                Map.of(
                                        "modelId",
                                        "model-1",
                                        "documentId",
                                        "doc-1",
                                        "historyGeneration",
                                        1L,
                                        "historyRevision",
                                        revision[0],
                                        "historyDocumentBinding",
                                        "hd",
                                        "historyManagerBinding",
                                        "hm")))
                .tools();
    }

    private static final class MutablePart implements Part {
        private final PartId id;
        BlendMode blendMode = BlendMode.NORMAL;
        float opacity = 1.0f;

        MutablePart(final PartId id) {
            this.id = id;
        }

        @Override
        public PartId id() {
            return id;
        }

        @Override
        public int index() {
            return 0;
        }

        @Override
        public int parentIndex() {
            return -1;
        }

        @Override
        public String name() {
            return id.value();
        }

        @Override
        public void setName(final String name) {}

        @Override
        public float getOpacity() {
            return opacity;
        }

        @Override
        public void setOpacity(final float opacity) {
            this.opacity = opacity;
        }

        @Override
        public BlendMode blendMode() {
            return blendMode;
        }

        @Override
        public void setColorComposition(final ColorComposition composition) {
            this.blendMode = switch (composition) {
                case NORMAL -> BlendMode.NORMAL;
                case ADD -> BlendMode.ADDITIVE;
                case MULTIPLY -> BlendMode.MULTIPLICATIVE;
                default -> BlendMode.ADVANCED;
            };
        }
    }

    private static final class MutableAlias implements Alias {
        private final AliasId id;
        private final String name;
        ModelObjectReference reference = new ModelObjectReference(ModelObjectKind.ART_MESH, "Mesh1");
        BlendMode blendMode = BlendMode.NORMAL;
        float opacity = 1.0f;
        int drawOrder = 500;
        boolean visible = true;
        boolean locked = false;
        boolean useOffscreen = true;

        MutableAlias(final AliasId id, final String name) {
            this.id = id;
            this.name = name;
        }

        @Override
        public AliasId id() {
            return id;
        }

        @Override
        public int index() {
            return 0;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public Optional<String> referenceObjectGuid() {
            return Optional.of("guid-mesh-1");
        }

        @Override
        public Optional<ModelObjectReference> referenceObject() {
            return Optional.ofNullable(reference);
        }

        @Override
        public boolean circulated() {
            return false;
        }

        @Override
        public void setReferenceObject(final ModelObjectReference reference) {
            this.reference = reference;
        }

        @Override
        public boolean visible() {
            return visible;
        }

        @Override
        public void setVisible(final boolean visible) {
            this.visible = visible;
        }

        @Override
        public boolean locked() {
            return locked;
        }

        @Override
        public void setLocked(final boolean locked) {
            this.locked = locked;
        }

        @Override
        public float getOpacity() {
            return opacity;
        }

        @Override
        public void setOpacity(final float opacity) {
            this.opacity = opacity;
        }

        @Override
        public int drawOrder() {
            return drawOrder;
        }

        @Override
        public void setDrawOrder(final int drawOrder) {
            this.drawOrder = drawOrder;
        }

        @Override
        public boolean useOffscreen() {
            return useOffscreen;
        }

        @Override
        public void setUseOffscreen(final boolean useOffscreen) {
            this.useOffscreen = useOffscreen;
        }

        @Override
        public BlendMode blendMode() {
            return blendMode;
        }

        @Override
        public void setColorComposition(final ColorComposition composition) {
            this.blendMode = switch (composition) {
                case NORMAL -> BlendMode.NORMAL;
                case ADD -> BlendMode.ADDITIVE;
                case MULTIPLY -> BlendMode.MULTIPLICATIVE;
                default -> BlendMode.ADVANCED;
            };
        }

        @Override
        public AlphaComposition alphaComposition() {
            return AlphaComposition.OVER;
        }

        @Override
        public Color multiplyColor() {
            return new Color(1.0f, 1.0f, 1.0f, 1.0f);
        }

        @Override
        public Color screenColor() {
            return new Color(0.0f, 0.0f, 0.0f, 0.0f);
        }
    }
}
