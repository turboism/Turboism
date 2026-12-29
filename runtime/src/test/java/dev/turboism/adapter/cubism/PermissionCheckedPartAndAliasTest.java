package dev.turboism.adapter.cubism;

import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.FIXED_CLOCK;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.emptySource;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.readPermission;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.writePermission;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLayoutCoordinator;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.id.ParameterBindingPointId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Alias;
import dev.turboism.sdk.cubism.model.AliasAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.cubism.model.AliasKeyform;
import dev.turboism.sdk.cubism.model.AliasKeyformValues;
import dev.turboism.sdk.cubism.model.Aliases;
import dev.turboism.sdk.cubism.model.AlphaComposition;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ColorComposition;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.ParameterBindingFamily;
import dev.turboism.sdk.cubism.model.ParameterBindingPoint;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.ParameterBindingTargetType;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.PartKeyform;
import dev.turboism.sdk.cubism.model.PartKeyformValues;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PluginPermission;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class PermissionCheckedPartAndAliasTest {

    private static final Color WHITE = new Color(1.0f, 1.0f, 1.0f, 1.0f);
    private static final Color CLEAR = new Color(0.0f, 0.0f, 0.0f, 0.0f);

    @Test
    void permissionCheckedPartEnforcesWritePermissionOn53Writes() {
        final StubPart raw = new StubPart(new PartId("PartA"));
        final StubParts rawParts = new StubParts(List.of(raw));
        final StubAliases rawAliases = new StubAliases(List.of());

        final CubismModel readOnlyModel = facade(rawParts, rawAliases, List.of(readPermission(true)))
                .model()
                .active();
        final Part readOnlyPart = readOnlyModel.parts().find(new PartId("PartA"));

        assertEquals(BlendMode.NORMAL, readOnlyPart.blendMode());
        assertEquals(ColorComposition.UNKNOWN, readOnlyPart.colorComposition());
        assertEquals(1, readOnlyPart.getParameterBindings().size());
        assertEquals(
                ParameterBindingTargetType.PART,
                readOnlyPart.getParameterBindings().get(0).target().type());
        assertEquals("PartA", readOnlyPart.authoringSnapshot().partId().value());
        assertEquals(
                OrdinaryKeyformWriteSupport.Check.PRESENT,
                readOnlyPart.ordinaryKeyformWriteSupport().writerSelectors());

        assertThrows(CubismPermissionException.class, () -> readOnlyPart.setColorComposition(ColorComposition.ADD));
        final PartKeyform roKf = readOnlyPart.ordinaryKeyform(List.of());
        assertThrows(CubismPermissionException.class, () -> roKf.setOpacity(0.5f));
        assertThrows(CubismPermissionException.class, () -> roKf.setDrawOrder(700));
        assertThrows(CubismPermissionException.class, () -> roKf.setMultiplyColor(new Color(0.5f, 0.5f, 0.5f, 1f)));
        assertThrows(CubismPermissionException.class, () -> roKf.setScreenColor(new Color(0.2f, 0.2f, 0.2f, 1f)));
        assertThrows(
                CubismPermissionException.class,
                () -> readOnlyPart.setOrdinaryKeyformValues(
                        readOnlyPart.authoringSnapshot(),
                        List.of(new PartKeyformValues(
                                List.of(),
                                "form-0",
                                Optional.of(0.7f),
                                Optional.of(600),
                                Optional.empty(),
                                Optional.empty()))));

        final CubismModel rwModel = facade(rawParts, rawAliases, List.of(readPermission(true), writePermission(true)))
                .model()
                .active();
        final Part rwPart = rwModel.parts().find(new PartId("PartA"));
        rwPart.setColorComposition(ColorComposition.ADD);
        assertEquals(BlendMode.ADDITIVE, rwPart.blendMode());
        assertThrows(IllegalArgumentException.class, () -> rwPart.setColorComposition(ColorComposition.UNKNOWN));
        final PartKeyform rwKf = rwPart.ordinaryKeyform(List.of());
        rwKf.setOpacity(0.5f);
        rwKf.setDrawOrder(700);
        rwKf.setMultiplyColor(new Color(0.5f, 0.5f, 0.5f, 1f));
        rwKf.setScreenColor(new Color(0.2f, 0.2f, 0.2f, 1f));
        assertEquals(0.5f, raw.opacity);
        assertEquals(700, raw.drawOrder);
        assertEquals(new Color(0.5f, 0.5f, 0.5f, 1f), raw.multiplyColor);
        assertEquals(new Color(0.2f, 0.2f, 0.2f, 1f), raw.screenColor);

        rwPart.setOrdinaryKeyformValues(
                rwPart.authoringSnapshot(),
                List.of(new PartKeyformValues(
                        List.of(),
                        "form-0",
                        Optional.of(0.75f),
                        Optional.of(650),
                        Optional.empty(),
                        Optional.empty())));
        assertEquals(0.75f, raw.opacity);
        assertEquals(650, raw.drawOrder);
    }

    @Test
    void permissionCheckedAliasEnforcesWritePermissionAndCircularGuard() {
        final StubPart rawPart = new StubPart(new PartId("PartA"));
        final StubAlias raw = new StubAlias(new AliasId("Alias1"), "Alias 1");
        final StubParts rawParts = new StubParts(List.of(rawPart));
        final StubAliases rawAliases = new StubAliases(new ArrayList<>(List.of(raw)));

        final CubismModel readOnlyModel = facade(rawParts, rawAliases, List.of(readPermission(true)))
                .model()
                .active();
        final Alias readOnlyAlias = readOnlyModel.aliases().find(new AliasId("Alias1"));
        assertEquals("Alias 1", readOnlyAlias.name());
        assertFalse(readOnlyAlias.circulated());
        assertEquals(
                ParameterBindingTargetType.ALIAS,
                readOnlyAlias.getParameterBindings().get(0).target().type());

        assertThrows(
                CubismPermissionException.class,
                () -> readOnlyAlias.setReferenceObject(new ModelObjectReference(ModelObjectKind.ART_MESH, "MeshA")));
        assertThrows(
                CubismPermissionException.class, () -> readOnlyAlias.setColorComposition(ColorComposition.MULTIPLY));
        assertThrows(
                CubismPermissionException.class,
                () -> readOnlyModel
                        .aliases()
                        .create("Alias 2", new ModelObjectReference(ModelObjectKind.PART, "PartA")));
        assertThrows(
                CubismPermissionException.class, () -> readOnlyModel.aliases().remove(new AliasId("Alias1")));

        final CubismModel rwModel = facade(rawParts, rawAliases, List.of(readPermission(true), writePermission(true)))
                .model()
                .active();
        final Alias rwAlias = rwModel.aliases().find(new AliasId("Alias1"));
        assertThrows(
                IllegalArgumentException.class,
                () -> rwAlias.setReferenceObject(new ModelObjectReference(ModelObjectKind.ALIAS, "Alias1")));

        final ModelObjectReference meshRef = new ModelObjectReference(ModelObjectKind.ART_MESH, "MeshA");
        rwAlias.setReferenceObject(meshRef);
        assertEquals(Optional.of(meshRef), rwAlias.referenceObject());
        rwAlias.setColorComposition(ColorComposition.MULTIPLY);
        assertEquals(BlendMode.MULTIPLICATIVE, rwAlias.blendMode());
        rwAlias.ordinaryKeyform(List.of()).setOpacity(0.4f);
        assertEquals(0.4f, raw.opacity);

        final Alias created =
                rwModel.aliases().create("Alias 2", new ModelObjectReference(ModelObjectKind.PART, "PartA"));
        assertEquals(2, rwModel.aliases().all().size());
        rwModel.aliases().remove(created.id());
        assertEquals(1, rwModel.aliases().all().size());
    }

    private static CubismFacadeImpl facade(
            final Parts parts, final Aliases aliases, final List<PluginPermission> permissions) {
        final CubismModel delegate = (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                    if ("parts".equals(method.getName())) {
                        return parts;
                    }
                    if ("aliases".equals(method.getName())) {
                        return aliases;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        return CubismFacadeImpl.builder(
                        emptySource(), new CubismPermissionGate("plugin.demo", permissions, ignored -> {}, FIXED_CLOCK))
                .modelAccess((CubismModelAccess) () -> delegate)
                .parameterLifecycle(new ParameterLifecycleCoordinator())
                .partLifecycle(new PartLifecycleCoordinator())
                .textureAtlasLayouts(new TextureAtlasLayoutCoordinator())
                .editorObjectLifecycle(new EditorObjectLifecycleCoordinator())
                .activeScope(() -> true)
                .build();
    }

    private static final class StubParts implements Parts {
        private final List<Part> list;

        StubParts(final List<Part> list) {
            this.list = list;
        }

        @Override
        public List<Part> all() {
            return list;
        }

        @Override
        public Part find(final PartId id) {
            return list.stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow();
        }
    }

    private static final class StubPart implements Part {
        private final PartId id;
        private String name;
        private BlendMode blendMode = BlendMode.NORMAL;
        float opacity = 1.0f;
        int drawOrder = 500;
        Color multiplyColor = WHITE;
        Color screenColor = CLEAR;

        StubPart(final PartId id) {
            this.id = id;
            this.name = id.value();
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
            return name;
        }

        @Override
        public void setName(final String name) {
            this.name = name;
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
        public List<ParameterBinding> getParameterBindings() {
            return List.of(new ParameterBinding(
                    ParameterBindingTarget.part(id),
                    new ParameterId("ParamAngleX"),
                    ParameterBindingFamily.KEYFORM_GRID,
                    List.of(new ParameterBindingPoint(new ParameterBindingPointId("pt0"), 0.0f))));
        }

        @Override
        public OrdinaryKeyformWriteSupport ordinaryKeyformWriteSupport() {
            return new OrdinaryKeyformWriteSupport(
                    "5.3.02",
                    OrdinaryKeyformWriteSupport.Check.PRESENT,
                    OrdinaryKeyformWriteSupport.Check.PRESENT,
                    OrdinaryKeyformWriteSupport.Check.PRESENT,
                    OrdinaryKeyformWriteSupport.Check.PRESENT,
                    OrdinaryKeyformWriteSupport.Check.PRESENT);
        }

        @Override
        public PartAuthoringSnapshot authoringSnapshot() {
            return new PartAuthoringSnapshot(
                    id,
                    "guid-part",
                    true,
                    List.of(),
                    List.of(),
                    List.of(new PartAuthoringSnapshot.Form(
                            "form-0",
                            opacity,
                            Optional.of(drawOrder),
                            Optional.of(multiplyColor),
                            Optional.of(screenColor))),
                    List.of());
        }

        @Override
        public PartKeyform ordinaryKeyform(final List<PartAuthoringSnapshot.Coordinate> coordinates) {
            return new PartKeyform() {
                @Override
                public List<PartAuthoringSnapshot.Coordinate> coordinates() {
                    return List.of();
                }

                @Override
                public PartAuthoringSnapshot.Form snapshot() {
                    return authoringSnapshot().forms().get(0);
                }

                @Override
                public boolean defaultKeyform() {
                    return true;
                }

                @Override
                public void setOpacity(final float value) {
                    opacity = value;
                }

                @Override
                public void setDrawOrder(final int value) {
                    drawOrder = value;
                }

                @Override
                public void setMultiplyColor(final Color color) {
                    multiplyColor = color;
                }

                @Override
                public void setScreenColor(final Color color) {
                    screenColor = color;
                }
            };
        }

        @Override
        public void setOrdinaryKeyformValues(
                final PartAuthoringSnapshot expectedSnapshot, final List<PartKeyformValues> updates) {
            for (final PartKeyformValues u : updates) {
                u.opacity().ifPresent(v -> opacity = v);
                u.drawOrder().ifPresent(v -> drawOrder = v);
                u.multiplyColor().ifPresent(v -> multiplyColor = v);
                u.screenColor().ifPresent(v -> screenColor = v);
            }
        }
    }

    private static final class StubAliases implements Aliases {
        private final List<StubAlias> list;

        StubAliases(final List<StubAlias> list) {
            this.list = list;
        }

        @Override
        public List<Alias> all() {
            return List.copyOf(list);
        }

        @Override
        public Alias find(final AliasId id) {
            return list.stream().filter(a -> a.id().equals(id)).findFirst().orElseThrow();
        }

        @Override
        public Alias create(
                final String name, final Optional<PartId> parentPartId, final ModelObjectReference reference) {
            final StubAlias created = new StubAlias(new AliasId("Alias" + (list.size() + 1)), name);
            created.reference = reference;
            list.add(created);
            return created;
        }

        @Override
        public void remove(final AliasId id) {
            list.removeIf(a -> a.id().equals(id));
        }
    }

    private static final class StubAlias implements Alias {
        private AliasId id;
        private String name;
        private ModelObjectReference reference;
        private BlendMode blendMode = BlendMode.NORMAL;
        float opacity = 1.0f;
        int drawOrder = 500;
        Color multiplyColor = WHITE;
        Color screenColor = CLEAR;

        StubAlias(final AliasId id, final String name) {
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
        public void setName(final String name) {
            this.name = name;
        }

        @Override
        public void setId(final AliasId id) {
            this.id = id;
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
            if (reference != null
                    && reference.kind() == ModelObjectKind.ALIAS
                    && reference.id().equals(id.value())) {
                throw new IllegalArgumentException("Alias cannot reference itself: " + id.value());
            }
            this.reference = reference;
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
            return multiplyColor;
        }

        @Override
        public Color screenColor() {
            return screenColor;
        }

        @Override
        public List<ParameterBinding> getParameterBindings() {
            return List.of(new ParameterBinding(
                    ParameterBindingTarget.alias(id),
                    new ParameterId("ParamAngleX"),
                    ParameterBindingFamily.KEYFORM_GRID,
                    List.of(new ParameterBindingPoint(new ParameterBindingPointId("pt0"), 0.0f))));
        }

        @Override
        public AliasAuthoringSnapshot authoringSnapshot() {
            return new AliasAuthoringSnapshot(
                    id,
                    "guid-alias",
                    Optional.empty(),
                    true,
                    List.of(),
                    List.of(),
                    List.of(new AliasAuthoringSnapshot.Form(
                            "form-0",
                            opacity,
                            Optional.of(drawOrder),
                            Optional.of(multiplyColor),
                            Optional.of(screenColor))),
                    List.of());
        }

        @Override
        public AliasKeyform ordinaryKeyform(final List<AliasAuthoringSnapshot.Coordinate> coordinates) {
            return new AliasKeyform() {
                @Override
                public List<AliasAuthoringSnapshot.Coordinate> coordinates() {
                    return List.of();
                }

                @Override
                public AliasAuthoringSnapshot.Form snapshot() {
                    return authoringSnapshot().forms().get(0);
                }

                @Override
                public boolean defaultKeyform() {
                    return true;
                }

                @Override
                public void setOpacity(final float value) {
                    opacity = value;
                }

                @Override
                public void setDrawOrder(final int value) {
                    drawOrder = value;
                }

                @Override
                public void setMultiplyColor(final Color color) {
                    multiplyColor = color;
                }

                @Override
                public void setScreenColor(final Color color) {
                    screenColor = color;
                }
            };
        }

        @Override
        public void setOrdinaryKeyformValues(
                final AliasAuthoringSnapshot expectedSnapshot, final List<AliasKeyformValues> updates) {
            for (final AliasKeyformValues u : updates) {
                u.opacity().ifPresent(v -> opacity = v);
                u.drawOrder().ifPresent(v -> drawOrder = v);
                u.multiplyColor().ifPresent(v -> multiplyColor = v);
                u.screenColor().ifPresent(v -> screenColor = v);
            }
        }
    }
}
