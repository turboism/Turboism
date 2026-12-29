package dev.turboism.plugin.uitheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.uitheme.service.ThemeManagerView;
import dev.turboism.plugin.uitheme.service.ThemeManagerView.ThemeItem;
import dev.turboism.plugin.uitheme.service.ThemeManagerView.ThemeKind;
import dev.turboism.plugin.uitheme.service.ThemeSelectionConfig;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.UiHostColorMode;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class ThemeManagerDialogTest {

    private static final PluginLocalization ENGLISH = loadLocalization("messages_en.properties", Locale.ENGLISH);
    private static final PluginLocalization ZH_HANS =
            loadLocalization("messages_zh_Hans.properties", Locale.SIMPLIFIED_CHINESE);

    @Test
    void createReturnsEmptyWhenDialogFactoryReturnsNull() {
        final Optional<ThemeManagerDialog> created = ThemeManagerDialog.create(
                (owner, title, modal) -> null, null, ENGLISH, UiHostColorMode.DARK, noopActions());

        assertTrue(created.isEmpty());
    }

    @Test
    void dialogDisplaysThemesActiveBadgesUpdatesDetailsGuardsDeleteAndDismissesStatusBanner() throws Exception {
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
                                "",
                                false),
                        new ThemeItem(
                                "turboism.nord",
                                "Nord",
                                ThemeKind.BUILTIN,
                                "1.1.0",
                                "Dark mode",
                                "Arctic palette",
                                "Turboism Team",
                                "",
                                true),
                        new ThemeItem(
                                "user.midnight-studio",
                                "<html><b>Midnight</b></html>",
                                ThemeKind.CUSTOM,
                                "1.2.0",
                                "Dark mode",
                                "High-contrast charcoal workspace palette",
                                "Studio User",
                                "https://example.com",
                                false));
                dialog.updateItems(items, ThemeSelectionConfig.NATIVE_ID);

                // Native selected while Nord is active: detail active badge hidden, list active badge on Nord row
                assertEquals("Native (Default)", dialog.detailNameText());
                assertEquals("Preset", dialog.detailBadgeText());
                assertFalse(dialog.isDetailActiveBadgeVisible());
                assertFalse(dialog.isDeleteButtonEnabled());
                assertFalse(dialog.isExportButtonEnabled());
                assertTrue(dialog.isEditButtonEnabled());
                assertTrue(dialog.isApplyButtonEnabled());
                assertFalse(dialog.isStatusBannerVisible());

                assertFalse(hasVisibleLabelWithText(renderRow(dialog, items.get(0), 0, true), "Active"));
                assertTrue(hasVisibleLabelWithText(renderRow(dialog, items.get(1), 1, false), "Active"));
                assertFalse(hasVisibleLabelWithText(renderRow(dialog, items.get(2), 2, false), "Active"));

                // Active built-in selected: detail active badge visible
                dialog.selectTheme("turboism.nord");
                assertEquals("Nord", dialog.detailNameText());
                assertEquals("turboism.nord", dialog.detailIdText());
                assertEquals("Built-in", dialog.detailBadgeText());
                assertTrue(dialog.isDetailActiveBadgeVisible());
                assertEquals("Active", dialog.detailActiveBadgeText());
                assertFalse(dialog.isDeleteButtonEnabled());
                assertTrue(dialog.isExportButtonEnabled());

                // Custom non-active theme selected: export & delete enabled, detail active badge hidden
                dialog.selectTheme("user.midnight-studio");
                assertEquals("<html><b>Midnight</b></html>", dialog.detailNameText());
                assertEquals("Custom", dialog.detailBadgeText());
                assertFalse(dialog.isDetailActiveBadgeVisible());
                assertTrue(dialog.isDeleteButtonEnabled());
                assertTrue(dialog.isExportButtonEnabled());

                // Inline status banner displays and dismisses
                dialog.showStatus("WARNING", "Theme export canceled");
                assertTrue(dialog.isStatusBannerVisible());
                assertEquals("Theme export canceled", dialog.statusBannerMessage());
                dialog.dismissBannerButton().doClick();
                assertFalse(dialog.isStatusBannerVisible());

                // Every JLabel, JButton, and JTextArea disables HTML rendering
                assertHtmlDisabledRecursively(dialog.swingDialog().getContentPane());
                assertHtmlDisabledRecursively(renderRow(dialog, items.get(2), 2, true));
            });
        } finally {
            final ThemeManagerDialog dialog = holder.get();
            if (dialog != null) {
                SwingUtilities.invokeAndWait(dialog::dispose);
            }
        }
    }

    @Test
    void httpUrlOpensBrowserOrFallsBackToClipboardWhileNonHttpUrlStaysPlainText() throws Exception {
        if (GraphicsEnvironment.isHeadless()) {
            return;
        }
        final List<URI> openedUris = new ArrayList<>();
        final AtomicBoolean openerSucceeds = new AtomicBoolean(true);
        final List<String> copiedTexts = new ArrayList<>();
        final AtomicReference<ThemeManagerDialog> holder = new AtomicReference<>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                final ThemeManagerDialog dialog = ThemeManagerDialog.create(
                                TurboismWindowFactory::dialog,
                                null,
                                ENGLISH,
                                UiHostColorMode.DARK,
                                noopActions(),
                                uri -> {
                                    openedUris.add(uri);
                                    return openerSucceeds.get();
                                },
                                text -> {
                                    copiedTexts.add(text);
                                    return true;
                                })
                        .orElseThrow();
                holder.set(dialog);

                final List<ThemeItem> items = List.of(
                        new ThemeItem(
                                "user.http",
                                "Http Theme",
                                ThemeKind.CUSTOM,
                                "1.0.0",
                                "Dark mode",
                                "With link",
                                "Author",
                                "https://example.com/themes/midnight",
                                true),
                        new ThemeItem(
                                "user.nonhttp",
                                "Non-Http Theme",
                                ThemeKind.CUSTOM,
                                "1.0.0",
                                "Dark mode",
                                "Unsafe scheme",
                                "Author",
                                "javascript:alert(1)",
                                false));
                dialog.updateItems(items, "user.http");

                // Valid HTTPS URL: hand cursor, tooltip, click invokes opener
                assertEquals(
                        Cursor.HAND_CURSOR, dialog.urlValueLabel().getCursor().getType());
                assertTrue(dialog.urlValueLabel().getToolTipText().contains("https://example.com/themes/midnight"));
                dispatchLeftClick(dialog.urlValueLabel());
                assertEquals(List.of(URI.create("https://example.com/themes/midnight")), openedUris);
                assertTrue(copiedTexts.isEmpty());
                assertFalse(dialog.isStatusBannerVisible());

                // When opener fails, copies to clipboard and displays localized banner
                openerSucceeds.set(false);
                dispatchLeftClick(dialog.urlValueLabel());
                assertEquals(List.of("https://example.com/themes/midnight"), copiedTexts);
                assertTrue(dialog.isStatusBannerVisible());
                assertEquals(
                        ENGLISH.format("theme.url.copied", "https://example.com/themes/midnight"),
                        dialog.statusBannerMessage());

                // Non-HTTP URL stays plain non-interactive text
                dialog.dismissStatus();
                dialog.selectTheme("user.nonhttp");
                assertEquals(
                        Cursor.DEFAULT_CURSOR,
                        dialog.urlValueLabel().getCursor().getType());
                assertEquals(null, dialog.urlValueLabel().getToolTipText());
                final int beforeOpenCount = openedUris.size();
                final int beforeCopyCount = copiedTexts.size();
                dispatchLeftClick(dialog.urlValueLabel());
                assertEquals(beforeOpenCount, openedUris.size());
                assertEquals(beforeCopyCount, copiedTexts.size());
                assertFalse(dialog.isStatusBannerVisible());
            });
        } finally {
            final ThemeManagerDialog dialog = holder.get();
            if (dialog != null) {
                SwingUtilities.invokeAndWait(dialog::dispose);
            }
        }
    }

    @Test
    void longEnglishAndChineseStatusBannersWrapWithinMinimumDialogWidthWithDismissButtonVisible() throws Exception {
        if (GraphicsEnvironment.isHeadless()) {
            return;
        }
        assertBannerWrapsAtMinimumWidth(
                ENGLISH,
                "Invalid theme package: Archive contains too many files or unsupported directories. "
                        + "Please repackage the theme with at most five files and try importing again.");
        assertBannerWrapsAtMinimumWidth(
                ZH_HANS,
                "无效的主题包：压缩包包含过多文件或不支持的目录结构。请确保主题压缩包内只包含主题定义与配色文件，并控制单个文件大小不超过 512 KB 后重新导入。"
                        + "如果问题持续存在，请核对清单字段、配色键名以及压缩包根目录层级，确认没有多余嵌套目录、临时缓存或损坏的 JSON 文件后再试一次。");
    }

    @Test
    void busyStateDisablesConflictingControlsAndPreservesResultBannerOnCompletion() throws Exception {
        if (GraphicsEnvironment.isHeadless()) {
            return;
        }
        final AtomicReference<ThemeManagerDialog> holder = new AtomicReference<>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                final ThemeManagerDialog dialog = ThemeManagerDialog.create(
                                null, ENGLISH, UiHostColorMode.DARK, noopActions())
                        .orElseThrow();
                holder.set(dialog);

                final List<ThemeItem> items = List.of(new ThemeItem(
                        "user.custom",
                        "Custom Theme",
                        ThemeKind.CUSTOM,
                        "1.0.0",
                        "Dark mode",
                        "Desc",
                        "Author",
                        "",
                        false));
                dialog.updateItems(items, "user.custom");

                dialog.setBusy(true, "Reloading themes...");
                assertTrue(dialog.isBusy());
                assertFalse(dialog.themeList().isEnabled());
                assertFalse(dialog.reloadButton().isEnabled());
                assertFalse(dialog.newThemeButton().isEnabled());
                assertFalse(dialog.editThemeButton().isEnabled());
                assertFalse(dialog.importButton().isEnabled());
                assertFalse(dialog.exportButton().isEnabled());
                assertFalse(dialog.deleteButton().isEnabled());
                assertFalse(dialog.openDirButton().isEnabled());
                assertFalse(dialog.applyButton().isEnabled());
                assertEquals("Reloading themes...", dialog.busyMessage());
                assertFalse(dialog.isStatusBannerVisible());

                // Updating items while busy must not prematurely re-enable action buttons
                dialog.updateItems(items, "user.custom");
                assertFalse(dialog.applyButton().isEnabled());
                assertFalse(dialog.deleteButton().isEnabled());

                // Showing a result banner before clearing busy preserves the result banner
                dialog.showStatus("INFO", "Themes reloaded from disk.");
                dialog.setBusy(false, null);
                assertFalse(dialog.isBusy());
                assertEquals("", dialog.busyMessage());
                assertTrue(dialog.themeList().isEnabled());
                assertTrue(dialog.reloadButton().isEnabled());
                assertTrue(dialog.applyButton().isEnabled());
                assertTrue(dialog.deleteButton().isEnabled());
                assertTrue(dialog.isStatusBannerVisible());
                assertEquals("Themes reloaded from disk.", dialog.statusBannerMessage());
            });
        } finally {
            final ThemeManagerDialog dialog = holder.get();
            if (dialog != null) {
                SwingUtilities.invokeAndWait(dialog::dispose);
            }
        }
    }

    private static void assertBannerWrapsAtMinimumWidth(final PluginLocalization localization, final String message)
            throws Exception {
        final AtomicReference<ThemeManagerDialog> holder = new AtomicReference<>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                final ThemeManagerDialog dialog = ThemeManagerDialog.create(
                                null, localization, UiHostColorMode.DARK, noopActions())
                        .orElseThrow();
                holder.set(dialog);

                dialog.swingDialog().setSize(new Dimension(720, 460));
                dialog.swingDialog().validate();
                dialog.showStatus("WARNING", message);
                dialog.swingDialog().validate();
                dialog.swingDialog().doLayout();
                layoutRecursively(dialog.swingDialog().getContentPane());

                final JTextArea area = dialog.statusMessageArea();
                assertTrue(area.getLineWrap(), "Status banner text area must wrap lines");
                assertTrue(area.getWrapStyleWord(), "Status banner text area must wrap on word boundaries");
                assertEquals(Boolean.TRUE, area.getClientProperty("html.disable"));
                assertEquals(message, dialog.statusBannerMessage());
                assertTrue(area.getWidth() > 0 && area.getWidth() < 720, "Unexpected banner width: " + area.getWidth());
                assertTrue(
                        area.getPreferredSize().height
                                > area.getFontMetrics(area.getFont()).getHeight(),
                        "Expected multi-line wrapped height for long message, got " + area.getPreferredSize().height);
                assertTrue(dialog.dismissBannerButton().isVisible());
                assertTrue(dialog.dismissBannerButton().getWidth() > 0);
            });
        } finally {
            final ThemeManagerDialog dialog = holder.get();
            if (dialog != null) {
                SwingUtilities.invokeAndWait(dialog::dispose);
            }
        }
    }

    private static void layoutRecursively(final Component component) {
        component.doLayout();
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                layoutRecursively(child);
            }
        }
    }

    private static Component renderRow(
            final ThemeManagerDialog dialog, final ThemeItem item, final int index, final boolean selected) {
        return dialog.themeList()
                .getCellRenderer()
                .getListCellRendererComponent(dialog.themeList(), item, index, selected, false);
    }

    private static boolean hasVisibleLabelWithText(final Component component, final String text) {
        if (component instanceof JLabel label && label.isVisible() && text.equals(label.getText())) {
            return true;
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                if (hasVisibleLabelWithText(child, text)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void dispatchLeftClick(final Component target) {
        target.dispatchEvent(new MouseEvent(
                target, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0, 4, 4, 1, false, MouseEvent.BUTTON1));
    }

    private static void assertHtmlDisabledRecursively(final Component component) {
        if (component instanceof JLabel label) {
            assertEquals(Boolean.TRUE, label.getClientProperty("html.disable"), "JLabel must disable HTML");
        } else if (component instanceof JButton button
                && button.getText() != null
                && !button.getText().isEmpty()) {
            assertEquals(Boolean.TRUE, button.getClientProperty("html.disable"), "JButton must disable HTML");
        } else if (component instanceof JTextArea area) {
            assertEquals(Boolean.TRUE, area.getClientProperty("html.disable"), "JTextArea must disable HTML");
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                assertHtmlDisabledRecursively(child);
            }
        }
    }

    private static ThemeManagerView.Actions noopActions() {
        return new ThemeManagerView.Actions() {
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

    private static PluginLocalization loadLocalization(final String resourceName, final Locale locale) {
        final Properties properties = new Properties();
        try (Reader reader = new InputStreamReader(
                Objects.requireNonNull(
                        ThemeManagerDialogTest.class.getResourceAsStream("/META-INF/turboism/i18n/" + resourceName)),
                StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException failure) {
            throw new IllegalStateException(failure);
        }
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return locale;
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
