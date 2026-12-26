package dev.turboism.adapter.cubism.guide;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.guide.RuntimeModelingGuideState.GuideMetadata;
import dev.turboism.sdk.cubism.guide.GuideOrientation;
import dev.turboism.sdk.cubism.guide.ModelingGuide;
import dev.turboism.sdk.plugin.Registration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.Vector;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.event.TableModelEvent;
import javax.swing.event.TableModelListener;
import javax.swing.table.DefaultTableModel;
import org.junit.jupiter.api.Test;

final class NativeModelingGuideBridgeTest {

    @Test
    void lockFreeStateFlagsAndAngleSnapshotStayConsistentAcrossMutations() {
        final RuntimeModelingGuideState state = RuntimeModelingGuideState.shared();
        state.resetSession();
        try {
            assertFalse(state.hasAngleOverrides());
            assertFalse(state.hasAngleOverridesForModel("m1"));
            assertFalse(state.hasAngleOverridesForModel(null));
            assertFalse(state.hasListeners());
            assertEquals(0.0f, state.angleOverrideOrDefault("m1", "g1", 0.0f), 0.0001f);
            assertEquals(Optional.empty(), state.angleOverride(null, "g1"));
            assertEquals(Optional.empty(), state.angleOverride("m1", null));

            state.storeAngle("m1", "g1", 30.0f);
            assertTrue(state.hasAngleOverrides());
            assertTrue(state.hasAngleOverridesForModel("m1"));
            assertFalse(state.hasAngleOverridesForModel("m2"));
            assertEquals(30.0f, state.angleOverrideOrDefault("m1", "g1", 0.0f), 0.0001f);
            assertEquals(90.0f, state.angleOverrideOrDefault("m1", "g2", 90.0f), 0.0001f);
            assertEquals(Optional.of(30.0f), state.angleOverride("m1", "g1"));

            state.storeAngle("m1", "g1", null);
            assertFalse(state.hasAngleOverrides());
            assertFalse(state.hasAngleOverridesForModel("m1"));
            assertEquals(0.0f, state.angleOverrideOrDefault("m1", "g1", 0.0f), 0.0001f);

            state.storeAngle("m2", "g9", 120.0f);
            assertTrue(state.hasAngleOverrides());
            state.clearAngleOverrides();
            assertFalse(state.hasAngleOverrides());
            assertFalse(state.hasAngleOverridesForModel("m2"));

            final Registration registration = state.observe(ignored -> {});
            assertTrue(state.hasListeners());
            registration.close();
            assertFalse(state.hasListeners());

            state.storeAngle("m1", "g1", 45.0f);
            state.observe(ignored -> {});
            state.resetSession();
            assertFalse(state.hasAngleOverrides());
            assertFalse(state.hasListeners());
        } finally {
            state.resetSession();
        }
    }

    @Test
    void beforeGuidePassSkipsReflectionWhenIdleAndTracksViewSwitches() throws Exception {
        final ModelingGuideHostProfile profile =
                ModelingGuideHostProfile.forReviewedVersion("5.3.05").orElseThrow();
        final RuntimeModelingGuideState state = RuntimeModelingGuideState.shared();
        state.resetSession();
        try {
            NativeModelingGuideBridge.install(profile, state);

            final TrackingView view1 =
                    new TrackingView("model-1", List.of(new FakeHostGuide("g1", GuideOrientation.HORIZONTAL, 10.0f)));
            final TrackingOwner owner1 = new TrackingOwner(view1);
            final TrackingView view2 =
                    new TrackingView("model-2", List.of(new FakeHostGuide("g2", GuideOrientation.VERTICAL, 25.0f)));
            final TrackingOwner owner2 = new TrackingOwner(view2);

            // First pass on owner1 records currentView without reading model/guides.
            NativeModelingGuideBridge.beforeGuidePass(owner1);
            assertEquals(1, owner1.viewReads.get());
            assertEquals(0, view1.modelReads.get());

            // Subsequent passes on the same owner with no listeners/constraint do zero reflection.
            for (int i = 0; i < 5; i++) {
                NativeModelingGuideBridge.beforeGuidePass(owner1);
            }
            assertEquals(1, owner1.viewReads.get());
            assertEquals(0, view1.modelReads.get());

            // Switching tabs to owner2 refreshes currentView once, still without reading guides.
            NativeModelingGuideBridge.beforeGuidePass(owner2);
            assertEquals(1, owner2.viewReads.get());
            assertEquals(0, view2.modelReads.get());

            // On-demand currentGuides() reflects the switched view2.
            final List<ModelingGuide> guides = NativeModelingGuideBridge.currentGuides();
            assertEquals(1, guides.size());
            assertEquals("g2", guides.get(0).id().value());
            assertEquals("model-2", state.currentModelId());

            // Registering a listener enables event-driven refresh on subsequent beforeGuidePass calls.
            final AtomicReference<List<ModelingGuide>> observed = new AtomicReference<>();
            final Registration reg = NativeModelingGuideBridge.observe(observed::set);
            try {
                final int modelReadsBefore = view2.modelReads.get();
                view2.guides.add(new FakeHostGuide("g3", GuideOrientation.HORIZONTAL, 50.0f));
                SwingUtilities.invokeAndWait(() -> NativeModelingGuideBridge.beforeGuidePass(owner2));
                assertTrue(view2.modelReads.get() > modelReadsBefore);
                assertEquals(2, observed.get().size());
            } finally {
                reg.close();
            }

            // Removing the listener restores the zero-reflection fast path for owner2.
            final int owner2ReadsAfterClose = owner2.viewReads.get();
            final int view2ReadsAfterClose = view2.modelReads.get();
            NativeModelingGuideBridge.beforeGuidePass(owner2);
            assertEquals(owner2ReadsAfterClose, owner2.viewReads.get());
            assertEquals(view2ReadsAfterClose, view2.modelReads.get());
        } finally {
            NativeModelingGuideBridge.uninstall();
        }
    }

    @Test
    void snapToAngledGuidesShortCircuitsWithoutReflectionWhenUnoverriddenAndSnapsWhenOverridden() {
        final ModelingGuideHostProfile profile =
                ModelingGuideHostProfile.forReviewedVersion("5.3.05").orElseThrow();
        final RuntimeModelingGuideState state = RuntimeModelingGuideState.shared();
        state.resetSession();
        try {
            NativeModelingGuideBridge.install(profile, state);

            final TrackingView view = new TrackingView(
                    "active-model", List.of(new FakeHostGuide("g1", GuideOrientation.HORIZONTAL, 0.0f)));
            final TrackingActionPack actionPack = new TrackingActionPack(view);
            final FakeVector point = new FakeVector(510.0f, 10.5f);

            // Zero overrides: immediate O(1) short-circuit with zero reflective calls.
            assertFalse(NativeModelingGuideBridge.snapToAngledGuides(actionPack, point, false));
            assertEquals(0, actionPack.viewReads.get());
            assertEquals(0, view.modelReads.get());

            // Override only on a different model: short-circuits right after modelId without reading guides/camera.
            state.storeAngle("other-model", "g99", 45.0f);
            assertFalse(NativeModelingGuideBridge.snapToAngledGuides(actionPack, point, false));
            assertEquals(1, actionPack.viewReads.get());
            assertEquals(0, view.cameraReads.get());

            // Override on active model: snaps point onto the 45-degree guide line through (500, 0).
            state.storeAngle("active-model", "g1", 45.0f);
            assertTrue(NativeModelingGuideBridge.snapToAngledGuides(actionPack, point, false));
            assertEquals(510.25f, point.getX(), 0.001f);
            assertEquals(10.25f, point.getY(), 0.001f);
            assertEquals(1, view.snapGuids.size());
        } finally {
            NativeModelingGuideBridge.uninstall();
        }
    }

    @Test
    void constrainsDragDeltaToTheClosestGuideDirection() {
        final ModelingGuideHostProfile profile =
                ModelingGuideHostProfile.forReviewedVersion("5.3.05").orElseThrow();
        final RuntimeModelingGuideState state = RuntimeModelingGuideState.shared();
        state.resetSession();
        try {
            state.updateGuides("model-guide-test", List.of(new GuideMetadata("g1", GuideOrientation.HORIZONTAL, 0.0f)));
            state.setConstraintEnabled(true);
            NativeModelingGuideBridge.install(profile, state);

            final FakeVector horizontal = new FakeVector(5.0f, 4.0f);
            NativeModelingGuideBridge.constrainDelta(horizontal, null);
            assertEquals(5.0f, horizontal.getX(), 0.0001f);
            assertEquals(0.0f, horizontal.getY(), 0.0001f);

            state.updateGuides("model-guide-test", List.of(new GuideMetadata("g1", GuideOrientation.VERTICAL, 0.0f)));
            final FakeVector vertical = new FakeVector(5.0f, 4.0f);
            NativeModelingGuideBridge.constrainDelta(vertical, null);
            assertEquals(0.0f, vertical.getX(), 0.0001f);
            assertEquals(4.0f, vertical.getY(), 0.0001f);

            state.setConstraintEnabled(false);
            final FakeVector unconstrained = new FakeVector(5.0f, 4.0f);
            NativeModelingGuideBridge.constrainDelta(unconstrained, null);
            assertEquals(5.0f, unconstrained.getX(), 0.0001f);
            assertEquals(4.0f, unconstrained.getY(), 0.0001f);

            state.updateGuides(
                    "model-guide-test",
                    List.of(
                            new GuideMetadata("g1", GuideOrientation.HORIZONTAL, 0.0f),
                            new GuideMetadata("g2", GuideOrientation.VERTICAL, 0.0f)));
            state.storeAngle("model-guide-test", "g1", 45.0f);
            state.storeAngle("model-guide-test", "g2", 135.0f);
            state.setConstraintEnabled(true);
            final FakeVector nearest = new FakeVector(10.0f, 8.0f);
            NativeModelingGuideBridge.constrainDelta(nearest, null);
            assertEquals(9.0f, nearest.getX(), 0.001f);
            assertEquals(9.0f, nearest.getY(), 0.001f);

            final FakeVector foreignView = new FakeVector(5.0f, 4.0f);
            NativeModelingGuideBridge.constrainDelta(foreignView, new ForeignActionPack());
            assertEquals(5.0f, foreignView.getX(), 0.0001f);
            assertEquals(4.0f, foreignView.getY(), 0.0001f);
        } finally {
            NativeModelingGuideBridge.uninstall();
        }
    }

    @Test
    void addsEditableGuideAngleColumnAndRoutesEditsThroughBridge() {
        final ModelingGuideHostProfile profile =
                ModelingGuideHostProfile.forReviewedVersion("5.3.05").orElseThrow();
        final RuntimeModelingGuideState state = RuntimeModelingGuideState.shared();
        state.resetSession();
        try {
            state.updateGuides(
                    "model-guide-test",
                    List.of(
                            new GuideMetadata("g1", GuideOrientation.HORIZONTAL, 24.0f),
                            new GuideMetadata("g2", GuideOrientation.VERTICAL, 40.0f)));
            NativeModelingGuideBridge.install(profile, state);

            final GuideSettingsPanelFixture panel = new GuideSettingsPanelFixture();
            panel.j.setLocale(Locale.ENGLISH);
            GuideSettingsAngleColumn.decorate(panel);

            final JTable table = panel.j;
            assertEquals(6, table.getColumnCount(), "native 5 columns plus angle; hidden guid removed");
            assertEquals("Angle (°)", table.getColumnName(table.getColumnCount() - 1));
            final int angleColumn = table.getColumnCount() - 1;
            assertEquals("0.0", table.getValueAt(0, angleColumn));
            assertTrue(table.isCellEditable(0, angleColumn));
            table.setValueAt("45", 0, angleColumn);
            assertEquals(45.0f, state.snapshot().get(0).angleDegrees(), 0.001f);
            assertEquals("45.0", table.getValueAt(0, angleColumn));
            assertEquals("90.0", table.getValueAt(1, angleColumn));
            table.setValueAt("120", 1, angleColumn);
            assertEquals(120.0f, state.snapshot().get(1).angleDegrees(), 0.001f);
            assertEquals(45.0f, state.snapshot().get(0).angleDegrees(), 0.001f);
            assertEquals(0, panel.nativeEvents, "angle edits must not reach the native column switch");

            panel.delegate.setValueAt(Float.valueOf(96.0f), 0, 2);
            assertEquals(1, panel.nativeEvents, "native column edits still reach Cubism");
            assertFalse(table.isCellEditable(0, 0));
        } finally {
            NativeModelingGuideBridge.uninstall();
        }
    }

    /** Mirrors the reviewed settings panel fields read by the angle-column decorator. */
    public static final class GuideSettingsPanelFixture {
        private final JTable j;
        private final TableModelListener m;
        private final TrackingTableModel delegate;
        private int nativeEvents;

        GuideSettingsPanelFixture() {
            final Vector<Object> columns = new Vector<>();
            columns.add("No");
            columns.add("Type");
            columns.add("Position");
            columns.add("Color");
            columns.add("Memo");
            columns.add("Guid");
            final Vector<Vector<Object>> rows = new Vector<>();
            final Vector<Object> row = new Vector<>();
            row.add(1);
            row.add(GuideOrientation.HORIZONTAL);
            row.add(24.0f);
            row.add(java.awt.Color.WHITE);
            row.add("");
            row.add("g1");
            rows.add(row);
            final Vector<Object> second = new Vector<>();
            second.add(2);
            second.add(GuideOrientation.VERTICAL);
            second.add(40.0f);
            second.add(java.awt.Color.WHITE);
            second.add("");
            second.add("g2");
            rows.add(second);
            delegate = new TrackingTableModel(rows, columns);
            m = event -> {
                if (event instanceof TableModelEvent) {
                    nativeEvents++;
                }
            };
            j = new JTable(delegate);
            j.removeColumn(j.getColumnModel().getColumn(5));
        }
    }

    private static final class TrackingTableModel extends DefaultTableModel {
        TrackingTableModel(final Vector<Vector<Object>> rows, final Vector<Object> columns) {
            super(rows, columns);
        }

        @Override
        public boolean isCellEditable(final int row, final int column) {
            return column > 0;
        }
    }

    public static final class ForeignActionPack {
        public Object ae() {
            return new Object();
        }
    }

    public static final class FakeVector {
        private float x;
        private float y;

        public FakeVector(final float x, final float y) {
            this.x = x;
            this.y = y;
        }

        public float getX() {
            return x;
        }

        public void setX(final float x) {
            this.x = x;
        }

        public float getY() {
            return y;
        }

        public void setY(final float y) {
            this.y = y;
        }
    }

    public static final class TrackingOwner {
        private final TrackingView view;
        final AtomicInteger viewReads = new AtomicInteger();

        TrackingOwner(final TrackingView view) {
            this.view = view;
        }

        public Object a() {
            viewReads.incrementAndGet();
            return view;
        }
    }

    public static final class TrackingActionPack {
        private final TrackingView view;
        final AtomicInteger viewReads = new AtomicInteger();

        TrackingActionPack(final TrackingView view) {
            this.view = view;
        }

        public Object ae() {
            viewReads.incrementAndGet();
            return view;
        }
    }

    public static final class TrackingView {
        final String modelId;
        final List<FakeHostGuide> guides;
        final Set<Object> snapGuids = new HashSet<>();
        final AtomicInteger modelReads = new AtomicInteger();
        final AtomicInteger cameraReads = new AtomicInteger();

        TrackingView(final String modelId, final List<FakeHostGuide> guides) {
            this.modelId = modelId;
            this.guides = new ArrayList<>(guides);
        }

        public Object getModel() {
            modelReads.incrementAndGet();
            return new FakeModel(new FakeModelSource(modelId, guides));
        }

        public Object getCompletePack() {
            return new FakeCompletePack();
        }

        public Object getCameraManager() {
            cameraReads.incrementAndGet();
            return new FakeCamera();
        }

        public Set<Object> getSnapGuideGuids() {
            return snapGuids;
        }
    }

    public static final class FakeModel {
        private final FakeModelSource source;

        FakeModel(final FakeModelSource source) {
            this.source = source;
        }

        public Object getSource() {
            return source;
        }
    }

    public static final class FakeModelSource {
        private final String modelId;
        private final List<FakeHostGuide> guides;

        FakeModelSource(final String modelId, final List<FakeHostGuide> guides) {
            this.modelId = modelId;
            this.guides = guides;
        }

        public Object getGuid() {
            return new FakeGuid(modelId);
        }

        public Object getGuides() {
            return new FakeGuidesSetting(guides);
        }

        public Object getCanvas() {
            return new FakeCanvas();
        }
    }

    public static final class FakeGuidesSetting {
        private final List<FakeHostGuide> guides;

        FakeGuidesSetting(final List<FakeHostGuide> guides) {
            this.guides = guides;
        }

        public List<FakeHostGuide> getGuidesModeling() {
            return guides;
        }
    }

    public static final class FakeHostGuide {
        private final FakeGuid guid;
        private final GuideOrientation orientation;
        private final float position;

        FakeHostGuide(final String id, final GuideOrientation orientation, final float position) {
            this.guid = new FakeGuid(id);
            this.orientation = orientation;
            this.position = position;
        }

        public Object getGuid() {
            return guid;
        }

        public GuideOrientation getType() {
            return orientation;
        }

        public float getPosition() {
            return position;
        }
    }

    public static final class FakeGuid {
        private final String id;

        FakeGuid(final String id) {
            this.id = id;
        }

        public String getUuidString() {
            return id;
        }
    }

    public static final class FakeCanvas {
        public int getPixelWidth() {
            return 1000;
        }

        public int getPixelHeight() {
            return 1000;
        }
    }

    public static final class FakeCompletePack {
        public boolean isSnapToGuide() {
            return true;
        }

        public boolean isVisibleGuideModeling() {
            return true;
        }
    }

    public static final class FakeCamera {
        public float getCameraScale() {
            return 5.0f;
        }
    }
}
