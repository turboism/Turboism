package dev.turboism.adapter.cubism.textureatlas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javax.swing.JComboBox;
import javax.swing.JPanel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

class TextureAtlasAutoLayoutDialogTransformerTest {

    @Test
    void invokesTheIngressAtTheEndOfTheConstructorAndStillCompletesConstruction() throws Exception {
        final String key = "test.texture-atlas.dialog-ingress";
        final AtomicReference<Object> received = new AtomicReference<>();
        final AtomicBoolean constructionCompleted = new AtomicBoolean();
        System.getProperties().put(key, (Consumer<Object>) received::set);
        try {
            final TextureAtlasAutoLayoutDialogTransformer transformer = new TextureAtlasAutoLayoutDialogTransformer(
                    "fixture/AtlasDialog", "(Ljava/lang/Object;)V", null, key);
            final byte[] transformed =
                    transformer.transform(null, null, "fixture/AtlasDialog", null, null, fixtureClass());
            final FixtureLoader loader = new FixtureLoader(null);
            final Class<?> type = loader.define("fixture.AtlasDialog", transformed);
            final Object instance = type.getConstructor(Object.class).newInstance(new Object());
            assertEquals(instance, received.get());
            constructionCompleted.set(true);
        } finally {
            System.getProperties().remove(key);
        }
        assertTrue(constructionCompleted.get());
    }

    @Test
    void transformationDoesNotCreateDedicatedDiagnosticLog(@TempDir final Path home) {
        final String previousHome = System.getProperty("turboism.home");
        System.setProperty("turboism.home", home.toString());
        try {
            final TextureAtlasAutoLayoutDialogTransformer transformer = new TextureAtlasAutoLayoutDialogTransformer(
                    "fixture/AtlasDialog", "(Ljava/lang/Object;)V", null, "test.texture-atlas.dialog-ingress.no-log");

            final byte[] transformed =
                    transformer.transform(null, null, "fixture/AtlasDialog", null, null, fixtureClass());

            assertNotNull(transformed);
            assertFalse(Files.exists(home.resolve("logs").resolve("dialog-transform.log")));
        } finally {
            if (previousHome == null) {
                System.clearProperty("turboism.home");
            } else {
                System.setProperty("turboism.home", previousHome);
            }
        }
    }

    private static TextureAtlasAutoLayoutDialogContributor contributor() {
        return contributor(new RuntimeTextureAtlasLayoutAlgorithmRegistry());
    }

    private static TextureAtlasAutoLayoutDialogContributor contributor(
            final RuntimeTextureAtlasLayoutAlgorithmRegistry registry) {
        registry.register(new dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutAlgorithm(
                "maxrects",
                "MaxRects-BSSF",
                true,
                (items, constraints) -> new dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutPlan(
                        4096, 4096, 1, java.util.List.of())));
        registry.register(new dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutAlgorithm(
                "dalsoo",
                "Dalsoo Polygon",
                true,
                true,
                (items, constraints) -> new dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutPlan(
                        4096, 4096, 1, java.util.List.of())));
        return new TextureAtlasAutoLayoutDialogContributor(registry, java.util.Locale.ENGLISH);
    }

    @Test
    void contributorIngressSwallowsItsOwnFailures() throws Exception {
        final String key = "test.texture-atlas.dialog-ingress.safe";
        System.getProperties().put(key, contributor().ingress());
        try {
            final TextureAtlasAutoLayoutDialogTransformer transformer = new TextureAtlasAutoLayoutDialogTransformer(
                    "fixture/AtlasDialog", "(Ljava/lang/Object;)V", null, key);
            final byte[] transformed =
                    transformer.transform(null, null, "fixture/AtlasDialog", null, null, fixtureClass());
            final FixtureLoader loader = new FixtureLoader(null);
            final Class<?> type = loader.define("fixture.AtlasDialog", transformed);
            final Object instance = type.getConstructor(Object.class).newInstance(new Object());
            assertNotNull(instance);
        } finally {
            System.getProperties().remove(key);
        }
    }

    @Test
    void missingIngressLeavesTheConstructorUntouched() throws Exception {
        final String key = "test.texture-atlas.dialog-ingress.missing";
        final TextureAtlasAutoLayoutDialogTransformer transformer =
                new TextureAtlasAutoLayoutDialogTransformer("fixture/AtlasDialog", "(Ljava/lang/Object;)V", null, key);
        final byte[] transformed = transformer.transform(null, null, "fixture/AtlasDialog", null, null, fixtureClass());
        final FixtureLoader loader = new FixtureLoader(null);
        final Class<?> type = loader.define("fixture.AtlasDialog", transformed);
        final Object instance = type.getConstructor(Object.class).newInstance(new Object());
        assertNotNull(instance);
    }

    @Test
    void emptyRegistryLeavesTheNativePanelUntouched() {
        final JPanel center = new JPanel(new GridBagLayout());
        final GridBagLayout grid = (GridBagLayout) center.getLayout();
        final JPanel spacer = new JPanel();
        final GridBagConstraints spacerConstraints = new GridBagConstraints();
        spacerConstraints.gridy = 5;
        center.add(spacer, spacerConstraints);
        final RuntimeTextureAtlasLayoutAlgorithmRegistry registry = new RuntimeTextureAtlasLayoutAlgorithmRegistry();

        new TextureAtlasAutoLayoutDialogContributor(registry, java.util.Locale.ENGLISH).injectInto(center);

        assertEquals(1, center.getComponentCount());
        assertEquals(5, grid.getConstraints(spacer).gridy);
    }

    @Test
    void contributorKeepsLaterNativeRowsSeparateFromContributedControls() {
        final JPanel center = new JPanel(new GridBagLayout());
        final GridBagLayout grid = (GridBagLayout) center.getLayout();
        final javax.swing.JLabel nativeLabel = new javax.swing.JLabel("Native texture option");
        final GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridx = 0;
        constraints.gridy = 7;
        constraints.gridheight = 2;
        center.add(nativeLabel, constraints);
        contributor().injectInto(center);
        center.setSize(center.getPreferredSize());
        center.doLayout();
        for (java.awt.Component component : center.getComponents()) {
            if (component == nativeLabel) continue;
            assertTrue(grid.getConstraints(component).gridy >= 9);
            assertFalse(nativeLabel.getBounds().intersects(component.getBounds()));
        }
    }

    @Test
    void contributorAddsAlgorithmComboAndPersistsSelection() {
        final JPanel center = new JPanel(new GridBagLayout());
        final GridBagLayout grid = (GridBagLayout) center.getLayout();
        final JPanel spacer = new JPanel();
        final GridBagConstraints spacerConstraints = new GridBagConstraints();
        spacerConstraints.gridy = 5;
        center.add(spacer, spacerConstraints);
        final RuntimeTextureAtlasLayoutAlgorithmRegistry registry = new RuntimeTextureAtlasLayoutAlgorithmRegistry();
        registry.selectionState()
                .select(new dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutSelection(
                        TextureAtlasAutoLayoutDialogContributor.ALGO_MAXRECTS, false));
        try {
            contributor(registry).injectInto(center);
            assertEquals(16, grid.getConstraints(spacer).gridy);

            JComboBox<?> combo = null;
            for (java.awt.Component component : center.getComponents()) {
                if (component instanceof JComboBox<?> candidate
                        && candidate.getItemCount() > 0
                        && "Native (Cubism)".equals(candidate.getItemAt(0))) {
                    combo = candidate;
                }
            }
            assertNotNull(combo);
            assertEquals(1, combo.getSelectedIndex());
            assertEquals("MaxRects-BSSF", combo.getItemAt(combo.getSelectedIndex()));
            assertEquals(3, combo.getItemCount());
            assertEquals(
                    TextureAtlasAutoLayoutDialogContributor.ALGO_MAXRECTS,
                    System.getProperty(TextureAtlasAutoLayoutDialogContributor.ALGORITHM_KEY));

            combo.setSelectedIndex(0);
            // The synthetic native entry selects the "native" id through the runtime
            // selection and mirrors it onto the bridge property.
            assertEquals(
                    TextureAtlasAutoLayoutDialogContributor.ALGO_NATIVE,
                    registry.selectionState().selection().algorithmId());
            assertEquals(
                    TextureAtlasAutoLayoutDialogContributor.ALGO_NATIVE,
                    System.getProperty(TextureAtlasAutoLayoutDialogContributor.ALGORITHM_KEY));
        } finally {
            System.getProperties().remove(TextureAtlasAutoLayoutDialogContributor.ALGORITHM_KEY);
        }
    }

    @Test
    void validationObserverReceivesOnlyCompleteInjectedControls() {
        final JPanel center = new JPanel(new GridBagLayout());
        final AtomicReference<Object> received = new AtomicReference<>();
        System.getProperties()
                .put(TextureAtlasAutoLayoutDialogContributor.VALIDATION_OBSERVER_KEY, (Consumer<Object>) received::set);
        try {
            contributor().injectInto(center);

            final var observation = (TextureAtlasAutoLayoutDialogContributor.DialogObservation) received.get();
            assertNotNull(observation);
            assertEquals(center, observation.center());
            assertEquals("Layout algorithm", observation.algorithmLabel().getText());
            assertEquals(3, observation.algorithmCombo().getItemCount());
            assertEquals("Parallel search", observation.parallelLabel().getText());
            assertNotNull(observation.parallelCheck());
            assertEquals(2, observation.algorithms().size());
            assertTrue(observation.optionControls().containsKey("rotation"));
            assertTrue(observation.optionControls().containsKey("lockPreset"));
            assertTrue(observation.optionControls().containsKey("scaleMode"));
            assertTrue(observation.optionControls().containsKey("fixedScale"));
            assertTrue(observation.optionControls().containsKey("autoScaleTolerance"));
            assertTrue(observation.optionControls().containsKey("autoScaleMaxTry"));
            assertTrue(observation.optionControls().containsKey("kernel"));
        } finally {
            System.getProperties().remove(TextureAtlasAutoLayoutDialogContributor.VALIDATION_OBSERVER_KEY);
        }
    }

    @Test
    void emptyRegistryDoesNotNotifyValidationObserver() {
        final AtomicReference<Object> received = new AtomicReference<>();
        System.getProperties()
                .put(TextureAtlasAutoLayoutDialogContributor.VALIDATION_OBSERVER_KEY, (Consumer<Object>) received::set);
        try {
            new TextureAtlasAutoLayoutDialogContributor(
                            new RuntimeTextureAtlasLayoutAlgorithmRegistry(), java.util.Locale.ENGLISH)
                    .injectInto(new JPanel(new GridBagLayout()));

            assertEquals(null, received.get());
        } finally {
            System.getProperties().remove(TextureAtlasAutoLayoutDialogContributor.VALIDATION_OBSERVER_KEY);
        }
    }

    @Test
    void contributorFailsOpenOnNonDialogInput() {
        contributor().ingress().accept(new Object());
        assertTrue(true);
    }

    @Test
    void contributorFailsOpenOnNonGridBagPanel() {
        final JPanel plain = new JPanel();
        contributor().injectInto(plain);
        assertTrue(true);
    }

    @Test
    void parallelCheckboxDisabledForNonParallelAlgorithm() {
        final JPanel center = new JPanel(new GridBagLayout());
        final RuntimeTextureAtlasLayoutAlgorithmRegistry registry = new RuntimeTextureAtlasLayoutAlgorithmRegistry();
        // Explicit native selection is stored under the "native" id, distinct from unset.
        registry.selectionState()
                .select(new dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutSelection("native", true));
        try {
            contributor(registry).injectInto(center);
            javax.swing.JCheckBox check = null;
            javax.swing.JComboBox<?> combo = null;
            for (java.awt.Component component : center.getComponents()) {
                if (component instanceof javax.swing.JCheckBox candidate) check = candidate;
                if (component instanceof javax.swing.JComboBox<?> candidate
                        && candidate.getItemCount() > 0
                        && "Native (Cubism)".equals(candidate.getItemAt(0))) {
                    combo = candidate;
                }
            }
            assertNotNull(check);
            assertNotNull(combo);
            assertEquals(0, combo.getSelectedIndex());
            assertFalse(check.isEnabled());
            assertFalse(check.isSelected());
            assertEquals("false", System.getProperty(TextureAtlasAutoLayoutDialogContributor.PARALLEL_KEY));
            assertFalse(registry.selectionState().selection().parallel());

            combo.setSelectedIndex(1);
            assertTrue(check.isEnabled());
        } finally {
            System.getProperties().remove(TextureAtlasAutoLayoutDialogContributor.ALGORITHM_KEY);
            System.getProperties().remove(TextureAtlasAutoLayoutDialogContributor.PARALLEL_KEY);
        }
    }

    @Test
    void polygonOptionControlsEnabledOnlyForPolygonAlgorithms() {
        final JPanel center = new JPanel(new GridBagLayout());
        final AtomicReference<Object> received = new AtomicReference<>();
        System.getProperties()
                .put(TextureAtlasAutoLayoutDialogContributor.VALIDATION_OBSERVER_KEY, (Consumer<Object>) received::set);
        System.getProperties().put(TextureAtlasAutoLayoutDialogContributor.ALGORITHM_KEY, "native");
        try {
            contributor().injectInto(center);
            final var observation = (TextureAtlasAutoLayoutDialogContributor.DialogObservation) received.get();
            assertNotNull(observation);
            for (final var control : observation.optionControls().values()) {
                assertFalse(control.isEnabled(), "non-polygon algorithm must disable option controls");
            }
            // dalsoo declares supportsPolygonOptions
            observation.algorithmCombo().setSelectedIndex(2);
            for (final var control : observation.optionControls().values()) {
                assertTrue(
                        control.isEnabled()
                                || control == observation.optionControls().get("fixedScale"),
                        "polygon algorithm must enable option controls");
            }
            // back to a rect-only algorithm: everything disabled again
            observation.algorithmCombo().setSelectedIndex(1);
            for (final var control : observation.optionControls().values()) {
                assertFalse(control.isEnabled());
            }
        } finally {
            System.getProperties().remove(TextureAtlasAutoLayoutDialogContributor.VALIDATION_OBSERVER_KEY);
            System.getProperties().remove(TextureAtlasAutoLayoutDialogContributor.ALGORITHM_KEY);
        }
    }

    @Test
    void scaleModeGatesScaleFields() {
        final JPanel center = new JPanel(new GridBagLayout());
        final AtomicReference<Object> received = new AtomicReference<>();
        System.getProperties()
                .put(TextureAtlasAutoLayoutDialogContributor.VALIDATION_OBSERVER_KEY, (Consumer<Object>) received::set);
        try {
            contributor().injectInto(center);
            final var observation = (TextureAtlasAutoLayoutDialogContributor.DialogObservation) received.get();
            assertNotNull(observation);
            observation.algorithmCombo().setSelectedIndex(2); // dalsoo
            @SuppressWarnings("unchecked")
            final JComboBox<String> scaleMode =
                    (JComboBox<String>) observation.optionControls().get("scaleMode");
            final var fixedScale = observation.optionControls().get("fixedScale");
            final var tolerance = observation.optionControls().get("autoScaleTolerance");
            final var maxTry = observation.optionControls().get("autoScaleMaxTry");
            // auto mode (default): fixedScale off, tolerance/maxTry on
            assertFalse(fixedScale.isEnabled());
            assertTrue(tolerance.isEnabled());
            assertTrue(maxTry.isEnabled());
            scaleMode.setSelectedIndex(1); // fixed
            assertEquals("false", System.getProperty(TextureAtlasAutoLayoutDialogContributor.AUTO_SCALE_KEY));
            assertTrue(fixedScale.isEnabled());
            assertFalse(tolerance.isEnabled());
            assertFalse(maxTry.isEnabled());
            scaleMode.setSelectedIndex(0); // auto
            assertEquals("true", System.getProperty(TextureAtlasAutoLayoutDialogContributor.AUTO_SCALE_KEY));
        } finally {
            for (final String key : new String[] {
                TextureAtlasAutoLayoutDialogContributor.VALIDATION_OBSERVER_KEY,
                TextureAtlasAutoLayoutDialogContributor.ALGORITHM_KEY,
                TextureAtlasAutoLayoutDialogContributor.PARALLEL_KEY,
                TextureAtlasAutoLayoutDialogContributor.AUTO_SCALE_KEY
            }) {
                System.getProperties().remove(key);
            }
        }
    }

    @Test
    void optionControlsBridgeToSystemProperties() {
        final JPanel center = new JPanel(new GridBagLayout());
        final AtomicReference<Object> received = new AtomicReference<>();
        System.getProperties()
                .put(TextureAtlasAutoLayoutDialogContributor.VALIDATION_OBSERVER_KEY, (Consumer<Object>) received::set);
        try {
            contributor().injectInto(center);
            final var observation = (TextureAtlasAutoLayoutDialogContributor.DialogObservation) received.get();
            assertNotNull(observation);
            observation.algorithmCombo().setSelectedIndex(2); // dalsoo
            @SuppressWarnings("unchecked")
            final JComboBox<String> rotation =
                    (JComboBox<String>) observation.optionControls().get("rotation");
            @SuppressWarnings("unchecked")
            final JComboBox<String> lock =
                    (JComboBox<String>) observation.optionControls().get("lockPreset");
            @SuppressWarnings("unchecked")
            final JComboBox<String> kernel =
                    (JComboBox<String>) observation.optionControls().get("kernel");
            ((JComboBox<?>) observation.optionControls().get("quality")).setSelectedIndex(2);
            assertEquals("DENSE", System.getProperty(TextureAtlasAutoLayoutDialogContributor.QUALITY_KEY));
            rotation.setSelectedIndex(2);
            assertEquals("FREE", System.getProperty(TextureAtlasAutoLayoutDialogContributor.ROTATION_KEY));
            lock.setSelectedIndex(4);
            assertEquals("ANGLE_SCALE", System.getProperty(TextureAtlasAutoLayoutDialogContributor.LOCK_PRESET_KEY));
            kernel.setSelectedIndex(1);
            assertEquals("dalalah", System.getProperty(TextureAtlasAutoLayoutDialogContributor.KERNEL_KEY));

            final javax.swing.JTextField fixedScale =
                    (javax.swing.JTextField) observation.optionControls().get("fixedScale");
            fixedScale.setText("150");
            fixedScale.postActionEvent();
            assertEquals("150", System.getProperty(TextureAtlasAutoLayoutDialogContributor.FIXED_SCALE_PERCENT_KEY));
            // invalid input reverts to the last committed value
            fixedScale.setText("bogus");
            fixedScale.postActionEvent();
            assertEquals("150", fixedScale.getText());

            final javax.swing.JTextField tolerance =
                    (javax.swing.JTextField) observation.optionControls().get("autoScaleTolerance");
            tolerance.setText("0.02");
            tolerance.postActionEvent();
            assertEquals("20", System.getProperty(TextureAtlasAutoLayoutDialogContributor.AUTO_SCALE_TOLERANCE_KEY));

            final javax.swing.JTextField maxTry =
                    (javax.swing.JTextField) observation.optionControls().get("autoScaleMaxTry");
            maxTry.setText("7");
            maxTry.postActionEvent();
            assertEquals("7", System.getProperty(TextureAtlasAutoLayoutDialogContributor.AUTO_SCALE_MAX_TRY_KEY));
        } finally {
            for (final String key : new String[] {
                TextureAtlasAutoLayoutDialogContributor.VALIDATION_OBSERVER_KEY,
                TextureAtlasAutoLayoutDialogContributor.ALGORITHM_KEY,
                TextureAtlasAutoLayoutDialogContributor.PARALLEL_KEY,
                TextureAtlasAutoLayoutDialogContributor.ROTATION_KEY,
                TextureAtlasAutoLayoutDialogContributor.QUALITY_KEY,
                TextureAtlasAutoLayoutDialogContributor.LOCK_PRESET_KEY,
                TextureAtlasAutoLayoutDialogContributor.KERNEL_KEY,
                TextureAtlasAutoLayoutDialogContributor.FIXED_SCALE_PERCENT_KEY,
                TextureAtlasAutoLayoutDialogContributor.AUTO_SCALE_TOLERANCE_KEY,
                TextureAtlasAutoLayoutDialogContributor.AUTO_SCALE_MAX_TRY_KEY
            }) {
                System.getProperties().remove(key);
            }
        }
    }

    @Test
    void dialogInitializesAllEightPolygonOptionsFromNonGlobalRegistrySeedWithoutSystemProperties() {
        final RuntimeTextureAtlasLayoutAlgorithmRegistry registry = new RuntimeTextureAtlasLayoutAlgorithmRegistry();
        registry.register(new dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutAlgorithm(
                "dalsoo", "Dalsoo Polygon", true, true, (items, constraints) -> {
                    throw new UnsupportedOperationException();
                }));
        registry.selectIfUnset(new dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutSelection("dalsoo", true));
        registry.seedDialogOptions(java.util.Map.of(
                TextureAtlasAutoLayoutDialogContributor.ROTATION_KEY,
                "FREE",
                TextureAtlasAutoLayoutDialogContributor.QUALITY_KEY,
                "DENSE",
                TextureAtlasAutoLayoutDialogContributor.LOCK_PRESET_KEY,
                "ANGLE_SCALE",
                TextureAtlasAutoLayoutDialogContributor.AUTO_SCALE_KEY,
                "false",
                TextureAtlasAutoLayoutDialogContributor.FIXED_SCALE_PERCENT_KEY,
                "150",
                TextureAtlasAutoLayoutDialogContributor.AUTO_SCALE_TOLERANCE_KEY,
                "20",
                TextureAtlasAutoLayoutDialogContributor.AUTO_SCALE_MAX_TRY_KEY,
                "7",
                TextureAtlasAutoLayoutDialogContributor.KERNEL_KEY,
                "dalalah"));

        final JPanel center = new JPanel(new GridBagLayout());
        final AtomicReference<Object> received = new AtomicReference<>();
        System.getProperties()
                .put(TextureAtlasAutoLayoutDialogContributor.VALIDATION_OBSERVER_KEY, (Consumer<Object>) received::set);
        try {
            new TextureAtlasAutoLayoutDialogContributor(registry, java.util.Locale.ENGLISH).injectInto(center);
            final var observation = (TextureAtlasAutoLayoutDialogContributor.DialogObservation) received.get();
            assertNotNull(observation);
            assertEquals(1, observation.algorithmCombo().getSelectedIndex());
            assertTrue(observation.parallelCheck().isSelected());

            assertEquals(2, ((JComboBox<?>) observation.optionControls().get("rotation")).getSelectedIndex());
            assertEquals(2, ((JComboBox<?>) observation.optionControls().get("quality")).getSelectedIndex());
            assertEquals(4, ((JComboBox<?>) observation.optionControls().get("lockPreset")).getSelectedIndex());
            assertEquals(1, ((JComboBox<?>) observation.optionControls().get("scaleMode")).getSelectedIndex());
            assertEquals(
                    "150",
                    ((javax.swing.JTextField) observation.optionControls().get("fixedScale")).getText());
            assertEquals(
                    "0.02",
                    ((javax.swing.JTextField) observation.optionControls().get("autoScaleTolerance")).getText());
            assertEquals(
                    "7", ((javax.swing.JTextField) observation.optionControls().get("autoScaleMaxTry")).getText());
            assertEquals(1, ((JComboBox<?>) observation.optionControls().get("kernel")).getSelectedIndex());

            assertTrue(observation.optionControls().get("fixedScale").isEnabled());
            assertFalse(observation.optionControls().get("autoScaleTolerance").isEnabled());
            assertFalse(observation.optionControls().get("autoScaleMaxTry").isEnabled());

            // Editing a control updates the connection-scoped registry options as well
            ((JComboBox<?>) observation.optionControls().get("rotation")).setSelectedIndex(0);
            assertEquals("NONE", registry.dialogOptions().get(TextureAtlasAutoLayoutDialogContributor.ROTATION_KEY));
        } finally {
            for (final String key : new String[] {
                TextureAtlasAutoLayoutDialogContributor.VALIDATION_OBSERVER_KEY,
                TextureAtlasAutoLayoutDialogContributor.ALGORITHM_KEY,
                TextureAtlasAutoLayoutDialogContributor.PARALLEL_KEY,
                TextureAtlasAutoLayoutDialogContributor.ROTATION_KEY
            }) {
                System.getProperties().remove(key);
            }
        }
    }

    private static byte[] fixtureClass() {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "fixture/AtlasDialog", null, "java/lang/Object", null);
        final MethodVisitor constructor =
                writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljava/lang/Object;)V", null, null);
        constructor.visitCode();
        constructor.visitVarInsn(Opcodes.ALOAD, 0);
        constructor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        constructor.visitInsn(Opcodes.RETURN);
        constructor.visitMaxs(0, 0);
        constructor.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static final class FixtureLoader extends ClassLoader {
        private FixtureLoader(final ClassLoader parent) {
            super(parent);
        }

        private Class<?> define(final String name, final byte[] bytes) {
            return defineClass(name, bytes, 0, bytes.length);
        }
    }
}
