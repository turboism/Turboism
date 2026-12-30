package dev.turboism.plugin.psdclipmaskimport.ui;

import dev.turboism.plugin.psdclipmaskimport.model.PsdClipMaskImportProgress;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismProgressDialog;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/** Localized import stages backed by the shared modeless progress window. */
public final class PsdClipMaskImportProgressDialog implements PsdClipMaskImportProgress {
    private final Object dialogLock = new Object();
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final String title;
    private final String preparingText;
    private final String confirmationText;
    private final String applyingText;
    private final String cancelText;
    private volatile String currentMessage;
    private TurboismProgressDialog dialog;

    /**
     * Creates a localized progress dialog controller.
     *
     * @param localization localization bundle for progress strings
     */
    public PsdClipMaskImportProgressDialog(final PluginLocalization localization) {
        final PluginLocalization i18n = Objects.requireNonNull(localization, "localization");
        title = i18n.text("psd.clip-mask-import.progress.title");
        preparingText = i18n.text("psd.clip-mask-import.progress.preparing");
        confirmationText = i18n.text("psd.clip-mask-import.progress.confirming");
        applyingText = i18n.text("psd.clip-mask-import.progress.applying");
        cancelText = i18n.text("psd.clip-mask-import.progress.cancel");
        currentMessage = preparingText;
    }

    @Override
    public void show() {
        final TurboismProgressDialog target;
        synchronized (dialogLock) {
            if (closed.get() || cancelled.get()) return;
            if (dialog == null) {
                dialog = new TurboismProgressDialog(title, currentMessage);
            }
            target = dialog;
        }
        target.show(cancelText, this::requestCancel);
    }

    @Override
    public void hide() {
        final TurboismProgressDialog target;
        synchronized (dialogLock) {
            target = dialog;
            dialog = null;
        }
        if (target != null) target.close();
    }

    @Override
    public void preparing() {
        updateMessage(preparingText);
    }

    @Override
    public void awaitingConfirmation() {
        updateMessage(confirmationText);
    }

    @Override
    public void applying() {
        updateMessage(applyingText);
    }

    @Override
    public void focus() {
        final TurboismProgressDialog target;
        synchronized (dialogLock) {
            target = dialog;
        }
        if (target != null) target.focus();
    }

    @Override
    public boolean cancellationRequested() {
        return cancelled.get();
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        hide();
    }

    private void requestCancel() {
        cancelled.set(true);
    }

    private void updateMessage(final String text) {
        currentMessage = text;
        final TurboismProgressDialog target;
        synchronized (dialogLock) {
            target = dialog;
        }
        if (target != null) target.setMessage(text);
    }
}
