package dev.turboism.shell.keybindings;

import dev.turboism.core.io.DurableFile;
import dev.turboism.core.io.WriteOptions;
import dev.turboism.internal.core.KeybindingService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismCardPageView;
import dev.turboism.shell.shared.ActionFeedback;
import dev.turboism.shell.shared.CoreDialogs;
import dev.turboism.shell.shared.ShellThemeTokens;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Window;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.filechooser.FileNameExtensionFilter;

/** Coordinates asynchronous keybinding profile import/export, diff preview dialogs, and error localization. */
final class KeybindingsTransferCoordinator {

    private static final int PREVIEW_WIDTH = 620;
    private static final int PREVIEW_HEIGHT = 460;

    interface Host {
        boolean isClosed();

        boolean isUiAlive();

        Window resolveDialogOwner();

        ActionFeedback feedback();

        int shadowedCount();

        void stopRecordKeys();

        void refresh();

        void showOnlyConflicts();

        void applyTransferBusyOnEdt(boolean busy, String busyMessage);
    }

    private final PluginLocalization i18n;
    private final KeybindingService keybindings;
    private final KeybindingsWindow.ConfirmPrompt confirmer;
    private final KeybindingsWindow.MessagePrompt messenger;
    private final KeybindingsWindow.FilePrompt fileChooser;
    private final Executor transferExecutor;
    private final KeybindingsWindow.ImportPreviewConfirmer previewConfirmer;
    private final Host host;
    private final AtomicBoolean transferInProgress = new AtomicBoolean();

    KeybindingsTransferCoordinator(
            final PluginLocalization i18n,
            final KeybindingService keybindings,
            final KeybindingsWindow.ConfirmPrompt confirmer,
            final KeybindingsWindow.MessagePrompt messenger,
            final KeybindingsWindow.FilePrompt fileChooser,
            final Executor transferExecutor,
            final KeybindingsWindow.ImportPreviewConfirmer previewConfirmer,
            final Host host) {
        this.i18n = i18n;
        this.keybindings = keybindings;
        this.confirmer = confirmer;
        this.messenger = messenger;
        this.fileChooser = fileChooser != null ? fileChooser : this::chooseProfileFile;
        this.transferExecutor = transferExecutor;
        this.previewConfirmer = previewConfirmer != null ? previewConfirmer : this::showImportPreviewDialog;
        this.host = host;
    }

    boolean isTransferInProgress() {
        return transferInProgress.get();
    }

    void importProfile() {
        if (host.isClosed() || transferInProgress.get()) return;
        host.stopRecordKeys();
        final Path file = fileChooser.choose(host.resolveDialogOwner(), text("keybindings.import.title"), false);
        if (file == null) return;
        if (!tryBeginTransfer(text("keybindings.import.busy"))) return;
        try {
            transferExecutor.execute(() -> runImportPreviewOnWorker(file));
        } catch (RejectedExecutionException rejected) {
            finishTransfer();
        }
    }

    void exportProfile() {
        if (host.isClosed() || transferInProgress.get()) return;
        host.stopRecordKeys();
        final Path chosen = fileChooser.choose(host.resolveDialogOwner(), text("keybindings.export.title"), true);
        if (chosen == null) return;
        final Path file = chosen.getFileName() != null
                        && !chosen.getFileName()
                                .toString()
                                .toLowerCase(Locale.ROOT)
                                .endsWith(".json")
                ? chosen.resolveSibling(chosen.getFileName() + ".json")
                : chosen;
        if (!tryBeginTransfer(text("keybindings.export.busy"))) return;
        try {
            transferExecutor.execute(() -> runExportCheckOnWorker(file));
        } catch (RejectedExecutionException rejected) {
            finishTransfer();
        }
    }

    private void runImportPreviewOnWorker(final Path file) {
        boolean handedOff = false;
        try {
            if (host.isClosed()) return;
            String json = null;
            KeybindingService.ProfileImportPreview preview = null;
            Throwable failure = null;
            try {
                if (Files.isSymbolicLink(file)) {
                    throw new SymlinkRejectedException("keybinding profile is a symbolic link: " + file);
                }
                if (Files.size(file) > KeybindingService.MAX_PROFILE_BYTES) {
                    throw new KeybindingService.ProfileValidationException(
                            KeybindingService.ProfileValidationError.TOO_LARGE,
                            "keybinding profile exceeds " + KeybindingService.MAX_PROFILE_BYTES + " bytes");
                }
                json = Files.readString(file, StandardCharsets.UTF_8);
                preview = keybindings.previewImportProfileJson(json);
            } catch (IOException | RuntimeException ex) {
                failure = ex;
            }
            final String capturedJson = json;
            final KeybindingService.ProfileImportPreview capturedPreview = preview;
            final Throwable capturedFailure = failure;
            CoreDialogs.onEdt(() -> handleImportPreviewOnEdt(capturedJson, capturedPreview, capturedFailure));
            handedOff = true;
        } finally {
            if (!handedOff) {
                finishTransfer();
            }
        }
    }

    private void handleImportPreviewOnEdt(
            final String json, final KeybindingService.ProfileImportPreview preview, final Throwable failure) {
        boolean handedOffToApply = false;
        try {
            if (!host.isUiAlive()) return;
            final ActionFeedback feedback = host.feedback();
            if (failure != null) {
                final String message = localizedImportError(failure);
                if (feedback != null) {
                    feedback.showError(message, null);
                }
                messenger.show(host.resolveDialogOwner(), text("keybindings.import.error.title"), message);
                return;
            }
            final boolean accepted = previewConfirmer.confirm(host.resolveDialogOwner(), preview);
            if (!accepted || !host.isUiAlive()) {
                if (host.isUiAlive() && feedback != null) {
                    feedback.showIdle(text("keybindings.table.hint"));
                }
                return;
            }
            if (feedback != null) {
                feedback.showBusy(text("keybindings.import.applying"));
            }
            try {
                transferExecutor.execute(() -> runImportApplyOnWorker(json, preview));
                handedOffToApply = true;
            } catch (RejectedExecutionException rejected) {
                // Window closed or executor shut down between preview and apply; finally releases busy state.
            }
        } finally {
            if (!handedOffToApply) {
                finishTransfer();
            }
        }
    }

    private void runImportApplyOnWorker(final String json, final KeybindingService.ProfileImportPreview preview) {
        boolean handedOff = false;
        try {
            if (host.isClosed()) return;
            Throwable failure = null;
            try {
                keybindings.importProfileJson(json);
            } catch (RuntimeException ex) {
                failure = ex;
            }
            final Throwable capturedFailure = failure;
            CoreDialogs.onEdt(() -> completeImportOnEdt(preview, capturedFailure));
            handedOff = true;
        } finally {
            if (!handedOff) {
                finishTransfer();
            }
        }
    }

    private void completeImportOnEdt(final KeybindingService.ProfileImportPreview preview, final Throwable failure) {
        try {
            if (!host.isUiAlive()) return;
            final ActionFeedback feedback = host.feedback();
            if (failure != null) {
                final String message = localizedImportError(failure);
                if (feedback != null) {
                    feedback.showError(message, null);
                }
                messenger.show(host.resolveDialogOwner(), text("keybindings.import.error.title"), message);
                return;
            }
            host.refresh();
            if (feedback != null) {
                final int conflictCount = Math.max(preview.predictedConflicts(), host.shadowedCount());
                if (conflictCount > 0) {
                    feedback.showSuccess(
                            i18n.format("keybindings.import.success.conflicts", preview.totalChanges(), conflictCount),
                            text("keybindings.import.action.show-conflicts"),
                            host::showOnlyConflicts);
                } else {
                    feedback.showSuccess(i18n.format("keybindings.import.success", preview.totalChanges()));
                }
            }
        } finally {
            finishTransfer();
        }
    }

    private void runExportCheckOnWorker(final Path file) {
        boolean handedOff = false;
        try {
            if (host.isClosed()) return;
            final boolean exists = Files.exists(file, LinkOption.NOFOLLOW_LINKS);
            if (exists) {
                CoreDialogs.onEdt(() -> handleExportOverwriteOnEdt(file));
                handedOff = true;
                return;
            }
            Throwable failure = null;
            try {
                writeExportedProfile(file);
            } catch (IOException | RuntimeException ex) {
                failure = ex;
            }
            final Throwable capturedFailure = failure;
            CoreDialogs.onEdt(() -> completeExportOnEdt(file, capturedFailure));
            handedOff = true;
        } finally {
            if (!handedOff) {
                finishTransfer();
            }
        }
    }

    private void handleExportOverwriteOnEdt(final Path file) {
        boolean handedOffToWrite = false;
        try {
            if (!host.isUiAlive()) return;
            final String fileName =
                    file.getFileName() != null ? file.getFileName().toString() : file.toString();
            final boolean overwrite = confirmer.confirm(
                    host.resolveDialogOwner(),
                    text("keybindings.export.overwrite.title"),
                    i18n.format("keybindings.export.overwrite.confirm", fileName));
            if (!overwrite || !host.isUiAlive()) {
                final ActionFeedback feedback = host.feedback();
                if (host.isUiAlive() && feedback != null) {
                    feedback.showIdle(text("keybindings.table.hint"));
                }
                return;
            }
            try {
                transferExecutor.execute(() -> runExportWriteOnWorker(file));
                handedOffToWrite = true;
            } catch (RejectedExecutionException rejected) {
                // Window closed or executor shut down between confirmation and write.
            }
        } finally {
            if (!handedOffToWrite) {
                finishTransfer();
            }
        }
    }

    private void runExportWriteOnWorker(final Path file) {
        boolean handedOff = false;
        try {
            if (host.isClosed()) return;
            Throwable failure = null;
            try {
                writeExportedProfile(file);
            } catch (IOException | RuntimeException ex) {
                failure = ex;
            }
            final Throwable capturedFailure = failure;
            CoreDialogs.onEdt(() -> completeExportOnEdt(file, capturedFailure));
            handedOff = true;
        } finally {
            if (!handedOff) {
                finishTransfer();
            }
        }
    }

    private void writeExportedProfile(final Path file) throws IOException {
        final String json = keybindings.exportProfileJson();
        final Path normalized = file.toAbsolutePath().normalize();
        final Path parent = normalized.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        DurableFile.at(normalized)
                .withOptions(WriteOptions.DEFAULT.withAtomicity(WriteOptions.Atomicity.PREFERRED))
                .replace(json.getBytes(StandardCharsets.UTF_8));
    }

    private void completeExportOnEdt(final Path file, final Throwable failure) {
        try {
            if (!host.isUiAlive()) return;
            final ActionFeedback feedback = host.feedback();
            if (failure != null) {
                final String message = localizedExportError(failure);
                if (feedback != null) {
                    feedback.showError(message, null);
                }
                messenger.show(host.resolveDialogOwner(), text("keybindings.export.error.title"), message);
                return;
            }
            if (feedback != null) {
                feedback.showSuccess(i18n.format(
                        "keybindings.export.success", file.toAbsolutePath().toString()));
            }
        } finally {
            finishTransfer();
        }
    }

    private boolean tryBeginTransfer(final String busyMessage) {
        if (host.isClosed() || !transferInProgress.compareAndSet(false, true)) {
            return false;
        }
        host.applyTransferBusyOnEdt(true, busyMessage);
        return true;
    }

    private void finishTransfer() {
        transferInProgress.set(false);
        if (!host.isClosed()) {
            CoreDialogs.onEdt(() -> {
                if (host.isUiAlive()) {
                    host.applyTransferBusyOnEdt(false, null);
                }
            });
        }
    }

    private boolean showImportPreviewDialog(final Window owner, final KeybindingService.ProfileImportPreview preview) {
        final boolean[] accepted = {false};
        final JDialog previewDialog = createImportPreviewDialog(owner, preview, accepted);
        if (previewDialog == null) {
            return false;
        }
        try {
            previewDialog.setVisible(true);
        } finally {
            if (previewDialog.isDisplayable()) {
                previewDialog.dispose();
            }
        }
        return accepted[0];
    }

    JDialog createImportPreviewDialog(
            final Window owner, final KeybindingService.ProfileImportPreview preview, final boolean[] accepted) {
        final JDialog previewDialog = CoreDialogs.createModal(owner, text("keybindings.import.preview.title"));
        if (previewDialog == null) {
            return null;
        }
        final Runnable cancelPreview = () -> {
            accepted[0] = false;
            previewDialog.dispose();
        };
        CoreDialogs.installEscapeCancel(previewDialog, cancelPreview);
        previewDialog.setLayout(new BorderLayout(0, 8));
        previewDialog.setSize(PREVIEW_WIDTH, PREVIEW_HEIGHT);
        previewDialog.setMinimumSize(new Dimension(500, 340));
        previewDialog.setResizable(true);

        final JPanel content = new JPanel(new BorderLayout(0, 10));
        content.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));

        if (preview.predictedConflicts() > 0) {
            final String warningHtml = "<html><body style='width: 480px'>"
                    + TurboismCardPageView.escapeHtml(
                            i18n.format("keybindings.import.preview.conflicts-warning", preview.predictedConflicts()))
                    + "</body></html>";
            content.add(new ConflictWarningBanner(warningHtml), BorderLayout.NORTH);
        }

        final JTextArea summary = new JTextArea(formatImportPreviewSummary(preview));
        summary.setEditable(false);
        summary.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        summary.setLineWrap(true);
        summary.setWrapStyleWord(true);
        summary.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        summary.setCaretPosition(0);
        final JScrollPane scroll = new JScrollPane(summary);
        scroll.setPreferredSize(new Dimension(PREVIEW_WIDTH - 40, PREVIEW_HEIGHT - 160));
        content.add(scroll, BorderLayout.CENTER);

        final JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        final JButton cancelButton = new JButton(text("keybindings.import.preview.cancel"));
        cancelButton.addActionListener(ignored -> cancelPreview.run());
        final JButton applyButton = new JButton(text("keybindings.import.preview.apply"));
        applyButton.setEnabled(preview.hasChanges());
        applyButton.addActionListener(ignored -> {
            accepted[0] = true;
            previewDialog.dispose();
        });
        footer.add(cancelButton);
        footer.add(applyButton);

        previewDialog.add(content, BorderLayout.CENTER);
        previewDialog.add(footer, BorderLayout.SOUTH);
        previewDialog.getRootPane().setDefaultButton(preview.hasChanges() ? applyButton : cancelButton);
        previewDialog.setLocationRelativeTo(owner);
        return previewDialog;
    }

    /** Theme-aware warning banner for import preview conflicts; refreshes on Look and Feel changes. */
    private static final class ConflictWarningBanner extends JPanel {
        private static final long serialVersionUID = 1L;
        private final JLabel notice;

        private ConflictWarningBanner(final String htmlText) {
            super(new BorderLayout());
            setName(KeybindingsWindow.CONFLICT_BANNER_NAME);
            setOpaque(true);
            this.notice = new JLabel(htmlText);
            this.notice.setFont(this.notice.getFont().deriveFont(Font.BOLD));
            add(this.notice, BorderLayout.CENTER);
            applyThemeColors();
        }

        @Override
        public void updateUI() {
            super.updateUI();
            if (notice != null) {
                applyThemeColors();
            }
        }

        private void applyThemeColors() {
            final ShellThemeTokens.BadgeColors palette = ShellThemeTokens.warningBanner();
            setBackground(palette.background());
            setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(palette.border()), BorderFactory.createEmptyBorder(8, 10, 8, 10)));
            notice.setForeground(palette.foreground());
        }
    }

    String formatImportPreviewSummary(final KeybindingService.ProfileImportPreview preview) {
        if (!preview.hasChanges()) {
            return text("keybindings.import.preview.no-changes");
        }
        final StringBuilder out = new StringBuilder();
        appendChangeSection(out, "keybindings.import.preview.section.plugin", preview.pluginChanges(), false);
        appendChangeSection(out, "keybindings.import.preview.section.native", preview.nativeChanges(), false);
        appendChangeSection(out, "keybindings.import.preview.section.custom", preview.customNativeChanges(), true);
        return out.toString().trim();
    }

    private void appendChangeSection(
            final StringBuilder out,
            final String headingKey,
            final List<KeybindingService.BindingChange> changes,
            final boolean customSection) {
        if (changes.isEmpty()) {
            return;
        }
        out.append(text(headingKey)).append(" (").append(changes.size()).append(")\n");
        for (final KeybindingService.BindingChange change : changes) {
            final String label = change.label().isBlank() ? change.id() : change.label();
            out.append("  • [")
                    .append(changeKindLabel(change.kind()))
                    .append("] ")
                    .append(label)
                    .append(": ")
                    .append(displayPreviewValue(change.currentValue(), customSection))
                    .append(" → ")
                    .append(displayPreviewValue(change.incomingValue(), customSection))
                    .append('\n');
        }
        out.append('\n');
    }

    private String changeKindLabel(final KeybindingService.ChangeKind kind) {
        return switch (kind) {
            case ADDED -> text("keybindings.import.preview.change.added");
            case MODIFIED -> text("keybindings.import.preview.change.modified");
            case REMOVED -> text("keybindings.import.preview.change.removed");
        };
    }

    private String displayPreviewValue(final String value, final boolean customSection) {
        if (value == null || value.isBlank()) {
            return text(
                    customSection
                            ? "keybindings.import.preview.value.none"
                            : "keybindings.import.preview.value.default");
        }
        if ("DISABLED".equals(value)) {
            return text("keybindings.disabled");
        }
        return value;
    }

    private String localizedImportError(final Throwable failure) {
        if (failure instanceof SymlinkRejectedException) {
            return text("keybindings.import.error.symlink-rejected");
        }
        if (failure instanceof KeybindingService.ProfileValidationException validation) {
            final String key = "keybindings.import.error."
                    + validation.errorCode().name().toLowerCase(Locale.ROOT).replace('_', '-');
            if (i18n.contains(key)) {
                return text(key);
            }
        }
        if (isPermissionDenied(failure)) {
            return text("keybindings.import.error.permission-denied");
        }
        if (failure instanceof IOException) {
            return text("keybindings.import.error.io-read");
        }
        return text("keybindings.import.error.failed");
    }

    private String localizedExportError(final Throwable failure) {
        if (isPermissionDenied(failure)) {
            return text("keybindings.export.error.permission-denied");
        }
        if (failure instanceof IOException) {
            return text("keybindings.export.error.io-write");
        }
        return text("keybindings.export.error.failed");
    }

    private static boolean isPermissionDenied(final Throwable failure) {
        Throwable cursor = failure;
        while (cursor != null) {
            if (cursor instanceof AccessDeniedException) {
                return true;
            }
            cursor = cursor.getCause();
        }
        return false;
    }

    private static final class SymlinkRejectedException extends IOException {
        private static final long serialVersionUID = 1L;

        private SymlinkRejectedException(final String message) {
            super(message);
        }
    }

    private Path chooseProfileFile(final Window owner, final String title, final boolean save) {
        final JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(title);
        chooser.setAcceptAllFileFilterUsed(false);
        chooser.setFileFilter(new FileNameExtensionFilter(text("keybindings.profile.file-filter"), "json"));
        if (save) {
            chooser.setSelectedFile(new File("turboism-keybindings.json"));
        }
        final int result = save ? chooser.showSaveDialog(owner) : chooser.showOpenDialog(owner);
        if (result != JFileChooser.APPROVE_OPTION || chooser.getSelectedFile() == null) {
            return null;
        }
        return chooser.getSelectedFile().toPath();
    }

    private String text(final String key) {
        return i18n.text(key);
    }
}
