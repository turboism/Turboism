package dev.turboism.plugin.mainviewimelock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mainviewimelock.MainViewImePolicy.Scope;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.PluginServiceDirectory;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.settings.SettingsContribution;
import dev.turboism.sdk.ui.settings.SettingsControl;
import java.awt.Component;
import java.awt.DefaultKeyboardFocusManager;
import java.awt.Frame;
import java.awt.Window;
import java.awt.im.InputContext;
import java.awt.im.InputSubset;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

final class MainViewImeLockPluginTest {

    @Test
    void policyEvaluatesAllThreeScopesWhilePreservingEditableInputs() throws Exception {
        final Frame[] cubismFrame = new Frame[1];
        final Frame[] pluginFrame = new Frame[1];
        final Window[] dialogWindow = new Window[1];
        final JPanel[] panel = new JPanel[1];
        final JButton[] toolButton = new JButton[1];
        final JTextField[] editableField = new JTextField[1];
        final JTextField[] readOnlyField = new JTextField[1];

        SwingUtilities.invokeAndWait(() -> {
            cubismFrame[0] = new JFrame("Live2D Cubism Editor 5.3.05");
            pluginFrame[0] = new JFrame("ACP Chat");
            dialogWindow[0] = new JDialog(cubismFrame[0], "Settings");
            panel[0] = new JPanel();
            toolButton[0] = new JButton("Brush");
            editableField[0] = new JTextField();
            readOnlyField[0] = new JTextField();
            readOnlyField[0].setEditable(false);
        });

        try {
            // Main window non-text scope
            assertTrue(MainViewImePolicy.shouldDisableInputMethods(
                    Scope.MAIN_WINDOW_NON_TEXT, cubismFrame[0], panel[0], null));
            assertTrue(MainViewImePolicy.shouldDisableInputMethods(
                    Scope.MAIN_WINDOW_NON_TEXT, cubismFrame[0], toolButton[0], null));
            assertTrue(MainViewImePolicy.shouldDisableInputMethods(
                    Scope.MAIN_WINDOW_NON_TEXT, cubismFrame[0], readOnlyField[0], null));
            assertFalse(MainViewImePolicy.shouldDisableInputMethods(
                    Scope.MAIN_WINDOW_NON_TEXT, cubismFrame[0], editableField[0], null));
            assertFalse(MainViewImePolicy.shouldDisableInputMethods(
                    Scope.MAIN_WINDOW_NON_TEXT, dialogWindow[0], panel[0], cubismFrame[0]));
            assertFalse(MainViewImePolicy.shouldDisableInputMethods(
                    Scope.MAIN_WINDOW_NON_TEXT, pluginFrame[0], panel[0], cubismFrame[0]));

            // Canvas-only scope rejects non-GL controls even inside the main Cubism frame
            assertFalse(MainViewImePolicy.shouldDisableInputMethods(
                    Scope.CANVAS_ONLY, cubismFrame[0], toolButton[0], cubismFrame[0]));
            assertFalse(MainViewImePolicy.shouldDisableInputMethods(
                    Scope.CANVAS_ONLY, cubismFrame[0], editableField[0], cubismFrame[0]));

            // All Cubism windows scope covers dialogs and secondary frames, but never editable text
            assertTrue(MainViewImePolicy.shouldDisableInputMethods(
                    Scope.ALL_CUBISM_WINDOWS, dialogWindow[0], panel[0], cubismFrame[0]));
            assertTrue(MainViewImePolicy.shouldDisableInputMethods(
                    Scope.ALL_CUBISM_WINDOWS, pluginFrame[0], toolButton[0], cubismFrame[0]));
            assertFalse(MainViewImePolicy.shouldDisableInputMethods(
                    Scope.ALL_CUBISM_WINDOWS, dialogWindow[0], editableField[0], cubismFrame[0]));
            assertFalse(MainViewImePolicy.shouldDisableInputMethods(
                    Scope.ALL_CUBISM_WINDOWS, null, panel[0], cubismFrame[0]));
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                dialogWindow[0].dispose();
                pluginFrame[0].dispose();
                cubismFrame[0].dispose();
            });
        }
    }

    @Test
    void controllerAppliesScopeTransitionsAndRestoresComponentsOnUnlock() throws Exception {
        final JFrame[] cubismFrame = new JFrame[1];
        final JDialog[] otherDialog = new JDialog[1];
        final RecordingPanel[] mainSurface = new RecordingPanel[1];
        final RecordingTextField[] editableInput = new RecordingTextField[1];
        final RecordingPanel[] dialogPanel = new RecordingPanel[1];

        SwingUtilities.invokeAndWait(() -> {
            cubismFrame[0] = new JFrame("Live2D Cubism Editor 5.3.05");
            otherDialog[0] = new JDialog(cubismFrame[0], "Physics");
            mainSurface[0] = new RecordingPanel();
            editableInput[0] = new RecordingTextField();
            dialogPanel[0] = new RecordingPanel();
        });

        final InspectableFocusManager focusManager = new InspectableFocusManager();
        final MainViewImeLockController controller = new MainViewImeLockController(() -> focusManager);
        try {
            controller.applyPolicy(true, Scope.MAIN_WINDOW_NON_TEXT);
            focusManager.switchFocus(cubismFrame[0], mainSurface[0]);
            assertEquals(List.of(Boolean.FALSE), mainSurface[0].imeCalls);
            assertEquals(1, controller.trackedComponentCount());

            focusManager.switchFocus(cubismFrame[0], editableInput[0]);
            assertTrue(editableInput[0].imeCalls.isEmpty());

            focusManager.switchFocus(otherDialog[0], dialogPanel[0]);
            assertTrue(dialogPanel[0].imeCalls.isEmpty());

            // Switching to ALL_CUBISM_WINDOWS restores old components and locks current dialog panel
            controller.applyPolicy(true, Scope.ALL_CUBISM_WINDOWS);
            assertEquals(List.of(Boolean.FALSE, Boolean.TRUE), mainSurface[0].imeCalls);
            assertEquals(List.of(Boolean.FALSE), dialogPanel[0].imeCalls);

            // Disabling restores dialogPanel and stops reacting to future focus transitions
            controller.applyPolicy(false, Scope.ALL_CUBISM_WINDOWS);
            assertEquals(List.of(Boolean.FALSE, Boolean.TRUE), dialogPanel[0].imeCalls);
            assertEquals(0, controller.trackedComponentCount());

            final RecordingPanel afterUnlock = new RecordingPanel();
            focusManager.switchFocus(cubismFrame[0], afterUnlock);
            assertTrue(afterUnlock.imeCalls.isEmpty());
        } finally {
            controller.close();
            SwingUtilities.invokeAndWait(() -> {
                otherDialog[0].dispose();
                cubismFrame[0].dispose();
            });
        }
    }

    @Test
    void controllerSwitchesCompositionForPreFocusedCanvasAndRestoresForEditableInput() throws Exception {
        final JFrame[] cubismFrame = new JFrame[1];
        final RecordingPanel[] canvas = new RecordingPanel[1];
        final RecordingTextField[] editor = new RecordingTextField[1];
        final RecordingInputContext[] inputContext = new RecordingInputContext[1];

        SwingUtilities.invokeAndWait(() -> {
            cubismFrame[0] = new JFrame("Live2D Cubism Editor 5.3.05");
            inputContext[0] = new RecordingInputContext();
            canvas[0] = new RecordingPanel(inputContext[0]);
            editor[0] = new RecordingTextField(inputContext[0]);
        });

        final InspectableFocusManager focusManager = new InspectableFocusManager();
        final MainViewImeLockController controller = new MainViewImeLockController(() -> focusManager);
        try {
            // The main viewport already owns focus before the plugin enables.
            focusManager.switchFocus(cubismFrame[0], canvas[0]);
            controller.applyPolicy(true, Scope.MAIN_WINDOW_NON_TEXT);
            assertEquals(List.of(Boolean.FALSE), canvas[0].imeCalls);
            assertEquals(List.of(Boolean.FALSE), inputContext[0].compositionCalls);
            assertEquals(List.of(InputSubset.LATIN_DIGITS), inputContext[0].subsetCalls);
            assertFalse(inputContext[0].isCompositionEnabled());

            focusManager.switchFocus(cubismFrame[0], editor[0]);
            drainEdt();
            assertTrue(editor[0].imeCalls.isEmpty());
            assertEquals(List.of(Boolean.FALSE, Boolean.TRUE), inputContext[0].compositionCalls);
            assertEquals(List.of(InputSubset.LATIN_DIGITS, InputSubset.SIMPLIFIED_HANZI), inputContext[0].subsetCalls);
            assertTrue(inputContext[0].isCompositionEnabled());

            focusManager.switchFocus(cubismFrame[0], canvas[0]);
            assertEquals(List.of(Boolean.FALSE, Boolean.TRUE, Boolean.FALSE), inputContext[0].compositionCalls);
            assertEquals(
                    List.of(InputSubset.LATIN_DIGITS, InputSubset.SIMPLIFIED_HANZI, InputSubset.LATIN_DIGITS),
                    inputContext[0].subsetCalls);
            assertFalse(inputContext[0].isCompositionEnabled());

            controller.applyPolicy(false, Scope.MAIN_WINDOW_NON_TEXT);
            assertTrue(inputContext[0].isCompositionEnabled());
            assertEquals(
                    List.of(
                            InputSubset.LATIN_DIGITS,
                            InputSubset.SIMPLIFIED_HANZI,
                            InputSubset.LATIN_DIGITS,
                            InputSubset.SIMPLIFIED_HANZI),
                    inputContext[0].subsetCalls);
            assertEquals(Boolean.TRUE, canvas[0].imeCalls.get(canvas[0].imeCalls.size() - 1));
            assertEquals(0, controller.trackedComponentCount());
        } finally {
            controller.close();
            SwingUtilities.invokeAndWait(() -> cubismFrame[0].dispose());
        }
    }

    @Test
    void controllerKeepsIdentifierFieldsEnglishAndRestoresNormalTextInput() throws Exception {
        final JFrame[] cubismFrame = new JFrame[1];
        final RecordingPanel[] canvas = new RecordingPanel[1];
        final RecordingTextField[] nameField = new RecordingTextField[1];
        final RecordingTextField[] idField = new RecordingTextField[1];
        final RecordingInputContext[] inputContext = new RecordingInputContext[1];

        SwingUtilities.invokeAndWait(() -> {
            cubismFrame[0] = new JFrame("Live2D Cubism Editor 5.3.05");
            inputContext[0] = new RecordingInputContext();
            canvas[0] = new RecordingPanel(inputContext[0]);
            nameField[0] = new RecordingTextField(inputContext[0]);
            idField[0] = new RecordingTextField(inputContext[0]);
            final JPanel idRow = new JPanel();
            idRow.add(new JLabel("ID"));
            idRow.add(idField[0]);
        });

        final InspectableFocusManager focusManager = new InspectableFocusManager();
        final MainViewImeLockController controller = new MainViewImeLockController(() -> focusManager);
        try {
            focusManager.switchFocus(cubismFrame[0], nameField[0]);
            controller.applyPolicy(true, Scope.MAIN_WINDOW_NON_TEXT);
            drainEdt();
            assertTrue(inputContext[0].compositionCalls.isEmpty());

            focusManager.switchFocus(cubismFrame[0], canvas[0]);
            assertEquals(List.of(Boolean.FALSE), inputContext[0].compositionCalls);
            assertEquals(List.of(InputSubset.LATIN_DIGITS), inputContext[0].subsetCalls);

            focusManager.switchFocus(cubismFrame[0], idField[0]);
            drainEdt();
            assertEquals(List.of(Boolean.FALSE), inputContext[0].compositionCalls);
            assertEquals(List.of(InputSubset.LATIN_DIGITS), inputContext[0].subsetCalls);

            focusManager.switchFocus(cubismFrame[0], nameField[0]);
            drainEdt();
            assertEquals(List.of(Boolean.FALSE, Boolean.TRUE), inputContext[0].compositionCalls);
            assertEquals(List.of(InputSubset.LATIN_DIGITS, InputSubset.SIMPLIFIED_HANZI), inputContext[0].subsetCalls);

            focusManager.switchFocus(cubismFrame[0], idField[0]);
            drainEdt();
            assertEquals(List.of(Boolean.FALSE, Boolean.TRUE, Boolean.FALSE), inputContext[0].compositionCalls);
            assertEquals(
                    List.of(InputSubset.LATIN_DIGITS, InputSubset.SIMPLIFIED_HANZI, InputSubset.LATIN_DIGITS),
                    inputContext[0].subsetCalls);

            focusManager.switchFocus(cubismFrame[0], canvas[0]);
            drainEdt();
            assertEquals(List.of(Boolean.FALSE, Boolean.TRUE, Boolean.FALSE), inputContext[0].compositionCalls);

            focusManager.switchFocus(cubismFrame[0], nameField[0]);
            drainEdt();
            assertEquals(
                    List.of(Boolean.FALSE, Boolean.TRUE, Boolean.FALSE, Boolean.TRUE),
                    inputContext[0].compositionCalls);
        } finally {
            controller.close();
            SwingUtilities.invokeAndWait(() -> cubismFrame[0].dispose());
        }
    }

    @Test
    void controllerKeepsComponentFlagsWhenCompositionControlIsUnsupported() throws Exception {
        final JFrame[] cubismFrame = new JFrame[1];
        final RecordingPanel[] canvas = new RecordingPanel[1];
        final RecordingInputContext[] inputContext = new RecordingInputContext[1];

        SwingUtilities.invokeAndWait(() -> {
            cubismFrame[0] = new JFrame("Live2D Cubism Editor 5.3.05");
            inputContext[0] = new RecordingInputContext(true);
            canvas[0] = new RecordingPanel(inputContext[0]);
        });

        final InspectableFocusManager focusManager = new InspectableFocusManager();
        final MainViewImeLockController controller = new MainViewImeLockController(() -> focusManager);
        try {
            focusManager.switchFocus(cubismFrame[0], canvas[0]);
            controller.applyPolicy(true, Scope.MAIN_WINDOW_NON_TEXT);
            assertEquals(List.of(Boolean.FALSE), canvas[0].imeCalls);
            assertTrue(inputContext[0].compositionCalls.isEmpty());

            controller.applyPolicy(false, Scope.MAIN_WINDOW_NON_TEXT);
            assertEquals(List.of(Boolean.FALSE, Boolean.TRUE), canvas[0].imeCalls);
            assertEquals(0, controller.trackedComponentCount());
        } finally {
            controller.close();
            SwingUtilities.invokeAndWait(() -> cubismFrame[0].dispose());
        }
    }

    @Test
    void pluginContributesToggleAndScopeChoicePersistsAndCleansUp() throws Exception {
        final TestHarness harness = new TestHarness();
        final MainViewImeLockPlugin plugin = new MainViewImeLockPlugin();

        plugin.init(harness.context);
        plugin.enable();

        final SettingsControl.Toggle toggle = harness.findToggleControl();
        final SettingsControl.Choice scopeChoice = harness.findScopeControl();
        assertNotNull(toggle);
        assertNotNull(scopeChoice);
        assertEquals(Boolean.TRUE, toggle.binding().read());
        assertEquals(
                Scope.MAIN_WINDOW_NON_TEXT.configValue(), scopeChoice.binding().read());
        assertEquals(3, scopeChoice.options().size());

        scopeChoice.binding().write(Scope.CANVAS_ONLY.configValue());
        assertEquals("canvas-only", harness.configValues.get(MainViewImeLockSettings.SCOPE_KEY));
        assertEquals("canvas-only", scopeChoice.binding().read());

        scopeChoice.binding().write(Scope.ALL_CUBISM_WINDOWS.configValue());
        assertEquals("all-cubism-windows", harness.configValues.get(MainViewImeLockSettings.SCOPE_KEY));
        assertEquals("all-cubism-windows", scopeChoice.binding().read());

        toggle.binding().write(Boolean.FALSE);
        assertEquals("false", harness.configValues.get(MainViewImeLockSettings.ENABLED_KEY));
        assertEquals(Boolean.FALSE, toggle.binding().read());

        plugin.disable();
        assertTrue(harness.teardownCount.get() >= 1);
        harness.scope.close();
    }

    private static void drainEdt() throws Exception {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeAndWait(() -> {});
        }
    }

    private static final class RecordingPanel extends JPanel {
        final List<Boolean> imeCalls = new ArrayList<>();
        private final InputContext inputContext;

        RecordingPanel() {
            this(null);
        }

        RecordingPanel(final InputContext inputContext) {
            this.inputContext = inputContext;
        }

        @Override
        public InputContext getInputContext() {
            return inputContext;
        }

        @Override
        public void enableInputMethods(final boolean enable) {
            if (imeCalls != null) {
                imeCalls.add(enable);
            }
            super.enableInputMethods(enable);
        }
    }

    private static final class RecordingTextField extends JTextField {
        final List<Boolean> imeCalls = new ArrayList<>();
        private final InputContext inputContext;

        RecordingTextField() {
            this(null);
        }

        RecordingTextField(final InputContext inputContext) {
            this.inputContext = inputContext;
        }

        @Override
        public InputContext getInputContext() {
            return inputContext;
        }

        @Override
        public void enableInputMethods(final boolean enable) {
            if (imeCalls != null) {
                imeCalls.add(enable);
            }
            super.enableInputMethods(enable);
        }
    }

    private static final class RecordingInputContext extends InputContext {
        final List<Boolean> compositionCalls = new ArrayList<>();
        final List<Character.Subset> subsetCalls = new ArrayList<>();
        private final boolean unsupported;
        private boolean compositionEnabled = true;

        RecordingInputContext() {
            this(false);
        }

        RecordingInputContext(final boolean unsupported) {
            this.unsupported = unsupported;
        }

        @Override
        public boolean isCompositionEnabled() {
            if (unsupported) {
                throw new UnsupportedOperationException();
            }
            return compositionEnabled;
        }

        @Override
        public void setCompositionEnabled(final boolean enable) {
            if (unsupported) {
                throw new UnsupportedOperationException();
            }
            compositionCalls.add(enable);
            compositionEnabled = enable;
        }

        @Override
        public void setCharacterSubsets(final Character.Subset[] subsets) {
            if (unsupported) {
                throw new UnsupportedOperationException();
            }
            subsetCalls.add(subsets != null && subsets.length > 0 ? subsets[0] : null);
        }

        @Override
        public Locale getLocale() {
            return Locale.SIMPLIFIED_CHINESE;
        }

        @Override
        public void endComposition() {}
    }

    private static final class InspectableFocusManager extends DefaultKeyboardFocusManager {
        private Window focusedWindow;
        private Component focusOwner;

        @Override
        public Window getFocusedWindow() {
            return focusedWindow;
        }

        @Override
        public Component getFocusOwner() {
            return focusOwner;
        }

        void switchFocus(final Window window, final Component owner) {
            final Component previous = this.focusOwner;
            this.focusedWindow = window;
            this.focusOwner = owner;
            firePropertyChange("focusOwner", previous, owner);
        }
    }

    private static final class TestHarness {
        final Map<String, String> configValues = new HashMap<>();
        final List<SettingsContribution> contributions = new CopyOnWriteArrayList<>();
        final AtomicInteger teardownCount = new AtomicInteger();
        final DisposableScope scope = new DisposableScope();
        final PluginContext context;

        TestHarness() {
            final UiScheduler uiScheduler = new InlineUiScheduler(teardownCount);
            final UiHostCapabilityService uiHost = createUiHostProxy(contributions);
            final PluginConfigRegistry config = createConfigProxy(configValues);
            final PluginLogger logger = createNoopLogger();
            final PluginLocalization localization = createIdentityLocalization();
            final PluginServiceDirectory services = createServiceDirectory(uiHost);
            this.context = (PluginContext) Proxy.newProxyInstance(
                    PluginContext.class.getClassLoader(),
                    new Class<?>[] {PluginContext.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "config" -> config;
                        case "logger" -> logger;
                        case "uiScheduler" -> uiScheduler;
                        case "localization" -> localization;
                        case "disposableScope" -> scope;
                        case "services" -> services;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }

        SettingsControl.Toggle findToggleControl() {
            for (final SettingsContribution contribution : contributions) {
                if (contribution.control() instanceof SettingsControl.Toggle toggle) {
                    return toggle;
                }
            }
            return null;
        }

        SettingsControl.Choice findScopeControl() {
            for (final SettingsContribution contribution : contributions) {
                if (contribution.control() instanceof SettingsControl.Choice choice) {
                    return choice;
                }
            }
            return null;
        }
    }

    private static PluginServiceDirectory createServiceDirectory(final UiHostCapabilityService uiHost) {
        return (PluginServiceDirectory) Proxy.newProxyInstance(
                PluginServiceDirectory.class.getClassLoader(),
                new Class<?>[] {PluginServiceDirectory.class},
                (proxy, method, args) -> {
                    if ("find".equals(method.getName()) && args != null && args.length == 1) {
                        final Class<?> requested = (Class<?>) args[0];
                        return requested == UiHostCapabilityService.class ? Optional.of(uiHost) : Optional.empty();
                    }
                    if ("require".equals(method.getName()) && args != null && args.length == 1) {
                        final Class<?> requested = (Class<?>) args[0];
                        if (requested == UiHostCapabilityService.class) {
                            return uiHost;
                        }
                        throw new IllegalStateException("Missing service: " + requested.getName());
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private static UiHostCapabilityService createUiHostProxy(final List<SettingsContribution> contributions) {
        return (UiHostCapabilityService) Proxy.newProxyInstance(
                UiHostCapabilityService.class.getClassLoader(),
                new Class<?>[] {UiHostCapabilityService.class},
                (proxy, method, args) -> {
                    if ("contributeSettings".equals(method.getName()) && args != null && args.length == 1) {
                        final SettingsContribution contribution = (SettingsContribution) args[0];
                        contributions.add(contribution);
                        return (Registration) () -> contributions.remove(contribution);
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private static PluginConfigRegistry createConfigProxy(final Map<String, String> values) {
        return (PluginConfigRegistry) Proxy.newProxyInstance(
                PluginConfigRegistry.class.getClassLoader(),
                new Class<?>[] {PluginConfigRegistry.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "readScope", "writeScope" -> (Registration) () -> {};
                    case "readString" -> Optional.ofNullable(values.get(args[1]));
                    case "writeString" -> {
                        values.put((String) args[1], (String) args[2]);
                        yield null;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static PluginLogger createNoopLogger() {
        return (PluginLogger) Proxy.newProxyInstance(
                PluginLogger.class.getClassLoader(),
                new Class<?>[] {PluginLogger.class},
                (proxy, method, args) -> null);
    }

    private static PluginLocalization createIdentityLocalization() {
        return (PluginLocalization) Proxy.newProxyInstance(
                PluginLocalization.class.getClassLoader(),
                new Class<?>[] {PluginLocalization.class},
                (proxy, method, args) -> {
                    if ("text".equals(method.getName()) && args != null && args.length >= 1) {
                        return args[0];
                    }
                    if ("contains".equals(method.getName())) {
                        return Boolean.TRUE;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private static final class InlineUiScheduler implements UiScheduler {
        private final AtomicInteger teardownCount;

        InlineUiScheduler(final AtomicInteger teardownCount) {
            this.teardownCount = teardownCount;
        }

        @Override
        public Registration runOnUiThread(final Runnable work) {
            work.run();
            return () -> {};
        }

        @Override
        public Registration runOnUiThreadLater(final Runnable work, final Duration delay) {
            work.run();
            return () -> {};
        }

        @Override
        public boolean runUiTeardown(final Runnable cleanup, final Duration timeout) {
            teardownCount.incrementAndGet();
            cleanup.run();
            return true;
        }
    }
}
