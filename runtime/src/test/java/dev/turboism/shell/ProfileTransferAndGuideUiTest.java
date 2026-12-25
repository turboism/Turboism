package dev.turboism.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.config.ProfileBundle;
import dev.turboism.config.ProfileBundleService;
import dev.turboism.config.RuntimeConfigKeys;
import dev.turboism.config.RuntimeConfigRepository;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.KeybindingService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.runtime.RuntimeSettings;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import dev.turboism.sdk.ui.settings.SettingsContributionSource;
import dev.turboism.sdk.ui.window.TurboismCardPageView;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProfileTransferAndGuideUiTest {

    private static final List<String> I18N_BUNDLES = List.of(
            "/META-INF/turboism/i18n/messages.properties",
            "/META-INF/turboism/i18n/messages_en.properties",
            "/META-INF/turboism/i18n/messages_ja.properties",
            "/META-INF/turboism/i18n/messages_ko.properties",
            "/META-INF/turboism/i18n/messages_zh_Hans.properties",
            "/META-INF/turboism/i18n/messages_zh_Hant.properties");

    private static final List<String> REQUIRED_NEW_KEYS = List.of(
            "settings.export-profile",
            "settings.export-profile.tooltip",
            "settings.import-profile",
            "settings.import-profile.tooltip",
            "settings.profile.home-unavailable",
            "settings.profile.preview.title",
            "settings.profile.preview.apply",
            "settings.profile.preview.cancel",
            "settings.profile.preview.open-market",
            "settings.profile.preview.restart-required",
            "settings.profile.error.profile-symlink-rejected",
            "settings.profile.error.profile-too-large",
            "settings.profile.error.profile-path-traversal",
            "settings.profile.error.profile-unsupported-schema",
            "guide.action.import-profile",
            "guide.plugins.restart-required",
            "guide.plugins.empty",
            "guide.plugins.toggle-failed");

    @TempDir
    Path tempDir;

    @Test
    void allNewLocalizationKeysExistAcrossEverySupportedLocale() throws Exception {
        for (String resource : I18N_BUNDLES) {
            final Properties props = new Properties();
            try (InputStream stream = ProfileTransferAndGuideUiTest.class.getResourceAsStream(resource)) {
                assertNotNull(stream, "Missing i18n bundle: " + resource);
                props.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
            }
            for (String key : REQUIRED_NEW_KEYS) {
                final String value = props.getProperty(key);
                assertNotNull(value, "Missing key " + key + " in " + resource);
                assertFalse(value.isBlank(), "Blank value for " + key + " in " + resource);
            }
        }
    }

    @Test
    void maintenanceTabContainsExportAndImportButtonsAndConflictPreviewModalRendersDiffs() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI verification requires a display");
        final PluginLocalization i18n = loadEnglishLocalization();
        final Path sourceHome = tempDir.resolve("source-home");
        final Path destHome = tempDir.resolve("dest-home");
        Files.createDirectories(sourceHome.resolve("config/turboism.demo"));
        Files.createDirectories(destHome);

        final RuntimeConfigRepository sourceRepo = new RuntimeConfigRepository(sourceHome, ignored -> {});
        sourceRepo.update(root -> {
            root.put(RuntimeConfigKeys.LOCALE, "ja");
            root.put(RuntimeConfigKeys.LOG_LEVEL, "DEBUG");
            root.putArray(RuntimeConfigKeys.DISABLED_PLUGINS)
                    .add("turboism.demo")
                    .add("turboism.missing");
            return root;
        });
        Files.writeString(
                sourceHome.resolve("config/turboism.demo/settings.json"), "{\"grid\":true}", StandardCharsets.UTF_8);

        final Path bundle = tempDir.resolve("team-profile.zip");
        new ProfileBundleService(sourceHome, sourceRepo)
                .exportToZip(
                        bundle,
                        new ProfileBundle.KeybindingDelta(
                                Map.of("turboism.demo\0toggle", "BOUND:Ctrl+Shift+T"), Map.of(), Map.of(), List.of()));

        final StubPluginManagement plugins = new StubPluginManagement(List.of(
                plugin("turboism.core", "Core", "system", true, true),
                plugin("turboism.demo", "ArtMesh Mirror", "modeling", false, true)));
        final AtomicInteger marketOpens = new AtomicInteger();

        final AtomicReference<JDialog> settingsDialogRef = new AtomicReference<>();
        final AtomicReference<JDialog> previewDialogRef = new AtomicReference<>();
        final ShellWindowHost host = new ShellWindowHost();
        try {
            final SettingsWindows windows = new SettingsWindows(
                    host,
                    i18n,
                    stubSettingsService(),
                    SettingsContributionSource.empty(),
                    plugins,
                    KeybindingService.unavailable(),
                    () -> {},
                    Optional.of(destHome),
                    marketOpens::incrementAndGet);

            SwingUtilities.invokeAndWait(() -> {
                final JDialog settingsDialog = windows.createSettingsDialog();
                settingsDialogRef.set(settingsDialog);
                final JTabbedPane tabs = findFirst(settingsDialog, JTabbedPane.class);
                assertNotNull(tabs);
                tabs.setSelectedIndex(tabs.getTabCount() - 1);
                assertNotNull(findButton(settingsDialog, i18n.text(SettingsWindows.EXPORT_PROFILE_LABEL_KEY)));
                assertNotNull(findButton(settingsDialog, i18n.text(SettingsWindows.IMPORT_PROFILE_LABEL_KEY)));

                settingsDialog.setVisible(true);
                captureScreenshot(settingsDialog, Path.of("/tmp/settings-maintenance-profile.png"));
                settingsDialog.setVisible(false);
            });

            final ProfileBundle.ImportPreview preview =
                    windows.profileTransferController().previewImport(bundle);
            assertTrue(preview.restartRequired());
            assertEquals(List.of("turboism.missing"), preview.missingPlugins());

            SwingUtilities.invokeAndWait(() -> {
                final boolean[] accepted = {false};
                final JDialog previewDialog =
                        windows.profileTransferController().createPreviewDialog(null, preview, accepted);
                previewDialogRef.set(previewDialog);
                final JLabel bannerLabel = findFirst(previewDialog, JLabel.class);
                assertNotNull(bannerLabel);
                assertTrue(bannerLabel.getText().contains("Restart required"));
                final JTextArea area = findFirst(previewDialog, JTextArea.class);
                assertNotNull(area);
                assertTrue(area.getText().contains("locale"));
                assertTrue(area.getText().contains("turboism.missing"));
                assertTrue(area.getText().contains("ArtMesh Mirror"));

                final JButton marketButton =
                        findButton(previewDialog, i18n.text(ProfileTransferController.PREVIEW_OPEN_MARKET_KEY));
                assertNotNull(marketButton, "Missing plugins must offer a direct Open Plugin Market button");
                marketButton.doClick();
                assertEquals(1, marketOpens.get());

                previewDialog.setModal(false);
                previewDialog.setVisible(true);
                captureScreenshot(previewDialog, Path.of("/tmp/profile-import-conflict-preview.png"));
                previewDialog.setVisible(false);
            });
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                if (previewDialogRef.get() != null) previewDialogRef.get().dispose();
                if (settingsDialogRef.get() != null) settingsDialogRef.get().dispose();
            });
            host.close();
        }
    }

    @Test
    void interactiveGuideGroupsPluginsByCategoryPersistsTogglesAndTriggersImport() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI verification requires a display");
        final PluginLocalization i18n = loadEnglishLocalization();
        final StubPluginManagement plugins = new StubPluginManagement(List.of(
                plugin("turboism.core", "Core", "system", true, true),
                plugin("turboism.artmesh-mirror", "ArtMesh Mirror", "modeling", false, true),
                plugin("turboism.command-palette", "Command Palette", "workflow", false, false),
                plugin("turboism.ui-theme", "UI Theme", "appearance", false, true)));
        final AtomicInteger importCalls = new AtomicInteger();
        final AtomicInteger dismissals = new AtomicInteger();

        final AtomicReference<GuideWindow> guideRef = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> guideRef.set(
                new GuideWindow(i18n, plugins, importCalls::incrementAndGet, dismissals::incrementAndGet)));
        final GuideWindow guide = guideRef.get();
        try {
            SwingUtilities.invokeAndWait(() -> {
                guide.show();
                guide.showPage(1);
            });
            final TurboismCardPageView pluginsPage = guide.pageViews().get(1);

            SwingUtilities.invokeAndWait(() -> {
                final List<JLabel> labels = findAll(pluginsPage, JLabel.class);
                assertTrue(labels.stream().anyMatch(l -> l.getText().equals(i18n.text("plugin.category.modeling"))));
                assertTrue(labels.stream().anyMatch(l -> l.getText().equals(i18n.text("plugin.category.workflow"))));
                assertTrue(labels.stream().anyMatch(l -> l.getText().equals(i18n.text("plugin.category.appearance"))));

                final List<JCheckBox> boxes = findAll(pluginsPage, JCheckBox.class);
                assertEquals(3, boxes.size(), "core plugin must be excluded from starter checklist");

                final JCheckBox paletteBox = boxes.stream()
                        .filter(b -> "turboism.command-palette".equals(b.getActionCommand()))
                        .findFirst()
                        .orElseThrow();
                assertFalse(paletteBox.isSelected());
                paletteBox.doClick();
                assertTrue(paletteBox.isSelected());
                assertEquals(Boolean.TRUE, plugins.enabledStates.get("turboism.command-palette"));

                final JButton importBtn = findButton(pluginsPage, i18n.text(GuideWindow.IMPORT_PROFILE_BUTTON_KEY));
                assertNotNull(importBtn);
                importBtn.doClick();
                assertEquals(1, importCalls.get());

                captureScreenshot(pluginsPage, Path.of("/tmp/guide-interactive-plugins.png"));
                guide.close();
            });
            assertEquals(1, dismissals.get());
        } finally {
            SwingUtilities.invokeAndWait(guide::dispose);
        }
    }

    private static PluginLocalization loadEnglishLocalization() throws Exception {
        final Properties props = new Properties();
        try (InputStream stream = ProfileTransferAndGuideUiTest.class.getResourceAsStream(
                "/META-INF/turboism/i18n/messages_en.properties")) {
            assertNotNull(stream);
            props.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
        }
        final Map<String, String> entries = new LinkedHashMap<>();
        for (String name : props.stringPropertyNames()) {
            entries.put(name, props.getProperty(name));
        }
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return Locale.ENGLISH;
            }

            @Override
            public String text(final String key) {
                return entries.getOrDefault(key, key);
            }

            @Override
            public String format(final String key, final Object... arguments) {
                return java.text.MessageFormat.format(text(key), arguments);
            }

            @Override
            public boolean contains(final String key) {
                return entries.containsKey(key);
            }
        };
    }

    private static RuntimeSettingsService stubSettingsService() {
        return new RuntimeSettingsService() {
            private RuntimeSettings current = new RuntimeSettings(
                    false,
                    "INFO",
                    RuntimeSettings.DEFAULT_MAX_LOG_STORAGE_MIB,
                    false,
                    false,
                    false,
                    false,
                    RuntimeSettings.DEFAULT_LOCALE,
                    false);

            @Override
            public RuntimeSettings read() {
                return current;
            }

            @Override
            public RuntimeSettings save(final RuntimeSettings settings) {
                current = settings;
                return current;
            }

            @Override
            public DockCleanupResult cleanEmptyDocks() {
                return new DockCleanupResult("Cleaned");
            }
        };
    }

    private static CorePluginManagement.PluginInfo plugin(
            final String id, final String name, final String category, final boolean core, final boolean enabled) {
        return new CorePluginManagement.PluginInfo(
                id,
                name,
                "1.0.0",
                "Description for " + name,
                enabled ? "ACTIVE" : "DISABLED",
                enabled ? "ACTIVE" : "DISABLED",
                core,
                Optional.empty(),
                category,
                List.of());
    }

    private static void validateRecursively(final Component component) {
        component.doLayout();
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                validateRecursively(child);
            }
        }
    }

    private static void captureScreenshot(final Component component, final Path output) {
        try {
            final int w = Math.max(component.getWidth(), 560);
            final int h = Math.max(component.getHeight(), 420);
            component.setSize(w, h);
            validateRecursively(component);
            final BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            final Graphics2D g = image.createGraphics();
            try {
                component.paint(g);
            } finally {
                g.dispose();
            }
            ImageIO.write(image, "png", output.toFile());
        } catch (Exception ignored) {
            // Screenshot capture is best-effort for PR verification.
        }
    }

    private static <T extends Component> T findFirst(final Container root, final Class<T> type) {
        final List<T> found = findAll(root, type);
        return found.isEmpty() ? null : found.get(0);
    }

    private static <T extends Component> List<T> findAll(final Container root, final Class<T> type) {
        final List<T> result = new ArrayList<>();
        collect(root, type, result);
        return result;
    }

    private static <T extends Component> void collect(
            final Container container, final Class<T> type, final List<T> result) {
        for (Component child : container.getComponents()) {
            if (type.isInstance(child)) {
                result.add(type.cast(child));
            }
            if (child instanceof Container nested) {
                collect(nested, type, result);
            }
        }
    }

    private static JButton findButton(final Container root, final String label) {
        return findAll(root, JButton.class).stream()
                .filter(b -> label.equals(b.getText()))
                .findFirst()
                .orElse(null);
    }

    private static final class StubPluginManagement implements CorePluginManagement {
        private final List<PluginInfo> plugins;
        private final Map<String, Boolean> enabledStates = new LinkedHashMap<>();

        private StubPluginManagement(final List<PluginInfo> plugins) {
            this.plugins = List.copyOf(plugins);
            for (PluginInfo p : plugins) {
                enabledStates.put(p.id(), !"DISABLED".equalsIgnoreCase(p.desiredState()));
            }
        }

        @Override
        public List<PluginInfo> plugins() {
            return plugins;
        }

        @Override
        public OperationResult install() {
            return OperationResult.rejected("unsupported");
        }

        @Override
        public OperationResult uninstall(final String pluginId) {
            return OperationResult.rejected("unsupported");
        }

        @Override
        public OperationResult setEnabled(final String pluginId, final boolean enabled) {
            enabledStates.put(pluginId, enabled);
            return OperationResult.accepted("UPDATED", "Updated");
        }
    }
}
