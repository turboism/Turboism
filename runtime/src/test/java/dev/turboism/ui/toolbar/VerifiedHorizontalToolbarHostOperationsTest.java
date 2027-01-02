package dev.turboism.ui.toolbar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.objectweb.asm.Opcodes.ACC_PUBLIC;
import static org.objectweb.asm.Opcodes.ALOAD;
import static org.objectweb.asm.Opcodes.INVOKESPECIAL;
import static org.objectweb.asm.Opcodes.RETURN;
import static org.objectweb.asm.Opcodes.V17;

import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.HorizontalToolbarContribution;
import dev.turboism.sdk.ui.VerticalToolbarContribution;
import dev.turboism.test.ui.SwingUiTest;
import java.awt.BorderLayout;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;

/** Focused tests for {@link VerifiedHorizontalToolbarHostOperations} and shared toolbar helpers. */
@SwingUiTest
class VerifiedHorizontalToolbarHostOperationsTest {

    private static final String GL_PANEL_INTERNAL = "com/jogamp/opengl/awt/GLJPanel";
    private static final String TEST_ICON_RESOURCE = "dev/turboism/sdk/ui/window/turboism-window-icon.png";

    @Test
    void attachesHorizontalButtonStripConfigures28pxButtonsInvokesClickCallbackAndRemovesOnClose() throws Exception {
        final JPanel mainRoot = new JPanel(new BorderLayout());
        final JPanel canvasParent = new JPanel(new BorderLayout());
        final JPanel canvasContainer = new JPanel(new BorderLayout());
        final JComponent glCanvas = newSyntheticGlPanel();
        SwingUtilities.invokeAndWait(() -> {
            canvasContainer.add(glCanvas, BorderLayout.CENTER);
            canvasParent.add(canvasContainer, BorderLayout.CENTER);
            mainRoot.add(canvasParent, BorderLayout.CENTER);
        });

        final VerifiedMemberResolver resolver = horizontalToolbarResolver();
        final EditorUiPluginResourceRegistry resources = new EditorUiPluginResourceRegistry();
        resources.register("test-plugin", getClass().getClassLoader());
        FakeHorizontalApp.CURRENT.set(new FakeHorizontalApp(mainRoot));
        FakeHorizontalWidget.CREATED_BUTTONS.clear();

        final VerifiedHorizontalToolbarHostOperations operations =
                new VerifiedHorizontalToolbarHostOperations(resolver, resources);
        final List<String> clickedActions = new ArrayList<>();
        final HorizontalToolbarContribution contribution = new HorizontalToolbarContribution(
                "strip-top",
                List.of(new VerticalToolbarContribution.ToolButton(
                        "btn-a", TEST_ICON_RESOURCE, "Action A", "action.a")),
                HorizontalToolbarContribution.HorizontalSide.TOP);
        final HorizontalToolbarContributionDescriptor descriptor =
                new HorizontalToolbarContributionDescriptor("test-plugin", "strip-top", contribution);

        Registration registration = null;
        try {
            registration = operations.attach(descriptor, actionId -> clickedActions.add(actionId));
            flushEdt();

            assertEquals(2, canvasParent.getComponentCount(), "TOP strip must be inserted into canvasParent");
            assertEquals(
                    "turboism:test-plugin:strip-top",
                    canvasParent.getComponent(0).getName());

            assertEquals(1, FakeHorizontalWidget.CREATED_BUTTONS.size());
            final FakeHorizontalWidget created = FakeHorizontalWidget.CREATED_BUTTONS.get(0);
            assertInstanceOf(ImageIcon.class, created.icon);
            assertEquals("turboism:test-plugin:strip-top.btn-a", created.name);
            assertEquals("Action A", created.tooltip);
            assertEquals(28, created.prefWidth);
            assertEquals(28, created.prefHeight);
            assertNotNull(created.callback);

            final Object callbackResult = created.callback.invoke("click-event");
            assertEquals(List.of("action.a"), clickedActions);
            assertSame(kotlin.Unit.INSTANCE, callbackResult, "click callback must return host kotlin.Unit.INSTANCE");

            registration.close();
            registration = null;
            flushEdt();

            assertEquals(1, canvasParent.getComponentCount(), "closing registration must remove strip on EDT");
            assertSame(canvasContainer, canvasParent.getComponent(0));
        } finally {
            if (registration != null) {
                registration.close();
                flushEdt();
            }
            FakeHorizontalApp.CURRENT.set(null);
            FakeHorizontalWidget.CREATED_BUTTONS.clear();
            resources.close();
        }
    }

    @Test
    void jComponentUnwrapsValidWidgetAndRejectsNullOrNonSwingValues() {
        final VerifiedMemberResolver resolver = horizontalToolbarResolver();
        final JPanel panel = new JPanel();
        final FakeHorizontalWidget valid = new FakeHorizontalWidget(panel);
        final FakeHorizontalWidget nullPeer = new FakeHorizontalWidget(null);
        final FakeHorizontalWidget nonSwingPeer = new FakeHorizontalWidget("not-a-jcomponent");

        assertSame(panel, VerifiedVerticalToolbarHostOperations.jComponent(resolver, valid));
        try (GeneratedUiToolbarCallSites handles = GeneratedUiToolbarCallSites.bind(resolver)) {
            assertSame(panel, VerifiedVerticalToolbarHostOperations.jComponent(handles, valid));

            final IllegalStateException nullFailure = assertThrows(
                    IllegalStateException.class,
                    () -> VerifiedVerticalToolbarHostOperations.jComponent(handles, nullPeer));
            assertEquals("Cubism widget JComponent is unavailable", nullFailure.getMessage());
        }

        final IllegalStateException nonSwingFailure = assertThrows(
                IllegalStateException.class,
                () -> VerifiedVerticalToolbarHostOperations.jComponent(resolver, nonSwingPeer));
        assertEquals("Cubism widget JComponent is unavailable", nonSwingFailure.getMessage());
    }

    private static VerifiedMemberResolver horizontalToolbarResolver() {
        final String prefix = "cubism.ui-main-toolbar.";
        final var selectors = new HashMap<String, StaticSelector>();
        selectors.put(
                prefix + "app-controller.instance",
                new StaticSelector(
                        prefix + "app-controller.instance",
                        prefix + "app-controller.instance",
                        StaticSelector.Kind.METHOD,
                        nativeName(FakeHorizontalApp.class),
                        "instance",
                        "()L" + nativeName(FakeHorizontalApp.class) + ";",
                        9,
                        0));
        selectors.put(
                prefix + "app-controller.main-frame",
                StaticSelector.method(
                        prefix + "app-controller.main-frame",
                        nativeName(FakeHorizontalApp.class),
                        "frame",
                        "()L" + nativeName(FakeHorizontalApp.class) + ";",
                        1));
        selectors.put(
                prefix + "main-frame.view",
                StaticSelector.method(
                        prefix + "main-frame.view",
                        nativeName(FakeHorizontalApp.class),
                        "view",
                        "()L" + nativeName(FakeHorizontalView.class) + ";",
                        1));
        selectors.put(
                prefix + "main-frame-view.main-container",
                StaticSelector.field(
                        prefix + "main-frame-view.main-container",
                        nativeName(FakeHorizontalView.class),
                        "mainContainer",
                        "L" + nativeName(FakeHorizontalWidget.class) + ";",
                        1));
        selectors.put(
                prefix + "widget.jcomponent",
                StaticSelector.method(
                        prefix + "widget.jcomponent",
                        nativeName(FakeHorizontalWidget.class),
                        "peer",
                        "()Ljava/lang/Object;",
                        1));
        selectors.put(
                prefix + "icon-button.create",
                StaticSelector.constructor(
                        prefix + "icon-button.create",
                        nativeName(FakeHorizontalWidget.class),
                        "(Ljavax/swing/Icon;L" + nativeName(FakeClickCallback.class) + ";)V",
                        StaticSelector.ACCESS_PUBLIC));
        selectors.put(
                prefix + "widget.set-name",
                StaticSelector.method(
                        prefix + "widget.set-name",
                        nativeName(FakeHorizontalWidget.class),
                        "setName",
                        "(Ljava/lang/String;)V",
                        1));
        selectors.put(
                prefix + "widget.set-tooltip",
                StaticSelector.method(
                        prefix + "widget.set-tooltip",
                        nativeName(FakeHorizontalWidget.class),
                        "setTooltip",
                        "(Ljava/lang/String;)V",
                        1));
        selectors.put(
                prefix + "widget.set-pref-width",
                StaticSelector.method(
                        prefix + "widget.set-pref-width",
                        nativeName(FakeHorizontalWidget.class),
                        "setPrefWidth",
                        "(I)V",
                        1));
        selectors.put(
                prefix + "widget.set-pref-height",
                StaticSelector.method(
                        prefix + "widget.set-pref-height",
                        nativeName(FakeHorizontalWidget.class),
                        "setPrefHeight",
                        "(I)V",
                        1));
        return TestVerifiedResolvers.create(
                "horizontal-toolbar",
                Set.of("horizontal-toolbar"),
                List.copyOf(selectors.values()),
                VerifiedHorizontalToolbarHostOperationsTest.class.getClassLoader());
    }

    private static JComponent newSyntheticGlPanel() throws Exception {
        final ClassLoader loader = new ClassLoader(VerifiedHorizontalToolbarHostOperationsTest.class.getClassLoader()) {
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

    private static String nativeName(final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    private static void flushEdt() throws Exception {
        SwingUtilities.invokeAndWait(() -> {});
    }

    @FunctionalInterface
    public interface FakeClickCallback {
        Object invoke(Object arg);
    }

    public static final class FakeHorizontalApp {
        static final AtomicReference<FakeHorizontalApp> CURRENT = new AtomicReference<>();
        private final FakeHorizontalView view;

        FakeHorizontalApp(final JComponent root) {
            this.view = new FakeHorizontalView(new FakeHorizontalWidget(root));
        }

        public static FakeHorizontalApp instance() {
            return CURRENT.get();
        }

        public FakeHorizontalApp frame() {
            return this;
        }

        public FakeHorizontalView view() {
            return view;
        }
    }

    public static final class FakeHorizontalView {
        public final FakeHorizontalWidget mainContainer;

        FakeHorizontalView(final FakeHorizontalWidget mainContainer) {
            this.mainContainer = mainContainer;
        }
    }

    public static final class FakeHorizontalWidget {
        static final List<FakeHorizontalWidget> CREATED_BUTTONS = new ArrayList<>();
        private final Object peer;
        final Icon icon;
        final FakeClickCallback callback;
        String name;
        String tooltip;
        int prefWidth;
        int prefHeight;

        FakeHorizontalWidget(final Object peer) {
            this.peer = peer;
            this.icon = null;
            this.callback = null;
        }

        public FakeHorizontalWidget(final Icon icon, final FakeClickCallback callback) {
            this.peer = new JButton(icon);
            this.icon = icon;
            this.callback = callback;
            CREATED_BUTTONS.add(this);
        }

        public Object peer() {
            return peer;
        }

        public void setName(final String name) {
            this.name = name;
            if (peer instanceof JComponent component) {
                component.setName(name);
            }
        }

        public void setTooltip(final String tooltip) {
            this.tooltip = tooltip;
        }

        public void setPrefWidth(final int prefWidth) {
            this.prefWidth = prefWidth;
        }

        public void setPrefHeight(final int prefHeight) {
            this.prefHeight = prefHeight;
        }
    }
}
