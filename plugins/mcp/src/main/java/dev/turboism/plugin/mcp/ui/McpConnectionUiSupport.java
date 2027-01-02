package dev.turboism.plugin.mcp.ui;

import dev.turboism.plugin.mcp.transport.McpCapabilityScope;
import dev.turboism.plugin.mcp.transport.McpSessionToolPolicy;
import dev.turboism.plugin.mcp.transport.McpToolShape;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismCardPageView;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.text.MessageFormat;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;

/**
 * Localized label, message formatting, and empty-state helpers for {@link McpConnectionWindow}.
 */
final class McpConnectionUiSupport {
    private static final int EMPTY_MESSAGE_WRAP_WIDTH_PX = 360;
    private static final String VIBE_LABEL = "Mistral Vibe";

    private McpConnectionUiSupport() {}

    static String clientTabLabel(
            final PluginLocalization localization, final McpClientConfigGenerator.ClientType type) {
        return switch (type) {
            case CLAUDE_CODE -> localization.text("tab.client.claude-code", "Claude Code");
            case CODEX -> localization.text("tab.client.codex", "Codex");
            case HTTP_JSON -> localization.text("tab.client.http-json", "HTTP JSON");
            case STDIO -> localization.text("tab.client.stdio", "Stdio");
            case MISTRAL_VIBE -> VIBE_LABEL;
            case WORKBUDDY -> localization.text("tab.client.workbuddy", "WorkBuddy / CodeBuddy");
            case CURSOR -> localization.text("tab.client.cursor", "Cursor");
            case VSCODE_COPILOT -> localization.text("tab.client.vscode-copilot", "VS Code / Copilot");
            case OPENCODE -> localization.text("tab.client.opencode", "OpenCode");
            case GEMINI_CLI -> localization.text("tab.client.gemini-cli", "Gemini CLI");
            case TRAE -> localization.text("tab.client.trae", "TRAE / Qoder / Cline / Kiro");
        };
    }

    static String clientConfigHint(
            final PluginLocalization localization, final McpClientConfigGenerator.ClientType type) {
        return switch (type) {
            case CLAUDE_CODE ->
                localization.text("hint.client.claude-code", "Run in your terminal to register the HTTP MCP server.");
            case CODEX -> localization.text("hint.client.codex", "Add to ~/.codex/config.toml.");
            case HTTP_JSON ->
                localization.text("hint.client.http-json", "Generic Streamable HTTP mcpServers JSON snippet.");
            case STDIO -> localization.text("hint.client.stdio", "Cross-platform Stdio bridge (auto-loads mcp.token).");
            case MISTRAL_VIBE -> localization.text("hint.client.mistral-vibe", "Add to ~/.vibe/config.toml.");
            case WORKBUDDY ->
                localization.text(
                        "hint.client.workbuddy",
                        "WorkBuddy desktop: add a Custom Connector (HTTP URL + Authorization header, or Stdio bridge); CodeBuddy CLI: paste into MCP JSON.");
            case CURSOR -> localization.text("hint.client.cursor", "Add to ~/.cursor/mcp.json or .cursor/mcp.json.");
            case VSCODE_COPILOT ->
                localization.text("hint.client.vscode-copilot", "Add to .vscode/mcp.json (uses \"servers\" root key).");
            case OPENCODE ->
                localization.text(
                        "hint.client.opencode", "Add to opencode.json (uses \"mcp\" root key and \"remote\" type).");
            case GEMINI_CLI ->
                localization.text("hint.client.gemini-cli", "Add to ~/.gemini/settings.json (uses \"httpUrl\").");
            case TRAE ->
                localization.text("hint.client.trae", "Paste into TRAE, Qoder, Cline, or Kiro MCP JSON configuration.");
        };
    }

    static String shapeLabel(final PluginLocalization localization, final McpToolShape shape) {
        return switch (shape) {
            case FLAT -> localization.text("policy.shape.flat", "Flat (full catalog)");
            case GROUPED -> localization.text("policy.shape.grouped", "Grouped (domain families)");
            case MINIMAL -> localization.text("policy.shape.minimal", "Minimal (discovery + dispatch)");
        };
    }

    static String scopeLabel(final PluginLocalization localization, final McpCapabilityScope scope) {
        return switch (scope) {
            case ALL -> localization.text("policy.scope.all", "All capabilities");
            case READ_ONLY -> localization.text("policy.scope.read-only", "Read-only");
            case MODELING -> localization.text("policy.scope.modeling", "Modeling");
            case ANIMATION -> localization.text("policy.scope.animation", "Animation");
            case AUTHORING -> localization.text("policy.scope.authoring", "Authoring");
        };
    }

    static String copyStatus(final PluginLocalization localization, final String key) {
        return localization.text(
                key,
                switch (key) {
                    case "status.agent-prompt-copied" -> "Agent prompt copied";
                    case "status.client-config-copied" -> "Client config copied";
                    case "status.endpoint-copied" -> "Address copied";
                    case "status.stdio-config-copied" -> "Stdio config copied";
                    case "status.token-copied" -> "Access token copied";
                    default -> "Copied to clipboard";
                });
    }

    static String copyAuditMessage(final String key) {
        return switch (key) {
            case "status.agent-prompt-copied" -> "MCP agent prompt copied by explicit user action";
            case "status.client-config-copied" -> "MCP client config copied by explicit user action";
            case "status.endpoint-copied" -> "MCP address copied by explicit user action";
            case "status.stdio-config-copied" -> "MCP stdio client config copied by explicit user action";
            case "status.token-copied" -> "MCP access token copied by explicit user action";
            default -> "MCP connection value copied by explicit user action";
        };
    }

    static String agentPrompt(
            final PluginLocalization localization, final McpConnectionWindow.McpConnectionSnapshot snapshot) {
        final McpConnectionWindow.McpConnectionSnapshot current = Objects.requireNonNull(snapshot, "snapshot");
        return agentPrompt(localization, current, current.defaultPolicy());
    }

    static String agentPrompt(
            final PluginLocalization localization,
            final McpConnectionWindow.McpConnectionSnapshot snapshot,
            final McpSessionToolPolicy policy) {
        final PluginLocalization messages = Objects.requireNonNull(localization, "localization");
        final McpConnectionWindow.McpConnectionSnapshot current = Objects.requireNonNull(snapshot, "snapshot");
        final String address =
                current.endpoint() == null ? "" : current.endpoint().toString();
        final String fallbackStdio = current.stdioConfig() == null ? "" : current.stdioConfig();
        if (address.isBlank() || fallbackStdio.isBlank()) {
            return "";
        }
        final McpSessionToolPolicy effectivePolicy = policy != null ? policy : current.defaultPolicy();
        final String stdio = McpClientConfigGenerator.generate(
                McpClientConfigGenerator.ClientType.STDIO,
                current.endpoint(),
                current.stateDir(),
                fallbackStdio,
                current.accessToken(),
                effectivePolicy,
                false);
        if (stdio.isBlank()) {
            return "";
        }
        return formatMessage(
                messages,
                "prompt.agent",
                "This is the Turboism MCP server. Recommended client config (stdio, token auto-supplied): "
                        + "{1}. Direct HTTP endpoint: {0} — mutating tools and session close require "
                        + "Authorization: Bearer <mcp.token contents>; read-only calls need no credentials.",
                address,
                stdio);
    }

    static String formatMessage(
            final PluginLocalization messages,
            final String key,
            final String fallbackPattern,
            final Object... arguments) {
        if (messages.isAvailable() && messages.contains(key)) {
            final String value = messages.format(key, arguments);
            if (value != null && !value.isBlank() && !key.equals(value) && !("⟦" + key + "⟧").equals(value)) {
                return value;
            }
        }
        return MessageFormat.format(fallbackPattern, arguments);
    }

    static JPanel createHistoryEmptyState(final PluginLocalization localization, final Color mutedForeground) {
        final JLabel title = new JLabel(
                wrapCentered(localization.text("history.empty.title", "No MCP connections yet")),
                SwingConstants.CENTER);
        title.setName("turboism-mcp.history-empty-title");
        title.setAlignmentX(Component.CENTER_ALIGNMENT);
        title.setFont(title.getFont().deriveFont(Font.BOLD, 13f));
        title.setForeground(mutedForeground);

        final JLabel guidance = new JLabel(
                wrapCentered(localization.text(
                        "history.empty.guidance",
                        "Copy a client config or the agent prompt above to connect an MCP client, then click"
                                + " Refresh.")),
                SwingConstants.CENTER);
        guidance.setName("turboism-mcp.history-empty-guidance");
        guidance.setAlignmentX(Component.CENTER_ALIGNMENT);
        guidance.setForeground(mutedForeground);

        final JPanel stack = new JPanel();
        stack.setOpaque(false);
        stack.setLayout(new BoxLayout(stack, BoxLayout.Y_AXIS));
        stack.setBorder(BorderFactory.createEmptyBorder(24, 24, 24, 24));
        stack.add(title);
        stack.add(Box.createVerticalStrut(6));
        stack.add(guidance);

        final JPanel emptyCard = new JPanel(new GridBagLayout());
        emptyCard.setName("turboism-mcp.history-empty");
        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.anchor = GridBagConstraints.CENTER;
        gbc.insets = new Insets(12, 12, 12, 12);
        emptyCard.add(stack, gbc);
        return emptyCard;
    }

    private static String wrapCentered(final String text) {
        return "<html><div style='text-align:center;width:" + EMPTY_MESSAGE_WRAP_WIDTH_PX + "px;'>"
                + TurboismCardPageView.escapeHtml(text)
                + "</div></html>";
    }
}
