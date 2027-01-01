package dev.turboism.plugin.acp.ui;

import static dev.turboism.plugin.acp.ui.AcpChatWindow.*;
import static dev.turboism.plugin.acp.ui.AcpChatWindowConstants.*;

import dev.turboism.plugin.acp.protocol.AcpClient;
import dev.turboism.plugin.acp.protocol.NativeCodexProvider;
import dev.turboism.plugin.acp.support.AcpAttachment;
import dev.turboism.plugin.acp.support.AcpConfigOption;
import dev.turboism.plugin.acp.support.AcpMentionSupport;
import dev.turboism.plugin.acp.support.AcpModelContextView;
import dev.turboism.plugin.acp.support.AcpModelEntityIndex;
import dev.turboism.plugin.acp.support.AcpPluginSettings;
import dev.turboism.plugin.acp.support.AcpQuickCommand;
import dev.turboism.plugin.acp.support.AcpSelectionContext;
import dev.turboism.plugin.acp.support.AcpSlashCommandSupport;
import dev.turboism.plugin.acp.ui.composer.AcpAttachmentCard;
import dev.turboism.plugin.acp.ui.composer.AcpAttachmentStripPanel;
import dev.turboism.plugin.acp.ui.composer.AcpComposerPanel;
import dev.turboism.plugin.acp.ui.composer.AcpQuickCommands;
import dev.turboism.plugin.acp.ui.composer.AcpSlashCommands;
import dev.turboism.plugin.acp.ui.session.AcpSessionItem;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.InputMethodEvent;
import java.awt.event.InputMethodListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.text.AttributedCharacterIterator;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.AbstractAction;
import javax.swing.JButton;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.text.DefaultEditorKit;

final class AcpComposerInputController {

    final AcpChatWindow window;
    final Map<String, JButton> localCommands = new LinkedHashMap<>();
    List<AcpSlashCommandSupport.CommandDescriptor> agentCommands = List.of();
    boolean nativeCodex;
    AcpPluginSettings quickCommandSettings;
    boolean submittedAttachments;
    AcpAttachmentStripPanel.SelectionStrip selectionStrip;
    AcpModelEntityIndex.ModelEntitySnapshot modelEntitySnapshot = AcpModelEntityIndex.ModelEntitySnapshot.NO_MODEL;

    AcpComposerInputController(final AcpChatWindow window) {
        this.window = Objects.requireNonNull(window, "window");
    }

    AcpAttachmentStripPanel.SelectionStrip selectionStrip() {
        if (selectionStrip == null) {
            selectionStrip = new AcpAttachmentStripPanel.SelectionStrip(window.localization);
        }
        return selectionStrip;
    }

    AcpModelContextView modelContext() {
        return new AcpModelContextView() {
            @Override
            public void bindModelEntityRefresh(final Runnable refreshAction) {
                window.slashCommands.setOnMentionTrigger(refreshAction);
            }

            @Override
            public void showModelEntities(final AcpModelEntityIndex.ModelEntitySnapshot snapshot) {
                if (!window.acceptingEvents.get()) return;
                modelEntitySnapshot = snapshot == null ? AcpModelEntityIndex.ModelEntitySnapshot.NO_MODEL : snapshot;
                AcpComposerInputController.this.showModelEntities(modelEntitySnapshot);
            }

            @Override
            public void showSelectionContext(final AcpSelectionContext selection) {
                if (!window.acceptingEvents.get()) return;
                selectionStrip().updateSelection(selection, modelEntitySnapshot);
            }

            @Override
            public AcpSelectionContext selectionContext() {
                return selectionStrip().selectionContext();
            }

            @Override
            public boolean isSelectionContextIncluded() {
                return selectionStrip().isSelectionIncluded();
            }

            @Override
            public void setSelectionContextIncluded(final boolean include) {
                selectionStrip().setIncludeSelection(include);
            }
        };
    }

    private static final String QUICK_UNAVAILABLE = "quick.unavailable";
    private static final String QUICK_UNAVAILABLE_BUSY_ATTACHMENTS = "quick.unavailable-busy-attachments";
    private static final int QUICK_DESCRIPTION_PREVIEW_CHARS = 120;

    /**
     * Handles set quick command settings.
     *
     * @param settings the settings
     */
    void setQuickCommandSettings(final AcpPluginSettings settings) {
        quickCommandSettings = settings;
        window.quickCommands = new AcpComposerPanel.OptionButton(window.localization.text(AcpQuickCommands.TITLE));
        window.quickCommands.setName(AcpQuickCommands.BUTTON_NAME);
        AcpChatLayoutBuilder.configureCompactButton(window.quickCommands);
        window.quickCommands.addActionListener(ignored -> showQuickCommands());
        window.composerOptionsPresenter.rebuildComposerOptions(window.currentConfigOptions);
        refreshCommands();
    }

    private void showQuickCommands() {
        if (quickCommandSettings == null) return;
        final AcpQuickCommands view = AcpQuickCommands.create(
                window.localization,
                quickCommandSettings,
                window.prompt.getFont(),
                this::runQuickCommandFailureKey,
                this::insertQuickCommand,
                this::refreshCommands,
                window::showAgentWorkspace,
                window::confirmDiscardQuickCommandChanges);
        window.showQuickCommandsPage(view.component(), view::hasUnsavedEdits);
        view.focusSearch();
    }

    boolean runQuickCommand(final String text) {
        return runQuickCommandFailureKey(text) == null;
    }

    String runQuickCommandFailureKey(final String text) {
        if (!window.connected
                || window.dispatchingFollowUp
                || window.stopIntent != StopIntent.NONE
                || window.attachmentLoads > 0
                || text.isBlank()) {
            return QUICK_UNAVAILABLE;
        }
        if (window.prompting) {
            if (!window.pendingAttachments.isEmpty()) {
                return QUICK_UNAVAILABLE_BUSY_ATTACHMENTS;
            }
            window.followUps.addLast(text);
            window.sessionPresenter.refreshTaskStatus();
        } else {
            dispatchPrompt(text, false);
        }
        return null;
    }

    void insertQuickCommand(final String body) {
        if (body == null || body.isBlank()) return;
        final String existing = window.prompt.getText();
        final int insertStart;
        if (existing.isEmpty()) {
            window.prompt.setText(body);
            insertStart = 0;
        } else {
            final String separator = existing.endsWith("\n") ? "\n" : DRAFT_SEPARATOR;
            insertStart = existing.length() + separator.length();
            window.prompt.setText(existing + separator + body);
        }
        final var placeholder = AcpSlashCommandSupport.firstPlaceholder(body);
        if (placeholder.isPresent()) {
            window.prompt.select(
                    insertStart + placeholder.get().start(),
                    insertStart + placeholder.get().end());
        } else {
            window.prompt.setCaretPosition(insertStart + body.length());
        }
        window.prompt.requestFocusInWindow();
    }

    void showCommands(final List<String> commands, final boolean codex) {
        showCommandDescriptors(AcpSlashCommandSupport.descriptorsFromNames(commands), codex);
    }

    void showCommandDescriptors(final List<AcpSlashCommandSupport.CommandDescriptor> commands, final boolean codex) {
        agentCommands = AcpSlashCommandSupport.normalizeDescriptors(commands);
        nativeCodex = codex;
        refreshCommands();
    }

    void refreshCommands() {
        localCommands.clear();
        if (nativeCodex) {
            localCommands.put(NEW_COMMAND, window.newSession);
            window.composerOptionButtons.forEach((id, button) -> {
                final String command = CODEX_OPTIONS.get(id);
                if (command != null) localCommands.put(command, button);
            });
        }
        final List<AcpSlashCommands.CompletionItem> items = new ArrayList<>();
        final java.util.Set<String> seenCommands = new java.util.HashSet<>();
        for (final AcpSlashCommandSupport.CommandDescriptor descriptor : agentCommands) {
            if (!seenCommands.add(descriptor.name())) continue;
            final String name = descriptor.name();
            items.add(new AcpSlashCommands.CompletionItem(
                    AcpSlashCommands.SourceKind.AGENT,
                    name,
                    name.startsWith(COMMAND_PREFIX) ? name.substring(1) : name,
                    descriptor.description(),
                    descriptor.inputHint(),
                    name + " ",
                    false));
        }
        localCommands.forEach((command, button) -> {
            if (!seenCommands.add(command)) return;
            final String description =
                    button.getText() == null ? "" : button.getText().strip();
            items.add(new AcpSlashCommands.CompletionItem(
                    AcpSlashCommands.SourceKind.LOCAL,
                    command,
                    command.startsWith(COMMAND_PREFIX) ? command.substring(1) : command,
                    description,
                    "",
                    command + " ",
                    false));
        });
        if (quickCommandSettings != null) {
            for (final AcpQuickCommand quick : quickCommandSettings.quickCommands()) {
                final String label = quick.label(window.localization);
                final String body = quick.body(window.localization);
                items.add(new AcpSlashCommands.CompletionItem(
                        AcpSlashCommands.SourceKind.QUICK, label, quick.name(), previewLine(body), "", body, true));
            }
        }
        window.slashCommands.setItems(items);
    }

    void showModelEntities(final AcpModelEntityIndex.ModelEntitySnapshot snapshot) {
        final AcpModelEntityIndex.ModelEntitySnapshot safe =
                snapshot == null ? AcpModelEntityIndex.ModelEntitySnapshot.NO_MODEL : snapshot;
        final List<AcpSlashCommands.CompletionItem> items =
                new ArrayList<>(safe.entities().size());
        for (final AcpModelEntityIndex.ModelEntity entity : safe.entities()) {
            final AcpSlashCommands.SourceKind source =
                    switch (entity.kind()) {
                        case ART_MESH -> AcpSlashCommands.SourceKind.ART_MESH;
                        case WARP_DEFORMER -> AcpSlashCommands.SourceKind.WARP_DEFORMER;
                        case ROTATION_DEFORMER -> AcpSlashCommands.SourceKind.ROTATION_DEFORMER;
                        case PART -> AcpSlashCommands.SourceKind.PART;
                        case PARAMETER -> AcpSlashCommands.SourceKind.PARAMETER;
                    };
            items.add(new AcpSlashCommands.CompletionItem(
                    source,
                    "@" + entity.name(),
                    entity.name(),
                    entity.id(),
                    entity.parentSummary(),
                    AcpMentionSupport.formatInsertText(entity),
                    false));
        }
        window.slashCommands.setMentionItems(items);
        selectionStrip().updateEntities(safe);
    }

    private static String previewLine(final String body) {
        if (body == null || body.isBlank()) return "";
        final String collapsed = body.replaceAll("\\s+", " ").strip();
        if (collapsed.length() <= QUICK_DESCRIPTION_PREVIEW_CHARS) return collapsed;
        return collapsed.substring(
                        0, AcpTranscriptRenderer.safePrefixLength(collapsed, QUICK_DESCRIPTION_PREVIEW_CHARS - 1))
                + "…";
    }

    void addPersistentToggle(final AcpConfigOption option) {
        final boolean enabled = NativeCodexProvider.ENABLED.equals(option.currentValue());
        final JButton button = new AcpComposerPanel.OptionButton(window.localization.text(PERSISTENT_LABEL));
        AcpChatLayoutBuilder.configureCompactButton(button);
        button.putClientProperty(AcpComposerPanel.ACTIVE_MODE_PROPERTY, enabled);
        button.setSelected(enabled);
        button.setEnabled(window.connected && !window.configUpdating);
        button.setToolTipText(PERSISTENT_COMMAND);
        button.addActionListener(event -> {
            if (!window.connected || window.applyingOptions || window.configUpdating) return;
            window.sessionPresenter.showConfigUpdating(option.id());
            window.onConfig.accept(option.id(), enabled ? NativeCodexProvider.DISABLED : NativeCodexProvider.ENABLED);
        });
        window.composerOptionButtons.put(option.id(), button);
        window.composerOptions.add(button);
    }

    void submitOrComplete() {
        if (!window.slashCommands.complete()) submitPrompt();
    }

    void submitPrompt() {
        submitPrompt(window.prompting);
    }

    void submitPrompt(final boolean immediate) {
        if (!window.connected || window.dispatchingFollowUp || immediate && !window.prompting) return;
        final String text = window.prompt.getText().strip();
        if ((text.isEmpty() && window.pendingAttachments.isEmpty()) || window.attachmentLoads > 0) return;
        final JButton local = localCommands.get(text);
        if (local != null && window.prompt.getText().startsWith(COMMAND_PREFIX)) {
            if (local.isEnabled() && window.pendingAttachments.isEmpty()) {
                window.prompt.setText(EMPTY_COMMAND);
                local.doClick();
            }
            return;
        }
        if (window.prompting) {
            if (window.stopIntent != StopIntent.NONE || text.isEmpty() || !window.pendingAttachments.isEmpty()) return;
            if (immediate) {
                window.stopIntent = StopIntent.REPLACE;
                window.followUps.addFirst(text);
            } else {
                window.followUps.addLast(text);
            }
            resetPromptHistory();
            window.prompt.setText("");
            window.sessionPresenter.refreshTaskStatus();
            window.prompt.requestFocusInWindow();
            if (immediate) window.onCancel.run();
            return;
        }
        dispatchPrompt(text, true);
    }

    void dispatchPrompt(final String text, final boolean fromComposer) {
        final String targetId = window.activeSessionId != null
                ? window.activeSessionId
                : (window.sessionList.getSelectedValue() == null
                        ? null
                        : window.sessionList.getSelectedValue().sessionId());
        if (targetId != null) {
            for (int index = 0; index < window.allSessions.size(); index++) {
                final AcpSessionItem current = window.allSessions.get(index);
                if (!targetId.equals(current.sessionId())) continue;
                final String preview =
                        (text.isEmpty() ? window.pendingAttachments.get(0).name() : text).replaceAll("\\s+", " ");
                final String fallback = window.localization.format("session.label", index + 1);
                final String title = current.label().equals(fallback)
                        ? preview.substring(
                                0, AcpTranscriptRenderer.safePrefixLength(preview, Math.min(48, preview.length())))
                        : current.label();
                final String now = Instant.now().toString();
                final AcpSessionItem updated = new AcpSessionItem(
                        current.sessionId(),
                        title,
                        window.themeSupport.relativeSessionTime(now),
                        current.model(),
                        AcpWindowThemeSupport.sessionDateTime(now, ZoneId.systemDefault()),
                        current.pinned());
                window.sessionDisplay.put(updated.sessionId(), updated);
                window.allSessions.set(index, updated);
                window.sessionPresenter.applySessionFilter();
                break;
            }
        }
        window.submittedPrompt = fromComposer ? text : null;
        submittedAttachments = fromComposer || !window.pendingAttachments.isEmpty();
        window.onPrompt.accept(text);
    }

    /**
     * Handles set attachment base directory.
     *
     * @param directory the directory
     */
    void setAttachmentBaseDirectory(final java.nio.file.Path directory) {
        window.attachmentBaseDirectory =
                directory == null ? null : directory.toAbsolutePath().normalize();
    }

    /**
     * Handles attachments.
     *
     * @return the result
     */
    List<AcpAttachment> attachments() {
        return List.copyOf(window.pendingAttachments);
    }

    void configureAttachments() {
        window.attach.addActionListener(ignored -> {
            final javax.swing.JFileChooser chooser = new javax.swing.JFileChooser();
            chooser.setMultiSelectionEnabled(true);
            if (chooser.showOpenDialog(window.agentFrame) == javax.swing.JFileChooser.APPROVE_OPTION) {
                final java.io.File[] files = chooser.getSelectedFiles();
                loadAttachments(() -> {
                    if (files.length > AcpAttachment.MAX_COUNT)
                        throw new IllegalArgumentException(window.localization.text("attachment.limit"));
                    final List<AcpAttachment> result = new ArrayList<>();
                    for (java.io.File file : files) result.add(AcpAttachment.fromPath(file.toPath()));
                    return result;
                });
            }
        });
        final javax.swing.TransferHandler textHandler = window.prompt.getTransferHandler();
        window.prompt.setTransferHandler(new javax.swing.TransferHandler() {
            @Override
            public boolean canImport(final TransferSupport support) {
                return !window.prompting
                        && (support.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor)
                                || support.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.imageFlavor)
                                || textHandler.canImport(support));
            }

            @Override
            public boolean importData(final TransferSupport support) {
                if (window.prompting) return false;
                final var transfer = support.getTransferable();
                try {
                    if (transfer.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor)) {
                        final Object value =
                                transfer.getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor);
                        if (!(value instanceof List<?> files)) return false;
                        final List<java.nio.file.Path> paths = new ArrayList<>();
                        for (Object file : files) if (file instanceof java.io.File f) paths.add(f.toPath());
                        loadAttachments(() -> {
                            if (paths.size() > AcpAttachment.MAX_COUNT)
                                throw new IllegalArgumentException(window.localization.text("attachment.limit"));
                            final List<AcpAttachment> result = new ArrayList<>();
                            for (var path : paths) result.add(AcpAttachment.fromPath(path));
                            return result;
                        });
                        return true;
                    }
                    if (transfer.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.imageFlavor)) {
                        final java.awt.Image image =
                                (java.awt.Image) transfer.getTransferData(java.awt.datatransfer.DataFlavor.imageFlavor);
                        loadAttachments(() -> List.of(AcpAttachment.fromClipboard(image)));
                        return true;
                    }
                    return textHandler.importData(support);
                } catch (Exception failure) {
                    attachmentFailure(failure);
                    return false;
                }
            }

            @Override
            public void exportToClipboard(
                    final javax.swing.JComponent source,
                    final java.awt.datatransfer.Clipboard clipboard,
                    final int action) {
                textHandler.exportToClipboard(source, clipboard, action);
            }

            @Override
            public int getSourceActions(final javax.swing.JComponent component) {
                return textHandler.getSourceActions(component);
            }
        });
    }

    void loadAttachments(final java.util.concurrent.Callable<List<AcpAttachment>> loader) {
        if (window.prompting || window.attachmentLoads > 0) return;
        window.attachmentLoads++;
        window.attach.setEnabled(false);
        window.sessionPresenter.updateSendEnabled();
        new javax.swing.SwingWorker<List<AcpAttachment>, Void>() {
            @Override
            protected List<AcpAttachment> doInBackground() throws Exception {
                return loader.call();
            }

            @Override
            protected void done() {
                window.attachmentLoads--;
                if (!window.acceptingEvents.get()) return;
                try {
                    addAttachments(get());
                } catch (Exception failure) {
                    attachmentFailure(failure.getCause() == null ? failure : failure.getCause());
                }
                window.attach.setEnabled(!window.prompting && window.attachmentLoads == 0);
                window.sessionPresenter.updateSendEnabled();
            }
        }.execute();
    }

    void addAttachments(final List<AcpAttachment> attachments) {
        final long bytes = java.util.stream.Stream.concat(window.pendingAttachments.stream(), attachments.stream())
                .mapToLong(AcpAttachment::byteSize)
                .sum();
        if (window.pendingAttachments.size() + attachments.size() > AcpAttachment.MAX_COUNT
                || bytes > AcpAttachment.MAX_BYTES)
            throw new IllegalArgumentException(window.localization.text("attachment.limit"));
        window.pendingAttachments.addAll(attachments);
        refreshAttachmentStrip();
        window.sessionPresenter.updateSendEnabled();
    }

    void refreshAttachmentStrip() {
        for (AcpAttachment attachment : window.pendingAttachments) {
            if (attachment.mimeType().startsWith("image/")
                    && !window.attachmentPreviews.containsKey(attachment)
                    && window.loadingPreviews.add(attachment)) {
                new javax.swing.SwingWorker<javax.swing.ImageIcon, Void>() {
                    @Override
                    protected javax.swing.ImageIcon doInBackground() throws Exception {
                        return attachment.preview();
                    }

                    @Override
                    protected void done() {
                        window.loadingPreviews.remove(attachment);
                        if (!window.acceptingEvents.get() || !window.pendingAttachments.contains(attachment)) return;
                        try {
                            window.attachmentPreviews.put(attachment, get());
                            refreshAttachmentStrip();
                        } catch (Exception failure) {
                            window.attachmentPreviews.put(attachment, null);
                        }
                    }
                }.execute();
            }
        }
        window.attachmentStrip.syncAttachments(window.pendingAttachments, window.attachmentPreviews, attachment -> {
            final AcpAttachmentCard chip = new AcpAttachmentCard(
                    attachment, window.localization.format("attachment.remove", attachment.name()));
            chip.addActionListener(ignored -> {
                if (window.prompting) return;
                window.pendingAttachments.remove(attachment);
                window.attachmentPreviews.remove(attachment);
                refreshAttachmentStrip();
                window.sessionPresenter.updateSendEnabled();
            });
            return chip;
        });
    }

    void attachmentFailure(final Throwable failure) {
        final String message = window.localization.format("attachment.error", AcpClient.failureDetails(failure));
        window.agentStatus.setText(message);
        window.agentStatus.setToolTipText(message);
    }

    /**
     * Installs the conversation composer contract: unmodified Enter submits, while Shift+Enter,
     * Ctrl+Enter, and Ctrl+Shift+Enter retain multiline editing. Enter remains available to the
     * platform input method while it owns uncommitted composition text.
     */
    static AtomicBoolean configurePromptKeys(final JTextArea input, final Runnable submit) {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(submit, "submit");
        input.enableInputMethods(true);
        final AtomicBoolean composing = new AtomicBoolean();
        input.addInputMethodListener(new InputMethodListener() {
            @Override
            public void inputMethodTextChanged(final InputMethodEvent event) {
                composing.set(hasUncommittedText(event.getText(), event.getCommittedCharacterCount()));
            }

            @Override
            public void caretPositionChanged(final InputMethodEvent event) {
                // Text-change callbacks own the composition lifetime.
            }
        });
        input.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), SEND_ACTION);
        input.getActionMap().put(SEND_ACTION, new AbstractAction() {
            @Override
            public void actionPerformed(final ActionEvent event) {
                if (!composing.get()) submit.run();
            }
        });
        final int[] newlineModifiers = {
            InputEvent.SHIFT_DOWN_MASK,
            InputEvent.CTRL_DOWN_MASK,
            InputEvent.SHIFT_DOWN_MASK | InputEvent.CTRL_DOWN_MASK
        };
        input.getActionMap().put(DefaultEditorKit.insertBreakAction, new AbstractAction() {
            @Override
            public void actionPerformed(final ActionEvent event) {
                if (!composing.get() && input.isEditable() && input.isEnabled()) {
                    input.replaceSelection("\n");
                }
            }
        });
        for (int modifiers : newlineModifiers) {
            input.getInputMap()
                    .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, modifiers), DefaultEditorKit.insertBreakAction);
        }
        return composing;
    }

    void bindPromptHistory(final int key, final String movement, final AtomicBoolean composing) {
        final KeyStroke stroke = KeyStroke.getKeyStroke(key, 0);
        window.prompt.getInputMap().put(stroke, stroke);
        window.prompt.getActionMap().put(stroke, new AbstractAction() {
            @Override
            public void actionPerformed(final ActionEvent event) {
                if (composing.get()) return;
                final boolean older = key == KeyEvent.VK_UP;
                if (window.slashCommands.move(older)) return;
                if (atPromptBoundary(older) && recallPrompt(older)) return;
                final var action = window.prompt.getActionMap().get(movement);
                if (action != null) action.actionPerformed(event);
            }
        });
    }

    /** Preserves caret movement across wrapped lines and explicit line breaks. */
    boolean atPromptBoundary(final boolean older) {
        if (window.prompt.getSelectionStart() != window.prompt.getSelectionEnd()) return false;
        final int caret = window.prompt.getCaretPosition();
        final int end = window.prompt.getDocument().getLength();
        if (caret == (older ? 0 : end)) return true;
        try {
            return older
                    ? javax.swing.text.Utilities.getRowStart(window.prompt, caret) == 0
                    : javax.swing.text.Utilities.getRowEnd(window.prompt, caret) == end;
        } catch (final javax.swing.text.BadLocationException ignored) {
            return false;
        }
    }

    boolean recallPrompt(final boolean older) {
        if (!older && window.recalledPrompt == null) return false;
        final int step = older ? -1 : 1;
        final int start = window.recalledPrompt == null
                ? window.transcriptEntries.size()
                : window.transcriptEntries.indexOf(window.recalledPrompt);
        for (int index = start + step; index >= 0 && index < window.transcriptEntries.size(); index += step) {
            final AcpTranscriptRenderer.TranscriptEntry entry = window.transcriptEntries.get(index);
            if (entry.sender != Sender.USER || entry.attachment) continue;
            if (window.recalledPrompt == null) window.promptDraft = window.prompt.getText();
            window.recalledPrompt = entry;
            window.prompt.setText(entry.content.toString());
            window.prompt.setCaretPosition(window.prompt.getDocument().getLength());
            return true;
        }
        if (!older) {
            window.prompt.setText(window.promptDraft);
            window.prompt.setCaretPosition(window.prompt.getDocument().getLength());
            resetPromptHistory();
        }
        return window.recalledPrompt != null || !older;
    }

    void resetPromptHistory() {
        window.recalledPrompt = null;
        window.promptDraft = null;
    }

    static boolean hasUncommittedText(final AttributedCharacterIterator text, final int committedCharacters) {
        return text != null && committedCharacters < text.getEndIndex() - text.getBeginIndex();
    }

    static void installComposerFocusBridge(
            final AcpComposerPanel panel, final JScrollPane promptScroll, final JTextArea input) {
        final MouseAdapter focusInput = new MouseAdapter() {
            @Override
            public void mousePressed(final MouseEvent event) {
                if (!SwingUtilities.isLeftMouseButton(event) || !input.isEnabled()) return;
                if (event.getSource() != input) {
                    input.setCaretPosition(input.getDocument().getLength());
                }
                input.requestFocusInWindow();
            }
        };
        panel.addMouseListener(focusInput);
        promptScroll.addMouseListener(focusInput);
        promptScroll.getViewport().addMouseListener(focusInput);
        input.addMouseListener(focusInput);
        input.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override
            public void focusGained(final java.awt.event.FocusEvent event) {
                panel.setInputFocused(true);
            }

            @Override
            public void focusLost(final java.awt.event.FocusEvent event) {
                panel.setInputFocused(false);
            }
        });
    }
}
