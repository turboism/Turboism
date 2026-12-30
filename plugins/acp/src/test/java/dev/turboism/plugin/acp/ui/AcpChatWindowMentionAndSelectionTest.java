package dev.turboism.plugin.acp.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import dev.turboism.plugin.acp.support.AcpAttachment;
import dev.turboism.plugin.acp.support.AcpModelEntityIndex.EntityKind;
import dev.turboism.plugin.acp.support.AcpModelEntityIndex.ModelEntity;
import dev.turboism.plugin.acp.support.AcpModelEntityIndex.ModelEntitySnapshot;
import dev.turboism.plugin.acp.support.AcpModelEntityIndex.ModelEntityStatus;
import dev.turboism.plugin.acp.support.AcpSelectionContext;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.awt.GraphicsEnvironment;
import java.awt.event.InputMethodEvent;
import java.awt.event.KeyEvent;
import java.text.AttributedString;
import java.text.MessageFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JButton;
import javax.swing.JLayeredPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

final class AcpChatWindowMentionAndSelectionTest {

    @Test
    void dualModeSlashAndMentionCompletionRespectsImeGuardAndInsertsCanonicalEntityId() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        final var windowRef = new java.util.concurrent.atomic.AtomicReference<AcpChatWindow>();
        final AtomicInteger refreshCalls = new AtomicInteger();
        try {
            SwingUtilities.invokeAndWait(() -> {
                final AcpChatWindow window = new AcpChatWindow(localization(), "codex", "", "");
                windowRef.set(window);
                final ModelEntitySnapshot snapshot = new ModelEntitySnapshot(
                        List.of(
                                new ModelEntity("ArtMeshHair", "Hair Front", EntityKind.ART_MESH, "PartHead"),
                                new ModelEntity("ParamAngleX", "Angle X", EntityKind.PARAMETER, "Head")),
                        ModelEntityStatus.AVAILABLE);
                window.modelContext().bindModelEntityRefresh(refreshCalls::incrementAndGet);
                window.showCommands(List.of("review"), false);
                window.modelContext().showModelEntities(snapshot);
                window.agentFrame.setSize(960, 680);
                window.agentFrame.setVisible(true);
                window.agentFrame.toFront();
                window.agentFrame.validate();
                window.prompt.requestFocus();
            });
            final AcpChatWindow window = windowRef.get();
            final var focused = new java.util.concurrent.atomic.AtomicBoolean();
            for (int attempt = 0; attempt < 50 && !focused.get(); attempt++) {
                SwingUtilities.invokeAndWait(() -> {
                    if (!window.prompt.isFocusOwner()) {
                        window.prompt.requestFocus();
                    }
                    focused.set(window.prompt.isFocusOwner());
                });
                if (!focused.get()) {
                    Thread.sleep(20L);
                }
            }
            assertTrue(focused.get(), "prompt should acquire focus under Xvfb");

            SwingUtilities.invokeAndWait(() -> {
                final JTextArea input = window.prompt;
                final AcpSlashCommands popup = window.slashCommands;

                // Typing '@' triggers mention popup on POPUP_LAYER and requests lazy refresh.
                input.setText("Inspect @hair");
                input.setCaretPosition(input.getText().length());
                popup.refresh();
                assertTrue(popup.isPopupVisible(), "mention popup should open on @hair");
                assertTrue(refreshCalls.get() >= 1, "opening @ mention popup should request lazy refresh");
                assertEquals(
                        JLayeredPane.POPUP_LAYER,
                        window.agentFrame.getLayeredPane().getLayer(popup.popupPanel()),
                        "completion popup must stay on JLayeredPane.POPUP_LAYER");

                // Accepting with Tab inserts canonical '@ArtMeshHair ' and closes popup.
                pressKey(input, KeyEvent.VK_TAB);
                assertEquals("Inspect @ArtMeshHair ", input.getText());
                assertFalse(popup.isPopupVisible());

                // Leading '/' triggers slash commands instead of mentions.
                input.setText("/rev");
                input.setCaretPosition(input.getText().length());
                popup.refresh();
                assertTrue(popup.isPopupVisible(), "slash popup should open on /rev");
                pressKey(input, KeyEvent.VK_ESCAPE);
                assertFalse(popup.isPopupVisible());

                // IME composition suppresses '@' completion trigger.
                final InputMethodEvent composing = new InputMethodEvent(
                        input,
                        InputMethodEvent.INPUT_METHOD_TEXT_CHANGED,
                        new AttributedString("拼").getIterator(),
                        0,
                        null,
                        null);
                for (var listener : input.getInputMethodListeners()) {
                    listener.inputMethodTextChanged(composing);
                }
                input.setText("Check @Param");
                input.setCaretPosition(input.getText().length());
                popup.refresh();
                assertFalse(popup.isPopupVisible(), "IME composition must suppress @ mention popup");

                // Committing IME text re-enables completion.
                final InputMethodEvent committed = new InputMethodEvent(
                        input,
                        InputMethodEvent.INPUT_METHOD_TEXT_CHANGED,
                        new AttributedString("拼").getIterator(),
                        1,
                        null,
                        null);
                for (var listener : input.getInputMethodListeners()) {
                    listener.inputMethodTextChanged(committed);
                }
                input.setText("Check @Param");
                input.setCaretPosition(input.getText().length());
                popup.refresh();
                assertTrue(popup.isPopupVisible(), "committed IME text should re-enable @ mention popup");
            });
        } finally {
            final AcpChatWindow window = windowRef.get();
            if (window != null) {
                SwingUtilities.invokeAndWait(window::dispose);
            }
        }
    }

    @Test
    void selectionChipAutoHidesWhenEmptyTogglesOnClickAndIsIndependentOfAttachmentQuota() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(localization(), "codex", "", "");
            try {
                final AcpAttachmentStripPanel.SelectionStrip strip = window.composerInput.selectionStrip();
                final JButton chip = strip.chipButton();
                assertNotNull(chip);
                assertEquals(AcpAttachmentStripPanel.SelectionStrip.CHIP_NAME, chip.getName());
                assertTrue(
                        window.modelContext().isSelectionContextIncluded(), "selection context is included by default");
                assertFalse(strip.isVisible(), "selection strip starts collapsed when no selection is present");

                final ModelEntitySnapshot snapshot = new ModelEntitySnapshot(
                        List.of(
                                new ModelEntity("ArtMeshHair", "Hair Front", EntityKind.ART_MESH, "PartHead"),
                                new ModelEntity("ParamAngleX", "Angle X", EntityKind.PARAMETER, "Head")),
                        ModelEntityStatus.AVAILABLE);
                window.modelContext().showModelEntities(snapshot);

                // Populating active selection shows the chip with entity display name.
                final AcpSelectionContext selection = new AcpSelectionContext(
                        List.of("ArtMeshHair"),
                        Optional.of("ArtMeshHair"),
                        Optional.empty(),
                        Optional.of("ParamAngleX"));
                window.modelContext().showSelectionContext(selection);
                assertTrue(strip.isVisible(), "selection strip should expand on non-empty selection");
                assertTrue(chip.getText().contains("Hair Front"));
                assertTrue(chip.getText().contains("Angle X"));
                assertEquals(selection, window.modelContext().selectionContext());

                // Clicking chip toggles inclusion state without hiding the chip.
                chip.doClick();
                assertFalse(window.modelContext().isSelectionContextIncluded());
                assertTrue(strip.isVisible());
                chip.doClick();
                assertTrue(window.modelContext().isSelectionContextIncluded());

                // Independent of AcpAttachment 8-file quota: filling 8 attachments keeps selection chip active.
                for (int i = 0; i < AcpAttachment.MAX_COUNT; i++) {
                    window.pendingAttachments.add(new AcpAttachment(
                            "file-" + i + ".txt", "text/plain", "attachment:///file-" + i, "AQID", 3));
                }
                assertEquals(AcpAttachment.MAX_COUNT, window.pendingAttachments.size());
                assertEquals(selection, window.modelContext().selectionContext());
                assertTrue(window.modelContext().isSelectionContextIncluded());

                // Empty selection / no active model collapses cleanly without throwing.
                window.modelContext().showSelectionContext(AcpSelectionContext.EMPTY);
                assertEquals(AcpSelectionContext.EMPTY, window.modelContext().selectionContext());
                window.modelContext().showSelectionContext(null);
                assertEquals(AcpSelectionContext.EMPTY, window.modelContext().selectionContext());
            } finally {
                window.dispose();
            }
        });
    }

    private static void pressKey(final JTextArea input, final int keyCode) {
        final KeyEvent event = new KeyEvent(
                input, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, keyCode, KeyEvent.CHAR_UNDEFINED);
        input.dispatchEvent(event);
    }

    private static PluginLocalization localization() {
        final ResourceBundle bundle = ResourceBundle.getBundle(
                "META-INF.turboism.i18n.messages", Locale.ENGLISH, AcpChatWindow.class.getClassLoader());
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
            public String format(final String key, final Object... arguments) {
                return new MessageFormat(text(key), locale()).format(arguments);
            }

            @Override
            public boolean contains(final String key) {
                return bundle.containsKey(key);
            }
        };
    }
}
