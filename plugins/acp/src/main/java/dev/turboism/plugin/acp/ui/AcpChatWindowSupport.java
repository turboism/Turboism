package dev.turboism.plugin.acp.ui;

import dev.turboism.plugin.acp.support.AcpAttachment;
import dev.turboism.plugin.acp.support.AcpConfigOption;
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

    static record SessionItem(
            String sessionId, String label, String dateTime, String model, String stamp, boolean pinned) {
        SessionItem(final String sessionId, final String label, final String dateTime) {
            this(sessionId, label, dateTime, "", "", false);
        }

        SessionItem(final String sessionId, final String label, final String dateTime, final String model) {
            this(sessionId, label, dateTime, model, "", false);
        }

        SessionItem(
                final String sessionId,
                final String label,
                final String dateTime,
                final String model,
                final String stamp) {
            this(sessionId, label, dateTime, model, stamp, false);
        }

        SessionItem {
            Objects.requireNonNull(sessionId, "sessionId");
            Objects.requireNonNull(label, "label");
            model = model == null ? "" : model;
            stamp = stamp == null ? "" : stamp;
        }

        @Override
        public String toString() {
            return label;
        }
    }
}
