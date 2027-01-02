package dev.turboism.plugin.acp.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import dev.turboism.plugin.acp.protocol.AcpClient;
import dev.turboism.plugin.acp.protocol.AcpListener;
import dev.turboism.plugin.acp.protocol.AgentAvailability;
import dev.turboism.plugin.acp.protocol.AgentCatalog;
import dev.turboism.plugin.acp.session.AcpChatController;
import dev.turboism.plugin.acp.session.ConversationHistory;
import dev.turboism.plugin.acp.support.AcpAttachment;
import dev.turboism.plugin.acp.support.AcpConfigOption;
import dev.turboism.plugin.acp.support.AcpPlanTracker;
import dev.turboism.plugin.acp.support.AcpQuestion;
import dev.turboism.plugin.acp.support.AcpSessionSummary;
import dev.turboism.plugin.acp.support.AcpTargetSdk;
import dev.turboism.plugin.acp.ui.composer.AcpComposerPanel;
import dev.turboism.plugin.acp.ui.composer.AcpStatusDotLabel;
import dev.turboism.plugin.acp.ui.composer.AcpThemeControls;
import dev.turboism.plugin.acp.ui.composer.AcpTitleBar;
import dev.turboism.plugin.acp.ui.dialog.AcpQuestionDialog;
import dev.turboism.plugin.acp.ui.session.AcpSessionItem;
import dev.turboism.plugin.acp.ui.theme.AcpAgentIcons;
import dev.turboism.plugin.acp.ui.theme.AcpChatTheme;
import dev.turboism.plugin.acp.ui.theme.AcpIcons;
import dev.turboism.plugin.acp.ui.theme.AcpMotion;
import dev.turboism.plugin.acp.ui.theme.AcpWindowShadow;
import dev.turboism.plugin.acp.ui.theme.ProjectAccessSwitch;
import dev.turboism.plugin.acp.ui.transcript.AcpMessageRenderer;
import dev.turboism.plugin.acp.ui.transcript.AcpTranscriptEditorKit;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.test.ui.SwingUiTest;
import java.awt.Color;
import java.awt.GraphicsEnvironment;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.lang.reflect.Field;
import java.text.MessageFormat;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import javax.swing.JButton;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.text.StyleConstants;
import org.junit.jupiter.api.Test;

/** Run with xvfb-run when no desktop display is available. */
@SwingUiTest
final class AcpChatWindowRenderingTest {
    private static final int DRAG_SCREEN_OFFSET = 1000;

    @Test
    void resizingFromTopLeftKeepsOppositeCornerAtMinimumSize() {
        final var bounds = new java.awt.Rectangle(-1200, 60, 1040, 720);
        final var minimum = new java.awt.Dimension(900, 640);
        assertEquals(
                new java.awt.Rectangle(-1060, 140, 900, 640),
                AcpTitleBar.resized(bounds, minimum, java.awt.Cursor.NW_RESIZE_CURSOR, 320, 150));
    }

    @Test
    void workAreaExcludesWindowsTaskbarInsets() {
        final var screen = new java.awt.Rectangle(0, 0, 2560, 1440);
        assertEquals(
                new java.awt.Rectangle(0, 0, 2560, 1392),
                AcpWindowBounds.workArea(screen, new java.awt.Insets(0, 0, 48, 0)));
        assertEquals(
                new java.awt.Rectangle(60, 24, 1860, 1016),
                AcpWindowBounds.workArea(new java.awt.Rectangle(0, 0, 1920, 1080), new java.awt.Insets(24, 60, 40, 0)));
    }

    @Test
    void maximizeConfinesFrameToScreenWorkArea() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(localization(), "codex", "", "");
            try {
                final var frame = window.agentFrameForTest();
                final java.awt.Rectangle workArea = AcpWindowBounds.workArea(frame.getGraphicsConfiguration());
                AcpTitleBar.toggle(frame);
                assertEquals(workArea, frame.getMaximizedBounds());
                if (java.awt.Toolkit.getDefaultToolkit().isFrameStateSupported(java.awt.Frame.MAXIMIZED_BOTH)) {
                    assertTrue((frame.getExtendedState() & java.awt.Frame.MAXIMIZED_BOTH)
                            == java.awt.Frame.MAXIMIZED_BOTH);
                    AcpTitleBar.toggle(frame);
                    assertEquals(java.awt.Frame.NORMAL, frame.getExtendedState());
                }
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void draggingOuterShadowAndContentBordersResizesWindow() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(localization(), "codex", "", "");
            try {
                final javax.swing.JFrame frame = window.agentFrameForTest();
                final java.awt.Component shell = frame.getContentPane();
                final java.awt.Component content = ((java.awt.Container) shell).getComponent(0);
                final java.awt.Rectangle start = frame.getBounds();

                moveMouse(shell, shell.getWidth() - 2, shell.getHeight() / 2);
                assertEquals(java.awt.Cursor.E_RESIZE_CURSOR, shell.getCursor().getType());
                dragMouse(shell, shell.getWidth() - 2, shell.getHeight() / 2, 40, 0);
                assertEquals(start.width + 40, frame.getWidth());

                final java.awt.Rectangle widened = frame.getBounds();
                moveMouse(content, 1, 1);
                assertEquals(
                        java.awt.Cursor.NW_RESIZE_CURSOR, content.getCursor().getType());
                dragMouse(content, 1, 1, -30, -20);
                assertEquals(
                        new java.awt.Rectangle(widened.x - 30, widened.y - 20, widened.width + 30, widened.height + 20),
                        frame.getBounds());
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void promptHistorySkipsRepliesAndRestoresDraft() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final var window = new AcpChatWindow(localization(), "codex", "", "");
            try {
                final var input = component(window, "prompt", JTextArea.class);
                final java.util.function.IntConsumer press = key -> {
                    final Object binding = input.getInputMap().get(KeyStroke.getKeyStroke(key, 0));
                    input.getActionMap().get(binding).actionPerformed(new ActionEvent(input, 0, "key"));
                };
                window.appendUser("First");
                window.appendAgent("Reply");
                window.appendUser("Second");
                input.setText("Draft");
                press.accept(KeyEvent.VK_UP);
                assertEquals("Second", input.getText());
                press.accept(KeyEvent.VK_UP);
                assertEquals("First", input.getText());
                press.accept(KeyEvent.VK_DOWN);
                assertEquals("Second", input.getText());
                press.accept(KeyEvent.VK_DOWN);
                assertEquals("Draft", input.getText());
                window.clearTranscript();
                press.accept(KeyEvent.VK_UP);
                assertEquals("Draft", input.getText());
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void managerShowsInstalledVersionAndDistinguishesFailedProbeFromMissingInstall() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(localization(), "pi", "", "");
            try {
                final var path = java.nio.file.Path.of("/installed/pi.cmd");
                window.showDetectionResults(
                        java.util.Map.of("pi", new AgentAvailability.Detection(path, true, "1.2.3", "available")));
                window.showDetectedAgents(java.util.Map.of("pi", path.toString()));
                final var label = component(window, "agentDetection", javax.swing.JLabel.class);
                assertTrue(label.getText().contains("1.2.3"));
                assertTrue(label.getText().contains(path.toString()));
                window.showDetectionResults(java.util.Map.of(
                        "pi", new AgentAvailability.Detection(path, false, "1.2.3", "probe-failed-IOException")));
                window.showDetectedAgents(java.util.Map.of("pi", ""));
                window.showAgentSelected("pi");
                assertEquals(
                        localization().format("status.agent-probe-failed", path.toString(), "1.2.3"), label.getText());
                window.showDetectionResults(java.util.Map.of(
                        "pi", new AgentAvailability.Detection(path, false, "0.1.0", "native-mode-not-advertised")));
                window.showDetectedAgents(java.util.Map.of("pi", ""));
                assertEquals(
                        localization().format("status.agent-unsupported", path.toString(), "0.1.0"), label.getText());
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void pastesClipboardImagesAndFilesAndSubmitsThemWithoutText(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        final var reference = new java.util.concurrent.atomic.AtomicReference<AcpChatWindow>();
        final var sent = new java.util.concurrent.atomic.AtomicReference<List<AcpAttachment>>();
        final var image = new java.awt.image.BufferedImage(30, 20, java.awt.image.BufferedImage.TYPE_INT_RGB);
        final var file = directory.resolve("notes.txt");
        java.nio.file.Files.writeString(file, "check this file");
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(localization(), "codex", "", "");
            reference.set(window);
            window.showConnected(AcpClient.AcpAgentInfo.UNKNOWN, List.of(), false, AcpClient.McpAttachment.NONE);
            window.bind(
                    () -> {},
                    text -> {
                        sent.set(window.attachments());
                        window.showPrompting();
                    },
                    () -> {},
                    (id, value) -> {},
                    () -> {},
                    ignored -> {},
                    () -> {},
                    () -> {},
                    ignored -> {},
                    () -> {},
                    () -> {},
                    () -> {});
            final JTextArea prompt = component(window, "prompt", JTextArea.class);
            assertTrue(prompt.getTransferHandler()
                    .importData(new javax.swing.TransferHandler.TransferSupport(
                            prompt, transferable(java.awt.datatransfer.DataFlavor.imageFlavor, image))));
        });
        try {
            awaitEdt(() -> reference.get().attachments().size() == 1);
            SwingUtilities.invokeAndWait(() -> {
                final JTextArea prompt = component(reference.get(), "prompt", JTextArea.class);
                assertTrue(prompt.getTransferHandler()
                        .importData(new javax.swing.TransferHandler.TransferSupport(
                                prompt,
                                transferable(
                                        java.awt.datatransfer.DataFlavor.javaFileListFlavor, List.of(file.toFile())))));
            });
            awaitEdt(() -> reference.get().attachments().size() == 2);
            SwingUtilities.invokeAndWait(() -> {
                component(reference.get(), "send", JButton.class).doClick();
                assertEquals(2, sent.get().size());
                assertTrue(reference.get().attachments().isEmpty());
                assertTrue(component(reference.get(), "cancel", JButton.class).isVisible());
            });
        } finally {
            SwingUtilities.invokeAndWait(reference.get()::dispose);
        }
    }

    @Test
    void rendersStreamedLocalMarkdownScreenshotReferences(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        final var image = new java.awt.image.BufferedImage(30, 20, java.awt.image.BufferedImage.TYPE_INT_RGB);
        javax.imageio.ImageIO.write(
                image, "png", directory.resolve("screen.png").toFile());
        final var reference = new java.util.concurrent.atomic.AtomicReference<AcpChatWindow>();
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(localization(), "codex", "", "");
            reference.set(window);
            window.setAttachmentBaseDirectory(directory);
            window.clearTranscript();
            window.appendAgent("![Screenshot](screen");
            window.appendAgent(".png)\nScreenshot ready");
        });
        try {
            awaitEdt(() -> {
                final var document = component(reference.get(), "transcript", JTextPane.class)
                        .getStyledDocument();
                return StyleConstants.getIcon(document.getCharacterElement(0).getAttributes()) != null;
            });
            SwingUtilities.invokeAndWait(() -> {
                final JTextPane transcript = component(reference.get(), "transcript", JTextPane.class);
                assertTrue(transcriptText(transcript).contains("Screenshot ready"));
                assertFalse(transcriptText(transcript).contains("![Screenshot]"));
            });
        } finally {
            SwingUtilities.invokeAndWait(reference.get()::dispose);
        }
    }

    @Test
    void rejectsRemoteUncDriveRelativeAndMalformedMarkdownImageCandidates(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) {
        assertEquals(
                directory.toAbsolutePath().normalize().resolve("screen.png"),
                AcpTranscriptInteractions.parseLocalMarkdownImageCandidate(directory, "screen.png"));
        assertEquals(
                directory.toAbsolutePath().normalize().resolve("screen.png"),
                AcpTranscriptInteractions.parseLocalMarkdownImageCandidate(
                        directory, directory.resolve("screen.png").toUri().toString()));
        assertEquals(null, AcpTranscriptInteractions.parseLocalMarkdownImageCandidate(null, "screen.png"));
        assertEquals(null, AcpTranscriptInteractions.parseLocalMarkdownImageCandidate(directory, "../outside.png"));
        assertEquals(
                null,
                AcpTranscriptInteractions.parseLocalMarkdownImageCandidate(
                        directory, "\\\\example.invalid\\share\\probe.png"));
        assertEquals(
                null,
                AcpTranscriptInteractions.parseLocalMarkdownImageCandidate(
                        directory, "\\\\?\\UNC\\example.invalid\\share\\probe.png"));
        assertEquals(
                null,
                AcpTranscriptInteractions.parseLocalMarkdownImageCandidate(
                        directory, "//example.invalid/share/probe.png"));
        assertEquals(null, AcpTranscriptInteractions.parseLocalMarkdownImageCandidate(directory, "C:foo.png"));
        assertEquals(null, AcpTranscriptInteractions.parseLocalMarkdownImageCandidate(directory, "C:"));
        assertEquals(
                null,
                AcpTranscriptInteractions.parseLocalMarkdownImageCandidate(
                        directory, "file://example.invalid/share/probe.png"));
        assertEquals(
                null,
                AcpTranscriptInteractions.parseLocalMarkdownImageCandidate(
                        directory, "FILE://example.invalid/share/probe.png"));
        assertEquals(
                null,
                AcpTranscriptInteractions.parseLocalMarkdownImageCandidate(
                        directory, directory.resolve("screen.png").toUri() + "?token=1"));
        assertEquals(
                null,
                AcpTranscriptInteractions.parseLocalMarkdownImageCandidate(
                        directory, directory.resolve("screen.png").toUri() + "#frag"));
        assertEquals(null, AcpTranscriptInteractions.parseLocalMarkdownImageCandidate(directory, "file:screen.png"));
        assertEquals(
                null,
                AcpTranscriptInteractions.parseLocalMarkdownImageCandidate(
                        directory, "https://example.invalid/probe.png"));
    }

    @Test
    void blocksOutOfBoundsSymlinkRemoteAndUnconfiguredMarkdownImages(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path root) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        final var allowedDir = java.nio.file.Files.createDirectories(root.resolve("allowed"));
        final var image = new java.awt.image.BufferedImage(24, 16, java.awt.image.BufferedImage.TYPE_INT_RGB);
        final var inBounds = allowedDir.resolve("in-bounds.png");
        final var inBoundsUriFile = allowedDir.resolve("in-bounds-uri.png");
        final var outsideCanary = root.resolve("outside-canary.png");
        javax.imageio.ImageIO.write(image, "png", inBounds.toFile());
        javax.imageio.ImageIO.write(image, "png", inBoundsUriFile.toFile());
        javax.imageio.ImageIO.write(image, "png", outsideCanary.toFile());

        final var symlinkCanary = allowedDir.resolve("symlink-canary.png");
        boolean symlinkCreated = false;
        try {
            java.nio.file.Files.createSymbolicLink(symlinkCanary, outsideCanary);
            symlinkCreated = true;
        } catch (UnsupportedOperationException | java.io.IOException ignored) {
            // Skip symlink creation if the environment prohibits symlinks.
        }
        final boolean hasSymlink = symlinkCreated;

        final var reference = new java.util.concurrent.atomic.AtomicReference<AcpChatWindow>();
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(localization(), "codex", "", "");
            reference.set(window);
            window.clearTranscript();
            window.appendAgent("![nullbase](" + inBounds + ")\nNullBase");
        });
        try {
            SwingUtilities.invokeAndWait(() -> {
                final JTextPane transcript = component(reference.get(), "transcript", JTextPane.class);
                assertEquals(0, countTranscriptIcons(transcript));
                assertTrue(transcriptText(transcript).contains("![nullbase](" + inBounds + ")"));
            });

            SwingUtilities.invokeAndWait(() -> {
                final AcpChatWindow window = reference.get();
                window.setAttachmentBaseDirectory(allowedDir);
                window.clearTranscript();
                window.appendAgent("![ok](in-bounds.png)\n");
                window.appendAgent("![traversal](../outside-canary.png)\n");
                window.appendAgent("![abs](" + outsideCanary + ")\n");
                window.appendAgent("![fileuri](" + outsideCanary.toUri() + ")\n");
                window.appendAgent("![remote](file://example.invalid/share/probe.png)\n");
                window.appendAgent("![unc](\\\\example.invalid\\share\\probe.png)\n");
                if (hasSymlink) {
                    window.appendAgent("![symlink](symlink-canary.png)\n");
                }
                window.appendAgent("![fileok](" + inBoundsUriFile.toUri() + ")\nDone");
            });

            awaitEdt(() -> countTranscriptIcons(component(reference.get(), "transcript", JTextPane.class)) == 2);
            SwingUtilities.invokeAndWait(() -> {
                final JTextPane transcript = component(reference.get(), "transcript", JTextPane.class);
                final String text = transcriptText(transcript);
                assertEquals(2, countTranscriptIcons(transcript));
                assertFalse(text.contains("![ok]"));
                assertFalse(text.contains("![fileok]"));
                assertTrue(text.contains("![traversal](../outside-canary.png)"));
                assertTrue(text.contains("![abs](" + outsideCanary + ")"));
                assertTrue(text.contains("![fileuri](" + outsideCanary.toUri() + ")"));
                assertTrue(text.contains("![remote](file://example.invalid/share/probe.png)"));
                assertTrue(text.contains("![unc](") && text.contains("example.invalid") && text.contains("probe.png"));
                if (hasSymlink) {
                    assertTrue(text.contains("![symlink](symlink-canary.png)"));
                }
                assertTrue(text.contains("Done"));
            });
        } finally {
            SwingUtilities.invokeAndWait(reference.get()::dispose);
        }
    }

    private static int countTranscriptIcons(final JTextPane transcript) {
        final var document = transcript.getStyledDocument();
        int count = 0;
        for (int index = 0; index < document.getLength(); index++) {
            if (StyleConstants.getIcon(document.getCharacterElement(index).getAttributes()) != null) {
                count++;
            }
        }
        return count;
    }

    private static java.awt.datatransfer.Transferable transferable(
            final java.awt.datatransfer.DataFlavor flavor, final Object value) {
        return new java.awt.datatransfer.Transferable() {
            public java.awt.datatransfer.DataFlavor[] getTransferDataFlavors() {
                return new java.awt.datatransfer.DataFlavor[] {flavor};
            }

            public boolean isDataFlavorSupported(java.awt.datatransfer.DataFlavor candidate) {
                return flavor.equals(candidate);
            }

            public Object getTransferData(java.awt.datatransfer.DataFlavor candidate)
                    throws java.awt.datatransfer.UnsupportedFlavorException {
                if (!flavor.equals(candidate)) throw new java.awt.datatransfer.UnsupportedFlavorException(candidate);
                return value;
            }
        };
    }

    private static void awaitEdt(final java.util.function.BooleanSupplier condition) throws Exception {
        final var ready = new java.util.concurrent.atomic.AtomicBoolean();
        for (int attempt = 0; attempt < 300 && !ready.get(); attempt++) {
            SwingUtilities.invokeAndWait(() -> ready.set(condition.getAsBoolean()));
            if (!ready.get()) Thread.sleep(10);
        }
        assertTrue(ready.get(), "asynchronous Swing operation did not finish");
    }

    @Test
    void unifiedSettingsHousesAgentSetupInstructionsAndCoordinatedConnectionControls() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(localization(), "codex", "", "saved instructions");
            try {
                final var settings = component(window, "settingsFrame", javax.swing.JFrame.class);
                final var agentWindow = component(window, "agentFrame", javax.swing.JFrame.class);
                final JTextArea instructions = component(window, "initialPrompt", JTextArea.class);
                final JButton connect = component(window, "connect", JButton.class);
                final JButton saveSettings = component(window, "saveSettings", JButton.class);
                final JButton quickConnect = component(window, "quickConnect", JButton.class);
                assertTrue(SwingUtilities.isDescendingFrom(instructions, settings));
                assertTrue(SwingUtilities.isDescendingFrom(window.agentSelector(), settings));
                assertTrue(SwingUtilities.isDescendingFrom(connect, settings));
                assertTrue(SwingUtilities.isDescendingFrom(saveSettings, settings));
                assertTrue(SwingUtilities.isDescendingFrom(quickConnect, agentWindow));
                assertTrue(agentWindow.isUndecorated());
                final var bar = component(window, "titleBar", AcpTitleBar.class);
                final JButton reload = component(window, "reloadSession", JButton.class);
                final JButton settingsButton = component(window, "openSettings", JButton.class);
                assertTrue(SwingUtilities.isDescendingFrom(reload, bar));
                assertTrue(SwingUtilities.isDescendingFrom(settingsButton, bar));
                assertEquals(localization().text("button.reload-session"), reload.getToolTipText());
                assertEquals(localization().text("button.settings"), settingsButton.getToolTipText());
                assertEquals("saved instructions", instructions.getText());
                assertEquals(
                        "You are an Agent assisting users with Live2D modeling. You can operate Live2D Cubism Editor through MCP.",
                        instructions.getClientProperty("JTextField.placeholderText"));

                final JButton agent = component(window, "composerAgent", JButton.class);
                assertEquals("Codex", agent.getText());
                assertEquals(
                        Boolean.TRUE, agent.getClientProperty(AcpComposerPanel.CARET_PROPERTY), "caret is painted");
                final var menu = AcpThemeControls.attachedPopup(agent);
                ((JMenuItem) menu.getComponent(menu.getComponentCount() - 1)).doClick();
                assertTrue(settings.isVisible());
                window.showAgentSelected(AgentCatalog.CUSTOM_AGENT_ID);
                assertEquals(
                        1,
                        countLabelsContaining(
                                settings.getContentPane(), localization().text("label.custom-command-detail")));

                window.showConnecting("Codex");
                assertEquals(localization().text("button.connecting"), connect.getText());
                assertFalse(quickConnect.isVisible());
                assertFalse(connect.isVisible());
                assertTrue(component(window, "quickConnecting", javax.swing.JLabel.class)
                        .isVisible());
                assertTrue(component(window, "settingsConnecting", javax.swing.JLabel.class)
                        .isVisible());
                assertEquals(connect.getText(), quickConnect.getText());
                assertFalse(connect.isEnabled());
                assertFalse(quickConnect.isEnabled());

                window.showConnected(AcpClient.AcpAgentInfo.UNKNOWN, List.of(), false, AcpClient.McpAttachment.NONE);
                assertEquals(localization().text("button.reconnect"), connect.getText());
                assertEquals(connect.getText(), quickConnect.getText());
                assertTrue(connect.isEnabled());
                assertTrue(quickConnect.isEnabled());

                window.showDisconnected();
                assertEquals(localization().text("button.connect"), connect.getText());
                assertEquals(connect.getText(), quickConnect.getText());
                assertTrue(connect.isEnabled());
                assertTrue(quickConnect.isEnabled());
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void attachmentsEnableAttachmentOnlySendingAndImagesSurviveStreamingAndThemeRefresh() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        final var reference = new java.util.concurrent.atomic.AtomicReference<AcpChatWindow>();
        final AcpAttachment image = AcpAttachment.fromClipboard(
                new java.awt.image.BufferedImage(40, 24, java.awt.image.BufferedImage.TYPE_INT_RGB));
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(localization(), "codex", "", "");
            reference.set(window);
            window.showConnected(AcpClient.AcpAgentInfo.UNKNOWN, List.of(), false, AcpClient.McpAttachment.NONE);
            final JTextArea prompt = component(window, "prompt", JTextArea.class);
            assertTrue(prompt.getTransferHandler()
                    .importData(new javax.swing.TransferHandler.TransferSupport(
                            prompt, new java.awt.datatransfer.StringSelection("plain text"))));
            assertEquals("plain text", prompt.getText());
            prompt.setText("");
            window.addAttachments(List.of(image));
            assertTrue(component(window, "send", JButton.class).isEnabled());
            final JPanel strip = component(window, "attachmentStrip", JPanel.class);
            ((JButton) strip.getComponent(0)).doClick();
            assertTrue(window.attachments().isEmpty());
            assertFalse(component(window, "send", JButton.class).isEnabled());
            window.appendAttachment(image, false);
            window.appendAgent("text after image");
        });
        try {
            final var loaded = new java.util.concurrent.atomic.AtomicBoolean();
            for (int attempt = 0; attempt < 300 && !loaded.get(); attempt++) {
                SwingUtilities.invokeAndWait(() -> {
                    final JTextPane transcript = component(reference.get(), "transcript", JTextPane.class);
                    final var document = transcript.getStyledDocument();
                    for (int i = 0; i < document.getLength(); i++) {
                        if (StyleConstants.getIcon(
                                        document.getCharacterElement(i).getAttributes())
                                != null) loaded.set(true);
                    }
                });
                if (!loaded.get()) Thread.sleep(10);
            }
            assertTrue(loaded.get(), "image preview did not load");
            SwingUtilities.invokeAndWait(() -> {
                final AcpChatWindow window = reference.get();
                window.refreshTheme();
                final JTextPane transcript = component(window, "transcript", JTextPane.class);
                assertTrue(transcriptText(transcript).contains("text after image"));
                assertTrue(StyleConstants.getIcon(transcript
                                .getStyledDocument()
                                .getCharacterElement(transcriptText(transcript).indexOf("clipboard.png") - 2)
                                .getAttributes())
                        != null);
            });
        } finally {
            SwingUtilities.invokeAndWait(reference.get()::dispose);
        }
    }

    @Test
    void taskStatusPulsesCountsFreezesResetsAndKeepsFailureAcrossThemeChanges() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final java.util.concurrent.atomic.AtomicLong clock = new java.util.concurrent.atomic.AtomicLong();
            final AcpChatWindow window = new AcpChatWindow(localization(), "", "", "", clock::get);
            try {
                final javax.swing.JLabel status = component(window, "agentStatus", javax.swing.JLabel.class);
                final AcpStatusDotLabel dot = component(window, "connectionDot", AcpStatusDotLabel.class);
                window.showConnected(AcpClient.AcpAgentInfo.UNKNOWN, List.of(), false, AcpClient.McpAttachment.NONE);
                window.showPrompting();
                assertTrue(component(dot, "pulsing", Boolean.class));
                assertEquals("Working 0s", status.getText());
                assertEquals("●", dot.getText());
                assertEquals(AcpChatTheme.success(), dot.getForeground());
                final java.awt.Dimension dotSize = dot.getPreferredSize();
                clock.set(500_000_000L);
                window.appendAgent("stream delta");
                assertEquals("●", dot.getText());
                assertEquals(dotSize, dot.getPreferredSize());
                clock.set(750_000_000_000L);
                window.appendAgent(" more tokens");
                assertEquals("Working 12m30s", status.getText());
                // A duplicate start callback must not reset the running clock.
                window.showPrompting();
                assertEquals("Working 12m30s", status.getText());
                clock.set(1_203_000_000_000L);
                window.showPromptComplete("end_turn");
                assertFalse(component(dot, "pulsing", Boolean.class));
                assertEquals("Completed 20m3s", status.getText());
                assertEquals("●", dot.getText());
                clock.addAndGet(60_000_000_000L);
                window.refreshTaskStatus();
                assertEquals("Completed 20m3s", status.getText());
                window.showPrompting();
                assertEquals("Working 0s", status.getText());
                clock.addAndGet(1_000_000_000L);
                window.showSessionFailure("status.prompt-failed", "API unavailable\nretry later");
                assertFalse(component(dot, "pulsing", Boolean.class));
                assertEquals("Failed 1s", status.getText());
                assertEquals("●", dot.getText());
                assertEquals(AcpChatTheme.error(), dot.getForeground());
                final JTextPane transcript = component(window, "transcript", JTextPane.class);
                final String errorTranscript = transcriptText(transcript);
                assertTrue(errorTranscript.contains("API unavailable\nretry later"));
                assertEquals(
                        AcpChatTheme.error(),
                        StyleConstants.getForeground(transcript
                                .getStyledDocument()
                                .getCharacterElement(errorTranscript.indexOf("API unavailable"))
                                .getAttributes()));
                window.refreshTheme();
                assertEquals(AcpChatTheme.error(), dot.getForeground());
                assertEquals("Failed 1s", status.getText());
                window.showPrompting();
                clock.addAndGet(2_000_000_000L);
                window.showFailure("status.process-terminated");
                assertEquals("Failed 2s", status.getText());
                assertTrue(transcriptText(transcript).contains(localization().text("status.process-terminated")));
                assertFalse(component(dot, "pulsing", Boolean.class));
                window.showPrompting();
                window.dispose();
                assertFalse(component(dot, "pulsing", Boolean.class));
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void offlineTranscriptShowsTheOriginalAgentAndKeepsTheSidebarAvailable() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(localization(), "", "", "");
            try {
                window.clearTranscript();
                window.showHistory(
                        List.of(
                                ConversationHistory.Message.text(ConversationHistory.USER, "Codex", "Initial request"),
                                ConversationHistory.Message.text(
                                        ConversationHistory.ASSISTANT, "Codex", "First answer"),
                                new ConversationHistory.Message(
                                        ConversationHistory.SWITCH,
                                        "Claude",
                                        java.time.Instant.now().toString(),
                                        "Codex",
                                        "",
                                        "",
                                        ""),
                                ConversationHistory.Message.text(ConversationHistory.USER, "Claude", "Next request"),
                                ConversationHistory.Message.text(
                                        ConversationHistory.ASSISTANT, "Claude", "Second answer")),
                        null);
                window.showSessions(List.of(new AcpSessionSummary("local", "Initial request", "")), "local", true);
                window.showFailure("status.disconnected");
                final String transcript = transcriptText(component(window, "transcript", JTextPane.class));
                assertTrue(transcript.contains("Codex · "));
                assertTrue(transcript.contains("Claude · "));
                assertTrue(transcript.contains("Switched from Codex to Claude."));
                assertTrue(transcript.indexOf("First answer") < transcript.indexOf("Switched from Codex to Claude."));
                assertTrue(transcript.indexOf("Switched from Codex to Claude.") < transcript.indexOf("Second answer"));
                assertTrue(transcript.indexOf("First answer") < transcript.indexOf("Second answer"));
                assertTrue(component(window, "sessionList", javax.swing.JList.class)
                        .isEnabled());
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void sidebarRowsCarryTheBoundModelAndRelativeActivity() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(localization(), "", "", "");
            try {
                final String recent = java.time.Instant.now()
                        .minus(2, java.time.temporal.ChronoUnit.MINUTES)
                        .toString();
                window.showSessions(
                        List.of(new AcpSessionSummary("s1", "Improve ACP window", recent, "猫儿少女.cmo3")), "s1", true);
                final javax.swing.JList<?> list = component(window, "sessionList", javax.swing.JList.class);
                final AcpSessionItem item = (AcpSessionItem) list.getModel().getElementAt(0);
                assertEquals("猫儿少女.cmo3", item.model());
                assertEquals("2m", item.dateTime());
                assertFalse(item.stamp().isBlank(), "the tooltip keeps the absolute timestamp");
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void largeToolResultsKeepEarlierPromptsInTheMessageRail() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(localization(), "", "", "");
            try {
                window.clearTranscript();
                window.appendUser("First question");
                final String output = "x".repeat(250000);
                for (int index = 0; index < 6; index++) {
                    if (index == 1) window.appendUser("Second question");
                    final String id = "tool-" + index;
                    window.appendTool(id, "Inspect", "read", "pending");
                    window.updateTool(id, "completed", output);
                }
                window.appendUser("Third question");
                final var scroll = component(window, "transcriptScroll", javax.swing.JScrollPane.class);
                scroll.setSize(480, 320);
                scroll.doLayout();
                final var bounds = scroll.getViewport().getBounds();
                final int x = bounds.x + bounds.width;
                final int y = (int) bounds.getCenterY() - 11;
                scroll.dispatchEvent(new MouseEvent(scroll, MouseEvent.MOUSE_MOVED, 0, 0, x, y, 0, false));
                assertEquals(java.awt.Cursor.HAND_CURSOR, scroll.getCursor().getType());
                final String text = transcriptText(component(window, "transcript", JTextPane.class));
                assertTrue(text.contains("First question"));
                assertTrue(text.contains("Second question"));
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void toolCardsTitleMcpCallsWithTheLocalizedNameAndKeepTheRawIdForPainting() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(localization(), "", "", "");
            try {
                window.clearTranscript();
                assertTrue(window.toolCards.isSelected());
                window.appendTool("call-1", "turboism.model_objects.read", "read", "completed");
                final JTextPane transcript = component(window, "transcript", JTextPane.class);
                toggleSummaryWithKeyboard(transcript);
                final String text = transcriptText(transcript);
                assertTrue(text.contains("Read model objects"), text);
                assertFalse(
                        text.contains("turboism.model_objects.read"),
                        "the raw tool id is painted beside the status label, never inserted as text");
                assertEquals(
                        "turboism.model_objects.read",
                        transcript
                                .getStyledDocument()
                                .getParagraphElement(text.indexOf("Read model objects"))
                                .getAttributes()
                                .getAttribute(AcpTranscriptEditorKit.TOOL_CARD_RAW_NAME));
                window.toolCards.doClick();
                final String plain = transcriptText(transcript);
                final String line = "turboism.model_objects.read · completed";
                assertTrue(plain.contains(line), plain);
                assertFalse(transcript
                        .getStyledDocument()
                        .getParagraphElement(plain.indexOf(line))
                        .getAttributes()
                        .isDefined(AcpTranscriptEditorKit.TOOL_CARD_BACKGROUND));
                window.toolCards.doClick();
                assertTrue(transcriptText(transcript).contains("Read model objects"));
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void messageRailShowsHandOnlyOverClickableRows() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(localization(), "", "", "");
            try {
                window.clearTranscript();
                window.appendUser("First question");
                final var scroll = component(window, "transcriptScroll", javax.swing.JScrollPane.class);
                scroll.setSize(480, 320);
                scroll.doLayout();
                final var bounds = scroll.getViewport().getBounds();
                final int x = bounds.x + bounds.width;
                final int y = (int) bounds.getCenterY();
                final var original = scroll.getCursor();
                final var overRow = new MouseEvent(scroll, MouseEvent.MOUSE_MOVED, 0, 0, x, y, 0, false);
                scroll.dispatchEvent(overRow);
                assertEquals(java.awt.Cursor.HAND_CURSOR, scroll.getCursor().getType());
                scroll.dispatchEvent(new MouseEvent(scroll, MouseEvent.MOUSE_MOVED, 0, 0, x, bounds.y, 0, false));
                assertEquals(original, scroll.getCursor());
                scroll.dispatchEvent(overRow);
                window.clearTranscript();
                assertEquals(original, scroll.getCursor());
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void streamingMarkdownAndEarlierToolUpdatesPreserveMessageBoundaries() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(localization(), "", "", "");
            try {
                window.clearTranscript();
                window.showSessions(
                        List.of(new AcpSessionSummary("session-1", "修复模型参数", "2026-08-25T10:00:00Z")),
                        "session-1",
                        true);
                window.appendUser("请检查 **模型**");
                window.appendTool("tool-1", "检查参数", "read", "pending");
                window.appendThinking("**分析**参数");
                window.appendAgent("# 结果\n**完");
                window.appendAgent("成**\n```java\n  int x = 1;\n");
                window.appendAgent("```\n正常文本");
                final JTextPane transcript = component(window, "transcript", JTextPane.class);
                final String before = transcriptText(transcript);
                assertTrue(before.contains("请检查 **模型**"));
                assertTrue(before.contains("结果\n完成\n  int x = 1;\n正常文本"));
                assertFalse(before.contains("```"));
                assertFalse(before.contains("分析"));
                assertTrue(StyleConstants.isBold(transcript
                        .getStyledDocument()
                        .getCharacterElement(before.indexOf("完成"))
                        .getAttributes()));

                window.updateTool("tool-1", "completed", "检查通过");
                window.appendAgent("，可以继续。");
                final String after = transcriptText(transcript);
                assertFalse(after.contains("检查通过"));
                assertTrue(after.contains("Tools: 1"));
                assertFalse(after.contains("Thinking"));
                assertFalse(after.contains("Commands: 0"));
                assertTrue(after.contains("正常文本，可以继续。"));
                assertEquals(1, after.split("结果", -1).length - 1);

                toggleDisclosureWithKeyboard(transcript, "Tools: 1");
                assertTrue(transcriptText(transcript).contains("Thinking"));
                assertFalse(transcriptText(transcript).contains("分析参数"));
                toggleDisclosureWithKeyboard(transcript, "Thinking");
                assertTrue(transcriptText(transcript).contains("分析参数"));
                toggleDisclosureWithKeyboard(transcript, "Thinking");
                toggleDisclosureWithKeyboard(transcript, "Tools: 1");
                assertEquals(after, transcriptText(transcript));
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void groupsCommandsAndToolsAndKeepsExpandedInputsAcrossPartialUpdates() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(localization(), "", "", "");
            try {
                window.clearTranscript();
                window.appendUser("检查模型");
                window.appendTool("command-1", "检查文件", "execute", "in_progress");
                window.updateToolInput("command-1", "printf 'first\\n'\nls -la");
                window.appendTool("tool-2", "读取参数", "read", "completed");
                window.updateTool("tool-2", "completed", "ParamAngleX = 0");
                window.appendAgent("检查完成");
                final JTextPane transcript = component(window, "transcript", JTextPane.class);
                assertTrue(transcriptText(transcript).contains("Commands: 1 · Other tools: 1  ·  1 running"));
                assertFalse(transcriptText(transcript).contains("ls -la"));
                assertFalse(transcriptText(transcript).contains("ParamAngleX"));
                window.showAgentAndFront();
                // Exercise the actual mouse hit target on the summary row.
                final int summary = transcriptText(transcript).indexOf("Commands:");
                try {
                    final java.awt.geom.Rectangle2D bounds = transcript.modelToView2D(summary);
                    transcript.dispatchEvent(new MouseEvent(
                            transcript,
                            MouseEvent.MOUSE_CLICKED,
                            System.currentTimeMillis(),
                            0,
                            (int) bounds.getX() + 2,
                            (int) bounds.getCenterY(),
                            1,
                            false,
                            MouseEvent.BUTTON1));
                } catch (javax.swing.text.BadLocationException failure) {
                    throw new AssertionError(failure);
                }
                assertTrue(transcriptText(transcript).contains("检查文件"), transcriptText(transcript));
                assertTrue(transcriptText(transcript).contains("读取参数"), transcriptText(transcript));
                assertFalse(transcriptText(transcript).contains("ls -la"));
                // Card summaries are visible without expanding; full details still need a click.
                assertTrue(transcriptText(transcript).contains("ParamAngleX = 0"), transcriptText(transcript));
                toggleDisclosureWithKeyboard(transcript, "检查文件");
                assertTrue(transcriptText(transcript).contains("printf 'first\\n'\nls -la"));
                // Expanding one call must not expand another: the other card keeps only its summary.
                assertEquals(1, transcriptText(transcript).split("ParamAngleX = 0", -1).length - 1);
                toggleDisclosureWithKeyboard(transcript, "读取参数");
                assertTrue(transcriptText(transcript).contains("ParamAngleX = 0"));
                window.updateTool("command-1", "failed", "permission denied");
                final var document = transcript.getStyledDocument();
                final String expanded = transcriptText(transcript);
                final var middle =
                        document.getParagraphElement(expanded.indexOf("ls -la")).getAttributes();
                final var end = document.getParagraphElement(expanded.indexOf("permission denied"))
                        .getAttributes();
                assertFalse(middle.isDefined(AcpTranscriptEditorKit.TOOL_CARD_LAST));
                assertTrue(end.isDefined(AcpTranscriptEditorKit.TOOL_CARD_LAST));
                window.updateTool("command-1", "failed", "");
                window.appendAgent("，请检查权限");
                assertTrue(transcriptText(transcript).contains("ls -la"));
                assertTrue(transcriptText(transcript).contains("permission denied"));
                assertTrue(transcriptText(transcript).contains("1 failed"));
                assertTrue(transcriptText(transcript).contains("检查完成，请检查权限"));
                toggleSummaryWithKeyboard(transcript);
                assertFalse(transcriptText(transcript).contains("ls -la"));
                toggleSummaryWithKeyboard(transcript);
                assertTrue(transcriptText(transcript).contains("permission denied"));
                window.appendUser("下一轮");
                window.appendTool("command-3", "下一条命令", "execute", "pending");
                assertEquals(2, transcriptText(transcript).split("Commands:", -1).length - 1);
                window.clearTranscript();
                window.appendTool("fresh", "新工具", "read", "completed");
                assertFalse(transcriptText(transcript).contains("permission denied"));
                assertFalse(transcriptText(transcript).contains("新工具"));
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void repeatedToolAnnouncementsKeepOneRowPerCall() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(localization(), "", "", "");
            try {
                window.clearTranscript();
                window.appendUser("开始");
                window.appendTool("call-1", "读取参数", "read", "in_progress");
                window.updateToolInput("call-1", "{\"id\":\"m1\"}");
                window.appendTool("call-1", "读取参数", "read", "completed");
                window.updateTool("call-1", "completed", "ParamAngleX = 30");
                final JTextPane transcript = component(window, "transcript", JTextPane.class);
                assertEquals(
                        1, transcriptText(transcript).split("Tools: 1", -1).length - 1, transcriptText(transcript));
                assertFalse(transcriptText(transcript).contains("running"), transcriptText(transcript));
                toggleSummaryWithKeyboard(transcript);
                final String rendered = transcriptText(transcript);
                assertEquals(1, rendered.split("读取参数", -1).length - 1, rendered);
                assertTrue(rendered.contains("读取参数"), rendered);
                assertFalse(rendered.contains("in_progress"), rendered);

                // An update that arrives before its announcement reuses the placeholder row.
                window.clearTranscript();
                window.appendUser("继续");
                window.updateTool("call-2", "in_progress", "");
                window.appendTool("call-2", "写入参数", "edit", "completed");
                toggleSummaryWithKeyboard(transcript);
                final String merged = transcriptText(transcript);
                assertEquals(1, merged.split("写入参数", -1).length - 1, merged);
                // Write operations render as cards: the status label is painted, not inline text.
                assertTrue(merged.contains("写入参数"), merged);
                assertFalse(merged.contains("call-2"), merged);
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void userPanelsDifferFromResponsesWithoutSpeakerTitles() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(localization(), "", "", "");
            try {
                window.clearTranscript();
                window.showConfigOptions(modelOptions("model-a", "Model A"));
                window.appendUser("第一行\n第二行 **原文**");
                window.appendAgent("第一轮回答");
                window.showConfigOptions(modelOptions("model-b", "Model B"));
                window.appendUser("继续");
                window.appendAgent("第二轮回答");
                final JTextPane transcript = component(window, "transcript", JTextPane.class);
                final String text = transcriptText(transcript);
                assertTrue(text.contains("第一轮回答"));
                assertTrue(text.contains("Model A"));
                assertFalse(text.contains("You\n"));
                assertTrue(text.contains("第二轮回答"));
                assertTrue(text.contains("Model B"));
                final var document = transcript.getStyledDocument();
                final Object user = document.getParagraphElement(text.indexOf("第一行"))
                        .getAttributes()
                        .getAttribute(AcpTranscriptEditorKit.USER_BACKGROUND);
                final Object model = document.getParagraphElement(text.indexOf("第一轮回答"))
                        .getAttributes()
                        .getAttribute(AcpTranscriptEditorKit.USER_BACKGROUND);
                assertTrue(user instanceof Color);
                assertNotEquals(user, model);
                assertFalse(
                        document.getParagraphElement(document.getLength())
                                        .getAttributes()
                                        .getAttribute(AcpTranscriptEditorKit.USER_BACKGROUND)
                                instanceof Color);
                assertTrue(text.contains("第二行 **原文**"));
                window.showConfigOptions(List.of(new AcpConfigOption(
                        "model", "Model", "raw-model-id", List.of(new AcpConfigOption.Choice("other", "Other")))));
                window.appendUser("第三轮");
                window.appendAgent("第三轮回答");
                assertTrue(transcriptText(transcript).contains("第三轮回答"));
                assertTrue(transcriptText(transcript).contains("raw-model-id"));
            } finally {
                window.dispose();
            }
        });
    }

    private static List<AcpConfigOption> modelOptions(final String id, final String name) {
        return List.of(new AcpConfigOption(
                "custom-model-selector", "Model", "model", "", id, List.of(new AcpConfigOption.Choice(id, name))));
    }

    @Test
    void composerSelectsAdvertisedOptionsAndRestoresConfirmedValuesAfterFailure() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(localization(), "", "", "");
            try {
                final java.util.concurrent.atomic.AtomicReference<List<String>> requested =
                        new java.util.concurrent.atomic.AtomicReference<>();
                window.bind(
                        () -> {},
                        ignored -> {},
                        () -> {},
                        (id, value) -> requested.set(List.of(id, value)),
                        () -> {},
                        ignored -> {},
                        () -> {},
                        () -> {},
                        ignored -> {},
                        () -> {},
                        () -> {},
                        () -> {});
                final List<AcpConfigOption> options = List.of(
                        new AcpConfigOption(
                                "model",
                                "Model",
                                "model-a",
                                List.of(
                                        new AcpConfigOption.Choice("model-a", "Model A"),
                                        new AcpConfigOption.Choice("model-b", "Model B"))),
                        new AcpConfigOption(
                                "reasoning_effort",
                                "Effort",
                                "medium",
                                List.of(new AcpConfigOption.Choice("medium", "Medium"))),
                        new AcpConfigOption(
                                "approval_policy",
                                "Permissions",
                                "review",
                                List.of(new AcpConfigOption.Choice("review", "Auto review"))),
                        new AcpConfigOption(
                                "fast_mode",
                                "Speed",
                                "normal",
                                List.of(new AcpConfigOption.Choice("normal", "Normal speed"))),
                        new AcpConfigOption(
                                "session_mode",
                                "Mode",
                                "plan",
                                List.of(new AcpConfigOption.Choice("plan", "Plan mode"))));
                window.showConnected(AcpClient.AcpAgentInfo.UNKNOWN, options, false, AcpClient.McpAttachment.NONE);
                final var buttons = component(window, "composerOptionButtons", java.util.Map.class);
                assertEquals(5, buttons.size());
                for (String id : List.of("model", "reasoning_effort", "approval_policy")) {
                    assertEquals(null, ((JButton) buttons.get(id)).getIcon());
                }
                for (String id : List.of("fast_mode", "session_mode")) {
                    final JButton mode = (JButton) buttons.get(id);
                    assertEquals("", mode.getText());
                    assertTrue(mode.getIcon() != null);
                    assertTrue(mode.getToolTipText().contains(id.equals("fast_mode") ? "Normal speed" : "Plan mode"));
                    assertTrue(mode.getAccessibleContext().getAccessibleName().contains(":"));
                }
                final JButton model = (JButton) buttons.get("model");
                assertTrue(model.isEnabled());
                assertEquals(AcpChatTheme.foreground(), model.getForeground());
                ((JMenuItem) AcpThemeControls.attachedPopup(model).getComponent(1)).doClick();
                assertEquals(List.of("model", "model-b"), requested.get());
                assertFalse(model.isEnabled());
                assertEquals("Model A", model.getText());
                assertEquals(
                        Boolean.TRUE, model.getClientProperty(AcpComposerPanel.CARET_PROPERTY), "caret is painted");
                window.showConfigFailure("model", options);
                assertEquals("Model A", ((JButton) buttons.get("model")).getText());
                assertTrue(((JButton) buttons.get("model")).isEnabled());
                window.showConfigOptions(modelOptions("model-b", "Model B"));
                final JPanel controls = component(window, "composerOptions", JPanel.class);
                assertEquals(3, controls.getComponentCount());
                assertEquals(
                        0,
                        java.util.Arrays.stream(controls.getComponents())
                                .filter(child -> !child.isEnabled())
                                .count());
                assertFalse(component(window, "composerOptionButtons", java.util.Map.class)
                        .containsKey("fast_mode"));
                window.showConfigOptions(List.of(new AcpConfigOption(
                        "session_mode",
                        "Mode",
                        "code",
                        List.of(
                                new AcpConfigOption.Choice("code", "Code"),
                                new AcpConfigOption.Choice("ask", "Ask")))));
                final JButton mode = (JButton) buttons.get("session_mode");
                assertEquals("Code", mode.getText());
                assertEquals(null, mode.getIcon());
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void composerAgentSelectionConnectsTheChosenAgentAndCannotSwitchDuringAReply() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(localization(), "", "", "");
            try {
                final java.util.concurrent.atomic.AtomicReference<String> requested =
                        new java.util.concurrent.atomic.AtomicReference<>();
                window.bind(
                        () -> requested.set(window.agentId()),
                        ignored -> {},
                        () -> {},
                        (id, value) -> {},
                        () -> {},
                        ignored -> {},
                        () -> {},
                        () -> {},
                        ignored -> {},
                        () -> {},
                        () -> {},
                        () -> {});
                final JButton agent = component(window, "composerAgent", JButton.class);
                assertEquals(AcpAgentIcons.icon(window.agentId()), agent.getIcon());
                window.showDetectedAgents(java.util.Map.of("claude", "/bin/claude", "codex", "/bin/codex", "pi", ""));
                assertEquals(AcpChatTheme.foreground(), agent.getForeground());
                assertEquals(3, window.agentSelector().getItemCount());
                assertEquals("Claude Code", agent.getText());
                final javax.swing.JPopupMenu agentMenu = AcpThemeControls.attachedPopup(agent);
                assertEquals(4, agentMenu.getComponentCount());
                assertEquals("Claude Code", ((JMenuItem) agentMenu.getComponent(0)).getText());
                // The menu paints its own selection check, so a detected marker would duplicate it.
                for (java.awt.Component entry : agentMenu.getComponents()) {
                    if (entry instanceof JMenuItem menuItem) {
                        assertFalse(menuItem.getText().contains("✓"), "duplicate check mark: " + menuItem.getText());
                    }
                }
                for (int i = 0; i < 2; i++) {
                    assertEquals(
                            AcpAgentIcons.icon(AgentCatalog.profiles().get(i).id()),
                            ((JMenuItem) agentMenu.getComponent(i)).getIcon());
                }
                ((JMenuItem) AcpThemeControls.attachedPopup(agent).getComponent(1)).doClick();
                assertEquals(AgentCatalog.profiles().get(1).id(), requested.get());
                assertEquals(requested.get(), window.agentId());
                window.showConnected(AcpClient.AcpAgentInfo.UNKNOWN, List.of(), false, AcpClient.McpAttachment.NONE);
                window.showPrompting();
                assertFalse(agent.isEnabled());
                ((JMenuItem) AcpThemeControls.attachedPopup(agent).getComponent(0)).doClick();
                assertEquals(requested.get(), window.agentId());
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void sendAndStopShareOnePositionAndDispatchTheActionForTheCurrentState() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(localization(), "", "", "");
            try {
                final java.util.concurrent.atomic.AtomicReference<String> sent =
                        new java.util.concurrent.atomic.AtomicReference<>();
                final java.util.concurrent.atomic.AtomicInteger stopped =
                        new java.util.concurrent.atomic.AtomicInteger();
                final var reject = new java.util.concurrent.atomic.AtomicBoolean();
                window.bind(
                        () -> {},
                        text -> {
                            sent.set(text);
                            if (reject.get()) window.showSessionFailure("status.prompt-failed");
                            else window.showPrompting();
                        },
                        stopped::incrementAndGet,
                        (id, value) -> {},
                        () -> {},
                        ignored -> {},
                        () -> {},
                        () -> {},
                        ignored -> {},
                        () -> {},
                        () -> {},
                        () -> {});
                window.showConnected(AcpClient.AcpAgentInfo.UNKNOWN, List.of(), false, AcpClient.McpAttachment.NONE);
                final JButton send = component(window, "send", JButton.class);
                final JButton stop = component(window, "cancel", JButton.class);
                assertTrue(send.isVisible());
                assertFalse(stop.isVisible());
                assertFalse(send.isEnabled());
                final JTextArea composer = component(window, "prompt", JTextArea.class);
                composer.setText("draft");
                assertTrue(window.runQuickCommand("inspect"));
                assertTrue(window.runQuickCommand("organize"));
                assertEquals("inspect", sent.get());
                window.showPromptComplete("end_turn");
                assertEquals("organize", sent.get());
                assertEquals("draft", composer.getText());
                assertEquals(0, stopped.get());
                window.showPromptComplete("end_turn");
                component(window, "prompt", JTextArea.class).setText("检查模型");
                window.showAgentAndFront();
                final java.awt.Rectangle bounds = send.getBounds();
                send.doClick();
                assertEquals("检查模型", sent.get());
                assertFalse(send.isVisible());
                assertTrue(stop.isVisible());
                assertEquals(bounds, stop.getBounds());
                final JTextArea draft = component(window, "prompt", JTextArea.class);
                final JButton waitToSend = component(window, "waitToSend", JButton.class);
                final JButton sendNow = component(window, "sendNow", JButton.class);
                assertFalse(sendNow.isVisible());
                draft.setText("first");
                assertTrue(waitToSend.isVisible());
                assertTrue(sendNow.isVisible());
                waitToSend.doClick();
                assertTrue(stop.isVisible());
                assertEquals("检查模型", sent.get());
                draft.setText("second");
                waitToSend.doClick();
                assertEquals(0, stopped.get());
                draft.setText("urgent");
                sendNow.doClick();
                assertEquals(1, stopped.get());
                assertFalse(stop.isEnabled());
                assertEquals("检查模型", sent.get());
                draft.setText("draft");
                assertFalse(sendNow.isVisible());
                window.showPromptComplete("cancelled");
                assertEquals("urgent", sent.get());
                assertEquals("draft", draft.getText());
                window.showPromptComplete("end_turn");
                assertEquals("first", sent.get());
                assertEquals("draft", draft.getText());
                window.showPromptComplete("end_turn");
                assertEquals("second", sent.get());
                assertEquals("draft", draft.getText());
                draft.setText("unsent");
                waitToSend.doClick();
                stop.doClick();
                assertEquals(2, stopped.get());
                window.showPromptComplete("end_turn");
                assertEquals("second", sent.get());
                assertEquals("unsent", draft.getText());
                draft.setText("");
                assertTrue(send.isVisible());
                assertFalse(stop.isVisible());
                assertFalse(send.isEnabled());
                window.showPrompting();
                draft.setText("retry");
                sendNow.doClick();
                draft.setText("keep");
                reject.set(true);
                window.showPromptComplete("end_turn");
                assertEquals("retry\n\nkeep", draft.getText());
                assertTrue(send.isEnabled());
                draft.setText("");
                window.showPrompting();
                draft.setText("enter-interrupts");
                final javax.swing.Action submitAction =
                        draft.getActionMap().get(draft.getInputMap().get(javax.swing.KeyStroke.getKeyStroke("ENTER")));
                org.junit.jupiter.api.Assertions.assertNotNull(submitAction);
                submitAction.actionPerformed(
                        new java.awt.event.ActionEvent(draft, java.awt.event.ActionEvent.ACTION_PERFORMED, "enter"));
                assertEquals(4, stopped.get());
                window.showPromptComplete("cancelled");
                assertEquals("enter-interrupts", sent.get());
                window.showPromptComplete("end_turn");
                draft.setText("");
                window.showPrompting();
                window.showFailure("status.disconnected");
                assertTrue(send.isVisible());
                assertFalse(stop.isVisible());
                assertFalse(send.isEnabled());
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void liveThemeRefreshUsesSemanticColorsAndPreservesDraftAndThinkingExpansion() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final String[] keys = {
                "CubismCommon.background",
                "CubismCommon.surface",
                "CubismCommon.inputBackground",
                "CubismCommon.foreground",
                "CubismCommon.mutedForeground",
                "CubismCommon.blue",
                "CubismCommon.border"
            };
            final java.util.Map<String, Object> previous = new java.util.HashMap<>();
            for (String key : keys) previous.put(key, javax.swing.UIManager.get(key));
            final AcpChatWindow window = new AcpChatWindow(localization(), "", "", "");
            try {
                window.clearTranscript();
                window.appendUser("问题");
                window.appendThinking("保留展开的思考");
                final JTextPane transcript = component(window, "transcript", JTextPane.class);
                toggleDisclosureWithKeyboard(transcript, "Thinking");
                final JTextArea prompt = component(window, "prompt", JTextArea.class);
                prompt.setText("未发送的草稿");
                final Color[] palette = {
                    new Color(0x171719),
                    new Color(0x232327),
                    new Color(0x202024),
                    new Color(0xE4E4E7),
                    new Color(0xA1A1AA),
                    new Color(0x78B8F8),
                    new Color(0x38383F)
                };
                for (int index = 0; index < keys.length; index++)
                    javax.swing.UIManager.put(keys[index], palette[index]);
                window.refreshTheme();
                assertEquals(palette[1], transcript.getBackground());
                assertEquals(palette[2], prompt.getBackground());
                assertEquals(palette[3], prompt.getForeground());
                assertEquals(palette[5], AcpChatTheme.accent());
                assertEquals(palette[6], AcpChatTheme.border());
                assertEquals("未发送的草稿", prompt.getText());
                assertTrue(transcriptText(transcript).contains("保留展开的思考"));
                assertNotEquals(transcript.getBackground(), AcpChatTheme.messageSurface());
                assertEquals(
                        AcpChatTheme.messageSurface(),
                        transcript
                                .getStyledDocument()
                                .getParagraphElement(0)
                                .getAttributes()
                                .getAttribute(AcpTranscriptEditorKit.USER_BACKGROUND));
            } finally {
                window.dispose();
                for (String key : keys) {
                    if (previous.get(key) == null)
                        javax.swing.UIManager.getDefaults().remove(key);
                    else javax.swing.UIManager.put(key, previous.get(key));
                }
            }
        });
    }

    @Test
    void thinkingSectionsMergeIntoUnifiedToolActivityGroupsAndKeepChronologicalOrder() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(localization(), "", "", "");
            try {
                window.clearTranscript();
                window.appendUser("检查模型");
                window.appendThinking("**第一段");
                window.appendThinking("思考**");
                final JTextPane transcript = component(window, "transcript", JTextPane.class);
                assertTrue(transcriptText(transcript).contains("Thinking"));
                assertFalse(transcriptText(transcript).contains("第一段思考"));
                toggleDisclosureWithKeyboard(transcript, "Thinking");
                window.appendThinking("，继续分析");
                assertTrue(transcriptText(transcript).contains("第一段思考，继续分析"));
                window.appendTool("one", "读取模型", "read", "pending");
                window.appendThinking("第二段思考");
                window.appendTool("two", "检查参数", "read", "completed");
                window.appendAgent("最终结论");
                String text = transcriptText(transcript);
                // Summary omits Thinking and shows nested Thinking disclosures inside the expanded group.
                assertFalse(text.contains("Thinking · Tools: 2"));
                assertTrue(text.contains("Tools: 2  ·  1 running"));
                assertEquals(2, text.split("Thinking", -1).length - 1);
                assertFalse(text.contains("第一段思考"));
                assertFalse(text.contains("第二段思考"));
                toggleDisclosureWithKeyboard(transcript, "Thinking");
                text = transcriptText(transcript);
                assertTrue(text.contains("Thinking"));
                assertTrue(text.indexOf("第一段思考") < text.indexOf("读取模型"));
                final int secondThinking = text.indexOf("Thinking", text.indexOf("读取模型"));
                assertTrue(secondThinking > text.indexOf("读取模型"));
                assertTrue(secondThinking < text.indexOf("检查参数"));

                window.updateTool("one", "completed", "读取完成");
                assertTrue(transcriptText(transcript).contains("读取完成"), transcriptText(transcript));
                toggleDisclosureWithKeyboard(transcript, "读取模型");
                assertTrue(transcriptText(transcript).contains("读取完成"));
                toggleDisclosureWithKeyboard(transcript, "Tools: 2");
                text = transcriptText(transcript);
                assertTrue(text.contains("Tools: 2"));
                assertFalse(text.contains("Thinking"));
                assertFalse(text.contains("第一段思考"));
                assertFalse(text.contains("第二段思考"));
                assertTrue(text.contains("最终结论"));

                // A later turn after an agent message starts a separate independent group.
                window.appendThinking("下一轮思考");
                assertEquals(1, transcriptText(transcript).split("Thinking", -1).length - 1);

                window.clearTranscript();
                window.appendThinking("新会话思考");
                assertFalse(transcriptText(transcript).contains("新会话思考"));
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void scrollableModelPopupTodoTpsPillsTimestampsAndPermissionControlsWorkTogether() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final java.util.concurrent.atomic.AtomicLong clock =
                    new java.util.concurrent.atomic.AtomicLong(1_000_000_000L);
            final AcpChatWindow window = new AcpChatWindow(localization(), "codex", "", "", clock::get);
            try {
                final var selectedPermMode =
                        new java.util.concurrent.atomic.AtomicReference<>(AcpChatController.PermissionMode.ASK);
                final java.util.concurrent.atomic.AtomicReference<List<String>> configUpdates =
                        new java.util.concurrent.atomic.AtomicReference<>();
                window.bind(
                        () -> {},
                        ignored -> {},
                        () -> {},
                        (id, value) -> configUpdates.set(List.of(id, value)),
                        () -> {},
                        ignored -> {},
                        () -> {},
                        () -> {},
                        ignored -> {},
                        () -> {},
                        () -> {},
                        () -> {});
                window.bindExtendedControls(selectedPermMode::set);

                final java.util.List<AcpConfigOption.Choice> manyModels = new java.util.ArrayList<>();
                for (int i = 1; i <= 15; i++) {
                    manyModels.add(
                            new AcpConfigOption.Choice("mistral/model-" + i, "Model " + i, "mistral/model-" + i));
                }
                final List<AcpConfigOption> options = List.of(
                        new AcpConfigOption("model", "Model", "mistral/model-1", manyModels),
                        new AcpConfigOption(
                                "effort", "Effort", "high", List.of(new AcpConfigOption.Choice("high", "High"))));
                window.showConnected(AcpClient.AcpAgentInfo.UNKNOWN, options, false, AcpClient.McpAttachment.NONE);

                // Transcript scrollbar is visible with positive width instead of 0x0.
                final var scroll = component(window, "transcriptScroll", javax.swing.JScrollPane.class);
                assertTrue(scroll.getVerticalScrollBar().getPreferredSize().width > 0);

                final JButton modelBtn = (JButton) component(window, "composerOptionButtons", java.util.Map.class)
                        .get("model");
                final JButton permBtn = component(window, "composerPermissionMode", JButton.class);

                // 15-choice model menu uses bounded scrollable popup, channel subtitle, agent icon, and keyboard/mouse
                // selection.
                assertEquals(null, modelBtn.getComponentPopupMenu());
                final var modelPopup = (AcpThemeControls.ThemedPopupMenu) AcpThemeControls.attachedPopup(modelBtn);
                assertTrue(modelPopup.isScrollableMenu());
                assertTrue(modelPopup.getPreferredSize().height <= 340);
                final var secondItem = modelPopup.selectableItems().get(1);
                assertEquals("mistral/model-2", secondItem.secondaryLabel());
                assertEquals(AcpAgentIcons.icon("codex"), secondItem.getIcon());

                // Keyboard Down + Enter selects the highlighted second model and applies it.
                modelPopup.prepareForShow();
                modelPopup.moveHighlight(1);
                modelPopup.commitHighlighted();
                assertEquals(List.of("model", "mistral/model-2"), configUpdates.get());
                window.showConfigOptions(options);

                // Filtering narrows visible choices ("model-10".."model-15" plus "model-1"), then Down/Up/Enter
                // navigates only the filtered matches and commits the exact filtered choice.
                final JButton filterModelBtn = (JButton) component(window, "composerOptionButtons", java.util.Map.class)
                        .get("model");
                final var filterPopup =
                        (AcpThemeControls.ThemedPopupMenu) AcpThemeControls.attachedPopup(filterModelBtn);
                filterPopup.prepareForShow();
                final var filterInput = filterPopup.filterInput();
                filterInput.setText("model-1");
                // Filtered visible set: model-1 (index 0), model-10 (index 1), model-11 (index 2), ...
                // Invoke the filter field's InputMap/ActionMap bindings: Down twice -> model-11, Up once -> model-10,
                // Enter -> commit.
                for (int keyCode : List.of(KeyEvent.VK_DOWN, KeyEvent.VK_DOWN, KeyEvent.VK_UP, KeyEvent.VK_ENTER)) {
                    final Object actionKey = filterInput
                            .getInputMap(javax.swing.JComponent.WHEN_FOCUSED)
                            .get(KeyStroke.getKeyStroke(keyCode, 0));
                    assertTrue(actionKey != null);
                    filterInput.getActionMap().get(actionKey).actionPerformed(new ActionEvent(filterInput, 0, "key"));
                }
                assertEquals(List.of("model", "mistral/model-10"), configUpdates.get());
                window.showConfigOptions(options);

                // Filtering to a non-first subset ("Model 5") highlights model-5 and wraps cleanly on Up/Down.
                final JButton singleFilterBtn =
                        (JButton) component(window, "composerOptionButtons", java.util.Map.class)
                                .get("model");
                final var singleFilterPopup =
                        (AcpThemeControls.ThemedPopupMenu) AcpThemeControls.attachedPopup(singleFilterBtn);
                singleFilterPopup.prepareForShow();
                final var singleInput = singleFilterPopup.filterInput();
                singleInput.setText("Model 5");
                for (int keyCode : List.of(KeyEvent.VK_DOWN, KeyEvent.VK_ENTER)) {
                    final Object actionKey = singleInput
                            .getInputMap(javax.swing.JComponent.WHEN_FOCUSED)
                            .get(KeyStroke.getKeyStroke(keyCode, 0));
                    singleInput.getActionMap().get(actionKey).actionPerformed(new ActionEvent(singleInput, 0, "key"));
                }
                assertEquals(List.of("model", "mistral/model-5"), configUpdates.get());
                window.showConfigOptions(options);

                // Mouse press + release on a scrollable row also selects and applies it cleanly.
                final JButton refreshedModelBtn =
                        (JButton) component(window, "composerOptionButtons", java.util.Map.class)
                                .get("model");
                final var refreshedPopup =
                        (AcpThemeControls.ThemedPopupMenu) AcpThemeControls.attachedPopup(refreshedModelBtn);
                final var thirdItem = refreshedPopup.selectableItems().get(2);
                thirdItem.setSize(220, 30);
                thirdItem.dispatchEvent(new MouseEvent(
                        thirdItem,
                        MouseEvent.MOUSE_PRESSED,
                        System.currentTimeMillis(),
                        0,
                        10,
                        10,
                        1,
                        false,
                        MouseEvent.BUTTON1));
                thirdItem.dispatchEvent(new MouseEvent(
                        thirdItem,
                        MouseEvent.MOUSE_RELEASED,
                        System.currentTimeMillis(),
                        0,
                        10,
                        10,
                        1,
                        false,
                        MouseEvent.BUTTON1));
                assertEquals(List.of("model", "mistral/model-3"), configUpdates.get());
                window.showConfigOptions(options);

                assertEquals("Auto approve", permBtn.getText());
                ((JMenuItem) AcpThemeControls.attachedPopup(permBtn).getComponent(0)).doClick();
                assertEquals(AcpChatController.PermissionMode.ASK, selectedPermMode.get());
                assertEquals("Ask permissions", permBtn.getText());
                assertEquals(Boolean.TRUE, permBtn.getClientProperty(AcpComposerPanel.CARET_PROPERTY));
                ((JMenuItem) AcpThemeControls.attachedPopup(permBtn).getComponent(1)).doClick();
                assertEquals(AcpChatController.PermissionMode.AUTO, selectedPermMode.get());
                assertEquals("Auto approve", permBtn.getText());

                // Todo and TPS pills appear in composerTrack during/after generation.
                window.showPrompting();
                clock.addAndGet(300_000_000L);
                window.appendAgent("Generated reply chunk for speed meter");
                clock.addAndGet(500_000_000L);
                window.recordUsageTokens(40L);
                window.showPlan(List.of(
                        new AcpPlanTracker.Item("Inspect parameters", "", AcpPlanTracker.Status.COMPLETED),
                        new AcpPlanTracker.Item(
                                "Apply folders", "Applying folders", AcpPlanTracker.Status.IN_PROGRESS)));
                window.showPromptComplete("end_turn");

                final JButton todoPill = component(window, "todoPill", JButton.class);
                final JButton tpsPill = component(window, "tpsPill", JButton.class);
                assertTrue(todoPill.isVisible());
                assertTrue(todoPill.getText().contains("1/2"));
                assertTrue(todoPill.getText().contains("Applying folders"));
                assertTrue(tpsPill.isVisible());
                assertTrue(tpsPill.getText().endsWith("tok/s"));
                assertFalse(tpsPill.getText().contains(" tok · "));

                // User message panel centers text vertically inside its painted card bounds, with timestamp below.
                window.showAgentAndFront();
                window.appendUser("测试垂直居中");
                final JTextPane transcript = component(window, "transcript", JTextPane.class);
                transcript.setSize(600, 400);
                transcript.doLayout();
                try {
                    final String rendered = transcriptText(transcript);
                    assertTrue(
                            java.util.regex.Pattern.compile("\\d{4}/\\d{1,2}/\\d{1,2} \\d{2}:\\d{2}")
                                    .matcher(rendered)
                                    .find(),
                            "Expected numeric date + HH:mm timestamp in transcript");
                    final int userOffset = rendered.indexOf("测试垂直居中");
                    final var paraElem = transcript.getStyledDocument().getParagraphElement(userOffset);
                    assertEquals(StyleConstants.ALIGN_RIGHT, StyleConstants.getAlignment(paraElem.getAttributes()));
                    final var charBounds = transcript.modelToView2D(userOffset);
                    final var endBounds = transcript.modelToView2D(paraElem.getEndOffset() - 1);
                    final double cardTop = charBounds.getY() - 16.0 + 8.0;
                    final double cardBottom = endBounds.getMaxY() + 14.0 - 6.0;
                    final double topPad = charBounds.getY() - cardTop;
                    final double bottomPad = cardBottom - charBounds.getMaxY();
                    assertEquals(topPad, bottomPad, 1.0);

                    // Timestamp paragraph below user message is right-aligned and has no card background.
                    final var tsPara = transcript.getStyledDocument().getParagraphElement(paraElem.getEndOffset());
                    assertEquals(
                            Boolean.FALSE, tsPara.getAttributes().getAttribute(AcpTranscriptEditorKit.USER_BACKGROUND));
                    assertEquals(StyleConstants.ALIGN_RIGHT, StyleConstants.getAlignment(tsPara.getAttributes()));
                } catch (javax.swing.text.BadLocationException failure) {
                    throw new AssertionError(failure);
                }
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void permissionDialogClosesWhenRequestLifetimeEnds() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        var window = new java.util.concurrent.atomic.AtomicReference<AcpChatWindow>();
        SwingUtilities.invokeAndWait(() -> window.set(new AcpChatWindow(localization(), "pi", "", "")));
        var shown = new java.util.concurrent.CompletableFuture<javax.swing.JDialog>();
        java.awt.event.AWTEventListener events = event -> {
            if (event.getID() == java.awt.event.WindowEvent.WINDOW_OPENED
                    && event.getSource() instanceof javax.swing.JDialog dialog
                    && "turboism-acp.permission".equals(dialog.getName())) shown.complete(dialog);
        };
        java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(events, java.awt.AWTEvent.WINDOW_EVENT_MASK);
        var request = new AcpListener.PermissionRequest(
                "write", "edit", "tool", "review", new AcpClient.PermissionOptionSet("allow", null, "reject"));
        try {
            var result = java.util.concurrent.CompletableFuture.supplyAsync(
                    () -> window.get().requestPermission(request));
            var dialog = shown.get(3, java.util.concurrent.TimeUnit.SECONDS);
            request.cancellation().cancel();
            assertEquals(
                    AcpListener.PermissionDecision.CANCELLED, result.get(3, java.util.concurrent.TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(() -> assertFalse(dialog.isDisplayable()));
            assertEquals(AcpListener.PermissionDecision.CANCELLED, window.get().requestPermission(request));
        } finally {
            request.cancellation().cancel();
            java.awt.Toolkit.getDefaultToolkit().removeAWTEventListener(events);
            SwingUtilities.invokeAndWait(() -> window.get().dispose());
        }
    }

    @Test
    void promptRemainsInteractiveAcrossLifecycleStatesAndFocusesOnComposerClick() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        final var windowRef = new java.util.concurrent.atomic.AtomicReference<AcpChatWindow>();
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(localization(), "codex", "", "");
            windowRef.set(window);
            window.showAgentAndFront();
            final JTextArea prompt = component(window, "prompt", JTextArea.class);
            final JButton send = component(window, "send", JButton.class);

            assertTrue(prompt.isEnabled());
            assertTrue(prompt.isEditable());
            assertTrue(prompt.isFocusable());
            assertFalse(send.isEnabled());

            final java.awt.Container composerCard =
                    prompt.getParent().getParent().getParent();
            assertTrue(composerCard instanceof AcpComposerPanel);
            composerCard.dispatchEvent(new MouseEvent(
                    composerCard,
                    MouseEvent.MOUSE_PRESSED,
                    System.currentTimeMillis(),
                    0,
                    4,
                    4,
                    1,
                    false,
                    MouseEvent.BUTTON1));

            prompt.setText("Draft before connect");
            assertEquals("Draft before connect", prompt.getText());
            assertFalse(send.isEnabled());

            window.showConnecting("Codex");
            assertTrue(prompt.isEnabled());
            assertEquals("Draft before connect", prompt.getText());

            window.showConnected(AcpClient.AcpAgentInfo.UNKNOWN, List.of(), true, AcpClient.McpAttachment.NONE);
            assertTrue(prompt.isEnabled());
            assertTrue(send.isEnabled());

            window.showPrompting();
            assertTrue(prompt.isEnabled());
        });
        SwingUtilities.invokeAndWait(windowRef.get()::dispose);
    }

    @Test
    void toolImagesStayCollapsedUntilRequestedAndSupportCopyAndSaveAs() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        final var windowRef = new java.util.concurrent.atomic.AtomicReference<AcpChatWindow>();
        final var base = AcpAttachment.fromClipboard(
                new java.awt.image.BufferedImage(64, 48, java.awt.image.BufferedImage.TYPE_INT_RGB));
        final var toolAttachment = new AcpAttachment(
                "Tool image · 54d17d9c · reported: capture=c824 · doc=d1 · model=m1 · revision=1 · 64×48",
                base.mimeType(),
                base.uri(),
                base.data(),
                base.byteSize());
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(localization(), "codex", "", "");
            windowRef.set(window);
            window.clearTranscript();
            window.appendTool("54d17d9c", "Capture", "read", "completed");
            window.appendAttachment(toolAttachment, false);
            final JTextPane transcript = component(window, "transcript", JTextPane.class);
            assertTrue(transcriptText(transcript).contains("Tools: 1"));
            assertFalse(transcriptText(transcript).contains("Capture"));
            assertEquals(-1, firstImageOffset(transcript));
            toggleSummaryWithKeyboard(transcript);
            assertTrue(transcriptText(transcript).contains("Capture"));
            assertEquals(-1, firstImageOffset(transcript));
            toggleDisclosureWithKeyboard(transcript, "Capture");
        });
        try {
            awaitEdt(() -> firstImageOffset(component(windowRef.get(), "transcript", JTextPane.class)) >= 0);
            SwingUtilities.invokeAndWait(() -> {
                final AcpChatWindow window = windowRef.get();
                final JTextPane transcript = component(window, "transcript", JTextPane.class);
                assertFalse(transcriptText(transcript).contains("Tool image"));
                assertFalse(transcriptText(transcript).contains("reported:"));
                final AcpChatWindow.ImageSource source = window.imageAtOffset(firstImageOffset(transcript));
                assertTrue(source != null);
                assertEquals(toolAttachment.data(), source.attachment().data());
                final AcpThemeControls.ThemedPopupMenu menu = window.buildImageContextMenu(source);
                assertEquals(2, menu.selectableItems().size());
                assertEquals("Copy", menu.selectableItems().get(0).getText());
                assertEquals("Save As…", menu.selectableItems().get(1).getText());
                toggleDisclosureWithKeyboard(transcript, "Capture");
                assertEquals(-1, firstImageOffset(transcript));
            });
        } finally {
            SwingUtilities.invokeAndWait(windowRef.get()::dispose);
        }
    }

    private static int firstImageOffset(JTextPane transcript) {
        final var doc = transcript.getStyledDocument();
        for (int offset = 0; offset < doc.getLength(); offset++) {
            if (StyleConstants.getIcon(doc.getCharacterElement(offset).getAttributes()) != null) return offset;
        }
        return -1;
    }

    @Test
    void composerShowsLocalizedHintAndTodoPopoverPreservesSurfaceAndSemanticColors() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final String[] keys = {
                "CubismCommon.background",
                "CubismCommon.surface",
                "CubismCommon.foreground",
                "CubismCommon.mutedForeground",
                "CubismCommon.blue",
                "CubismCommon.green"
            };
            final java.util.Map<String, Object> previous = new java.util.HashMap<>();
            for (String key : keys) previous.put(key, javax.swing.UIManager.get(key));
            final Color bg = new Color(0xFCE8EC);
            final Color surface = new Color(0xFFFFFF);
            final Color fg = new Color(0x2B1D22);
            final Color muted = new Color(0x7D6770);
            final Color accent = new Color(0xC23D6E);
            final Color green = new Color(0x2E8B57);
            javax.swing.UIManager.put("CubismCommon.background", bg);
            javax.swing.UIManager.put("CubismCommon.surface", surface);
            javax.swing.UIManager.put("CubismCommon.foreground", fg);
            javax.swing.UIManager.put("CubismCommon.mutedForeground", muted);
            javax.swing.UIManager.put("CubismCommon.blue", accent);
            javax.swing.UIManager.put("CubismCommon.green", green);
            final AcpChatWindow window = new AcpChatWindow(localization(), "codex", "", "");
            try {
                final JTextArea prompt = component(window, "prompt", JTextArea.class);
                assertEquals(
                        localization().text("composer.message-hint"),
                        prompt.getClientProperty(AcpComposerPanel.PLACEHOLDER_PROPERTY));
                assertTrue(prompt.getText().isEmpty());

                window.showPlan(List.of(
                        new AcpPlanTracker.Item("Step 1", "", AcpPlanTracker.Status.COMPLETED),
                        new AcpPlanTracker.Item("Step 2", "Running step 2", AcpPlanTracker.Status.IN_PROGRESS),
                        new AcpPlanTracker.Item("Step 3", "", AcpPlanTracker.Status.PENDING)));
                final javax.swing.JPopupMenu popup = window.buildTodoPopover();
                AcpThemeControls.applyThemeTree(popup);
                assertTrue(popup.isOpaque());
                assertEquals(surface, popup.getBackground());
                final JPanel root = (JPanel) popup.getComponent(0);
                final javax.swing.JScrollPane scroll = (javax.swing.JScrollPane) root.getComponent(1);
                assertFalse(scroll.isOpaque());
                assertFalse(scroll.getViewport().isOpaque());
                final JPanel listPanel = (JPanel) scroll.getViewport().getView();
                assertFalse(listPanel.isOpaque());
                final JPanel row0 = (JPanel) listPanel.getComponent(0);
                final JPanel row1 = (JPanel) listPanel.getComponent(1);
                final JPanel row2 = (JPanel) listPanel.getComponent(2);
                assertEquals(green, ((javax.swing.JLabel) row0.getComponent(0)).getForeground());
                assertEquals(muted, ((javax.swing.JLabel) row0.getComponent(1)).getForeground());
                assertEquals(accent, ((javax.swing.JLabel) row1.getComponent(0)).getForeground());
                assertEquals(fg, ((javax.swing.JLabel) row1.getComponent(1)).getForeground());
                assertEquals(muted, ((javax.swing.JLabel) row2.getComponent(0)).getForeground());
            } finally {
                window.dispose();
                for (String key : keys) {
                    if (previous.get(key) == null)
                        javax.swing.UIManager.getDefaults().remove(key);
                    else javax.swing.UIManager.put(key, previous.get(key));
                }
            }
        });
    }

    @Test
    void questionDialogSupportsSingleMultiAndCustomAnswers() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final AcpQuestion.Request request = new AcpQuestion.Request(
                    "AskUserQuestion",
                    List.of(
                            new AcpQuestion.Item(
                                    "q1",
                                    "Axis",
                                    "Which axis?",
                                    List.of(
                                            new AcpQuestion.Option("AngleX", "Head yaw", ""),
                                            new AcpQuestion.Option("AngleY", "Head pitch", "")),
                                    false,
                                    true,
                                    false,
                                    false,
                                    ""),
                            new AcpQuestion.Item(
                                    "q2",
                                    "Parts",
                                    "Which parts?",
                                    List.of(
                                            new AcpQuestion.Option("Eyes", "Eye meshes", ""),
                                            new AcpQuestion.Option("Hair", "Hair strands", "")),
                                    true,
                                    true,
                                    false,
                                    false,
                                    "")));
            final AcpQuestionDialog.Session session = AcpQuestionDialog.createSessionForTest(localization(), request);
            final var card1 = session.cards.get(0);
            for (final javax.swing.JRadioButton radio : card1.radioButtons) {
                assertFalse(radio.isContentAreaFilled());
            }
            assertFalse(card1.otherRadio.isContentAreaFilled());
            for (final javax.swing.JCheckBox check : session.cards.get(1).checkBoxes) {
                assertFalse(check.isContentAreaFilled());
            }
            card1.otherRadio.setSelected(true);
            card1.customField.setText("AngleZ");
            assertTrue(session.next.isEnabled());
            session.next.doClick();
            assertTrue(session.back.isEnabled());
            final var card2 = session.cards.get(1);
            card2.checkBoxes.get(0).setSelected(true);
            card2.checkBoxes.get(1).setSelected(true);
            card2.customField.setText("Brows");
            assertTrue(session.submit.isEnabled());

            final AcpQuestion.Response response = session.collectResponse();
            assertFalse(response.cancelled());
            assertEquals(2, response.answers().size());
            assertEquals("AngleZ", response.answers().get(0).formattedText());
            assertEquals(List.of("Eyes", "Hair"), response.answers().get(1).selectedOptions());
            assertEquals("Brows", response.answers().get(1).customText());
        });
    }

    @Test
    void streamsMarkdownTablesInTranscriptWithCompactBordersAndTintedCode() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(localization(), "", "", "");
            try {
                window.clearTranscript();
                window.appendAgent("| 项 | 数值 |\n|---|---|\n");
                window.appendAgent("| `ParamEye` | **173** |\n\n完成");
                final JTextPane transcript = component(window, "transcript", JTextPane.class);
                final String text = transcriptText(transcript);
                final AcpMessageRenderer.TableGlyphs glyphs =
                        AcpMessageRenderer.tableGlyphs(transcript.getFont().getSize());
                assertTrue(text.contains(glyphs.topLeft()));
                assertTrue(text.contains("ParamEye"));
                assertTrue(text.contains("完成"));
                assertFalse(text.contains("|---|"));
                assertEquals(
                        0F,
                        StyleConstants.getSpaceBelow(transcript
                                .getStyledDocument()
                                .getParagraphElement(0)
                                .getAttributes()));
            } finally {
                window.dispose();
            }
        });
    }

    /**
     * Returns the transcript text exactly as the document stores it.
     *
     * <p>{@code JTextPane.getText()} rewrites each document newline to the platform separator, so a
     * Windows run produces two characters where a model offset counts one. Reading the document
     * keeps substring offsets and document offsets identical on every platform.</p>
     */
    private static String transcriptText(final JTextPane transcript) {
        final javax.swing.text.Document document = transcript.getStyledDocument();
        try {
            return document.getText(0, document.getLength());
        } catch (javax.swing.text.BadLocationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static void toggleSummaryWithKeyboard(final JTextPane transcript) {
        toggleDisclosureWithKeyboard(
                transcript, transcriptText(transcript).contains("Commands:") ? "Commands:" : "Tools:");
    }

    @Test
    void permissionAndTargetSdkButtonsNeverUsePersistentActiveModeBackground() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(localization(), "pi", "", "");
            try {
                window.bindExtendedControls(ignored -> {});
                window.bindTargetSdkControl(ignored -> {});
                window.showTargetSdk(AcpTargetSdk.SDK_5_0);
                final javax.swing.JButton permissionButton =
                        component(window, "composerPermissionMode", javax.swing.JButton.class);
                final var access = component(window, "projectAccess", ProjectAccessSwitch.class);
                final var accessRow = access.getParent();
                assertTrue(SwingUtilities.isDescendingFrom(permissionButton, accessRow));
                final javax.swing.JButton sdkButton = component(window, "composerTargetSdk", javax.swing.JButton.class);
                assertNotEquals(
                        Boolean.TRUE,
                        permissionButton.getClientProperty(AcpComposerPanel.ACTIVE_MODE_PROPERTY),
                        "Permission selector must not paint persistent active background");
                assertNotEquals(
                        Boolean.TRUE,
                        sdkButton.getClientProperty(AcpComposerPanel.ACTIVE_MODE_PROPERTY),
                        "Target SDK selector must not paint persistent active background");

                final AcpConfigOption agentPermission = new AcpConfigOption(
                        "permissions",
                        "Permissions",
                        "permission",
                        "",
                        "ask",
                        List.of(new AcpConfigOption.Choice("ask", "Ask")));
                window.showConnected(
                        AcpClient.AcpAgentInfo.UNKNOWN, List.of(agentPermission), false, AcpClient.McpAttachment.NONE);
                final var optionButtons = component(window, "composerOptionButtons", java.util.Map.class);
                final var agentPermissionButton = (javax.swing.JButton) optionButtons.get("permissions");
                org.junit.jupiter.api.Assertions.assertNotNull(agentPermissionButton);
                assertEquals("Auto approve", agentPermissionButton.getText());
                assertTrue(SwingUtilities.isDescendingFrom(agentPermissionButton, accessRow));
                assertFalse(SwingUtilities.isDescendingFrom(permissionButton, accessRow));
                accessRow.setSize(accessRow.getPreferredSize());
                accessRow.doLayout();
                assertTrue(agentPermissionButton.getParent().getX() >= access.getX() + access.getWidth());
                assertNotEquals(
                        Boolean.TRUE,
                        agentPermissionButton.getClientProperty(AcpComposerPanel.ACTIVE_MODE_PROPERTY),
                        "Agent permission override must not paint persistent active background");
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void clickingDropdownTriggerWhilePopupIsOpenClosesInsteadOfReopening() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        final var frameRef = new java.util.concurrent.atomic.AtomicReference<javax.swing.JFrame>();
        final var buttonRef = new java.util.concurrent.atomic.AtomicReference<javax.swing.JButton>();
        final var menuRef = new java.util.concurrent.atomic.AtomicReference<AcpThemeControls.ThemedPopupMenu>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                final javax.swing.JFrame frame = new javax.swing.JFrame("popup-toggle-test");
                final javax.swing.JButton button = new AcpComposerPanel.OptionButton("SDK 5.0");
                final AcpThemeControls.ThemedPopupMenu menu = new AcpThemeControls.ThemedPopupMenu();
                menu.addChoice("Auto", false, null, () -> {});
                menu.addChoice("SDK 5.0", true, null, () -> {});
                menu.finish();
                AcpThemeControls.attachPopup(button, menu);
                button.addActionListener(ignored -> AcpThemeControls.showPopup(button, menu));
                frame.getContentPane().add(button);
                frame.pack();
                frame.setVisible(true);
                frameRef.set(frame);
                buttonRef.set(button);
                menuRef.set(menu);
            });
            SwingUtilities.invokeAndWait(() -> {
                final javax.swing.JButton button = buttonRef.get();
                final AcpThemeControls.ThemedPopupMenu menu = menuRef.get();
                button.doClick();
                assertTrue(menu.isShowing(), "First click must open the dropdown");

                final var press = new java.awt.event.MouseEvent(
                        button,
                        java.awt.event.MouseEvent.MOUSE_PRESSED,
                        System.currentTimeMillis(),
                        java.awt.event.InputEvent.BUTTON1_DOWN_MASK,
                        button.getWidth() / 2,
                        button.getHeight() / 2,
                        1,
                        false,
                        java.awt.event.MouseEvent.BUTTON1);
                java.awt.Toolkit.getDefaultToolkit().getSystemEventQueue().postEvent(press);
            });
            SwingUtilities.invokeAndWait(() -> {
                final javax.swing.JButton button = buttonRef.get();
                final AcpThemeControls.ThemedPopupMenu menu = menuRef.get();
                final var release = new java.awt.event.MouseEvent(
                        button,
                        java.awt.event.MouseEvent.MOUSE_RELEASED,
                        System.currentTimeMillis(),
                        0,
                        button.getWidth() / 2,
                        button.getHeight() / 2,
                        1,
                        false,
                        java.awt.event.MouseEvent.BUTTON1);
                java.awt.Toolkit.getDefaultToolkit().getSystemEventQueue().postEvent(release);
            });
            SwingUtilities.invokeAndWait(() -> {
                final javax.swing.JButton button = buttonRef.get();
                final AcpThemeControls.ThemedPopupMenu menu = menuRef.get();
                assertFalse(menu.isShowing(), "Second click on trigger must close the open dropdown");
                button.doClick();
                assertTrue(menu.isShowing(), "Subsequent click must open the dropdown again");
                menu.setVisible(false);
            });
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                if (frameRef.get() != null) frameRef.get().dispose();
            });
        }
    }

    @Test
    void modelThinkingAndPermissionControlsStayEnabledWhilePrompting() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(localization(), "", "", "");
            try {
                final java.util.concurrent.atomic.AtomicReference<List<String>> requestedConfig =
                        new java.util.concurrent.atomic.AtomicReference<>();
                final java.util.concurrent.atomic.AtomicReference<AcpChatController.PermissionMode> requestedPerm =
                        new java.util.concurrent.atomic.AtomicReference<>();
                window.bind(
                        () -> {},
                        ignored -> {},
                        () -> {},
                        (id, value) -> requestedConfig.set(List.of(id, value)),
                        () -> {},
                        ignored -> {},
                        () -> {},
                        () -> {},
                        ignored -> {},
                        () -> {},
                        () -> {},
                        () -> {});
                window.bindExtendedControls(requestedPerm::set);
                final List<AcpConfigOption> options = List.of(
                        new AcpConfigOption(
                                "model",
                                "Model",
                                "model",
                                "",
                                "model-a",
                                List.of(
                                        new AcpConfigOption.Choice("model-a", "Model A"),
                                        new AcpConfigOption.Choice("model-b", "Model B"))),
                        new AcpConfigOption(
                                "thinking",
                                "Thinking",
                                "thought_level",
                                "",
                                "medium",
                                List.of(
                                        new AcpConfigOption.Choice("medium", "Medium"),
                                        new AcpConfigOption.Choice("high", "High"))));
                window.showConnected(AcpClient.AcpAgentInfo.UNKNOWN, options, false, AcpClient.McpAttachment.NONE);
                window.showPrompting();

                final var buttons = component(window, "composerOptionButtons", java.util.Map.class);
                final JButton agent = component(window, "composerAgent", JButton.class);
                final JButton model = (JButton) buttons.get("model");
                final JButton thinking = (JButton) buttons.get("thinking");
                final JButton permission = component(window, "composerPermissionMode", JButton.class);
                final JButton cancel = component(window, "cancel", JButton.class);
                final JButton send = component(window, "send", JButton.class);

                assertFalse(agent.isEnabled());
                assertTrue(model.isEnabled());
                assertTrue(thinking.isEnabled());
                assertTrue(permission.isEnabled());
                assertTrue(cancel.isEnabled());

                ((JMenuItem) AcpThemeControls.attachedPopup(permission).getComponent(1)).doClick();
                assertEquals(AcpChatController.PermissionMode.AUTO, requestedPerm.get());

                ((JMenuItem) AcpThemeControls.attachedPopup(model).getComponent(1)).doClick();
                assertEquals(List.of("model", "model-b"), requestedConfig.get());
                assertFalse(model.isEnabled());

                window.showConfigFailure("model", options);
                assertTrue(((JButton) buttons.get("model")).isEnabled());
                assertTrue(cancel.isEnabled(), "Mid-turn config failure must preserve the active turn");
                assertFalse(send.isEnabled());
                window.showConfigOptions(List.of(new AcpConfigOption(
                        "mode",
                        "Mode",
                        "mode",
                        "",
                        "default",
                        List.of(
                                new AcpConfigOption.Choice("accept-edits", "Accept edits"),
                                new AcpConfigOption.Choice("plan", "Plan")))));
                assertEquals(
                        component(window, "approvalOptions", JPanel.class),
                        ((JButton) buttons.get("mode")).getParent());
            } finally {
                window.dispose();
            }
        });
    }

    private static void toggleDisclosureWithKeyboard(final JTextPane transcript, final String label) {
        transcript.setCaretPosition(transcriptText(transcript).indexOf(label));
        final Object key = transcript.getInputMap().get(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0));
        transcript.getActionMap().get(key).actionPerformed(new ActionEvent(transcript, 0, "toggle"));
    }

    private static int countLabelsContaining(final java.awt.Container container, final String snippet) {
        int count = 0;
        for (java.awt.Component child : container.getComponents()) {
            if (child instanceof javax.swing.JLabel label
                    && label.getText() != null
                    && label.getText().contains(snippet)) {
                count++;
            } else if (child instanceof java.awt.Container nested) {
                count += countLabelsContaining(nested, snippet);
            }
        }
        return count;
    }

    @Test
    void showConnectedLogsSingleConciseAgentLineAndWrapsFrameWithShadowShell() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final var window = new AcpChatWindow(localization(), "pi", "", "");
            try {
                final var frame = component(window, "agentFrame", javax.swing.JFrame.class);
                assertTrue(frame.getContentPane() instanceof AcpWindowShadow);
                final var shadow = (AcpWindowShadow) frame.getContentPane();
                shadow.setMaximized(true);
                assertEquals(new java.awt.Insets(0, 0, 0, 0), shadow.getInsets());
                shadow.setMaximized(false);
                assertTrue(shadow.getInsets().bottom > 0);

                window.clearTranscript();
                window.showConnected(
                        new AcpClient.AcpAgentInfo("pi", "Pi", "native"),
                        List.of(),
                        true,
                        AcpClient.McpAttachment.STDIO);
                final var transcript = component(window, "transcript", JTextPane.class);
                assertEquals("Connected to Pi", transcriptText(transcript).strip());
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void paintsRotatingDotsLeftOfRunningToolSummaryAndStopsWhenFinished() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        final var clock = new java.util.concurrent.atomic.AtomicLong(0L);
        final Boolean previousReduceMotion = null;
        AcpMotion.setReduceMotionOverride(false);
        try {
            SwingUtilities.invokeAndWait(() -> {
                for (Field field : AcpChatWindow.class.getDeclaredFields()) {
                    assertFalse(
                            javax.swing.Timer.class.isAssignableFrom(field.getType()),
                            "AcpChatWindow must not own a Swing Timer: " + field.getName());
                }
                final AcpChatWindow window = new AcpChatWindow(localization(), "", "", "", clock::get);
                try {
                    final JTextPane transcript = component(window, "transcript", JTextPane.class);

                    window.appendThinking("Analyzing");
                    assertEquals(0, component(window, "runningToolCount", Integer.class));
                    final var doc = transcript.getStyledDocument();
                    assertEquals(
                            null,
                            doc.getParagraphElement(0)
                                    .getAttributes()
                                    .getAttribute(AcpTranscriptEditorKit.ACTIVITY_SPINNER_COLOR));

                    window.appendTool("t-fail", "Broken step", "read", "failed");
                    window.appendTool("t-run", "Active step", "read", "in_progress");
                    assertEquals(1, component(window, "runningToolCount", Integer.class));
                    final String text = transcriptText(transcript);
                    final int summaryOffset = text.indexOf("Tools: 2");
                    assertTrue(summaryOffset >= 0);
                    final Object spinnerColor = doc.getParagraphElement(summaryOffset)
                            .getAttributes()
                            .getAttribute(AcpTranscriptEditorKit.ACTIVITY_SPINNER_COLOR);
                    assertEquals(AcpChatTheme.error(), spinnerColor);

                    toggleDisclosureWithKeyboard(transcript, "Tools: 2");
                    final int childOffset = transcriptText(transcript).indexOf("Active step");
                    assertTrue(childOffset > summaryOffset);
                    assertEquals(
                            null,
                            doc.getParagraphElement(childOffset)
                                    .getAttributes()
                                    .getAttribute(AcpTranscriptEditorKit.ACTIVITY_SPINNER_COLOR));
                    assertEquals(
                            AcpIcons.ToolStatus.RUNNING,
                            doc.getParagraphElement(childOffset)
                                    .getAttributes()
                                    .getAttribute(AcpTranscriptEditorKit.TOOL_STATUS_ICON));

                    transcript.setSize(520, 240);
                    transcript.doLayout();
                    final java.awt.geom.Rectangle2D lineShape;
                    try {
                        lineShape = transcript.modelToView2D(summaryOffset);
                    } catch (javax.swing.text.BadLocationException failure) {
                        throw new AssertionError(failure);
                    }
                    assertTrue(lineShape != null);
                    final int textLeft = (int) Math.floor(lineShape.getX());
                    final int gutterTop = Math.max(0, (int) Math.floor(lineShape.getY()) - 2);
                    final int gutterBottom = Math.min(240, (int) Math.ceil(lineShape.getMaxY()) + 2);

                    final var frameA =
                            new java.awt.image.BufferedImage(520, 240, java.awt.image.BufferedImage.TYPE_INT_ARGB);
                    final var gA = frameA.createGraphics();
                    transcript.paint(gA);
                    gA.dispose();

                    // Advancing the clock without a tool event must not mutate the spinner phase.
                    clock.set(250_000_000L);
                    final var frameIdle =
                            new java.awt.image.BufferedImage(520, 240, java.awt.image.BufferedImage.TYPE_INT_ARGB);
                    final var gIdle = frameIdle.createGraphics();
                    transcript.paint(gIdle);
                    gIdle.dispose();
                    for (int y = gutterTop; y < gutterBottom; y++) {
                        for (int x = 0; x < Math.max(0, textLeft - 2); x++) {
                            assertEquals(frameA.getRGB(x, y), frameIdle.getRGB(x, y));
                        }
                    }

                    // A streaming tool update advances the event-driven spinner phase.
                    window.updateTool("t-run", "in_progress", "progress chunk");
                    final var frameB =
                            new java.awt.image.BufferedImage(520, 240, java.awt.image.BufferedImage.TYPE_INT_ARGB);
                    final var gB = frameB.createGraphics();
                    transcript.paint(gB);
                    gB.dispose();

                    int bgRgb = transcript.getBackground().getRGB();
                    int nonBgCount = 0;
                    int changedCount = 0;
                    for (int y = gutterTop; y < gutterBottom; y++) {
                        for (int x = 0; x < Math.max(0, textLeft - 2); x++) {
                            final int a = frameA.getRGB(x, y);
                            final int b = frameB.getRGB(x, y);
                            if (a != bgRgb) nonBgCount++;
                            if (a != b) changedCount++;
                        }
                    }
                    assertTrue(nonBgCount > 0, "Expected spinner dots left of Tools summary");
                    assertTrue(changedCount > 0, "Expected spinner dots to advance on tool progress events");

                    AcpMotion.setReduceMotionOverride(true);
                    window.updateTool("t-run", "in_progress", "still running 1");
                    final var frameReducedA =
                            new java.awt.image.BufferedImage(520, 240, java.awt.image.BufferedImage.TYPE_INT_ARGB);
                    final var gRA = frameReducedA.createGraphics();
                    transcript.paint(gRA);
                    gRA.dispose();
                    window.updateTool("t-run", "in_progress", "still running 2");
                    final var frameReducedB =
                            new java.awt.image.BufferedImage(520, 240, java.awt.image.BufferedImage.TYPE_INT_ARGB);
                    final var gRB = frameReducedB.createGraphics();
                    transcript.paint(gRB);
                    gRB.dispose();
                    for (int y = gutterTop; y < gutterBottom; y++) {
                        for (int x = 0; x < Math.max(0, textLeft - 2); x++) {
                            assertEquals(frameReducedA.getRGB(x, y), frameReducedB.getRGB(x, y));
                        }
                    }

                    AcpMotion.setReduceMotionOverride(false);
                    window.updateTool("t-run", "completed", "done");
                    assertEquals(0, component(window, "runningToolCount", Integer.class));
                    assertEquals(
                            null,
                            doc.getParagraphElement(summaryOffset)
                                    .getAttributes()
                                    .getAttribute(AcpTranscriptEditorKit.ACTIVITY_SPINNER_COLOR));
                    final int completedChildOffset = transcriptText(transcript).indexOf("Active step");
                    assertTrue(completedChildOffset > summaryOffset);
                    assertEquals(
                            AcpIcons.ToolStatus.COMPLETED,
                            doc.getParagraphElement(completedChildOffset)
                                    .getAttributes()
                                    .getAttribute(AcpTranscriptEditorKit.TOOL_STATUS_ICON));
                } finally {
                    window.dispose();
                }
            });
        } finally {
            AcpMotion.setReduceMotionOverride(previousReduceMotion);
        }
    }

    @Test
    void eventDrivenToolUpdatesUseBoundedLocalRepaintAndSafeRunningCounts() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        AcpMotion.setReduceMotionOverride(false);
        try {
            SwingUtilities.invokeAndWait(() -> {
                final AcpChatWindow window = new AcpChatWindow(localization(), "", "", "");
                final javax.swing.RepaintManager previousManager = javax.swing.RepaintManager.currentManager(null);
                try {
                    final javax.swing.JFrame frame = component(window, "agentFrame", javax.swing.JFrame.class);
                    final JTextPane transcript = component(window, "transcript", JTextPane.class);
                    for (int index = 0; index < 12; index++) {
                        window.appendUser("Line " + index + " filler paragraph for transcript height.");
                        window.appendAgent("Reply " + index + " filler paragraph for transcript height.");
                    }
                    window.appendTool("t-1", "First tool", "read", "pending");
                    window.appendTool("t-2", "Second tool", "read", "in_progress");
                    assertEquals(2, component(window, "runningToolCount", Integer.class));

                    frame.setSize(720, 480);
                    frame.setVisible(true);
                    frame.validate();
                    transcript.doLayout();
                    try {
                        transcript.modelToView2D(transcript.getDocument().getLength());
                    } catch (javax.swing.text.BadLocationException failure) {
                        throw new AssertionError(failure);
                    }

                    final java.util.List<java.awt.Rectangle> dirtyRegions = new java.util.ArrayList<>();
                    javax.swing.RepaintManager.setCurrentManager(new javax.swing.RepaintManager() {
                        @Override
                        public void addDirtyRegion(
                                final javax.swing.JComponent component,
                                final int x,
                                final int y,
                                final int w,
                                final int h) {
                            if (component == transcript && w > 0 && h > 0) {
                                dirtyRegions.add(new java.awt.Rectangle(x, y, w, h));
                            }
                            super.addDirtyRegion(component, x, y, w, h);
                        }
                    });

                    // Collapsed summary text is unchanged; update must trigger only a bounded local repaint.
                    window.updateTool("t-1", "in_progress", "streaming chunk 1");
                    assertEquals(2, component(window, "runningToolCount", Integer.class));
                    assertFalse(dirtyRegions.isEmpty(), "Expected local repaint for collapsed running summary");
                    for (java.awt.Rectangle region : dirtyRegions) {
                        assertTrue(
                                region.height < transcript.getHeight(),
                                "Expected bounded local repaint height < "
                                        + transcript.getHeight()
                                        + " but got "
                                        + region
                                        + " (all="
                                        + dirtyRegions
                                        + ")");
                    }
                    window.updateToolInput("t-2", "{\"path\":\"model.moc3\"}");
                    assertEquals(2, component(window, "runningToolCount", Integer.class));

                    // Rapid state toggles and duplicate completions while hidden must never underflow.
                    frame.setVisible(false);
                    window.updateTool("t-1", "completed", "done 1");
                    assertEquals(1, component(window, "runningToolCount", Integer.class));
                    window.updateTool("t-1", "completed", "duplicate completion");
                    assertEquals(1, component(window, "runningToolCount", Integer.class));
                    window.updateTool("t-2", "failed", "boom");
                    assertEquals(0, component(window, "runningToolCount", Integer.class));
                    window.updateTool("t-2", "completed", "late completion");
                    assertEquals(0, component(window, "runningToolCount", Integer.class));

                    // Disposing while a tool is running resets count and ignores subsequent completion events.
                    window.appendTool("t-3", "Third tool", "read", "in_progress");
                    assertEquals(1, component(window, "runningToolCount", Integer.class));
                    window.dispose();
                    assertEquals(0, component(window, "runningToolCount", Integer.class));
                    window.updateTool("t-3", "completed", "after dispose");
                    assertEquals(0, component(window, "runningToolCount", Integer.class));
                } finally {
                    javax.swing.RepaintManager.setCurrentManager(previousManager);
                    window.dispose();
                }
            });
        } finally {
            AcpMotion.setReduceMotionOverride(null);
        }
    }

    @Test
    void statusDotSwitchesVisuallyWithoutTimersAndSkipsHiddenSettingsRepaints() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        AcpMotion.setReduceMotionOverride(false);
        try {
            SwingUtilities.invokeAndWait(() -> {
                final AcpChatWindow window = new AcpChatWindow(localization(), "", "", "");
                final javax.swing.RepaintManager previousManager = javax.swing.RepaintManager.currentManager(null);
                try {
                    final javax.swing.JFrame agentFrame = component(window, "agentFrame", javax.swing.JFrame.class);
                    final javax.swing.JFrame settingsFrame =
                            component(window, "settingsFrame", javax.swing.JFrame.class);
                    final AcpStatusDotLabel connectionDot = component(window, "connectionDot", AcpStatusDotLabel.class);
                    final AcpStatusDotLabel settingsDot =
                            component(window, "settingsConnectionDot", AcpStatusDotLabel.class);

                    // Lay out settingsFrame then keep it hidden so settingsDot has non-zero bounds while !isShowing().
                    settingsFrame.setSize(640, 480);
                    settingsFrame.doLayout();
                    settingsFrame.setVisible(false);

                    agentFrame.setSize(720, 480);
                    agentFrame.setVisible(true);
                    agentFrame.validate();

                    final java.awt.Dimension initialSize = connectionDot.getPreferredSize();
                    final java.awt.Dimension initialSettingsSize = settingsDot.getPreferredSize();

                    final java.util.List<java.awt.Rectangle> mainDotDirty = new java.util.ArrayList<>();
                    final java.util.List<java.awt.Rectangle> hiddenSettingsDotDirty = new java.util.ArrayList<>();
                    javax.swing.RepaintManager.setCurrentManager(new javax.swing.RepaintManager() {
                        @Override
                        public void addDirtyRegion(
                                final javax.swing.JComponent component,
                                final int x,
                                final int y,
                                final int w,
                                final int h) {
                            if (component == connectionDot && w > 0 && h > 0) {
                                mainDotDirty.add(new java.awt.Rectangle(x, y, w, h));
                            } else if (component == settingsDot && w > 0 && h > 0) {
                                hiddenSettingsDotDirty.add(new java.awt.Rectangle(x, y, w, h));
                            }
                            super.addDirtyRegion(component, x, y, w, h);
                        }
                    });

                    window.showConnected(
                            AcpClient.AcpAgentInfo.UNKNOWN, List.of(), false, AcpClient.McpAttachment.NONE);
                    assertFalse(component(connectionDot, "pulsing", Boolean.class));
                    assertFalse(component(settingsDot, "pulsing", Boolean.class));
                    assertEquals("●", connectionDot.getText());
                    assertEquals("●", settingsDot.getText());
                    final java.awt.image.BufferedImage idleImage = renderStatusDot(connectionDot);

                    mainDotDirty.clear();
                    hiddenSettingsDotDirty.clear();

                    window.showPrompting();
                    assertTrue(component(connectionDot, "pulsing", Boolean.class));
                    assertTrue(component(settingsDot, "pulsing", Boolean.class));
                    assertEquals(AcpChatTheme.success(), connectionDot.getForeground());
                    assertEquals(AcpChatTheme.success(), settingsDot.getForeground());
                    assertEquals(initialSize, connectionDot.getPreferredSize());
                    assertEquals(initialSettingsSize, settingsDot.getPreferredSize());
                    assertFalse(mainDotDirty.isEmpty(), "Visible connectionDot should repaint on running transition");
                    assertTrue(
                            hiddenSettingsDotDirty.isEmpty(),
                            "Hidden settingsConnectionDot must not schedule repaints while settingsFrame is closed");

                    final java.awt.image.BufferedImage activeImage = renderStatusDot(connectionDot);
                    assertFalse(
                            imagesEqual(idleImage, activeImage),
                            "Running status dot must be visually distinct from idle static dot");

                    // Streaming appends keep working state without changing preferred size or repainting hidden dot.
                    window.appendAgent("Streaming update");
                    assertTrue(component(connectionDot, "pulsing", Boolean.class));
                    assertEquals(initialSize, connectionDot.getPreferredSize());
                    assertTrue(hiddenSettingsDotDirty.isEmpty());

                    // Completed and failed states update both dots while still suppressing hidden settings repaints.
                    window.showPromptComplete("end_turn");
                    assertFalse(component(connectionDot, "pulsing", Boolean.class));
                    assertFalse(component(settingsDot, "pulsing", Boolean.class));
                    assertEquals(AcpChatTheme.success(), connectionDot.getForeground());
                    assertEquals(AcpChatTheme.success(), settingsDot.getForeground());

                    window.showPrompting();
                    window.showSessionFailure("status.prompt-failed", "network down");
                    assertFalse(component(connectionDot, "pulsing", Boolean.class));
                    assertFalse(component(settingsDot, "pulsing", Boolean.class));
                    assertEquals(AcpChatTheme.error(), connectionDot.getForeground());
                    assertEquals(AcpChatTheme.error(), settingsDot.getForeground());
                    assertEquals("●", connectionDot.getText());
                    assertEquals("●", settingsDot.getText());
                    assertTrue(
                            hiddenSettingsDotDirty.isEmpty(),
                            "Hidden settingsConnectionDot must remain free of repaints across all transitions");
                } finally {
                    javax.swing.RepaintManager.setCurrentManager(previousManager);
                    window.dispose();
                }
            });
        } finally {
            AcpMotion.setReduceMotionOverride(null);
        }
    }

    @Test
    void streamingAppendAgentRendersImmediatelyWithoutFullTranscriptRepaint() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        AcpMotion.setReduceMotionOverride(false);
        try {
            SwingUtilities.invokeAndWait(() -> {
                final AcpChatWindow window = new AcpChatWindow(localization(), "", "", "");
                final javax.swing.RepaintManager previousManager = javax.swing.RepaintManager.currentManager(null);
                try {
                    final javax.swing.JFrame frame = component(window, "agentFrame", javax.swing.JFrame.class);
                    final JTextPane transcript = component(window, "transcript", JTextPane.class);
                    for (int index = 0; index < 14; index++) {
                        window.appendUser("Prompt " + index + " filler paragraph for transcript height.");
                        window.appendAgent("Response " + index + " filler paragraph for transcript height.");
                    }
                    window.appendUser("Latest question");
                    window.showPrompting();

                    frame.setSize(720, 480);
                    frame.setVisible(true);
                    frame.validate();
                    transcript.doLayout();

                    final java.util.List<java.awt.Rectangle> dirtyRegions = new java.util.ArrayList<>();
                    javax.swing.RepaintManager.setCurrentManager(new javax.swing.RepaintManager() {
                        @Override
                        public void addDirtyRegion(
                                final javax.swing.JComponent component,
                                final int x,
                                final int y,
                                final int w,
                                final int h) {
                            if (component == transcript && w > 0 && h > 0) {
                                dirtyRegions.add(new java.awt.Rectangle(x, y, w, h));
                            }
                            super.addDirtyRegion(component, x, y, w, h);
                        }
                    });

                    window.appendAgent("Immediate chunk ");
                    window.appendAgent("with **bold** and `code`");

                    final String rendered = transcriptText(transcript);
                    assertTrue(rendered.contains("Immediate chunk with bold and code"));
                    for (java.awt.Rectangle region : dirtyRegions) {
                        assertTrue(
                                region.height < transcript.getHeight(),
                                "Streaming appendAgent must not trigger full transcript repaint (height="
                                        + transcript.getHeight()
                                        + ", region="
                                        + region
                                        + ")");
                    }
                } finally {
                    javax.swing.RepaintManager.setCurrentManager(previousManager);
                    window.dispose();
                }
            });
        } finally {
            AcpMotion.setReduceMotionOverride(null);
        }
    }

    private static java.awt.image.BufferedImage renderStatusDot(final AcpStatusDotLabel dot) {
        final int width = Math.max(12, dot.getWidth());
        final int height = Math.max(16, dot.getHeight());
        dot.setSize(width, height);
        final var image = new java.awt.image.BufferedImage(width, height, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        final var graphics = image.createGraphics();
        try {
            dot.paint(graphics);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    private static boolean imagesEqual(
            final java.awt.image.BufferedImage first, final java.awt.image.BufferedImage second) {
        if (first.getWidth() != second.getWidth() || first.getHeight() != second.getHeight()) {
            return false;
        }
        for (int y = 0; y < first.getHeight(); y++) {
            for (int x = 0; x < first.getWidth(); x++) {
                if (first.getRGB(x, y) != second.getRGB(x, y)) {
                    return false;
                }
            }
        }
        return true;
    }

    @Test
    void appendsElapsedReplyDurationToLatestAgentFooterWhenTurnFinishes() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        final var clock = new java.util.concurrent.atomic.AtomicLong(1_000_000_000L);
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(localization(), "pi", "", "", clock::get);
            try {
                final JTextPane transcript = component(window, "transcript", JTextPane.class);
                window.appendUser("First question");
                window.showPrompting();
                clock.addAndGet(12_400_000_000L);
                window.appendAgent("First reply");
                window.showPromptComplete("end_turn");
                assertTrue(transcriptText(transcript).contains(" · 12.4s\n"));

                window.appendUser("Long question");
                window.showPrompting();
                clock.addAndGet(119_600_000_000L);
                window.appendAgent("Long reply");
                window.showPromptComplete("end_turn");
                final String longText = transcriptText(transcript);
                assertTrue(longText.contains(" · 2m00s\n"));
                assertFalse(longText.contains("1m60s"));

                window.appendUser("Idle question");
                window.appendAgent("Idle reply");
                window.showPromptComplete("end_turn");
                final String finalText = transcriptText(transcript);
                final int idleLineEnd =
                        finalText.indexOf('\n', finalText.indexOf("Idle reply") + "Idle reply".length());
                final String idleFooter = finalText.substring(idleLineEnd + 1).strip();
                assertFalse(idleFooter.endsWith("ms") || idleFooter.endsWith("s"));
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void showsAndUpdatesTargetProjectInTitleBar() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(localization(), "pi", "", "");
            try {
                final AcpTitleBar titleBar = component(window, "titleBar", AcpTitleBar.class);
                final javax.swing.JLabel projectLabel = (javax.swing.JLabel)
                        ((java.awt.BorderLayout) titleBar.getLayout()).getLayoutComponent(java.awt.BorderLayout.CENTER);
                assertEquals("turboism-acp.active-project", projectLabel.getName());
                assertEquals("", projectLabel.getText());
                assertEquals(null, projectLabel.getToolTipText());

                window.showActiveProject("l2d-single-automesh.cmo3");
                assertEquals("Project: l2d-single-automesh.cmo3", projectLabel.getText());
                assertEquals("Project: l2d-single-automesh.cmo3", projectLabel.getToolTipText());

                window.showActiveProject("L2D-Single\n.cmo3");
                assertEquals("Project: L2D-Single .cmo3", projectLabel.getText());

                window.showActiveProject("   ");
                assertEquals("", projectLabel.getText());
                assertEquals(null, projectLabel.getToolTipText());
            } finally {
                window.dispose();
            }
        });
    }

    private static void moveMouse(final java.awt.Component target, final int x, final int y) {
        target.dispatchEvent(mouseEvent(target, java.awt.event.MouseEvent.MOUSE_MOVED, x, y, x, y));
    }

    private static void dragMouse(
            final java.awt.Component target, final int x, final int y, final int dx, final int dy) {
        final int screenX = x + DRAG_SCREEN_OFFSET;
        final int screenY = y + DRAG_SCREEN_OFFSET;
        target.dispatchEvent(mouseEvent(target, java.awt.event.MouseEvent.MOUSE_PRESSED, x, y, screenX, screenY));
        target.dispatchEvent(mouseEvent(
                target, java.awt.event.MouseEvent.MOUSE_DRAGGED, x + dx, y + dy, screenX + dx, screenY + dy));
        target.dispatchEvent(mouseEvent(
                target, java.awt.event.MouseEvent.MOUSE_RELEASED, x + dx, y + dy, screenX + dx, screenY + dy));
    }

    private static java.awt.event.MouseEvent mouseEvent(
            final java.awt.Component source,
            final int id,
            final int x,
            final int y,
            final int screenX,
            final int screenY) {
        return new java.awt.event.MouseEvent(
                source,
                id,
                System.currentTimeMillis(),
                id == java.awt.event.MouseEvent.MOUSE_RELEASED ? 0 : java.awt.event.InputEvent.BUTTON1_DOWN_MASK,
                x,
                y,
                1,
                false,
                java.awt.event.MouseEvent.BUTTON1) {
            @Override
            public int getXOnScreen() {
                return screenX;
            }

            @Override
            public int getYOnScreen() {
                return screenY;
            }

            @Override
            public java.awt.Point getLocationOnScreen() {
                return new java.awt.Point(screenX, screenY);
            }
        };
    }

    private static <T> T component(final Object target, final String name, final Class<T> type) {
        try {
            final Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return type.cast(field.get(target));
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static PluginLocalization localization() {
        final ResourceBundle bundle = ResourceBundle.getBundle("META-INF/turboism/i18n/messages", Locale.ENGLISH);
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return Locale.ENGLISH;
            }

            @Override
            public String text(final String key) {
                return bundle.getString(key);
            }

            @Override
            public String format(final String key, final Object... args) {
                return new MessageFormat(text(key), locale()).format(args);
            }

            @Override
            public boolean contains(final String key) {
                return bundle.containsKey(key);
            }
        };
    }
}
