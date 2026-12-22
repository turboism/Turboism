package dev.turboism.plugin.uitheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.uitheme.service.ThemeSelectionConfig;
import dev.turboism.plugin.uitheme.ui.ThemeManagerDialog.ThemeItem;
import dev.turboism.plugin.uitheme.ui.ThemeManagerDialog.ThemeKind;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.UiHostColorMode;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class ThemeManagerDialogTest {

    private static final PluginLocalization ENGLISH = loadEnglishLocalization();

    @Test
    void createReturnsEmptyWhenDialogFactoryReturnsNull() {
        final Optional<ThemeManagerDialog> created = ThemeManagerDialog.create(
                (owner, title, modal) -> null, null, ENGLISH, UiHostColorMode.DARK, noopActions());

        assertTrue(created.isEmpty());
    }

    @Test
    void dialogDisplaysThemesUpdatesDetailsGuardsDeleteAndDismissesStatusBanner() throws Exception {
        if (GraphicsEnvironment.isHeadless()) {
            // In headless JVMs TurboismWindowFactory.dialog returns null; verify fail-closed contract.
            assertTrue(ThemeManagerDialog.create(null, ENGLISH, UiHostColorMode.DARK, noopActions())
                    .isEmpty());
            return;
        }
        final AtomicReference<ThemeManagerDialog> holder = new AtomicReference<>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                final ThemeManagerDialog dialog = ThemeManagerDialog.create(
                                null, ENGLISH, UiHostColorMode.DARK, noopActions())
                        .orElseThrow();
                holder.set(dialog);

                final List<ThemeItem> items = List.of(
                        new ThemeItem(
                                ThemeSelectionConfig.NATIVE_ID,
                                "Native (Default)",
                                ThemeKind.NATIVE,
                                "-",
                                "Any",
                                "Native colors",
                                "-",
                                ""),
                        new ThemeItem(
                                "turboism.nord",
                                "Nord",
                                ThemeKind.BUILTIN,
                                "1.1.0",
                                "Dark mode",
                                "Arctic palette",
                                "Turboism Team",
                                ""),
                        new ThemeItem(
                                "user.midnight-studio",
                                "<html><b>Midnight</b></html>",
                                ThemeKind.CUSTOM,
                                "1.2.0",
                                "Dark mode",
                                "High-contrast charcoal workspace palette",
                                "Studio User",
                                "https://example.com"));
                dialog.updateItems(items, ThemeSelectionConfig.NATIVE_ID);

                // Native selected: export & delete disabled, edit & apply enabled
                assertEquals("Native (Default)", dialog.detailNameText());
                assertEquals("Preset", dialog.detailBadgeText());
                assertFalse(dialog.isDeleteButtonEnabled());
                assertFalse(dialog.isExportButtonEnabled());
                assertTrue(dialog.isEditButtonEnabled());
                assertTrue(dialog.isApplyButtonEnabled());
                assertFalse(dialog.isStatusBannerVisible());

                // Built-in selected: export enabled, delete disabled
                dialog.selectTheme("turboism.nord");
                assertEquals("Nord", dialog.detailNameText());
                assertEquals("turboism.nord", dialog.detailIdText());
                assertEquals("Built-in", dialog.detailBadgeText());
                assertFalse(dialog.isDeleteButtonEnabled());
                assertTrue(dialog.isExportButtonEnabled());

                // Custom user theme selected: export & delete enabled
                dialog.selectTheme("user.midnight-studio");
                assertEquals("<html><b>Midnight</b></html>", dialog.detailNameText());
                assertEquals("Custom", dialog.detailBadgeText());
                assertTrue(dialog.isDeleteButtonEnabled());
                assertTrue(dialog.isExportButtonEnabled());

                // Inline status banner displays and dismisses
                dialog.showStatus("WARNING", "Theme export canceled");
                assertTrue(dialog.isStatusBannerVisible());
                assertEquals("Theme export canceled", dialog.statusBannerMessage());
                dialog.dismissBannerButton().doClick();
                assertFalse(dialog.isStatusBannerVisible());

                // Every JLabel and JButton disables HTML rendering
                assertHtmlDisabledRecursively(dialog.swingDialog().getContentPane());
                final Component renderer = dialog.themeList()
                        .getCellRenderer()
                        .getListCellRendererComponent(dialog.themeList(), items.get(2), 2, true, false);
                assertHtmlDisabledRecursively(renderer);
            });
        } finally {
            final ThemeManagerDialog dialog = holder.get();
            if (dialog != null) {
                SwingUtilities.invokeAndWait(dialog::dispose);
            }
        }
    }

    private static void assertHtmlDisabledRecursively(final Component component) {
        if (component instanceof JLabel label) {
            assertEquals(Boolean.TRUE, label.getClientProperty("html.disable"), "JLabel must disable HTML");
        } else if (component instanceof JButton button
                && button.getText() != null
                && !button.getText().isEmpty()) {
            assertEquals(Boolean.TRUE, button.getClientProperty("html.disable"), "JButton must disable HTML");
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                assertHtmlDisabledRecursively(child);
            }
        }
    }

    private static ThemeManagerDialog.Actions noopActions() {
        return new ThemeManagerDialog.Actions() {
            @Override
            public void onApply(final String themeId) {}

            @Override
            public void onNewTheme() {}

            @Override
            public void onEditTheme(final String themeId) {}

            @Override
            public void onImportPackage() {}

            @Override
            public void onExportTheme(final String themeId) {}

            @Override
            public void onDeleteTheme(final String themeId) {}

            @Override
            public void onOpenDirectory() {}

            @Override
            public void onReload() {}

            @Override
            public void onClose() {}
        };
    }

    private static PluginLocalization loadEnglishLocalization() {
        final Properties properties = new Properties();
        try (Reader reader = new InputStreamReader(
                Objects.requireNonNull(ThemeManagerDialogTest.class.getResourceAsStream(
                        "/META-INF/turboism/i18n/messages_en.properties")),
                StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException failure) {
            throw new IllegalStateException(failure);
        }
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return Locale.ENGLISH;
            }

            @Override
            public String text(final String key) {
                return properties.getProperty(key, key);
            }

            @Override
            public String format(final String key, final Object... arguments) {
                return MessageFormat.format(text(key), arguments);
            }

            @Override
            public boolean contains(final String key) {
                return properties.containsKey(key);
            }
        };
    }
}
