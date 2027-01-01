package dev.turboism.plugin.acp.ui;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.acp.support.AcpMarkdownExporter;
import dev.turboism.plugin.acp.support.AcpSessionSummary;
import dev.turboism.plugin.acp.ui.session.AcpSessionActions;
import dev.turboism.plugin.acp.ui.session.AcpSessionItem;
import dev.turboism.plugin.acp.ui.theme.AcpMotion;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.awt.Component;
import java.awt.Container;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class AcpSessionConfirmationAndSearchResetTest {

    private static final List<String> I18N_BUNDLES = List.of(
            "META-INF/turboism/i18n/messages.properties",
            "META-INF/turboism/i18n/messages_en.properties",
            "META-INF/turboism/i18n/messages_ja.properties",
            "META-INF/turboism/i18n/messages_ko.properties",
            "META-INF/turboism/i18n/messages_zh_Hans.properties",
            "META-INF/turboism/i18n/messages_zh_Hant.properties");

    private static final List<String> NEW_I18N_KEYS = List.of(
            "session.delete.confirm.title",
            "session.delete.confirm.message",
            "session.delete.confirm.pinned-warning",
            "session.delete.confirm.action",
            "session.delete.confirm.cancel",
            "session.export-markdown.overwrite.title",
            "session.export-markdown.overwrite.message",
            "session.export-markdown.overwrite.confirm",
            "session.export-markdown.overwrite.cancel",
            "session.export-markdown.cancelled",
            "session.search.clear");

    @Test
    void deleteSessionDialogDefaultsToCancelAndDistinguishesPinnedSessions() throws Exception {
        final PluginLocalization i18n = keyEchoLocalization();
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(i18n, "codex", "", "");
            try {
                final AcpSessionItem normal = new AcpSessionItem("s1", "Alpha Session", "now", "", "", false);
                final AtomicInteger normalConfirmCount = new AtomicInteger();
                final JDialog normalDialog = window.sessionPresenter.createDeleteSessionDialog(
                        window.agentFrameForTest(), normal, normalConfirmCount::incrementAndGet);
                try {
                    assertEquals("turboism-acp.delete-session-dialog", normalDialog.getName());
                    final JTextArea message = findNamed(
                            normalDialog.getContentPane(), "turboism-acp.delete-session.message", JTextArea.class);
                    final JTextArea pinnedWarning = findNamed(
                            normalDialog.getContentPane(),
                            "turboism-acp.delete-session.pinned-warning",
                            JTextArea.class);
                    final JButton cancel = findNamed(
                            normalDialog.getContentPane(), "turboism-acp.delete-session.cancel", JButton.class);
                    final JButton confirm = findNamed(
                            normalDialog.getContentPane(), "turboism-acp.delete-session.confirm", JButton.class);
                    assertNotNull(message);
                    assertTrue(message.getText().contains("Alpha Session"));
                    assertNull(pinnedWarning, "unpinned session must not show pinned warning");
                    assertNotNull(cancel);
                    assertNotNull(confirm);
                    assertSame(cancel, normalDialog.getRootPane().getDefaultButton());
                    assertNotNull(cancel.getAccessibleContext().getAccessibleName());
                    assertNotNull(confirm.getAccessibleContext().getAccessibleName());
                    assertNotNull(normalDialog
                            .getRootPane()
                            .getActionForKeyStroke(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0)));

                    cancel.doClick();
                    assertEquals(0, normalConfirmCount.get());
                } finally {
                    normalDialog.dispose();
                }

                final AcpSessionItem pinned = new AcpSessionItem("s2", "Pinned Rig Debug", "now", "", "", true);
                final AtomicInteger pinnedConfirmCount = new AtomicInteger();
                final JDialog pinnedDialog = window.sessionPresenter.createDeleteSessionDialog(
                        window.agentFrameForTest(), pinned, pinnedConfirmCount::incrementAndGet);
                try {
                    final JTextArea message = findNamed(
                            pinnedDialog.getContentPane(), "turboism-acp.delete-session.message", JTextArea.class);
                    final JTextArea pinnedWarning = findNamed(
                            pinnedDialog.getContentPane(),
                            "turboism-acp.delete-session.pinned-warning",
                            JTextArea.class);
                    final JButton cancel = findNamed(
                            pinnedDialog.getContentPane(), "turboism-acp.delete-session.cancel", JButton.class);
                    final JButton confirm = findNamed(
                            pinnedDialog.getContentPane(), "turboism-acp.delete-session.confirm", JButton.class);
                    assertNotNull(message);
                    assertTrue(message.getText().contains("Pinned Rig Debug"));
                    assertNotNull(pinnedWarning, "pinned session must show pinned warning");
                    assertEquals("session.delete.confirm.pinned-warning", pinnedWarning.getText());
                    assertSame(cancel, pinnedDialog.getRootPane().getDefaultButton());

                    confirm.doClick();
                    assertEquals(1, pinnedConfirmCount.get());
                } finally {
                    pinnedDialog.dispose();
                }
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void contextMenuDeleteIsInterceptedByConfirmation() throws Exception {
        final PluginLocalization i18n = keyEchoLocalization();
        AcpMotion.setReduceMotionOverride(true);
        try {
            SwingUtilities.invokeAndWait(() -> {
                final AcpChatWindow window = new AcpChatWindow(i18n, "codex", "", "");
                try {
                    final List<String> deleted = new ArrayList<>();
                    final List<AcpSessionItem> prompted = new ArrayList<>();
                    final AtomicBoolean approve = new AtomicBoolean(false);
                    window.bindSessionDeletion(deleted::add);
                    window.sessionPresenter.setDeleteSessionConfirmerForTest(item -> {
                        prompted.add(item);
                        return approve.get();
                    });
                    window.showHistory(List.of(), "codex");
                    window.showSessions(
                            List.of(new AcpSessionSummary("s1", "Important", "2026-08-25T10:00:00Z", "", true)),
                            "s1",
                            true);

                    final AcpSessionItem item = new AcpSessionItem("s1", "Important", "now", "", "", true);
                    final JPopupMenu menu = window.buildSessionContextMenu(item);
                    final JMenuItem deleteItem = findNamed(menu, "turboism-acp.session-delete-item", JMenuItem.class);
                    assertNotNull(deleteItem);

                    deleteItem.doClick();
                    assertEquals(1, prompted.size());
                    assertTrue(prompted.get(0).pinned());
                    assertTrue(deleted.isEmpty(), "canceled delete must not invoke onDeleteSession");

                    approve.set(true);
                    deleteItem.doClick();
                    assertEquals(2, prompted.size());
                    assertEquals(List.of("s1"), deleted);
                } finally {
                    window.dispose();
                }
            });
        } finally {
            AcpMotion.setReduceMotionOverride(null);
        }
    }

    @Test
    void exportOverwriteDialogDefaultsToCancelAndConfirmsOnAction() throws Exception {
        final PluginLocalization i18n = keyEchoLocalization();
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(i18n, "codex", "", "");
            try {
                final AtomicInteger confirmed = new AtomicInteger();
                final JDialog dialog = window.sessionPresenter.createExportOverwriteDialog(
                        window.agentFrameForTest(), "session-notes.md", confirmed::incrementAndGet);
                try {
                    assertEquals("turboism-acp.export-overwrite-dialog", dialog.getName());
                    final JTextArea message = findNamed(
                            dialog.getContentPane(), "turboism-acp.export-overwrite.message", JTextArea.class);
                    final JButton cancel =
                            findNamed(dialog.getContentPane(), "turboism-acp.export-overwrite.cancel", JButton.class);
                    final JButton overwrite =
                            findNamed(dialog.getContentPane(), "turboism-acp.export-overwrite.confirm", JButton.class);
                    assertNotNull(message);
                    assertTrue(message.getText().contains("session-notes.md"));
                    assertNotNull(cancel);
                    assertNotNull(overwrite);
                    assertSame(cancel, dialog.getRootPane().getDefaultButton());
                    assertNotNull(cancel.getAccessibleContext().getAccessibleName());
                    assertNotNull(overwrite.getAccessibleContext().getAccessibleName());

                    cancel.doClick();
                    assertEquals(0, confirmed.get());

                    overwrite.doClick();
                    assertEquals(1, confirmed.get());
                } finally {
                    dialog.dispose();
                }
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void writeMarkdownToPathHandlesNewFileCancelAndConfirmOverwrite(@TempDir final Path tempDir) throws Exception {
        final PluginLocalization i18n = keyEchoLocalization();

        // 1. Non-existent file writes directly without prompting for overwrite.
        final Path freshTarget = AcpMarkdownExporter.ensureMarkdownExtension(tempDir.resolve("fresh-notes"));
        final AtomicInteger freshPromptCount = new AtomicInteger();
        final AtomicReference<String> freshStatus = new AtomicReference<>();
        final CountDownLatch freshDone = new CountDownLatch(1);
        SwingUtilities.invokeAndWait(() -> AcpSessionActions.writeMarkdownToPath(
                freshTarget,
                "# Fresh Export\n",
                () -> true,
                i18n,
                ignored -> {
                    freshPromptCount.incrementAndGet();
                    return true;
                },
                status -> {
                    freshStatus.set(status);
                    freshDone.countDown();
                }));
        assertTrue(freshDone.await(10, TimeUnit.SECONDS));
        assertEquals(0, freshPromptCount.get(), "non-existent file must not prompt overwrite");
        assertEquals("# Fresh Export\n", Files.readString(freshTarget, StandardCharsets.UTF_8));
        assertTrue(freshStatus.get().startsWith("session.export-markdown.success:"));

        // 2. Existing file + cancel preserves content and modification time.
        final Path existingTarget = AcpMarkdownExporter.ensureMarkdownExtension(tempDir.resolve("existing-notes"));
        Files.writeString(existingTarget, "original content", StandardCharsets.UTF_8);
        final FileTime originalMtime = Files.getLastModifiedTime(existingTarget);
        final AtomicInteger cancelPromptCount = new AtomicInteger();
        final AtomicBoolean promptOnEdt = new AtomicBoolean(false);
        final AtomicReference<String> cancelStatus = new AtomicReference<>();
        final CountDownLatch cancelDone = new CountDownLatch(1);
        SwingUtilities.invokeAndWait(() -> AcpSessionActions.writeMarkdownToPath(
                existingTarget,
                "new content that must not be written",
                () -> true,
                i18n,
                path -> {
                    promptOnEdt.set(SwingUtilities.isEventDispatchThread());
                    cancelPromptCount.incrementAndGet();
                    return false;
                },
                status -> {
                    cancelStatus.set(status);
                    cancelDone.countDown();
                }));
        assertTrue(cancelDone.await(10, TimeUnit.SECONDS));
        assertEquals(1, cancelPromptCount.get());
        assertTrue(promptOnEdt.get(), "overwrite confirmation must run on EDT");
        assertEquals("original content", Files.readString(existingTarget, StandardCharsets.UTF_8));
        assertEquals(originalMtime, Files.getLastModifiedTime(existingTarget));
        assertEquals("session.export-markdown.cancelled", cancelStatus.get());

        // 3. Existing file + confirm overwrites content.
        final AtomicInteger confirmPromptCount = new AtomicInteger();
        final AtomicReference<String> confirmStatus = new AtomicReference<>();
        final CountDownLatch confirmDone = new CountDownLatch(1);
        SwingUtilities.invokeAndWait(() -> AcpSessionActions.writeMarkdownToPath(
                existingTarget,
                "# Overwritten Content\n",
                () -> true,
                i18n,
                path -> {
                    confirmPromptCount.incrementAndGet();
                    return true;
                },
                status -> {
                    confirmStatus.set(status);
                    confirmDone.countDown();
                }));
        assertTrue(confirmDone.await(10, TimeUnit.SECONDS));
        assertEquals(1, confirmPromptCount.get());
        assertEquals("# Overwritten Content\n", Files.readString(existingTarget, StandardCharsets.UTF_8));
        assertTrue(confirmStatus.get().startsWith("session.export-markdown.success:"));
    }

    @Test
    void searchEmptyStateClearButtonResetsQueryAndRestoresSessions() throws Exception {
        final PluginLocalization i18n = keyEchoLocalization();
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(i18n, "codex", "", "");
            try {
                final AtomicInteger selections = new AtomicInteger();
                window.bind(
                        () -> {},
                        ignored -> {},
                        () -> {},
                        (k, v) -> {},
                        () -> {},
                        ignored -> selections.incrementAndGet(),
                        () -> {},
                        () -> {},
                        ignored -> {},
                        () -> {},
                        () -> {},
                        () -> {});
                window.showSessions(
                        List.of(
                                new AcpSessionSummary("s1", "Alpha Rig", "2026-08-25T10:00:00Z", "cat.cmo3", true),
                                new AcpSessionSummary("s2", "Beta Physics", "2026-08-25T09:00:00Z", "fox.cmo3", false)),
                        "s1",
                        true);

                final JTextField search = findNamed(
                        window.agentFrameForTest().getContentPane(), "turboism-acp.session-search", JTextField.class);
                final JList<?> list =
                        findNamed(window.agentFrameForTest().getContentPane(), "turboism-acp.sessions", JList.class);
                final JPanel emptyPanel = findNamed(
                        window.agentFrameForTest().getContentPane(),
                        "turboism-acp.session-search-empty-panel",
                        JPanel.class);
                final JButton clearButton = findNamed(
                        window.agentFrameForTest().getContentPane(),
                        "turboism-acp.session-search-clear",
                        JButton.class);
                assertNotNull(search);
                assertNotNull(list);
                assertNotNull(emptyPanel);
                assertNotNull(clearButton);
                assertEquals("session.search.clear", clearButton.getText());
                assertEquals(
                        "session.search.clear",
                        clearButton.getAccessibleContext().getAccessibleName());

                search.setText("definitely-no-match");
                assertEquals(0, list.getModel().getSize());
                assertTrue(emptyPanel.isVisible(), "empty state panel must be visible when search has no matches");

                clearButton.doClick();
                assertEquals("", search.getText());
                assertEquals(2, list.getModel().getSize());
                assertEquals(0, list.getSelectedIndex());
                assertFalse(emptyPanel.isVisible(), "empty state panel must hide once search is cleared");
                assertEquals(0, selections.get(), "clearing search must not fire onSelectSession");
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void allSixI18nCatalogsDefineConfirmationAndSearchResetKeys() throws IOException {
        for (String bundle : I18N_BUNDLES) {
            final Properties props = new Properties();
            try (InputStream in = getClass().getClassLoader().getResourceAsStream(bundle)) {
                assertNotNull(in, "missing i18n bundle: " + bundle);
                props.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            }
            for (String key : NEW_I18N_KEYS) {
                final String value = props.getProperty(key);
                assertNotNull(value, bundle + " missing key: " + key);
                assertFalse(value.isBlank(), bundle + " has blank value for key: " + key);
            }
        }
    }

    private static <T extends Component> T findNamed(final Container root, final String name, final Class<T> type) {
        if (name.equals(root.getName()) && type.isInstance(root)) return type.cast(root);
        for (Component child : root.getComponents()) {
            if (name.equals(child.getName()) && type.isInstance(child)) return type.cast(child);
            if (child instanceof Container container) {
                final T found = findNamed(container, name, type);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static PluginLocalization keyEchoLocalization() {
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return Locale.ENGLISH;
            }

            @Override
            public boolean contains(final String key) {
                return true;
            }

            @Override
            public String text(final String key) {
                return key;
            }

            @Override
            public String format(final String key, final Object... args) {
                if (args == null || args.length == 0) return key;
                final StringBuilder sb = new StringBuilder(key);
                for (Object arg : args) sb.append(':').append(arg);
                return sb.toString();
            }
        };
    }
}
