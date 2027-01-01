package dev.turboism.plugin.acp.ui;

import dev.turboism.plugin.acp.support.AcpAttachment;
import dev.turboism.plugin.acp.support.AcpConfigOption;
import dev.turboism.plugin.acp.ui.session.AcpSessionRowRenderer;
import java.awt.Component;
import java.awt.Dimension;
import java.text.AttributedCharacterIterator;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.ImageIcon;
import javax.swing.JComboBox;
import javax.swing.JTextArea;
import javax.swing.UIDefaults;

/**
 * Holds shared ACP window value types and static formatting seams for package collaborators.
 */
abstract class AcpChatWindowSupport {

    static String sanitizeCustomCommandForDialog(final String command) {
        return AcpChatDialogs.sanitizeCustomCommandForDialog(command);
    }

    static Dimension permissionDialogMinimum() {
        return AcpChatDialogs.permissionDialogMinimum();
    }

    static void ensureMinimumSize(final Component component, final Dimension minimum) {
        AcpChatDialogs.ensureMinimumSize(component, minimum);
    }

    /**
     * Installs the conversation composer contract: unmodified Enter submits, while Shift+Enter,
     * Ctrl+Enter, and Ctrl+Shift+Enter retain multiline editing. Enter remains available to the
     * platform input method while it owns uncommitted composition text.
     */
    static AtomicBoolean configurePromptKeys(final JTextArea input, final Runnable submit) {
        return AcpComposerInputController.configurePromptKeys(input, submit);
    }

    static boolean hasUncommittedText(final AttributedCharacterIterator text, final int committedCharacters) {
        return AcpComposerInputController.hasUncommittedText(text, committedCharacters);
    }

    static boolean recordLifecycleMessage(final String previous, final String next) {
        return AcpSessionPresenter.recordLifecycleMessage(previous, next);
    }

    static String selectedConfigValue(final JComboBox<AcpConfigOption.Choice> combo) {
        return AcpComposerOptionsPresenter.selectedConfigValue(combo);
    }

    static int safePrefixLength(final CharSequence text, final int requested) {
        return AcpTranscriptRenderer.safePrefixLength(text, requested);
    }

    static String formatMessageTimestamp(final Instant instant, final ZoneId zone, final Locale locale) {
        return AcpTranscriptRenderer.formatMessageTimestamp(instant, zone, locale);
    }

    static void installFallbackSwingUis(final UIDefaults defaults) {
        AcpWindowThemeSupport.installFallbackSwingUis(defaults);
    }

    static String boundedToolMetadata(final String value) {
        return AcpActivityGroupRenderer.boundedToolMetadata(value);
    }

    static String sessionDateTime(final String timestamp, final ZoneId zone) {
        return AcpWindowThemeSupport.sessionDateTime(timestamp, zone);
    }

    enum Sender {
        USER,
        AGENT,
        SYSTEM,
        ERROR,
        TOOL,
        THINKING
    }

    /** Carries the profile id; the catalog renders the selector label. */
    record AgentItem(String id, String unused) {
        AgentItem {
            Objects.requireNonNull(id, "id");
        }
    }

    record ImageSource(AcpAttachment attachment, ImageIcon icon) {}

    static final class SessionRenderer extends AcpSessionRowRenderer {
        SessionRenderer() {}

        SessionRenderer(final String pinnedBadge) {
            super(pinnedBadge);
        }
    }

    static void disposeWindow(final AcpChatWindow window) {
        if (!window.acceptingEvents.compareAndSet(true, false)) return;
        window.composerOptionsPresenter.dispose();
        javax.swing.UIManager.removePropertyChangeListener(window.uiDefaultsListener);
        window.runningToolCount = 0;
        window.activitySpinnerStep = 0;
        window.taskbarAttention.stop();
        window.submitSlot.stopAnimations();
        window.connectionDot.setPulsing(false);
        window.settingsConnectionDot.setPulsing(false);
        window.sessionList.stopAnimations();
        window.transcript.stopAnimations();
        window.messageRail.resetHover();
        window.composerInput.selectionStrip().stopAnimations();
        window.attachmentStrip.stopAnimations();
        window.composerTrack.stopAnimations();
        window.scrollTrack.stop();
        if (window.composerCard != null) window.composerCard.stopAnimations();
        window.dialogs.disposeGuideWindow();
        window.agentFrame.dispose();
        window.settingsFrame.dispose();
        window.sessionPresenter.closeSessionCreateProgress();
        window.dialogs.disposeActiveDialogs();
    }

    static void bindProjectAccess(
            final AcpChatWindow window,
            final dev.turboism.plugin.acp.support.AcpProjectAccess access,
            final Runnable reload) {
        window.projectAccess.setSelected(access.writable());
        window.projectAccess.addActionListener(event -> {
            try {
                access.save(window.projectAccess.isSelected());
            } catch (java.io.IOException | SecurityException failure) {
                window.projectAccess.setSelected(access.writable());
                window.transcriptRenderer.appendSystem(
                        window.localization.text(AcpChatWindowConstants.ACCESS_SAVE_FAILED));
            }
        });
        window.reloadSession.addActionListener(event -> reload.run());
    }
}
