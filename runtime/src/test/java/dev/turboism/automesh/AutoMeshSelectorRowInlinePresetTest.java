package dev.turboism.automesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.mesh.automesh.AlgorithmParameterDescriptor;
import dev.turboism.sdk.cubism.mesh.automesh.AlgorithmPreset;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshAlgorithm;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshRequest;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshResult;
import dev.turboism.sdk.plugin.CancellationToken;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Headless inline-group tests for {@link AutoMeshSelectorRow} using compiled host widget stubs.
 *
 * <p>Covers preset switching from hand-edited values, delete/restore preset transitions, decimal
 * precision on float sliders, and companion {@code auto*} enablement without needing the
 * proprietary Editor JAR.</p>
 */
class AutoMeshSelectorRowInlinePresetTest {

    private static final String ALGORITHM_ID = "plugin.region";
    private static final String NATIVE_ADD_TEXT = "Add native";
    private static final String NATIVE_DELETE_TEXT = "Delete native";
    private static final String NATIVE_OVERWRITE_TEXT = "Overwrite native";
    private static final String DIALOG_BUTTON_ELLIPSIS = "...";
    private static final String NEW_PRESET_NAME = "Added";

    @TempDir
    Path tempDir;

    @Test
    void editingASelectedPresetUpdatesItAndSwitchingPresetsKeepsSelection() throws Exception {
        try (HostHarness harness = HostHarness.compile(tempDir)) {
            final AutoMeshAlgorithmCatalog catalog = new AutoMeshAlgorithmCatalog();
            final AutoMeshSelectionState selection = new AutoMeshSelectionState(catalog);
            catalog.register(algorithm(), "plugin", 1L, () -> true);
            selection.selectAlgorithm(ALGORITHM_ID);
            final AtomicInteger placements = new AtomicInteger();
            final AutoMeshSelectorController controller = controller(catalog, selection, placements);
            final AutoMeshSelectorRow row = new AutoMeshSelectorRow(controller, Locale.ENGLISH, msg -> {});

            final Object panel = harness.buildInlinePanel();
            SwingUtilities.invokeAndWait(() -> row.attach(panel));
            SwingUtilities.invokeAndWait(() -> {});

            final List<?> groups = harness.centreChildren(panel);
            final Object presetCombo = harness.firstWidget(groups.get(2), "com.live2d.ui.control.CComboBox");
            assertNotNull(presetCombo);
            assertEquals(List.of("Sparse", "Detailed"), harness.comboItems(presetCombo));
            assertEquals(0, harness.selectedIndex(presetCombo));
            assertEquals(Optional.of("Sparse"), selection.selectedPresetName(ALGORITHM_ID));

            final Object settingsGroup = groups.get(4);
            final Object spacingSlider = harness.controlAtRow(settingsGroup, 0);
            final Object autoCheck = harness.controlAtRow(settingsGroup, 1);
            final Object levelSlider = harness.controlAtRow(settingsGroup, 2);

            assertFalse(harness.isEnabled(spacingSlider), "autoSpacing=true must disable spacing control initially");

            SwingUtilities.invokeAndWait(() -> harness.toggleCheckBox(autoCheck, false));
            assertTrue(harness.isEnabled(spacingSlider), "autoSpacing=false must enable spacing control");

            final int placementsBeforeEdit = placements.get();
            SwingUtilities.invokeAndWait(() -> harness.changeIntSlider(levelSlider, 3));
            assertEquals(
                    placementsBeforeEdit + 1,
                    placements.get(),
                    "an inline edit must place at once instead of waiting for a timer");
            assertEquals(
                    Optional.of("Sparse"),
                    selection.selectedPresetName(ALGORITHM_ID),
                    "an edit must stay on the selected preset instead of switching to a custom placeholder");
            assertEquals(0, harness.selectedIndex(presetCombo), "the combo must keep the selected preset");
            assertEquals("3", selection.parameterValues(algorithm()).get("level"));
            assertEquals("false", selection.parameterValues(algorithm()).get("autoSpacing"));
            assertEquals(
                    "1",
                    presetValues(selection, algorithm(), "Sparse").get("level"),
                    "an unsaved edit must not mutate the selected preset");
            assertEquals("true", presetValues(selection, algorithm(), "Sparse").get("autoSpacing"));

            // Switch to "Detailed" (index 1) and confirm its values reach the controls and selection.
            SwingUtilities.invokeAndWait(() -> harness.selectCombo(presetCombo, 1));
            assertEquals(Optional.of("Detailed"), selection.selectedPresetName(ALGORITHM_ID));
            assertEquals(1, harness.selectedIndex(presetCombo));

            final Object updatedSpacing = harness.controlAtRow(settingsGroup, 0);
            final Object updatedLevel = harness.controlAtRow(settingsGroup, 2);
            assertTrue(harness.isEnabled(updatedSpacing), "Detailed sets autoSpacing=false");
            assertEquals(24.0f, harness.floatValue(updatedSpacing), 0.01f);
            assertEquals(3, harness.intValue(updatedLevel));
            assertTrue(placements.get() >= 1, "preset selection must trigger placement");
        }
    }

    @Test
    void deletingAndOpeningLocationPreservesTheDeletedPreset() throws Exception {
        try (HostHarness harness = HostHarness.compile(tempDir)) {
            final AutoMeshAlgorithmCatalog catalog = new AutoMeshAlgorithmCatalog();
            final AutoMeshSelectionState selection = new AutoMeshSelectionState(catalog);
            catalog.register(algorithm(), "plugin", 1L, () -> true);
            selection.selectAlgorithm(ALGORITHM_ID);
            selection.selectPreset(algorithm(), "Detailed");
            final AtomicInteger placements = new AtomicInteger();
            final AutoMeshSelectorController controller = controller(catalog, selection, placements);
            final AutoMeshSelectorRow row = new AutoMeshSelectorRow(
                    controller,
                    Locale.ENGLISH,
                    msg -> {},
                    (owner, title, initialValue) -> NEW_PRESET_NAME,
                    (owner, title, message) -> true,
                    directory -> {
                        throw new AssertionError("an in-memory store has no location to open");
                    });

            final Object panel = harness.buildInlinePanel();
            SwingUtilities.invokeAndWait(() -> row.attach(panel));
            SwingUtilities.invokeAndWait(() -> {});

            final List<?> groups = harness.centreChildren(panel);
            final Object presetGroup = groups.get(2);
            final Object presetCombo = harness.firstWidget(presetGroup, "com.live2d.ui.control.CComboBox");
            final Object deleteButton = harness.buttons(presetGroup).get(1);
            assertNotNull(deleteButton);

            SwingUtilities.invokeAndWait(() -> harness.clickButton(deleteButton));
            assertEquals(Optional.of("Sparse"), selection.selectedPresetName(ALGORITHM_ID));
            assertEquals(0, harness.selectedIndex(presetCombo));
            assertEquals(List.of("Sparse"), harness.comboItems(presetCombo));

            final Object menu = harness.firstWidget(presetGroup, "com.live2d.ui.menu.CButtonMenu");
            assertNotNull(menu);
            final Object openLocationItem = harness.menuItemAt(menu, 1);
            assertEquals(
                    AutoMeshText.text(Locale.ENGLISH, AutoMeshParameterDialog.PRESET_OPEN_LOCATION_KEY),
                    harness.text(openLocationItem),
                    "the second menu item must name the save location action");
            SwingUtilities.invokeAndWait(() -> harness.clickButton(openLocationItem));
            assertEquals(Optional.of("Sparse"), selection.selectedPresetName(ALGORITHM_ID));
            assertEquals(0, harness.selectedIndex(presetCombo));
            assertEquals(
                    List.of("Sparse"),
                    harness.comboItems(presetCombo),
                    "opening the save location must not restore deleted presets");
        }
    }

    @Test
    void openLocationMenuMaterializesTheStoreAndOpensItsFolder() throws Exception {
        try (HostHarness harness = HostHarness.compile(tempDir)) {
            final Path storeFile = tempDir.resolve("state").resolve("runtime").resolve("automesh-presets.xml");
            final AutoMeshAlgorithmCatalog catalog = new AutoMeshAlgorithmCatalog();
            final AutoMeshSelectionState selection =
                    new AutoMeshSelectionState(catalog, new AutoMeshPresetStore(storeFile, message -> {}));
            catalog.register(algorithm(), "plugin", 1L, () -> true);
            selection.selectAlgorithm(ALGORITHM_ID);
            final AtomicInteger placements = new AtomicInteger();
            final AutoMeshSelectorController controller = controller(catalog, selection, placements);
            final List<String> diagnostics = new ArrayList<>();
            final List<Path> opened = new ArrayList<>();
            final AutoMeshSelectorRow row = new AutoMeshSelectorRow(
                    controller,
                    Locale.ENGLISH,
                    diagnostics::add,
                    (owner, title, initialValue) -> NEW_PRESET_NAME,
                    (owner, title, message) -> true,
                    opened::add);

            final Object panel = harness.buildInlinePanel();
            SwingUtilities.invokeAndWait(() -> row.attach(panel));
            SwingUtilities.invokeAndWait(() -> {});

            final List<?> groups = harness.centreChildren(panel);
            final Object presetGroup = groups.get(2);
            final Object menu = harness.firstWidget(presetGroup, "com.live2d.ui.menu.CButtonMenu");
            final Object openLocationItem = harness.menuItemAt(menu, 1);
            diagnostics.clear();
            SwingUtilities.invokeAndWait(() -> harness.clickButton(openLocationItem));

            assertEquals(List.of(storeFile.getParent()), opened, "the menu must reveal the preset store folder");
            assertTrue(Files.isRegularFile(storeFile), "revealing the location must materialize the store file");
            assertTrue(Files.isDirectory(storeFile.getParent()), "the opened save location must exist");
            assertEquals(List.of(), diagnostics, "a valid preset store location must open without diagnostics");
        }
    }

    @Test
    void cancelledPresetConfirmationsKeepTheTargetUnchanged() throws Exception {
        try (HostHarness harness = HostHarness.compile(tempDir)) {
            final AutoMeshAlgorithm algorithm = algorithm();
            final AutoMeshAlgorithmCatalog catalog = new AutoMeshAlgorithmCatalog();
            catalog.register(algorithm, "plugin", 1L, () -> true);
            final AutoMeshSelectionState selection = new AutoMeshSelectionState(catalog);
            selection.selectAlgorithm(ALGORITHM_ID);
            selection.selectPreset(algorithm, "Detailed");
            final AtomicInteger placements = new AtomicInteger();
            final AutoMeshSelectorController controller = controller(catalog, selection, placements);
            final List<String> confirmations = new ArrayList<>();
            final AutoMeshSelectorRow row = new AutoMeshSelectorRow(
                    controller,
                    Locale.ENGLISH,
                    msg -> {},
                    (owner, title, initialValue) -> NEW_PRESET_NAME,
                    (owner, title, message) -> {
                        confirmations.add(message);
                        return false;
                    });

            final Object panel = harness.buildInlinePanel();
            SwingUtilities.invokeAndWait(() -> row.attach(panel));
            SwingUtilities.invokeAndWait(() -> {});

            final List<?> groups = harness.centreChildren(panel);
            final Object settingsGroup = groups.get(4);
            final Object levelSlider = harness.controlAtRow(settingsGroup, 2);
            final Map<String, String> originalDetailed = presetValues(selection, algorithm, "Detailed");
            SwingUtilities.invokeAndWait(() -> harness.changeIntSlider(levelSlider, 2));
            assertEquals(
                    Optional.of("Detailed"),
                    selection.selectedPresetName(ALGORITHM_ID),
                    "an edit keeps the selected preset");
            assertEquals("2", selection.parameterValues(algorithm).get("level"));
            assertEquals(
                    originalDetailed,
                    presetValues(selection, algorithm, "Detailed"),
                    "an unsaved edit must leave the saved preset unchanged");
            final List<Object> pluginButtons = harness.buttons(groups.get(2));

            SwingUtilities.invokeAndWait(() -> harness.clickButton(pluginButtons.get(2)));
            assertEquals(
                    originalDetailed,
                    presetValues(selection, algorithm, "Detailed"),
                    "a cancelled Overwrite must leave the saved preset unchanged");
            assertEquals(Optional.of("Detailed"), selection.selectedPresetName(ALGORITHM_ID));

            SwingUtilities.invokeAndWait(() -> harness.clickButton(pluginButtons.get(1)));
            assertEquals(
                    List.of("Sparse", "Detailed"),
                    selection.presets(algorithm).stream()
                            .map(AlgorithmPreset::name)
                            .toList(),
                    "a cancelled Delete must keep the preset");
            assertEquals(
                    List.of(
                            AutoMeshText.format(
                                    Locale.ENGLISH, AutoMeshParameterDialog.PRESET_OVERWRITE_CONFIRM_KEY, "Detailed"),
                            AutoMeshText.format(
                                    Locale.ENGLISH, AutoMeshParameterDialog.PRESET_DELETE_CONFIRM_KEY, "Detailed")),
                    confirmations);
        }
    }

    @Test
    void presetButtonsMatchTheirNativeLabelsAndActions() throws Exception {
        try (HostHarness harness = HostHarness.compile(tempDir)) {
            final AutoMeshAlgorithm algorithm = algorithm();
            final AutoMeshAlgorithmCatalog catalog = new AutoMeshAlgorithmCatalog();
            catalog.register(algorithm, "plugin", 1L, () -> true);
            final AutoMeshSelectionState selection = new AutoMeshSelectionState(catalog);
            selection.selectAlgorithm(ALGORITHM_ID);
            selection.selectPreset(algorithm, "Detailed");
            final AtomicInteger placements = new AtomicInteger();
            final AutoMeshSelectorController controller = controller(catalog, selection, placements);
            final List<String> prompts = new ArrayList<>();
            final List<String> confirmations = new ArrayList<>();
            final AutoMeshSelectorRow row = new AutoMeshSelectorRow(
                    controller,
                    Locale.ENGLISH,
                    msg -> {},
                    (owner, title, initialValue) -> {
                        prompts.add(title);
                        return NEW_PRESET_NAME;
                    },
                    (owner, title, message) -> {
                        confirmations.add(message);
                        return true;
                    });

            final Object panel = harness.buildInlinePanel();
            SwingUtilities.invokeAndWait(() -> row.attach(panel));
            SwingUtilities.invokeAndWait(() -> {});

            final List<?> groups = harness.centreChildren(panel);
            final List<Object> nativeButtons = harness.buttons(groups.get(1));
            final List<Object> pluginButtons = harness.buttons(groups.get(2));
            assertEquals(
                    List.of(NATIVE_ADD_TEXT + DIALOG_BUTTON_ELLIPSIS, NATIVE_DELETE_TEXT, NATIVE_OVERWRITE_TEXT),
                    harness.buttonTexts(nativeButtons));
            assertEquals(
                    harness.buttonTexts(nativeButtons),
                    harness.buttonTexts(pluginButtons),
                    "plugin buttons must display the native labels in host order");
            assertEquals(
                    List.of("CDlgButton", "CButton", "CButton"),
                    pluginButtons.stream()
                            .map(button -> button.getClass().getSimpleName())
                            .toList());

            final Object settingsGroup = groups.get(4);
            final Object levelSlider = harness.controlAtRow(settingsGroup, 2);
            SwingUtilities.invokeAndWait(() -> harness.changeIntSlider(levelSlider, 2));
            assertEquals(
                    Optional.of("Detailed"),
                    selection.selectedPresetName(ALGORITHM_ID),
                    "a parameter edit keeps the selected preset name");
            assertTrue(harness.isEnabled(pluginButtons.get(1)), "Delete must stay enabled while a preset is selected");
            assertTrue(
                    harness.isEnabled(pluginButtons.get(2)), "Overwrite must stay enabled while a preset is selected");
            final Map<String, String> editedValues = selection.parameterValues(algorithm);
            assertEquals("2", editedValues.get("level"));
            assertEquals(
                    "3",
                    presetValues(selection, algorithm, "Detailed").get("level"),
                    "an unsaved edit must not overwrite the selected preset yet");
            SwingUtilities.invokeAndWait(() -> harness.clickButton(pluginButtons.get(2)));
            assertEquals(Optional.of("Detailed"), selection.selectedPresetName(ALGORITHM_ID));
            assertEquals(
                    editedValues,
                    presetValues(selection, algorithm, "Detailed"),
                    "Overwrite must save the edited values into the selected preset");
            assertTrue(prompts.isEmpty(), "Overwrite must not open a name prompt");
            assertEquals(
                    List.of(AutoMeshText.format(
                            Locale.ENGLISH, AutoMeshParameterDialog.PRESET_OVERWRITE_CONFIRM_KEY, "Detailed")),
                    confirmations,
                    "Overwrite must confirm the named preset before acting");

            SwingUtilities.invokeAndWait(() -> harness.clickButton(pluginButtons.get(0)));
            assertEquals(1, prompts.size(), "Add must prompt for a name");
            assertEquals(AutoMeshText.text(Locale.ENGLISH, AutoMeshParameterDialog.PRESET_PROMPT_KEY), prompts.get(0));
            assertEquals(
                    List.of("Sparse", "Detailed", NEW_PRESET_NAME),
                    selection.presets(algorithm).stream()
                            .map(AlgorithmPreset::name)
                            .toList());
            assertEquals(Optional.of(NEW_PRESET_NAME), selection.selectedPresetName(ALGORITHM_ID));

            SwingUtilities.invokeAndWait(() -> harness.clickButton(pluginButtons.get(1)));
            assertEquals(1, prompts.size(), "Delete must not open a name prompt");
            assertEquals(
                    List.of("Sparse", "Detailed"),
                    selection.presets(algorithm).stream()
                            .map(AlgorithmPreset::name)
                            .toList(),
                    "Delete must remove the selected preset");
            assertEquals(Optional.of("Detailed"), selection.selectedPresetName(ALGORITHM_ID));
            assertEquals(
                    List.of(
                            AutoMeshText.format(
                                    Locale.ENGLISH, AutoMeshParameterDialog.PRESET_OVERWRITE_CONFIRM_KEY, "Detailed"),
                            AutoMeshText.format(
                                    Locale.ENGLISH,
                                    AutoMeshParameterDialog.PRESET_DELETE_CONFIRM_KEY,
                                    NEW_PRESET_NAME)),
                    confirmations,
                    "Delete must confirm the named preset before acting");
        }
    }

    private static Map<String, String> presetValues(
            final AutoMeshSelectionState selection, final AutoMeshAlgorithm algorithm, final String name) {
        return selection.presets(algorithm).stream()
                .filter(preset -> preset.name().equals(name))
                .findFirst()
                .orElseThrow()
                .values();
    }

    private static AutoMeshSelectorController controller(
            final AutoMeshAlgorithmCatalog catalog,
            final AutoMeshSelectionState selection,
            final AtomicInteger placements) {
        return new AutoMeshSelectorController(
                new AutoMeshSelectorSource() {
                    @Override
                    public List<AutoMeshAlgorithm> algorithms() {
                        return catalog.algorithms();
                    }

                    @Override
                    public AutoMeshSelectionState selection() {
                        return selection;
                    }

                    @Override
                    public void placeCurrentSelection(final Object container, final Consumer<String> diagnostics) {
                        placements.incrementAndGet();
                    }
                },
                Locale.ENGLISH);
    }

    private static AutoMeshAlgorithm algorithm() {
        return new AutoMeshAlgorithm(
                ALGORITHM_ID,
                "Region",
                "Texture regions",
                List.of(
                        new AlgorithmParameterDescriptor.DoubleParameter(
                                "spacing", "Spacing", "", 2.0, 200.0, 0.5, 3, 40.0),
                        new AlgorithmParameterDescriptor.BoolParameter("autoSpacing", "Auto spacing", "", true),
                        new AlgorithmParameterDescriptor.IntParameter("level", "Level", "", 1, 3, 1, 2)),
                List.of(
                        new AlgorithmPreset("Sparse", Map.of("autoSpacing", "true", "level", "1")),
                        new AlgorithmPreset("Detailed", Map.of("autoSpacing", "false", "spacing", "24", "level", "3"))),
                (AutoMeshRequest request, CancellationToken cancellation) -> AutoMeshResult.Cancelled.INSTANCE);
    }

    /** Compiles minimal host widget stubs in a temp directory for reflection testing. */
    private static final class HostHarness implements AutoCloseable {

        private final URLClassLoader loader;

        private HostHarness(final URLClassLoader loader) {
            this.loader = loader;
        }

        static HostHarness compile(final Path root) throws IOException {
            final Path src = root.resolve("src");
            final Path out = root.resolve("out");
            Files.createDirectories(out);
            final List<Path> sources = writeSources(src);
            final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
            assertNotNull(compiler, "JDK compiler is required for headless host stub compilation");
            final List<String> args = new ArrayList<>();
            args.add("-cp");
            args.add(System.getProperty("java.class.path"));
            args.add("-d");
            args.add(out.toString());
            for (final Path source : sources) {
                args.add(source.toString());
            }
            final int exit = compiler.run(null, null, null, args.toArray(String[]::new));
            assertEquals(0, exit, "host stub compilation failed");
            return new HostHarness(new URLClassLoader(
                    new URL[] {out.toUri().toURL()}, AutoMeshSelectorRowInlinePresetTest.class.getClassLoader()));
        }

        Object buildInlinePanel() throws Exception {
            final Class<?> paneType = type("com.live2d.ui.container.CSimplePane");
            final Class<?> vboxType = type("com.live2d.ui.container.CVBox");
            final Class<?> hboxType = type("com.live2d.ui.container.CHBox");
            final Class<?> widgetType = type("com.live2d.ui.CWidget");
            final Class<?> borderType = type("com.live2d.ui.border.CBorder");
            final Class<?> titledType = type("com.live2d.ui.border.CTitledBorder");
            final Class<?> markerType = type("kotlin.jvm.internal.DefaultConstructorMarker");
            final Object panel = paneType.getConstructor().newInstance();
            final Object centre = vboxType.getConstructor().newInstance();
            final Object nativePreset = vboxType.getConstructor().newInstance();
            final Object nativeBorder = titledType
                    .getConstructor(String.class, borderType, int.class, markerType)
                    .newInstance("Native Preset", null, 2, null);
            widgetType.getMethod("setBorder", borderType).invoke(nativePreset, nativeBorder);
            final Object row = hboxType.getConstructor().newInstance();
            final Object combo = type("com.live2d.ui.control.CComboBox")
                    .getConstructor(List.class)
                    .newInstance(List.of("Native"));
            final Object add =
                    type("com.live2d.ui.control.CDlgButton").getConstructor().newInstance();
            type("com.live2d.ui.control.CAbstractButton")
                    .getMethod("setText", String.class)
                    .invoke(add, NATIVE_ADD_TEXT);
            final Object del =
                    type("com.live2d.ui.control.CButton").getConstructor().newInstance();
            type("com.live2d.ui.control.CAbstractButton")
                    .getMethod("setText", String.class)
                    .invoke(del, NATIVE_DELETE_TEXT);
            final Object overwrite =
                    type("com.live2d.ui.control.CButton").getConstructor().newInstance();
            type("com.live2d.ui.control.CAbstractButton")
                    .getMethod("setText", String.class)
                    .invoke(overwrite, NATIVE_OVERWRITE_TEXT);
            type("com.live2d.ui.container.CContainer")
                    .getMethod("unaryPlus", widgetType)
                    .invoke(row, combo);
            type("com.live2d.ui.container.CContainer")
                    .getMethod("unaryPlus", widgetType)
                    .invoke(row, add);
            type("com.live2d.ui.container.CContainer")
                    .getMethod("unaryPlus", widgetType)
                    .invoke(row, del);
            type("com.live2d.ui.container.CContainer")
                    .getMethod("unaryPlus", widgetType)
                    .invoke(row, overwrite);
            type("com.live2d.ui.container.CContainer")
                    .getMethod("unaryPlus", widgetType)
                    .invoke(nativePreset, row);
            final Object nativeSettings = vboxType.getConstructor().newInstance();
            final Object settingsBorder = titledType
                    .getConstructor(String.class, borderType, int.class, markerType)
                    .newInstance("Native Settings", null, 2, null);
            widgetType.getMethod("setBorder", borderType).invoke(nativeSettings, settingsBorder);
            type("com.live2d.ui.container.CContainer")
                    .getMethod("unaryPlus", widgetType)
                    .invoke(centre, nativePreset);
            type("com.live2d.ui.container.CContainer")
                    .getMethod("unaryPlus", widgetType)
                    .invoke(centre, nativeSettings);
            paneType.getMethod("setCenter", widgetType).invoke(panel, centre);
            return panel;
        }

        List<?> centreChildren(final Object panel) throws Exception {
            final Object centre = panel.getClass().getMethod("getCenter").invoke(panel);
            return (List<?>) centre.getClass().getMethod("getChildren").invoke(centre);
        }

        Object firstWidget(final Object root, final String className) throws Exception {
            final Class<?> target = type(className);
            if (target.isInstance(root)) {
                return root;
            }
            if (type("com.live2d.ui.container.CContainer").isInstance(root)) {
                for (final Object child :
                        (List<?>) root.getClass().getMethod("getChildren").invoke(root)) {
                    final Object hit = firstWidget(child, className);
                    if (hit != null) {
                        return hit;
                    }
                }
            }
            return null;
        }

        Object buttonAt(final Object root, final String className, final int index) throws Exception {
            final List<Object> found = new ArrayList<>();
            collect(root, type(className), found);
            return found.get(index);
        }

        List<Object> buttons(final Object root) throws Exception {
            final List<Object> found = new ArrayList<>();
            collect(root, type("com.live2d.ui.control.CAbstractButton"), found);
            return found;
        }

        String text(final Object button) throws Exception {
            return (String) type("com.live2d.ui.control.CAbstractButton")
                    .getMethod("getText")
                    .invoke(button);
        }

        List<String> buttonTexts(final List<Object> buttons) throws Exception {
            final List<String> texts = new ArrayList<>(buttons.size());
            for (final Object button : buttons) {
                texts.add(text(button));
            }
            return texts;
        }

        private void collect(final Object root, final Class<?> target, final List<Object> out) throws Exception {
            if (target.isInstance(root)) {
                out.add(root);
            }
            if (type("com.live2d.ui.container.CContainer").isInstance(root)) {
                for (final Object child :
                        (List<?>) root.getClass().getMethod("getChildren").invoke(root)) {
                    collect(child, target, out);
                }
            }
        }

        Object menuItemAt(final Object menu, final int index) throws Exception {
            final Object popup = menu.getClass().getMethod("getPopupMenu").invoke(menu);
            final List<?> items = (List<?>) popup.getClass().getMethod("d").invoke(popup);
            return items.get(index);
        }

        Object controlAtRow(final Object settingsGroup, final int rowIndex) throws Exception {
            final List<?> rows =
                    (List<?>) settingsGroup.getClass().getMethod("getChildren").invoke(settingsGroup);
            final Object row = rows.get(rowIndex);
            final List<?> columns =
                    (List<?>) row.getClass().getMethod("getChildren").invoke(row);
            return columns.get(1);
        }

        boolean isEnabled(final Object widget) throws Exception {
            return (Boolean) widget.getClass().getMethod("isEnabled").invoke(widget);
        }

        int selectedIndex(final Object combo) throws Exception {
            return ((Number) combo.getClass().getMethod("getSelectedIndex").invoke(combo)).intValue();
        }

        List<?> comboItems(final Object combo) throws Exception {
            final Object model = combo.getClass().getMethod("getModel").invoke(combo);
            return (List<?>) model.getClass().getField("items").get(model);
        }

        float floatValue(final Object slider) throws Exception {
            return ((Number) slider.getClass().getMethod("getValue").invoke(slider)).floatValue();
        }

        int intValue(final Object slider) throws Exception {
            return ((Number) slider.getClass().getMethod("getValue").invoke(slider)).intValue();
        }

        void selectCombo(final Object combo, final int index) {
            try {
                combo.getClass().getMethod("selectByUser", int.class).invoke(combo, index);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }

        void changeIntSlider(final Object slider, final int value) {
            try {
                slider.getClass().getMethod("changeByUser", int.class).invoke(slider, value);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }

        void toggleCheckBox(final Object checkBox, final boolean checked) {
            try {
                checkBox.getClass().getMethod("toggleByUser", boolean.class).invoke(checkBox, checked);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }

        void clickButton(final Object button) {
            try {
                button.getClass().getMethod("clickByUser").invoke(button);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }

        private Class<?> type(final String name) throws ClassNotFoundException {
            return Class.forName(name, false, loader);
        }

        @Override
        public void close() throws IOException {
            loader.close();
        }

        private static List<Path> writeSources(final Path src) throws IOException {
            final Map<String, String> files = Map.ofEntries(
                    Map.entry(
                            "com/live2d/type/CInsets.java",
                            "package com.live2d.type; public class CInsets { public CInsets(int t,int r,int b,int l){} }"),
                    Map.entry(
                            "com/live2d/ui/a/a.java",
                            "package com.live2d.ui.a; public class a { public static final a f = new a(); }"),
                    Map.entry(
                            "com/live2d/ui/container/a/c.java",
                            "package com.live2d.ui.container.a; public class c { public static final c a = new c(); }"),
                    Map.entry(
                            "com/live2d/ui/border/CBorder.java",
                            "package com.live2d.ui.border; public class CBorder {}"),
                    Map.entry(
                            "com/live2d/ui/border/CTitledBorder.java",
                            "package com.live2d.ui.border; import kotlin.jvm.internal.DefaultConstructorMarker;"
                                    + " public class CTitledBorder extends CBorder {"
                                    + " private final String title;"
                                    + " public CTitledBorder(String t, CBorder b, int m, DefaultConstructorMarker k) { this.title = t; }"
                                    + " public String getTitle() { return title; } }"),
                    Map.entry(
                            "com/live2d/ui/CWidget.java",
                            "package com.live2d.ui; import com.live2d.type.CInsets; import com.live2d.ui.border.CBorder;"
                                    + " public class CWidget {"
                                    + " private boolean enabled = true; private boolean visible = true; private CBorder border;"
                                    + " public void setToolTipText(String s) {}"
                                    + " public void setEnabled(boolean e) { enabled = e; }"
                                    + " public boolean isEnabled() { return enabled; }"
                                    + " public void setVisible(boolean v) { visible = v; }"
                                    + " public boolean isVisible() { return visible; }"
                                    + " public void revalidate() {} public void repaint() {}"
                                    + " public void setBorder(CBorder b) { border = b; }"
                                    + " public CBorder getBorder() { return border; }"
                                    + " public void setMarginInt(int m) {}"
                                    + " public void setMargin(CInsets i) {}"
                                    + " public void setPrefWidth(int w) {}"
                                    + " public javax.swing.JComponent getJComponent() { return null; } }"),
                    Map.entry(
                            "com/live2d/ui/container/CContainer.java",
                            "package com.live2d.ui.container; import com.live2d.ui.CWidget; import java.util.*;"
                                    + " public class CContainer extends CWidget {"
                                    + " private final List<CWidget> children = new ArrayList<>();"
                                    + " public void unaryPlus(CWidget w) { children.add(w); }"
                                    + " public void add(CWidget w, int i) { if (i < 0 || i >= children.size()) children.add(w); else children.add(i, w); }"
                                    + " public List<CWidget> getChildren() { return children; }"
                                    + " public void removeAll() { children.clear(); } }"),
                    Map.entry(
                            "com/live2d/ui/container/CSimplePane.java",
                            "package com.live2d.ui.container; import com.live2d.ui.CWidget;"
                                    + " public class CSimplePane extends CContainer {"
                                    + " private CWidget center;"
                                    + " public void setCenter(CWidget c) { center = c; }"
                                    + " public CWidget getCenter() { return center; } }"),
                    Map.entry(
                            "com/live2d/ui/container/CVBox.java",
                            "package com.live2d.ui.container; public class CVBox extends CContainer {}"),
                    Map.entry(
                            "com/live2d/ui/container/CHBox.java",
                            "package com.live2d.ui.container; import com.live2d.ui.CWidget; import com.live2d.ui.container.a.c;"
                                    + " public class CHBox extends CContainer { public void setHgrow(CWidget w, c g) {} }"),
                    Map.entry(
                            "com/live2d/ui/container/CSpacer.java",
                            "package com.live2d.ui.container; import com.live2d.ui.CWidget;"
                                    + " public class CSpacer extends CWidget { public CSpacer() {} public CSpacer(int w, int h) {} }"),
                    Map.entry(
                            "com/live2d/ui/control/CLabel.java",
                            "package com.live2d.ui.control; import com.live2d.ui.CWidget; import com.live2d.ui.a.a;"
                                    + " public class CLabel extends CWidget {"
                                    + " public CLabel(String t) {}"
                                    + " public int getEnoughWidth() { return 80; }"
                                    + " public void setHorizontalAlignment(a align) {} }"),
                    Map.entry(
                            "com/live2d/ui/control/CComboBox.java",
                            "package com.live2d.ui.control; import com.live2d.ui.CWidget; import java.util.*; import kotlin.jvm.functions.Function1;"
                                    + " public class CComboBox extends CWidget {"
                                    + " public static class a { public final List<String> items; public a(List<String> items) { this.items = new ArrayList<>(items); } }"
                                    + " private a model; private int selected; private Function1 onSelected;"
                                    + " public CComboBox(List<String> items) { this.model = new a(items); }"
                                    + " public a getModel() { return model; }"
                                    + " public void setModel(a m) { this.model = m; }"
                                    + " public void updatePopupWidth() {}"
                                    + " public void setSelectedIndex(int i) { this.selected = i; }"
                                    + " public int getSelectedIndex() { return selected; }"
                                    + " public void setOnSelected(Function1 f) { this.onSelected = f; }"
                                    + " public void selectByUser(int i) { this.selected = i; if (onSelected != null) onSelected.invoke(null); } }"),
                    Map.entry(
                            "com/live2d/ui/control/CAbstractButton.java",
                            "package com.live2d.ui.control; import com.live2d.ui.CWidget; import java.util.*; import kotlin.jvm.functions.Function1;"
                                    + " public class CAbstractButton extends CWidget {"
                                    + " private String text; private final List<Function1> actions = new ArrayList<>();"
                                    + " public void setText(String t) { text = t; }"
                                    + " public String getText() { return text; }"
                                    + " public void addOnAction(Function1 f) { actions.add(f); }"
                                    + " public void clickByUser() { for (Function1 f : new ArrayList<>(actions)) f.invoke(null); } }"),
                    Map.entry(
                            "com/live2d/ui/control/CButton.java",
                            "package com.live2d.ui.control; public class CButton extends CAbstractButton {}"),
                    Map.entry(
                            "com/live2d/ui/control/CDlgButton.java",
                            "package com.live2d.ui.control; public class CDlgButton extends CButton {"
                                    + " public void setText(String t) { super.setText(t + \"...\"); } }"),
                    Map.entry(
                            "com/live2d/ui/control/CCheckBox.java",
                            "package com.live2d.ui.control; public class CCheckBox extends CAbstractButton {"
                                    + " private boolean checked;"
                                    + " public void setChecked(Boolean b) { checked = Boolean.TRUE.equals(b); }"
                                    + " public boolean isChecked() { return checked; }"
                                    + " public void toggleByUser(boolean b) { checked = b; clickByUser(); } }"),
                    Map.entry(
                            "com/live2d/ui/control/CSlidableInt.java",
                            "package com.live2d.ui.control; import com.live2d.ui.CWidget; import kotlin.jvm.functions.Function1;"
                                    + " public class CSlidableInt extends CWidget {"
                                    + " private int value; private Function1 onChanged;"
                                    + " public void setMin(int v) {} public void setMax(int v) {} public void setSlideWeight(float w) {}"
                                    + " public void setValue(int v) { value = v; }"
                                    + " public int getValue() { return value; }"
                                    + " public void setOnChanged(Function1 f) { onChanged = f; }"
                                    + " public void changeByUser(int v) { value = v; if (onChanged != null) onChanged.invoke(null); } }"),
                    Map.entry(
                            "com/live2d/ui/control/CSlidableFloat.java",
                            "package com.live2d.ui.control; import com.live2d.ui.CWidget; import kotlin.jvm.functions.Function1;"
                                    + " public class CSlidableFloat extends CWidget {"
                                    + " private float value; private Function1 onChanged;"
                                    + " public void setMin(float v) {} public void setMax(float v) {} public void setKeta(int k) {} public void setSlideWeight(float w) {}"
                                    + " public void setValue(float v) { value = v; }"
                                    + " public float getValue() { return value; }"
                                    + " public void setOnChanged(Function1 f) { onChanged = f; }"
                                    + " public void changeByUser(float v) { value = v; if (onChanged != null) onChanged.invoke(null); } }"),
                    Map.entry(
                            "com/live2d/ui/control/CTextField.java",
                            "package com.live2d.ui.control; import com.live2d.ui.CWidget; import kotlin.jvm.functions.Function1;"
                                    + " public class CTextField extends CWidget {"
                                    + " private String text; private Function1 onAction;"
                                    + " public CTextField(String t) { text = t; }"
                                    + " public void setText(String t) { text = t; }"
                                    + " public String getText() { return text; }"
                                    + " public void setOnAction(Function1 f) { onAction = f; } }"),
                    Map.entry(
                            "com/live2d/ui/menu/CMenuItem.java",
                            "package com.live2d.ui.menu; import com.live2d.ui.control.CAbstractButton;"
                                    + " public class CMenuItem extends CAbstractButton {}"),
                    Map.entry(
                            "com/live2d/ui/menu/k.java",
                            "package com.live2d.ui.menu; import java.util.*;"
                                    + " public class k { public final List<CMenuItem> items = new ArrayList<>();"
                                    + " public List<CMenuItem> d() { return items; } }"),
                    Map.entry(
                            "com/live2d/ui/menu/CButtonMenu.java",
                            "package com.live2d.ui.menu; import com.live2d.ui.CWidget;"
                                    + " public class CButtonMenu extends CWidget {"
                                    + " private final k popup = new k();"
                                    + " public CButtonMenu(String t) {}"
                                    + " public void add(CMenuItem item) { popup.items.add(item); }"
                                    + " public k getPopupMenu() { return popup; } }"));
            final List<Path> paths = new ArrayList<>(files.size());
            for (final Map.Entry<String, String> entry : files.entrySet()) {
                final Path file = src.resolve(entry.getKey());
                Files.createDirectories(file.getParent());
                Files.writeString(file, entry.getValue(), StandardCharsets.UTF_8);
                paths.add(file);
            }
            return paths;
        }
    }
}
