package dev.turboism.adapter.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.ArtPaths;
import dev.turboism.sdk.cubism.model.AutoYure;
import dev.turboism.sdk.cubism.model.AutoYureBinding;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.ModelObjectCreateRequest;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * Verifies Wave 1 Part/Glue session generation guards and Wave 2 AutoYure/ArtPath fail-closed
 * contracts.
 */
final class Wave1AndWave2ApiContractTest {

    @Test
    void part53MethodsDelegateWhenActiveAndFailClosedWhenStale() {
        final AtomicBoolean offscreen = new AtomicBoolean(true);
        final AtomicBoolean invertMask = new AtomicBoolean(false);
        final AtomicBoolean drawOrderGroup = new AtomicBoolean(true);
        final AtomicReference<Color> multiply = new AtomicReference<>(new Color(0.5F, 0.6F, 0.7F, 1.0F));
        final AtomicReference<Color> screen = new AtomicReference<>(new Color(0.1F, 0.2F, 0.3F, 0.4F));

        final Part fakePart = new Part() {
            @Override
            public PartId id() {
                return new PartId("Part1");
            }

            @Override
            public float getOpacity() {
                return 1.0F;
            }

            @Override
            public void setOpacity(final float opacity) {}

            @Override
            public void setName(final String name) {}

            @Override
            public int parentIndex() {
                return -1;
            }

            @Override
            public boolean useOffscreen() {
                return offscreen.get();
            }

            @Override
            public void setUseOffscreen(final boolean value) {
                offscreen.set(value);
            }

            @Override
            public boolean invertClippingMask() {
                return invertMask.get();
            }

            @Override
            public void setInvertClippingMask(final boolean value) {
                invertMask.set(value);
            }

            @Override
            public boolean enableDrawOrderGroup() {
                return drawOrderGroup.get();
            }

            @Override
            public void setEnableDrawOrderGroup(final boolean value) {
                drawOrderGroup.set(value);
            }

            @Override
            public Color multiplyColor() {
                return multiply.get();
            }

            @Override
            public void setMultiplyColor(final Color color) {
                multiply.set(color);
            }

            @Override
            public Color screenColor() {
                return screen.get();
            }

            @Override
            public void setScreenColor(final Color color) {
                screen.set(color);
            }
        };

        final DynamicCubismModelAccess access = new DynamicCubismModelAccess();
        access.connect(singleModelAccess(minimalModel(List.of(fakePart), List.of(), null, null)));
        final Part sessionPart = access.active().parts().find(new PartId("Part1"));

        assertTrue(sessionPart.useOffscreen());
        sessionPart.setUseOffscreen(false);
        assertFalse(sessionPart.useOffscreen());

        assertFalse(sessionPart.invertClippingMask());
        sessionPart.setInvertClippingMask(true);
        assertTrue(sessionPart.invertClippingMask());

        assertTrue(sessionPart.enableDrawOrderGroup());
        sessionPart.setEnableDrawOrderGroup(false);
        assertFalse(sessionPart.enableDrawOrderGroup());

        assertEquals(new Color(0.5F, 0.6F, 0.7F, 1.0F), sessionPart.multiplyColor());
        sessionPart.setMultiplyColor(new Color(0.9F, 0.8F, 0.7F, 1.0F));
        assertEquals(new Color(0.9F, 0.8F, 0.7F, 1.0F), sessionPart.multiplyColor());

        assertEquals(new Color(0.1F, 0.2F, 0.3F, 0.4F), sessionPart.screenColor());
        sessionPart.setScreenColor(new Color(0.2F, 0.3F, 0.4F, 0.5F));
        assertEquals(new Color(0.2F, 0.3F, 0.4F, 0.5F), sessionPart.screenColor());

        access.deactivate();
        assertThrows(IllegalStateException.class, sessionPart::useOffscreen);
        assertThrows(IllegalStateException.class, () -> sessionPart.setUseOffscreen(true));
        assertThrows(IllegalStateException.class, sessionPart::invertClippingMask);
        assertThrows(IllegalStateException.class, () -> sessionPart.setInvertClippingMask(false));
        assertThrows(IllegalStateException.class, sessionPart::enableDrawOrderGroup);
        assertThrows(IllegalStateException.class, () -> sessionPart.setEnableDrawOrderGroup(true));
        assertThrows(IllegalStateException.class, sessionPart::multiplyColor);
        assertThrows(IllegalStateException.class, () -> sessionPart.setMultiplyColor(new Color(1, 1, 1, 1)));
        assertThrows(IllegalStateException.class, sessionPart::screenColor);
        assertThrows(IllegalStateException.class, () -> sessionPart.setScreenColor(new Color(0, 0, 0, 1)));
    }

    @Test
    void glueCreateRemoveAndWeightsRespectGenerationGuards() {
        final List<Glue> backing = new ArrayList<>();
        final AtomicReference<float[]> weightsA = new AtomicReference<>(new float[] {0.25F, 0.75F});
        final AtomicReference<float[]> weightsB = new AtomicReference<>(new float[] {0.5F, 0.5F});
        final Glue initial = new Glue() {
            @Override
            public GlueId id() {
                return new GlueId("Glue1");
            }

            @Override
            public int drawableA() {
                return 0;
            }

            @Override
            public int drawableB() {
                return 1;
            }

            @Override
            public IntSequence parameters() {
                return emptyInts();
            }

            @Override
            public FloatSequence weightsA() {
                return floatSeq(weightsA.get());
            }

            @Override
            public FloatSequence weightsB() {
                return floatSeq(weightsB.get());
            }

            @Override
            public void setWeightsA(final float[] weights) {
                weightsA.set(weights.clone());
            }

            @Override
            public void setWeightsB(final float[] weights) {
                weightsB.set(weights.clone());
            }
        };
        backing.add(initial);

        final DynamicCubismModelAccess access = new DynamicCubismModelAccess();
        access.connect(singleModelAccess(minimalModel(List.of(), backing, null, null)));
        final Glues sessionGlues = access.active().glues();
        final Glue sessionGlue = sessionGlues.find(new GlueId("Glue1"));

        assertEquals(2, sessionGlue.weightsA().size());
        assertEquals(0.25F, sessionGlue.weightsA().get(0));
        sessionGlue.setWeightsA(new float[] {1.0F, 0.0F});
        assertEquals(1.0F, sessionGlue.weightsA().get(0));
        sessionGlue.setWeightsB(new float[] {0.1F, 0.9F});
        assertEquals(0.9F, sessionGlue.weightsB().get(1));

        final Glue created = sessionGlues.create("Glue2", new ArtMeshId("MeshA"), new ArtMeshId("MeshB"));
        assertEquals("Glue2", created.name());
        assertEquals(2, sessionGlues.all().size());

        sessionGlues.remove(created);
        assertEquals(1, sessionGlues.all().size());
        sessionGlues.remove(new GlueId("Glue1"));
        assertEquals(0, sessionGlues.all().size());

        access.deactivate();
        assertThrows(
                IllegalStateException.class,
                () -> sessionGlues.create("Stale", new ArtMeshId("MeshA"), new ArtMeshId("MeshB")));
        assertThrows(IllegalStateException.class, () -> sessionGlues.remove(sessionGlue));
        assertThrows(IllegalStateException.class, () -> sessionGlues.remove(new GlueId("Glue1")));
        assertThrows(IllegalStateException.class, sessionGlue::weightsA);
        assertThrows(IllegalStateException.class, sessionGlue::weightsB);
        assertThrows(IllegalStateException.class, () -> sessionGlue.setWeightsA(new float[] {1.0F}));
        assertThrows(IllegalStateException.class, () -> sessionGlue.setWeightsB(new float[] {1.0F}));
    }

    @Test
    void wave2AutoYureAndArtPathsFailClosedAndGuardStaleGenerations() {
        final AutoYure readOnlyAutoYure = List::of;
        final ArtPaths unavailableArtPaths = new ArtPaths() {};

        assertFalse(readOnlyAutoYure.writeSupported());
        assertThrows(
                UnsupportedOperationException.class,
                () -> readOnlyAutoYure.putBinding(new DeformerId("D1"), new ParameterId("P1"), null));
        assertThrows(
                UnsupportedOperationException.class,
                () -> readOnlyAutoYure.removeBinding(new DeformerId("D1"), new ParameterId("P1")));

        assertFalse(unavailableArtPaths.supported());
        assertThrows(UnsupportedOperationException.class, unavailableArtPaths::all);
        assertThrows(UnsupportedOperationException.class, () -> unavailableArtPaths.find(new ModelObjectId("AP1")));
        assertThrows(
                UnsupportedOperationException.class,
                () -> unavailableArtPaths.create("Path1", List.of(new Point2(0, 0), new Point2(1, 1))));
        assertThrows(UnsupportedOperationException.class, () -> unavailableArtPaths.remove(new ModelObjectId("AP1")));

        final ArtPath minimalArtPath = () -> new ModelObjectId("AP1");
        assertEquals("AP1", minimalArtPath.name());
        assertThrows(UnsupportedOperationException.class, () -> minimalArtPath.setName("X"));
        assertThrows(UnsupportedOperationException.class, minimalArtPath::visible);
        assertThrows(UnsupportedOperationException.class, () -> minimalArtPath.setVisible(true));
        assertThrows(UnsupportedOperationException.class, minimalArtPath::opacity);
        assertThrows(UnsupportedOperationException.class, () -> minimalArtPath.setOpacity(0.5F));
        assertThrows(UnsupportedOperationException.class, minimalArtPath::controlPoints);
        assertThrows(UnsupportedOperationException.class, () -> minimalArtPath.setControlPoints(List.of()));

        final DynamicCubismModelAccess access = new DynamicCubismModelAccess();
        access.connect(singleModelAccess(minimalModel(List.of(), List.of(), readOnlyAutoYure, unavailableArtPaths)));
        final CubismModel sessionModel = access.active();
        final AutoYure sessionAutoYure = sessionModel.autoYure();
        final ArtPaths sessionArtPaths = sessionModel.artPaths();

        assertFalse(sessionAutoYure.writeSupported());
        assertEquals(List.<AutoYureBinding>of(), sessionAutoYure.bindings());
        assertFalse(sessionArtPaths.supported());

        access.deactivate();
        assertThrows(IllegalStateException.class, sessionModel::autoYure);
        assertThrows(IllegalStateException.class, sessionModel::artPaths);
        assertThrows(IllegalStateException.class, sessionArtPaths::supported);
        assertThrows(IllegalStateException.class, sessionArtPaths::all);
    }

    @Test
    void modelObjectCreateRequestGlueRejectsIdenticalDrawablesAndGlueAsParent() {
        final var glueReq =
                new ModelObjectCreateRequest.Glue("NeckGlue", new ArtMeshId("MeshA"), new ArtMeshId("MeshB"));
        assertEquals(ModelObjectKind.GLUE, glueReq.kind());
        assertEquals(Optional.empty(), glueReq.parent());

        assertThrows(
                IllegalArgumentException.class,
                () -> new ModelObjectCreateRequest.Glue("Bad", new ArtMeshId("MeshA"), new ArtMeshId("MeshA")));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ModelObjectCreateRequest.Part(
                        "ChildPart", Optional.of(new ModelObjectReference(ModelObjectKind.GLUE, "Glue1"))));
    }

    private static CubismModelAccess singleModelAccess(final CubismModel model) {
        return new CubismModelAccess() {
            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public CubismModel active() {
                return model;
            }
        };
    }

    private static CubismModel minimalModel(
            final List<Part> partsList, final List<Glue> gluesList, final AutoYure autoYure, final ArtPaths artPaths) {
        return new CubismModel() {
            @Override
            public ModelId id() {
                return new ModelId("TestModel");
            }

            @Override
            public Parameters parameters() {
                return new Parameters() {
                    @Override
                    public List<Parameter> all() {
                        return List.of();
                    }

                    @Override
                    public Parameter find(final ParameterId id) {
                        throw new NoSuchElementException(id.value());
                    }
                };
            }

            @Override
            public Parts parts() {
                return new Parts() {
                    @Override
                    public List<Part> all() {
                        return List.copyOf(partsList);
                    }

                    @Override
                    public Part find(final PartId id) {
                        return partsList.stream()
                                .filter(p -> p.id().equals(id))
                                .findFirst()
                                .orElseThrow(() -> new NoSuchElementException(id.value()));
                    }
                };
            }

            @Override
            public Drawables drawables() {
                return new Drawables() {
                    @Override
                    public List<Drawable> all() {
                        return List.of();
                    }

                    @Override
                    public Drawable find(final ArtMeshId id) {
                        throw new NoSuchElementException(id.value());
                    }
                };
            }

            @Override
            public Deformers deformers() {
                return new Deformers() {
                    @Override
                    public List<Deformer> all() {
                        return List.of();
                    }

                    @Override
                    public Deformer find(final DeformerId id) {
                        throw new NoSuchElementException(id.value());
                    }
                };
            }

            @Override
            public Glues glues() {
                return new Glues() {
                    @Override
                    public List<Glue> all() {
                        return List.copyOf(gluesList);
                    }

                    @Override
                    public Glue find(final GlueId id) {
                        return gluesList.stream()
                                .filter(g -> g.id().equals(id))
                                .findFirst()
                                .orElseThrow(() -> new NoSuchElementException(id.value()));
                    }

                    @Override
                    public Glue create(final String name, final ArtMeshId a, final ArtMeshId b) {
                        final Glue created = new Glue() {
                            @Override
                            public GlueId id() {
                                return new GlueId(name);
                            }

                            @Override
                            public String name() {
                                return name;
                            }

                            @Override
                            public int drawableA() {
                                return 0;
                            }

                            @Override
                            public int drawableB() {
                                return 1;
                            }

                            @Override
                            public IntSequence parameters() {
                                return emptyInts();
                            }
                        };
                        gluesList.add(created);
                        return created;
                    }

                    @Override
                    public void remove(final Glue glue) {
                        gluesList.remove(glue);
                    }

                    @Override
                    public void remove(final GlueId id) {
                        gluesList.removeIf(g -> g.id().equals(id));
                    }
                };
            }

            @Override
            public AutoYure autoYure() {
                return autoYure != null ? autoYure : CubismModel.super.autoYure();
            }

            @Override
            public ArtPaths artPaths() {
                return artPaths != null ? artPaths : CubismModel.super.artPaths();
            }

            @Override
            public void update() {}
        };
    }

    private static IntSequence emptyInts() {
        return new IntSequence() {
            @Override
            public int size() {
                return 0;
            }

            @Override
            public int get(final int index) {
                throw new IndexOutOfBoundsException(index);
            }
        };
    }

    private static FloatSequence floatSeq(final float[] values) {
        return new FloatSequence() {
            @Override
            public int size() {
                return values.length;
            }

            @Override
            public float get(final int index) {
                return values[index];
            }
        };
    }
}
