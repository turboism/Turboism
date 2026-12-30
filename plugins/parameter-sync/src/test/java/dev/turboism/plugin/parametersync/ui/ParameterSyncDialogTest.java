package dev.turboism.plugin.parametersync.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.parametersync.domain.SyncRuleSet;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.Registration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class ParameterSyncDialogTest {

    private final PluginLocalization localization = new PluginLocalization() {
        @Override
        public Locale locale() {
            return Locale.ROOT;
        }

        @Override
        public String text(final String key) {
            return switch (key) {
                case "dialog.top.count" -> "Synchronized: %d parameter(s)";
                default -> key;
            };
        }

        @Override
        public String format(final String key, final Object... arguments) {
            return text(key);
        }

        @Override
        public boolean contains(final String key) {
            return true;
        }
    };

    @Test
    void dialogRendersAllParametersWithCheckboxes() {
        final DummyModel model = new DummyModel("m1");
        model.addParam("ParamA", -30.0f, 30.0f);
        model.addParam("ParamB", 0.0f, 1.0f);

        final SyncRuleSet ruleSet = new SyncRuleSet();
        ruleSet.setSynchronized("ParamA", true);
        ruleSet.setSynchronized("ParamB", true);

        final ParameterSyncDialog dialog = new ParameterSyncDialog(model, "ParamA", ruleSet, null, localization);

        assertEquals(2, dialog.table().getRowCount());
        assertTrue((Boolean) dialog.table().getValueAt(0, 0));
        assertTrue(((String) dialog.table().getValueAt(0, 1)).contains("ParamA"));
        assertTrue((Boolean) dialog.table().getValueAt(1, 0));
        assertTrue(((String) dialog.table().getValueAt(1, 1)).contains("ParamB"));

        assertNotNull(dialog.countLabel());
        assertTrue(dialog.countLabel().getText().contains("2"));

        dialog.dispose();
    }

    @Test
    void dialogTogglesGlobalEnabledState() {
        final DummyModel model = new DummyModel("m1");
        final SyncRuleSet ruleSet = new SyncRuleSet();
        assertTrue(ruleSet.isGlobalEnabled());

        final ParameterSyncDialog dialog = new ParameterSyncDialog(model, null, ruleSet, null, localization);

        dialog.globalEnabledCheck().doClick();
        assertFalse(ruleSet.isGlobalEnabled());

        dialog.globalEnabledCheck().doClick();
        assertTrue(ruleSet.isGlobalEnabled());

        dialog.dispose();
    }

    @Test
    void togglingCheckboxUpdatesRuleSetAndCountLabel() {
        final DummyModel model = new DummyModel("m1");
        model.addParam("ParamA", 0.0f, 1.0f);
        model.addParam("ParamB", 0.0f, 1.0f);

        final SyncRuleSet ruleSet = new SyncRuleSet();
        final ParameterSyncDialog dialog = new ParameterSyncDialog(model, null, ruleSet, null, localization);

        assertEquals(0, ruleSet.synchronizedCount());

        // Check first parameter
        dialog.table().setValueAt(true, 0, 0);
        assertTrue(ruleSet.isSynchronized("ParamA"));
        assertTrue(dialog.countLabel().getText().contains("1"));

        // Uncheck
        dialog.table().setValueAt(false, 0, 0);
        assertFalse(ruleSet.isSynchronized("ParamA"));
        assertTrue(dialog.countLabel().getText().contains("0"));

        dialog.dispose();
    }

    @Test
    void currentColumnUpdatesFromParameterValueEventsAndUnsubscribesOnDispose() throws Exception {
        final DummyModel model = new DummyModel("m1");
        model.addParam("ParamA", 0.0f, 1.0f);
        model.addParam("ParamB", 0.0f, 1.0f);
        final Parameter paramB = model.parameters().find(new ParameterId("ParamB"));

        final List<Consumer<ParameterValueEvent.On>> listeners = new CopyOnWriteArrayList<>();
        final EventBus eventBus = new EventBus() {
            @Override
            @SuppressWarnings("unchecked")
            public <E extends TurboismEvent> Registration subscribe(
                    final Class<E> eventType, final Consumer<E> handler) {
                if (eventType == ParameterValueEvent.On.class) {
                    final Consumer<ParameterValueEvent.On> typed = (Consumer<ParameterValueEvent.On>) handler;
                    listeners.add(typed);
                    return () -> listeners.remove(typed);
                }
                return () -> {};
            }

            @Override
            public void publish(final TurboismEvent event) {}
        };

        final ParameterSyncDialog dialog =
                new ParameterSyncDialog(model, null, new SyncRuleSet(), null, localization, eventBus);
        final AtomicInteger currentColUpdates = new AtomicInteger();
        dialog.table().getModel().addTableModelListener(e -> {
            if (e.getColumn() == 3 && e.getFirstRow() == 1) {
                currentColUpdates.incrementAndGet();
            }
        });

        assertEquals(1, listeners.size(), "dialog must subscribe to ParameterValueEvent.On");
        paramB.setValue(0.75f);
        for (final Consumer<ParameterValueEvent.On> listener : listeners) {
            listener.accept(new ParameterValueEvent.On(paramB, 0.0f, 0.75f));
        }
        SwingUtilities.invokeAndWait(() -> {});

        assertEquals(1, currentColUpdates.get(), "matching Current Value cell must refresh on ParameterValueEvent.On");
        assertEquals("0.75", dialog.table().getValueAt(1, 3));

        dialog.dispose();
        assertTrue(listeners.isEmpty(), "disposing dialog must close its ParameterValueEvent.On subscription");
    }

    @Test
    void reopeningDialogWhileGloballyDisabledPreservesCheckedParameters() {
        final DummyModel model = new DummyModel("m1");
        model.addParam("ParamA", 0.0f, 1.0f);
        model.addParam("ParamB", 0.0f, 1.0f);

        final SyncRuleSet ruleSet = new SyncRuleSet();
        ruleSet.setSynchronized("ParamA", true);
        ruleSet.setSynchronized("ParamB", true);
        ruleSet.setGlobalEnabled(false);

        final ParameterSyncDialog dialog = new ParameterSyncDialog(model, null, ruleSet, null, localization);

        assertFalse(dialog.globalEnabledCheck().isSelected());
        assertTrue((Boolean) dialog.table().getValueAt(0, 0));
        assertTrue((Boolean) dialog.table().getValueAt(1, 0));
        assertTrue(dialog.countLabel().getText().contains("2"));

        // Re-enable global sync via the top checkbox
        dialog.globalEnabledCheck().doClick();
        assertTrue(ruleSet.isGlobalEnabled());
        assertTrue(ruleSet.isSynchronized("ParamA"));
        assertTrue(ruleSet.isSynchronized("ParamB"));

        dialog.dispose();
    }

    @Test
    void dialogManagesNamedGroupsAndPersistsImmediately() {
        final DummyModel model = new DummyModel("m1");
        model.addParam("ParamHandL", -1.0f, 1.0f);
        model.addParam("ParamHandR", -1.0f, 1.0f);
        model.addParam("ParamAngleX", -30.0f, 30.0f);
        model.addParam("ParamBodyAngleX", -10.0f, 10.0f);

        final SyncRuleSet ruleSet = new SyncRuleSet();
        final AtomicInteger saveCalls = new AtomicInteger();
        final ParameterSyncDialog dialog =
                new ParameterSyncDialog(model, null, ruleSet, id -> saveCalls.incrementAndGet(), localization);
        try {
            // Create first named group
            final var hands = dialog.createGroup("Hands Mirror");
            assertNotNull(hands);
            assertEquals(hands.id(), dialog.selectedGroupId());
            assertEquals(1, saveCalls.get());

            dialog.table().setValueAt(true, 0, ParameterSyncDialog.COL_SYNC);
            dialog.table().setValueAt(true, 1, ParameterSyncDialog.COL_SYNC);
            dialog.table()
                    .setValueAt(
                            dev.turboism.plugin.parametersync.domain.SyncMode.NORMALIZED_INVERTED,
                            1,
                            ParameterSyncDialog.COL_MODE);

            // Create second named group and switch between them
            final var headBody = dialog.createGroup("Head Body");
            assertEquals(headBody.id(), dialog.selectedGroupId());
            assertFalse((Boolean) dialog.table().getValueAt(0, ParameterSyncDialog.COL_SYNC));

            dialog.table().setValueAt(true, 2, ParameterSyncDialog.COL_SYNC);
            dialog.table().setValueAt(true, 3, ParameterSyncDialog.COL_SYNC);

            // Rename active group
            assertTrue(dialog.renameSelectedGroup("Head-Body Link"));
            assertEquals(
                    "Head-Body Link",
                    ruleSet.findRule(headBody.id()).orElseThrow().name());

            // Toggle group enable flag independently
            assertTrue(dialog.groupEnabledCheck().isSelected());
            dialog.groupEnabledCheck().doClick();
            assertFalse(ruleSet.findRule(headBody.id()).orElseThrow().enabled());
            assertTrue(ruleSet.findRule(hands.id()).orElseThrow().enabled());

            // Switch back to Hands Mirror and verify rows restore
            assertTrue(dialog.selectGroup(hands.id()));
            assertTrue((Boolean) dialog.table().getValueAt(0, ParameterSyncDialog.COL_SYNC));
            assertTrue((Boolean) dialog.table().getValueAt(1, ParameterSyncDialog.COL_SYNC));
            assertEquals(
                    dev.turboism.plugin.parametersync.domain.SyncMode.NORMALIZED_INVERTED,
                    dialog.table().getValueAt(1, ParameterSyncDialog.COL_MODE));

            // Delete Hands Mirror -> switches to remaining group
            assertTrue(dialog.deleteSelectedGroup());
            assertEquals(1, ruleSet.ruleCount());
            assertEquals(headBody.id(), dialog.selectedGroupId());
            assertTrue(saveCalls.get() >= 6);
        } finally {
            dialog.dispose();
        }
    }

    @Test
    void ratioAndOffsetAreEditableOnlyInRatioModeAndRejectInvalidInputs() {
        final DummyModel model = new DummyModel("m1");
        model.addParam("ParamAngleX", -30.0f, 30.0f);
        model.addParam("ParamBodyAngleX", -10.0f, 10.0f);

        final SyncRuleSet ruleSet = new SyncRuleSet();
        final AtomicInteger saveCalls = new AtomicInteger();
        final ParameterSyncDialog dialog =
                new ParameterSyncDialog(model, null, ruleSet, id -> saveCalls.incrementAndGet(), localization);
        try {
            final var tableModel = dialog.table().getModel();
            // Unchecked row: mode, ratio, offset are not editable
            assertFalse(tableModel.isCellEditable(1, ParameterSyncDialog.COL_MODE));
            assertFalse(tableModel.isCellEditable(1, ParameterSyncDialog.COL_RATIO));
            assertFalse(tableModel.isCellEditable(1, ParameterSyncDialog.COL_OFFSET));

            // Check row -> mode becomes editable, ratio/offset still locked in NORMALIZED_RANGE
            dialog.table().setValueAt(true, 1, ParameterSyncDialog.COL_SYNC);
            assertTrue(tableModel.isCellEditable(1, ParameterSyncDialog.COL_MODE));
            assertFalse(tableModel.isCellEditable(1, ParameterSyncDialog.COL_RATIO));
            assertFalse(tableModel.isCellEditable(1, ParameterSyncDialog.COL_OFFSET));

            // Switch to RATIO mode -> ratio and offset become editable
            dialog.table()
                    .setValueAt(
                            dev.turboism.plugin.parametersync.domain.SyncMode.RATIO, 1, ParameterSyncDialog.COL_MODE);
            assertTrue(tableModel.isCellEditable(1, ParameterSyncDialog.COL_RATIO));
            assertTrue(tableModel.isCellEditable(1, ParameterSyncDialog.COL_OFFSET));

            // Valid ratio & offset persist
            dialog.table().setValueAt("0.5", 1, ParameterSyncDialog.COL_RATIO);
            dialog.table().setValueAt("-1.25", 1, ParameterSyncDialog.COL_OFFSET);
            final var member = ruleSet.findRule(dialog.selectedGroupId())
                    .orElseThrow()
                    .member("ParamBodyAngleX")
                    .orElseThrow();
            assertEquals(0.5f, member.ratio(), 1e-4f);
            assertEquals(-1.25f, member.offset(), 1e-4f);

            // Invalid / non-finite values revert to previous valid values without saving
            final int savesBeforeInvalid = saveCalls.get();
            dialog.table().setValueAt("not-a-number", 1, ParameterSyncDialog.COL_RATIO);
            dialog.table().setValueAt("NaN", 1, ParameterSyncDialog.COL_OFFSET);
            dialog.table().setValueAt("Infinity", 1, ParameterSyncDialog.COL_RATIO);
            assertEquals(savesBeforeInvalid, saveCalls.get());
            final var afterInvalid = ruleSet.findRule(dialog.selectedGroupId())
                    .orElseThrow()
                    .member("ParamBodyAngleX")
                    .orElseThrow();
            assertEquals(0.5f, afterInvalid.ratio(), 1e-4f);
            assertEquals(-1.25f, afterInvalid.offset(), 1e-4f);
        } finally {
            dialog.dispose();
        }
    }

    private static final class DummyModel implements CubismModel {
        private final String guid;
        private final Map<String, DummyParameter> params = new LinkedHashMap<>();

        DummyModel(final String guid) {
            this.guid = guid;
        }

        void addParam(final String id, final float min, final float max) {
            params.put(id, new DummyParameter(id, min, max));
        }

        @Override
        public ModelId id() {
            return new ModelId(guid);
        }

        @Override
        public String name() {
            return "DummyModel";
        }

        @Override
        public Parameters parameters() {
            return new Parameters() {
                @Override
                public List<Parameter> all() {
                    return new ArrayList<>(params.values());
                }

                @Override
                public Parameter find(final ParameterId id) {
                    final DummyParameter p = params.get(id.value());
                    if (p == null) throw new NoSuchElementException(id.value());
                    return p;
                }

                @Override
                public Optional<Parameter> findById(final ParameterId id) {
                    return Optional.ofNullable(params.get(id.value()));
                }

                @Override
                public Optional<Parameter> findById(final String id) {
                    return Optional.ofNullable(params.get(id));
                }
            };
        }

        @Override
        public Parts parts() {
            return null;
        }

        @Override
        public Drawables drawables() {
            return null;
        }

        @Override
        public Deformers deformers() {
            return null;
        }

        @Override
        public Glues glues() {
            return null;
        }

        @Override
        public void update() {}
    }

    private static final class DummyParameter implements Parameter {
        private final String id;
        private final float min;
        private final float max;
        private float value;

        DummyParameter(final String id, final float min, final float max) {
            this.id = id;
            this.min = min;
            this.max = max;
            this.value = min;
        }

        @Override
        public ParameterId id() {
            return new ParameterId(id);
        }

        @Override
        public float getValue() {
            return value;
        }

        @Override
        public void setValue(final float value) {
            this.value = value;
        }

        @Override
        public float getMinimumValue() {
            return min;
        }

        @Override
        public float getMaximumValue() {
            return max;
        }

        @Override
        public float getDefaultValue() {
            return min;
        }
    }
}
