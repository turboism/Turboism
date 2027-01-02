package dev.turboism.adapter.cubism.editor.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.ui.surface.HostPanelItem;
import dev.turboism.sdk.ui.surface.HostPanelSection;
import dev.turboism.sdk.ui.surface.PhysicsSimulatorParameterState;
import dev.turboism.sdk.ui.surface.SectionTone;
import dev.turboism.sdk.ui.surface.SlotPosition;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import dev.turboism.test.ui.SwingUiTest;
import java.awt.Component;
import java.awt.Container;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.MouseEvent;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.tools.FileObject;
import javax.tools.ForwardingJavaFileManager;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;

@SwingUiTest
final class NativePhysicsParameterPanelSurfaceTest {

    @Test
    void resolvesPairedLightAndDarkPalettesWithContrastingTones() {
        final NativePhysicsParameterPanelSurface.Palette light =
                NativePhysicsParameterPanelSurface.resolvePalette(false);
        final NativePhysicsParameterPanelSurface.Palette dark = NativePhysicsParameterPanelSurface.resolvePalette(true);

        assertEquals(TurboismThemeTokens.surfaceSubtleBackground(false), light.outerBackground());
        assertEquals(TurboismThemeTokens.surfaceSubtleBackground(true), dark.outerBackground());
        assertFalse(TurboismThemeTokens.isDark(light.outerBackground()));
        assertTrue(TurboismThemeTokens.isDark(dark.outerBackground()));

        for (final SectionTone tone : SectionTone.values()) {
            final NativePhysicsParameterPanelSurface.ToneColors lightTone = light.colorsFor(tone);
            final NativePhysicsParameterPanelSurface.ToneColors darkTone = dark.colorsFor(tone);
            assertFalse(TurboismThemeTokens.isDark(lightTone.background()), "light background for " + tone);
            assertTrue(TurboismThemeTokens.isDark(lightTone.text()), "light text contrast for " + tone);
            assertTrue(TurboismThemeTokens.isDark(darkTone.background()), "dark background for " + tone);
            assertFalse(TurboismThemeTokens.isDark(darkTone.text()), "dark text contrast for " + tone);
        }
    }

    @Test
    void declaresNoSwingTimerFields() {
        for (final Field field : NativePhysicsParameterPanelSurface.class.getDeclaredFields()) {
            assertFalse(
                    Timer.class.isAssignableFrom(field.getType()),
                    "NativePhysicsParameterPanelSurface must not hold a javax.swing.Timer field: " + field.getName());
        }
    }

    @Test
    void updateSectionedContentShortCircuitsEqualSectionsAndUpdatesGraphsInPlaceWithoutRemoveAll() throws Exception {
        final SurfaceFixture fixture = SurfaceFixture.create();
        final NativePhysicsParameterPanelSurface surface =
                onEdt(() -> NativePhysicsParameterPanelSurface.tryCreate(fixture.parameterPanel, () -> {}));
        assertNotNull(surface);
        try {
            final HostPanelItem.ResponseGraph graphRev1 = sampleGraph("G1:rev-1", 0.75F);
            final HostPanelItem.ResponseGraph graphRev2 = sampleGraph("G1:rev-2", 0.95F);
            final List<HostPanelSection> rev1Sections = List.of(new HostPanelSection(
                    "diagnostics",
                    "▾ Step Response: Hair",
                    "tooltip",
                    SectionTone.ACCENT_COOL,
                    true,
                    List.of(graphRev1)));

            final var handle = surface.attachSectionedContent(SlotPosition.TOP, rev1Sections, id -> {});
            flushEdt();

            final Object slotRoot = fixture.borderPaneTop();
            assertNotNull(slotRoot);
            assertEquals(1, fixture.removeAllCount(slotRoot), "initial attach builds slot once");
            assertEquals(0, fixture.boxRevalidateCount(slotRoot), "slotRoot must not be redundantly revalidated");
            assertEquals(0, fixture.boxRepaintCount(slotRoot), "slotRoot must not be redundantly repainted");
            assertEquals(1, fixture.borderRevalidateCount(), "borderPane revalidated once");
            assertEquals(1, fixture.borderRepaintCount(), "borderPane repainted once");

            final PhysicsResponseGraphCanvas initialCanvas = fixture.findGraphCanvas(slotRoot);
            assertNotNull(initialCanvas);
            assertEquals("G1:rev-1", initialCanvas.graph().revisionKey());

            // Passing content-equivalent List<HostPanelSection> must short-circuit without calling removeAll.
            final List<HostPanelSection> equalCopy = List.of(new HostPanelSection(
                    "diagnostics",
                    "▾ Step Response: Hair",
                    "tooltip",
                    SectionTone.ACCENT_COOL,
                    true,
                    List.of(sampleGraph("G1:rev-1", 0.75F))));
            surface.updateSectionedContent(handle, equalCopy);
            flushEdt();

            assertEquals(
                    1,
                    fixture.removeAllCount(slotRoot),
                    "content-equivalent updateSectionedContent must short-circuit and skip removeAll");
            assertEquals(1, fixture.borderRevalidateCount(), "short-circuit must not revalidate borderPane");

            // Updating only the ResponseGraph must update existing PhysicsResponseGraphCanvas in-place.
            final List<HostPanelSection> rev2Sections = List.of(new HostPanelSection(
                    "diagnostics",
                    "▾ Step Response: Hair",
                    "tooltip",
                    SectionTone.ACCENT_COOL,
                    true,
                    List.of(graphRev2)));
            surface.updateSectionedContent(handle, rev2Sections);
            flushEdt();

            assertEquals(
                    1,
                    fixture.removeAllCount(slotRoot),
                    "graph-only update must update existing PhysicsResponseGraphCanvas in-place without removeAll");
            assertSame(
                    initialCanvas,
                    fixture.findGraphCanvas(slotRoot),
                    "graph-only update must preserve the mounted PhysicsResponseGraphCanvas instance");
            assertEquals("G1:rev-2", initialCanvas.graph().revisionKey());

            handle.close();
        } finally {
            surface.close();
            flushEdt();
        }
    }

    @Test
    void updateSectionedContentUpdatesHeaderTitleAndTooltipInPlaceWithoutRebuildingGraphCanvas() throws Exception {
        final SurfaceFixture fixture = SurfaceFixture.create();
        final NativePhysicsParameterPanelSurface surface =
                onEdt(() -> NativePhysicsParameterPanelSurface.tryCreate(fixture.parameterPanel, () -> {}));
        assertNotNull(surface);
        try {
            final HostPanelItem.ResponseGraph graphRev1 = sampleGraph("G1:rev-1", 0.75F);
            final HostPanelItem.ResponseGraph graphRev2 = sampleGraph("G1:rev-2", 0.95F);
            final List<HostPanelSection> initialSections = List.of(
                    new HostPanelSection(
                            "step-response-diagnostics",
                            "▾ Step Response: Hair",
                            "collapse tooltip",
                            SectionTone.ACCENT_COOL,
                            true,
                            List.of(graphRev1)),
                    new HostPanelSection(
                            "step-response-recalculate",
                            "↻ Recalculate Step Response",
                            "recalc tooltip",
                            SectionTone.NEUTRAL,
                            true,
                            List.of()));

            final var handle = surface.attachSectionedContent(SlotPosition.TOP, initialSections, id -> {});
            flushEdt();

            final Object slotRoot = fixture.borderPaneTop();
            assertNotNull(slotRoot);
            final PhysicsResponseGraphCanvas initialCanvas = fixture.findGraphCanvas(slotRoot);
            assertNotNull(initialCanvas);
            final List<JLabel> labels = fixture.findLabels(slotRoot);
            assertEquals(2, labels.size());
            assertEquals("↻ Recalculate Step Response", labels.get(1).getText());
            assertEquals("recalc tooltip", labels.get(1).getToolTipText());

            // Switching recalculate section header to in-progress text must update JLabel in-place without removeAll.
            final List<HostPanelSection> recalculatingSections = List.of(
                    new HostPanelSection(
                            "step-response-diagnostics",
                            "▾ Step Response: Hair",
                            "collapse tooltip",
                            SectionTone.ACCENT_COOL,
                            true,
                            List.of(graphRev1)),
                    new HostPanelSection(
                            "step-response-recalculate",
                            "↻ Recalculating step response…",
                            "recalc tooltip updated",
                            SectionTone.NEUTRAL,
                            true,
                            List.of()));
            surface.updateSectionedContent(handle, recalculatingSections);
            flushEdt();

            assertEquals(
                    1,
                    fixture.removeAllCount(slotRoot),
                    "header title/tooltip change must update in-place without calling removeAll");
            assertSame(
                    initialCanvas,
                    fixture.findGraphCanvas(slotRoot),
                    "header title/tooltip change must preserve mounted PhysicsResponseGraphCanvas");
            assertEquals("↻ Recalculating step response…", labels.get(1).getText());
            assertEquals("recalc tooltip updated", labels.get(1).getToolTipText());

            // Completing recalculation restores title and updates graph in-place together.
            final List<HostPanelSection> completedSections = List.of(
                    new HostPanelSection(
                            "step-response-diagnostics",
                            "▾ Step Response: Hair",
                            "collapse tooltip",
                            SectionTone.ACCENT_COOL,
                            true,
                            List.of(graphRev2)),
                    new HostPanelSection(
                            "step-response-recalculate",
                            "↻ Recalculate Step Response",
                            "recalc tooltip",
                            SectionTone.NEUTRAL,
                            true,
                            List.of()));
            surface.updateSectionedContent(handle, completedSections);
            flushEdt();

            assertEquals(1, fixture.removeAllCount(slotRoot));
            assertSame(initialCanvas, fixture.findGraphCanvas(slotRoot));
            assertEquals("G1:rev-2", initialCanvas.graph().revisionKey());
            assertEquals("↻ Recalculate Step Response", labels.get(1).getText());
            assertEquals("recalc tooltip", labels.get(1).getToolTipText());

            handle.close();
        } finally {
            surface.close();
            flushEdt();
        }
    }

    @Test
    void continuousMouseDraggedSkipsContainerRebuildAndSyncsStateOnMouseReleased() throws Exception {
        final SurfaceFixture fixture = SurfaceFixture.create();
        final JFrame frame = onEdt(() -> {
            final JFrame f = new JFrame("surface-drag-test");
            f.getContentPane().add(fixture.borderComponent);
            f.pack();
            return f;
        });
        final NativePhysicsParameterPanelSurface surface =
                onEdt(() -> NativePhysicsParameterPanelSurface.tryCreate(fixture.parameterPanel, () -> {}));
        assertNotNull(surface);
        try {
            final List<PhysicsSimulatorParameterState> observedStates = new ArrayList<>();
            final var sub = surface.subscribePhysicsParameterState(observedStates::add);
            final var slot = surface.attachSectionedContent(
                    SlotPosition.TOP,
                    List.of(new HostPanelSection(
                            "diag",
                            "▾ Step Response",
                            null,
                            SectionTone.ACCENT_COOL,
                            true,
                            List.of(sampleGraph("G1:rev-1", 0.5F)))),
                    null);
            flushEdt();

            final Object slotRoot = fixture.borderPaneTop();
            assertNotNull(slotRoot);
            final int scansBeforeDrag = fixture.settingsSet.scanCount.get();
            final int removeAllBeforeDrag = fixture.removeAllCount(slotRoot);

            // Simulate continuous slider drag: 15 MOUSE_DRAGGED events while modifying group name in host state.
            fixture.group.name = "HairDragged";
            onEdt(() -> {
                for (int i = 0; i < 15; i++) {
                    final MouseEvent drag = new MouseEvent(
                            fixture.borderComponent,
                            MouseEvent.MOUSE_DRAGGED,
                            System.currentTimeMillis(),
                            0,
                            10 + i,
                            10,
                            0,
                            false,
                            MouseEvent.BUTTON1);
                    for (final AWTEventListener listener :
                            Toolkit.getDefaultToolkit().getAWTEventListeners()) {
                        listener.eventDispatched(drag);
                    }
                }
            });
            flushEdt();

            assertEquals(
                    scansBeforeDrag,
                    fixture.settingsSet.scanCount.get(),
                    "continuous MOUSE_DRAGGED must not trigger full simulator state scans");
            assertEquals(
                    removeAllBeforeDrag,
                    fixture.removeAllCount(slotRoot),
                    "continuous MOUSE_DRAGGED must not trigger container removeAll rebuilds");

            // Release mouse -> triggers exactly one coalesced refresh and publishes updated state.
            onEdt(() -> {
                final MouseEvent release = new MouseEvent(
                        fixture.borderComponent,
                        MouseEvent.MOUSE_RELEASED,
                        System.currentTimeMillis(),
                        0,
                        25,
                        10,
                        1,
                        false,
                        MouseEvent.BUTTON1);
                for (final AWTEventListener listener :
                        Toolkit.getDefaultToolkit().getAWTEventListeners()) {
                    listener.eventDispatched(release);
                }
            });
            flushEdt();

            assertEquals(
                    scansBeforeDrag + 1,
                    fixture.settingsSet.scanCount.get(),
                    "MOUSE_RELEASED must trigger exactly one full state scan");
            assertEquals(
                    removeAllBeforeDrag,
                    fixture.removeAllCount(slotRoot),
                    "state scan without section changes must not call removeAll");
            assertEquals(
                    "HairDragged",
                    observedStates.get(observedStates.size() - 1).selectedGroupName(),
                    "updated physics group state must be published after MOUSE_RELEASED");

            slot.close();
            sub.close();
        } finally {
            surface.close();
            onEdt(frame::dispose);
            flushEdt();
        }
    }

    private static HostPanelItem.ResponseGraph sampleGraph(final String revisionKey, final float peak) {
        return HostPanelItem.responseGraph(
                revisionKey,
                3.5F,
                1.0F,
                1.0F,
                List.of(1.0F, 1.0F, 0.0F, 0.0F),
                List.of(new HostPanelItem.ResponseSeries(
                        "ParamHairFront",
                        List.of(0.0F, peak, peak * 0.5F, 0.0F),
                        peak * 100.0F,
                        peak > 1.0F,
                        "1.20s",
                        "ParamHairFront")),
                112,
                "step response");
    }

    private static <T> T onEdt(final Callable<T> action) throws Exception {
        if (SwingUtilities.isEventDispatchThread()) {
            return action.call();
        }
        final AtomicReference<T> result = new AtomicReference<>();
        final AtomicReference<Throwable> error = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                result.set(action.call());
            } catch (Throwable failure) {
                error.set(failure);
            }
        });
        if (error.get() != null) {
            throw new AssertionError("EDT action failed", error.get());
        }
        return result.get();
    }

    private static void onEdt(final Runnable action) throws Exception {
        if (SwingUtilities.isEventDispatchThread()) {
            action.run();
            return;
        }
        SwingUtilities.invokeAndWait(action);
    }

    private static void flushEdt() throws Exception {
        for (int i = 0; i < 3; i++) {
            SwingUtilities.invokeAndWait(() -> {});
        }
    }

    private static final class SurfaceFixture {
        final Object parameterPanel;
        final Object borderPane;
        final JPanel borderComponent;
        final FakeSettingsSet settingsSet;
        final FakeGroup group;

        private SurfaceFixture(
                final Object parameterPanel,
                final Object borderPane,
                final JPanel borderComponent,
                final FakeSettingsSet settingsSet,
                final FakeGroup group) {
            this.parameterPanel = parameterPanel;
            this.borderPane = borderPane;
            this.borderComponent = borderComponent;
            this.settingsSet = settingsSet;
            this.group = group;
        }

        static SurfaceFixture create() throws Exception {
            final Map<String, String> sources = Map.of(
                    "com.live2d.type.CColor",
                    """
                    package com.live2d.type;
                    import java.awt.Color;
                    public final class CColor {
                        public final Color color;
                        public CColor(final Color color) { this.color = color; }
                    }
                    """,
                    "com.live2d.type.CInsets",
                    """
                    package com.live2d.type;
                    public final class CInsets {
                        public CInsets(final int top, final int left, final int bottom, final int right) {}
                    }
                    """,
                    "com.live2d.ui.container.CBorderPane",
                    """
                    package com.live2d.ui.container;
                    import java.util.concurrent.atomic.AtomicInteger;
                    import javax.swing.JPanel;
                    public final class CBorderPane {
                        private final JPanel component;
                        private Object top;
                        public final AtomicInteger revalidateCount = new AtomicInteger();
                        public final AtomicInteger repaintCount = new AtomicInteger();
                        public CBorderPane(final JPanel component) { this.component = component; }
                        public Object getTop() { return top; }
                        public void setTop(final Object top) { this.top = top; }
                        public JPanel getJComponent() { return component; }
                        public void revalidate() { revalidateCount.incrementAndGet(); component.revalidate(); }
                        public void repaint() { repaintCount.incrementAndGet(); component.repaint(); }
                    }
                    """,
                    "com.live2d.ui.container.CVBox",
                    """
                    package com.live2d.ui.container;
                    import com.live2d.type.CColor;
                    import com.live2d.type.CInsets;
                    import java.awt.Color;
                    import java.util.ArrayList;
                    import java.util.List;
                    import java.util.concurrent.atomic.AtomicInteger;
                    import javax.swing.JPanel;
                    public final class CVBox {
                        private final JPanel component = new JPanel();
                        public final List<Object> children = new ArrayList<>();
                        public final AtomicInteger removeAllCount = new AtomicInteger();
                        public final AtomicInteger revalidateCount = new AtomicInteger();
                        public final AtomicInteger repaintCount = new AtomicInteger();
                        public Color backgroundColor;
                        public CVBox() {}
                        public void setOpaque(final boolean opaque) {}
                        public void setBackgroundColor(final CColor color) {
                            this.backgroundColor = color == null ? null : color.color;
                        }
                        public void setPadding(final CInsets insets) {}
                        public void setSpacing(final int spacing) {}
                        public void unaryPlus(final Object child) { children.add(child); }
                        public void removeAll() { removeAllCount.incrementAndGet(); children.clear(); }
                        public void revalidate() { revalidateCount.incrementAndGet(); component.revalidate(); }
                        public void repaint() { repaintCount.incrementAndGet(); component.repaint(); }
                        public JPanel getJComponent() { return component; }
                    }
                    """,
                    "com.live2d.ui.control.CLabel",
                    """
                    package com.live2d.ui.control;
                    import com.live2d.type.CColor;
                    import java.awt.Color;
                    import javax.swing.JLabel;
                    public final class CLabel {
                        private final JLabel label;
                        public Color textColor;
                        public CLabel(final String text) { this.label = new JLabel(text); }
                        public void setTextColor(final CColor color) {
                            this.textColor = color == null ? null : color.color;
                        }
                        public void setToolTipText(final String text) { label.setToolTipText(text); }
                        public void setFontSize(final int size) {}
                        public JLabel getJLabel() { return label; }
                        public JLabel getJComponent() { return label; }
                    }
                    """,
                    "com.live2d.cubism.doc.model.CModel",
                    """
                    package com.live2d.cubism.doc.model;
                    public final class CModel {
                        private final Object source;
                        private final Object parameterSet;
                        public CModel(final Object source, final Object parameterSet) {
                            this.source = source;
                            this.parameterSet = parameterSet;
                        }
                        public Object getSource() { return source; }
                        public Object getParameterSet() { return parameterSet; }
                    }
                    """,
                    NativePhysicsParameterSurfaceSupport.SIMULATOR_ATTRIBUTE_OWNER_CLASS,
                    buildOwnerSource(NativePhysicsParameterSurfaceSupport.SIMULATOR_ATTRIBUTE_OWNER_CLASS),
                    NativePhysicsParameterSurfaceSupport.PARAMETER_PANEL_CLASS,
                    buildPanelSource(
                            NativePhysicsParameterSurfaceSupport.PARAMETER_PANEL_CLASS,
                            NativePhysicsParameterSurfaceSupport.ROW_PANES_FIELD,
                            NativePhysicsParameterSurfaceSupport.ROW_DATA_FIELD));

            final ClassLoader loader = compileInMemory(sources);
            final FakeGroup group = new FakeGroup("guid-1", "G1", "Hair");
            final FakeSettingsSet settingsSet = new FakeSettingsSet(group);
            final Object modelSource = new Object() {
                @SuppressWarnings("unused")
                public Object getPhysicsSettingsSourceSet() {
                    return settingsSet;
                }
            };
            final Object parameterSet = new Object() {
                @SuppressWarnings("unused")
                public List<Object> getParameters() {
                    return List.of();
                }
            };
            final Object model = loader.loadClass("com.live2d.cubism.doc.model.CModel")
                    .getDeclaredConstructor(Object.class, Object.class)
                    .newInstance(modelSource, parameterSet);
            final Object owner = loader.loadClass(NativePhysicsParameterSurfaceSupport.SIMULATOR_ATTRIBUTE_OWNER_CLASS)
                    .getDeclaredConstructor(loader.loadClass("com.live2d.cubism.doc.model.CModel"))
                    .newInstance(model);
            final JPanel borderComponent = new JPanel();
            final Object borderPane = loader.loadClass("com.live2d.ui.container.CBorderPane")
                    .getDeclaredConstructor(JPanel.class)
                    .newInstance(borderComponent);
            final Object panel = loader.loadClass(NativePhysicsParameterSurfaceSupport.PARAMETER_PANEL_CLASS)
                    .getDeclaredConstructor(Object.class, loader.loadClass("com.live2d.ui.container.CBorderPane"))
                    .newInstance(owner, borderPane);
            return new SurfaceFixture(panel, borderPane, borderComponent, settingsSet, group);
        }

        Object borderPaneTop() throws Exception {
            return borderPane.getClass().getMethod("getTop").invoke(borderPane);
        }

        int removeAllCount(final Object box) throws Exception {
            return ((AtomicInteger) box.getClass().getField("removeAllCount").get(box)).get();
        }

        int boxRevalidateCount(final Object box) throws Exception {
            return ((AtomicInteger) box.getClass().getField("revalidateCount").get(box)).get();
        }

        int boxRepaintCount(final Object box) throws Exception {
            return ((AtomicInteger) box.getClass().getField("repaintCount").get(box)).get();
        }

        int borderRevalidateCount() throws Exception {
            return ((AtomicInteger)
                            borderPane.getClass().getField("revalidateCount").get(borderPane))
                    .get();
        }

        int borderRepaintCount() throws Exception {
            return ((AtomicInteger)
                            borderPane.getClass().getField("repaintCount").get(borderPane))
                    .get();
        }

        @SuppressWarnings("unchecked")
        PhysicsResponseGraphCanvas findGraphCanvas(final Object box) throws Exception {
            final Object component = box.getClass().getMethod("getJComponent").invoke(box);
            if (component instanceof Container container) {
                for (final Component child : container.getComponents()) {
                    if (child instanceof PhysicsResponseGraphCanvas canvas) {
                        return canvas;
                    }
                }
            }
            final List<Object> children =
                    (List<Object>) box.getClass().getField("children").get(box);
            for (final Object child : children) {
                if ("com.live2d.ui.container.CVBox".equals(child.getClass().getName())) {
                    final PhysicsResponseGraphCanvas found = findGraphCanvas(child);
                    if (found != null) {
                        return found;
                    }
                }
            }
            return null;
        }

        List<JLabel> findLabels(final Object box) throws Exception {
            final List<JLabel> found = new ArrayList<>();
            collectLabels(box, found);
            return found;
        }

        @SuppressWarnings("unchecked")
        private void collectLabels(final Object node, final List<JLabel> found) throws Exception {
            if ("com.live2d.ui.control.CLabel".equals(node.getClass().getName())) {
                final Object label = node.getClass().getMethod("getJLabel").invoke(node);
                if (label instanceof JLabel jLabel) {
                    found.add(jLabel);
                }
                return;
            }
            if ("com.live2d.ui.container.CVBox".equals(node.getClass().getName())) {
                final List<Object> children =
                        (List<Object>) node.getClass().getField("children").get(node);
                for (final Object child : children) {
                    collectLabels(child, found);
                }
            }
        }

        private static String buildOwnerSource(final String fqn) {
            final int lastDot = fqn.lastIndexOf('.');
            final String pkg = fqn.substring(0, lastDot);
            final String simple = fqn.substring(lastDot + 1);
            return "package "
                    + pkg
                    + ";\n"
                    + "import com.live2d.cubism.doc.model.CModel;\n"
                    + "public final class "
                    + simple
                    + " {\n"
                    + "    private final CModel model;\n"
                    + "    public "
                    + simple
                    + "(final CModel model) { this.model = model; }\n"
                    + "    public CModel getModel() { return model; }\n"
                    + "}\n";
        }

        private static String buildPanelSource(
                final String fqn, final String rowPanesField, final String rowDataField) {
            final int lastDot = fqn.lastIndexOf('.');
            final String pkg = fqn.substring(0, lastDot);
            final String simple = fqn.substring(lastDot + 1);
            return "package "
                    + pkg
                    + ";\n"
                    + "import com.live2d.ui.container.CBorderPane;\n"
                    + "import java.util.ArrayList;\n"
                    + "import java.util.List;\n"
                    + "public final class "
                    + simple
                    + " {\n"
                    + "    private final Object owner;\n"
                    + "    private final CBorderPane borderPane;\n"
                    + "    public final List<Object> "
                    + rowPanesField
                    + " = new ArrayList<>();\n"
                    + "    public final List<Object> "
                    + rowDataField
                    + " = new ArrayList<>();\n"
                    + "    public "
                    + simple
                    + "(final Object owner, final CBorderPane borderPane) {\n"
                    + "        this.owner = owner;\n"
                    + "        this.borderPane = borderPane;\n"
                    + "    }\n"
                    + "    public CBorderPane getBorderPane() { return borderPane; }\n"
                    + "}\n";
        }

        private static ClassLoader compileInMemory(final Map<String, String> sources) throws Exception {
            final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
            assertNotNull(compiler, "JDK JavaCompiler is required");
            final Map<String, byte[]> compiled = new HashMap<>();
            final StandardJavaFileManager standard = compiler.getStandardFileManager(null, null, null);
            final ForwardingJavaFileManager<StandardJavaFileManager> manager =
                    new ForwardingJavaFileManager<>(standard) {
                        @Override
                        public JavaFileObject getJavaFileForOutput(
                                final Location location,
                                final String className,
                                final JavaFileObject.Kind kind,
                                final FileObject sibling) {
                            return new SimpleJavaFileObject(
                                    URI.create("mem:///" + className.replace('.', '/') + kind.extension), kind) {
                                @Override
                                public OutputStream openOutputStream() {
                                    return new ByteArrayOutputStream() {
                                        @Override
                                        public void close() {
                                            compiled.put(className, toByteArray());
                                        }
                                    };
                                }
                            };
                        }
                    };
            final List<JavaFileObject> units = new ArrayList<>(sources.size());
            for (final Map.Entry<String, String> entry : sources.entrySet()) {
                units.add(
                        new SimpleJavaFileObject(
                                URI.create("string:///" + entry.getKey().replace('.', '/') + ".java"),
                                JavaFileObject.Kind.SOURCE) {
                            @Override
                            public CharSequence getCharContent(final boolean ignoreEncodingErrors) {
                                return entry.getValue();
                            }
                        });
            }
            assertTrue(
                    compiler.getTask(null, manager, null, List.of(), null, units)
                            .call(),
                    "in-memory compilation of simulator fixture classes must succeed");
            return new ClassLoader(NativePhysicsParameterPanelSurfaceTest.class.getClassLoader()) {
                @Override
                protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
                    synchronized (getClassLoadingLock(name)) {
                        Class<?> loaded = findLoadedClass(name);
                        if (loaded == null && compiled.containsKey(name)) {
                            loaded = findClass(name);
                        }
                        if (loaded == null) {
                            loaded = super.loadClass(name, false);
                        }
                        if (resolve) {
                            resolveClass(loaded);
                        }
                        return loaded;
                    }
                }

                @Override
                protected Class<?> findClass(final String name) throws ClassNotFoundException {
                    final byte[] bytes = compiled.get(name);
                    if (bytes != null) {
                        return defineClass(name, bytes, 0, bytes.length);
                    }
                    return super.findClass(name);
                }
            };
        }
    }

    public static final class FakeGuid {
        private final String uuid;

        FakeGuid(final String uuid) {
            this.uuid = uuid;
        }

        public String getUuidString() {
            return uuid;
        }

        @Override
        public String toString() {
            return uuid;
        }
    }

    public static final class FakeId {
        private final String id;

        FakeId(final String id) {
            this.id = id;
        }

        public String getIdString() {
            return id;
        }

        @Override
        public String toString() {
            return id;
        }
    }

    public static final class FakeGroup {
        final FakeGuid guid;
        final FakeId id;
        volatile String name;

        FakeGroup(final String guid, final String id, final String name) {
            this.guid = new FakeGuid(guid);
            this.id = new FakeId(id);
            this.name = name;
        }

        public FakeGuid getGuid() {
            return guid;
        }

        public FakeId getId() {
            return id;
        }

        public String getName() {
            return name;
        }

        public List<Object> getInputs() {
            return List.of();
        }

        public List<Object> getOutputs() {
            return List.of();
        }

        public List<Object> getVertices() {
            return List.of();
        }
    }

    public static final class FakeSettingsSet {
        final AtomicInteger scanCount = new AtomicInteger();
        final FakeGroup group;

        FakeSettingsSet(final FakeGroup group) {
            this.group = group;
        }

        public FakeGuid getSelectedPhysicsSetting() {
            scanCount.incrementAndGet();
            return group.guid;
        }

        public List<Object> getSources() {
            return List.of(group);
        }
    }
}
