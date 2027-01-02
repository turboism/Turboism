package dev.turboism.ui.toolbar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.objectweb.asm.Opcodes.ACC_PUBLIC;
import static org.objectweb.asm.Opcodes.ALOAD;
import static org.objectweb.asm.Opcodes.INVOKESPECIAL;
import static org.objectweb.asm.Opcodes.RETURN;
import static org.objectweb.asm.Opcodes.V17;

import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import dev.turboism.test.ui.SwingUiTest;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.CellRendererPane;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JToolTip;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;

/** Focused tests for {@link VerifiedVerticalToolbarHostOperations} structure-event pre-filtering. */
@SwingUiTest
class VerifiedVerticalToolbarHostOperationsTest {

    private static final String GL_PANEL_INTERNAL = "com/jogamp/opengl/awt/GLJPanel";

    @Test
    void sidebarUsesTheProductIconSelectedByTheShell() {
        final Image previous = TurboismWindowFactory.windowIcon();
        final int origin = 0;
        final int size = 1;
        final BufferedImage selected = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        selected.setRGB(origin, origin, Color.MAGENTA.getRGB());
        try {
            TurboismWindowFactory.installWindowIcon(selected);
            final Icon icon = VerifiedVerticalToolbarHostOperations.turboismIcon();
            final BufferedImage output =
                    new BufferedImage(icon.getIconWidth(), icon.getIconHeight(), BufferedImage.TYPE_INT_ARGB);
            final var graphics = output.createGraphics();
            try {
                icon.paintIcon(null, graphics, origin, origin);
            } finally {
                graphics.dispose();
            }
            assertEquals(Color.MAGENTA.getRGB(), output.getRGB(origin, origin));
        } finally {
            TurboismWindowFactory.installWindowIcon(previous);
        }
    }

    @Test
    void unrelatedStructureEventsAvoidHostResolverAndRebuildWhileCanvasChangesTriggerReconcile() throws Exception {
        final JFrame mainFrame = new JFrame("CubismMainToolbarTest");
        final JFrame otherFrame = new JFrame("OtherAuxiliaryFrame");
        final JDialog auxiliaryDialog = new JDialog(mainFrame, "AuxDialog", false);
        final JPanel mainRoot = new JPanel(new BorderLayout());
        final JPanel canvasContainer = new JPanel(new BorderLayout());
        final JPanel siblingPalette = new JPanel(new BorderLayout());
        final JComponent glCanvas = newSyntheticGlPanel();
        final AtomicInteger mainContainerLookups = new AtomicInteger();

        FakeVerticalApp.setCurrent(new FakeVerticalApp(mainRoot, mainContainerLookups));
        final VerifiedMemberResolver resolver = verticalToolbarResolver();
        final VerifiedVerticalToolbarHostOperations operations =
                new VerifiedVerticalToolbarHostOperations(resolver, new EditorUiPluginResourceRegistry());
        final AtomicInteger reconcileCalls = new AtomicInteger();
        final AtomicReference<Registration> registration = new AtomicReference<>();

        try {
            SwingUtilities.invokeAndWait(() -> {
                canvasContainer.add(glCanvas, BorderLayout.CENTER);
                mainRoot.add(canvasContainer, BorderLayout.CENTER);
                mainRoot.add(siblingPalette, BorderLayout.WEST);
                mainFrame.getContentPane().add(mainRoot, BorderLayout.CENTER);
                mainFrame.setSize(640, 480);
                mainFrame.setVisible(true);
            });
            flushEdt();

            SwingUtilities.invokeAndWait(() -> registration.set(operations.onRebuild(reconcileCalls::incrementAndGet)));
            flushEdt();

            final int baselineLookups = mainContainerLookups.get();
            assertEquals(1, baselineLookups, "initial onRebuild registration must resolve the main container once");
            assertEquals(0, reconcileCalls.get(), "initial onRebuild registration must not trigger reconcile");

            // 1. Tooltips, popups, CellRendererPane, non-main frame, dialog, and sibling palette mutations
            //    must all be filtered before touching the host resolver or queueing reconcile.
            SwingUtilities.invokeAndWait(() -> {
                final JToolTip toolTip = new JToolTip();
                mainFrame.getLayeredPane().add(toolTip, JLayeredPane.POPUP_LAYER);
                mainFrame.getLayeredPane().remove(toolTip);

                final JPopupMenu popup = new JPopupMenu();
                mainFrame.getLayeredPane().add(popup, JLayeredPane.POPUP_LAYER);
                mainFrame.getLayeredPane().remove(popup);

                final CellRendererPane rendererPane = new CellRendererPane();
                siblingPalette.add(rendererPane, BorderLayout.NORTH);
                rendererPane.add(new JLabel("rendered-cell"));
                rendererPane.removeAll();

                for (int i = 0; i < 15; i++) {
                    final JPanel row = new JPanel();
                    row.add(new JButton("row-" + i));
                    siblingPalette.add(row, BorderLayout.SOUTH);
                    siblingPalette.remove(row);
                }

                otherFrame.setSize(200, 150);
                otherFrame.setVisible(true);
                otherFrame.getContentPane().add(new JLabel("other-window-child"));

                auxiliaryDialog.setSize(180, 120);
                auxiliaryDialog.setVisible(true);
                auxiliaryDialog.getContentPane().add(new JLabel("dialog-child"));
            });
            flushEdt();
            flushEdt();

            assertEquals(
                    baselineLookups,
                    mainContainerLookups.get(),
                    "unrelated tooltips, popups, dialogs, other frames, and sibling mutations must not invoke host resolver");
            assertEquals(
                    0, reconcileCalls.get(), "unrelated structure events must not trigger vertical toolbar reconcile");

            // 2. Detaching the canvas container from mainRoot must pass the filter and inspect the host.
            SwingUtilities.invokeAndWait(() -> {
                mainRoot.remove(canvasContainer);
                mainRoot.revalidate();
            });
            flushEdt();
            flushEdt();

            assertTrue(
                    mainContainerLookups.get() > baselineLookups,
                    "detaching the canvas container must pass structure pre-filtering and inspect the host");

            // 3. Re-attaching a new canvas container holding a GLJPanel must trigger reconcile.
            final JPanel replacementCanvas = new JPanel(new BorderLayout());
            final JComponent replacementGl = newSyntheticGlPanel();
            SwingUtilities.invokeAndWait(() -> {
                replacementCanvas.add(replacementGl, BorderLayout.CENTER);
                mainRoot.add(replacementCanvas, BorderLayout.CENTER);
                mainRoot.revalidate();
            });
            flushEdt();
            flushEdt();

            assertTrue(
                    reconcileCalls.get() >= 1,
                    "attaching a replacement GLJPanel canvas container must trigger reconcile");
        } finally {
            final Registration reg = registration.get();
            if (reg != null) {
                SwingUtilities.invokeAndWait(reg::close);
            }
            SwingUtilities.invokeAndWait(() -> {
                auxiliaryDialog.dispose();
                otherFrame.dispose();
                mainFrame.dispose();
            });
            FakeVerticalApp.setCurrent(null);
            flushEdt();
        }
    }

    @Test
    void isRelevantStructureEventRejectsTransientComponentsAndAcceptsCanvasAncestors() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            final JFrame frame = new JFrame("FilterUnit");
            final JPanel root = new JPanel(new BorderLayout());
            final JPanel canvas = new JPanel(new BorderLayout());
            final JPanel sibling = new JPanel();
            root.add(canvas, BorderLayout.CENTER);
            root.add(sibling, BorderLayout.WEST);
            frame.getContentPane().add(root, BorderLayout.CENTER);
            try {
                final var siblingEvent = new java.awt.event.ContainerEvent(
                        sibling, java.awt.event.ContainerEvent.COMPONENT_ADDED, new JLabel("x"));
                assertFalse(
                        VerifiedVerticalToolbarHostOperations.isRelevantStructureEvent(siblingEvent, root, canvas),
                        "sibling container mutation must be rejected");

                final var tooltipEvent = new java.awt.event.ContainerEvent(
                        root, java.awt.event.ContainerEvent.COMPONENT_ADDED, new JToolTip());
                assertFalse(
                        VerifiedVerticalToolbarHostOperations.isRelevantStructureEvent(tooltipEvent, root, canvas),
                        "tooltip added even under root must be rejected");

                final var canvasEvent = new java.awt.event.ContainerEvent(
                        root, java.awt.event.ContainerEvent.COMPONENT_REMOVED, canvas);
                assertTrue(
                        VerifiedVerticalToolbarHostOperations.isRelevantStructureEvent(canvasEvent, root, canvas),
                        "removing the known canvas container must be accepted");
            } finally {
                frame.dispose();
            }
        });
    }

    private static JComponent newSyntheticGlPanel() throws Exception {
        final ClassLoader loader = new ClassLoader(VerifiedVerticalToolbarHostOperationsTest.class.getClassLoader()) {
            Class<?> define() {
                final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
                writer.visit(V17, ACC_PUBLIC, GL_PANEL_INTERNAL, null, "javax/swing/JComponent", null);
                final MethodVisitor ctor = writer.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
                ctor.visitCode();
                ctor.visitVarInsn(ALOAD, 0);
                ctor.visitMethodInsn(INVOKESPECIAL, "javax/swing/JComponent", "<init>", "()V", false);
                ctor.visitInsn(RETURN);
                ctor.visitMaxs(0, 0);
                ctor.visitEnd();
                writer.visitEnd();
                final byte[] bytes = writer.toByteArray();
                return defineClass("com.jogamp.opengl.awt.GLJPanel", bytes, 0, bytes.length);
            }
        };
        final Class<?> glType =
                (Class<?>) loader.getClass().getDeclaredMethod("define").invoke(loader);
        return (JComponent) glType.getDeclaredConstructor().newInstance();
    }

    private static VerifiedMemberResolver verticalToolbarResolver() {
        final String prefix = "cubism.ui-main-toolbar.";
        final var selectors = new HashMap<String, StaticSelector>();
        selectors.put(
                prefix + "app-controller.instance",
                new StaticSelector(
                        prefix + "app-controller.instance",
                        prefix + "app-controller.instance",
                        StaticSelector.Kind.METHOD,
                        nativeName(FakeVerticalApp.class),
                        "instance",
                        "()L" + nativeName(FakeVerticalApp.class) + ";",
                        9,
                        0));
        selectors.put(
                prefix + "app-controller.main-frame",
                StaticSelector.method(
                        prefix + "app-controller.main-frame",
                        nativeName(FakeVerticalApp.class),
                        "frame",
                        "()L" + nativeName(FakeVerticalApp.class) + ";",
                        1));
        selectors.put(
                prefix + "main-frame.view",
                StaticSelector.method(
                        prefix + "main-frame.view",
                        nativeName(FakeVerticalApp.class),
                        "view",
                        "()L" + nativeName(FakeVerticalView.class) + ";",
                        1));
        selectors.put(
                prefix + "main-frame-view.main-container",
                StaticSelector.field(
                        prefix + "main-frame-view.main-container",
                        nativeName(FakeVerticalView.class),
                        "mainContainer",
                        "L" + nativeName(FakeVerticalWidget.class) + ";",
                        1));
        selectors.put(
                prefix + "widget.jcomponent",
                StaticSelector.method(
                        prefix + "widget.jcomponent",
                        nativeName(FakeVerticalWidget.class),
                        "peer",
                        "()Ljavax/swing/JComponent;",
                        1));
        return TestVerifiedResolvers.create(
                "vertical-toolbar",
                Set.of("vertical-toolbar"),
                List.copyOf(selectors.values()),
                VerifiedVerticalToolbarHostOperationsTest.class.getClassLoader());
    }

    private static String nativeName(final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    private static void flushEdt() throws Exception {
        SwingUtilities.invokeAndWait(() -> {});
    }

    public static final class FakeVerticalApp {
        private static volatile FakeVerticalApp current;
        private final FakeVerticalView view;
        private final AtomicInteger lookups;

        FakeVerticalApp(final JComponent root, final AtomicInteger lookups) {
            this.view = new FakeVerticalView(new FakeVerticalWidget(root));
            this.lookups = lookups;
        }

        static void setCurrent(final FakeVerticalApp app) {
            current = app;
        }

        public static FakeVerticalApp instance() {
            return current;
        }

        public FakeVerticalApp frame() {
            return this;
        }

        public FakeVerticalView view() {
            lookups.incrementAndGet();
            return view;
        }
    }

    public static final class FakeVerticalView {
        public final FakeVerticalWidget mainContainer;

        FakeVerticalView(final FakeVerticalWidget mainContainer) {
            this.mainContainer = mainContainer;
        }
    }

    public static final class FakeVerticalWidget {
        private final JComponent peer;

        FakeVerticalWidget(final JComponent peer) {
            this.peer = peer;
        }

        public JComponent peer() {
            return peer;
        }
    }
}
