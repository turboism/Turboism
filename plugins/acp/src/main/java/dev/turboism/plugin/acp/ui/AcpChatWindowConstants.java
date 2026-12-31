package dev.turboism.plugin.acp.ui;

import dev.turboism.plugin.acp.protocol.AgentCatalog;
import dev.turboism.plugin.acp.protocol.NativeCodexProvider;
import dev.turboism.plugin.acp.support.AcpAttachment;
import java.awt.Color;
import java.awt.Dimension;
import java.util.Map;
import java.util.regex.Pattern;

/** Shared UI constants for {@link AcpChatWindow} and its package-private collaborators. */
final class AcpChatWindowConstants {

    enum StatusTone {
        CONNECTED,
        WORKING,
        ERROR
    }

    private AcpChatWindowConstants() {}

    static final int MAX_TRANSCRIPT_CHARS = 1024 * 1024;
    static final int MAX_TRANSCRIPT_ENTRIES = 4096;
    static final int MAX_TOOL_METADATA_CHARS = 4096;
    static final int MAX_RENDERED_TOOL_DETAIL_CHARS = 8192;
    static final int MAX_TOOL_IMAGE_BYTES = 4 * AcpAttachment.MAX_BYTES;
    static final int MAX_TOOL_IMAGES = 24;
    static final String PREVIEW_UNAVAILABLE = "attachment.preview-unavailable";
    static final int MAX_INLINE_MARKDOWN_IMAGES = 8;
    static final int STICKY_SCROLL_THRESHOLD_PX = 36;
    static final int SMOOTH_SCROLL_MIN_DELTA_PX = 4;
    static final int MAX_OPTION_BUTTON_WIDTH = 176;
    static final int MAX_PILL_TEXT_CHARS = 32;
    static final int POPOVER_MAX_SCROLL_HEIGHT = 220;
    static final int POPOVER_WIDTH = 300;
    static final int PERMISSION_DETAIL_SCROLL_HEIGHT = 150;
    static final int CUSTOM_COMMAND_SCROLL_WIDTH = 440;
    static final int CUSTOM_COMMAND_SCROLL_HEIGHT = 140;
    static final int SETTINGS_WINDOW_MIN_WIDTH = 560;
    static final int SETTINGS_WINDOW_MIN_HEIGHT = 440;
    static final int SETTINGS_WINDOW_PREF_WIDTH = 640;
    static final int SETTINGS_WINDOW_PREF_HEIGHT = 520;
    static final int SETTINGS_OUTER_PADDING_TOP = 16;
    static final int SETTINGS_OUTER_PADDING_SIDE = 18;
    static final int SETTINGS_OUTER_PADDING_BOTTOM = 14;
    static final int SETTINGS_SECTION_GAP = 14;
    static final int SETTINGS_HEADER_GAP = 6;
    static final int STATUS_DOT_WIDTH = 12;
    static final int ACTIVITY_SPINNER_STEPS = 6;
    static final int ACTIVITY_REPAINT_PAD_PX = 4;
    static final long NANOS_PER_MILLI = 1_000_000L;
    static final String TOOL_STATUS_PENDING = "pending";
    static final String TOOL_STATUS_IN_PROGRESS = "in_progress";
    static final Pattern GRAPHEME = Pattern.compile("\\X");
    static final Pattern MARKDOWN_IMAGE_LINE = Pattern.compile("^!\\[[^\\]]*\\]\\(([^\\r\\n]+)\\)$", Pattern.MULTILINE);
    static final String SEND_ACTION = "turboism-acp.send-prompt";
    static final String NORMAL_TURN_END = "end_turn";
    static final String CANCELLED_TURN = "cancelled";
    static final String INTERRUPTING_STATUS = "status.task-interrupting";
    static final String WAIT_LABEL = "button.send-wait";
    static final String IMMEDIATE_LABEL = "button.send-now";
    static final String IMMEDIATE_HINT = "button.send-now-hint";
    static final String QUEUED_STATUS = "status.task-queued";
    static final String DRAFT_SEPARATOR = "\n\n";
    static final String DISCLOSURE = "turboism-acp.disclosure";
    static final String CHECKPOINT_ACTION = "turboism-acp.checkpoint-action";
    static final String IMAGE_SOURCE = "turboism-acp.image-source";
    static final String DETECTED_GLYPH = "✓";
    static final int DETECTED_GLYPH_INSET = 6;
    static final String UNKNOWN_TOOL_KIND = "tool";
    static final float TOOL_CARD_TEXT_INDENT = 30F;
    static final float TOOL_CARD_DETAIL_INDENT = 30F;
    static final float TOOL_CARD_STATUS_RIGHT_PAD = 8F;
    /** Vertical breathing room between adjacent tool cards (mock gap 5px plus pad extensions). */
    static final float TOOL_CARD_GAP = 10.5F;

    static final int TOOL_NAME_FONT_SIZE = 12;
    static final int TOOL_DETAIL_FONT_SIZE = 11;
    static final int TOOL_PREVIEW_MAX_CHARS = 120;
    static final String TOOL_STATUS_COMPLETED = "completed";
    static final String TOOL_STATUS_FAILED = "failed";
    static final Dimension PERMISSION_DIALOG_MINIMUM = new Dimension(460, 200);
    static final Dimension CUSTOM_COMMAND_DIALOG_MINIMUM = new Dimension(460, 220);
    static final float TIMESTAMP_MIN_FONT_SIZE = 11.0F;
    static final float TIMESTAMP_FONT_DELTA = 1.5F;
    static final String MESSAGE_TIMESTAMP_PATTERN = "yyyy/M/d HH:mm";
    static final String NAME_OPEN_GUIDE = "turboism-acp.open-guide";
    static final String NAME_SETTINGS_GUIDE = "turboism-acp.settings-guide";
    static final String BUTTON_GUIDE_KEY = "button.guide";
    static final String GUIDE_WINDOW_TITLE_KEY = "guide.window.title";
    static final String SESSION_CREATING_STATUS_KEY = "status.session-creating";
    static final String NEW_SESSION_TITLE_KEY = "button.new-session";
    static final AcpChatWindow.AgentItem CUSTOM_ITEM = new AcpChatWindow.AgentItem(AgentCatalog.CUSTOM_AGENT_ID, null);
    static final int SESSION_CELL_HEIGHT = 58;
    static final int CONVERSATION_ARC = 40;
    static final int CONVERSATION_INSET = 9;
    static final String PROMPT_HINT = "composer.message-hint";
    static final int SESSION_PADDING = 8;
    static final int SESSION_WIDTH = 232;
    static final int SESSION_TITLE_PADDING = 14;
    static final int MESSAGE_FONT_SIZE = 13;
    static final String SESSION_CARD_LIST = "list";
    static final String SESSION_CARD_EMPTY = "empty";
    static final String WORKSPACE_AGENT = "agent";
    static final String WORKSPACE_QUICK_COMMANDS = "quick-commands";
    static final String EXPORT_LABEL = "button.export-session";
    static final String RELOAD_LABEL = "button.reload-session";
    static final String ACCESS_READ = "access.read";
    static final String ACCESS_WRITE = "access.write";
    static final String ACCESS_HINT = "access.hint";
    static final String ACCESS_SAVE_FAILED = "status.settings-save-failed";
    static final int PERMISSION_ROLE = 2;
    static final String AGENT_MODE = "mode";
    static final String ACCEPT_EDITS = "accept-edits";
    static final int TAB_GAP = 22;
    static final int TAB_BOTTOM_GAP = 6;
    static final String WORKING_STATE = "working";
    static final String TASK_PREFIX = "status.task-";
    static final String PERSISTENT_LABEL = "composer.persistent";
    static final String PERSISTENT_COMMAND = "/persistent";
    static final String CUSTOM_MODEL_ACTION = "turboism-acp.custom-model";
    static final String CUSTOM_MODEL_MENU_LABEL = "composer.custom-model";
    static final String CUSTOM_MODEL_TITLE = "custom-model.title";
    static final String CUSTOM_MODEL_PROMPT = "custom-model.prompt";
    static final String CUSTOM_MODEL_INVALID = "custom-model.invalid";
    static final String CUSTOM_MODEL_CONFIRM = "custom-model.confirm";
    static final String CUSTOM_MODEL_CANCEL = "custom-model.cancel";
    static final String CUSTOM_MODEL_DIALOG_NAME = "turboism-acp.custom-model";
    static final String CUSTOM_MODEL_INPUT_NAME = "turboism-acp.custom-model.input";
    static final String CUSTOM_MODEL_PROMPT_NAME = "turboism-acp.custom-model.prompt";
    static final String CUSTOM_MODEL_ERROR_NAME = "turboism-acp.custom-model.error";
    static final int CUSTOM_MODEL_INPUT_COLUMNS = 32;
    static final Dimension CUSTOM_MODEL_DIALOG_MINIMUM = new Dimension(380, 170);
    static final String NEW_COMMAND = "/new";
    static final String COMMAND_PREFIX = "/";
    static final String EMPTY_COMMAND = "";
    static final Map<String, String> CODEX_OPTIONS = Map.of(
            "model",
            "/model",
            "permissions",
            "/permissions",
            "effort",
            "/effort",
            NativeCodexProvider.PERSISTENT_OPTION,
            PERSISTENT_COMMAND);
    static final String AGENT_SEPARATOR = " · ";
    static final String ATTACHMENT_REFERENCE = "session.attachment";
    /** Status palette from the transcript card reference: green done, amber wait. */
    static final Color TOOL_DONE_COLOR = new Color(0x59A869);

    static final Color TOOL_WAIT_COLOR = new Color(0xC58A2E);
    /** Matches a human-readable explanation carried inside a tool's raw JSON arguments. */
    static final Pattern TOOL_SUMMARY_FIELD =
            Pattern.compile("\"(?:summary|description|title)\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");
}
