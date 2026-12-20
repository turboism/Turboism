package dev.turboism.adapter.cubism.guide;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.guide.RuntimeModelingGuideState.GuideMetadata;
import dev.turboism.sdk.cubism.guide.GuideOrientation;
import java.util.List;
import java.util.Locale;
import java.util.Vector;
import javax.swing.JTable;
import javax.swing.event.TableModelEvent;
import javax.swing.event.TableModelListener;
import javax.swing.table.DefaultTableModel;
import org.junit.jupiter.api.Test;

final class NativeModelingGuideBridgeTest {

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
}
