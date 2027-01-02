package dev.turboism.plugin.mcp.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.transport.McpCapabilityScope;
import dev.turboism.plugin.mcp.transport.McpConnectionHistory;
import dev.turboism.plugin.mcp.transport.McpHttpServerTestFixtures;
import dev.turboism.plugin.mcp.transport.McpSessionToolPolicy;
import dev.turboism.plugin.mcp.transport.McpToolShape;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.awt.HeadlessException;
import java.awt.event.WindowEvent;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import org.junit.jupiter.api.Test;

final class McpConnectionWindowTest {

    private static final String STDIO_CONFIG = "{\"command\":\"java\",\"args\":[\"/bridge.java\"]}";

    @Test
    void createsAndShowsLocalizedHistoryTableOnEdt() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            final var window =
                    new McpConnectionWindow(localization("unused"), new McpHttpServerTestFixtures.CapturingLogger());
            try {
                window.bind(() -> new McpConnectionWindow.McpConnectionSnapshot(
                        URI.create("http://127.0.0.1:43123/mcp"), STDIO_CONFIG, List.of()));
                window.showAndFront();
                final var frame = java.util.Arrays.stream(java.awt.Frame.getFrames())
                        .filter(value -> value.isVisible() && value.getTitle().equals("window.connection-title"))
                        .findFirst()
                        .orElseThrow();
                final var table = findTable(frame);
                assertEquals(4, table.getColumnCount());
                assertEquals("history.time", table.getColumnName(0));
                assertEquals("history.detail", table.getColumnName(3));
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void agentPromptViewportReservesThreeTextRows() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            final var window =
                    new McpConnectionWindow(localization("unused"), new McpHttpServerTestFixtures.CapturingLogger());
            try {
                window.bind(() -> new McpConnectionWindow.McpConnectionSnapshot(
                        URI.create("http://127.0.0.1:43123/mcp"), STDIO_CONFIG, List.of()));
                window.showAndFront();
                final var frame = java.util.Arrays.stream(java.awt.Frame.getFrames())
                        .filter(value -> value.isVisible() && value.getTitle().equals("window.connection-title"))
                        .findFirst()
                        .orElseThrow();
                final var prompt = findByName(frame, javax.swing.JTextArea.class, "turboism-mcp.agent-prompt");
                final var scroll = findByName(frame, javax.swing.JScrollPane.class, "turboism-mcp.agent-prompt-scroll");
                assertEquals(3, prompt.getRows());
                assertTrue(prompt.getLineWrap());
                final int threeRows = prompt.getFontMetrics(prompt.getFont()).getHeight() * prompt.getRows()
                        + scroll.getInsets().top
                        + scroll.getInsets().bottom;
                assertEquals(threeRows, scroll.getPreferredSize().height);
                assertEquals(threeRows, scroll.getMinimumSize().height);
                // A scroll pane alone minimums at one row, so a shorter parent used to collapse the
                // prompt into a single narrow line. The three-row floor must survive that shrink.
                final var credentials = scroll.getParent();
                credentials.setSize(credentials.getWidth(), credentials.getPreferredSize().height - threeRows / 2);
                credentials.validate();
                assertEquals(threeRows, scroll.getHeight());
            } finally {
                window.dispose();
            }
        });
    }

    private static <T extends java.awt.Component> T findByName(
            final java.awt.Container parent, final Class<T> type, final String name) {
        for (var child : parent.getComponents()) {
            if (type.isInstance(child) && name.equals(child.getName())) return type.cast(child);
            if (child instanceof java.awt.Container container) {
                final var found = findByName(container, type, name);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static javax.swing.JTable findTable(final java.awt.Container parent) {
        for (var child : parent.getComponents()) {
            if (child instanceof javax.swing.JTable table) return table;
            if (child instanceof java.awt.Container container) {
                final var found = findTable(container);
                if (found != null) return found;
            }
        }
        return null;
    }

    @Test
    void agentPromptCarriesEndpointAndStdioConfig() {
        final var snapshot = new McpConnectionWindow.McpConnectionSnapshot(
                URI.create("http://127.0.0.1:43123/mcp"), STDIO_CONFIG, List.of());

        final String prompt = McpConnectionWindow.agentPrompt(localization("端点 {0} 配置 {1}"), snapshot);

        assertEquals("端点 http://127.0.0.1:43123/mcp 配置 " + STDIO_CONFIG, prompt);
    }

    @Test
    void agentPromptFallsBackToACompleteEnglishInstruction() {
        final var snapshot = new McpConnectionWindow.McpConnectionSnapshot(
                URI.create("http://127.0.0.1:43123/mcp"), STDIO_CONFIG, List.of());

        final String prompt = McpConnectionWindow.agentPrompt(localization("⟦prompt.agent⟧"), snapshot);

        assertTrue(prompt.startsWith("This is the Turboism MCP server."));
        assertTrue(prompt.contains("http://127.0.0.1:43123/mcp"));
        assertTrue(prompt.contains(STDIO_CONFIG));
        assertTrue(prompt.contains("Bearer"));
        assertFalse(prompt.contains("mcp.token value"));
    }

    @Test
    void agentPromptReturnsEmptyWhenEndpointOrStdioConfigIsMissing() {
        assertEquals(
                "",
                McpConnectionWindow.agentPrompt(
                        localization("端点 {0} 配置 {1}"),
                        new McpConnectionWindow.McpConnectionSnapshot(null, STDIO_CONFIG, List.of())));
        assertEquals(
                "",
                McpConnectionWindow.agentPrompt(
                        localization("端点 {0} 配置 {1}"),
                        new McpConnectionWindow.McpConnectionSnapshot(
                                URI.create("http://127.0.0.1:43123/mcp"), null, List.of())));
        assertEquals(
                "",
                McpConnectionWindow.agentPrompt(
                        localization("端点 {0} 配置 {1}"),
                        new McpConnectionWindow.McpConnectionSnapshot(
                                URI.create("http://127.0.0.1:43123/mcp"), "   ", List.of())));
        assertEquals(
                "",
                McpConnectionWindow.agentPrompt(
                        localization("端点 {0} 配置 {1}"),
                        new McpConnectionWindow.McpConnectionSnapshot(null, null, List.of())));
    }

    @Test
    void unavailableSnapshotShowsBannerDisablesCopyButtonsAndRecoversOnRefresh() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            final var currentSnapshot =
                    new AtomicReference<>(new McpConnectionWindow.McpConnectionSnapshot(null, null, List.of()));
            final var window = new McpConnectionWindow(
                    keyAwareLocalization(),
                    new McpHttpServerTestFixtures.CapturingLogger(),
                    ignored -> {},
                    Clock.fixed(Instant.parse("2026-12-22T10:15:30Z"), ZoneId.systemDefault()));
            try {
                window.bind(currentSnapshot::get);
                window.showAndFront();
                final var frame = findVisibleFrame();
                final var banner = findByName(frame, JLabel.class, "turboism-mcp.unavailable-banner");
                final var copyEndpoint = findByName(frame, JButton.class, "turboism-mcp.copy-endpoint");
                final var copyClientConfig = findByName(frame, JButton.class, "turboism-mcp.copy-client-config");
                @SuppressWarnings("unchecked")
                final JComboBox<McpClientConfigGenerator.ClientType> clientSelector =
                        findByName(frame, JComboBox.class, "turboism-mcp.client-selector");
                final var copyPrompt = findByName(frame, JButton.class, "turboism-mcp.copy-agent-prompt");
                final var prompt = findByName(frame, JTextArea.class, "turboism-mcp.agent-prompt");
                final var refreshButton = findButtonByText(frame, "button.refresh");

                assertNull(findByName(frame, JButton.class, "turboism-mcp.copy-stdio-config"));
                clientSelector.setSelectedItem(McpClientConfigGenerator.ClientType.STDIO);
                assertTrue(banner.isVisible());
                assertEquals("status.server-unavailable", banner.getText());
                assertFalse(copyEndpoint.isEnabled());
                assertFalse(copyClientConfig.isEnabled());
                assertFalse(copyPrompt.isEnabled());
                assertEquals("", prompt.getText());

                // Partial availability: endpoint present, stdio missing -> banner stays visible, only endpoint enabled
                currentSnapshot.set(new McpConnectionWindow.McpConnectionSnapshot(
                        URI.create("http://127.0.0.1:43123/mcp"), " ", List.of()));
                refreshButton.doClick();
                assertTrue(banner.isVisible());
                assertTrue(copyEndpoint.isEnabled());
                assertFalse(copyClientConfig.isEnabled());
                assertFalse(copyPrompt.isEnabled());
                assertEquals("", prompt.getText());

                // Full availability: banner hides and all copy buttons enable
                currentSnapshot.set(new McpConnectionWindow.McpConnectionSnapshot(
                        URI.create("http://127.0.0.1:43123/mcp"), STDIO_CONFIG, List.of()));
                refreshButton.doClick();
                assertFalse(banner.isVisible());
                assertTrue(copyEndpoint.isEnabled());
                assertTrue(copyClientConfig.isEnabled());
                assertTrue(copyPrompt.isEnabled());
                assertFalse(prompt.getText().isBlank());
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void historySwitchesBetweenEmptyStateAndTableAndUpdatesRefreshTimestamp() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            final Instant t1 = Instant.parse("2026-12-22T10:15:30Z");
            final Instant t2 = Instant.parse("2026-12-22T10:16:45Z");
            final Instant t3 = Instant.parse("2026-12-22T10:17:00Z");
            final var now = new AtomicReference<>(t1);
            final Clock mutableClock = new Clock() {
                @Override
                public ZoneId getZone() {
                    return ZoneId.systemDefault();
                }

                @Override
                public Clock withZone(final ZoneId zone) {
                    return this;
                }

                @Override
                public Instant instant() {
                    return now.get();
                }
            };
            final DateTimeFormatter formatter =
                    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());
            final var currentSnapshot = new AtomicReference<>(new McpConnectionWindow.McpConnectionSnapshot(
                    URI.create("http://127.0.0.1:43123/mcp"), STDIO_CONFIG, List.of()));
            final var window = new McpConnectionWindow(
                    keyAwareLocalization(),
                    new McpHttpServerTestFixtures.CapturingLogger(),
                    ignored -> {},
                    mutableClock);
            try {
                window.bind(currentSnapshot::get);
                window.showAndFront();
                final var frame = findVisibleFrame();
                final var emptyCard = findByName(frame, JPanel.class, "turboism-mcp.history-empty");
                final var tableScroll = findByName(frame, JScrollPane.class, "turboism-mcp.history-scroll");
                final var lastRefreshed = findByName(frame, JLabel.class, "turboism-mcp.last-refreshed");
                final var refreshButton = findButtonByText(frame, "button.refresh");

                assertTrue(emptyCard.isVisible());
                assertFalse(tableScroll.isVisible());
                assertEquals("Last refreshed: " + formatter.format(t1), lastRefreshed.getText());

                now.set(t2);
                currentSnapshot.set(new McpConnectionWindow.McpConnectionSnapshot(
                        URI.create("http://127.0.0.1:43123/mcp"),
                        STDIO_CONFIG,
                        List.of(new McpConnectionHistory.Entry(
                                t2, McpConnectionHistory.Event.SESSION_CREATED, "claude-code", "initialized"))));
                refreshButton.doClick();

                assertFalse(emptyCard.isVisible());
                assertTrue(tableScroll.isVisible());
                assertEquals(1, findTable(frame).getRowCount());
                assertEquals("Last refreshed: " + formatter.format(t2), lastRefreshed.getText());

                now.set(t3);
                currentSnapshot.set(new McpConnectionWindow.McpConnectionSnapshot(
                        URI.create("http://127.0.0.1:43123/mcp"), STDIO_CONFIG, List.of()));
                refreshButton.doClick();

                assertTrue(emptyCard.isVisible());
                assertFalse(tableScroll.isVisible());
                assertEquals("Last refreshed: " + formatter.format(t3), lastRefreshed.getText());
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void copyShowsInlineFeedbackClearsOnSubsequentEventsAndHandlesErrorsSafely() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            final List<String> copied = new ArrayList<>();
            final var logger = new McpHttpServerTestFixtures.CapturingLogger();
            final var window = new McpConnectionWindow(
                    keyAwareLocalization(),
                    logger,
                    copied::add,
                    Clock.fixed(Instant.parse("2026-12-22T10:15:30Z"), ZoneId.systemDefault()));
            try {
                window.bind(() -> new McpConnectionWindow.McpConnectionSnapshot(
                        URI.create("http://127.0.0.1:43123/mcp"), STDIO_CONFIG, List.of()));
                window.showAndFront();
                final var frame = findVisibleFrame();
                final var copyEndpoint = findByName(frame, JButton.class, "turboism-mcp.copy-endpoint");
                @SuppressWarnings("unchecked")
                final JComboBox<McpClientConfigGenerator.ClientType> clientSelector =
                        findByName(frame, JComboBox.class, "turboism-mcp.client-selector");
                final var copyClientConfig = findByName(frame, JButton.class, "turboism-mcp.copy-client-config");
                final var copyPrompt = findByName(frame, JButton.class, "turboism-mcp.copy-agent-prompt");
                final var feedback = findByName(frame, JLabel.class, "turboism-mcp.copy-feedback");

                assertNull(findByName(frame, JButton.class, "turboism-mcp.copy-stdio-config"));

                copyEndpoint.doClick();
                assertEquals(List.of("http://127.0.0.1:43123/mcp"), copied);
                assertEquals("status.endpoint-copied", feedback.getText());
                assertTrue(logger.messages().contains("MCP address copied by explicit user action"));

                // Switching client presets clears stale feedback; clicking copy updates feedback immediately.
                clientSelector.setSelectedItem(McpClientConfigGenerator.ClientType.STDIO);
                assertEquals(" ", feedback.getText());
                copyClientConfig.doClick();
                assertEquals(2, copied.size());
                assertEquals(STDIO_CONFIG, copied.get(1));
                assertEquals("status.client-config-copied", feedback.getText());
                assertTrue(logger.messages().contains("MCP client config copied by explicit user action"));

                copyPrompt.doClick();
                assertEquals(3, copied.size());
                assertEquals("status.agent-prompt-copied", feedback.getText());
                assertTrue(logger.messages().contains("MCP agent prompt copied by explicit user action"));

                // Focus loss clears feedback cleanly without any timer.
                for (var listener : frame.getWindowListeners()) {
                    listener.windowDeactivated(new WindowEvent(frame, WindowEvent.WINDOW_DEACTIVATED));
                }
                assertEquals(" ", feedback.getText());

                // Closing the window clears the feedback label.
                copyEndpoint.doClick();
                assertEquals("status.endpoint-copied", feedback.getText());
                frame.dispatchEvent(new WindowEvent(frame, WindowEvent.WINDOW_CLOSING));
                assertEquals(" ", feedback.getText());

                // Disposing also clears the feedback label cleanly.
                copyEndpoint.doClick();
                assertEquals("status.endpoint-copied", feedback.getText());
                window.dispose();
                assertEquals(" ", feedback.getText());
            } finally {
                window.dispose();
            }
        });

        for (final RuntimeException failure : List.of(
                new IllegalStateException("clipboard busy"),
                new HeadlessException("headless"),
                new SecurityException("denied"))) {
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                final var window = new McpConnectionWindow(
                        keyAwareLocalization(),
                        new McpHttpServerTestFixtures.CapturingLogger(),
                        ignored -> {
                            throw failure;
                        },
                        Clock.fixed(Instant.parse("2026-12-22T10:15:30Z"), ZoneId.systemDefault()));
                try {
                    window.bind(() -> new McpConnectionWindow.McpConnectionSnapshot(
                            URI.create("http://127.0.0.1:43123/mcp"), STDIO_CONFIG, List.of()));
                    window.showAndFront();
                    final var frame = findVisibleFrame();
                    final var copyEndpoint = findByName(frame, JButton.class, "turboism-mcp.copy-endpoint");
                    final var feedback = findByName(frame, JLabel.class, "turboism-mcp.copy-feedback");

                    copyEndpoint.doClick();
                    assertEquals("status.copy-failed", feedback.getText());
                } finally {
                    window.dispose();
                }
            });
        }
    }

    @Test
    void portFallbackBannerShowsPreferredAndActualPortsOnlyWhenFallbackOccurred() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            final var currentSnapshot = new AtomicReference<>(new McpConnectionWindow.McpConnectionSnapshot(
                    URI.create("http://127.0.0.1:43123/mcp"), STDIO_CONFIG, List.of(), 43123, false));
            final var window = new McpConnectionWindow(
                    keyAwareLocalization(),
                    new McpHttpServerTestFixtures.CapturingLogger(),
                    ignored -> {},
                    Clock.fixed(Instant.parse("2026-12-22T10:15:30Z"), ZoneId.systemDefault()));
            try {
                window.bind(currentSnapshot::get);
                window.showAndFront();
                final var frame = findVisibleFrame();
                final var fallbackBanner = findByName(frame, JLabel.class, "turboism-mcp.port-fallback-banner");
                final var refreshButton = findButtonByText(frame, "button.refresh");

                assertFalse(fallbackBanner.isVisible());

                currentSnapshot.set(new McpConnectionWindow.McpConnectionSnapshot(
                        URI.create("http://127.0.0.1:43124/mcp"), STDIO_CONFIG, List.of(), 43123, true));
                refreshButton.doClick();
                assertTrue(fallbackBanner.isVisible());
                assertTrue(fallbackBanner.getText().contains("43123"));
                assertTrue(fallbackBanner.getText().contains("43124"));

                currentSnapshot.set(new McpConnectionWindow.McpConnectionSnapshot(null, null, List.of(), 43123, true));
                refreshButton.doClick();
                assertFalse(fallbackBanner.isVisible());
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void snapshotToStringRedactsPlaintextAccessToken() {
        final String secret = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
        final var snapshot = new McpConnectionWindow.McpConnectionSnapshot(
                URI.create("http://127.0.0.1:43123/mcp"),
                STDIO_CONFIG,
                List.of(),
                43123,
                false,
                secret,
                Path.of("/tmp/mcp-state"),
                McpSessionToolPolicy.DEFAULT);
        assertFalse(snapshot.toString().contains(secret));
        assertTrue(snapshot.toString().contains(McpClientConfigGenerator.TOKEN_MASK));
    }

    @Test
    void masksTokenByDefaultCopiesRealTokenSwitchesTabsAndLinksPolicyControls() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        final String token1 = "1111111111111111111111111111111111111111111111111111111111111111";
        final String token2 = "2222222222222222222222222222222222222222222222222222222222222222";
        final Path stateDir = Path.of("/tmp/turboism state/mcp");
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            final List<String> copied = new ArrayList<>();
            final var logger = new McpHttpServerTestFixtures.CapturingLogger();
            final var tokenRef = new AtomicReference<>(token1);
            final var failRotate = new AtomicBoolean(false);
            final var confirmRotate = new AtomicBoolean(false);
            final var window = new McpConnectionWindow(
                    keyAwareLocalization(),
                    logger,
                    copied::add,
                    Clock.fixed(Instant.parse("2026-12-22T10:15:30Z"), ZoneId.systemDefault()));
            try {
                window.bind(() -> new McpConnectionWindow.McpConnectionSnapshot(
                        URI.create("http://127.0.0.1:43123/mcp"),
                        STDIO_CONFIG,
                        List.of(),
                        43123,
                        false,
                        tokenRef.get(),
                        stateDir,
                        new McpSessionToolPolicy(McpToolShape.FLAT, McpCapabilityScope.ALL, false)));
                window.bindTokenRotator(() -> {
                    if (failRotate.get()) {
                        throw new IOException("symlink rejected");
                    }
                    tokenRef.set(token2);
                    return token2;
                });
                window.setRegenerateConfirmer(confirmRotate::get);
                window.showAndFront();

                final var frame = findVisibleFrame();
                final var tokenField = findByName(frame, JTextField.class, "turboism-mcp.access-token");
                final var toggleBtn = findByName(frame, JButton.class, "turboism-mcp.toggle-token-visibility");
                final var copyTokenBtn = findByName(frame, JButton.class, "turboism-mcp.copy-token");
                final var regenerateBtn = findByName(frame, JButton.class, "turboism-mcp.regenerate-token");
                @SuppressWarnings("unchecked")
                final JComboBox<McpClientConfigGenerator.ClientType> clientSelector =
                        findByName(frame, JComboBox.class, "turboism-mcp.client-selector");
                final var clientHint = findByName(frame, JLabel.class, "turboism-mcp.client-config-hint");
                final var clientConfig = findByName(frame, JTextArea.class, "turboism-mcp.client-config");
                final var copyConfigBtn = findByName(frame, JButton.class, "turboism-mcp.copy-client-config");
                @SuppressWarnings("unchecked")
                final JComboBox<McpToolShape> shapeCombo =
                        findByName(frame, JComboBox.class, "turboism-mcp.policy-shape");
                @SuppressWarnings("unchecked")
                final JComboBox<McpCapabilityScope> scopeCombo =
                        findByName(frame, JComboBox.class, "turboism-mcp.policy-scope");
                final var strictCheck = findByName(frame, JCheckBox.class, "turboism-mcp.policy-strict");
                final var feedback = findByName(frame, JLabel.class, "turboism-mcp.copy-feedback");

                // Masked by default in both token field and Claude Code preview
                assertEquals(McpClientConfigGenerator.TOKEN_MASK, tokenField.getText());
                assertTrue(clientConfig.getText().contains(McpClientConfigGenerator.TOKEN_MASK));
                assertFalse(clientConfig.getText().contains(token1));

                // Copy config outputs real unmasked token even while display is masked
                copyConfigBtn.doClick();
                assertTrue(copied.get(copied.size() - 1).contains("Bearer " + token1));
                assertFalse(copied.get(copied.size() - 1).contains(McpClientConfigGenerator.TOKEN_MASK));

                // Copy token outputs real unmasked token
                copyTokenBtn.doClick();
                assertEquals(token1, copied.get(copied.size() - 1));

                // Toggle reveal shows plaintext in token field and client config preview
                toggleBtn.doClick();
                assertEquals(token1, tokenField.getText());
                assertTrue(clientConfig.getText().contains(token1));
                toggleBtn.doClick();
                assertEquals(McpClientConfigGenerator.TOKEN_MASK, tokenField.getText());
                assertFalse(clientConfig.getText().contains(token1));

                // Change policy controls and switch tabs
                shapeCombo.setSelectedItem(McpToolShape.GROUPED);
                scopeCombo.setSelectedItem(McpCapabilityScope.MODELING);
                strictCheck.doClick();
                assertTrue(clientConfig.getText().contains("X-Turboism-Tool-Shape: grouped"));
                assertTrue(clientConfig.getText().contains("X-Turboism-Tool-Scope: modeling"));
                assertTrue(clientConfig.getText().contains("X-Turboism-Strict-Scope: true"));

                // Codex preset
                clientSelector.setSelectedItem(McpClientConfigGenerator.ClientType.CODEX);
                assertEquals("hint.client.codex", clientHint.getText());
                assertTrue(clientConfig.getText().contains("[mcp_servers.turboism]"));
                assertTrue(clientConfig.getText().contains("\"X-Turboism-Tool-Shape\" = \"grouped\""));

                // HTTP JSON preset
                clientSelector.setSelectedItem(McpClientConfigGenerator.ClientType.HTTP_JSON);
                assertEquals("hint.client.http-json", clientHint.getText());
                assertTrue(clientConfig.getText().contains("\"type\": \"http\""));
                assertTrue(clientConfig.getText().contains("\"X-Turboism-Tool-Scope\": \"modeling\""));

                // VS Code / Copilot preset uses "servers" root key
                clientSelector.setSelectedItem(McpClientConfigGenerator.ClientType.VSCODE_COPILOT);
                assertEquals("hint.client.vscode-copilot", clientHint.getText());
                assertTrue(clientConfig.getText().contains("\"servers\""));

                // OpenCode preset uses "mcp" root key and "remote" type
                clientSelector.setSelectedItem(McpClientConfigGenerator.ClientType.OPENCODE);
                assertEquals("hint.client.opencode", clientHint.getText());
                assertTrue(clientConfig.getText().contains("\"mcp\""));
                assertTrue(clientConfig.getText().contains("\"type\": \"remote\""));

                // Gemini CLI preset uses "httpUrl"
                clientSelector.setSelectedItem(McpClientConfigGenerator.ClientType.GEMINI_CLI);
                assertEquals("hint.client.gemini-cli", clientHint.getText());
                assertTrue(clientConfig.getText().contains("\"httpUrl\""));

                // WorkBuddy / CodeBuddy preset
                clientSelector.setSelectedItem(McpClientConfigGenerator.ClientType.WORKBUDDY);
                assertEquals("hint.client.workbuddy", clientHint.getText());
                assertTrue(clientConfig.getText().contains("\"mcpServers\""));

                // Stdio preset
                clientSelector.setSelectedItem(McpClientConfigGenerator.ClientType.STDIO);
                assertEquals("hint.client.stdio", clientHint.getText());
                assertTrue(clientConfig.getText().contains("--tool-shape=grouped"));
                assertTrue(clientConfig.getText().contains("--tool-scope=modeling"));
                assertTrue(clientConfig.getText().contains("--strict-scope"));

                // Cancel regenerate keeps token1
                clientSelector.setSelectedItem(McpClientConfigGenerator.ClientType.CLAUDE_CODE);
                confirmRotate.set(false);
                regenerateBtn.doClick();
                copyTokenBtn.doClick();
                assertEquals(token1, copied.get(copied.size() - 1));

                // Confirm regenerate updates token and all snippets immediately
                confirmRotate.set(true);
                regenerateBtn.doClick();
                assertEquals("status.token-regenerated", feedback.getText());
                copyConfigBtn.doClick();
                assertTrue(copied.get(copied.size() - 1).contains("Bearer " + token2));

                // Rotation failure shows error feedback without leaking token into logs
                failRotate.set(true);
                regenerateBtn.doClick();
                assertEquals("status.token-regenerate-failed", feedback.getText());

                for (final String logLine : logger.messages()) {
                    assertFalse(logLine.contains(token1), "token1 leaked to logger");
                    assertFalse(logLine.contains(token2), "token2 leaked to logger");
                }
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void policyChangesSynchronizeAgentPromptStdioCopyResetButtonAndWindowCloseLifecycle() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        final String token = "3333333333333333333333333333333333333333333333333333333333333333";
        final Path stateDir = Path.of("/tmp/turboism state/mcp");
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            final List<String> copied = new ArrayList<>();
            final var logger = new McpHttpServerTestFixtures.CapturingLogger();
            final var defaultPolicyRef = new AtomicReference<>(McpSessionToolPolicy.DEFAULT);
            final var window = new McpConnectionWindow(
                    keyAwareLocalization(),
                    logger,
                    copied::add,
                    Clock.fixed(Instant.parse("2026-12-22T10:15:30Z"), ZoneId.systemDefault()));
            try {
                window.bind(() -> new McpConnectionWindow.McpConnectionSnapshot(
                        URI.create("http://127.0.0.1:43123/mcp"),
                        STDIO_CONFIG,
                        List.of(),
                        43123,
                        false,
                        token,
                        stateDir,
                        defaultPolicyRef.get()));
                window.showAndFront();

                final var frame = findVisibleFrame();
                @SuppressWarnings("unchecked")
                final JComboBox<McpToolShape> shapeCombo =
                        findByName(frame, JComboBox.class, "turboism-mcp.policy-shape");
                @SuppressWarnings("unchecked")
                final JComboBox<McpCapabilityScope> scopeCombo =
                        findByName(frame, JComboBox.class, "turboism-mcp.policy-scope");
                final var strictCheck = findByName(frame, JCheckBox.class, "turboism-mcp.policy-strict");
                final var resetBtn = findByName(frame, JButton.class, "turboism-mcp.reset-policy-defaults");
                final var scopeHint = findByName(frame, JLabel.class, "turboism-mcp.policy-scope-hint");
                @SuppressWarnings("unchecked")
                final JComboBox<McpClientConfigGenerator.ClientType> clientSelector =
                        findByName(frame, JComboBox.class, "turboism-mcp.client-selector");
                final var clientConfig = findByName(frame, JTextArea.class, "turboism-mcp.client-config");
                final var copyConfigBtn = findByName(frame, JButton.class, "turboism-mcp.copy-client-config");
                final var promptArea = findByName(frame, JTextArea.class, "turboism-mcp.agent-prompt");
                final var copyPromptBtn = findByName(frame, JButton.class, "turboism-mcp.copy-agent-prompt");

                assertNull(findByName(frame, JButton.class, "turboism-mcp.copy-stdio-config"));
                assertEquals("hint.tool-policy-scope", scopeHint.getText());
                assertFalse(resetBtn.isEnabled());
                assertFalse(promptArea.getText().contains("--tool-shape=grouped"));
                assertFalse(promptArea.getText().contains("--tool-scope=read_only"));
                assertFalse(promptArea.getText().contains("--strict-scope"));

                // AC1: Switching Shape=GROUPED, Scope=READ_ONLY, Strict=true updates agentPrompt & copied prompt
                shapeCombo.setSelectedItem(McpToolShape.GROUPED);
                scopeCombo.setSelectedItem(McpCapabilityScope.READ_ONLY);
                strictCheck.doClick();

                assertTrue(resetBtn.isEnabled());
                assertTrue(promptArea.getText().contains("--tool-shape=grouped"));
                assertTrue(promptArea.getText().contains("--tool-scope=read_only"));
                assertTrue(promptArea.getText().contains("--strict-scope"));
                assertFalse(promptArea.getText().contains(token));

                copyPromptBtn.doClick();
                final String copiedPrompt = copied.get(copied.size() - 1);
                assertEquals(promptArea.getText(), copiedPrompt);
                assertTrue(copiedPrompt.contains("--tool-shape=grouped"));
                assertTrue(copiedPrompt.contains("--tool-scope=read_only"));
                assertTrue(copiedPrompt.contains("--strict-scope"));
                assertFalse(copiedPrompt.contains(token));

                // AC4: Switching to Stdio preset and clicking Copy config copies stdio JSON with policy flags
                clientSelector.setSelectedItem(McpClientConfigGenerator.ClientType.STDIO);
                copyConfigBtn.doClick();
                final String copiedStdio = copied.get(copied.size() - 1);
                assertTrue(copiedStdio.contains("\"mcpServers\""));
                assertTrue(copiedStdio.contains("--tool-shape=grouped"));
                assertTrue(copiedStdio.contains("--tool-scope=read_only"));
                assertTrue(copiedStdio.contains("--strict-scope"));

                // AC3: Clicking Reset to defaults restores lastSnapshot.defaultPolicy() and refreshes all views
                resetBtn.doClick();
                assertFalse(resetBtn.isEnabled());
                assertEquals(McpToolShape.FLAT, shapeCombo.getSelectedItem());
                assertEquals(McpCapabilityScope.ALL, scopeCombo.getSelectedItem());
                assertFalse(strictCheck.isSelected());
                assertFalse(clientConfig.getText().contains("--tool-shape=grouped"));
                assertFalse(clientConfig.getText().contains("--tool-scope=read_only"));
                assertFalse(clientConfig.getText().contains("--strict-scope"));
                assertFalse(promptArea.getText().contains("--tool-shape=grouped"));
                assertFalse(promptArea.getText().contains("--tool-scope=read_only"));
                assertFalse(promptArea.getText().contains("--strict-scope"));

                // AC2: Customizing policy, firing WINDOW_CLOSING, updating defaultPolicy, and reopening syncs new
                // defaults
                shapeCombo.setSelectedItem(McpToolShape.MINIMAL);
                scopeCombo.setSelectedItem(McpCapabilityScope.MODELING);
                assertTrue(resetBtn.isEnabled());

                frame.dispatchEvent(new WindowEvent(frame, WindowEvent.WINDOW_CLOSING));
                assertFalse(resetBtn.isEnabled());

                defaultPolicyRef.set(
                        new McpSessionToolPolicy(McpToolShape.GROUPED, McpCapabilityScope.READ_ONLY, true));
                window.showAndFront();

                assertFalse(resetBtn.isEnabled());
                assertEquals(McpToolShape.GROUPED, shapeCombo.getSelectedItem());
                assertEquals(McpCapabilityScope.READ_ONLY, scopeCombo.getSelectedItem());
                assertTrue(strictCheck.isSelected());
                assertTrue(clientConfig.getText().contains("--tool-shape=grouped"));
                assertTrue(clientConfig.getText().contains("--tool-scope=read_only"));
                assertTrue(clientConfig.getText().contains("--strict-scope"));
                assertTrue(promptArea.getText().contains("--tool-shape=grouped"));
                assertTrue(promptArea.getText().contains("--tool-scope=read_only"));
                assertTrue(promptArea.getText().contains("--strict-scope"));

                for (final String logLine : logger.messages()) {
                    assertFalse(logLine.contains(token), "token leaked to logger");
                }
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void i18nBundlesMatchBaselineKeysWithNoBlankValues() throws Exception {
        final Set<String> baseline = new TreeSet<>();
        try (var stream = getClass().getResourceAsStream("/META-INF/turboism/i18n/baseline-keys.txt");
                var reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.isBlank()) {
                    assertTrue(baseline.add(line.trim()), "Duplicate key in baseline-keys.txt: " + line);
                }
            }
        }
        assertTrue(baseline.contains("button.reset-policy-defaults"));
        assertTrue(baseline.contains("hint.tool-policy-scope"));
        assertFalse(baseline.contains("button.copy-stdio-config"));
        assertTrue(baseline.contains("history.empty.title"));
        assertTrue(baseline.contains("history.empty.guidance"));
        assertTrue(baseline.contains("status.copy-failed"));
        assertTrue(baseline.contains("status.last-refreshed"));
        assertTrue(baseline.contains("status.port-fallback"));
        assertTrue(baseline.contains("status.server-unavailable"));
        assertTrue(baseline.contains("settings.auto-port-fallback"));

        final List<String> copiedStatusKeys = List.of(
                "status.agent-prompt-copied",
                "status.client-config-copied",
                "status.endpoint-copied",
                "status.stdio-config-copied",
                "status.token-copied");
        final List<String> forbiddenAuditPhrases =
                List.of("by explicit user action", "用户已显式复制", "使用者已明確複製", "ユーザー操作により", "사용자 작업으로");

        for (final String bundle : List.of(
                "messages.properties",
                "messages_en.properties",
                "messages_ja.properties",
                "messages_ko.properties",
                "messages_zh_Hans.properties",
                "messages_zh_Hant.properties")) {
            final Properties props = new Properties();
            try (var stream = getClass().getResourceAsStream("/META-INF/turboism/i18n/" + bundle);
                    var reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                props.load(reader);
            }
            assertEquals(baseline, new TreeSet<>(props.stringPropertyNames()), "Key mismatch in " + bundle);
            for (final String key : baseline) {
                assertFalse(props.getProperty(key, "").isBlank(), "Blank value for " + key + " in " + bundle);
            }
            for (final String statusKey : copiedStatusKeys) {
                final String value = props.getProperty(statusKey, "");
                for (final String phrase : forbiddenAuditPhrases) {
                    assertFalse(
                            value.contains(phrase),
                            "Audit phrasing '" + phrase + "' should not appear in " + bundle + " for " + statusKey);
                }
            }
        }
    }

    private static java.awt.Frame findVisibleFrame() {
        return java.util.Arrays.stream(java.awt.Frame.getFrames())
                .filter(value -> value.isVisible() && value.getTitle().equals("window.connection-title"))
                .findFirst()
                .orElseThrow();
    }

    private static JButton findButtonByText(final java.awt.Container parent, final String text) {
        for (var child : parent.getComponents()) {
            if (child instanceof JButton button && text.equals(button.getText())) return button;
            if (child instanceof java.awt.Container container) {
                final var found = findButtonByText(container, text);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static PluginLocalization keyAwareLocalization() {
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return Locale.ENGLISH;
            }

            @Override
            public String text(final String key) {
                return key;
            }

            @Override
            public String format(final String key, final Object... arguments) {
                if ("status.last-refreshed".equals(key)) {
                    return java.text.MessageFormat.format("Last refreshed: {0}", arguments);
                }
                if ("prompt.agent".equals(key)) {
                    return java.text.MessageFormat.format("Prompt {0} {1}", arguments);
                }
                if ("status.port-fallback".equals(key)) {
                    return java.text.MessageFormat.format("Preferred {0} fallback {1}", arguments);
                }
                return key;
            }

            @Override
            public boolean contains(final String key) {
                return true;
            }
        };
    }

    private static PluginLocalization localization(final String pattern) {
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return Locale.SIMPLIFIED_CHINESE;
            }

            @Override
            public String text(final String key) {
                return key;
            }

            @Override
            public String format(final String key, final Object... arguments) {
                return java.text.MessageFormat.format(pattern, arguments);
            }

            @Override
            public boolean contains(final String key) {
                return true;
            }
        };
    }
}
