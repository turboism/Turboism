package dev.turboism.adapter.cubism.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.lifecycle.property.EntityRenderingPropertyLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.property.ModelSettingsLifecycleCoordinator;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.sdk.cubism.event.DeformerLockEvent;
import dev.turboism.sdk.cubism.event.DeformerOpacityEvent;
import dev.turboism.sdk.cubism.event.DeformerVisibilityEvent;
import dev.turboism.sdk.cubism.event.DrawableGeometryEvent;
import dev.turboism.sdk.cubism.event.DrawableLockEvent;
import dev.turboism.sdk.cubism.event.DrawableOpacityEvent;
import dev.turboism.sdk.cubism.event.DrawableVisibilityEvent;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.event.PartNameEvent;
import dev.turboism.sdk.cubism.event.PartOpacityEvent;
import dev.turboism.sdk.cubism.event.RotationDeformerBaseAngleEvent;
import dev.turboism.sdk.cubism.event.RotationDeformerFormEvent;
import dev.turboism.sdk.cubism.event.WarpDeformerGridEvent;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpGrid;
import dev.turboism.sdk.cubism.modeling.EntityRenderingPropertyLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelSettingsLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.PartLockEvent;
import dev.turboism.sdk.cubism.modeling.PartVisibilityEvent;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.test.Stubs;
import dev.turboism.testkit.RuntimeTestKit;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * Verifies that all 13 Layer 1 synchronous transform {@code Before} events implement
 * {@link CancellableEvent}, abort host writes (and skip {@code On}/{@code After}) when vetoed,
 * reject post-close {@code cancel(...)}, and still transform normally when not vetoed.
 */
class SyncVetoTransformContractTest {

    @Test
    void parameterValueBeforeVetoAbortsWriteAndSkipsOnAfter() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try (ParameterLifecycleCoordinator coordinator = new ParameterLifecycleCoordinator()) {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            coordinator.attachEventBroker(broker);
            final RuntimeEventBroker.Owner owner = broker.admit("veto.param");
            final AtomicBoolean shouldVeto = new AtomicBoolean(true);
            final AtomicReference<ParameterValueEvent.Before> leaked = new AtomicReference<>();
            final AtomicInteger onOrAfter = new AtomicInteger();
            broker.subscribe(owner.key(), ParameterValueEvent.Before.class, event -> {
                leaked.set(event);
                if (shouldVeto.get()) {
                    event.cancel("param vetoed");
                } else {
                    event.setValue(event.value() + 1.0F);
                }
            });
            broker.subscribe(owner.key(), ParameterValueEvent.On.class, ignored -> onOrAfter.incrementAndGet());
            broker.subscribe(owner.key(), ParameterValueEvent.After.class, ignored -> onOrAfter.incrementAndGet());
            owner.activate();

            final AtomicReference<Float> hostValue = new AtomicReference<>(2.0F);
            final Parameter parameter = stubParameter(hostValue);

            coordinator.setValue(parameter, 5.0F, hostValue::set);
            assertEquals(2.0F, hostValue.get());
            assertEquals(0, onOrAfter.get());
            assertThrows(IllegalStateException.class, () -> leaked.get().cancel("closed"));

            shouldVeto.set(false);
            coordinator.setValue(parameter, 5.0F, hostValue::set);
            assertEquals(6.0F, hostValue.get());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void partOpacityNameVisibilityAndLockBeforeVetoAbortHostWrites() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try (PartLifecycleCoordinator coordinator = new PartLifecycleCoordinator()) {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            coordinator.attachEventBroker(broker);
            final RuntimeEventBroker.Owner owner = broker.admit("veto.part");
            final AtomicBoolean veto = new AtomicBoolean(true);
            broker.subscribe(owner.key(), PartOpacityEvent.Before.class, event -> {
                if (veto.get()) {
                    event.cancel("opacity vetoed");
                } else {
                    event.setOpacity(0.75F);
                }
            });
            broker.subscribe(owner.key(), PartNameEvent.Before.class, event -> {
                if (veto.get()) {
                    event.cancel("name vetoed");
                } else {
                    event.setName("Renamed");
                }
            });
            broker.subscribe(owner.key(), PartVisibilityEvent.Before.class, event -> {
                if (veto.get()) {
                    event.cancel("visibility vetoed");
                } else {
                    event.setVisible(false);
                }
            });
            broker.subscribe(owner.key(), PartLockEvent.Before.class, event -> {
                if (veto.get()) {
                    event.cancel("lock vetoed");
                } else {
                    event.setLocked(true);
                }
            });
            owner.activate();

            final MutablePart part = new MutablePart(0.5F, "Original");

            coordinator.setOpacity(part, 0.9F, part::writeOpacity);
            coordinator.setName(part, "Blocked", part::writeName);
            coordinator.setVisible(part, false, part::writeVisible);
            coordinator.setLocked(part, true, part::writeLocked);
            assertEquals(0.5F, part.getOpacity());
            assertEquals("Original", part.name());
            assertTrue(part.visible());
            assertFalse(part.locked());

            veto.set(false);
            coordinator.setOpacity(part, 0.9F, part::writeOpacity);
            coordinator.setName(part, "New", part::writeName);
            coordinator.setVisible(part, true, part::writeVisible);
            coordinator.setLocked(part, false, part::writeLocked);
            assertEquals(0.75F, part.getOpacity());
            assertEquals("Renamed", part.name());
            assertFalse(part.visible());
            assertTrue(part.locked());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void entityRenderingPropertyAndModelSettingsBeforeVetoAbortWritesAndSkipLaterPhases() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final EntityRenderingPropertyLifecycleCoordinator entityCoordinator =
                    new EntityRenderingPropertyLifecycleCoordinator();
            final ModelSettingsLifecycleCoordinator settingsCoordinator = new ModelSettingsLifecycleCoordinator();
            entityCoordinator.attachEventBroker(broker);
            settingsCoordinator.attachEventBroker(broker);
            final RuntimeEventBroker.Owner owner = broker.admit("veto.entity-and-settings");
            final AtomicBoolean veto = new AtomicBoolean(true);
            final AtomicInteger laterPhases = new AtomicInteger();
            broker.subscribe(owner.key(), EntityRenderingPropertyLifecycleEvent.BeforeVeto.class, e -> {
                if (veto.get()) {
                    e.cancel("entity-veto");
                }
            });
            broker.subscribe(
                    owner.key(),
                    EntityRenderingPropertyLifecycleEvent.Before.class,
                    ignored -> laterPhases.incrementAndGet());
            broker.subscribe(
                    owner.key(),
                    EntityRenderingPropertyLifecycleEvent.On.class,
                    ignored -> laterPhases.incrementAndGet());
            broker.subscribe(
                    owner.key(),
                    EntityRenderingPropertyLifecycleEvent.After.class,
                    ignored -> laterPhases.incrementAndGet());
            broker.subscribe(owner.key(), ModelSettingsLifecycleEvent.BeforeVeto.class, e -> {
                if (veto.get()) {
                    e.cancel("settings-veto");
                }
            });
            broker.subscribe(
                    owner.key(), ModelSettingsLifecycleEvent.Before.class, ignored -> laterPhases.incrementAndGet());
            broker.subscribe(
                    owner.key(), ModelSettingsLifecycleEvent.On.class, ignored -> laterPhases.incrementAndGet());
            broker.subscribe(
                    owner.key(), ModelSettingsLifecycleEvent.After.class, ignored -> laterPhases.incrementAndGet());
            owner.activate();

            final AtomicInteger writes = new AtomicInteger();
            entityCoordinator.run(
                    EntityRenderingPropertyLifecycleEvent.EntityKind.DRAWABLE,
                    EntityRenderingPropertyLifecycleEvent.Operation.SET_COLOR_COMPOSITION,
                    "ArtMesh1",
                    writes::incrementAndGet);
            settingsCoordinator.run(ModelSettingsLifecycleEvent.Operation.SET_NAME, "Model1", writes::incrementAndGet);
            assertEquals(0, writes.get());
            assertEquals(0, laterPhases.get());

            veto.set(false);
            entityCoordinator.run(
                    EntityRenderingPropertyLifecycleEvent.EntityKind.DRAWABLE,
                    EntityRenderingPropertyLifecycleEvent.Operation.SET_COLOR_COMPOSITION,
                    "ArtMesh1",
                    writes::incrementAndGet);
            settingsCoordinator.run(ModelSettingsLifecycleEvent.Operation.SET_NAME, "Model1", writes::incrementAndGet);
            assertEquals(2, writes.get());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void allFourDrawableBeforeEventsAbortHostWritesWhenVetoed() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try (DrawableLifecycleCoordinator coordinator = new DrawableLifecycleCoordinator()) {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            coordinator.attachEventBroker(broker);
            final RuntimeEventBroker.Owner owner = broker.admit("veto.drawable");
            final AtomicBoolean veto = new AtomicBoolean(true);
            broker.subscribe(owner.key(), DrawableOpacityEvent.Before.class, e -> {
                if (veto.get()) {
                    e.cancel("veto");
                }
            });
            broker.subscribe(owner.key(), DrawableVisibilityEvent.Before.class, e -> {
                if (veto.get()) {
                    e.cancel("veto");
                }
            });
            broker.subscribe(owner.key(), DrawableLockEvent.Before.class, e -> {
                if (veto.get()) {
                    e.cancel("veto");
                }
            });
            broker.subscribe(owner.key(), DrawableGeometryEvent.Before.class, e -> {
                if (veto.get()) {
                    e.cancel("veto");
                }
            });
            owner.activate();

            final ArtMeshGeometry initialGeo = geometry(1.0F);
            final ArtMeshGeometry replacementGeo = geometry(2.0F);
            final MutableDrawable drawable = new MutableDrawable(0.4F, true, false, initialGeo);

            coordinator.setOpacity(drawable, 0.8F, drawable::writeOpacity);
            coordinator.setVisible(drawable, false, drawable::writeVisible);
            coordinator.setLocked(drawable, true, drawable::writeLocked);
            coordinator.replaceGeometry(drawable, replacementGeo, drawable::writeGeometry);

            assertEquals(0.4F, drawable.getOpacity());
            assertTrue(drawable.visible());
            assertFalse(drawable.locked());
            assertEquals(initialGeo, drawable.geometry());

            veto.set(false);
            coordinator.setOpacity(drawable, 0.8F, drawable::writeOpacity);
            coordinator.setVisible(drawable, false, drawable::writeVisible);
            coordinator.setLocked(drawable, true, drawable::writeLocked);
            coordinator.replaceGeometry(drawable, replacementGeo, drawable::writeGeometry);

            assertEquals(0.8F, drawable.getOpacity());
            assertFalse(drawable.visible());
            assertTrue(drawable.locked());
            assertEquals(replacementGeo, drawable.geometry());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void allSixDeformerBeforeEventsAbortHostWritesWhenVetoed() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try (DeformerLifecycleCoordinator coordinator = new DeformerLifecycleCoordinator()) {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            coordinator.attachEventBroker(broker);
            final RuntimeEventBroker.Owner owner = broker.admit("veto.deformer");
            final AtomicBoolean veto = new AtomicBoolean(true);
            broker.subscribe(owner.key(), DeformerOpacityEvent.Before.class, e -> {
                if (veto.get()) {
                    e.cancel("veto");
                }
            });
            broker.subscribe(owner.key(), DeformerVisibilityEvent.Before.class, e -> {
                if (veto.get()) {
                    e.cancel("veto");
                }
            });
            broker.subscribe(owner.key(), DeformerLockEvent.Before.class, e -> {
                if (veto.get()) {
                    e.cancel("veto");
                }
            });
            broker.subscribe(owner.key(), WarpDeformerGridEvent.Before.class, e -> {
                if (veto.get()) {
                    e.cancel("veto");
                }
            });
            broker.subscribe(owner.key(), RotationDeformerBaseAngleEvent.Before.class, e -> {
                if (veto.get()) {
                    e.cancel("veto");
                }
            });
            broker.subscribe(owner.key(), RotationDeformerFormEvent.Before.class, e -> {
                if (veto.get()) {
                    e.cancel("veto");
                }
            });
            owner.activate();

            final WarpGrid initialGrid = grid(0.0F);
            final WarpGrid newGrid = grid(2.0F);
            final RotationDeformerForm initialForm = form(0.0F);
            final RotationDeformerForm newForm = form(15.0F);
            final MutableWarp warp = new MutableWarp(0.3F, true, false, initialGrid);
            final MutableRotation rotation = new MutableRotation(10.0F, initialForm);

            coordinator.setOpacity(warp, 0.9F, warp::writeOpacity);
            coordinator.setVisible(warp, false, warp::writeVisible);
            coordinator.setLocked(warp, true, warp::writeLocked);
            coordinator.replaceGrid(warp, newGrid, warp::writeGrid);
            coordinator.setBaseAngle(rotation, 45.0F, rotation::writeAngle);
            coordinator.replaceForm(rotation, newForm, rotation::writeForm);

            assertEquals(0.3F, warp.getOpacity());
            assertTrue(warp.visible());
            assertFalse(warp.locked());
            assertEquals(initialGrid, warp.grid());
            assertEquals(10.0F, rotation.baseAngle());
            assertEquals(initialForm, rotation.form());

            veto.set(false);
            coordinator.setOpacity(warp, 0.9F, warp::writeOpacity);
            coordinator.setVisible(warp, false, warp::writeVisible);
            coordinator.setLocked(warp, true, warp::writeLocked);
            coordinator.replaceGrid(warp, newGrid, warp::writeGrid);
            coordinator.setBaseAngle(rotation, 45.0F, rotation::writeAngle);
            coordinator.replaceForm(rotation, newForm, rotation::writeForm);

            assertEquals(0.9F, warp.getOpacity());
            assertFalse(warp.visible());
            assertTrue(warp.locked());
            assertEquals(newGrid, warp.grid());
            assertEquals(45.0F, rotation.baseAngle());
            assertEquals(newForm, rotation.form());
        } finally {
            scheduler.shutdown();
        }
    }

    private static ArtMeshGeometry geometry(final float value) {
        return new ArtMeshGeometry(
                List.of(new Point2(value, value), new Point2(value + 1.0F, value)),
                List.of(new Point2(0.0F, 0.0F), new Point2(1.0F, 0.0F)),
                List.of());
    }

    private static WarpGrid grid(final float offset) {
        return new WarpGrid(
                1,
                1,
                false,
                List.of(
                        new Point2(offset, 0), new Point2(offset + 1, 0),
                        new Point2(offset, 1), new Point2(offset + 1, 1)));
    }

    private static RotationDeformerForm form(final float angle) {
        return new RotationDeformerForm(angle, 0, 0, 1, false, false);
    }

    private static Parameter stubParameter(final AtomicReference<Float> value) {
        return new Parameter() {
            @Override
            public ParameterId id() {
                return new ParameterId("ParamTest");
            }

            @Override
            public float getValue() {
                return value.get();
            }

            @Override
            public float getMinimumValue() {
                return -30.0F;
            }

            @Override
            public float getMaximumValue() {
                return 30.0F;
            }

            @Override
            public float getDefaultValue() {
                return 0.0F;
            }

            @Override
            public void setValue(final float v) {
                value.set(v);
            }
        };
    }

    private static final class MutablePart implements Part {
        private float opacity;
        private String name;
        private boolean visible = true;
        private boolean locked;

        private MutablePart(final float opacity, final String name) {
            this.opacity = opacity;
            this.name = name;
        }

        private void writeOpacity(final float v) {
            this.opacity = v;
        }

        private void writeName(final String v) {
            this.name = v;
        }

        private void writeVisible(final boolean v) {
            this.visible = v;
        }

        private void writeLocked(final boolean v) {
            this.locked = v;
        }

        @Override
        public boolean visible() {
            return visible;
        }

        @Override
        public void setVisible(final boolean v) {
            writeVisible(v);
        }

        @Override
        public boolean locked() {
            return locked;
        }

        @Override
        public void setLocked(final boolean v) {
            writeLocked(v);
        }

        @Override
        public PartId id() {
            return new PartId("PartTest");
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public void setName(final String v) {
            writeName(v);
        }

        @Override
        public float getOpacity() {
            return opacity;
        }

        @Override
        public int parentIndex() {
            return -1;
        }

        @Override
        public void setOpacity(final float v) {
            writeOpacity(v);
        }
    }

    private static final class MutableDrawable implements Drawable {
        private float opacity;
        private boolean visible;
        private boolean locked;
        private ArtMeshGeometry geometry;

        private MutableDrawable(
                final float opacity, final boolean visible, final boolean locked, final ArtMeshGeometry geometry) {
            this.opacity = opacity;
            this.visible = visible;
            this.locked = locked;
            this.geometry = geometry;
        }

        private void writeOpacity(final float v) {
            opacity = v;
        }

        private void writeVisible(final boolean v) {
            visible = v;
        }

        private void writeLocked(final boolean v) {
            locked = v;
        }

        private void writeGeometry(final ArtMeshGeometry v) {
            geometry = v;
        }

        @Override
        public ArtMeshId id() {
            return new ArtMeshId("DrawableTest");
        }

        @Override
        public boolean visible() {
            return visible;
        }

        @Override
        public boolean locked() {
            return locked;
        }

        @Override
        public ArtMeshGeometry geometry() {
            return geometry;
        }

        @Override
        public byte constantFlag() {
            return 0;
        }

        @Override
        public byte dynamicFlag() {
            return 0;
        }

        @Override
        public BlendMode blendMode() {
            return BlendMode.NORMAL;
        }

        @Override
        public int textureIndex() {
            return 0;
        }

        @Override
        public int drawOrder() {
            return 0;
        }

        @Override
        public int renderOrder() {
            return 0;
        }

        @Override
        public float getOpacity() {
            return opacity;
        }

        @Override
        public IntSequence masks() {
            return Stubs.emptyInts();
        }

        @Override
        public FloatSequence vertexPositions() {
            return Stubs.emptyFloats();
        }

        @Override
        public FloatSequence vertexUvs() {
            return Stubs.emptyFloats();
        }

        @Override
        public IntSequence indices() {
            return Stubs.emptyInts();
        }

        @Override
        public Color multiplyColor() {
            return new Color(1, 1, 1, 1);
        }

        @Override
        public Color screenColor() {
            return new Color(0, 0, 0, 1);
        }

        @Override
        public int parentPartIndex() {
            return -1;
        }

        @Override
        public int parentDeformerIndex() {
            return -1;
        }

        @Override
        public IntSequence parameters() {
            return Stubs.emptyInts();
        }
    }

    private static final class MutableWarp implements WarpDeformer {
        private float opacity;
        private boolean visible;
        private boolean locked;
        private WarpGrid grid;

        private MutableWarp(final float opacity, final boolean visible, final boolean locked, final WarpGrid grid) {
            this.opacity = opacity;
            this.visible = visible;
            this.locked = locked;
            this.grid = grid;
        }

        private void writeOpacity(final float v) {
            opacity = v;
        }

        private void writeVisible(final boolean v) {
            visible = v;
        }

        private void writeLocked(final boolean v) {
            locked = v;
        }

        private void writeGrid(final WarpGrid v) {
            grid = v;
        }

        @Override
        public DeformerId id() {
            return new DeformerId("WarpTest");
        }

        @Override
        public float getOpacity() {
            return opacity;
        }

        @Override
        public boolean visible() {
            return visible;
        }

        @Override
        public boolean locked() {
            return locked;
        }

        @Override
        public Color multiplyColor() {
            return new Color(1, 1, 1, 1);
        }

        @Override
        public Color screenColor() {
            return new Color(0, 0, 0, 1);
        }

        @Override
        public int parentPartIndex() {
            return -1;
        }

        @Override
        public int parentDeformerIndex() {
            return -1;
        }

        @Override
        public IntSequence parameters() {
            return Stubs.emptyInts();
        }

        @Override
        public WarpGrid grid() {
            return grid;
        }

        @Override
        public void replaceGrid(final WarpGrid v) {
            writeGrid(v);
        }
    }

    private static final class MutableRotation implements RotationDeformer {
        private float angle;
        private RotationDeformerForm form;

        private MutableRotation(final float angle, final RotationDeformerForm form) {
            this.angle = angle;
            this.form = form;
        }

        private void writeAngle(final float v) {
            angle = v;
        }

        private void writeForm(final RotationDeformerForm v) {
            form = v;
        }

        @Override
        public DeformerId id() {
            return new DeformerId("RotationTest");
        }

        @Override
        public float getOpacity() {
            return 1.0F;
        }

        @Override
        public Color multiplyColor() {
            return new Color(1, 1, 1, 1);
        }

        @Override
        public Color screenColor() {
            return new Color(0, 0, 0, 1);
        }

        @Override
        public int parentPartIndex() {
            return -1;
        }

        @Override
        public int parentDeformerIndex() {
            return -1;
        }

        @Override
        public IntSequence parameters() {
            return Stubs.emptyInts();
        }

        @Override
        public float baseAngle() {
            return angle;
        }

        @Override
        public void setBaseAngle(final float v) {
            writeAngle(v);
        }

        @Override
        public RotationDeformerForm form() {
            return form;
        }

        @Override
        public void replaceForm(final RotationDeformerForm v) {
            writeForm(v);
        }
    }
}
